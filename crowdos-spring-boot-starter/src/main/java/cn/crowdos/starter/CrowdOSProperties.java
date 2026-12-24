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
package cn.crowdos.starter;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Externalized Spring Boot configuration properties for CrowdOS auto-configuration.
 *
 * <p>Bound from properties prefixed with {@code crowdos.*} (for example,
 * {@code crowdos.default-algorithm}, {@code crowdos.storage-type}, and
 * {@code crowdos.storage-dir}).</p>
 */
@ConfigurationProperties(prefix = "crowdos")
public class CrowdOSProperties {

    /**
     * Storage backend strategy for {@code crowdos-dataservice} repositories.
     */
    public enum StorageType {
        /**
         * Thread-safe in-memory repositories ({@code InMemory*Repository}).
         */
        MEMORY,
        /**
         * Atomic JSON file-backed repositories ({@code JsonFile*Repository}).
         */
        JSON,
        /**
         * Embedded H2 database persistence (used by {@code crowdos-server}; starter repositories fall back to in-memory).
         */
        H2,
        /**
         * External PostgreSQL JDBC database persistence (used by {@code crowdos-server}; starter repositories fall back to in-memory).
         */
        POSTGRES
    }

    /**
     * Default algorithm name selected after kernel initialization when non-blank and registered.
     */
    private String defaultAlgorithm = "DefaultAlgo";

    /**
     * Whether {@link cn.crowdos.kernel.CrowdKernel#initial()} should be invoked automatically on startup.
     */
    private boolean autoInitializeKernel = true;

    /**
     * Repository persistence backend used when {@code crowdos-dataservice} is on the classpath.
     */
    private StorageType storageType = StorageType.MEMORY;

    /**
     * Directory path used to store persistent files when {@link #storageType} is {@link StorageType#JSON} or {@link StorageType#H2}.
     */
    private String storageDir = "crowdos-data";

    /**
     * Quality score threshold at or above which participants earn credibility in {@code QualityFeedbackService}.
     */
    private double goodQualityThreshold = 0.7;

    /**
     * Quality score threshold below which participants are penalized in {@code QualityFeedbackService}.
     */
    private double badQualityThreshold = 0.4;

    /**
     * Whether to attach an SLF4J lifecycle event logging listener to {@link cn.crowdos.kernel.event.KernelEventBus}.
     */
    private boolean enableEventLogging = false;

    public String getDefaultAlgorithm() {
        return defaultAlgorithm;
    }

    public void setDefaultAlgorithm(String defaultAlgorithm) {
        this.defaultAlgorithm = defaultAlgorithm;
    }

    public boolean isAutoInitializeKernel() {
        return autoInitializeKernel;
    }

    public void setAutoInitializeKernel(boolean autoInitializeKernel) {
        this.autoInitializeKernel = autoInitializeKernel;
    }

    public StorageType getStorageType() {
        return storageType;
    }

    public void setStorageType(StorageType storageType) {
        this.storageType = storageType;
    }

    public String getStorageDir() {
        return storageDir;
    }

    public void setStorageDir(String storageDir) {
        this.storageDir = storageDir;
    }

    public double getGoodQualityThreshold() {
        return goodQualityThreshold;
    }

    public void setGoodQualityThreshold(double goodQualityThreshold) {
        this.goodQualityThreshold = goodQualityThreshold;
    }

    public double getBadQualityThreshold() {
        return badQualityThreshold;
    }

    public void setBadQualityThreshold(double badQualityThreshold) {
        this.badQualityThreshold = badQualityThreshold;
    }

    public boolean isEnableEventLogging() {
        return enableEventLogging;
    }

    public void setEnableEventLogging(boolean enableEventLogging) {
        this.enableEventLogging = enableEventLogging;
    }

    /**
     * Returns {@code true} when {@link #defaultAlgorithm} contains non-whitespace characters.
     *
     * @return {@code true} if a default algorithm name is configured
     */
    public boolean hasDefaultAlgorithm() {
        return defaultAlgorithm != null && !defaultAlgorithm.trim().isEmpty();
    }

    /**
     * Returns the trimmed {@link #defaultAlgorithm}, or an empty string if unset or blank.
     *
     * @return trimmed default algorithm name
     */
    public String getTrimmedDefaultAlgorithm() {
        return hasDefaultAlgorithm() ? defaultAlgorithm.trim() : "";
    }

