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
import cn.crowdos.aaas.web.AlgorithmListResponse;
import cn.crowdos.dataservice.feedback.QualityFeedbackService;
import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.quality.QualityReport;
import cn.crowdos.dataservice.repository.InMemoryParticipantRepository;
import cn.crowdos.dataservice.repository.InMemorySubmissionRepository;
import cn.crowdos.dataservice.repository.InMemoryTaskRepository;
import cn.crowdos.dataservice.repository.JsonFileParticipantRepository;
import cn.crowdos.dataservice.repository.JsonFileSubmissionRepository;
import cn.crowdos.dataservice.repository.JsonFileTaskRepository;
import cn.crowdos.dataservice.repository.ParticipantRecord;
import cn.crowdos.dataservice.repository.ParticipantRepository;
import cn.crowdos.dataservice.repository.SubmissionRepository;
import cn.crowdos.dataservice.repository.TaskRecord;
import cn.crowdos.dataservice.repository.TaskRepository;
import cn.crowdos.dataservice.sensor.SensorPipelineService;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentive;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentiveImpl;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.event.KernelEvent;
import cn.crowdos.kernel.event.KernelEventBus;
import cn.crowdos.kernel.event.KernelEventType;
import cn.crowdos.kernel.resource.SimpleParticipant;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.kernel.sensor.SensorData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.web.servlet.context.AnnotationConfigServletWebApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.ResponseEntity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrowdOSAutoConfigurationTest {

    private AnnotationConfigApplicationContext context;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
    }

    @AfterEach
    void tearDown() {
        if (context != null) {
            context.close();
            context = null;
        }
        Kernel.shutdown();
    }

    private AnnotationConfigApplicationContext startContext(
            Map<String, Object> properties,
            Class<?>... configClasses) {
        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        if (properties != null && !properties.isEmpty()) {
            ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test-crowdos", properties));
        }
        ctx.register(configClasses);
        ctx.refresh();
        this.context = ctx;
        return ctx;
    }

    @Test
    void defaultAutoConfigurationLoadsAllCoreAaaSAndDataServiceBeans() {
        AnnotationConfigApplicationContext ctx = startContext(
                Collections.<String, Object>emptyMap(),
                AutoConfiguredApp.class
        );

        CrowdKernel kernel = ctx.getBean(CrowdKernel.class);
        assertTrue(kernel.isInitialed());
        assertEquals("DefaultAlgo", kernel.getActiveAlgorithm());
        assertTrue(kernel.getRegisteredAlgorithms().contains("STCorrelatedMTA"));
        assertTrue(kernel.getRegisteredAlgorithms().contains("RobustTA"));
        assertTrue(kernel.getRegisteredAlgorithms().contains("PrivacyTruthfulAuction"));

        KernelEventBus eventBus = ctx.getBean(KernelEventBus.class);
        assertSame(kernel.getEventBus(), eventBus);
        assertEquals(0, eventBus.getGlobalListenerCount());

        AlgorithmCatalog catalog = ctx.getBean(AlgorithmCatalog.class);
        assertEquals("DefaultAlgo", catalog.getActiveAlgorithm());
        assertTrue(catalog.listPaperAlgorithms().size() >= 6);
        assertTrue(catalog.contains("STCorrelatedMTA"));

        assertTrue(ctx.getBeansOfType(AlgorithmController.class).isEmpty());

        TaskRepository taskRepo = ctx.getBean(TaskRepository.class);
        ParticipantRepository participantRepo = ctx.getBean(ParticipantRepository.class);
        SubmissionRepository submissionRepo = ctx.getBean(SubmissionRepository.class);
        assertTrue(taskRepo instanceof InMemoryTaskRepository);
        assertTrue(participantRepo instanceof InMemoryParticipantRepository);
        assertTrue(submissionRepo instanceof InMemorySubmissionRepository);

        QualityEvaluatorRegistry registry = ctx.getBean(QualityEvaluatorRegistry.class);
        assertTrue(registry.contains("majority"));
        assertTrue(registry.contains("truth-discovery"));
        assertTrue(registry.contains("outlier-mean"));

        QualityFeedbackService feedbackService = ctx.getBean(QualityFeedbackService.class);
        CredibilityBasedIncentive kernelIncentive = kernel.getSystemResourceCollection()
                .getResourceHandler(CredibilityBasedIncentiveImpl.class)
                .getResource();
        assertSame(submissionRepo, feedbackService.getSubmissionRepository());
        assertSame(registry, feedbackService.getEvaluatorRegistry());
        assertSame(kernelIncentive, feedbackService.getCredibilityIncentive());
        assertSame(eventBus, feedbackService.getEventBus());
        assertEquals(0.7, feedbackService.getGoodThreshold(), 1e-9);
        assertEquals(0.4, feedbackService.getBadThreshold(), 1e-9);

        SensorPipelineService sensorPipeline = ctx.getBean(SensorPipelineService.class);
        assertSame(kernel.getSensorManager(), sensorPipeline.getSensorManager());
        assertSame(submissionRepo, sensorPipeline.getSubmissionRepository());
    }

    @Test
    void propertyOverridesSelectSpiAlgorithmWireJsonRepositoriesAndEnableEventLogging(@TempDir Path tempDir) {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("crowdos.default-algorithm", "STCorrelatedMTA");
        props.put("crowdos.storage-type", "JSON");
        props.put("crowdos.storage-dir", tempDir.toString());
        props.put("crowdos.good-quality-threshold", "0.8");
        props.put("crowdos.bad-quality-threshold", "0.3");
        props.put("crowdos.enable-event-logging", "true");

        AnnotationConfigApplicationContext ctx = startContext(props, AutoConfiguredApp.class);

        CrowdKernel kernel = ctx.getBean(CrowdKernel.class);
        assertTrue(kernel.isInitialed());
        assertEquals("STCorrelatedMTA", kernel.getActiveAlgorithm());

        AlgorithmCatalog catalog = ctx.getBean(AlgorithmCatalog.class);
        assertEquals("STCorrelatedMTA", catalog.getActiveAlgorithm());
        assertTrue(catalog.get("STCorrelatedMTA").isActive());

        TaskRepository taskRepo = ctx.getBean(TaskRepository.class);
        ParticipantRepository participantRepo = ctx.getBean(ParticipantRepository.class);
        SubmissionRepository submissionRepo = ctx.getBean(SubmissionRepository.class);
        assertTrue(taskRepo instanceof JsonFileTaskRepository);
        assertTrue(participantRepo instanceof JsonFileParticipantRepository);
        assertTrue(submissionRepo instanceof JsonFileSubmissionRepository);

        taskRepo.save(new TaskRecord("task-json-1", "READY"));
        participantRepo.save(new ParticipantRecord("worker-json-1", "AVAILABLE"));
        submissionRepo.save(TaskSubmission.numeric("task-json-1", "worker-json-1", 42.5, 1000L));

        assertTrue(Files.exists(tempDir.resolve(JsonFileTaskRepository.DEFAULT_FILE_NAME)));
        assertTrue(Files.exists(tempDir.resolve(JsonFileParticipantRepository.DEFAULT_FILE_NAME)));
        assertTrue(Files.exists(tempDir.resolve(JsonFileSubmissionRepository.DEFAULT_FILE_NAME)));

        // Reload fresh repositories from disk to prove real JSON persistence
        JsonFileTaskRepository reloadedTasks = new JsonFileTaskRepository(tempDir);
        JsonFileParticipantRepository reloadedParticipants = new JsonFileParticipantRepository(tempDir);
        JsonFileSubmissionRepository reloadedSubmissions = new JsonFileSubmissionRepository(tempDir);
        assertTrue(reloadedTasks.findById("task-json-1").isPresent());
        assertTrue(reloadedParticipants.findById("worker-json-1").isPresent());
        assertEquals(1, reloadedSubmissions.findByTaskId("task-json-1").size());
        assertEquals(42.5, reloadedSubmissions.findByTaskId("task-json-1").get(0).getNumericValue(), 1e-9);

        // Verify SLF4J event listener and quality feedback wiring
        KernelEventBus eventBus = ctx.getBean(KernelEventBus.class);
        assertEquals(1, eventBus.getGlobalListenerCount());
        List<KernelEvent> captured = new ArrayList<>();
        eventBus.subscribe(captured::add);

        QualityFeedbackService feedbackService = ctx.getBean(QualityFeedbackService.class);
        assertEquals(0.8, feedbackService.getGoodThreshold(), 1e-9);
        assertEquals(0.3, feedbackService.getBadThreshold(), 1e-9);

        SimpleParticipant good1 = new SimpleParticipant();
        SimpleParticipant good2 = new SimpleParticipant();
        SimpleParticipant good3 = new SimpleParticipant();
        SimpleParticipant bad = new SimpleParticipant();
        feedbackService.registerParticipant("w1", good1);
        feedbackService.registerParticipant("w2", good2);
        feedbackService.registerParticipant("w3", good3);
        feedbackService.registerParticipant("w-bad", bad);

        feedbackService.recordSubmission(TaskSubmission.categorical("task-tro", "w1", "sunny", 1001L));
        feedbackService.recordSubmission(TaskSubmission.categorical("task-tro", "w2", "sunny", 1002L));
        feedbackService.recordSubmission(TaskSubmission.categorical("task-tro", "w3", "sunny", 1003L));
        feedbackService.recordSubmission(TaskSubmission.categorical("task-tro", "w-bad", "storm", 1004L));

        QualityReport report = feedbackService.evaluateAndUpdateCredibility("task-tro", "majority");
        assertEquals("sunny", report.getAggregatedCategoryTruth());
        CredibilityBasedIncentive kernelIncentive = kernel.getSystemResourceCollection()
                .getResourceHandler(CredibilityBasedIncentiveImpl.class)
                .getResource();
        assertTrue(kernelIncentive.getCredibility(good1) > 0);
        assertTrue(kernelIncentive.isTrustedParticipant(good1));
        assertTrue(kernelIncentive.getCredibility(bad) < 0);

        boolean sawQualityEvent = false;
        for (KernelEvent event : captured) {
            if (event.getType() == KernelEventType.QUALITY_EVALUATED) {
                sawQualityEvent = true;
                break;
            }
        }
        assertTrue(sawQualityEvent, "QualityFeedbackService should publish QUALITY_EVALUATED to KernelEventBus");
    }

    @Test
    void unknownDefaultAlgorithmFallsBackGracefullyWithoutFailingStartup() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("crowdos.default-algorithm", "NonExistentPaperAlgo");

        AnnotationConfigApplicationContext ctx = startContext(props, AutoConfiguredApp.class);

        CrowdKernel kernel = ctx.getBean(CrowdKernel.class);
        assertTrue(kernel.isInitialed());
        assertEquals("DefaultAlgo", kernel.getActiveAlgorithm());
    }

    @Test
    void autoInitializeKernelFalseLeavesKernelUninitializedCleanly() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("crowdos.auto-initialize-kernel", "false");

        AnnotationConfigApplicationContext ctx = startContext(props, AutoConfiguredApp.class);

        CrowdKernel kernel = ctx.getBean(CrowdKernel.class);
        assertFalse(kernel.isInitialed());
        assertTrue(ctx.getBeansOfType(KernelEventBus.class).isEmpty());
        assertTrue(ctx.getBeansOfType(AlgorithmCatalog.class).isEmpty());
        assertNotNull(ctx.getBean(TaskRepository.class));
        assertNotNull(ctx.getBean(QualityEvaluatorRegistry.class));
        assertNotNull(ctx.getBean(QualityFeedbackService.class));
        assertNotNull(ctx.getBean(SensorPipelineService.class));
    }

    @Test
    void conditionalOnMissingBeanAllowsCustomTaskRepositoryOverride() {
        AnnotationConfigApplicationContext ctx = startContext(
                Collections.<String, Object>emptyMap(),
                CustomTaskRepositoryConfig.class
        );

        TaskRepository repo = ctx.getBean(TaskRepository.class);
        assertTrue(repo instanceof CustomTaskRepository);
        assertSame(ctx.getBean("customTaskRepository"), repo);

        // Other repositories remain auto-configured defaults
        assertTrue(ctx.getBean(ParticipantRepository.class) instanceof InMemoryParticipantRepository);
        assertTrue(ctx.getBean(SubmissionRepository.class) instanceof InMemorySubmissionRepository);
    }

    @Test
    void conditionalOnMissingBeanAllowsCustomCrowdKernelOverride() {
        AnnotationConfigApplicationContext ctx = startContext(
                Collections.<String, Object>emptyMap(),
                CustomKernelConfig.class
        );

        CrowdKernel kernel = ctx.getBean(CrowdKernel.class);
        assertSame(ctx.getBean("customCrowdKernel"), kernel);
        assertEquals("T_Most", kernel.getActiveAlgorithm());

        AlgorithmCatalog catalog = ctx.getBean(AlgorithmCatalog.class);
        assertEquals("T_Most", catalog.getActiveAlgorithm());
    }

    @Test
    void servletWebApplicationContextAutoConfiguresAlgorithmController() {
        AnnotationConfigServletWebApplicationContext webCtx = new AnnotationConfigServletWebApplicationContext();
        try {
            webCtx.register(AutoConfiguredApp.class);
            webCtx.refresh();

            AlgorithmController controller = webCtx.getBean(AlgorithmController.class);
            assertNotNull(controller);

            ResponseEntity<AlgorithmListResponse> response = controller.listAlgorithms(true);
            assertEquals(200, response.getStatusCode().value());
            assertNotNull(response.getBody());
            assertTrue(response.getBody().getPaperAlgorithmCount() >= 6);
        } finally {
            webCtx.close();
        }
    }

    @Test
    void directRegistrationAndLowercaseJsonStorageBridgeSensorPipelineToKernelAndDisk(@TempDir Path tempDir) {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("crowdos.storage-type", "json");
        props.put("crowdos.storage-dir", tempDir.toString());

        AnnotationConfigApplicationContext ctx = startContext(props, CrowdOSAutoConfiguration.class);

        CrowdKernel kernel = ctx.getBean(CrowdKernel.class);
        SubmissionRepository submissionRepo = ctx.getBean(SubmissionRepository.class);
        SensorPipelineService sensorPipeline = ctx.getBean(SensorPipelineService.class);
        assertTrue(submissionRepo instanceof JsonFileSubmissionRepository);

        sensorPipeline.bindTask("dev-1", "temperature", "task-sensor-1");
        sensorPipeline.ingest(new SensorData("dev-1", "temperature", 23.5f, 5000L));

        assertEquals(1, kernel.getSensorManager().getSensorData("dev-1").size());
        assertEquals(1, submissionRepo.findByTaskId("task-sensor-1").size());

        JsonFileSubmissionRepository reloaded = new JsonFileSubmissionRepository(tempDir);
        assertEquals(1, reloaded.findByTaskId("task-sensor-1").size());
        assertEquals(23.5, reloaded.findByTaskId("task-sensor-1").get(0).getNumericValue(), 1e-4);
    }

    @Test
    void optionalModulesBackOffCleanlyWhenAaaSAndDataServiceAreAbsentFromClasspath() {
        ClassLoader parent = CrowdOSAutoConfiguration.class.getClassLoader();
        ClassLoader kernelOnlyClassLoader = new ClassLoader(parent) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("cn.crowdos.aaas.") || name.startsWith("cn.crowdos.dataservice.")) {
                    throw new ClassNotFoundException(name);
                }
                return super.loadClass(name, resolve);
            }
        };

        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        ctx.setClassLoader(kernelOnlyClassLoader);
        ctx.register(AutoConfiguredApp.class);
        ctx.refresh();
        this.context = ctx;

        assertNotNull(ctx.getBean(CrowdKernel.class));
        assertTrue(ctx.getBean(CrowdKernel.class).isInitialed());
        assertNotNull(ctx.getBean(KernelEventBus.class));
        assertFalse(ctx.containsBean("algorithmCatalog"));
        assertFalse(ctx.containsBean("algorithmController"));
        assertFalse(ctx.containsBean("taskRepository"));
        assertFalse(ctx.containsBean("participantRepository"));
        assertFalse(ctx.containsBean("submissionRepository"));
        assertFalse(ctx.containsBean("qualityEvaluatorRegistry"));
        assertFalse(ctx.containsBean("qualityFeedbackService"));
        assertFalse(ctx.containsBean("sensorPipelineService"));
    }

    @Configuration
    @ImportAutoConfiguration(CrowdOSAutoConfiguration.class)
    static class AutoConfiguredApp {
    }

    @Configuration
    @ImportAutoConfiguration(CrowdOSAutoConfiguration.class)
    static class CustomTaskRepositoryConfig {

        @Bean
        TaskRepository customTaskRepository() {
            return new CustomTaskRepository();
        }
    }

    @Configuration
    @ImportAutoConfiguration(CrowdOSAutoConfiguration.class)
    static class CustomKernelConfig {

        @Bean
        CrowdKernel customCrowdKernel() {
            CrowdKernel kernel = Kernel.getKernel();
            if (!kernel.isInitialed()) {
                kernel.initial();
            }
            kernel.algoSelect("T_Most");
            return kernel;
        }
    }

    static final class CustomTaskRepository implements TaskRepository {

        private final Map<String, TaskRecord> store = new LinkedHashMap<>();

        @Override
        public TaskRecord save(TaskRecord record) {
            store.put(record.getTaskId(), record);
            return record;
        }

        @Override
        public Optional<TaskRecord> findById(String taskId) {
            return Optional.ofNullable(store.get(taskId));
        }

        @Override
        public List<TaskRecord> findAll() {
            return new ArrayList<>(store.values());
        }

        @Override
        public boolean deleteById(String taskId) {
            return store.remove(taskId) != null;
        }

        @Override
        public long count() {
            return store.size();
        }
    }
}
