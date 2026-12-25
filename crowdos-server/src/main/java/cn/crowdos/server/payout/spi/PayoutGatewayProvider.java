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
 * Pluggable Java SPI contract for CrowdOS payout disbursement gateways.
 *
 * <p>Implementations are discovered automatically through
 * {@code META-INF/services/cn.crowdos.server.payout.spi.PayoutGatewayProvider} via
 * {@link java.util.ServiceLoader}. Enterprise deployments may package custom Alipay,
 * WeChat Pay Merchant Transfer v3, or Stripe Connect implementations as drop-in JARs
 * with credentials supplied exclusively through environment variables.</p>
 */
public interface PayoutGatewayProvider {

    /**
     * Stable uppercase gateway identifier (e.g. {@code MANUAL_OFFLINE}, {@code MOCK_SANDBOX},
     * {@code ALIPAY_SANDBOX}).
     */
    String getGatewayId();

    /**
     * Human-readable display name shown in the Ops Payout Center and OpenAPI metadata.
     */
    String getDisplayName();

    /**
     * Returns {@code true} if this gateway moves real funds. Live-money gateways are hard-blocked
     * by {@code PayoutRiskGuard} unless {@code crowdos.auth.enabled=true}.
     */
    boolean isLiveMoney();

    /**
     * Returns {@code true} when required runtime configuration/credentials are present.
     */
    boolean isConfigured();

    /**
     * Declares gateway capability limits and compliance policy metadata.
     */
    PayoutGatewayCapabilities getCapabilities();

    /**
     * Executes disbursement for a risk-checked payout batch using {@code context.getIdempotencyKey()}
     * as the strict idempotency / {@code out_biz_no} deduplication token.
     */
    PayoutDispatchResult executeBatch(PayoutBatchExecutionContext context);

    /**
     * Queries the remote or sandbox transaction status for reconciliation.
     */
    PayoutQueryResult queryStatus(String idempotencyKey, String gatewayTxId);
}