    /**
     * Returns {@code true} when JSON file-backed storage is selected.
     *
     * @return {@code true} if {@link #storageType} is {@link StorageType#JSON}
     */
    public boolean isJsonStorage() {
        return storageType == StorageType.JSON;
    }

    /**
     * Returns {@code true} when embedded H2 database storage is selected.
     *
     * @return {@code true} if {@link #storageType} is {@link StorageType#H2}
     */
    public boolean isH2Storage() {
        return storageType == StorageType.H2;
    }

    /**
     * Returns {@code true} when external PostgreSQL database storage is selected.
     *
     * @return {@code true} if {@link #storageType} is {@link StorageType#POSTGRES}
     */
    public boolean isPostgresStorage() {
        return storageType == StorageType.POSTGRES;
    }

    /**
     * Returns {@code true} when a relational JDBC database strategy ({@link StorageType#H2}
     * or {@link StorageType#POSTGRES}) is selected.
     *
     * @return {@code true} if {@link #storageType} is {@link StorageType#H2} or {@link StorageType#POSTGRES}
     */
    public boolean isDatabaseStorage() {
        return storageType == StorageType.H2 || storageType == StorageType.POSTGRES;
    }

    /**
     * Returns {@code true} when a disk/database-backed persistent storage strategy
     * ({@link StorageType#JSON}, {@link StorageType#H2}, or {@link StorageType#POSTGRES}) is selected.
     *
     * @return {@code true} if {@link #storageType} is persistent
     */
    public boolean isPersistentStorage() {
        return storageType == StorageType.JSON
                || storageType == StorageType.H2
                || storageType == StorageType.POSTGRES;
    }

    /**
     * Resolves {@link #storageDir} into a {@link Path}, validating that it is non-blank.
     *
     * @return resolved storage directory path
     * @throws IllegalArgumentException if {@link #storageDir} is null or blank
     */
    public Path resolveStoragePath() {
        if (storageDir == null || storageDir.trim().isEmpty()) {
            throw new IllegalArgumentException("crowdos.storage-dir must not be null or blank");
        }
        return Paths.get(storageDir.trim());
    }

    /**
     * Validates all property values and cross-field constraints.
     *
     * @throws IllegalArgumentException if any property value is invalid
     */
    public void validate() {
        if (storageType == null) {
            throw new IllegalArgumentException("crowdos.storage-type must not be null");
        }
        if (isPersistentStorage() && (storageDir == null || storageDir.trim().isEmpty())) {
            throw new IllegalArgumentException(
                    "crowdos.storage-dir must not be null or blank when crowdos.storage-type is " + storageType
            );
        }
        validateQualityThresholds();
    }

    /**
     * Validates that quality feedback thresholds satisfy
     * {@code 0.0 <= badQualityThreshold <= goodQualityThreshold <= 1.0}.
     *
     * @throws IllegalArgumentException if thresholds are NaN or out of bounds
     */
    public void validateQualityThresholds() {
        if (Double.isNaN(goodQualityThreshold) || Double.isNaN(badQualityThreshold)
                || Double.isInfinite(goodQualityThreshold) || Double.isInfinite(badQualityThreshold)
                || badQualityThreshold < 0.0
                || goodQualityThreshold > 1.0
                || badQualityThreshold > goodQualityThreshold) {
            throw new IllegalArgumentException(
                    "Quality thresholds must satisfy 0.0 <= badQualityThreshold <= goodQualityThreshold <= 1.0, "
                            + "got badQualityThreshold=" + badQualityThreshold
                            + ", goodQualityThreshold=" + goodQualityThreshold
            );
        }
    }

    @Override
    public String toString() {
        return "CrowdOSProperties{"
                + "defaultAlgorithm='" + defaultAlgorithm + '\''
                + ", autoInitializeKernel=" + autoInitializeKernel
                + ", storageType=" + storageType
                + ", storageDir='" + storageDir + '\''
                + ", goodQualityThreshold=" + goodQualityThreshold
                + ", badQualityThreshold=" + badQualityThreshold
                + ", enableEventLogging=" + enableEventLogging
                + '}';
    }
}
