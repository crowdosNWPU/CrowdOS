#!/usr/bin/env node
/**
 * CrowdOS Real Browser Full-Flow E2E Regression Suite
 *
 * Zero external npm dependencies — pure Node.js 20 ESM talking directly to
 * Headless Chrome DevTools Protocol (CDP) via WebSocket and HTTP fetch.
 *
 * Usage:
 *   node --experimental-websocket scripts/e2e/browser_e2e_suite.mjs
 *
 * Environment variables:
 *   CROWDOS_URL  Live crowdos-server base URL (default: http://127.0.0.1:18130)
 *   CDP_HTTP     Chrome remote debugging HTTP endpoint (default: http://127.0.0.1:9226)
 *   OUT_DIR      Optional output directory for e2e_report.json and e2e_report.md
 */

import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';

const RAW_BASE_URL = (process.env.CROWDOS_URL || 'http://127.0.0.1:18130').replace(/\/+$/, '');
const RAW_CDP_HTTP = (process.env.CDP_HTTP || 'http://127.0.0.1:9226').replace(/\/+$/, '');
const OUT_DIR = process.env.OUT_DIR ? path.resolve(process.env.OUT_DIR) : '';

const PARSED_BASE_URL = new URL(RAW_BASE_URL);
const PARSED_CDP_HTTP = new URL(RAW_CDP_HTTP);
const BASE_URL = PARSED_BASE_URL.origin;
const LOCAL_ORIGIN = PARSED_BASE_URL.origin;
const LOCAL_HOSTNAME = PARSED_BASE_URL.hostname.toLowerCase();
const CDP_HTTP = PARSED_CDP_HTTP.origin;

const EXTERNAL_TILE_CDN_HOSTS = [
  'tile.openstreetmap.org',
  'basemaps.cartocdn.com',
  'cartocdn.com',
  'autonavi.com',
];

const CROWDBOT_DISPATCH_PROMPT =
  '帮我发一个长安校区图书馆门口拍积水照片的任务，奖励50元，半径300米，顺便告诉我现在有几个可用工人并直接下发';

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function isLocalOrOriginUrl(rawUrl) {
  if (!rawUrl || typeof rawUrl !== 'string') return false;
  try {
    const u = new URL(rawUrl);
    const host = u.hostname.toLowerCase();
    if (u.origin === LOCAL_ORIGIN) return true;
    if (host === 'localhost' || host === '127.0.0.1' || host === '::1' || host === '[::1]') return true;
    if (LOCAL_HOSTNAME && host === LOCAL_HOSTNAME) return true;
    return false;
  } catch {
    return /127\.0\.0\.1|localhost/i.test(rawUrl);
  }
}

function isBenignExternalTileError(url, text) {
  if (isLocalOrOriginUrl(url)) return false;
  if (typeof text === 'string' && (/127\.0\.0\.1|localhost/i.test(text) || text.includes(LOCAL_ORIGIN))) {
    return false;
  }
  let matchedCdn = false;
  if (url && typeof url === 'string') {
    try {
      const host = new URL(url).hostname.toLowerCase();
      matchedCdn = EXTERNAL_TILE_CDN_HOSTS.some((cdn) => host === cdn || host.endsWith(`.${cdn}`));
    } catch {
      matchedCdn = false;
    }
  }
  if (!matchedCdn && typeof text === 'string') {
    const lower = text.toLowerCase();
    matchedCdn = EXTERNAL_TILE_CDN_HOSTS.some((cdn) => lower.includes(cdn));
  }
  return matchedCdn;
}

/**
 * Generates a valid RGB PNG image deterministically from a variant seed
 * so distinct submissions produce distinct SHA-256 hashes (avoiding duplicate-image anti-cheat).
 */
function makeSyntheticPng(width = 240, height = 180, variant = 1) {
  const safeW = Math.max(16, Math.min(640, Math.floor(width)));
  const safeH = Math.max(16, Math.min(640, Math.floor(height)));
  const raw = Buffer.alloc((safeW * 3 + 1) * safeH);
  const hueShift = (variant * 47) % 180;

  for (let y = 0; y < safeH; y += 1) {
    const rowStart = y * (safeW * 3 + 1);
    raw[rowStart] = 0;
    for (let x = 0; x < safeW; x += 1) {
      const idx = rowStart + 1 + x * 3;
      if (y < Math.floor(safeH * 0.4)) {
        raw[idx] = (90 + hueShift + Math.floor((y / safeH) * 80)) % 256;
        raw[idx + 1] = (155 + Math.floor((x / safeW) * 50)) % 256;
        raw[idx + 2] = 230;
      } else if (y < Math.floor(safeH * 0.75)) {
        const inWin = x % 28 > 6 && x % 28 < 20 && y % 22 > 5 && y % 22 < 16;
        raw[idx] = inWin ? (50 + variant * 19) % 256 : 210;
        raw[idx + 1] = inWin ? (115 + variant * 23) % 256 : 204;
        raw[idx + 2] = inWin ? 185 : (190 + variant * 13) % 256;
      } else {
        const walkway = x > Math.floor(safeW * 0.35) && x < Math.floor(safeW * 0.65);
        raw[idx] = walkway ? 182 : (64 + variant * 17) % 256;
        raw[idx + 1] = walkway ? 178 : (142 + variant * 11) % 256;
        raw[idx + 2] = walkway ? (170 + variant * 9) % 256 : 84;
      }
    }
  }

  function crc32(buf) {
    let c = 0xffffffff;
    for (let i = 0; i < buf.length; i += 1) {
      c ^= buf[i];
      for (let k = 0; k < 8; k += 1) {
        c = (c >>> 1) ^ (0xedb88320 & -(c & 1));
      }
    }
    return (c ^ 0xffffffff) >>> 0;
  }

  function chunk(type, data) {
    const len = Buffer.alloc(4);
    len.writeUInt32BE(data.length, 0);
    const typeBuf = Buffer.from(type, 'ascii');
    const crc = Buffer.alloc(4);
    crc.writeUInt32BE(crc32(Buffer.concat([typeBuf, data])), 0);
    return Buffer.concat([len, typeBuf, data, crc]);
  }

  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(safeW, 0);
  ihdr.writeUInt32BE(safeH, 4);
  ihdr[8] = 8;
  ihdr[9] = 2;
  ihdr[10] = 0;
  ihdr[11] = 0;
  ihdr[12] = 0;

  const sig = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
  return Buffer.concat([
    sig,
    chunk('IHDR', ihdr),
    chunk('IDAT', zlib.deflateSync(raw)),
    chunk('IEND', Buffer.alloc(0)),
  ]);
}

async function apiJson(method, endpoint, body, token) {
  const headers = {
    Accept: 'application/json',
    ...(body !== undefined ? { 'Content-Type': 'application/json; charset=UTF-8' } : {}),
    ...(token ? { Authorization: `Bearer ${token}` } : {}),
  };
  const res = await fetch(`${BASE_URL}${endpoint}`, {
    method,
    headers,
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  if (!res.ok) {
    throw new Error(`API ${method} ${endpoint} failed with HTTP ${res.status}: ${text.slice(0, 400)}`);
  }
  return text ? JSON.parse(text) : null;
}

async function apiRaw(method, endpoint, options = {}) {
  const headers = {
    ...(options.headers || {}),
    ...(options.token ? { Authorization: `Bearer ${options.token}` } : {}),
    ...(options.body !== undefined ? { 'Content-Type': 'application/json; charset=UTF-8' } : {}),
  };
  const res = await fetch(`${BASE_URL}${endpoint}`, {
    method,
    headers,
    body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
  });
  const buf = Buffer.from(await res.arrayBuffer());
  const text = buf.toString('utf8');
  let json = null;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    json = null;
  }
  return { status: res.status, headers: res.headers, buffer: buf, text, json };
}

class CDPClient {
  constructor(wsUrl) {
    this.wsUrl = wsUrl;
    this.ws = null;
    this.nextId = 0;
    this.pending = new Map();
    this.currentPage = 'init';
    this.pageErrors = [];
    this.consoleErrors = [];
    this.localHttpErrors = [];
    this.brokenImages = [];
    this.ignoredExternalTileErrors = 0;
    this.ignoredExternalTileImages = 0;
    this.seenConsoleKeys = new Set();
    this.seenBrokenImageKeys = new Set();
  }

  async connect() {
    if (typeof WebSocket !== 'function') {
      throw new Error('Global WebSocket unavailable. Run with Node.js 20+: node --experimental-websocket');
    }
    this.ws = new WebSocket(this.wsUrl);
    await new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error('Timed out connecting to CDP WebSocket')), 15000);
      this.ws.addEventListener(
        'open',
        () => {
          clearTimeout(timer);
          resolve();
        },
        { once: true }
      );
      this.ws.addEventListener(
        'error',
        (err) => {
          clearTimeout(timer);
          reject(new Error(`CDP WebSocket error: ${err?.message || 'connection failed'}`));
        },
        { once: true }
      );
    });

    this.ws.addEventListener('message', (ev) => {
      const raw = typeof ev.data === 'string' ? ev.data : Buffer.from(ev.data).toString('utf8');
      const msg = JSON.parse(raw);
      if (msg.id && this.pending.has(msg.id)) {
        const { resolve, reject, timer } = this.pending.get(msg.id);
        clearTimeout(timer);
        this.pending.delete(msg.id);
        if (msg.error) {
          reject(new Error(`CDP ${msg.error.code}: ${msg.error.message}`));
        } else {
          resolve(msg.result);
        }
        return;
      }
      if (msg.method) {
        this.handleEvent(msg.method, msg.params || {});
      }
    });
  }

  handleEvent(method, params) {
    if (method === 'Runtime.exceptionThrown') {
      const details = params.exceptionDetails || {};
      const desc =
        details.exception?.description ||
        details.exception?.value ||
        details.text ||
        'Uncaught runtime exception';
      this.pageErrors.push({
        page: this.currentPage,
        text: String(desc).slice(0, 500),
        url: details.url || '',
        line: details.lineNumber ?? null,
      });
      return;
    }

    if (method === 'Console.messageAdded') {
      const m = params.message || {};
      if (m.level === 'error') {
        const url = m.url || '';
        const text = String(m.text || '');
        if (isBenignExternalTileError(url, text)) {
          this.ignoredExternalTileErrors += 1;
          return;
        }
        const key = `${this.currentPage}|${url}|${text.slice(0, 160)}`;
        if (!this.seenConsoleKeys.has(key)) {
          this.seenConsoleKeys.add(key);
          this.consoleErrors.push({
            page: this.currentPage,
            source: m.source || 'console',
            url,
            text: text.slice(0, 500),
          });
        }
      }
      return;
    }

    if (method === 'Runtime.consoleAPICalled') {
      if (params.type === 'error') {
        const parts = (params.args || []).map((a) => {
          if (a.value !== undefined) return String(a.value);
          if (a.description) return String(a.description);
          return a.type || '';
        });
        const text = parts.join(' ').trim() || 'console.error';
        const frameUrl = params.stackTrace?.callFrames?.[0]?.url || '';
        if (isBenignExternalTileError(frameUrl, text)) {
          this.ignoredExternalTileErrors += 1;
          return;
        }
        const key = `${this.currentPage}|${frameUrl}|${text.slice(0, 160)}`;
        if (!this.seenConsoleKeys.has(key)) {
          this.seenConsoleKeys.add(key);
          this.consoleErrors.push({
            page: this.currentPage,
            source: 'consoleAPI',
            url: frameUrl,
            text: text.slice(0, 500),
          });
        }
      }
      return;
    }

    if (method === 'Network.responseReceived') {
      const resp = params.response || {};
      const url = resp.url || '';
      const status = Number(resp.status || 0);
      if (status >= 400 && isLocalOrOriginUrl(url)) {
        this.localHttpErrors.push({
          page: this.currentPage,
          status,
          statusText: resp.statusText || '',
          url,
          type: params.type || '',
        });
      }
    }
  }

  send(method, params = {}, timeoutMs = 30000) {
    const id = ++this.nextId;
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        this.pending.delete(id);
        reject(new Error(`CDP command timed out (${timeoutMs}ms): ${method}`));
      }, timeoutMs);
      this.pending.set(id, { resolve, reject, timer });
      this.ws.send(JSON.stringify({ id, method, params }));
    });
  }

  async enableDomains() {
    await this.send('Page.enable');
    await this.send('Runtime.enable');
    await this.send('Console.enable');
    await this.send('Network.enable');
  }

  async setViewport(width, height, mobile = false) {
    await this.send('Emulation.setDeviceMetricsOverride', {
      width,
      height,
      deviceScaleFactor: 1,
      mobile,
    });
  }

  async callFn(fnSource, args = []) {
    const globalRef = await this.send('Runtime.evaluate', {
      expression: 'globalThis',
      returnByValue: false,
    });
    const objectId = globalRef?.result?.objectId;
    if (!objectId) {
      throw new Error('Failed to acquire browser globalThis object handle');
    }
    const res = await this.send('Runtime.callFunctionOn', {
      objectId,
      functionDeclaration: `async function(...__args) { const __fn = (${fnSource}); return await __fn(...__args); }`,
      arguments: args.map((v) => (v === undefined ? {} : { value: v })),
      awaitPromise: true,
      returnByValue: true,
    });
    if (res.exceptionDetails) {
      const desc =
        res.exceptionDetails.exception?.description ||
        res.exceptionDetails.text ||
        'Evaluation error';
      throw new Error(`Browser evaluation exception: ${desc}`);
    }
    return res.result ? res.result.value : undefined;
  }

  async goto(url, label, waitMs = 2000) {
    this.currentPage = label || url;
    await this.send('Page.navigate', { url });
    await sleep(waitMs);
    await this.waitFor(
      async () => {
        const ready = await this.callFn(`() => document.readyState === 'complete' && Boolean(document.querySelector('#app')) && (document.body.innerText || '').trim().length > 20`);
        return Boolean(ready);
      },
      { label: `page ready (${this.currentPage})`, timeoutMs: 20000, intervalMs: 300 }
    );
    await sleep(400);
  }

  async waitFor(predicateFn, { label = 'condition', timeoutMs = 15000, intervalMs = 250 } = {}) {
    const maxAttempts = Math.max(1, Math.ceil(timeoutMs / intervalMs) + 2);
    const deadline = Date.now() + timeoutMs;
    for (let attempt = 0; attempt < maxAttempts; attempt += 1) {
      const val = await predicateFn();
      if (val) return val;
      if (Date.now() >= deadline) break;
      await sleep(intervalMs);
    }
    throw new Error(`Timed out after ${timeoutMs}ms waiting for ${label}`);
  }

  async clickByText(text, selector = 'button, .n-tabs-tab, [role="tab"], a') {
    const clicked = await this.callFn(
      `(targetText, sel) => {
        const els = Array.from(document.querySelectorAll(sel));
        for (const el of els) {
          const rect = el.getBoundingClientRect();
          if (rect.width <= 0 || rect.height <= 0) continue;
          const style = window.getComputedStyle(el);
          if (style.visibility === 'hidden' || style.display === 'none') continue;
          const txt = (el.innerText || el.textContent || '').replace(/\\s+/g, ' ').trim();
          if (txt.includes(targetText)) {
            el.scrollIntoView({ block: 'center', behavior: 'instant' });
            el.click();
            return txt;
          }
        }
        return null;
      }`,
      [text, selector]
    );
    await sleep(450);
    return clicked;
  }

  async setInputValue(selector, value) {
    const ok = await this.callFn(
      `(sel, val) => {
        const el = document.querySelector(sel);
        if (!el) return false;
        el.focus();
        const proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
        const setter = Object.getOwnPropertyDescriptor(proto, 'value')?.set;
        if (setter) setter.call(el, val);
        else el.value = val;
        el.dispatchEvent(new Event('input', { bubbles: true }));
        el.dispatchEvent(new Event('change', { bubbles: true }));
        return true;
      }`,
      [selector, value]
    );
    await sleep(200);
    return ok;
  }

  async pressEscape() {
    await this.send('Input.dispatchKeyEvent', {
      type: 'keyDown',
      key: 'Escape',
      code: 'Escape',
      windowsVirtualKeyCode: 27,
    });
    await this.send('Input.dispatchKeyEvent', {
      type: 'keyUp',
      key: 'Escape',
      code: 'Escape',
      windowsVirtualKeyCode: 27,
    });
    await sleep(400);
  }

  async auditBrokenImages(stageLabel) {
    await sleep(300);
    const imgs = await this.callFn(`() => {
      return Array.from(document.querySelectorAll('img')).map((img) => ({
        src: img.currentSrc || img.src || '',
        alt: img.alt || '',
        complete: Boolean(img.complete),
        naturalWidth: Number(img.naturalWidth || 0),
        isLeafletTile: img.classList.contains('leaflet-tile')
      }));
    }`);
    let brokenCount = 0;
    for (const img of imgs || []) {
      if (img.complete && img.naturalWidth === 0) {
        if (img.isLeafletTile && isBenignExternalTileError(img.src, '')) {
          this.ignoredExternalTileImages += 1;
          continue;
        }
        const key = `${stageLabel}|${img.src}|${img.alt}`;
        if (!this.seenBrokenImageKeys.has(key)) {
          this.seenBrokenImageKeys.add(key);
          this.brokenImages.push({
            page: stageLabel,
            src: img.src.slice(0, 260),
            alt: img.alt,
          });
        }
        brokenCount += 1;
      }
    }
    return { total: (imgs || []).length, broken: brokenCount };
  }

  close() {
    if (this.ws) {
      try {
        this.ws.close();
      } catch {
        // Ignore close errors
      }
    }
  }
}

