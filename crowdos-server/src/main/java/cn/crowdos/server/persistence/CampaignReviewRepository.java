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
 * limitations under the License.
 */
package cn.crowdos.server.persistence;

import cn.crowdos.server.model.CampaignDetail;
import cn.crowdos.server.model.CampaignSummary;
import cn.crowdos.server.model.ExperimentRunRecord;
import cn.crowdos.server.model.SubmissionReviewRecord;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.WorkerProfileResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * JDBC repository managing permanent campaign archives ({@code crowdos_campaigns}), worker
 * reputation profiles ({@code crowdos_worker_profiles}), submission quality reviews including AI
 * pre-review scores ({@code crowdos_submission_reviews}), and benchmark/sweep experiment records
 * ({@code crowdos_experiment_runs}).
 */
public class CampaignReviewRepository {

    private static final Logger LOGGER = LoggerFactory.getLogger(CampaignReviewRepository.class);

    private final JdbcConnectionManager connectionManager;

    public CampaignReviewRepository(JdbcConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    // -------------------------------------------------------------------------
    // crowdos_campaigns
    // -------------------------------------------------------------------------

    public void saveCampaign(CampaignSummary summary, String snapshotJson) {
        if (summary == null || summary.getCampaignId() == null || summary.getCampaignId().trim().isEmpty()) {
            throw new IllegalArgumentException("CampaignSummary with non-blank campaignId is required");
        }
        String campaignId = JdbcHelper.trimToMax(summary.getCampaignId(), 64);
        String name = JdbcHelper.trimToMax(summary.getName(), 255);
        if (name == null) {
            name = campaignId;
        }
        String description = JdbcHelper.trimToMax(summary.getDescription(), 1024);
        String status = JdbcHelper.trimToMax(summary.getStatus(), 32);
        if (status == null) {
            status = "ACTIVE";
        }
        String workspaceId = JdbcHelper.trimToMax(summary.getWorkspaceId(), 64);
        if (workspaceId == null) {
            workspaceId = V16Models.DEFAULT_WORKSPACE_ID;
        }
        long createdAt = summary.getCreatedAt() > 0L ? summary.getCreatedAt() : System.currentTimeMillis();
        boolean pg = connectionManager.isPostgresDialect();

        try (Connection conn = connectionManager.openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_campaigns "
                            + "SET name = ?, description = ?, status = ?, created_at = ?, archived_at = ?, "
                            + "task_count = ?, completed_task_count = ?, submission_count = ?, "
                            + "total_reward_paid = ?, snapshot_json = ?, workspace_id = ? "
                            + "WHERE campaign_id = ?")) {
                ps.setString(1, name);
                JdbcHelper.setNullableString(ps, 2, description);
                ps.setString(3, status);
                ps.setLong(4, createdAt);
                JdbcHelper.setNullableLong(ps, 5, summary.getArchivedAt());
                ps.setInt(6, Math.max(0, summary.getTaskCount()));
                ps.setInt(7, Math.max(0, summary.getCompletedTaskCount()));
                ps.setInt(8, Math.max(0, summary.getSubmissionCount()));
                ps.setDouble(9, JdbcHelper.safeFinite(summary.getTotalRewardPaid(), 0.0));
                JdbcHelper.setNullableClob(ps, 10, snapshotJson, pg);
                ps.setString(11, workspaceId);
                ps.setString(12, campaignId);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_campaigns "
                                + "(campaign_id, name, description, status, created_at, archived_at, "
                                + "task_count, completed_task_count, submission_count, total_reward_paid, "
                                + "snapshot_json, workspace_id) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, campaignId);
                    ps.setString(2, name);
                    JdbcHelper.setNullableString(ps, 3, description);
                    ps.setString(4, status);
                    ps.setLong(5, createdAt);
                    JdbcHelper.setNullableLong(ps, 6, summary.getArchivedAt());
                    ps.setInt(7, Math.max(0, summary.getTaskCount()));
                    ps.setInt(8, Math.max(0, summary.getCompletedTaskCount()));
                    ps.setInt(9, Math.max(0, summary.getSubmissionCount()));
                    ps.setDouble(10, JdbcHelper.safeFinite(summary.getTotalRewardPaid(), 0.0));
                    JdbcHelper.setNullableClob(ps, 11, snapshotJson, pg);
                    ps.setString(12, workspaceId);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save campaign " + campaignId + " in H2: " + ex.getMessage(), ex);
        }
    }

