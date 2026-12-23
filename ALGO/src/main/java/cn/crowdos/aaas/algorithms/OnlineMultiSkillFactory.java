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
package cn.crowdos.aaas.algorithms;

import cn.crowdos.kernel.algorithms.AlgoFactoryAdapter;
import cn.crowdos.kernel.algorithms.PaperReference;
import cn.crowdos.kernel.algorithms.ParticipantSelectionAlgo;
import cn.crowdos.kernel.algorithms.TaskAssignmentAlgo;
import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.SkillSetConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.system.SystemResourceCollection;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Online Multi-Skill Collaborative Team Organization ({@code OnlineMultiSkill}).
 *
 * <p>Modeled on Han et al. (IEEE TMC 2023): handles online-arriving heterogeneous tasks with
 * {@link SkillSetConstraint} and multi-skilled participants carrying {@code SkillSetCondition}
 * (plus optional {@code BudgetCondition} and {@code Coordinate}). For each arriving task, selects
 * either a cost-effective single qualified participant or a minimal multi-skill collaborative team
 * assembled greedily by marginal uncovered skill gain per unit cost, with redundant-member pruning.</p>
 */
@PaperReference(
        title = "Online Organizing Large-Scale Heterogeneous Tasks and Multi-Skilled Participants in Mobile Crowdsensing",
        authors = "Lei Han, Zhiwen Yu, Zhiyong Yu, Liang Wang, Houchun Yin, Bin Guo",
        venue = "IEEE TMC",
        year = 2023,
        category = "Multi-Skill Team Organization",
        summary = "Online greedy team organizer for heterogeneous multi-skill tasks that selects either a single qualified participant or a minimal collaborative team maximizing marginal uncovered skill gain per unit cost."
)
public class OnlineMultiSkillFactory extends AlgoFactoryAdapter {

    private static final double COST_EPSILON = 1e-3;
    private static final double ONLINE_LOAD_PENALTY = 0.1;
    private static final Set<Class<? extends Constraint>> IGNORED_FOR_TEAM =
            Collections.unmodifiableSet(new HashSet<Class<? extends Constraint>>(
                    Arrays.<Class<? extends Constraint>>asList(SkillSetConstraint.class, BudgetConstraint.class)
            ));

    public OnlineMultiSkillFactory(SystemResourceCollection resourceCollection) {
        super(resourceCollection);
    }

    @Override
    public ParticipantSelectionAlgo getParticipantSelectionAlgo() {
        return new ParticipantSelectionAlgo() {
            @Override
            public List<Participant> getCandidates(Task task) {
                if (task == null) {
                    return Collections.emptyList();
                }
                List<Participant> available = AlgorithmSupport.getAvailableParticipants(resourceCollection);
                Set<String> requiredSkills = AlgorithmSupport.extractRequiredSkills(task);
                double budgetLimit = AlgorithmSupport.extractBudgetLimit(task);
                Coordinate taskLoc = AlgorithmSupport.extractTaskLocation(task);

                List<Participant> eligible = new ArrayList<>();
                for (Participant p : available) {
                    if (!AlgorithmSupport.satisfiesConstraintsIgnoring(task, p, IGNORED_FOR_TEAM)) {
                        continue;
                    }
                    double bid = AlgorithmSupport.extractWorkerCost(p, 0.0);
                    if (Double.isFinite(budgetLimit) && bid > budgetLimit + 1e-12) {
                        continue;
                    }
                    if (!requiredSkills.isEmpty()) {
                        if (countOverlap(AlgorithmSupport.extractWorkerSkills(p), requiredSkills) == 0) {
                            continue;
                        }
                    }
                    eligible.add(p);
                }

                Collections.sort(eligible, new Comparator<Participant>() {
                    @Override
                    public int compare(Participant a, Participant b) {
                        int covA = countOverlap(AlgorithmSupport.extractWorkerSkills(a), requiredSkills);
                        int covB = countOverlap(AlgorithmSupport.extractWorkerSkills(b), requiredSkills);
                        int cmp = Integer.compare(covB, covA);
                        if (cmp != 0) {
                            return cmp;
                        }
                        double costA = effectiveUnitCost(a, taskLoc, 0);
                        double costB = effectiveUnitCost(b, taskLoc, 0);
                        return Double.compare(costA, costB);
                    }
                });
                return eligible;
            }
        };
    }