function assert(condition, detail) {
  if (!condition) {
    throw new Error(detail);
  }
}

class SuiteRunner {
  constructor() {
    this.results = [];
    this.startedAt = Date.now();
  }

  async runCheck(flow, id, name, fn) {
    const t0 = Date.now();
    try {
      const detail = await fn();
      const durationMs = Date.now() - t0;
      const entry = { flow, id, name, status: 'PASS', durationMs, detail: detail || 'ok' };
      this.results.push(entry);
      console.log(`  [PASS] ${id} ${name} (${durationMs}ms) — ${entry.detail}`);
      return entry;
    } catch (err) {
      const durationMs = Date.now() - t0;
      const msg = err instanceof Error ? err.message : String(err);
      const entry = { flow, id, name, status: 'FAIL', durationMs, detail: msg };
      this.results.push(entry);
      console.error(`  [FAIL] ${id} ${name} (${durationMs}ms) — ${msg}`);
      return entry;
    }
  }
}

// ============================================================================
// FLOW 1: Field Ops (/) — Desktop 1280x800
// ============================================================================
async function runFlow1FieldOps(cdp, runner) {
  console.log('\n=== Flow 1: Field Ops (/) [1280x800] ===');
  await apiJson('POST', '/api/v1/hybrid/reset');

  const opsWorker = await apiJson('POST', '/api/v1/participants', {
    name: '林小航E2E',
    kind: 'HUMAN',
    nodeType: 'HUMAN',
    x: 48.0,
    y: 52.0,
    latitude: 34.0325,
    longitude: 108.7648,
    skills: ['photo', 'camera', 'gps', 'noise'],
    reliability: 0.9,
  });

  await cdp.setViewport(1280, 800, false);
  await cdp.goto(`${BASE_URL}/`, 'Flow1:/', 2000);

  let geoTask = null;
  let polyGroupId = '';
  let lineGroupId = '';
  let approvedSubmissionId = '';

  await runner.runCheck('Flow 1', '1.1', 'Field Ops sidebar shell, 4 KPI cards, Leaflet map & 4 ops sections', async () => {
    const layout = await cdp.callFn(`() => {
      const shell = document.querySelector('aside, header, .n-layout-header');
      const asideText = document.querySelector('aside')?.innerText || '';
      const header = document.querySelector('header, .n-layout-header');
      const headerText = header ? (header.innerText || '') : '';
      const bodyText = document.body.innerText || '';
      const leafletEl = document.querySelector('.leaflet-container');
      const mapRect = leafletEl ? leafletEl.getBoundingClientRect() : null;
      const tabEls = Array.from(document.querySelectorAll('aside button[role="tab"], .n-tabs-tab'));
      const tabTexts = tabEls.map((t) => ((t.innerText || '') + ' ' + (t.getAttribute('aria-label') || '')).replace(/\\s+/g, ' ').trim());
      return {
        hasBrand: Boolean(shell && (asideText.includes('CrowdOS') || headerText.includes('CrowdOS'))),
        hasKpi1: bodyText.includes('活跃采集任务') || bodyText.includes('发布实景任务'),
        hasKpi2: bodyText.includes('在线真人采集员') || bodyText.includes('自动派单'),
        hasKpi3: bodyText.includes('待审核') || bodyText.includes('逐份审核'),
        hasKpi4: bodyText.includes('已发奖励') || bodyText.includes('交付物'),
        mapWidth: mapRect ? Math.round(mapRect.width) : 0,
        mapHeight: mapRect ? Math.round(mapRect.height) : 0,
        tabTexts
      };
    }`);
    assert(layout.hasBrand, 'Desktop shell with CrowdOS brand missing');
    assert(layout.hasKpi1 && layout.hasKpi2 && layout.hasKpi3 && layout.hasKpi4, '4-card KPI strip incomplete');
    assert(layout.mapWidth > 200 && layout.mapHeight > 200, `Leaflet map container too small: ${layout.mapWidth}x${layout.mapHeight}`);
    const requiredTabs = ['任务发布与派单', '人工审核与结单', '真人档案与榜单', '场次历史归档'];
    for (const tab of requiredTabs) {
      assert(layout.tabTexts.some((t) => t.includes(tab)), `Missing ops nav tab: ${tab} in ${JSON.stringify(layout.tabTexts)}`);
    }
    const imgAudit = await cdp.auditBrokenImages('Flow1:/initial');
    assert(imgAudit.broken === 0, `Found ${imgAudit.broken} broken image(s) on /`);
    return `map=${layout.mapWidth}x${layout.mapHeight}, navTabs=${requiredTabs.length}, imgs=${imgAudit.total}`;
  });

  await runner.runCheck('Flow 1', '1.2', 'Create real GEO task via slide-over drawer & verify persistence', async () => {
    const title = '长安校区图书馆南门实景核查E2E';
    // Open the v1.8.2 non-blocking slide-over create task drawer if title input is not yet visible
    const alreadyOpen = await cdp.callFn(`() => {
      const inputs = Array.from(document.querySelectorAll('input.n-input__input-el'));
      return Boolean(inputs.find((i) => (i.placeholder || '').includes('任务标题') && i.getBoundingClientRect().width > 0));
    }`);
    if (!alreadyOpen) {
      let openedDrawer = await cdp.clickByText('发布任务', 'button');
      if (!openedDrawer) openedDrawer = await cdp.clickByText('发单', 'button');
      assert(Boolean(openedDrawer), 'Could not click 发布任务 button to open create task drawer');
      await cdp.waitFor(
        async () => await cdp.callFn(`() => {
          const inputs = Array.from(document.querySelectorAll('input.n-input__input-el'));
          return Boolean(inputs.find((i) => (i.placeholder || '').includes('任务标题') && i.getBoundingClientRect().width > 0));
        }`),
        { label: 'create task slide-over drawer open', timeoutMs: 6000 }
      );
    }
    const filled = await cdp.callFn(
      `(taskTitle) => {
        const inputs = Array.from(document.querySelectorAll('input.n-input__input-el'));
        const titleInput = inputs.find((i) => (i.placeholder || '').includes('任务标题') && i.getBoundingClientRect().width > 0);
        if (!titleInput) return false;
        titleInput.focus();
        const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')?.set;
        if (setter) setter.call(titleInput, taskTitle);
        else titleInput.value = taskTitle;
        titleInput.dispatchEvent(new Event('input', { bubbles: true }));
        titleInput.dispatchEvent(new Event('change', { bubbles: true }));
        return true;
      }`,
      [title]
    );
    assert(filled, 'Could not locate task title input in Field Ops create drawer');
    const clicked = await cdp.clickByText('发布实景任务', 'button');
    assert(Boolean(clicked), 'Could not click publish task button');

    geoTask = await cdp.waitFor(
      async () => {
        const tasks = await apiJson('GET', '/api/v1/tasks');
        return (tasks || []).find((t) => t.title === title) || null;
      },
      { label: 'GEO task created on server', timeoutMs: 10000 }
    );
    assert(geoTask.coordinateMode === 'GEO', `Expected GEO coordinateMode, got ${geoTask.coordinateMode}`);
    assert(Number.isFinite(geoTask.latitude) && Number.isFinite(geoTask.longitude), 'Missing WGS84 lat/lng');
    return `taskId=${geoTask.id} @ (${geoTask.latitude.toFixed(4)}, ${geoTask.longitude.toFixed(4)})`;
  });

  await runner.runCheck('Flow 1', '1.3', 'TRAF polygon & polyline decomposition + ComplexTaskDecomposeModal UI', async () => {
    const polyRes = await apiJson('POST', '/api/v1/tasks/decompose/polygon', {
      title: '长安校区矩形网格巡检E2E',
      description: 'TRAF 多边形区域自动拆单回归测试',
      vertices: [
        { lat: 34.0305, lng: 108.7620 },
        { lat: 34.0305, lng: 108.7675 },
        { lat: 34.0340, lng: 108.7675 },
        { lat: 34.0340, lng: 108.7620 },
      ],
      gridCols: 2,
      gridRows: 2,
      geofenceMeters: 120,
      rewardPerTask: 20,
      minSubmissions: 1,
      verificationMode: 'MANUAL_REVIEW',
      requiredSkills: ['photo'],
      openForClaim: true,
    });
    assert(polyRes?.group?.groupId && Array.isArray(polyRes.createdTasks) && polyRes.createdTasks.length >= 2,
      'Polygon decomposition did not create >=2 subtasks');
    polyGroupId = polyRes.group.groupId;

    const lineRes = await apiJson('POST', '/api/v1/tasks/decompose/polyline', {
      title: '长安校区主干道巡检E2E',
      description: 'TRAF 巡检路线沿线自动拆单回归测试',
      waypoints: [
        { lat: 34.0310, lng: 108.7630 },
        { lat: 34.0325, lng: 108.7650 },
        { lat: 34.0338, lng: 108.7670 },
      ],
      segmentLengthMeters: 160,
      maxSegments: 3,
      geofenceMeters: 100,
      rewardPerTask: 15,
      minSubmissions: 1,
      verificationMode: 'MANUAL_REVIEW',
      requiredSkills: ['photo'],
      openForClaim: true,
    });
    assert(lineRes?.group?.groupId && Array.isArray(lineRes.createdTasks) && lineRes.createdTasks.length >= 2,
      'Polyline decomposition did not create >=2 subtasks');
    lineGroupId = lineRes.group.groupId;

    let opened = await cdp.clickByText('区域/路线拆单', 'button');
    if (!opened) {
      const openedMenu = await cdp.clickByText('高级工具', 'button');
      assert(Boolean(openedMenu), 'Failed to click 高级工具 dropdown button');
      await sleep(300);
      opened = await cdp.clickByText('区域/路线拆单', '.n-dropdown-option-body, button');
    }
    assert(Boolean(opened), 'Failed to open ComplexTaskDecomposeModal via 高级工具 -> 区域/路线拆单');

    await cdp.waitFor(
      async () => {
        return await cdp.callFn(`() => {
          const m = document.querySelector('.n-modal');
          return Boolean(m && (m.innerText || '').includes('TRAF'));
        }`);
      },
      { label: 'ComplexTaskDecomposeModal open', timeoutMs: 8000 }
    );

    const switched = await cdp.clickByText('任务组覆盖率', '.n-modal .n-tabs-tab');
    assert(Boolean(switched), 'Failed to switch to schedules/task groups tab inside ComplexTaskDecomposeModal');

    const groupCheck = await cdp.waitFor(
      async () => {
        return await cdp.callFn(
          `(gid1, gid2) => {
            const modal = document.querySelector('.n-modal');
            if (!modal) return null;
            const txt = modal.innerText || '';
            const has1 = txt.includes(gid1) || txt.includes('长安校区矩形网格巡检E2E');
            const has2 = txt.includes(gid2) || txt.includes('长安校区主干道巡检E2E');
            return has1 && has2 ? { has1, has2 } : null;
          }`,
          [polyGroupId, lineGroupId]
        );
      },
      { label: 'both TRAF task groups rendered in modal', timeoutMs: 8000 }
    );
    assert(groupCheck.has1 && groupCheck.has2, 'Task groups did not render in ComplexTaskDecomposeModal');
    await cdp.pressEscape();
    return `polygon=${polyRes.createdTasks.length} (${polyGroupId}), polyline=${lineRes.createdTasks.length} (${lineGroupId})`;
  });

  await runner.runCheck('Flow 1', '1.4', 'IRM TSP auto-bundling (POST /api/v1/bundles/auto)', async () => {
    const bundles = await apiJson('POST', '/api/v1/bundles/auto', {
      maxBundleSize: 4,
      maxDistanceMeters: 1500,
      namePrefix: 'E2E顺路包',
    });
    assert(Array.isArray(bundles) && bundles.length >= 1, 'Expected at least 1 IRM bundle from autoGenerateBundles');
    const first = bundles[0];
    assert(first.bundleId && Array.isArray(first.orderedStops) && first.orderedStops.length >= 2,
      'Bundle missing orderedStops >= 2');
    return `bundles=${bundles.length}, first=${first.bundleId} (${first.orderedStops.length} stops, ${first.estimatedRouteMeters}m)`;
  });

  await runner.runCheck('Flow 1', '1.5', 'Full HITL review loop (submit -> reject -> cred drop -> resubmit -> approve -> settle)', async () => {
    assert(geoTask && geoTask.id, 'GEO task from step 1.2 required');
    await apiJson('POST', `/api/v1/tasks/${encodeURIComponent(geoTask.id)}/assign-manual`, {
      participantIds: [opsWorker.id],
    });

    const workerBefore = await apiJson('GET', `/api/v1/participants/${encodeURIComponent(opsWorker.id)}`);
    const credBefore = Number(workerBefore.credibility);

    // Worker submits photo #1
    const media1 = await apiJson('POST', '/api/v1/media/upload', {
      participantId: opsWorker.id,
      taskId: geoTask.id,
      fileName: 'e2e_hitl_first.png',
      contentType: 'image/png',
      dataBase64: makeSyntheticPng(240, 180, 1).toString('base64'),
      width: 240,
      height: 180,
      caption: '首次上传模糊样图',
      clientGpsLat: geoTask.latitude,
      clientGpsLng: geoTask.longitude,
    });
    const sub1 = await apiJson('POST', `/api/v1/tasks/${encodeURIComponent(geoTask.id)}/submissions`, {
      participantId: opsWorker.id,
      numericValue: 55.5,
      payload: '初次拍摄光线不足',
      mediaId: media1.id,
      mediaIds: [media1.id],
      submittedLat: geoTask.latitude,
      submittedLng: geoTask.longitude,
      autoEvaluate: false,
    });
    assert(sub1?.submission?.submissionId, 'First submission did not return submissionId');

    // Open Review Studio via sidebar navigation (or fallback tab)
    let clickedTab = await cdp.clickByText('质检与标注台', 'aside button[role="tab"], button[role="tab"]');
    if (!clickedTab) clickedTab = await cdp.clickByText('人工审核与结单', '.n-tabs-tab, button[role="tab"]');
    assert(Boolean(clickedTab), 'Failed to switch to Review & Annotation Studio');
    await cdp.clickByText('刷新', 'button');

    await cdp.waitFor(
      async () => {
        return await cdp.callFn(`() => (document.body.innerText || '').includes('初次拍摄光线不足') && (document.body.innerText || '').includes('驳回重采')`);
      },
      { label: 'first submission visible in Review Studio', timeoutMs: 10000 }
    );
    const hasInlineCanvas = await cdp.callFn(`() => {
      const c = document.querySelector('canvas');
      if (!c) return false;
      const r = c.getBoundingClientRect();
      return r.width > 120 && r.height > 80;
    }`);
    assert(hasInlineCanvas, 'Scale AI 3-panel Review Studio missing inline 2D annotation canvas');
    const reviewImgs1 = await cdp.auditBrokenImages('Flow1:/review-first');
    assert(reviewImgs1.broken === 0, `Broken photo thumbnail in Review Studio: ${reviewImgs1.broken}`);

    // Reject with reason via UI modal
    const clickedReject = await cdp.clickByText('驳回重采', 'button');
    assert(Boolean(clickedReject), 'Failed to click Reject button in Review tab');
    await cdp.waitFor(
      async () => await cdp.callFn(`() => Boolean(document.querySelector('.n-modal textarea'))`),
      { label: 'reject reason modal open', timeoutMs: 6000 }
    );
    const rejectReason = '照片光线不足请重拍清晰现场';
    await cdp.setInputValue('.n-modal textarea', rejectReason);
    const confirmedReject = await cdp.clickByText('确认驳回重采', '.n-modal button');
    assert(Boolean(confirmedReject), 'Failed to click confirm reject button');

    // Verify task stays open and worker credibility drops
    const afterReject = await cdp.waitFor(
      async () => {
        const t = await apiJson('GET', `/api/v1/tasks/${encodeURIComponent(geoTask.id)}`);
        const s = (t.submissions || []).find((x) => x.submissionId === sub1.submission.submissionId);
        return s && s.reviewStatus === 'REJECTED' ? { task: t, sub: s } : null;
      },
      { label: 'submission rejected on server', timeoutMs: 8000 }
    );
    assert(afterReject.task.status !== 'COMPLETED' && afterReject.task.status !== 'CLOSED' && !afterReject.task.settled,
      `Task should stay open after reject, got status=${afterReject.task.status}, settled=${afterReject.task.settled}`);
    const workerAfterReject = await apiJson('GET', `/api/v1/participants/${encodeURIComponent(opsWorker.id)}`);
    const credAfterReject = Number(workerAfterReject.credibility);
    assert(credAfterReject < credBefore,
      `Expected credibility drop after reject: before=${credBefore}, after=${credAfterReject}`);

    // Worker resubmits with a DISTINCT synthetic PNG (variant 2 -> different SHA-256)
    const media2 = await apiJson('POST', '/api/v1/media/upload', {
      participantId: opsWorker.id,
      taskId: geoTask.id,
      fileName: 'e2e_hitl_resubmit.png',
      contentType: 'image/png',
      dataBase64: makeSyntheticPng(240, 180, 2).toString('base64'),
      width: 240,
      height: 180,
      caption: '重拍清晰现场图',
      clientGpsLat: geoTask.latitude,
      clientGpsLng: geoTask.longitude,
    });
    const sub2 = await apiJson('POST', `/api/v1/tasks/${encodeURIComponent(geoTask.id)}/submissions`, {
      participantId: opsWorker.id,
      numericValue: 61.2,
      payload: '已重拍清晰现场图供验收',
      mediaId: media2.id,
      mediaIds: [media2.id],
      submittedLat: geoTask.latitude,
      submittedLng: geoTask.longitude,
      autoEvaluate: false,
    });
    approvedSubmissionId = sub2?.submission?.submissionId || '';
    assert(Boolean(approvedSubmissionId), 'Resubmission missing submissionId');

    await cdp.clickByText('刷新', 'button');
    await cdp.waitFor(
      async () => await cdp.callFn(`() => (document.body.innerText || '').includes('已重拍清晰现场图供验收')`),
      { label: 'resubmission rendered in Review tab', timeoutMs: 10000 }
    );

    // Approve the resubmission via UI (ensure resubmission is selected in 3-panel queue if needed)
    await cdp.clickByText('已重拍清晰现场图供验收', 'div, button');
    await sleep(300);
    const approvedClick = await cdp.callFn(`() => {
      const candidates = Array.from(document.querySelectorAll('div, section')).filter((d) => {
        const txt = d.innerText || '';
        return txt.includes('已重拍清晰现场图供验收') && txt.includes('审核通过') && !txt.includes('初次拍摄光线不足');
      });
      candidates.sort((a, b) => (a.innerText || '').length - (b.innerText || '').length);
      const targetBlock = candidates[0] || document.body;
      const btn = Array.from(targetBlock.querySelectorAll('button')).find((b) => {
        const t = (b.innerText || '').trim();
        return (t.includes('审核通过') || t.includes('二审终审通过')) && !b.disabled;
      });
      if (!btn) return false;
      btn.scrollIntoView({ block: 'center', behavior: 'instant' });
      btn.click();
      return true;
    }`);
    assert(approvedClick, 'Could not click Approve button for resubmission');

    await cdp.waitFor(
      async () => {
        const t = await apiJson('GET', `/api/v1/tasks/${encodeURIComponent(geoTask.id)}`);
        const s = (t.submissions || []).find((x) => x.submissionId === approvedSubmissionId);
        return s && s.reviewStatus === 'APPROVED';
      },
      { label: 'resubmission approved on server', timeoutMs: 8000 }
    );

    // Settle via UI (click settle button + NPopconfirm positive confirm button)
    const clickedSettle = await cdp.clickByText('确认结单并发放奖励', 'button');
    assert(Boolean(clickedSettle), 'Could not click Settle button');
    await cdp.waitFor(
      async () => await cdp.callFn(`() => Boolean(document.querySelector('.n-popconfirm__action button'))`),
      { label: 'settle popconfirm visible', timeoutMs: 6000 }
    );
    const confirmedSettle = await cdp.callFn(`() => {
      const btns = Array.from(document.querySelectorAll('.n-popconfirm__action button'));
      const primary = btns.find((b) => b.className.includes('primary') || /确定|确认|Confirm|OK/i.test(b.innerText || '')) || btns[btns.length - 1];
      if (!primary) return false;
      primary.click();
      return true;
    }`);
    assert(confirmedSettle, 'Could not confirm settle popconfirm');

    const settledTask = await cdp.waitFor(
      async () => {
        const t = await apiJson('GET', `/api/v1/tasks/${encodeURIComponent(geoTask.id)}`);
        return t && t.settled ? t : null;
      },
      { label: 'task settled on server', timeoutMs: 10000 }
    );
    const reward = Number(settledTask.rewardAllocations?.[opsWorker.id] || 0);
    assert(reward > 0, `Expected reward > 0 for ${opsWorker.id}, got ${reward}`);
    return `cred ${credBefore}->${credAfterReject}, settled=true, reward=¥${reward.toFixed(2)}`;
  });

  await runner.runCheck('Flow 1', '1.6', 'Cross-task data reuse API & BundlesAndReuseModal UI', async () => {
    assert(geoTask && approvedSubmissionId, 'Approved submission from step 1.5 required');
    const nearbyTask = await apiJson('POST', '/api/v1/tasks', {
      title: '图书馆南门邻近复用测试任务E2E',
      description: '验证 IRM 跨任务数据复用',
      latitude: Number((geoTask.latitude + 0.0001).toFixed(6)),
      longitude: Number((geoTask.longitude + 0.0001).toFixed(6)),
      geofenceMeters: 200,
      coordinateMode: 'GEO',
      rewardPool: 25,
      minSubmissions: 1,
      verificationMode: 'MANUAL_REVIEW',
      requiredSkills: ['photo'],
      openForClaim: true,
    });

    const candidates = await apiJson(
      'GET',
      `/api/v1/tasks/${encodeURIComponent(nearbyTask.id)}/reusable-data?maxDistanceMeters=300&maxAgeMinutes=180`
    );
    assert(Array.isArray(candidates) && candidates.length >= 1,
      `Expected >=1 reusable data candidate near ${nearbyTask.id}, got ${candidates?.length ?? 0}`);
    const match = candidates.find((c) => c.sourceSubmissionId === approvedSubmissionId) || candidates[0];

    // Switch back to Map Dispatch section if needed, then open BundlesAndReuseModal via 高级工具
    await cdp.clickByText('地图调度台', 'aside button[role="tab"], button[role="tab"]');
    await sleep(350);
    let openedModal = await cdp.clickByText('顺路打包/复用', 'button');
    if (!openedModal) {
      const openedMenu = await cdp.clickByText('高级工具', 'button');
      assert(Boolean(openedMenu), 'Failed to click 高级工具 dropdown button for BundlesAndReuseModal');
      await sleep(300);
      openedModal = await cdp.clickByText('顺路打包/复用', '.n-dropdown-option-body, button');
    }
    assert(Boolean(openedModal), 'Failed to open BundlesAndReuseModal via 高级工具 -> 顺路打包/复用');
    await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const m = document.querySelector('.n-modal');
        return Boolean(m && (m.innerText || '').includes('顺路任务包'));
      }`),
      { label: 'BundlesAndReuseModal visible', timeoutMs: 8000 }
    );
    await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const m = document.querySelector('.n-modal');
        return Boolean(m && (m.innerText || '').includes('E2E顺路包'));
      }`),
      { label: 'Auto-generated bundle rendered in BundlesAndReuseModal', timeoutMs: 8000 }
    );

    const switchedReuse = await cdp.clickByText('跨任务数据复用', '.n-modal .n-tabs-tab');
    assert(Boolean(switchedReuse), 'Failed to switch to Data Reuse tab in BundlesAndReuseModal');
    await sleep(600);
    await cdp.auditBrokenImages('Flow1:/bundles-reuse-modal');
    await cdp.pressEscape();

    const reuseAck = await apiJson('POST', `/api/v1/tasks/${encodeURIComponent(nearbyTask.id)}/reuse-data`, {
      sourceTaskId: match.sourceTaskId,
      sourceSubmissionId: match.sourceSubmissionId,
      note: 'E2E 自动化跨任务复用校验',
    });
    assert(reuseAck && Number(reuseAck.taskSubmissionCount || 0) >= 1,
      'Cross-task data reuse did not apply submission to target task');
    return `candidates=${candidates.length}, reused ${match.sourceSubmissionId} -> ${nearbyTask.id}`;
  });

  await runner.runCheck('Flow 1', '1.7', 'Campaign exports: dataset.zip (PK magic) & payout.csv (UTF-8 header + worker)', async () => {
    const snap = await apiJson('GET', '/api/v1/system/snapshot');
    const campaignId = snap?.activeCampaign?.campaignId || 'current';

    const zipRes = await apiRaw('GET', `/api/v1/campaigns/${encodeURIComponent(campaignId)}/export/dataset.zip?onlyApproved=true`);
    assert(zipRes.status === 200, `dataset.zip HTTP ${zipRes.status}`);
    assert(zipRes.buffer.length > 100 && zipRes.buffer[0] === 0x50 && zipRes.buffer[1] === 0x4b,
      `dataset.zip missing PK magic (len=${zipRes.buffer.length})`);

    const csvRes = await apiRaw('GET', `/api/v1/campaigns/${encodeURIComponent(campaignId)}/export/payout.csv`);
    assert(csvRes.status === 200, `payout.csv HTTP ${csvRes.status}`);
    const csvText = csvRes.buffer.toString('utf8').replace(/^\uFEFF/, '');
    const firstLine = csvText.split(/\r?\n/)[0] || '';
    assert(firstLine.includes('campaign_id') && firstLine.includes('participant_name') && firstLine.includes('payout_amount'),
      `Unexpected payout.csv header: ${firstLine}`);
    assert(csvText.includes(opsWorker.name), `payout.csv missing settled worker name: ${opsWorker.name}`);
    return `campaign=${campaignId}, zip=${zipRes.buffer.length}B (PK), payoutCsv contains ${opsWorker.name}`;
  });
}

