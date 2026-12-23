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
package cn.crowdos.simsys.scenario;

import cn.crowdos.kernel.constraint.NodeCapabilityCondition;
import cn.crowdos.kernel.constraint.NodeType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Deterministic seeded synthetic scenario generator supporting uniform and Gaussian hotspot
 * spatial distributions, heterogeneous skills, Human-Machine-Thing (HMT) heterogeneous nodes,
 * acyclic DAG task dependencies, reliability/budget ranges, dynamic time-slot arrivals,
 * and ready-to-use benchmark presets.
 */
public class SyntheticScenarioGenerator {

    /**
     * Built-in benchmark scenario presets.
     */
    public enum Preset {
        CAMPUS_MCS,
        MULTI_SKILL,
        DAG_WORKFLOW,
        ROBUST_STRESS,
        CLUSTERED_HOTSPOTS,
        HETERO_COLLAB
    }

    /**
     * Spatial coordinate distribution for participants and tasks.
     */
    public enum SpatialDistribution {
        UNIFORM,
        GAUSSIAN_HOTSPOTS
    }

    /**
     * Mutable configuration specifying all parameters for synthetic scenario generation.
     */
    public static class GeneratorConfig {
        private String name = "synthetic-scenario";
        private String description = "";
        private long seed = 42L;
        private int participantCount = 20;
        private int taskCount = 15;
        private double areaWidth = 100.0;
        private double areaHeight = 100.0;
        private SpatialDistribution spatialDistribution = SpatialDistribution.UNIFORM;
        private int hotspotCount = 3;
        private double hotspotStdDev = 12.0;
        private double taskRadius = 80.0;
        private List<String> skillPool = new ArrayList<>(Arrays.asList("camera", "gps", "noise", "wifi"));
        private int minParticipantSkills = 1;
        private int maxParticipantSkills = 3;
        private int minTaskSkills = 0;
        private int maxTaskSkills = 1;
        private double minReliability = 0.70;
        private double maxReliability = 0.98;
        private Double taskMinReliability = null;
        private double minBidCost = 5.0;
        private double maxBidCost = 25.0;
        private boolean enableBudgetConstraint = false;
        private double minTaskBudget = 20.0;
        private double maxTaskBudget = 35.0;
        private boolean enableDagDependencies = false;
        private double dagEdgeProbability = 0.30;
        private int maxPredecessorsPerTask = 2;
        private int timeSlots = 1;
        private boolean enableDynamicArrivals = false;
        private int taskLifetimeSlots = 2;
        private double trueValueMin = 10.0;
        private double trueValueMax = 90.0;
        private String presetName = "CUSTOM";
        private boolean enableHeterogeneousNodes = false;

        public String getName() {
            return name;
        }

        public GeneratorConfig name(String name) {
            this.name = name;
            return this;
        }

        public String getDescription() {
            return description;
        }

        public GeneratorConfig description(String description) {
            this.description = description;
            return this;
        }

        public long getSeed() {
            return seed;
        }

        public GeneratorConfig seed(long seed) {
            this.seed = seed;
            return this;
        }

        public int getParticipantCount() {
            return participantCount;
        }

        public GeneratorConfig participantCount(int participantCount) {
            this.participantCount = participantCount;
            return this;
        }

        public int getTaskCount() {
            return taskCount;
        }

        public GeneratorConfig taskCount(int taskCount) {
            this.taskCount = taskCount;
            return this;
        }

        public double getAreaWidth() {
            return areaWidth;
        }

        public GeneratorConfig areaWidth(double areaWidth) {
            this.areaWidth = areaWidth;
            return this;
        }

        public double getAreaHeight() {
            return areaHeight;
        }

        public GeneratorConfig areaHeight(double areaHeight) {
            this.areaHeight = areaHeight;
            return this;
        }

        public SpatialDistribution getSpatialDistribution() {
            return spatialDistribution;
        }

        public GeneratorConfig spatialDistribution(SpatialDistribution spatialDistribution) {
            this.spatialDistribution = spatialDistribution;
            return this;
        }

        public int getHotspotCount() {
            return hotspotCount;
        }

        public GeneratorConfig hotspotCount(int hotspotCount) {
            this.hotspotCount = hotspotCount;
            return this;
        }

        public double getHotspotStdDev() {
            return hotspotStdDev;
        }

