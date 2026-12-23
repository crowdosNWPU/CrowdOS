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
package cn.crowdos.aaas.web;

import cn.crowdos.aaas.ALGO;
import cn.crowdos.aaas.algorithms.PrivacyTruthfulAuctionFactory;
import cn.crowdos.aaas.algorithms.PrivacyTruthfulAuctionProvider;
import cn.crowdos.aaas.algorithms.StackelbergIncentiveProvider;
import cn.crowdos.aaas.algorithms.TruthfulAuctionMechanism;
import cn.crowdos.aaas.algorithms.incentive.IncentiveEvaluator;
import cn.crowdos.aaas.algorithms.incentive.StackelbergIncentiveMechanism;
import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.kernel.constraint.BudgetCondition;
import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.DependenceConstraint;
import cn.crowdos.kernel.constraint.HeterogeneousNodeConstraint;
import cn.crowdos.kernel.constraint.NodeCapabilityCondition;
import cn.crowdos.kernel.constraint.NodeType;
import cn.crowdos.kernel.constraint.POIConstraint;
import cn.crowdos.kernel.constraint.PrivacyLocationConstraint;
import cn.crowdos.kernel.constraint.ReliabilityCondition;
import cn.crowdos.kernel.constraint.ReliabilityThresholdConstraint;
import cn.crowdos.kernel.constraint.SkillSetCondition;
import cn.crowdos.kernel.constraint.SkillSetConstraint;
import cn.crowdos.kernel.resource.AbstractParticipant;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.SimpleTask;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.resource.ability;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Spring Boot Algorithm-as-a-Service (AaaS) REST controller exposing CrowdOS algorithm discovery,
 * live multi-constraint task assignment, and privacy-preserving truthful auction settlement.
 */
@RestController
@RequestMapping("/api/v1")
public class AlgorithmController {

    private static final Object KERNEL_LOCK = new Object();
    private static final double DEFAULT_POI_RADIUS = 10.0;

    private final TruthfulAuctionMechanism auctionMechanism;
    private final StackelbergIncentiveMechanism stackelbergMechanism;
    private final IncentiveEvaluator incentiveEvaluator;

    public AlgorithmController() {
        this(new TruthfulAuctionMechanism(), new StackelbergIncentiveMechanism(), null);
    }

    public AlgorithmController(TruthfulAuctionMechanism auctionMechanism) {
        this(auctionMechanism, new StackelbergIncentiveMechanism(), null);
    }

    public AlgorithmController(
            TruthfulAuctionMechanism auctionMechanism,
            StackelbergIncentiveMechanism stackelbergMechanism,
            IncentiveEvaluator incentiveEvaluator) {
        this.auctionMechanism = (auctionMechanism != null) ? auctionMechanism : new TruthfulAuctionMechanism();
        this.stackelbergMechanism = (stackelbergMechanism != null)
                ? stackelbergMechanism
                : new StackelbergIncentiveMechanism();
        this.incentiveEvaluator = (incentiveEvaluator != null)
                ? incentiveEvaluator
                : new IncentiveEvaluator(this.stackelbergMechanism, this.auctionMechanism);
    }

    /**
     * Lists all registered built-in and SPI algorithms along with their {@code @PaperReference} metadata.
     *
     * @param papersOnly when {@code true}, returns only algorithms backed by an academic paper citation
     * @return algorithm catalog response
     */
    @GetMapping("/algorithms")
    public ResponseEntity<AlgorithmListResponse> listAlgorithms(
            @RequestParam(value = "papersOnly", required = false, defaultValue = "false") boolean papersOnly) {
        AlgorithmCatalog catalog;
        synchronized (KERNEL_LOCK) {
            CrowdKernel kernel = Kernel.getKernel();
            if (!kernel.isInitialed()) {
                kernel.initial();
            }
            catalog = AlgorithmCatalog.fromKernel(kernel);
        }
        List<AlgorithmCatalog.AlgorithmEntry> entries = papersOnly
                ? catalog.listPaperAlgorithms()
                : catalog.listAll();
        AlgorithmListResponse response = new AlgorithmListResponse(
                ALGO.version(),
                catalog.getActiveAlgorithm(),
                entries.size(),
                catalog.listPaperAlgorithms().size(),
                entries
        );
        return ResponseEntity.ok(response);
    }