// ============================================================================
// FLOW 2: Mobile Worker PWA (/worker) — Mobile 390x844
// ============================================================================
async function runFlow2MobileWorker(cdp, runner) {
  console.log('\n=== Flow 2: Mobile Worker PWA (/worker) [390x844] ===');
  await apiJson('POST', '/api/v1/hybrid/reset');

  const hallTask = await apiJson('POST', '/api/v1/tasks', {
    title: '启真湖公开抢单实拍任务E2E',
    description: '公开任务大厅抢单与离线队列续传测试',
    latitude: 34.0326,
    longitude: 108.7650,
    geofenceMeters: 500,
    coordinateMode: 'GEO',
    formTemplateId: null,
    taskType: 'PHOTO',
    rewardPool: 35,
    minSubmissions: 1,
    verificationMode: 'MANUAL_REVIEW',
    requiredSkills: ['photo', 'gps'],
    openForClaim: true,
  });

  const directTask = await apiJson('POST', '/api/v1/tasks', {
    title: '教学西楼指派接单实拍任务E2E',
    description: '确认接单并通过移动端上传实景照片',
    latitude: 34.0329,
    longitude: 108.7652,
    geofenceMeters: 500,
    coordinateMode: 'GEO',
    formTemplateId: null,
    taskType: 'PHOTO',
    rewardPool: 45,
    minSubmissions: 1,
    verificationMode: 'MANUAL_REVIEW',
    requiredSkills: ['photo'],
    openForClaim: false,
  });

  await cdp.setViewport(390, 844, true);
  await cdp.goto(`${BASE_URL}/worker`, 'Flow2:/worker-reset', 1600);
  await cdp.callFn(`() => { localStorage.clear(); sessionStorage.clear(); return true; }`);
  await cdp.goto(`${BASE_URL}/worker`, 'Flow2:/worker', 2000);

  let mobileWorker = null;

  await runner.runCheck('Flow 2', '2.1', 'Standalone mobile shell (zero PC header) & onboarding UI', async () => {
    const nick = '移动端小航E2E';
    await cdp.waitFor(
      async () => await cdp.callFn(`() => (document.body.innerText || '').includes('注册真人采集身份')`),
      { label: 'worker onboarding form visible', timeoutMs: 10000 }
    );
    const mobileShell = await cdp.callFn(`() => {
      const aside = document.querySelector('aside');
      const header = document.querySelector('header');
      const hRect = header ? header.getBoundingClientRect() : null;
      return {
        hasDesktopAside: Boolean(aside && aside.getBoundingClientRect().width > 0),
        headerHeight: hRect ? Math.round(hRect.height) : 0
      };
    }`);
    assert(!mobileShell.hasDesktopAside, 'Desktop sidebar leaked onto standalone /worker route');
    assert(mobileShell.headerHeight > 0 && mobileShell.headerHeight <= 76,
      `Mobile header should be compact single-row <=76px, got ${mobileShell.headerHeight}px`);

    const filled = await cdp.callFn(
      `(nickname) => {
        const inputs = Array.from(document.querySelectorAll('input.n-input__input-el, input[type="text"]'));
        const nickInput = inputs.find((i) => (i.placeholder || '').includes('例如') || i.maxLength === 32) || inputs[0];
        if (!nickInput) return false;
        nickInput.focus();
        const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')?.set;
        if (setter) setter.call(nickInput, nickname);
        else nickInput.value = nickname;
        nickInput.dispatchEvent(new Event('input', { bubbles: true }));
        nickInput.dispatchEvent(new Event('change', { bubbles: true }));
        return true;
      }`,
      [nick]
    );
    assert(filled, 'Failed to fill worker nickname input');

    // Ensure camera/photo and gps skill chips are selected cleanly
    const skillInfo = await cdp.callFn(`() => {
      const btns = Array.from(document.querySelectorAll('button'));
      const selected = [];
      const ensureChip = (keywords) => {
        const btn = btns.find((b) => {
          const t = (b.innerText || '').toLowerCase();
          return keywords.some((kw) => t.includes(kw));
        });
        if (!btn) return null;
        const isActive = btn.className.includes('bg-sky-500');
        if (!isActive) btn.click();
        selected.push((btn.innerText || '').trim());
        return true;
      };
      const hasCamOrPhoto = Boolean(ensureChip(['camera', 'photo', '拍照']));
      const hasGps = Boolean(ensureChip(['gps', '定位']));
      return { hasCamOrPhoto, hasGps, selected };
    }`);
    assert(skillInfo.hasCamOrPhoto && skillInfo.hasGps,
      `Could not ensure camera/photo & gps skill chips: ${JSON.stringify(skillInfo)}`);

    const submitted = await cdp.clickByText('确认上线', 'button');
    assert(Boolean(submitted), 'Failed to click onboarding submit button');

    mobileWorker = await cdp.waitFor(
      async () => {
        const list = await apiJson('GET', '/api/v1/participants');
        return (list || []).find((p) => p.name === nick) || null;
      },
      { label: 'mobile worker registered live', timeoutMs: 10000 }
    );
    assert(Array.isArray(mobileWorker.skills) && mobileWorker.skills.includes('gps'),
      `Registered worker missing gps skill: ${JSON.stringify(mobileWorker.skills)}`);
    const imgAudit = await cdp.auditBrokenImages('Flow2:/worker-onboarded');
    assert(imgAudit.broken === 0, `Broken images on /worker after onboarding: ${imgAudit.broken}`);
    return `workerId=${mobileWorker.id}, skills=[${mobileWorker.skills.join(',')}]`;
  });

  await runner.runCheck('Flow 2', '2.2', 'Switch to 公开大厅 tab & claim open task via UI', async () => {
    const clickedTab = await cdp.clickByText('公开大厅', 'button[role="tab"], nav button');
    assert(Boolean(clickedTab), 'Failed to switch to 公开大厅 tab');

    await cdp.waitFor(
      async () => await cdp.callFn(`(t) => (document.body.innerText || '').includes(t)`, [hallTask.title]),
      { label: 'open hall task rendered', timeoutMs: 10000 }
    );

    const claimedClick = await cdp.clickByText('立即抢单', 'button');
    assert(Boolean(claimedClick), 'Failed to click 立即抢单 button');

    await cdp.waitFor(
      async () => {
        const t = await apiJson('GET', `/api/v1/tasks/${encodeURIComponent(hallTask.id)}`);
        return (t.assignedParticipantIds || []).includes(mobileWorker.id);
      },
      { label: 'open task claimed on server', timeoutMs: 10000 }
    );
    return `claimed ${hallTask.id} by ${mobileWorker.id}`;
  });

  await runner.runCheck('Flow 2', '2.3', 'Accept assigned task in 我的任务 via UI', async () => {
    await apiJson('POST', `/api/v1/tasks/${encodeURIComponent(directTask.id)}/assign-manual`, {
      participantIds: [mobileWorker.id],
    });
    await cdp.clickByText('我的任务', 'button[role="tab"], nav button');
    await cdp.clickByText('刷新', 'button');

    await cdp.waitFor(
      async () => await cdp.callFn(`(t) => (document.body.innerText || '').includes(t) && (document.body.innerText || '').includes('确认接单')`, [directTask.title]),
      { label: 'assigned task with 确认接单 button visible', timeoutMs: 10000 }
    );

    const acceptedClick = await cdp.clickByText('确认接单', 'button');
    assert(Boolean(acceptedClick), 'Failed to click 确认接单 button');

    await cdp.waitFor(
      async () => {
        const t = await apiJson('GET', `/api/v1/tasks/${encodeURIComponent(directTask.id)}`);
        return String(t.assignmentResponses?.[mobileWorker.id] || '').toUpperCase() === 'ACCEPTED';
      },
      { label: 'assignment accepted on server', timeoutMs: 10000 }
    );
    return `accepted ${directTask.id} (status=ACCEPTED)`;
  });

  await runner.runCheck('Flow 2', '2.4', 'Open TaskSubmitSheet, upload synthetic PNG photo & verify submission', async () => {
    // Wait specifically for directTask's card to switch from 确认接单 to 拍照 / 提交采集结果
    const openedSheet = await cdp.waitFor(
      async () => await cdp.callFn(
        `(taskTitle) => {
          const cards = Array.from(document.querySelectorAll('.n-card'));
          const card = cards.find((c) => (c.innerText || '').includes(taskTitle));
          if (!card) return false;
          const btn = Array.from(card.querySelectorAll('button')).find((b) => (b.innerText || '').includes('拍照 / 提交采集结果'));
          if (!btn) return false;
          btn.scrollIntoView({ block: 'center', behavior: 'instant' });
          btn.click();
          return true;
        }`,
        [directTask.title]
      ),
      { label: 'submit button available on accepted directTask card', timeoutMs: 10000 }
    );
    assert(openedSheet, 'Failed to open TaskSubmitSheet for directTask');

    await cdp.waitFor(
      async () => await cdp.callFn(`() => Boolean(document.querySelector('.n-modal input[type="file"]'))`),
      { label: 'TaskSubmitSheet file input visible', timeoutMs: 8000 }
    );

    // Inject synthetic PNG via DataTransfer into the real <input type="file">
    const pngBase64 = makeSyntheticPng(240, 180, 3).toString('base64');
    const attached = await cdp.callFn(
      `(b64) => {
        const input = document.querySelector('.n-modal input[type="file"]');
        if (!input) return false;
        const bin = atob(b64);
        const bytes = new Uint8Array(bin.length);
        for (let i = 0; i < bin.length; i += 1) bytes[i] = bin.charCodeAt(i);
        const file = new File([bytes], 'mobile_e2e_photo.png', { type: 'image/png' });
        const dt = new DataTransfer();
        dt.items.add(file);
        input.files = dt.files;
        input.dispatchEvent(new Event('change', { bubbles: true }));
        return true;
      }`,
      [pngBase64]
    );
    assert(attached, 'Failed to attach synthetic PNG to file input');

    await cdp.waitFor(
      async () => await cdp.callFn(`() => Boolean(document.querySelector('.n-modal img[alt="压缩照片预览"]'))`),
      { label: 'compressed photo preview rendered', timeoutMs: 10000 }
    );
    await cdp.setInputValue('.n-modal textarea', '移动端实景拍照上传E2E验证');

    const submittedClick = await cdp.clickByText('确认提交', '.n-modal button');
    assert(Boolean(submittedClick), 'Failed to click 确认提交 button in TaskSubmitSheet');

    const updatedTask = await cdp.waitFor(
      async () => {
        const t = await apiJson('GET', `/api/v1/tasks/${encodeURIComponent(directTask.id)}`);
        return (t.submissions || []).length >= 1 ? t : null;
      },
      { label: 'mobile photo submission stored on server', timeoutMs: 12000 }
    );
    const sub = updatedTask.submissions[updatedTask.submissions.length - 1];
    assert(Boolean(sub.mediaId), 'Submission missing mediaId');
    const mediaRaw = await apiRaw('GET', `/api/v1/media/${encodeURIComponent(sub.mediaId)}`);
    assert(mediaRaw.status === 200 && mediaRaw.buffer.length > 200,
      `Media download failed: status=${mediaRaw.status}, bytes=${mediaRaw.buffer.length}`);
    const imgAudit = await cdp.auditBrokenImages('Flow2:/worker-submitted');
    assert(imgAudit.broken === 0, `Broken images after mobile submit: ${imgAudit.broken}`);
    return `submissionId=${sub.submissionId}, mediaId=${sub.mediaId} (${mediaRaw.buffer.length}B)`;
  });

  await runner.runCheck('Flow 2', '2.5', 'Offline IndexedDB queue flow (offline event -> IDB write/read -> online sync)', async () => {
    // Dispatch offline event & verify PWA offline banner
    await cdp.callFn(`() => { window.dispatchEvent(new Event('offline')); return true; }`);
    await cdp.waitFor(
      async () => await cdp.callFn(`() => (document.body.innerText || '').includes('离线外业模式')`),
      { label: 'offline mode banner visible', timeoutMs: 6000 }
    );

    const offlinePngB64 = makeSyntheticPng(200, 150, 4).toString('base64');
    const idbCheck = await cdp.callFn(
      `async (draftPayload) => {
        function idbRoundTrip(dbName, storeName, record, keepRecord) {
          return new Promise((resolve, reject) => {
            const openReq = indexedDB.open(dbName, 1);
            openReq.onupgradeneeded = () => {
              const db = openReq.result;
              if (!db.objectStoreNames.contains(storeName)) {
                db.createObjectStore(storeName, { keyPath: 'id' });
              }
            };
            openReq.onerror = () => reject(openReq.error || new Error('IDB open failed'));
            openReq.onsuccess = () => {
              const db = openReq.result;
              const txW = db.transaction(storeName, 'readwrite');
              txW.objectStore(storeName).put(record);
              txW.onerror = () => { db.close(); reject(txW.error); };
              txW.oncomplete = () => {
                const txR = db.transaction(storeName, 'readonly');
                const getReq = txR.objectStore(storeName).get(record.id);
                getReq.onerror = () => { db.close(); reject(getReq.error); };
                getReq.onsuccess = () => {
                  const readBack = getReq.result;
                  if (keepRecord) {
                    db.close();
                    resolve({ matched: Boolean(readBack && readBack.id === record.id && readBack.taskId === record.taskId) });
                    return;
                  }
                  const txD = db.transaction(storeName, 'readwrite');
                  txD.objectStore(storeName).delete(record.id);
                  txD.oncomplete = () => {
                    db.close();
                    resolve({ matched: Boolean(readBack && readBack.id === record.id && readBack.taskId === record.taskId) });
                  };
                  txD.onerror = () => { db.close(); reject(txD.error); };
                };
              };
            };
          });
        }

        // 1) Verify probe IndexedDB queue 'crowdos_offline_queue' write/read/cleanup
        const probeRes = await idbRoundTrip('crowdos_offline_queue', 'queue', {
          id: 'probe-offline-1',
          taskId: draftPayload.taskId,
          payload: 'offline-probe'
        }, false);

        // 2) Write a real offline submission draft to CrowdOS app's 'crowdos-offline-db' / 'pending_submissions'
        const appRes = await idbRoundTrip('crowdos-offline-db', 'pending_submissions', draftPayload, true);

        return { probeMatched: probeRes.matched, appMatched: appRes.matched };
      }`,
      [
        {
          id: `offline-e2e-${Date.now()}`,
          taskId: hallTask.id,
          taskTitle: hallTask.title,
          participantId: mobileWorker.id,
          participantName: mobileWorker.name,
          photos: [
            {
              fileName: 'offline_queued_e2e.png',
              contentType: 'image/png',
              dataBase64: offlinePngB64,
              width: 200,
              height: 150,
              sizeBytes: Buffer.from(offlinePngB64, 'base64').length,
              caption: '离线队列自动续传E2E测试',
              fileLastModified: Date.now(),
            },
          ],
          formAnswers: null,
          sensorReadings: null,
          numericValue: null,
          categoryValue: null,
          payload: '离线队列自动续传E2E验证',
          latitude: hallTask.latitude,
          longitude: hallTask.longitude,
          x: 50,
          y: 50,
          clientTakenAt: Date.now(),
          createdAt: Date.now(),
          retryCount: 0,
          lastError: null,
        },
      ]
    );
    assert(idbCheck.probeMatched, 'crowdos_offline_queue IndexedDB write/read failed');
    assert(idbCheck.appMatched, 'crowdos-offline-db pending_submissions write/read failed');

    // Dispatch online event so WorkerView flushes the queued offline draft to live server
    await cdp.callFn(`() => { window.dispatchEvent(new Event('online')); return true; }`);
    await cdp.waitFor(
      async () => {
        const t = await apiJson('GET', `/api/v1/tasks/${encodeURIComponent(hallTask.id)}`);
        return (t.submissions || []).some((s) => (s.payload || '').includes('离线队列自动续传'));
      },
      { label: 'offline draft synced on online event', timeoutMs: 12000 }
    );

    // Clean up temporary probe database
    await cdp.callFn(`() => new Promise((resolve) => {
      const req = indexedDB.deleteDatabase('crowdos_offline_queue');
      req.onsuccess = () => resolve(true);
      req.onerror = () => resolve(false);
      req.onblocked = () => resolve(false);
    })`);
    const imgAudit = await cdp.auditBrokenImages('Flow2:/worker-online-synced');
    assert(imgAudit.broken === 0, `Broken images after offline/online cycle: ${imgAudit.broken}`);
    return `crowdos_offline_queue & crowdos-offline-db verified, draft synced to ${hallTask.id}`;
  });
}

