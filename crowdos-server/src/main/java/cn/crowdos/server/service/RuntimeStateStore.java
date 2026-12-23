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

import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.server.model.AssignmentEdge;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.starter.CrowdOSProperties;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Atomic JSON runtime state store under {@code ${crowdos.storage-dir}/server-state.json}.
 *
 * <p>Persists tasks, participants, assignment edges, submissions, TRO quality reports,
 * reward allocations, credibility/trusted flags, active algorithm, and hybrid step counter
 * using write-to-temp + atomic/replace move. Missing, empty, or corrupt files are handled
 * gracefully on startup recovery.</p>
 */
@Component
public class RuntimeStateStore {

    public static final String STATE_FILE_NAME = "server-state.json";

    private static final Logger LOGGER = LoggerFactory.getLogger(RuntimeStateStore.class);

    private final boolean enabled;
    private final Path storageDir;
    private final Path stateFile;
    private final ObjectMapper objectMapper;

    @Autowired
    public RuntimeStateStore(CrowdOSProperties properties) {
        this.objectMapper = createObjectMapper();
        if (properties != null && !properties.isJsonStorage()) {
            this.enabled = false;
            this.storageDir = null;
            this.stateFile = null;
        } else {
            this.enabled = true;
            Path resolvedDir = (properties != null)
                    ? properties.resolveStoragePath()
                    : new CrowdOSProperties().resolveStoragePath();
            this.storageDir = resolvedDir.toAbsolutePath().normalize();
            this.stateFile = this.storageDir.resolve(STATE_FILE_NAME);
        }
    }