        public GeneratorConfig hotspotStdDev(double hotspotStdDev) {
            this.hotspotStdDev = hotspotStdDev;
            return this;
        }

        public double getTaskRadius() {
            return taskRadius;
        }

        public GeneratorConfig taskRadius(double taskRadius) {
            this.taskRadius = taskRadius;
            return this;
        }

        public List<String> getSkillPool() {
            return Collections.unmodifiableList(skillPool);
        }

        public GeneratorConfig skillPool(List<String> skillPool) {
            this.skillPool = skillPool == null ? new ArrayList<String>() : new ArrayList<>(skillPool);
            return this;
        }

        public int getMinParticipantSkills() {
            return minParticipantSkills;
        }

        public GeneratorConfig minParticipantSkills(int minParticipantSkills) {
            this.minParticipantSkills = minParticipantSkills;
            return this;
        }

        public int getMaxParticipantSkills() {
            return maxParticipantSkills;
        }

        public GeneratorConfig maxParticipantSkills(int maxParticipantSkills) {
            this.maxParticipantSkills = maxParticipantSkills;
            return this;
        }

        public int getMinTaskSkills() {
            return minTaskSkills;
        }

        public GeneratorConfig minTaskSkills(int minTaskSkills) {
            this.minTaskSkills = minTaskSkills;
            return this;
        }

        public int getMaxTaskSkills() {
            return maxTaskSkills;
        }

        public GeneratorConfig maxTaskSkills(int maxTaskSkills) {
            this.maxTaskSkills = maxTaskSkills;
            return this;
        }

        public double getMinReliability() {
            return minReliability;
        }

        public GeneratorConfig minReliability(double minReliability) {
            this.minReliability = minReliability;
            return this;
        }

        public double getMaxReliability() {
            return maxReliability;
        }

        public GeneratorConfig maxReliability(double maxReliability) {
            this.maxReliability = maxReliability;
            return this;
        }

        public Double getTaskMinReliability() {
            return taskMinReliability;
        }

        public GeneratorConfig taskMinReliability(Double taskMinReliability) {
            this.taskMinReliability = taskMinReliability;
            return this;
        }

        public double getMinBidCost() {
            return minBidCost;
        }

        public GeneratorConfig minBidCost(double minBidCost) {
            this.minBidCost = minBidCost;
            return this;
        }

        public double getMaxBidCost() {
            return maxBidCost;
        }

        public GeneratorConfig maxBidCost(double maxBidCost) {
            this.maxBidCost = maxBidCost;
            return this;
        }

        public boolean isEnableBudgetConstraint() {
            return enableBudgetConstraint;
        }

        public GeneratorConfig enableBudgetConstraint(boolean enableBudgetConstraint) {
            this.enableBudgetConstraint = enableBudgetConstraint;
            return this;
        }

        public double getMinTaskBudget() {
            return minTaskBudget;
        }

        public GeneratorConfig minTaskBudget(double minTaskBudget) {
            this.minTaskBudget = minTaskBudget;
            return this;
        }

        public double getMaxTaskBudget() {
            return maxTaskBudget;
        }

        public GeneratorConfig maxTaskBudget(double maxTaskBudget) {
            this.maxTaskBudget = maxTaskBudget;
            return this;
        }

        public boolean isEnableDagDependencies() {
            return enableDagDependencies;
        }

        public GeneratorConfig enableDagDependencies(boolean enableDagDependencies) {
            this.enableDagDependencies = enableDagDependencies;
            return this;
        }

        public double getDagEdgeProbability() {
            return dagEdgeProbability;
        }

        public GeneratorConfig dagEdgeProbability(double dagEdgeProbability) {
            this.dagEdgeProbability = dagEdgeProbability;
            return this;
        }

        public int getMaxPredecessorsPerTask() {
            return maxPredecessorsPerTask;
        }

        public GeneratorConfig maxPredecessorsPerTask(int maxPredecessorsPerTask) {
            this.maxPredecessorsPerTask = maxPredecessorsPerTask;
            return this;
        }

        public int getTimeSlots() {
            return timeSlots;
        }

        public GeneratorConfig timeSlots(int timeSlots) {
            this.timeSlots = timeSlots;
            return this;
        }

        public boolean isEnableDynamicArrivals() {
            return enableDynamicArrivals;
        }