    @Override
    public TaskAssignmentAlgo getTaskAssignmentAlgo() {
        return new TaskAssignmentAlgo() {
            @Override
            public List<Participant> getAssignmentScheme(Task task) {
                if (task == null) {
                    return Collections.emptyList();
                }
                List<Participant> available = AlgorithmSupport.getAvailableParticipants(resourceCollection);
                Map<Participant, Integer> loadMap = new IdentityHashMap<>();
                return assignOnlineTask(task, available, loadMap);
            }

            @Override
            public List<List<Participant>> getAssignmentScheme(ArrayList<Task> tasks) {
                if (tasks == null || tasks.isEmpty()) {
                    return Collections.emptyList();
                }
                List<Participant> available = AlgorithmSupport.getAvailableParticipants(resourceCollection);
                if (available.isEmpty()) {
                    return AlgorithmSupport.emptyScheme(tasks.size());
                }
                Map<Participant, Integer> loadMap = new IdentityHashMap<>();
                List<List<Participant>> scheme = new ArrayList<>(tasks.size());
                for (Task task : tasks) {
                    List<Participant> team = assignOnlineTask(task, available, loadMap);
                    for (Participant member : team) {
                        Integer prev = loadMap.get(member);
                        loadMap.put(member, Integer.valueOf(prev == null ? 1 : prev.intValue() + 1));
                    }
                    scheme.add(team);
                }
                return scheme;
            }
        };
    }

