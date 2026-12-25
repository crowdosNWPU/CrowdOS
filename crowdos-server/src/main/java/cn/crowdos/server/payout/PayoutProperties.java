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
package cn.crowdos.server.payout;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties bound from {@code crowdos.payout.*} controlling AES-256-GCM
 * payout profile encryption and the 4-guard {@link PayoutRiskGuard} limits.
 */
@Component
@ConfigurationProperties(prefix = "crowdos.payout")
public class PayoutProperties {

    public static final double DEFAULT_SINGLE_LIMIT_CNY = 200.0;
    public static final double DEFAULT_DAILY_LIMIT_CNY = 2000.0;

    private String encryptionKey = "";
    private double singleLimitCny = DEFAULT_SINGLE_LIMIT_CNY;
    private double dailyLimitCny = DEFAULT_DAILY_LIMIT_CNY;
    private boolean requireDualApproval = true;
    private String singleAdminConfirmToken = "";

    public String getEncryptionKey() {
        return encryptionKey;
    }

    public void setEncryptionKey(String encryptionKey) {
        this.encryptionKey = encryptionKey == null ? "" : encryptionKey.trim();
    }

    public double getSingleLimitCny() {
        return (Double.isFinite(singleLimitCny) && singleLimitCny > 0.0)
                ? singleLimitCny
                : DEFAULT_SINGLE_LIMIT_CNY;
    }

    public void setSingleLimitCny(double singleLimitCny) {
        if (Double.isFinite(singleLimitCny) && singleLimitCny > 0.0) {
            this.singleLimitCny = singleLimitCny;
        }
    }

    public double getDailyLimitCny() {
        return (Double.isFinite(dailyLimitCny) && dailyLimitCny > 0.0)
                ? dailyLimitCny
                : DEFAULT_DAILY_LIMIT_CNY;
    }

    public void setDailyLimitCny(double dailyLimitCny) {
        if (Double.isFinite(dailyLimitCny) && dailyLimitCny > 0.0) {
            this.dailyLimitCny = dailyLimitCny;
        }
    }

    public boolean isRequireDualApproval() {
        return requireDualApproval;
    }

    public void setRequireDualApproval(boolean requireDualApproval) {
        this.requireDualApproval = requireDualApproval;
    }

    public String getSingleAdminConfirmToken() {
        return singleAdminConfirmToken;
    }

    public void setSingleAdminConfirmToken(String singleAdminConfirmToken) {
        this.singleAdminConfirmToken = singleAdminConfirmToken == null ? "" : singleAdminConfirmToken.trim();
    }
}