    /**
     * Executes task assignment using the chosen CrowdOS algorithm on the provided JSON participants and tasks.
     *
     * @param request assignment payload
     * @return assignment result with task-to-participant mappings and summary metrics
     */
    @PostMapping("/assign")
    public ResponseEntity<AssignmentResponse> assign(@RequestBody AssignmentRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Assignment request body must not be null");
        }
        String algoName = (request.getAlgorithm() == null || request.getAlgorithm().trim().isEmpty())
                ? "DefaultAlgo"
                : request.getAlgorithm().trim();

        List<AssignmentRequest.ParticipantDto> participantDtos = request.getParticipants();
        List<AssignmentRequest.TaskDto> taskDtos = request.getTasks();

        long startNanos = System.nanoTime();
        List<List<Participant>> rawScheme;
        AlgorithmMetadata metadata;
        Map<Participant, String> participantIds = new LinkedHashMap<>();
        List<String> taskIds = new ArrayList<>();

        synchronized (KERNEL_LOCK) {
            Kernel.shutdown();
            CrowdKernel kernel = Kernel.getKernel();
            kernel.initial();

            if (!kernel.getRegisteredAlgorithms().contains(algoName)) {
                throw new IllegalArgumentException(
                        "Unknown algorithm '" + algoName + "'. Available algorithms: " + kernel.getRegisteredAlgorithms()
                );
            }
            kernel.algoSelect(algoName);
            metadata = kernel.getAlgorithmMetadata(algoName);

            if (participantDtos != null) {
                int idx = 1;
                for (AssignmentRequest.ParticipantDto dto : participantDtos) {
                    if (dto == null) {
                        continue;
                    }
                    String pid = (dto.getId() == null || dto.getId().trim().isEmpty())
                            ? ("p-" + idx)
                            : dto.getId().trim();
                    idx++;
                    AaaSParticipant participant = toKernelParticipant(pid, dto);
                    kernel.registerParticipant(participant);
                    participantIds.put(participant, pid);
                }
            }

            ArrayList<Task> kernelTasks = buildKernelTasks(taskDtos, taskIds);
            for (Task task : kernelTasks) {
                kernel.submitTask(task);
            }

            rawScheme = kernelTasks.isEmpty()
                    ? Collections.<List<Participant>>emptyList()
                    : kernel.getTaskAssignmentScheme(kernelTasks);
        }

        double runtimeMs = (System.nanoTime() - startNanos) / 1_000_000.0;
        List<AssignmentResponse.TaskAssignmentDto> assignmentDtos = new ArrayList<>(taskIds.size());
        int assignedCount = 0;

        for (int i = 0; i < taskIds.size(); i++) {
            List<String> assignedParticipantIds = new ArrayList<>();
            if (rawScheme != null && i < rawScheme.size() && rawScheme.get(i) != null) {
                for (Participant p : rawScheme.get(i)) {
                    String pid = participantIds.get(p);
                    if (pid != null) {
                        assignedParticipantIds.add(pid);
                    }
                }
            }
            if (!assignedParticipantIds.isEmpty()) {
                assignedCount++;
            }
            assignmentDtos.add(new AssignmentResponse.TaskAssignmentDto(taskIds.get(i), assignedParticipantIds));
        }

