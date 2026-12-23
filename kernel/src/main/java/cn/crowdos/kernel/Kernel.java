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

import cn.crowdos.kernel.Incentive.CredibilityBasedIncentive;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentiveImpl;
import cn.crowdos.kernel.algorithms.*;
import cn.crowdos.kernel.event.KernelEventBus;
import cn.crowdos.kernel.event.KernelEventType;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.sensor.SensorData;
import cn.crowdos.kernel.sensor.SensorManager;
import cn.crowdos.kernel.system.DuplicateResourceNameException;
import cn.crowdos.kernel.system.SystemResourceCollection;
import cn.crowdos.kernel.system.SystemResourceHandler;
import cn.crowdos.kernel.system.resource.*;
import cn.crowdos.kernel.resource.Task;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.*;

public class Kernel implements CrowdKernel {

    private boolean initialed = false;
    private static CrowdKernel kernel;
    private InterruptManager interruptManager = new InterruptManager();
    private SensorManager sensorManager;
    private KernelEventBus eventBus = new KernelEventBus();
    private Map<String, AlgorithmMetadata> algorithmMetadataMap = new LinkedHashMap<>();


    private SystemResourceCollection systemResourceCollection;

    private Kernel(){}

    /**
     *  If the kernel is not initialized, throw an exception when calling any method except `initial` and `isInitialed`
     *
     * @return A proxy object that wraps the kernel object.
     */
    public static CrowdKernel getKernel(){
        if (kernel != null) return kernel;
        Kernel crowdKernel = new Kernel();
        kernel = (CrowdKernel) Proxy.newProxyInstance(
                crowdKernel.getClass().getClassLoader(),
                crowdKernel.getClass().getInterfaces(),
                new InvocationHandler() {
                    final Set<String> checkedMethod;
                    {
                        checkedMethod = new HashSet<>();
                        Class<CrowdKernel> crowdKernelClass = CrowdKernel.class;
                        for (Method method : crowdKernelClass.getMethods()) {
                            String name = method.getName();
                            if (!name.equals("initial") && !name.equals("isInitialed")) {
                                checkedMethod.add(name);
                            }
                        }
                    }
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                        if (checkedMethod.contains(method.getName()) && !crowdKernel.isInitialed())
                            throw new UninitializedKernelException();
                        try {
                            return method.invoke(crowdKernel, args);
                        } catch (InvocationTargetException e) {
                            throw e.getTargetException();
                        }
                    }
                }
        );
        return kernel;
    }
    /**
     * This function returns the version of the CrowdOS CrowdKernel.
     *
     * @return The version of the CrowdOS kernel.
     */
    public static String version(){
        return "CrowdOS CrowdKernel v1.0";
    }

    /**
     *  The shutdown function sets the kernel to null
     */
    public static void shutdown() {
        kernel = null;
    }


    // CrowdKernel APIs

    @Override
    public boolean isInitialed(){
        return initialed;
    }
    @Override
    public void initial(Object...args){
        systemResourceCollection = new SystemResourceCollection();
        sensorManager = new SensorManager();
        eventBus = new KernelEventBus();
        algorithmMetadataMap = new LinkedHashMap<>();
        try {
            systemResourceCollection.register(new TaskPool());
            systemResourceCollection.register(new ParticipantPool());
            registerBuiltInAlgo("DefaultAlgo", new AlgoFactoryAdapter(systemResourceCollection));
            systemResourceCollection.register(new Scheduler(systemResourceCollection));
            systemResourceCollection.register(new MissionHistory());
            systemResourceCollection.register(new CredibilityBasedIncentiveImpl());
            registerBuiltInAlgo("PTMost", new PTMostFactory(systemResourceCollection));
            registerBuiltInAlgo("T_Most", new T_MostFactory(systemResourceCollection));
            registerBuiltInAlgo("T_Random", new T_RandomFactory(systemResourceCollection));
            registerBuiltInAlgo("GGA_I", new GGA_IFactory(systemResourceCollection));
        } catch (DuplicateResourceNameException e) {
            throw new RuntimeException(e);
        }
        loadSpiAlgorithms();
        initialed = true;
    }

    private void registerBuiltInAlgo(String name, AlgoFactory factory) throws DuplicateResourceNameException {
        systemResourceCollection.register(new AlgoContainer(factory), name);
        synchronized (algorithmMetadataMap) {
            algorithmMetadataMap.put(name, AlgorithmMetadata.resolve(name, factory.getClass()));
        }
    }

    private void loadSpiAlgorithms() {
        ServiceLoader<AlgoFactoryProvider> loader = ServiceLoader.load(AlgoFactoryProvider.class);
        for (AlgoFactoryProvider provider : loader) {
            String name = provider.getName();
            if (name == null || name.trim().isEmpty()) {
                continue;
            }
            AlgoFactory factory = provider.create(systemResourceCollection);
            if (factory != null) {
                String trimmedName = name.trim();
                systemResourceCollection.registerOrReplace(new AlgoContainer(factory), trimmedName);
                AlgorithmMetadata metadata = AlgorithmMetadata.resolve(
                        trimmedName, factory.getClass(), provider.getClass()
                );
                synchronized (algorithmMetadataMap) {
                    algorithmMetadataMap.put(trimmedName, metadata);
                }
            }
        }
    }

    /**
     * The algoSelect function is used to select the algorithm that will be used by the scheduler.
     * Supports built-in algorithms ("DefaultAlgo", "PTMost", "T_Most", "T_Random", "GGA_I")
     * as well as any custom algorithms registered via {@link #registerAlgoFactory(String, AlgoFactory)}
     * or {@link AlgoFactoryProvider} SPI.
     *
     * @param name Registered algorithm name.
     */
    @Override
    public void algoSelect(String name){
        if (name == null || !systemResourceCollection.contains(AlgoContainer.class, name)) {
            throw new IllegalArgumentException(
                    "Unknown algorithm '" + name + "'. Registered algorithms: " + getRegisteredAlgorithms()
            );
        }
        Scheduler resource = systemResourceCollection.getResourceHandler(Scheduler.class).getResource();
        resource.setAlgoFactory(name);
    }

    @Override
    public void registerAlgoFactory(String name, AlgoFactory factory) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Algorithm name must not be null or blank");
        }
        if (factory == null) {
            throw new IllegalArgumentException("AlgoFactory must not be null");
        }
        String trimmedName = name.trim();
        systemResourceCollection.registerOrReplace(new AlgoContainer(factory), trimmedName);
        synchronized (algorithmMetadataMap) {
            algorithmMetadataMap.put(trimmedName, AlgorithmMetadata.resolve(trimmedName, factory.getClass()));
        }
    }

    @Override
    public Set<String> getRegisteredAlgorithms() {
        return systemResourceCollection.getResourceNames(AlgoContainer.class);
    }

    @Override
    public String getActiveAlgorithm() {
        Scheduler resource = systemResourceCollection.getResourceHandler(Scheduler.class).getResource();
        return resource.getActiveAlgoName();
    }

    @Override
    public AlgorithmMetadata getAlgorithmMetadata(String name) {
        if (name == null) {
            return null;
        }
        String trimmed = name.trim();
        synchronized (algorithmMetadataMap) {
            AlgorithmMetadata metadata = algorithmMetadataMap.get(trimmed);
            if (metadata != null) {
                return metadata;
            }
        }
        SystemResourceHandler<AlgoFactory> handler =
                systemResourceCollection.getResourceHandler(AlgoContainer.class, trimmed);
        if (handler == null || handler.getResource() == null) {
            return null;
        }
        AlgorithmMetadata resolved = AlgorithmMetadata.resolve(trimmed, handler.getResource().getClass());
        synchronized (algorithmMetadataMap) {
            algorithmMetadataMap.put(trimmed, resolved);
        }
        return resolved;
    }

    @Override
    public Map<String, AlgorithmMetadata> getAllAlgorithmMetadata() {
        Map<String, AlgorithmMetadata> result = new LinkedHashMap<>();
        for (String name : getRegisteredAlgorithms()) {
            AlgorithmMetadata metadata = getAlgorithmMetadata(name);
            if (metadata != null) {
                result.put(name, metadata);
            }
        }
        return Collections.unmodifiableMap(result);
    }

    @Override
    public void initial(){
        initial((Object) null);
    }

    @Override
    public SystemResourceCollection getSystemResourceCollection() {
        return systemResourceCollection;
    }
    @Override
    public boolean submitTask(Task task){
        TaskPool resource = systemResourceCollection.getResourceHandler(TaskPool.class).getResource();
        resource.add(task);
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put("task", task);
        eventBus.publish(KernelEventType.TASK_SUBMITTED, task, attrs);
        return true;
    }
    @Override
    public boolean registerParticipant(Participant participant) {
        ParticipantPool resource = systemResourceCollection.getResourceHandler(ParticipantPool.class).getResource();
        resource.add(participant);
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put("participant", participant);
        eventBus.publish(KernelEventType.PARTICIPANT_REGISTERED, participant, attrs);
        return true;
    }

    @Override
    public List<Task> getTasks(){
        TaskPool resource = systemResourceCollection.getResourceHandler(TaskPool.class).getResource();
        return new ArrayList<>(resource);
    }
    @Override
    public List<Participant> getTaskAssignmentScheme(Task task){
        Scheduler resource = systemResourceCollection.getResourceHandler(Scheduler.class).getResource();
        List<Participant> assigned = resource.taskAssignment(task);
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put("task", task);
        attrs.put("participants", assigned == null
                ? Collections.<Participant>emptyList()
                : Collections.unmodifiableList(new ArrayList<>(assigned)));
        attrs.put("algorithm", resource.getActiveAlgoName());
        eventBus.publish(KernelEventType.TASK_ASSIGNED, task, attrs);
        return assigned;
    }
    @Override
    public Map<Participant, Double> getTaskIncentiveAssignmentScheme(Task task , Double rewards){
        if (task == null || rewards == null) {
            return Collections.emptyMap();
        }
        MissionHistory resource = systemResourceCollection.getResourceHandler(MissionHistory.class).getResource();
        CredibilityBasedIncentive credibility = systemResourceCollection.getResourceHandler(CredibilityBasedIncentiveImpl.class).getResource();

        List<Mission> missions = resource.getMissionsByTask(task);
        if (missions == null || missions.isEmpty()) {
            return Collections.emptyMap();
        }
        Mission firstMission = missions.get(0);
        Participant firstSubmitParticipant = firstMission.getFirstSubmitParticipant();
        if (firstSubmitParticipant == null) {
            return Collections.emptyMap();
        }
        List<Participant> participants = firstMission.getParticipants();

        credibility.allocateRewards(rewards, task, firstSubmitParticipant, participants);
        Map<Participant, Double> allocation = credibility.IncentiveAssignment();
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put("task", task);
        attrs.put("totalRewards", rewards);
        attrs.put("firstSubmitParticipant", firstSubmitParticipant);
        attrs.put("allocations", allocation == null
                ? Collections.<Participant, Double>emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(allocation)));
        eventBus.publish(KernelEventType.REWARD_ALLOCATED, task, attrs);
        return allocation;
    }

    /**
     * The getTaskAssignmentScheme function is used to assign tasks to participants.
     * The function takes in a list of tasks and returns a list of participant lists, where each sublist
     * contains the participants assigned to that task.
     * @param tasks Pass the tasks to be assigned to the scheduler
     * @return A list of participant lists.
     */
    @Override
    public List<List<Participant>> getTaskAssignmentScheme(ArrayList<Task> tasks){
        Scheduler resource = systemResourceCollection.getResourceHandler(Scheduler.class).getResource();
        List<List<Participant>> assignments = resource.taskAssignment(tasks);
        if (tasks != null && assignments != null) {
            String activeAlgo = resource.getActiveAlgoName();
            int count = Math.min(tasks.size(), assignments.size());
            for (int i = 0; i < count; i++) {
                Task task = tasks.get(i);
                List<Participant> assigned = assignments.get(i);
                Map<String, Object> attrs = new LinkedHashMap<>();
                attrs.put("task", task);
                attrs.put("participants", assigned == null
                        ? Collections.<Participant>emptyList()
                        : Collections.unmodifiableList(new ArrayList<>(assigned)));
                attrs.put("algorithm", activeAlgo);
                eventBus.publish(KernelEventType.TASK_ASSIGNED, task, attrs);
            }
        }
        return assignments;
    }

    @Override
    public List<Participant> getTaskRecommendationScheme(Task task){
        Scheduler resource = systemResourceCollection.getResourceHandler(Scheduler.class).getResource();
        return resource.taskRecommendation(task);
    }
    /**
     * The etTaskRecommendationScheme function is used to assign tasks to participants.
     * The function takes in a list of tasks and returns a list of participant lists,where each sublist
     * contains the participants recommended to that task.
     *
     * @param tasks Pass the tasks to be recommended to the scheduler
     *
     * @return A list of participant lists.
     */
    @Override
    public List<List<Participant>> getTaskRecommendationScheme(ArrayList<Task> tasks){
        Scheduler resource = systemResourceCollection.getResourceHandler(Scheduler.class).getResource();
        return resource.taskRecommendation(tasks);
    }
    @Override
    public List<Participant> getTaskParticipantSelectionResult(Task task){
        Scheduler resource = systemResourceCollection.getResourceHandler(Scheduler.class).getResource();
        return resource.participantSelection(task);
    }
    /**
     * The getTaskParticipantSelectionResult function is used to assign tasks to participants.
     * The function takes in a list of tasks and returns a list of participant lists,where each sublist
     * contains the participants selected for that task.
     *
     * @param tasks Pass the tasks to be selected for to the scheduler
     *
     * @return A list of participant lists.
     */
    @Override
    public List<List<Participant>> getTaskParticipantSelectionResult(ArrayList<Task> tasks){
        Scheduler resource = systemResourceCollection.getResourceHandler(Scheduler.class).getResource();
        return resource.participantSelection(tasks);
    }
    @Override
    public List<Participant> getParticipants(){
        ParticipantPool resource = systemResourceCollection.getResourceHandler(ParticipantPool.class).getResource();
        return new ArrayList<>(resource);
    }

    @Override
    public InterruptManager getInterruptManager(){
        return interruptManager;
    }

    @Override
    public SensorManager getSensorManager() {
        return sensorManager;
    }

    @Override
    public KernelEventBus getEventBus() {
        return eventBus;
    }

    /**
     * 启动指定参与者设备上的传感器
     * @param deviceId 参与者的设备ID
     * @param sensorType 需要启动的传感器类型
     */
    public void startSensor(String deviceId, String sensorType) {
        if (sensorManager == null) {
            sensorManager = new SensorManager();
        }
        sensorManager.startSensorTask(deviceId, sensorType);
    }

    /**
     * 停止指定参与者设备上的传感器
     * @param deviceId 参与者的设备ID
     * @param sensorType 需要停止的传感器类型
     */
    public void stopSensor(String deviceId, String sensorType) {
        if (sensorManager == null) {
            sensorManager = new SensorManager();
        }
        sensorManager.stopSensorTask(deviceId, sensorType);
    }

    /**
     * 获取传感器数据
     * @param deviceId 参与者的设备ID
     * @return 返回该设备上采集到的传感器数据
     */
    public List<SensorData> getSensorData(String deviceId) {
        if (sensorManager == null) {
            sensorManager = new SensorManager();
        }
        return sensorManager.getSensorData(deviceId);
    }



}
