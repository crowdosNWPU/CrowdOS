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
package cn.crowdos.dataservice.quality;

import cn.crowdos.kernel.resource.TaskSubmission;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe registry for built-in and custom {@link QualityEvaluator} strategies.
 *
 * <p>Pre-registers {@code "majority"}, {@code "truth-discovery"}, and {@code "outlier-mean"}
 * by default, and supports runtime registration of custom evaluators.</p>
 */
public class QualityEvaluatorRegistry {

    private final ConcurrentHashMap<String, QualityEvaluator> evaluators = new ConcurrentHashMap<>();

    public QualityEvaluatorRegistry() {
        register(new MajorityVotingEvaluator());
        register(new WeightedTruthDiscoveryEvaluator());
        register(new OutlierFilteredMeanEvaluator());
    }

    /**
     * Registers an evaluator using its {@link QualityEvaluator#getMethodName()}.
     *
     * @param evaluator quality evaluator instance (non-null)
     */
    public void register(QualityEvaluator evaluator) {
        if (evaluator == null) {
            throw new IllegalArgumentException("evaluator must not be null");
        }
        register(evaluator.getMethodName(), evaluator);
    }

    /**
     * Registers an evaluator under an explicit method name.
     *
     * @param methodName non-blank method identifier
     * @param evaluator  quality evaluator instance (non-null)
     */
    public void register(String methodName, QualityEvaluator evaluator) {
        if (evaluator == null) {
            throw new IllegalArgumentException("evaluator must not be null");
        }
        String key = normalizeKey(methodName);
        evaluators.put(key, evaluator);
    }

    /**
     * Unregisters an evaluator by method name.
     *
     * @param methodName method identifier
     * @return {@code true} if an evaluator was removed
     */
    public boolean unregister(String methodName) {
        if (methodName == null || methodName.trim().isEmpty()) {
            return false;
        }
        return evaluators.remove(normalizeKey(methodName)) != null;
    }

    /**
     * Looks up a registered evaluator by method name (case-insensitive).
     *
     * @param methodName method identifier
     * @return matching evaluator, or {@code null} if unregistered
     */
    public QualityEvaluator get(String methodName) {
        if (methodName == null || methodName.trim().isEmpty()) {
            return null;
        }
        return evaluators.get(normalizeKey(methodName));
    }

    /**
     * Looks up a registered evaluator wrapped in an {@link Optional}.
     *
     * @param methodName method identifier
     * @return optional evaluator
     */
    public Optional<QualityEvaluator> find(String methodName) {
        return Optional.ofNullable(get(methodName));
    }

    /**
     * Looks up a registered evaluator or throws {@link IllegalArgumentException} if not found.
     *
     * @param methodName method identifier
     * @return matching evaluator
     */
    public QualityEvaluator getOrThrow(String methodName) {
        QualityEvaluator evaluator = get(methodName);
        if (evaluator == null) {
            throw new IllegalArgumentException("Unknown quality evaluation method: " + methodName);
        }
        return evaluator;
    }

    /**
     * Checks whether an evaluator is registered for the given method name.
     *
     * @param methodName method identifier
     * @return {@code true} if registered
     */
    public boolean contains(String methodName) {
        return get(methodName) != null;
    }

    /**
     * Returns an unmodifiable snapshot of all registered method names.
     *
     * @return registered method names
     */
    public Set<String> getRegisteredMethods() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(evaluators.keySet()));
    }

    /**
     * Convenience method that looks up the evaluator and runs evaluation directly.
     *
     * @param methodName  registered method name
     * @param taskId      task identifier
     * @param submissions task submissions
     * @return resulting {@link QualityReport}
     */
    public QualityReport evaluate(String methodName, String taskId, List<TaskSubmission> submissions) {
        return getOrThrow(methodName).evaluate(taskId, submissions);
    }

    private static String normalizeKey(String methodName) {
        if (methodName == null || methodName.trim().isEmpty()) {
            throw new IllegalArgumentException("methodName must not be null or blank");
        }
        return methodName.trim().toLowerCase(Locale.ROOT);
    }
}
