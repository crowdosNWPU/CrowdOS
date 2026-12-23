# CrowdOS Engineering & Research Guardrails

Apply these rules whenever working with the CrowdOS repository, plugins, experiments, or `crowdos-mcp` tools.

## 1. Java 8 Baseline & Build Standards

- **Strict Java 8 compatibility**: Target JDK 1.8 syntax and standard library only. Never use Java 9+ features (`var`, `record`, `List.of`, `Map.of`, `Set.of`, text blocks `"""`, `switch` expressions, or `java.net.http.HttpClient`).
- **Build & test stack**: Use Maven 3.9+ with Spring Boot `2.3.3.RELEASE` and **JUnit 5** (`org.junit.jupiter.api.*`). Never write fake `main()` tests without assertions.
- **Encoding & clean output**: Keep all source files, JSON scenarios, and documentation in UTF-8. Do not leave `System.out.print*` or `System.err.print*` debugging statements inside kernel, algorithm, data service, or simulation library classes.
- **Verification gate**: Run `mvn -B test` during iteration and `mvn -B clean package` before concluding code changes to ensure all modules compile and pass tests.

## 2. Frozen Kernel & SPI Contracts

- **SPI registration over kernel edits**: Register new scheduling, recommendation, selection, or incentive algorithms via `AlgoFactoryProvider` in `META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider`. Do not hardcode new algorithm branches into `Kernel.java`.
- **Preserve distance semantics**: Keep `Coordinate.euclideanDistance()` returning squared Euclidean distance (required by `POIConstraint`). Use `Coordinate.distanceTo()` whenever summing travel/routing distances.
- **Strict constraint checks**: Preserve double-check semantics in `AbstractTask.canAssignTo(Participant)` — missing required abilities must return `false`.
- **Defensive edge handling**: All algorithms and evaluators must gracefully handle empty task/participant lists, `workerNum < taskNum`, missing optional constraints, and zero-distance/divide-by-zero edge cases without throwing `NullPointerException`, `ClassCastException`, or entering infinite loops.

## 3. Academic Integrity (`@PaperReference`)

- Every paper-backed algorithm factory or provider must carry `@PaperReference(title, authors, venue, year, category, summary)`.
- **Never fabricate citations**: Verify paper titles, author lists, venues (e.g., `IEEE TMC`, `ACM UbiComp`, `AAMAS`), and publication years before annotating code or citing them in reports. If a custom algorithm is heuristic rather than paper-derived, omit `@PaperReference` instead of inventing one.

## 4. Reproducible Simulation & Benchmarking

- **Always fix deterministic seeds**: Pass an explicit `seed` (e.g., `seed=42`) to `crowdos_generate_scenario` / `crowdos_run_benchmark` (or CLI `--seed`) whenever running experiments or comparisons.
- **Report full experimental context**: Every benchmark summary must state the scenario/preset name, `seed`, participant/task counts, `timeSlots`, `enableReliability`, and `enableNoise` flags alongside metrics (`assignmentRate`, `completionRate`, `totalTravelDistance`, `totalCost`, `workloadGini`, `truthMae`).
- **Include fair baselines**: Compare proposed or paper-backed algorithms against built-in baselines (`T_Most`, `T_Random`, `GGA_I`, or `DefaultAlgo`) under identical scenario inputs.

## 5. License Headers

- Every newly created `.java` source file must start with the standard CrowdOS Apache-2.0 header:

```java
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
```
