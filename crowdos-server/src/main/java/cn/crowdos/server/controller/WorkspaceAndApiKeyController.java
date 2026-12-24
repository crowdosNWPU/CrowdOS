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

import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.service.WorkspaceAndApiKeyService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * REST controller for CrowdOS v1.6.0 multi-tenant project workspaces ({@code /api/v1/workspaces})
 * and scoped developer API keys ({@code /api/v1/api-keys}).
 */
@RestController
@RequestMapping("/api/v1")
public class WorkspaceAndApiKeyController {

    private final WorkspaceAndApiKeyService service;

    public WorkspaceAndApiKeyController(WorkspaceAndApiKeyService service) {
        this.service = Objects.requireNonNull(service, "workspaceAndApiKeyService must not be null");
    }

    @GetMapping("/workspaces")
    public List<V16Models.WorkspaceRecord> listWorkspaces() {
        return service.listWorkspaces();
    }

    @PostMapping("/workspaces")
    public ResponseEntity<V16Models.WorkspaceRecord> createWorkspace(
            @RequestBody V16Models.CreateWorkspaceRequest request) {
        V16Models.WorkspaceRecord created = service.createWorkspace(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/workspaces/{id}")
    public V16Models.WorkspaceRecord updateWorkspace(
            @PathVariable("id") String workspaceId,
            @RequestBody V16Models.CreateWorkspaceRequest request) {
        return service.updateWorkspace(workspaceId, request);
    }

    @DeleteMapping("/workspaces/{id}")
    public Map<String, Object> deleteWorkspace(@PathVariable("id") String workspaceId) {
        service.deleteWorkspace(workspaceId);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("workspaceId", workspaceId);
        resp.put("deleted", Boolean.TRUE);
        return resp;
    }

    @GetMapping("/api-keys")
    public List<V16Models.AppApiKeyView> listApiKeys(
            @RequestParam(value = "workspaceId", required = false) String workspaceId) {
        return service.listApiKeys(workspaceId);
    }

    @PostMapping("/api-keys")
    public ResponseEntity<V16Models.CreateApiKeyResponse> createApiKey(
            @RequestBody V16Models.CreateApiKeyRequest request) {
        V16Models.CreateApiKeyResponse created = service.createApiKey(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PatchMapping("/api-keys/{id}")
    public V16Models.AppApiKeyView patchApiKey(
            @PathVariable("id") String keyId,
            @RequestBody Map<String, Object> body) {
        return handleToggle(keyId, body);
    }

    @PutMapping("/api-keys/{id}/toggle")
    public V16Models.AppApiKeyView toggleApiKeyPut(
            @PathVariable("id") String keyId,
            @RequestBody Map<String, Object> body) {
        return handleToggle(keyId, body);
    }

    @PatchMapping("/api-keys/{id}/toggle")
    public V16Models.AppApiKeyView toggleApiKeyPatch(
            @PathVariable("id") String keyId,
            @RequestBody Map<String, Object> body) {
        return handleToggle(keyId, body);
    }

    @DeleteMapping("/api-keys/{id}")
    public Map<String, Object> deleteApiKey(@PathVariable("id") String keyId) {
        service.deleteApiKey(keyId);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("keyId", keyId);
        resp.put("deleted", Boolean.TRUE);
        return resp;
    }

    private V16Models.AppApiKeyView handleToggle(String keyId, Map<String, Object> body) {
        if (body == null || !body.containsKey("enabled") || body.get("enabled") == null) {
            throw new IllegalArgumentException("Request body must specify boolean 'enabled'");
        }
        Object raw = body.get("enabled");
        boolean enabled;
        if (raw instanceof Boolean) {
            enabled = ((Boolean) raw).booleanValue();
        } else {
            enabled = Boolean.parseBoolean(String.valueOf(raw));
        }
        return service.toggleApiKey(keyId, enabled);
    }
}
