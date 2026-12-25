/*
 * Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package cn.crowdos.server.controller;

import cn.crowdos.server.config.FieldPasscodeFilter;
import cn.crowdos.server.model.AuthModels;
import cn.crowdos.server.model.AuthStatusResponse;
import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * REST controller for 4-role RBAC authentication (first-boot admin setup, login,
 * worker/member account self-registration, runtime RBAC settings, and admin user management).
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = Objects.requireNonNull(authService, "authService must not be null");
    }

    @PostMapping("/bootstrap")
    public ResponseEntity<?> bootstrapAdmin(@RequestBody AuthModels.BootstrapRequest request) {
        try {
            AuthModels.LoginResponse resp = authService.bootstrapAdmin(request);
            return ResponseEntity.status(HttpStatus.CREATED).body(resp);
        } catch (IllegalStateException ex) {
            return errorBody(HttpStatus.CONFLICT, ex.getMessage());
        }
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody AuthModels.LoginRequest request) {
        try {
            return ResponseEntity.ok(authService.login(request));
        } catch (SecurityException ex) {
            return errorBody(HttpStatus.UNAUTHORIZED, ex.getMessage());
        }
    }

    @PostMapping({"/register-worker", "/register"})
    public ResponseEntity<?> registerWorker(@RequestBody AuthModels.WorkerRegisterRequest request) {
        try {
            AuthModels.LoginResponse resp = authService.registerWorker(request);
            return ResponseEntity.status(HttpStatus.CREATED).body(resp);
        } catch (SecurityException ex) {
            return errorBody(HttpStatus.FORBIDDEN, ex.getMessage());
        }
    }

    @GetMapping("/me")
    public ResponseEntity<?> currentUser(HttpServletRequest request) {
        Object attr = request == null ? null : request.getAttribute(FieldPasscodeFilter.ATTR_AUTH_USER);
        if (attr instanceof UserAccountView) {
            return ResponseEntity.ok(attr);
        }
        String token = FieldPasscodeFilter.extractBearerToken(request);
        UserAccountView verified = authService.verifyToken(token).orElse(null);
        if (verified != null) {
            return ResponseEntity.ok(verified);
        }
        if (!authService.isAuthEnabled()) {
            UserAccountView guest = new UserAccountView();
            guest.setUserId("local-demo");
            guest.setUsername("local");
            guest.setDisplayName("Local Demo Operator");
            guest.setRole("ADMIN");
            guest.setEnabled(true);
            return ResponseEntity.ok(guest);
        }
        return errorBody(HttpStatus.UNAUTHORIZED, "Not authenticated");
    }

    @GetMapping("/users")
    public List<UserAccountView> listUsers() {
        return authService.listUsers();
    }

    @PostMapping("/users")
    public ResponseEntity<UserAccountView> createUser(
            @RequestBody AuthModels.CreateUserRequest request,
            HttpServletRequest httpRequest) {
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        String clientIp = FieldPasscodeFilter.resolveClientIp(httpRequest);
        UserAccountView created = authService.createUser(request, actor, clientIp);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PatchMapping("/users/{userId}")
    public UserAccountView updateUser(
            @PathVariable("userId") String userId,
            @RequestBody AuthModels.UpdateUserRequest request,
            HttpServletRequest httpRequest) {
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        String clientIp = FieldPasscodeFilter.resolveClientIp(httpRequest);
        return authService.updateUser(userId, request, actor, clientIp);
    }

    @PutMapping("/settings")
    public AuthStatusResponse updateSettings(
            @RequestBody AuthModels.AuthSettingsRequest request,
            HttpServletRequest httpRequest) {
        if (request == null) {
            throw new IllegalArgumentException("AuthSettingsRequest body must not be null");
        }
        String bearer = FieldPasscodeFilter.extractBearerToken(httpRequest);
        String passcode = FieldPasscodeFilter.extractCandidatePasscode(httpRequest, authService.getAuthProperties());
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        String clientIp = FieldPasscodeFilter.resolveClientIp(httpRequest);
        return authService.updateSettings(request, bearer, passcode, actor, clientIp);
    }

    private static ResponseEntity<Map<String, Object>> errorBody(HttpStatus status, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", Long.valueOf(System.currentTimeMillis()));
        body.put("status", Integer.valueOf(status.value()));
        body.put("error", status.getReasonPhrase());
        body.put("message", message);
        return ResponseEntity.status(status).body(body);
    }
}
