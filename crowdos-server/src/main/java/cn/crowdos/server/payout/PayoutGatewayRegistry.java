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

import cn.crowdos.server.model.V183PayoutModels;
import cn.crowdos.server.payout.spi.PayoutGatewayCapabilities;
import cn.crowdos.server.payout.spi.PayoutGatewayProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * Discovers and indexes all {@link PayoutGatewayProvider} implementations via Java
 * {@link ServiceLoader} ({@code META-INF/services/cn.crowdos.server.payout.spi.PayoutGatewayProvider}).
 */
@Component
public class PayoutGatewayRegistry {

    private static final Logger LOGGER = LoggerFactory.getLogger(PayoutGatewayRegistry.class);

    private final Map<String, PayoutGatewayProvider> providers = new LinkedHashMap<>();

    public PayoutGatewayRegistry() {
        ServiceLoader<PayoutGatewayProvider> loader = ServiceLoader.load(
                PayoutGatewayProvider.class,
                PayoutGatewayProvider.class.getClassLoader()
        );
        for (PayoutGatewayProvider provider : loader) {
            if (provider != null && provider.getGatewayId() != null && !provider.getGatewayId().trim().isEmpty()) {
                registerProvider(provider);
            }
        }
        if (providers.isEmpty()) {
            // Defensive fallback if META-INF/services is unavailable in an exotic classloader
            registerProvider(new ManualOfflinePayoutGateway());
            registerProvider(new MockSandboxPayoutGateway());
            registerProvider(new AlipaySandboxPayoutGateway());
        }
        LOGGER.info("Discovered {} PayoutGatewayProvider SPI implementation(s): {}",
                providers.size(), providers.keySet());
    }

    public synchronized void registerProvider(PayoutGatewayProvider provider) {
        if (provider == null || provider.getGatewayId() == null || provider.getGatewayId().trim().isEmpty()) {
            throw new IllegalArgumentException("PayoutGatewayProvider with non-blank gatewayId is required");
        }
        String key = normalizeId(provider.getGatewayId());
        providers.put(key, provider);
    }

    public synchronized Optional<PayoutGatewayProvider> findGateway(String gatewayId) {
        if (gatewayId == null || gatewayId.trim().isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(providers.get(normalizeId(gatewayId)));
    }

    public PayoutGatewayProvider getOrThrow(String gatewayId) {
        String clean = (gatewayId == null || gatewayId.trim().isEmpty())
                ? ManualOfflinePayoutGateway.GATEWAY_ID
                : gatewayId.trim();
        return findGateway(clean).orElseThrow(() ->
                new NoSuchElementException("Unknown payout gateway provider: " + clean));
    }

    public synchronized List<PayoutGatewayProvider> listProviders() {
        return Collections.unmodifiableList(new ArrayList<>(providers.values()));
    }

    public synchronized List<V183PayoutModels.PayoutGatewayView> listGatewayViews(
            V183PayoutModels.PayoutRiskConfigView riskConfig) {
        List<V183PayoutModels.PayoutGatewayView> views = new ArrayList<>(providers.size());
        for (PayoutGatewayProvider provider : providers.values()) {
            views.add(toView(provider, riskConfig));
        }
        return views;
    }

    public static V183PayoutModels.PayoutGatewayView toView(
            PayoutGatewayProvider provider,
            V183PayoutModels.PayoutRiskConfigView riskConfig) {
        V183PayoutModels.PayoutGatewayView view = new V183PayoutModels.PayoutGatewayView();
        view.setGatewayId(provider.getGatewayId());
        view.setDisplayName(provider.getDisplayName());
        view.setLiveMoney(provider.isLiveMoney());
        view.setConfigured(provider.isConfigured());
        view.setRiskConfig(riskConfig);

        PayoutGatewayCapabilities cap = provider.getCapabilities();
        V183PayoutModels.PayoutGatewayCapabilitiesView capView = new V183PayoutModels.PayoutGatewayCapabilitiesView();
        if (cap != null) {
            capView.setSingleLimitCny(cap.getSingleLimitCny());
            capView.setDailyLimitCny(cap.getDailyLimitCny());
            capView.setRequiresRbac(cap.isRequiresRbac());
            capView.setRequiresDualApproval(cap.isRequiresDualApproval());
            capView.setSupportsAsyncQuery(cap.isSupportsAsyncCallback());
            if (AlipaySandboxPayoutGateway.GATEWAY_ID.equalsIgnoreCase(provider.getGatewayId())) {
                capView.setSupportedMethods(Collections.singletonList(V183PayoutModels.METHOD_ALIPAY));
            } else {
                capView.setSupportedMethods(Arrays.asList(
                        V183PayoutModels.METHOD_ALIPAY,
                        V183PayoutModels.METHOD_WECHAT_QR,
                        V183PayoutModels.METHOD_BANK_CAMPUS,
                        V183PayoutModels.METHOD_CUSTOM
                ));
            }
            view.setDescription(cap.getDescription());
            view.setSingleLimitCny(cap.getSingleLimitCny());
            view.setDailyLimitCny(cap.getDailyLimitCny());
            view.setRequiresRbac(cap.isRequiresRbac());
            view.setRequiresDualApproval(cap.isRequiresDualApproval());
            view.setSupportsAsyncCallback(cap.isSupportsAsyncCallback());
        }
        view.setCapabilities(capView);
        return view;
    }

    private static String normalizeId(String raw) {
        return raw.trim().toUpperCase(Locale.ROOT);
    }
}
