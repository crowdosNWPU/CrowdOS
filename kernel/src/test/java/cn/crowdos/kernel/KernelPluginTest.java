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
package cn.crowdos.kernel;

import cn.crowdos.kernel.algorithms.AlgoFactory;
import cn.crowdos.kernel.algorithms.AlgoFactoryAdapter;
import cn.crowdos.kernel.algorithms.SpiTestAlgoProvider;
import cn.crowdos.kernel.algorithms.TaskAssignmentAlgo;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.POIConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.SimpleParticipant;
import cn.crowdos.kernel.resource.SimpleTask;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.sensor.SensorData;
import cn.crowdos.kernel.system.resource.ParticipantPool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class KernelPluginTest {

    private CrowdKernel kernel;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @Test
    void testBuiltInAndSpiAlgorithmsAreRegisteredAutomatically() {
        Set<String> algorithms = kernel.getRegisteredAlgorithms();
        assertTrue(algorithms.contains("DefaultAlgo"));
        assertTrue(algorithms.contains("PTMost"));
        assertTrue(algorithms.contains("T_Most"));
        assertTrue(algorithms.contains("T_Random"));
        assertTrue(algorithms.contains("GGA_I"));
        assertTrue(algorithms.contains(SpiTestAlgoProvider.ALGO_NAME));
        assertEquals("DefaultAlgo", kernel.getActiveAlgorithm());
    }

    @Test
    void testSpiAlgorithmCanBeSelectedAndExecuted() {
        SimpleParticipant p1 = new SimpleParticipant(new Coordinate(1, 1));
        SimpleParticipant p2 = new SimpleParticipant(new Coordinate(2, 2));
        kernel.registerParticipant(p1);
        kernel.registerParticipant(p2);

        Task task = new SimpleTask(
                Collections.singletonList(new POIConstraint(new Coordinate(0, 0), 10.0)),
                Task.TaskDistributionType.ASSIGNMENT
        );
        kernel.submitTask(task);

        kernel.algoSelect(SpiTestAlgoProvider.ALGO_NAME);
        assertEquals(SpiTestAlgoProvider.ALGO_NAME, kernel.getActiveAlgorithm());
        assertEquals(Collections.singletonList(p1), kernel.getTaskAssignmentScheme(task));
    }

    @Test
    void testDynamicRegisterAlgoFactoryAndSwitch() {
        SimpleParticipant p1 = new SimpleParticipant(new Coordinate(1, 1));
        SimpleParticipant p2 = new SimpleParticipant(new Coordinate(2, 2));
        kernel.registerParticipant(p1);
        kernel.registerParticipant(p2);

        AlgoFactory reverseFactory = new AlgoFactoryAdapter(kernel.getSystemResourceCollection()) {
            @Override
            public TaskAssignmentAlgo getTaskAssignmentAlgo() {
                return task -> {
                    ParticipantPool pool = resourceCollection
                            .getResourceHandler(ParticipantPool.class)
                            .getResourceView();
                    List<Participant> result = new ArrayList<>();
                    for (Participant p : pool) {
                        if (p.available() && task.canAssignTo(p)) {
                            result.add(p);
                        }
                    }
                    Collections.reverse(result);
                    return result;
                };
            }
        };

        kernel.registerAlgoFactory("ReverseAlgo", reverseFactory);
        assertTrue(kernel.getRegisteredAlgorithms().contains("ReverseAlgo"));

        kernel.algoSelect("ReverseAlgo");
        assertEquals("ReverseAlgo", kernel.getActiveAlgorithm());

        Task task = new SimpleTask(
                Collections.singletonList(new POIConstraint(new Coordinate(0, 0), 10.0)),
                Task.TaskDistributionType.ASSIGNMENT
        );
        List<Participant> assigned = kernel.getTaskAssignmentScheme(task);
        assertEquals(2, assigned.size());
        assertEquals(p2, assigned.get(0));
        assertEquals(p1, assigned.get(1));
    }

    @Test
    void testInvalidAlgorithmRegistrationOrSelectionThrowsIllegalArgument() {
        assertThrows(IllegalArgumentException.class, () -> kernel.algoSelect("NonExistentAlgo"));
        assertThrows(IllegalArgumentException.class, () -> kernel.registerAlgoFactory("   ", new AlgoFactoryAdapter(kernel.getSystemResourceCollection())));
        assertThrows(IllegalArgumentException.class, () -> kernel.registerAlgoFactory("NullFactory", null));
    }

    @Test
    void testSensorManagerInitializedAndAccessibleWithoutNpe() {
        assertNotNull(kernel.getSensorManager());
        SensorData sample = new SensorData("dev-1", "noise", 42.5f, System.currentTimeMillis());
        kernel.getSensorManager().storeSensorData("dev-1", sample);
        List<SensorData> stored = kernel.getSensorManager().getSensorData("dev-1");
        assertEquals(1, stored.size());
        assertEquals(sample, stored.get(0));
    }

    @Test
    void testAbstractTaskExecuteHandlesInterruptSafelyWithOrWithoutManager() {
        AtomicBoolean interruptedHandled = new AtomicBoolean(false);
        AtomicBoolean performed = new AtomicBoolean(false);

        SimpleTask interruptibleTask = new SimpleTask(Collections.emptyList(), Task.TaskDistributionType.ASSIGNMENT) {
            @Override
            public boolean isCompleted() {
                return performed.get();
            }

            @Override
            public void performTask() {
                performed.set(true);
            }

            @Override
            public void handleInterrupt() {
                interruptedHandled.set(true);
            }
        };

        // Without InterruptManager bound: should execute cleanly without NPE
        assertDoesNotThrow(interruptibleTask::execute);
        assertTrue(performed.get());
        assertFalse(interruptedHandled.get());

        // With InterruptManager bound and interrupt requested: should trigger handleInterrupt
        performed.set(false);
        InterruptManager manager = kernel.getInterruptManager();
        interruptibleTask.setInterruptManager(manager);
        manager.requestInterrupt(String.valueOf(interruptibleTask.getTaskId()));
        interruptibleTask.execute();
        assertTrue(interruptedHandled.get());
        assertFalse(performed.get());
    }
}