    private List<Participant> assignOnlineTask(
            Task task,
            List<Participant> available,
            Map<Participant, Integer> loadMap) {
        if (task == null || available.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> requiredSkills = AlgorithmSupport.extractRequiredSkills(task);
        double budgetLimit = AlgorithmSupport.extractBudgetLimit(task);
        Coordinate taskLoc = AlgorithmSupport.extractTaskLocation(task);

        List<Participant> candidates = new ArrayList<>();
        for (Participant p : available) {
            if (AlgorithmSupport.satisfiesConstraintsIgnoring(task, p, IGNORED_FOR_TEAM)) {
                candidates.add(p);
            }
        }
        if (candidates.isEmpty()) {
            return Collections.emptyList();
        }

        // Case 1: Task has no skill requirement -> pick single lowest effective cost eligible worker
        if (requiredSkills.isEmpty()) {
            Participant best = null;
            double bestCost = Double.POSITIVE_INFINITY;
            for (Participant p : candidates) {
                double bid = AlgorithmSupport.extractWorkerCost(p, 0.0);
                if (Double.isFinite(budgetLimit) && bid > budgetLimit + 1e-12) {
                    continue;
                }
                int load = getLoad(loadMap, p);
                double effCost = effectiveUnitCost(p, taskLoc, load);
                if (effCost < bestCost - 1e-12) {
                    bestCost = effCost;
                    best = p;
                }
            }
            return best == null ? Collections.<Participant>emptyList() : Collections.singletonList(best);
        }

        // Case 2: Evaluate best single qualified participant covering all required skills
        Participant bestSingle = null;
        double bestSingleCost = Double.POSITIVE_INFINITY;
        for (Participant p : candidates) {
            Set<String> skills = AlgorithmSupport.extractWorkerSkills(p);
            if (!skills.containsAll(requiredSkills)) {
                continue;
            }
            double bid = AlgorithmSupport.extractWorkerCost(p, 0.0);
            if (Double.isFinite(budgetLimit) && bid > budgetLimit + 1e-12) {
                continue;
            }
            double effCost = effectiveUnitCost(p, taskLoc, getLoad(loadMap, p));
            if (effCost < bestSingleCost - 1e-12) {
                bestSingleCost = effCost;
                bestSingle = p;
            }
        }

        // Case 3: Greedy set-cover multi-skill collaborative team assembly
        Set<String> uncovered = new LinkedHashSet<>(requiredSkills);
        List<Participant> team = new ArrayList<>();
        Set<Participant> used = Collections.newSetFromMap(new IdentityHashMap<Participant, Boolean>());
        double teamBidCost = 0.0;

        while (!uncovered.isEmpty()) {
            Participant bestMember = null;
            double bestRatio = -1.0;
            int bestGain = 0;

            for (Participant p : candidates) {
                if (used.contains(p)) {
                    continue;
                }
                double bid = AlgorithmSupport.extractWorkerCost(p, 0.0);
                if (Double.isFinite(budgetLimit) && teamBidCost + bid > budgetLimit + 1e-12) {
                    continue;
                }
                int gain = countOverlap(AlgorithmSupport.extractWorkerSkills(p), uncovered);
                if (gain <= 0) {
                    continue;
                }
                double effCost = effectiveUnitCost(p, taskLoc, getLoad(loadMap, p));
                double ratio = (double) gain / effCost;
                if (ratio > bestRatio + 1e-12 || (Math.abs(ratio - bestRatio) <= 1e-12 && gain > bestGain)) {
                    bestRatio = ratio;
                    bestGain = gain;
                    bestMember = p;
                }
            }

            if (bestMember == null) {
                break;
            }
            team.add(bestMember);
            used.add(bestMember);
            teamBidCost += AlgorithmSupport.extractWorkerCost(bestMember, 0.0);
            uncovered.removeAll(AlgorithmSupport.extractWorkerSkills(bestMember));
        }

        boolean teamCoversAll = uncovered.isEmpty();
        if (teamCoversAll && team.size() > 1) {
            pruneRedundantMembers(team, requiredSkills, taskLoc, loadMap);
        }

        if (bestSingle != null) {
            if (!teamCoversAll) {
                return Collections.singletonList(bestSingle);
            }
            double teamTotalEffCost = 0.0;
            for (Participant member : team) {
                teamTotalEffCost += effectiveUnitCost(member, taskLoc, getLoad(loadMap, member));
            }
            // Prefer single worker unless collaborative team is strictly more cost-effective
            if (bestSingleCost <= teamTotalEffCost + 1e-12) {
                return Collections.singletonList(bestSingle);
            }
            return team;
        }

        return teamCoversAll ? team : Collections.<Participant>emptyList();
    }

    /**
     * Removes any redundant team member whose skills are fully covered by the remaining members,
     * preferring to drop highest-cost redundant members first so the resulting team is minimal.
     */
    private void pruneRedundantMembers(
            List<Participant> team,
            Set<String> requiredSkills,
            Coordinate taskLoc,
            Map<Participant, Integer> loadMap) {
        boolean removed;
        do {
            removed = false;
            int dropIndex = -1;
            double highestDropCost = -1.0;

            for (int i = 0; i < team.size(); i++) {
                Set<String> coveredWithoutI = new HashSet<>();
                for (int j = 0; j < team.size(); j++) {
                    if (j != i) {
                        coveredWithoutI.addAll(AlgorithmSupport.extractWorkerSkills(team.get(j)));
                    }
                }
                if (coveredWithoutI.containsAll(requiredSkills)) {
                    double memberCost = effectiveUnitCost(team.get(i), taskLoc, getLoad(loadMap, team.get(i)));
                    if (memberCost > highestDropCost) {
                        highestDropCost = memberCost;
                        dropIndex = i;
                    }
                }
            }
            if (dropIndex >= 0) {
                team.remove(dropIndex);
                removed = true;
            }
        } while (removed && team.size() > 1);
    }

    private static int countOverlap(Set<String> workerSkills, Set<String> targetSkills) {
        if (workerSkills.isEmpty() || targetSkills.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (String skill : targetSkills) {
            if (workerSkills.contains(skill)) {
                count++;
            }
        }
        return count;
    }

    private static int getLoad(Map<Participant, Integer> loadMap, Participant p) {
        Integer load = loadMap.get(p);
        return load == null ? 0 : load.intValue();
    }

    private static double effectiveUnitCost(Participant p, Coordinate taskLoc, int currentLoad) {
        double bid = AlgorithmSupport.hasWorkerCost(p) ? AlgorithmSupport.extractWorkerCost(p, 0.0) : 1.0;
        double dist = AlgorithmSupport.distance(AlgorithmSupport.extractCoordinate(p), taskLoc);
        return COST_EPSILON + bid + dist + ONLINE_LOAD_PENALTY * currentLoad;
    }
}