    public List<CampaignSummary> listCampaigns() {
        List<CampaignSummary> list = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT campaign_id, name, description, status, created_at, archived_at, "
                             + "task_count, completed_task_count, submission_count, total_reward_paid, workspace_id "
                             + "FROM crowdos_campaigns "
                             + "ORDER BY COALESCE(archived_at, created_at) DESC, created_at DESC, campaign_id DESC");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapCampaignSummary(rs));
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list campaigns from H2: " + ex.getMessage(), ex);
        }
    }

    public Optional<CampaignDetail> findCampaign(String campaignId) {
        if (campaignId == null || campaignId.trim().isEmpty()) {
            return Optional.empty();
        }
        String trimmed = campaignId.trim();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT campaign_id, name, description, status, created_at, archived_at, "
                             + "task_count, completed_task_count, submission_count, total_reward_paid, "
                             + "workspace_id, snapshot_json "
                             + "FROM crowdos_campaigns WHERE campaign_id = ?")) {
            ps.setString(1, trimmed);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    CampaignDetail detail = new CampaignDetail(mapCampaignSummary(rs));
                    detail.setSnapshotJson(rs.getString("snapshot_json"));
                    return Optional.of(detail);
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find campaign " + trimmed + " in H2: " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // crowdos_worker_profiles
    // -------------------------------------------------------------------------

    public void saveWorkerProfile(WorkerProfileResponse profile) {
        if (profile == null || profile.getParticipantId() == null || profile.getParticipantId().trim().isEmpty()) {
            throw new IllegalArgumentException("WorkerProfileResponse with non-blank participantId is required");
        }
        String pid = JdbcHelper.trimToMax(profile.getParticipantId(), 64);
        String displayName = JdbcHelper.trimToMax(profile.getDisplayName(), 255);
        if (displayName == null) {
            displayName = pid;
        }
        String nodeType = JdbcHelper.trimToMax(profile.getNodeType(), 32);
        if (nodeType == null) {
            nodeType = "HUMAN";
        }
        String skillsJson = JdbcHelper.serializeStringList(profile.getSkills());
        String workerTier = V16Models.WorkerTier.fromString(
                profile.getWorkerTier(), V16Models.WorkerTier.TRAINEE
        ).name();
        int goldAttempts = Math.max(0, profile.getGoldAttempts());
        int goldPassed = Math.max(0, profile.getGoldPassed());
        long now = System.currentTimeMillis();
        long firstSeen = profile.getFirstSeenAt() > 0L ? profile.getFirstSeenAt() : now;
        long lastSeen = profile.getLastSeenAt() > 0L ? profile.getLastSeenAt() : now;
        boolean pg = connectionManager.isPostgresDialect();

        try (Connection conn = connectionManager.openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_worker_profiles "
                            + "SET display_name = ?, node_type = ?, skills_json = ?, "
                            + "cumulative_credibility = ?, cumulative_reliability = ?, cumulative_reward = ?, "
                            + "total_completed_tasks = ?, total_approved_submissions = ?, "
                            + "total_rejected_submissions = ?, first_seen_at = ?, last_seen_at = ?, "
                            + "worker_tier = ?, gold_attempts = ?, gold_passed = ? "
                            + "WHERE participant_id = ?")) {
                ps.setString(1, displayName);
                ps.setString(2, nodeType);
                JdbcHelper.setNullableClob(ps, 3, skillsJson, pg);
                ps.setDouble(4, JdbcHelper.safeFinite(profile.getCumulativeCredibility(), 60.0));
                ps.setDouble(5, JdbcHelper.safeFinite(profile.getCumulativeReliability(), 0.6));
                ps.setDouble(6, JdbcHelper.safeFinite(profile.getCumulativeReward(), 0.0));
                ps.setInt(7, Math.max(0, profile.getTotalCompletedTasks()));
                ps.setInt(8, Math.max(0, profile.getTotalApprovedSubmissions()));
                ps.setInt(9, Math.max(0, profile.getTotalRejectedSubmissions()));
                ps.setLong(10, firstSeen);
                ps.setLong(11, lastSeen);
                ps.setString(12, workerTier);
                ps.setInt(13, goldAttempts);
                ps.setInt(14, goldPassed);
                ps.setString(15, pid);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_worker_profiles "
                                + "(participant_id, display_name, node_type, skills_json, "
                                + "cumulative_credibility, cumulative_reliability, cumulative_reward, "
                                + "total_completed_tasks, total_approved_submissions, total_rejected_submissions, "
                                + "first_seen_at, last_seen_at, worker_tier, gold_attempts, gold_passed) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, pid);
                    ps.setString(2, displayName);
                    ps.setString(3, nodeType);
                    JdbcHelper.setNullableClob(ps, 4, skillsJson, pg);
                    ps.setDouble(5, JdbcHelper.safeFinite(profile.getCumulativeCredibility(), 60.0));
                    ps.setDouble(6, JdbcHelper.safeFinite(profile.getCumulativeReliability(), 0.6));
                    ps.setDouble(7, JdbcHelper.safeFinite(profile.getCumulativeReward(), 0.0));
                    ps.setInt(8, Math.max(0, profile.getTotalCompletedTasks()));
                    ps.setInt(9, Math.max(0, profile.getTotalApprovedSubmissions()));
                    ps.setInt(10, Math.max(0, profile.getTotalRejectedSubmissions()));
                    ps.setLong(11, firstSeen);
                    ps.setLong(12, lastSeen);
                    ps.setString(13, workerTier);
                    ps.setInt(14, goldAttempts);
                    ps.setInt(15, goldPassed);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save worker profile " + pid + " in H2: " + ex.getMessage(), ex);
        }
    }

    public Optional<WorkerProfileResponse> findWorkerProfile(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            return Optional.empty();
        }
        String trimmed = participantId.trim();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT participant_id, display_name, node_type, skills_json, "
                             + "cumulative_credibility, cumulative_reliability, cumulative_reward, "
                             + "total_completed_tasks, total_approved_submissions, total_rejected_submissions, "
                             + "first_seen_at, last_seen_at, worker_tier, gold_attempts, gold_passed "
                             + "FROM crowdos_worker_profiles WHERE participant_id = ?")) {
            ps.setString(1, trimmed);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapWorkerProfile(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException(
                    "Failed to find worker profile " + trimmed + " in H2: " + ex.getMessage(), ex
            );
        }
    }

    public List<WorkerProfileResponse> listWorkerProfiles() {
        List<WorkerProfileResponse> list = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT participant_id, display_name, node_type, skills_json, "
                             + "cumulative_credibility, cumulative_reliability, cumulative_reward, "
                             + "total_completed_tasks, total_approved_submissions, total_rejected_submissions, "
                             + "first_seen_at, last_seen_at, worker_tier, gold_attempts, gold_passed "
                             + "FROM crowdos_worker_profiles "
                             + "ORDER BY cumulative_reward DESC, cumulative_credibility DESC, last_seen_at DESC");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapWorkerProfile(rs));
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list worker profiles from H2: " + ex.getMessage(), ex);
        }
    }

    public boolean deleteWorkerProfile(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            return false;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "DELETE FROM crowdos_worker_profiles WHERE participant_id = ?")) {
            ps.setString(1, participantId.trim());
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to delete worker profile in H2: " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // crowdos_submission_reviews
    // -------------------------------------------------------------------------

    public void saveSubmissionReview(SubmissionReviewRecord record) {
        if (record == null || record.getReviewId() == null || record.getReviewId().trim().isEmpty()) {
            throw new IllegalArgumentException("SubmissionReviewRecord with non-blank reviewId is required");
        }
        String reviewId = JdbcHelper.trimToMax(record.getReviewId(), 64);
        String campaignId = JdbcHelper.trimToMax(record.getCampaignId(), 64);
        String taskId = JdbcHelper.trimToMax(record.getTaskId(), 64);
        String submissionId = JdbcHelper.trimToMax(record.getSubmissionId(), 64);
        String participantId = JdbcHelper.trimToMax(record.getParticipantId(), 64);
        String decision = JdbcHelper.trimToMax(record.getDecision(), 32);
        if (taskId == null || submissionId == null || participantId == null || decision == null) {
            throw new IllegalArgumentException("taskId, submissionId, participantId, and decision are required");
        }
        String reason = JdbcHelper.trimToMax(record.getReason(), 1024);
        String reviewer = JdbcHelper.trimToMax(record.getReviewer(), 128);
        long reviewedAt = record.getReviewedAt() > 0L ? record.getReviewedAt() : System.currentTimeMillis();
        String aiStatus = JdbcHelper.trimToMax(record.getAiReviewStatus(), 32);
        String aiSummary = JdbcHelper.trimToMax(record.getAiReviewSummary(), 1024);

        try (Connection conn = connectionManager.openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_submission_reviews "
                            + "SET campaign_id = ?, task_id = ?, submission_id = ?, participant_id = ?, "
                            + "decision = ?, reason = ?, credibility_delta = ?, distance_to_task = ?, "
                            + "distance_warning = ?, reviewer = ?, reviewed_at = ?, "
                            + "ai_review_status = ?, ai_review_score = ?, ai_review_summary = ? "
                            + "WHERE review_id = ?")) {
                JdbcHelper.setNullableString(ps, 1, campaignId);
                ps.setString(2, taskId);
                ps.setString(3, submissionId);
                ps.setString(4, participantId);
                ps.setString(5, decision);
                JdbcHelper.setNullableString(ps, 6, reason);
                ps.setDouble(7, JdbcHelper.safeFinite(record.getCredibilityDelta(), 0.0));
                JdbcHelper.setNullableDouble(ps, 8, record.getDistanceToTask());
                ps.setBoolean(9, record.isDistanceWarning());
                JdbcHelper.setNullableString(ps, 10, reviewer);
                ps.setLong(11, reviewedAt);
                JdbcHelper.setNullableString(ps, 12, aiStatus);
                JdbcHelper.setNullableDouble(ps, 13, record.getAiReviewScore());
                JdbcHelper.setNullableString(ps, 14, aiSummary);
                ps.setString(15, reviewId);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_submission_reviews "
                                + "(review_id, campaign_id, task_id, submission_id, participant_id, decision, "
                                + "reason, credibility_delta, distance_to_task, distance_warning, reviewer, reviewed_at, "
                                + "ai_review_status, ai_review_score, ai_review_summary) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, reviewId);
                    JdbcHelper.setNullableString(ps, 2, campaignId);
                    ps.setString(3, taskId);
                    ps.setString(4, submissionId);
                    ps.setString(5, participantId);
                    ps.setString(6, decision);
                    JdbcHelper.setNullableString(ps, 7, reason);
                    ps.setDouble(8, JdbcHelper.safeFinite(record.getCredibilityDelta(), 0.0));
                    JdbcHelper.setNullableDouble(ps, 9, record.getDistanceToTask());
                    ps.setBoolean(10, record.isDistanceWarning());
                    JdbcHelper.setNullableString(ps, 11, reviewer);
                    ps.setLong(12, reviewedAt);
                    JdbcHelper.setNullableString(ps, 13, aiStatus);
                    JdbcHelper.setNullableDouble(ps, 14, record.getAiReviewScore());
                    JdbcHelper.setNullableString(ps, 15, aiSummary);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException(
                    "Failed to save submission review " + reviewId + " in H2: " + ex.getMessage(), ex
            );
        }
    }

    public Optional<SubmissionReviewRecord> findSubmissionReview(String reviewId) {
        if (reviewId == null || reviewId.trim().isEmpty()) {
            return Optional.empty();
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT review_id, campaign_id, task_id, submission_id, participant_id, decision, "
                             + "reason, credibility_delta, distance_to_task, distance_warning, reviewer, reviewed_at, "
                             + "ai_review_status, ai_review_score, ai_review_summary "
                             + "FROM crowdos_submission_reviews WHERE review_id = ?")) {
            ps.setString(1, reviewId.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapSubmissionReview(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find submission review in H2: " + ex.getMessage(), ex);
        }
    }

    public List<SubmissionReviewRecord> listSubmissionReviews(String campaignId, String taskId) {
        String cleanCampaign = JdbcHelper.trimToMax(campaignId, 64);
        String cleanTask = JdbcHelper.trimToMax(taskId, 64);
        StringBuilder sql = new StringBuilder(
                "SELECT review_id, campaign_id, task_id, submission_id, participant_id, decision, "
                        + "reason, credibility_delta, distance_to_task, distance_warning, reviewer, reviewed_at, "
                        + "ai_review_status, ai_review_score, ai_review_summary "
                        + "FROM crowdos_submission_reviews WHERE 1=1"
        );
        List<String> params = new ArrayList<>();
        if (cleanCampaign != null) {
            sql.append(" AND campaign_id = ?");
            params.add(cleanCampaign);
        }
        if (cleanTask != null) {
            sql.append(" AND task_id = ?");
            params.add(cleanTask);
        }
        sql.append(" ORDER BY reviewed_at DESC, review_id DESC");

        List<SubmissionReviewRecord> list = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setString(i + 1, params.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapSubmissionReview(rs));
                }
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list submission reviews from H2: " + ex.getMessage(), ex);
        }
    }

    public int assignCampaignToActiveReviews(String campaignId) {
        String cleanCampaign = JdbcHelper.trimToMax(campaignId, 64);
        if (cleanCampaign == null) {
            return 0;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE crowdos_submission_reviews SET campaign_id = ? WHERE campaign_id IS NULL")) {
            ps.setString(1, cleanCampaign);
            return ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to assign campaign to submission reviews: " + ex.getMessage(), ex);
        }
    }

    public void updateSubmissionAiReview(
            String taskId,
            String submissionId,
            String aiStatus,
            Double aiScore,
            String aiSummary) {
        String cleanTask = JdbcHelper.trimToMax(taskId, 64);
        String cleanSub = JdbcHelper.trimToMax(submissionId, 64);
        if (cleanTask == null || cleanSub == null) {
            return;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE crowdos_submission_reviews "
                             + "SET ai_review_status = ?, ai_review_score = ?, ai_review_summary = ? "
                             + "WHERE task_id = ? AND submission_id = ?")) {
            JdbcHelper.setNullableString(ps, 1, JdbcHelper.trimToMax(aiStatus, 32));
            JdbcHelper.setNullableDouble(ps, 2, aiScore);
            JdbcHelper.setNullableString(ps, 3, JdbcHelper.trimToMax(aiSummary, 1024));
            ps.setString(4, cleanTask);
            ps.setString(5, cleanSub);
            ps.executeUpdate();
        } catch (SQLException ex) {
            LOGGER.warn("Failed to update AI review metadata for submission {}: {}", cleanSub, ex.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // crowdos_experiment_runs
    // -------------------------------------------------------------------------

    public void saveExperimentRun(ExperimentRunRecord record) {
        if (record == null || record.getRunId() == null || record.getRunId().trim().isEmpty()) {
            throw new IllegalArgumentException("ExperimentRunRecord with non-blank runId is required");
        }
        String runId = JdbcHelper.trimToMax(record.getRunId(), 64);
        String campaignId = JdbcHelper.trimToMax(record.getCampaignId(), 64);
        String kind = JdbcHelper.trimToMax(record.getKind(), 64);
        String title = JdbcHelper.trimToMax(record.getTitle(), 255);
        if (kind == null) {
            kind = "BENCHMARK";
        }
        if (title == null) {
            title = runId;
        }
        String summaryJson = record.getSummaryJson();
        if ((summaryJson == null || summaryJson.trim().isEmpty())
                && record.getSummary() != null && !record.getSummary().isEmpty()) {
            summaryJson = JdbcHelper.serializeObject(record.getSummary());
        }
        long createdAt = record.getCreatedAt() > 0L ? record.getCreatedAt() : System.currentTimeMillis();
        boolean pg = connectionManager.isPostgresDialect();

        try (Connection conn = connectionManager.openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_experiment_runs "
                            + "SET campaign_id = ?, kind = ?, title = ?, summary_json = ?, created_at = ? "
                            + "WHERE run_id = ?")) {
                JdbcHelper.setNullableString(ps, 1, campaignId);
                ps.setString(2, kind);
                ps.setString(3, title);
                JdbcHelper.setNullableClob(ps, 4, summaryJson, pg);
                ps.setLong(5, createdAt);
                ps.setString(6, runId);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_experiment_runs "
                                + "(run_id, campaign_id, kind, title, summary_json, created_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, runId);
                    JdbcHelper.setNullableString(ps, 2, campaignId);
                    ps.setString(3, kind);
                    ps.setString(4, title);
                    JdbcHelper.setNullableClob(ps, 5, summaryJson, pg);
                    ps.setLong(6, createdAt);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save experiment run " + runId + " in H2: " + ex.getMessage(), ex);
        }
    }

    public Optional<ExperimentRunRecord> findExperimentRun(String runId) {
        if (runId == null || runId.trim().isEmpty()) {
            return Optional.empty();
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT run_id, campaign_id, kind, title, summary_json, created_at "
                             + "FROM crowdos_experiment_runs WHERE run_id = ?")) {
            ps.setString(1, runId.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapExperimentRun(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find experiment run in H2: " + ex.getMessage(), ex);
        }
    }

    public List<ExperimentRunRecord> listExperimentRuns(String campaignId, String kind, int limit) {
        String cleanCampaign = JdbcHelper.trimToMax(campaignId, 64);
        String cleanKind = JdbcHelper.trimToMax(kind, 64);
        int effectiveLimit = limit <= 0 ? 100 : Math.min(limit, 500);

        StringBuilder sql = new StringBuilder(
                "SELECT run_id, campaign_id, kind, title, summary_json, created_at "
                        + "FROM crowdos_experiment_runs WHERE 1=1"
        );
        List<String> params = new ArrayList<>();
        if (cleanCampaign != null) {
            sql.append(" AND campaign_id = ?");
            params.add(cleanCampaign);
        }
        if (cleanKind != null) {
            sql.append(" AND kind = ?");
            params.add(cleanKind);
        }
        sql.append(" ORDER BY created_at DESC, run_id DESC");

        List<ExperimentRunRecord> list = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setString(i + 1, params.get(i));
            }
            ps.setMaxRows(effectiveLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapExperimentRun(rs));
                }
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list experiment runs from H2: " + ex.getMessage(), ex);
        }
    }

    public int assignCampaignToActiveExperimentRuns(String campaignId) {
        String cleanCampaign = JdbcHelper.trimToMax(campaignId, 64);
        if (cleanCampaign == null) {
            return 0;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE crowdos_experiment_runs SET campaign_id = ? WHERE campaign_id IS NULL")) {
            ps.setString(1, cleanCampaign);
            return ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to assign campaign to experiment runs: " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // Row Mappers
    // -------------------------------------------------------------------------

    private static CampaignSummary mapCampaignSummary(ResultSet rs) throws SQLException {
        CampaignSummary s = new CampaignSummary();
        s.setCampaignId(rs.getString("campaign_id"));
        s.setName(rs.getString("name"));
        s.setDescription(rs.getString("description"));
        s.setStatus(rs.getString("status"));
        s.setCreatedAt(rs.getLong("created_at"));
        s.setArchivedAt(JdbcHelper.readNullableLong(rs, "archived_at"));
        s.setTaskCount(rs.getInt("task_count"));
        s.setCompletedTaskCount(rs.getInt("completed_task_count"));
        s.setSubmissionCount(rs.getInt("submission_count"));
        s.setTotalRewardPaid(rs.getDouble("total_reward_paid"));
        s.setWorkspaceId(rs.getString("workspace_id"));
        return s;
    }

    private static WorkerProfileResponse mapWorkerProfile(ResultSet rs) throws SQLException {
        WorkerProfileResponse p = new WorkerProfileResponse();
        p.setParticipantId(rs.getString("participant_id"));
        p.setDisplayName(rs.getString("display_name"));
        p.setNodeType(rs.getString("node_type"));
        p.setSkills(JdbcHelper.deserializeStringList(rs.getString("skills_json")));
        p.setCumulativeCredibility(rs.getDouble("cumulative_credibility"));
        p.setCumulativeReliability(rs.getDouble("cumulative_reliability"));
        p.setCumulativeReward(rs.getDouble("cumulative_reward"));
        p.setTotalCompletedTasks(rs.getInt("total_completed_tasks"));
        p.setTotalApprovedSubmissions(rs.getInt("total_approved_submissions"));
        p.setTotalRejectedSubmissions(rs.getInt("total_rejected_submissions"));
        p.setFirstSeenAt(rs.getLong("first_seen_at"));
        p.setLastSeenAt(rs.getLong("last_seen_at"));
        p.setWorkerTier(rs.getString("worker_tier"));
        Integer attempts = JdbcHelper.readNullableInt(rs, "gold_attempts");
        Integer passed = JdbcHelper.readNullableInt(rs, "gold_passed");
        p.setGoldAttempts(attempts == null ? 0 : attempts.intValue());
        p.setGoldPassed(passed == null ? 0 : passed.intValue());
        return p;
    }

    private static SubmissionReviewRecord mapSubmissionReview(ResultSet rs) throws SQLException {
        SubmissionReviewRecord r = new SubmissionReviewRecord();
        r.setReviewId(rs.getString("review_id"));
        r.setCampaignId(rs.getString("campaign_id"));
        r.setTaskId(rs.getString("task_id"));
        r.setSubmissionId(rs.getString("submission_id"));
        r.setParticipantId(rs.getString("participant_id"));
        r.setDecision(rs.getString("decision"));
        r.setReason(rs.getString("reason"));
        r.setCredibilityDelta(rs.getDouble("credibility_delta"));
        r.setDistanceToTask(JdbcHelper.readNullableDouble(rs, "distance_to_task"));
        r.setDistanceWarning(rs.getBoolean("distance_warning"));
        r.setReviewer(rs.getString("reviewer"));
        r.setReviewedAt(rs.getLong("reviewed_at"));
        r.setAiReviewStatus(rs.getString("ai_review_status"));
        r.setAiReviewScore(JdbcHelper.readNullableDouble(rs, "ai_review_score"));
        r.setAiReviewSummary(rs.getString("ai_review_summary"));
        return r;
    }

    private static ExperimentRunRecord mapExperimentRun(ResultSet rs) throws SQLException {
        ExperimentRunRecord r = new ExperimentRunRecord();
        r.setRunId(rs.getString("run_id"));
        r.setCampaignId(rs.getString("campaign_id"));
        r.setKind(rs.getString("kind"));
        r.setTitle(rs.getString("title"));
        String summaryJson = rs.getString("summary_json");
        r.setSummaryJson(summaryJson);
        r.setSummary(JdbcHelper.deserializeMap(summaryJson));
        r.setCreatedAt(rs.getLong("created_at"));
        return r;
    }
}
