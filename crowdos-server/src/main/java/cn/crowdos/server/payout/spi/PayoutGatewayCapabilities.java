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
package cn.crowdos.server.payout.spi;

/**
 * Capability and risk-guard metadata declared by a {@link PayoutGatewayProvider}.
 */
public class PayoutGatewayCapabilities {

    private final double singleLimitCny;
    private final double dailyLimitCny;
    private final boolean requiresRbac;
    private final boolean requiresDualApproval;
    private final boolean supportsAsyncCallback;
    private final String description;

    public PayoutGatewayCapabilities(
            double singleLimitCny,
            double dailyLimitCny,
            boolean requiresRbac,
            boolean requiresDualApproval,
            boolean supportsAsyncCallback,
            String description) {
        this.singleLimitCny = Double.isFinite(singleLimitCny) && singleLimitCny > 0.0 ? singleLimitCny : 200.0;
        this.dailyLimitCny = Double.isFinite(dailyLimitCny) && dailyLimitCny > 0.0 ? dailyLimitCny : 2000.0;
        this.requiresRbac = requiresRbac;
        this.requiresDualApproval = requiresDualApproval;
        this.supportsAsyncCallback = supportsAsyncCallback;
        this.description = description == null ? "" : description;
    }

    public double getSingleLimitCny() {
        return singleLimitCny;
    }

    public double getDailyLimitCny() {
        return dailyLimitCny;
    }

    public boolean isRequiresRbac() {
        return requiresRbac;
    }

    public boolean isRequiresDualApproval() {
        return requiresDualApproval;
    }

    public boolean isSupportsAsyncCallback() {
        return supportsAsyncCallback;
    }

    public String getDescription() {
        return description;
    }
}