// ============================================================================
// FLOW 3: Research Lab (/research) — Desktop 1280x800
// ============================================================================
async function runFlow3ResearchLab(cdp, runner) {
  console.log('\n=== Flow 3: Research Lab (/research) [1280x800] ===');
  await cdp.setViewport(1280, 800, false);
  await cdp.goto(`${BASE_URL}/research`, 'Flow3:/research', 2200);

  await runner.runCheck('Flow 3', '3.1', 'Verify 15-algorithm catalog & 8 @PaperReference entries', async () => {
    const apiAlgos = await apiJson('GET', '/api/v1/algorithms');
    const algoList = Array.isArray(apiAlgos?.algorithms) ? apiAlgos.algorithms : [];
    assert(algoList.length >= 15, `Expected >= 15 algorithms from API, got ${algoList.length}`);
    const paperCount = algoList.filter((a) => a.hasPaperReference).length;
    assert(paperCount >= 8, `Expected >= 8 @PaperReference paper algorithms, got ${paperCount}`);

    const clicked = await cdp.clickByText('算法与论文目录', '.n-tabs-tab');
    assert(Boolean(clicked), 'Failed to switch to Algorithm Catalog tab');

    const domCheck = await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const txt = document.body.innerText || '';
        const required = ['HeteroCollab', 'STCorrelatedMTA', 'T_Most', 'CompactDAG', 'PrivacyTruthfulAuction', 'StackelbergIncentive', 'CCS_TA', 'iCrowd'];
        const missing = required.filter((name) => !txt.includes(name));
        return missing.length === 0 ? { ok: true } : null;
      }`),
      { label: 'key algorithms visible in catalog DOM', timeoutMs: 8000 }
    );
    assert(domCheck.ok, 'Missing expected algorithms in catalog tab DOM');
    return `total=${algoList.length} algos, paperRefs=${paperCount}`;
  });

  await runner.runCheck('Flow 3', '3.2', 'Load HETERO_COLLAB preset via Research Toolbar UI', async () => {
    const clicked = await cdp.clickByText('加载场景', 'button');
    assert(Boolean(clicked), 'Failed to click 加载场景 button');

    const snap = await cdp.waitFor(
      async () => {
        const s = await apiJson('GET', '/api/v1/system/snapshot');
        const types = new Set((s?.participants || []).map((p) => p.nodeType));
        return (s?.tasks || []).length > 0 && types.has('UAV') && types.has('VEHICLE') ? s : null;
      },
      { label: 'HETERO_COLLAB preset loaded with HUMAN/UAV/VEHICLE nodes', timeoutMs: 12000 }
    );
    return `tasks=${snap.tasks.length}, participants=${snap.participants.length}`;
  });

  await runner.runCheck('Flow 3', '3.3', 'Multi-seed benchmark (HeteroCollab, STCorrelatedMTA, T_Most) + LaTeX/BibTeX/SVG', async () => {
    const tabOk = await cdp.clickByText('算法多种子横评', '.n-tabs-tab');
    assert(Boolean(tabOk), 'Failed to switch to Benchmark tab');
    await sleep(400);

    // Narrow selection to HeteroCollab, STCorrelatedMTA, T_Most & 2 seeds for fast deterministic UI run
    const configured = await cdp.callFn(`() => {
      const pane = document.querySelector('.n-tab-pane');
      if (!pane) return { ok: false, reason: 'no active tab pane' };
      const clearBtn = Array.from(pane.querySelectorAll('button')).find((b) => (b.innerText || '').trim() === '清空');
      if (clearBtn) clearBtn.click();

      const seedInput = Array.from(pane.querySelectorAll('input.n-input__input-el'))
        .find((i) => (i.placeholder || '').includes('42'));
      if (seedInput) {
        const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')?.set;
        if (setter) setter.call(seedInput, '42, 43');
        else seedInput.value = '42, 43';
        seedInput.dispatchEvent(new Event('input', { bubbles: true }));
        seedInput.dispatchEvent(new Event('change', { bubbles: true }));
      }

      const targets = ['HeteroCollab', 'STCorrelatedMTA', 'T_Most'];
      const picked = [];
      const chipBtns = Array.from(pane.querySelectorAll('button'));
      for (const name of targets) {
        const btn = chipBtns.find((b) => {
          const txt = (b.innerText || '').replace(/\\s+/g, ' ').trim();
          return txt.includes(name) && txt.length < 48;
        });
        if (btn) {
          btn.click();
          picked.push(name);
        }
      }
      return { ok: picked.length === 3, picked };
    }`);
    assert(configured.ok, `Failed to select 3 benchmark algorithms: ${JSON.stringify(configured)}`);

    const runBtn = await cdp.clickByText('运行多种子横评', 'button');
    assert(Boolean(runBtn), 'Failed to click 运行多种子横评 button');

    const domBench = await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const svg = document.querySelector('svg[aria-label*="多算法横评指标图"]');
        if (!svg) return null;
        const rect = svg.getBoundingClientRect();
        const bars = svg.querySelectorAll('rect').length;
        const txt = document.body.innerText || '';
        const hasAll = ['HeteroCollab', 'STCorrelatedMTA', 'T_Most'].every((a) => txt.includes(a));
        const hasLatexBtn = txt.includes('复制 LaTeX');
        const hasBibBtn = txt.includes('复制 BibTeX');
        if (rect.width > 200 && rect.height > 60 && bars >= 3 && hasAll && hasLatexBtn && hasBibBtn) {
          return { width: Math.round(rect.width), height: Math.round(rect.height), bars };
        }
        return null;
      }`),
      { label: 'benchmark SVG chart & table rendered', timeoutMs: 25000, intervalMs: 400 }
    );

    // Switch to publication SVG view and verify backend SVG renders cleanly in DOM
    await cdp.clickByText('出版级原图 SVG', 'button');
    const pubSvgOk = await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const svg = document.querySelector('.crowdos-svg-stage svg');
        if (!svg) return false;
        const r = svg.getBoundingClientRect();
        return r.width > 150 && r.height > 80;
      }`),
      { label: 'publication SVG rendered in DOM', timeoutMs: 6000 }
    );
    assert(pubSvgOk, 'Publication SVG failed to render in DOM');

    // Verify exact LaTeX (\toprule), BibTeX, and SVG artifacts from backend benchmark endpoint
    const benchRes = await apiJson('POST', '/api/v1/benchmark/run', {
      preset: 'HETERO_COLLAB',
      algorithms: ['HeteroCollab', 'STCorrelatedMTA', 'T_Most'],
      seed: 42,
      seedCount: 2,
    });
    assert(typeof benchRes.latex === 'string' && benchRes.latex.includes('\\toprule') && benchRes.latex.includes('\\bottomrule'),
      'Benchmark LaTeX output missing \\toprule / \\bottomrule');
    assert(typeof benchRes.bibtex === 'string' && /@(article|inproceedings|misc)\{/i.test(benchRes.bibtex),
      'Benchmark BibTeX output missing valid BibTeX entry');
    assert(typeof benchRes.svg === 'string' && benchRes.svg.includes('<svg') && benchRes.svg.includes('</svg>'),
      'Benchmark SVG output invalid');
    return `svg=${domBench.width}x${domBench.height} (${domBench.bars} rects), LaTeX=\\toprule OK, BibTeX OK`;
  });

  await runner.runCheck('Flow 3', '3.4', 'Parameter Sweep tab: fast 2-point sweep & SVG curve render', async () => {
    const tabOk = await cdp.clickByText('多维参数扫描', '.n-tabs-tab');
    assert(Boolean(tabOk), 'Failed to switch to Parameter Sweep tab');
    await sleep(500);

    const configured = await cdp.callFn(`() => {
      const panes = Array.from(document.querySelectorAll('.n-tab-pane'));
      const pane = panes.find((p) => {
        const r = p.getBoundingClientRect();
        return r.width > 100 && r.height > 100 && (p.innerText || '').includes('多维参数敏感性扫描');
      });
      if (!pane) return { ok: false, reason: 'sweep pane not visible' };

      const valInput = Array.from(pane.querySelectorAll('input.n-input__input-el'))
        .find((i) => (i.placeholder || '').includes('10, 20'));
      if (!valInput) return { ok: false, reason: 'values input not found' };
      const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')?.set;
      if (setter) setter.call(valInput, '10, 20');
      else valInput.value = '10, 20';
      valInput.dispatchEvent(new Event('input', { bubbles: true }));
      valInput.dispatchEvent(new Event('change', { bubbles: true }));

      const clearBtn = Array.from(pane.querySelectorAll('button')).find((b) => (b.innerText || '').trim() === '清空');
      if (clearBtn) clearBtn.click();

      const targets = ['HeteroCollab', 'STCorrelatedMTA', 'T_Most'];
      const picked = [];
      const btns = Array.from(pane.querySelectorAll('button'));
      for (const name of targets) {
        const btn = btns.find((b) => {
          const txt = (b.innerText || '').replace(/\\s+/g, ' ').trim();
          return txt.includes(name) && txt.length < 40;
        });
        if (btn) {
          btn.click();
          picked.push(name);
        }
      }
      return { ok: picked.length === 3, picked };
    }`);
    assert(configured.ok, `Failed to configure 2-point sweep: ${JSON.stringify(configured)}`);

    const runClicked = await cdp.clickByText('运行参数扫描', 'button');
    assert(Boolean(runClicked), 'Failed to click 运行参数扫描 button');

    const sweepSvg = await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const svg = document.querySelector('svg[aria-label*="参数敏感性折线图"]');
        if (!svg) return null;
        const r = svg.getBoundingClientRect();
        const paths = svg.querySelectorAll('path').length;
        const circles = svg.querySelectorAll('circle').length;
        return r.width > 200 && r.height > 100 && paths >= 3 && circles >= 6
          ? { width: Math.round(r.width), height: Math.round(r.height), paths, circles }
          : null;
      }`),
      { label: 'parameter sweep SVG curve rendered', timeoutMs: 30000, intervalMs: 400 }
    );
    return `svg=${sweepSvg.width}x${sweepSvg.height}, paths=${sweepSvg.paths}, points=${sweepSvg.circles}`;
  });

  await runner.runCheck('Flow 3', '3.5', 'Hetero / Incentive Audit tab renders fleet & IR/IC audit cleanly', async () => {
    const tabOk = await cdp.clickByText('异构协同与激励审计', '.n-tabs-tab');
    assert(Boolean(tabOk), 'Failed to switch to Hetero / Incentive tab');

    await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const txt = document.body.innerText || '';
        return txt.includes('HUMAN') && txt.includes('UAV') && txt.includes('VEHICLE') && txt.includes('运行 IR/IC 博弈审计');
      }`),
      { label: 'hetero fleet cards visible', timeoutMs: 8000 }
    );

    const runAudit = await cdp.clickByText('运行 IR/IC 博弈审计', 'button');
    assert(Boolean(runAudit), 'Failed to click IR/IC audit button');

    const auditSvg = await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const svg = document.querySelector('svg[aria-label*="博弈激励机制"]');
        if (!svg) return null;
        const r = svg.getBoundingClientRect();
        const txt = document.body.innerText || '';
        return r.width > 200 && r.height > 80 && txt.includes('DSIC')
          ? { width: Math.round(r.width), height: Math.round(r.height) }
          : null;
      }`),
      { label: 'incentive IR/IC audit results rendered', timeoutMs: 15000 }
    );
    return `IR/IC audit svg=${auditSvg.width}x${auditSvg.height}`;
  });

  await runner.runCheck('Flow 3', '3.6', 'Experiment History tab lists persisted benchmark/sweep/incentive runs', async () => {
    const tabOk = await cdp.clickByText('实验历史留档', '.n-tabs-tab');
    assert(Boolean(tabOk), 'Failed to switch to Experiment History tab');

    const historyInfo = await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const txt = document.body.innerText || '';
        const hasBench = txt.includes('BENCHMARK');
        const hasSweep = txt.includes('SWEEP');
        const hasRunCard = txt.includes('展开指标详情');
        return hasBench && hasSweep && hasRunCard ? { hasBench, hasSweep } : null;
      }`),
      { label: 'experiment history entries visible', timeoutMs: 10000 }
    );
    const imgAudit = await cdp.auditBrokenImages('Flow3:/research-complete');
    assert(imgAudit.broken === 0, `Broken images on /research: ${imgAudit.broken}`);
    return `BENCHMARK=${historyInfo.hasBench}, SWEEP=${historyInfo.hasSweep}, imgs=${imgAudit.total}`;
  });
}

// ============================================================================
// FLOW 4: CrowdBot Full-Stack Closure (in /) — Desktop 1280x800
// ============================================================================
async function runFlow4CrowdBot(cdp, runner) {
  console.log('\n=== Flow 4: CrowdBot Full-Stack Closure (/) [1280x800] ===');
  await apiJson('POST', '/api/v1/hybrid/reset');

  // Seed 2 real available human workers near NWPU Chang'an Campus Library (34.0325, 108.7648)
  const w1 = await apiJson('POST', '/api/v1/participants', {
    name: '林小航BotE2E',
    kind: 'HUMAN',
    nodeType: 'HUMAN',
    x: 49.0,
    y: 53.0,
    latitude: 34.0326,
    longitude: 108.7649,
    skills: ['camera', 'photo', 'gps'],
    reliability: 0.93,
  });
  const w2 = await apiJson('POST', '/api/v1/participants', {
    name: '张星宇BotE2E',
    kind: 'HUMAN',
    nodeType: 'HUMAN',
    x: 51.0,
    y: 54.0,
    latitude: 34.0329,
    longitude: 108.7652,
    skills: ['camera', 'photo', 'gps'],
    reliability: 0.91,
  });

  await cdp.setViewport(1280, 800, false);
  await cdp.goto(`${BASE_URL}/`, 'Flow4:/', 2000);

  await runner.runCheck('Flow 4', '4.1', 'Open CrowdBot drawer cleanly in /', async () => {
    const opened = await cdp.callFn(`() => {
      const btn = document.querySelector('button[aria-label="打开 CrowdBot 智能导游"]')
        || document.querySelector('button[title*="打开 CrowdBot"]')
        || Array.from(document.querySelectorAll('button')).find((b) => {
          const label = (b.getAttribute('aria-label') || '') + ' ' + (b.innerText || '');
          return label.includes('CrowdBot') && !label.includes('收起');
        });
      if (!btn) return false;
      btn.click();
      return true;
    }`);
    assert(opened, 'Could not find CrowdBot floating trigger button');

    await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const d = document.querySelector('.n-drawer');
        return Boolean(d && (d.innerText || '').includes('CrowdBot') && d.querySelector('textarea'));
      }`),
      { label: 'CrowdBot drawer open', timeoutMs: 8000 }
    );
    const imgAudit = await cdp.auditBrokenImages('Flow4:/crowdbot-open');
    assert(imgAudit.broken === 0, `Broken images in CrowdBot drawer: ${imgAudit.broken}`);
    return `drawer open, seededWorkers=[${w1.name}, ${w2.name}]`;
  });

  await runner.runCheck('Flow 4', '4.2', 'CrowdBot screenshot Q&A check (attached image UI + offline guide reply)', async () => {
    const shotB64 = makeSyntheticPng(240, 160, 5).toString('base64');
    const attached = await cdp.callFn(
      `(b64) => {
        const input = document.querySelector('.n-drawer input[type="file"]');
        if (!input) return false;
        const bin = atob(b64);
        const bytes = new Uint8Array(bin.length);
        for (let i = 0; i < bin.length; i += 1) bytes[i] = bin.charCodeAt(i);
        const file = new File([bytes], 'workspace_screenshot.png', { type: 'image/png' });
        const dt = new DataTransfer();
        dt.items.add(file);
        input.files = dt.files;
        input.dispatchEvent(new Event('change', { bubbles: true }));
        return true;
      }`,
      [shotB64]
    );
    assert(attached, 'Failed to attach screenshot to CrowdBot file input');

    await cdp.waitFor(
      async () => await cdp.callFn(`() => Boolean(document.querySelector('.n-drawer img[alt="待发送截图预览"]'))`),
      { label: 'pending screenshot thumbnail visible in CrowdBot', timeoutMs: 8000 }
    );

    const clickedSend = await cdp.callFn(`() => {
      const btn = document.querySelector('.n-drawer button[aria-label="发送消息给 CrowdBot"]');
      if (!btn || btn.disabled) return false;
      btn.click();
      return true;
    }`);
    assert(clickedSend, 'Failed to click CrowdBot send button for screenshot Q&A');

    const replyText = await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const thinking = (document.querySelector('.n-drawer')?.innerText || '').includes('正在努力思考中');
        if (thinking) return null;
        const bubbles = Array.from(document.querySelectorAll('.n-drawer .crowdbot-md'));
        if (bubbles.length < 1) return null;
        const text = (bubbles[bubbles.length - 1].innerText || '').trim();
        return text.length > 20 ? text : null;
      }`),
      { label: 'CrowdBot screenshot Q&A assistant reply', timeoutMs: 20000, intervalMs: 350 }
    );
    assert(/截图|实景采集工作台|screenshot|workspace|区域/i.test(replyText),
      `Unexpected screenshot Q&A reply: ${replyText.slice(0, 160)}`);
    const imgAudit = await cdp.auditBrokenImages('Flow4:/crowdbot-screenshot-qa');
    assert(imgAudit.broken === 0, `Broken images after screenshot Q&A: ${imgAudit.broken}`);
    return `replyLen=${replyText.length}`;
  });

  await runner.runCheck('Flow 4', '4.3', 'CrowdBot plain-language Chinese task dispatch UI + server task verification', async () => {
    const prevBubbleCount = await cdp.callFn(
      `() => document.querySelectorAll('.n-drawer .crowdbot-md').length`
    );

    const typed = await cdp.setInputValue('.n-drawer textarea', CROWDBOT_DISPATCH_PROMPT);
    assert(typed, 'Failed to type Chinese dispatch prompt into CrowdBot textarea');

    const clickedSend = await cdp.callFn(`() => {
      const btn = document.querySelector('.n-drawer button[aria-label="发送消息给 CrowdBot"]');
      if (!btn || btn.disabled) return false;
      btn.click();
      return true;
    }`);
    assert(clickedSend, 'Failed to click CrowdBot send button for task dispatch');

    const replyText = await cdp.waitFor(
      async () => await cdp.callFn(
        `(prevCount) => {
          const thinking = (document.querySelector('.n-drawer')?.innerText || '').includes('正在努力思考中');
          if (thinking) return null;
          const bubbles = Array.from(document.querySelectorAll('.n-drawer .crowdbot-md'));
          if (bubbles.length <= prevCount) return null;
          const text = (bubbles[bubbles.length - 1].innerText || '').trim();
          return text.length > 20 ? text : null;
        }`,
        [prevBubbleCount]
      ),
      { label: 'CrowdBot plain-language dispatch assistant reply', timeoutMs: 25000, intervalMs: 400 }
    );

    // Assert rendered assistant reply shows online workers, eligible workers, and dispatch status
    assert(/在线工人总数|在线工人|Total Online Workers/i.test(replyText),
      `Assistant reply missing total online workers info: ${replyText.slice(0, 240)}`);
    assert(/可用工人数|可用工人|Eligible Available Workers/i.test(replyText),
      `Assistant reply missing eligible workers info: ${replyText.slice(0, 240)}`);
    assert(/派单结果|已成功派发|已派发|Dispatch Result/i.test(replyText),
      `Assistant reply missing dispatch status info: ${replyText.slice(0, 240)}`);

    // Verify via GET /api/v1/tasks that Chang'an Library GEO task exists on server
    const tasks = await apiJson('GET', '/api/v1/tasks');
    const created = (tasks || []).find(
      (t) =>
        (/图书馆|积水/.test(String(t.title || '')) || /图书馆|积水/.test(String(t.description || ''))) &&
        Number.isFinite(t.latitude) &&
        Number.isFinite(t.longitude)
    );
    assert(Boolean(created), `Chang'an Library GEO task not found in GET /api/v1/tasks (count=${(tasks || []).length})`);
    assert(Math.abs(Number(created.rewardPool) - 50) <= 0.1,
      `Expected rewardPool=50, got ${created.rewardPool}`);
    assert(Math.abs(Number(created.latitude) - 34.0325) < 0.01 && Math.abs(Number(created.longitude) - 108.7648) < 0.01,
      `Unexpected Chang'an Library coordinates: (${created.latitude}, ${created.longitude})`);

    const imgAudit = await cdp.auditBrokenImages('Flow4:/crowdbot-dispatched');
    assert(imgAudit.broken === 0, `Broken images after CrowdBot dispatch: ${imgAudit.broken}`);
    return `task=${created.id} (${created.title}), reward=¥${created.rewardPool}, geofence=${created.geofenceMeters}m, assigned=${(created.assignedParticipantIds || []).length}`;
  });
}

