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
        'MEDIA_UPLOADED',
        'TRAJECTORY_UPDATED',
        'TRO_EVALUATED',
        'REWARDS_SETTLED',
        'SENSOR_INGESTED',
        'PRESET_LOADED',
        'DATASET_IMPORTED',
        'VIRTUAL_WORKERS_SPAWNED',
        'HYBRID_STEP',
        'HYBRID_STEP_EXECUTED',
        'SYSTEM_RESET',
        'BENCHMARK_COMPLETED',
        'PARAMETER_SWEEP_COMPLETED',
        'PRIVACY_CONFIG_UPDATED',
        'PARTICIPANT_RECHARGED',
        'INCENTIVE_EVALUATED'
    ];

    const TRAJECTORY_PALETTE = [
        '#38bdf8',
        '#34d399',
        '#fbbf24',
        '#a78bfa',
        '#fb7185',
        '#22d3ee',
        '#f97316',
        '#4ade80',
        '#e879f9',
        '#60a5fa'
    ];

    const PASSCODE_STORAGE_KEY = 'crowdos_passcode';
    const AGENT_LLM_SESSION_KEY = 'crowdos_agent_llm_session';

    const ANALYSIS_SOURCE_LABELS = {
        BENCHMARK: '多算法横评 (BENCHMARK)',
        SWEEP: '参数敏感性扫描 (SWEEP)',
        INCENTIVE: '博弈激励 IR/IC 审计 (INCENTIVE)',
        PRIVACY_TRADEOFF: 'Geo-DP 隐私-效用权衡 (PRIVACY_TRADEOFF)',
        LIVE_SNAPSHOT: '实景运行状态快照 (LIVE_SNAPSHOT)'
    };

    const BENCHMARK_METRICS = {
        assignmentRate: {
            label: '分配率 Assignment Rate (%)',
            higherBetter: true,
            isPercentage: true,
            digits: 1,
            unit: '%',
            getValue: (r) => (typeof r.assignmentRate === 'number' ? r.assignmentRate * 100 : null),
            format: (v) => (v == null ? 'N/A' : v.toFixed(1) + '%')
        },
        completionRate: {
            label: '完成率 Completion Rate (%)',
            higherBetter: true,
            isPercentage: true,
            digits: 1,
            unit: '%',
            getValue: (r) => (typeof r.completionRate === 'number' ? r.completionRate * 100 : null),
            format: (v) => (v == null ? 'N/A' : v.toFixed(1) + '%')
        },
        totalTravelDistance: {
            label: '总移动距离 Total Travel Distance',
            higherBetter: false,
            isPercentage: false,
            digits: 2,
            unit: '',
            getValue: (r) => (typeof r.totalTravelDistance === 'number' ? r.totalTravelDistance : null),
            format: (v) => (v == null ? 'N/A' : v.toFixed(2))
        },
        totalCost: {
            label: '总成本 Total Cost',
            higherBetter: false,
            isPercentage: false,
            digits: 2,
            unit: '',
            getValue: (r) => (typeof r.totalCost === 'number' ? r.totalCost : null),
            format: (v) => (v == null ? 'N/A' : v.toFixed(2))
        },
        workloadGini: {
            label: '负载均衡 Workload Gini',
            higherBetter: false,
            isPercentage: false,
            digits: 3,
            unit: '',
            getValue: (r) => (typeof r.workloadGini === 'number' ? r.workloadGini : null),
            format: (v) => (v == null ? 'N/A' : v.toFixed(3))
        },
        truthMae: {
            label: '真值误差 Truth MAE',
            higherBetter: false,
            isPercentage: false,
            digits: 3,
            unit: '',
            getValue: (r) => (typeof r.truthMae === 'number' && !Number.isNaN(r.truthMae) ? r.truthMae : null),
            format: (v) => (v == null ? 'N/A' : v.toFixed(3))
        },
        runtimeMillis: {
            label: '运行耗时 Runtime (ms)',
            higherBetter: false,
            isPercentage: false,
            digits: 2,
            unit: ' ms',
            getValue: (r) => (typeof r.runtimeMillis === 'number' ? r.runtimeMillis : null),
            format: (v) => (v == null ? 'N/A' : v.toFixed(2) + ' ms')
        }
    };

    const BUILT_IN_DATASET_LABELS = {
        geolife_sample: '真实轨迹：北京 GeoLife 样本',
        foursquare_sample: '真实签到：城市 Foursquare POI 样本'
    };

    const SWEEP_PARAM_DEFAULTS = {
        PARTICIPANT_COUNT: {
            values: '10, 20, 30, 40',
            hint: '单位：名工人（建议 3~6 个梯度）'
        },
        TASK_COUNT: {
            values: '8, 14, 20, 26',
            hint: '单位：个任务（考察任务规模上升下的调度表现）'
        },
        MALICIOUS_RATIO: {
            values: '0.0, 0.1, 0.2, 0.3, 0.4',
            hint: '恶意造假比例 0.0~0.5（已自动勾选噪声以评测真值误差 MAE）',
            suggestNoise: true
        },
        RELIABILITY_FLOOR: {
            values: '0.3, 0.5, 0.7, 0.9',
            hint: '工人最低履约概率 0.1~1.0（验证抗爽约鲁棒性）'
        },
        BUDGET_SCALE: {
            values: '0.5, 0.8, 1.0, 1.3, 1.6',
            hint: '预算宽松倍率（观察成本与拍卖机制变化）'
        },
        TIME_SLOTS: {
            values: '1, 2, 3, 4, 5',
            hint: '动态到达时间片数（扫描时覆盖基准时间片设置）'
        },
        PRIVACY_EPSILON: {
            values: '0.1, 0.25, 0.5, 1.0, 2.0, 5.0',
            hint: '地理差分隐私预算 ε（越小保护越强、扰动距离越大，理论 E[r] = 2/ε）'
        }
    };

    const NODE_TYPE_META = {
        HUMAN: {
            label: '行人',
            icon: '🚶',
            badgeCls: 'badge-info',
            accent: '#34d399',
            defaults: { maxRange: 60, speed: 15, sensingRadius: 12, energyPerDistance: 0.20, payloadCapacity: 2.0 }
        },
        UAV: {
            label: '无人机',
            icon: '🚁',
            badgeCls: 'badge-uav',
            accent: '#06b6d4',
            defaults: { maxRange: 140, speed: 40, sensingRadius: 28, energyPerDistance: 0.85, payloadCapacity: 5.0 }
        },
        VEHICLE: {
            label: '车载',
            icon: '🚗',
            badgeCls: 'badge-vehicle',
            accent: '#f59e0b',
            defaults: { maxRange: 250, speed: 30, sensingRadius: 20, energyPerDistance: 0.35, payloadCapacity: 50.0 }
        }
    };

    const INCENTIVE_MECHANISM_ZH = {
        StackelbergIncentive: 'Stackelberg 标价机制',
        STACKELBERG_POSTED_PRICE: 'Stackelberg 标价机制',
        OnlineDynamicBudget: '在线动态预算激励',
        ONLINE_DYNAMIC_BUDGET: '在线动态预算激励',
        PrivacyTruthfulAuction: '隐私真实拍卖 (Myerson)',
        FirstPriceBaseline: '第一价格基线（非真实对照）',
        FIRST_PRICE_BASELINE: '第一价格基线（非真实对照）'
    };

    const DEFAULT_SWEEP_ALGOS = [
        'T_Most',
        'STCorrelatedMTA',
        'RobustTA',
        'OnlineMultiSkill',
        'PrivacyTruthfulAuction'
    ];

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
        workerNodeTypeFilter: 'ALL',
        selectedBenchAlgos: new Set(),
        benchmarkResponse: null,
        benchMetric: 'completionRate',
        benchChartView: 'interactive',
        benchmarkSvgMetric: 'completionRate',
        researchMode: 'benchmark',
        datasets: [],
        builtInDatasetIds: new Set(['geolife_sample', 'foursquare_sample']),
        selectedSweepAlgos: new Set(),
        sweepResponse: null,
        sweepMetric: 'completionRate',
        incentiveResponse: null,
        privacy: {
            enabled: false,
            epsilon: 0.5,
            seed: 42,
            expectedPerturbationDistance: 4.0,
            meanPerturbationDistance: null,
            maxPerturbationDistance: null,
            overlays: [],
            overlayMap: new Map(),
            viewMode: 'both',
            debounceTimer: null,
            tradeoffResponse: null
        },
        autoStepTimer: null,
        sse: null,
        sseConnected: false,
        sseRetryDelay: 1500,
        sseRetryTimer: null,
        refreshDebounceTimer: null,
        trajectories: [],
        trajectoriesDebounceTimer: null,
        mediaIndex: new Map(),
        networkInfo: null,
        qrCurrentSvg: '',
        qrCurrentUrl: '',
        auth: {
            enabled: false,
            authenticated: true,
            headerName: 'X-CrowdOS-Passcode',
            queryParamName: 'passcode',
            passcode: '',
            initialized: false
        },
        agentLlm: {
            baseUrl: '',
            apiKey: '',
            model: '',
            maxSteps: 6,
            language: 'auto'
        },
        agentInlineAnalyses: new Map(),
        analysis: {
            language: 'zh',
            lastContext: null,
            lastResponse: null,
            requestSeq: 0
        },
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
            showSensingRange: false,
            showDag: true,
            showEdges: true,
            showTrajectories: true,
            showHeatmap: false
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
        PrivacyTruthfulAuction: '隐私保护拍卖',
        HeteroCollab: '人-机-物异构协同',
        StackelbergIncentive: 'Stackelberg博弈激励'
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
        MEDIA_UPLOADED: '照片/媒体上传',
        TRAJECTORY_UPDATED: '轨迹点上报',
        TRO_EVALUATED: 'TRO 真值质检',
        QUALITY_EVALUATED: '质量评估',
        REWARDS_SETTLED: '奖励结算',
        REWARD_ALLOCATED: '发放激励',
        SENSOR_INGESTED: '传感器读数',
        PRESET_LOADED: '加载演示场景',
        DATASET_IMPORTED: '导入真实数据集',
        VIRTUAL_WORKERS_SPAWNED: '添加虚拟工人',
        HYBRID_STEP: '模拟采集推进',
        HYBRID_STEP_EXECUTED: '模拟采集推进',
        SYSTEM_RESET: '清空重置',
        BENCHMARK_COMPLETED: '算法对比完成',
        PARAMETER_SWEEP_COMPLETED: '参数敏感性扫描完成',
        PRIVACY_CONFIG_UPDATED: '地理隐私配置更新',
        PARTICIPANT_RECHARGED: '节点充电恢复',
        INCENTIVE_EVALUATED: '博弈激励审计完成'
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

    function getWorkerBattery(w) {
        if (!w || w.batteryLevel == null || Number.isNaN(Number(w.batteryLevel))) {
            return 100;
        }
        return Math.max(0, Math.min(100, Number(w.batteryLevel)));
    }

    function getBatteryColor(pct) {
        if (pct > 50) return '#10b981';
        if (pct >= 20) return '#f59e0b';
        return '#ef4444';
    }

    function getBatteryClass(pct) {
        if (pct > 50) return 'batt-high';
        if (pct >= 20) return 'batt-mid';
        return 'batt-low';
    }

    function getWorkerSensingRadius(w) {
        const meta = getNodeTypeMeta(w && w.nodeType);
        if (w && w.sensingRadius != null && Number.isFinite(Number(w.sensingRadius)) && Number(w.sensingRadius) > 0) {
            return Number(w.sensingRadius);
        }
        return meta.defaults.sensingRadius;
    }

    function getWorkerEffectiveRange(w) {
        const meta = getNodeTypeMeta(w && w.nodeType);
        const maxRange = (w && w.maxRange != null && Number(w.maxRange) > 0) ? Number(w.maxRange) : meta.defaults.maxRange;
        const epd = (w && w.energyPerDistance != null && Number(w.energyPerDistance) >= 0) ? Number(w.energyPerDistance) : meta.defaults.energyPerDistance;
        const batt = getWorkerBattery(w);
        if (epd <= 0) return maxRange;
        return Math.min(maxRange, batt / epd);
    }

    function getWorkerPerturbed(w) {
        if (!state.privacy.enabled || !w) {
            return null;
        }
        if (w.perturbedX != null && w.perturbedY != null && Number.isFinite(Number(w.perturbedX)) && Number.isFinite(Number(w.perturbedY))) {
            const px = Number(w.perturbedX);
            const py = Number(w.perturbedY);
            const dist = w.perturbationDistance != null && Number.isFinite(Number(w.perturbationDistance))
                ? Number(w.perturbationDistance)
                : Math.hypot(px - Number(w.x || 0), py - Number(w.y || 0));
            return { px, py, dist };
        }
        const ov = state.privacy.overlayMap.get(w.id);
        if (ov && ov.perturbedX != null && ov.perturbedY != null && Number.isFinite(Number(ov.perturbedX)) && Number.isFinite(Number(ov.perturbedY))) {
            const px = Number(ov.perturbedX);
            const py = Number(ov.perturbedY);
            const dist = ov.perturbationDistance != null && Number.isFinite(Number(ov.perturbationDistance))
                ? Number(ov.perturbationDistance)
                : Math.hypot(px - Number(w.x || 0), py - Number(w.y || 0));
            return { px, py, dist };
        }
        return null;
    }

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

    function isBuiltInDataset(id) {
        if (!id) return false;
        return state.builtInDatasetIds.has(String(id).trim());
    }

    function sanitizeFilenamePart(str) {
        return String(str || 'export').replace(/[^a-zA-Z0-9._-]+/g, '_').replace(/^_+|_+$/g, '') || 'export';
    }

    async function copyTextToClipboard(text, successMsg) {
        if (!text || !String(text).trim()) {
            showToast('暂无可复制的导出内容', 'warn');
            return;
        }
        try {
            if (navigator.clipboard && navigator.clipboard.writeText) {
                await navigator.clipboard.writeText(text);
            } else {
                const ta = document.createElement('textarea');
                ta.value = text;
                ta.style.position = 'fixed';
                ta.style.opacity = '0';
                document.body.appendChild(ta);
                ta.select();
                document.execCommand('copy');
                ta.remove();
            }
            showToast(successMsg || '已复制到剪贴板', 'success');
        } catch (_err) {
            showToast('复制失败，请检查浏览器剪贴板权限', 'warn');
        }
    }

    function downloadTextFile(content, filename, mimeType) {
        if (!content || !String(content).trim()) {
            showToast('暂无可下载的文件内容', 'warn');
            return;
        }
        const blob = new Blob([content], { type: mimeType || 'text/plain;charset=utf-8' });
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = filename || 'crowdos-export.txt';
        document.body.appendChild(a);
        a.click();
        a.remove();
        setTimeout(() => URL.revokeObjectURL(url), 1000);
    }

    function mountSvgSafely(container, svgString, emptyMsg) {
        if (!container) return;
        const raw = svgString ? String(svgString).trim() : '';
        if (!raw) {
            container.innerHTML = '<div class="empty-state">' + escapeHtml(emptyMsg || '暂无 SVG 图表可显示') + '</div>';
            return;
        }
        try {
            const parser = new DOMParser();
            const doc = parser.parseFromString(raw, 'image/svg+xml');
            const parseErr = doc.querySelector('parsererror');
            const root = doc.documentElement;
            if (parseErr || !root || root.tagName.toLowerCase() !== 'svg') {
                container.innerHTML = '<div class="empty-state">SVG 渲染失败，可直接点击上方下载按钮保存原图。</div>';
                return;
            }
            root.querySelectorAll('script').forEach((el) => el.remove());
            root.querySelectorAll('*').forEach((el) => {
                Array.from(el.attributes || []).forEach((attr) => {
                    if (/^on/i.test(attr.name)) {
                        el.removeAttribute(attr.name);
                    }
                });
            });
            root.setAttribute('width', '100%');
            root.removeAttribute('height');
            container.innerHTML = '';
            container.appendChild(document.importNode(root, true));
        } catch (_err) {
            container.innerHTML = '<div class="empty-state">SVG 渲染异常，可直接点击下载按钮保存原图。</div>';
        }
    }

    function extractMetricStats(aggRow, rawRow, metricKey) {
        const cfg = BENCHMARK_METRICS[metricKey] || BENCHMARK_METRICS.completionRate;
        const scale = cfg.isPercentage ? 100 : 1;
        if (aggRow && Object.prototype.hasOwnProperty.call(aggRow, metricKey)) {
            const ms = aggRow[metricKey];
            if (ms && typeof ms === 'object' && typeof ms.mean === 'number' && Number.isFinite(ms.mean) && (ms.sampleCount == null || ms.sampleCount > 0)) {
                const sd = typeof ms.stdDev === 'number' && Number.isFinite(ms.stdDev) ? ms.stdDev : 0;
                return {
                    mean: ms.mean * scale,
                    stdDev: sd * scale,
                    sampleCount: ms.sampleCount != null ? ms.sampleCount : (aggRow.seedCount || 1)
                };
            }
            return null;
        }
        if (rawRow) {
            const v = cfg.getValue(rawRow);
            if (v != null && Number.isFinite(v)) {
                return { mean: v, stdDev: 0, sampleCount: 1 };
            }
        }
        return null;
    }

    function formatStatsHtml(stats, metricKey, showStd, omitUnit) {
        if (!stats) return '<span class="muted">N/A</span>';
        const cfg = BENCHMARK_METRICS[metricKey] || BENCHMARK_METRICS.completionRate;
        const unit = omitUnit ? '' : (cfg.unit || '');
        const meanStr = stats.mean.toFixed(cfg.digits) + unit;
        if (showStd && stats.sampleCount > 1) {
            const stdUnit = cfg.isPercentage ? '%' : '';
            return meanStr + ' <span class="std-muted">± ' + stats.stdDev.toFixed(cfg.digits) + stdUnit + '</span>';
        }
        return meanStr;
    }

    function formatStatsPlain(stats, metricKey, showStd) {
        if (!stats) return 'N/A';
        const cfg = BENCHMARK_METRICS[metricKey] || BENCHMARK_METRICS.completionRate;
        const unit = cfg.unit || '';
        const meanStr = stats.mean.toFixed(cfg.digits) + unit;
        if (showStd && stats.sampleCount > 1) {
            const stdUnit = cfg.isPercentage ? '%' : '';
            return meanStr + ' ± ' + stats.stdDev.toFixed(cfg.digits) + stdUnit;
        }
        return meanStr;
    }

    function formatBytes(bytes) {
        const n = Number(bytes);
        if (!Number.isFinite(n) || n < 0) return '—';
        if (n < 1024) return Math.round(n) + ' B';
        if (n < 1024 * 1024) return (n / 1024).toFixed(1) + ' KB';
        return (n / (1024 * 1024)).toFixed(2) + ' MB';
    }

    function getTrajectoryColor(participantId) {
        const key = String(participantId || '');
        let hash = 0;
        for (let i = 0; i < key.length; i++) {
            hash = ((hash * 31) + key.charCodeAt(i)) >>> 0;
        }
        return TRAJECTORY_PALETTE[hash % TRAJECTORY_PALETTE.length];
    }

    function withAuthQuery(rawUrl) {
        const url = rawUrl ? String(rawUrl) : '';
        if (!url || !state.auth.passcode) {
            return url;
        }
        const paramName = state.auth.queryParamName || 'passcode';
        const re = new RegExp('([?&])' + paramName.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '=');
        if (re.test(url)) {
            return url;
        }
        const sep = url.includes('?') ? '&' : '?';
        return url + sep + encodeURIComponent(paramName) + '=' + encodeURIComponent(state.auth.passcode);
    }

    function extractInitialPasscode() {
        let fromUrl = '';
        try {
            const params = new URLSearchParams(window.location.search || '');
            fromUrl = (params.get(state.auth.queryParamName || 'passcode') || params.get('passcode') || '').trim();
            if (fromUrl) {
                sessionStorage.setItem(PASSCODE_STORAGE_KEY, fromUrl);
                if (window.history && window.history.replaceState) {
                    const cleanUrl = new URL(window.location.href);
                    cleanUrl.searchParams.delete('passcode');
                    if (state.auth.queryParamName && state.auth.queryParamName !== 'passcode') {
                        cleanUrl.searchParams.delete(state.auth.queryParamName);
                    }
                    window.history.replaceState({}, document.title, cleanUrl.pathname + cleanUrl.search + cleanUrl.hash);
                }
                return fromUrl;
            }
        } catch (_err) {
            // ignore URL parsing / storage errors
        }
        try {
            return (sessionStorage.getItem(PASSCODE_STORAGE_KEY) || '').trim();
        } catch (_err) {
            return '';
        }
    }

    function updateAuthStatusButton() {
        const btn = $('btnAuthLockStatus');
        const txt = $('authLockStatusText');
        if (!btn) return;
        btn.classList.toggle('hidden', !state.auth.enabled);
        if (txt) {
            txt.textContent = state.auth.authenticated ? '口令已解锁' : '口令未解锁';
        }
    }

    function openAuthLockModal(errorMsg) {
        if (!state.auth.authenticated) {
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
            state.sseConnected = false;
        }
        const modal = $('authLockModalBackdrop');
        const errBox = $('authLockError');
        const input = $('authPasscodeInput');
        const cancelBtn = $('btnAuthLockCancel');
        if (cancelBtn) {
            cancelBtn.classList.toggle('hidden', !state.auth.authenticated);
        }
        if (errBox) {
            if (errorMsg) {
                errBox.textContent = errorMsg;
                errBox.classList.remove('hidden');
            } else {
                errBox.textContent = '';
                errBox.classList.add('hidden');
            }
        }
        if (modal) {
            modal.classList.remove('hidden');
        }
        if (input) {
            input.value = '';
            setTimeout(() => input.focus(), 30);
        }
    }

    function closeAuthLockModal() {
        const modal = $('authLockModalBackdrop');
        const errBox = $('authLockError');
        if (modal) modal.classList.add('hidden');
        if (errBox) {
            errBox.textContent = '';
            errBox.classList.add('hidden');
        }
    }

    async function checkAuthStatus(candidatePasscode) {
        const candidate = candidatePasscode ? String(candidatePasscode).trim() : '';
        const headers = {};
        if (candidate) {
            headers[state.auth.headerName || 'X-CrowdOS-Passcode'] = candidate;
        }
        try {
            const res = await fetch('/api/v1/auth/status', { headers: headers });
            if (!res.ok) {
                state.auth.initialized = true;
                return state.auth;
            }
            const data = await res.json();
            state.auth.enabled = Boolean(data && data.enabled);
            state.auth.authenticated = data && data.authenticated !== undefined ? Boolean(data.authenticated) : !state.auth.enabled;
            if (data && data.headerName) {
                state.auth.headerName = data.headerName;
            }
            if (data && data.queryParamName) {
                state.auth.queryParamName = data.queryParamName;
            }
            if (state.auth.authenticated && candidate) {
                state.auth.passcode = candidate;
                try {
                    sessionStorage.setItem(PASSCODE_STORAGE_KEY, candidate);
                } catch (_e) {
                    // ignore storage quota errors
                }
            } else if (state.auth.enabled && !state.auth.authenticated) {
                state.auth.passcode = '';
                try {
                    sessionStorage.removeItem(PASSCODE_STORAGE_KEY);
                } catch (_e) {
                    // ignore
                }
            }
            state.auth.initialized = true;
            updateAuthStatusButton();
            return state.auth;
        } catch (_err) {
            state.auth.initialized = true;
            return state.auth;
        }
    }

    async function apiFetch(url, options) {
        const opts = Object.assign({}, options || {});
        opts.headers = Object.assign({}, opts.headers || {});
        if (state.auth.passcode) {
            const headerName = state.auth.headerName || 'X-CrowdOS-Passcode';
            if (!opts.headers[headerName]) {
                opts.headers[headerName] = state.auth.passcode;
            }
        }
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
        if (res.status === 401) {
            state.auth.enabled = true;
            state.auth.authenticated = false;
            state.auth.passcode = '';
            try {
                sessionStorage.removeItem(PASSCODE_STORAGE_KEY);
            } catch (_e) {
                // ignore
            }
            updateAuthStatusButton();
            openAuthLockModal('外场访问口令无效或已过期，请输入正确口令后继续操作。');
        }
        if (!res.ok) {
            const msg = (json && (json.message || json.error)) || ('HTTP ' + res.status + ' ' + res.statusText);
            throw new Error(msg);
        }
        return json;
    }

    /* ================= Offline LAN QR Modal ================= */
    function openQrJoinModal() {
        const modal = $('qrJoinModalBackdrop');
        if (modal) modal.classList.remove('hidden');
        loadNetworkInfoForQr();
    }

    function closeQrJoinModal() {
        const modal = $('qrJoinModalBackdrop');
        if (modal) modal.classList.add('hidden');
    }

    function resolveQrTargetUrl() {
        const input = $('qrCustomUrlInput');
        let baseUrl = (input && input.value ? input.value : '').trim();
        if (!baseUrl) {
            baseUrl = window.location.origin + '/worker';
        }
        const passRow = $('qrPasscodeRow');
        const passChk = $('chkQrIncludePasscode');
        const includePass = Boolean(
            passRow && !passRow.classList.contains('hidden') &&
            passChk && passChk.checked &&
            state.auth.passcode
        );
        if (!includePass) {
            return baseUrl;
        }
        const paramName = state.auth.queryParamName || 'passcode';
        const re = new RegExp('([?&])' + paramName.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '=');
        if (re.test(baseUrl)) {
            return baseUrl;
        }
        const sep = baseUrl.includes('?') ? '&' : '?';
        return baseUrl + sep + encodeURIComponent(paramName) + '=' + encodeURIComponent(state.auth.passcode);
    }

    function renderQrPreview() {
        const container = $('qrSvgContainer');
        const metaEl = $('qrSvgMeta');
        const urlEl = $('qrResolvedUrlText');
        const targetUrl = resolveQrTargetUrl();
        state.qrCurrentUrl = targetUrl;

        if (urlEl) {
            urlEl.textContent = targetUrl || '—';
        }
        if (!container) return;

        if (!window.CrowdOSQrCode || typeof window.CrowdOSQrCode.toSvg !== 'function') {
            state.qrCurrentSvg = '';
            container.innerHTML = '<div class="empty-state">离线二维码引擎未加载（qrcode-svg.js）</div>';
            if (metaEl) metaEl.textContent = '二维码引擎缺失';
            return;
        }

        try {
            let eccLevel = 'M';
            let qrInfo = null;
            try {
                qrInfo = window.CrowdOSQrCode.encode(targetUrl, 'M');
            } catch (_overM) {
                eccLevel = 'L';
                qrInfo = window.CrowdOSQrCode.encode(targetUrl, 'L');
            }
            const svgStr = window.CrowdOSQrCode.toSvg(targetUrl, {
                eccLevel: eccLevel,
                margin: 4,
                darkColor: '#000000',
                lightColor: '#ffffff',
                title: 'CrowdOS Worker Join QR'
            });
            state.qrCurrentSvg = svgStr;
            mountSvgSafely(container, svgStr, '二维码生成失败');
            if (metaEl && qrInfo) {
                metaEl.textContent = 'ISO/IEC 18004 · V' + qrInfo.version + ' (' + qrInfo.size + '×' + qrInfo.size + ') · ECC-' + qrInfo.eccLevel + ' · Mask ' + qrInfo.mask;
            }
        } catch (err) {
            state.qrCurrentSvg = '';
            container.innerHTML = '<div class="empty-state">链接过长，超出 QR 版本 1–10 容量上限：' + escapeHtml(err.message) + '</div>';
            if (metaEl) metaEl.textContent = '编码失败';
        }
    }

    async function loadNetworkInfoForQr() {
        const lanSelect = $('qrLanSelect');
        const customInput = $('qrCustomUrlInput');
        const protoBadge = $('qrProtocolBadge');
        const authBadge = $('qrAuthBadge');
        const httpTip = $('qrHttpTip');
        const passRow = $('qrPasscodeRow');

        try {
            const info = await apiFetch('/api/v1/system/network-info');
            state.networkInfo = info;

            const isHttps = Boolean(info && (info.httpsEnabled || String(info.scheme || '').toLowerCase() === 'https'));
            const isAuth = Boolean((info && info.authEnabled) || state.auth.enabled);

            if (protoBadge) {
                protoBadge.className = 'badge ' + (isHttps ? 'badge-success' : 'badge-warn');
                protoBadge.textContent = isHttps
                    ? ('🔒 HTTPS 安全连接 (:' + (info.port || 8443) + ') · GPS/相机可用')
                    : ('⚠️ HTTP 模式 (:' + (info.port || 8080) + ') · GPS/相机可能受限');
            }
            if (httpTip) {
                httpTip.classList.toggle('hidden', isHttps);
            }
            if (authBadge) {
                authBadge.className = 'badge ' + (isAuth ? 'badge-purple' : 'badge-neutral');
                authBadge.textContent = isAuth ? '🔐 外场口令保护已开启' : '🔓 免口令开放接入';
            }
            if (passRow) {
                passRow.classList.toggle('hidden', !(isAuth && Boolean(state.auth.passcode)));
            }

            const addrs = Array.isArray(info && info.lanAddresses) ? info.lanAddresses : [];
            let recommendedUrl = (info && info.recommendedWorkerUrl) || '';

            if (lanSelect) {
                lanSelect.innerHTML = '';
                let selectedVal = '';
                addrs.forEach((a) => {
                    if (!a || !a.workerUrl) return;
                    const opt = document.createElement('option');
                    opt.value = a.workerUrl;
                    const iface = a.displayName || a.interfaceName || 'LAN';
                    opt.textContent = (a.recommended ? '★ ' : '') + a.ip + ' · ' + iface;
                    lanSelect.appendChild(opt);
                    if (a.recommended && !selectedVal) {
                        selectedVal = a.workerUrl;
                    }
                });
                if (info && info.localhostWorkerUrl) {
                    const hasLocal = addrs.some((a) => a && a.workerUrl === info.localhostWorkerUrl);
                    if (!hasLocal) {
                        const opt = document.createElement('option');
                        opt.value = info.localhostWorkerUrl;
                        opt.textContent = '本机回环 · ' + info.localhostWorkerUrl;
                        lanSelect.appendChild(opt);
                    }
                }
                if (lanSelect.options.length === 0) {
                    const fallback = window.location.origin + '/worker';
                    const opt = document.createElement('option');
                    opt.value = fallback;
                    opt.textContent = '当前页面地址 · ' + fallback;
                    lanSelect.appendChild(opt);
                }
                if (!selectedVal) {
                    selectedVal = recommendedUrl || lanSelect.options[0].value;
                }
                lanSelect.value = selectedVal;
                if (!lanSelect.value && lanSelect.options.length > 0) {
                    lanSelect.selectedIndex = 0;
                    selectedVal = lanSelect.value;
                }
                recommendedUrl = selectedVal;
            }

            if (customInput) {
                customInput.value = recommendedUrl || (info && info.recommendedWorkerUrl) || (window.location.origin + '/worker');
            }
            renderQrPreview();
        } catch (err) {
            if (protoBadge) {
                const isHttps = window.location.protocol === 'https:';
                protoBadge.className = 'badge ' + (isHttps ? 'badge-success' : 'badge-warn');
                protoBadge.textContent = isHttps ? '🔒 HTTPS 模式' : '⚠️ HTTP 模式';
            }
            if (httpTip) {
                httpTip.classList.toggle('hidden', window.location.protocol === 'https:');
            }
            if (customInput && !customInput.value.trim()) {
                customInput.value = window.location.origin + '/worker';
            }
            renderQrPreview();
            showToast('探测局域网地址失败，已回退至当前页面地址: ' + err.message, 'warn');
        }
    }

    /* ================= Multimodal Photo Lightbox ================= */
    function registerMediaItem(item, fallbackTaskId) {
        if (!item || typeof item !== 'object') return '';
        const rawUrl = item.url || item.mediaUrl || (item.id || item.mediaId ? ('/api/v1/media/' + encodeURIComponent(item.id || item.mediaId)) : '');
        if (!rawUrl) return '';
        const key = String(item.id || item.mediaId || rawUrl);
        const existing = state.mediaIndex.get(key) || {};
        const merged = {
            id: item.id || item.mediaId || existing.id || key,
            url: rawUrl,
            taskId: item.taskId || fallbackTaskId || existing.taskId || '',
            participantId: item.participantId || existing.participantId || '',
            fileName: item.fileName || existing.fileName || '',
            contentType: item.contentType || existing.contentType || 'image/jpeg',
            sizeBytes: item.sizeBytes != null ? item.sizeBytes : existing.sizeBytes,
            width: item.width != null ? item.width : existing.width,
            height: item.height != null ? item.height : existing.height,
            caption: item.caption || existing.caption || '',
            createdAt: item.createdAt != null ? item.createdAt : existing.createdAt
        };
        state.mediaIndex.set(key, merged);
        return key;
    }

    function openMediaLightbox(mediaKey) {
        const item = typeof mediaKey === 'string' ? state.mediaIndex.get(mediaKey) : mediaKey;
        if (!item || !item.url) {
            showToast('未找到该照片的详细信息', 'warn');
            return;
        }
        const authedUrl = withAuthQuery(item.url);
        const img = $('lightboxImage');
        const titleEl = $('mediaLightboxTitle');
        const capEl = $('lightboxCaption');
        const partEl = $('lightboxParticipant');
        const taskEl = $('lightboxTask');
        const dimEl = $('lightboxDimensions');
        const timeEl = $('lightboxTime');
        const dlBtn = $('btnLightboxDownload');

        if (img) {
            img.src = authedUrl;
            img.alt = item.caption || item.fileName || '现场多模态照片';
        }
        if (titleEl) {
            titleEl.textContent = '📷 ' + (item.fileName || item.id || '现场照片高清预览');
        }
        if (capEl) {
            capEl.textContent = item.caption || '无文字说明（现场上传图片）';
        }
        if (partEl) {
            partEl.textContent = item.participantId || '—';
        }
        if (taskEl) {
            taskEl.textContent = item.taskId || '—';
        }
        if (dimEl) {
            const dimPart = (item.width && item.height) ? (item.width + ' × ' + item.height) : '原图分辨率';
            const sizePart = item.sizeBytes != null ? (' · ' + formatBytes(item.sizeBytes)) : '';
            const typePart = item.contentType ? (' · ' + item.contentType.replace('image/', '').toUpperCase()) : '';
            dimEl.textContent = dimPart + sizePart + typePart;
        }
        if (timeEl) {
            timeEl.textContent = item.createdAt ? new Date(item.createdAt).toLocaleString() : '—';
        }
        if (dlBtn) {
            dlBtn.href = authedUrl;
            const ext = item.contentType && item.contentType.includes('png')
                ? '.png'
                : (item.contentType && item.contentType.includes('webp') ? '.webp' : '.jpg');
            dlBtn.setAttribute('download', item.fileName || ('crowdos-media-' + sanitizeFilenamePart(item.id) + ext));
        }

        const modal = $('mediaLightboxBackdrop');
        if (modal) modal.classList.remove('hidden');
    }

    function closeMediaLightbox() {
        const modal = $('mediaLightboxBackdrop');
        const img = $('lightboxImage');
        if (modal) modal.classList.add('hidden');
        if (img) img.removeAttribute('src');
    }

    /* ================= Spatial Trajectories & Density Heatmap ================= */
    async function loadTrajectories() {
        if (state.auth.enabled && !state.auth.authenticated) {
            return;
        }
        try {
            const resp = await apiFetch('/api/v1/trajectories?limitPerParticipant=200');
            state.trajectories = Array.isArray(resp && resp.trajectories) ? resp.trajectories : [];
            renderCanvas();
            if (state.viewMode === 'map' && state.leaflet.loaded) {
                renderLeafletMarkers();
            }
        } catch (_err) {
            // Keep existing trajectories state on transient errors
        }
    }

    function scheduleTrajectoriesRefresh() {
        if (state.trajectoriesDebounceTimer) {
            clearTimeout(state.trajectoriesDebounceTimer);
        }
        state.trajectoriesDebounceTimer = setTimeout(() => {
            state.trajectoriesDebounceTimer = null;
            loadTrajectories();
        }, 220);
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
        if (state.benchmarkResponse && state.benchChartView === 'interactive') {
            renderBenchmarkSvgChart();
        }
    }

    /* ================= Real-World Datasets Discovery & Import ================= */
    async function loadDatasets() {
        try {
            const list = await apiFetch('/api/v1/datasets');
            if (!Array.isArray(list) || list.length === 0) {
                return;
            }
            state.datasets = list;
            list.forEach((d) => {
                if (d && d.id) {
                    state.builtInDatasetIds.add(d.id);
                }
            });
            syncDatasetOptionGroups();
        } catch (_err) {
            // Keep built-in static fallback options intact
        }
    }

    function formatDatasetOptionLabel(d) {
        const prefix = BUILT_IN_DATASET_LABELS[d.id] || d.name || d.id;
        if (d.participantCount > 0 && d.taskCount > 0) {
            return prefix + ' (' + d.participantCount + '人/' + d.taskCount + '任务)';
        }
        return prefix;
    }

    function syncDatasetOptionGroups() {
        if (!Array.isArray(state.datasets) || state.datasets.length === 0) {
            return;
        }
        ['presetGroupReal', 'benchGroupReal', 'sweepGroupReal'].forEach((groupId) => {
            const grp = $(groupId);
            if (!grp) return;
            const parentSel = grp.parentElement;
            const prevVal = parentSel ? parentSel.value : null;
            grp.innerHTML = '';
            state.datasets.forEach((d) => {
                const opt = document.createElement('option');
                opt.value = d.id;
                opt.textContent = formatDatasetOptionLabel(d);
                if (d.description) {
                    opt.title = d.description;
                }
                grp.appendChild(opt);
            });
            if (parentSel && prevVal) {
                parentSel.value = prevVal;
            }
        });
    }

    async function loadBuiltInDatasetToCanvas(sampleId) {
        const resp = await apiFetch('/api/v1/datasets/import', {
            method: 'POST',
            body: {
                sampleId: sampleId,
                loadToCanvas: true,
                clearExisting: true
            }
        });
        if (resp && resp.snapshot) {
            applySnapshot(resp.snapshot);
        } else {
            await refreshSnapshot();
        }
        const label = BUILT_IN_DATASET_LABELS[sampleId] || (resp && resp.datasetId) || sampleId;
        const pCount = state.snapshot.participants.length;
        const tCount = state.snapshot.tasks.length;
        const slots = resp && resp.scenario && resp.scenario.timeSlots ? resp.scenario.timeSlots : 3;
        const banner = $('importResultBanner');
        if (banner) {
            banner.textContent = '已加载真实样本「' + label + '」：' + pCount + ' 工人 / ' + tCount + ' 任务 / ' + slots + ' 时间片（已同步到左侧地图）';
            banner.classList.remove('hidden');
        }
        showToast('已加载真实数据集 ' + label + '（任务 ' + tCount + ' · 工人 ' + pCount + '）', 'success');
        return resp;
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
            if (state.selectedSweepAlgos.size === 0) {
                resetDefaultSweepAlgos();
            }

            renderAlgorithmSelect();
            renderPaperReferenceBadge();
            renderBenchmarkAlgoChips();
            renderSweepAlgoChips();
        } catch (err) {
            showToast('加载算法列表失败: ' + err.message, 'error');
        }
    }

    function renderAlgorithmSelect() {
        const builtInGroup = $('algoGroupBuiltin');
        const paperGroup = $('algoGroupPaper');
        const extGroup = $('algoGroupExt');
        const select = $('algoSelect');
        if (!builtInGroup || !paperGroup || !select) {
            return;
        }
        builtInGroup.innerHTML = '';
        paperGroup.innerHTML = '';
        if (extGroup) {
            extGroup.innerHTML = '';
        }

        state.algorithms.forEach((entry) => {
            const opt = document.createElement('option');
            opt.value = entry.name;
            const zhHint = ALGO_ZH_HINTS[entry.name] ? (' · ' + ALGO_ZH_HINTS[entry.name]) : '';
            const tag = entry.hasPaperReference && entry.venue
                ? ' [' + entry.venue + (entry.year ? ' ' + entry.year : '') + ']'
                : '';
            opt.textContent = entry.name + zhHint + tag;
            if (entry.hasPaperReference) {
                paperGroup.appendChild(opt);
            } else if (!entry.builtIn && extGroup) {
                extGroup.appendChild(opt);
            } else {
                builtInGroup.appendChild(opt);
            }
        });

        if (extGroup) {
            extGroup.hidden = extGroup.children.length === 0;
        }

        if (state.activeAlgorithm) {
            select.value = state.activeAlgorithm;
        }

        // Sync tradeoff modal algorithm selector
        const tradeoffSel = $('tradeoffAlgorithmSelect');
        if (tradeoffSel && state.algorithms.length > 0) {
            const prev = tradeoffSel.value;
            tradeoffSel.innerHTML = '';
            state.algorithms.forEach((entry) => {
                const opt = document.createElement('option');
                opt.value = entry.name;
                const zhHint = ALGO_ZH_HINTS[entry.name] ? (' · ' + ALGO_ZH_HINTS[entry.name]) : '';
                opt.textContent = entry.name + zhHint;
                tradeoffSel.appendChild(opt);
            });
            if (prev && state.algorithmMap.has(prev)) {
                tradeoffSel.value = prev;
            } else if (state.algorithmMap.has('HeteroCollab')) {
                tradeoffSel.value = 'HeteroCollab';
            } else {
                tradeoffSel.value = state.activeAlgorithm || state.algorithms[0].name;
            }
        }
    }

    function renderPaperReferenceBadge() {
        const entry = state.algorithmMap.get(state.activeAlgorithm);
        const meta = state.activeMetadata && state.activeMetadata.name === state.activeAlgorithm
            ? state.activeMetadata
            : null;

        const hasPaper = Boolean((entry && entry.hasPaperReference) || (meta && meta.hasPaperReference));
        const isSpiExtension = !hasPaper && Boolean(entry && !entry.builtIn);
        const venue = (entry && entry.venue) || (meta && meta.venue) || '';
        const year = (entry && entry.year) || (meta && meta.year) || 0;
        const category = (entry && entry.category) || (meta && meta.category) || (hasPaper ? 'NWPU Paper' : (isSpiExtension ? 'SPI Extension' : 'Built-in Baseline'));
        const paperTitle = (entry && entry.paperTitle) || (meta && meta.paperTitle) || '';
        const authors = (entry && entry.authors) || (meta && meta.authors) || '';
        const summary = (entry && entry.summary) || (meta && meta.summary) || '';
        const constraints = (entry && Array.isArray(entry.supportedConstraints)) ? entry.supportedConstraints : [];

        const pill = $('paperVenuePill');
        const catTag = $('paperCategoryTag');
        if (pill) {
            pill.className = 'paper-pill ' + (hasPaper ? 'paper' : (isSpiExtension ? 'extension' : 'baseline'));
            pill.textContent = hasPaper
                ? ('📄 ' + (venue || '顶刊论文') + (year > 0 ? ' ' + year : ''))
                : (isSpiExtension ? '🧩 SPI 扩展' : '内置基准');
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
            popVenue.textContent = hasPaper ? (venue || 'NWPU Top-Venue') : (isSpiExtension ? 'CrowdOS SPI Extension' : 'Built-in Baseline');
        }
        if (popYear) {
            popYear.textContent = year > 0 ? (year + ' · ' + category) : category;
        }
        if (popTitle) {
            popTitle.textContent = paperTitle || (state.activeAlgorithm + (isSpiExtension ? ' — CrowdOS M5 扩展算法' : ' — CrowdOS 内置调度算法'));
        }
        if (popAuthors) {
            popAuthors.textContent = authors ? ('Authors: ' + authors) : (isSpiExtension ? 'CrowdOS SPI Heterogeneous / Incentive Extension' : 'CrowdOS Kernel Built-in Scheduler');
        }
        if (popSummary) {
            popSummary.textContent = summary || (isSpiExtension
                ? 'CrowdOS Milestone 5 扩展算法，支持人-机-物异构能耗约束与博弈论激励机制。'
                : '内置经典群智感知任务分配基线算法，适用于通用对照评测。');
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
            scheduleTrajectoriesRefresh();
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

        // Keep Geo-DP measured stats synced with latest snapshot participants
        if (state.privacy.enabled) {
            if (state.snapshot.participants.length === 0) {
                state.privacy.overlayMap.clear();
                state.privacy.meanPerturbationDistance = null;
            } else {
                const dists = state.snapshot.participants
                    .map((w) => getWorkerPerturbed(w))
                    .filter(Boolean)
                    .map((p) => p.dist);
                if (dists.length > 0) {
                    state.privacy.meanPerturbationDistance = dists.reduce((a, b) => a + b, 0) / dists.length;
                }
            }
            renderPrivacyToolbarUi();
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
                '！可在右侧查看质检详情、信誉榜，或进入「科研实验」跑多种子横评与参数扫描。';
            nextBtn.textContent = '📊 去科研实验室';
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
            loadTrajectories();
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
        if (state.auth.enabled && !state.auth.authenticated) {
            return;
        }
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
            const es = new EventSource(withAuthQuery('/api/v1/events/stream'));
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
                    const upperType = String(payload.type || '').toUpperCase();
                    scheduleSnapshotRefresh();
                    if (upperType === 'PRIVACY_CONFIG_UPDATED') {
                        loadPrivacyConfig();
                    }
                    if (
                        upperType === 'TRAJECTORY_UPDATED' ||
                        upperType === 'HYBRID_STEP' ||
                        upperType === 'HYBRID_STEP_EXECUTED' ||
                        upperType === 'PRESET_LOADED' ||
                        upperType === 'DATASET_IMPORTED' ||
                        upperType === 'SYSTEM_RESET'
                    ) {
                        scheduleTrajectoriesRefresh();
                    }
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
                if (state.auth.enabled && !state.auth.authenticated) {
                    return;
                }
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
        if (t === 'MEDIA_UPLOADED') return 'ev-media';
        if (t === 'TRAJECTORY_UPDATED') return 'ev-traj';
        if (t.includes('TRO') || t.includes('QUALITY') || t.includes('REWARD') || t.includes('RECHARG')) return 'ev-tro';
        if (t.includes('STEP') || t.includes('DISPATCH') || t.includes('ASSIGN') || t.includes('PRIVACY')) return 'ev-purple';
        if (t.includes('DELETE') || t.includes('RESET')) return 'ev-danger';
        if (t.includes('ALGO') || t.includes('SENSOR') || t.includes('INCENTIVE')) return 'ev-warn';
        return '';
    }

    function renderEventMediaPreviewHtml(ev) {
        if (!ev || !ev.data || typeof ev.data !== 'object') {
            return '';
        }
        const upperType = String(ev.type || '').toUpperCase();
        const rawUrl = ev.data.mediaUrl || ev.data.url || (
            upperType === 'MEDIA_UPLOADED' && ev.data.mediaId
                ? ('/api/v1/media/' + encodeURIComponent(ev.data.mediaId))
                : ''
        );
        if (!rawUrl || (upperType !== 'MEDIA_UPLOADED' && upperType !== 'SUBMISSION_RECEIVED' && !String(rawUrl).includes('/api/v1/media/'))) {
            return '';
        }
        const mediaKey = registerMediaItem({
            id: ev.data.mediaId || ev.data.id || rawUrl,
            url: rawUrl,
            taskId: ev.data.taskId || '',
            participantId: ev.data.participantId || '',
            contentType: ev.data.contentType || 'image/jpeg',
            sizeBytes: ev.data.sizeBytes,
            width: ev.data.width,
            height: ev.data.height,
            caption: ev.data.caption || '',
            createdAt: ev.timestamp
        });
        if (!mediaKey) return '';
        const thumbSrc = withAuthQuery(rawUrl);
        const capText = ev.data.caption || (ev.data.participantId ? ('工人 ' + ev.data.participantId + ' 现场拍摄') : '现场上传照片');
        const subMeta = (ev.data.sizeBytes != null ? formatBytes(ev.data.sizeBytes) + ' · ' : '') + '点击放大查看';
        return (
            '<button type="button" class="event-media-preview js-open-media" data-media-key="' + escapeHtml(mediaKey) + '" title="点击查看高清原图">' +
            '  <img class="event-media-thumb" src="' + escapeHtml(thumbSrc) + '" alt="' + escapeHtml(capText) + '" loading="lazy">' +
            '  <span class="event-media-info">' +
            '    <strong>📷 ' + escapeHtml(capText) + '</strong>' +
            '    <span class="muted small">' + escapeHtml(subMeta) + '</span>' +
            '  </span>' +
            '</button>'
        );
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
            const mediaPreviewHtml = renderEventMediaPreviewHtml(ev);
            return (
                '<div class="event-card ' + eventCardAccentClass(ev.type) + '">' +
                '  <div class="event-head">' +
                '    <span class="badge badge-info">' + escapeHtml(formatEventTypeZh(ev.type)) + '</span>' +
                '    <span class="event-time">' + escapeHtml(fmtTime(ev.timestamp)) + '</span>' +
                '  </div>' +
                '  <p class="event-summary">' + escapeHtml(ev.summary || '(无摘要)') + '</p>' +
                mediaPreviewHtml +
                (hasData
                    ? ('  <details class="event-json-details"><summary>查看原始详情数据</summary>' +
                       '    <pre class="json-pre">' + escapeHtml(JSON.stringify(ev.data, null, 2)) + '</pre>' +
                       '  </details>')
                    : '') +
                '</div>'
            );
        }).join('');
    }

    /* ================= Geo-Indistinguishability (Geo-DP) Config & Tradeoff ================= */
    function renderPrivacyToolbarUi() {
        const chk = $('chkPrivacyEnabled');
        const slider = $('privacyEpsilonSlider');
        const epsBadge = $('privacyEpsilonBadge');
        const erBadge = $('privacyExpectedDistBadge');
        const meanBadge = $('privacyMeasuredDistBadge');
        const bar = $('geoDpToolbar');

        const eps = Math.max(0.05, Math.min(5.0, Number(state.privacy.epsilon || 0.5)));
        const er = state.privacy.expectedPerturbationDistance != null && Number.isFinite(Number(state.privacy.expectedPerturbationDistance))
            ? Number(state.privacy.expectedPerturbationDistance)
            : (2.0 / eps);

        if (chk) chk.checked = Boolean(state.privacy.enabled);
        if (slider && document.activeElement !== slider) {
            slider.value = eps.toFixed(2);
        }
        if (epsBadge) epsBadge.textContent = 'ε = ' + eps.toFixed(2);
        if (erBadge) erBadge.textContent = 'E[r] = ' + er.toFixed(2);
        if (bar) bar.classList.toggle('is-active', Boolean(state.privacy.enabled));

        if (meanBadge) {
            let meanDist = state.privacy.meanPerturbationDistance;
            if ((meanDist == null || !Number.isFinite(Number(meanDist))) && state.privacy.enabled) {
                const dists = state.snapshot.participants
                    .map((w) => getWorkerPerturbed(w))
                    .filter(Boolean)
                    .map((p) => p.dist);
                if (dists.length > 0) {
                    meanDist = dists.reduce((a, b) => a + b, 0) / dists.length;
                }
            }
            if (state.privacy.enabled && meanDist != null && Number.isFinite(Number(meanDist)) && meanDist > 0) {
                meanBadge.textContent = '实测 Δd̄ = ' + Number(meanDist).toFixed(2);
                meanBadge.classList.remove('hidden');
            } else {
                meanBadge.classList.add('hidden');
            }
        }
    }

    function applyPrivacyConfig(cfg) {
        if (!cfg || typeof cfg !== 'object') return;
        state.privacy.enabled = Boolean(cfg.enabled);
        if (cfg.epsilon != null && Number.isFinite(Number(cfg.epsilon)) && Number(cfg.epsilon) > 0) {
            state.privacy.epsilon = Number(cfg.epsilon);
        }
        if (cfg.seed != null && Number.isFinite(Number(cfg.seed))) {
            state.privacy.seed = Number(cfg.seed);
        }
        state.privacy.expectedPerturbationDistance = cfg.expectedPerturbationDistance != null
            ? Number(cfg.expectedPerturbationDistance)
            : (2.0 / state.privacy.epsilon);
        state.privacy.meanPerturbationDistance = cfg.meanPerturbationDistance != null
            ? Number(cfg.meanPerturbationDistance)
            : null;
        state.privacy.maxPerturbationDistance = cfg.maxPerturbationDistance != null
            ? Number(cfg.maxPerturbationDistance)
            : null;
        state.privacy.overlays = Array.isArray(cfg.overlays) ? cfg.overlays : [];
        state.privacy.overlayMap.clear();
        state.privacy.overlays.forEach((ov) => {
            if (ov && ov.participantId) {
                state.privacy.overlayMap.set(ov.participantId, ov);
            }
        });

        // Patch snapshot participants in place so map & cards respond without flicker
        state.snapshot.participants.forEach((w) => {
            if (!state.privacy.enabled) {
                w.perturbedX = null;
                w.perturbedY = null;
                w.perturbationDistance = null;
            } else {
                const ov = state.privacy.overlayMap.get(w.id);
                if (ov) {
                    w.perturbedX = ov.perturbedX;
                    w.perturbedY = ov.perturbedY;
                    w.perturbationDistance = ov.perturbationDistance;
                }
            }
        });

        renderPrivacyToolbarUi();
        renderWorkersAndLeaderboard();
        renderCanvas();
        if (state.viewMode === 'map' && state.leaflet.loaded) {
            renderLeafletMarkers();
        }
    }

    async function loadPrivacyConfig() {
        try {
            const cfg = await apiFetch('/api/v1/privacy/config');
            applyPrivacyConfig(cfg);
        } catch (_err) {
            renderPrivacyToolbarUi();
        }
    }

    async function updatePrivacyConfig(enabled, epsilon, notify) {
        const eps = Math.max(0.05, Math.min(5.0, Number(epsilon || 0.5)));
        try {
            const resp = await apiFetch('/api/v1/privacy/config', {
                method: 'PUT',
                body: {
                    enabled: Boolean(enabled),
                    epsilon: Number(eps.toFixed(2)),
                    seed: state.privacy.seed
                }
            });
            applyPrivacyConfig(resp);
            scheduleSnapshotRefresh();
            if (notify) {
                showToast(
                    resp.enabled
                        ? ('已开启 Geo-DP 位置隐私保护（ε=' + Number(resp.epsilon).toFixed(2) + '，理论 E[r]=' + fmtNum(resp.expectedPerturbationDistance, 2) + '）')
                        : '已关闭 Geo-DP 位置隐私保护',
                    resp.enabled ? 'success' : 'info'
                );
            }
        } catch (err) {
            showToast('更新 Geo-DP 隐私配置失败: ' + err.message, 'error');
            renderPrivacyToolbarUi();
        }
    }

    function schedulePrivacyEpsilonSave() {
        if (state.privacy.debounceTimer) {
            clearTimeout(state.privacy.debounceTimer);
        }
        state.privacy.debounceTimer = setTimeout(() => {
            state.privacy.debounceTimer = null;
            updatePrivacyConfig(state.privacy.enabled, state.privacy.epsilon, false);
        }, 220);
    }

    function openPrivacyTradeoffModal() {
        const modal = $('privacyTradeoffModalBackdrop');
        if (modal) modal.classList.remove('hidden');
    }

    function closePrivacyTradeoffModal() {
        const modal = $('privacyTradeoffModalBackdrop');
        if (modal) modal.classList.add('hidden');
    }

    function formatTravelOverheadCell(val, isMultiplierRatio) {
        if (val == null || Number.isNaN(Number(val))) return '—';
        const num = Number(val);
        if (isMultiplierRatio) {
            const deltaPct = (num - 1) * 100;
            return num.toFixed(2) + '× (' + (deltaPct >= 0 ? '+' : '') + deltaPct.toFixed(1) + '%)';
        }
        const pct = num * 100;
        return (pct >= 0 ? '+' : '') + pct.toFixed(1) + '%';
    }

    function buildFallbackTradeoffSvg(points) {
        if (!Array.isArray(points) || points.length === 0) return '';
        const w = 640;
        const h = 240;
        const padL = 56;
        const padR = 56;
        const padT = 28;
        const padB = 38;
        const plotW = w - padL - padR;
        const plotH = h - padT - padB;
        const maxPert = Math.max(...points.map((p) => Number(p.meanPerturbationDistance || 0)), 1);
        const maxDist = Math.max(...points.map((p) => Number(p.totalTravelDistance || 0)), 1);

        const xPos = (i) => padL + (points.length === 1 ? plotW / 2 : (i / (points.length - 1)) * plotW);
        const yPert = (v) => padT + plotH - (Number(v || 0) / maxPert) * plotH;
        const yDist = (v) => padT + plotH - (Number(v || 0) / maxDist) * plotH;

        const pertLine = points.map((p, i) => xPos(i).toFixed(1) + ',' + yPert(p.meanPerturbationDistance).toFixed(1)).join(' ');
        const distLine = points.map((p, i) => xPos(i).toFixed(1) + ',' + yDist(p.totalTravelDistance).toFixed(1)).join(' ');

        let body = '<rect x="0" y="0" width="' + w + '" height="' + h + '" fill="#ffffff"/>' +
            '<text x="' + padL + '" y="18" font-size="12" font-weight="700" fill="#0f172a">Geo-DP Privacy-Utility Tradeoff (Perturbation vs Travel Distance)</text>' +
            '<line x1="' + padL + '" y1="' + (padT + plotH) + '" x2="' + (w - padR) + '" y2="' + (padT + plotH) + '" stroke="#94a3b8"/>' +
            '<polyline fill="none" stroke="#9333ea" stroke-width="2.4" points="' + pertLine + '"/>' +
            '<polyline fill="none" stroke="#0284c7" stroke-width="2.4" stroke-dasharray="5 3" points="' + distLine + '"/>';

        points.forEach((p, i) => {
            const x = xPos(i);
            body += '<circle cx="' + x.toFixed(1) + '" cy="' + yPert(p.meanPerturbationDistance).toFixed(1) + '" r="4" fill="#9333ea"/>';
            body += '<rect x="' + (x - 3.5).toFixed(1) + '" y="' + (yDist(p.totalTravelDistance) - 3.5).toFixed(1) + '" width="7" height="7" fill="#0284c7"/>';
            body += '<text x="' + x.toFixed(1) + '" y="' + (h - 14) + '" text-anchor="middle" font-size="11" fill="#334155">ε=' + escapeHtml(p.epsilon) + '</text>';
        });
        return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' + w + ' ' + h + '">' + body + '</svg>';
    }

    function renderPrivacyTradeoffResults(resp) {
        const meta = $('tradeoffMetaInfo');
        const chartBox = $('tradeoffSvgChart');
        const tbody = $('tradeoffTableBody');
        if (!resp) return;

        const points = Array.isArray(resp.points) ? resp.points : [];
        if (meta) {
            meta.textContent = '算法: ' + (resp.algorithm || 'HeteroCollab') +
                ' · 场景: ' + (resp.preset || 'HETERO_COLLAB') +
                ' · 种子: ' + (resp.seed != null ? resp.seed : 42) +
                ' (' + (resp.seedsPerPoint || 2) + ' 种子/点) · 共 ' + points.length + ' 梯度';
        }

        const svgStr = (resp.svg && String(resp.svg).trim()) ? resp.svg : buildFallbackTradeoffSvg(points);
        mountSvgSafely(chartBox, svgStr, '暂无隐私-效用权衡曲线 SVG。');

        if (!tbody) return;
        if (points.length === 0) {
            tbody.innerHTML = '<tr><td colspan="6" class="muted" style="text-align:center;padding:14px">未返回采样点数据</td></tr>';
            return;
        }

        // Detect whether travelOverheadRatio is ratio (d/d0 ~ 1.0 at large epsilon) or relative delta ((d-d0)/d0 ~ 0.0)
        const ratios = points.map((p) => Number(p.travelOverheadRatio)).filter((n) => Number.isFinite(n));
        const maxEpsPoint = points.reduce((best, p) => (!best || Number(p.epsilon) > Number(best.epsilon) ? p : best), null);
        const maxEpsRatio = maxEpsPoint ? Number(maxEpsPoint.travelOverheadRatio) : NaN;
        const isMultiplierRatio = ratios.length > 0 && Math.min(...ratios) >= 0.8 && Number.isFinite(maxEpsRatio) && Math.abs(maxEpsRatio - 1.0) < 0.25;

        tbody.innerHTML = points.map((pt) => {
            const eps = Number(pt.epsilon);
            const theo = pt.theoreticalMeanPerturbation != null ? Number(pt.theoreticalMeanPerturbation) : (eps > 0 ? 2.0 / eps : null);
            const compPct = pt.completionRate != null ? (Number(pt.completionRate) * 100).toFixed(1) + '%' : '—';
            return (
                '<tr>' +
                '  <td class="mono"><strong>' + fmtNum(eps, 2) + '</strong></td>' +
                '  <td class="mono">' + fmtNum(theo, 2) + '</td>' +
                '  <td class="mono">' + fmtNum(pt.meanPerturbationDistance, 2) + '</td>' +
                '  <td class="mono">' + escapeHtml(compPct) + '</td>' +
                '  <td class="mono">' + fmtNum(pt.totalTravelDistance, 2) + '</td>' +
                '  <td class="mono">' + escapeHtml(formatTravelOverheadCell(pt.travelOverheadRatio, isMultiplierRatio)) + '</td>' +
                '</tr>'
            );
        }).join('');
    }

    async function runPrivacyTradeoff() {
        openPrivacyTradeoffModal();
        const btn = $('btnRerunPrivacyTradeoff');
        const chartBox = $('tradeoffSvgChart');
        const tbody = $('tradeoffTableBody');
        const origText = btn ? btn.textContent : '';
        if (btn) {
            btn.disabled = true;
            btn.textContent = '⏳ 计算中...';
        }
        if (chartBox) {
            chartBox.innerHTML = '<div class="empty-state">⏳ 正在扫描 6 组 ε 梯度并计算隐私-效用权衡曲线...</div>';
        }
        if (tbody) {
            tbody.innerHTML = '<tr><td colspan="6" class="muted" style="text-align:center;padding:14px">计算中，请稍候...</td></tr>';
        }

        const algorithm = ($('tradeoffAlgorithmSelect') && $('tradeoffAlgorithmSelect').value) || 'HeteroCollab';
        const preset = ($('tradeoffPresetSelect') && $('tradeoffPresetSelect').value) || 'HETERO_COLLAB';
        const seedsPerPoint = Math.max(1, Math.min(5, Number(($('tradeoffSeedsInput') && $('tradeoffSeedsInput').value) || 2)));

        try {
            const resp = await apiFetch('/api/v1/privacy/tradeoff', {
                method: 'POST',
                body: {
                    epsilons: [0.1, 0.25, 0.5, 1.0, 2.0, 5.0],
                    algorithm: algorithm,
                    preset: preset,
                    seed: 42,
                    seedsPerPoint: seedsPerPoint
                }
            });
            state.privacy.tradeoffResponse = resp;
            renderPrivacyTradeoffResults(resp);
            showToast('Geo-DP 隐私-效用权衡曲线计算完成', 'success');
        } catch (err) {
            if (chartBox) {
                chartBox.innerHTML = '<div class="empty-state">运行失败: ' + escapeHtml(err.message) + '</div>';
            }
            if (tbody) {
                tbody.innerHTML = '<tr><td colspan="6" class="muted" style="text-align:center;padding:14px">' + escapeHtml(err.message) + '</td></tr>';
            }
            showToast('计算隐私-效用曲线失败: ' + err.message, 'error');
        } finally {
            if (btn) {
                btn.disabled = false;
                btn.textContent = origText;
            }
        }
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

    function drawWorkerBatteryBar(ctx, cx, topY, batteryPct, isDark) {
        const barW = 22;
        const barH = 4;
        const bx = cx - barW / 2;
        const ratio = Math.max(0, Math.min(1, batteryPct / 100));
        ctx.save();
        ctx.fillStyle = isDark ? 'rgba(15, 23, 42, 0.88)' : 'rgba(255, 255, 255, 0.92)';
        ctx.strokeStyle = isDark ? 'rgba(148, 163, 184, 0.55)' : 'rgba(15, 23, 42, 0.35)';
        ctx.lineWidth = 0.8;
        ctx.fillRect(bx, topY, barW, barH);
        ctx.fillStyle = getBatteryColor(batteryPct);
        ctx.fillRect(bx + 0.5, topY + 0.5, Math.max(0, (barW - 1) * ratio), barH - 1);
        ctx.strokeRect(bx, topY, barW, barH);
        ctx.restore();
    }

    function drawNodeTypeIcon(ctx, cx, cy, w, isHover, isGhost, isDark) {
        const nt = normalizeNodeType(w.nodeType);
        const isHumanKind = String(w.kind || '').toUpperCase() === 'HUMAN';
        const outlineCol = isDark ? '#0f172a' : '#ffffff';

        ctx.save();
        if (isGhost) {
            ctx.globalAlpha = 0.62;
        } else if (getWorkerBattery(w) <= 0.1 || String(w.status || '').toUpperCase() === 'DISABLED') {
            ctx.globalAlpha = 0.55;
        }

        // Real human worker outer golden ring
        if (isHumanKind && !isGhost) {
            ctx.beginPath();
            ctx.arc(cx, cy, isHover ? 15 : 13, 0, Math.PI * 2);
            ctx.fillStyle = 'rgba(251, 191, 36, 0.20)';
            ctx.fill();
            ctx.strokeStyle = '#fbbf24';
            ctx.lineWidth = 1.8;
            ctx.stroke();
        }

        // Malicious outer dashed warning ring
        if (w.malicious && !isGhost) {
            ctx.beginPath();
            ctx.arc(cx, cy, isHover ? 14 : 12, 0, Math.PI * 2);
            ctx.strokeStyle = '#fb7185';
            ctx.lineWidth = 1.8;
            ctx.setLineDash([3, 2]);
            ctx.stroke();
            ctx.setLineDash([]);
        }

        if (nt === 'UAV') {
            // 4-rotor quadcopter diamond (cyan/sky accent)
            const fillCol = isGhost ? '#c084fc' : (w.malicious ? '#fb7185' : '#06b6d4');
            const rotorCol = isGhost ? '#c084fc' : (w.malicious ? '#fda4af' : '#38bdf8');
            const arm = isHover ? 9.5 : 8;
            const rotorR = isHover ? 3.4 : 2.9;
            const bodyR = isHover ? 6.5 : 5.4;

            ctx.strokeStyle = rotorCol;
            ctx.lineWidth = 1.8;
            ctx.beginPath();
            ctx.moveTo(cx - arm, cy - arm);
            ctx.lineTo(cx + arm, cy + arm);
            ctx.moveTo(cx + arm, cy - arm);
            ctx.lineTo(cx - arm, cy + arm);
            ctx.stroke();

            const corners = [
                [cx - arm, cy - arm],
                [cx + arm, cy - arm],
                [cx - arm, cy + arm],
                [cx + arm, cy + arm]
            ];
            corners.forEach(([rx, ry]) => {
                ctx.beginPath();
                ctx.arc(rx, ry, rotorR, 0, Math.PI * 2);
                ctx.fillStyle = isDark ? 'rgba(6, 182, 212, 0.28)' : 'rgba(6, 182, 212, 0.20)';
                ctx.fill();
                ctx.strokeStyle = rotorCol;
                ctx.lineWidth = 1.3;
                ctx.stroke();
            });

            ctx.beginPath();
            ctx.moveTo(cx, cy - bodyR);
            ctx.lineTo(cx + bodyR, cy);
            ctx.lineTo(cx, cy + bodyR);
            ctx.lineTo(cx - bodyR, cy);
            ctx.closePath();
            ctx.fillStyle = fillCol;
            ctx.fill();
            ctx.strokeStyle = outlineCol;
            ctx.lineWidth = 1.4;
            ctx.stroke();
        } else if (nt === 'VEHICLE') {
            // Rounded vehicle chassis (amber/orange accent)
            const fillCol = isGhost ? '#c084fc' : (w.malicious ? '#fb7185' : '#f59e0b');
            const bw = isHover ? 19 : 16;
            const bh = isHover ? 11.5 : 9.8;
            const x0 = cx - bw / 2;
            const y0 = cy - bh / 2;

            // Wheels
            ctx.fillStyle = isDark ? '#e2e8f0' : '#1e293b';
            ctx.fillRect(x0 + 2, y0 - 1.8, 4, 2);
            ctx.fillRect(x0 + bw - 6, y0 - 1.8, 4, 2);
            ctx.fillRect(x0 + 2, y0 + bh - 0.2, 4, 2);
            ctx.fillRect(x0 + bw - 6, y0 + bh - 0.2, 4, 2);

            // Chassis body
            ctx.beginPath();
            if (ctx.roundRect) {
                ctx.roundRect(x0, y0, bw, bh, 3.2);
            } else {
                ctx.rect(x0, y0, bw, bh);
            }
            ctx.fillStyle = fillCol;
            ctx.fill();
            ctx.strokeStyle = outlineCol;
            ctx.lineWidth = 1.5;
            ctx.stroke();

            // Windshield highlight
            ctx.fillStyle = 'rgba(255, 255, 255, 0.72)';
            ctx.fillRect(cx + 1.5, y0 + 2.2, 3.2, bh - 4.4);
        } else if (isHumanKind && !isGhost) {
            drawStar(ctx, cx, cy, 5, isHover ? 10 : 8.5, 4);
            ctx.fillStyle = '#fbbf24';
            ctx.fill();
            ctx.strokeStyle = '#ffffff';
            ctx.lineWidth = 1.2;
            ctx.stroke();
        } else {
            const col = isGhost ? '#c084fc' : (w.malicious ? '#fb7185' : getReliabilityColor(w.reliability || 0.8));
            ctx.beginPath();
            ctx.arc(cx, cy, isHover ? 8.5 : 7, 0, Math.PI * 2);
            ctx.fillStyle = col;
            ctx.fill();
            ctx.strokeStyle = outlineCol;
            ctx.lineWidth = 1.6;
            ctx.stroke();
        }

        if (w.malicious && !isGhost) {
            ctx.fillStyle = '#ffffff';
            ctx.font = 'bold 9.5px monospace';
            ctx.textAlign = 'center';
            ctx.textBaseline = 'middle';
            ctx.fillText('!', cx, cy + 0.5);
        }

        ctx.restore();
    }

    function drawGeoDpVectorAndGhost(ctx, truePt, pertPt, dist, w, isHover, isDark) {
        // Dashed displacement vector
        ctx.save();
        ctx.strokeStyle = '#a855f7';
        ctx.lineWidth = 1.6;
        ctx.setLineDash([4, 3]);
        ctx.beginPath();
        ctx.moveTo(truePt.sx, truePt.sy);
        ctx.lineTo(pertPt.sx, pertPt.sy);
        ctx.stroke();
        ctx.setLineDash([]);

        // Translucent privacy ring at perturbed location
        ctx.beginPath();
        ctx.arc(pertPt.sx, pertPt.sy, isHover ? 14 : 11.5, 0, Math.PI * 2);
        ctx.fillStyle = 'rgba(168, 85, 247, 0.16)';
        ctx.fill();
        ctx.strokeStyle = '#c084fc';
        ctx.lineWidth = 1.3;
        ctx.setLineDash([3, 2]);
        ctx.stroke();
        ctx.setLineDash([]);
        ctx.restore();

        // Ghost marker at perturbed location
        drawNodeTypeIcon(ctx, pertPt.sx, pertPt.sy, w, isHover, true, isDark);

        // Δd annotation pill
        const mx = (truePt.sx + pertPt.sx) / 2;
        const my = (truePt.sy + pertPt.sy) / 2;
        const label = 'Δd=' + fmtNum(dist, 1);
        ctx.save();
        ctx.font = '600 9.5px "JetBrains Mono", Consolas, monospace';
        const tw = ctx.measureText(label).width + 7;
        ctx.fillStyle = isDark ? 'rgba(30, 20, 56, 0.88)' : 'rgba(245, 243, 255, 0.94)';
        ctx.fillRect(mx - tw / 2, my - 7.5, tw, 13.5);
        ctx.strokeStyle = 'rgba(168, 85, 247, 0.55)';
        ctx.lineWidth = 0.8;
        ctx.strokeRect(mx - tw / 2, my - 7.5, tw, 13.5);
        ctx.fillStyle = isDark ? '#d8b4fe' : '#6b21a8';
        ctx.textAlign = 'center';
        ctx.textBaseline = 'middle';
        ctx.fillText(label, mx, my - 0.5);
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

        // Layer 1b: Worker Sensing & Remaining Endurance Range Circles
        if (state.canvas.showSensingRange) {
            const pMode = state.privacy.enabled ? state.privacy.viewMode : 'true';
            state.snapshot.participants.forEach((w) => {
                const pert = getWorkerPerturbed(w);
                const rx = (pMode === 'perturbed' && pert) ? pert.px : w.x;
                const ry = (pMode === 'perturbed' && pert) ? pert.py : w.y;
                const pt = worldToScreen(rx, ry, tf);
                const meta = getNodeTypeMeta(w.nodeType);
                const sensingR = Math.max(6, getWorkerSensingRadius(w) * tf.scale);
                const effRange = Math.min(120, getWorkerEffectiveRange(w)) * tf.scale;

                ctx.save();
                ctx.strokeStyle = meta.accent;
                ctx.globalAlpha = 0.42;
                ctx.lineWidth = 1.2;
                ctx.setLineDash([5, 3]);
                ctx.beginPath();
                ctx.arc(pt.sx, pt.sy, sensingR, 0, Math.PI * 2);
                ctx.stroke();

                if (effRange > sensingR + 4) {
                    ctx.globalAlpha = 0.16;
                    ctx.lineWidth = 1;
                    ctx.setLineDash([2, 5]);
                    ctx.beginPath();
                    ctx.arc(pt.sx, pt.sy, effRange, 0, Math.PI * 2);
                    ctx.stroke();
                }
                ctx.restore();
            });
        }

        // Layer 1c: Smooth Activity Density Heatmap (trajectory points + online participants)
        if (state.canvas.showHeatmap) {
            const heatPoints = [];
            state.trajectories.forEach((traj) => {
                const pts = Array.isArray(traj && traj.points) ? traj.points : [];
                pts.forEach((pt) => {
                    if (pt && Number.isFinite(Number(pt.x)) && Number.isFinite(Number(pt.y))) {
                        heatPoints.push({ x: Number(pt.x), y: Number(pt.y), weight: 1.0 });
                    }
                });
            });
            state.snapshot.participants.forEach((w) => {
                if (w && Number.isFinite(Number(w.x)) && Number.isFinite(Number(w.y))) {
                    heatPoints.push({ x: Number(w.x), y: Number(w.y), weight: 1.25 });
                }
            });

            if (heatPoints.length > 0) {
                const heatR = Math.max(18, Math.min(54, 11.5 * tf.scale));
                const densityScale = Math.max(0.28, Math.min(1.0, 26 / Math.sqrt(heatPoints.length + 12)));
                ctx.save();
                if (isDark) {
                    ctx.globalCompositeOperation = 'lighter';
                }
                heatPoints.forEach((hp) => {
                    const pt = worldToScreen(hp.x, hp.y, tf);
                    const coreAlpha = Math.min(0.46, 0.30 * hp.weight * densityScale);
                    const midAlpha = Math.min(0.28, 0.18 * hp.weight * densityScale);
                    const outerAlpha = Math.min(0.14, 0.08 * hp.weight * densityScale);
                    const grad = ctx.createRadialGradient(pt.sx, pt.sy, 0, pt.sx, pt.sy, heatR);
                    grad.addColorStop(0, 'rgba(239, 68, 68, ' + coreAlpha.toFixed(3) + ')');
                    grad.addColorStop(0.38, 'rgba(249, 115, 22, ' + midAlpha.toFixed(3) + ')');
                    grad.addColorStop(0.72, 'rgba(250, 204, 21, ' + outerAlpha.toFixed(3) + ')');
                    grad.addColorStop(1, 'rgba(56, 189, 248, 0)');
                    ctx.fillStyle = grad;
                    ctx.beginPath();
                    ctx.arc(pt.sx, pt.sy, heatR, 0, Math.PI * 2);
                    ctx.fill();
                });
                ctx.restore();
            }
        }

        // Layer 1d: Per-Participant Trajectory Polylines & Directional Trail Dots
        if (state.canvas.showTrajectories && state.trajectories.length > 0) {
            state.trajectories.forEach((traj) => {
                const pts = Array.isArray(traj && traj.points) ? traj.points : [];
                if (pts.length === 0) return;
                const color = getTrajectoryColor(traj.participantId);
                const screenPts = pts
                    .filter((pt) => pt && Number.isFinite(Number(pt.x)) && Number.isFinite(Number(pt.y)))
                    .map((pt) => worldToScreen(Number(pt.x), Number(pt.y), tf));
                if (screenPts.length === 0) return;

                ctx.save();
                ctx.strokeStyle = color;
                ctx.fillStyle = color;
                ctx.lineCap = 'round';
                ctx.lineJoin = 'round';

                if (screenPts.length >= 2) {
                    const segCount = screenPts.length - 1;
                    const arrowStep = Math.max(1, Math.floor(segCount / 5));
                    for (let i = 0; i < segCount; i++) {
                        const a = screenPts[i];
                        const b = screenPts[i + 1];
                        const progress = (i + 1) / segCount;
                        ctx.globalAlpha = 0.25 + 0.68 * progress;
                        ctx.lineWidth = 1.5 + 1.2 * progress;
                        ctx.beginPath();
                        ctx.moveTo(a.sx, a.sy);
                        ctx.lineTo(b.sx, b.sy);
                        ctx.stroke();

                        const segLen = Math.hypot(b.sx - a.sx, b.sy - a.sy);
                        if (segLen >= 10 && (i === segCount - 1 || i % arrowStep === 0)) {
                            const mx = (a.sx + b.sx) / 2;
                            const my = (a.sy + b.sy) / 2;
                            const ang = Math.atan2(b.sy - a.sy, b.sx - a.sx);
                            const head = 5.5;
                            ctx.beginPath();
                            ctx.moveTo(mx + Math.cos(ang) * head * 0.6, my + Math.sin(ang) * head * 0.6);
                            ctx.lineTo(mx - Math.cos(ang - 0.55) * head, my - Math.sin(ang - 0.55) * head);
                            ctx.lineTo(mx - Math.cos(ang + 0.55) * head, my - Math.sin(ang + 0.55) * head);
                            ctx.closePath();
                            ctx.fill();
                        }
                    }

                    // Sampled directional trail dots
                    const dotStep = Math.max(1, Math.ceil(screenPts.length / 24));
                    for (let i = 0; i < screenPts.length; i++) {
                        if (i !== 0 && i !== screenPts.length - 1 && i % dotStep !== 0) continue;
                        const p = screenPts[i];
                        const isLast = i === screenPts.length - 1;
                        ctx.globalAlpha = isLast ? 0.95 : (0.35 + 0.5 * (i / screenPts.length));
                        ctx.beginPath();
                        ctx.arc(p.sx, p.sy, isLast ? 3.4 : 2.1, 0, Math.PI * 2);
                        ctx.fill();
                    }
                } else {
                    const p = screenPts[0];
                    ctx.globalAlpha = 0.72;
                    ctx.beginPath();
                    ctx.arc(p.sx, p.sy, 3.2, 0, Math.PI * 2);
                    ctx.fill();
                }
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
            const pMode = state.privacy.enabled ? state.privacy.viewMode : 'true';
            state.snapshot.assignments.forEach((edge) => {
                const t = tasksById.get(edge.taskId);
                const w = workersById.get(edge.participantId);
                if (!t || !w) return;
                const pert = getWorkerPerturbed(w);
                const wx = (pMode === 'perturbed' && pert) ? pert.px : w.x;
                const wy = (pMode === 'perturbed' && pert) ? pert.py : w.y;
                const pW = worldToScreen(wx, wy, tf);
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

        // Layer 5: Heterogeneous Workers + Battery Bars + Geo-DP Overlay
        const pMode = state.privacy.enabled ? state.privacy.viewMode : 'true';
        const sortedWorkers = state.snapshot.participants.slice().sort((a, b) => {
            const ah = String(a.kind).toUpperCase() === 'HUMAN' ? 1 : 0;
            const bh = String(b.kind).toUpperCase() === 'HUMAN' ? 1 : 0;
            return ah - bh;
        });

        sortedWorkers.forEach((w) => {
            const truePt = worldToScreen(w.x, w.y, tf);
            const isHuman = String(w.kind || '').toUpperCase() === 'HUMAN';
            const isHover = state.canvas.hoveredItem && state.canvas.hoveredItem.kind === 'worker' && state.canvas.hoveredItem.item.id === w.id;
            const battPct = getWorkerBattery(w);
            const pert = getWorkerPerturbed(w);

            if (pMode === 'perturbed' && pert) {
                const pertPt = worldToScreen(pert.px, pert.py, tf);
                ctx.save();
                ctx.beginPath();
                ctx.arc(pertPt.sx, pertPt.sy, isHover ? 15 : 13, 0, Math.PI * 2);
                ctx.fillStyle = 'rgba(168, 85, 247, 0.16)';
                ctx.fill();
                ctx.strokeStyle = '#c084fc';
                ctx.lineWidth = 1.4;
                ctx.setLineDash([3, 2]);
                ctx.stroke();
                ctx.setLineDash([]);
                ctx.restore();

                drawNodeTypeIcon(ctx, pertPt.sx, pertPt.sy, w, isHover, false, isDark);
                drawWorkerBatteryBar(ctx, pertPt.sx, pertPt.sy + 12, battPct, isDark);

                ctx.save();
                ctx.font = '600 9.5px "JetBrains Mono", Consolas, monospace';
                ctx.fillStyle = isDark ? '#d8b4fe' : '#6b21a8';
                ctx.textAlign = 'center';
                ctx.textBaseline = 'top';
                ctx.fillText('Δd=' + fmtNum(pert.dist, 1), pertPt.sx, pertPt.sy + 18);
                ctx.restore();
                return;
            }

            // In 'both' mode, draw Geo-DP displacement vector + perturbed ghost first
            if (pMode === 'both' && pert) {
                const pertPt = worldToScreen(pert.px, pert.py, tf);
                drawGeoDpVectorAndGhost(ctx, truePt, pertPt, pert.dist, w, isHover, isDark);
            }

            // Real node icon + mini battery bar
            drawNodeTypeIcon(ctx, truePt.sx, truePt.sy, w, isHover, false, isDark);
            const battOffsetY = isHuman ? 14 : 11;
            drawWorkerBatteryBar(ctx, truePt.sx, truePt.sy + battOffsetY, battPct, isDark);

            if (isHuman) {
                ctx.save();
                ctx.font = '700 10.5px "PingFang SC", "Microsoft YaHei", sans-serif';
                ctx.fillStyle = isDark ? '#fde68a' : '#b45309';
                ctx.textAlign = 'center';
                ctx.textBaseline = 'top';
                ctx.fillText('★ ' + (w.name || w.id), truePt.sx, truePt.sy + battOffsetY + 6);
                ctx.restore();
            }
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
        const pMode = state.privacy.enabled ? state.privacy.viewMode : 'true';
        for (let i = state.snapshot.participants.length - 1; i >= 0; i--) {
            const w = state.snapshot.participants[i];
            const pert = getWorkerPerturbed(w);
            const r = String(w.kind).toUpperCase() === 'HUMAN' ? 14 : 11;
            if (pMode !== 'perturbed') {
                const pt = worldToScreen(w.x, w.y, tf);
                if (Math.hypot(sx - pt.sx, sy - pt.sy) <= r) {
                    return { kind: 'worker', item: w };
                }
            }
            if ((pMode === 'perturbed' || pMode === 'both') && pert) {
                const ppt = worldToScreen(pert.px, pert.py, tf);
                if (Math.hypot(sx - ppt.sx, sy - ppt.sy) <= r) {
                    return { kind: 'worker', item: w };
                }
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
            const allowedNts = Array.isArray(t.allowedNodeTypes) && t.allowedNodeTypes.length > 0
                ? t.allowedNodeTypes.map((n) => getNodeTypeMeta(n).icon + getNodeTypeMeta(n).label).join(' / ')
                : '不限';
            html = '<h5>📋 ' + escapeHtml(t.title || t.id) + '</h5>' +
                '<div class="tt-row"><span>ID / 状态</span><span>' + escapeHtml(t.id) + ' · ' + escapeHtml(t.status) + '</span></div>' +
                '<div class="tt-row"><span>坐标 / 半径</span><span>(' + fmtNum(t.x, 1) + ', ' + fmtNum(t.y, 1) + ') r=' + fmtNum(t.radius, 0) + '</span></div>' +
                '<div class="tt-row"><span>类型 / 奖励池</span><span>' + escapeHtml(t.taskType) + ' · ¥' + fmtNum(t.rewardPool, 1) + '</span></div>' +
                '<div class="tt-row"><span>提交进度</span><span>' + (t.submissionCount || 0) + ' / ' + (t.minSubmissions || 1) + '</span></div>' +
                '<div class="tt-row"><span>所需技能</span><span>' + escapeHtml((t.requiredSkills || []).join(', ') || '不限') + '</span></div>' +
                ((Array.isArray(t.allowedNodeTypes) && t.allowedNodeTypes.length > 0) ? '<div class="tt-row"><span>允许节点</span><span>' + escapeHtml(allowedNts) + '</span></div>' : '') +
                (t.minBatteryLevel != null ? '<div class="tt-row"><span>最低电量</span><span>' + fmtNum(t.minBatteryLevel, 0) + '%</span></div>' : '');
        } else {
            const w = hit.item;
            const ntMeta = getNodeTypeMeta(w.nodeType);
            const batt = getWorkerBattery(w);
            const pert = getWorkerPerturbed(w);
            const speed = w.speed != null ? w.speed : ntMeta.defaults.speed;
            const sensing = getWorkerSensingRadius(w);
            const effRange = getWorkerEffectiveRange(w);
            html = '<h5>' + ntMeta.icon + ' ' + (String(w.kind).toUpperCase() === 'HUMAN' ? '★ 真人 ' : '') + escapeHtml(w.name || w.id) + '</h5>' +
                '<div class="tt-row"><span>平台 / 状态</span><span>' + escapeHtml(ntMeta.label + ' (' + normalizeNodeType(w.nodeType) + ')') + ' · ' + escapeHtml(w.status) + '</span></div>' +
                '<div class="tt-row"><span>实时电量 / 航程</span><span style="color:' + getBatteryColor(batt) + '">' + fmtNum(batt, 0) + '% · 剩余 ' + fmtNum(effRange, 0) + '</span></div>' +
                '<div class="tt-row"><span>速度 / 感知半径</span><span>' + fmtNum(speed, 0) + ' · r=' + fmtNum(sensing, 0) + '</span></div>' +
                '<div class="tt-row"><span>真实坐标</span><span>(' + fmtNum(w.x, 1) + ', ' + fmtNum(w.y, 1) + ')</span></div>' +
                (pert ? '<div class="tt-row"><span style="color:#d8b4fe">Geo-DP 扰动</span><span style="color:#d8b4fe">(' + fmtNum(pert.px, 1) + ', ' + fmtNum(pert.py, 1) + ') Δd=' + fmtNum(pert.dist, 2) + '</span></div>' : '') +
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
        const zoomBtns = [$('btnZoomIn'), $('btnZoomOut'), $('btnZoomReset')];

        if (mode === 'canvas') {
            state.viewMode = 'canvas';
            btnCanvas.classList.add('active');
            btnMap.classList.remove('active');
            canvasEl.classList.remove('hidden');
            mapEl.classList.add('hidden');
            campusSel.classList.add('hidden');
            zoomBtns.forEach((b) => { if (b) b.classList.remove('hidden'); });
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
            zoomBtns.forEach((b) => { if (b) b.classList.add('hidden'); });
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
            zoomBtns.forEach((b) => { if (b) b.classList.remove('hidden'); });
            renderCanvas();
        } finally {
            btnMap.disabled = false;
        }
    }

    function buildLeafletWorkerIcon(L, w, isGhost) {
        const nt = normalizeNodeType(w.nodeType);
        const isHuman = String(w.kind || '').toUpperCase() === 'HUMAN';
        const batt = getWorkerBattery(w);
        const battCol = getBatteryColor(batt);
        const opacityStyle = isGhost ? 'opacity:0.68;' : '';
        let svg = '';
        if (nt === 'UAV') {
            const fill = isGhost ? '#a855f7' : (w.malicious ? '#fb7185' : '#06b6d4');
            svg = '<svg width="24" height="24" viewBox="0 0 24 24">' +
                '<line x1="4" y1="4" x2="20" y2="20" stroke="#38bdf8" stroke-width="2"/>' +
                '<line x1="20" y1="4" x2="4" y2="20" stroke="#38bdf8" stroke-width="2"/>' +
                '<circle cx="4.5" cy="4.5" r="3" fill="rgba(6,182,212,0.3)" stroke="#38bdf8" stroke-width="1.3"/>' +
                '<circle cx="19.5" cy="4.5" r="3" fill="rgba(6,182,212,0.3)" stroke="#38bdf8" stroke-width="1.3"/>' +
                '<circle cx="4.5" cy="19.5" r="3" fill="rgba(6,182,212,0.3)" stroke="#38bdf8" stroke-width="1.3"/>' +
                '<circle cx="19.5" cy="19.5" r="3" fill="rgba(6,182,212,0.3)" stroke="#38bdf8" stroke-width="1.3"/>' +
                '<polygon points="12,6 18,12 12,18 6,12" fill="' + fill + '" stroke="#ffffff" stroke-width="1.4"/>' +
                '</svg>';
        } else if (nt === 'VEHICLE') {
            const fill = isGhost ? '#a855f7' : (w.malicious ? '#fb7185' : '#f59e0b');
            svg = '<svg width="24" height="18" viewBox="0 0 24 18">' +
                '<rect x="4" y="1" width="4" height="2.5" rx="1" fill="#0f172a"/>' +
                '<rect x="16" y="1" width="4" height="2.5" rx="1" fill="#0f172a"/>' +
                '<rect x="4" y="14.5" width="4" height="2.5" rx="1" fill="#0f172a"/>' +
                '<rect x="16" y="14.5" width="4" height="2.5" rx="1" fill="#0f172a"/>' +
                '<rect x="2.5" y="3" width="19" height="12" rx="3.5" fill="' + fill + '" stroke="#ffffff" stroke-width="1.5"/>' +
                '<rect x="13" y="5.2" width="4" height="7.6" rx="1" fill="rgba(255,255,255,0.75)"/>' +
                '</svg>';
        } else if (isHuman && !isGhost) {
            svg = '<svg width="24" height="24" viewBox="0 0 24 24">' +
                '<circle cx="12" cy="12" r="10.5" fill="rgba(251,191,36,0.22)" stroke="#fbbf24" stroke-width="1.8"/>' +
                '<polygon points="12,3.5 14.4,8.6 20,9.3 15.9,13.1 17,18.6 12,15.9 7,18.6 8.1,13.1 4,9.3 9.6,8.6" fill="#fbbf24" stroke="#ffffff" stroke-width="1.1"/>' +
                '</svg>';
        } else {
            const fill = isGhost ? '#a855f7' : (w.malicious ? '#fb7185' : getReliabilityColor(w.reliability || 0.8));
            svg = '<svg width="20" height="20" viewBox="0 0 20 20">' +
                '<circle cx="10" cy="10" r="7.5" fill="' + fill + '" stroke="#ffffff" stroke-width="1.8"/>' +
                (w.malicious && !isGhost ? '<text x="10" y="13.5" text-anchor="middle" fill="#ffffff" font-size="11" font-weight="bold">!</text>' : '') +
                '</svg>';
        }

        const battBarHtml = isGhost
            ? ''
            : '<div class="lf-batt-bar"><div class="lf-batt-fill" style="width:' + Math.round(batt) + '%;background:' + battCol + '"></div></div>';

        return L.divIcon({
            className: 'crowdos-leaflet-node',
            html: '<div class="lf-node-wrap" style="' + opacityStyle + '">' + svg + battBarHtml + '</div>',
            iconSize: [26, 30],
            iconAnchor: [13, 13]
        });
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
        const pMode = state.privacy.enabled ? state.privacy.viewMode : 'true';

        // Density Heatmap Layer on Leaflet (translucent radial marker discs)
        if (state.canvas.showHeatmap) {
            const rawHeatPts = [];
            state.trajectories.forEach((traj) => {
                const pts = Array.isArray(traj && traj.points) ? traj.points : [];
                pts.forEach((pt) => {
                    if (pt && Number.isFinite(Number(pt.x)) && Number.isFinite(Number(pt.y))) {
                        rawHeatPts.push(worldToLatLng(Number(pt.x), Number(pt.y)));
                    }
                });
            });
            state.snapshot.participants.forEach((w) => {
                if (w && Number.isFinite(Number(w.x)) && Number.isFinite(Number(w.y))) {
                    rawHeatPts.push(worldToLatLng(Number(w.x), Number(w.y)));
                }
            });
            const stride = Math.max(1, Math.ceil(rawHeatPts.length / 260));
            for (let i = 0; i < rawHeatPts.length; i += stride) {
                const ll = rawHeatPts[i];
                L.circleMarker(ll, {
                    radius: 22,
                    stroke: false,
                    fillColor: '#facc15',
                    fillOpacity: 0.14,
                    interactive: false
                }).addTo(group);
                L.circleMarker(ll, {
                    radius: 11,
                    stroke: false,
                    fillColor: '#ef4444',
                    fillOpacity: 0.24,
                    interactive: false
                }).addTo(group);
            }
        }

        // Trajectory Polylines & Trail Dots on Leaflet
        if (state.canvas.showTrajectories && state.trajectories.length > 0) {
            state.trajectories.forEach((traj) => {
                const pts = Array.isArray(traj && traj.points) ? traj.points : [];
                const validPts = pts.filter((pt) => pt && Number.isFinite(Number(pt.x)) && Number.isFinite(Number(pt.y)));
                if (validPts.length === 0) return;
                const color = getTrajectoryColor(traj.participantId);
                const latlngs = validPts.map((pt) => worldToLatLng(Number(pt.x), Number(pt.y)));
                const label = (traj.participantName || traj.participantId) + ' · ' + validPts.length + ' 轨迹点';

                if (latlngs.length >= 2) {
                    const poly = L.polyline(latlngs, {
                        color: color,
                        weight: 2.8,
                        opacity: 0.86
                    }).addTo(group);
                    poly.bindTooltip(label);
                }

                const dotStep = Math.max(1, Math.ceil(latlngs.length / 20));
                for (let i = 0; i < latlngs.length; i++) {
                    if (i !== 0 && i !== latlngs.length - 1 && i % dotStep !== 0) continue;
                    const isLast = i === latlngs.length - 1;
                    L.circleMarker(latlngs[i], {
                        radius: isLast ? 4.5 : 2.6,
                        color: isLast ? '#ffffff' : color,
                        weight: isLast ? 1.5 : 0,
                        fillColor: color,
                        fillOpacity: isLast ? 0.96 : 0.65,
                        interactive: false
                    }).addTo(group);
                }
            });
        }

        // DAG lines
        if (state.canvas.showDag) {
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
        }

        // Assignment lines
        if (state.canvas.showEdges) {
            state.snapshot.assignments.forEach((edge) => {
                const t = tasksById.get(edge.taskId);
                const w = workersById.get(edge.participantId);
                if (!t || !w) return;
                const pert = getWorkerPerturbed(w);
                const wx = (pMode === 'perturbed' && pert) ? pert.px : w.x;
                const wy = (pMode === 'perturbed' && pert) ? pert.py : w.y;
                const line = L.polyline([worldToLatLng(wx, wy), worldToLatLng(t.x, t.y)], {
                    color: edge.payment != null ? '#f59e0b' : '#0284c7',
                    weight: 2.2
                }).addTo(group);
                line.bindTooltip('d=' + fmtNum(edge.distance, 1) + (edge.payment != null ? (' · ¥' + fmtNum(edge.payment, 1)) : ''));
            });
        }

        // Tasks
        state.snapshot.tasks.forEach((t) => {
            const col = getTaskStatusColor(t.status);
            const latlng = worldToLatLng(t.x, t.y);
            if (state.canvas.showRadius) {
                L.circle(latlng, {
                    radius: Math.max(25, (t.radius || 15) * 8),
                    color: col.stroke,
                    fillColor: col.solid,
                    fillOpacity: 0.14,
                    weight: 1.5,
                    dashArray: '4,4'
                }).addTo(group);
            }
            L.circleMarker(latlng, {
                radius: 8,
                color: '#ffffff',
                fillColor: col.solid,
                fillOpacity: 0.95,
                weight: 2
            }).bindPopup('<strong>' + escapeHtml(t.title || t.id) + '</strong><br>状态: ' + escapeHtml(t.status) + '<br>提交: ' + (t.submissionCount || 0) + '/' + (t.minSubmissions || 1))
              .addTo(group);
        });

        // Heterogeneous Workers + Sensing Circles + Geo-DP Overlay
        state.snapshot.participants.forEach((w) => {
            const ntMeta = getNodeTypeMeta(w.nodeType);
            const batt = getWorkerBattery(w);
            const pert = getWorkerPerturbed(w);
            const trueLL = worldToLatLng(w.x, w.y);
            const pertLL = pert ? worldToLatLng(pert.px, pert.py) : null;

            const popupHtml = '<strong>' + ntMeta.icon + ' ' + escapeHtml(w.name || w.id) + '</strong> (' + escapeHtml(ntMeta.label + '/' + w.kind) + ')' +
                '<br>电量: ' + fmtNum(batt, 0) + '% · 可靠度: ' + fmtNum((w.reliability || 0) * 100, 0) + '% · 信誉: ' + (w.credibility != null ? w.credibility : 50) +
                (pert ? ('<br>Geo-DP 偏移 Δd = ' + fmtNum(pert.dist, 2) + ' → (' + fmtNum(pert.px, 1) + ', ' + fmtNum(pert.py, 1) + ')') : '');

            if (state.canvas.showSensingRange) {
                const centerLL = (pMode === 'perturbed' && pertLL) ? pertLL : trueLL;
                L.circle(centerLL, {
                    radius: Math.max(20, getWorkerSensingRadius(w) * 7),
                    color: ntMeta.accent,
                    fillColor: ntMeta.accent,
                    fillOpacity: 0.08,
                    weight: 1.3,
                    dashArray: '5, 4'
                }).addTo(group);
            }

            if (pMode === 'perturbed' && pertLL) {
                L.circleMarker(pertLL, {
                    radius: 14,
                    color: '#a855f7',
                    fillColor: '#a855f7',
                    fillOpacity: 0.16,
                    weight: 1.5,
                    dashArray: '3, 3'
                }).addTo(group);
                L.marker(pertLL, { icon: buildLeafletWorkerIcon(L, w, false) })
                    .bindPopup(popupHtml)
                    .bindTooltip('Δd=' + fmtNum(pert.dist, 1), { direction: 'top' })
                    .addTo(group);
                return;
            }

            if (pMode === 'both' && pertLL) {
                const vec = L.polyline([trueLL, pertLL], {
                    color: '#a855f7',
                    weight: 2,
                    dashArray: '5, 4'
                }).addTo(group);
                vec.bindTooltip('Geo-DP Δd=' + fmtNum(pert.dist, 2));

                L.circleMarker(pertLL, {
                    radius: 11,
                    color: '#c084fc',
                    fillColor: '#a855f7',
                    fillOpacity: 0.18,
                    weight: 1.4,
                    dashArray: '3, 3'
                }).addTo(group);

                L.marker(pertLL, { icon: buildLeafletWorkerIcon(L, w, true) })
                    .bindPopup(popupHtml)
                    .addTo(group);
            }

            L.marker(trueLL, { icon: buildLeafletWorkerIcon(L, w, false) })
                .bindPopup(popupHtml)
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
            const allowedNts = Array.isArray(t.allowedNodeTypes) ? t.allowedNodeTypes : [];
            const mediaList = Array.isArray(t.mediaAttachments) ? t.mediaAttachments : [];
            const mediaStripHtml = mediaList.length > 0
                ? (
                    '<div class="task-media-strip">' +
                    '  <div class="task-media-head"><span>📷 现场照片附件 (' + mediaList.length + ')</span><span class="muted small">点击缩略图放大</span></div>' +
                    '  <div class="task-media-grid">' +
                    mediaList.map((m) => {
                        const key = registerMediaItem(m, t.id);
                        if (!key) return '';
                        const rawUrl = m.url || ('/api/v1/media/' + encodeURIComponent(m.id));
                        const thumbUrl = withAuthQuery(rawUrl);
                        const cap = m.caption || m.fileName || m.participantId || '现场照片';
                        return (
                            '<button type="button" class="media-thumb-btn js-open-media" data-media-key="' + escapeHtml(key) + '" title="' + escapeHtml(cap) + '">' +
                            '  <img class="media-thumb-img" src="' + escapeHtml(thumbUrl) + '" alt="' + escapeHtml(cap) + '" loading="lazy">' +
                            (m.caption ? ('  <span class="media-thumb-cap">' + escapeHtml(m.caption) + '</span>') : '') +
                            '</button>'
                        );
                    }).join('') +
                    '  </div>' +
                    '</div>'
                )
                : '';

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
                (t.minBatteryLevel != null ? '<span class="mono">🔋 电量≥' + fmtNum(t.minBatteryLevel, 0) + '%</span>' : '') +
                (t.requiredRange != null ? '<span class="mono">📡 续航≥' + fmtNum(t.requiredRange, 0) + '</span>' : '') +
                (t.minSpeed != null ? '<span class="mono">⚡ 速度≥' + fmtNum(t.minSpeed, 0) + '</span>' : '') +
                (t.minSensingRadius != null ? '<span class="mono">🔭 感知≥' + fmtNum(t.minSensingRadius, 0) + '</span>' : '') +
                (t.minPayloadCapacity != null ? '<span class="mono">📦 载重≥' + fmtNum(t.minPayloadCapacity, 1) + 'kg</span>' : '') +
                (t.trueValue != null ? '<span class="mono">🎯 参考值 ' + fmtNum(t.trueValue, 1) + '</span>' : '') +
                '  </div>' +
                '  <div class="badge-row">' +
                (skills.length ? skills.map((s) => '<span class="badge badge-info">#' + escapeHtml(s) + '</span>').join('') : '<span class="badge badge-neutral">技能不限</span>') +
                (allowedNts.length ? allowedNts.map((nt) => {
                    const m = getNodeTypeMeta(nt);
                    return '<span class="badge ' + m.badgeCls + '">' + m.icon + ' 限' + escapeHtml(m.label) + '</span>';
                }).join('') : '') +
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
                mediaStripHtml +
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

        // NodeType summary counters
        const ntCounts = { HUMAN: 0, UAV: 0, VEHICLE: 0 };
        state.snapshot.participants.forEach((p) => {
            const nt = normalizeNodeType(p.nodeType);
            ntCounts[nt] = (ntCounts[nt] || 0) + 1;
        });
        if ($('workerNodeTypeSummary')) {
            $('workerNodeTypeSummary').textContent = '🚶 ' + ntCounts.HUMAN + ' · 🚁 ' + ntCounts.UAV + ' · 🚗 ' + ntCounts.VEHICLE;
        }

        const workers = state.snapshot.participants.filter((w) => {
            if (state.workerFilter === 'HUMAN' && String(w.kind).toUpperCase() !== 'HUMAN') return false;
            if (state.workerFilter === 'VIRTUAL' && String(w.kind).toUpperCase() === 'HUMAN') return false;
            if (state.workerFilter === 'MALICIOUS' && !w.malicious) return false;
            if (state.workerNodeTypeFilter !== 'ALL' && normalizeNodeType(w.nodeType) !== state.workerNodeTypeFilter) {
                return false;
            }
            return true;
        });

        if (workers.length === 0) {
            list.innerHTML = '<div class="empty-state">暂无匹配的工人。可点击「+5工人」注入异构节点，或打开 /worker 模拟终端上线。</div>';
            return;
        }

        list.innerHTML = workers.map((w) => {
            const isHuman = String(w.kind || '').toUpperCase() === 'HUMAN';
            const nt = normalizeNodeType(w.nodeType);
            const ntMeta = getNodeTypeMeta(nt);
            const batt = getWorkerBattery(w);
            const battCls = getBatteryClass(batt);
            const speed = w.speed != null ? w.speed : ntMeta.defaults.speed;
            const sensing = getWorkerSensingRadius(w);
            const effRange = getWorkerEffectiveRange(w);
            const pert = getWorkerPerturbed(w);
            const status = String(w.status || 'AVAILABLE').toUpperCase();
            const statusCls = status === 'AVAILABLE' ? 'badge-success' : (status === 'BUSY' ? 'badge-warn' : 'badge-neutral');
            const skills = Array.isArray(w.skills) ? w.skills : [];
            const assigned = Array.isArray(w.assignedTaskIds) ? w.assignedTaskIds : [];

            return (
                '<article class="item-card">' +
                '  <div class="item-card-top">' +
                '    <div>' +
                '      <span class="item-title">' + ntMeta.icon + ' ' + (isHuman ? '★ ' : '') + escapeHtml(w.name || w.id) + '</span>' +
                '      <span class="item-id">' + escapeHtml(w.id) + '</span>' +
                '    </div>' +
                '    <div class="badge-row">' +
                '      <span class="badge ' + ntMeta.badgeCls + '">' + ntMeta.icon + ' ' + escapeHtml(ntMeta.label) + '</span>' +
                '      <span class="badge ' + (isHuman ? 'badge-warn' : 'badge-neutral') + '">' + escapeHtml(formatWorkerKindZh(w.kind)) + '</span>' +
                '      <span class="badge ' + statusCls + '">' + escapeHtml(formatWorkerStatusZh(status)) + '</span>' +
                (w.trusted ? '<span class="badge badge-success">🛡 可信认证</span>' : '') +
                (w.malicious ? '<span class="badge badge-danger">⚠ 恶意节点</span>' : '') +
                '    </div>' +
                '  </div>' +
                '  <div class="battery-row">' +
                '    <span class="muted">🔋 电量</span>' +
                '    <div class="battery-track"><div class="battery-fill ' + battCls + '" style="width:' + Math.round(batt) + '%"></div></div>' +
                '    <span class="mono" style="color:' + getBatteryColor(batt) + ';font-weight:700">' + fmtNum(batt, 0) + '%</span>' +
                '    <span class="muted mono small">剩余航程 ' + fmtNum(effRange, 0) + '</span>' +
                '  </div>' +
                '  <div class="item-meta-grid">' +
                '    <span class="mono">📍 (' + fmtNum(w.x, 1) + ', ' + fmtNum(w.y, 1) + ')</span>' +
                '    <span class="mono">⚡ 速度 ' + fmtNum(speed, 0) + ' · 感知 ' + fmtNum(sensing, 0) + '</span>' +
                '    <span class="mono">可靠度 ' + fmtNum((w.reliability || 0) * 100, 0) + '%</span>' +
                '    <span class="mono">报价 ¥' + fmtNum(w.bidCost, 1) + '</span>' +
                '    <span class="mono">信誉 ' + (w.credibility != null ? w.credibility : 50) + ' · 奖励 ¥' + fmtNum(w.totalRewards, 2) + '</span>' +
                (pert ? '<span class="mono" style="color:#c084fc">🛡 Geo-DP Δd=' + fmtNum(pert.dist, 2) + '</span>' : '') +
                '  </div>' +
                '  <div class="badge-row">' +
                (skills.length ? skills.map((s) => '<span class="badge badge-neutral">#' + escapeHtml(s) + '</span>').join('') : '<span class="muted small">无技能标签</span>') +
                (assigned.length ? '<span class="badge badge-purple">已接任务: ' + escapeHtml(assigned.join(', ')) + '</span>' : '') +
                '  </div>' +
                '  <div class="item-actions">' +
                '    <div class="item-actions-left">' +
                '      <button type="button" class="btn btn-recharge btn-sm js-recharge-worker' + (batt < 30 ? ' batt-urgent' : '') + '" data-id="' + escapeHtml(w.id) + '" title="一键充满电量至 100% 并恢复可用">⚡ 充电</button>' +
                '    </div>' +
                '    <div class="item-actions-right">' +
                '      <button type="button" class="btn btn-secondary btn-sm js-toggle-worker-status" data-id="' + escapeHtml(w.id) + '" data-next="' + (status === 'AVAILABLE' ? 'BUSY' : 'AVAILABLE') + '">' +
                (status === 'AVAILABLE' ? '设为忙碌' : '恢复接单') +
                '      </button>' +
                '    </div>' +
                '  </div>' +
                '</article>'
            );
        }).join('');
    }

    /* ================= Tab 3: Research Lab (Multi-Seed Benchmark + Parameter Sweep + Incentive Audit) ================= */
    function switchResearchMode(mode) {
        const nextMode = (mode === 'sweep' || mode === 'incentive') ? mode : 'benchmark';
        state.researchMode = nextMode;
        const map = [
            ['benchmark', $('btnResearchModeBench'), $('researchPaneBenchmark')],
            ['sweep', $('btnResearchModeSweep'), $('researchPaneSweep')],
            ['incentive', $('btnResearchModeIncentive'), $('researchPaneIncentive')]
        ];
        map.forEach(([key, btn, pane]) => {
            const active = key === nextMode;
            if (btn) {
                btn.classList.toggle('active', active);
                btn.setAttribute('aria-selected', String(active));
            }
            if (pane) {
                pane.classList.toggle('hidden', !active);
            }
        });
    }

    function resetDefaultSweepAlgos() {
        state.selectedSweepAlgos.clear();
        const available = new Set(state.algorithms.map((a) => a.name));
        DEFAULT_SWEEP_ALGOS.forEach((name) => {
            if (available.has(name)) {
                state.selectedSweepAlgos.add(name);
            }
        });
        if (state.selectedSweepAlgos.size === 0) {
            state.algorithms.slice(0, 5).forEach((a) => state.selectedSweepAlgos.add(a.name));
        }
    }

    function renderBenchmarkAlgoChips() {
        const grid = $('benchAlgoChips');
        if (!grid) return;
        grid.innerHTML = state.algorithms.map((a) => {
            const selected = state.selectedBenchAlgos.has(a.name);
            const tag = a.hasPaperReference ? '★ ' : '';
            return '<button type="button" class="chip-toggle ' + (selected ? 'selected' : '') + '" data-algo="' + escapeHtml(a.name) + '">' + tag + escapeHtml(a.name) + '</button>';
        }).join('');
    }

    function renderSweepAlgoChips() {
        const grid = $('sweepAlgoChips');
        if (!grid) return;
        grid.innerHTML = state.algorithms.map((a) => {
            const selected = state.selectedSweepAlgos.has(a.name);
            const tag = a.hasPaperReference ? '★ ' : '';
            return '<button type="button" class="chip-toggle ' + (selected ? 'selected' : '') + '" data-algo="' + escapeHtml(a.name) + '">' + tag + escapeHtml(a.name) + '</button>';
        }).join('');
    }

    function getBenchmarkUnifiedRows(resp) {
        const rawList = Array.isArray(resp && resp.results) ? resp.results : [];
        const aggList = Array.isArray(resp && resp.aggregatedResults) ? resp.aggregatedResults : [];
        const rawByAlgo = new Map();
        rawList.forEach((r) => {
            if (r && r.algorithmName && !rawByAlgo.has(r.algorithmName)) {
                rawByAlgo.set(r.algorithmName, r);
            }
        });
        if (aggList.length > 0) {
            return aggList.map((agg) => ({
                algorithmName: agg.algorithmName || 'Unknown',
                paperVenue: agg.paperVenue || (rawByAlgo.get(agg.algorithmName) && rawByAlgo.get(agg.algorithmName).paperVenue) || '',
                agg: agg,
                raw: rawByAlgo.get(agg.algorithmName) || null
            }));
        }
        return rawList.map((raw) => ({
            algorithmName: raw.algorithmName || 'Unknown',
            paperVenue: raw.paperVenue || '',
            agg: null,
            raw: raw
        }));
    }

    function isMultiSeedBenchmark(resp, unifiedRows) {
        if (resp && Array.isArray(resp.seeds) && resp.seeds.length > 1) return true;
        return unifiedRows.some((r) => r.agg && r.agg.seedCount > 1);
    }

    function renderBenchmarkResults() {
        const sec = $('benchmarkResultSection');
        const resp = state.benchmarkResponse;
        if (!sec || !resp) return;
        sec.classList.remove('hidden');

        const unified = getBenchmarkUnifiedRows(resp);
        const seedsList = Array.isArray(resp.seeds) && resp.seeds.length > 0
            ? resp.seeds
            : (resp.seed != null ? [resp.seed] : []);
        const multiSeed = isMultiSeedBenchmark(resp, unified);

        if ($('benchScenarioTitle')) {
            $('benchScenarioTitle').textContent = '场景: ' + (resp.scenarioName || 'Benchmark');
        }
        if ($('benchMetaInfo')) {
            const seedLabel = multiSeed
                ? (seedsList.length + ' 种子 Mean ± SD (seeds: ' + seedsList.join(', ') + ')')
                : ('seed=' + (seedsList[0] != null ? seedsList[0] : (resp.seed != null ? resp.seed : 42)));
            $('benchMetaInfo').textContent = ' · ' + seedLabel + ' · 共 ' + unified.length + ' 个算法';
        }

        renderBenchmarkSvgChart();
        renderBenchmarkTable();
    }

    function renderBenchmarkSvgChart() {
        const box = $('benchSvgChart');
        const noteEl = $('benchPubSvgNote');
        const resp = state.benchmarkResponse;
        if (!box || !resp) {
            return;
        }

        if (state.benchChartView === 'pubsvg') {
            box.className = 'svg-chart-box pub-svg-paper';
            if (noteEl) {
                if (state.benchMetric !== state.benchmarkSvgMetric) {
                    const origCfg = BENCHMARK_METRICS[state.benchmarkSvgMetric] || BENCHMARK_METRICS.completionRate;
                    noteEl.textContent = '提示：当前出版级 SVG 原图按「' + origCfg.label + '」生成；切换上方指标后可切回「交互图 (±SD)」实时查看，或重新运行生成该指标的出版级原图。';
                    noteEl.classList.remove('hidden');
                } else {
                    noteEl.classList.add('hidden');
                }
            }
            mountSvgSafely(box, resp.svg, '后端未返回出版级 SVG，可切换回「交互图 (±SD)」查看。');
            return;
        }

        box.className = 'svg-chart-box';
        if (noteEl) {
            noteEl.classList.add('hidden');
        }

        const unified = getBenchmarkUnifiedRows(resp);
        if (unified.length === 0) {
            box.innerHTML = '<div class="empty-state">暂无可绘制的算法对比数据。</div>';
            return;
        }
        const showStd = isMultiSeedBenchmark(resp, unified);
        const cfg = BENCHMARK_METRICS[state.benchMetric] || BENCHMARK_METRICS.completionRate;
        const rows = unified.map((u) => ({
            name: u.algorithmName,
            venue: u.paperVenue,
            stats: extractMetricStats(u.agg, u.raw, state.benchMetric)
        }));

        const validStats = rows.map((r) => r.stats).filter((s) => s != null);
        if (validStats.length === 0) {
            box.innerHTML = '<div class="empty-state">当前评测未开启该指标（例如未勾选“加入噪声并评测真值误差”时无 MAE 数据）。</div>';
            return;
        }

        const maxVal = Math.max(...validStats.map((s) => s.mean + (showStd ? s.stdDev : 0)), 0.0001);
        const bestVal = cfg.higherBetter
            ? Math.max(...validStats.map((s) => s.mean))
            : Math.min(...validStats.map((s) => s.mean));

        const rowH = 30;
        const topPad = 28;
        const leftLabelW = 165;
        const rightValW = showStd ? 132 : 88;
        const svgW = 660;
        const barMaxW = svgW - leftLabelW - rightValW - 18;
        const svgH = topPad + rows.length * rowH + 14;

        const isDark = state.theme === 'dark';
        const textCol = isDark ? '#e2e8f0' : '#0f172a';
        const subCol = isDark ? '#94a3b8' : '#475569';
        const trackCol = isDark ? 'rgba(148,163,184,0.12)' : 'rgba(15,23,42,0.08)';
        const whiskerCol = isDark ? '#f8fafc' : '#1e293b';

        let barsSvg = '<text x="10" y="18" fill="' + subCol + '" font-size="12" font-weight="600">' +
            escapeHtml(cfg.label) + (cfg.higherBetter ? '  (↑ 越高越优)' : '  (↓ 越低越优)') +
            (showStd ? '  · 误差棒 = ±1 SD' : '') + '</text>';

        rows.forEach((row, i) => {
            const y = topPad + i * rowH;
            const s = row.stats;
            const isBest = s != null && Math.abs(s.mean - bestVal) < 1e-9;
            const ratio = s != null ? Math.max(0.02, Math.min(1, s.mean / maxVal)) : 0;
            const barW = s != null ? Math.round(ratio * barMaxW) : 0;
            const barColor = isBest ? '#10b981' : (row.venue ? '#6366f1' : '#38bdf8');

            barsSvg += '<text x="' + (leftLabelW - 8) + '" y="' + (y + 15) + '" text-anchor="end" fill="' + textCol + '" font-size="11.5" font-weight="' + (isBest ? '700' : '500') + '">' +
                escapeHtml((isBest ? '★ ' : '') + row.name) + '</text>';
            barsSvg += '<rect x="' + leftLabelW + '" y="' + (y + 4) + '" width="' + barMaxW + '" height="16" rx="4" fill="' + trackCol + '"/>';
            if (barW > 0) {
                barsSvg += '<rect x="' + leftLabelW + '" y="' + (y + 4) + '" width="' + barW + '" height="16" rx="4" fill="' + barColor + '"/>';
            }
            if (showStd && s != null && s.stdDev > 0) {
                const loVal = Math.max(0, s.mean - s.stdDev);
                const hiVal = Math.min(maxVal, s.mean + s.stdDev);
                const xLo = leftLabelW + (loVal / maxVal) * barMaxW;
                const xHi = leftLabelW + (hiVal / maxVal) * barMaxW;
                const cy = y + 12;
                barsSvg += '<line x1="' + xLo.toFixed(1) + '" y1="' + cy + '" x2="' + xHi.toFixed(1) + '" y2="' + cy + '" stroke="' + whiskerCol + '" stroke-width="1.6"/>';
                barsSvg += '<line x1="' + xLo.toFixed(1) + '" y1="' + (cy - 4) + '" x2="' + xLo.toFixed(1) + '" y2="' + (cy + 4) + '" stroke="' + whiskerCol + '" stroke-width="1.5"/>';
                barsSvg += '<line x1="' + xHi.toFixed(1) + '" y1="' + (cy - 4) + '" x2="' + xHi.toFixed(1) + '" y2="' + (cy + 4) + '" stroke="' + whiskerCol + '" stroke-width="1.5"/>';
            }
            barsSvg += '<text x="' + (leftLabelW + barMaxW + 8) + '" y="' + (y + 16) + '" fill="' + (isBest ? '#10b981' : textCol) + '" font-size="11" font-family="Consolas, monospace" font-weight="' + (isBest ? '700' : '500') + '">' +
                escapeHtml(formatStatsPlain(s, state.benchMetric, showStd)) + '</text>';
        });

        box.innerHTML = '<svg viewBox="0 0 ' + svgW + ' ' + svgH + '" role="img" aria-label="Algorithm Benchmark Chart">' + barsSvg + '</svg>';
    }

    function renderBenchmarkTable() {
        const body = $('benchTableBody');
        const resp = state.benchmarkResponse;
        if (!body || !resp) return;

        const unified = getBenchmarkUnifiedRows(resp);
        const showStd = isMultiSeedBenchmark(resp, unified);
        const cfg = BENCHMARK_METRICS[state.benchMetric] || BENCHMARK_METRICS.completionRate;
        const activeMeans = unified
            .map((u) => extractMetricStats(u.agg, u.raw, state.benchMetric))
            .filter((s) => s != null)
            .map((s) => s.mean);
        const bestVal = activeMeans.length
            ? (cfg.higherBetter ? Math.max(...activeMeans) : Math.min(...activeMeans))
            : null;

        body.innerHTML = unified.map((u) => {
            const cur = extractMetricStats(u.agg, u.raw, state.benchMetric);
            const isBest = bestVal != null && cur != null && Math.abs(cur.mean - bestVal) < 1e-9;

            const assignStats = extractMetricStats(u.agg, u.raw, 'assignmentRate');
            const compStats = extractMetricStats(u.agg, u.raw, 'completionRate');
            const distStats = extractMetricStats(u.agg, u.raw, 'totalTravelDistance');
            const costStats = extractMetricStats(u.agg, u.raw, 'totalCost');
            const giniStats = extractMetricStats(u.agg, u.raw, 'workloadGini');
            const maeStats = extractMetricStats(u.agg, u.raw, 'truthMae');
            const timeStats = extractMetricStats(u.agg, u.raw, 'runtimeMillis');

            let assignCellHtml = formatStatsHtml(assignStats, 'assignmentRate', showStd, false);
            if (!showStd && u.raw && u.raw.totalTasks != null) {
                assignCellHtml = escapeHtml((u.raw.assignedTasks || 0) + '/' + u.raw.totalTasks) +
                    ' <span class="std-muted">(' + formatStatsPlain(assignStats, 'assignmentRate', false) + ')</span>';
            }

            return (
                '<tr class="' + (isBest ? 'best-row' : '') + '">' +
                '  <td><strong>' + escapeHtml(u.algorithmName) + '</strong></td>' +
                '  <td>' + (u.paperVenue ? '<span class="badge badge-purple">' + escapeHtml(u.paperVenue) + '</span>' : '<span class="muted">Baseline</span>') + '</td>' +
                '  <td class="mono">' + assignCellHtml + '</td>' +
                '  <td class="mono">' + formatStatsHtml(compStats, 'completionRate', showStd, false) + '</td>' +
                '  <td class="mono">' + formatStatsHtml(distStats, 'totalTravelDistance', showStd, true) + '</td>' +
                '  <td class="mono">' + formatStatsHtml(costStats, 'totalCost', showStd, true) + '</td>' +
                '  <td class="mono">' + formatStatsHtml(giniStats, 'workloadGini', showStd, true) + '</td>' +
                '  <td class="mono">' + formatStatsHtml(maeStats, 'truthMae', showStd, true) + '</td>' +
                '  <td class="mono">' + formatStatsHtml(timeStats, 'runtimeMillis', showStd, true) + '</td>' +
                '</tr>'
            );
        }).join('');
    }

    function syncSweepParamUi(param, autoFillValues) {
        const cfg = SWEEP_PARAM_DEFAULTS[param] || SWEEP_PARAM_DEFAULTS.PARTICIPANT_COUNT;
        if (autoFillValues && $('sweepValuesInput')) {
            $('sweepValuesInput').value = cfg.values;
        }
        if ($('sweepValuesHint')) {
            $('sweepValuesHint').textContent = cfg.hint;
        }
        if ($('sweepTimeSlots')) {
            $('sweepTimeSlots').disabled = param === 'TIME_SLOTS';
        }
        if (autoFillValues && cfg.suggestNoise && $('sweepEnableNoise')) {
            $('sweepEnableNoise').checked = true;
        }
    }

    function parseSweepValues(str) {
        if (!str) return [];
        return str
            .split(/[,，;\s]+/)
            .map((s) => s.trim())
            .filter(Boolean)
            .map((s) => Number(s))
            .filter((n) => Number.isFinite(n));
    }

    function sweepHasMetricData(report, metricKey) {
        if (!report || !Array.isArray(report.points)) return false;
        return report.points.some((pt) =>
            Array.isArray(pt.algorithmMetrics) && pt.algorithmMetrics.some((m) => extractMetricStats(m, null, metricKey) != null)
        );
    }

    function renderSweepResults() {
        const sec = $('sweepResultSection');
        const resp = state.sweepResponse;
        if (!sec || !resp || !resp.report) return;
        sec.classList.remove('hidden');

        const report = resp.report;
        const points = Array.isArray(report.points) ? report.points : [];
        const seeds = Array.isArray(report.seeds) ? report.seeds : [];
        const algos = Array.isArray(report.algorithms) ? report.algorithms : [];

        if ($('sweepSummaryTitle')) {
            $('sweepSummaryTitle').textContent = (report.parameterLabel || report.parameter || '参数扫描') + ' · ' + (report.scenarioSource || '');
        }
        if ($('sweepMetaInfo')) {
            $('sweepMetaInfo').textContent = ' · ' + points.length + ' 扫描点 · ' + Math.max(1, seeds.length) + ' 种子/点 · ' + algos.length + ' 算法';
        }

        renderSweepSvgChart();
        renderSweepTable();
    }

    function renderSweepSvgChart() {
        const box = $('sweepSvgChart');
        const resp = state.sweepResponse;
        if (!box || !resp) return;

        const metric = state.sweepMetric;
        const report = resp.report;
        if (metric === 'truthMae' && !sweepHasMetricData(report, 'truthMae')) {
            box.innerHTML = '<div class="empty-state">本次参数扫描未启用「加入噪声并评测真值误差」，因此没有真值误差 MAE 曲线。请勾选上方噪声开关后重新运行扫描。</div>';
            return;
        }

        const svgMap = resp.svgByMetric && typeof resp.svgByMetric === 'object' ? resp.svgByMetric : null;
        const svgStr = (svgMap && svgMap[metric]) || resp.svg || '';
        mountSvgSafely(box, svgStr, '当前指标暂无可展示的折线图 SVG。');
    }

    function renderSweepTable() {
        const head = $('sweepTableHead');
        const body = $('sweepTableBody');
        const resp = state.sweepResponse;
        if (!head || !body || !resp || !resp.report) return;

        const report = resp.report;
        const points = Array.isArray(report.points) ? report.points : [];
        const seeds = Array.isArray(report.seeds) ? report.seeds : [];
        const showStd = seeds.length > 1;
        const metric = state.sweepMetric;
        const cfg = BENCHMARK_METRICS[metric] || BENCHMARK_METRICS.completionRate;

        let algoNames = Array.isArray(report.algorithms) && report.algorithms.length > 0
            ? report.algorithms.slice()
            : [];
        if (algoNames.length === 0 && points.length > 0 && Array.isArray(points[0].algorithmMetrics)) {
            algoNames = points[0].algorithmMetrics.map((m) => m.algorithmName);
        }

        const venueByAlgo = new Map();
        const bestByCol = points.map((pt) => {
            const list = Array.isArray(pt.algorithmMetrics) ? pt.algorithmMetrics : [];
            const means = [];
            list.forEach((m) => {
                if (m && m.algorithmName && m.paperVenue && !venueByAlgo.has(m.algorithmName)) {
                    venueByAlgo.set(m.algorithmName, m.paperVenue);
                }
                const st = extractMetricStats(m, null, metric);
                if (st != null) means.push(st.mean);
            });
            if (means.length === 0) return null;
            return cfg.higherBetter ? Math.max(...means) : Math.min(...means);
        });

        const unitSuffix = report.parameterUnit ? (' (' + report.parameterUnit + ')') : '';
        head.innerHTML = '<tr>' +
            '<th>算法</th>' +
            '<th>来源</th>' +
            points.map((pt) => '<th>' + escapeHtml((pt.parameterLabel || String(pt.parameterValue)) + (pt.parameterLabel && String(pt.parameterLabel).endsWith('x') ? '' : unitSuffix)) + '</th>').join('') +
            '</tr>';

        body.innerHTML = algoNames.map((algoName) => {
            const venue = venueByAlgo.get(algoName) || (state.algorithmMap.get(algoName) && state.algorithmMap.get(algoName).venue) || '';
            const cells = points.map((pt, colIdx) => {
                const list = Array.isArray(pt.algorithmMetrics) ? pt.algorithmMetrics : [];
                const agg = list.find((m) => m && m.algorithmName === algoName) || null;
                const st = extractMetricStats(agg, null, metric);
                const best = bestByCol[colIdx];
                const isBest = best != null && st != null && Math.abs(st.mean - best) < 1e-9;
                return '<td class="mono ' + (isBest ? 'best-cell' : '') + '">' + formatStatsHtml(st, metric, showStd, metric !== 'completionRate') + '</td>';
            }).join('');
            return '<tr>' +
                '  <td><strong>' + escapeHtml(algoName) + '</strong></td>' +
                '  <td>' + (venue ? '<span class="badge badge-purple">' + escapeHtml(venue) + '</span>' : '<span class="muted">Baseline</span>') + '</td>' +
                cells +
                '</tr>';
        }).join('');
    }

    /* ================= Tab 3 Mode 3: Game-Theoretic Incentive & IR/IC Audit ================= */
    function buildFallbackIncentiveSvg(mechanisms) {
        if (!Array.isArray(mechanisms) || mechanisms.length === 0) return '';
        const w = 620;
        const padL = 175;
        const padR = 75;
        const top = 34;
        const rowH = 50;
        const h = Math.max(210, top + mechanisms.length * rowH + 16);
        const barMaxW = w - padL - padR;
        const maxVal = Math.max(
            ...mechanisms.map((m) => Math.max(Number(m.platformUtility || 0), Number(m.totalWorkerUtility || 0), Number(m.totalPayment || 0))),
            1
        );
        let content = '<rect x="0" y="0" width="' + w + '" height="' + h + '" fill="#ffffff"/>' +
            '<text x="14" y="20" font-size="12" font-weight="700" fill="#0f172a">Incentive Mechanisms Comparison (Platform Utility vs Worker Utility)</text>';
        mechanisms.forEach((m, idx) => {
            const y = top + idx * rowH;
            const pu = Math.max(0, Number(m.platformUtility || 0));
            const wu = Math.max(0, Number(m.totalWorkerUtility || 0));
            const puW = (pu / maxVal) * barMaxW;
            const wuW = (wu / maxVal) * barMaxW;
            const icColor = m.incentiveCompatible ? '#059669' : '#e11d48';
            content += '<text x="' + (padL - 10) + '" y="' + (y + 14) + '" text-anchor="end" font-size="11.5" font-weight="700" fill="#0f172a">' + escapeHtml(m.mechanismName || 'Mechanism') + '</text>';
            content += '<text x="' + (padL - 10) + '" y="' + (y + 30) + '" text-anchor="end" font-size="10" fill="' + icColor + '">' + (m.incentiveCompatible ? 'IC PASS' : 'IC VIOLATED') + '</text>';
            content += '<rect x="' + padL + '" y="' + (y + 4) + '" width="' + puW.toFixed(1) + '" height="13" rx="3" fill="#0284c7"/>';
            content += '<text x="' + (padL + puW + 5).toFixed(1) + '" y="' + (y + 14) + '" font-size="10" fill="#0369a1">U0=' + pu.toFixed(1) + '</text>';
            content += '<rect x="' + padL + '" y="' + (y + 21) + '" width="' + wuW.toFixed(1) + '" height="13" rx="3" fill="#10b981"/>';
            content += '<text x="' + (padL + wuW + 5).toFixed(1) + '" y="' + (y + 31) + '" font-size="10" fill="#047857">Uw=' + wu.toFixed(1) + '</text>';
        });
        return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' + w + ' ' + h + '">' + content + '</svg>';
    }

    function renderIncentiveResults() {
        const sec = $('incentiveResultSection');
        const resp = state.incentiveResponse;
        if (!sec || !resp) return;
        sec.classList.remove('hidden');

        const mechs = Array.isArray(resp.mechanisms) ? resp.mechanisms : [];
        if ($('incentiveSummaryTitle')) {
            $('incentiveSummaryTitle').textContent = 'IR / IC 博弈激励机制审计结果';
        }
        if ($('incentiveMetaInfo')) {
            $('incentiveMetaInfo').textContent = ' · 预算上限 ¥' + fmtNum(resp.budgetLimit, 1) +
                ' · 投标人 ' + (resp.bidderCount != null ? resp.bidderCount : 0) + ' 名' +
                (resp.source ? (' · 来源: ' + resp.source) : '');
        }

        const svgStr = (resp.svg && String(resp.svg).trim()) ? resp.svg : buildFallbackIncentiveSvg(mechs);
        mountSvgSafely($('incentiveSvgChart'), svgStr, '暂无博弈激励机制对比图表。');

        const tbody = $('incentiveTableBody');
        if (!tbody) return;
        if (mechs.length === 0) {
            tbody.innerHTML = '<tr><td colspan="8" class="muted" style="text-align:center;padding:14px">未返回博弈机制评估数据</td></tr>';
            return;
        }

        tbody.innerHTML = mechs.map((m) => {
            const name = m.mechanismName || 'Unknown';
            const zh = INCENTIVE_MECHANISM_ZH[name] || '';
            const utilPct = m.budgetUtilization != null ? (Number(m.budgetUtilization) * 100).toFixed(1) + '%' : '—';
            const irRate = m.irSatisfactionRate != null ? Number(m.irSatisfactionRate) : null;
            const irPct = irRate != null ? (irRate * 100).toFixed(1) + '%' : '—';
            const irCls = irRate != null && irRate >= 0.999 ? 'badge-success' : 'badge-danger';
            const maxRegret = m.maxTruthfulnessRegret != null ? Number(m.maxTruthfulnessRegret) : null;
            const avgRegret = m.avgTruthfulnessRegret != null ? Number(m.avgTruthfulnessRegret) : null;
            const isIc = Boolean(m.incentiveCompatible);
            const icBadge = isIc
                ? '<span class="badge badge-success">✅ 满足 IC</span>'
                : '<span class="badge badge-danger">❌ 存在抬价套利</span>';

            return (
                '<tr class="' + (isIc ? 'best-row' : '') + '">' +
                '  <td><strong>' + escapeHtml(name) + '</strong>' + (zh ? ('<div class="std-muted">' + escapeHtml(zh) + '</div>') : '') + '</td>' +
                '  <td class="mono">' + escapeHtml(m.winnerCount != null ? m.winnerCount : 0) + '</td>' +
                '  <td class="mono">¥' + fmtNum(m.totalPayment, 2) + ' <span class="std-muted">(' + escapeHtml(utilPct) + ')</span>' +
                (m.budgetFeasible === false ? ' <span class="badge badge-danger">超预算</span>' : '') + '</td>' +
                '  <td class="mono">' + fmtNum(m.platformUtility, 2) + '</td>' +
                '  <td class="mono" title="总工人效用: ' + fmtNum(m.totalWorkerUtility, 2) + '">' + fmtNum(m.avgWorkerUtility, 2) +
                ' <span class="std-muted">(总 ' + fmtNum(m.totalWorkerUtility, 1) + ')</span></td>' +
                '  <td class="mono"><span class="badge ' + irCls + '">' + escapeHtml(irPct) + '</span></td>' +
                '  <td class="mono" style="color:' + (isIc ? 'var(--emerald)' : 'var(--rose)') + ';font-weight:700">' +
                fmtNum(maxRegret, 4) +
                (avgRegret != null ? (' <span class="std-muted">(均 ' + fmtNum(avgRegret, 3) + ')</span>') : '') + '</td>' +
                '  <td>' + icBadge + '</td>' +
                '</tr>'
            );
        }).join('');
    }

    /* ================= Tab 4: Multi-Step Web AI Agent & Session LLM Config ================= */
    function clampAgentMaxSteps(val) {
        const n = parseInt(val, 10);
        if (!Number.isFinite(n)) return 6;
        return Math.max(1, Math.min(8, n));
    }

    function updateAgentModePill() {
        const pill = $('agentModePill');
        if (!pill) return;
        const configured = Boolean(state.agentLlm.apiKey && state.agentLlm.apiKey.trim());
        pill.className = 'badge agent-mode-pill ' + (configured ? 'badge-success' : 'badge-neutral');
        pill.textContent = configured ? '已配置外部 LLM（仅本会话生效）' : '离线多步编排';
    }

    function persistAgentLlmToSession() {
        try {
            const hasAny = Boolean(
                state.agentLlm.baseUrl ||
                state.agentLlm.apiKey ||
                state.agentLlm.model ||
                state.agentLlm.maxSteps !== 6 ||
                state.agentLlm.language !== 'auto'
            );
            if (!hasAny) {
                sessionStorage.removeItem(AGENT_LLM_SESSION_KEY);
                return;
            }
            sessionStorage.setItem(AGENT_LLM_SESSION_KEY, JSON.stringify({
                baseUrl: state.agentLlm.baseUrl,
                apiKey: state.agentLlm.apiKey,
                model: state.agentLlm.model,
                maxSteps: state.agentLlm.maxSteps,
                language: state.agentLlm.language
            }));
        } catch (_err) {
            // ignore sessionStorage quota/privacy errors; JS memory copy remains active
        }
    }

    function syncAgentLlmInputsFromState() {
        if ($('agentLlmBaseUrl')) $('agentLlmBaseUrl').value = state.agentLlm.baseUrl || '';
        if ($('agentLlmApiKey')) $('agentLlmApiKey').value = state.agentLlm.apiKey || '';
        if ($('agentLlmModel')) $('agentLlmModel').value = state.agentLlm.model || '';
        if ($('agentMaxSteps')) $('agentMaxSteps').value = String(clampAgentMaxSteps(state.agentLlm.maxSteps));
        if ($('agentLangSelect')) $('agentLangSelect').value = state.agentLlm.language || 'auto';
        updateAgentModePill();
    }

    function initAgentLlmConfig() {
        try {
            const raw = sessionStorage.getItem(AGENT_LLM_SESSION_KEY);
            if (raw) {
                const parsed = JSON.parse(raw);
                if (parsed && typeof parsed === 'object') {
                    state.agentLlm.baseUrl = typeof parsed.baseUrl === 'string' ? parsed.baseUrl.trim() : '';
                    state.agentLlm.apiKey = typeof parsed.apiKey === 'string' ? parsed.apiKey.trim() : '';
                    state.agentLlm.model = typeof parsed.model === 'string' ? parsed.model.trim() : '';
                    state.agentLlm.maxSteps = clampAgentMaxSteps(parsed.maxSteps);
                    state.agentLlm.language = (parsed.language === 'zh' || parsed.language === 'en') ? parsed.language : 'auto';
                }
            }
        } catch (_err) {
            // ignore corrupt sessionStorage payload
        }
        syncAgentLlmInputsFromState();
    }

    function readAgentLlmInputsToState() {
        state.agentLlm.baseUrl = ($('agentLlmBaseUrl') ? $('agentLlmBaseUrl').value : '').trim();
        state.agentLlm.apiKey = ($('agentLlmApiKey') ? $('agentLlmApiKey').value : '').trim();
        state.agentLlm.model = ($('agentLlmModel') ? $('agentLlmModel').value : '').trim();
        state.agentLlm.maxSteps = clampAgentMaxSteps($('agentMaxSteps') ? $('agentMaxSteps').value : 6);
        const langVal = $('agentLangSelect') ? $('agentLangSelect').value : 'auto';
        state.agentLlm.language = (langVal === 'zh' || langVal === 'en') ? langVal : 'auto';
        persistAgentLlmToSession();
        updateAgentModePill();
    }

    function clearAgentLlmSession() {
        state.agentLlm.baseUrl = '';
        state.agentLlm.apiKey = '';
        state.agentLlm.model = '';
        state.agentLlm.maxSteps = 6;
        try {
            sessionStorage.removeItem(AGENT_LLM_SESSION_KEY);
        } catch (_err) {
            // ignore
        }
        syncAgentLlmInputsFromState();
        showToast('已清除本会话外部 LLM 配置，已恢复离线多步编排模式', 'info');
    }

    function attachSessionLlmFields(body) {
        if (!body || typeof body !== 'object') return body;
        if (state.agentLlm.baseUrl) body.baseUrl = state.agentLlm.baseUrl;
        if (state.agentLlm.apiKey) body.apiKey = state.agentLlm.apiKey;
        if (state.agentLlm.model) body.model = state.agentLlm.model;
        return body;
    }

    function renderAgentModeBadgeHtml(resp) {
        const mode = String((resp && resp.mode) || '').toUpperCase();
        if (mode === 'LLM_TOOL_CALLING' || (!mode && resp && resp.usedLlm)) {
            return '<span class="badge badge-purple">🧠 LLM_TOOL_CALLING</span>';
        }
        if (mode === 'OFFLINE_WORKFLOW') {
            return '<span class="badge badge-info">⚙️ OFFLINE_WORKFLOW</span>';
        }
        if (mode === 'OFFLINE_SINGLE') {
            return '<span class="badge badge-neutral">⚡ OFFLINE_SINGLE</span>';
        }
        return resp && resp.usedLlm
            ? '<span class="badge badge-purple">🧠 LLM</span>'
            : '<span class="badge badge-neutral">⚡ 离线编排</span>';
    }

    function renderAgentToolStepsHtml(toolSteps) {
        if (!Array.isArray(toolSteps) || toolSteps.length === 0) {
            return '';
        }
        const totalMs = toolSteps.reduce((acc, s) => acc + (Number(s && s.durationMs) || 0), 0);
        const okCount = toolSteps.filter((s) => s && s.success !== false).length;

        const cardsHtml = toolSteps.map((step, idx) => {
            const stepNum = (step && step.stepIndex != null) ? step.stepIndex : (idx + 1);
            const toolName = (step && step.toolName) || 'tool';
            const ok = !step || step.success !== false;
            const durMs = (step && step.durationMs != null && Number.isFinite(Number(step.durationMs)))
                ? Math.round(Number(step.durationMs))
                : 0;
            const summary = (step && step.summary) ? String(step.summary) : '';
            const hasArgs = step && step.arguments && typeof step.arguments === 'object' && Object.keys(step.arguments).length > 0;
            const argsJson = hasArgs ? JSON.stringify(step.arguments, null, 2) : '{}';

            return (
                '<details class="agent-step-card ' + (ok ? 'step-ok' : 'step-fail') + '">' +
                '  <summary class="agent-step-summary">' +
                '    <span class="step-idx-pill">#' + escapeHtml(stepNum) + '</span>' +
                '    <code class="step-tool-name">' + escapeHtml(toolName) + '</code>' +
                '    <span class="step-duration mono">· ' + escapeHtml(durMs) + 'ms ·</span>' +
                '    <span class="step-status" aria-label="' + (ok ? '成功' : '失败') + '">' + (ok ? '✅' : '❌') + '</span>' +
                (summary ? ('    <span class="step-summary-preview">' + escapeHtml(summary) + '</span>') : '') +
                '  </summary>' +
                '  <div class="agent-step-body">' +
                (summary ? ('    <p class="step-full-summary">' + escapeHtml(summary) + '</p>') : '') +
                '    <div class="step-args-label">调用参数 (arguments):</div>' +
                '    <pre class="json-pre step-args-pre">' + escapeHtml(argsJson) + '</pre>' +
                '  </div>' +
                '</details>'
            );
        }).join('');

        return (
            '<div class="agent-steps-timeline">' +
            '  <div class="agent-steps-head">' +
            '    <span>🔧 工具调用时间线（' + okCount + '/' + toolSteps.length + ' 步成功）</span>' +
            '    <span class="mono">' + escapeHtml(Math.round(totalMs)) + ' ms</span>' +
            '  </div>' +
            cardsHtml +
            '</div>'
        );
    }

    function isExperimentAnalysisPayload(obj) {
        return Boolean(
            obj &&
            typeof obj === 'object' &&
            typeof obj.executiveSummary === 'string' &&
            (typeof obj.latexDiscussionSnippet === 'string' || typeof obj.markdownReport === 'string')
        );
    }

    function extractInlineAnalysisPayload(actionResult) {
        if (isExperimentAnalysisPayload(actionResult)) {
            return actionResult;
        }
        if (actionResult && typeof actionResult === 'object') {
            if (isExperimentAnalysisPayload(actionResult.analysis)) {
                return actionResult.analysis;
            }
            if (isExperimentAnalysisPayload(actionResult.experimentAnalysis)) {
                return actionResult.experimentAnalysis;
            }
        }
        return null;
    }

    async function syncLiveMapAfterAgentChange(stepCount) {
        try {
            await Promise.all([
                refreshSnapshot(),
                loadPrivacyConfig(),
                loadTrajectories()
            ]);
            renderCanvas();
            if (state.viewMode === 'map' && state.leaflet.loaded) {
                renderLeafletMarkers();
            }
            const suffix = stepCount > 0 ? ('（已执行 ' + stepCount + ' 步工具调用）') : '';
            showToast('🗺️ AI 智能体已自动联动刷新地图、隐私图层与轨迹' + suffix, 'success');
        } catch (_err) {
            scheduleSnapshotRefresh();
        }
    }

    function appendChatMessage(role, contentHtml) {
        const timeline = $('chatTimeline');
        if (!timeline) return null;
        const wrap = document.createElement('div');
        wrap.className = 'chat-msg ' + role;
        wrap.innerHTML = '<div class="chat-bubble">' + contentHtml + '</div>';
        timeline.appendChild(wrap);
        timeline.scrollTop = timeline.scrollHeight;
        return wrap;
    }

    async function sendAgentPrompt(promptText) {
        const prompt = (promptText || '').trim();
        if (!prompt) return;

        readAgentLlmInputsToState();

        const resetMemoEl = $('chkResetMemo');
        const resetMemo = Boolean(resetMemoEl && resetMemoEl.checked);
        const sendBtn = $('btnAgentSend');
        const origBtnText = sendBtn ? sendBtn.textContent : '发送';

        appendChatMessage('user', '<p>' + escapeHtml(prompt) + '</p>');
        const pendingBubble = appendChatMessage(
            'assistant',
            '<div class="agent-thinking-row"><span class="analysis-spinner" aria-hidden="true"></span><span>AI 智能体正在规划并执行工具链...</span></div>'
        );

        if (sendBtn) {
            sendBtn.disabled = true;
            sendBtn.textContent = '执行中...';
        }

        const body = attachSessionLlmFields({
            prompt: prompt,
            resetMemo: resetMemo,
            maxSteps: clampAgentMaxSteps(state.agentLlm.maxSteps)
        });
        if (state.agentLlm.language && state.agentLlm.language !== 'auto') {
            body.language = state.agentLlm.language;
        }

        try {
            const resp = await apiFetch('/api/v1/agent/chat', {
                method: 'POST',
                body: body
            });
            if (pendingBubble) pendingBubble.remove();
            if (resetMemoEl) resetMemoEl.checked = false;

            const badges = [];
            badges.push(renderAgentModeBadgeHtml(resp));
            if (resp.stateChanged === true) {
                badges.push('<span class="badge badge-success">🗺️ 已自动联动地图</span>');
            }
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

            const stepsHtml = renderAgentToolStepsHtml(resp.toolSteps);

            let inlineAnalysisKey = '';
            const inlineAnalysis = extractInlineAnalysisPayload(resp.actionResult);
            if (inlineAnalysis) {
                inlineAnalysisKey = 'agent-ana-' + Date.now() + '-' + Math.random().toString(36).slice(2, 6);
                state.agentInlineAnalyses.set(inlineAnalysisKey, inlineAnalysis);
            }

            const actionBtns = [];
            if (resp.recommendedAlgorithm) {
                actionBtns.push(
                    '<button type="button" class="btn btn-secondary btn-sm js-apply-rec-algo" data-algo="' + escapeHtml(resp.recommendedAlgorithm) + '">一键切换为 ' + escapeHtml(resp.recommendedAlgorithm) + '</button>'
                );
            }
            if (inlineAnalysisKey) {
                actionBtns.push(
                    '<button type="button" class="btn btn-primary-soft btn-sm js-open-inline-analysis" data-analysis-key="' + escapeHtml(inlineAnalysisKey) + '">📝 打开论文结论弹窗 / 复制 LaTeX</button>'
                );
            }

            let actionHtml = '';
            if (actionBtns.length > 0) {
                actionHtml += '<div class="chat-action-bar">' + actionBtns.join('') + '</div>';
            }
            if (resp.actionResult != null) {
                actionHtml += '<details class="event-json-details"><summary>查看工具返回结果 (actionResult)</summary>' +
                    '<pre class="json-pre">' + escapeHtml(JSON.stringify(resp.actionResult, null, 2)) + '</pre>' +
                    '</details>';
            }

            appendChatMessage(
                'assistant',
                '<div class="chat-meta"><strong>🤖 CrowdOS AI 智能体</strong>' + badges.join('') + '</div>' +
                '<p>' + escapeHtml(resp.reply || '(无回复内容)') + '</p>' +
                stepsHtml +
                actionHtml
            );

            if (resp.stateChanged === true) {
                const stepCount = Array.isArray(resp.toolSteps) ? resp.toolSteps.length : 0;
                await syncLiveMapAfterAgentChange(stepCount);
            } else {
                scheduleSnapshotRefresh();
            }
        } catch (err) {
            if (pendingBubble) pendingBubble.remove();
            appendChatMessage('assistant', '<div class="chat-meta"><span class="badge badge-danger">请求失败</span></div><p>' + escapeHtml(err.message) + '</p>');
            showToast('AI 智能体调用失败: ' + err.message, 'error');
        } finally {
            if (sendBtn) {
                sendBtn.disabled = false;
                sendBtn.textContent = origBtnText;
            }
        }
    }

    /* ================= Reusable AI Paper Experiment Conclusion Modal ================= */
    function setAnalysisLanguage(lang) {
        const normalized = lang === 'en' ? 'en' : 'zh';
        state.analysis.language = normalized;
        if ($('analysisLangSelect')) {
            $('analysisLangSelect').value = normalized;
        }
        if ($('btnAnalysisLangZh')) {
            $('btnAnalysisLangZh').classList.toggle('active', normalized === 'zh');
        }
        if ($('btnAnalysisLangEn')) {
            $('btnAnalysisLangEn').classList.toggle('active', normalized === 'en');
        }
    }

    function openPaperAnalysisModal() {
        const modal = $('paperAnalysisModalBackdrop');
        if (modal) modal.classList.remove('hidden');
    }

    function closePaperAnalysisModal() {
        const modal = $('paperAnalysisModalBackdrop');
        if (modal) modal.classList.add('hidden');
    }

    function buildCompactAnalysisPayload(sourceType, rawData) {
        if (!rawData || typeof rawData !== 'object') {
            return null;
        }
        const clone = Object.assign({}, rawData);
        delete clone.svg;
        delete clone.svgByMetric;
        delete clone.latexByMetric;
        return clone;
    }

    function resolveAnalysisContext(sourceType) {
        const type = String(sourceType || 'LIVE_SNAPSHOT').toUpperCase();
        if (type === 'BENCHMARK') {
            if (!state.benchmarkResponse) {
                showToast('请先运行一次多算法横评，再生成 AI 论文结论', 'warn');
                return null;
            }
            return {
                sourceType: 'BENCHMARK',
                focusMetric: state.benchMetric || 'completionRate',
                title: (state.benchmarkResponse.scenarioName || 'Multi-Algorithm Benchmark') + ' Benchmark Analysis',
                payload: buildCompactAnalysisPayload('BENCHMARK', state.benchmarkResponse)
            };
        }
        if (type === 'SWEEP') {
            if (!state.sweepResponse) {
                showToast('请先运行一次参数敏感性扫描，再生成 AI 论文结论', 'warn');
                return null;
            }
            const rep = state.sweepResponse.report || {};
            return {
                sourceType: 'SWEEP',
                focusMetric: state.sweepMetric || state.sweepResponse.metric || 'completionRate',
                title: (rep.parameterLabel || rep.parameter || 'Parameter Sweep') + ' Sensitivity Analysis',
                payload: buildCompactAnalysisPayload('SWEEP', state.sweepResponse)
            };
        }
        if (type === 'INCENTIVE') {
            if (!state.incentiveResponse) {
                showToast('请先运行一次 IR/IC 博弈激励审计，再生成 AI 论文结论', 'warn');
                return null;
            }
            return {
                sourceType: 'INCENTIVE',
                focusMetric: 'incentiveCompatible',
                title: 'Game-Theoretic Incentive IR/IC Audit',
                payload: buildCompactAnalysisPayload('INCENTIVE', state.incentiveResponse)
            };
        }
        if (type === 'PRIVACY_TRADEOFF') {
            if (!state.privacy.tradeoffResponse) {
                showToast('请先运行 Geo-DP 隐私-效用权衡曲线评测，再生成 AI 论文结论', 'warn');
                return null;
            }
            return {
                sourceType: 'PRIVACY_TRADEOFF',
                focusMetric: 'travelOverheadRatio',
                title: 'Geo-DP Privacy-Utility Tradeoff (' + (state.privacy.tradeoffResponse.algorithm || 'HeteroCollab') + ')',
                payload: buildCompactAnalysisPayload('PRIVACY_TRADEOFF', state.privacy.tradeoffResponse)
            };
        }
        return {
            sourceType: 'LIVE_SNAPSHOT',
            focusMetric: null,
            title: 'CrowdOS Live Runtime Snapshot',
            payload: null
        };
    }

    function renderPaperAnalysisResult(resp) {
        if (!resp || typeof resp !== 'object') return;
        state.analysis.lastResponse = resp;

        const lang = resp.language === 'en' ? 'en' : 'zh';
        setAnalysisLanguage(lang);

        const srcType = String(resp.sourceType || 'LIVE_SNAPSHOT').toUpperCase();
        if ($('paperAnalysisModalTitle')) {
            $('paperAnalysisModalTitle').textContent = '📝 ' + (resp.title || 'AI 论文实验结论解读');
        }
        if ($('paperAnalysisSourceBadge')) {
            $('paperAnalysisSourceBadge').textContent = ANALYSIS_SOURCE_LABELS[srcType] || srcType;
        }
        if ($('paperAnalysisModeBadge')) {
            const usedLlm = Boolean(resp.usedLlm);
            $('paperAnalysisModeBadge').className = 'badge ' + (usedLlm ? 'badge-purple' : 'badge-success');
            $('paperAnalysisModeBadge').textContent = usedLlm
                ? '🧠 LLM 润色 + 统计锚定'
                : '📐 确定性统计引擎 · 零虚构核验';
        }

        if ($('paperAnalysisSummary')) {
            $('paperAnalysisSummary').textContent = resp.executiveSummary || (lang === 'en' ? '(No executive summary returned)' : '（未返回核心摘要）');
        }

        const findingsEl = $('paperAnalysisFindings');
        if (findingsEl) {
            const findings = Array.isArray(resp.keyFindings) ? resp.keyFindings : [];
            if (findings.length === 0) {
                findingsEl.innerHTML = '<li class="muted">' + escapeHtml(lang === 'en' ? 'No structured key findings returned.' : '暂无结构化发现条目。') + '</li>';
            } else {
                findingsEl.innerHTML = findings.map((item) => '<li>' + escapeHtml(item) + '</li>').join('');
            }
        }

        const citeBox = $('paperAnalysisCitations');
        if (citeBox) {
            const papers = Array.isArray(resp.citedPapers) ? resp.citedPapers : [];
            if (papers.length === 0) {
                const emptyNote = lang === 'en'
                    ? 'No @PaperReference algorithms were cited in this experiment — zero fabricated citations generated.'
                    : '本次实验未涉及带 @PaperReference 标注的论文算法，已严格遵守零虚构引用规范（未生成任何虚构参考文献）。';
                citeBox.innerHTML = '<div class="citation-empty-note">✅ ' + escapeHtml(emptyNote) + '</div>';
            } else {
                citeBox.innerHTML = papers.map((p) => {
                    const algo = (p && p.algorithmName) || '';
                    const citeKey = (p && p.citeKey) || '';
                    const venue = (p && p.venue) || '';
                    const year = (p && p.year) ? String(p.year) : '';
                    const title = (p && p.paperTitle) || '';
                    const authors = (p && p.authors) || '';
                    return (
                        '<div class="citation-card">' +
                        '  <div class="citation-card-top">' +
                        (algo ? '<span class="badge badge-info">' + escapeHtml(algo) + '</span>' : '') +
                        (venue ? '<span class="badge badge-purple">' + escapeHtml(venue + (year ? ' ' + year : '')) + '</span>' : '') +
                        (citeKey ? '<span class="badge badge-neutral mono">\\cite{' + escapeHtml(citeKey) + '}</span>' : '') +
                        '  </div>' +
                        (title ? '<div class="citation-title">' + escapeHtml(title) + '</div>' : '') +
                        (authors ? '<div class="citation-authors">' + escapeHtml(authors) + '</div>' : '') +
                        '</div>'
                    );
                }).join('');
            }
        }

        const metricsDetails = $('paperAnalysisMetricsDetails');
        const metricsPre = $('paperAnalysisMetricsPre');
        const hasMetrics = resp.groundedMetrics && typeof resp.groundedMetrics === 'object' && Object.keys(resp.groundedMetrics).length > 0;
        if (metricsDetails) {
            metricsDetails.classList.toggle('hidden', !hasMetrics);
            metricsDetails.open = false;
        }
        if (metricsPre) {
            metricsPre.textContent = hasMetrics ? JSON.stringify(resp.groundedMetrics, null, 2) : '';
        }

        if ($('paperAnalysisLatex')) {
            $('paperAnalysisLatex').textContent = resp.latexDiscussionSnippet || '';
        }
        if ($('paperAnalysisMarkdown')) {
            $('paperAnalysisMarkdown').textContent = resp.markdownReport || '';
        }

        if ($('paperAnalysisLoading')) $('paperAnalysisLoading').classList.add('hidden');
        if ($('paperAnalysisError')) $('paperAnalysisError').classList.add('hidden');
        if ($('paperAnalysisContent')) $('paperAnalysisContent').classList.remove('hidden');
    }

    async function runPaperAnalysis(sourceType, overrideLang, customContext) {
        const ctx = customContext || resolveAnalysisContext(sourceType);
        if (!ctx) return;

        readAgentLlmInputsToState();

        const lang = (overrideLang === 'en' || overrideLang === 'zh') ? overrideLang : (state.analysis.language || 'zh');
        setAnalysisLanguage(lang);
        state.analysis.lastContext = ctx;
        state.analysis.requestSeq += 1;
        const seq = state.analysis.requestSeq;

        openPaperAnalysisModal();

        if ($('paperAnalysisModalTitle')) {
            $('paperAnalysisModalTitle').textContent = '📝 AI 论文实验结论解读';
        }
        if ($('paperAnalysisSourceBadge')) {
            $('paperAnalysisSourceBadge').textContent = ANALYSIS_SOURCE_LABELS[ctx.sourceType] || ctx.sourceType;
        }
        if ($('paperAnalysisError')) {
            $('paperAnalysisError').textContent = '';
            $('paperAnalysisError').classList.add('hidden');
        }
        if ($('paperAnalysisContent')) {
            $('paperAnalysisContent').classList.add('hidden');
        }
        if ($('paperAnalysisLoadingText')) {
            $('paperAnalysisLoadingText').textContent = lang === 'en'
                ? 'Analyzing grounded experiment metrics and drafting English academic conclusion...'
                : '正在基于实验数据进行统计锚定并生成中文论文结论与 LaTeX 讨论片段...';
        }
        if ($('paperAnalysisLoading')) {
            $('paperAnalysisLoading').classList.remove('hidden');
        }

        const body = attachSessionLlmFields({
            sourceType: ctx.sourceType,
            language: lang
        });
        if (ctx.focusMetric) body.focusMetric = ctx.focusMetric;
        if (ctx.title) body.title = ctx.title;
        if (ctx.payload) body.payload = ctx.payload;

        try {
            const resp = await apiFetch('/api/v1/agent/analyze-experiment', {
                method: 'POST',
                body: body
            });
            if (seq !== state.analysis.requestSeq) {
                return;
            }
            renderPaperAnalysisResult(resp);
            showToast(lang === 'en' ? 'English paper conclusion ready' : '论文实验结论与 LaTeX 讨论片段已生成', 'success');
        } catch (err) {
            if (seq !== state.analysis.requestSeq) {
                return;
            }
            if ($('paperAnalysisLoading')) $('paperAnalysisLoading').classList.add('hidden');
            if ($('paperAnalysisError')) {
                $('paperAnalysisError').textContent = '生成实验结论失败：' + err.message;
                $('paperAnalysisError').classList.remove('hidden');
            }
            showToast('AI 解读实验结论失败: ' + err.message, 'error');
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
            loadTrajectories();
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
            if (e.key === 'Escape') {
                const anaModal = $('paperAnalysisModalBackdrop');
                if (anaModal && !anaModal.classList.contains('hidden')) {
                    closePaperAnalysisModal();
                    return;
                }
                closeHelpModal();
                closePrivacyTradeoffModal();
                closeQrJoinModal();
                closeMediaLightbox();
                if (state.auth.authenticated) {
                    closeAuthLockModal();
                }
            }
        });

        // Offline LAN QR Join Modal
        if ($('btnOpenQrJoin')) {
            $('btnOpenQrJoin').addEventListener('click', openQrJoinModal);
        }
        if ($('btnCloseQrJoin')) {
            $('btnCloseQrJoin').addEventListener('click', closeQrJoinModal);
        }
        if ($('btnQrJoinDone')) {
            $('btnQrJoinDone').addEventListener('click', closeQrJoinModal);
        }
        if ($('qrJoinModalBackdrop')) {
            $('qrJoinModalBackdrop').addEventListener('click', (e) => {
                if (e.target === $('qrJoinModalBackdrop')) closeQrJoinModal();
            });
        }
        if ($('qrLanSelect')) {
            $('qrLanSelect').addEventListener('change', (e) => {
                if ($('qrCustomUrlInput') && e.target.value) {
                    $('qrCustomUrlInput').value = e.target.value;
                }
                renderQrPreview();
            });
        }
        if ($('qrCustomUrlInput')) {
            $('qrCustomUrlInput').addEventListener('input', renderQrPreview);
        }
        if ($('chkQrIncludePasscode')) {
            $('chkQrIncludePasscode').addEventListener('change', renderQrPreview);
        }
        if ($('btnCopyQrUrl')) {
            $('btnCopyQrUrl').addEventListener('click', () => {
                copyTextToClipboard(state.qrCurrentUrl, '已复制手机扫码接入链接到剪贴板');
            });
        }
        if ($('btnDownloadQrSvg')) {
            $('btnDownloadQrSvg').addEventListener('click', () => {
                downloadTextFile(state.qrCurrentSvg, 'crowdos-worker-join-qr.svg', 'image/svg+xml;charset=utf-8');
            });
        }
        if ($('btnRefreshQrNet')) {
            $('btnRefreshQrNet').addEventListener('click', loadNetworkInfoForQr);
        }

        // Multimodal Media Photo Lightbox Modal
        if ($('btnCloseLightbox')) {
            $('btnCloseLightbox').addEventListener('click', closeMediaLightbox);
        }
        if ($('btnLightboxDone')) {
            $('btnLightboxDone').addEventListener('click', closeMediaLightbox);
        }
        if ($('mediaLightboxBackdrop')) {
            $('mediaLightboxBackdrop').addEventListener('click', (e) => {
                if (e.target === $('mediaLightboxBackdrop')) closeMediaLightbox();
            });
        }

        // Field Passcode Auth Lock Modal & Topbar Status Button
        if ($('btnAuthLockStatus')) {
            $('btnAuthLockStatus').addEventListener('click', () => {
                openAuthLockModal('');
            });
        }
        if ($('btnAuthLockCancel')) {
            $('btnAuthLockCancel').addEventListener('click', () => {
                if (state.auth.authenticated) {
                    closeAuthLockModal();
                }
            });
        }
        if ($('authLockModalBackdrop')) {
            $('authLockModalBackdrop').addEventListener('click', (e) => {
                if (e.target === $('authLockModalBackdrop') && state.auth.authenticated) {
                    closeAuthLockModal();
                }
            });
        }
        if ($('authLockForm')) {
            $('authLockForm').addEventListener('submit', async (e) => {
                e.preventDefault();
                const input = $('authPasscodeInput');
                const btn = $('btnAuthUnlock');
                const errBox = $('authLockError');
                const candidate = (input && input.value ? input.value : '').trim();
                if (!candidate) {
                    if (errBox) {
                        errBox.textContent = '请输入访问口令';
                        errBox.classList.remove('hidden');
                    }
                    return;
                }
                if (btn) btn.disabled = true;
                try {
                    const auth = await checkAuthStatus(candidate);
                    if (auth.authenticated || !auth.enabled) {
                        closeAuthLockModal();
                        showToast('外场口令验证通过，已解锁控制台', 'success');
                        await loadInitialData();
                    } else if (errBox) {
                        errBox.textContent = '口令不正确，请向实验组织者确认后重试。';
                        errBox.classList.remove('hidden');
                    }
                } finally {
                    if (btn) btn.disabled = false;
                }
            });
        }

        // Geo-DP Interactive Toolbar & Tradeoff Modal
        if ($('chkPrivacyEnabled')) {
            $('chkPrivacyEnabled').addEventListener('change', (e) => {
                updatePrivacyConfig(e.target.checked, state.privacy.epsilon, true);
            });
        }
        if ($('privacyEpsilonSlider')) {
            $('privacyEpsilonSlider').addEventListener('input', (e) => {
                const eps = Math.max(0.05, Math.min(5.0, Number(e.target.value || 0.5)));
                state.privacy.epsilon = eps;
                state.privacy.expectedPerturbationDistance = 2.0 / eps;
                renderPrivacyToolbarUi();
                schedulePrivacyEpsilonSave();
            });
            $('privacyEpsilonSlider').addEventListener('change', (e) => {
                if (state.privacy.debounceTimer) {
                    clearTimeout(state.privacy.debounceTimer);
                    state.privacy.debounceTimer = null;
                }
                const eps = Math.max(0.05, Math.min(5.0, Number(e.target.value || 0.5)));
                state.privacy.epsilon = eps;
                updatePrivacyConfig(state.privacy.enabled, eps, false);
            });
        }
        if ($('privacyViewMode')) {
            $('privacyViewMode').addEventListener('change', (e) => {
                state.privacy.viewMode = e.target.value || 'both';
                renderCanvas();
                if (state.viewMode === 'map' && state.leaflet.loaded) {
                    renderLeafletMarkers();
                }
            });
        }
        if ($('btnRunPrivacyTradeoff')) {
            $('btnRunPrivacyTradeoff').addEventListener('click', runPrivacyTradeoff);
        }
        if ($('btnRerunPrivacyTradeoff')) {
            $('btnRerunPrivacyTradeoff').addEventListener('click', runPrivacyTradeoff);
        }
        if ($('btnClosePrivacyTradeoff')) {
            $('btnClosePrivacyTradeoff').addEventListener('click', closePrivacyTradeoffModal);
        }
        if ($('btnPrivacyTradeoffDone')) {
            $('btnPrivacyTradeoffDone').addEventListener('click', closePrivacyTradeoffModal);
        }
        if ($('privacyTradeoffModalBackdrop')) {
            $('privacyTradeoffModalBackdrop').addEventListener('click', (e) => {
                if (e.target === $('privacyTradeoffModalBackdrop')) closePrivacyTradeoffModal();
            });
        }
        if ($('btnDownloadTradeoffSvg')) {
            $('btnDownloadTradeoffSvg').addEventListener('click', () => {
                const resp = state.privacy.tradeoffResponse;
                const svgStr = (resp && resp.svg) || buildFallbackTradeoffSvg((resp && resp.points) || []);
                downloadTextFile(
                    svgStr,
                    'crowdos-geodp-tradeoff-' + sanitizeFilenamePart(resp && resp.algorithm) + '.svg',
                    'image/svg+xml;charset=utf-8'
                );
            });
        }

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
                if (isBuiltInDataset(preset)) {
                    await loadBuiltInDatasetToCanvas(preset);
                    return;
                }
                const snap = await apiFetch('/api/v1/hybrid/preset', {
                    method: 'POST',
                    body: { preset: preset, seed: 42, clearExisting: true }
                });
                applySnapshot(snap);
                loadTrajectories();
                showToast('已加载预设场景 ' + preset + '（任务 ' + state.snapshot.tasks.length + ' · 工人 ' + state.snapshot.participants.length + '）', 'success');
            } catch (err) {
                showToast('加载场景失败: ' + err.message, 'error');
            }
        });

        $('btnSpawnVirtual').addEventListener('click', async () => {
            const nodeType = ($('spawnNodeTypeSelect') && $('spawnNodeTypeSelect').value) || 'MIXED';
            try {
                const created = await apiFetch('/api/v1/hybrid/spawn', {
                    method: 'POST',
                    body: { count: 5, maliciousRatio: 0.15, minReliability: 0.7, maxReliability: 0.98, nodeType: nodeType }
                });
                showToast('已注入 ' + (Array.isArray(created) ? created.length : 5) + ' 名虚拟工人 (' + nodeType + ')', 'success');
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
                state.trajectories = [];
                state.mediaIndex.clear();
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

        const rerenderSpatial = () => {
            renderCanvas();
            if (state.viewMode === 'map' && state.leaflet.loaded) {
                renderLeafletMarkers();
            }
        };
        $('chkLayerRadius').addEventListener('change', (e) => { state.canvas.showRadius = e.target.checked; rerenderSpatial(); });
        if ($('chkLayerSensingRange')) {
            $('chkLayerSensingRange').addEventListener('change', (e) => {
                state.canvas.showSensingRange = e.target.checked;
                rerenderSpatial();
            });
        }
        $('chkLayerDag').addEventListener('change', (e) => { state.canvas.showDag = e.target.checked; rerenderSpatial(); });
        $('chkLayerEdges').addEventListener('change', (e) => { state.canvas.showEdges = e.target.checked; rerenderSpatial(); });
        if ($('chkLayerTrajectories')) {
            $('chkLayerTrajectories').addEventListener('change', (e) => {
                state.canvas.showTrajectories = e.target.checked;
                rerenderSpatial();
                if (e.target.checked && state.trajectories.length === 0) {
                    loadTrajectories();
                }
            });
        }
        if ($('chkLayerHeatmap')) {
            $('chkLayerHeatmap').addEventListener('change', (e) => {
                state.canvas.showHeatmap = e.target.checked;
                rerenderSpatial();
                if (e.target.checked && state.trajectories.length === 0) {
                    loadTrajectories();
                }
            });
        }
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
            const allowedNodeTypes = Array.from(document.querySelectorAll('#taskAllowedNodeTypes .js-task-node-type:checked')).map((el) => el.value);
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
            if (allowedNodeTypes.length > 0) {
                body.allowedNodeTypes = allowedNodeTypes;
            }
            const minBattery = parseOptionalNumber($('taskMinBattery') && $('taskMinBattery').value);
            const minSpeed = parseOptionalNumber($('taskMinSpeed') && $('taskMinSpeed').value);
            const minSensing = parseOptionalNumber($('taskMinSensingRadius') && $('taskMinSensingRadius').value);
            const minPayload = parseOptionalNumber($('taskMinPayload') && $('taskMinPayload').value);
            const reqRange = parseOptionalNumber($('taskRequiredRange') && $('taskRequiredRange').value);
            if (minBattery != null) body.minBatteryLevel = minBattery;
            if (minSpeed != null) body.minSpeed = minSpeed;
            if (minSensing != null) body.minSensingRadius = minSensing;
            if (minPayload != null) body.minPayloadCapacity = minPayload;
            if (reqRange != null) body.requiredRange = reqRange;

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
            const mediaBtn = e.target.closest('.js-open-media');
            if (mediaBtn) {
                openMediaLightbox(mediaBtn.dataset.mediaKey);
                return;
            }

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

        // Register Worker Form (with Heterogeneous NodeType Defaults)
        if ($('workerNodeType')) {
            const syncWorkerPlaceholders = () => {
                const d = getNodeTypeMeta($('workerNodeType').value).defaults;
                if ($('workerMaxRange')) $('workerMaxRange').placeholder = '默认 ' + d.maxRange;
                if ($('workerSpeed')) $('workerSpeed').placeholder = '默认 ' + d.speed;
                if ($('workerSensingRadius')) $('workerSensingRadius').placeholder = '默认 ' + d.sensingRadius;
                if ($('workerEnergyPerDist')) $('workerEnergyPerDist').placeholder = '默认 ' + d.energyPerDistance.toFixed(2);
                if ($('workerPayloadCapacity')) $('workerPayloadCapacity').placeholder = '默认 ' + d.payloadCapacity.toFixed(1);
            };
            $('workerNodeType').addEventListener('change', syncWorkerPlaceholders);
            syncWorkerPlaceholders();
        }

        $('registerWorkerForm').addEventListener('submit', async (e) => {
            e.preventDefault();
            const body = {
                name: $('workerName').value.trim(),
                kind: $('workerKind').value,
                nodeType: ($('workerNodeType') && $('workerNodeType').value) || 'HUMAN',
                x: Number($('workerX').value),
                y: Number($('workerY').value),
                reliability: Number($('workerRel').value),
                bidCost: Number($('workerBid').value),
                skills: parseCsvList($('workerSkills').value),
                malicious: $('workerMalicious').checked
            };
            const batteryVal = parseOptionalNumber($('workerBattery') && $('workerBattery').value);
            const maxRangeVal = parseOptionalNumber($('workerMaxRange') && $('workerMaxRange').value);
            const speedVal = parseOptionalNumber($('workerSpeed') && $('workerSpeed').value);
            const sensingVal = parseOptionalNumber($('workerSensingRadius') && $('workerSensingRadius').value);
            const epdVal = parseOptionalNumber($('workerEnergyPerDist') && $('workerEnergyPerDist').value);
            const payloadVal = parseOptionalNumber($('workerPayloadCapacity') && $('workerPayloadCapacity').value);
            if (batteryVal != null) body.batteryLevel = batteryVal;
            if (maxRangeVal != null) body.maxRange = maxRangeVal;
            if (speedVal != null) body.speed = speedVal;
            if (sensingVal != null) body.sensingRadius = sensingVal;
            if (epdVal != null) body.energyPerDistance = epdVal;
            if (payloadVal != null) body.payloadCapacity = payloadVal;

            try {
                const created = await apiFetch('/api/v1/participants', { method: 'POST', body: body });
                showToast('已注册工人 ' + (created.name || created.id) + ' (' + normalizeNodeType(created.nodeType) + ')', 'success');
                $('workerName').value = '';
                await refreshSnapshot();
            } catch (err) {
                showToast('注册工人失败: ' + err.message, 'error');
            }
        });

        // Worker filters, nodeType filters, recharge & status toggle
        $('workerFilterPills').addEventListener('click', (e) => {
            const pill = e.target.closest('.filter-pill');
            if (!pill) return;
            state.workerFilter = pill.dataset.filter;
            $('workerFilterPills').querySelectorAll('.filter-pill').forEach((p) => p.classList.toggle('active', p === pill));
            renderWorkersAndLeaderboard();
        });

        if ($('workerNodeTypeFilterPills')) {
            $('workerNodeTypeFilterPills').addEventListener('click', (e) => {
                const pill = e.target.closest('.filter-pill');
                if (!pill) return;
                state.workerNodeTypeFilter = pill.dataset.nodetype || 'ALL';
                $('workerNodeTypeFilterPills').querySelectorAll('.filter-pill').forEach((p) => p.classList.toggle('active', p === pill));
                renderWorkersAndLeaderboard();
            });
        }

        $('workerListContainer').addEventListener('click', async (e) => {
            const rechargeBtn = e.target.closest('.js-recharge-worker');
            if (rechargeBtn) {
                const id = rechargeBtn.dataset.id;
                rechargeBtn.disabled = true;
                try {
                    const updated = await apiFetch('/api/v1/participants/' + encodeURIComponent(id) + '/recharge', {
                        method: 'POST',
                        body: { targetBattery: 100.0 }
                    });
                    showToast('⚡ 已为 ' + (updated.name || id) + ' 充电至 ' + fmtNum(updated.batteryLevel != null ? updated.batteryLevel : 100, 0) + '%', 'success');
                    await refreshSnapshot();
                } catch (err) {
                    showToast('充电失败: ' + err.message, 'error');
                } finally {
                    rechargeBtn.disabled = false;
                }
                return;
            }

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

        if ($('eventStreamList')) {
            $('eventStreamList').addEventListener('click', (e) => {
                const mediaBtn = e.target.closest('.js-open-media');
                if (mediaBtn) {
                    openMediaLightbox(mediaBtn.dataset.mediaKey);
                }
            });
        }

        // Research Lab Sub-Mode Switch
        if ($('btnResearchModeBench')) {
            $('btnResearchModeBench').addEventListener('click', () => switchResearchMode('benchmark'));
        }
        if ($('btnResearchModeSweep')) {
            $('btnResearchModeSweep').addEventListener('click', () => switchResearchMode('sweep'));
        }
        if ($('btnResearchModeIncentive')) {
            $('btnResearchModeIncentive').addEventListener('click', () => switchResearchMode('incentive'));
        }

        // Mode 3: Game-Theoretic Incentive Audit Form
        if ($('incentiveForm')) {
            $('incentiveForm').addEventListener('submit', async (e) => {
                e.preventDefault();
                const btn = $('btnRunIncentiveAudit');
                const origHtml = btn ? btn.innerHTML : '';
                if (btn) {
                    btn.disabled = true;
                    btn.textContent = '⏳ 正在执行 IR/IC 博弈偏离审计...';
                }
                const source = ($('incentiveSourceSelect') && $('incentiveSourceSelect').value) || 'current';
                const body = {
                    budgetLimit: Number(($('incentiveBudgetInput') && $('incentiveBudgetInput').value) || 60.0),
                    useCurrentParticipants: source === 'current',
                    seed: Number(($('incentiveSeed') && $('incentiveSeed').value) || 42),
                    participantCount: Number(($('incentiveParticipantCount') && $('incentiveParticipantCount').value) || 12)
                };
                try {
                    const resp = await apiFetch('/api/v1/incentives/evaluate', { method: 'POST', body: body });
                    state.incentiveResponse = resp;
                    renderIncentiveResults();
                    showToast('IR/IC 博弈激励审计完成：共评估 ' + ((resp.mechanisms && resp.mechanisms.length) || 0) + ' 种机制', 'success');
                } catch (err) {
                    showToast('运行博弈激励审计失败: ' + err.message, 'error');
                } finally {
                    if (btn) {
                        btn.disabled = false;
                        btn.innerHTML = origHtml;
                    }
                }
            });
        }
        if ($('btnIncentiveDownloadSvg')) {
            $('btnIncentiveDownloadSvg').addEventListener('click', () => {
                const resp = state.incentiveResponse;
                const svgStr = (resp && resp.svg) || buildFallbackIncentiveSvg((resp && resp.mechanisms) || []);
                downloadTextFile(
                    svgStr,
                    'crowdos-incentive-audit-B' + sanitizeFilenamePart(resp && resp.budgetLimit) + '.svg',
                    'image/svg+xml;charset=utf-8'
                );
            });
        }

        // Real-World Dataset Custom Import Drawer
        if ($('importFileInput')) {
            $('importFileInput').addEventListener('change', (e) => {
                const file = e.target.files && e.target.files[0];
                if (!file) {
                    if ($('importFileMeta')) $('importFileMeta').textContent = '未选择文件';
                    return;
                }
                const lower = file.name.toLowerCase();
                if ($('importFormat')) {
                    if (lower.endsWith('.plt')) {
                        $('importFormat').value = 'GEOLIFE';
                    } else if (lower.endsWith('.tsv') || lower.includes('foursquare') || lower.includes('gowalla')) {
                        $('importFormat').value = 'FOURSQUARE';
                    } else if (lower.includes('taxi') || lower.includes('rome') || lower.includes('didi')) {
                        $('importFormat').value = 'TAXI';
                    }
                }
                if ($('importScenarioName') && !$('importScenarioName').value.trim()) {
                    $('importScenarioName').value = file.name.replace(/\.[^.]+$/, '');
                }
                const reader = new FileReader();
                reader.onload = () => {
                    const text = typeof reader.result === 'string' ? reader.result : '';
                    if ($('importRawContent')) {
                        $('importRawContent').value = text;
                    }
                    const lineCount = text ? text.split(/\r?\n/).length : 0;
                    if ($('importFileMeta')) {
                        $('importFileMeta').textContent = file.name + ' (' + (file.size / 1024).toFixed(1) + ' KB · ' + lineCount + ' 行)';
                    }
                };
                reader.onerror = () => {
                    showToast('读取本地文件失败，请确认文件为 UTF-8 文本格式', 'error');
                };
                reader.readAsText(file, 'UTF-8');
            });
        }

        if ($('btnClearImport')) {
            $('btnClearImport').addEventListener('click', () => {
                if ($('importRawContent')) $('importRawContent').value = '';
                if ($('importFileInput')) $('importFileInput').value = '';
                if ($('importScenarioName')) $('importScenarioName').value = '';
                if ($('importFileMeta')) $('importFileMeta').textContent = '未选择文件';
                if ($('importResultBanner')) $('importResultBanner').classList.add('hidden');
            });
        }

        if ($('datasetImportForm')) {
            $('datasetImportForm').addEventListener('click', async (e) => {
                const sampleBtn = e.target.closest('.js-quick-sample');
                if (!sampleBtn) return;
                const sampleId = sampleBtn.dataset.sample;
                sampleBtn.disabled = true;
                try {
                    await loadBuiltInDatasetToCanvas(sampleId);
                } catch (err) {
                    showToast('加载内置样本失败: ' + err.message, 'error');
                } finally {
                    sampleBtn.disabled = false;
                }
            });

            $('datasetImportForm').addEventListener('submit', async (e) => {
                e.preventDefault();
                const rawContent = ($('importRawContent') ? $('importRawContent').value : '').trim();
                if (!rawContent) {
                    showToast('请先选择本地文件或粘贴真实数据集原始文本', 'warn');
                    return;
                }
                const btn = $('btnImportDataset');
                const origText = btn ? btn.textContent : '';
                if (btn) {
                    btn.disabled = true;
                    btn.textContent = '⏳ 正在解析并导入...';
                }
                const body = {
                    format: $('importFormat') ? $('importFormat').value : 'GEOLIFE',
                    rawContent: rawContent,
                    scenarioName: ($('importScenarioName') && $('importScenarioName').value.trim()) || undefined,
                    maxParticipants: Number(($('importMaxParticipants') && $('importMaxParticipants').value) || 25),
                    maxTasks: Number(($('importMaxTasks') && $('importMaxTasks').value) || 15),
                    timeSlots: Number(($('importTimeSlots') && $('importTimeSlots').value) || 3),
                    taskRadius: Number(($('importTaskRadius') && $('importTaskRadius').value) || 22),
                    seed: Number(($('importSeed') && $('importSeed').value) || 42),
                    loadToCanvas: true,
                    clearExisting: true
                };
                try {
                    const resp = await apiFetch('/api/v1/datasets/import', { method: 'POST', body: body });
                    if (resp && resp.snapshot) {
                        applySnapshot(resp.snapshot);
                    } else {
                        await refreshSnapshot();
                    }
                    const sc = resp && resp.scenario;
                    const pCount = sc && Array.isArray(sc.participants) ? sc.participants.length : state.snapshot.participants.length;
                    const tCount = sc && Array.isArray(sc.tasks) ? sc.tasks.length : state.snapshot.tasks.length;
                    const slots = sc && sc.timeSlots ? sc.timeSlots : body.timeSlots;
                    const label = (sc && sc.name) || (resp && resp.datasetId) || body.format;
                    if ($('importResultBanner')) {
                        $('importResultBanner').textContent = '已导入 [' + (resp.format || body.format) + '] ' + label + '：' + pCount + ' 工人 / ' + tCount + ' 任务 / ' + slots + ' 时间片，并加载至左侧地图！';
                        $('importResultBanner').classList.remove('hidden');
                    }
                    showToast('自定义真实数据导入成功：' + pCount + ' 工人 / ' + tCount + ' 任务', 'success');
                } catch (err) {
                    showToast('导入真实数据失败: ' + err.message, 'error');
                } finally {
                    if (btn) {
                        btn.disabled = false;
                        btn.textContent = origText;
                    }
                }
            });
        }

        // Benchmark Lab controls (Mode 1)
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
            if (state.selectedBenchAlgos.size === 0) {
                showToast('请至少选择一个参评算法', 'warn');
                return;
            }
            const runBtn = $('btnRunBenchmark');
            runBtn.disabled = true;
            const origHtml = runBtn.innerHTML;
            const seedCount = Number(($('benchSeedCount') && $('benchSeedCount').value) || 1);
            runBtn.textContent = seedCount > 1
                ? ('⏳ 正在运行 ' + seedCount + ' 种子多算法评测...')
                : '⏳ 正在运行多算法评测...';

            const useCanvas = $('benchUseCanvas').checked;
            const selectedSource = $('benchPreset').value;
            const body = {
                algorithms: Array.from(state.selectedBenchAlgos),
                useCurrentCanvas: useCanvas,
                seed: Number($('benchSeed').value || 42),
                seedCount: seedCount,
                timeSlots: Number($('benchTimeSlots').value || 1),
                enableReliability: $('benchEnableReliability').checked,
                enableNoise: $('benchEnableNoise').checked,
                metric: state.benchMetric
            };
            if (!useCanvas && isBuiltInDataset(selectedSource)) {
                body.dataset = selectedSource;
            } else {
                body.preset = selectedSource;
            }

            try {
                const resp = await apiFetch('/api/v1/benchmark/run', { method: 'POST', body: body });
                state.benchmarkResponse = resp;
                state.benchmarkSvgMetric = state.benchMetric;
                renderBenchmarkResults();
                const algoCnt = (resp.aggregatedResults && resp.aggregatedResults.length) || (resp.results && resp.results.length) || 0;
                showToast('多算法横评完成：共评测 ' + algoCnt + ' 个算法' + (seedCount > 1 ? (' (' + seedCount + ' 种子 Mean ± SD)') : ''), 'success');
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

        if ($('benchChartViewToggle')) {
            $('benchChartViewToggle').addEventListener('click', (e) => {
                const btn = e.target.closest('.filter-pill');
                if (!btn) return;
                state.benchChartView = btn.dataset.view === 'pubsvg' ? 'pubsvg' : 'interactive';
                $('benchChartViewToggle').querySelectorAll('.filter-pill').forEach((p) => p.classList.toggle('active', p === btn));
                renderBenchmarkSvgChart();
            });
        }

        $('btnCopyMarkdown').addEventListener('click', () => {
            copyTextToClipboard(state.benchmarkResponse && state.benchmarkResponse.markdown, '已复制 Markdown 对比表格到剪贴板');
        });

        $('btnDownloadCsv').addEventListener('click', () => {
            const resp = state.benchmarkResponse;
            downloadTextFile(
                resp && resp.csv,
                'crowdos-benchmark-' + sanitizeFilenamePart(resp && resp.scenarioName) + '.csv',
                'text/csv;charset=utf-8'
            );
        });

        if ($('btnCopyLatex')) {
            $('btnCopyLatex').addEventListener('click', () => {
                copyTextToClipboard(state.benchmarkResponse && state.benchmarkResponse.latex, '已复制 LaTeX 三线表 (booktabs) 到剪贴板');
            });
        }

        if ($('btnCopyBibtex')) {
            $('btnCopyBibtex').addEventListener('click', () => {
                copyTextToClipboard(state.benchmarkResponse && state.benchmarkResponse.bibtex, '已复制已核验 BibTeX 参考文献到剪贴板');
            });
        }

        if ($('btnDownloadBenchSvg')) {
            $('btnDownloadBenchSvg').addEventListener('click', () => {
                const resp = state.benchmarkResponse;
                downloadTextFile(
                    resp && resp.svg,
                    'crowdos-benchmark-' + sanitizeFilenamePart(resp && resp.scenarioName) + '-' + sanitizeFilenamePart(state.benchmarkSvgMetric) + '.svg',
                    'image/svg+xml;charset=utf-8'
                );
            });
        }

        // Parameter Sensitivity Sweep controls (Mode 2)
        if ($('sweepParamSelect')) {
            $('sweepParamSelect').addEventListener('change', (e) => {
                syncSweepParamUi(e.target.value, true);
            });
            syncSweepParamUi($('sweepParamSelect').value, false);
        }

        if ($('sweepUseCanvas')) {
            $('sweepUseCanvas').addEventListener('change', (e) => {
                if ($('sweepBaseSource')) {
                    $('sweepBaseSource').disabled = e.target.checked;
                }
            });
        }

        if ($('sweepAlgoChips')) {
            $('sweepAlgoChips').addEventListener('click', (e) => {
                const btn = e.target.closest('.chip-toggle');
                if (!btn) return;
                const name = btn.dataset.algo;
                if (state.selectedSweepAlgos.has(name)) {
                    state.selectedSweepAlgos.delete(name);
                } else {
                    state.selectedSweepAlgos.add(name);
                }
                renderSweepAlgoChips();
            });
        }

        if ($('btnSweepSelDefault')) {
            $('btnSweepSelDefault').addEventListener('click', () => {
                resetDefaultSweepAlgos();
                renderSweepAlgoChips();
            });
        }

        if ($('btnSweepSelAll')) {
            $('btnSweepSelAll').addEventListener('click', () => {
                state.algorithms.forEach((a) => state.selectedSweepAlgos.add(a.name));
                renderSweepAlgoChips();
            });
        }

        if ($('btnSweepSelPapers')) {
            $('btnSweepSelPapers').addEventListener('click', () => {
                state.selectedSweepAlgos.clear();
                state.algorithms.filter((a) => a.hasPaperReference).forEach((a) => state.selectedSweepAlgos.add(a.name));
                renderSweepAlgoChips();
            });
        }

        if ($('btnSweepSelNone')) {
            $('btnSweepSelNone').addEventListener('click', () => {
                state.selectedSweepAlgos.clear();
                renderSweepAlgoChips();
            });
        }

        if ($('sweepForm')) {
            $('sweepForm').addEventListener('submit', async (e) => {
                e.preventDefault();
                if (state.selectedSweepAlgos.size === 0) {
                    showToast('请至少选择一个对比算法', 'warn');
                    return;
                }
                const values = parseSweepValues($('sweepValuesInput') ? $('sweepValuesInput').value : '');
                if (values.length < 2) {
                    showToast('请至少输入 2 个用逗号分隔的扫描数值（例如：10, 20, 30, 40）', 'warn');
                    return;
                }

                const runBtn = $('btnRunSweep');
                const origHtml = runBtn ? runBtn.innerHTML : '';
                const seedsPerPoint = Number(($('sweepSeedsPerPoint') && $('sweepSeedsPerPoint').value) || 3);
                if (runBtn) {
                    runBtn.disabled = true;
                    runBtn.textContent = '⏳ 正在运行参数敏感性扫描 (' + values.length + '点 × ' + seedsPerPoint + '种子)...';
                }

                const useCanvas = Boolean($('sweepUseCanvas') && $('sweepUseCanvas').checked);
                const baseSource = $('sweepBaseSource') ? $('sweepBaseSource').value : 'CAMPUS_MCS';
                const param = $('sweepParamSelect') ? $('sweepParamSelect').value : 'PARTICIPANT_COUNT';
                const body = {
                    parameter: param,
                    values: values,
                    algorithms: Array.from(state.selectedSweepAlgos),
                    useCurrentCanvas: useCanvas,
                    seed: Number(($('sweepSeed') && $('sweepSeed').value) || 42),
                    seedsPerPoint: seedsPerPoint,
                    timeSlots: Number(($('sweepTimeSlots') && $('sweepTimeSlots').value) || 1),
                    enableReliability: Boolean($('sweepEnableReliability') && $('sweepEnableReliability').checked),
                    enableNoise: Boolean($('sweepEnableNoise') && $('sweepEnableNoise').checked),
                    metric: state.sweepMetric
                };
                if (!useCanvas && isBuiltInDataset(baseSource)) {
                    body.dataset = baseSource;
                } else {
                    body.preset = baseSource;
                }

                try {
                    const resp = await apiFetch('/api/v1/experiments/sweep', { method: 'POST', body: body });
                    state.sweepResponse = resp;
                    if (resp && resp.metric && BENCHMARK_METRICS[resp.metric]) {
                        state.sweepMetric = resp.metric;
                        if ($('sweepMetricSwitcher')) {
                            $('sweepMetricSwitcher').querySelectorAll('.filter-pill').forEach((p) => {
                                p.classList.toggle('active', p.dataset.metric === state.sweepMetric);
                            });
                        }
                    }
                    renderSweepResults();
                    showToast('参数敏感性扫描完成：' + values.length + ' 个扫描点 × ' + seedsPerPoint + ' 种子', 'success');
                } catch (err) {
                    showToast('参数敏感性扫描失败: ' + err.message, 'error');
                } finally {
                    if (runBtn) {
                        runBtn.disabled = false;
                        runBtn.innerHTML = origHtml;
                    }
                }
            });
        }

        if ($('sweepMetricSwitcher')) {
            $('sweepMetricSwitcher').addEventListener('click', (e) => {
                const btn = e.target.closest('.filter-pill');
                if (!btn) return;
                state.sweepMetric = btn.dataset.metric;
                $('sweepMetricSwitcher').querySelectorAll('.filter-pill').forEach((p) => p.classList.toggle('active', p === btn));
                renderSweepSvgChart();
                renderSweepTable();
            });
        }

        if ($('btnSweepCopyMarkdown')) {
            $('btnSweepCopyMarkdown').addEventListener('click', () => {
                copyTextToClipboard(state.sweepResponse && state.sweepResponse.markdown, '已复制参数扫描 Markdown 报告到剪贴板');
            });
        }

        if ($('btnSweepDownloadCsv')) {
            $('btnSweepDownloadCsv').addEventListener('click', () => {
                const resp = state.sweepResponse;
                const param = (resp && resp.report && resp.report.parameter) || 'sweep';
                downloadTextFile(
                    resp && resp.csv,
                    'crowdos-sweep-' + sanitizeFilenamePart(param) + '.csv',
                    'text/csv;charset=utf-8'
                );
            });
        }

        if ($('btnSweepCopyLatex')) {
            $('btnSweepCopyLatex').addEventListener('click', () => {
                const resp = state.sweepResponse;
                const latexMap = resp && resp.latexByMetric && typeof resp.latexByMetric === 'object' ? resp.latexByMetric : null;
                const latex = (latexMap && latexMap[state.sweepMetric]) || (resp && resp.latex);
                copyTextToClipboard(latex, '已复制参数扫描 LaTeX 三线表到剪贴板');
            });
        }

        if ($('btnSweepCopyBibtex')) {
            $('btnSweepCopyBibtex').addEventListener('click', () => {
                copyTextToClipboard(state.sweepResponse && state.sweepResponse.bibtex, '已复制已核验 BibTeX 参考文献到剪贴板');
            });
        }

        if ($('btnSweepDownloadSvg')) {
            $('btnSweepDownloadSvg').addEventListener('click', () => {
                const resp = state.sweepResponse;
                const svgMap = resp && resp.svgByMetric && typeof resp.svgByMetric === 'object' ? resp.svgByMetric : null;
                const svgStr = (svgMap && svgMap[state.sweepMetric]) || (resp && resp.svg);
                const param = (resp && resp.report && resp.report.parameter) || 'sweep';
                downloadTextFile(
                    svgStr,
                    'crowdos-sweep-' + sanitizeFilenamePart(param) + '-' + sanitizeFilenamePart(state.sweepMetric) + '.svg',
                    'image/svg+xml;charset=utf-8'
                );
            });
        }

        // AI Agent controls (Multi-Step Tool-Calling & Session LLM Config)
        ['agentLlmBaseUrl', 'agentLlmApiKey', 'agentLlmModel', 'agentMaxSteps', 'agentLangSelect'].forEach((fieldId) => {
            const el = $(fieldId);
            if (!el) return;
            el.addEventListener('input', readAgentLlmInputsToState);
            el.addEventListener('change', readAgentLlmInputsToState);
        });

        if ($('agentMaxSteps')) {
            $('agentMaxSteps').addEventListener('change', () => {
                const clamped = clampAgentMaxSteps($('agentMaxSteps').value);
                $('agentMaxSteps').value = String(clamped);
                readAgentLlmInputsToState();
            });
        }

        if ($('btnClearAgentLlm')) {
            $('btnClearAgentLlm').addEventListener('click', clearAgentLlmSession);
        }

        if ($('btnAnalyzeLiveSnapshot')) {
            $('btnAnalyzeLiveSnapshot').addEventListener('click', () => {
                runPaperAnalysis('LIVE_SNAPSHOT');
            });
        }

        $('agentQuickPrompts').addEventListener('click', (e) => {
            const chip = e.target.closest('.prompt-chip');
            if (!chip || chip.id === 'btnAnalyzeLiveSnapshot' || !chip.dataset.prompt) return;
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
            state.agentInlineAnalyses.clear();
        });

        $('chatTimeline').addEventListener('click', (e) => {
            const algoBtn = e.target.closest('.js-apply-rec-algo');
            if (algoBtn) {
                switchActiveAlgorithm(algoBtn.dataset.algo);
                return;
            }
            const anaBtn = e.target.closest('.js-open-inline-analysis');
            if (anaBtn) {
                const cached = state.agentInlineAnalyses.get(anaBtn.dataset.analysisKey);
                if (cached) {
                    const srcType = String(cached.sourceType || 'LIVE_SNAPSHOT').toUpperCase();
                    state.analysis.lastContext = {
                        sourceType: srcType,
                        focusMetric: null,
                        title: cached.title || null,
                        payload: srcType === 'LIVE_SNAPSHOT' ? null : (
                            srcType === 'BENCHMARK' && state.benchmarkResponse
                                ? buildCompactAnalysisPayload('BENCHMARK', state.benchmarkResponse)
                                : (srcType === 'SWEEP' && state.sweepResponse
                                    ? buildCompactAnalysisPayload('SWEEP', state.sweepResponse)
                                    : (srcType === 'INCENTIVE' && state.incentiveResponse
                                        ? buildCompactAnalysisPayload('INCENTIVE', state.incentiveResponse)
                                        : (srcType === 'PRIVACY_TRADEOFF' && state.privacy.tradeoffResponse
                                            ? buildCompactAnalysisPayload('PRIVACY_TRADEOFF', state.privacy.tradeoffResponse)
                                            : null)))
                        )
                    };
                    openPaperAnalysisModal();
                    renderPaperAnalysisResult(cached);
                }
            }
        });

        // Reusable Paper Conclusion Analysis Modal & One-Click Triggers
        if ($('analysisLangSelect')) {
            $('analysisLangSelect').addEventListener('change', (e) => {
                setAnalysisLanguage(e.target.value);
            });
        }
        if ($('btnAnalyzeBenchmark')) {
            $('btnAnalyzeBenchmark').addEventListener('click', () => runPaperAnalysis('BENCHMARK'));
        }
        if ($('btnAnalyzeSweep')) {
            $('btnAnalyzeSweep').addEventListener('click', () => runPaperAnalysis('SWEEP'));
        }
        if ($('btnAnalyzeIncentive')) {
            $('btnAnalyzeIncentive').addEventListener('click', () => runPaperAnalysis('INCENTIVE'));
        }
        if ($('btnAnalyzeTradeoff')) {
            $('btnAnalyzeTradeoff').addEventListener('click', () => runPaperAnalysis('PRIVACY_TRADEOFF'));
        }
        if ($('btnClosePaperAnalysis')) {
            $('btnClosePaperAnalysis').addEventListener('click', closePaperAnalysisModal);
        }
        if ($('btnPaperAnalysisDone')) {
            $('btnPaperAnalysisDone').addEventListener('click', closePaperAnalysisModal);
        }
        if ($('paperAnalysisModalBackdrop')) {
            $('paperAnalysisModalBackdrop').addEventListener('click', (e) => {
                if (e.target === $('paperAnalysisModalBackdrop')) closePaperAnalysisModal();
            });
        }
        if ($('btnAnalysisLangZh')) {
            $('btnAnalysisLangZh').addEventListener('click', () => {
                if (state.analysis.lastContext) {
                    runPaperAnalysis(state.analysis.lastContext.sourceType, 'zh', state.analysis.lastContext);
                } else {
                    setAnalysisLanguage('zh');
                }
            });
        }
        if ($('btnAnalysisLangEn')) {
            $('btnAnalysisLangEn').addEventListener('click', () => {
                if (state.analysis.lastContext) {
                    runPaperAnalysis(state.analysis.lastContext.sourceType, 'en', state.analysis.lastContext);
                } else {
                    setAnalysisLanguage('en');
                }
            });
        }
        if ($('btnCopyAnalysisLatex')) {
            $('btnCopyAnalysisLatex').addEventListener('click', () => {
                copyTextToClipboard(
                    state.analysis.lastResponse && state.analysis.lastResponse.latexDiscussionSnippet,
                    '已复制 LaTeX 论文讨论片段到剪贴板'
                );
            });
        }
        if ($('btnCopyAnalysisMarkdown')) {
            $('btnCopyAnalysisMarkdown').addEventListener('click', () => {
                copyTextToClipboard(
                    state.analysis.lastResponse && state.analysis.lastResponse.markdownReport,
                    '已复制 Markdown 实验分析报告到剪贴板'
                );
            });
        }
        if ($('btnDownloadAnalysisMd')) {
            $('btnDownloadAnalysisMd').addEventListener('click', () => {
                const resp = state.analysis.lastResponse;
                const src = sanitizeFilenamePart(resp && resp.sourceType || 'analysis').toLowerCase();
                const lang = sanitizeFilenamePart(resp && resp.language || state.analysis.language || 'zh').toLowerCase();
                downloadTextFile(
                    resp && resp.markdownReport,
                    'crowdos-analysis-' + src + '-' + lang + '.md',
                    'text/markdown;charset=utf-8'
                );
            });
        }
    }

    async function loadInitialData() {
        await Promise.all([
            loadAlgorithms(),
            loadDatasets(),
            refreshSnapshot(),
            loadPrivacyConfig(),
            loadTrajectories()
        ]);
        connectSse();
    }

    async function bootstrap() {
        initTheme();
        initAgentLlmConfig();
        initCanvasInteractions();
        bindEvents();
        const candidatePasscode = extractInitialPasscode();
        const auth = await checkAuthStatus(candidatePasscode);
        if (auth.enabled && !auth.authenticated) {
            openAuthLockModal('');
            return;
        }
        await loadInitialData();
    }

    document.addEventListener('DOMContentLoaded', bootstrap);
})();
