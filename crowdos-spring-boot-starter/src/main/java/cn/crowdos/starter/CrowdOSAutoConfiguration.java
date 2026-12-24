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
package cn.crowdos.starter;

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.aaas.web.AlgorithmController;
import cn.crowdos.dataservice.feedback.QualityFeedbackService;
import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.repository.InMemoryParticipantRepository;
import cn.crowdos.dataservice.repository.InMemorySubmissionRepository;
import cn.crowdos.dataservice.repository.InMemoryTaskRepository;
import cn.crowdos.dataservice.repository.JsonFileParticipantRepository;
import cn.crowdos.dataservice.repository.JsonFileSubmissionRepository;
import cn.crowdos.dataservice.repository.JsonFileTaskRepository;
import cn.crowdos.dataservice.repository.ParticipantRepository;
import cn.crowdos.dataservice.repository.SubmissionRepository;
import cn.crowdos.dataservice.repository.TaskRepository;
import cn.crowdos.dataservice.sensor.SensorPipelineService;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentive;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentiveImpl;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.event.KernelEvent;
import cn.crowdos.kernel.event.KernelEventBus;
import cn.crowdos.kernel.event.KernelEventListener;
import cn.crowdos.kernel.sensor.SensorManager;
import cn.crowdos.kernel.system.SystemResourceCollection;
import cn.crowdos.kernel.system.SystemResourceHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

/**
 * Spring Boot 3.3 auto-configuration for CrowdOS core kernel, optional AaaS algorithm catalog
 * and REST controller ({@code crowdos-aaas}), and optional TRO data service stack
 * ({@code crowdos-dataservice}).
 */
@AutoConfiguration
@ConditionalOnClass(CrowdKernel.class)
@EnableConfigurationProperties(CrowdOSProperties.class)
public class CrowdOSAutoConfiguration {

