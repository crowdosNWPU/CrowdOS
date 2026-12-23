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

import java.util.List;

/**
 * Strategy interface for Task Result Quality Optimization (TRO) truth discovery and quality assessment.
 */
public interface QualityEvaluator {

    /**
     * Returns the unique method identifier (e.g., {@code "majority"}, {@code "truth-discovery"}, {@code "outlier-mean"}).
     *
     * @return non-blank evaluator method name
     */
    String getMethodName();

    /**
     * Evaluates a batch of participant submissions for a task, estimating aggregated ground truth,
     * per-participant quality scores in {@code [0, 1]}, and anomalous participant identifiers.
     *
     * @param taskId      task identifier
     * @param submissions participant submissions for the task (may be empty)
     * @return immutable {@link QualityReport}
     */
    QualityReport evaluate(String taskId, List<TaskSubmission> submissions);
}