        AssignmentResponse response = new AssignmentResponse();
        response.setAlgorithm(algoName);
        response.setPaperMetadata(metadata);
        response.setTotalTasks(taskIds.size());
        response.setAssignedTasks(assignedCount);
        response.setAssignmentRate(taskIds.isEmpty() ? 0.0 : ((double) assignedCount / (double) taskIds.size()));
        response.setRuntimeMillis(runtimeMs);
        response.setAssignments(assignmentDtos);
        return ResponseEntity.ok(response);
    }

    /**
     * Runs {@code PrivacyTruthfulAuction} winner selection and Myerson critical-value payment settlement.
     *
     * @param request auction settlement request payload
     * @return settled winners, critical payments, and IR verification
     */
    @PostMapping("/auction/settle")
    public ResponseEntity<AuctionSettleResponse> settleAuction(@RequestBody AuctionSettleRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Auction settle request body must not be null");
        }
        Coordinate targetLocation = (request.getTargetLongitude() != null && request.getTargetLatitude() != null)
                ? new Coordinate(request.getTargetLongitude().doubleValue(), request.getTargetLatitude().doubleValue())
                : null;

        TruthfulAuctionMechanism.AuctionConfig.Builder cfgBuilder = TruthfulAuctionMechanism.AuctionConfig.builder();
        if (request.getMaxWinners() != null) {
            cfgBuilder.maxWinners(request.getMaxWinners().intValue());
        }
        if (request.getBudgetLimit() != null) {
            cfgBuilder.budgetLimit(request.getBudgetLimit().doubleValue());
        }
        if (request.getReservePrice() != null) {
            cfgBuilder.reservePrice(request.getReservePrice().doubleValue());
        }
        if (request.getLocationEpsilon() != null && request.getLocationEpsilon().doubleValue() > 0.0) {
            cfgBuilder.locationEpsilon(request.getLocationEpsilon().doubleValue());
        }
        if (request.getBidEpsilon() != null && request.getBidEpsilon().doubleValue() > 0.0) {
            cfgBuilder.bidEpsilon(request.getBidEpsilon().doubleValue());
        }
        if (request.getBidSensitivity() != null) {
            cfgBuilder.bidSensitivity(request.getBidSensitivity().doubleValue());
        }
        if (targetLocation != null) {
            cfgBuilder.targetLocation(targetLocation);
        }
        if (request.getSeed() != null) {
            cfgBuilder.seed(request.getSeed());
        }

        List<TruthfulAuctionMechanism.Bid> bids = new ArrayList<>();
        if (request.getBidders() != null) {
            int idx = 1;
            for (AuctionSettleRequest.BidderDto dto : request.getBidders()) {
                if (dto == null) {
                    continue;
                }
                String bidderId = (dto.getId() == null || dto.getId().trim().isEmpty())
                        ? ("bidder-" + idx)
                        : dto.getId().trim();
                idx++;
                Coordinate loc = (dto.getLongitude() != null && dto.getLatitude() != null)
                        ? new Coordinate(dto.getLongitude().doubleValue(), dto.getLatitude().doubleValue())
                        : null;
                double value;
                if (dto.getValue() != null) {
                    value = dto.getValue().doubleValue();
                } else {
                    double rel = (dto.getReliability() != null) ? dto.getReliability().doubleValue() : 1.0;
                    double dist = (loc != null && targetLocation != null) ? loc.distanceTo(targetLocation) : 0.0;
                    value = Math.max(0.05, rel) / (1.0 + dist);
                }
                bids.add(new TruthfulAuctionMechanism.Bid(bidderId, dto.getBid(), value, loc));
            }
        }

        TruthfulAuctionMechanism.AuctionResult result = auctionMechanism.settle(bids, cfgBuilder.build());

        List<AuctionSettleResponse.WinnerSettlementDto> winnerDtos = new ArrayList<>(result.getWinners().size());
        for (TruthfulAuctionMechanism.WinnerSettlement ws : result.getWinners()) {
            AuctionSettleResponse.WinnerSettlementDto dto = new AuctionSettleResponse.WinnerSettlementDto();
            dto.setBidderId(ws.getBidderId());
            dto.setReportedBid(ws.getReportedBid());
            dto.setEffectiveBid(ws.getEffectiveBid());
            dto.setEffectiveValue(ws.getEffectiveValue());
            dto.setPayment(ws.getPayment());
            dto.setUtility(ws.getUtility());
            if (ws.getPerturbedLocation() != null) {
                dto.setPerturbedLongitude(Double.valueOf(ws.getPerturbedLocation().getLongitude()));
                dto.setPerturbedLatitude(Double.valueOf(ws.getPerturbedLocation().getLatitude()));
            }
            winnerDtos.add(dto);
        }

        AuctionSettleResponse response = new AuctionSettleResponse();
        response.setTaskId(request.getTaskId());
        response.setAlgorithm(PrivacyTruthfulAuctionProvider.ALGO_NAME);
        response.setPaperMetadata(AlgorithmMetadata.resolve(
                PrivacyTruthfulAuctionProvider.ALGO_NAME, PrivacyTruthfulAuctionFactory.class
        ));
        response.setWinnerCount(winnerDtos.size());
        response.setTotalPayment(result.getTotalPayment());
        response.setTotalValue(result.getTotalValue());
        response.setBudgetLimit(Double.isFinite(result.getBudgetLimit()) ? Double.valueOf(result.getBudgetLimit()) : null);
        response.setIndividuallyRational(result.isIndividuallyRational());
        response.setPrivacyPerturbed(result.isPrivacyPerturbed());
        response.setWinners(winnerDtos);
        return ResponseEntity.ok(response);
    }

    /**
     * Runs stateless {@code StackelbergIncentive} (or {@code ONLINE_DYNAMIC_BUDGET} /
     * {@code FIRST_PRICE_BASELINE}) settlement and optional automated IR/IC game-theoretic auditing.
     *
     * @param request Stackelberg settlement request payload
     * @return settlement metrics, winning payouts, and optional IR/IC truthfulness audit summary
     */
    @PostMapping("/auction/stackelberg")
    public ResponseEntity<StackelbergSettleResponse> settleStackelberg(
            @RequestBody StackelbergSettleRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Stackelberg settle request body must not be null");
        }
        StackelbergIncentiveMechanism.Mode mode = parseStackelbergMode(request.getMode());

        StackelbergIncentiveMechanism.Config.Builder cfgBuilder =
                StackelbergIncentiveMechanism.Config.builder().mode(mode);
        if (request.getBudgetLimit() != null) {
            cfgBuilder.budgetLimit(request.getBudgetLimit().doubleValue());
        }
        if (request.getMaxWinners() != null) {
            cfgBuilder.maxWinners(request.getMaxWinners().intValue());
        }
        if (request.getReserveUnitPrice() != null) {
            cfgBuilder.reserveUnitPrice(request.getReserveUnitPrice().doubleValue());
        }
        if (request.getPlatformUnitValuation() != null) {
            cfgBuilder.platformUnitValuation(request.getPlatformUnitValuation().doubleValue());
        }
        if (request.getPacingMultiplier() != null) {
            cfgBuilder.pacingMultiplier(request.getPacingMultiplier().doubleValue());
        }
        StackelbergIncentiveMechanism.Config cfg = cfgBuilder.build();

        List<StackelbergIncentiveMechanism.Bidder> bidders = new ArrayList<>();
        if (request.getBidders() != null) {
            int idx = 1;
            for (StackelbergSettleRequest.BidderDto dto : request.getBidders()) {
                if (dto == null) {
                    continue;
                }
                String bidderId = (dto.getId() == null || dto.getId().trim().isEmpty())
                        ? ("bidder-" + idx)
                        : dto.getId().trim();
                idx++;
                Double trueCostObj = dto.getTrueCost();
                Double reportedBidObj = dto.getReportedBid();
                if (trueCostObj == null && reportedBidObj == null) {
                    throw new IllegalArgumentException(
                            "Bidder '" + bidderId + "' must specify trueCost or reportedBid");
                }
                double trueCost = (trueCostObj != null) ? trueCostObj.doubleValue() : reportedBidObj.doubleValue();
                double reportedBid = (reportedBidObj != null) ? reportedBidObj.doubleValue() : trueCostObj.doubleValue();
                double qualityValue = (dto.getQualityValue() != null) ? dto.getQualityValue().doubleValue() : 1.0;
                double reliability = (dto.getReliability() != null) ? dto.getReliability().doubleValue() : 1.0;
                bidders.add(new StackelbergIncentiveMechanism.Bidder(
                        bidderId, trueCost, reportedBid, qualityValue, reliability
                ));
            }
        }

        StackelbergIncentiveMechanism.SettlementResult result = stackelbergMechanism.settle(bidders, cfg);

        List<StackelbergSettleResponse.WinnerDto> winnerDtos = new ArrayList<>(result.getWinnerCount());
        for (StackelbergIncentiveMechanism.WinnerSettlement ws : result.getWinners()) {
            StackelbergSettleResponse.WinnerDto dto = new StackelbergSettleResponse.WinnerDto();
            dto.setBidderId(ws.getBidderId());
            dto.setTrueCost(ws.getTrueCost());
            dto.setReportedBid(ws.getReportedBid());
            dto.setQualityValue(ws.getQualityValue());
            dto.setPayment(ws.getPayment());
            dto.setUtility(ws.getUtility());
            dto.setPostedUnitPrice(ws.getPostedUnitPrice());
            winnerDtos.add(dto);
        }

        StackelbergSettleResponse response = new StackelbergSettleResponse();
        response.setTaskId(request.getTaskId());
        response.setAlgorithm(StackelbergIncentiveProvider.ALGO_NAME);
        response.setMode(result.getMode().name());
        response.setWinnerCount(result.getWinnerCount());
        response.setTotalPayment(result.getTotalPayment());
        response.setTotalValue(result.getTotalValue());
        response.setBudgetLimit(Double.isFinite(result.getBudgetLimit())
                ? Double.valueOf(result.getBudgetLimit())
                : null);
        response.setBudgetUtilization(result.getBudgetUtilization());
        response.setBudgetFeasible(result.isBudgetFeasible());
        response.setPlatformUtility(result.getPlatformUtility());
        response.setTotalWorkerUtility(result.getTotalWorkerUtility());
        response.setAvgWorkerUtility(result.getAvgWorkerUtility());
        response.setIrSatisfactionRate(result.getIrSatisfactionRate());
        response.setPostedUnitPrice(result.getPostedUnitPrice());
        response.setWinners(winnerDtos);

        boolean runAudit = request.getIncludeAudit() == null || request.getIncludeAudit().booleanValue();
        if (runAudit) {
            IncentiveEvaluator.IncentiveEvaluationReport report =
                    incentiveEvaluator.evaluateStackelberg(bidders, cfg);
            response.setAudit(toAuditSummaryDto(report));
        }

        return ResponseEntity.ok(response);
    }

    private static StackelbergIncentiveMechanism.Mode parseStackelbergMode(String rawMode) {
        if (rawMode == null || rawMode.trim().isEmpty()) {
            return StackelbergIncentiveMechanism.Mode.STACKELBERG_POSTED_PRICE;
        }
        String normalized = rawMode.trim().toUpperCase(Locale.ROOT);
        try {
            return StackelbergIncentiveMechanism.Mode.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Unknown Stackelberg mode '" + rawMode + "'. Supported modes: "
                            + java.util.Arrays.toString(StackelbergIncentiveMechanism.Mode.values())
            );
        }
    }

    private static StackelbergSettleResponse.AuditSummaryDto toAuditSummaryDto(
            IncentiveEvaluator.IncentiveEvaluationReport report) {
        StackelbergSettleResponse.AuditSummaryDto summary = new StackelbergSettleResponse.AuditSummaryDto();
        summary.setMechanismName(report.getMechanismName());
        summary.setBidderCount(report.getBidderCount());
        summary.setWinnerCount(report.getWinnerCount());
        summary.setIrSatisfactionRate(report.getIrSatisfactionRate());
        summary.setMaxTruthfulnessRegret(report.getMaxTruthfulnessRegret());
        summary.setAvgTruthfulnessRegret(report.getAvgTruthfulnessRegret());
        summary.setTruthfulnessPassRate(report.getTruthfulnessPassRate());
        summary.setIncentiveCompatible(report.isIncentiveCompatible());
        summary.setBudgetFeasible(report.isBudgetFeasible());
        summary.setPlatformUtility(report.getPlatformUtility());
        summary.setAvgWorkerUtility(report.getAvgWorkerUtility());

        List<StackelbergSettleResponse.BidderAuditDto> bidderDtos =
                new ArrayList<>(report.getPerBidderAudits().size());
        for (IncentiveEvaluator.BidderAudit ba : report.getPerBidderAudits()) {
            StackelbergSettleResponse.BidderAuditDto dto = new StackelbergSettleResponse.BidderAuditDto();
            dto.setBidderId(ba.getBidderId());
            dto.setTrueCost(ba.getTrueCost());
            dto.setQualityValue(ba.getQualityValue());
            dto.setWonWhenTruthful(ba.isWonWhenTruthful());
            dto.setTruthfulPayment(ba.getTruthfulPayment());
            dto.setTruthfulUtility(ba.getTruthfulUtility());
            dto.setIrSatisfied(ba.isIrSatisfied());
            dto.setBestDeviationMultiplier(ba.getBestDeviationMultiplier());
            dto.setBestDeviationUtility(ba.getBestDeviationUtility());
            dto.setMaxRegret(ba.getMaxRegret());
            dto.setTruthful(ba.isTruthful());
            bidderDtos.add(dto);
        }
        summary.setPerBidderAudits(bidderDtos);
        return summary;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleIllegalArgument(IllegalArgumentException ex) {
        Map<String, String> error = new LinkedHashMap<>();
        error.put("error", ex.getMessage() != null ? ex.getMessage() : "Invalid request");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
    }

    private AaaSParticipant toKernelParticipant(String id, AssignmentRequest.ParticipantDto dto) {
        Coordinate coord = (dto.getLongitude() != null && dto.getLatitude() != null)
                ? new Coordinate(dto.getLongitude().doubleValue(), dto.getLatitude().doubleValue())
                : null;
        SkillSetCondition skills = (dto.getSkills() != null && !dto.getSkills().isEmpty())
                ? new SkillSetCondition(dto.getSkills())
                : null;
        ReliabilityCondition reliability = (dto.getReliability() != null)
                ? new ReliabilityCondition(dto.getReliability().doubleValue())
                : null;
        BudgetCondition budget = (dto.getBidCost() != null)
                ? new BudgetCondition(dto.getBidCost().doubleValue())
                : null;
        NodeCapabilityCondition nodeCapability = buildNodeCapability(dto);
        boolean available = dto.getAvailable() == null || dto.getAvailable().booleanValue();
        return new AaaSParticipant(id, coord, skills, reliability, budget, nodeCapability, available);
    }

    private static NodeCapabilityCondition buildNodeCapability(AssignmentRequest.ParticipantDto dto) {
        boolean hasAnyHeteroField = (dto.getNodeType() != null && !dto.getNodeType().trim().isEmpty())
                || dto.getBatteryLevel() != null
                || dto.getMaxRange() != null
                || dto.getSpeed() != null
                || dto.getSensingRadius() != null
                || dto.getEnergyPerDistance() != null
                || dto.getPayloadCapacity() != null;
        if (!hasAnyHeteroField) {
            return null;
        }
        NodeType nodeType = NodeType.fromString(dto.getNodeType());
        NodeCapabilityCondition defaults = NodeCapabilityCondition.defaultFor(nodeType);
        return new NodeCapabilityCondition(
                nodeType,
                dto.getBatteryLevel() != null ? dto.getBatteryLevel().doubleValue() : defaults.getBatteryLevel(),
                dto.getMaxRange() != null ? dto.getMaxRange().doubleValue() : defaults.getMaxRange(),
                dto.getSpeed() != null ? dto.getSpeed().doubleValue() : defaults.getSpeed(),
                dto.getSensingRadius() != null ? dto.getSensingRadius().doubleValue() : defaults.getSensingRadius(),
                dto.getEnergyPerDistance() != null
                        ? dto.getEnergyPerDistance().doubleValue()
                        : defaults.getEnergyPerDistance(),
                dto.getPayloadCapacity() != null
                        ? dto.getPayloadCapacity().doubleValue()
                        : defaults.getPayloadCapacity()
        );
    }

    private ArrayList<Task> buildKernelTasks(List<AssignmentRequest.TaskDto> taskDtos, List<String> taskIdsOut) {
        ArrayList<Task> tasks = new ArrayList<>();
        if (taskDtos == null || taskDtos.isEmpty()) {
            return tasks;
        }
        Map<String, SimpleTask> taskById = new LinkedHashMap<>();
        List<List<Constraint>> constraintLists = new ArrayList<>(taskDtos.size());
        List<AssignmentRequest.TaskDto> validDtos = new ArrayList<>(taskDtos.size());

        int idx = 1;
        for (AssignmentRequest.TaskDto dto : taskDtos) {
            if (dto == null) {
                continue;
            }
            String tid = (dto.getId() == null || dto.getId().trim().isEmpty())
                    ? ("t-" + idx)
                    : dto.getId().trim();
            idx++;
            List<Constraint> constraints = new ArrayList<>();
            if (dto.getLongitude() != null && dto.getLatitude() != null) {
                Coordinate loc = new Coordinate(dto.getLongitude().doubleValue(), dto.getLatitude().doubleValue());
                double radius = (dto.getRadius() != null && dto.getRadius().doubleValue() > 0.0)
                        ? dto.getRadius().doubleValue()
                        : DEFAULT_POI_RADIUS;
                if (dto.getPrivacyEpsilon() != null && dto.getPrivacyEpsilon().doubleValue() > 0.0) {
                    if (dto.getPrivacySeed() != null) {
                        constraints.add(new PrivacyLocationConstraint(
                                loc, dto.getPrivacyEpsilon().doubleValue(), radius, dto.getPrivacySeed().longValue()
                        ));
                    } else {
                        constraints.add(new PrivacyLocationConstraint(
                                loc, dto.getPrivacyEpsilon().doubleValue(), radius
                        ));
                    }
                } else {
                    constraints.add(new POIConstraint(loc, radius));
                }
            }
            if (dto.getRequiredSkills() != null && !dto.getRequiredSkills().isEmpty()) {
                constraints.add(new SkillSetConstraint(dto.getRequiredSkills()));
            }
            if (dto.getMinReliability() != null) {
                constraints.add(new ReliabilityThresholdConstraint(dto.getMinReliability().doubleValue()));
            }
            if (dto.getMaxBudget() != null) {
                constraints.add(new BudgetConstraint(dto.getMaxBudget().doubleValue()));
            }
            HeterogeneousNodeConstraint heteroConstraint = buildHeterogeneousConstraint(dto);
            if (heteroConstraint != null) {
                constraints.add(heteroConstraint);
            }
            SimpleTask task = new SimpleTask(constraints, Task.TaskDistributionType.ASSIGNMENT);
            taskIdsOut.add(tid);
            taskById.put(tid, task);
            constraintLists.add(constraints);
            validDtos.add(dto);
            tasks.add(task);
        }

        // Second pass: attach DependenceConstraints referencing resolved tasks
        for (int i = 0; i < validDtos.size(); i++) {
            List<String> depIds = validDtos.get(i).getDependencyTaskIds();
            if (depIds != null && !depIds.isEmpty()) {
                List<Task> depTasks = new ArrayList<>();
                for (String depId : depIds) {
                    if (depId != null && taskById.containsKey(depId.trim())) {
                        depTasks.add(taskById.get(depId.trim()));
                    }
                }
                if (!depTasks.isEmpty()) {
                    constraintLists.get(i).add(new DependenceConstraint(depTasks));
                }
            }
        }
        return tasks;
    }

    private static HeterogeneousNodeConstraint buildHeterogeneousConstraint(AssignmentRequest.TaskDto dto) {
        List<NodeType> allowedTypes = new ArrayList<>();
        if (dto.getAllowedNodeTypes() != null) {
            for (String rawType : dto.getAllowedNodeTypes()) {
                if (rawType != null && !rawType.trim().isEmpty()) {
                    allowedTypes.add(NodeType.fromString(rawType));
                }
            }
        }
        double minBattery = dto.getMinBatteryLevel() != null ? dto.getMinBatteryLevel().doubleValue() : 0.0;
        double minSpeed = dto.getMinSpeed() != null ? dto.getMinSpeed().doubleValue() : 0.0;
        double minSensingRadius = dto.getMinSensingRadius() != null ? dto.getMinSensingRadius().doubleValue() : 0.0;
        double minPayload = dto.getMinPayloadCapacity() != null ? dto.getMinPayloadCapacity().doubleValue() : 0.0;
        double requiredRange = dto.getRequiredRange() != null ? dto.getRequiredRange().doubleValue() : 0.0;

        HeterogeneousNodeConstraint constraint = new HeterogeneousNodeConstraint(
                allowedTypes,
                minBattery,
                minSpeed,
                minSensingRadius,
                minPayload,
                requiredRange
        );
        return constraint.isRestricted() ? constraint : null;
    }

    /**
     * Internal multi-ability participant used by the AaaS REST endpoint.
     */
    static final class AaaSParticipant extends AbstractParticipant {
        private final String id;

        @ability
        private final Coordinate location;

        @ability
        private final SkillSetCondition skills;

        @ability
        private final ReliabilityCondition reliability;

        @ability
        private final BudgetCondition budget;

        @ability
        private final NodeCapabilityCondition nodeCapability;

        AaaSParticipant(
                String id,
                Coordinate location,
                SkillSetCondition skills,
                ReliabilityCondition reliability,
                BudgetCondition budget,
                boolean available) {
            this(id, location, skills, reliability, budget, null, available);
        }

        AaaSParticipant(
                String id,
                Coordinate location,
                SkillSetCondition skills,
                ReliabilityCondition reliability,
                BudgetCondition budget,
                NodeCapabilityCondition nodeCapability,
                boolean available) {
            this.id = id;
            this.location = location;
            this.skills = skills;
            this.reliability = reliability;
            this.budget = budget;
            this.nodeCapability = nodeCapability;
            this.status = available ? ParticipantStatus.AVAILABLE : ParticipantStatus.DISABLED;
        }

        String getId() {
            return id;
        }
    }
}
