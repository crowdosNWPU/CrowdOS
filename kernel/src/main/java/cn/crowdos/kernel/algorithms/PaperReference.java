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

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Academic citation metadata for scheduling, assignment, recommendation, or incentive algorithms.
 *
 * <p>Apply this annotation to an {@link AlgoFactory} or {@link AlgoFactoryProvider} implementation
 * so {@link cn.crowdos.kernel.CrowdKernel} and downstream catalogs can inspect paper provenance
 * at runtime.</p>
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface PaperReference {

    /**
     * Title of the referenced paper.
     *
     * @return paper title
     */
    String title();

    /**
     * Author list of the referenced paper.
     *
     * @return paper authors
     */
    String authors();

    /**
     * Publication venue (e.g., "IEEE TMC", "ACM UbiComp", "AAMAS").
     *
     * @return venue name
     */
    String venue();

    /**
     * Publication year.
     *
     * @return publication year
     */
    int year();

    /**
     * Problem category (e.g., "Multi-Task Assignment", "DAG Scheduling", "Truthful Auction").
     *
     * @return category label
     */
    String category() default "";

    /**
     * Concise summary of the core modeling and algorithmic strategy.
     *
     * @return algorithm summary
     */
    String summary() default "";
}
