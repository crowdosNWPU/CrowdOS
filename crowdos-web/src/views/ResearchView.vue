<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import {
  NAlert,
  NButton,
  NCard,
  NCheckbox,
  NEmpty,
  NGi,
  NGrid,
  NInput,
  NInputNumber,
  NSelect,
  NSpace,
  NSwitch,
  NTabPane,
  NTabs,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type {
  AgentChatResponse,
  BenchmarkRunResponse,
  DatasetSummary,
  IncentiveEvaluateResponse,
  PrivacyTradeoffResponse
} from '@/types/crowdos'

const store = useAppStore()
const message = useMessage()

const datasets = ref<DatasetSummary[]>([])
const runningBenchmark = ref(false)
const runningTradeoff = ref(false)
const runningIncentive = ref(false)
const runningAgent = ref(false)

const benchmarkResult = ref<BenchmarkRunResponse | null>(null)
const tradeoffResult = ref<PrivacyTradeoffResponse | null>(null)
const incentiveResult = ref<IncentiveEvaluateResponse | null>(null)
const agentReply = ref<AgentChatResponse | null>(null)

const benchForm = reactive({
  preset: 'CAMPUS_MCS',
  seed: 42,
  seedCount: 2,
  enableReliability: true,
  enableNoise: true,
  metric: 'completionRate'
})

const privacyForm = reactive({
  enabled: false,
  epsilon: 0.5
})

const incentiveForm = reactive({
  budgetLimit: 60,
  useCurrentParticipants: false,
  participantCount: 12
})

const agentPrompt = ref('推荐适合工人容易爽约场景的鲁棒算法')

const scenarioOptions = computed<SelectOption[]>(() => [
  { label: '合成场景：CAMPUS_MCS', value: 'CAMPUS_MCS' },
  { label: '合成场景：HETERO_COLLAB（异构协同）', value: 'HETERO_COLLAB' },
  { label: '合成场景：MULTI_SKILL', value: 'MULTI_SKILL' },
  { label: '合成场景：DAG_WORKFLOW', value: 'DAG_WORKFLOW' },
  { label: '合成场景：ROBUST_STRESS', value: 'ROBUST_STRESS' },
  ...datasets.value.map((d) => ({
    label: `真实数据集：${d.name} (${d.participantCount}人/${d.taskCount}任务)`,
    value: `dataset:${d.id}`
  }))
])

const metricOptions: SelectOption[] = [
  { label: '完成率 (completionRate)', value: 'completionRate' },
  { label: '分配率 (assignmentRate)', value: 'assignmentRate' },
  { label: '总移动距离 (totalTravelDistance)', value: 'totalTravelDistance' },
  { label: '总成本 (totalCost)', value: 'totalCost' },
  { label: '负载均衡 Gini (workloadGini)', value: 'workloadGini' },
  { label: '真值误差 MAE (truthMae)', value: 'truthMae' }
]

const paperAlgorithms = computed(() => store.algorithms.filter((a) => a.hasPaperReference))
const otherAlgorithms = computed(() => store.algorithms.filter((a) => !a.hasPaperReference))

function sanitizeSvg(raw?: string | null): string {
  if (!raw) return ''
  return raw.replace(/<script[\s\S]*?>[\s\S]*?<\/script>/gi, '')
}

async function copyText(label: string, content: string): Promise<void> {
  try {
    await navigator.clipboard.writeText(content)
    message.success(`已复制 ${label}`)
  } catch {
    message.warning('浏览器未授权剪贴板复制')
  }
}

async function handleRunBenchmark(): Promise<void> {
  runningBenchmark.value = true
  try {
    const isDataset = benchForm.preset.startsWith('dataset:')
    const res = await crowdosApi.runBenchmark({
      preset: isDataset ? undefined : benchForm.preset,
      dataset: isDataset ? benchForm.preset.replace('dataset:', '') : undefined,
      seed: benchForm.seed,
      seedCount: benchForm.seedCount,
      enableReliability: benchForm.enableReliability,
      enableNoise: benchForm.enableNoise,
      metric: benchForm.metric
    })
    benchmarkResult.value = res
    message.success(`横评完成：共评测 ${res.results.length} 个算法 (${res.seeds.length} 组种子)`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '运行多算法横评失败')
  } finally {
    runningBenchmark.value = false
  }
}

async function handleApplyPrivacy(): Promise<void> {
  try {
    const updated = await crowdosApi.updatePrivacyConfig({
      enabled: privacyForm.enabled,
      epsilon: privacyForm.epsilon,
      seed: 42
    })
    store.privacyConfig = updated
    await store.refreshSnapshot()
    message.success(
      updated.enabled
        ? `Geo-DP 已开启 (ε=${updated.epsilon.toFixed(2)}, 理论 E[r]=${updated.expectedPerturbationDistance.toFixed(2)})`
        : 'Geo-DP 位置隐私扰动已关闭'
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : '更新 Geo-DP 配置失败')
  }
}

async function handleRunTradeoff(): Promise<void> {
  runningTradeoff.value = true
  try {
    tradeoffResult.value = await crowdosApi.evaluatePrivacyTradeoff({
      epsilons: [0.1, 0.25, 0.5, 1.0, 2.0, 5.0],
      algorithm: store.activeAlgorithm,
      preset: 'HETERO_COLLAB',
      seed: 42,
      seedsPerPoint: 2
    })
    message.success('Geo-DP 隐私-效用权衡曲线计算完成')
  } catch (err) {
    message.error(err instanceof Error ? err.message : '计算隐私-效用曲线失败')
  } finally {
    runningTradeoff.value = false
  }
}

async function handleRunIncentive(): Promise<void> {
  runningIncentive.value = true
  try {
    incentiveResult.value = await crowdosApi.evaluateIncentives({
      budgetLimit: incentiveForm.budgetLimit,
      useCurrentParticipants: incentiveForm.useCurrentParticipants,
      participantCount: incentiveForm.participantCount,
      seed: 42
    })
    message.success('博弈激励 IR/IC 真实性审计完成')
  } catch (err) {
    message.error(err instanceof Error ? err.message : '激励审计失败')
  } finally {
    runningIncentive.value = false
  }
}

async function handleImportSample(sampleId: string): Promise<void> {
  try {
    const res = await crowdosApi.importDataset({
      sampleId,
      loadToCanvas: true,
      clearExisting: true
    })
    await store.refreshSnapshot()
    message.success(`已将真实数据集 ${res.datasetId} (${res.format}) 加载至实景地图`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '导入数据集失败')
  }
}

async function handleAskAgent(): Promise<void> {
  if (!agentPrompt.value.trim()) return
  runningAgent.value = true
  try {
    agentReply.value = await crowdosApi.agentChat({
      prompt: agentPrompt.value.trim(),
      language: 'zh'
    })
    if (agentReply.value.stateChanged) {
      await store.refreshSnapshot()
    }
  } catch (err) {
    message.error(err instanceof Error ? err.message : 'AI 助手调用失败')
  } finally {
    runningAgent.value = false
  }
}

onMounted(async () => {
  try {
    datasets.value = await crowdosApi.listDatasets()
  } catch {
    // Non-fatal
  }
  if (store.privacyConfig) {
    privacyForm.enabled = store.privacyConfig.enabled
    privacyForm.epsilon = store.privacyConfig.epsilon
  }
})
</script>

<template>
  <div class="space-y-4">
    <!-- Research Header Banner -->
    <NCard size="small" class="rounded-xl">
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h2 class="text-base font-bold m-0">🔬 CrowdOS 科研实验与论文评测平台</h2>
          <p class="text-xs text-slate-500 dark:text-slate-400 m-0 mt-0.5">
            支持 {{ store.algorithms.length }} 个内置与 SPI 算法横评、真实数据集导入、Geo-DP 位置隐私权衡及 Stackelberg / Myerson 博弈 IR/IC 审计
          </p>
        </div>
        <NSpace :size="6">
          <NTag type="info" size="small" round>LaTeX / BibTeX / SVG 导出</NTag>
          <NTag type="success" size="small" round>确定性随机种子复现</NTag>
        </NSpace>
      </div>
    </NCard>

    <NTabs type="segment" animated>
      <!-- TAB 1: Multi-Algorithm Benchmark -->
      <NTabPane name="benchmark" tab="📊 多算法横评">
        <div class="space-y-4 mt-2">
          <NCard size="small" class="rounded-xl">
            <div class="flex flex-wrap items-center gap-3">
              <NSelect
                v-model:value="benchForm.preset"
                :options="scenarioOptions"
                size="small"
                class="w-72"
              />
              <NSelect
                v-model:value="benchForm.metric"
                :options="metricOptions"
                size="small"
                class="w-56"
              />
              <NInputNumber v-model:value="benchForm.seed" size="small" class="w-32" :min="1">
                <template #prefix>Seed:</template>
              </NInputNumber>
              <NInputNumber v-model:value="benchForm.seedCount" size="small" class="w-32" :min="1" :max="10">
                <template #prefix>种子数:</template>
              </NInputNumber>
              <NCheckbox v-model:checked="benchForm.enableReliability">含履约概率</NCheckbox>
              <NCheckbox v-model:checked="benchForm.enableNoise">含噪声造假</NCheckbox>
              <NButton
                type="primary"
                size="small"
                :loading="runningBenchmark"
                @click="handleRunBenchmark"
              >
                🚀 运行全部算法横评
              </NButton>
            </div>
          </NCard>

          <NEmpty
            v-if="!benchmarkResult"
            description="点击「运行全部算法横评」生成多算法指标表、SVG 图表与 LaTeX / BibTeX 学术导出"
            class="py-10"
          />

          <template v-else>
            <NCard size="small" class="rounded-xl" :title="`评测结果 · ${benchmarkResult.scenarioName}`">
              <template #header-extra>
                <NSpace :size="6">
                  <NButton size="tiny" secondary @click="copyText('Markdown 表格', benchmarkResult.markdown)">
                    复制 Markdown
                  </NButton>
                  <NButton size="tiny" secondary @click="copyText('LaTeX 表格', benchmarkResult.latex)">
                    复制 LaTeX
                  </NButton>
                  <NButton size="tiny" secondary @click="copyText('BibTeX 引用', benchmarkResult.bibtex)">
                    复制 BibTeX
                  </NButton>
                </NSpace>
              </template>

              <div class="overflow-x-auto">
                <table class="w-full text-xs text-left border-collapse">
                  <thead>
                    <tr class="border-b border-slate-200 dark:border-slate-700 text-slate-500">
                      <th class="py-2 px-2">算法名称</th>
                      <th class="py-2 px-2">分配率</th>
                      <th class="py-2 px-2">完成率</th>
                      <th class="py-2 px-2">总移动距离</th>
                      <th class="py-2 px-2">总成本</th>
                      <th class="py-2 px-2">Gini 均衡</th>
                      <th class="py-2 px-2">真值 MAE</th>
                      <th class="py-2 px-2">耗时 (ms)</th>
                    </tr>
                  </thead>
                  <tbody class="crowdos-mono">
                    <tr
                      v-for="row in benchmarkResult.results"
                      :key="row.algorithmName"
                      class="border-b border-slate-100 dark:border-slate-800/80 hover:bg-slate-50 dark:hover:bg-slate-800/40"
                    >
                      <td class="py-1.5 px-2 font-semibold font-sans">{{ row.algorithmName }}</td>
                      <td class="py-1.5 px-2">{{ (row.assignmentRate * 100).toFixed(1) }}%</td>
                      <td class="py-1.5 px-2 text-emerald-500 font-semibold">
                        {{ (row.completionRate * 100).toFixed(1) }}%
                      </td>
                      <td class="py-1.5 px-2">{{ row.totalTravelDistance.toFixed(2) }}</td>
                      <td class="py-1.5 px-2">{{ row.totalCost.toFixed(2) }}</td>
                      <td class="py-1.5 px-2">{{ row.workloadGini.toFixed(3) }}</td>
                      <td class="py-1.5 px-2">
                        {{ row.truthMae != null ? row.truthMae.toFixed(3) : 'N/A' }}
                      </td>
                      <td class="py-1.5 px-2">{{ row.runtimeMillis.toFixed(2) }}</td>
                    </tr>
                  </tbody>
                </table>
              </div>

              <div
                v-if="benchmarkResult.svg"
                class="mt-4 crowdos-svg-stage bg-white rounded-lg p-2"
                v-html="sanitizeSvg(benchmarkResult.svg)"
              />
            </NCard>
          </template>
        </div>
      </NTabPane>

      <!-- TAB 2: Geo-DP Privacy & Game Incentives -->
      <NTabPane name="privacy-incentive" tab="🛡 Geo-DP 隐私与博弈激励">
        <NGrid cols="1 l:2" responsive="screen" :x-gap="16" :y-gap="16" class="mt-2">
          <NGi>
            <NCard size="small" class="rounded-xl" title="🛡 地理差分隐私 (Geo-Indistinguishability)">
              <div class="flex flex-wrap items-center gap-3 mb-3">
                <NSwitch v-model:value="privacyForm.enabled">
                  <template #checked>已开启 Geo-DP</template>
                  <template #unchecked>已关闭 Geo-DP</template>
                </NSwitch>
                <NInputNumber
                  v-model:value="privacyForm.epsilon"
                  size="small"
                  class="w-36"
                  :min="0.05"
                  :max="10"
                  :step="0.1"
                >
                  <template #prefix>ε =</template>
                </NInputNumber>
                <NButton size="small" type="primary" @click="handleApplyPrivacy">
                  应用配置
                </NButton>
                <NButton
                  size="small"
                  secondary
                  :loading="runningTradeoff"
                  @click="handleRunTradeoff"
                >
                  📈 运行隐私-效用权衡曲线
                </NButton>
              </div>

              <NAlert v-if="store.privacyConfig" type="info" class="mb-3">
                理论平均扰动 E[r] = 2/ε =
                <strong class="crowdos-mono">{{
                  store.privacyConfig.expectedPerturbationDistance.toFixed(2)
                }}</strong>
                · 实测平均扰动 Δd̄ =
                <strong class="crowdos-mono">{{
                  store.privacyConfig.meanPerturbationDistance.toFixed(2)
                }}</strong>
              </NAlert>

              <div
                v-if="tradeoffResult?.svg"
                class="crowdos-svg-stage bg-white rounded-lg p-2"
                v-html="sanitizeSvg(tradeoffResult.svg)"
              />
            </NCard>
          </NGi>

          <NGi>
            <NCard size="small" class="rounded-xl" title="💰 博弈激励与真实性 (IR / DSIC 审计)">
              <div class="flex flex-wrap items-center gap-3 mb-3">
                <NInputNumber
                  v-model:value="incentiveForm.budgetLimit"
                  size="small"
                  class="w-36"
                  :min="10"
                  :step="10"
                >
                  <template #prefix>预算¥:</template>
                </NInputNumber>
                <NCheckbox v-model:checked="incentiveForm.useCurrentParticipants">
                  使用当前地图工人
                </NCheckbox>
                <NButton
                  size="small"
                  type="primary"
                  :loading="runningIncentive"
                  @click="handleRunIncentive"
                >
                  运行 IR/IC 对比审计
                </NButton>
              </div>

              <div v-if="incentiveResult" class="space-y-3">
                <div class="space-y-1.5">
                  <div
                    v-for="m in incentiveResult.mechanisms"
                    :key="m.mechanismName"
                    class="p-2.5 rounded-lg border border-slate-200 dark:border-slate-700/80 flex flex-wrap items-center justify-between gap-2 text-xs"
                  >
                    <div>
                      <strong class="text-sm">{{ m.mechanismName }}</strong>
                      <div class="text-slate-500 crowdos-mono">
                        中标 {{ m.winnerCount }} 人 · 支付 ¥{{ m.totalPayment.toFixed(1) }} · 平台效用
                        {{ m.platformUtility.toFixed(1) }}
                      </div>
                    </div>
                    <NSpace :size="4">
                      <NTag size="tiny" :type="m.irSatisfactionRate >= 0.999 ? 'success' : 'error'">
                        IR {{ (m.irSatisfactionRate * 100).toFixed(0) }}%
                      </NTag>
                      <NTag size="tiny" :type="m.incentiveCompatible ? 'success' : 'error'">
                        {{ m.incentiveCompatible ? 'DSIC 真实' : '非真实对照' }}
                      </NTag>
                    </NSpace>
                  </div>
                </div>

                <div
                  v-if="incentiveResult.svg"
                  class="crowdos-svg-stage bg-white rounded-lg p-2"
                  v-html="sanitizeSvg(incentiveResult.svg)"
                />
              </div>
              <NEmpty v-else description="点击上方按钮对比 Stackelberg / Myerson / 第一价格机制" class="py-6" />
            </NCard>
          </NGi>
        </NGrid>
      </NTabPane>

      <!-- TAB 3: Algorithms, Datasets & Agent -->
      <NTabPane name="catalog" tab="📚 算法库 · 数据集 · AI 助手">
        <div class="space-y-4 mt-2">
          <!-- NWPU Paper Algorithms -->
          <NCard size="small" class="rounded-xl" :title="`西工大顶会/顶刊论文算法 (${paperAlgorithms.length})`">
            <div class="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-2.5">
              <div
                v-for="algo in paperAlgorithms"
                :key="algo.name"
                class="p-3 rounded-lg border border-slate-200 dark:border-slate-700/80 flex flex-col justify-between gap-2"
              >
                <div>
                  <div class="flex items-center justify-between gap-1.5">
                    <strong class="text-sm">{{ algo.name }}</strong>
                    <NTag size="tiny" type="info" round>{{ algo.venue }} {{ algo.year }}</NTag>
                  </div>
                  <p class="text-xs text-slate-500 dark:text-slate-400 m-0 mt-1 line-clamp-2">
                    {{ algo.paperTitle || algo.summary }}
                  </p>
                </div>
                <div class="flex items-center justify-between">
                  <span class="text-[11px] text-slate-400">{{ algo.category }}</span>
                  <NButton
                    size="tiny"
                    :type="algo.name === store.activeAlgorithm ? 'success' : 'primary'"
                    secondary
                    @click="store.selectAlgorithm(algo.name)"
                  >
                    {{ algo.name === store.activeAlgorithm ? '当前启用' : '启用该算法' }}
                  </NButton>
                </div>
              </div>
            </div>
          </NCard>

          <NGrid cols="1 l:2" responsive="screen" :x-gap="16" :y-gap="16">
            <NGi>
              <NCard size="small" class="rounded-xl" title="📂 内置真实公开数据集与基线算法">
                <div class="space-y-2 mb-3">
                  <div
                    v-for="ds in datasets"
                    :key="ds.id"
                    class="p-2.5 rounded-lg border border-slate-200 dark:border-slate-700/80 flex items-center justify-between gap-2"
                  >
                    <div>
                      <div class="text-sm font-semibold">{{ ds.name }}</div>
                      <div class="text-xs text-slate-500">
                        {{ ds.format }} · {{ ds.participantCount }} 工人 · {{ ds.taskCount }} 任务
                      </div>
                    </div>
                    <NButton size="tiny" type="primary" secondary @click="handleImportSample(ds.id)">
                      加载到地图
                    </NButton>
                  </div>
                </div>
                <div class="flex flex-wrap gap-1.5">
                  <NTag
                    v-for="algo in otherAlgorithms"
                    :key="algo.name"
                    size="small"
                    :type="algo.name === store.activeAlgorithm ? 'success' : 'default'"
                    class="cursor-pointer"
                    @click="store.selectAlgorithm(algo.name)"
                  >
                    {{ algo.name }}
                  </NTag>
                </div>
              </NCard>
            </NGi>

            <NGi>
              <NCard size="small" class="rounded-xl" title="🤖 嵌入式 AI 科研助手 (MeCo)">
                <div class="flex gap-2 mb-2.5">
                  <NInput
                    v-model:value="agentPrompt"
                    size="small"
                    placeholder="例如：推荐适合异构无人机调度的算法"
                    @keyup.enter="handleAskAgent"
                  />
                  <NButton
                    size="small"
                    type="primary"
                    :loading="runningAgent"
                    @click="handleAskAgent"
                  >
                    提问
                  </NButton>
                </div>
                <div
                  v-if="agentReply"
                  class="p-3 rounded-lg bg-slate-50 dark:bg-slate-800/60 border border-slate-200 dark:border-slate-700 text-xs space-y-1.5"
                >
                  <div class="flex items-center gap-1.5 flex-wrap">
                    <NTag size="tiny" type="info">{{ agentReply.mode }}</NTag>
                    <NTag v-if="agentReply.recommendedAlgorithm" size="tiny" type="success">
                      推荐：{{ agentReply.recommendedAlgorithm }}
                    </NTag>
                    <NTag v-if="agentReply.memoHit" size="tiny" type="warning">MeCo 缓存命中</NTag>
                  </div>
                  <p class="m-0 whitespace-pre-wrap text-slate-700 dark:text-slate-200 leading-relaxed">
                    {{ agentReply.reply }}
                  </p>
                </div>
              </NCard>
            </NGi>
          </NGrid>
        </div>
      </NTabPane>
    </NTabs>
  </div>
</template>
