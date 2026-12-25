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
package cn.crowdos.server.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Request DTO for {@code POST /api/v1/demo/clear} selecting either virtual-worker cleanup
 * or full active scene reset.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DemoClearRequest {

    private Boolean clearVirtualOnly;
    private Boolean clearAll;

    public DemoClearRequest() {
    }

    public DemoClearRequest(Boolean clearVirtualOnly, Boolean clearAll) {
        this.clearVirtualOnly = clearVirtualOnly;
        this.clearAll = clearAll;
    }

    public Boolean getClearVirtualOnly() {
        return clearVirtualOnly;
    }

    public void setClearVirtualOnly(Boolean clearVirtualOnly) {
        this.clearVirtualOnly = clearVirtualOnly;
    }

    public Boolean getClearAll() {
        return clearAll;
    }

    public void setClearAll(Boolean clearAll) {
        this.clearAll = clearAll;
    }
}