// ============================================================================
// FLOW 5: v1.8.3 Governance, Bilateral MEMBER RBAC, Recycle Bin & Audit Logs (M15)
// ============================================================================
async function runFlow5GovernanceRbac(cdp, runner) {
  console.log('\n=== Flow 5: Governance, Bilateral RBAC, Recycle Bin & Audit Logs (M15) [1280x800] ===');
  await apiJson('POST', '/api/v1/hybrid/reset');

  const runTag = String(Date.now()).slice(-6);
  let adminToken = '';
  let rbacEnabledByTest = false;
  let memberATask = null;

  // Acquire an ADMIN JWT cleanly (bootstrap on fresh DB, login or create in open mode on reused DB)
  const initialAuthStatus = await apiJson('GET', '/api/v1/auth/status');
  if (initialAuthStatus?.needsBootstrap) {
    const boot = await apiJson('POST', '/api/v1/auth/bootstrap', {
      username: 'e2e_admin',
      password: 'CrowdOS#2026',
      displayName: 'E2E管理员',
    });
    adminToken = boot.token;
  } else {
    const loginAttempt = await apiRaw('POST', '/api/v1/auth/login', {
      body: { username: 'e2e_admin', password: 'CrowdOS#2026' },
    });
    if (loginAttempt.status === 200 && loginAttempt.json?.token) {
      adminToken = loginAttempt.json.token;
    } else {
      const adminUser = `e2e_admin_${runTag}`;
      await apiJson('POST', '/api/v1/auth/users', {
        username: adminUser,
        password: 'CrowdOS#2026',
        displayName: 'E2E管理员',
        role: 'ADMIN',
      });
      const loginCreated = await apiJson('POST', '/api/v1/auth/login', {
        username: adminUser,
        password: 'CrowdOS#2026',
      });
      adminToken = loginCreated.token;
    }
  }
  assert(Boolean(adminToken), 'Failed to acquire ADMIN JWT token for Flow 5');

  // Pre-seed ADMIN JWT in Chrome BEFORE enabling RBAC so browser never triggers 401 localHttpErrors
  await cdp.setViewport(1280, 800, false);
  await cdp.goto(`${BASE_URL}/`, 'Flow5:/pre-auth', 1500);
  await cdp.callFn(
    `(tok) => {
      localStorage.setItem('crowdos_jwt_token', tok);
      return true;
    }`,
    [adminToken]
  );
  await cdp.goto(`${BASE_URL}/`, 'Flow5:/admin-session', 1800);

  try {
    await runner.runCheck('Flow 5', '5.1', 'Bilateral MEMBER A/C registration, non-owner PUT/DELETE 403 & self-claim 400', async () => {
      const settingsRes = await apiJson(
        'PUT',
        '/api/v1/auth/settings',
        { enabled: true, allowMemberSelfPublish: true },
        adminToken
      );
      rbacEnabledByTest = true;
      assert(settingsRes.enabled === true && settingsRes.allowMemberSelfPublish === true,
        `Failed to enable bilateral RBAC: ${JSON.stringify(settingsRes)}`);

      const memberA = await apiJson('POST', '/api/v1/auth/register-worker', {
        username: `member_a_${runTag}`,
        password: 'MemberA#2026',
        displayName: '成员甲E2E',
        skills: ['photo', 'gps'],
        latitude: 34.0322,
        longitude: 108.7651,
      });
      assert(memberA?.token && memberA?.user?.role === 'MEMBER',
        `Expected MEMBER A role=MEMBER, got ${JSON.stringify(memberA?.user)}`);
      assert(Boolean(memberA?.user?.boundParticipantId), 'MEMBER A missing boundParticipantId');

      const memberC = await apiJson('POST', '/api/v1/auth/register-worker', {
        username: `member_c_${runTag}`,
        password: 'MemberC#2026',
        displayName: '成员丙E2E',
        skills: ['photo', 'gps'],
        latitude: 34.0328,
        longitude: 108.7654,
      });
      assert(memberC?.token && memberC?.user?.role === 'MEMBER',
        `Expected MEMBER C role=MEMBER, got ${JSON.stringify(memberC?.user)}`);

      // MEMBER A publishes a real GEO task
      memberATask = await apiJson(
        'POST',
        '/api/v1/tasks',
        {
          title: '双边治理归属校验任务E2E',
          description: '验证 MEMBER A 发布任务后，MEMBER C 无法编辑/删除，且 MEMBER A 不可自接单',
          latitude: 34.0322,
          longitude: 108.7651,
          geofenceMeters: 200,
          coordinateMode: 'GEO',
          taskType: 'PHOTO',
          rewardPool: 30,
          minSubmissions: 1,
          verificationMode: 'MANUAL_REVIEW',
          requiredSkills: ['photo'],
          openForClaim: true,
        },
        memberA.token
      );
      assert(memberATask?.id, 'MEMBER A failed to create task');
      assert(memberATask.creatorUserId === memberA.user.userId,
        `Expected creatorUserId=${memberA.user.userId}, got ${memberATask.creatorUserId}`);

      // Malicious MEMBER C calling PUT must strictly receive HTTP 403
      const putDenied = await apiRaw('PUT', `/api/v1/tasks/${encodeURIComponent(memberATask.id)}`, {
        token: memberC.token,
        body: { title: '恶意篡改标题' },
      });
      assert(putDenied.status === 403,
        `Expected MEMBER C PUT to return HTTP 403, got ${putDenied.status}: ${putDenied.text.slice(0, 200)}`);

      // Malicious MEMBER C calling DELETE must strictly receive HTTP 403
      const delDenied = await apiRaw('DELETE', `/api/v1/tasks/${encodeURIComponent(memberATask.id)}`, {
        token: memberC.token,
      });
      assert(delDenied.status === 403,
        `Expected MEMBER C DELETE to return HTTP 403, got ${delDenied.status}: ${delDenied.text.slice(0, 200)}`);

      // MEMBER A attempting to self-claim own task must strictly receive HTTP 400
      const selfClaimDenied = await apiRaw('POST', `/api/v1/tasks/${encodeURIComponent(memberATask.id)}/claim`, {
        token: memberA.token,
        body: { participantId: memberA.user.boundParticipantId },
      });
      assert(selfClaimDenied.status === 400,
        `Expected MEMBER A self-claim to return HTTP 400, got ${selfClaimDenied.status}: ${selfClaimDenied.text.slice(0, 200)}`);

      // MEMBER C attempting to read ADMIN-only audit logs must strictly receive HTTP 403
      const auditDenied = await apiRaw('GET', '/api/v1/audit-logs', { token: memberC.token });
      assert(auditDenied.status === 403,
        `Expected MEMBER C GET /api/v1/audit-logs to return HTTP 403, got ${auditDenied.status}`);

      return `task=${memberATask.id}, memberC PUT=403 & DELETE=403, memberA self-claim=400, audit=403`;
    });

    await runner.runCheck('Flow 5', '5.2', 'ADMIN soft-deletes task -> visible in Recycle Bin UI -> restores cleanly', async () => {
      assert(memberATask?.id, 'Task from step 5.1 required');

      const delRes = await apiJson(
        'DELETE',
        `/api/v1/tasks/${encodeURIComponent(memberATask.id)}?reason=${encodeURIComponent('E2E软删除恢复验证')}`,
        undefined,
        adminToken
      );
      assert(delRes?.deleted === true && delRes?.softDeleted === true,
        `Expected softDeleted=true, got ${JSON.stringify(delRes)}`);

      const trashList = await apiJson('GET', '/api/v1/tasks/trash', undefined, adminToken);
      assert(Array.isArray(trashList) && trashList.some((t) => t.id === memberATask.id),
        `Soft-deleted task ${memberATask.id} missing from GET /api/v1/tasks/trash`);

      const activeListAfterDel = await apiJson('GET', '/api/v1/tasks', undefined, adminToken);
      assert(!(activeListAfterDel || []).some((t) => t.id === memberATask.id),
        `Soft-deleted task ${memberATask.id} should be excluded from active GET /api/v1/tasks`);

      // Open Recycle Bin modal in Ops UI
      await cdp.goto(`${BASE_URL}/`, 'Flow5:/recycle-bin', 1800);
      let openedTrash = await cdp.clickByText('回收站', 'button');
      if (!openedTrash) {
        const openedMenu = await cdp.clickByText('高级工具', 'button');
        assert(Boolean(openedMenu), 'Failed to open 高级工具 dropdown for Recycle Bin');
        await sleep(300);
        openedTrash = await cdp.clickByText('任务回收站', '.n-dropdown-option-body, button');
      }
      assert(Boolean(openedTrash), 'Failed to open TaskTrashModal');

      await cdp.waitFor(
        async () => await cdp.callFn(
          `(title) => {
            const modals = Array.from(document.querySelectorAll('.n-modal'));
            return modals.some((m) => {
              const txt = m.innerText || '';
              return txt.includes('任务回收站') && txt.includes(title);
            });
          }`,
          [memberATask.title]
        ),
        { label: 'soft-deleted task visible in Recycle Bin UI', timeoutMs: 10000 }
      );

      // Click 一键恢复 inside TaskTrashModal
      const restoredClick = await cdp.callFn(
        `(title) => {
          const modal = Array.from(document.querySelectorAll('.n-modal')).find((m) =>
            (m.innerText || '').includes('任务回收站')
          );
          if (!modal) return false;
          const cards = Array.from(modal.querySelectorAll('div')).filter((d) =>
            (d.innerText || '').includes(title) && (d.innerText || '').includes('一键恢复')
          );
          cards.sort((a, b) => (a.innerText || '').length - (b.innerText || '').length);
          const scope = cards[0] || modal;
          const btn = Array.from(scope.querySelectorAll('button')).find((b) =>
            (b.innerText || '').includes('一键恢复')
          );
          if (!btn) return false;
          btn.click();
          return true;
        }`,
        [memberATask.title]
      );
      assert(restoredClick, 'Failed to click 一键恢复 button in TaskTrashModal');

      await cdp.waitFor(
        async () => {
          const tasks = await apiJson('GET', '/api/v1/tasks', undefined, adminToken);
          return (tasks || []).some((t) => t.id === memberATask.id);
        },
        { label: 'restored task back in active list', timeoutMs: 10000 }
      );
      const trashAfter = await apiJson('GET', '/api/v1/tasks/trash', undefined, adminToken);
      assert(!(trashAfter || []).some((t) => t.id === memberATask.id),
        `Restored task ${memberATask.id} still present in Recycle Bin`);

      await cdp.pressEscape();
      const imgAudit = await cdp.auditBrokenImages('Flow5:/recycle-bin-restored');
      assert(imgAudit.broken === 0, `Broken images in Recycle Bin check: ${imgAudit.broken}`);
      return `soft-deleted -> visible in Recycle Bin -> restored ${memberATask.id}`;
    });

    await runner.runCheck('Flow 5', '5.3', 'Verify TASK_CREATE / TASK_DELETE / TASK_RESTORE in Audit Logs UI & API + UTF-8 BOM CSV', async () => {
      assert(memberATask?.id, 'Task from step 5.1 required');

      const logs = await apiJson('GET', '/api/v1/audit-logs?limit=100', undefined, adminToken);
      assert(Array.isArray(logs) && logs.length >= 3, `Expected >=3 audit logs, got ${logs?.length ?? 0}`);
      const forTask = logs.filter((l) => l.targetId === memberATask.id);
      const actions = new Set(forTask.map((l) => String(l.action || '').toUpperCase()));
      assert(actions.has('TASK_CREATE'), `Audit logs missing TASK_CREATE for ${memberATask.id}: ${JSON.stringify([...actions])}`);
      assert(actions.has('TASK_DELETE'), `Audit logs missing TASK_DELETE for ${memberATask.id}: ${JSON.stringify([...actions])}`);
      assert(actions.has('TASK_RESTORE'), `Audit logs missing TASK_RESTORE for ${memberATask.id}: ${JSON.stringify([...actions])}`);

      const csvRes = await apiRaw('GET', '/api/v1/audit-logs/export.csv?limit=100', { token: adminToken });
      assert(csvRes.status === 200, `Audit logs CSV failed with HTTP ${csvRes.status}`);
      assert(
        csvRes.buffer.length >= 3 &&
          csvRes.buffer[0] === 0xef &&
          csvRes.buffer[1] === 0xbb &&
          csvRes.buffer[2] === 0xbf,
        'Audit logs CSV missing UTF-8 BOM (EF BB BF)'
      );
      assert(csvRes.text.includes('TASK_RESTORE') && csvRes.text.includes(memberATask.id),
        'Audit logs CSV missing TASK_RESTORE or taskId');

      // Open Audit Logs UI modal via 高级工具 -> 全局操作审计日志
      const openedMenu = await cdp.clickByText('高级工具', 'button');
      assert(Boolean(openedMenu), 'Failed to open 高级工具 dropdown for Audit Logs');
      await sleep(300);
      const openedAudit = await cdp.clickByText('全局操作审计日志', '.n-dropdown-option-body, button');
      assert(Boolean(openedAudit), 'Failed to open AuditLogModal');

      await cdp.waitFor(
        async () => await cdp.callFn(
          `(tid) => {
            const modal = Array.from(document.querySelectorAll('.n-modal')).find((m) =>
              (m.innerText || '').includes('全局操作审计日志')
            );
            if (!modal) return false;
            const txt = modal.innerText || '';
            return txt.includes(tid) && (txt.includes('TASK_RESTORE') || txt.includes('恢复'));
          }`,
          [memberATask.id]
        ),
        { label: 'TASK_RESTORE entry rendered in AuditLogModal', timeoutMs: 10000 }
      );

      await cdp.pressEscape();
      const imgAudit = await cdp.auditBrokenImages('Flow5:/audit-logs-modal');
      assert(imgAudit.broken === 0, `Broken images in AuditLogModal: ${imgAudit.broken}`);
      return `actions=[${[...actions].join(',')}], auditCsv=${csvRes.buffer.length}B (UTF-8 BOM), UI verified`;
    });
  } finally {
    // Always restore open mode cleanly before clearing Chrome JWT so Flow 6 never sees 401
    if (rbacEnabledByTest && adminToken) {
      try {
        await apiJson(
          'PUT',
          '/api/v1/auth/settings',
          { enabled: false, allowMemberSelfPublish: true },
          adminToken
        );
      } catch (cleanupErr) {
        console.error('Flow 5 cleanup warning (failed to disable RBAC):', cleanupErr);
      }
    }
    try {
      await cdp.callFn(`() => { localStorage.removeItem('crowdos_jwt_token'); return true; }`);
    } catch {
      // Ignore storage cleanup errors
    }
  }
}

