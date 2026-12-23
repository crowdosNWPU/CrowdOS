'use strict';

(function () {
    const STORAGE_KEY_ID = 'crowdos_worker_id';
    const STORAGE_KEY_THEME = 'crowdos_theme';
    const STORAGE_KEY_PASSCODE = 'crowdos_passcode';
    const GPS_THROTTLE_MS = 3000;
    const PHOTO_MAX_DIMENSION = 800;
    const PHOTO_TARGET_BYTES = 220 * 1024;
    const PHOTO_CEILING_BYTES = 480 * 1024;

    const NWPU_LANDMARKS = [
        { name: '图书馆', x: 50, y: 52 },
        { name: '启真楼', x: 32, y: 34 },
        { name: '翱翔馆', x: 74, y: 28 },
        { name: '南山艺堂', x: 24, y: 72 },
        { name: '云天苑', x: 78, y: 76 }
    ];

    const CATEGORY_QUICK_LABELS = ['正常', '安静', '拥堵', '嘈杂', '晴朗', '异常'];

    const SENSOR_SIM_RANGES = {
        noise_db: { min: 44, max: 76, unit: 'dB' },
        pm25: { min: 18, max: 85, unit: 'μg/m³' },
        temperature: { min: 16, max: 31, unit: '°C' },
        light_lux: { min: 180, max: 950, unit: 'Lux' }
    };

    const SSE_EVENTS = [
        'connected',
        'crowdos-event',
        'event',
        'TASKS_DISPATCHED',
        'SUBMISSION_RECEIVED',
        'TRO_EVALUATED',
        'REWARDS_SETTLED',
        'PARTICIPANT_UPDATED',
        'PARTICIPANT_RECHARGED',
        'PRIVACY_CONFIG_UPDATED',
        'MEDIA_UPLOADED',
        'TRAJECTORY_UPDATED',
        'HYBRID_STEP',
        'PRESET_LOADED',
        'SYSTEM_RESET'
    ];

    const NODE_TYPE_META = {
        HUMAN: {
            label: '行人',
            icon: '🚶',
            badgeCls: 'badge-info',
            hint: '行人：默认续航 60 · 速度 15 · 感知半径 12 · 载重 2 kg',
            defaults: { maxRange: 60, speed: 15, sensingRadius: 12 }
        },
        UAV: {
            label: '无人机',
            icon: '🚁',
            badgeCls: 'badge-uav',
            hint: '无人机：默认续航 140 · 速度 40 · 广域感知 28 · 载重 5 kg',
            defaults: { maxRange: 140, speed: 40, sensingRadius: 28 }
        },
        VEHICLE: {
            label: '车载终端',
            icon: '🚗',
            badgeCls: 'badge-vehicle',
            hint: '车载终端：默认续航 250 · 速度 30 · 感知半径 20 · 大载重 50 kg',
            defaults: { maxRange: 250, speed: 30, sensingRadius: 20 }
        }
    };

    const state = {
        theme: 'dark',
        passcode: '',
        passcodeFromUrl: false,
        authEnabled: false,
        authAuthenticated: true,
        authHeaderName: 'X-CrowdOS-Passcode',
        authQueryParamName: 'passcode',
        workspaceBootstrapped: false,
        workerId: null,
        participant: null,
        nodeType: 'HUMAN',
        privacyConfig: null,
        assignedTasks: [],
        recentSubmissions: [],
        workerMedia: [],
        pendingPhotos: new Map(),
        draftInputs: new Map(),
        trajectoryPoints: [],
        trajectoryTotalPoints: 0,
        gpsTracking: false,
        gpsWatchId: null,
        lastGpsSendAt: 0,
        gpsPostInFlight: false,
        gpsAnchor: null,
        simWalkTargetIdx: 0,
        editingProfile: true,
        posX: 48.0,
        posY: 50.0,
        sse: null,
        sseRetryTimer: null,
        sseRetryDelay: 1500,
        refreshTimer: null,
        trajRefreshTimer: null
    };

    function normalizeNodeType(nt) {
        const s = String(nt || 'HUMAN').trim().toUpperCase();
        if (s === 'UAV' || s === 'DRONE') return 'UAV';
        if (s === 'VEHICLE' || s === 'CAR' || s === 'UGV') return 'VEHICLE';
        return 'HUMAN';
    }

    function getNodeTypeMeta(nt) {
        return NODE_TYPE_META[normalizeNodeType(nt)] || NODE_TYPE_META.HUMAN;
    }

    function getMyBattery() {
        const p = state.participant;
        if (!p || p.batteryLevel == null || Number.isNaN(Number(p.batteryLevel))) {
            return 100;
        }
        return Math.max(0, Math.min(100, Number(p.batteryLevel)));
    }

    function getBatteryClass(pct) {
        if (pct > 50) return 'batt-high';
        if (pct >= 20) return 'batt-mid';
        return 'batt-low';
    }

    function getMyPerturbedCoords() {
        if (!state.privacyConfig || !state.privacyConfig.enabled) {
            return null;
        }
        const p = state.participant;
        if (p && p.perturbedX != null && p.perturbedY != null && Number.isFinite(Number(p.perturbedX)) && Number.isFinite(Number(p.perturbedY))) {
            const px = Number(p.perturbedX);
            const py = Number(p.perturbedY);
            const dist = p.perturbationDistance != null && Number.isFinite(Number(p.perturbationDistance))
                ? Number(p.perturbationDistance)
                : Math.hypot(px - Number(p.x || state.posX), py - Number(p.y || state.posY));
            return { px, py, dist };
        }
        if (state.workerId && Array.isArray(state.privacyConfig.overlays)) {
            const ov = state.privacyConfig.overlays.find((o) => o && o.participantId === state.workerId);
            if (ov && ov.perturbedX != null && ov.perturbedY != null) {
                const px = Number(ov.perturbedX);
                const py = Number(ov.perturbedY);
                const dist = ov.perturbationDistance != null && Number.isFinite(Number(ov.perturbationDistance))
                    ? Number(ov.perturbationDistance)
                    : Math.hypot(px - Number(ov.trueX != null ? ov.trueX : state.posX), py - Number(ov.trueY != null ? ov.trueY : state.posY));
                return { px, py, dist };
            }
        }
        return null;
    }

    const $ = (id) => document.getElementById(id);

    function escapeHtml(str) {
        if (str === null || str === undefined) return '';
        return String(str)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#39;');
    }

    function fmtNum(v, d) {
        if (v === null || v === undefined || Number.isNaN(Number(v))) return '—';
        return Number(v).toFixed(d === undefined ? 2 : d);
    }

    function fmtTime(ts) {
        if (!ts) return '--:--:--';
        const dt = new Date(ts);
        const p = (n) => String(n).padStart(2, '0');
        return p(dt.getHours()) + ':' + p(dt.getMinutes()) + ':' + p(dt.getSeconds());
    }

    function showToast(msg, type) {
        const box = $('wToastContainer');
        if (!box) return;
        const el = document.createElement('div');
        el.className = 'toast ' + (type || 'info');
        el.textContent = msg;
        box.appendChild(el);
        setTimeout(() => {
            el.style.opacity = '0';
            el.style.transition = 'opacity 200ms ease';
            setTimeout(() => el.remove(), 220);
        }, 3200);
    }

    function withPasscodeUrl(url) {
        if (!url) return '';
        const str = String(url);
        if (!state.passcode) return str;
        const paramName = state.authQueryParamName || 'passcode';
        const encoded = encodeURIComponent(state.passcode);
        const regex = new RegExp('([?&])' + paramName.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '=');
        if (regex.test(str)) return str;
        return str + (str.indexOf('?') >= 0 ? '&' : '?') + encodeURIComponent(paramName) + '=' + encoded;
    }

    function safeMediaUrl(rawUrl, fallbackId) {
        let u = rawUrl ? String(rawUrl) : '';
        if (!u && fallbackId) {
            u = '/api/v1/media/' + encodeURIComponent(String(fallbackId));
        }
        if (!u) return '';
        if (u.startsWith('/api/v1/media/') || u.startsWith('data:image/')) {
            return u.startsWith('/api/v1/media/') ? withPasscodeUrl(u) : u;
        }
        return '';
    }

    function capturePasscodeFromUrl() {
        try {
            const params = new URLSearchParams(window.location.search || '');
            const urlCode = params.get('passcode');
            if (urlCode && urlCode.trim()) {
                const code = urlCode.trim();
                state.passcode = code;
                state.passcodeFromUrl = true;
                try { sessionStorage.setItem(STORAGE_KEY_PASSCODE, code); } catch (_se) { /* ignore */ }
                params.delete('passcode');
                const qs = params.toString();
                const cleanUrl = window.location.pathname + (qs ? ('?' + qs) : '') + (window.location.hash || '');
                if (window.history && typeof window.history.replaceState === 'function') {
                    window.history.replaceState(null, '', cleanUrl);
                }
                return;
            }
        } catch (_e) { /* ignore */ }

        try {
            const saved = sessionStorage.getItem(STORAGE_KEY_PASSCODE);
            if (saved && saved.trim()) {
                state.passcode = saved.trim();
            }
        } catch (_e) { /* ignore */ }
    }

    function updateAuthPill() {
        const pill = $('wAuthPill');
        if (!pill) return;
        if (state.authEnabled && state.authAuthenticated) {
            pill.classList.remove('hidden');
            pill.textContent = '🔓 已解锁';
        } else {
            pill.classList.add('hidden');
        }
    }

    function showAuthModal(errMsg) {
        const backdrop = $('workerAuthModalBackdrop');
        const errBox = $('workerAuthError');
        const input = $('workerPasscodeInput');
        if (!backdrop) return;
        if (errBox) {
            if (errMsg) {
                errBox.textContent = errMsg;
                errBox.classList.remove('hidden');
            } else {
                errBox.textContent = '';
                errBox.classList.add('hidden');
            }
        }
        backdrop.classList.remove('hidden');
        if (input) {
            setTimeout(() => {
                try { input.focus(); } catch (_e) { /* ignore */ }
            }, 60);
        }
    }

    function hideAuthModal() {
        const backdrop = $('workerAuthModalBackdrop');
        const errBox = $('workerAuthError');
        if (backdrop) backdrop.classList.add('hidden');
        if (errBox) {
            errBox.textContent = '';
            errBox.classList.add('hidden');
        }
    }

    async function checkAuthStatus(candidatePasscode) {
        const testCode = candidatePasscode !== undefined ? String(candidatePasscode || '').trim() : state.passcode;
        const headers = {};
        if (testCode) {
            headers[state.authHeaderName || 'X-CrowdOS-Passcode'] = testCode;
        }
        try {
            const status = await apiFetch('/api/v1/auth/status', {
                headers: headers,
                skipAuthRedirect: true
            });
            state.authEnabled = Boolean(status && status.enabled);
            state.authAuthenticated = !state.authEnabled || Boolean(status && status.authenticated);
            if (status && status.headerName) state.authHeaderName = status.headerName;
            if (status && status.queryParamName) state.authQueryParamName = status.queryParamName;

            if (state.authEnabled && state.authAuthenticated && testCode) {
                state.passcode = testCode;
                try { sessionStorage.setItem(STORAGE_KEY_PASSCODE, testCode); } catch (_se) { /* ignore */ }
            }
            updateAuthPill();
            return status;
        } catch (err) {
            if (candidatePasscode !== undefined) {
                return { enabled: true, authenticated: false, networkError: err && err.message ? err.message : '网络请求失败' };
            }
            // If endpoint unavailable (legacy server), keep unlocked
            state.authEnabled = false;
            state.authAuthenticated = true;
            updateAuthPill();
            return { enabled: false, authenticated: true };
        }
    }

    function closeSseConnection() {
        if (state.sse) {
            try { state.sse.close(); } catch (_e) { /* ignore */ }
            state.sse = null;
        }
        if (state.sseRetryTimer) {
            clearTimeout(state.sseRetryTimer);
            state.sseRetryTimer = null;
        }
    }

    async function apiFetch(url, options) {
        const opts = Object.assign({}, options || {});
        const skipAuthRedirect = Boolean(opts.skipAuthRedirect);
        delete opts.skipAuthRedirect;
        opts.headers = Object.assign({}, opts.headers || {});
        const headerName = state.authHeaderName || 'X-CrowdOS-Passcode';
        if (state.passcode && !opts.headers[headerName]) {
            opts.headers[headerName] = state.passcode;
        }
        if (opts.body && typeof opts.body === 'object') {
            opts.headers['Content-Type'] = 'application/json';
            opts.body = JSON.stringify(opts.body);
        }
        const res = await fetch(url, opts);
        const text = await res.text();
        let json = null;
        if (text) {
            try {
                json = JSON.parse(text);
            } catch (_e) {
                json = { raw: text };
            }
        }
        if (res.status === 401 && !skipAuthRedirect) {
            state.authEnabled = true;
            state.authAuthenticated = false;
            state.passcode = '';
            try { sessionStorage.removeItem(STORAGE_KEY_PASSCODE); } catch (_se) { /* ignore */ }
            updateAuthPill();
            closeSseConnection();
            showAuthModal('访问口令未提供或已失效，请重新输入外场访问口令');
        }
        if (!res.ok) {
            const err = new Error((json && (json.message || json.error)) || ('HTTP ' + res.status));
            err.status = res.status;
            throw err;
        }
        return json;
    }

    /* ================= Theme ================= */
    function applyTheme(theme) {
        state.theme = theme;
        document.documentElement.setAttribute('data-theme', theme);
        localStorage.setItem(STORAGE_KEY_THEME, theme);
        const btn = $('wThemeToggle');
        if (btn) btn.textContent = theme === 'dark' ? '☀️' : '🌙';
        drawMiniMap();
    }

    /* ================= Mini 0-100 Location Canvas ================= */
    function drawMiniMap() {
        const canvas = $('miniLocationCanvas');
        if (!canvas) return;
        const rect = canvas.getBoundingClientRect();
        const w = Math.max(240, Math.round(rect.width || 440));
        const h = Math.max(170, Math.round(rect.height || 195));
        const dpr = Math.min(window.devicePixelRatio || 1, 2);
        if (canvas.width !== w * dpr || canvas.height !== h * dpr) {
            canvas.width = w * dpr;
            canvas.height = h * dpr;
        }

        const ctx = canvas.getContext('2d');
        ctx.save();
        ctx.scale(dpr, dpr);

        const isDark = state.theme === 'dark';
        ctx.fillStyle = isDark ? '#09101f' : '#f8fbff';
        ctx.fillRect(0, 0, w, h);

        const pad = 20;
        const bw = w - pad * 2;
        const bh = h - pad * 2;

        // Grid
        ctx.strokeStyle = isDark ? 'rgba(148,163,184,0.14)' : 'rgba(15,23,42,0.09)';
        ctx.lineWidth = 1;
        for (let i = 0; i <= 5; i++) {
            const gx = pad + (bw * i) / 5;
            const gy = pad + (bh * i) / 5;
            ctx.beginPath();
            ctx.moveTo(gx, pad);
            ctx.lineTo(gx, pad + bh);
            ctx.stroke();
            ctx.beginPath();
            ctx.moveTo(pad, gy);
            ctx.lineTo(pad + bw, gy);
            ctx.stroke();
        }
        ctx.strokeStyle = isDark ? 'rgba(56,189,248,0.4)' : 'rgba(2,132,199,0.4)';
        ctx.strokeRect(pad, pad, bw, bh);

        const toPx = (wx, wy) => ({
            sx: pad + (wx / 100) * bw,
            sy: pad + ((100 - wy) / 100) * bh
        });

        // Landmarks
        NWPU_LANDMARKS.forEach((lm) => {
            const pt = toPx(lm.x, lm.y);
            ctx.fillStyle = isDark ? 'rgba(148,163,184,0.65)' : 'rgba(71,85,105,0.7)';
            ctx.beginPath();
            ctx.arc(pt.sx, pt.sy, 3, 0, Math.PI * 2);
            ctx.fill();
            ctx.font = '10.5px "PingFang SC", "Microsoft YaHei", sans-serif';
            ctx.fillText(lm.name, pt.sx + 5, pt.sy + 3);
        });

        // Worker's own recorded trajectory polyline
        if (Array.isArray(state.trajectoryPoints) && state.trajectoryPoints.length > 0) {
            const pts = state.trajectoryPoints;
            ctx.save();
            if (pts.length >= 2) {
                ctx.beginPath();
                pts.forEach((p, idx) => {
                    const px = toPx(Number(p.x || 0), Number(p.y || 0));
                    if (idx === 0) ctx.moveTo(px.sx, px.sy);
                    else ctx.lineTo(px.sx, px.sy);
                });
                ctx.strokeStyle = isDark ? 'rgba(56, 189, 248, 0.85)' : 'rgba(2, 132, 199, 0.85)';
                ctx.lineWidth = 2.4;
                ctx.lineCap = 'round';
                ctx.lineJoin = 'round';
                ctx.stroke();

                // Start point marker
                const startPx = toPx(Number(pts[0].x || 0), Number(pts[0].y || 0));
                ctx.beginPath();
                ctx.arc(startPx.sx, startPx.sy, 4, 0, Math.PI * 2);
                ctx.fillStyle = '#34d399';
                ctx.fill();
                ctx.strokeStyle = '#ffffff';
                ctx.lineWidth = 1.2;
                ctx.stroke();
            }

            pts.forEach((p, idx) => {
                const px = toPx(Number(p.x || 0), Number(p.y || 0));
                const alpha = pts.length === 1 ? 0.9 : (0.28 + 0.65 * (idx / (pts.length - 1)));
                ctx.beginPath();
                ctx.arc(px.sx, px.sy, idx === pts.length - 1 ? 3.5 : 2.3, 0, Math.PI * 2);
                ctx.fillStyle = isDark
                    ? ('rgba(56, 189, 248, ' + alpha.toFixed(2) + ')')
                    : ('rgba(2, 132, 199, ' + alpha.toFixed(2) + ')');
                ctx.fill();
            });
            ctx.restore();
        }

        // Worker pin (and Geo-DP perturbed preview if enabled)
        const pin = toPx(state.posX, state.posY);
        const pert = getMyPerturbedCoords();
        if (pert) {
            const ppt = toPx(pert.px, pert.py);
            ctx.save();
            ctx.strokeStyle = '#a855f7';
            ctx.lineWidth = 1.8;
            ctx.setLineDash([4, 3]);
            ctx.beginPath();
            ctx.moveTo(pin.sx, pin.sy);
            ctx.lineTo(ppt.sx, ppt.sy);
            ctx.stroke();
            ctx.setLineDash([]);

            ctx.beginPath();
            ctx.arc(ppt.sx, ppt.sy, 11, 0, Math.PI * 2);
            ctx.fillStyle = 'rgba(168, 85, 247, 0.22)';
            ctx.fill();
            ctx.strokeStyle = '#c084fc';
            ctx.lineWidth = 1.5;
            ctx.stroke();

            ctx.beginPath();
            ctx.arc(ppt.sx, ppt.sy, 4.5, 0, Math.PI * 2);
            ctx.fillStyle = '#a855f7';
            ctx.fill();

            ctx.fillStyle = isDark ? '#d8b4fe' : '#6b21a8';
            ctx.font = '600 10px Consolas, monospace';
            ctx.fillText('Δd=' + fmtNum(pert.dist, 1), Math.min(w - 64, ppt.sx + 10), Math.max(15, ppt.sy - 6));
            ctx.restore();
        }

        ctx.beginPath();
        ctx.arc(pin.sx, pin.sy, 12, 0, Math.PI * 2);
        ctx.fillStyle = 'rgba(251, 191, 36, 0.25)';
        ctx.fill();
        ctx.strokeStyle = '#fbbf24';
        ctx.lineWidth = 2;
        ctx.stroke();

        ctx.beginPath();
        ctx.arc(pin.sx, pin.sy, 5.5, 0, Math.PI * 2);
        ctx.fillStyle = '#fbbf24';
        ctx.fill();
        ctx.strokeStyle = '#ffffff';
        ctx.lineWidth = 1.5;
        ctx.stroke();

        ctx.fillStyle = isDark ? '#fde68a' : '#b45309';
        ctx.font = '600 11px Consolas, monospace';
        ctx.fillText('(' + state.posX.toFixed(1) + ', ' + state.posY.toFixed(1) + ')', Math.min(w - 92, pin.sx + 12), Math.max(16, pin.sy - 8));

        ctx.restore();
    }

    function setSelectedCoords(x, y) {
        state.posX = Math.max(0, Math.min(100, Math.round(x * 10) / 10));
        state.posY = Math.max(0, Math.min(100, Math.round(y * 10) / 10));
        if ($('wPosX')) $('wPosX').value = state.posX.toFixed(1);
        if ($('wPosY')) $('wPosY').value = state.posY.toFixed(1);
        renderPrivacyPreview();
        drawMiniMap();
    }

    function initMiniMapEvents() {
        const canvas = $('miniLocationCanvas');
        if (!canvas) return;

        const pickFromClient = (clientX, clientY) => {
            if (state.participant && !state.editingProfile) {
                showToast('如需手动修改位置，请点击「📍 修改位置或技能」或使用下方连续轨迹上报', 'info');
                return;
            }
            const rect = canvas.getBoundingClientRect();
            const pad = 20;
            const bw = Math.max(10, rect.width - pad * 2);
            const bh = Math.max(10, rect.height - pad * 2);
            const rx = (clientX - rect.left - pad) / bw;
            const ry = 1 - (clientY - rect.top - pad) / bh;
            setSelectedCoords(rx * 100, ry * 100);
        };

        canvas.addEventListener('click', (e) => pickFromClient(e.clientX, e.clientY));
        canvas.addEventListener('touchstart', (e) => {
            if (e.touches && e.touches[0]) {
                pickFromClient(e.touches[0].clientX, e.touches[0].clientY);
            }
        }, { passive: true });
    }

    /* ================= Geolocation Mapping & Continuous Trajectory ================= */
    function gpsToCampusCoords(lat, lng) {
        let wx, wy;
        if (lat >= 34.01 && lat <= 34.06 && lng >= 108.73 && lng <= 108.80) {
            wx = ((lng - 108.756) / (108.774 - 108.756)) * 100;
            wy = ((lat - 34.025) / (34.039 - 34.025)) * 100;
        } else if (lat >= 34.22 && lat <= 34.27 && lng >= 108.88 && lng <= 108.94) {
            wx = ((lng - 108.906) / (108.918 - 108.906)) * 100;
            wy = ((lat - 34.238) / (34.248 - 34.238)) * 100;
        } else {
            // Smooth local-anchor projection so arbitrary real GPS tracks draw smoothly on 0-100 canvas
            if (!state.gpsAnchor) {
                state.gpsAnchor = {
                    lat: lat,
                    lng: lng,
                    x: Math.max(15, Math.min(85, state.posX || 50)),
                    y: Math.max(15, Math.min(85, state.posY || 50))
                };
            }
            wx = state.gpsAnchor.x + (lng - state.gpsAnchor.lng) * 8000;
            wy = state.gpsAnchor.y + (lat - state.gpsAnchor.lat) * 9500;
        }
        return {
            x: Math.max(0, Math.min(100, Math.round(wx * 100) / 100)),
            y: Math.max(0, Math.min(100, Math.round(wy * 100) / 100))
        };
    }

    function campusCoordsToGps(x, y) {
        const cx = Math.max(0, Math.min(100, Number(x || 0)));
        const cy = Math.max(0, Math.min(100, Number(y || 0)));
        return {
            lat: Number((34.025 + (cy / 100) * (34.039 - 34.025)).toFixed(6)),
            lng: Number((108.756 + (cx / 100) * (108.774 - 108.756)).toFixed(6))
        };
    }

    function updateHttpsGpsHint() {
        const box = $('wHttpsGpsHint');
        if (!box) return;
        const needsHttpsHint = !window.isSecureContext && window.location.hostname !== 'localhost';
        box.classList.toggle('hidden', !needsHttpsHint);
    }

    function renderTrajectoryPanel() {
        const badge = $('wTrajCountBadge');
        const info = $('wTrajLastInfo');
        const btn = $('btnToggleGpsTrack');
        const count = Math.max(state.trajectoryTotalPoints || 0, state.trajectoryPoints.length);

        if (badge) {
            badge.textContent = count + ' 点';
            badge.className = 'badge mono ' + (state.gpsTracking ? 'badge-success' : (count > 0 ? 'badge-info' : 'badge-neutral'));
        }
        if (btn) {
            if (state.gpsTracking) {
                btn.textContent = '停止 GPS 上报';
                btn.classList.remove('btn-primary');
                btn.classList.add('btn-danger-active');
            } else {
                btn.textContent = '开始连续 GPS 上报';
                btn.classList.remove('btn-danger-active');
                btn.classList.add('btn-primary');
            }
        }
        if (info) {
            if (state.trajectoryPoints.length > 0) {
                const last = state.trajectoryPoints[state.trajectoryPoints.length - 1];
                const srcLabel = String(last.source || 'GPS').toUpperCase() === 'SIMULATED' ? '🚶 模拟漫步' : '🛰 GPS';
                const gpsText = (last.lat != null && last.lng != null)
                    ? (' · WGS84 (' + Number(last.lat).toFixed(5) + ', ' + Number(last.lng).toFixed(5) + ')')
                    : '';
                const accText = last.accuracy != null ? (' · ±' + fmtNum(last.accuracy, 0) + 'm') : '';
                info.textContent = srcLabel + ' · 坐标 (' + fmtNum(last.x, 1) + ', ' + fmtNum(last.y, 1) + ')' + gpsText + accText + ' · ' + fmtTime(last.timestamp);
            } else if (state.gpsTracking) {
                info.textContent = '🛰 正在持续监听手机 GPS 位置，等待首个定位点上报...';
            } else {
                info.textContent = '上线后可开启真机连续 GPS 上报（≥3秒节流），或点击模拟漫步在上方地图实时绘制个人轨迹。';
            }
        }
    }

    async function loadWorkerTrajectory() {
        if (!state.workerId) {
            state.trajectoryPoints = [];
            state.trajectoryTotalPoints = 0;
            renderTrajectoryPanel();
            drawMiniMap();
            return;
        }
        try {
            const resp = await apiFetch('/api/v1/participants/' + encodeURIComponent(state.workerId) + '/trajectory?limit=200');
            state.trajectoryPoints = Array.isArray(resp.points) ? resp.points : [];
            state.trajectoryTotalPoints = resp.pointCount != null ? Number(resp.pointCount) : state.trajectoryPoints.length;
            renderTrajectoryPanel();
            drawMiniMap();
        } catch (_err) {
            // Keep existing points on transient failure
        }
    }

    function scheduleTrajectoryRefresh() {
        if (state.trajRefreshTimer) clearTimeout(state.trajRefreshTimer);
        state.trajRefreshTimer = setTimeout(() => {
            loadWorkerTrajectory();
        }, 300);
    }

    async function postTrajectoryPoint(pointBody) {
        if (!state.workerId) {
            showToast('请先在上方确认上线，再上报轨迹', 'warn');
            return null;
        }
        const resp = await apiFetch('/api/v1/participants/' + encodeURIComponent(state.workerId) + '/trajectory', {
            method: 'POST',
            body: pointBody
        });
        if (resp && resp.point) {
            state.trajectoryPoints.push(resp.point);
            if (state.trajectoryPoints.length > 200) {
                state.trajectoryPoints = state.trajectoryPoints.slice(state.trajectoryPoints.length - 200);
            }
            state.trajectoryTotalPoints = resp.totalPoints != null ? Number(resp.totalPoints) : state.trajectoryPoints.length;
        }
        if (resp && resp.participant) {
            state.participant = resp.participant;
            state.posX = Number(resp.participant.x != null ? resp.participant.x : state.posX);
            state.posY = Number(resp.participant.y != null ? resp.participant.y : state.posY);
            if ($('wPosX')) $('wPosX').value = state.posX.toFixed(1);
            if ($('wPosY')) $('wPosY').value = state.posY.toFixed(1);
            renderProfileView();
        }
        renderTrajectoryPanel();
        drawMiniMap();
        return resp;
    }

    function stopGpsTracking(silent) {
        if (state.gpsWatchId !== null && navigator.geolocation) {
            try { navigator.geolocation.clearWatch(state.gpsWatchId); } catch (_e) { /* ignore */ }
        }
        state.gpsWatchId = null;
        const wasTracking = state.gpsTracking;
        state.gpsTracking = false;
        state.gpsPostInFlight = false;
        renderTrajectoryPanel();
        if (wasTracking && !silent) {
            showToast('已停止连续 GPS 轨迹上报', 'info');
        }
    }

    function startGpsTracking() {
        if (!state.workerId) {
            showToast('请先在上方确认上线，再开启连续 GPS 上报', 'warn');
            return;
        }
        if (!navigator.geolocation) {
            showToast('当前浏览器不支持 GPS 定位，请点击「🚶 模拟校园漫步上报」', 'warn');
            return;
        }
        stopGpsTracking(true);
        state.gpsTracking = true;
        state.lastGpsSendAt = 0;
        renderTrajectoryPanel();
        showToast('🛰 已开启连续 GPS 轨迹上报（每 ≥3 秒自动上传一次）', 'success');

        state.gpsWatchId = navigator.geolocation.watchPosition(
            async (pos) => {
                if (!state.gpsTracking || !state.workerId) return;
                const now = Date.now();
                if (state.gpsPostInFlight || (state.lastGpsSendAt && now - state.lastGpsSendAt < GPS_THROTTLE_MS)) {
                    return;
                }
                const lat = pos.coords.latitude;
                const lng = pos.coords.longitude;
                const accuracy = pos.coords.accuracy;
                const speed = pos.coords.speed;
                const mapped = gpsToCampusCoords(lat, lng);

                state.gpsPostInFlight = true;
                state.lastGpsSendAt = now;
                try {
                    await postTrajectoryPoint({
                        lat: lat,
                        lng: lng,
                        accuracy: Number.isFinite(accuracy) ? Number(accuracy.toFixed(1)) : null,
                        speed: (speed !== null && speed !== undefined && Number.isFinite(speed) && speed >= 0) ? Number(speed.toFixed(2)) : null,
                        x: mapped.x,
                        y: mapped.y,
                        source: 'GPS',
                        updateLocation: true
                    });
                } catch (err) {
                    showToast('GPS 轨迹上报失败: ' + err.message, 'error');
                } finally {
                    state.gpsPostInFlight = false;
                }
            },
            (err) => {
                if (!state.gpsTracking) return;
                if (err && err.code === 1) {
                    stopGpsTracking(true);
                    showToast('GPS 权限被拒绝或需 HTTPS 安全上下文，可使用「🚶 模拟校园漫步上报」', 'warn');
                } else {
                    const info = $('wTrajLastInfo');
                    if (info) {
                        info.textContent = '⚠ 暂未获取到卫星定位（' + (err && err.message ? err.message : '信号弱') + '），可移至室外或使用模拟漫步上报。';
                    }
                }
            },
            { enableHighAccuracy: true, maximumAge: 3000, timeout: 10000 }
        );
    }

    async function simulateCampusWalkStep() {
        if (!state.workerId) {
            showToast('请先在上方确认上线，再进行模拟校园漫步上报', 'warn');
            return;
        }
        const btn = $('btnSimulateCampusWalk');
        if (btn) btn.disabled = true;
        try {
            const target = NWPU_LANDMARKS[state.simWalkTargetIdx % NWPU_LANDMARKS.length];
            const curX = state.participant && state.participant.x != null ? Number(state.participant.x) : state.posX;
            const curY = state.participant && state.participant.y != null ? Number(state.participant.y) : state.posY;
            let dx = target.x - curX;
            let dy = target.y - curY;
            let dist = Math.hypot(dx, dy);
            if (dist < 6) {
                state.simWalkTargetIdx = (state.simWalkTargetIdx + 1) % NWPU_LANDMARKS.length;
                const nextLm = NWPU_LANDMARKS[state.simWalkTargetIdx];
                dx = nextLm.x - curX;
                dy = nextLm.y - curY;
                dist = Math.max(0.01, Math.hypot(dx, dy));
            }
            const step = Math.min(dist, 4.2 + Math.random() * 2.4);
            const jitterX = (Math.random() - 0.5) * 1.4;
            const jitterY = (Math.random() - 0.5) * 1.4;
            const nx = Math.max(4, Math.min(96, Math.round((curX + (dx / dist) * step + jitterX) * 100) / 100));
            const ny = Math.max(4, Math.min(96, Math.round((curY + (dy / dist) * step + jitterY) * 100) / 100));
            const gps = campusCoordsToGps(nx, ny);
            const speed = Number((1.2 + Math.random() * 0.7).toFixed(2));
            const accuracy = Number((4.5 + Math.random() * 4.0).toFixed(1));

            const resp = await postTrajectoryPoint({
                lat: gps.lat,
                lng: gps.lng,
                accuracy: accuracy,
                speed: speed,
                x: nx,
                y: ny,
                source: 'SIMULATED',
                updateLocation: true
            });
            if (resp) {
                const aimName = NWPU_LANDMARKS[state.simWalkTargetIdx % NWPU_LANDMARKS.length].name;
                showToast('🚶 已上报模拟漫步轨迹 #' + resp.totalPoints + '（朝向' + aimName + ' ' + fmtNum(nx, 1) + ', ' + fmtNum(ny, 1) + '）', 'success');
            }
        } catch (err) {
            showToast('模拟漫步上报失败: ' + err.message, 'error');
        } finally {
            if (btn) btn.disabled = false;
        }
    }

    function readBrowserGeolocation() {
        const applyFallback = (reason) => {
            const lm = NWPU_LANDMARKS[Math.floor(Math.random() * NWPU_LANDMARKS.length)];
            const jx = (Math.random() - 0.5) * 6;
            const jy = (Math.random() - 0.5) * 6;
            setSelectedCoords(lm.x + jx, lm.y + jy);
            showToast(reason + '，已映射至西工大' + lm.name + '附近 (' + state.posX.toFixed(1) + ', ' + state.posY.toFixed(1) + ')', 'warn');
        };

        if (!navigator.geolocation) {
            applyFallback('当前浏览器不支持定位接口');
            return;
        }

        navigator.geolocation.getCurrentPosition(
            async (pos) => {
                const lat = pos.coords.latitude;
                const lng = pos.coords.longitude;
                const mapped = gpsToCampusCoords(lat, lng);
                setSelectedCoords(mapped.x, mapped.y);
                if (state.participant && !state.editingProfile) {
                    try {
                        await postTrajectoryPoint({
                            lat: lat,
                            lng: lng,
                            accuracy: Number.isFinite(pos.coords.accuracy) ? Number(pos.coords.accuracy.toFixed(1)) : null,
                            speed: (pos.coords.speed != null && Number.isFinite(pos.coords.speed) && pos.coords.speed >= 0) ? Number(pos.coords.speed.toFixed(2)) : null,
                            x: mapped.x,
                            y: mapped.y,
                            source: 'GPS',
                            updateLocation: true
                        });
                        showToast('浏览器定位成功，已同步更新坐标与轨迹点 (' + state.posX.toFixed(1) + ', ' + state.posY.toFixed(1) + ')', 'success');
                        return;
                    } catch (_syncErr) { /* fall through to local toast */ }
                }
                showToast('浏览器定位成功，已映射至校园坐标 (' + state.posX.toFixed(1) + ', ' + state.posY.toFixed(1) + ')', 'success');
            },
            () => {
                applyFallback('定位权限未授予或需 HTTPS 才能获取真实 GPS');
            },
            { enableHighAccuracy: false, timeout: 4000, maximumAge: 60000 }
        );
    }

    /* ================= Client-Side Canvas Photo Compression ================= */
    function estimateBase64Bytes(base64Str) {
        if (!base64Str) return 0;
        let padding = 0;
        if (base64Str.endsWith('==')) padding = 2;
        else if (base64Str.endsWith('=')) padding = 1;
        return Math.max(0, Math.floor((base64Str.length * 3) / 4) - padding);
    }

    function loadImageElementFromFile(file) {
        return new Promise((resolve, reject) => {
            const img = new Image();
            const objUrl = window.URL && window.URL.createObjectURL ? window.URL.createObjectURL(file) : null;
            if (objUrl) {
                img.onload = () => {
                    window.URL.revokeObjectURL(objUrl);
                    resolve(img);
                };
                img.onerror = () => {
                    window.URL.revokeObjectURL(objUrl);
                    reject(new Error('无法解析所选图片文件'));
                };
                img.src = objUrl;
                return;
            }
            const reader = new FileReader();
            reader.onload = () => {
                img.onload = () => resolve(img);
                img.onerror = () => reject(new Error('无法解析所选图片文件'));
                img.src = reader.result;
            };
            reader.onerror = () => reject(new Error('读取图片文件失败'));
            reader.readAsDataURL(file);
        });
    }

    function renderCanvasJpeg(img, width, height, quality) {
        const canvas = document.createElement('canvas');
        canvas.width = width;
        canvas.height = height;
        const ctx = canvas.getContext('2d');
        ctx.fillStyle = '#ffffff';
        ctx.fillRect(0, 0, width, height);
        ctx.drawImage(img, 0, 0, width, height);
        const dataUrl = canvas.toDataURL('image/jpeg', quality);
        const prefix = 'data:image/jpeg;base64,';
        const dataBase64 = dataUrl.startsWith(prefix) ? dataUrl.slice(prefix.length) : dataUrl.replace(/^data:[^;]+;base64,/, '');
        const sizeBytes = estimateBase64Bytes(dataBase64);
        return { dataUrl, dataBase64, sizeBytes, width, height, quality };
    }

    async function compressImageFile(file) {
        if (!file) throw new Error('未选择图片');
        if (file.type && !file.type.startsWith('image/')) {
            throw new Error('请选择图片格式文件（JPG/PNG/WebP）');
        }
        const img = await loadImageElementFromFile(file);
        const origW = img.naturalWidth || img.width || 1;
        const origH = img.naturalHeight || img.height || 1;
        const maxSide = Math.max(origW, origH);
        const scale = maxSide > PHOTO_MAX_DIMENSION ? (PHOTO_MAX_DIMENSION / maxSide) : 1;
        let w = Math.max(1, Math.round(origW * scale));
        let h = Math.max(1, Math.round(origH * scale));

        const qualityLadder = [0.72, 0.55, 0.42];
        let result = renderCanvasJpeg(img, w, h, qualityLadder[0]);
        for (let i = 1; i < qualityLadder.length && result.sizeBytes > PHOTO_TARGET_BYTES; i++) {
            result = renderCanvasJpeg(img, w, h, qualityLadder[i]);
        }

        // Strict safety ceiling <= 480 KB
        let safetyTries = 0;
        while (result.sizeBytes > PHOTO_CEILING_BYTES && safetyTries < 4) {
            safetyTries++;
            w = Math.max(160, Math.round(w * 0.78));
            h = Math.max(160, Math.round(h * 0.78));
            const q = safetyTries >= 3 ? 0.34 : 0.42;
            result = renderCanvasJpeg(img, w, h, q);
        }

        if (result.sizeBytes > PHOTO_CEILING_BYTES) {
            throw new Error('图片压缩后仍超过 480 KB 安全上限，请重新拍摄或选择较小图片');
        }

        const rawName = (file.name || 'field-photo.jpg').replace(/\.[^.]+$/, '');
        const cleanBase = rawName.replace(/[^a-zA-Z0-9_\-\u4e00-\u9fa5]/g, '_').slice(0, 48) || 'field-photo';
        return {
            fileName: cleanBase + '.jpg',
            contentType: 'image/jpeg',
            dataUrl: result.dataUrl,
            dataBase64: result.dataBase64,
            width: result.width,
            height: result.height,
            sizeBytes: result.sizeBytes,
            quality: result.quality
        };
    }

    function formatPhotoBadgeText(photo) {
        if (!photo) return '';
        const kb = Math.max(1, Math.round((photo.sizeBytes || 0) / 1024));
        const dim = (photo.width && photo.height) ? (' · ' + photo.width + '×' + photo.height) : '';
        return '已压缩 ' + kb + ' KB' + dim;
    }

    function openWorkerMediaPreview(media) {
        if (!media) return;
        const backdrop = $('workerMediaPreviewBackdrop');
        const img = $('workerMediaPreviewImg');
        const title = $('workerMediaPreviewTitle');
        const meta = $('workerMediaPreviewMeta');
        if (!backdrop || !img) return;
        const src = safeMediaUrl(media.url || media.dataUrl, media.id);
        if (!src) return;
        img.src = src;
        if (title) {
            title.textContent = media.caption ? ('📷 ' + media.caption) : '📷 现场照片预览';
        }
        if (meta) {
            const parts = [];
            if (media.taskId) parts.push('任务 ' + media.taskId);
            if (media.width && media.height) parts.push(media.width + '×' + media.height);
            if (media.sizeBytes) parts.push(Math.max(1, Math.round(media.sizeBytes / 1024)) + ' KB');
            if (media.createdAt) parts.push(fmtTime(media.createdAt));
            meta.textContent = parts.join(' · ') || '现场上传图片';
        }
        backdrop.classList.remove('hidden');
    }

    function closeWorkerMediaPreview() {
        const backdrop = $('workerMediaPreviewBackdrop');
        const img = $('workerMediaPreviewImg');
        if (backdrop) backdrop.classList.add('hidden');
        if (img) img.src = '';
    }

    async function loadWorkerMedia() {
        if (!state.workerId) {
            state.workerMedia = [];
            renderCredibility();
            return;
        }
        try {
            const items = await apiFetch('/api/v1/media?participantId=' + encodeURIComponent(state.workerId) + '&limit=50');
            state.workerMedia = Array.isArray(items) ? items : [];
            renderCredibility();
        } catch (_err) {
            // Keep existing media cache on transient failure
        }
    }

    /* ================= Web Audio API Microphone Sampling ================= */
    async function sampleAmbientNoiseDb(onMeter) {
        const simulateDb = () => {
            const simulated = Math.round((48 + Math.random() * 24) * 10) / 10;
            if (typeof onMeter === 'function') {
                onMeter(Math.min(100, Math.max(15, ((simulated - 30) / 65) * 100)));
            }
            return { db: simulated, simulated: true };
        };

        if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
            return simulateDb();
        }
        const AudioCtx = window.AudioContext || window.webkitAudioContext;
        if (!AudioCtx) {
            return simulateDb();
        }

        let stream = null;
        let audioCtx = null;
        try {
            stream = await navigator.mediaDevices.getUserMedia({ audio: true, video: false });
            audioCtx = new AudioCtx();
            const source = audioCtx.createMediaStreamSource(stream);
            const analyser = audioCtx.createAnalyser();
            analyser.fftSize = 1024;
            source.connect(analyser);

            const buf = new Float32Array(analyser.fftSize);
            const samples = [];

            await new Promise((resolve) => {
                const start = Date.now();
                const timer = setInterval(() => {
                    analyser.getFloatTimeDomainData(buf);
                    let sumSq = 0;
                    for (let i = 0; i < buf.length; i++) {
                        sumSq += buf[i] * buf[i];
                    }
                    const rms = Math.sqrt(sumSq / buf.length);
                    const rawDb = 20 * Math.log10(Math.max(rms, 1e-5)) + 94;
                    const clamped = Math.max(30, Math.min(98, rawDb));
                    samples.push(clamped);
                    if (typeof onMeter === 'function') {
                        onMeter(Math.min(100, Math.max(8, ((clamped - 30) / 68) * 100)));
                    }
                    if (Date.now() - start >= 1100) {
                        clearInterval(timer);
                        resolve();
                    }
                }, 90);
            });

            const avg = samples.length
                ? samples.reduce((a, b) => a + b, 0) / samples.length
                : 55.0;
            return { db: Math.round(avg * 10) / 10, simulated: false };
        } catch (_err) {
            return simulateDb();
        } finally {
            if (stream) {
                stream.getTracks().forEach((t) => {
                    try { t.stop(); } catch (_e) { /* ignore */ }
                });
            }
            if (audioCtx && audioCtx.close) {
                try { await audioCtx.close(); } catch (_e) { /* ignore */ }
            }
        }
    }

    /* ================= Worker Registration & Assignments ================= */
    function getSelectedSkills() {
        return Array.from($('wSkillPicker').querySelectorAll('.chip.selected')).map((el) => el.dataset.skill);
    }

    function setSelectedSkills(skills) {
        const set = new Set(Array.isArray(skills) ? skills : []);
        $('wSkillPicker').querySelectorAll('.chip').forEach((el) => {
            el.classList.toggle('selected', set.has(el.dataset.skill));
        });
    }

    function selectNodeType(nt) {
        const norm = normalizeNodeType(nt);
        state.nodeType = norm;
        const picker = $('wNodeTypePicker');
        if (picker) {
            picker.querySelectorAll('.nodetype-btn').forEach((btn) => {
                const active = btn.dataset.nodeType === norm;
                btn.classList.toggle('active', active);
                btn.setAttribute('aria-pressed', String(active));
            });
        }
        if ($('wNodeTypeHint')) {
            $('wNodeTypeHint').textContent = getNodeTypeMeta(norm).hint;
        }
    }

    async function loadPrivacyConfig() {
        try {
            const cfg = await apiFetch('/api/v1/privacy/config');
            state.privacyConfig = cfg;
        } catch (_err) {
            state.privacyConfig = null;
        }
        renderPrivacyPreview();
        drawMiniMap();
    }

    function renderPrivacyPreview() {
        const card = $('workerPrivacyCard');
        if (!card) return;
        const cfg = state.privacyConfig;
        if (!cfg || !cfg.enabled) {
            card.classList.add('hidden');
            return;
        }
        card.classList.remove('hidden');

        const eps = Number(cfg.epsilon || 0.5);
        const er = cfg.expectedPerturbationDistance != null ? Number(cfg.expectedPerturbationDistance) : (2.0 / eps);
        if ($('wPrivacyEpsBadge')) $('wPrivacyEpsBadge').textContent = 'ε = ' + eps.toFixed(2);
        if ($('wPrivacyErBadge')) $('wPrivacyErBadge').textContent = 'E[r] = ' + er.toFixed(2);

        const tx = state.participant && state.participant.x != null ? Number(state.participant.x) : state.posX;
        const ty = state.participant && state.participant.y != null ? Number(state.participant.y) : state.posY;
        if ($('wPrivacyTrueCoords')) {
            $('wPrivacyTrueCoords').textContent = '(' + fmtNum(tx, 1) + ', ' + fmtNum(ty, 1) + ')';
        }

        const pert = getMyPerturbedCoords();
        if (pert) {
            if ($('wPrivacyPerturbedCoords')) {
                $('wPrivacyPerturbedCoords').textContent = '(' + fmtNum(pert.px, 1) + ', ' + fmtNum(pert.py, 1) + ')';
            }
            if ($('wPrivacyDisplacement')) {
                $('wPrivacyDisplacement').textContent = 'Δd = ' + fmtNum(pert.dist, 2);
            }
        } else {
            if ($('wPrivacyPerturbedCoords')) {
                $('wPrivacyPerturbedCoords').textContent = state.participant ? '等待服务端更新' : '上线后自动生成';
            }
            if ($('wPrivacyDisplacement')) {
                $('wPrivacyDisplacement').textContent = '—';
            }
        }
    }

    async function loadWorkerAssignments(silent) {
        if (!state.workerId) {
            renderProfileView();
            renderInbox();
            renderCredibility();
            renderPrivacyPreview();
            return;
        }
        try {
            const resp = await apiFetch('/api/v1/participants/' + encodeURIComponent(state.workerId) + '/assignments');
            state.participant = resp.participant || null;
            state.assignedTasks = Array.isArray(resp.assignedTasks) ? resp.assignedTasks : [];
            state.recentSubmissions = Array.isArray(resp.recentSubmissions) ? resp.recentSubmissions : [];
            if (state.participant) {
                state.posX = Number(state.participant.x || 50);
                state.posY = Number(state.participant.y || 50);
                selectNodeType(state.participant.nodeType || 'HUMAN');
                $('wNickname').value = state.participant.name || '';
                $('wBidCost').value = String(state.participant.bidCost != null ? state.participant.bidCost : 12);
                $('wPosX').value = state.posX.toFixed(1);
                $('wPosY').value = state.posY.toFixed(1);
                setSelectedSkills(state.participant.skills || []);
                state.editingProfile = false;
            }
            renderProfileView();
            renderInbox();
            renderCredibility();
            renderPrivacyPreview();
        } catch (err) {
            if (err.status === 404) {
                stopGpsTracking(true);
                localStorage.removeItem(STORAGE_KEY_ID);
                state.workerId = null;
                state.participant = null;
                state.assignedTasks = [];
                state.recentSubmissions = [];
                state.workerMedia = [];
                state.trajectoryPoints = [];
                state.trajectoryTotalPoints = 0;
                state.pendingPhotos.clear();
                state.draftInputs.clear();
                state.editingProfile = true;
                renderProfileView();
                renderTrajectoryPanel();
                renderInbox();
                renderCredibility();
                renderPrivacyPreview();
                if (!silent) {
                    showToast('服务端已重置或原工人记录不存在，请重新上线接单', 'warn');
                }
            } else if (!silent) {
                showToast('拉取任务失败: ' + err.message, 'error');
            }
        }
    }

    function scheduleRefresh() {
        if (state.refreshTimer) clearTimeout(state.refreshTimer);
        state.refreshTimer = setTimeout(() => {
            loadWorkerAssignments(true);
            loadWorkerMedia();
            loadPrivacyConfig();
        }, 220);
    }

    function updateWorkerStepper() {
        const s1 = $('wStep1');
        const s2 = $('wStep2');
        const s3 = $('wStep3');
        if (!s1 || !s2 || !s3) return;
        [s1, s2, s3].forEach((el) => el.classList.remove('active', 'done'));
        if (!state.participant) {
            s1.classList.add('active');
        } else if (state.assignedTasks.length === 0 && state.recentSubmissions.length === 0) {
            s1.classList.add('done');
            s2.classList.add('active');
        } else if (state.recentSubmissions.length === 0) {
            s1.classList.add('done');
            s2.classList.add('done');
            s3.classList.add('active');
        } else {
            s1.classList.add('done');
            s2.classList.add('done');
            s3.classList.add('done');
        }
    }

    function renderProfileView() {
        const badge = $('profileStateBadge');
        const connectedBox = $('connectedProfileView');
        const idFields = $('workerFormIdentityFields');
        const coordSubmitFields = $('workerFormCoordSubmitFields');
        const mapLabel = $('miniMapLabel');
        const submitBtn = $('btnSubmitProfile');

        if (state.participant) {
            const ntMeta = getNodeTypeMeta(state.participant.nodeType);
            const batt = getMyBattery();
            const maxRange = state.participant.maxRange != null ? state.participant.maxRange : ntMeta.defaults.maxRange;
            const speed = state.participant.speed != null ? state.participant.speed : ntMeta.defaults.speed;
            const sensing = state.participant.sensingRadius != null ? state.participant.sensingRadius : ntMeta.defaults.sensingRadius;

            badge.className = 'badge badge-success';
            badge.textContent = '已上线 · ' + ntMeta.label;
            connectedBox.classList.remove('hidden');
            if (idFields) idFields.classList.toggle('hidden', !state.editingProfile);
            if (coordSubmitFields) coordSubmitFields.classList.toggle('hidden', !state.editingProfile);
            if (mapLabel) {
                mapLabel.textContent = state.editingProfile
                    ? '点一下校园地图修改你的位置'
                    : '🗺 实时位置与个人采集轨迹图';
            }

            $('profName').textContent = state.participant.name || state.participant.id;
            if ($('profNodeTypeBadge')) {
                $('profNodeTypeBadge').className = 'badge ' + ntMeta.badgeCls;
                $('profNodeTypeBadge').textContent = ntMeta.icon + ' ' + ntMeta.label;
            }
            $('profId').textContent = state.participant.id;
            $('profCoords').textContent = '📍 (' + fmtNum(state.participant.x, 1) + ', ' + fmtNum(state.participant.y, 1) + ')';
            $('profBid').textContent = '💰 期望报酬 ¥' + fmtNum(state.participant.bidCost, 1);
            $('profSkillsWrap').innerHTML = (state.participant.skills || []).map((s) =>
                '<span class="badge badge-info">#' + escapeHtml(s) + '</span>'
            ).join('');

            if ($('profBatteryText')) {
                $('profBatteryText').textContent = fmtNum(batt, 0) + '%';
            }
            if ($('profCapabilityText')) {
                $('profCapabilityText').textContent = '续航 ' + fmtNum(maxRange, 0) + ' · 速度 ' + fmtNum(speed, 0) + ' · 感知 ' + fmtNum(sensing, 0);
            }
            if ($('profBatteryBar')) {
                $('profBatteryBar').style.width = Math.round(batt) + '%';
                $('profBatteryBar').className = 'progress-fill ' + getBatteryClass(batt);
            }

            const st = String(state.participant.status || 'AVAILABLE').toUpperCase();
            $('btnStatusAvailable').classList.toggle('active', st === 'AVAILABLE');
            $('btnStatusBusy').classList.toggle('active', st === 'BUSY');
            submitBtn.textContent = '💾 保存位置与技能';
        } else {
            badge.className = 'badge badge-neutral';
            badge.textContent = '未上线';
            connectedBox.classList.add('hidden');
            if (idFields) idFields.classList.remove('hidden');
            if (coordSubmitFields) coordSubmitFields.classList.remove('hidden');
            if (mapLabel) mapLabel.textContent = '点一下校园地图选你的位置';
            submitBtn.textContent = '🚀 确认上线，开始接单';
        }
        updateWorkerStepper();
        renderPrivacyPreview();
        renderTrajectoryPanel();
        drawMiniMap();
    }

    function snapshotTaskDraftInputs() {
        const box = $('assignedTasksList');
        if (!box) return;
        box.querySelectorAll('.task-card[data-task-id]').forEach((card) => {
            const tid = card.dataset.taskId;
            if (!tid) return;
            const numInput = card.querySelector('.js-num-input');
            const catInput = card.querySelector('.js-cat-input');
            const noteInput = card.querySelector('.js-payload-input');
            const capInput = card.querySelector('.js-photo-caption');
            state.draftInputs.set(tid, {
                num: numInput ? numInput.value : '',
                cat: catInput ? catInput.value : '',
                note: noteInput ? noteInput.value : '',
                caption: capInput ? capInput.value : ''
            });
        });
    }

    function renderInbox() {
        const box = $('assignedTasksList');
        const countEl = $('inboxCount');
        if (countEl) countEl.textContent = String(state.assignedTasks.length);
        if (!box) return;

        snapshotTaskDraftInputs();

        if (!state.participant) {
            box.innerHTML = '<div class="empty-box">第 ① 步：先在上方确认昵称并点击「🚀 确认上线，开始接单」。</div>';
            return;
        }
        if (state.assignedTasks.length === 0) {
            box.innerHTML = '<div class="empty-box">✅ 你已成功上线！现在切回「管理员控制台」点【② 一键派单】，派给你的采集任务就会立刻推送到这里。</div>';
            return;
        }

        const wx = Number(state.participant.x || 0);
        const wy = Number(state.participant.y || 0);

        box.innerHTML = state.assignedTasks.map((t) => {
            const dist = Math.hypot((t.x || 0) - wx, (t.y || 0) - wy);
            const isCat = String(t.taskType || 'NUMERIC').toUpperCase() === 'CATEGORICAL';
            const status = String(t.status || 'IN_PROGRESS').toUpperCase();
            const statusCls = status === 'COMPLETED' ? 'badge-success' : 'badge-warn';
            const statusZh = status === 'COMPLETED' ? '已完成' : '待采集';
            const skills = Array.isArray(t.requiredSkills) ? t.requiredSkills : [];
            const attachments = Array.isArray(t.mediaAttachments) ? t.mediaAttachments : [];
            const pending = state.pendingPhotos.get(t.id) || null;
            const draft = state.draftInputs.get(t.id) || {};

            const existingMediaHtml = attachments.length
                ? (
                    '<div class="task-media-strip">' +
                    attachments.slice(0, 4).map((m) => {
                        const imgUrl = safeMediaUrl(m.url, m.id);
                        if (!imgUrl) return '';
                        const cap = m.caption || m.fileName || '现场照片';
                        return (
                            '<button type="button" class="task-media-chip js-preview-media" data-media-id="' + escapeHtml(m.id || '') + '" data-media-url="' + escapeHtml(m.url || '') + '" data-media-caption="' + escapeHtml(cap) + '" data-media-task="' + escapeHtml(t.id) + '" data-media-size="' + escapeHtml(m.sizeBytes || '') + '" data-media-w="' + escapeHtml(m.width || '') + '" data-media-h="' + escapeHtml(m.height || '') + '">' +
                            '  <img src="' + escapeHtml(imgUrl) + '" alt="' + escapeHtml(cap) + '">' +
                            '  <span>' + escapeHtml(cap.length > 10 ? cap.slice(0, 10) + '…' : cap) + '</span>' +
                            '</button>'
                        );
                    }).join('') +
                    '</div>'
                )
                : '';

            const photoBlockHtml =
                '<div class="photo-capture-box">' +
                '  <div class="photo-picker-row">' +
                '    <label class="photo-file-label">' +
                '      <span>📷 拍照 / 选图</span>' +
                '      <input type="file" class="photo-file-input js-photo-input" accept="image/*" capture="environment">' +
                '    </label>' +
                '    <input type="text" class="photo-caption-input js-photo-caption" maxlength="200" placeholder="照片说明 (可选，支持纯照片提交)" value="' + escapeHtml(draft.caption || '') + '">' +
                '  </div>' +
                '  <div class="photo-preview-box js-photo-preview' + (pending ? '' : ' hidden') + '">' +
                '    <img class="photo-thumb js-photo-thumb js-preview-pending" src="' + (pending ? escapeHtml(pending.dataUrl) : '') + '" alt="已压缩照片预览">' +
                '    <div class="photo-preview-info">' +
                '      <span class="photo-meta-badge mono js-photo-meta">' + (pending ? escapeHtml(formatPhotoBadgeText(pending)) : '') + '</span>' +
                '      <span class="muted small js-photo-name">' + (pending ? escapeHtml(pending.fileName) : '') + '</span>' +
                '    </div>' +
                '    <button type="button" class="btn btn-ghost btn-xs js-photo-clear">✕ 移除</button>' +
                '  </div>' +
                '</div>';

            return (
                '<article class="task-card" data-task-id="' + escapeHtml(t.id) + '" data-task-type="' + escapeHtml(t.taskType || 'NUMERIC') + '">' +
                '  <div class="task-card-head">' +
                '    <div>' +
                '      <div class="task-card-title">' + escapeHtml(t.title || t.id) + '</div>' +
                '      <span class="mono muted small">' + escapeHtml(t.id) + '</span>' +
                '    </div>' +
                '    <span class="badge ' + statusCls + '">' + escapeHtml(statusZh) + '</span>' +
                '  </div>' +
                '  <div class="task-meta">' +
                '    <span class="mono">📍 (' + fmtNum(t.x, 1) + ', ' + fmtNum(t.y, 1) + ') · 距你 ' + fmtNum(dist, 1) + '</span>' +
                '    <span class="mono">💰 奖励池 ¥' + fmtNum(t.rewardPool, 1) + '</span>' +
                '    <span class="mono">提交 ' + (t.submissionCount || 0) + '/' + (t.minSubmissions || 1) + '</span>' +
                '  </div>' +
                (skills.length ? '<div class="chip-inline">' + skills.map((s) => '<span class="badge badge-info">#' + escapeHtml(s) + '</span>').join('') + '</div>' : '') +
                existingMediaHtml +
                photoBlockHtml +
                (isCat
                    ? (
                        '  <div class="cat-chips-row">' +
                        CATEGORY_QUICK_LABELS.map((lbl) => '<button type="button" class="cat-chip js-pick-cat" data-val="' + escapeHtml(lbl) + '">' + escapeHtml(lbl) + '</button>').join('') +
                        '  </div>' +
                        '  <div class="submit-row">' +
                        '    <input type="text" class="js-cat-input" placeholder="输入/点选分类标签（或仅附照片提交）" value="' + escapeHtml(draft.cat || '') + '">' +
                        '    <button type="button" class="btn btn-primary btn-sm js-submit-task">提交采集</button>' +
                        '  </div>'
                    )
                    : (
                        '  <div class="submit-row">' +
                        '    <input type="number" step="0.1" class="js-num-input" placeholder="输入观测数值（可空仅提交照片）" value="' + escapeHtml(draft.num || '') + '">' +
                        '    <button type="button" class="btn btn-mic btn-sm js-mic-sample">🎤 麦克风采样 (dB)</button>' +
                        '  </div>' +
                        '  <div class="mic-meter-bar hidden js-mic-meter"><div class="mic-meter-fill"></div></div>' +
                        '  <div class="submit-row">' +
                        '    <input type="text" class="js-payload-input" placeholder="备注信息 (可选)" value="' + escapeHtml(draft.note || '') + '">' +
                        '    <button type="button" class="btn btn-primary btn-sm js-submit-task">提交采集数据</button>' +
                        '  </div>'
                    )
                ) +
                '</article>'
            );
        }).join('');
    }

    function findMediaForSubmission(sub, usedIds) {
        if (!sub || !Array.isArray(state.workerMedia) || state.workerMedia.length === 0) return null;
        const candidates = state.workerMedia.filter((m) => m && m.taskId === sub.taskId && !usedIds.has(m.id));
        if (candidates.length === 0) return null;
        let best = null;
        let bestDelta = Infinity;
        const subTs = Number(sub.timestamp || 0);
        candidates.forEach((m) => {
            const delta = Math.abs(Number(m.createdAt || 0) - subTs);
            if (delta < bestDelta) {
                bestDelta = delta;
                best = m;
            }
        });
        if (best && (bestDelta <= 60000 || (sub.numericValue == null && !sub.categoryValue))) {
            usedIds.add(best.id);
            return best;
        }
        return null;
    }

    function renderCredibility() {
        const p = state.participant;
        const cred = p && p.credibility != null ? Math.max(0, Math.min(100, Number(p.credibility))) : 50;
        const trusted = Boolean(p && p.trusted);
        const rewards = p && p.totalRewards != null ? Number(p.totalRewards) : 0;

        $('myCredibilityNum').textContent = cred + ' / 100';
        $('myCredibilityBar').style.width = cred + '%';
        $('myRewardsNum').textContent = '¥' + fmtNum(rewards, 2);
        $('mySubCountText').textContent = '近期提交 ' + state.recentSubmissions.length + ' 条';

        const trustBadge = $('trustChainBadge');
        if (trusted) {
            trustBadge.className = 'badge badge-success';
            trustBadge.textContent = '🛡 已获可信认证';
        } else {
            trustBadge.className = 'badge badge-neutral';
            trustBadge.textContent = '可信认证待达标 (<60)';
        }
        updateWorkerStepper();

        const body = $('recentSubsBody');
        if (body) {
            if (state.recentSubmissions.length === 0) {
                body.innerHTML = '<tr><td colspan="3" class="muted center">暂无提交记录</td></tr>';
            } else {
                const usedMediaIds = new Set();
                body.innerHTML = state.recentSubmissions.slice(0, 15).map((sub) => {
                    const matchedMedia = findMediaForSubmission(sub, usedMediaIds);
                    const val = sub.numericValue != null
                        ? fmtNum(sub.numericValue, 2)
                        : (sub.categoryValue || sub.payload || (matchedMedia ? '现场照片' : '—'));
                    let mediaBadgeHtml = '';
                    if (matchedMedia) {
                        const imgUrl = safeMediaUrl(matchedMedia.url, matchedMedia.id);
                        if (imgUrl) {
                            const kb = Math.max(1, Math.round((matchedMedia.sizeBytes || 0) / 1024));
                            mediaBadgeHtml =
                                '<button type="button" class="sub-media-btn js-preview-media" data-media-id="' + escapeHtml(matchedMedia.id || '') + '" data-media-url="' + escapeHtml(matchedMedia.url || '') + '" data-media-caption="' + escapeHtml(matchedMedia.caption || '现场照片') + '" data-media-task="' + escapeHtml(matchedMedia.taskId || '') + '" data-media-size="' + escapeHtml(matchedMedia.sizeBytes || '') + '" data-media-w="' + escapeHtml(matchedMedia.width || '') + '" data-media-h="' + escapeHtml(matchedMedia.height || '') + '">' +
                                '  <img src="' + escapeHtml(imgUrl) + '" alt="照片缩略图">' +
                                '  <span>📷 ' + escapeHtml(kb + 'KB') + '</span>' +
                                '</button>';
                        }
                    }
                    return (
                        '<tr>' +
                        '  <td class="mono">' + escapeHtml(sub.taskId) + '</td>' +
                        '  <td class="mono"><div class="sub-val-wrap"><span>' + escapeHtml(val) + '</span>' + mediaBadgeHtml + '</div></td>' +
                        '  <td class="mono muted">' + escapeHtml(fmtTime(sub.timestamp)) + '</td>' +
                        '</tr>'
                    );
                }).join('');
            }
        }

        const galWrap = $('myMediaGalleryWrap');
        const gal = $('myMediaGallery');
        if (galWrap && gal) {
            if (!state.workerMedia || state.workerMedia.length === 0) {
                galWrap.classList.add('hidden');
                gal.innerHTML = '';
            } else {
                galWrap.classList.remove('hidden');
                gal.innerHTML = state.workerMedia.slice(0, 12).map((m) => {
                    const imgUrl = safeMediaUrl(m.url, m.id);
                    if (!imgUrl) return '';
                    const kb = Math.max(1, Math.round((m.sizeBytes || 0) / 1024));
                    const label = m.caption || m.taskId || (kb + ' KB');
                    return (
                        '<button type="button" class="my-media-tile js-preview-media" data-media-id="' + escapeHtml(m.id || '') + '" data-media-url="' + escapeHtml(m.url || '') + '" data-media-caption="' + escapeHtml(m.caption || '') + '" data-media-task="' + escapeHtml(m.taskId || '') + '" data-media-size="' + escapeHtml(m.sizeBytes || '') + '" data-media-w="' + escapeHtml(m.width || '') + '" data-media-h="' + escapeHtml(m.height || '') + '">' +
                        '  <img src="' + escapeHtml(imgUrl) + '" alt="' + escapeHtml(label) + '">' +
                        '  <span>' + escapeHtml(label) + '</span>' +
                        '</button>'
                    );
                }).join('');
            }
        }
    }

    function showSubmissionAck(ack) {
        const banner = $('lastSubmissionBanner');
        if (!banner || !ack) return;
        let html = '<strong>✅ 数据提交成功</strong>（当前任务累计提交 ' + escapeHtml(ack.taskSubmissionCount) + ' 条）';
        if (ack.autoEvaluated && ack.evaluation) {
            const ev = ack.evaluation;
            const qr = ev.qualityReport || {};
            const truth = qr.aggregatedNumericTruth != null
                ? fmtNum(qr.aggregatedNumericTruth, 3)
                : (qr.aggregatedCategoryTruth || '—');
            const myReward = ev.rewardAllocations && state.workerId && ev.rewardAllocations[state.workerId] != null
                ? fmtNum(ev.rewardAllocations[state.workerId], 2)
                : null;
            const myScore = qr.participantQualityScores && state.workerId && qr.participantQualityScores[state.workerId] != null
                ? fmtNum(qr.participantQualityScores[state.workerId], 2)
                : null;
            const flagged = Array.isArray(qr.anomalyParticipantIds) && state.workerId && qr.anomalyParticipantIds.includes(state.workerId);
            html += '<br>🔬 已自动触发 TRO 质检 [' + escapeHtml(ev.method || qr.methodName || 'truth-discovery') + ']：估计真值 <strong>' + escapeHtml(truth) + '</strong>' +
                (myScore != null ? (' · 我的质量分 <strong>' + escapeHtml(myScore) + '</strong>') : '') +
                (myReward != null ? (' · 结算奖励 <strong>¥' + escapeHtml(myReward) + '</strong>') : '') +
                (flagged ? ' · <span style="color:#fb7185">⚠ 偏差过大被标记离群</span>' : '');
        }
        if (ack.media) {
            const m = ack.media;
            const imgUrl = safeMediaUrl(m.url, m.id);
            const kb = Math.max(1, Math.round((m.sizeBytes || 0) / 1024));
            const dim = (m.width && m.height) ? (' · ' + m.width + '×' + m.height) : '';
            if (imgUrl) {
                html += '<div class="ack-media-row">' +
                    '<img class="ack-media-thumb js-preview-media" src="' + escapeHtml(imgUrl) + '" alt="已上传现场照片" data-media-id="' + escapeHtml(m.id || '') + '" data-media-url="' + escapeHtml(m.url || '') + '" data-media-caption="' + escapeHtml(m.caption || '') + '" data-media-task="' + escapeHtml(m.taskId || '') + '" data-media-size="' + escapeHtml(m.sizeBytes || '') + '" data-media-w="' + escapeHtml(m.width || '') + '" data-media-h="' + escapeHtml(m.height || '') + '">' +
                    '<div><div><strong>📷 现场照片已归档</strong> <span class="mono small">(' + escapeHtml(kb + ' KB' + dim) + ')</span></div>' +
                    (m.caption ? '<div class="muted small">' + escapeHtml(m.caption) + '</div>' : '') +
                    '</div></div>';
            }
        }
        banner.innerHTML = html;
        banner.classList.remove('hidden');
    }

    /* ================= SSE Auto-Refresh ================= */
    function connectSse() {
        closeSseConnection();
        if (state.authEnabled && !state.authAuthenticated) {
            return;
        }

        const dot = $('wSseDot');
        const txt = $('wSseText');
        try {
            const es = new EventSource(withPasscodeUrl('/api/v1/events/stream'));
            state.sse = es;

            es.onopen = () => {
                state.sseRetryDelay = 1500;
                if (dot) dot.className = 'dot online';
                if (txt) txt.textContent = '实时在线';
            };

            const onEv = (ev) => {
                if (ev.type === 'connected') {
                    if (dot) dot.className = 'dot online';
                    if (txt) txt.textContent = '实时在线';
                    return;
                }
                if (ev.type === 'PRIVACY_CONFIG_UPDATED') {
                    loadPrivacyConfig();
                }
                if (ev.type === 'SYSTEM_RESET') {
                    stopGpsTracking(true);
                    state.trajectoryPoints = [];
                    state.trajectoryTotalPoints = 0;
                    state.workerMedia = [];
                    state.pendingPhotos.clear();
                    state.draftInputs.clear();
                    renderTrajectoryPanel();
                }
                if (ev.type === 'TRAJECTORY_UPDATED') {
                    if (state.workerId) {
                        let matchesMe = true;
                        if (ev.data) {
                            try {
                                const parsed = JSON.parse(ev.data);
                                const pid = parsed.participantId || (parsed.payload && parsed.payload.participantId);
                                if (pid && pid !== state.workerId) matchesMe = false;
                            } catch (_pe) { /* ignore */ }
                        }
                        if (matchesMe) {
                            scheduleTrajectoryRefresh();
                        }
                    }
                    return;
                }
                if (ev.type === 'MEDIA_UPLOADED') {
                    if (state.workerId) {
                        scheduleRefresh();
                    }
                    return;
                }
                if (state.workerId) {
                    scheduleRefresh();
                }
            };

            es.onmessage = onEv;
            SSE_EVENTS.forEach((name) => es.addEventListener(name, onEv));

            es.onerror = () => {
                if (dot) dot.className = 'dot offline';
                if (txt) txt.textContent = '重连中';
                try { es.close(); } catch (_e) { /* ignore */ }
                state.sse = null;
                if (state.authEnabled && !state.authAuthenticated) {
                    return;
                }
                const delay = state.sseRetryDelay;
                state.sseRetryDelay = Math.min(state.sseRetryDelay * 1.8, 10000);
                state.sseRetryTimer = setTimeout(connectSse, delay);
            };
        } catch (_err) {
            if (dot) dot.className = 'dot offline';
            if (txt) txt.textContent = '离线';
        }
    }

    /* ================= Event Binding ================= */
    function bindEvents() {
        $('wThemeToggle').addEventListener('click', () => {
            applyTheme(state.theme === 'dark' ? 'light' : 'dark');
        });

        $('wSkillPicker').addEventListener('click', (e) => {
            const chip = e.target.closest('.chip');
            if (!chip) return;
            chip.classList.toggle('selected');
        });

        if ($('wNodeTypePicker')) {
            $('wNodeTypePicker').addEventListener('click', (e) => {
                const btn = e.target.closest('.nodetype-btn');
                if (!btn) return;
                selectNodeType(btn.dataset.nodeType);
            });
        }

        if ($('btnWorkerRecharge')) {
            $('btnWorkerRecharge').addEventListener('click', async () => {
                if (!state.workerId) return;
                const btn = $('btnWorkerRecharge');
                btn.disabled = true;
                try {
                    const updated = await apiFetch('/api/v1/participants/' + encodeURIComponent(state.workerId) + '/recharge', {
                        method: 'POST',
                        body: { targetBattery: 100.0 }
                    });
                    state.participant = updated;
                    renderProfileView();
                    showToast('⚡ 充电完成，当前电量 ' + fmtNum(updated.batteryLevel != null ? updated.batteryLevel : 100, 0) + '%', 'success');
                } catch (err) {
                    showToast('充电失败: ' + err.message, 'error');
                } finally {
                    btn.disabled = false;
                }
            });
        }

        $('wPosX').addEventListener('input', () => setSelectedCoords(Number($('wPosX').value || 0), state.posY));
        $('wPosY').addEventListener('input', () => setSelectedCoords(state.posX, Number($('wPosY').value || 0)));
        $('btnGeoLocate').addEventListener('click', readBrowserGeolocation);

        $('btnToggleEditProfile').addEventListener('click', () => {
            state.editingProfile = !state.editingProfile;
            renderProfileView();
        });

        $('btnSwitchAccount').addEventListener('click', () => {
            stopGpsTracking(true);
            localStorage.removeItem(STORAGE_KEY_ID);
            state.workerId = null;
            state.participant = null;
            state.assignedTasks = [];
            state.recentSubmissions = [];
            state.workerMedia = [];
            state.trajectoryPoints = [];
            state.trajectoryTotalPoints = 0;
            state.gpsAnchor = null;
            state.pendingPhotos.clear();
            state.draftInputs.clear();
            state.editingProfile = true;
            $('lastSubmissionBanner').classList.add('hidden');
            renderProfileView();
            renderTrajectoryPanel();
            renderInbox();
            renderCredibility();
            showToast('已切换身份，可注册新工人上线', 'info');
        });

        // Auth modal submission
        if ($('workerAuthForm')) {
            $('workerAuthForm').addEventListener('submit', async (e) => {
                e.preventDefault();
                const input = $('workerPasscodeInput');
                const btn = $('btnWorkerAuthSubmit');
                const code = input ? input.value.trim() : '';
                if (!code) {
                    showAuthModal('请输入外场访问口令');
                    return;
                }
                if (btn) btn.disabled = true;
                try {
                    const status = await checkAuthStatus(code);
                    if (!status.enabled || status.authenticated) {
                        hideAuthModal();
                        if (input) input.value = '';
                        showToast('🔓 口令验证通过，已解锁采集端', 'success');
                        await initializeAuthenticatedWorkspace();
                    } else if (status.networkError) {
                        showAuthModal('连接服务端失败：' + status.networkError);
                    } else {
                        showAuthModal('口令不正确，请向现场管理员确认后重试');
                    }
                } finally {
                    if (btn) btn.disabled = false;
                }
            });
        }

        // Photo preview lightbox controls
        if ($('btnCloseWorkerMediaPreview')) {
            $('btnCloseWorkerMediaPreview').addEventListener('click', closeWorkerMediaPreview);
        }
        if ($('workerMediaPreviewBackdrop')) {
            $('workerMediaPreviewBackdrop').addEventListener('click', (e) => {
                if (e.target === $('workerMediaPreviewBackdrop')) closeWorkerMediaPreview();
            });
        }
        document.addEventListener('keydown', (e) => {
            if (e.key === 'Escape') closeWorkerMediaPreview();
        });

        const delegateMediaPreview = (e) => {
            const trigger = e.target.closest('.js-preview-media');
            if (!trigger) return;
            openWorkerMediaPreview({
                id: trigger.dataset.mediaId || '',
                url: trigger.dataset.mediaUrl || '',
                caption: trigger.dataset.mediaCaption || '',
                taskId: trigger.dataset.mediaTask || '',
                sizeBytes: trigger.dataset.mediaSize ? Number(trigger.dataset.mediaSize) : null,
                width: trigger.dataset.mediaW ? Number(trigger.dataset.mediaW) : null,
                height: trigger.dataset.mediaH ? Number(trigger.dataset.mediaH) : null
            });
        };
        if ($('lastSubmissionBanner')) $('lastSubmissionBanner').addEventListener('click', delegateMediaPreview);
        if ($('recentSubsBody')) $('recentSubsBody').addEventListener('click', delegateMediaPreview);
        if ($('myMediaGallery')) $('myMediaGallery').addEventListener('click', delegateMediaPreview);

        // Continuous GPS & Simulated Campus Walk buttons
        if ($('btnToggleGpsTrack')) {
            $('btnToggleGpsTrack').addEventListener('click', () => {
                if (state.gpsTracking) {
                    stopGpsTracking(false);
                } else {
                    startGpsTracking();
                }
            });
        }
        if ($('btnSimulateCampusWalk')) {
            $('btnSimulateCampusWalk').addEventListener('click', simulateCampusWalkStep);
        }
        window.addEventListener('beforeunload', () => stopGpsTracking(true));

        const handleStatusSwitch = async (nextStatus) => {
            if (!state.workerId) return;
            try {
                const updated = await apiFetch('/api/v1/participants/' + encodeURIComponent(state.workerId), {
                    method: 'PUT',
                    body: { status: nextStatus }
                });
                state.participant = updated;
                renderProfileView();
                showToast('接单状态已更新为 ' + nextStatus, 'success');
            } catch (err) {
                showToast('更新状态失败: ' + err.message, 'error');
            }
        };

        $('btnStatusAvailable').addEventListener('click', () => handleStatusSwitch('AVAILABLE'));
        $('btnStatusBusy').addEventListener('click', () => handleStatusSwitch('BUSY'));

        // Register or update worker profile
        $('workerProfileForm').addEventListener('submit', async (e) => {
            e.preventDefault();
            const name = $('wNickname').value.trim();
            const bidCost = Number($('wBidCost').value || 10);
            const skills = getSelectedSkills();
            const x = Number($('wPosX').value);
            const y = Number($('wPosY').value);

            try {
                if (state.workerId && state.participant) {
                    const updated = await apiFetch('/api/v1/participants/' + encodeURIComponent(state.workerId), {
                        method: 'PUT',
                        body: { name: name, x: x, y: y, bidCost: bidCost, skills: skills, nodeType: state.nodeType }
                    });
                    state.participant = updated;
                    state.editingProfile = false;
                    renderProfileView();
                    await loadPrivacyConfig();
                    showToast('位置与档案已更新', 'success');
                } else {
                    const created = await apiFetch('/api/v1/participants', {
                        method: 'POST',
                        body: {
                            name: name,
                            x: x,
                            y: y,
                            skills: skills,
                            reliability: 0.95,
                            bidCost: bidCost,
                            kind: 'HUMAN',
                            nodeType: state.nodeType,
                            malicious: false
                        }
                    });
                    state.workerId = created.id;
                    state.participant = created;
                    state.editingProfile = false;
                    state.trajectoryPoints = [];
                    state.trajectoryTotalPoints = 0;
                    state.gpsAnchor = null;
                    localStorage.setItem(STORAGE_KEY_ID, created.id);
                    showToast('上线成功！工人 ID: ' + created.id + ' (' + getNodeTypeMeta(created.nodeType).label + ')', 'success');
                    await Promise.all([loadWorkerAssignments(true), loadWorkerTrajectory(), loadWorkerMedia(), loadPrivacyConfig()]);
                }
            } catch (err) {
                showToast('保存失败: ' + err.message, 'error');
            }
        });

        $('btnRefreshInbox').addEventListener('click', () => {
            loadWorkerAssignments(false);
            loadWorkerMedia();
            loadWorkerTrajectory();
        });

        // Task inbox photo file picker (change event bubbles)
        $('assignedTasksList').addEventListener('change', async (e) => {
            const input = e.target.closest('.js-photo-input');
            if (!input) return;
            const card = input.closest('.task-card');
            if (!card) return;
            const taskId = card.dataset.taskId;
            const file = input.files && input.files[0];
            input.value = '';
            if (!file) return;

            const previewBox = card.querySelector('.js-photo-preview');
            const thumb = card.querySelector('.js-photo-thumb');
            const metaBadge = card.querySelector('.js-photo-meta');
            const nameEl = card.querySelector('.js-photo-name');
            if (previewBox) previewBox.classList.remove('hidden');
            if (metaBadge) metaBadge.textContent = '⏳ 正在压缩图片...';

            try {
                const compressed = await compressImageFile(file);
                state.pendingPhotos.set(taskId, compressed);
                if (thumb) thumb.src = compressed.dataUrl;
                if (metaBadge) metaBadge.textContent = formatPhotoBadgeText(compressed);
                if (nameEl) nameEl.textContent = compressed.fileName;
                showToast('📷 ' + formatPhotoBadgeText(compressed), 'success');
            } catch (err) {
                state.pendingPhotos.delete(taskId);
                if (previewBox) previewBox.classList.add('hidden');
                showToast('照片处理失败: ' + err.message, 'error');
            }
        });

        // Task inbox delegation
        $('assignedTasksList').addEventListener('click', async (e) => {
            const card = e.target.closest('.task-card');
            if (!card) return;
            const taskId = card.dataset.taskId;
            const taskType = String(card.dataset.taskType || 'NUMERIC').toUpperCase();

            const mediaChip = e.target.closest('.js-preview-media');
            if (mediaChip) {
                openWorkerMediaPreview({
                    id: mediaChip.dataset.mediaId || '',
                    url: mediaChip.dataset.mediaUrl || '',
                    caption: mediaChip.dataset.mediaCaption || '',
                    taskId: mediaChip.dataset.mediaTask || taskId,
                    sizeBytes: mediaChip.dataset.mediaSize ? Number(mediaChip.dataset.mediaSize) : null,
                    width: mediaChip.dataset.mediaW ? Number(mediaChip.dataset.mediaW) : null,
                    height: mediaChip.dataset.mediaH ? Number(mediaChip.dataset.mediaH) : null
                });
                return;
            }

            const pendingPreview = e.target.closest('.js-preview-pending');
            if (pendingPreview) {
                const pending = state.pendingPhotos.get(taskId);
                if (pending) {
                    const cap = ((card.querySelector('.js-photo-caption') || {}).value || '').trim();
                    openWorkerMediaPreview({
                        dataUrl: pending.dataUrl,
                        caption: cap || pending.fileName,
                        taskId: taskId,
                        sizeBytes: pending.sizeBytes,
                        width: pending.width,
                        height: pending.height
                    });
                }
                return;
            }

            const clearPhotoBtn = e.target.closest('.js-photo-clear');
            if (clearPhotoBtn) {
                state.pendingPhotos.delete(taskId);
                const previewBox = card.querySelector('.js-photo-preview');
                const thumb = card.querySelector('.js-photo-thumb');
                if (previewBox) previewBox.classList.add('hidden');
                if (thumb) thumb.src = '';
                showToast('已移除待上传照片', 'info');
                return;
            }

            const pickCat = e.target.closest('.js-pick-cat');
            if (pickCat) {
                const input = card.querySelector('.js-cat-input');
                if (input) input.value = pickCat.dataset.val;
                return;
            }

            const micBtn = e.target.closest('.js-mic-sample');
            if (micBtn) {
                micBtn.disabled = true;
                const orig = micBtn.textContent;
                micBtn.textContent = '🎙 采样中...';
                const meter = card.querySelector('.js-mic-meter');
                const meterFill = meter ? meter.querySelector('.mic-meter-fill') : null;
                if (meter) meter.classList.remove('hidden');

                const res = await sampleAmbientNoiseDb((pct) => {
                    if (meterFill) meterFill.style.width = pct + '%';
                });
                const numInput = card.querySelector('.js-num-input');
                if (numInput) numInput.value = res.db.toFixed(1);
                micBtn.disabled = false;
                micBtn.textContent = orig;
                showToast(res.simulated
                    ? ('麦克风不可用，已生成模拟环境音量: ' + res.db.toFixed(1) + ' dB')
                    : ('麦克风实测环境音量: ' + res.db.toFixed(1) + ' dB'), res.simulated ? 'warn' : 'success');
                return;
            }

            const submitBtn = e.target.closest('.js-submit-task');
            if (submitBtn) {
                if (!state.workerId) {
                    showToast('请先上线接单', 'warn');
                    return;
                }
                const pendingPhoto = state.pendingPhotos.get(taskId) || null;
                const caption = ((card.querySelector('.js-photo-caption') || {}).value || '').trim();
                const payload = {
                    participantId: state.workerId,
                    autoEvaluate: true,
                    evaluationMethod: taskType === 'CATEGORICAL' ? 'majority' : 'truth-discovery'
                };
                if (taskType === 'CATEGORICAL') {
                    const catVal = ((card.querySelector('.js-cat-input') || {}).value || '').trim();
                    if (!catVal && !pendingPhoto) {
                        showToast('请输入或选择分类标签，或拍摄上传现场照片', 'warn');
                        return;
                    }
                    if (catVal) payload.categoryValue = catVal;
                    if (!catVal && caption) payload.payload = caption;
                } else {
                    const rawNum = ((card.querySelector('.js-num-input') || {}).value || '').trim();
                    if (rawNum !== '') {
                        const num = Number(rawNum);
                        if (Number.isNaN(num)) {
                            showToast('请输入有效数值', 'warn');
                            return;
                        }
                        payload.numericValue = num;
                    } else if (!pendingPhoto) {
                        showToast('请输入有效数值、麦克风采样，或拍摄上传现场照片', 'warn');
                        return;
                    }
                    const note = ((card.querySelector('.js-payload-input') || {}).value || '').trim();
                    if (note) {
                        payload.payload = note;
                    } else if (caption && pendingPhoto) {
                        payload.payload = caption;
                    }
                }

                submitBtn.disabled = true;
                const origLabel = submitBtn.textContent;
                try {
                    let uploadedMedia = null;
                    if (pendingPhoto) {
                        submitBtn.textContent = '📤 上传照片...';
                        uploadedMedia = await apiFetch('/api/v1/media/upload', {
                            method: 'POST',
                            body: {
                                participantId: state.workerId,
                                taskId: taskId,
                                fileName: pendingPhoto.fileName,
                                contentType: pendingPhoto.contentType || 'image/jpeg',
                                dataBase64: pendingPhoto.dataBase64,
                                width: pendingPhoto.width,
                                height: pendingPhoto.height,
                                caption: caption || ''
                            }
                        });
                        if (uploadedMedia && uploadedMedia.id) {
                            payload.mediaId = uploadedMedia.id;
                        }
                    }

                    submitBtn.textContent = '⏳ 提交中...';
                    const ack = await apiFetch('/api/v1/tasks/' + encodeURIComponent(taskId) + '/submissions', {
                        method: 'POST',
                        body: payload
                    });
                    if (uploadedMedia && ack && !ack.media) {
                        ack.media = uploadedMedia;
                    }
                    state.pendingPhotos.delete(taskId);
                    state.draftInputs.delete(taskId);
                    if (ack && ack.media) {
                        state.workerMedia = [ack.media].concat(state.workerMedia.filter((m) => m && m.id !== ack.media.id));
                    }
                    showSubmissionAck(ack);
                    if (uploadedMedia) {
                        const kb = Math.max(1, Math.round((uploadedMedia.sizeBytes || pendingPhoto.sizeBytes || 0) / 1024));
                        showToast('📷 任务 ' + taskId + ' 现场照片（' + kb + ' KB）与采集数据已提交！', 'success');
                    } else {
                        showToast('任务 ' + taskId + ' 数据提交成功！', 'success');
                    }
                    await Promise.all([loadWorkerAssignments(true), loadWorkerMedia()]);
                } catch (err) {
                    showToast('提交失败: ' + err.message, 'error');
                } finally {
                    submitBtn.disabled = false;
                    submitBtn.textContent = origLabel;
                }
            }
        });

        // Sensor Ingest & Summary
        $('btnSimSensor').addEventListener('click', () => {
            const type = $('sensorTypeSelect').value;
            const cfg = SENSOR_SIM_RANGES[type] || { min: 10, max: 90 };
            const val = cfg.min + Math.random() * (cfg.max - cfg.min);
            $('sensorValueInput').value = val.toFixed(1);
        });

        $('btnMicSensor').addEventListener('click', async () => {
            $('sensorTypeSelect').value = 'noise_db';
            const btn = $('btnMicSensor');
            btn.disabled = true;
            btn.textContent = '🎙 采样中...';
            const res = await sampleAmbientNoiseDb();
            $('sensorValueInput').value = res.db.toFixed(1);
            btn.disabled = false;
            btn.textContent = '🎤 麦克风采样';
            showToast((res.simulated ? '模拟环境音量: ' : '实测音量: ') + res.db.toFixed(1) + ' dB', res.simulated ? 'warn' : 'success');
        });

        $('sensorIngestForm').addEventListener('submit', async (e) => {
            e.preventDefault();
            const deviceId = state.workerId || 'browser-guest-device';
            const sensorType = $('sensorTypeSelect').value;
            const value = Number($('sensorValueInput').value);
            const firstTaskId = state.assignedTasks.length ? state.assignedTasks[0].id : null;

            try {
                const res = await apiFetch('/api/v1/sensors/ingest', {
                    method: 'POST',
                    body: {
                        deviceId: deviceId,
                        sensorType: sensorType,
                        value: value,
                        timestamp: Date.now(),
                        taskId: firstTaskId
                    }
                });
                const box = $('sensorIngestResultBox');
                const cls = res.accepted ? 'badge-success' : (res.outlier ? 'badge-warn' : 'badge-danger');
                box.innerHTML = '<span class="badge ' + cls + '">' + escapeHtml(res.status) + '</span> ' +
                    '<span>' + escapeHtml(res.reason || '') + '</span>' +
                    (res.data ? (' · <span class="mono">' + escapeHtml(res.data.sensorType) + '=' + fmtNum(res.data.value, 2) + '</span>') : '');
                box.classList.remove('hidden');
                showToast('传感器数据上报状态: ' + res.status, res.accepted ? 'success' : 'warn');
            } catch (err) {
                showToast('传感器上报失败: ' + err.message, 'error');
            }
        });

        $('btnQuerySensorSummary').addEventListener('click', async () => {
            const deviceId = state.workerId || 'browser-guest-device';
            const sensorType = $('sensorTypeSelect').value;
            try {
                const s = await apiFetch('/api/v1/sensors/' + encodeURIComponent(deviceId) + '/summary?sensorType=' + encodeURIComponent(sensorType));
                const box = $('sensorSummaryBox');
                box.innerHTML =
                    '<div class="summary-cell"><span>样本数 Count</span><strong>' + escapeHtml(s.count) + '</strong></div>' +
                    '<div class="summary-cell"><span>均值 Mean</span><strong>' + fmtNum(s.mean, 2) + '</strong></div>' +
                    '<div class="summary-cell"><span>最新 Latest</span><strong>' + fmtNum(s.latest, 2) + '</strong></div>' +
                    '<div class="summary-cell"><span>最小值 Min</span><strong>' + fmtNum(s.min, 2) + '</strong></div>' +
                    '<div class="summary-cell"><span>最大值 Max</span><strong>' + fmtNum(s.max, 2) + '</strong></div>' +
                    '<div class="summary-cell"><span>最新时间</span><strong>' + escapeHtml(fmtTime(s.latestTimestamp)) + '</strong></div>';
                box.classList.remove('hidden');
            } catch (err) {
                showToast('查询传感器聚合统计失败: ' + err.message, 'error');
            }
        });
    }

    async function initializeAuthenticatedWorkspace() {
        const savedId = localStorage.getItem(STORAGE_KEY_ID);
        selectNodeType('HUMAN');
        if (savedId) {
            state.workerId = savedId;
            await Promise.all([
                loadWorkerAssignments(true),
                loadWorkerTrajectory(),
                loadWorkerMedia(),
                loadPrivacyConfig()
            ]);
        } else {
            renderProfileView();
            renderTrajectoryPanel();
            renderInbox();
            renderCredibility();
            await loadPrivacyConfig();
        }
        state.workspaceBootstrapped = true;
        connectSse();
    }

    async function bootstrap() {
        applyTheme(localStorage.getItem(STORAGE_KEY_THEME) === 'light' ? 'light' : 'dark');
        $('wNickname').value = '西工大观测员-' + Math.floor(10 + Math.random() * 89);
        initMiniMapEvents();
        bindEvents();
        updateHttpsGpsHint();
        renderTrajectoryPanel();

        // Capture ?passcode=... from QR URL into sessionStorage and clean URL before checking auth
        capturePasscodeFromUrl();
        const hadCandidate = Boolean(state.passcode);
        const authStatus = await checkAuthStatus();

        if (authStatus && authStatus.enabled && !authStatus.authenticated) {
            state.passcode = '';
            try { sessionStorage.removeItem(STORAGE_KEY_PASSCODE); } catch (_se) { /* ignore */ }
            renderProfileView();
            renderInbox();
            renderCredibility();
            showAuthModal(hadCandidate ? '链接或缓存中的口令无效，请重新输入外场访问口令' : '');
            return;
        }

        await initializeAuthenticatedWorkspace();
    }

    document.addEventListener('DOMContentLoaded', bootstrap);
})();
