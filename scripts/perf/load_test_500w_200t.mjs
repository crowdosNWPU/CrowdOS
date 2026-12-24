#!/usr/bin/env node
/**
 * CrowdOS Reproducible 500-Worker + 200-Task Concurrency & SSE Load Test Suite
 *
 * Pure Node.js 20 ESM (zero external npm dependencies) exercising:
 *   1. GET  /api/v1/system/health
 *   2. POST /api/v1/hybrid/reset
 *   3. GET  /actuator/prometheus (before baseline; gracefully skipped if disabled)
 *   4. GET  /api/v1/events/stream (concurrent SSE clients with handshake & event counting)
 *   5. POST /api/v1/participants (deterministic 60% HUMAN / 20% UAV / 20% VEHICLE fleet)
 *   6. POST /api/v1/tasks (deterministic GEO tasks around NWPU Chang'an Campus)
 *   7. PUT  /api/v1/algorithms/active + POST /api/v1/dispatch (batch dispatch)
 *   8. POST /api/v1/participants/{id}/trajectory (concurrent GPS trajectory pings)
 *   9. GET  /api/v1/system/snapshot (snapshot read under full live state)
 *  10. GET  /actuator/prometheus (after snapshot & before/after deltas)
 */

import fs from "node:fs";
import path from "node:path";
import { performance } from "node:perf_hooks";

// ---------------------------------------------------------------------------
// Configuration & CLI / Env Parsing
// ---------------------------------------------------------------------------

const CAMPUS_CENTER_LAT = 34.032;
const CAMPUS_CENTER_LNG = 108.765;
const CAMPUS_SPAN_DEG = 0.008;
const METERS_PER_LAT_DEGREE = 111320.0;
const GRID_METERS_PER_UNIT = 25.0;

function parsePositiveInt(raw, fallback, { min = 0, max = 100000 } = {}) {
  if (raw === undefined || raw === null || String(raw).trim() === "") {
    return fallback;
  }
  const parsed = Number.parseInt(String(raw).trim(), 10);
  if (!Number.isFinite(parsed) || parsed < min || parsed > max) {
    throw new Error(`Invalid integer value "${raw}" (expected [${min}, ${max}])`);
  }
  return parsed;
}

function normalizeBaseUrl(raw) {
  const value = (raw || "http://127.0.0.1:18131").trim().replace(/\/+$/, "");
  let parsed;
  try {
    parsed = new URL(value);
  } catch {
    throw new Error(`Invalid CROWDOS_URL: "${raw}"`);
  }
  if (parsed.protocol !== "http:" && parsed.protocol !== "https:") {
    throw new Error(`Unsupported protocol in CROWDOS_URL: "${parsed.protocol}"`);
  }
  return value;
}

function loadConfig() {
  const env = process.env;
  return {
    baseUrl: normalizeBaseUrl(env.CROWDOS_URL),
    seed: parsePositiveInt(env.SEED, 42, { min: 0, max: 2147483647 }),
    workers: parsePositiveInt(env.WORKERS, 500, { min: 0, max: 20000 }),
    tasks: parsePositiveInt(env.TASKS, 200, { min: 0, max: 20000 }),
    trajPings: parsePositiveInt(env.TRAJ_PINGS, 500, { min: 0, max: 50000 }),
    sseClients: parsePositiveInt(env.SSE_CLIENTS, 20, { min: 0, max: 500 }),
    concurrency: parsePositiveInt(env.CONCURRENCY, 25, { min: 1, max: 500 }),
    algorithm: (env.ALGORITHM || "HeteroCollab").trim() || "HeteroCollab",
    requestTimeoutMs: parsePositiveInt(env.REQUEST_TIMEOUT_MS, 120000, { min: 1000, max: 600000 }),
    dispatchTimeoutMs: parsePositiveInt(env.DISPATCH_TIMEOUT_MS, 180000, { min: 5000, max: 600000 }),
    sseHandshakeTimeoutMs: parsePositiveInt(env.SSE_HANDSHAKE_TIMEOUT_MS, 15000, { min: 1000, max: 120000 }),
    outJson: env.OUT_JSON && env.OUT_JSON.trim() ? env.OUT_JSON.trim() : null,
    outMd: env.OUT_MD && env.OUT_MD.trim() ? env.OUT_MD.trim() : null,
    passcode: env.CROWDOS_PASSCODE ? env.CROWDOS_PASSCODE.trim() : "",
    apiKey: env.CROWDOS_API_KEY ? env.CROWDOS_API_KEY.trim() : "",
    bearerToken: env.CROWDOS_BEARER_TOKEN ? env.CROWDOS_BEARER_TOKEN.trim() : "",
  };
}

// ---------------------------------------------------------------------------
// Deterministic Mulberry32 PRNG & Geo Projection Helpers
// ---------------------------------------------------------------------------

