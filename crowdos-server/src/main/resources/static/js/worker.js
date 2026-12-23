'use strict';

(function () {
    const STORAGE_KEY_ID = 'crowdos_worker_id';
    const STORAGE_KEY_THEME = 'crowdos_theme';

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
        workerId: null,
        participant: null,
        nodeType: 'HUMAN',
        privacyConfig: null,
        assignedTasks: [],
        recentSubmissions: [],
        editingProfile: true,
        posX: 48.0,
        posY: 50.0,
        sse: null,
        sseRetryTimer: null,
        sseRetryDelay: 1500,
        refreshTimer: null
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

    async function apiFetch(url, options) {
        const opts = Object.assign({ headers: {} }, options || {});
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

    /* ================= Geolocation Mapping ================= */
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
            (pos) => {
                const lat = pos.coords.latitude;
                const lng = pos.coords.longitude;
                // Map Chang'an Campus [34.025..34.039, 108.756..108.774] or Youyi [34.238..34.248, 108.906..108.918]
                let wx, wy;
                if (lat >= 34.01 && lat <= 34.06 && lng >= 108.73 && lng <= 108.80) {
                    wx = ((lng - 108.756) / (108.774 - 108.756)) * 100;
                    wy = ((lat - 34.025) / (34.039 - 34.025)) * 100;
                } else if (lat >= 34.22 && lat <= 34.27 && lng >= 108.88 && lng <= 108.94) {
                    wx = ((lng - 108.906) / (108.918 - 108.906)) * 100;
                    wy = ((lat - 34.238) / (34.248 - 34.238)) * 100;
                } else {
                    // Graceful deterministic fold of arbitrary GPS coordinate into 10..90 campus grid
                    wx = 10 + (Math.abs(Math.sin(lng * 100)) * 80);
                    wy = 10 + (Math.abs(Math.cos(lat * 100)) * 80);
                }
                setSelectedCoords(wx, wy);
                showToast('浏览器定位成功，已映射至校园坐标 (' + state.posX.toFixed(1) + ', ' + state.posY.toFixed(1) + ')', 'success');
            },
            () => {
                applyFallback('定位权限未授予或无法获取 GPS');
            },
            { enableHighAccuracy: false, timeout: 4000, maximumAge: 60000 }
        );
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
                localStorage.removeItem(STORAGE_KEY_ID);
                state.workerId = null;
                state.participant = null;
                state.assignedTasks = [];
                state.recentSubmissions = [];
                state.editingProfile = true;
                renderProfileView();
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
        const form = $('workerProfileForm');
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
            form.classList.toggle('hidden', !state.editingProfile);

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
            form.classList.remove('hidden');
            submitBtn.textContent = '🚀 确认上线，开始接单';
        }
        updateWorkerStepper();
        renderPrivacyPreview();
        drawMiniMap();
    }

    function renderInbox() {
        const box = $('assignedTasksList');
        const countEl = $('inboxCount');
        if (countEl) countEl.textContent = String(state.assignedTasks.length);
        if (!box) return;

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
                (isCat
                    ? (
                        '  <div class="cat-chips-row">' +
                        CATEGORY_QUICK_LABELS.map((lbl) => '<button type="button" class="cat-chip js-pick-cat" data-val="' + escapeHtml(lbl) + '">' + escapeHtml(lbl) + '</button>').join('') +
                        '  </div>' +
                        '  <div class="submit-row">' +
                        '    <input type="text" class="js-cat-input" placeholder="输入或点选分类标签...">' +
                        '    <button type="button" class="btn btn-primary btn-sm js-submit-task">提交标签</button>' +
                        '  </div>'
                    )
                    : (
                        '  <div class="submit-row">' +
                        '    <input type="number" step="0.1" class="js-num-input" placeholder="输入观测数值 (如 58.2)">' +
                        '    <button type="button" class="btn btn-mic btn-sm js-mic-sample">🎤 麦克风采样 (dB)</button>' +
                        '  </div>' +
                        '  <div class="mic-meter-bar hidden js-mic-meter"><div class="mic-meter-fill"></div></div>' +
                        '  <div class="submit-row">' +
                        '    <input type="text" class="js-payload-input" placeholder="备注信息 (可选)">' +
                        '    <button type="button" class="btn btn-primary btn-sm js-submit-task">提交采集数据</button>' +
                        '  </div>'
                    )
                ) +
                '</article>'
            );
        }).join('');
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
        if (!body) return;
        if (state.recentSubmissions.length === 0) {
            body.innerHTML = '<tr><td colspan="3" class="muted center">暂无提交记录</td></tr>';
            return;
        }
        body.innerHTML = state.recentSubmissions.slice(0, 15).map((sub) => {
            const val = sub.numericValue != null
                ? fmtNum(sub.numericValue, 2)
                : (sub.categoryValue || sub.payload || '—');
            return (
                '<tr>' +
                '  <td class="mono">' + escapeHtml(sub.taskId) + '</td>' +
                '  <td class="mono">' + escapeHtml(val) + '</td>' +
                '  <td class="mono muted">' + escapeHtml(fmtTime(sub.timestamp)) + '</td>' +
                '</tr>'
            );
        }).join('');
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
        banner.innerHTML = html;
        banner.classList.remove('hidden');
    }

    /* ================= SSE Auto-Refresh ================= */
    function connectSse() {
        if (state.sse) {
            try { state.sse.close(); } catch (_e) { /* ignore */ }
            state.sse = null;
        }
        if (state.sseRetryTimer) {
            clearTimeout(state.sseRetryTimer);
            state.sseRetryTimer = null;
        }

        const dot = $('wSseDot');
        const txt = $('wSseText');
        try {
            const es = new EventSource('/api/v1/events/stream');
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
            localStorage.removeItem(STORAGE_KEY_ID);
            state.workerId = null;
            state.participant = null;
            state.assignedTasks = [];
            state.recentSubmissions = [];
            state.editingProfile = true;
            $('lastSubmissionBanner').classList.add('hidden');
            renderProfileView();
            renderInbox();
            renderCredibility();
            showToast('已切换身份，可注册新工人上线', 'info');
        });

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
                    localStorage.setItem(STORAGE_KEY_ID, created.id);
                    showToast('上线成功！工人 ID: ' + created.id + ' (' + getNodeTypeMeta(created.nodeType).label + ')', 'success');
                    await Promise.all([loadWorkerAssignments(true), loadPrivacyConfig()]);
                }
            } catch (err) {
                showToast('保存失败: ' + err.message, 'error');
            }
        });

        $('btnRefreshInbox').addEventListener('click', () => loadWorkerAssignments(false));

        // Task inbox delegation
        $('assignedTasksList').addEventListener('click', async (e) => {
            const card = e.target.closest('.task-card');
            if (!card) return;
            const taskId = card.dataset.taskId;
            const taskType = String(card.dataset.taskType || 'NUMERIC').toUpperCase();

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
                const payload = {
                    participantId: state.workerId,
                    autoEvaluate: true,
                    evaluationMethod: taskType === 'CATEGORICAL' ? 'majority' : 'truth-discovery'
                };
                if (taskType === 'CATEGORICAL') {
                    const catVal = (card.querySelector('.js-cat-input') || {}).value;
                    if (!catVal || !catVal.trim()) {
                        showToast('请输入或选择一个分类标签', 'warn');
                        return;
                    }
                    payload.categoryValue = catVal.trim();
                } else {
                    const rawNum = (card.querySelector('.js-num-input') || {}).value;
                    const num = Number(rawNum);
                    if (rawNum === '' || Number.isNaN(num)) {
                        showToast('请输入有效数值或使用麦克风采样', 'warn');
                        return;
                    }
                    payload.numericValue = num;
                    const note = (card.querySelector('.js-payload-input') || {}).value;
                    if (note && note.trim()) payload.payload = note.trim();
                }

                submitBtn.disabled = true;
                try {
                    const ack = await apiFetch('/api/v1/tasks/' + encodeURIComponent(taskId) + '/submissions', {
                        method: 'POST',
                        body: payload
                    });
                    showSubmissionAck(ack);
                    showToast('任务 ' + taskId + ' 数据提交成功！', 'success');
                    await loadWorkerAssignments(true);
                } catch (err) {
                    showToast('提交失败: ' + err.message, 'error');
                } finally {
                    submitBtn.disabled = false;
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

    async function bootstrap() {
        applyTheme(localStorage.getItem(STORAGE_KEY_THEME) === 'light' ? 'light' : 'dark');
        $('wNickname').value = '西工大观测员-' + Math.floor(10 + Math.random() * 89);
        initMiniMapEvents();
        bindEvents();

        const savedId = localStorage.getItem(STORAGE_KEY_ID);
        selectNodeType('HUMAN');
        if (savedId) {
            state.workerId = savedId;
            await Promise.all([loadWorkerAssignments(true), loadPrivacyConfig()]);
        } else {
            renderProfileView();
            renderInbox();
            renderCredibility();
            await loadPrivacyConfig();
        }
        connectSse();
    }

    document.addEventListener('DOMContentLoaded', bootstrap);
})();