    /**
     * Explicit directory constructor (primarily for unit tests and standalone wiring).
     *
     * @param storageDir directory in which {@code server-state.json} is persisted (null disables persistence)
     */
    public RuntimeStateStore(Path storageDir) {
        this.objectMapper = createObjectMapper();
        if (storageDir == null) {
            this.enabled = false;
            this.storageDir = null;
            this.stateFile = null;
        } else {
            this.enabled = true;
            this.storageDir = storageDir.toAbsolutePath().normalize();
            this.stateFile = this.storageDir.resolve(STATE_FILE_NAME);
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public Path getStorageDir() {
        return storageDir;
    }

    public Path getStateFile() {
        return stateFile;
    }

    public String getStorageDirString() {
        return storageDir == null ? "" : storageDir.toString();
    }

    /**
     * Loads the persisted runtime state from disk if present and readable.
     * Missing, empty, or corrupt files return {@link Optional#empty()} without throwing.
     *
     * @return optional recovered {@link PersistedRuntimeState}
     */
    public synchronized Optional<PersistedRuntimeState> load() {
        if (!enabled || stateFile == null || !Files.exists(stateFile)) {
            return Optional.empty();
        }
        try {
            if (Files.isDirectory(stateFile) || Files.size(stateFile) == 0L) {
                return Optional.empty();
            }
            PersistedRuntimeState loaded = objectMapper.readValue(stateFile.toFile(), PersistedRuntimeState.class);
            if (loaded == null) {
                return Optional.empty();
            }
            return Optional.of(loaded);
        } catch (IOException | RuntimeException ex) {
            LOGGER.warn("Ignoring unreadable or corrupt runtime state file {}: {}", stateFile, ex.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Atomically persists the provided {@link PersistedRuntimeState} to {@code server-state.json}.
     *
     * @param state runtime state snapshot to save
     */
    public synchronized void save(PersistedRuntimeState state) {
        if (!enabled || stateFile == null || state == null) {
            return;
        }
        state.setSavedAtEpochMs(System.currentTimeMillis());
        Path tempFile = null;
        try {
            if (storageDir != null && !Files.exists(storageDir)) {
                Files.createDirectories(storageDir);
            }
            tempFile = Files.createTempFile(storageDir, STATE_FILE_NAME + ".", ".tmp");
            objectMapper.writeValue(tempFile.toFile(), state);
            try {
                Files.move(tempFile, stateFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFallback) {
                Files.move(tempFile, stateFile, StandardCopyOption.REPLACE_EXISTING);
            }
            tempFile = null;
        } catch (IOException ex) {
            LOGGER.error("Failed to persist CrowdOS runtime state to {}: {}", stateFile, ex.getMessage());
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Best-effort temp cleanup
                }
            }
        }
    }

    /**
     * Writes an empty clean state snapshot preserving only the provided active algorithm name.
     *
     * @param activeAlgorithm active algorithm name to retain
     */
    public synchronized void clear(String activeAlgorithm) {
        if (!enabled || stateFile == null) {
            return;
        }
        PersistedRuntimeState empty = new PersistedRuntimeState();
        empty.setActiveAlgorithm(activeAlgorithm == null ? "DefaultAlgo" : activeAlgorithm);
        save(empty);
    }

    private static ObjectMapper createObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        return mapper;
    }

    /**
     * JSON-serializable snapshot of all live server runtime state.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PersistedRuntimeState {

        private int schemaVersion = 1;
        private String activeAlgorithm = "DefaultAlgo";
        private int stepNumber;
        private long taskSequence;
        private long participantSequence;
        private long savedAtEpochMs;
        private boolean privacyEnabled = false;
        private double privacyEpsilon = 0.5;
        private long privacySeed = 42L;
        private List<LiveTaskView> tasks = new ArrayList<>();
        private List<LiveParticipantView> participants = new ArrayList<>();
        private List<AssignmentEdge> assignments = new ArrayList<>();
        private List<TaskSubmission> submissions = new ArrayList<>();
        private Map<String, Integer> completedSubmissionsByParticipant = new LinkedHashMap<>();

        public PersistedRuntimeState() {
        }

        public int getSchemaVersion() {
            return schemaVersion;
        }

        public void setSchemaVersion(int schemaVersion) {
            this.schemaVersion = schemaVersion;
        }

        public String getActiveAlgorithm() {
            return activeAlgorithm;
        }

        public void setActiveAlgorithm(String activeAlgorithm) {
            this.activeAlgorithm = activeAlgorithm;
        }

        public int getStepNumber() {
            return stepNumber;
        }

        public void setStepNumber(int stepNumber) {
            this.stepNumber = Math.max(0, stepNumber);
        }

        public long getTaskSequence() {
            return taskSequence;
        }

        public void setTaskSequence(long taskSequence) {
            this.taskSequence = Math.max(0L, taskSequence);
        }

        public long getParticipantSequence() {
            return participantSequence;
        }

        public void setParticipantSequence(long participantSequence) {
            this.participantSequence = Math.max(0L, participantSequence);
        }

        public long getSavedAtEpochMs() {
            return savedAtEpochMs;
        }

        public void setSavedAtEpochMs(long savedAtEpochMs) {
            this.savedAtEpochMs = savedAtEpochMs;
        }

        public boolean isPrivacyEnabled() {
            return privacyEnabled;
        }

        public void setPrivacyEnabled(boolean privacyEnabled) {
            this.privacyEnabled = privacyEnabled;
        }

        public double getPrivacyEpsilon() {
            return privacyEpsilon;
        }

        public void setPrivacyEpsilon(double privacyEpsilon) {
            if (Double.isFinite(privacyEpsilon) && privacyEpsilon > 0.0) {
                this.privacyEpsilon = privacyEpsilon;
            }
        }

        public long getPrivacySeed() {
            return privacySeed;
        }

        public void setPrivacySeed(long privacySeed) {
            this.privacySeed = privacySeed;
        }

        public List<LiveTaskView> getTasks() {
            return tasks;
        }

        public void setTasks(List<LiveTaskView> tasks) {
            this.tasks = tasks == null ? new ArrayList<LiveTaskView>() : new ArrayList<>(tasks);
        }

        public List<LiveParticipantView> getParticipants() {
            return participants;
        }

        public void setParticipants(List<LiveParticipantView> participants) {
            this.participants = participants == null
                    ? new ArrayList<LiveParticipantView>()
                    : new ArrayList<>(participants);
        }

        public List<AssignmentEdge> getAssignments() {
            return assignments;
        }

        public void setAssignments(List<AssignmentEdge> assignments) {
            this.assignments = assignments == null
                    ? new ArrayList<AssignmentEdge>()
                    : new ArrayList<>(assignments);
        }

        public List<TaskSubmission> getSubmissions() {
            return submissions;
        }

        public void setSubmissions(List<TaskSubmission> submissions) {
            this.submissions = submissions == null
                    ? new ArrayList<TaskSubmission>()
                    : new ArrayList<>(submissions);
        }

        public Map<String, Integer> getCompletedSubmissionsByParticipant() {
            return completedSubmissionsByParticipant;
        }

        public void setCompletedSubmissionsByParticipant(Map<String, Integer> completedSubmissionsByParticipant) {
            this.completedSubmissionsByParticipant = completedSubmissionsByParticipant == null
                    ? new LinkedHashMap<String, Integer>()
                    : new LinkedHashMap<>(completedSubmissionsByParticipant);
        }
    }
}
