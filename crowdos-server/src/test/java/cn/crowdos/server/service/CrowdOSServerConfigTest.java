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
package cn.crowdos.server.service;

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.server.config.CrowdOSServerConfig;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.dataset.DatasetRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping;
import org.springframework.web.servlet.mvc.ParameterizableViewController;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrowdOSServerConfigTest {

    @EnableAutoConfiguration
    @ComponentScan(basePackages = {"cn.crowdos.server.config", "cn.crowdos.server.service"})
    static class ServiceStackBootstrap {
    }

    @Test
    void springContextWiresAllServerAndStarterBeansWithoutCollision(@TempDir Path tempDir) {
        Kernel.shutdown();
        ConfigurableApplicationContext context = new SpringApplicationBuilder(ServiceStackBootstrap.class)
                .web(WebApplicationType.NONE)
                .properties(
                        "crowdos.default-algorithm=DefaultAlgo",
                        "crowdos.storage-type=JSON",
                        "crowdos.storage-dir=" + tempDir.resolve("runtime").toAbsolutePath().toString(),
                        "crowdos.server.memo-file=" + tempDir.resolve("memo.json").toAbsolutePath().toString(),
                        "crowdos.enable-event-logging=false"
                )
                .run();
        try {
            assertNotNull(context.getBean(CrowdOSServerConfig.class));
            assertNotNull(context.getBean(CrowdKernel.class));
            assertNotNull(context.getBean(AlgorithmCatalog.class));
            assertNotNull(context.getBean(ObjectMapper.class));
            assertNotNull(context.getBean(BenchmarkRunner.class));
            assertNotNull(context.getBean(DatasetRegistry.class));

            LiveCrowdService liveService = context.getBean(LiveCrowdService.class);
            HybridCrowdService hybridService = context.getBean(HybridCrowdService.class);
            SseEventHub eventHub = context.getBean(SseEventHub.class);
            AgentChatService agentService = context.getBean(AgentChatService.class);

            assertNotNull(liveService);
            assertNotNull(hybridService);
            assertNotNull(eventHub);
            assertNotNull(agentService);

            assertEquals("UP", liveService.getHealth().getStatus());
            assertEquals(15, liveService.getHealth().getRegisteredAlgorithmCount());
        } finally {
            context.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void mvcConfigurerRegistersWorkerViewForwardsCorsAndBenchmarkRunner() throws Exception {
        CrowdOSServerConfig config = new CrowdOSServerConfig();

        CorsRegistry corsRegistry = new CorsRegistry();
        config.addCorsMappings(corsRegistry);
        Method getCorsConfigs = CorsRegistry.class.getDeclaredMethod("getCorsConfigurations");
        getCorsConfigs.setAccessible(true);
        Map<String, CorsConfiguration> corsMap =
                (Map<String, CorsConfiguration>) getCorsConfigs.invoke(corsRegistry);
        assertTrue(corsMap.containsKey("/api/**"));
        CorsConfiguration apiCors = corsMap.get("/api/**");
        assertNotNull(apiCors);
        assertTrue(apiCors.getAllowedMethods().contains("GET"));
        assertTrue(apiCors.getAllowedMethods().contains("POST"));
        assertTrue(apiCors.getAllowedMethods().contains("PUT"));
        assertTrue(apiCors.getAllowedMethods().contains("DELETE"));
        assertTrue(apiCors.getAllowedMethods().contains("OPTIONS"));

        StaticApplicationContext appCtx = new StaticApplicationContext();
        appCtx.refresh();
        ViewControllerRegistry viewRegistry = new ViewControllerRegistry(appCtx);
        config.addViewControllers(viewRegistry);
        Method buildMapping = ViewControllerRegistry.class.getDeclaredMethod("buildHandlerMapping");
        buildMapping.setAccessible(true);
        SimpleUrlHandlerMapping mapping = (SimpleUrlHandlerMapping) buildMapping.invoke(viewRegistry);
        assertNotNull(mapping);
        Map<String, ?> urlMap = mapping.getUrlMap();
        String[] spaRoutes = {"/", "/ops", "/ops/", "/research", "/research/", "/worker", "/worker/", "/worker.html"};
        for (String route : spaRoutes) {
            assertTrue(urlMap.containsKey(route), "Missing SPA view controller route: " + route);
            assertEquals("forward:/index.html", ((ParameterizableViewController) urlMap.get(route)).getViewName(),
                    "Expected SPA forward:/index.html for route: " + route);
        }
        appCtx.close();

        BenchmarkRunner runner = config.benchmarkRunner(new ObjectProvider<QualityEvaluatorRegistry>() {
            private final QualityEvaluatorRegistry registry = new QualityEvaluatorRegistry();

            @Override
            public QualityEvaluatorRegistry getObject(Object... args) {
                return registry;
            }

            @Override
            public QualityEvaluatorRegistry getIfAvailable() {
                return registry;
            }

            @Override
            public QualityEvaluatorRegistry getIfUnique() {
                return registry;
            }

            @Override
            public QualityEvaluatorRegistry getObject() {
                return registry;
            }
        });
        assertNotNull(runner);
        assertEquals(15, runner.discoverAlgorithms().size());
    }
}