// ============================================================================
// FLOW 6: v1.8.3 Worker Wallet, Payout Center, 3-Template CSV, MOCK_SANDBOX & Receipt (M16)
// ============================================================================
async function runFlow6PayoutWallet(cdp, runner) {
  console.log('\n=== Flow 6: Worker Wallet, Payout Center, 3-Template CSV & MOCK_SANDBOX (M16) ===');
  await apiJson('POST', '/api/v1/hybrid/reset');

  const walletWorker = await apiJson('POST', '/api/v1/participants', {
    name: '钱包测试员E2E',
    kind: 'HUMAN',
    nodeType: 'HUMAN',
    x: 50.0,
    y: 50.0,
    latitude: 34.0325,
    longitude: 108.7648,
    skills: ['photo', 'camera', 'gps'],
    reliability: 0.95,
  });

  const payoutTask = await apiJson('POST', '/api/v1/tasks', {
    title: '钱包结算闭环采集任务E2E',
    description: '验证工人收款配置 -> 完工提现 -> 财务模板导出 -> MOCK_SANDBOX 幂等打款 -> 回执闭环',
    latitude: 34.0325,
    longitude: 108.7648,
    geofenceMeters: 300,
    coordinateMode: 'GEO',
    taskType: 'PHOTO',
    rewardPool: 40,
    minSubmissions: 1,
    verificationMode: 'MANUAL_REVIEW',
    requiredSkills: ['photo'],
    openForClaim: true,
  });

  let createdBatch = null;
  let sandboxTxId = '';
  let receiptMediaId = '';

  await runner.runCheck('Flow 6', '6.1', 'Worker updates payout profile + QR & views /worker Wallet tab [390x844]', async () => {
    // Seed crowdos_worker_id on same origin before navigating to /worker so zero 404s occur
    await cdp.callFn(
      `(wid) => {
        localStorage.clear();
        sessionStorage.clear();
        localStorage.setItem('crowdos_worker_id', wid);
        return true;
      }`,
      [walletWorker.id]
    );
    await cdp.setViewport(390, 844, true);
    await cdp.goto(`${BASE_URL}/worker`, 'Flow6:/worker-wallet', 2000);

    const clickedWalletTab = await cdp.clickByText('我的钱包', 'button[role="tab"], nav button');
    assert(Boolean(clickedWalletTab), 'Failed to click 我的钱包 bottom tab on /worker');

    await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const txt = document.body.innerText || '';
        return txt.includes('可提现余额') && txt.includes('审核中冻结') && txt.includes('累计已到账') && txt.includes('收款方式与收款码');
      }`),
      { label: 'WorkerWalletPanel metrics & payout profile form visible', timeoutMs: 10000 }
    );

    // Fill payout profile form (holder name, account number, school/bank unit)
    const filledProfile = await cdp.callFn(`() => {
      const section = document.querySelector('section[aria-label="收款方式与收款码"]') || document.body;
      const inputs = Array.from(section.querySelectorAll('input.n-input__input-el'));
      const setVal = (el, val) => {
        if (!el) return false;
        el.focus();
        const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')?.set;
        if (setter) setter.call(el, val);
        else el.value = val;
        el.dispatchEvent(new Event('input', { bubbles: true }));
        el.dispatchEvent(new Event('change', { bubbles: true }));
        return true;
      };
      const nameInput = inputs.find((i) => (i.placeholder || '').includes('收款人姓名'));
      const accInput = inputs.find((i) => (i.placeholder || '').includes('支付宝') || (i.placeholder || '').includes('银行卡'));
      const unitInput = inputs.find((i) => (i.placeholder || '').includes('西北工业大学') || (i.placeholder || '').includes('开户行'));
      return {
        nameOk: setVal(nameInput, '林钱包E2E'),
        accOk: setVal(accInput, '13800138899'),
        unitOk: setVal(unitInput, '西北工业大学计算机学院')
      };
    }`);
    assert(filledProfile.nameOk && filledProfile.accOk && filledProfile.unitOk,
      `Failed to fill payout profile inputs: ${JSON.stringify(filledProfile)}`);

    // Upload synthetic QR PNG via WorkerWalletPanel file input
    const qrPngB64 = makeSyntheticPng(200, 200, 7).toString('base64');
    const attachedQr = await cdp.callFn(
      `(b64) => {
        const section = document.querySelector('section[aria-label="收款方式与收款码"]') || document.body;
        const input = section.querySelector('input[type="file"]');
        if (!input) return false;
        const bin = atob(b64);
        const bytes = new Uint8Array(bin.length);
        for (let i = 0; i < bin.length; i += 1) bytes[i] = bin.charCodeAt(i);
        const file = new File([bytes], 'worker_payout_qr.png', { type: 'image/png' });
        const dt = new DataTransfer();
        dt.items.add(file);
        input.files = dt.files;
        input.dispatchEvent(new Event('change', { bubbles: true }));
        return true;
      }`,
      [qrPngB64]
    );
    assert(attachedQr, 'Failed to attach QR code PNG in WorkerWalletPanel');

    await cdp.waitFor(
      async () => await cdp.callFn(`() => Boolean(document.querySelector('img[alt="收款码预览"]'))`),
      { label: 'uploaded QR preview rendered in WorkerWalletPanel', timeoutMs: 10000 }
    );

    const savedClick = await cdp.clickByText('保存收款信息', 'button');
    assert(Boolean(savedClick), 'Failed to click 保存收款信息 button');

    const savedProfile = await cdp.waitFor(
      async () => {
        const prof = await apiJson('GET', `/api/v1/participants/${encodeURIComponent(walletWorker.id)}/payout-profile`);
        return prof && prof.configured && prof.qrMediaId ? prof : null;
      },
      { label: 'encrypted payout profile saved on server', timeoutMs: 10000 }
    );
    assert(String(savedProfile.accountMasked || '').includes('*') && !String(savedProfile.accountMasked || '').includes('13800138899'),
      `Expected masked account number, got ${savedProfile.accountMasked}`);

    const imgAudit = await cdp.auditBrokenImages('Flow6:/worker-profile-saved');
    assert(imgAudit.broken === 0, `Broken images on /worker wallet after profile save: ${imgAudit.broken}`);
    return `method=${savedProfile.payoutMethod}, masked=${savedProfile.accountMasked}, qr=${savedProfile.qrMediaId}`;
  });

  await runner.runCheck('Flow 6', '6.2', 'Worker completes task -> balance reflects ¥40.00 -> submits withdrawal via Wallet UI', async () => {
    await apiJson('POST', `/api/v1/tasks/${encodeURIComponent(payoutTask.id)}/assign-manual`, {
      participantIds: [walletWorker.id],
    });
    const media = await apiJson('POST', '/api/v1/media/upload', {
      participantId: walletWorker.id,
      taskId: payoutTask.id,
      fileName: 'wallet_task_photo.png',
      contentType: 'image/png',
      dataBase64: makeSyntheticPng(240, 180, 8).toString('base64'),
      width: 240,
      height: 180,
      caption: '钱包闭环验收现场图',
      clientGpsLat: payoutTask.latitude,
      clientGpsLng: payoutTask.longitude,
    });
    const subAck = await apiJson('POST', `/api/v1/tasks/${encodeURIComponent(payoutTask.id)}/submissions`, {
      participantId: walletWorker.id,
      numericValue: 58.0,
      payload: '现场拍摄清晰完整，请求审核结算',
      mediaId: media.id,
      mediaIds: [media.id],
      submittedLat: payoutTask.latitude,
      submittedLng: payoutTask.longitude,
      autoEvaluate: false,
    });
    const subId = subAck?.submission?.submissionId;
    assert(Boolean(subId), 'Failed to create submission for payoutTask');

    await apiJson(
      'POST',
      `/api/v1/tasks/${encodeURIComponent(payoutTask.id)}/submissions/${encodeURIComponent(subId)}/review`,
      { decision: 'APPROVE', note: '合格通过' }
    );
    await apiJson('POST', `/api/v1/tasks/${encodeURIComponent(payoutTask.id)}/settle`, {});

    const walletReady = await cdp.waitFor(
      async () => {
        const w = await apiJson('GET', `/api/v1/participants/${encodeURIComponent(walletWorker.id)}/wallet`);
        return w && Number(w.availableBalanceCny || 0) >= 39.9 ? w : null;
      },
      { label: 'worker wallet availableBalanceCny == 40', timeoutMs: 8000 }
    );

    // Refresh Wallet UI & submit full withdrawal
    const clickedWalletRefresh = await cdp.clickByText('刷新', 'section[aria-label="我的钱包"] button');
    if (!clickedWalletRefresh) {
      await cdp.clickByText('刷新', 'button');
    }
    await cdp.waitFor(
      async () => await cdp.callFn(`() => (document.body.innerText || '').includes('全部提现') && (document.body.innerText || '').includes('¥40.00')`),
      { label: '¥40.00 available balance & 全部提现 button rendered', timeoutMs: 10000 }
    );

    const clickedMax = await cdp.clickByText('全部提现', 'button');
    assert(Boolean(clickedMax), 'Failed to click 全部提现 button');
    await cdp.callFn(`() => {
      const section = document.querySelector('section[aria-label="提现与结算申请"]') || document.body;
      const noteInput = Array.from(section.querySelectorAll('input.n-input__input-el'))
        .find((i) => (i.placeholder || '').includes('备注'));
      if (!noteInput) return false;
      const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')?.set;
      if (setter) setter.call(noteInput, 'E2E本周劳务结算提现');
      else noteInput.value = 'E2E本周劳务结算提现';
      noteInput.dispatchEvent(new Event('input', { bubbles: true }));
      noteInput.dispatchEvent(new Event('change', { bubbles: true }));
      return true;
    }`);
    const submittedWd = await cdp.clickByText('提交提现申请', 'button');
    assert(Boolean(submittedWd), 'Failed to click 提交提现申请 button');

    const wdRecord = await cdp.waitFor(
      async () => {
        const list = await apiJson('GET', `/api/v1/withdrawals?participantId=${encodeURIComponent(walletWorker.id)}`);
        return (list || []).find((w) => String(w.status).toUpperCase() === 'PENDING' && Number(w.amountCny) >= 39.9) || null;
      },
      { label: 'PENDING withdrawal persisted on server', timeoutMs: 10000 }
    );
    return `available=¥${walletReady.availableBalanceCny.toFixed(2)}, withdrawal=${wdRecord.requestId} (¥${wdRecord.amountCny})`;
  });

  await runner.runCheck('Flow 6', '6.3', 'ADMIN opens Payout Center, freezes withdrawal, exports CAMPUS_HR & ALIPAY_BATCH UTF-8 BOM CSV', async () => {
    await cdp.setViewport(1280, 800, false);
    await cdp.goto(`${BASE_URL}/`, 'Flow6:/ops-payout-center', 2000);

    const openedMenu = await cdp.clickByText('高级工具', 'button');
    assert(Boolean(openedMenu), 'Failed to open 高级工具 dropdown for Payout Center');
    await sleep(300);
    const openedPayout = await cdp.clickByText('结算与支付中心', '.n-dropdown-option-body, button');
    assert(Boolean(openedPayout), 'Failed to open PayoutCenterModal');

    await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const m = Array.from(document.querySelectorAll('.n-modal')).find((el) => (el.innerText || '').includes('结算与支付中心'));
        return Boolean(m);
      }`),
      { label: 'PayoutCenterModal open', timeoutMs: 8000 }
    );

    // Ensure Withdrawals tab is active & freeze the pending withdrawal
    await cdp.clickByText('提现申请处理', '.n-modal .n-tabs-tab');
    await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const m = Array.from(document.querySelectorAll('.n-modal')).find((el) => (el.innerText || '').includes('结算与支付中心'));
        return Boolean(m && (m.innerText || '').includes('钱包测试员E2E') && (m.innerText || '').includes('¥40.00'));
      }`),
      { label: 'pending withdrawal visible in PayoutCenterModal', timeoutMs: 10000 }
    );

    const selectedAll = await cdp.clickByText('全选待处理', '.n-modal button');
    assert(Boolean(selectedAll), 'Failed to click 全选待处理 button in PayoutCenterModal');
    const frozeBatch = await cdp.clickByText('冻结选中提现为结算批次', '.n-modal button');
    assert(Boolean(frozeBatch), 'Failed to click 冻结选中提现为结算批次 button');

    createdBatch = await cdp.waitFor(
      async () => {
        const list = await apiJson('GET', '/api/v1/payout-batches');
        return (list || []).find((b) => String(b.status).toUpperCase() === 'LOCKED' && Number(b.totalAmount) >= 39.9) || null;
      },
      { label: 'LOCKED payout batch created from withdrawal', timeoutMs: 10000 }
    );

    // Verify SPI gateways discovery (MANUAL_OFFLINE + MOCK_SANDBOX + ALIPAY_SANDBOX)
    const gateways = await apiJson('GET', '/api/v1/payout-gateways');
    const gwIds = new Set((gateways || []).map((g) => g.gatewayId));
    assert(gwIds.has('MANUAL_OFFLINE') && gwIds.has('MOCK_SANDBOX'),
      `Missing expected SPI gateways: ${JSON.stringify([...gwIds])}`);

    // Verify CAMPUS_HR CSV export with UTF-8 BOM
    const hrCsv = await apiRaw('GET', `/api/v1/payout-batches/${encodeURIComponent(createdBatch.batchId)}/export.csv?template=CAMPUS_HR`);
    assert(hrCsv.status === 200, `CAMPUS_HR CSV HTTP ${hrCsv.status}`);
    assert(
      hrCsv.buffer.length >= 3 && hrCsv.buffer[0] === 0xef && hrCsv.buffer[1] === 0xbb && hrCsv.buffer[2] === 0xbf,
      'CAMPUS_HR CSV missing UTF-8 BOM (EF BB BF)'
    );
    assert(hrCsv.text.includes('林钱包E2E') && hrCsv.text.includes('40.00') && hrCsv.text.includes('西北工业大学计算机学院'),
      `CAMPUS_HR CSV missing expected fields: ${hrCsv.text.slice(0, 300)}`);

    // Verify ALIPAY_BATCH CSV export with UTF-8 BOM
    const alipayCsv = await apiRaw('GET', `/api/v1/payout-batches/${encodeURIComponent(createdBatch.batchId)}/export.csv?template=ALIPAY_BATCH`);
    assert(alipayCsv.status === 200, `ALIPAY_BATCH CSV HTTP ${alipayCsv.status}`);
    assert(
      alipayCsv.buffer.length >= 3 && alipayCsv.buffer[0] === 0xef && alipayCsv.buffer[1] === 0xbb && alipayCsv.buffer[2] === 0xbf,
      'ALIPAY_BATCH CSV missing UTF-8 BOM (EF BB BF)'
    );
    assert(alipayCsv.text.includes('out_biz_no') && alipayCsv.text.includes('林钱包E2E') && alipayCsv.text.includes('40.00'),
      `ALIPAY_BATCH CSV missing expected fields: ${alipayCsv.text.slice(0, 300)}`);

    return `batch=${createdBatch.batchId}, CAMPUS_HR=${hrCsv.buffer.length}B (BOM), ALIPAY_BATCH=${alipayCsv.buffer.length}B (BOM)`;
  });

  await runner.runCheck('Flow 6', '6.4', 'ADMIN approves & executes MOCK_SANDBOX batch (idempotent replay) + attaches receipt', async () => {
    assert(createdBatch?.batchId, 'Batch from step 6.3 required');

    // Approve batch via Dual-Approval UI modal with explicit single-admin confirmation token
    await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const m = Array.from(document.querySelectorAll('.n-modal')).find((el) => (el.innerText || '').includes('结算与支付中心'));
        return Boolean(m && (m.innerText || '').includes('双人复核审批'));
      }`),
      { label: '双人复核审批 button visible in PayoutCenterModal', timeoutMs: 8000 }
    );
    const clickedApprove = await cdp.clickByText('双人复核审批', '.n-modal button');
    assert(Boolean(clickedApprove), 'Failed to click 双人复核审批 button');

    await cdp.waitFor(
      async () => await cdp.callFn(`() => Array.from(document.querySelectorAll('.n-modal')).some((m) => (m.innerText || '').includes('结算批次双人复核审批'))`),
      { label: 'Dual-Approval confirmation sub-modal open', timeoutMs: 8000 }
    );

    const confirmToken = `CONFIRM_SINGLE_ADMIN:${createdBatch.batchId}`;
    const filledConfirm = await cdp.callFn(
      `(token) => {
        const modal = Array.from(document.querySelectorAll('.n-modal')).find((m) =>
          (m.innerText || '').includes('结算批次双人复核审批')
        );
        if (!modal) return false;
        const inputs = Array.from(modal.querySelectorAll('input.n-input__input-el'));
        const codeInput = inputs.find((i) => (i.placeholder || '').includes('CONFIRM-PAYOUT')) || inputs[0];
        if (!codeInput) return false;
        codeInput.focus();
        const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')?.set;
        if (setter) setter.call(codeInput, token);
        else codeInput.value = token;
        codeInput.dispatchEvent(new Event('input', { bubbles: true }));
        codeInput.dispatchEvent(new Event('change', { bubbles: true }));
        return true;
      }`,
      [confirmToken]
    );
    assert(filledConfirm, 'Failed to fill single-admin confirmation code in dual-approval sub-modal');
    await sleep(250);
    const confirmedApprove = await cdp.callFn(`() => {
      const modal = Array.from(document.querySelectorAll('.n-modal')).find((m) =>
        (m.innerText || '').includes('结算批次双人复核审批')
      );
      if (!modal) return false;
      const btn = Array.from(modal.querySelectorAll('button')).find((b) => (b.innerText || '').includes('确认审批通过'));
      if (!btn) return false;
      btn.click();
      return true;
    }`);
    assert(confirmedApprove, 'Failed to click 确认审批通过 button in dual-approval sub-modal');

    await cdp.waitFor(
      async () => {
        const b = await apiJson('GET', `/api/v1/payout-batches/${encodeURIComponent(createdBatch.batchId)}`);
        return b && String(b.status).toUpperCase() === 'APPROVED_FOR_PAYOUT';
      },
      { label: 'batch transitioned to APPROVED_FOR_PAYOUT', timeoutMs: 10000 }
    );

    // Execute via MOCK_SANDBOX SPI gateway and verify idempotent replay
    const idemKey = createdBatch.idempotencyKey || `IDEM-${createdBatch.batchId}`;
    const exec1 = await apiJson('POST', `/api/v1/payout-batches/${encodeURIComponent(createdBatch.batchId)}/execute`, {
      gatewayId: 'MOCK_SANDBOX',
      idempotencyKey: idemKey,
      executedBy: 'ADMIN',
      singleAdminConfirmToken: confirmToken,
      notes: 'E2E MOCK_SANDBOX disbursement',
    });
    assert(String(exec1.status).toUpperCase() === 'PAID', `Expected status=PAID, got ${exec1.status}`);
    assert(exec1.gatewayId === 'MOCK_SANDBOX', `Expected gatewayId=MOCK_SANDBOX, got ${exec1.gatewayId}`);
    assert(String(exec1.gatewayTxId || '').startsWith('SBX-TX-'), `Expected SBX-TX-* txId, got ${exec1.gatewayTxId}`);
    assert(exec1.idempotentReplay === false, 'First execution should have idempotentReplay=false');
    sandboxTxId = exec1.gatewayTxId;

    // Second execution with identical idempotencyKey MUST replay idempotently without double payout
    const exec2 = await apiJson('POST', `/api/v1/payout-batches/${encodeURIComponent(createdBatch.batchId)}/execute`, {
      gatewayId: 'MOCK_SANDBOX',
      idempotencyKey: idemKey,
      executedBy: 'ADMIN',
      singleAdminConfirmToken: confirmToken,
    });
    assert(exec2.idempotentReplay === true, 'Second execution must return idempotentReplay=true');
    assert(exec2.gatewayTxId === sandboxTxId, `Idempotent replay txId mismatch: ${exec2.gatewayTxId} vs ${sandboxTxId}`);
    assert(String(exec2.status).toUpperCase() === 'PAID', `Idempotent replay status expected PAID, got ${exec2.status}`);

    // Upload synthetic payment receipt PNG and attach to payout batch
    const receiptMedia = await apiJson('POST', '/api/v1/media/upload', {
      participantId: 'ADMIN',
      taskId: createdBatch.batchId,
      fileName: 'e2e_payout_receipt.png',
      contentType: 'image/png',
      dataBase64: makeSyntheticPng(260, 180, 9).toString('base64'),
      width: 260,
      height: 180,
      caption: 'E2E沙箱打款回执凭证',
    });
    receiptMediaId = receiptMedia.id;
    const withReceipt = await apiJson('POST', `/api/v1/payout-batches/${encodeURIComponent(createdBatch.batchId)}/receipt`, {
      receiptMediaId,
      uploadedBy: 'ADMIN',
      notes: 'E2E打款回执已上传',
    });
    assert(withReceipt.receiptMediaId === receiptMediaId && Boolean(withReceipt.receiptMediaUrl),
      `Receipt attachment missing on batch: ${JSON.stringify(withReceipt)}`);

    // Refresh Payout Center UI to verify TX ID & receipt button render cleanly
    await cdp.clickByText('刷新', '.n-modal button');
    await cdp.waitFor(
      async () => await cdp.callFn(
        `(tx) => {
          const m = Array.from(document.querySelectorAll('.n-modal')).find((el) => (el.innerText || '').includes('结算与支付中心'));
          return Boolean(m && (m.innerText || '').includes(tx) && (m.innerText || '').includes('查看凭证'));
        }`,
        [sandboxTxId]
      ),
      { label: 'PAID TX ID & 查看凭证 rendered in PayoutCenterModal', timeoutMs: 10000 }
    );
    await cdp.pressEscape();
    const imgAudit = await cdp.auditBrokenImages('Flow6:/ops-payout-paid');
    assert(imgAudit.broken === 0, `Broken images in PayoutCenterModal: ${imgAudit.broken}`);
    return `tx=${sandboxTxId}, idempotentReplay=true, receipt=${receiptMediaId}`;
  });

  await runner.runCheck('Flow 6', '6.5', 'Worker /worker Wallet reflects PAID status & payment receipt modal renders cleanly', async () => {
    const finalWallet = await apiJson('GET', `/api/v1/participants/${encodeURIComponent(walletWorker.id)}/wallet`);
    assert(Number(finalWallet.paidTotalCny || 0) >= 39.9,
      `Expected paidTotalCny >= 40, got ${finalWallet.paidTotalCny}`);
    assert(Number(finalWallet.availableBalanceCny || 0) <= 0.01,
      `Expected availableBalanceCny == 0 after payout, got ${finalWallet.availableBalanceCny}`);
    const paidWd = (finalWallet.withdrawals || []).find((w) => String(w.status).toUpperCase() === 'PAID');
    assert(Boolean(paidWd && paidWd.receiptMediaUrl),
      `Expected PAID withdrawal with receiptMediaUrl, got ${JSON.stringify(finalWallet.withdrawals)}`);

    await cdp.callFn(
      `(wid) => {
        localStorage.setItem('crowdos_worker_id', wid);
        return true;
      }`,
      [walletWorker.id]
    );
    await cdp.setViewport(390, 844, true);
    await cdp.goto(`${BASE_URL}/worker`, 'Flow6:/worker-wallet-paid', 2000);
    await cdp.clickByText('我的钱包', 'button[role="tab"], nav button');

    await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const txt = document.body.innerText || '';
        return txt.includes('已到账') && txt.includes('¥40.00') && txt.includes('查看打款回执');
      }`),
      { label: 'PAID status & 查看打款回执 visible in /worker Wallet', timeoutMs: 10000 }
    );

    const openedReceipt = await cdp.clickByText('查看打款回执', 'button');
    assert(Boolean(openedReceipt), 'Failed to click 查看打款回执 button in WorkerWalletPanel');

    const receiptImgOk = await cdp.waitFor(
      async () => await cdp.callFn(`() => {
        const modal = Array.from(document.querySelectorAll('.n-modal')).find((m) =>
          (m.innerText || '').includes('打款回执凭证')
        );
        if (!modal) return false;
        const img = modal.querySelector('img');
        return Boolean(img && img.complete && img.naturalWidth > 0);
      }`),
      { label: 'Payment receipt image loaded inside Worker receipt modal', timeoutMs: 10000 }
    );
    assert(receiptImgOk, 'Payment receipt image failed to load in worker modal');

    const imgAudit = await cdp.auditBrokenImages('Flow6:/worker-receipt-modal');
    assert(imgAudit.broken === 0, `Broken images in worker receipt modal: ${imgAudit.broken}`);
    await cdp.pressEscape();
    return `paidTotal=¥${finalWallet.paidTotalCny.toFixed(2)}, receipt=${receiptMediaId} visible in /worker UI`;
  });
}

// ============================================================================
// Reporting & Main Entrypoint
// ============================================================================
function buildMarkdownReport(summary) {
  const lines = [
    '# CrowdOS Real Browser Full-Flow E2E Regression Report',
    '',
    `- **Target URL**: \`${summary.baseUrl}\``,
    `- **Timestamp**: ${summary.finishedAt}`,
    `- **Duration**: ${(summary.durationMs / 1000).toFixed(2)}s`,
    `- **Overall Status**: **${summary.overallPassed ? 'PASS' : 'FAIL'}** (${summary.passedChecks}/${summary.totalChecks} checks passed)`,
    '',
    '## Error Gates',
    '',
    '| Gate | Count | Limit | Status |',
    '| --- | ---: | ---: | --- |',
    `| pageErrors | ${summary.gates.pageErrors.length} | 0 | ${summary.gates.pageErrors.length === 0 ? 'PASS' : 'FAIL'} |`,
    `| consoleErrors | ${summary.gates.consoleErrors.length} | 0 | ${summary.gates.consoleErrors.length === 0 ? 'PASS' : 'FAIL'} |`,
    `| localHttpErrors (status >= 400) | ${summary.gates.localHttpErrors.length} | 0 | ${summary.gates.localHttpErrors.length === 0 ? 'PASS' : 'FAIL'} |`,
    `| brokenImages | ${summary.gates.brokenImages.length} | 0 | ${summary.gates.brokenImages.length === 0 ? 'PASS' : 'FAIL'} |`,
    '',
    `> Ignored benign external map tile CDN failures: console=${summary.gates.ignoredExternalTileErrors}, tileImgs=${summary.gates.ignoredExternalTileImages}`,
    '',
    '## Flow Check Results',
    '',
    '| Flow | Check | Name | Status | Time (ms) | Detail |',
    '| --- | --- | --- | --- | ---: | --- |',
  ];

  for (const r of summary.checks) {
    const safeDetail = String(r.detail || '')
      .replace(/\\/g, '\\\\')
      .replace(/\|/g, '\\|')
      .replace(/\r?\n/g, ' ');
    lines.push(`| ${r.flow} | ${r.id} | ${r.name} | **${r.status}** | ${r.durationMs} | ${safeDetail} |`);
  }

  if (summary.gates.pageErrors.length > 0) {
    lines.push('', '### Page Errors', '', '```json', JSON.stringify(summary.gates.pageErrors, null, 2), '```');
  }
  if (summary.gates.consoleErrors.length > 0) {
    lines.push('', '### Console Errors', '', '```json', JSON.stringify(summary.gates.consoleErrors, null, 2), '```');
  }
  if (summary.gates.localHttpErrors.length > 0) {
    lines.push('', '### Local HTTP Errors', '', '```json', JSON.stringify(summary.gates.localHttpErrors, null, 2), '```');
  }
  if (summary.gates.brokenImages.length > 0) {
    lines.push('', '### Broken Images', '', '```json', JSON.stringify(summary.gates.brokenImages, null, 2), '```');
  }
  lines.push('');
  return lines.join('\n');
}

