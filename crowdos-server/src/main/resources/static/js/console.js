'use strict';

(function () {
    const NWPU_LANDMARKS = [
        { name: '图书馆', en: 'Library', x: 50, y: 52 },
        { name: '启真楼', en: 'Qizhen Hall', x: 32, y: 34 },
        { name: '翱翔体育馆', en: 'Aoxiang Gym', x: 74, y: 28 },
        { name: '南山艺堂', en: 'Nanshan Theater', x: 24, y: 72 },
        { name: '云天苑', en: 'Yuntian Yard', x: 78, y: 76 }
    ];

    const NWPU_CAMPUSES = {
        changan: {
            label: '长安校区',
            center: [34.032, 108.765],
            latMin: 34.025,
            latMax: 34.039,
            lngMin: 108.756,
            lngMax: 108.774,
            zoom: 16
        },
        youyi: {
            label: '友谊校区',
            center: [34.243, 108.912],
            latMin: 34.238,
            latMax: 34.248,
            lngMin: 108.906,
            lngMax: 108.918,
            zoom: 16
        }
    };

    const SSE_NAMED_EVENTS = [
        'connected',
        'crowdos-event',
        'event',
        'TASK_CREATED',
        'TASK_DELETED',
        'PARTICIPANT_REGISTERED',
        'PARTICIPANT_UPDATED',
        'ALGORITHM_CHANGED',
        'TASKS_DISPATCHED',
        'SUBMISSION_RECEIVED',
        'TRO_EVALUATED',
        'REWARDS_SETTLED',
        'SENSOR_INGESTED',
        'PRESET_LOADED',
        'VIRTUAL_WORKERS_SPAWNED',
        'HYBRID_STEP',
        'SYSTEM_RESET',
        'BENCHMARK_COMPLETED'
    ];

    const BENCHMARK_METRICS = {
        completionRate: {
            label: '完成率 Completion Rate (%)',
            higherBetter: true,
            getValue: (r) => (typeof r.completionRate === 'number' ? r.completionRate * 100 : null),
            format: (v) => (v == null ? 'N/A' : v.toFixed(1) + '%')
        },
        totalTravelDistance: {
            label: '总移动距离 Total Travel Distance',
            higherBetter: false,
            getValue: (r) => (typeof r.totalTravelDistance === 'number' ? r.totalTravelDistance : null),
            format: (v) => (v == null ? 'N/A' : v.toFixed(2))
        },
        totalCost: {
            label: '总成本 Total Cost',
            higherBetter: false,
            getValue: (r) => (typeof r.totalCost === 'number' ? r.totalCost : null),
            format: (v) => (v == null ? 'N/A' : v.toFixed(2))
        },
        truthMae: {
            label: '真值误差 Truth MAE',
            higherBetter: false,
            getValue: (r) => (typeof r.truthMae === 'number' && !Number.isNaN(r.truthMae) ? r.truthMae : null),
            format: (v) => (v == null ? 'N/A' : v.toFixed(3))
        },
        runtimeMillis: {
            label: '运行耗时 Runtime (ms)',
            higherBetter: false,
            getValue: (r) => (typeof r.runtimeMillis === 'number' ? r.runtimeMillis : null),
            format: (v) => (v == null ? 'N/A' : v.toFixed(2) + ' ms')
        }
    };

    const state = {
        theme: 'dark',
        viewMode: 'canvas',
        campus: 'changan',
        algorithms: [],
        algorithmMap: new Map(),
        activeAlgorithm: 'DefaultAlgo',
        activeMetadata: null,
        snapshot: {
            health: null,
            tasks: [],
            participants: [],
            assignments: [],
            leaderboard: [],
            recentEvents: []
        },
        events: [],
        seenEventIds: new Set(),
        eventsPaused: false,
        eventTypeFilter: 'ALL',
        taskFilter: 'ALL',
        taskSearch: '',
        workerFilter: 'ALL',
        selectedBenchAlgos: new Set(),
        benchmarkResponse: null,
        benchMetric: 'completionRate',
        autoStepTimer: null,
        sse: null,
        sseConnected: false,
        sseRetryDelay: 1500,
        sseRetryTimer: null,
        refreshDebounceTimer: null,
        canvas: {
            zoom: 1,
            panX: 0,
            panY: 0,
            dragging: false,
            dragMoved: false,
            dragStartX: 0,
            dragStartY: 0,
            panStartX: 0,
            panStartY: 0,
            pickedPoint: null,
            hoveredItem: null,
            showRadius: true,
            showDag: true,
            showEdges: true
        },
        leaflet: {
            loaded: false,
            loading: false,
            map: null,
            layerGroup: null
        }
    };

    const $ = (id) => document.getElementById(id);

    const ALGO_ZH_HINTS = {
        DefaultAlgo: '默认就近分配',
        T_Most: '经典贪心基线',
        T_Random: '随机对照基线',
        PTMost: '概率优先基线',
        GGA_I: '全局遗传基线',
        STCorrelatedMTA: '时空关联多任务',
        CompactDAG: 'DAG依赖任务流',
        OnlineMultiSkill: '在线多技能匹配',
        RobustTA: '抗爽约鲁棒调度',
        TaskMe: '移动轨迹感知',
        PrivacyTruthfulAuction: '隐私保护拍卖'
    };

    const EVENT_ZH_LABELS = {
        CONNECTED: '实时通道已连接',
        TASK_CREATED: '新建任务',
        TASK_DELETED: '删除任务',
        PARTICIPANT_REGISTERED: '工人上线',
        PARTICIPANT_UPDATED: '工人更新',
        ALGORITHM_CHANGED: '切换算法',
        TASKS_DISPATCHED: '算法派单',
        TASK_ASSIGNED: '任务分配',
        SUBMISSION_RECEIVED: '收到数据上报',
        TRO_EVALUATED: 'TRO 真值质检',
        QUALITY_EVALUATED: '质量评估',
        REWARDS_SETTLED: '奖励结算',
        REWARD_ALLOCATED: '发放激励',
        SENSOR_INGESTED: '传感器读数',
        PRESET_LOADED: '加载演示场景',
        VIRTUAL_WORKERS_SPAWNED: '添加虚拟工人',
        HYBRID_STEP: '模拟采集推进',
        SYSTEM_RESET: '清空重置',
        BENCHMARK_COMPLETED: '算法对比完成'
    };

    function formatTaskStatusZh(status) {
        const s = String(status || 'READY').toUpperCase();
        if (s === 'COMPLETED') return '已完成';
        if (s === 'IN_PROGRESS') return '采集中';
        return '待派单';
    }

    function formatTaskTypeZh(type) {
        return String(type || 'NUMERIC').toUpperCase() === 'CATEGORICAL' ? '分类任务' : '数值采集';
    }

    function formatWorkerKindZh(kind) {
        return String(kind || '').toUpperCase() === 'HUMAN' ? '真人' : '虚拟';
    }

    function formatWorkerStatusZh(status) {
        const s = String(status || 'AVAILABLE').toUpperCase();
        if (s === 'BUSY') return '忙碌';
        if (s === 'DISABLED') return '离线';
        return '接单中';
    }

    function formatEventTypeZh(type) {
        const key = String(type || 'EVENT').toUpperCase();
        return EVENT_ZH_LABELS[key] || key;
    }

    function activateTab(tabName) {
        document.querySelectorAll('.tab-btn').forEach((b) => {
            const active = b.dataset.tab === tabName;
            b.classList.toggle('active', active);
            b.setAttribute('aria-selected', String(active));
        });
        document.querySelectorAll('.tab-pane').forEach((p) => {
            p.classList.toggle('active', p.id === 'pane-' + tabName);
        });
    }

    function escapeHtml(str) {
        if (str === null || str === undefined) {
            return '';
        }
        return String(str)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#39;');
    }

    function fmtNum(val, digits) {
        if (val === null || val === undefined || Number.isNaN(Number(val))) {
            return '—';
        }
        return Number(val).toFixed(digits === undefined ? 2 : digits);
    }

    function fmtTime(ts) {
        if (!ts) {
            return '--:--:--';
        }
        const d = new Date(ts);
        const pad = (n, len) => String(n).padStart(len || 2, '0');
        return pad(d.getHours()) + ':' + pad(d.getMinutes()) + ':' + pad(d.getSeconds()) + '.' + pad(d.getMilliseconds(), 3);
    }

    function showToast(message, type) {
        const container = $('toastContainer');
        if (!container) {
            return;
        }
        const toast = document.createElement('div');
        toast.className = 'toast ' + (type || 'info');
        toast.textContent = message;
        container.appendChild(toast);
        setTimeout(() => {
            toast.style.opacity = '0';
            toast.style.transition = 'opacity 200ms ease';
            setTimeout(() => toast.remove(), 220);
        }, 3600);
    }

    async function apiFetch(url, options) {
        const opts = Object.assign({ headers: {} }, options || {});
        if (opts.body && typeof opts.body === 'object' && !(opts.body instanceof FormData)) {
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
            const msg = (json && (json.message || json.error)) || ('HTTP ' + res.status + ' ' + res.statusText);
            throw new Error(msg);
        }
        return json;
    }

    /* ================= Theme Management ================= */
    function initTheme() {
        const saved = localStorage.getItem('crowdos_theme');
        applyTheme(saved === 'light' ? 'light' : 'dark');
    }

    function applyTheme(theme) {
        state.theme = theme;
        document.documentElement.setAttribute('data-theme', theme);
        localStorage.setItem('crowdos_theme', theme);
        const icon = $('themeIcon');
        const label = $('themeLabel');
        if (icon && label) {
            icon.textContent = theme === 'dark' ? '☀️' : '🌙';
            label.textContent = theme === 'dark' ? '浅色' : '深色';
        }
        renderCanvas();
    }

    /* ================= Algorithms & PaperReference ================= */
    async function loadAlgorithms() {
        try {
            const [catalogResp, activeResp] = await Promise.all([
                apiFetch('/api/v1/algorithms'),
                apiFetch('/api/v1/algorithms/active').catch(() => null)
            ]);

            const algos = (catalogResp && Array.isArray(catalogResp.algorithms)) ? catalogResp.algorithms : [];
            state.algorithms = algos;
            state.algorithmMap.clear();
            algos.forEach((entry) => state.algorithmMap.set(entry.name, entry));

            if (activeResp && activeResp.activeAlgorithm) {
                state.activeAlgorithm = activeResp.activeAlgorithm;
                state.activeMetadata = activeResp.metadata || null;
            } else if (catalogResp && catalogResp.activeAlgorithm) {
                state.activeAlgorithm = catalogResp.activeAlgorithm;
            }

            if (state.selectedBenchAlgos.size === 0) {
                algos.forEach((a) => state.selectedBenchAlgos.add(a.name));
            }

            renderAlgorithmSelect();
            renderPaperReferenceBadge();
            renderBenchmarkAlgoChips();
        } catch (err) {
            showToast('加载算法列表失败: ' + err.message, 'error');
        }
    }

    function renderAlgorithmSelect() {
        const builtInGroup = $('algoGroupBuiltin');
        const paperGroup = $('algoGroupPaper');
        const select = $('algoSelect');
        if (!builtInGroup || !paperGroup || !select) {
            return;
        }
        builtInGroup.innerHTML = '';
        paperGroup.innerHTML = '';

        state.algorithms.forEach((entry) => {
            const opt = document.createElement('option');
            opt.value = entry.name;
            const zhHint = ALGO_ZH_HINTS[entry.name] ? (' · ' + ALGO_ZH_HINTS[entry.name]) : '';
            const tag = entry.hasPaperReference && entry.venue
                ? ' [' + entry.venue + (entry.year ? ' ' + entry.year : '') + ']'
                : '';
            opt.textContent = entry.name + zhHint + tag;
            if (entry.builtIn && !entry.hasPaperReference) {
                builtInGroup.appendChild(opt);
            } else {
                paperGroup.appendChild(opt);
            }
        });

        if (state.activeAlgorithm) {
            select.value = state.activeAlgorithm;
        }
    }

    function renderPaperReferenceBadge() {
        const entry = state.algorithmMap.get(state.activeAlgorithm);
        const meta = state.activeMetadata && state.activeMetadata.name === state.activeAlgorithm
            ? state.activeMetadata
            : null;

        const hasPaper = Boolean((entry && entry.hasPaperReference) || (meta && meta.hasPaperReference));
        const venue = (entry && entry.venue) || (meta && meta.venue) || '';
        const year = (entry && entry.year) || (meta && meta.year) || 0;
        const category = (entry && entry.category) || (meta && meta.category) || (hasPaper ? 'NWPU Paper' : 'Built-in Baseline');
        const paperTitle = (entry && entry.paperTitle) || (meta && meta.paperTitle) || '';
        const authors = (entry && entry.authors) || (meta && meta.authors) || '';
        const summary = (entry && entry.summary) || (meta && meta.summary) || '';
        const constraints = (entry && Array.isArray(entry.supportedConstraints)) ? entry.supportedConstraints : [];

        const pill = $('paperVenuePill');
        const catTag = $('paperCategoryTag');
        if (pill) {
            pill.className = 'paper-pill ' + (hasPaper ? 'paper' : 'baseline');
            pill.textContent = hasPaper
                ? ('📄 ' + (venue || '顶刊论文') + (year > 0 ? ' ' + year : ''))
                : '内置基准';
        }
        if (catTag) {
            catTag.textContent = category;
        }

        const popVenue = $('popVenueBadge');
        const popYear = $('popYear');
        const popTitle = $('popTitle');
        const popAuthors = $('popAuthors');
        const popSummary = $('popSummary');
        const popConstraints = $('popConstraints');

        if (popVenue) {
            popVenue.textContent = hasPaper ? (venue || 'NWPU Top-Venue') : 'Built-in Baseline';
        }
        if (popYear) {
            popYear.textContent = year > 0 ? (year + ' · ' + category) : category;
        }
        if (popTitle) {
            popTitle.textContent = paperTitle || (state.activeAlgorithm + ' — CrowdOS 内置调度算法');
        }
        if (popAuthors) {
            popAuthors.textContent = authors ? ('Authors: ' + authors) : 'CrowdOS Kernel Built-in Scheduler';
        }
        if (popSummary) {
            popSummary.textContent = summary || '内置经典群智感知任务分配基线算法，适用于通用对照评测。';
        }
        if (popConstraints) {
            popConstraints.innerHTML = constraints.map((c) =>
                '<span class="badge badge-neutral">' + escapeHtml(c) + '</span>'
            ).join('');
        }
    }

    async function switchActiveAlgorithm(algoName) {
        if (!algoName) {
            return;
        }
        try {
            const resp = await apiFetch('/api/v1/algorithms/active', {
                method: 'PUT',
                body: { algorithm: algoName }
            });
            state.activeAlgorithm = resp.activeAlgorithm || algoName;
            state.activeMetadata = resp.metadata || null;
            const select = $('algoSelect');
            if (select) {
                select.value = state.activeAlgorithm;
            }
            const kpiAlgo = $('kpiActiveAlgo');
            if (kpiAlgo) {
                kpiAlgo.textContent = state.activeAlgorithm;
            }
            renderPaperReferenceBadge();
            showToast('已切换调度算法为 ' + state.activeAlgorithm, 'success');
        } catch (err) {
            showToast('切换算法失败: ' + err.message, 'error');
            const select = $('algoSelect');
            if (select) {
                select.value = state.activeAlgorithm;
            }
        }
    }

    /* ================= Snapshot & State Sync ================= */
    async function refreshSnapshot() {
        try {
            const snap = await apiFetch('/api/v1/system/snapshot');
            applySnapshot(snap);
        } catch (err) {
            updateHealthOffline(err.message);
        }
    }

    function scheduleSnapshotRefresh() {
        if (state.refreshDebounceTimer) {
            clearTimeout(state.refreshDebounceTimer);
        }
        state.refreshDebounceTimer = setTimeout(() => {
            refreshSnapshot();
        }, 180);
    }

    function applySnapshot(snap) {
        if (!snap) {
            return;
        }
        state.snapshot = {
            health: snap.health || null,
            tasks: Array.isArray(snap.tasks) ? snap.tasks : [],
            participants: Array.isArray(snap.participants) ? snap.participants : [],
            assignments: Array.isArray(snap.assignments) ? snap.assignments : [],
            leaderboard: Array.isArray(snap.leaderboard) ? snap.leaderboard : [],
            recentEvents: Array.isArray(snap.recentEvents) ? snap.recentEvents : []
        };

        if (state.snapshot.health && state.snapshot.health.activeAlgorithm) {
            const nextAlgo = state.snapshot.health.activeAlgorithm;
            if (nextAlgo !== state.activeAlgorithm) {
                state.activeAlgorithm = nextAlgo;
                const sel = $('algoSelect');
                if (sel) {
                    sel.value = nextAlgo;
                }
                renderPaperReferenceBadge();
            }
        }

        if (state.snapshot.recentEvents.length > 0) {
            const sorted = state.snapshot.recentEvents.slice().sort((a, b) => (a.timestamp || 0) - (b.timestamp || 0));
            sorted.forEach((ev) => ingestEvent(ev, false));
            renderEvents();
        }

        renderHealthKpis();
        renderGuidedWorkflowState();
        renderTasks();
        renderWorkersAndLeaderboard();
        renderCanvas();
        if (state.viewMode === 'map' && state.leaflet.loaded) {
            renderLeafletMarkers();
        }
    }

    /* ================= Beginner-Friendly 4-Step Workflow State ================= */
    function renderGuidedWorkflowState() {
        const tasks = state.snapshot.tasks || [];
        const workers = state.snapshot.participants || [];
        const edges = state.snapshot.assignments || [];
        const completedTasks = tasks.filter((t) => String(t.status || '').toUpperCase() === 'COMPLETED');
        const readyTasks = tasks.filter((t) => String(t.status || '').toUpperCase() === 'READY');
        const totalAnomalies = completedTasks.reduce((sum, t) => {
            const list = t.qualityReport && Array.isArray(t.qualityReport.anomalyParticipantIds)
                ? t.qualityReport.anomalyParticipantIds
                : [];
            return sum + list.length;
        }, 0);

        // Toggle empty-canvas welcome card automatically
        const overlay = $('emptyCanvasOverlay');
        if (overlay) {
            overlay.classList.toggle('hidden', tasks.length > 0 || workers.length > 0);
        }

        // Compute current recommended workflow step (1..4)
        let currentStep = 1;
        if (tasks.length === 0 && workers.length === 0) {
            currentStep = 1;
        } else if (edges.length === 0 && completedTasks.length === 0) {
            currentStep = 2;
        } else if (completedTasks.length === 0 || completedTasks.length < tasks.length) {
            currentStep = 3;
        } else {
            currentStep = 4;
        }

        for (let i = 1; i <= 4; i++) {
            const card = $('stepCard' + i);
            if (!card) continue;
            card.classList.remove('is-current', 'is-done');
            if (i < currentStep) {
                card.classList.add('is-done');
            } else if (i === currentStep) {
                card.classList.add('is-current');
            }
        }
        if (completedTasks.length > 0 && $('stepCard4')) {
            $('stepCard4').classList.add(completedTasks.length === tasks.length ? 'is-done' : 'is-current');
        }

        // Step 4 summary
        const troSum = $('guideTroSummary');
        if (troSum) {
            if (tasks.length === 0) {
                troSum.textContent = '等待加载场景';
            } else if (completedTasks.length === 0) {
                troSum.textContent = '等待数据上报 (0/' + tasks.length + ')';
            } else {
                troSum.textContent = '完成 ' + completedTasks.length + '/' + tasks.length +
                    (totalAnomalies > 0 ? (' · 拦异常 ' + totalAnomalies + ' 人') : ' · 已发奖励');
            }
        }

        // Dynamic plain-Chinese coach narrative & primary next button
        const badge = $('coachStepBadge');
        const hint = $('guideHintText');
        const nextBtn = $('btnCoachNext');
        if (!hint || !nextBtn) return;

        if (currentStep === 1) {
            if (badge) badge.textContent = '第 1 步 / 4';
            hint.textContent = '地图目前是空的：点右侧按钮一键体验完整流程，或在上方第 ① 步加载「校园噪声监测」场景。';
            nextBtn.textContent = '🚀 一键看完整效果';
            nextBtn.dataset.action = 'tour';
        } else if (currentStep === 2) {
            if (badge) badge.textContent = '第 2 步 / 4';
            hint.textContent = '地图上已就位 ' + tasks.length + ' 个任务和 ' + workers.length + ' 位工人！现在点「一键派单」，看算法如何在地图上自动连线分配。';
            nextBtn.textContent = '⚡ 执行第 2 步：一键派单';
            nextBtn.dataset.action = 'dispatch';
        } else if (currentStep === 3) {
            if (badge) badge.textContent = '第 3 步 / 4';
            hint.textContent = '已画出 ' + edges.length + ' 条派单连线（已完成 ' + completedTasks.length + '/' + tasks.length + ' 任务）。点「模拟上报 1 轮」看工人提交数据并触发真值质检，或点右上角「我来当工人」亲自体验！';
            nextBtn.textContent = readyTasks.length > 0 ? '▶ 继续模拟上报' : '▶ 执行第 3 步：模拟上报 1 轮';
            nextBtn.dataset.action = 'step';
        } else {
            if (badge) badge.textContent = '🎉 全流程完成';
            hint.textContent = '全部 ' + completedTasks.length + ' 个任务已完成真值发现与奖励结算' +
                (totalAnomalies > 0 ? ('（精准拦截 ' + totalAnomalies + ' 次恶意造假）') : '') +
                '！可在右侧查看质检详情、信誉榜，或试试「11算法对比」。';
            nextBtn.textContent = '📊 去 11 算法对比实验室';
            nextBtn.dataset.action = 'benchmark';
        }
    }

    async function runOneClickGuidedTour() {
        closeHelpModal();
        stopAutoStep();
        const tourBtn = $('btnOneClickTour');
        const coachBtn = $('btnCoachNext');
        if (tourBtn) tourBtn.disabled = true;
        if (coachBtn) coachBtn.disabled = true;
        try {
            showToast('正在加载西工大校园监测场景，并切换至顶刊算法 RobustTA...', 'info');
            await apiFetch('/api/v1/hybrid/preset', {
                method: 'POST',
                body: { preset: 'CAMPUS_MCS', seed: 42, clearExisting: true }
            });
            await switchActiveAlgorithm('RobustTA');
            await apiFetch('/api/v1/tasks/dispatch', { method: 'POST', body: {} });
            const step1 = await apiFetch('/api/v1/hybrid/step', {
                method: 'POST',
                body: { autoDispatch: true, autoEvaluate: true, evaluationMethod: 'truth-discovery' }
            });
            const step2 = await apiFetch('/api/v1/hybrid/step', {
                method: 'POST',
                body: { autoDispatch: true, autoEvaluate: true, evaluationMethod: 'truth-discovery' }
            });
            if (step2 && step2.snapshot) {
                applySnapshot(step2.snapshot);
            } else if (step1 && step1.snapshot) {
                applySnapshot(step1.snapshot);
            } else {
                await refreshSnapshot();
            }
            activateTab('tasks');
            showToast('🎉 完整演示已跑通！地图上已展示派单连线与工人移动，右侧可查看真值发现与奖励结果。', 'success');
        } catch (err) {
            showToast('一键演示失败: ' + err.message, 'error');
        } finally {
            if (tourBtn) tourBtn.disabled = false;
            if (coachBtn) coachBtn.disabled = false;
        }
    }

    function openHelpModal() {
        const modal = $('helpModalBackdrop');
        if (modal) modal.classList.remove('hidden');
    }

    function closeHelpModal() {
        const modal = $('helpModalBackdrop');
        if (modal) modal.classList.add('hidden');
    }

    function updateHealthOffline(_reason) {
        const dot = $('ssePulseDot');
        const txt = $('healthStatusText');
        if (dot) {
            dot.className = 'pulse-dot offline';
        }
        if (txt) {
            txt.textContent = '服务离线';
        }
    }

    function renderHealthKpis() {
        const h = state.snapshot.health;
        const dot = $('ssePulseDot');
        const healthTxt = $('healthStatusText');
        const sseTxt = $('sseStatusText');

        if (h) {
            if ($('sysVersionBadge') && h.version) {
                $('sysVersionBadge').textContent = 'v' + h.version;
            }
            if (dot) {
                dot.className = 'pulse-dot ' + (state.sseConnected ? 'online' : 'connecting');
            }
            if (healthTxt) {
                healthTxt.textContent = h.status || 'UP';
            }
            if (sseTxt) {
                sseTxt.textContent = state.sseConnected ? 'SSE 实时' : 'SSE 重连中';
            }
            if ($('kpiActiveTasks')) {
                $('kpiActiveTasks').textContent = h.activeTasks + ' / ' + h.totalTasks;
                $('kpiActiveTasks').parentElement.title = '活跃: ' + h.activeTasks + ' · 已完成: ' + h.completedTasks + ' · 总计: ' + h.totalTasks;
            }
            if ($('kpiWorkers')) {
                $('kpiWorkers').innerHTML = escapeHtml(h.onlineParticipants) +
                    ' <small>(' + escapeHtml(h.humanParticipants) + '人/' + escapeHtml(h.virtualParticipants) + '虚)</small>';
            }
            if ($('kpiActiveAlgo')) {
                $('kpiActiveAlgo').textContent = h.activeAlgorithm || state.activeAlgorithm;
            }
            if ($('kpiStorageMode')) {
                $('kpiStorageMode').textContent = h.storageType || 'JSON';
                $('kpiStorageMode').parentElement.title = '存储目录: ' + (h.storageDir || '');
            }
            if ($('sseSubCount')) {
                $('sseSubCount').textContent = String(h.sseSubscribers != null ? h.sseSubscribers : 0);
            }
        }
        if ($('tabCountTasks')) {
            $('tabCountTasks').textContent = String(state.snapshot.tasks.length);
        }
        if ($('tabCountWorkers')) {
            $('tabCountWorkers').textContent = String(state.snapshot.participants.length);
        }
        if ($('tabCountEvents')) {
            $('tabCountEvents').textContent = String(state.events.length);
        }
    }

    /* ================= SSE Live Stream ================= */
    function connectSse() {
        if (state.sse) {
            try {
                state.sse.close();
            } catch (_e) {
                // ignore
            }
            state.sse = null;
        }
        if (state.sseRetryTimer) {
            clearTimeout(state.sseRetryTimer);
            state.sseRetryTimer = null;
        }

        try {
            const es = new EventSource('/api/v1/events/stream');
            state.sse = es;

            es.onopen = () => {
                state.sseConnected = true;
                state.sseRetryDelay = 1500;
                renderHealthKpis();
            };

            const handleIncoming = (rawEvent, fallbackType) => {
                if (!rawEvent || !rawEvent.data) {
                    return;
                }
                let payload = null;
                try {
                    payload = JSON.parse(rawEvent.data);
                } catch (_e) {
                    payload = {
                        eventId: 'raw-' + Date.now() + '-' + Math.random().toString(36).slice(2, 6),
                        type: fallbackType || rawEvent.type || 'MESSAGE',
                        timestamp: Date.now(),
                        summary: String(rawEvent.data),
                        data: {}
                    };
                }
                if (!payload.type) {
                    payload.type = fallbackType || rawEvent.type || 'EVENT';
                }
                if (payload.type === 'connected' && !payload.summary) {
                    const subs = payload.subscribers != null ? payload.subscribers : 1;
                    payload.summary = 'SSE 实时通道已连接（当前活跃订阅数: ' + subs + '）';
                    payload.data = { status: payload.status || 'connected', subscribers: subs };
                    if ($('sseSubCount')) {
                        $('sseSubCount').textContent = String(subs);
                    }
                }
                if (!payload.timestamp) {
                    payload.timestamp = Date.now();
                }
                if (!payload.eventId) {
                    payload.eventId = (rawEvent.lastEventId || payload.type) + '-' + payload.timestamp + '-' + (payload.summary || '').slice(0, 12);
                }

                const added = ingestEvent(payload, true);
                if (added && payload.type !== 'connected' && payload.type !== 'CONNECTED') {
                    scheduleSnapshotRefresh();
                }
            };

            es.onmessage = (ev) => handleIncoming(ev, 'EVENT');

            SSE_NAMED_EVENTS.forEach((eventName) => {
                es.addEventListener(eventName, (ev) => {
                    if (eventName === 'connected') {
                        state.sseConnected = true;
                        renderHealthKpis();
                    }
                    handleIncoming(ev, eventName);
                });
            });

            es.onerror = () => {
                state.sseConnected = false;
                renderHealthKpis();
                try {
                    es.close();
                } catch (_e) {
                    // ignore
                }
                state.sse = null;
                const delay = state.sseRetryDelay;
                state.sseRetryDelay = Math.min(state.sseRetryDelay * 1.8, 10000);
                state.sseRetryTimer = setTimeout(connectSse, delay);
            };
        } catch (_err) {
            state.sseConnected = false;
            renderHealthKpis();
        }
    }

    function ingestEvent(payload, shouldRender) {
        if (!payload) {
            return false;
        }
        const key = payload.eventId || (payload.type + '|' + payload.timestamp + '|' + payload.summary);
        if (state.seenEventIds.has(key)) {
            return false;
        }
        state.seenEventIds.add(key);

        if (state.eventsPaused && shouldRender) {
            return true;
        }
        state.events.unshift(payload);
        if (state.events.length > 200) {
            state.events.length = 200;
        }
        if (shouldRender) {
            renderEvents();
            if ($('tabCountEvents')) {
                $('tabCountEvents').textContent = String(state.events.length);
            }
        }
        return true;
    }

    function eventCardAccentClass(type) {
        const t = String(type || '').toUpperCase();
        if (t.includes('TRO') || t.includes('QUALITY') || t.includes('REWARD')) return 'ev-tro';
        if (t.includes('STEP') || t.includes('DISPATCH') || t.includes('ASSIGN')) return 'ev-purple';
        if (t.includes('DELETE') || t.includes('RESET')) return 'ev-danger';
        if (t.includes('ALGO') || t.includes('SENSOR')) return 'ev-warn';
        return '';
    }

    function renderEvents() {
        const list = $('eventStreamList');
        if (!list) {
            return;
        }
        const filtered = state.events.filter((ev) => {
            if (state.eventTypeFilter === 'ALL') return true;
            return String(ev.type || '').toUpperCase() === state.eventTypeFilter;
        });

        if (filtered.length === 0) {
            list.innerHTML = '<div class="empty-state">暂无运行动态。执行加载场景、派单或上报数据后，系统每一步处理过程都会实时记录在这里。</div>';
            return;
        }

        list.innerHTML = filtered.slice(0, 120).map((ev) => {
            const hasData = ev.data && Object.keys(ev.data).length > 0;
            return (
                '<div class="event-card ' + eventCardAccentClass(ev.type) + '">' +
                '  <div class="event-head">' +
                '    <span class="badge badge-info">' + escapeHtml(formatEventTypeZh(ev.type)) + '</span>' +
                '    <span class="event-time">' + escapeHtml(fmtTime(ev.timestamp)) + '</span>' +
                '  </div>' +
                '  <p class="event-summary">' + escapeHtml(ev.summary || '(无摘要)') + '</p>' +
                (hasData
                    ? ('  <details class="event-json-details"><summary>查看原始详情数据</summary>' +
                       '    <pre class="json-pre">' + escapeHtml(JSON.stringify(ev.data, null, 2)) + '</pre>' +
                       '  </details>')
                    : '') +
                '</div>'
            );
        }).join('');
    }

    /* ================= 2D High-DPI Spatial Canvas ================= */
    function getCanvasTransform(width, height) {
        const pad = 42;
        const availW = Math.max(80, width - pad * 2);
        const availH = Math.max(80, height - pad * 2);
        const baseScale = Math.min(availW, availH) / 100;
        const scale = baseScale * state.canvas.zoom;
        const originX = (width - 100 * scale) / 2 + state.canvas.panX;
        const originY = (height - 100 * scale) / 2 + state.canvas.panY;
        return { scale, originX, originY };
    }

    function worldToScreen(wx, wy, tf) {
        return {
            sx: tf.originX + wx * tf.scale,
            sy: tf.originY + (100 - wy) * tf.scale
        };
    }

    function screenToWorld(sx, sy, tf) {
        return {
            wx: (sx - tf.originX) / tf.scale,
            wy: 100 - (sy - tf.originY) / tf.scale
        };
    }

    function getTaskStatusColor(status) {
        const s = String(status || 'READY').toUpperCase();
        if (s === 'COMPLETED') return { stroke: '#10b981', fill: 'rgba(16, 185, 129, 0.14)', solid: '#10b981' };
        if (s === 'IN_PROGRESS') return { stroke: '#f59e0b', fill: 'rgba(245, 158, 11, 0.14)', solid: '#f59e0b' };
        return { stroke: '#38bdf8', fill: 'rgba(56, 189, 248, 0.12)', solid: '#38bdf8' };
    }

    function getReliabilityColor(rel) {
        if (rel >= 0.85) return '#34d399';
        if (rel >= 0.65) return '#38bdf8';
        return '#fbbf24';
    }

    function drawStar(ctx, cx, cy, spikes, outerR, innerR) {
        let rot = (Math.PI / 2) * 3;
        const step = Math.PI / spikes;
        ctx.beginPath();
        ctx.moveTo(cx, cy - outerR);
        for (let i = 0; i < spikes; i++) {
            ctx.lineTo(cx + Math.cos(rot) * outerR, cy + Math.sin(rot) * outerR);
            rot += step;
            ctx.lineTo(cx + Math.cos(rot) * innerR, cy + Math.sin(rot) * innerR);
            rot += step;
        }
        ctx.lineTo(cx, cy - outerR);
        ctx.closePath();
    }

    function drawArrow(ctx, x1, y1, x2, y2, color) {
        const dx = x2 - x1;
        const dy = y2 - y1;
        const len = Math.hypot(dx, dy);
        if (len < 12) return;
        const ux = dx / len;
        const uy = dy / len;
        const startX = x1 + ux * 12;
        const startY = y1 + uy * 12;
        const endX = x2 - ux * 14;
        const endY = y2 - uy * 14;

        ctx.save();
        ctx.strokeStyle = color;
        ctx.lineWidth = 1.6;
        ctx.setLineDash([5, 4]);
        ctx.beginPath();
        ctx.moveTo(startX, startY);
        ctx.lineTo(endX, endY);
        ctx.stroke();

        ctx.setLineDash([]);
        const headLen = 8;
        const angle = Math.atan2(endY - startY, endX - startX);
        ctx.fillStyle = color;
        ctx.beginPath();
        ctx.moveTo(endX, endY);
        ctx.lineTo(endX - headLen * Math.cos(angle - Math.PI / 6), endY - headLen * Math.sin(angle - Math.PI / 6));
        ctx.lineTo(endX - headLen * Math.cos(angle + Math.PI / 6), endY - headLen * Math.sin(angle + Math.PI / 6));
        ctx.closePath();
        ctx.fill();
        ctx.restore();
    }

    function renderCanvas() {
        const canvas = $('spatialCanvas');
        if (!canvas || state.viewMode !== 'canvas') {
            return;
        }
        const rect = canvas.getBoundingClientRect();
        if (rect.width < 10 || rect.height < 10) {
            return;
        }
        const dpr = Math.min(window.devicePixelRatio || 1, 2);
        const targetW = Math.round(rect.width * dpr);
        const targetH = Math.round(rect.height * dpr);
        if (canvas.width !== targetW || canvas.height !== targetH) {
            canvas.width = targetW;
            canvas.height = targetH;
        }

        const ctx = canvas.getContext('2d');
        ctx.save();
        ctx.scale(dpr, dpr);

        const isDark = state.theme === 'dark';
        const bgColor = isDark ? '#09101f' : '#f8fbff';
        const gridColor = isDark ? 'rgba(148, 163, 184, 0.11)' : 'rgba(15, 23, 42, 0.08)';
        const borderColor = isDark ? 'rgba(56, 189, 248, 0.35)' : 'rgba(2, 132, 199, 0.35)';
        const labelColor = isDark ? '#94a3b8' : '#475569';
        const textMain = isDark ? '#f1f5f9' : '#0f172a';

        ctx.fillStyle = bgColor;
        ctx.fillRect(0, 0, rect.width, rect.height);

        const tf = getCanvasTransform(rect.width, rect.height);
        const topLeft = worldToScreen(0, 100, tf);
        const bottomRight = worldToScreen(100, 0, tf);
        const boxW = bottomRight.sx - topLeft.sx;
        const boxH = bottomRight.sy - topLeft.sy;

        // Coordinate Space Frame & Grid
        ctx.fillStyle = isDark ? 'rgba(17, 26, 46, 0.55)' : 'rgba(255, 255, 255, 0.85)';
        ctx.fillRect(topLeft.sx, topLeft.sy, boxW, boxH);

        ctx.strokeStyle = gridColor;
        ctx.lineWidth = 1;
        ctx.font = '10.5px "JetBrains Mono", Consolas, monospace';
        ctx.fillStyle = labelColor;
        for (let v = 0; v <= 100; v += 10) {
            const pX = worldToScreen(v, 0, tf);
            ctx.beginPath();
            ctx.moveTo(pX.sx, topLeft.sy);
            ctx.lineTo(pX.sx, bottomRight.sy);
            ctx.stroke();
            ctx.textAlign = 'center';
            ctx.textBaseline = 'top';
            ctx.fillText(String(v), pX.sx, bottomRight.sy + 5);

            const pY = worldToScreen(0, v, tf);
            ctx.beginPath();
            ctx.moveTo(topLeft.sx, pY.sy);
            ctx.lineTo(bottomRight.sx, pY.sy);
            ctx.stroke();
            ctx.textAlign = 'right';
            ctx.textBaseline = 'middle';
            ctx.fillText(String(v), topLeft.sx - 6, pY.sy);
        }

        ctx.strokeStyle = borderColor;
        ctx.lineWidth = 1.4;
        ctx.strokeRect(topLeft.sx, topLeft.sy, boxW, boxH);

        // NWPU Campus Landmarks
        NWPU_LANDMARKS.forEach((lm) => {
            const pt = worldToScreen(lm.x, lm.y, tf);
            ctx.save();
            ctx.strokeStyle = isDark ? 'rgba(148, 163, 184, 0.25)' : 'rgba(100, 116, 139, 0.28)';
            ctx.lineWidth = 1;
            ctx.beginPath();
            ctx.arc(pt.sx, pt.sy, 4.5, 0, Math.PI * 2);
            ctx.stroke();
            ctx.fillStyle = isDark ? 'rgba(148, 163, 184, 0.45)' : 'rgba(71, 85, 105, 0.55)';
            ctx.font = '11px "PingFang SC", "Microsoft YaHei", sans-serif';
            ctx.textAlign = 'left';
            ctx.textBaseline = 'middle';
            ctx.fillText('📍 ' + lm.name, pt.sx + 7, pt.sy);
            ctx.restore();
        });

        const tasksById = new Map();
        state.snapshot.tasks.forEach((t) => tasksById.set(t.id, t));
        const workersById = new Map();
        state.snapshot.participants.forEach((p) => workersById.set(p.id, p));

        // Layer 1: Task Coverage Radius
        if (state.canvas.showRadius) {
            state.snapshot.tasks.forEach((t) => {
                const pt = worldToScreen(t.x, t.y, tf);
                const rPx = Math.max(8, (t.radius || 15) * tf.scale);
                const col = getTaskStatusColor(t.status);
                ctx.save();
                ctx.fillStyle = col.fill;
                ctx.strokeStyle = col.stroke;
                ctx.globalAlpha = 0.55;
                ctx.lineWidth = 1;
                ctx.setLineDash([4, 4]);
                ctx.beginPath();
                ctx.arc(pt.sx, pt.sy, rPx, 0, Math.PI * 2);
                ctx.fill();
                ctx.stroke();
                ctx.restore();
            });
        }

        // Layer 2: DAG Dependency Arrows
        if (state.canvas.showDag) {
            state.snapshot.tasks.forEach((t) => {
                if (!Array.isArray(t.dependencyTaskIds) || t.dependencyTaskIds.length === 0) return;
                const dst = worldToScreen(t.x, t.y, tf);
                t.dependencyTaskIds.forEach((depId) => {
                    const depTask = tasksById.get(depId);
                    if (!depTask) return;
                    const src = worldToScreen(depTask.x, depTask.y, tf);
                    drawArrow(ctx, src.sx, src.sy, dst.sx, dst.sy, '#a78bfa');
                });
            });
        }

        // Layer 3: Assignment Edges (distance + auction payment)
        if (state.canvas.showEdges) {
            state.snapshot.assignments.forEach((edge) => {
                const t = tasksById.get(edge.taskId);
                const w = workersById.get(edge.participantId);
                if (!t || !w) return;
                const pW = worldToScreen(w.x, w.y, tf);
                const pT = worldToScreen(t.x, t.y, tf);

                ctx.save();
                ctx.strokeStyle = edge.payment != null ? '#fbbf24' : (isDark ? 'rgba(56, 189, 248, 0.72)' : 'rgba(2, 132, 199, 0.72)');
                ctx.lineWidth = edge.payment != null ? 2.0 : 1.5;
                ctx.beginPath();
                ctx.moveTo(pW.sx, pW.sy);
                ctx.lineTo(pT.sx, pT.sy);
                ctx.stroke();

                const mx = (pW.sx + pT.sx) / 2;
                const my = (pW.sy + pT.sy) / 2;
                const label = 'd=' + fmtNum(edge.distance, 1) + (edge.payment != null ? (' · ¥' + fmtNum(edge.payment, 1)) : '');
                ctx.font = '10px "JetBrains Mono", Consolas, monospace';
                const tw = ctx.measureText(label).width + 8;
                ctx.fillStyle = isDark ? 'rgba(11, 17, 32, 0.85)' : 'rgba(255, 255, 255, 0.9)';
                ctx.fillRect(mx - tw / 2, my - 8, tw, 15);
                ctx.fillStyle = edge.payment != null ? '#f59e0b' : (isDark ? '#7dd3fc' : '#0369a1');
                ctx.textAlign = 'center';
                ctx.textBaseline = 'middle';
                ctx.fillText(label, mx, my);
                ctx.restore();
            });
        }

        // Layer 4: Tasks
        state.snapshot.tasks.forEach((t) => {
            const pt = worldToScreen(t.x, t.y, tf);
            const col = getTaskStatusColor(t.status);
            const isHover = state.canvas.hoveredItem && state.canvas.hoveredItem.kind === 'task' && state.canvas.hoveredItem.item.id === t.id;
            const size = isHover ? 11 : 9;

            ctx.save();
            ctx.fillStyle = col.solid;
            ctx.strokeStyle = isDark ? '#0f172a' : '#ffffff';
            ctx.lineWidth = 2;
            ctx.beginPath();
            ctx.roundRect ? ctx.roundRect(pt.sx - size, pt.sy - size, size * 2, size * 2, 4) : ctx.rect(pt.sx - size, pt.sy - size, size * 2, size * 2);
            ctx.fill();
            ctx.stroke();

            // Inner white task icon dot
            ctx.fillStyle = '#ffffff';
            ctx.font = 'bold 9.5px "JetBrains Mono", monospace';
            ctx.textAlign = 'center';
            ctx.textBaseline = 'middle';
            ctx.fillText(t.taskType === 'CATEGORICAL' ? 'C' : 'T', pt.sx, pt.sy + 0.5);

            // Title & submission badge
            const shortTitle = (t.title || t.id || '').slice(0, 14);
            const subTag = ' (' + (t.submissionCount || 0) + '/' + (t.minSubmissions || 1) + ')';
            ctx.font = '600 11px "PingFang SC", "Microsoft YaHei", sans-serif';
            ctx.fillStyle = textMain;
            ctx.textAlign = 'center';
            ctx.textBaseline = 'bottom';
            ctx.fillText(shortTitle + subTag, pt.sx, pt.sy - size - 4);
            ctx.restore();
        });

        // Layer 5: Workers (Virtual first, Human on top)
        const sortedWorkers = state.snapshot.participants.slice().sort((a, b) => {
            const ah = String(a.kind).toUpperCase() === 'HUMAN' ? 1 : 0;
            const bh = String(b.kind).toUpperCase() === 'HUMAN' ? 1 : 0;
            return ah - bh;
        });

        sortedWorkers.forEach((w) => {
            const pt = worldToScreen(w.x, w.y, tf);
            const isHuman = String(w.kind || '').toUpperCase() === 'HUMAN';
            const isHover = state.canvas.hoveredItem && state.canvas.hoveredItem.kind === 'worker' && state.canvas.hoveredItem.item.id === w.id;

            ctx.save();
            if (isHuman) {
                // Bright golden ring + star for real human workers
                ctx.beginPath();
                ctx.arc(pt.sx, pt.sy, isHover ? 15 : 13, 0, Math.PI * 2);
                ctx.fillStyle = 'rgba(251, 191, 36, 0.22)';
                ctx.fill();
                ctx.strokeStyle = '#fbbf24';
                ctx.lineWidth = 2;
                ctx.stroke();

                drawStar(ctx, pt.sx, pt.sy, 5, isHover ? 10 : 8.5, 4);
                ctx.fillStyle = '#fbbf24';
                ctx.fill();
                ctx.strokeStyle = '#ffffff';
                ctx.lineWidth = 1.2;
                ctx.stroke();

                ctx.font = '700 11px "PingFang SC", "Microsoft YaHei", sans-serif';
                ctx.fillStyle = isDark ? '#fde68a' : '#b45309';
                ctx.textAlign = 'center';
                ctx.textBaseline = 'top';
                ctx.fillText('★ ' + (w.name || w.id), pt.sx, pt.sy + 14);
            } else {
                const col = getReliabilityColor(w.reliability || 0.8);
                if (w.malicious) {
                    ctx.beginPath();
                    ctx.arc(pt.sx, pt.sy, isHover ? 13 : 11, 0, Math.PI * 2);
                    ctx.strokeStyle = '#fb7185';
                    ctx.lineWidth = 2;
                    ctx.setLineDash([3, 2]);
                    ctx.stroke();
                    ctx.setLineDash([]);
                }

                ctx.beginPath();
                ctx.arc(pt.sx, pt.sy, isHover ? 8.5 : 7, 0, Math.PI * 2);
                ctx.fillStyle = w.malicious ? '#fb7185' : col;
                ctx.fill();
                ctx.strokeStyle = isDark ? '#0f172a' : '#ffffff';
                ctx.lineWidth = 1.6;
                ctx.stroke();

                if (w.malicious) {
                    ctx.fillStyle = '#ffffff';
                    ctx.font = 'bold 10px monospace';
                    ctx.textAlign = 'center';
                    ctx.textBaseline = 'middle';
                    ctx.fillText('!', pt.sx, pt.sy + 0.5);
                }
            }
            ctx.restore();
        });

        // Picked target crosshair
        if (state.canvas.pickedPoint) {
            const pp = worldToScreen(state.canvas.pickedPoint.x, state.canvas.pickedPoint.y, tf);
            ctx.save();
            ctx.strokeStyle = '#34d399';
            ctx.lineWidth = 1.8;
            ctx.beginPath();
            ctx.arc(pp.sx, pp.sy, 8, 0, Math.PI * 2);
            ctx.moveTo(pp.sx - 13, pp.sy);
            ctx.lineTo(pp.sx + 13, pp.sy);
            ctx.moveTo(pp.sx, pp.sy - 13);
            ctx.lineTo(pp.sx, pp.sy + 13);
            ctx.stroke();
            ctx.restore();
        }

        ctx.restore();
    }

    function hitTestCanvas(sx, sy, tf) {
        for (let i = state.snapshot.participants.length - 1; i >= 0; i--) {
            const w = state.snapshot.participants[i];
            const pt = worldToScreen(w.x, w.y, tf);
            const r = String(w.kind).toUpperCase() === 'HUMAN' ? 14 : 10;
            if (Math.hypot(sx - pt.sx, sy - pt.sy) <= r) {
                return { kind: 'worker', item: w };
            }
        }
        for (let i = state.snapshot.tasks.length - 1; i >= 0; i--) {
            const t = state.snapshot.tasks[i];
            const pt = worldToScreen(t.x, t.y, tf);
            if (Math.abs(sx - pt.sx) <= 12 && Math.abs(sy - pt.sy) <= 12) {
                return { kind: 'task', item: t };
            }
        }
        return null;
    }

    function updateCanvasTooltip(hit, clientX, clientY) {
        const tip = $('canvasTooltip');
        const stage = $('spatialStage');
        if (!tip || !stage) return;
        if (!hit) {
            tip.classList.add('hidden');
            return;
        }
        const stageRect = stage.getBoundingClientRect();
        let html = '';
        if (hit.kind === 'task') {
            const t = hit.item;
            html = '<h5>📋 ' + escapeHtml(t.title || t.id) + '</h5>' +
                '<div class="tt-row"><span>ID / 状态</span><span>' + escapeHtml(t.id) + ' · ' + escapeHtml(t.status) + '</span></div>' +
                '<div class="tt-row"><span>坐标 / 半径</span><span>(' + fmtNum(t.x, 1) + ', ' + fmtNum(t.y, 1) + ') r=' + fmtNum(t.radius, 0) + '</span></div>' +
                '<div class="tt-row"><span>类型 / 奖励池</span><span>' + escapeHtml(t.taskType) + ' · ¥' + fmtNum(t.rewardPool, 1) + '</span></div>' +
                '<div class="tt-row"><span>提交进度</span><span>' + (t.submissionCount || 0) + ' / ' + (t.minSubmissions || 1) + '</span></div>' +
                '<div class="tt-row"><span>所需技能</span><span>' + escapeHtml((t.requiredSkills || []).join(', ') || '不限') + '</span></div>';
        } else {
            const w = hit.item;
            html = '<h5>' + (String(w.kind).toUpperCase() === 'HUMAN' ? '★ 真人 ' : '🤖 虚拟 ') + escapeHtml(w.name || w.id) + '</h5>' +
                '<div class="tt-row"><span>ID / 状态</span><span>' + escapeHtml(w.id) + ' · ' + escapeHtml(w.status) + '</span></div>' +
                '<div class="tt-row"><span>坐标</span><span>(' + fmtNum(w.x, 1) + ', ' + fmtNum(w.y, 1) + ')</span></div>' +
                '<div class="tt-row"><span>可靠度 / 报价</span><span>' + fmtNum((w.reliability || 0) * 100, 0) + '% · ¥' + fmtNum(w.bidCost, 1) + '</span></div>' +
                '<div class="tt-row"><span>信誉 / 奖励</span><span>' + (w.credibility != null ? w.credibility : 50) + (w.trusted ? ' 🛡可信' : '') + ' · ¥' + fmtNum(w.totalRewards, 1) + '</span></div>' +
                '<div class="tt-row"><span>技能</span><span>' + escapeHtml((w.skills || []).join(', ') || '无') + '</span></div>' +
                (w.malicious ? '<div class="tt-row"><span style="color:#fb7185">警告</span><span style="color:#fb7185">恶意/异常节点</span></div>' : '');
        }
        tip.innerHTML = html;
        tip.classList.remove('hidden');

        const left = Math.min(stageRect.width - tip.offsetWidth - 12, Math.max(12, clientX - stageRect.left + 14));
        const top = Math.min(stageRect.height - tip.offsetHeight - 12, Math.max(12, clientY - stageRect.top + 14));
        tip.style.left = left + 'px';
        tip.style.top = top + 'px';
    }

    function fillNewTaskCoords(wx, wy) {
        const cx = Math.max(0, Math.min(100, Math.round(wx * 10) / 10));
        const cy = Math.max(0, Math.min(100, Math.round(wy * 10) / 10));
        state.canvas.pickedPoint = { x: cx, y: cy };
        const xEl = $('taskX');
        const yEl = $('taskY');
        if (xEl && yEl) {
            xEl.value = String(cx);
            yEl.value = String(cy);
            xEl.classList.add('flash-highlight');
            yEl.classList.add('flash-highlight');
            setTimeout(() => {
                xEl.classList.remove('flash-highlight');
                yEl.classList.remove('flash-highlight');
            }, 900);
        }
        const details = $('createTaskDetails');
        if (details && !details.open) {
            details.open = true;
        }
        activateTab('tasks');
        if ($('taskTitle')) {
            $('taskTitle').focus();
        }
        showToast('已在地图选点 (' + cx + ', ' + cy + ')，输入任务名称即可发布', 'info');
        renderCanvas();
    }

    function initCanvasInteractions() {
        const canvas = $('spatialCanvas');
        if (!canvas) return;

        canvas.addEventListener('mousedown', (e) => {
            if (e.button !== 0) return;
            state.canvas.dragging = true;
            state.canvas.dragMoved = false;
            state.canvas.dragStartX = e.clientX;
            state.canvas.dragStartY = e.clientY;
            state.canvas.panStartX = state.canvas.panX;
            state.canvas.panStartY = state.canvas.panY;
        });

        window.addEventListener('mousemove', (e) => {
            if (!state.canvas.dragging) return;
            const dx = e.clientX - state.canvas.dragStartX;
            const dy = e.clientY - state.canvas.dragStartY;
            if (Math.hypot(dx, dy) > 4) {
                state.canvas.dragMoved = true;
                state.canvas.panX = state.canvas.panStartX + dx;
                state.canvas.panY = state.canvas.panStartY + dy;
                renderCanvas();
            }
        });

        window.addEventListener('mouseup', () => {
            state.canvas.dragging = false;
        });

        canvas.addEventListener('mousemove', (e) => {
            const rect = canvas.getBoundingClientRect();
            const sx = e.clientX - rect.left;
            const sy = e.clientY - rect.top;
            const tf = getCanvasTransform(rect.width, rect.height);
            const world = screenToWorld(sx, sy, tf);
            if ($('cursorCoordBadge')) {
                const cx = Math.max(0, Math.min(100, world.wx));
                const cy = Math.max(0, Math.min(100, world.wy));
                $('cursorCoordBadge').textContent = '坐标: (' + cx.toFixed(1) + ', ' + cy.toFixed(1) + ')';
            }
            if (state.canvas.dragging) {
                updateCanvasTooltip(null);
                return;
            }
            const hit = hitTestCanvas(sx, sy, tf);
            const prevId = state.canvas.hoveredItem ? state.canvas.hoveredItem.item.id : null;
            const nextId = hit ? hit.item.id : null;
            state.canvas.hoveredItem = hit;
            canvas.style.cursor = hit ? 'pointer' : 'crosshair';
            updateCanvasTooltip(hit, e.clientX, e.clientY);
            if (prevId !== nextId) {
                renderCanvas();
            }
        });

        canvas.addEventListener('mouseleave', () => {
            state.canvas.hoveredItem = null;
            updateCanvasTooltip(null);
            renderCanvas();
        });

        canvas.addEventListener('click', (e) => {
            if (state.canvas.dragMoved) return;
            const rect = canvas.getBoundingClientRect();
            const sx = e.clientX - rect.left;
            const sy = e.clientY - rect.top;
            const tf = getCanvasTransform(rect.width, rect.height);
            const hit = hitTestCanvas(sx, sy, tf);
            if (!hit) {
                const world = screenToWorld(sx, sy, tf);
                if (world.wx >= -2 && world.wx <= 102 && world.wy >= -2 && world.wy <= 102) {
                    fillNewTaskCoords(world.wx, world.wy);
                }
            }
        });

        canvas.addEventListener('wheel', (e) => {
            e.preventDefault();
            const factor = e.deltaY < 0 ? 1.12 : 0.89;
            state.canvas.zoom = Math.max(0.6, Math.min(3.5, state.canvas.zoom * factor));
            renderCanvas();
        }, { passive: false });

        if (typeof ResizeObserver !== 'undefined') {
            const ro = new ResizeObserver(() => renderCanvas());
            ro.observe(canvas);
        } else {
            window.addEventListener('resize', renderCanvas);
        }
    }

    /* ================= Optional Lazy Leaflet/OSM Map ================= */
    function worldToLatLng(wx, wy) {
        const c = NWPU_CAMPUSES[state.campus] || NWPU_CAMPUSES.changan;
        const lat = c.latMin + (wy / 100) * (c.latMax - c.latMin);
        const lng = c.lngMin + (wx / 100) * (c.lngMax - c.lngMin);
        return [lat, lng];
    }

    function latLngToWorld(lat, lng) {
        const c = NWPU_CAMPUSES[state.campus] || NWPU_CAMPUSES.changan;
        const wx = ((lng - c.lngMin) / (c.lngMax - c.lngMin)) * 100;
        const wy = ((lat - c.latMin) / (c.latMax - c.latMin)) * 100;
        return { wx: Math.max(0, Math.min(100, wx)), wy: Math.max(0, Math.min(100, wy)) };
    }

    function loadLeafletAssets() {
        if (window.L) {
            state.leaflet.loaded = true;
            return Promise.resolve(window.L);
        }
        return new Promise((resolve, reject) => {
            let settled = false;
            const finish = (ok, val) => {
                if (settled) return;
                settled = true;
                clearTimeout(timer);
                ok ? resolve(val) : reject(val);
            };
            const timer = setTimeout(() => finish(false, new Error('Leaflet 加载超时（可能处于离线环境）')), 4500);

            if (!document.getElementById('crowdos-leaflet-css')) {
                const link = document.createElement('link');
                link.id = 'crowdos-leaflet-css';
                link.rel = 'stylesheet';
                link.href = 'https://unpkg.com/leaflet@1.9.4/dist/leaflet.css';
                link.onerror = () => finish(false, new Error('Leaflet CSS 无法访问'));
                document.head.appendChild(link);
            }

            const existingScript = document.getElementById('crowdos-leaflet-js');
            if (existingScript) {
                existingScript.remove();
            }
            const script = document.createElement('script');
            script.id = 'crowdos-leaflet-js';
            script.src = 'https://unpkg.com/leaflet@1.9.4/dist/leaflet.js';
            script.async = true;
            script.onload = () => {
                if (window.L) {
                    state.leaflet.loaded = true;
                    finish(true, window.L);
                } else {
                    finish(false, new Error('Leaflet 全局对象初始化失败'));
                }
            };
            script.onerror = () => finish(false, new Error('Leaflet JS 无法访问'));
            document.head.appendChild(script);
        });
    }

    async function switchSpatialMode(mode) {
        if (mode === state.viewMode) return;
        const btnCanvas = $('btnModeCanvas');
        const btnMap = $('btnModeMap');
        const canvasEl = $('spatialCanvas');
        const mapEl = $('leafletMap');
        const campusSel = $('campusSelect');
        const canvasTools = $('canvasTools');

        if (mode === 'canvas') {
            state.viewMode = 'canvas';
            btnCanvas.classList.add('active');
            btnMap.classList.remove('active');
            canvasEl.classList.remove('hidden');
            mapEl.classList.add('hidden');
            campusSel.classList.add('hidden');
            canvasTools.classList.remove('hidden');
            renderCanvas();
            return;
        }

        // Switching to Leaflet Map
        btnMap.disabled = true;
        try {
            const L = await loadLeafletAssets();
            state.viewMode = 'map';
            btnCanvas.classList.remove('active');
            btnMap.classList.add('active');
            canvasEl.classList.add('hidden');
            mapEl.classList.remove('hidden');
            campusSel.classList.remove('hidden');
            canvasTools.classList.add('hidden');
            updateCanvasTooltip(null);

            const cfg = NWPU_CAMPUSES[state.campus] || NWPU_CAMPUSES.changan;
            if (!state.leaflet.map) {
                const map = L.map('leafletMap', { zoomControl: true }).setView(cfg.center, cfg.zoom);
                L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
                    maxZoom: 19,
                    attribution: '&copy; OpenStreetMap · NWPU CrowdOS'
                }).addTo(map);
                state.leaflet.map = map;
                state.leaflet.layerGroup = L.layerGroup().addTo(map);
                map.on('click', (ev) => {
                    const w = latLngToWorld(ev.latlng.lat, ev.latlng.lng);
                    fillNewTaskCoords(w.wx, w.wy);
                });
            } else {
                state.leaflet.map.setView(cfg.center, cfg.zoom);
                setTimeout(() => state.leaflet.map.invalidateSize(), 100);
            }
            renderLeafletMarkers();
        } catch (_err) {
            showToast('离线环境或外部地图不可达，已自动切换回 2D 离线画布', 'warn');
            state.viewMode = 'canvas';
            btnCanvas.classList.add('active');
            btnMap.classList.remove('active');
            canvasEl.classList.remove('hidden');
            mapEl.classList.add('hidden');
            campusSel.classList.add('hidden');
            canvasTools.classList.remove('hidden');
            renderCanvas();
        } finally {
            btnMap.disabled = false;
        }
    }

    function renderLeafletMarkers() {
        if (!state.leaflet.loaded || !state.leaflet.map || !state.leaflet.layerGroup || !window.L) {
            return;
        }
        const L = window.L;
        const group = state.leaflet.layerGroup;
        group.clearLayers();

        const tasksById = new Map();
        state.snapshot.tasks.forEach((t) => tasksById.set(t.id, t));
        const workersById = new Map();
        state.snapshot.participants.forEach((p) => workersById.set(p.id, p));

        // DAG lines
        state.snapshot.tasks.forEach((t) => {
            if (!Array.isArray(t.dependencyTaskIds)) return;
            t.dependencyTaskIds.forEach((depId) => {
                const dep = tasksById.get(depId);
                if (!dep) return;
                L.polyline([worldToLatLng(dep.x, dep.y), worldToLatLng(t.x, t.y)], {
                    color: '#a78bfa',
                    weight: 2,
                    dashArray: '5, 5'
                }).addTo(group);
            });
        });

        // Assignment lines
        state.snapshot.assignments.forEach((edge) => {
            const t = tasksById.get(edge.taskId);
            const w = workersById.get(edge.participantId);
            if (!t || !w) return;
            const line = L.polyline([worldToLatLng(w.x, w.y), worldToLatLng(t.x, t.y)], {
                color: edge.payment != null ? '#f59e0b' : '#0284c7',
                weight: 2.2
            }).addTo(group);
            line.bindTooltip('d=' + fmtNum(edge.distance, 1) + (edge.payment != null ? (' · ¥' + fmtNum(edge.payment, 1)) : ''));
        });

        // Tasks
        state.snapshot.tasks.forEach((t) => {
            const col = getTaskStatusColor(t.status);
            const latlng = worldToLatLng(t.x, t.y);
            L.circle(latlng, {
                radius: Math.max(25, (t.radius || 15) * 8),
                color: col.stroke,
                fillColor: col.solid,
                fillOpacity: 0.14,
                weight: 1.5,
                dashArray: '4,4'
            }).addTo(group);
            L.circleMarker(latlng, {
                radius: 8,
                color: '#ffffff',
                fillColor: col.solid,
                fillOpacity: 0.95,
                weight: 2
            }).bindPopup('<strong>' + escapeHtml(t.title || t.id) + '</strong><br>状态: ' + escapeHtml(t.status) + '<br>提交: ' + (t.submissionCount || 0) + '/' + (t.minSubmissions || 1))
              .addTo(group);
        });

        // Workers
        state.snapshot.participants.forEach((w) => {
            const isHuman = String(w.kind || '').toUpperCase() === 'HUMAN';
            const color = isHuman ? '#fbbf24' : (w.malicious ? '#fb7185' : getReliabilityColor(w.reliability || 0.8));
            L.circleMarker(worldToLatLng(w.x, w.y), {
                radius: isHuman ? 9 : 6.5,
                color: isHuman ? '#ffffff' : (w.malicious ? '#e11d48' : '#0f172a'),
                fillColor: color,
                fillOpacity: 0.95,
                weight: isHuman ? 2.5 : 1.5
            }).bindPopup('<strong>' + escapeHtml(w.name || w.id) + '</strong> (' + escapeHtml(w.kind) + ')<br>可靠度: ' + fmtNum((w.reliability || 0) * 100, 0) + '% · 信誉: ' + (w.credibility != null ? w.credibility : 50))
              .addTo(group);
        });
    }

    /* ================= Tab 1: Tasks & TRO ================= */
    function renderTasks() {
        const container = $('taskListContainer');
        if (!container) return;

        const q = state.taskSearch.trim().toLowerCase();
        const tasks = state.snapshot.tasks.filter((t) => {
            if (state.taskFilter !== 'ALL' && String(t.status || '').toUpperCase() !== state.taskFilter) {
                return false;
            }
            if (q) {
                const hay = ((t.title || '') + ' ' + (t.id || '') + ' ' + (t.requiredSkills || []).join(' ')).toLowerCase();
                if (!hay.includes(q)) return false;
            }
            return true;
        });

        if (tasks.length === 0) {
            container.innerHTML = '<div class="empty-state">这里还没有任务。点上方第 ① 步「加载场景」，或直接点击左侧空白画布快速发布一个新任务。</div>';
            return;
        }

        container.innerHTML = tasks.map((t) => {
            const status = String(t.status || 'READY').toUpperCase();
            const statusCls = status === 'COMPLETED' ? 'badge-success' : (status === 'IN_PROGRESS' ? 'badge-warn' : 'badge-info');
            const minSub = Math.max(1, t.minSubmissions || 1);
            const curSub = t.submissionCount || 0;
            const pct = Math.min(100, Math.round((curSub / minSub) * 100));
            const assigned = Array.isArray(t.assignedParticipantIds) ? t.assignedParticipantIds : [];
            const skills = Array.isArray(t.requiredSkills) ? t.requiredSkills : [];
            const deps = Array.isArray(t.dependencyTaskIds) ? t.dependencyTaskIds : [];

            return (
                '<article class="item-card" data-task-id="' + escapeHtml(t.id) + '">' +
                '  <div class="item-card-top">' +
                '    <div>' +
                '      <span class="item-title">' + escapeHtml(t.title || '未命名任务') + '</span>' +
                '      <span class="item-id">' + escapeHtml(t.id) + '</span>' +
                '    </div>' +
                '    <div class="badge-row">' +
                '      <span class="badge ' + statusCls + '">' + escapeHtml(formatTaskStatusZh(status)) + '</span>' +
                '      <span class="badge badge-neutral">' + escapeHtml(formatTaskTypeZh(t.taskType)) + '</span>' +
                '    </div>' +
                '  </div>' +
                '  <div class="item-meta-grid">' +
                '    <span class="mono">📍 (' + fmtNum(t.x, 1) + ', ' + fmtNum(t.y, 1) + ') 范围' + fmtNum(t.radius, 0) + '</span>' +
                '    <span class="mono">💰 奖励池 ¥' + fmtNum(t.rewardPool, 1) + '</span>' +
                (t.minReliability != null ? '<span class="mono">🛡 可靠度≥' + fmtNum(t.minReliability * 100, 0) + '%</span>' : '') +
                (t.maxBudget != null ? '<span class="mono">💳 预算≤¥' + fmtNum(t.maxBudget, 1) + '</span>' : '') +
                (t.trueValue != null ? '<span class="mono">🎯 参考值 ' + fmtNum(t.trueValue, 1) + '</span>' : '') +
                '  </div>' +
                '  <div class="badge-row">' +
                (skills.length ? skills.map((s) => '<span class="badge badge-info">#' + escapeHtml(s) + '</span>').join('') : '<span class="badge badge-neutral">技能不限</span>') +
                (deps.length ? '<span class="badge badge-purple">需先完成: ' + escapeHtml(deps.join(', ')) + '</span>' : '') +
                '  </div>' +
                '  <div class="progress-row">' +
                '    <span class="muted">已收上报</span>' +
                '    <div class="progress-track"><div class="progress-fill" style="width:' + pct + '%"></div></div>' +
                '    <span class="mono">' + curSub + ' / ' + minSub + ' 份</span>' +
                '  </div>' +
                '  <div class="badge-row">' +
                '    <span class="muted small">已分配工人:</span>' +
                (assigned.length
                    ? assigned.map((pid) => '<span class="badge badge-neutral mono">' + escapeHtml(pid) + '</span>').join('')
                    : '<span class="muted small">尚未派单</span>') +
                '  </div>' +
                renderTroReportHtml(t) +
                '  <div class="item-actions">' +
                '    <div class="item-actions-left">' +
                '      <button type="button" class="btn btn-secondary btn-sm js-dispatch-one" data-id="' + escapeHtml(t.id) + '">⚡ 单独派单</button>' +
                '      <select class="select-input select-sm js-eval-method" data-id="' + escapeHtml(t.id) + '" aria-label="质检方法">' +
                '        <option value="truth-discovery"' + (t.taskType !== 'CATEGORICAL' ? ' selected' : '') + '>真值发现 (推荐)</option>' +
                '        <option value="outlier-mean">离群均值过滤</option>' +
                '        <option value="majority"' + (t.taskType === 'CATEGORICAL' ? ' selected' : '') + '>多数投票</option>' +
                '      </select>' +
                '      <button type="button" class="btn btn-secondary btn-sm js-eval-task" data-id="' + escapeHtml(t.id) + '">🔬 真值质检</button>' +
                '    </div>' +
                '    <div class="item-actions-right">' +
                '      <button type="button" class="btn btn-danger-outline btn-sm js-delete-task" data-id="' + escapeHtml(t.id) + '">删除</button>' +
                '    </div>' +
                '  </div>' +
                '</article>'
            );
        }).join('');
    }

    function renderTroReportHtml(task) {
        const qr = task.qualityReport;
        if (!qr) return '';

        const truthDisplay = qr.aggregatedNumericTruth != null
            ? fmtNum(qr.aggregatedNumericTruth, 3)
            : (qr.aggregatedCategoryTruth || '—');
        const anomalies = Array.isArray(qr.anomalyParticipantIds) ? qr.anomalyParticipantIds : [];
        const scores = qr.participantQualityScores && typeof qr.participantQualityScores === 'object'
            ? qr.participantQualityScores
            : {};
        const rewards = task.rewardAllocations && typeof task.rewardAllocations === 'object'
            ? task.rewardAllocations
            : {};
        const scoreKeys = Object.keys(scores);
        const avgQuality = scoreKeys.length
            ? (scoreKeys.reduce((acc, k) => acc + Number(scores[k] || 0), 0) / scoreKeys.length)
            : 0;

        const scoreRows = scoreKeys.map((pid) => {
            const sc = Number(scores[pid] || 0);
            const isOutlier = anomalies.includes(pid);
            const payout = rewards[pid] != null ? ('¥' + fmtNum(rewards[pid], 2)) : '¥0.00';
            return (
                '<div class="tro-score-row">' +
                '  <span class="mono" title="' + escapeHtml(pid) + '">' + escapeHtml(pid.slice(0, 12)) + (isOutlier ? ' ⚠' : '') + '</span>' +
                '  <div class="progress-track"><div class="progress-fill ' + (isOutlier ? 'low' : '') + '" style="width:' + Math.round(sc * 100) + '%"></div></div>' +
                '  <span class="mono">' + fmtNum(sc, 2) + '</span>' +
                '  <span class="mono" style="text-align:right">' + payout + '</span>' +
                '</div>'
            );
        }).join('');

        const totalPaid = Object.keys(rewards).reduce((acc, k) => acc + Number(rewards[k] || 0), 0);

        return (
            '<div class="tro-highlight-strip">' +
            '  <span>🎯 聚合真值: <strong>' + escapeHtml(truthDisplay) + '</strong></span>' +
            (anomalies.length
                ? ('  <span class="tro-anom-pill">🛡 拦截异常 ' + anomalies.length + ' 人</span>')
                : '  <span>✅ 数据一致无异常</span>') +
            '  <span>💰 已发奖励 ¥' + fmtNum(totalPaid, 1) + '</span>' +
            '</div>' +
            '<details class="tro-report-details">' +
            '  <summary>查看每位工人的质量评分与奖励明细</summary>' +
            '  <div class="tro-body">' +
            '    <div class="tro-kpi-row">' +
            '      <div class="tro-kpi-box"><span>聚合估计真值</span><strong>' + escapeHtml(truthDisplay) + '</strong></div>' +
            '      <div class="tro-kpi-box"><span>平均质量共识</span><strong>' + fmtNum(avgQuality * 100, 1) + '%</strong></div>' +
            '      <div class="tro-kpi-box"><span>样本数 / 迭代</span><strong>' + (qr.submissionCount || 0) + ' / ' + (qr.iterations || 0) + '</strong></div>' +
            '    </div>' +
            '    <div class="badge-row">' +
            '      <span class="muted small">异常剔除节点:</span>' +
            (anomalies.length
                ? anomalies.map((id) => '<span class="badge badge-danger mono">⚠ ' + escapeHtml(id) + '</span>').join('')
                : '<span class="badge badge-success">无异常离群提交</span>') +
            '    </div>' +
            (scoreRows
                ? '<div class="tro-score-list"><div class="muted small">各工人数据质量分与发放奖励:</div>' + scoreRows + '</div>'
                : '') +
            '  </div>' +
            '</details>'
        );
    }

    /* ================= Tab 2: Workers & Leaderboard ================= */
    function renderWorkersAndLeaderboard() {
        const lbBody = $('leaderboardBody');
        if (lbBody) {
            const entries = state.snapshot.leaderboard || [];
            if (entries.length === 0) {
                lbBody.innerHTML = '<tr><td colspan="7" class="muted" style="text-align:center;padding:16px">暂无工人信誉记录</td></tr>';
            } else {
                lbBody.innerHTML = entries.map((e, idx) => {
                    const rank = idx === 0 ? '🥇' : (idx === 1 ? '🥈' : (idx === 2 ? '🥉' : String(idx + 1)));
                    const isHuman = String(e.kind || '').toUpperCase() === 'HUMAN';
                    const cred = Math.max(0, Math.min(100, Number(e.credibility || 0)));
                    return (
                        '<tr>' +
                        '  <td class="mono">' + rank + '</td>' +
                        '  <td><strong>' + escapeHtml(e.name || e.participantId) + '</strong> <span class="muted mono small">' + escapeHtml(e.participantId) + '</span></td>' +
                        '  <td><span class="badge ' + (isHuman ? 'badge-warn' : 'badge-neutral') + '">' + escapeHtml(formatWorkerKindZh(e.kind)) + '</span></td>' +
                        '  <td class="mono">' + cred + '/100</td>' +
                        '  <td>' + (e.trusted ? '<span class="badge badge-success">🛡 可信链</span>' : '<span class="badge badge-neutral">待积累</span>') + '</td>' +
                        '  <td class="mono">' + (e.completedSubmissions || 0) + '</td>' +
                        '  <td class="mono">¥' + fmtNum(e.totalRewards, 2) + '</td>' +
                        '</tr>'
                    );
                }).join('');
            }
        }

        const list = $('workerListContainer');
        if (!list) return;
        const workers = state.snapshot.participants.filter((w) => {
            if (state.workerFilter === 'HUMAN') return String(w.kind).toUpperCase() === 'HUMAN';
            if (state.workerFilter === 'VIRTUAL') return String(w.kind).toUpperCase() !== 'HUMAN';
            if (state.workerFilter === 'MALICIOUS') return Boolean(w.malicious);
            return true;
        });

        if (workers.length === 0) {
            list.innerHTML = '<div class="empty-state">暂无匹配的工人。可点击「注入虚拟工人 (+5)」或打开 /worker 模拟手机端上线。</div>';
            return;
        }

        list.innerHTML = workers.map((w) => {
            const isHuman = String(w.kind || '').toUpperCase() === 'HUMAN';
            const status = String(w.status || 'AVAILABLE').toUpperCase();
            const statusCls = status === 'AVAILABLE' ? 'badge-success' : (status === 'BUSY' ? 'badge-warn' : 'badge-neutral');
            const skills = Array.isArray(w.skills) ? w.skills : [];
            const assigned = Array.isArray(w.assignedTaskIds) ? w.assignedTaskIds : [];

            return (
                '<article class="item-card">' +
                '  <div class="item-card-top">' +
                '    <div>' +
                '      <span class="item-title">' + (isHuman ? '★ ' : '🤖 ') + escapeHtml(w.name || w.id) + '</span>' +
                '      <span class="item-id">' + escapeHtml(w.id) + '</span>' +
                '    </div>' +
                '    <div class="badge-row">' +
                '      <span class="badge ' + (isHuman ? 'badge-warn' : 'badge-info') + '">' + escapeHtml(formatWorkerKindZh(w.kind)) + '</span>' +
                '      <span class="badge ' + statusCls + '">' + escapeHtml(formatWorkerStatusZh(status)) + '</span>' +
                (w.trusted ? '<span class="badge badge-success">🛡 可信认证</span>' : '') +
                (w.malicious ? '<span class="badge badge-danger">⚠ 恶意节点</span>' : '') +
                '    </div>' +
                '  </div>' +
                '  <div class="item-meta-grid">' +
                '    <span class="mono">📍 (' + fmtNum(w.x, 1) + ', ' + fmtNum(w.y, 1) + ')</span>' +
                '    <span class="mono">可靠度 ' + fmtNum((w.reliability || 0) * 100, 0) + '%</span>' +
                '    <span class="mono">报价 ¥' + fmtNum(w.bidCost, 1) + '</span>' +
                '    <span class="mono">信誉 ' + (w.credibility != null ? w.credibility : 50) + '</span>' +
                '    <span class="mono">奖励 ¥' + fmtNum(w.totalRewards, 2) + '</span>' +
                '  </div>' +
                '  <div class="badge-row">' +
                (skills.length ? skills.map((s) => '<span class="badge badge-neutral">#' + escapeHtml(s) + '</span>').join('') : '<span class="muted small">无技能标签</span>') +
                (assigned.length ? '<span class="badge badge-purple">已接任务: ' + escapeHtml(assigned.join(', ')) + '</span>' : '') +
                '  </div>' +
                '  <div class="item-actions">' +
                '    <span class="muted small">调整接单状态</span>' +
                '    <button type="button" class="btn btn-secondary btn-sm js-toggle-worker-status" data-id="' + escapeHtml(w.id) + '" data-next="' + (status === 'AVAILABLE' ? 'BUSY' : 'AVAILABLE') + '">' +
                (status === 'AVAILABLE' ? '设为忙碌' : '恢复接单') +
                '    </button>' +
                '  </div>' +
                '</article>'
            );
        }).join('');
    }

    /* ================= Tab 4: 11-Algorithm Benchmark Lab ================= */
    function renderBenchmarkAlgoChips() {
        const grid = $('benchAlgoChips');
        if (!grid) return;
        grid.innerHTML = state.algorithms.map((a) => {
            const selected = state.selectedBenchAlgos.has(a.name);
            const tag = a.hasPaperReference ? '★ ' : '';
            return '<button type="button" class="chip-toggle ' + (selected ? 'selected' : '') + '" data-algo="' + escapeHtml(a.name) + '">' + tag + escapeHtml(a.name) + '</button>';
        }).join('');
    }

    function renderBenchmarkResults() {
        const sec = $('benchmarkResultSection');
        const resp = state.benchmarkResponse;
        if (!sec || !resp) return;
        sec.classList.remove('hidden');

        if ($('benchScenarioTitle')) {
            $('benchScenarioTitle').textContent = '场景: ' + (resp.scenarioName || 'Benchmark');
        }
        if ($('benchMetaInfo')) {
            $('benchMetaInfo').textContent = ' · seed=' + resp.seed + ' · 共 ' + (resp.results ? resp.results.length : 0) + ' 个算法';
        }

        renderBenchmarkSvgChart();
        renderBenchmarkTable();
    }

    function renderBenchmarkSvgChart() {
        const box = $('benchSvgChart');
        const resp = state.benchmarkResponse;
        if (!box || !resp || !Array.isArray(resp.results) || resp.results.length === 0) {
            return;
        }
        const cfg = BENCHMARK_METRICS[state.benchMetric] || BENCHMARK_METRICS.completionRate;
        const rows = resp.results.map((r) => ({
            name: r.algorithmName || 'Unknown',
            venue: r.paperVenue || '',
            val: cfg.getValue(r)
        }));

        const validVals = rows.map((r) => r.val).filter((v) => v != null && Number.isFinite(v));
        const maxVal = validVals.length ? Math.max(...validVals, 0.0001) : 1;
        const bestVal = validVals.length
            ? (cfg.higherBetter ? Math.max(...validVals) : Math.min(...validVals))
            : null;

        const rowH = 30;
        const topPad = 28;
        const leftLabelW = 165;
        const rightValW = 86;
        const svgW = 620;
        const barMaxW = svgW - leftLabelW - rightValW - 16;
        const svgH = topPad + rows.length * rowH + 14;

        const isDark = state.theme === 'dark';
        const textCol = isDark ? '#e2e8f0' : '#0f172a';
        const subCol = isDark ? '#94a3b8' : '#475569';
        const trackCol = isDark ? 'rgba(148,163,184,0.12)' : 'rgba(15,23,42,0.08)';

        let barsSvg = '<text x="10" y="18" fill="' + subCol + '" font-size="12" font-weight="600">' +
            escapeHtml(cfg.label) + (cfg.higherBetter ? '  (↑ 越高越优)' : '  (↓ 越低越优)') + '</text>';

        rows.forEach((row, i) => {
            const y = topPad + i * rowH;
            const isBest = bestVal != null && row.val != null && Math.abs(row.val - bestVal) < 1e-9;
            const ratio = row.val != null ? Math.max(0.02, Math.min(1, row.val / maxVal)) : 0;
            const barW = row.val != null ? Math.round(ratio * barMaxW) : 0;
            const barColor = isBest ? '#10b981' : (row.venue ? '#6366f1' : '#38bdf8');

            barsSvg += '<text x="' + (leftLabelW - 8) + '" y="' + (y + 15) + '" text-anchor="end" fill="' + textCol + '" font-size="11.5" font-weight="' + (isBest ? '700' : '500') + '">' +
                escapeHtml((isBest ? '★ ' : '') + row.name) + '</text>';
            barsSvg += '<rect x="' + leftLabelW + '" y="' + (y + 4) + '" width="' + barMaxW + '" height="16" rx="4" fill="' + trackCol + '"/>';
            if (barW > 0) {
                barsSvg += '<rect x="' + leftLabelW + '" y="' + (y + 4) + '" width="' + barW + '" height="16" rx="4" fill="' + barColor + '"/>';
            }
            barsSvg += '<text x="' + (leftLabelW + barMaxW + 8) + '" y="' + (y + 16) + '" fill="' + (isBest ? '#10b981' : textCol) + '" font-size="11.5" font-family="Consolas, monospace" font-weight="' + (isBest ? '700' : '500') + '">' +
                escapeHtml(cfg.format(row.val)) + '</text>';
        });

        box.innerHTML = '<svg viewBox="0 0 ' + svgW + ' ' + svgH + '" role="img" aria-label="Algorithm Benchmark Chart">' + barsSvg + '</svg>';
    }

    function renderBenchmarkTable() {
        const body = $('benchTableBody');
        const resp = state.benchmarkResponse;
        if (!body || !resp || !Array.isArray(resp.results)) return;

        const cfg = BENCHMARK_METRICS[state.benchMetric] || BENCHMARK_METRICS.completionRate;
        const vals = resp.results.map((r) => cfg.getValue(r)).filter((v) => v != null && Number.isFinite(v));
        const bestVal = vals.length ? (cfg.higherBetter ? Math.max(...vals) : Math.min(...vals)) : null;

        body.innerHTML = resp.results.map((r) => {
            const cur = cfg.getValue(r);
            const isBest = bestVal != null && cur != null && Math.abs(cur - bestVal) < 1e-9;
            return (
                '<tr class="' + (isBest ? 'best-row' : '') + '">' +
                '  <td><strong>' + escapeHtml(r.algorithmName) + '</strong></td>' +
                '  <td>' + (r.paperVenue ? '<span class="badge badge-purple">' + escapeHtml(r.paperVenue) + '</span>' : '<span class="muted">Baseline</span>') + '</td>' +
                '  <td class="mono">' + (r.assignedTasks || 0) + ' / ' + (r.completedTasks || 0) + ' / ' + (r.totalTasks || 0) + '</td>' +
                '  <td class="mono">' + fmtNum((r.completionRate || 0) * 100, 1) + '%</td>' +
                '  <td class="mono">' + fmtNum(r.totalTravelDistance, 2) + '</td>' +
                '  <td class="mono">' + fmtNum(r.totalCost, 2) + '</td>' +
                '  <td class="mono">' + fmtNum(r.workloadGini, 3) + '</td>' +
                '  <td class="mono">' + (r.truthMae != null ? fmtNum(r.truthMae, 3) : 'N/A') + '</td>' +
                '  <td class="mono">' + fmtNum(r.runtimeMillis, 2) + '</td>' +
                '</tr>'
            );
        }).join('');
    }

    /* ================= Tab 5: Web AI Agent ================= */
    function appendChatMessage(role, contentHtml) {
        const timeline = $('chatTimeline');
        if (!timeline) return;
        const wrap = document.createElement('div');
        wrap.className = 'chat-msg ' + role;
        wrap.innerHTML = '<div class="chat-bubble">' + contentHtml + '</div>';
        timeline.appendChild(wrap);
        timeline.scrollTop = timeline.scrollHeight;
    }

    async function sendAgentPrompt(promptText) {
        const prompt = (promptText || '').trim();
        if (!prompt) return;

        const resetMemoEl = $('chkResetMemo');
        const resetMemo = Boolean(resetMemoEl && resetMemoEl.checked);
        const sendBtn = $('btnAgentSend');

        appendChatMessage('user', '<p>' + escapeHtml(prompt) + '</p>');
        if (sendBtn) sendBtn.disabled = true;

        try {
            const resp = await apiFetch('/api/v1/agent/chat', {
                method: 'POST',
                body: { prompt: prompt, resetMemo: resetMemo }
            });
            if (resetMemoEl) resetMemoEl.checked = false;

            const badges = [];
            if (resp.memoHit) {
                badges.push('<span class="badge badge-success">⚡ MeCo 记忆命中 (hits: ' + escapeHtml(resp.memoHits) + ')</span>');
            } else if (resp.memoHits > 0) {
                badges.push('<span class="badge badge-neutral">MeCo 累计命中: ' + escapeHtml(resp.memoHits) + '</span>');
            }
            if (resp.recommendedAlgorithm) {
                badges.push('<span class="badge badge-purple">推荐算法: ' + escapeHtml(resp.recommendedAlgorithm) + '</span>');
            }
            if (resp.toolUsed) {
                badges.push('<span class="badge badge-info">🔧 ' + escapeHtml(resp.toolUsed) + '</span>');
            }

            let actionHtml = '';
            if (resp.recommendedAlgorithm) {
                actionHtml += '<div class="chat-action-bar">' +
                    '<button type="button" class="btn btn-secondary btn-sm js-apply-rec-algo" data-algo="' + escapeHtml(resp.recommendedAlgorithm) + '">一键切换为 ' + escapeHtml(resp.recommendedAlgorithm) + '</button>' +
                    '</div>';
            }
            if (resp.actionResult != null) {
                actionHtml += '<details class="event-json-details"><summary>查看工具返回结果 (actionResult)</summary>' +
                    '<pre class="json-pre">' + escapeHtml(JSON.stringify(resp.actionResult, null, 2)) + '</pre>' +
                    '</details>';
            }

            appendChatMessage(
                'assistant',
                '<div class="chat-meta"><strong>CrowdOS AI Agent</strong>' + badges.join('') + '</div>' +
                '<p>' + escapeHtml(resp.reply || '(无回复内容)') + '</p>' +
                actionHtml
            );

            scheduleSnapshotRefresh();
        } catch (err) {
            appendChatMessage('assistant', '<div class="chat-meta"><span class="badge badge-danger">请求失败</span></div><p>' + escapeHtml(err.message) + '</p>');
            showToast('AI 助手调用失败: ' + err.message, 'error');
        } finally {
            if (sendBtn) sendBtn.disabled = false;
        }
    }

    /* ================= Action Handlers ================= */
    function parseCsvList(str) {
        if (!str) return [];
        return str.split(/[,，\s]+/).map((s) => s.trim()).filter(Boolean);
    }

    function parseOptionalNumber(val) {
        if (val === null || val === undefined || String(val).trim() === '') return null;
        const n = Number(val);
        return Number.isFinite(n) ? n : null;
    }

    function stopAutoStep() {
        if (state.autoStepTimer) {
            clearInterval(state.autoStepTimer);
            state.autoStepTimer = null;
        }
        const btn = $('btnAutoStep');
        if (btn) {
            btn.classList.remove('active-toggle');
            btn.setAttribute('aria-pressed', 'false');
        }
        if ($('autoStepIcon')) $('autoStepIcon').textContent = '⏩';
        if ($('autoStepLabel')) $('autoStepLabel').textContent = '连续跑';
    }

    async function runSingleStep(silent) {
        try {
            const resp = await apiFetch('/api/v1/hybrid/step', {
                method: 'POST',
                body: { autoDispatch: true, autoEvaluate: true, evaluationMethod: 'truth-discovery' }
            });
            if (resp && resp.snapshot) {
                applySnapshot(resp.snapshot);
            } else {
                await refreshSnapshot();
            }
            if (!silent) {
                showToast('步进 #' + resp.stepNumber + '：移动 ' + resp.movedWorkers + ' 工人，新增 ' + resp.newSubmissions + ' 提交，TRO 结算 ' + resp.evaluatedTasks + ' 任务', 'success');
            }
        } catch (err) {
            stopAutoStep();
            showToast('步进失败: ' + err.message, 'error');
        }
    }

    function bindEvents() {
        // Theme toggle
        $('themeToggleBtn').addEventListener('click', () => {
            applyTheme(state.theme === 'dark' ? 'light' : 'dark');
        });

        // Beginner Help Modal & Guided Onboarding Buttons
        if ($('btnOpenHelp')) $('btnOpenHelp').addEventListener('click', openHelpModal);
        if ($('btnCloseHelp')) $('btnCloseHelp').addEventListener('click', closeHelpModal);
        if ($('btnHelpGotIt')) $('btnHelpGotIt').addEventListener('click', closeHelpModal);
        if ($('btnHelpRunDemo')) $('btnHelpRunDemo').addEventListener('click', runOneClickGuidedTour);
        if ($('btnOneClickTour')) $('btnOneClickTour').addEventListener('click', runOneClickGuidedTour);
        if ($('btnStepByStepStart')) {
            $('btnStepByStepStart').addEventListener('click', () => {
                $('presetSelect').value = 'CAMPUS_MCS';
                $('btnLoadPreset').click();
            });
        }
        if ($('btnViewResults')) {
            $('btnViewResults').addEventListener('click', () => {
                activateTab('workers');
            });
        }
        if ($('btnCoachNext')) {
            $('btnCoachNext').addEventListener('click', () => {
                const action = $('btnCoachNext').dataset.action || 'tour';
                if (action === 'tour') {
                    runOneClickGuidedTour();
                } else if (action === 'dispatch') {
                    $('btnDispatch').click();
                } else if (action === 'step') {
                    runSingleStep(false);
                } else if (action === 'benchmark') {
                    activateTab('benchmark');
                }
            });
        }
        if ($('helpModalBackdrop')) {
            $('helpModalBackdrop').addEventListener('click', (e) => {
                if (e.target === $('helpModalBackdrop')) closeHelpModal();
            });
        }
        document.addEventListener('keydown', (e) => {
            if (e.key === 'Escape') closeHelpModal();
        });

        // Algorithm selector
        $('algoSelect').addEventListener('change', (e) => {
            switchActiveAlgorithm(e.target.value);
        });

        // Quick action buttons
        $('btnDispatch').addEventListener('click', async () => {
            try {
                const resp = await apiFetch('/api/v1/tasks/dispatch', { method: 'POST', body: {} });
                showToast('派单完成 [' + resp.algorithm + ']：分配 ' + resp.dispatchedTaskCount + ' 任务 / ' + resp.totalAssignedWorkers + ' 工人，总距 ' + fmtNum(resp.totalTravelDistance, 1), 'success');
                await refreshSnapshot();
            } catch (err) {
                showToast('派单失败: ' + err.message, 'error');
            }
        });

        $('btnLoadPreset').addEventListener('click', async () => {
            const preset = $('presetSelect').value;
            try {
                const snap = await apiFetch('/api/v1/hybrid/preset', {
                    method: 'POST',
                    body: { preset: preset, seed: 42, clearExisting: true }
                });
                applySnapshot(snap);
                showToast('已加载预设场景 ' + preset + '（任务 ' + state.snapshot.tasks.length + ' · 工人 ' + state.snapshot.participants.length + '）', 'success');
            } catch (err) {
                showToast('加载预设失败: ' + err.message, 'error');
            }
        });

        $('btnSpawnVirtual').addEventListener('click', async () => {
            try {
                const created = await apiFetch('/api/v1/hybrid/spawn', {
                    method: 'POST',
                    body: { count: 5, maliciousRatio: 0.15, minReliability: 0.7, maxReliability: 0.98 }
                });
                showToast('已注入 ' + (Array.isArray(created) ? created.length : 5) + ' 名虚拟工人', 'success');
                await refreshSnapshot();
            } catch (err) {
                showToast('注入虚拟工人失败: ' + err.message, 'error');
            }
        });

        $('btnStepOnce').addEventListener('click', () => runSingleStep(false));

        $('btnAutoStep').addEventListener('click', () => {
            if (state.autoStepTimer) {
                stopAutoStep();
                showToast('已暂停自动步进', 'info');
                return;
            }
            const btn = $('btnAutoStep');
            btn.classList.add('active-toggle');
            btn.setAttribute('aria-pressed', 'true');
            $('autoStepIcon').textContent = '⏸';
            $('autoStepLabel').textContent = '暂停步进';
            runSingleStep(true);
            state.autoStepTimer = setInterval(() => runSingleStep(true), 2500);
            showToast('已开启自动步进 (每 2.5 秒推进 1 步)', 'info');
        });

        $('btnReset').addEventListener('click', async () => {
            stopAutoStep();
            try {
                const snap = await apiFetch('/api/v1/hybrid/reset', { method: 'POST' });
                state.canvas.pickedPoint = null;
                applySnapshot(snap);
                showToast('系统画布与状态已重置', 'warn');
            } catch (err) {
                showToast('重置失败: ' + err.message, 'error');
            }
        });

        // Spatial controls
        $('btnModeCanvas').addEventListener('click', () => switchSpatialMode('canvas'));
        $('btnModeMap').addEventListener('click', () => switchSpatialMode('map'));
        $('campusSelect').addEventListener('change', (e) => {
            state.campus = e.target.value;
            if (state.leaflet.map) {
                const cfg = NWPU_CAMPUSES[state.campus] || NWPU_CAMPUSES.changan;
                state.leaflet.map.setView(cfg.center, cfg.zoom);
                renderLeafletMarkers();
            }
        });

        $('chkLayerRadius').addEventListener('change', (e) => { state.canvas.showRadius = e.target.checked; renderCanvas(); });
        $('chkLayerDag').addEventListener('change', (e) => { state.canvas.showDag = e.target.checked; renderCanvas(); });
        $('chkLayerEdges').addEventListener('change', (e) => { state.canvas.showEdges = e.target.checked; renderCanvas(); });
        $('btnZoomIn').addEventListener('click', () => { state.canvas.zoom = Math.min(3.5, state.canvas.zoom * 1.2); renderCanvas(); });
        $('btnZoomOut').addEventListener('click', () => { state.canvas.zoom = Math.max(0.6, state.canvas.zoom / 1.2); renderCanvas(); });
        $('btnZoomReset').addEventListener('click', () => { state.canvas.zoom = 1; state.canvas.panX = 0; state.canvas.panY = 0; renderCanvas(); });

        // Right 5-Tab Switching
        document.querySelectorAll('.tab-btn').forEach((btn) => {
            btn.addEventListener('click', () => activateTab(btn.dataset.tab));
        });

        // Task skill chips sync
        $('taskSkillChips').addEventListener('click', (e) => {
            const btn = e.target.closest('.chip-toggle');
            if (!btn) return;
            btn.classList.toggle('selected');
            const selected = Array.from($('taskSkillChips').querySelectorAll('.chip-toggle.selected')).map((el) => el.dataset.skill);
            $('taskSkills').value = selected.join(', ');
        });

        // Publish Task Form
        $('createTaskForm').addEventListener('submit', async (e) => {
            e.preventDefault();
            const body = {
                title: $('taskTitle').value.trim(),
                x: Number($('taskX').value),
                y: Number($('taskY').value),
                radius: Number($('taskRadius').value),
                taskType: $('taskType').value,
                requiredSkills: parseCsvList($('taskSkills').value),
                rewardPool: parseOptionalNumber($('taskRewardPool').value),
                minSubmissions: parseOptionalNumber($('taskMinSubs').value),
                minReliability: parseOptionalNumber($('taskMinRel').value),
                maxBudget: parseOptionalNumber($('taskMaxBudget').value),
                dependencyTaskIds: parseCsvList($('taskDeps').value),
                trueValue: parseOptionalNumber($('taskTrueValue').value)
            };
            try {
                const created = await apiFetch('/api/v1/tasks', { method: 'POST', body: body });
                showToast('任务发布成功: ' + (created.title || created.id), 'success');
                $('taskTitle').value = '';
                state.canvas.pickedPoint = null;
                await refreshSnapshot();
            } catch (err) {
                showToast('发布任务失败: ' + err.message, 'error');
            }
        });

        // Task filters & delegation
        $('taskFilterPills').addEventListener('click', (e) => {
            const pill = e.target.closest('.filter-pill');
            if (!pill) return;
            state.taskFilter = pill.dataset.filter;
            $('taskFilterPills').querySelectorAll('.filter-pill').forEach((p) => p.classList.toggle('active', p === pill));
            renderTasks();
        });

        $('taskSearchInput').addEventListener('input', (e) => {
            state.taskSearch = e.target.value;
            renderTasks();
        });

        $('taskListContainer').addEventListener('click', async (e) => {
            const dispatchBtn = e.target.closest('.js-dispatch-one');
            if (dispatchBtn) {
                const id = dispatchBtn.dataset.id;
                try {
                    const resp = await apiFetch('/api/v1/tasks/dispatch', { method: 'POST', body: { taskIds: [id] } });
                    showToast('任务 ' + id + ' 派单完成：分配 ' + resp.totalAssignedWorkers + ' 名工人', 'success');
                    await refreshSnapshot();
                } catch (err) {
                    showToast('派单失败: ' + err.message, 'error');
                }
                return;
            }

            const evalBtn = e.target.closest('.js-eval-task');
            if (evalBtn) {
                const id = evalBtn.dataset.id;
                const card = evalBtn.closest('.item-card');
                const methodSel = card ? card.querySelector('.js-eval-method') : null;
                const method = methodSel ? methodSel.value : 'truth-discovery';
                try {
                    const resp = await apiFetch('/api/v1/tasks/' + encodeURIComponent(id) + '/evaluate', {
                        method: 'POST',
                        body: { method: method }
                    });
                    const truth = resp.qualityReport && (resp.qualityReport.aggregatedNumericTruth != null
                        ? fmtNum(resp.qualityReport.aggregatedNumericTruth, 3)
                        : resp.qualityReport.aggregatedCategoryTruth);
                    showToast('TRO 质检完成 [' + resp.method + ']：估计真值 ' + (truth || '—'), 'success');
                    await refreshSnapshot();
                } catch (err) {
                    showToast('TRO 质检失败: ' + err.message, 'error');
                }
                return;
            }

            const delBtn = e.target.closest('.js-delete-task');
            if (delBtn) {
                const id = delBtn.dataset.id;
                try {
                    await apiFetch('/api/v1/tasks/' + encodeURIComponent(id), { method: 'DELETE' });
                    showToast('已删除任务 ' + id, 'warn');
                    await refreshSnapshot();
                } catch (err) {
                    showToast('删除任务失败: ' + err.message, 'error');
                }
            }
        });

        // Register Worker Form
        $('registerWorkerForm').addEventListener('submit', async (e) => {
            e.preventDefault();
            const body = {
                name: $('workerName').value.trim(),
                kind: $('workerKind').value,
                x: Number($('workerX').value),
                y: Number($('workerY').value),
                reliability: Number($('workerRel').value),
                bidCost: Number($('workerBid').value),
                skills: parseCsvList($('workerSkills').value),
                malicious: $('workerMalicious').checked
            };
            try {
                const created = await apiFetch('/api/v1/participants', { method: 'POST', body: body });
                showToast('已注册工人 ' + (created.name || created.id), 'success');
                $('workerName').value = '';
                await refreshSnapshot();
            } catch (err) {
                showToast('注册工人失败: ' + err.message, 'error');
            }
        });

        // Worker filters & status toggle
        $('workerFilterPills').addEventListener('click', (e) => {
            const pill = e.target.closest('.filter-pill');
            if (!pill) return;
            state.workerFilter = pill.dataset.filter;
            $('workerFilterPills').querySelectorAll('.filter-pill').forEach((p) => p.classList.toggle('active', p === pill));
            renderWorkersAndLeaderboard();
        });

        $('workerListContainer').addEventListener('click', async (e) => {
            const btn = e.target.closest('.js-toggle-worker-status');
            if (!btn) return;
            const id = btn.dataset.id;
            const nextStatus = btn.dataset.next;
            try {
                await apiFetch('/api/v1/participants/' + encodeURIComponent(id), {
                    method: 'PUT',
                    body: { status: nextStatus }
                });
                showToast('工人 ' + id + ' 状态已更新为 ' + nextStatus, 'info');
                await refreshSnapshot();
            } catch (err) {
                showToast('更新状态失败: ' + err.message, 'error');
            }
        });

        // Event Stream controls
        $('eventTypeFilter').addEventListener('change', (e) => {
            state.eventTypeFilter = e.target.value;
            renderEvents();
        });

        $('btnPauseEvents').addEventListener('click', () => {
            state.eventsPaused = !state.eventsPaused;
            $('btnPauseEvents').textContent = state.eventsPaused ? '恢复' : '暂停';
            $('btnPauseEvents').classList.toggle('active-toggle', state.eventsPaused);
        });

        $('btnClearEvents').addEventListener('click', () => {
            state.events = [];
            renderEvents();
            $('tabCountEvents').textContent = '0';
        });

        // Benchmark Lab controls
        $('benchUseCanvas').addEventListener('change', (e) => {
            $('benchPreset').disabled = e.target.checked;
        });

        $('benchAlgoChips').addEventListener('click', (e) => {
            const btn = e.target.closest('.chip-toggle');
            if (!btn) return;
            const name = btn.dataset.algo;
            if (state.selectedBenchAlgos.has(name)) {
                state.selectedBenchAlgos.delete(name);
            } else {
                state.selectedBenchAlgos.add(name);
            }
            renderBenchmarkAlgoChips();
        });

        $('btnBenchSelAll').addEventListener('click', () => {
            state.algorithms.forEach((a) => state.selectedBenchAlgos.add(a.name));
            renderBenchmarkAlgoChips();
        });

        $('btnBenchSelPapers').addEventListener('click', () => {
            state.selectedBenchAlgos.clear();
            state.algorithms.filter((a) => a.hasPaperReference).forEach((a) => state.selectedBenchAlgos.add(a.name));
            renderBenchmarkAlgoChips();
        });

        $('btnBenchSelBaselines').addEventListener('click', () => {
            state.selectedBenchAlgos.clear();
            state.algorithms.filter((a) => a.builtIn && !a.hasPaperReference).forEach((a) => state.selectedBenchAlgos.add(a.name));
            renderBenchmarkAlgoChips();
        });

        $('btnBenchSelNone').addEventListener('click', () => {
            state.selectedBenchAlgos.clear();
            renderBenchmarkAlgoChips();
        });

        $('benchmarkForm').addEventListener('submit', async (e) => {
            e.preventDefault();
            const runBtn = $('btnRunBenchmark');
            runBtn.disabled = true;
            const origHtml = runBtn.innerHTML;
            runBtn.textContent = '⏳ 正在运行多算法评测...';

            const body = {
                algorithms: Array.from(state.selectedBenchAlgos),
                preset: $('benchPreset').value,
                useCurrentCanvas: $('benchUseCanvas').checked,
                seed: Number($('benchSeed').value || 42),
                timeSlots: Number($('benchTimeSlots').value || 1),
                enableReliability: $('benchEnableReliability').checked,
                enableNoise: $('benchEnableNoise').checked
            };

            try {
                const resp = await apiFetch('/api/v1/benchmark/run', { method: 'POST', body: body });
                state.benchmarkResponse = resp;
                renderBenchmarkResults();
                showToast('基准对比完成：共评测 ' + (resp.results ? resp.results.length : 0) + ' 个算法', 'success');
            } catch (err) {
                showToast('运行基准对比失败: ' + err.message, 'error');
            } finally {
                runBtn.disabled = false;
                runBtn.innerHTML = origHtml;
            }
        });

        $('benchMetricSwitcher').addEventListener('click', (e) => {
            const btn = e.target.closest('.filter-pill');
            if (!btn) return;
            state.benchMetric = btn.dataset.metric;
            $('benchMetricSwitcher').querySelectorAll('.filter-pill').forEach((p) => p.classList.toggle('active', p === btn));
            renderBenchmarkResults();
        });

        $('btnCopyMarkdown').addEventListener('click', async () => {
            const md = state.benchmarkResponse && state.benchmarkResponse.markdown;
            if (!md) return;
            try {
                if (navigator.clipboard && navigator.clipboard.writeText) {
                    await navigator.clipboard.writeText(md);
                } else {
                    const ta = document.createElement('textarea');
                    ta.value = md;
                    document.body.appendChild(ta);
                    ta.select();
                    document.execCommand('copy');
                    ta.remove();
                }
                showToast('已复制 Markdown 对比表格到剪贴板', 'success');
            } catch (_err) {
                showToast('复制失败，请检查浏览器剪贴板权限', 'warn');
            }
        });

        $('btnDownloadCsv').addEventListener('click', () => {
            const csv = state.benchmarkResponse && state.benchmarkResponse.csv;
            if (!csv) return;
            const blob = new Blob([csv], { type: 'text/csv;charset=utf-8' });
            const url = URL.createObjectURL(blob);
            const a = document.createElement('a');
            a.href = url;
            a.download = 'crowdos-benchmark-' + (state.benchmarkResponse.scenarioName || 'results') + '.csv';
            document.body.appendChild(a);
            a.click();
            a.remove();
            setTimeout(() => URL.revokeObjectURL(url), 1000);
        });

        // AI Agent controls
        $('agentQuickPrompts').addEventListener('click', (e) => {
            const chip = e.target.closest('.prompt-chip');
            if (!chip) return;
            $('agentPromptInput').value = chip.dataset.prompt;
            sendAgentPrompt(chip.dataset.prompt);
            $('agentPromptInput').value = '';
        });

        $('agentChatForm').addEventListener('submit', (e) => {
            e.preventDefault();
            const input = $('agentPromptInput');
            const text = input.value.trim();
            if (!text) return;
            input.value = '';
            sendAgentPrompt(text);
        });

        $('btnClearChat').addEventListener('click', () => {
            $('chatTimeline').innerHTML = '';
        });

        $('chatTimeline').addEventListener('click', (e) => {
            const btn = e.target.closest('.js-apply-rec-algo');
            if (!btn) return;
            switchActiveAlgorithm(btn.dataset.algo);
        });
    }

    async function bootstrap() {
        initTheme();
        initCanvasInteractions();
        bindEvents();
        await Promise.all([loadAlgorithms(), refreshSnapshot()]);
        connectSse();
    }

    document.addEventListener('DOMContentLoaded', bootstrap);
})();
