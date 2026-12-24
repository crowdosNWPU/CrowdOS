# CrowdOS Real Browser E2E Regression & Concurrency Performance Benchmark

> **Baseline**: CrowdOS `v1.7.0` + CrowdOS-VLM & 12-tool CrowdBot (`main`)
> **Reproducible Scripts**: [`scripts/e2e/browser_e2e_suite.mjs`](../scripts/e2e/browser_e2e_suite.mjs) and [`scripts/perf/load_test_500w_200t.mjs`](../scripts/perf/load_test_500w_200t.mjs) (zero external npm dependencies; pure Node.js 20 ESM).

---

## 1. Real Browser Full-Flow E2E Regression (Headless Chrome CDP)

Executed against a live `crowdos-server-1.7.0.jar` running with default production settings (**embedded H2 Schema v7 persistence** + **default API rate limiting enabled**) across desktop (`1280x800`) and mobile PWA (`390x844`) viewports.

### Zero-Tolerance Error Gates

| Error Gate | Measured | Limit | Result |
| --- | ---: | ---: | --- |
| Uncaught Page Exceptions (`pageErrors`) | `0` | `0` | **PASS** |
| Console Errors (`consoleErrors`) | `0` | `0` | **PASS** |
| Unexpected Local HTTP Errors (`status >= 400`) | `0` | `0` | **PASS** |
| Broken Images (`naturalWidth === 0`) | `0` | `0` | **PASS** |

### End-to-End Flow Matrix (21/21 PASS, 72.16s)

| Flow | Viewport | Checks Passed | Verified Capabilities |
| --- | --- | :---: | --- |
| **Flow 1 — Field Ops (`/`)** | `1280x800` | **7 / 7** | 4-step ops ribbon & Leaflet map; GEO task creation; TRAF polygon (`4` sub-tasks) & polyline (`3` sub-tasks) decomposition + modal; IRM TSP auto-bundling (`2` bundles, `213.72m`); full HITL review loop (submit → reject → credibility `60→55` → resubmit → approve → settle `¥30.00`); cross-task data reuse + `BundlesAndReuseModal`; `dataset.zip` (`PK` magic, `5,611 B`) & `payout.csv` |
| **Flow 2 — Mobile PWA (`/worker`)** | `390x844` | **5 / 5** | Mobile onboarding UI (`photo`/`gps`/`noise`/`air` skills); `公开大厅` task claim; `我的任务` accept; real `<input type="file">` PNG upload (`3,795 B`); offline event → PWA offline banner → IndexedDB queue round-trip → online auto-sync |
| **Flow 3 — Research Lab (`/research`)** | `1280x800` | **6 / 6** | 13-algorithm catalog (`6` verified `@PaperReference`); `HETERO_COLLAB` preset (`18` tasks, `24` workers); multi-seed benchmark (`HeteroCollab`, `STCorrelatedMTA`, `T_Most`) with LaTeX `\toprule`, BibTeX & `<svg>`; 2-point Parameter Sweep SVG curves; Hetero/Incentive IR/DSIC audit; Experiment History persistence |
| **Flow 4 — CrowdBot (`/`)** | `1280x800` | **3 / 3** | Drawer toggle; screenshot attachment + preview + workspace guide reply; plain-language Chinese Chang'an Library task dispatch via composer UI → verified online/eligible worker counts + live GEO task (`reward=¥50`, `geofence=300m`, `assigned=2`) |

### Bugs Caught & Fixed During E2E Verification

1. **Mobile `/worker` `photo` vs `camera` skill alignment in CrowdBot**: Mobile workers onboarding via `/worker` default to `WORKER_SKILL_CATALOG` key `photo`, whereas legacy simulation presets use `camera`. Upgraded `AgentChatServiceImpl.resolveLivePhotoSkillTag()` to adapt dynamically to active worker skill tags so plain-language photo tasks dispatch seamlessly to real mobile workers while staying 100% compatible with `camera`-tagged fleets (locked by JUnit 5 regression test `CrowdOSVlmAgentChatTest.testPlainLanguagePhotoTaskMatchesMobileWorkerPhotoSkillCatalog`).
2. **Chinese plain-language title extraction**: Stripped trailing possessive particle `的` in `AgentChatServiceImpl.cleanExtractedTitle()` so `"长安校区图书馆门口拍积水照片的任务"` extracts cleanly as `"长安校区图书馆门口拍积水照片"`.
3. **`BundlesAndReuseModal` async fetch timing**: Updated E2E Flow 1.6 to wait explicitly for the asynchronous `GET /api/v1/bundles` modal hydration instead of asserting synchronously on initial modal mount.

---

## 2. Concurrency & SSE Load Benchmark (500 Workers / 200 Tasks / 500 GPS Pings / 20 SSE)