function printSummaryTable(summary) {
  console.log('\n================================================================================');
  console.log('CrowdOS Real Browser E2E Regression Summary');
  console.log('================================================================================');
  console.log(`Target: ${summary.baseUrl} | Duration: ${(summary.durationMs / 1000).toFixed(2)}s`);
  console.log('--------------------------------------------------------------------------------');
  console.log('ID   | Status | Time   | Check');
  console.log('--------------------------------------------------------------------------------');
  for (const r of summary.checks) {
    const idCol = String(r.id).padEnd(4);
    const stCol = String(r.status).padEnd(6);
    const msCol = `${r.durationMs}ms`.padStart(6);
    console.log(`${idCol} | ${stCol} | ${msCol} | ${r.name}`);
  }
  console.log('--------------------------------------------------------------------------------');
  console.log(
    `Error Gates: pageErrors=${summary.gates.pageErrors.length}, consoleErrors=${summary.gates.consoleErrors.length}, localHttpErrors=${summary.gates.localHttpErrors.length}, brokenImages=${summary.gates.brokenImages.length}`
  );
  console.log(
    `Checks: ${summary.passedChecks}/${summary.totalChecks} PASSED | OVERALL: ${summary.overallPassed ? 'PASS' : 'FAIL'}`
  );
  console.log('================================================================================\n');
}

