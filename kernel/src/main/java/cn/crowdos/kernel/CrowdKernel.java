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
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.kernel.event.KernelEventBus;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.sensor.SensorManager;
import cn.crowdos.kernel.system.SystemResourceCollection;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * CrowdOS is a ubiquitous operating system for Crowdsoucring and Mobile Crowdsensing,
 * which can deal with multiple types of crowdsourcing problems simultaneously.
 * CrowdOS kernel provide three core frameworks including Task Resolution and
 * Assignment Framework (TRAF), Integrated Resource Management (IRM), and Task Result quality Optimization (TRO).
 */
public interface CrowdKernel {
    // CrowdKernel APIs

    /**
     * It checks if the object is initialized.
     *
     * @return A boolean value.
     */
    boolean isInitialed();

    /**
     * Initial takes any number of arguments and returns the first one.
     * @param args initial args
     */
    void initial(Object...args);


    //The system provides DefaultAlgo, PTMost, T_Most, T_Random and GGA_I algorithms by default.
    //Custom algorithms can also be registered dynamically via registerAlgoFactory or Java SPI.
    void algoSelect(String name);

    /**
     * Dynamically register a custom {@link AlgoFactory} under the given name.
     *
     * @param name    non-blank algorithm identifier
     * @param factory algorithm factory instance
     */
    void registerAlgoFactory(String name, AlgoFactory factory);

    /**
     * Returns all currently registered algorithm names.
     *
     * @return unmodifiable set of algorithm names
     */
    Set<String> getRegisteredAlgorithms();

    /**
     * Returns the name of the currently active algorithm factory.
     *
     * @return active algorithm name
     */
    String getActiveAlgorithm();

    /**
     * Returns metadata (including {@link cn.crowdos.kernel.algorithms.PaperReference} details if present)
     * for the registered algorithm with the given name.
     *
     * @param name registered algorithm name
     * @return algorithm metadata, or {@code null} if not registered
     */
    AlgorithmMetadata getAlgorithmMetadata(String name);

    /**
     * Returns metadata for all currently registered algorithms, keyed by algorithm name.
     *
     * @return unmodifiable map of algorithm name to {@link AlgorithmMetadata}
     */
    Map<String, AlgorithmMetadata> getAllAlgorithmMetadata();

    /**
     * It initializes the program.
     */
    void initial();

    /**
     * Returns the collection of system resources.
     *
     * @return A collection of system resources.
     */
    SystemResourceCollection getSystemResourceCollection() ;

    boolean submitTask(Task task);

    /**
     * This function registers a participant in the system.
     *
     * @param participant The participant object to be registered.
     * @return A boolean value.
     */
    boolean registerParticipant(Participant participant);
    /**
     * This function returns a list of tasks.
     *
     * @return A list of tasks.
     */
    List<Task> getTasks();
    /**
     * Given a task, return a list of participants that are assigned to the task.
     *
     * @param task The task to be assigned.
     * @return A list of participants.
     */
    List<Participant> getTaskAssignmentScheme(Task task);

    Map<Participant, Double> getTaskIncentiveAssignmentScheme(Task task , Double rewards);

    List<List<Participant>> getTaskAssignmentScheme(ArrayList<Task> tasks);

    /**
     * Given a task, return a list of participants that are recommended to work on that task.
     *
     * @param task The task for which you want to get the recommendation scheme.
     * @return A list of participants.
     */
    List<Participant> getTaskRecommendationScheme(Task task);

    List<List<Participant>> getTaskRecommendationScheme(ArrayList<Task> tasks);

    /**
     * Get the participant selection result for the given task.
     *
     * @param task The task object that you want to get the participant selection result for.
     * @return A list of participants.
     */
    List<Participant> getTaskParticipantSelectionResult(Task task);

    List<List<Participant>> getTaskParticipantSelectionResult(ArrayList<Task> tasks);

    /**
     * Get a list of all the participants in the conversation.
     *
     * @return A list of participants.
     */
    List<Participant> getParticipants();

    InterruptManager getInterruptManager();

    /**
     * Returns the kernel sensor manager instance.
     *
     * @return sensor manager instance
     */
    SensorManager getSensorManager();

    /**
     * Returns the kernel lifecycle event bus.
     *
     * @return kernel event bus instance
     */
    KernelEventBus getEventBus();
}