        public GeneratorConfig enableDynamicArrivals(boolean enableDynamicArrivals) {
            this.enableDynamicArrivals = enableDynamicArrivals;
            return this;
        }

        public int getTaskLifetimeSlots() {
            return taskLifetimeSlots;
        }

        public GeneratorConfig taskLifetimeSlots(int taskLifetimeSlots) {
            this.taskLifetimeSlots = taskLifetimeSlots;
            return this;
        }

        public double getTrueValueMin() {
            return trueValueMin;
        }

        public GeneratorConfig trueValueMin(double trueValueMin) {
            this.trueValueMin = trueValueMin;
            return this;
        }

        public double getTrueValueMax() {
            return trueValueMax;
        }

        public GeneratorConfig trueValueMax(double trueValueMax) {
            this.trueValueMax = trueValueMax;
            return this;
        }

        public String getPresetName() {
            return presetName;
        }

        public GeneratorConfig presetName(String presetName) {
            this.presetName = presetName;
            return this;
        }

        public boolean isEnableHeterogeneousNodes() {
            return enableHeterogeneousNodes;
        }

        public GeneratorConfig enableHeterogeneousNodes(boolean enableHeterogeneousNodes) {
            this.enableHeterogeneousNodes = enableHeterogeneousNodes;
            return this;
        }

        public void validate() {
            if (participantCount < 0) {
                throw new IllegalArgumentException("participantCount must be >= 0");
            }
            if (taskCount < 0) {
                throw new IllegalArgumentException("taskCount must be >= 0");
            }
            if (!Double.isFinite(areaWidth) || areaWidth <= 0.0 || !Double.isFinite(areaHeight) || areaHeight <= 0.0) {
                throw new IllegalArgumentException("areaWidth and areaHeight must be finite and > 0");
            }
            if (spatialDistribution == null) {
                throw new IllegalArgumentException("spatialDistribution must not be null");
            }
            if (hotspotCount < 1) {
                throw new IllegalArgumentException("hotspotCount must be >= 1");
            }
            if (!Double.isFinite(hotspotStdDev) || hotspotStdDev <= 0.0) {
                throw new IllegalArgumentException("hotspotStdDev must be finite and > 0");
            }
            if (!Double.isFinite(taskRadius) || taskRadius <= 0.0) {
                throw new IllegalArgumentException("taskRadius must be finite and > 0");
            }
            if (minParticipantSkills < 0 || maxParticipantSkills < minParticipantSkills) {
                throw new IllegalArgumentException("Invalid participant skill count range");
            }
            if (minTaskSkills < 0 || maxTaskSkills < minTaskSkills) {
                throw new IllegalArgumentException("Invalid task skill count range");
            }
            if (minReliability < 0.0 || maxReliability > 1.0 || minReliability > maxReliability) {
                throw new IllegalArgumentException("Invalid reliability range: [" + minReliability + ", " + maxReliability + "]");
            }
            if (taskMinReliability != null && (taskMinReliability < 0.0 || taskMinReliability > 1.0)) {
                throw new IllegalArgumentException("taskMinReliability must be within [0.0, 1.0]");
            }
            if (minBidCost < 0.0 || maxBidCost < minBidCost) {
                throw new IllegalArgumentException("Invalid bid cost range");
            }
            if (enableBudgetConstraint && (minTaskBudget < 0.0 || maxTaskBudget < minTaskBudget)) {
                throw new IllegalArgumentException("Invalid task budget range");
            }
            if (dagEdgeProbability < 0.0 || dagEdgeProbability > 1.0) {
                throw new IllegalArgumentException("dagEdgeProbability must be within [0.0, 1.0]");
            }
            if (maxPredecessorsPerTask < 0) {
                throw new IllegalArgumentException("maxPredecessorsPerTask must be >= 0");
            }
            if (timeSlots < 1) {
                throw new IllegalArgumentException("timeSlots must be >= 1");
            }
            if (taskLifetimeSlots < 0) {
                throw new IllegalArgumentException("taskLifetimeSlots must be >= 0");
            }
            if (trueValueMin > trueValueMax) {
                throw new IllegalArgumentException("trueValueMin must be <= trueValueMax");
            }
        }
    }

