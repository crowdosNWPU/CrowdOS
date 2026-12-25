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
 * imitations under the License.
 */
package cn.crowdos.server.config;

import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.quality.QualityReport;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.server.ops.ApiRateLimitFilter;
import cn.crowdos.server.ops.CrowdOSMetricsBinder;
import cn.crowdos.server.ops.SecurityHeadersFilter;
import cn.crowdos.server.service.AuthService;
import cn.crowdos.server.service.LocalDiskMediaStorageProvider;
import cn.crowdos.server.service.MediaStorageProvider;
import cn.crowdos.server.service.S3MediaStorageProvider;
import cn.crowdos.server.service.WorkspaceAndApiKeyService;
import cn.crowdos.starter.CrowdOSProperties;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.dataset.DatasetRegistry;
import cn.crowdos.simsys.engine.TruthEvaluationAdapter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;
import java.util.List;

/**
 * Spring MVC and runtime bean configuration for the runnable CrowdOS 2.1 server.
 *
 * <p>Registers explicit SPA view controllers for {@code /}, {@code /ops}, {@code /ops/},
 * {@code /research}, {@code /research/}, {@code /worker}, {@code /worker/}, and
 * {@code /worker.html} forwarding to {@code forward:/index.html} (compliant with Spring MVC 6
 * trailing-slash strictness), enables CORS across {@code /api/**}, wires optional field passcode
 * authentication properties and filter, and provides a {@link BenchmarkRunner} bean integrated
 * with TRO {@link QualityEvaluatorRegistry} without colliding with {@code CrowdOSAutoConfiguration}
 * or Spring Boot's default {@code ObjectMapper}.</p>
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties({
        CrowdOSAuthProperties.class,
        CrowdOSDatabaseProperties.class,
        CrowdOSVlmProperties.class,
        CrowdOSMediaProperties.class,
        CrowdOSOpsProperties.class,
        CrowdOSDemoProperties.class
})
public class CrowdOSServerConfig implements WebMvcConfigurer {

    private static final Logger LOGGER = LoggerFactory.getLogger(CrowdOSServerConfig.class);

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/").setViewName("forward:/index.html");
        registry.addViewController("/ops").setViewName("forward:/index.html");
        registry.addViewController("/ops/").setViewName("forward:/index.html");
        registry.addViewController("/research").setViewName("forward:/index.html");
        registry.addViewController("/research/").setViewName("forward:/index.html");
        registry.addViewController("/worker").setViewName("forward:/index.html");
        registry.addViewController("/worker/").setViewName("forward:/index.html");
        registry.addViewController("/worker.html").setViewName("forward:/index.html");
        registry.addViewController("/login").setViewName("forward:/index.html");
        registry.addViewController("/login/").setViewName("forward:/index.html");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins("*")
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600L);
    }

    /**
     * Provides a {@link BenchmarkRunner} bean backed by TRO {@code truth-discovery} when
     * {@link QualityEvaluatorRegistry} is available, falling back to robust median evaluation.
     *
     * @param evaluatorRegistryProvider optional TRO quality evaluator registry provider
     * @return configured {@link BenchmarkRunner}
     */
    @Bean
    @ConditionalOnMissingBean
    public BenchmarkRunner benchmarkRunner(ObjectProvider<QualityEvaluatorRegistry> evaluatorRegistryProvider) {
        final QualityEvaluatorRegistry registry = evaluatorRegistryProvider.getIfAvailable();
        if (registry == null) {
            return new BenchmarkRunner();
        }
        final TruthEvaluationAdapter fallback = TruthEvaluationAdapter.median();
        return new BenchmarkRunner(new TruthEvaluationAdapter() {
            @Override
            public Double evaluateTruth(String taskId, List<TaskSubmission> submissions) {
                if (submissions == null || submissions.isEmpty()) {
                    return null;
                }
                try {
                    QualityReport report = registry.evaluate("truth-discovery", taskId, submissions);
                    if (report != null && report.getAggregatedNumericTruth() != null) {
                        return report.getAggregatedNumericTruth();
                    }
                } catch (RuntimeException ignored) {
                    // Fall back to median adapter below
                }
                return fallback.evaluateTruth(taskId, submissions);
            }
        });
    }

    /**
     * Provides a shared {@link DatasetRegistry} bean exposing built-in anonymized research
     * dataset samples and adapters for GeoLife, Foursquare, and Urban Taxi traces.
     *
     * @return default {@link DatasetRegistry}
     */
    @Bean
    @ConditionalOnMissingBean
    public DatasetRegistry datasetRegistry() {
        return new DatasetRegistry();
    }

    @Bean
    @ConditionalOnMissingBean
    public MediaStorageProvider mediaStorageProvider(
            CrowdOSMediaProperties mediaProperties,
            ObjectProvider<CrowdOSProperties> crowdosPropertiesProvider) {
        CrowdOSMediaProperties effectiveMedia = mediaProperties != null
                ? mediaProperties
                : new CrowdOSMediaProperties();
        if (effectiveMedia.isS3Storage()) {
            LOGGER.info(
                    "CrowdOS media storage backend: S3 (endpoint={}, bucket={}, region={}, prefix={})",
                    effectiveMedia.getS3Endpoint(),
                    effectiveMedia.getS3Bucket(),
                    effectiveMedia.getS3Region(),
                    effectiveMedia.getS3KeyPrefix()
            );
            return new S3MediaStorageProvider(effectiveMedia);
        }
        CrowdOSProperties props = crowdosPropertiesProvider == null
                ? null
                : crowdosPropertiesProvider.getIfAvailable();
        Path storageDir = props != null
                ? props.resolveStoragePath()
                : new CrowdOSProperties().resolveStoragePath();
        return new LocalDiskMediaStorageProvider(storageDir);
    }

    /**
     * Wires the optional {@link FieldPasscodeFilter} for campus field-deployment passcode,
     * JWT RBAC, and scoped developer API key ({@code X-CrowdOS-Api-Key}) protection across
     * {@code /api/v1/**}. Logs an informational startup notice when enabled.
     *
     * @param authProperties            bound {@code crowdos.auth.*} properties
     * @param objectMapperProvider      optional Jackson {@link ObjectMapper} provider
     * @param authServiceProvider       optional {@link AuthService} provider
     * @param workspaceApiKeyProvider   optional {@link WorkspaceAndApiKeyService} provider
     * @return configured {@link FieldPasscodeFilter}
     */
    @Bean
    @ConditionalOnMissingBean
    public FieldPasscodeFilter fieldPasscodeFilter(
            CrowdOSAuthProperties authProperties,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            ObjectProvider<AuthService> authServiceProvider,
            ObjectProvider<WorkspaceAndApiKeyService> workspaceApiKeyProvider) {
        CrowdOSAuthProperties effectiveAuth = authProperties != null ? authProperties : new CrowdOSAuthProperties();
        if (effectiveAuth.isEnabled()) {
            if (effectiveAuth.isPasscodeAutoGenerated()) {
                String generated = effectiveAuth.resolveEffectivePasscode();
                LOGGER.info(
                        "CrowdOS RBAC + field passcode authentication ENABLED (auto-generated passcode: {}, header: {}, query: {})",
                        generated,
                        effectiveAuth.getHeaderName(),
                        effectiveAuth.getQueryParamName()
                );
            } else {
                LOGGER.info(
                        "CrowdOS RBAC + field passcode authentication ENABLED (configured passcode/JWT active, header: {}, query: {})",
                        effectiveAuth.getHeaderName(),
                        effectiveAuth.getQueryParamName()
                );
            }
        }
        ObjectMapper mapper = objectMapperProvider == null ? null : objectMapperProvider.getIfAvailable();
        AuthService authService = authServiceProvider == null ? null : authServiceProvider.getIfAvailable();
        WorkspaceAndApiKeyService workspaceAndApiKeyService = workspaceApiKeyProvider == null
                ? null
                : workspaceApiKeyProvider.getIfAvailable();
        return new FieldPasscodeFilter(effectiveAuth, mapper, authService, workspaceAndApiKeyService);
    }

    /**
     * Wires {@link SecurityHeadersFilter} to apply baseline HTTP hardening headers
     * ({@code X-Content-Type-Options}, {@code X-Frame-Options}, {@code Referrer-Policy},
     * {@code Permissions-Policy}) when {@code crowdos.ops.security-headers-enabled=true}.
     *
     * @param opsPropertiesProvider optional bound {@code crowdos.ops.*} properties provider
     * @return configured {@link SecurityHeadersFilter}
     */
    @Bean
    @ConditionalOnMissingBean
    public SecurityHeadersFilter securityHeadersFilter(
            ObjectProvider<CrowdOSOpsProperties> opsPropertiesProvider) {
        CrowdOSOpsProperties effectiveOps = opsPropertiesProvider == null
                ? new CrowdOSOpsProperties()
                : opsPropertiesProvider.getIfAvailable(CrowdOSOpsProperties::new);
        return new SecurityHeadersFilter(effectiveOps);
    }

    /**
     * Wires {@link ApiRateLimitFilter} enforcing per-client-IP token-bucket rate limits across
     * {@code AUTH}, {@code UPLOAD}, and {@code API} buckets while bypassing health, SSE,
     * Actuator, and SPA static routes.
     *
     * @param opsPropertiesProvider optional bound {@code crowdos.ops.*} properties provider
     * @param metricsBinderProvider optional {@link CrowdOSMetricsBinder} provider for 429 counters
     * @param objectMapperProvider  optional Jackson {@link ObjectMapper} provider
     * @return configured {@link ApiRateLimitFilter}
     */
    @Bean
    @ConditionalOnMissingBean
    public ApiRateLimitFilter apiRateLimitFilter(
            ObjectProvider<CrowdOSOpsProperties> opsPropertiesProvider,
            ObjectProvider<CrowdOSMetricsBinder> metricsBinderProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        CrowdOSOpsProperties effectiveOps = opsPropertiesProvider == null
                ? new CrowdOSOpsProperties()
                : opsPropertiesProvider.getIfAvailable(CrowdOSOpsProperties::new);
        CrowdOSMetricsBinder metricsBinder = metricsBinderProvider == null
                ? null
                : metricsBinderProvider.getIfAvailable();
        ObjectMapper mapper = objectMapperProvider == null
                ? null
                : objectMapperProvider.getIfAvailable();
        if (effectiveOps.isRateLimitEnabled()) {
            LOGGER.info(
                    "CrowdOS API rate limiting ENABLED (api={} rpm, auth={} rpm, upload={} rpm)",
                    effectiveOps.getApiRequestsPerMinute(),
                    effectiveOps.getAuthRequestsPerMinute(),
                    effectiveOps.getUploadRequestsPerMinute()
            );
        }
        return new ApiRateLimitFilter(effectiveOps, metricsBinder, mapper);
    }
}
