# CrowdOS Real Browser Full-Flow E2E Regression Suite

Zero-dependency Node.js 20 ESM regression suite driving a live Headless Chrome instance via Chrome DevTools Protocol (CDP) against a running `crowdos-server`.

## Prerequisites

- **Java 17+** running `crowdos-server` (with built frontend assets bundled or served on `CROWDOS_URL`)
- **Node.js 20+** (built-in `fetch` + `--experimental-websocket`)
- **Google Chrome / Chromium** started with `--headless=new --remote-debugging-port=9226`

## Environment Variables

| Variable | Default | Description |
| --- | --- | --- |
| `CROWDOS_URL` | `http://127.0.0.1:18130` | Base URL of the running `crowdos-server` |
| `CDP_HTTP` | `http://127.0.0.1:9226` | Chrome DevTools Protocol HTTP endpoint |
| `OUT_DIR` | *(unset)* | Optional directory to write `e2e_report.json` and `e2e_report.md` |

## Quick Start

1. Start `crowdos-server` on port `18130` (example using a clean temporary H2 data directory):

   ```bash
   java -jar crowdos-server/target/crowdos-server-1.7.0.jar \
     --server.port=18130 \
     --crowdos.server.data-dir=./tmp-e2e-data \
     --crowdos.server.auth.enabled=false
   ```

2. Start Headless Chrome with remote debugging on port `9226`:

   ```bash
   chrome --headless=new --disable-gpu --no-sandbox \
     --remote-debugging-port=9226 \
     --user-data-dir=./tmp-e2e-chrome \
     about:blank
   ```

3. Run the E2E suite:

   ```bash
   CROWDOS_URL=http://127.0.0.1:18130 \
   CDP_HTTP=http://127.0.0.1:9226 \
   OUT_DIR=./tmp-e2e-report \
   node --experimental-websocket scripts/e2e/browser_e2e_suite.mjs
   ```

   PowerShell example:

   ```powershell
   $env:CROWDOS_URL = "http://127.0.0.1:18130"
   $env:CDP_HTTP = "http://127.0.0.1:9226"
   $env:OUT_DIR = ".\tmp-e2e-report"
   node --experimental-websocket scripts/e2e/browser_e2e_suite.mjs
   ```

## Flows Covered

1. **Flow 1: `/` Field Ops (`1280x800`)**
   - Verifies top navigation bar, 4-step workflow ribbon, Leaflet map container, and 4 ops tabs.
   - Creates a real WGS84 `GEO` task via the UI form and confirms persistence.
   - Exercises TRAF polygon & polyline decomposition (`POST /api/v1/tasks/decompose/polygon`, `/polyline`) and verifies both task groups in `ComplexTaskDecomposeModal`.
   - Runs IRM TSP auto-bundling (`POST /api/v1/bundles/auto`), full HITL review loop (submit photo -> UI reject with reason -> task stays open & worker credibility drops -> resubmit distinct photo -> UI approve -> UI settle -> reward allocated), and cross-task data reuse (`GET /api/v1/tasks/{id}/reusable-data`, `POST /api/v1/tasks/{id}/reuse-data`, `BundlesAndReuseModal`).
   - Verifies campaign exports: `dataset.zip` (`PK` ZIP header) and `payout.csv` (UTF-8 CSV header & settled worker payout).
2. **Flow 2: `/worker` Mobile PWA (`390x844`)**
   - Completes live mobile onboarding UI (nickname, camera/photo & gps skills, register button).
   - Claims an open task from `公开大厅`, accepts a directly assigned task in `我的任务`, opens `TaskSubmitSheet`, attaches and submits a synthetic PNG photo via the file input, and verifies media upload & storage.
   - Tests offline IndexedDB queue flow (`offline` event -> offline banner -> `crowdos_offline_queue` & `crowdos-offline-db` write/read -> `online` event -> automatic sync with zero JS errors).
3. **Flow 3: `/research` Research Lab (`1280x800`)**
   - Verifies the 13-algorithm catalog (6 `@PaperReference` entries).
   - Loads the `HETERO_COLLAB` preset and runs a multi-seed benchmark comparing `HeteroCollab`, `STCorrelatedMTA`, and `T_Most`, asserting LaTeX (`\toprule`), BibTeX, interactive `<svg>`, and publication SVG rendering.
   - Runs a fast 2-point Parameter Sweep (`10, 20`) and verifies multi-series SVG curve rendering.
   - Verifies the Hetero/Incentive Audit tab (IR/IC audit) and Experiment History tab.
4. **Flow 4: CrowdBot Full-Stack Closure (`/` at `1280x800`)**
   - Opens the CrowdBot drawer and verifies screenshot Q&A image attachment and offline workspace guide reply.
   - Sends the plain-language Chinese task dispatch prompt through the CrowdBot composer UI, asserts the rendered reply reports online workers, eligible workers, and dispatch status, and confirms via `GET /api/v1/tasks` that the Chang'an Campus Library GEO task was created on the server.

## Strict Error Gates

The suite exits with code `1` if any functional assertion fails or if any of the following browser gates is non-zero:

- `pageErrors === 0` (`Runtime.exceptionThrown`)
- `consoleErrors === 0` (`Console.messageAdded` / `Runtime.consoleAPICalled`, exempting only non-localhost external map tile CDN failures on `tile.openstreetmap.org`, `cartocdn.com`, or `autonavi.com`)
- `localHttpErrors === 0` (`Network.responseReceived` with status `>= 400` on `CROWDOS_URL` origin)
- `brokenImages === 0` (`img.complete && img.naturalWidth === 0`, excluding non-localhost `.leaflet-tile` CDN tiles)