    /**
     * Builds the default {@link GeneratorConfig} for a named {@link Preset} and seed.
     *
     * @param preset scenario preset
     * @param seed   deterministic random seed
     * @return preconfigured {@link GeneratorConfig}
     */
    public static GeneratorConfig presetConfig(Preset preset, long seed) {
        if (preset == null) {
            throw new IllegalArgumentException("Preset must not be null");
        }
        GeneratorConfig config = new GeneratorConfig().seed(seed).presetName(preset.name());
        switch (preset) {
            case CAMPUS_MCS:
                return config
                        .name("campus-mcs")
                        .description("Balanced campus mobile crowdsensing scenario with dynamic arrivals and sensing tasks")
                        .participantCount(20)
                        .taskCount(15)
                        .areaWidth(100.0)
                        .areaHeight(100.0)
                        .spatialDistribution(SpatialDistribution.UNIFORM)
                        .taskRadius(80.0)
                        .skillPool(Arrays.asList("camera", "gps", "noise", "wifi"))
                        .minParticipantSkills(2)
                        .maxParticipantSkills(4)
                        .minTaskSkills(1)
                        .maxTaskSkills(1)
                        .minReliability(0.75)
                        .maxReliability(0.98)
                        .taskMinReliability(null)
                        .minBidCost(5.0)
                        .maxBidCost(20.0)
                        .enableBudgetConstraint(true)
                        .minTaskBudget(18.0)
                        .maxTaskBudget(30.0)
                        .enableDagDependencies(false)
                        .timeSlots(4)
                        .enableDynamicArrivals(true)
                        .taskLifetimeSlots(2);

            case MULTI_SKILL:
                return config
                        .name("multi-skill")
                        .description("Heterogeneous multi-skill crowdsensing scenario requiring diverse sensor capabilities")
                        .participantCount(24)
                        .taskCount(16)
                        .areaWidth(100.0)
                        .areaHeight(100.0)
                        .spatialDistribution(SpatialDistribution.UNIFORM)
                        .taskRadius(90.0)
                        .skillPool(Arrays.asList("camera", "gps", "lidar", "thermal", "acoustic", "air_quality"))
                        .minParticipantSkills(2)
                        .maxParticipantSkills(4)
                        .minTaskSkills(1)
                        .maxTaskSkills(3)
                        .minReliability(0.70)
                        .maxReliability(0.95)
                        .taskMinReliability(0.65)
                        .minBidCost(8.0)
                        .maxBidCost(30.0)
                        .enableBudgetConstraint(true)
                        .minTaskBudget(20.0)
                        .maxTaskBudget(40.0)
                        .enableDagDependencies(false)
                        .timeSlots(1)
                        .enableDynamicArrivals(false);

            case DAG_WORKFLOW:
                return config
                        .name("dag-workflow")
                        .description("Acyclic dependency task-graph workflow scenario for layered scheduling")
                        .participantCount(20)
                        .taskCount(15)
                        .areaWidth(100.0)
                        .areaHeight(100.0)
                        .spatialDistribution(SpatialDistribution.UNIFORM)
                        .taskRadius(100.0)
                        .skillPool(Arrays.asList("camera", "gps", "compute"))
                        .minParticipantSkills(2)
                        .maxParticipantSkills(3)
                        .minTaskSkills(0)
                        .maxTaskSkills(1)
                        .minReliability(0.85)
                        .maxReliability(0.99)
                        .taskMinReliability(null)
                        .minBidCost(5.0)
                        .maxBidCost(25.0)
                        .enableBudgetConstraint(false)
                        .enableDagDependencies(true)
                        .dagEdgeProbability(0.35)
                        .maxPredecessorsPerTask(2)
                        .timeSlots(6)
                        .enableDynamicArrivals(false);

            case ROBUST_STRESS:
                return config
                        .name("robust-stress")
                        .description("Worker reliability stress scenario with elevated dropout risk")
                        .participantCount(30)
                        .taskCount(20)
                        .areaWidth(100.0)
                        .areaHeight(100.0)
                        .spatialDistribution(SpatialDistribution.UNIFORM)
                        .taskRadius(90.0)
                        .skillPool(Arrays.asList("camera", "gps"))
                        .minParticipantSkills(2)
                        .maxParticipantSkills(2)
                        .minTaskSkills(0)
                        .maxTaskSkills(0)
                        .minReliability(0.35)
                        .maxReliability(0.75)
                        .taskMinReliability(null)
                        .minBidCost(4.0)
                        .maxBidCost(18.0)
                        .enableBudgetConstraint(false)
                        .enableDagDependencies(false)
                        .timeSlots(1)
                        .enableDynamicArrivals(false);

            case CLUSTERED_HOTSPOTS:
                return config
                        .name("clustered-hotspots")
                        .description("Multi-hotspot Gaussian clustered spatial scenario for trajectory and correlation benchmarks")
                        .participantCount(30)
                        .taskCount(24)
                        .areaWidth(100.0)
                        .areaHeight(100.0)
                        .spatialDistribution(SpatialDistribution.GAUSSIAN_HOTSPOTS)
                        .hotspotCount(3)
                        .hotspotStdDev(10.0)
                        .taskRadius(80.0)
                        .skillPool(Arrays.asList("camera", "gps", "noise"))
                        .minParticipantSkills(2)
                        .maxParticipantSkills(3)
                        .minTaskSkills(0)
                        .maxTaskSkills(1)
                        .minReliability(0.75)
                        .maxReliability(0.95)
                        .taskMinReliability(null)
                        .minBidCost(5.0)
                        .maxBidCost(25.0)
                        .enableBudgetConstraint(true)
                        .minTaskBudget(20.0)
                        .maxTaskBudget(35.0)
                        .enableDagDependencies(false)
                        .timeSlots(4)
                        .enableDynamicArrivals(true)
                        .taskLifetimeSlots(2);

            case HETERO_COLLAB:
                return config
                        .name("hetero-collab")
                        .description("Human-Machine-Thing heterogeneous collaborative crowdsensing scenario mixing pedestrians, UAVs, and vehicles with aerial, heavy-payload, high-speed, wide-coverage, and ground tasks")
                        .participantCount(24)
                        .taskCount(18)
                        .areaWidth(100.0)
                        .areaHeight(100.0)
                        .spatialDistribution(SpatialDistribution.UNIFORM)
                        .taskRadius(90.0)
                        .skillPool(Arrays.asList("camera", "gps", "thermal", "lidar", "air_quality"))
                        .minParticipantSkills(2)
                        .maxParticipantSkills(4)
                        .minTaskSkills(1)
                        .maxTaskSkills(2)
                        .minReliability(0.78)
                        .maxReliability(0.98)
                        .taskMinReliability(null)
                        .minBidCost(6.0)
                        .maxBidCost(22.0)
                        .enableBudgetConstraint(true)
                        .minTaskBudget(24.0)
                        .maxTaskBudget(42.0)
                        .enableDagDependencies(false)
                        .timeSlots(3)
                        .enableDynamicArrivals(true)
                        .taskLifetimeSlots(2)
                        .enableHeterogeneousNodes(true);

            default:
                throw new IllegalArgumentException("Unsupported preset: " + preset);
        }
    }

