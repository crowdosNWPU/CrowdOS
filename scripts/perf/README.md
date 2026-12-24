# CrowdOS 500-Worker + 200-Task Concurrency & SSE Load Test Suite

Reproducible, zero-dependency Node.js 20 ESM load and concurrency benchmark targeting a live `crowdos-server` instance.

## Overview

`load_test_500w_200t.mjs` uses a deterministic Mulberry32 PRNG (`SEED`, default `42`) to generate identical workloads across runs and exercises the core real-time crowdsensing pipeline end-to-end:

1. **Health Check** — `GET /api/v1/system/health`
2. **State Reset** — `POST /api/v1/hybrid/reset`
3. **Prometheus Baseline** — `GET /actuator/prometheus` (gracefully skipped when disabled)
4. **Concurrent SSE Subscribers** — `GET /api/v1/events/stream` (`SSE_CLIENTS` concurrent streams, confirming `connected` handshake and counting all delivered frames until clean `AbortController` teardown)
5. **Concurrent Worker Registration** — `POST /api/v1/participants` (`WORKERS` participants, deterministic 60% `HUMAN` / 20% `UAV` / 20% `VEHICLE` mix, `HUMAN`/`VIRTUAL` kind mix, skills including `camera`/`gps`/`noise`, WGS84 coordinates around NWPU Chang'an Campus `34.0320 ± 0.008`, `108.7650 ± 0.008`)
6. **Concurrent GEO Task Creation** — `POST /api/v1/tasks` (`TASKS` GEO tasks with `geofenceMeters: 500`, `rewardPool: 30..100`, `requiredSkills: ["camera"]`, `verificationMode: "MANUAL_REVIEW"`)
7. **Algorithm Selection & Batch Dispatch** — `PUT /api/v1/algorithms/active` (`HeteroCollab` by default, or `STCorrelatedMTA`, etc.) + `POST /api/v1/dispatch`
8. **Concurrent GPS Trajectory Pings** — `POST /api/v1/participants/{id}/trajectory` (`TRAJ_PINGS` concurrent GPS updates across registered workers)
9. **Snapshot Read Under Load** — `GET /api/v1/system/snapshot` (measures latency and payload size on live 500w + 200t state)
10. **Prometheus After-Load Scrape & Deltas** — `GET /actuator/prometheus` (reports before/after deltas for `crowdos_tasks_total`, `crowdos_participants_total`, `crowdos_submissions_total`, and `jvm_memory_used_bytes`)

## Prerequisites

- **Node.js 20+** (uses built-in `fetch`, `AbortController`, `performance.now()`, `node:fs`, `node:path` — **no `npm install` required**).
- **Java 17+** to launch `crowdos-server` (for example on port `18131`).

> **Important (Rate Limiting & Storage Mode):**
> - `crowdos-server` enables per-IP API rate limiting by default (`600` requests/minute via `CROWDOS_API_RATE_LIMIT_RPM`). Because the default 500w + 200t + 500-ping run issues `1,200+` API requests in seconds, start the benchmark server with rate limiting disabled (`CROWDOS_RATE_LIMIT_ENABLED=false`) or raised (`CROWDOS_API_RATE_LIMIT_RPM=10000`).
> - Use `--crowdos.storage-type=MEMORY` for fast HTTP/SSE/scheduling concurrency benchmarks (~2–3 seconds end-to-end). Disk-backed `--crowdos.storage-type=H2` persists the full runtime snapshot per mutation under the global write lock and is substantially slower under `CONCURRENCY=25` write bursts.

## Environment Variables

| Variable | Default | Description |
| --- | --- | --- |
| `CROWDOS_URL` | `http://127.0.0.1:18131` | Base URL of the target `crowdos-server` instance |
| `SEED` | `42` | Deterministic Mulberry32 PRNG seed |
| `WORKERS` | `500` | Number of participants to register |
| `TASKS` | `200` | Number of GEO tasks to create |
| `TRAJ_PINGS` | `500` | Number of concurrent GPS trajectory pings to send |
| `SSE_CLIENTS` | `20` | Number of concurrent `/api/v1/events/stream` subscribers |
| `CONCURRENCY` | `25` | Max in-flight requests per concurrent write stage |
| `ALGORITHM` | `HeteroCollab` | Scheduling algorithm activated before `POST /api/v1/dispatch` (e.g., `HeteroCollab`, `STCorrelatedMTA`) |
| `OUT_JSON` | _(unset)_ | Optional output path for full JSON metrics report |
| `OUT_MD` | _(unset)_ | Optional output path for Markdown summary report |
| `REQUEST_TIMEOUT_MS` | `120000` | Per-request HTTP timeout in milliseconds |
| `DISPATCH_TIMEOUT_MS` | `180000` | Timeout for batch dispatch and full snapshot read |
| `SSE_HANDSHAKE_TIMEOUT_MS` | `15000` | Timeout waiting for each SSE client `connected` handshake |
| `CROWDOS_PASSCODE` | _(unset)_ | Optional `X-CrowdOS-Passcode` header when server auth is enabled |
| `CROWDOS_API_KEY` | _(unset)_ | Optional `X-CrowdOS-Api-Key` header |
| `CROWDOS_BEARER_TOKEN` | _(unset)_ | Optional `Authorization: Bearer <token>` header |

## Quick Start

### 1. Start a Dedicated Benchmark Server

#### PowerShell (Windows)

```powershell
$env:CROWDOS_RATE_LIMIT_ENABLED = "false"
java -jar crowdos-server/target/crowdos-server-1.7.0.jar `
  --server.port=18131 `
  --crowdos.storage-type=MEMORY
```

#### Bash (Linux / macOS)

```bash
CROWDOS_RATE_LIMIT_ENABLED=false \
java -jar crowdos-server/target/crowdos-server-1.7.0.jar \
  --server.port=18131 \
  --crowdos.storage-type=MEMORY
```

### 2. Run the 500w + 200t Load Test

#### PowerShell (Windows)

```powershell
$env:CROWDOS_URL = "http://127.0.0.1:18131"
$env:SEED = "42"
$env:WORKERS = "500"
$env:TASKS = "200"
$env:TRAJ_PINGS = "500"
$env:SSE_CLIENTS = "20"
$env:CONCURRENCY = "25"
$env:OUT_JSON = "perf_report.json"
$env:OUT_MD = "perf_report.md"
node scripts/perf/load_test_500w_200t.mjs
```

#### Bash (Linux / macOS)

```bash
CROWDOS_URL=http://127.0.0.1:18131 \
SEED=42 WORKERS=500 TASKS=200 TRAJ_PINGS=500 SSE_CLIENTS=20 CONCURRENCY=25 \
OUT_JSON=perf_report.json OUT_MD=perf_report.md \
node scripts/perf/load_test_500w_200t.mjs
```

To test with `STCorrelatedMTA` instead of `HeteroCollab`:

```bash
ALGORITHM=STCorrelatedMTA node scripts/perf/load_test_500w_200t.mjs
```

## Metrics & Pass Gate

For every stage (`health`, `reset`, `register_workers`, `create_tasks`, `set_algorithm`, `batch_dispatch`, `trajectory_pings`, `snapshot_read`), the suite reports:

- `totalRequests`, `successCount`, `http4xx`, `http5xx`, `networkErrors`
- `durationMs`, `throughputRps`
- `minMs`, `p50Ms`, `p95Ms`, `p99Ms`, `maxMs`

Additionally, the suite reports:

- **SSE Summary**: `connectedClients`, `totalEventsReceived`, `avgEventsPerClient`, `handshakeEvents`, `broadcastEvents`, `connectLatencyMs`, and per-type event counts.
- **Prometheus Deltas**: before/after measurements and deltas for `crowdos_tasks_total`, `crowdos_participants_total`, `crowdos_submissions_total`, and `jvm_memory_used_bytes` (total, heap, and non-heap).

### Exit Code & Pass Gate Criteria

The script exits with code `0` if and only if **all** gate assertions pass (otherwise exits `1`):

1. `http5xx === 0`
2. `networkErrors === 0`
3. `connectedSseClients === SSE_CLIENTS`
4. `totalEventsReceived > 0`
5. `registeredWorkers >= WORKERS`
6. `createdTasks >= TASKS`
