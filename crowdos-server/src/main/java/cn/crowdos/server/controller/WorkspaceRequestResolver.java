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
import cn.crowdos.server.model.V16Models;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Resolves the active workspace identifier for incoming REST requests following the frozen v1.6.0
 * precedence order:
 * <ol>
 *   <li>Explicit query parameter {@code workspaceId};</li>
 *   <li>HTTP header {@code X-CrowdOS-Workspace};</li>
 *   <li>API key bound workspace attribute ({@code crowdos.apiKeyWorkspaceId});</li>
 *   <li>Default workspace {@code "ws-default"}.</li>
 * </ol>
 */
final class WorkspaceRequestResolver {

    private WorkspaceRequestResolver() {
    }

    static String resolveWorkspaceId(String queryWorkspaceId, HttpServletRequest request) {
        if (queryWorkspaceId != null && !queryWorkspaceId.trim().isEmpty()) {
            return queryWorkspaceId.trim();
        }
        if (request != null) {
            String headerVal = request.getHeader(FieldPasscodeFilter.HEADER_WORKSPACE);
            if (headerVal != null && !headerVal.trim().isEmpty()) {
                return headerVal.trim();
            }
            Object attr = request.getAttribute(FieldPasscodeFilter.ATTR_API_KEY_WORKSPACE_ID);
            if (attr instanceof String && !((String) attr).trim().isEmpty()) {
                return ((String) attr).trim();
            }
        }
        return V16Models.DEFAULT_WORKSPACE_ID;
    }
}