function createMulberry32(seed) {
  let state = seed >>> 0;
  return function nextRandom() {
    state = (state + 0x6d2b79f5) >>> 0;
    let t = Math.imul(state ^ (state >>> 15), 1 | state);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

function round2(value) {
  return Math.round(value * 100) / 100;
}

function round6(value) {
  return Math.round(value * 1_000_000) / 1_000_000;
}

function clamp(value, min, max) {
  return Math.max(min, Math.min(max, value));
}

/**
 * Mirrors cn.crowdos.server.service.GeoUtils.projectToLogicalGrid so that
 * workers, tasks, and trajectory pings share a consistent Chang'an Campus anchor.
 */
function projectToLogicalGrid(lat, lng, anchorLat = CAMPUS_CENTER_LAT, anchorLng = CAMPUS_CENTER_LNG) {
  const cosLat = Math.max(0.15, Math.cos((anchorLat * Math.PI) / 180));
  const dxMeters = (lng - anchorLng) * METERS_PER_LAT_DEGREE * cosLat;
  const dyMeters = (lat - anchorLat) * METERS_PER_LAT_DEGREE;
  const x = clamp(50.0 + dxMeters / GRID_METERS_PER_UNIT, 2.0, 98.0);
  const y = clamp(50.0 + dyMeters / GRID_METERS_PER_UNIT, 2.0, 98.0);
  return { x: round2(x), y: round2(y) };
}

function sampleCampusCoordinate(rng) {
  const lat = round6(CAMPUS_CENTER_LAT + (rng() * 2 - 1) * CAMPUS_SPAN_DEG);
  const lng = round6(CAMPUS_CENTER_LNG + (rng() * 2 - 1) * CAMPUS_SPAN_DEG);
  const { x, y } = projectToLogicalGrid(lat, lng);
  return { lat, lng, x, y };
}

function buildDeterministicWorkloads(config) {
  const rng = createMulberry32(config.seed);

  // 1. Workers: deterministic 60% HUMAN / 20% UAV / 20% VEHICLE mix
  const extraSkillPool = ["wifi", "air_quality", "thermal", "lidar"];
  const workers = [];
  for (let i = 0; i < config.workers; i++) {
    const slot = i % 5;
    const nodeType = slot < 3 ? "HUMAN" : slot === 3 ? "UAV" : "VEHICLE";
    // Mix of HUMAN and VIRTUAL kinds (HUMAN nodes alternate HUMAN/VIRTUAL; UAV/VEHICLE are VIRTUAL)
    const kind = nodeType === "HUMAN" ? (i % 2 === 0 ? "HUMAN" : "VIRTUAL") : "VIRTUAL";

    // Deterministic skills: always includes camera, plus deterministic gps/noise/extras
    const skills = ["camera"];
    if (rng() < 0.85) skills.push("gps");
    if (rng() < 0.65) skills.push("noise");
    const extraCount = 1 + Math.floor(rng() * 2);
    for (let s = 0; s < extraCount; s++) {
      const candidate = extraSkillPool[Math.floor(rng() * extraSkillPool.length)];
      if (!skills.includes(candidate)) {
        skills.push(candidate);
      }
    }

    const coord = sampleCampusCoordinate(rng);
    const reliability = round2(0.76 + rng() * 0.23);
    const bidCost = round2(5.0 + rng() * 20.0);
    const batteryLevel = round2(75.0 + rng() * 25.0);
    const locationAccuracyMeters = round2(3.0 + rng() * 12.0);
    const tag = String(i + 1).padStart(4, "0");

    workers.push({
      index: i,
      payload: {
        name: `LT-${nodeType}-${tag}`,
        kind,
        nodeType,
        skills,
        latitude: coord.lat,
        longitude: coord.lng,
        x: coord.x,
        y: coord.y,
        reliability,
        bidCost,
        batteryLevel,
        locationAccuracyMeters,
        malicious: false,
      },
    });
  }

  // 2. Tasks: deterministic GEO tasks around Chang'an Campus
  const campusZones = [
    "Chang'an Library Plaza",
    "Qixiang Building East",
    "Xinghua Lake Walkway",
    "Yuntian Stadium Gate",
    "HaiTian Garden Road",
    "East Gate Bus Stop",
    "Teaching Building West",
    "Aeronautics Lab Court",
  ];
  const tasks = [];
  for (let i = 0; i < config.tasks; i++) {
    const coord = sampleCampusCoordinate(rng);
    const rewardPool = round2(30.0 + rng() * 70.0);
    const zone = campusZones[i % campusZones.length];
    const tag = String(i + 1).padStart(3, "0");

    tasks.push({
      index: i,
      payload: {
        title: `Campus Field Photo #${tag} - ${zone}`,
        description: `Deterministic load-test GEO photo task at ${zone} (seed=${config.seed})`,
        taskType: "PHOTO",
        latitude: coord.lat,
        longitude: coord.lng,
        x: coord.x,
        y: coord.y,
        geofenceMeters: 500,
        coordinateMode: "GEO",
        rewardPool,
        requiredSkills: ["camera"],
        verificationMode: "MANUAL_REVIEW",
        minSubmissions: 1,
        openForClaim: true,
      },
    });
  }

  // 3. Trajectory ping specs (worker index + deterministic GPS drift)
  const trajSpecs = [];
  for (let i = 0; i < config.trajPings; i++) {
    const workerIndex = config.workers > 0 ? Math.floor(rng() * config.workers) : 0;
    const dLat = (rng() * 2 - 1) * 0.0012;
    const dLng = (rng() * 2 - 1) * 0.0012;
    const accuracy = round2(2.5 + rng() * 9.5);
    const speed = round2(0.8 + rng() * 14.0);
    trajSpecs.push({
      index: i,
      workerIndex,
      dLat,
      dLng,
      accuracy,
      speed,
    });
  }

  return { workers, tasks, trajSpecs };
}

// ---------------------------------------------------------------------------
// Stats & Percentile Aggregation
// ---------------------------------------------------------------------------

function percentile(sortedAsc, p) {
  if (sortedAsc.length === 0) return 0;
  if (sortedAsc.length === 1) return round2(sortedAsc[0]);
  const rank = (p / 100) * (sortedAsc.length - 1);
  const lo = Math.floor(rank);
  const hi = Math.ceil(rank);
  if (lo === hi) return round2(sortedAsc[lo]);
  const frac = rank - lo;
  return round2(sortedAsc[lo] + (sortedAsc[hi] - sortedAsc[lo]) * frac);
}

function summarizeLatencies(latencies) {
  if (!latencies.length) {
    return { minMs: 0, p50Ms: 0, p95Ms: 0, p99Ms: 0, maxMs: 0 };
  }
  const sorted = latencies.slice().sort((a, b) => a - b);
  return {
    minMs: round2(sorted[0]),
    p50Ms: percentile(sorted, 50),
    p95Ms: percentile(sorted, 95),
    p99Ms: percentile(sorted, 99),
    maxMs: round2(sorted[sorted.length - 1]),
  };
}

function createStageRecorder(stageName) {
  return {
    stage: stageName,
    totalRequests: 0,
    successCount: 0,
    http4xx: 0,
    http429: 0,
    http5xx: 0,
    networkErrors: 0,
    latencies: [],
    sampleErrors: [],
    startedAt: performance.now(),
    endedAt: 0,
  };
}

function recordOutcome(rec, outcome) {
  rec.totalRequests += 1;
  rec.latencies.push(outcome.latencyMs);
  if (outcome.networkError) {
    rec.networkErrors += 1;
    if (rec.sampleErrors.length < 5) {
      rec.sampleErrors.push(`NETWORK: ${outcome.errorMessage}`);
    }
    return;
  }
  if (outcome.status >= 200 && outcome.status < 300) {
    rec.successCount += 1;
  } else if (outcome.status >= 400 && outcome.status < 500) {
    rec.http4xx += 1;
    if (outcome.status === 429) {
      rec.http429 += 1;
    }
    if (rec.sampleErrors.length < 5) {
      rec.sampleErrors.push(`HTTP ${outcome.status}: ${outcome.errorSnippet || ""}`.trim());
    }
  } else if (outcome.status >= 500) {
    rec.http5xx += 1;
    if (rec.sampleErrors.length < 5) {
      rec.sampleErrors.push(`HTTP ${outcome.status}: ${outcome.errorSnippet || ""}`.trim());
    }
  }
}

function finalizeStage(rec, extra = {}) {
  const durationMs = Math.max(0.01, (rec.endedAt || performance.now()) - rec.startedAt);
  const latencyStats = summarizeLatencies(rec.latencies);
  return {
    stage: rec.stage,
    totalRequests: rec.totalRequests,
    successCount: rec.successCount,
    http4xx: rec.http4xx,
    http429: rec.http429,
    http5xx: rec.http5xx,
    networkErrors: rec.networkErrors,
    durationMs: round2(durationMs),
    throughputRps: round2((rec.totalRequests * 1000) / durationMs),
    ...latencyStats,
    ...(rec.sampleErrors.length > 0 ? { sampleErrors: rec.sampleErrors } : {}),
    ...extra,
  };
}

// ---------------------------------------------------------------------------
// HTTP Helpers & Concurrency Pool
// ---------------------------------------------------------------------------

function buildHeaders(config, extraHeaders = {}) {
  const headers = { ...extraHeaders };
  if (config.apiKey) {
    headers["X-CrowdOS-Api-Key"] = config.apiKey;
  }
  if (config.bearerToken) {
    headers.Authorization = `Bearer ${config.bearerToken}`;
  }
  if (config.passcode) {
    headers["X-CrowdOS-Passcode"] = config.passcode;
  }
  return headers;
}

async function timedRequest(config, method, pathname, { body, timeoutMs, accept = "application/json" } = {}) {
  const url = `${config.baseUrl}${pathname}`;
  const controller = new AbortController();
  const effectiveTimeout = timeoutMs || config.requestTimeoutMs;
  const timer = setTimeout(() => controller.abort(new Error(`Timeout after ${effectiveTimeout}ms`)), effectiveTimeout);
  const headers = buildHeaders(config, { Accept: accept });
  let payloadStr;
  if (body !== undefined) {
    headers["Content-Type"] = "application/json";
    payloadStr = JSON.stringify(body);
  }

  const t0 = performance.now();
  try {
    const res = await fetch(url, {
      method,
      headers,
      body: payloadStr,
      signal: controller.signal,
    });
    const text = await res.text();
    const latencyMs = performance.now() - t0;
    let json = null;
    if (text && accept.includes("json")) {
      try {
        json = JSON.parse(text);
      } catch {
        json = null;
      }
    }
    return {
      ok: res.ok,
      status: res.status,
      latencyMs,
      text,
      bytes: Buffer.byteLength(text, "utf8"),
      json,
      networkError: false,
      errorSnippet: res.ok ? "" : text.slice(0, 180).replace(/\s+/g, " "),
    };
  } catch (err) {
    const latencyMs = performance.now() - t0;
    return {
      ok: false,
      status: 0,
      latencyMs,
      text: "",
      bytes: 0,
      json: null,
      networkError: true,
      errorMessage: err instanceof Error ? err.message : String(err),
    };
  } finally {
    clearTimeout(timer);
  }
}

async function runConcurrentPool(items, concurrency, workerFn) {
  const total = items.length;
  if (total === 0) return [];
  const results = new Array(total);
  const limit = Math.max(1, Math.min(concurrency, total));
  let cursor = 0;

  async function runLane() {
    while (true) {
      const idx = cursor;
      cursor += 1;
      if (idx >= total) break;
      results[idx] = await workerFn(items[idx], idx);
    }
  }

  const lanes = [];
  for (let i = 0; i < limit; i++) {
    lanes.push(runLane());
  }
  await Promise.all(lanes);
  return results;
}

// ---------------------------------------------------------------------------
// Prometheus Exposition Format Parser (Graceful if Disabled)
// ---------------------------------------------------------------------------

const TARGET_PROM_METRICS = new Set([
  "crowdos_tasks_total",
  "crowdos_participants_total",
  "crowdos_submissions_total",
  "crowdos_tasks_active",
  "crowdos_participants_human",
  "crowdos_rate_limited_total",
  "jvm_memory_used_bytes",
]);

function parsePrometheusMetrics(rawText) {
  const parsed = {};
  const lines = rawText.split(/\r?\n/);

  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (!line || line.startsWith("#")) continue;

    let metricName = "";
    let labelsRaw = "";
    let valueToken = "";

    const braceStart = line.indexOf("{");
    const firstSpace = line.search(/\s/);

    if (braceStart > 0 && (firstSpace === -1 || braceStart < firstSpace)) {
      const braceEnd = line.indexOf("}", braceStart + 1);
      if (braceEnd === -1) continue;
      metricName = line.slice(0, braceStart).trim();
      labelsRaw = line.slice(braceStart + 1, braceEnd);
      const rest = line.slice(braceEnd + 1).trim();
      const restSpace = rest.search(/\s/);
      valueToken = restSpace === -1 ? rest : rest.slice(0, restSpace);
    } else {
      if (firstSpace === -1) continue;
      metricName = line.slice(0, firstSpace).trim();
      const rest = line.slice(firstSpace + 1).trim();
      const restSpace = rest.search(/\s/);
      valueToken = restSpace === -1 ? rest : rest.slice(0, restSpace);
    }

    if (!TARGET_PROM_METRICS.has(metricName)) continue;

    const num = Number(valueToken);
    if (!Number.isFinite(num)) continue;

    if (metricName === "jvm_memory_used_bytes") {
      parsed.jvm_memory_used_bytes = (parsed.jvm_memory_used_bytes || 0) + num;
      if (labelsRaw.includes('area="heap"')) {
        parsed.jvm_memory_used_bytes_heap = (parsed.jvm_memory_used_bytes_heap || 0) + num;
      } else if (labelsRaw.includes('area="nonheap"')) {
        parsed.jvm_memory_used_bytes_nonheap = (parsed.jvm_memory_used_bytes_nonheap || 0) + num;
      }
    } else {
      parsed[metricName] = (parsed[metricName] || 0) + num;
    }
  }

  for (const key of Object.keys(parsed)) {
    parsed[key] = round2(parsed[key]);
  }
  return parsed;
}

async function scrapePrometheus(config) {
  const res = await timedRequest(config, "GET", "/actuator/prometheus", {
    accept: "text/plain; version=0.0.4, text/plain, */*",
    timeoutMs: 10000,
  });
  if (res.networkError || res.status !== 200) {
    return {
      available: false,
      status: res.status || null,
      latencyMs: round2(res.latencyMs),
      metrics: {},
      note: res.networkError
        ? `Network error: ${res.errorMessage}`
        : `HTTP ${res.status} (actuator prometheus endpoint disabled or unavailable)`,
    };
  }
  return {
    available: true,
    status: res.status,
    latencyMs: round2(res.latencyMs),
    metrics: parsePrometheusMetrics(res.text),
    note: null,
  };
}

function computePrometheusDeltas(beforeMetrics, afterMetrics) {
  const keys = new Set([...Object.keys(beforeMetrics || {}), ...Object.keys(afterMetrics || {})]);
  const deltas = {};
  for (const key of keys) {
    const b = beforeMetrics[key];
    const a = afterMetrics[key];
    if (Number.isFinite(b) && Number.isFinite(a)) {
      deltas[key] = round2(a - b);
    }
  }
  return deltas;
}

// ---------------------------------------------------------------------------
// Concurrent SSE Client Manager
// ---------------------------------------------------------------------------

function createSsePool(config) {
  const clients = [];
  let shuttingDown = false;
  const eventTypeCounts = Object.create(null);

  function incrementType(name) {
    const key = name || "message";
    eventTypeCounts[key] = (eventTypeCounts[key] || 0) + 1;
  }

  function processSseFrame(client, rawFrame, resolveHandshake) {
    const lines = rawFrame.split("\n");
    let eventName = "";
    let hasData = false;
    const dataLines = [];

    for (const rawLine of lines) {
      if (!rawLine || rawLine.startsWith(":")) continue;
      const colonIdx = rawLine.indexOf(":");
      const field = colonIdx === -1 ? rawLine : rawLine.slice(0, colonIdx);
      let val = colonIdx === -1 ? "" : rawLine.slice(colonIdx + 1);
      if (val.startsWith(" ")) {
        val = val.slice(1);
      }
      if (field === "event") {
        eventName = val;
      } else if (field === "data") {
        hasData = true;
        dataLines.push(val);
      }
    }

    if (!eventName && !hasData) return;

    const dataPayload = dataLines.join("\n");
    let parsedJson = null;
    if (dataPayload) {
      try {
        parsedJson = JSON.parse(dataPayload);
      } catch {
        parsedJson = null;
      }
    }

    const isConnectedHandshake =
      eventName === "connected" ||
      (parsedJson !== null && typeof parsedJson === "object" && parsedJson.status === "connected");

    if (eventName) {
      client.namedEventFrames += 1;
    }

    if (isConnectedHandshake) {
      if (!client.connected) {
        client.connected = true;
        client.handshakeMs = round2(performance.now() - client.startedAt);
        resolveHandshake(true);
      }
      client.handshakeEvents += 1;
      client.totalEvents += 1;
      incrementType("connected");
    } else {
      client.broadcastEvents += 1;
      client.totalEvents += 1;
      const payloadType =
        parsedJson && typeof parsedJson.type === "string"
          ? parsedJson.type
          : eventName || "message";
      incrementType(payloadType);
    }
  }

  async function start() {
    if (config.sseClients <= 0) {
      return;
    }

    const handshakePromises = [];
    const url = `${config.baseUrl}/api/v1/events/stream`;

    for (let i = 0; i < config.sseClients; i++) {
      const controller = new AbortController();
      const client = {
        id: i + 1,
        controller,
        startedAt: performance.now(),
        connected: false,
        handshakeMs: null,
        totalEvents: 0,
        handshakeEvents: 0,
        broadcastEvents: 0,
        namedEventFrames: 0,
        httpStatus: 0,
        streamErrors: 0,
        errorMessage: null,
        donePromise: null,
      };
      clients.push(client);

      let resolveHandshake;
      const handshakePromise = new Promise((resolve) => {
        resolveHandshake = resolve;
      });
      const handshakeTimer = setTimeout(() => {
        if (!client.connected) {
          client.errorMessage = `SSE handshake timeout after ${config.sseHandshakeTimeoutMs}ms`;
          resolveHandshake(false);
        }
      }, config.sseHandshakeTimeoutMs);

      const safeResolveHandshake = (ok) => {
        clearTimeout(handshakeTimer);
        resolveHandshake(ok);
      };

      client.donePromise = (async () => {
        try {
          const res = await fetch(url, {
            method: "GET",
            headers: buildHeaders(config, {
              Accept: "text/event-stream",
              "Cache-Control": "no-cache",
            }),
            signal: controller.signal,
          });
          client.httpStatus = res.status;
          if (!res.ok || !res.body) {
            client.errorMessage = `SSE HTTP ${res.status}`;
            if (res.status >= 500 || !res.body) {
              client.streamErrors += 1;
            }
            safeResolveHandshake(false);
            return;
          }

          const reader = res.body.getReader();
          const decoder = new TextDecoder("utf-8");
          let buffer = "";

          while (true) {
            const { value, done } = await reader.read();
            if (done) break;
            if (value && value.byteLength > 0) {
              buffer += decoder.decode(value, { stream: true });
              if (buffer.includes("\r")) {
                buffer = buffer.replace(/\r\n/g, "\n").replace(/\r/g, "\n");
              }
              let sepIdx = buffer.indexOf("\n\n");
              while (sepIdx !== -1) {
                const frame = buffer.slice(0, sepIdx);
                buffer = buffer.slice(sepIdx + 2);
                if (frame.trim().length > 0) {
                  processSseFrame(client, frame, safeResolveHandshake);
                }
                sepIdx = buffer.indexOf("\n\n");
              }
            }
          }

          if (buffer.trim().length > 0) {
            processSseFrame(client, buffer, safeResolveHandshake);
          }
          safeResolveHandshake(client.connected);
        } catch (err) {
          if (!shuttingDown) {
            client.streamErrors += 1;
            client.errorMessage = err instanceof Error ? err.message : String(err);
          }
          safeResolveHandshake(client.connected);
        }
      })();

      handshakePromises.push(handshakePromise);
    }

    await Promise.all(handshakePromises);
  }

  async function stop() {
    shuttingDown = true;
    for (const client of clients) {
      try {
        client.controller.abort();
      } catch {
        // Ignore abort cleanup error
      }
    }
    await Promise.allSettled(clients.map((c) => c.donePromise));
  }

  function summarize() {
    let connectedClients = 0;
    let failedClients = 0;
    let totalEventsReceived = 0;
    let handshakeEvents = 0;
    let broadcastEvents = 0;
    let namedEventFrames = 0;
    let streamErrors = 0;
    let http4xx = 0;
    let http5xx = 0;
    const connectLatencies = [];
    const sampleErrors = [];

    for (const c of clients) {
      if (c.connected) {
        connectedClients += 1;
        if (Number.isFinite(c.handshakeMs)) {
          connectLatencies.push(c.handshakeMs);
        }
      } else {
        failedClients += 1;
      }
      totalEventsReceived += c.totalEvents;
      handshakeEvents += c.handshakeEvents;
      broadcastEvents += c.broadcastEvents;
      namedEventFrames += c.namedEventFrames;
      streamErrors += c.streamErrors;
      if (c.httpStatus >= 400 && c.httpStatus < 500) http4xx += 1;
      if (c.httpStatus >= 500) http5xx += 1;
      if (c.errorMessage && sampleErrors.length < 5) {
        sampleErrors.push(`client#${c.id}: ${c.errorMessage}`);
      }
    }

    const avgEventsPerClient =
      connectedClients > 0 ? round2(totalEventsReceived / connectedClients) : 0;

    return {
      targetClients: config.sseClients,
      connectedClients,
      failedClients,
      totalEventsReceived,
      avgEventsPerClient,
      handshakeEvents,
      broadcastEvents,
      namedEventFrames,
      http4xx,
      http5xx,
      streamErrors,
      connectLatencyMs: summarizeLatencies(connectLatencies),
      eventTypeCounts: Object.fromEntries(
        Object.entries(eventTypeCounts).sort((a, b) => b[1] - a[1])
      ),
      ...(sampleErrors.length > 0 ? { sampleErrors } : {}),
    };
  }

  return { start, stop, summarize };
}

// ---------------------------------------------------------------------------
// Formatting & Report Generation (Console + Markdown + JSON)
// ---------------------------------------------------------------------------

function formatBytesMiB(bytes) {
  if (!Number.isFinite(bytes)) return "n/a";
  return `${round2(bytes / (1024 * 1024))} MiB`;
}

function renderMarkdownReport(report) {
  const lines = [];
  lines.push("# CrowdOS 500-Worker + 200-Task Concurrency & SSE Load Test Report");
  lines.push("");
  lines.push(`- **Timestamp (UTC)**: \`${report.timestampUtc}\``);
  lines.push(`- **Target URL**: \`${report.config.baseUrl}\``);
  lines.push(`- **Server Version / Storage**: \`${report.server.version || "unknown"}\` / \`${report.server.storageType || "unknown"}\``);
  lines.push(`- **Workload Parameters**: \`SEED=${report.config.seed}\`, \`WORKERS=${report.config.workers}\`, \`TASKS=${report.config.tasks}\`, \`TRAJ_PINGS=${report.config.trajPings}\`, \`SSE_CLIENTS=${report.config.sseClients}\`, \`CONCURRENCY=${report.config.concurrency}\`, \`ALGORITHM=${report.config.algorithm}\``);
  lines.push(`- **Total Suite Duration**: \`${report.overall.totalDurationMs} ms\``);
  lines.push(`- **Pass Gate**: **${report.gate.passed ? "PASS" : "FAIL"}**`);
  lines.push("");

  lines.push("## Stage Latency & Throughput");
  lines.push("");
  lines.push("| Stage | Req | 2xx | 4xx | 5xx | NetErr | Duration (ms) | RPS | Min | P50 | P95 | P99 | Max |");
  lines.push("| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |");
  for (const s of report.stages) {
    lines.push(
      `| ${s.stage} | ${s.totalRequests} | ${s.successCount} | ${s.http4xx} | ${s.http5xx} | ${s.networkErrors} | ${s.durationMs} | ${s.throughputRps} | ${s.minMs} | ${s.p50Ms} | ${s.p95Ms} | ${s.p99Ms} | ${s.maxMs} |`
    );
  }
  lines.push("");

  lines.push("## Workload Outcomes");
  lines.push("");
  lines.push(`- **Workers Registered**: ${report.outcomes.registeredWorkers} / ${report.config.workers} (nodeType mix: \`HUMAN=${report.outcomes.nodeTypeCounts.HUMAN}\`, \`UAV=${report.outcomes.nodeTypeCounts.UAV}\`, \`VEHICLE=${report.outcomes.nodeTypeCounts.VEHICLE}\`; kind mix: \`HUMAN=${report.outcomes.kindCounts.HUMAN}\`, \`VIRTUAL=${report.outcomes.kindCounts.VIRTUAL}\`)`);
  lines.push(`- **Tasks Created**: ${report.outcomes.createdTasks} / ${report.config.tasks}`);
  lines.push(`- **Batch Dispatch (${report.outcomes.dispatch.algorithm || report.config.algorithm})**: dispatchedTasks=${report.outcomes.dispatch.dispatchedTaskCount}, assignedWorkers=${report.outcomes.dispatch.totalAssignedWorkers}, assignedEdges=${report.outcomes.dispatch.assignedEdgeCount}, unassigned=${report.outcomes.dispatch.unassignedCount}`);
  lines.push(`- **GPS Trajectory Pings Succeeded**: ${report.outcomes.trajectoryPingsSucceeded} / ${report.config.trajPings}`);
  lines.push(`- **Live Snapshot Under Load**: participants=${report.outcomes.snapshot.participants}, tasks=${report.outcomes.snapshot.tasks}, assignments=${report.outcomes.snapshot.assignments}, payloadBytes=${report.outcomes.snapshot.payloadBytes}`);
  lines.push("");

  lines.push("## Concurrent SSE Streaming Summary");
  lines.push("");
  lines.push(`- **Connected Clients**: ${report.sse.connectedClients} / ${report.sse.targetClients} (failed=${report.sse.failedClients}, streamErrors=${report.sse.streamErrors})`);
  lines.push(`- **Total Events Received**: ${report.sse.totalEventsReceived} (handshake=${report.sse.handshakeEvents}, broadcast=${report.sse.broadcastEvents}, avgEventsPerClient=${report.sse.avgEventsPerClient})`);
  lines.push(`- **Handshake Latency (ms)**: min=${report.sse.connectLatencyMs.minMs}, p50=${report.sse.connectLatencyMs.p50Ms}, p95=${report.sse.connectLatencyMs.p95Ms}, max=${report.sse.connectLatencyMs.maxMs}`);
  const eventTypes = Object.entries(report.sse.eventTypeCounts);
  if (eventTypes.length > 0) {
    lines.push(`- **Event Types**: ${eventTypes.map(([k, v]) => `\`${k}\`=${v}`).join(", ")}`);
  }
  lines.push("");

  lines.push("## Prometheus Metrics (Before / After Deltas)");
  lines.push("");
  if (!report.prometheus.available) {
    lines.push(`- Prometheus endpoint unavailable or disabled (\`${report.prometheus.note || "disabled"}\`).`);
  } else {
    lines.push("| Metric | Before | After | Delta |");
    lines.push("| --- | ---: | ---: | ---: |");
    const metricOrder = [
      "crowdos_tasks_total",
      "crowdos_participants_total",
      "crowdos_submissions_total",
      "crowdos_tasks_active",
      "crowdos_participants_human",
      "crowdos_rate_limited_total",
      "jvm_memory_used_bytes",
      "jvm_memory_used_bytes_heap",
      "jvm_memory_used_bytes_nonheap",
    ];
    for (const key of metricOrder) {
      const b = report.prometheus.before[key];
      const a = report.prometheus.after[key];
      const d = report.prometheus.deltas[key];
      if (b === undefined && a === undefined) continue;
      const isMem = key.startsWith("jvm_memory_used_bytes");
      const fmt = (val) => (val === undefined ? "n/a" : isMem ? `${val} (${formatBytesMiB(val)})` : String(val));
      lines.push(`| \`${key}\` | ${fmt(b)} | ${fmt(a)} | ${fmt(d)} |`);
    }
  }
  lines.push("");

  lines.push("## Pass Gate Verification");
  lines.push("");
  lines.push("| Check | Expected | Actual | Result |");
  lines.push("| --- | --- | --- | --- |");
  for (const c of report.gate.checks) {
    lines.push(`| \`${c.name}\` | \`${c.expected}\` | \`${c.actual}\` | ${c.passed ? "PASS" : "FAIL"} |`);
  }
  lines.push("");

  if (report.overall.http429 > 0) {
    lines.push("> **Note**: Observed HTTP 429 Too Many Requests responses. When benchmarking against `crowdos-server`, disable or raise API rate limits (`CROWDOS_RATE_LIMIT_ENABLED=false` or `CROWDOS_API_RATE_LIMIT_RPM=10000`).");
    lines.push("");
  }

  return `${lines.join("\n")}\n`;
}