    /**
     * Generates a deterministic {@link ScenarioSpec} using the given preset and random seed.
     *
     * @param preset scenario preset
     * @param seed   random seed
     * @return generated scenario specification
     */
    public ScenarioSpec generate(Preset preset, long seed) {
        return generate(presetConfig(preset, seed));
    }

    /**
     * Generates a deterministic {@link ScenarioSpec} using a preset with overridden participant and task counts.
     *
     * @param preset           scenario preset
     * @param seed             random seed
     * @param participantCount number of participants
     * @param taskCount        number of tasks
     * @return generated scenario specification
     */
    public ScenarioSpec generate(Preset preset, long seed, int participantCount, int taskCount) {
        GeneratorConfig config = presetConfig(preset, seed)
                .participantCount(participantCount)
                .taskCount(taskCount);
        return generate(config);
    }

    /**
     * Generates a deterministic {@link ScenarioSpec} from a full {@link GeneratorConfig}.
     *
     * @param config generator configuration
     * @return generated scenario specification
     */
    public ScenarioSpec generate(GeneratorConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("GeneratorConfig must not be null");
        }
        config.validate();

        Random rng = new Random(config.getSeed());

        double[][] hotspots = null;
        if (config.getSpatialDistribution() == SpatialDistribution.GAUSSIAN_HOTSPOTS) {
            hotspots = generateHotspots(rng, config.getHotspotCount(), config.getAreaWidth(), config.getAreaHeight());
        }