    private static final Logger LOGGER = LoggerFactory.getLogger(CrowdOSAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean
    public CrowdKernel crowdKernel(CrowdOSProperties properties) {
        properties.validate();
        CrowdKernel kernel = Kernel.getKernel();

        if (properties.isAutoInitializeKernel()) {
            if (!kernel.isInitialed()) {
                kernel.initial();
            }
            applyDefaultAlgorithm(kernel, properties);
            if (properties.isEnableEventLogging()) {
                kernel.getEventBus().subscribe(new Slf4jKernelEventListener());
            }
        } else if (kernel.isInitialed()) {
            applyDefaultAlgorithm(kernel, properties);
            if (properties.isEnableEventLogging()) {
                kernel.getEventBus().subscribe(new Slf4jKernelEventListener());
            }
        }

        return kernel;
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(
            prefix = "crowdos",
            name = "auto-initialize-kernel",
            havingValue = "true",
            matchIfMissing = true
    )
    public KernelEventBus kernelEventBus(CrowdKernel crowdKernel) {
        if (!crowdKernel.isInitialed()) {
            return new KernelEventBus();
        }
        return crowdKernel.getEventBus();
    }

    private static void applyDefaultAlgorithm(CrowdKernel kernel, CrowdOSProperties properties) {
        if (!properties.hasDefaultAlgorithm()) {
            return;
        }
        String desiredAlgorithm = properties.getTrimmedDefaultAlgorithm();
        if (kernel.getRegisteredAlgorithms().contains(desiredAlgorithm)) {
            kernel.algoSelect(desiredAlgorithm);
            LOGGER.info("CrowdOS active scheduling algorithm set to '{}'", desiredAlgorithm);
        } else {
            LOGGER.warn(
                    "Configured crowdos.default-algorithm '{}' is not registered. Available algorithms: {}. "
                            + "Keeping active algorithm '{}'.",
                    desiredAlgorithm,
                    kernel.getRegisteredAlgorithms(),
                    kernel.getActiveAlgorithm()
            );
        }
    }

    /**
     * SLF4J event listener attached to {@link KernelEventBus} when
     * {@code crowdos.enable-event-logging=true}.
     */
    static final class Slf4jKernelEventListener implements KernelEventListener {

        private static final Logger EVENT_LOGGER = LoggerFactory.getLogger(Slf4jKernelEventListener.class);

        @Override
        public void onEvent(KernelEvent event) {
            if (event == null) {
                return;
            }
            String sourceName = event.getSource() == null
                    ? "null"
                    : event.getSource().getClass().getSimpleName();
            EVENT_LOGGER.info(
                    "CrowdOS kernel event [type={}, timestamp={}, source={}, attributes={}]",
                    event.getType(),
                    event.getTimestamp(),
                    sourceName,
                    event.getAttributes().keySet()
            );
        }
    }

    /**
     * Optional auto-configuration activated when {@code crowdos-aaas} is on the classpath.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "cn.crowdos.aaas.registry.AlgorithmCatalog")
    public static class AaaSAutoConfiguration {

        @Bean
        @ConditionalOnMissingBean
        @ConditionalOnProperty(
                prefix = "crowdos",
                name = "auto-initialize-kernel",
                havingValue = "true",
                matchIfMissing = true
        )
        public AlgorithmCatalog algorithmCatalog(CrowdKernel crowdKernel) {
            return AlgorithmCatalog.fromKernel(crowdKernel);
        }

        @Bean
        @ConditionalOnClass(name = "cn.crowdos.aaas.web.AlgorithmController")
        @ConditionalOnWebApplication
        @ConditionalOnMissingBean
        public AlgorithmController algorithmController() {
            return new AlgorithmController();
        }
    }

    /**
     * Optional auto-configuration activated when {@code crowdos-dataservice} is on the classpath.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "cn.crowdos.dataservice.quality.QualityEvaluatorRegistry")
    public static class DataServiceAutoConfiguration {

        @Bean
        @ConditionalOnMissingBean
        public TaskRepository taskRepository(CrowdOSProperties properties) {
            properties.validate();
            if (properties.isJsonStorage()) {
                Path dir = properties.resolveStoragePath();
                return new JsonFileTaskRepository(dir);
            }
            return new InMemoryTaskRepository();
        }

        @Bean
        @ConditionalOnMissingBean
        public ParticipantRepository participantRepository(CrowdOSProperties properties) {
            properties.validate();
            if (properties.isJsonStorage()) {
                Path dir = properties.resolveStoragePath();
                return new JsonFileParticipantRepository(dir);
            }
            return new InMemoryParticipantRepository();
        }

        @Bean
        @ConditionalOnMissingBean
        public SubmissionRepository submissionRepository(CrowdOSProperties properties) {
            properties.validate();
            if (properties.isJsonStorage()) {
                Path dir = properties.resolveStoragePath();
                return new JsonFileSubmissionRepository(dir);
            }
            return new InMemorySubmissionRepository();
        }

        @Bean
        @ConditionalOnMissingBean
        public QualityEvaluatorRegistry qualityEvaluatorRegistry() {
            return new QualityEvaluatorRegistry();
        }

        @Bean
        @ConditionalOnMissingBean
        public QualityFeedbackService qualityFeedbackService(
                SubmissionRepository submissionRepository,
                QualityEvaluatorRegistry evaluatorRegistry,
                ObjectProvider<CrowdKernel> kernelProvider,
                ObjectProvider<KernelEventBus> eventBusProvider,
                ObjectProvider<CredibilityBasedIncentive> incentiveProvider,
                CrowdOSProperties properties) {
            properties.validateQualityThresholds();
            CrowdKernel kernel = kernelProvider.getIfAvailable();

            CredibilityBasedIncentive incentive = incentiveProvider.getIfAvailable();
            if (incentive == null) {
                incentive = extractKernelIncentive(kernel);
            }
            if (incentive == null) {
                incentive = new CredibilityBasedIncentiveImpl();
            }

            KernelEventBus eventBus = eventBusProvider.getIfAvailable();
            if (eventBus == null && kernel != null && kernel.isInitialed()) {
                eventBus = kernel.getEventBus();
            }

            return new QualityFeedbackService(
                    submissionRepository,
                    evaluatorRegistry,
                    incentive,
                    eventBus,
                    properties.getGoodQualityThreshold(),
                    properties.getBadQualityThreshold()
            );
        }

        @Bean
        @ConditionalOnMissingBean
        public SensorPipelineService sensorPipelineService(
                ObjectProvider<CrowdKernel> kernelProvider,
                ObjectProvider<SubmissionRepository> submissionRepositoryProvider) {
            CrowdKernel kernel = kernelProvider.getIfAvailable();
            SensorManager sensorManager = (kernel != null && kernel.isInitialed())
                    ? kernel.getSensorManager()
                    : null;
            SubmissionRepository submissionRepository = submissionRepositoryProvider.getIfAvailable();
            return new SensorPipelineService(
                    SensorPipelineService.DEFAULT_MAX_HISTORY_PER_SERIES,
                    SensorPipelineService.DEFAULT_OUTLIER_MAD_THRESHOLD,
                    SensorPipelineService.DEFAULT_MIN_SAMPLES_FOR_OUTLIER_FILTER,
                    sensorManager,
                    submissionRepository
            );
        }

        private static CredibilityBasedIncentive extractKernelIncentive(CrowdKernel kernel) {
            if (kernel == null || !kernel.isInitialed()) {
                return null;
            }
            SystemResourceCollection resources = kernel.getSystemResourceCollection();
            if (resources == null) {
                return null;
            }
            SystemResourceHandler<CredibilityBasedIncentive> handler =
                    resources.getResourceHandler(CredibilityBasedIncentiveImpl.class);
            return handler != null ? handler.getResource() : null;
        }
    }
}
