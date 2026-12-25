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
import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.UserRole;
import cn.crowdos.server.model.V183GovernanceModels;
import cn.crowdos.server.service.AuditLogService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Objects;

/**
 * Strictly read-only ADMIN REST controller exposing global governance audit log queries
 * ({@code GET /api/v1/audit-logs}) and UTF-8 BOM CSV exports ({@code GET /api/v1/audit-logs/export.csv}).
 */
@RestController
@RequestMapping("/api/v1/audit-logs")
public class AuditLogController {

    private final AuditLogService auditLogService;

    public AuditLogController(AuditLogService auditLogService) {
        this.auditLogService = Objects.requireNonNull(auditLogService, "auditLogService must not be null");
    }

    @GetMapping
    public List<V183GovernanceModels.AuditLogRecord> listAuditLogs(
            @RequestParam(value = "action", required = false) String action,
            @RequestParam(value = "actor", required = false) String actor,
            @RequestParam(value = "limit", required = false, defaultValue = "100") Integer limit,
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        requireAdminIfAuthenticated(httpRequest);
        String resolvedWs = resolveOptionalWorkspace(workspaceId, httpRequest);
        return auditLogService.listAuditLogs(resolvedWs, action, actor, limit);
    }

    @GetMapping(value = "/export.csv", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<byte[]> exportAuditLogsCsv(
            @RequestParam(value = "action", required = false) String action,
            @RequestParam(value = "actor", required = false) String actor,
            @RequestParam(value = "limit", required = false, defaultValue = "1000") Integer limit,
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        requireAdminIfAuthenticated(httpRequest);
        String resolvedWs = resolveOptionalWorkspace(workspaceId, httpRequest);
        byte[] csvBytes = auditLogService.exportAuditLogsCsv(resolvedWs, action, actor, limit);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("text/csv; charset=UTF-8"));
        headers.setContentLength(csvBytes.length);
        headers.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"crowdos-audit-logs.csv\"");
        headers.set("X-Content-Type-Options", "nosniff");
        return new ResponseEntity<>(csvBytes, headers, HttpStatus.OK);
    }

    private static void requireAdminIfAuthenticated(HttpServletRequest httpRequest) {
        UserAccountView user = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        if (user != null) {
            UserRole role = UserRole.fromString(user.getRole(), null);
            if (role != UserRole.ADMIN) {
                throw new V183GovernanceModels.ApiStatusException(
                        403,
                        V183GovernanceModels.CODE_ADMIN_REQUIRED,
                        "仅系统管理员可查看或导出审计日志 / Audit logs are restricted to ADMIN users"
                );
            }
        }
    }

    private static String resolveOptionalWorkspace(String workspaceId, HttpServletRequest httpRequest) {
        if (workspaceId != null && !workspaceId.trim().isEmpty()) {
            return workspaceId.trim();
        }
        if (httpRequest != null) {
            String headerVal = httpRequest.getHeader(FieldPasscodeFilter.HEADER_WORKSPACE);
            if (headerVal != null && !headerVal.trim().isEmpty()) {
                return headerVal.trim();
            }
            Object attr = httpRequest.getAttribute(FieldPasscodeFilter.ATTR_API_KEY_WORKSPACE_ID);
            if (attr instanceof String && !((String) attr).trim().isEmpty()) {
                return ((String) attr).trim();
            }
        }
        return null;
    }
}