        boolean heteroEnabled = config.isEnableHeterogeneousNodes();
        List<SimulatedParticipantSpec> participants = new ArrayList<>(config.getParticipantCount());
        for (int i = 0; i < config.getParticipantCount(); i++) {
            double[] coord = sampleCoordinate(rng, config, hotspots);
            List<String> skills = sampleSkills(
                    rng, config.getSkillPool(), config.getMinParticipantSkills(), config.getMaxParticipantSkills()
            );
            double reliability = round4(sampleUniform(rng, config.getMinReliability(), config.getMaxReliability()));
            double bidCost = round4(sampleUniform(rng, config.getMinBidCost(), config.getMaxBidCost()));
            int arrivalSlot = 0;
            if (config.isEnableDynamicArrivals() && config.getTimeSlots() > 1) {
                // Keep initial cohort available at slot 0, remaining arrive across slots
                arrivalSlot = (i < Math.max(1, config.getParticipantCount() / 2))
                        ? 0
                        : rng.nextInt(config.getTimeSlots());
            }
            if (heteroEnabled) {
                NodeType nodeType = resolveHeteroNodeType(i);
                NodeCapabilityCondition defaults = NodeCapabilityCondition.defaultFor(nodeType);
                double battery = round4(sampleUniform(rng, 72.0, 100.0));
                List<String> enrichedSkills = enrichHeteroSkills(skills, nodeType);
                participants.add(new SimulatedParticipantSpec(
                        "W" + (i + 1),
                        round4(coord[0]),
                        round4(coord[1]),
                        enrichedSkills,
                        reliability,
                        bidCost,
                        arrivalSlot,
                        true,
                        nodeType,
                        Double.valueOf(battery),
                        Double.valueOf(defaults.getMaxRange()),
                        Double.valueOf(defaults.getSpeed()),
                        Double.valueOf(defaults.getSensingRadius()),
                        Double.valueOf(defaults.getEnergyPerDistance()),
                        Double.valueOf(defaults.getPayloadCapacity())
                ));
            } else {
                participants.add(new SimulatedParticipantSpec(
                        "W" + (i + 1),
                        round4(coord[0]),
                        round4(coord[1]),
                        skills,
                        reliability,
                        bidCost,
                        arrivalSlot,
                        true
                ));
            }
        }

        List<SimulatedTaskSpec> tasks = new ArrayList<>(config.getTaskCount());
        int dagLayers = Math.max(1, Math.min(4, Math.max(1, config.getTaskCount() / 3)));
        for (int i = 0; i < config.getTaskCount(); i++) {
            double[] coord = sampleCoordinate(rng, config, hotspots);
            List<String> requiredSkills = sampleSkills(
                    rng, config.getSkillPool(), config.getMinTaskSkills(), config.getMaxTaskSkills()
            );
            Double maxBudget = config.isEnableBudgetConstraint()
                    ? Double.valueOf(round4(sampleUniform(rng, config.getMinTaskBudget(), config.getMaxTaskBudget())))
                    : null;

            List<String> deps = new ArrayList<>();
            if (config.isEnableDagDependencies() && i > 0 && config.getMaxPredecessorsPerTask() > 0) {
                int currentLayer = computeLayer(i, config.getTaskCount(), dagLayers);
                if (currentLayer > 0) {
                    List<String> eligiblePredecessors = new ArrayList<>();
                    for (int prev = 0; prev < i; prev++) {
                        int prevLayer = computeLayer(prev, config.getTaskCount(), dagLayers);
                        if (prevLayer < currentLayer) {
                            eligiblePredecessors.add("T" + (prev + 1));
                        }
                    }
                    if (!eligiblePredecessors.isEmpty()) {
                        Set<String> chosen = new LinkedHashSet<>();
                        for (String candidate : eligiblePredecessors) {
                            if (chosen.size() >= config.getMaxPredecessorsPerTask()) {
                                break;
                            }
                            if (rng.nextDouble() < config.getDagEdgeProbability()) {
                                chosen.add(candidate);
                            }
                        }
                        if (chosen.isEmpty() && config.getDagEdgeProbability() > 0.0) {
                            chosen.add(eligiblePredecessors.get(rng.nextInt(eligiblePredecessors.size())));
                        }
                        deps.addAll(chosen);
                    }
                }
            }

            int arrivalSlot = 0;
            int deadlineSlot = Math.max(0, config.getTimeSlots() - 1);
            if (config.isEnableDynamicArrivals() && config.getTimeSlots() > 1) {
                arrivalSlot = rng.nextInt(config.getTimeSlots());
                deadlineSlot = Math.min(config.getTimeSlots() - 1, arrivalSlot + config.getTaskLifetimeSlots());
            }
            double trueValue = round4(sampleUniform(rng, config.getTrueValueMin(), config.getTrueValueMax()));

            if (heteroEnabled) {
                tasks.add(buildHeteroTaskSpec(
                        i,
                        "T" + (i + 1),
                        round4(coord[0]),
                        round4(coord[1]),
                        round4(config.getTaskRadius()),
                        config.getTaskMinReliability(),
                        maxBudget,
                        deps,
                        arrivalSlot,
                        deadlineSlot,
                        Double.valueOf(trueValue)
                ));
            } else {
                tasks.add(new SimulatedTaskSpec(
                        "T" + (i + 1),
                        round4(coord[0]),
                        round4(coord[1]),
                        round4(config.getTaskRadius()),
                        requiredSkills,
                        config.getTaskMinReliability(),
                        maxBudget,
                        deps,
                        arrivalSlot,
                        deadlineSlot,
                        Double.valueOf(trueValue)
                ));
            }
        }

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("preset", config.getPresetName());
        metadata.put("spatialDistribution", config.getSpatialDistribution().name());
        metadata.put("dagEnabled", Boolean.valueOf(config.isEnableDagDependencies()));
        metadata.put("dynamicArrivals", Boolean.valueOf(config.isEnableDynamicArrivals()));
        if (heteroEnabled) {
            metadata.put("heterogeneousEnabled", Boolean.TRUE);
            metadata.put("energyTrackingEnabled", Boolean.TRUE);
        }

