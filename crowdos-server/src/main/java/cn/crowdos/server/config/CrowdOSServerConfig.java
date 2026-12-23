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
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.dataset.DatasetRegistry;
import cn.crowdos.simsys.engine.TruthEvaluationAdapter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Spring MVC and runtime bean configuration for the runnable CrowdOS 2.0 server.
 *
 * <p>Maps {@code /worker} and {@code /worker/} to the embedded mobile/browser H5 worker console,
 * enables CORS across {@code /api/**}, and wires a {@link BenchmarkRunner} bean integrated with
 * TRO {@link QualityEvaluatorRegistry} without colliding with {@code CrowdOSAutoConfiguration}
 * or Spring Boot's default {@code ObjectMapper}.</p>
 */
@Configuration
public class CrowdOSServerConfig implements WebMvcConfigurer {

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/worker").setViewName("forward:/worker.html");
        registry.addViewController("/worker/").setViewName("forward:/worker.html");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins("*")
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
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
}
