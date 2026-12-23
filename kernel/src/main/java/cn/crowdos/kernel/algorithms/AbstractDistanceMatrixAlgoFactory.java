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
package cn.crowdos.kernel.algorithms;

import cn.crowdos.kernel.constraint.Condition;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.POIConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.system.SystemResourceCollection;
import cn.crowdos.kernel.system.SystemResourceHandler;
import cn.crowdos.kernel.system.resource.ParticipantPool;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Base factory for spatial task-assignment algorithms operating on worker-task and task-task distance matrices.
 *
 * <p>Handles {@link POIConstraint} extraction, candidate filtering, distance-matrix construction,
 * feasibility capacity computation, and mapping solver indices back to {@link Participant} lists.</p>
 */
public abstract class AbstractDistanceMatrixAlgoFactory extends AlgoFactoryAdapter {

    protected AbstractDistanceMatrixAlgoFactory(SystemResourceCollection resourceCollection) {
        super(resourceCollection);
    }

    /**
     * Solve the worker-to-task assignment problem.
     *
     * @param workerNum          number of eligible candidate workers (&gt; 0)
     * @param taskNum            number of tasks (&gt; 0)
     * @param distanceMatrix     worker-to-task Euclidean distance matrix ({@code workerNum x taskNum})
     * @param taskDistanceMatrix task-to-task Euclidean distance matrix ({@code taskNum x taskNum})
     * @param p                  required number of workers per task
     * @param q                  maximum number of tasks per worker
     * @return map of {@code workerIndex -> assigned task indices}
     */
    protected abstract Map<Integer, List<Integer>> solve(
            int workerNum,
            int taskNum,
            double[][] distanceMatrix,
            double[][] taskDistanceMatrix,
            int[] p,
            int q
    );

    @Override
    public TaskAssignmentAlgo getTaskAssignmentAlgo() {
        return new TaskAssignmentAlgo() {
            @Override
            public List<List<Participant>> getAssignmentScheme(ArrayList<Task> tasks) {
                if (tasks == null || tasks.isEmpty()) {
                    return Collections.emptyList();
                }

                SystemResourceHandler<ParticipantPool> poolHandler =
                        resourceCollection.getResourceHandler(ParticipantPool.class);
                if (poolHandler == null) {
                    throw new IllegalStateException("ParticipantPool is not registered in SystemResourceCollection");
                }
                ParticipantPool participants = poolHandler.getResourceView();

                List<Coordinate> taskLocations = new ArrayList<>(tasks.size());
                for (Task task : tasks) {
                    Coordinate location = extractSinglePoiLocation(task);
                    if (location == null) {
                        return null;
                    }
                    taskLocations.add(location);
                }

                List<Participant> candidates = new ArrayList<>();
                List<Coordinate> candidateLocations = new ArrayList<>();
                for (Participant participant : participants) {
                    if (!participant.available()) {
                        continue;
                    }
                    Condition ability = participant.getAbility(Coordinate.class);
                    if (!(ability instanceof Coordinate)) {
                        continue;
                    }
                    for (Task task : tasks) {
                        if (task.canAssignTo(participant)) {
                            candidates.add(participant);
                            candidateLocations.add((Coordinate) ability);
                            break;
                        }
                    }
                }

                int taskNum = tasks.size();
                int workerNum = candidates.size();
                if (workerNum == 0) {
                    List<List<Participant>> emptyScheme = new ArrayList<>(taskNum);
                    for (int i = 0; i < taskNum; i++) {
                        emptyScheme.add(new ArrayList<>());
                    }
                    return emptyScheme;
                }

                double[][] distanceMatrix = new double[workerNum][taskNum];
                for (int i = 0; i < workerNum; i++) {
                    for (int j = 0; j < taskNum; j++) {
                        distanceMatrix[i][j] = candidateLocations.get(i).distanceTo(taskLocations.get(j));
                    }
                }

                double[][] taskDistanceMatrix = new double[taskNum][taskNum];
                for (int i = 0; i < taskNum; i++) {
                    for (int j = 0; j < taskNum; j++) {
                        taskDistanceMatrix[i][j] = taskLocations.get(i).distanceTo(taskLocations.get(j));
                    }
                }

                int[] p = new int[taskNum];
                for (int i = 0; i < taskNum; i++) {
                    p[i] = 1;
                }
                int q = Math.max(1, (taskNum + workerNum - 1) / workerNum);

                Map<Integer, List<Integer>> assignMap = solve(
                        workerNum, taskNum, distanceMatrix, taskDistanceMatrix, p, q
                );

                List<List<Participant>> assignmentScheme = new ArrayList<>(taskNum);
                for (int i = 0; i < taskNum; i++) {
                    assignmentScheme.add(new ArrayList<>());
                }
                if (assignMap != null) {
                    for (Map.Entry<Integer, List<Integer>> entry : assignMap.entrySet()) {
                        int workerIndex = entry.getKey();
                        List<Integer> assignedTasks = entry.getValue();
                        if (workerIndex < 0 || workerIndex >= workerNum || assignedTasks == null) {
                            continue;
                        }
                        Participant participant = candidates.get(workerIndex);
                        for (Integer taskIdx : assignedTasks) {
                            if (taskIdx != null && taskIdx >= 0 && taskIdx < taskNum) {
                                assignmentScheme.get(taskIdx).add(participant);
                            }
                        }
                    }
                }
                return assignmentScheme;
            }

            @Override
            public List<Participant> getAssignmentScheme(Task task) {
                if (task == null) {
                    return Collections.emptyList();
                }
                ArrayList<Task> singleTaskList = new ArrayList<>(1);
                singleTaskList.add(task);
                List<List<Participant>> scheme = getAssignmentScheme(singleTaskList);
                if (scheme == null) {
                    return null;
                }
                return scheme.isEmpty() ? Collections.emptyList() : scheme.get(0);
            }
        };
    }

    private Coordinate extractSinglePoiLocation(Task task) {
        if (task == null || task.constraints() == null) {
            return null;
        }
        List<Constraint> poiConstraints = task.constraints().stream()
                .filter(constraint -> constraint instanceof POIConstraint)
                .collect(Collectors.toList());
        if (poiConstraints.size() != 1) {
            return null;
        }
        return ((POIConstraint) poiConstraints.get(0)).getLocation();
    }
}