function writeOutputFile(filePath, content) {
  const resolved = path.resolve(filePath);
  fs.mkdirSync(path.dirname(resolved), { recursive: true });
  fs.writeFileSync(resolved, content, { encoding: "utf8" });
  return resolved;
}

function printConsoleSummary(report) {
  console.log("=".repeat(96));
  console.log(`CrowdOS Load Test (${report.config.workers}w / ${report.config.tasks}t / ${report.config.trajPings} pings / ${report.config.sseClients} SSE / conc=${report.config.concurrency} / seed=${report.config.seed})`);
  console.log(`Target: ${report.config.baseUrl} | Server: ${report.server.version || "unknown"} (${report.server.storageType || "unknown"}) | Total: ${report.overall.totalDurationMs} ms`);
  console.log("-".repeat(96));
  console.log(
    "Stage".padEnd(20) +
      "Req".padStart(6) +
      "2xx".padStart(6) +
      "4xx".padStart(5) +
      "5xx".padStart(5) +
      "Net".padStart(5) +
      "Dur(ms)".padStart(10) +
      "RPS".padStart(9) +
      "P50".padStart(8) +
      "P95".padStart(8) +
      "P99".padStart(8) +
      "Max".padStart(8)
  );
  console.log("-".repeat(96));
  for (const s of report.stages) {
    console.log(
      s.stage.padEnd(20) +
        String(s.totalRequests).padStart(6) +
        String(s.successCount).padStart(6) +
        String(s.http4xx).padStart(5) +
        String(s.http5xx).padStart(5) +
        String(s.networkErrors).padStart(5) +
        String(s.durationMs).padStart(10) +
        String(s.throughputRps).padStart(9) +
        String(s.p50Ms).padStart(8) +
        String(s.p95Ms).padStart(8) +
        String(s.p99Ms).padStart(8) +
        String(s.maxMs).padStart(8)
    );
  }
  console.log("-".repeat(96));
  console.log(
    `SSE: connected=${report.sse.connectedClients}/${report.sse.targetClients}, totalEvents=${report.sse.totalEventsReceived}, avg/client=${report.sse.avgEventsPerClient}, handshake=${report.sse.handshakeEvents}, broadcast=${report.sse.broadcastEvents}, errors=${report.sse.streamErrors}`
  );
  console.log(
    `Dispatch (${report.outcomes.dispatch.algorithm || report.config.algorithm}): dispatchedTasks=${report.outcomes.dispatch.dispatchedTaskCount}, assignedWorkers=${report.outcomes.dispatch.totalAssignedWorkers}, edges=${report.outcomes.dispatch.assignedEdgeCount}, unassigned=${report.outcomes.dispatch.unassignedCount}`
  );
  console.log(
    `Snapshot: participants=${report.outcomes.snapshot.participants}, tasks=${report.outcomes.snapshot.tasks}, assignments=${report.outcomes.snapshot.assignments}, bytes=${report.outcomes.snapshot.payloadBytes}`
  );
  if (report.prometheus.available) {
    const d = report.prometheus.deltas;
    console.log(
      `Prometheus deltas: tasks=${d.crowdos_tasks_total ?? "n/a"}, participants=${d.crowdos_participants_total ?? "n/a"}, submissions=${d.crowdos_submissions_total ?? "n/a"}, jvmMem=${d.jvm_memory_used_bytes !== undefined ? formatBytesMiB(d.jvm_memory_used_bytes) : "n/a"}`
    );
  } else {
    console.log(`Prometheus: unavailable (${report.prometheus.note || "disabled"})`);
  }
  console.log("-".repeat(96));
  for (const c of report.gate.checks) {
    console.log(`  [${c.passed ? "PASS" : "FAIL"}] ${c.name} (expected ${c.expected}, actual ${c.actual})`);
  }
  if (report.overall.http429 > 0) {
    console.log(
      `  [HINT] Received ${report.overall.http429} HTTP 429 responses; set CROWDOS_RATE_LIMIT_ENABLED=false or raise CROWDOS_API_RATE_LIMIT_RPM for load tests.`
    );
  }
  console.log("=".repeat(96));
  console.log(`FINAL GATE: ${report.gate.passed ? "PASS" : "FAIL"}`);
}