        return new ScenarioSpec(
                config.getName(),
                config.getDescription(),
                config.getSeed(),
                config.getTimeSlots(),
                config.getAreaWidth(),
                config.getAreaHeight(),
                participants,
                tasks,
                metadata
        );
    }

    private static int computeLayer(int index, int total, int layers) {
        if (total <= 1 || layers <= 1) {
            return 0;
        }
        return Math.min(layers - 1, (index * layers) / total);
    }

    private static double[][] generateHotspots(Random rng, int count, double width, double height) {
        double[][] centers = new double[count][2];
        double marginX = width * 0.15;
        double marginY = height * 0.15;
        for (int i = 0; i < count; i++) {
            centers[i][0] = marginX + rng.nextDouble() * (width - 2.0 * marginX);
            centers[i][1] = marginY + rng.nextDouble() * (height - 2.0 * marginY);
        }
        return centers;
    }

    private static double[] sampleCoordinate(Random rng, GeneratorConfig config, double[][] hotspots) {
        if (config.getSpatialDistribution() == SpatialDistribution.GAUSSIAN_HOTSPOTS && hotspots != null) {
            double[] center = hotspots[rng.nextInt(hotspots.length)];
            double x = clamp(center[0] + rng.nextGaussian() * config.getHotspotStdDev(), 0.0, config.getAreaWidth());
            double y = clamp(center[1] + rng.nextGaussian() * config.getHotspotStdDev(), 0.0, config.getAreaHeight());
            return new double[]{x, y};
        }
        return new double[]{
                rng.nextDouble() * config.getAreaWidth(),
                rng.nextDouble() * config.getAreaHeight()
        };
    }

    private static List<String> sampleSkills(Random rng, List<String> pool, int minCount, int maxCount) {
        if (pool == null || pool.isEmpty() || maxCount <= 0) {
            return Collections.emptyList();
        }
        int effectiveMax = Math.min(maxCount, pool.size());
        int effectiveMin = Math.min(minCount, effectiveMax);
        int count = effectiveMin == effectiveMax
                ? effectiveMin
                : effectiveMin + rng.nextInt(effectiveMax - effectiveMin + 1);
        if (count <= 0) {
            return Collections.emptyList();
        }
        List<String> copy = new ArrayList<>(pool);
        Collections.shuffle(copy, rng);
        List<String> selected = new ArrayList<>(copy.subList(0, count));
        Collections.sort(selected);
        return selected;
    }

    private static double sampleUniform(Random rng, double min, double max) {
        if (Double.compare(min, max) == 0) {
            return min;
        }
        return min + rng.nextDouble() * (max - min);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double round4(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }

    private static NodeType resolveHeteroNodeType(int index) {
        int mod = index % 4;
        if (mod == 1) {
            return NodeType.UAV;
        }
        if (mod == 3) {
            return NodeType.VEHICLE;
        }
        return NodeType.HUMAN;
    }

    private static List<String> enrichHeteroSkills(List<String> sampledSkills, NodeType nodeType) {
        Set<String> merged = new LinkedHashSet<>();
        if (sampledSkills != null) {
            merged.addAll(sampledSkills);
        }
        switch (nodeType) {
            case UAV:
                merged.add("camera");
                merged.add("gps");
                merged.add("thermal");
                break;
            case VEHICLE:
                merged.add("camera");
                merged.add("gps");
                merged.add("lidar");
                break;
            case HUMAN:
            default:
                merged.add("camera");
                merged.add("gps");
                break;
        }
        List<String> result = new ArrayList<>(merged);
        Collections.sort(result);
        return result;
    }

    private static SimulatedTaskSpec buildHeteroTaskSpec(
            int index,
            String id,
            double x,
            double y,
            double radius,
            Double minReliability,
            Double maxBudget,
            List<String> deps,
            int arrivalSlot,
            int deadlineSlot,
            Double trueValue) {
        int profile = index % 6;
        switch (profile) {
            case 0:
                // Aerial inspection task: UAV-only, high speed, wide sensing
                return new SimulatedTaskSpec(
                        id, x, y, radius,
                        Arrays.asList("camera", "thermal"),
                        minReliability, maxBudget, deps, arrivalSlot, deadlineSlot, trueValue,
                        Collections.singletonList(NodeType.UAV),
                        Double.valueOf(25.0),
                        Double.valueOf(30.0),
                        Double.valueOf(22.0),
                        null,
                        Double.valueOf(30.0)
                );
            case 1:
                // Heavy-payload mobile sensing task: VEHICLE-only, high payload capacity
                return new SimulatedTaskSpec(
                        id, x, y, radius,
                        Arrays.asList("gps", "lidar"),
                        minReliability, maxBudget, deps, arrivalSlot, deadlineSlot, trueValue,
                        Collections.singletonList(NodeType.VEHICLE),
                        Double.valueOf(20.0),
                        Double.valueOf(20.0),
                        null,
                        Double.valueOf(20.0),
                        Double.valueOf(40.0)
                );
            case 2:
                // High-speed rapid-response task: UAV or VEHICLE
                return new SimulatedTaskSpec(
                        id, x, y, radius,
                        Collections.singletonList("gps"),
                        minReliability, maxBudget, deps, arrivalSlot, deadlineSlot, trueValue,
                        Arrays.asList(NodeType.UAV, NodeType.VEHICLE),
                        Double.valueOf(20.0),
                        Double.valueOf(25.0),
                        null,
                        null,
                        Double.valueOf(30.0)
                );
            case 3:
                // Wide-coverage sensing task: any platform meeting sensing radius >= 18
                return new SimulatedTaskSpec(
                        id, x, y, radius,
                        Collections.singletonList("gps"),
                        minReliability, maxBudget, deps, arrivalSlot, deadlineSlot, trueValue,
                        Collections.<NodeType>emptyList(),
                        Double.valueOf(20.0),
                        null,
                        Double.valueOf(18.0),
                        null,
                        null
                );
            case 4:
                // Ground pedestrian indoor/street task: HUMAN-only
                return new SimulatedTaskSpec(
                        id, x, y, radius,
                        Collections.singletonList("camera"),
                        minReliability, maxBudget, deps, arrivalSlot, deadlineSlot, trueValue,
                        Collections.singletonList(NodeType.HUMAN),
                        Double.valueOf(15.0),
                        null,
                        null,
                        Double.valueOf(1.0),
                        null
                );
            case 5:
            default:
                // Unrestricted general ground task (no HeterogeneousNodeConstraint attached)
                return new SimulatedTaskSpec(
                        id, x, y, radius,
                        Collections.singletonList("gps"),
                        minReliability, maxBudget, deps, arrivalSlot, deadlineSlot, trueValue
                );
        }
    }
}
