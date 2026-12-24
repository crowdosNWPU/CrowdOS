# Contributing to CrowdOS

Thank you for your interest in contributing to **CrowdOS** — an open-source self-hosted physical-world crowdsourcing, field verification, and Mobile Crowdsensing (MCS) engine initiated by Northwestern Polytechnical University (NWPU) and hosted under the OpenAtom Foundation.

## Development Environment

| Tool | Recommended Version | Purpose |
| :--- | :--- | :--- |
| **JDK** | **17 LTS** (Eclipse Temurin / OpenJDK) | All 8 Maven modules (`kernel`, `DataService`, `ALGO`, `SimulationSystem`, `starter`, `cli`, `server`) |
| **Maven** | **3.9.9+** | Multi-module build & JUnit 5 verification |
| **Node.js** | **20 LTS** | Vue 3 / TypeScript / Vite frontend (`crowdos-web/`) |
| **Docker** *(optional)* | **24+** | Multi-stage image & Caddy HTTPS local testing |

## Local Build & Test Workflow

```bash
# 1. Build Vue 3 SPA into crowdos-server static resources
cd crowdos-web
npm ci
npx vue-tsc --noEmit
npm run build
cd ..

# 2. Run all 8 Maven modules and JUnit 5 tests
mvn -B test

# 3. Package runnable Fat JARs
mvn -B package
java -jar crowdos-server/target/crowdos-server-1.4.0.jar
```

For fast frontend hot-reload during development, start `crowdos-server` on `:8080` and run `npm run dev` inside `crowdos-web/` (Vite proxies `/api/*` automatically).

## Architecture & Extension Guidelines

1. **Scheduling / Quality Algorithm Plugins (SPI)**:
   - Do **not** hardcode branches into `Kernel.java`.
   - Implement `cn.crowdos.kernel.algorithms.AlgoFactoryProvider` and register it in `META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider` (or scaffold a standalone Maven plugin project via `crowdos plugin scaffold`).
   - Add `@PaperReference(...)` **only** for verified published peer-reviewed papers; omit it for custom heuristics.
2. **Kernel Spatial & Constraint Invariants**:
   - Preserve `Coordinate.euclideanDistance()` returning squared Euclidean distance (required by `POIConstraint`); use `Coordinate.distanceTo()` for travel distances and `GeoUtils.haversineMeters()` for real-world WGS84 meter geofences.
   - Preserve strict double-check semantics in `AbstractTask.canAssignTo(Participant)`.
3. **Code Quality & Licensing**:
   - All newly created `.java` files must carry the standard Apache-2.0 header (`Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University`).
   - Keep source files UTF-8 without BOM (only Excel-facing CSV exports write UTF-8 BOM).
   - Avoid `System.out.print*` / `System.err.print*` inside library or server classes; use SLF4J `Logger`.
   - Add JUnit 5 tests (`org.junit.jupiter.api.*`) for every new feature or bug fix.

## Pull Request Process

1. Fork the repository and create a topic branch from `main` (e.g. `feat/my-feature` or `fix/issue-123`).
2. Review our Contributor License Agreement ([cla.md](cla.md)).
3. Ensure `npx vue-tsc --noEmit`, `npm run build`, and `mvn -B test` all pass cleanly.
4. Open a Pull Request describing the motivation, changes, and verification steps.

Questions or ideas? Open a GitHub Issue or reach out at `crowdos_nwpu@163.com`.