Executed with fixed deterministic seed (`SEED=42`, `WORKERS=500`, `TASKS=200`, `TRAJ_PINGS=500`, `SSE_CLIENTS=20`, `CONCURRENCY=25`) against `crowdos-server-1.7.0.jar` (`--crowdos.storage-type=MEMORY`, `--crowdos.ops.rate-limit-enabled=false`).

### 2.1 `HeteroCollab` (Total Runtime: `2,240 ms` — **PASS**)

| Stage | Requests | 2xx | 5xx | Net Err | Duration (ms) | Throughput (req/s) | P50 (ms) | P95 (ms) | P99 (ms) | Max (ms) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `register_workers` | 500 | 500 | 0 | 0 | 496.14 | **1,007.78** | 20.84 | 44.78 | 78.51 | 83.68 |
| `create_tasks` | 200 | 200 | 0 | 0 | 220.63 | **906.48** | 20.61 | 58.61 | 66.31 | 69.10 |
| `batch_dispatch` (`HeteroCollab`) | 1 | 1 | 0 | 0 | **177.14** | 5.65 | 176.90 | 176.90 | 176.90 | 176.90 |
| `trajectory_pings` | 500 | 500 | 0 | 0 | 310.17 | **1,612.02** | 14.66 | 22.55 | 25.42 | 28.83 |
| `snapshot_read` (`739.5 KB`) | 1 | 1 | 0 | 0 | **23.08** | 43.33 | 20.48 | 20.48 | 20.48 | 20.48 |

- **Dispatch Result**: `200 / 200` tasks dispatched to `200` workers (`200` assignment edges, `0` unassigned).
- **SSE Fan-Out**: `20 / 20` concurrent streams connected, **`42,060`** frames delivered (`2,103` events/client: `20` handshakes + `42,040` broadcasts, `0` stream errors).
- **Actuator Prometheus Deltas**: `crowdos_tasks_total +200`, `crowdos_participants_total +500`, `jvm_memory_used_bytes +68.56 MiB`.

### 2.2 `STCorrelatedMTA` (Total Runtime: `2,440 ms` — **PASS**)

| Stage | Requests | 2xx | 5xx | Net Err | Duration (ms) | Throughput (req/s) | P50 (ms) | P95 (ms) | P99 (ms) | Max (ms) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `register_workers` | 500 | 500 | 0 | 0 | 406.32 | **1,230.55** | 17.20 | 37.80 | 44.46 | 52.55 |
| `create_tasks` | 200 | 200 | 0 | 0 | 131.40 | **1,522.04** | 15.89 | 19.39 | 20.13 | 21.48 |
| `batch_dispatch` (`STCorrelatedMTA`) | 1 | 1 | 0 | 0 | **1,197.75** | 0.83 | 1,197.55 | 1,197.55 | 1,197.55 | 1,197.55 |
| `trajectory_pings` | 500 | 500 | 0 | 0 | 291.72 | **1,713.97** | 14.03 | 20.09 | 20.89 | 22.14 |
| `snapshot_read` (`739.6 KB`) | 1 | 1 | 0 | 0 | **8.45** | 118.28 | 5.98 | 5.98 | 5.98 | 5.98 |

- **Dispatch Result**: `200 / 200` tasks dispatched across `101` workers (`200` edges, `0` unassigned); spatiotemporal correlation matrix refinement adds ~1.0s compared to `HeteroCollab`'s O(T·W) pass while still completing 500×200 global dispatch in `1.20s`.
- **SSE Fan-Out**: `20 / 20` connected, **`42,060`** frames delivered (`0` errors).

### 2.3 Storage Architecture Guidance

| Storage Backend | Best Use Case | Write Concurrency Characteristic |
| --- | --- | --- |
| `MEMORY` | Simulation bursts, benchmarks, CI smoke | `1,000–1,700+ req/s`; full 500w+200t+500-ping run in `~2.2s` |
| Embedded `H2` (default) | Zero-setup campus deployments & local desktop (`< 50` concurrent writers) | Opens/closes file connection per transaction (`AUTO_SERVER=FALSE`) for Windows lock safety & instant durability; full snapshot serialization slows under sustained `25`-thread write storms |
| **PostgreSQL 16 + HikariCP** | Production multi-tenant deployments (`docker compose --profile postgres`) | Persistent `crowdos-pg-pool` connection pool (`CROWDOS_DB_POOL_MAX_SIZE`) engineered for concurrent multi-worker field ops |

---

## 3. Reproducing Locally

```bash
# 1. Real Browser CDP E2E (start crowdos-server on :18130 and Headless Chrome on :9226)
CROWDOS_URL=http://127.0.0.1:18130 CDP_HTTP=http://127.0.0.1:9226 \
  node --experimental-websocket scripts/e2e/browser_e2e_suite.mjs

# 2. 500-Worker + 200-Task Concurrency & SSE Load Test (start server on :18131 with MEMORY & rate-limit off)
CROWDOS_URL=http://127.0.0.1:18131 SEED=42 ALGORITHM=HeteroCollab \
  node scripts/perf/load_test_500w_200t.mjs
```