// ---------------------------------------------------------------------------
// Main Execution Flow
// ---------------------------------------------------------------------------

async function main() {
  const config = loadConfig();
  const suiteStartedAt = performance.now();
  const workloads = buildDeterministicWorkloads(config);
  const stages = [];
  const serverInfo = { version: null, storageType: null, authEnabled: null, activeAlgorithm: null };

  const ssePool = createSsePool(config);
  let sseStopped = false;

  try {
    // 1. Pre-flight Health Check
    const healthRec = createStageRecorder("health");
    const healthRes = await timedRequest(config, "GET", "/api/v1/system/health");
    recordOutcome(healthRec, healthRes);
    healthRec.endedAt = performance.now();
    stages.push(finalizeStage(healthRec));

    if (healthRes.ok && healthRes.json) {
      serverInfo.version = healthRes.json.version || null;
      serverInfo.storageType = healthRes.json.storageType || null;
      serverInfo.authEnabled = Boolean(healthRes.json.authEnabled);
      serverInfo.activeAlgorithm = healthRes.json.activeAlgorithm || null;
    }

    // 2. Reset Live State Before Run
    const resetRec = createStageRecorder("reset");
    const resetRes = await timedRequest(config, "POST", "/api/v1/hybrid/reset", { body: {} });
    recordOutcome(resetRec, resetRes);
    resetRec.endedAt = performance.now();
    stages.push(finalizeStage(resetRec));

    // 3. Scrape Prometheus Baseline (After Reset, Before Load)
    const promBefore = await scrapePrometheus(config);

    // 4. Open Concurrent SSE Clients & Confirm Connected Handshakes
    await ssePool.start();

    // 5. Register Workers Concurrently
    const nodeTypeCounts = { HUMAN: 0, UAV: 0, VEHICLE: 0 };
    const kindCounts = { HUMAN: 0, VIRTUAL: 0 };
    const registeredByIndex = new Array(config.workers).fill(null);

    const workersRec = createStageRecorder("register_workers");
    await runConcurrentPool(workloads.workers, config.concurrency, async (item) => {
      const res = await timedRequest(config, "POST", "/api/v1/participants", {
        body: item.payload,
      });
      recordOutcome(workersRec, res);
      if (res.ok && res.json && res.json.id) {
        registeredByIndex[item.index] = {
          id: res.json.id,
          lat: item.payload.latitude,
          lng: item.payload.longitude,
        };
        const nt = item.payload.nodeType;
        if (Object.prototype.hasOwnProperty.call(nodeTypeCounts, nt)) {
          nodeTypeCounts[nt] += 1;
        }
        const kd = item.payload.kind;
        if (Object.prototype.hasOwnProperty.call(kindCounts, kd)) {
          kindCounts[kd] += 1;
        }
      }
    });
    workersRec.endedAt = performance.now();
    const registeredWorkers = registeredByIndex.filter(Boolean);
    stages.push(finalizeStage(workersRec, { registeredWorkers: registeredWorkers.length }));

    // 6. Create GEO Tasks Concurrently
    const createdTaskIds = [];
    const tasksRec = createStageRecorder("create_tasks");
    await runConcurrentPool(workloads.tasks, config.concurrency, async (item) => {
      const res = await timedRequest(config, "POST", "/api/v1/tasks", {
        body: item.payload,
      });
      recordOutcome(tasksRec, res);
      if (res.ok && res.json && res.json.id) {
        createdTaskIds.push(res.json.id);
      }
    });
    tasksRec.endedAt = performance.now();
    stages.push(finalizeStage(tasksRec, { createdTasks: createdTaskIds.length }));

    // 7a. Set Active Algorithm
    const algoRec = createStageRecorder("set_algorithm");
    const algoRes = await timedRequest(config, "PUT", "/api/v1/algorithms/active", {
      body: { algorithm: config.algorithm },
    });
    recordOutcome(algoRec, algoRes);
    algoRec.endedAt = performance.now();
    stages.push(finalizeStage(algoRec, { algorithm: algoRes.json?.activeAlgorithm || config.algorithm }));

    // 7b. Batch Dispatch
    const dispatchOutcome = {
      algorithm: config.algorithm,
      dispatchedTaskCount: 0,
      totalAssignedWorkers: 0,
      assignedEdgeCount: 0,
      totalTravelDistance: 0,
      totalEstimatedCost: 0,
      unassignedCount: 0,
    };
    const dispatchRec = createStageRecorder("batch_dispatch");
    const dispatchRes = await timedRequest(config, "POST", "/api/v1/dispatch", {
      body: {},
      timeoutMs: config.dispatchTimeoutMs,
    });
    recordOutcome(dispatchRec, dispatchRes);
    dispatchRec.endedAt = performance.now();
    if (dispatchRes.ok && dispatchRes.json) {
      dispatchOutcome.algorithm = dispatchRes.json.algorithm || config.algorithm;
      dispatchOutcome.dispatchedTaskCount = Number(dispatchRes.json.dispatchedTaskCount || 0);
      dispatchOutcome.totalAssignedWorkers = Number(dispatchRes.json.totalAssignedWorkers || 0);
      dispatchOutcome.assignedEdgeCount = Array.isArray(dispatchRes.json.edges)
        ? dispatchRes.json.edges.length
        : 0;
      dispatchOutcome.totalTravelDistance = Number(dispatchRes.json.totalTravelDistance || 0);
      dispatchOutcome.totalEstimatedCost = Number(dispatchRes.json.totalEstimatedCost || 0);
      dispatchOutcome.unassignedCount = Array.isArray(dispatchRes.json.unassignedDiagnostics)
        ? dispatchRes.json.unassignedDiagnostics.length
        : 0;
    }
    stages.push(finalizeStage(dispatchRec, dispatchOutcome));

    // 8. Concurrent GPS Trajectory Pings
    let trajectoryPingsSucceeded = 0;
    const trajRec = createStageRecorder("trajectory_pings");
    const baseTimestamp = Date.now();
    if (registeredWorkers.length > 0 && workloads.trajSpecs.length > 0) {
      await runConcurrentPool(workloads.trajSpecs, config.concurrency, async (spec) => {
        const target = registeredWorkers[spec.workerIndex % registeredWorkers.length];
        const lat = round6(
          clamp(target.lat + spec.dLat, CAMPUS_CENTER_LAT - CAMPUS_SPAN_DEG, CAMPUS_CENTER_LAT + CAMPUS_SPAN_DEG)
        );
        const lng = round6(
          clamp(target.lng + spec.dLng, CAMPUS_CENTER_LNG - CAMPUS_SPAN_DEG, CAMPUS_CENTER_LNG + CAMPUS_SPAN_DEG)
        );
        const { x, y } = projectToLogicalGrid(lat, lng);
        const ts = baseTimestamp + spec.index * 50;

        const res = await timedRequest(
          config,
          "POST",
          `/api/v1/participants/${encodeURIComponent(target.id)}/trajectory`,
          {
            body: {
              lat,
              lng,
              latitude: lat,
              longitude: lng,
              x,
              y,
              accuracy: spec.accuracy,
              speed: spec.speed,
              source: "GPS",
              updateLocation: true,
              timestamp: ts,
            },
          }
        );
        recordOutcome(trajRec, res);
        if (res.ok) {
          trajectoryPingsSucceeded += 1;
        }
      });
    }
    trajRec.endedAt = performance.now();
    stages.push(finalizeStage(trajRec, { trajectoryPingsSucceeded }));

    // 9. Snapshot Read Under Live 500w + 200t State
    const snapshotOutcome = {
      participants: 0,
      tasks: 0,
      assignments: 0,
      leaderboard: 0,
      recentEvents: 0,
      payloadBytes: 0,
    };
    const snapRec = createStageRecorder("snapshot_read");
    const snapRes = await timedRequest(config, "GET", "/api/v1/system/snapshot", {
      timeoutMs: config.dispatchTimeoutMs,
    });
    recordOutcome(snapRec, snapRes);
    snapRec.endedAt = performance.now();
    if (snapRes.ok && snapRes.json) {
      snapshotOutcome.participants = Array.isArray(snapRes.json.participants) ? snapRes.json.participants.length : 0;
      snapshotOutcome.tasks = Array.isArray(snapRes.json.tasks) ? snapRes.json.tasks.length : 0;
      snapshotOutcome.assignments = Array.isArray(snapRes.json.assignments) ? snapRes.json.assignments.length : 0;
      snapshotOutcome.leaderboard = Array.isArray(snapRes.json.leaderboard) ? snapRes.json.leaderboard.length : 0;
      snapshotOutcome.recentEvents = Array.isArray(snapRes.json.recentEvents) ? snapRes.json.recentEvents.length : 0;
      snapshotOutcome.payloadBytes = snapRes.bytes;
    }
    stages.push(finalizeStage(snapRec, snapshotOutcome));

    // Brief drain so in-flight SSE frames finish arriving before shutdown
    await new Promise((resolve) => setTimeout(resolve, 250));

    // 10. Scrape Prometheus After Load
    const promAfter = await scrapePrometheus(config);

    // Cleanly abort all SSE clients
    await ssePool.stop();
    sseStopped = true;
    const sseSummary = ssePool.summarize();

    // Aggregate Overall Counters
    let totalRequests = 0;
    let totalSuccess = 0;
    let totalHttp4xx = 0;
    let totalHttp429 = 0;
    let totalHttp5xx = 0;
    let totalNetworkErrors = 0;

    for (const s of stages) {
      totalRequests += s.totalRequests;
      totalSuccess += s.successCount;
      totalHttp4xx += s.http4xx;
      totalHttp429 += s.http429;
      totalHttp5xx += s.http5xx;
      totalNetworkErrors += s.networkErrors;
    }
    totalHttp4xx += sseSummary.http4xx;
    totalHttp5xx += sseSummary.http5xx;
    totalNetworkErrors += sseSummary.streamErrors;

    const totalDurationMs = round2(performance.now() - suiteStartedAt);

    // Evaluate Pass Gate
    const checks = [
      {
        name: "http5xx === 0",
        expected: "0",
        actual: totalHttp5xx,
        passed: totalHttp5xx === 0,
      },
      {
        name: "networkErrors === 0",
        expected: "0",
        actual: totalNetworkErrors,
        passed: totalNetworkErrors === 0,
      },
      {
        name: "connectedSseClients === SSE_CLIENTS",
        expected: String(config.sseClients),
        actual: sseSummary.connectedClients,
        passed: sseSummary.connectedClients === config.sseClients,
      },
      {
        name: "totalEventsReceived > 0",
        expected: "> 0",
        actual: sseSummary.totalEventsReceived,
        passed: sseSummary.totalEventsReceived > 0,
      },
      {
        name: "registeredWorkers >= WORKERS",
        expected: `>= ${config.workers}`,
        actual: registeredWorkers.length,
        passed: registeredWorkers.length >= config.workers,
      },
      {
        name: "createdTasks >= TASKS",
        expected: `>= ${config.tasks}`,
        actual: createdTaskIds.length,
        passed: createdTaskIds.length >= config.tasks,
      },
    ];
    const gatePassed = checks.every((c) => c.passed);

    const promAvailable = promBefore.available && promAfter.available;
    const prometheusSummary = {
      available: promAvailable,
      beforeStatus: promBefore.status,
      afterStatus: promAfter.status,
      note: promAvailable ? null : promBefore.note || promAfter.note,
      before: promBefore.metrics,
      after: promAfter.metrics,
      deltas: promAvailable ? computePrometheusDeltas(promBefore.metrics, promAfter.metrics) : {},
    };

    const report = {
      timestampUtc: new Date().toISOString(),
      config: {
        baseUrl: config.baseUrl,
        seed: config.seed,
        workers: config.workers,
        tasks: config.tasks,
        trajPings: config.trajPings,
        sseClients: config.sseClients,
        concurrency: config.concurrency,
        algorithm: config.algorithm,
      },
      server: serverInfo,
      overall: {
        totalDurationMs,
        totalRequests,
        successCount: totalSuccess,
        http4xx: totalHttp4xx,
        http429: totalHttp429,
        http5xx: totalHttp5xx,
        networkErrors: totalNetworkErrors,
      },
      stages,
      outcomes: {
        registeredWorkers: registeredWorkers.length,
        nodeTypeCounts,
        kindCounts,
        createdTasks: createdTaskIds.length,
        dispatch: dispatchOutcome,
        trajectoryPingsSucceeded,
        snapshot: snapshotOutcome,
      },
      sse: sseSummary,
      prometheus: prometheusSummary,
      gate: {
        passed: gatePassed,
        checks,
      },
    };

    printConsoleSummary(report);

    if (config.outJson) {
      const savedJson = writeOutputFile(config.outJson, `${JSON.stringify(report, null, 2)}\n`);
      console.log(`Wrote JSON metrics: ${savedJson}`);
    }
    if (config.outMd) {
      const savedMd = writeOutputFile(config.outMd, renderMarkdownReport(report));
      console.log(`Wrote Markdown report: ${savedMd}`);
    }

    if (!gatePassed) {
      process.exitCode = 1;
    }
  } finally {
    if (!sseStopped) {
      await ssePool.stop();
    }
  }
}

main().catch((err) => {
  console.error(`[FATAL] Load test aborted: ${err instanceof Error ? err.stack || err.message : String(err)}`);
  process.exitCode = 1;
});