async function resolvePageWsUrl() {
  const res = await fetch(`${CDP_HTTP}/json/list`);
  if (!res.ok) {
    throw new Error(`Failed to list CDP targets from ${CDP_HTTP}/json/list: HTTP ${res.status}`);
  }
  const targets = await res.json();
  const pageTarget =
    targets.find((t) => t.type === 'page' && t.webSocketDebuggerUrl) ||
    targets.find((t) => t.webSocketDebuggerUrl);
  if (!pageTarget?.webSocketDebuggerUrl) {
    throw new Error(`No inspectable CDP page target found at ${CDP_HTTP}`);
  }
  return pageTarget.webSocketDebuggerUrl;
}

async function main() {
  console.log(`Starting CrowdOS Real Browser E2E Suite against ${BASE_URL} (CDP: ${CDP_HTTP})`);

  // Verify server health before attaching browser
  const health = await apiJson('GET', '/api/v1/system/health');
  assert(health && String(health.status || '').toUpperCase() === 'UP',
    `Server health check failed: ${JSON.stringify(health)}`);

  const wsUrl = await resolvePageWsUrl();
  const cdp = new CDPClient(wsUrl);
  const runner = new SuiteRunner();

  await cdp.connect();
  await cdp.enableDomains();

  try {
    await runFlow1FieldOps(cdp, runner);
    await runFlow2MobileWorker(cdp, runner);
    await runFlow3ResearchLab(cdp, runner);
    await runFlow4CrowdBot(cdp, runner);
    await runFlow5GovernanceRbac(cdp, runner);
    await runFlow6PayoutWallet(cdp, runner);
  } finally {
    cdp.close();
  }

  const passedChecks = runner.results.filter((r) => r.status === 'PASS').length;
  const failedChecks = runner.results.length - passedChecks;
  const gatesClean =
    cdp.pageErrors.length === 0 &&
    cdp.consoleErrors.length === 0 &&
    cdp.localHttpErrors.length === 0 &&
    cdp.brokenImages.length === 0;
  const overallPassed = failedChecks === 0 && gatesClean;

  const summary = {
    baseUrl: BASE_URL,
    cdpHttp: CDP_HTTP,
    startedAt: new Date(runner.startedAt).toISOString(),
    finishedAt: new Date().toISOString(),
    durationMs: Date.now() - runner.startedAt,
    totalChecks: runner.results.length,
    passedChecks,
    failedChecks,
    overallPassed,
    gates: {
      pageErrors: cdp.pageErrors,
      consoleErrors: cdp.consoleErrors,
      localHttpErrors: cdp.localHttpErrors,
      brokenImages: cdp.brokenImages,
      ignoredExternalTileErrors: cdp.ignoredExternalTileErrors,
      ignoredExternalTileImages: cdp.ignoredExternalTileImages,
    },
    checks: runner.results,
  };

  printSummaryTable(summary);

  if (OUT_DIR) {
    fs.mkdirSync(OUT_DIR, { recursive: true });
    const jsonPath = path.join(OUT_DIR, 'e2e_report.json');
    const mdPath = path.join(OUT_DIR, 'e2e_report.md');
    fs.writeFileSync(jsonPath, `${JSON.stringify(summary, null, 2)}\n`, 'utf8');
    fs.writeFileSync(mdPath, buildMarkdownReport(summary), 'utf8');
    console.log(`Reports written to ${jsonPath} and ${mdPath}`);
  }

  if (!overallPassed) {
    if (!gatesClean) {
      console.error('ERROR GATE VIOLATION:', JSON.stringify(summary.gates, null, 2));
    }
    process.exit(1);
  }
}

main().catch((err) => {
  console.error('FATAL E2E SUITE ERROR:', err);
  process.exit(1);
});
