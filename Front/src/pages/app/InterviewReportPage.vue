<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  getReportDetail,
  getReportList,
  getTrendScores,
  getDerivedSessions,
  getInterviewSessionInfo,
  listInterviewMessages,
  downloadReportPdf,
  type EvaluateResult,
  type InterviewMessage,
  type InterviewSessionInfoResponse,
  type InterviewSessionMessage,
  type DerivedSessions,
  type ReportItem,
} from '@/api/modules/interview'
import InterviewReplayTab from '@/features/interview/InterviewReplayTab.vue'
import ReverseQaPanel from '@/features/interview/ReverseQaPanel.vue'
import SampleAnswerPanel from '@/features/interview/SampleAnswerPanel.vue'
import AppLoading from '@/components/common/AppLoading.vue'
import AppModal from '@/components/common/AppModal.vue'
import { getScoreChipClass, getScoreColor, getScoreLabel, getScoreTextClass } from '@/utils/score'
import { track } from '@/utils/track'

// P-24 / F-02：等级与颜色统一由 utils/score.ts 提供，不再本页维护一套阈值
const getScoreClass = getScoreChipClass
const getEvalScoreLabel = getScoreLabel
const getEvalScoreColor = getScoreColor

type ModeFilter = '' | 'COMPREHENSIVE' | 'ALGORITHM'

const route = useRoute()

const page = ref(1)
const pageSize = ref(8)
const modeFilter = ref<ModeFilter>('')
const loading = ref(true)
const error = ref('')
const reports = ref<ReportItem[]>([])
const total = ref(0)
// 后端按筛选条件全量聚合（IM-04），不再对当前页求平均
const scoredCount = ref(0)
const avgScore = ref(0)
const maxScore = ref(0)

const detailVisible = ref(false)
const detailSessionId = ref<number | null>(null)
const detailTitle = ref('')
const detailEvaluation = ref<EvaluateResult | null>(null)
const detailMessages = ref<InterviewMessage[]>([])
const detailLoading = ref(false)
const detailError = ref('')
/** T-17：报告口径——会话信息（轮次计划/专项标记/各轮用时）与衍生专项 */
const detailSessionInfo = ref<InterviewSessionInfoResponse | null>(null)
const derivedSessions = ref<DerivedSessions['items']>([])
const activeTab = ref<'evaluation' | 'replay'>('evaluation')

const animatedScore = ref(0)
const barsVisible = ref(false)

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize.value)))
const canPrev = computed(() => page.value > 1)
const canNext = computed(() => page.value < totalPages.value)
const listReady = computed(() => !loading.value && !error.value)
const empty = computed(() => listReady.value && total.value === 0)

const stats = computed(() => ({
  count: total.value,
  scoredCount: scoredCount.value,
  avgScore: avgScore.value,
  maxScore: maxScore.value,
}))

const modeScopeLabel = computed(() => (modeFilter.value === 'ALGORITHM' ? '算法面试' : modeFilter.value === 'COMPREHENSIVE' ? '综合面试' : '全部面试'))

// ── T-17：报告口径（轮次 / 覆盖数 / 完成度）──
/** 实际作答轮数：按用户消息的 turnNo 去重计数 */
const detailTurnCount = computed(() => {
  const turns = new Set<number>()
  for (const message of detailMessages.value) {
    if (message.role === 'USER' && typeof message.turnNo === 'number') {
      turns.add(message.turnNo)
    }
  }
  return turns.size
})

/** 覆盖数：清单里已覆盖的项数 */
const detailCoveredCount = computed(() => {
  const plan = detailEvaluation.value?.coveragePlan ?? []
  return plan.filter((item) => item.covered).length
})

/** 计划总轮次（考纲驱动时来自轮次计划，降级时按固定轮次） */
const detailPlannedTurns = computed(() => {
  const plan = detailSessionInfo.value?.turnPlan
  if (plan?.totalTurns) return plan.totalTurns
  return detailTurnCount.value
})

/** 完成度：已完成轮次 / 计划轮次 */
const detailCompletionRate = computed(() => {
  if (detailSessionInfo.value?.status === 'FINISHED' && !detailIsRetrain.value && detailEvaluation.value?.coveragePlan?.length && detailCoveredCount.value === detailEvaluation.value.coveragePlan.length) return 100
  if (!detailPlannedTurns.value) return null
  return Math.min(100, Math.round((detailTurnCount.value / detailPlannedTurns.value) * 100))
})

/** 节奏：各轮作答用时（T-09，只展示不入总分） */
const detailPace = computed(() => {
  const durations = detailSessionInfo.value?.questionDurations ?? {}
  return Object.entries(durations)
    .map(([turn, ms]) => ({ turn: Number(turn), ms: Number(ms) }))
    .filter((item) => Number.isFinite(item.turn) && Number.isFinite(item.ms) && item.ms > 0)
    .sort((a, b) => a.turn - b.turn)
})

const detailIsRetrain = computed(() => detailSessionInfo.value?.retrain === true)
/** T-10：提示/跳过次数，全为 0 时不占版面 */
const trainingTotals = computed(() => {
  const summary = detailSessionInfo.value?.trainingSummary
  if (!summary) return null
  const hint = summary.hintCount ?? 0
  const skip = summary.skipCount ?? 0
  if (hint === 0 && skip === 0) return null
  return { hint, skip, abilities: summary.skippedAbilities ?? [] }
})

// ── Trend chart ──
const trendScores = ref<ReportItem[]>([])
const trendLoading = ref(false)

interface ChartPoint {
  x: number; y: number; score: number; date: string; title: string; turnCount?: number | null; coverageRate?: number | null
}

const CHART_W = 600
const CHART_H = 200
const CHART_PAD = { top: 18, right: 24, bottom: 38, left: 40 }

const chartPoints = computed<ChartPoint[]>(() => {
  const scored = trendScores.value.filter((r) => r.totalScore != null)
  if (scored.length === 0) return []
  const plotW = CHART_W - CHART_PAD.left - CHART_PAD.right
  const plotH = CHART_H - CHART_PAD.top - CHART_PAD.bottom
  return scored.map((r, i) => ({
    x: CHART_PAD.left + (scored.length === 1 ? plotW / 2 : (i / (scored.length - 1)) * plotW),
    y: CHART_PAD.top + (1 - Math.min(Math.max((r.totalScore ?? 0), 0), 100) / 100) * plotH,
    score: r.totalScore ?? 0,
    date: formatDateShort(r.finishedAt),
    title: r.title,
    turnCount: r.turnCount,
    coverageRate: r.coverageRate,
  }))
})

const chartLinePath = computed(() => {
  const pts = chartPoints.value
  if (pts.length < 2) return ''
  let d = `M ${pts[0].x} ${pts[0].y}`
  for (let i = 0; i < pts.length - 1; i++) {
    const cpX = (pts[i].x + pts[i + 1].x) / 2
    d += ` C ${cpX} ${pts[i].y} ${cpX} ${pts[i + 1].y} ${pts[i + 1].x} ${pts[i + 1].y}`
  }
  return d
})

const chartAreaPath = computed(() => {
  if (chartPoints.value.length < 2) return ''
  const bottom = CHART_H - CHART_PAD.bottom
  const last = chartPoints.value[chartPoints.value.length - 1]
  const first = chartPoints.value[0]
  return `${chartLinePath.value} L ${last.x} ${bottom} L ${first.x} ${bottom} Z`
})

const chartYLabels = [0, 20, 40, 60, 80, 100]

/**
 * P-25：趋势图原先只是「能看出涨跌」的装饰 —— 无数据点数值、无 hover、Y 轴无单位、
 * 15 个 X 轴标签全量渲染。这里补 hover 浮层 + 原生 title + 标签抽稀。
 */
const hoveredIndex = ref<number | null>(null)
const xLabelStep = computed(() => Math.max(1, Math.ceil(chartPoints.value.length / 6)))
const hoveredPoint = computed(() => {
  const index = hoveredIndex.value
  if (index == null) return null
  const point = chartPoints.value[index]
  if (!point) return null
  return {
    ...point,
    left: `${(point.x / CHART_W) * 100}%`,
    top: `${(point.y / CHART_H) * 100}%`,
  }
})

/**
 * T-17：最近两场轮次差 ≥3 时提示。
 *
 * <p>轮次差异会直接改变被追问的深度，分数不可直接类比——不说清楚会让人误判进步或退步。</p>
 */
const turnGapNotice = computed(() => {
  const scored = trendScores.value.filter((r) => r.totalScore != null && r.turnCount != null)
  if (scored.length < 2) return ''
  const latest = scored[scored.length - 1]
  const previous = scored[scored.length - 2]
  const gap = Math.abs((latest.turnCount ?? 0) - (previous.turnCount ?? 0))
  if (gap < 3) return ''
  const direction = (latest.turnCount ?? 0) > (previous.turnCount ?? 0) ? '多' : '少'
  return `最近两场相差 ${gap} 轮（这场${direction} ${gap} 轮），被追问的深度不同，分数差异请结合轮次一起看。`
})

async function fetchTrendScores() {
  trendLoading.value = true
  try {
    trendScores.value = await getTrendScores(15)
  } catch {
    // Silently fail — trend chart is supplementary, list is the primary content
  } finally {
    trendLoading.value = false
  }
}

function getModeLabel(mode: string) {
  return mode === 'ALGORITHM' ? '算法面试' : '综合面试'
}

function getStyleLabel(style: string) {
  return style === 'PRESSURE' ? '压力式' : '引导式'
}

function formatTime(value?: string) {
  if (!value) return '暂无记录'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
}

function formatDateShort(value?: string) {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  return `${date.getMonth() + 1}/${date.getDate()}`
}

async function fetchReports() {
  loading.value = true
  error.value = ''
  try {
    const params: { page: number; size: number; mode?: string } = {
      page: page.value,
      size: pageSize.value,
    }
    if (modeFilter.value) params.mode = modeFilter.value
    const data = await getReportList(params)
    reports.value = data.list
    total.value = data.total
    page.value = data.page
    scoredCount.value = data.scoredCount ?? 0
    avgScore.value = data.avgScore ?? 0
    maxScore.value = data.maxScore ?? 0
  } catch (err) {
    error.value = err instanceof Error ? err.message : '获取面试报告列表失败'
  } finally {
    loading.value = false
  }
}

function normalizeMessageRole(role: string): InterviewMessage['role'] {
  if (role === 'user') return 'USER'
  if (role === 'system') return 'SYSTEM'
  return 'AI'
}

function computeBarColor(score: number, maxScore: number) {
  const ratio = score / maxScore
  if (ratio >= 0.75) return '#10b981'
  if (ratio >= 0.5) return '#f59e0b'
  return '#ef4444'
}

/** 按得分展示全部维度，不改变原报告顺序。 */
const sampleAnswerDimensions = computed(() => {
  const dims = (detailEvaluation.value?.dimensions ?? [])
    .filter((dim) => dim?.name?.trim())
    .sort((a, b) => (a.score ?? Infinity) - (b.score ?? Infinity))
  return dims.map((dim) => dim.name)
})

let reportOpenTimer: ReturnType<typeof setTimeout> | undefined
watch([detailVisible, detailSessionId], () => clearTimeout(reportOpenTimer))
onBeforeUnmount(() => clearTimeout(reportOpenTimer))

async function openDetail(item: ReportItem) {
  detailEvaluation.value = null
  detailMessages.value = []
  detailSessionInfo.value = null
  derivedSessions.value = []
  detailError.value = ''
  detailTitle.value = item.title || '面试报告'
  detailSessionId.value = item.sessionId
  detailLoading.value = true
  detailVisible.value = true
  activeTab.value = 'evaluation'
  try {
    const [evaluation, serverMessages, sessionInfo] = await Promise.all([
      getReportDetail(item.sessionId),
      listInterviewMessages(item.sessionId),
      getInterviewSessionInfo(item.sessionId).catch(() => null),
    ])
    if (detailSessionId.value !== item.sessionId || !detailVisible.value) return
    detailSessionInfo.value = sessionInfo
    // 13-D 复盘提醒直达：列表外的场次用服务端会话标题补齐
    if (!item.title && sessionInfo?.title) detailTitle.value = sessionInfo.title
    try {
      const derived = await getDerivedSessions(item.sessionId)
      if (detailSessionId.value !== item.sessionId || !detailVisible.value) return
      derivedSessions.value = derived.items ?? []
    } catch {
      derivedSessions.value = []
    }
    if (detailSessionId.value !== item.sessionId || !detailVisible.value) return
    detailEvaluation.value = evaluation
    reportOpenTimer = setTimeout(() => {
      if (detailVisible.value && detailSessionId.value === item.sessionId)
        track('interview_report_opened', { sessionKey: item.sessionId, props: { source: 'list' } })
    }, 3000)
    detailMessages.value = serverMessages.map((msg: InterviewSessionMessage): InterviewMessage => ({
      id: String(msg.id),
      role: normalizeMessageRole(msg.role),
      content: msg.content,
      createdAt: msg.createdAt,
      kind: msg.kind,
      contentFormat: msg.contentFormat,
      turnNo: msg.turnNo,
      typing: false,
      reviewTitle: msg.reviewTitle ?? null,
      reviewType: msg.reviewType ?? null,
      degraded: msg.degraded === true,
    }))
  } catch (err) {
    if (detailSessionId.value === item.sessionId) detailError.value = err instanceof Error ? err.message : '获取详情失败'
  } finally {
    if (detailSessionId.value === item.sessionId) detailLoading.value = false
  }
}

/** T-17：打开衍生专项的详情（专项报告单独看，不进全局列表） */
async function openDerived(sessionId: number) {
  await openDetail({
    sessionId,
    title: '专项练习',
    mode: 'COMPREHENSIVE',
    style: 'GUIDED',
    totalScore: null,
    finishedAt: '',
  } as ReportItem)
}

function closeDetail() {
  detailVisible.value = false
  detailEvaluation.value = null
  detailMessages.value = []
  detailError.value = ''
  activeTab.value = 'evaluation'
}

const exporting = ref(false)
async function handleExportPdf() {
  if (exporting.value || !detailSessionId.value) return
  exporting.value = true
  try {
    await downloadReportPdf(detailSessionId.value)
  } finally {
    exporting.value = false
  }
}

watch(detailEvaluation, (evaluation) => {
  if (evaluation) {
    animatedScore.value = 0
    barsVisible.value = false
    const target = evaluation.totalScore
    const duration = 800
    const start = performance.now()
    const tick = (now: number) => {
      const elapsed = now - start
      const progress = Math.min(elapsed / duration, 1)
      const eased = 1 - Math.pow(1 - progress, 3)
      animatedScore.value = Math.round(eased * target)
      if (progress < 1) requestAnimationFrame(tick)
    }
    requestAnimationFrame(tick)
    setTimeout(() => { barsVisible.value = true }, 400)
  }
}, { immediate: true })

function onModeFilterChange(value: ModeFilter) {
  modeFilter.value = value
  page.value = 1
  fetchReports()
}

function prevPage() {
  if (canPrev.value) { page.value -= 1; fetchReports() }
}

function nextPage() {
  if (canNext.value) { page.value += 1; fetchReports() }
}

/** 13-D：首页复盘提醒带 sessionId 直达该场报告，不影响默认列表。 */
async function openReportFromQuery() {
  const raw = route.query.sessionId
  const text = Array.isArray(raw) ? raw[0] : raw
  const sessionId = Number(text)
  if (!text || !Number.isFinite(sessionId) || sessionId <= 0) {
    return
  }
  await openDetail({
    sessionId,
    title: '',
    mode: 'COMPREHENSIVE',
    style: 'GUIDED',
    totalScore: null,
    finishedAt: '',
  } as ReportItem)
}

onMounted(() => {
  fetchReports()
  fetchTrendScores()
  void openReportFromQuery()
})
</script>

<template>
  <main class="mx-auto max-w-4xl px-4 py-8 sm:px-6 sm:py-12">
    <div class="fade-in-up relative z-10 mb-8 flex flex-col items-start justify-between gap-4 border-b border-gray-200/50 pb-6 sm:flex-row sm:items-end">
      <div>
        <div class="mb-4 inline-flex h-12 w-12 items-center justify-center rounded-2xl border border-violet-200 bg-violet-100 text-violet-500 shadow-sm">
          <svg class="h-6 w-6" fill="none" stroke="currentColor" viewBox="0 0 24 24">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M9 19v-6a2 2 0 00-2-2H5a2 2 0 00-2 2v6a2 2 0 002 2h2a2 2 0 002-2zm0 0V9a2 2 0 012-2h2a2 2 0 012 2v10m-6 0a2 2 0 002 2h2a2 2 0 002-2m0 0V5a2 2 0 012-2h2a2 2 0 012 2v14a2 2 0 01-2 2h-2a2 2 0 01-2-2z" />
          </svg>
        </div>
        <h1 class="mb-2 text-3xl font-extrabold text-gray-800">面试记录</h1>
        <p v-if="listReady" class="font-medium text-gray-500">
          共 <span class="mx-1 rounded-lg bg-violet-50 px-2 py-0.5 font-extrabold text-violet-500 shadow-sm">{{ total }}</span> 次面试记录
        </p>
      </div>
    </div>

    <!-- Stats -->
    <section v-if="listReady" class="fade-in-up delay-100 relative z-10 mb-6 grid grid-cols-1 gap-4 sm:grid-cols-3">
      <div class="rounded-2xl border border-white bg-white/80 p-4 shadow-card backdrop-blur-md">
        <p class="mb-2 text-xs font-bold text-gray-400">累计面试 · {{ modeScopeLabel }}</p>
        <p class="text-2xl font-extrabold text-violet-500">{{ stats.count }} 次</p>
        <p class="mt-1 text-xs font-bold text-gray-400">其中已评估 {{ stats.scoredCount }} 次</p>
      </div>
      <div class="rounded-2xl border border-white bg-white/80 p-4 shadow-card backdrop-blur-md">
        <p class="mb-2 text-xs font-bold text-gray-400">平均得分 · 全部已评估</p>
        <p class="text-2xl font-extrabold text-emerald-500">{{ stats.avgScore }} 分</p>
        <p class="mt-1 text-xs font-bold text-gray-400">基于 {{ stats.scoredCount }} 场已评估面试</p>
      </div>
      <div class="rounded-2xl border border-white bg-white/80 p-4 shadow-card backdrop-blur-md">
        <p class="mb-2 text-xs font-bold text-gray-400">最高得分 · 全部已评估</p>
        <p class="text-2xl font-extrabold text-orange-500">{{ stats.maxScore }} 分</p>
        <p class="mt-1 text-xs font-bold text-gray-400">{{ modeScopeLabel }}范围内最高</p>
      </div>
    </section>

    <!-- T-17：轮次差 ≥3 提示（分数差异可能来自答题深度不同） -->
    <div
      v-if="listReady && turnGapNotice"
      class="fade-in-up delay-150 relative z-10 mb-6 flex items-start gap-2 rounded-2xl border border-amber-100 bg-amber-50/80 px-5 py-3"
    >
      <svg class="mt-0.5 h-4 w-4 flex-shrink-0 text-amber-500" fill="none" stroke="currentColor" viewBox="0 0 24 24">
        <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 9v2m0 4h.01M5.07 19h13.86a2 2 0 001.74-2.99L13.74 4a2 2 0 00-3.48 0L3.33 16.01A2 2 0 005.07 19z" />
      </svg>
      <span class="text-xs font-bold text-amber-700">{{ turnGapNotice }}</span>
    </div>

    <!-- Trend Chart -->
    <section
      v-if="listReady && chartPoints.length >= 2"
      class="fade-in-up delay-150 relative z-10 mb-6 overflow-hidden rounded-3xl border border-white bg-white/80 p-5 shadow-card backdrop-blur-md sm:p-6"
    >
      <div class="mb-4 flex items-center justify-between">
        <div>
          <h3 class="text-base font-extrabold text-gray-800">分数趋势</h3>
          <p class="text-xs font-bold text-gray-400">最近 {{ chartPoints.length }} 次已评估面试</p>
        </div>
        <div class="flex items-center gap-3 text-xs font-bold">
          <span class="flex items-center gap-1.5 text-emerald-500">
            <span class="h-2 w-2 rounded-full bg-emerald-400" /> 趋势
          </span>
          <span class="flex items-center gap-1.5 text-gray-400">
            <span class="inline-block h-px w-3 rounded bg-gray-300" /> 60分及格线
          </span>
        </div>
      </div>
      <div class="relative w-full">
        <svg :viewBox="`0 0 ${CHART_W} ${CHART_H}`" class="h-auto w-full" preserveAspectRatio="xMidYMid meet">
          <!-- Gradients -->
          <defs>
            <linearGradient id="trendLineGrad" x1="0" y1="0" x2="1" y2="0">
              <stop offset="0%" stop-color="#8b5cf6" />
              <stop offset="100%" stop-color="#a78bfa" />
            </linearGradient>
            <linearGradient id="trendAreaGrad" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stop-color="#8b5cf6" stop-opacity="0.18" />
              <stop offset="100%" stop-color="#8b5cf6" stop-opacity="0.02" />
            </linearGradient>
            <filter id="trendGlow">
              <feGaussianBlur in="SourceGraphic" stdDeviation="2.5" />
            </filter>
          </defs>

          <!-- Horizontal grid lines + Y labels -->
          <template v-for="yVal in chartYLabels" :key="'y' + yVal">
            <line
              v-if="yVal > 0 && yVal < 100"
              :x1="CHART_PAD.left"
              :x2="CHART_W - CHART_PAD.right"
              :y1="CHART_PAD.top + (1 - yVal / 100) * (CHART_H - CHART_PAD.top - CHART_PAD.bottom)"
              :y2="CHART_PAD.top + (1 - yVal / 100) * (CHART_H - CHART_PAD.top - CHART_PAD.bottom)"
              stroke="#e2e8f0"
              stroke-dasharray="3 4"
              stroke-width="0.8"
            />
            <!-- 60分及格线 brighter -->
            <line
              v-if="yVal === 60"
              :x1="CHART_PAD.left"
              :x2="CHART_W - CHART_PAD.right"
              :y1="CHART_PAD.top + (1 - yVal / 100) * (CHART_H - CHART_PAD.top - CHART_PAD.bottom)"
              :y2="CHART_PAD.top + (1 - yVal / 100) * (CHART_H - CHART_PAD.top - CHART_PAD.bottom)"
              stroke="#f59e0b"
              stroke-dasharray="6 3"
              stroke-width="1.2"
              opacity="0.3"
            />
            <text
              :x="CHART_PAD.left - 6"
              :y="CHART_PAD.top + (1 - yVal / 100) * (CHART_H - CHART_PAD.top - CHART_PAD.bottom) + 3.5"
              text-anchor="end"
              fill="#94a3b8"
              font-size="10"
              font-weight="700"
            >{{ yVal }}</text>
          </template>

          <!-- Area fill -->
          <path v-if="chartAreaPath" :d="chartAreaPath" fill="url(#trendAreaGrad)" />

          <!-- Line -->
          <path
            v-if="chartLinePath"
            :d="chartLinePath"
            fill="none"
            stroke="url(#trendLineGrad)"
            stroke-width="2.5"
            stroke-linecap="round"
            stroke-linejoin="round"
          />

          <!-- Data points -->
          <template v-for="(pt, i) in chartPoints" :key="'pt' + i">
            <!-- Outer glow -->
            <circle
              :cx="pt.x" :cy="pt.y" r="7"
              fill="#8b5cf6" opacity="0.12"
              :filter="i === chartPoints.length - 1 ? 'url(#trendGlow)' : undefined"
            />
            <!-- White ring -->
            <circle :cx="pt.x" :cy="pt.y" r="4" fill="white" stroke="#8b5cf6" stroke-width="2.5" />
            <!-- Inner dot -->
            <circle :cx="pt.x" :cy="pt.y" r="1.8" fill="#8b5cf6" />
            <!-- P-25：透明热区 + 原生 title，hover 有浮层、读屏也能读到具体分数 -->
            <circle
              :cx="pt.x" :cy="pt.y" r="14"
              fill="transparent"
              class="cursor-pointer"
              @mouseenter="hoveredIndex = i"
              @mouseleave="hoveredIndex = null"
            >
              <title>{{ pt.date }} · {{ pt.score }} 分 · {{ pt.turnCount ?? '—' }} 轮 · 覆盖 {{ pt.coverageRate ?? '—' }}% · {{ pt.title }}</title>
            </circle>
          </template>

          <!-- X-axis labels（按宽度抽稀，避免 15 个标签挤在一起） -->
          <text
            v-for="(pt, i) in chartPoints"
            v-show="i % xLabelStep === 0 || i === chartPoints.length - 1"
            :key="'xl' + i"
            :x="pt.x"
            :y="CHART_H - 6"
            text-anchor="middle"
            fill="#94a3b8"
            font-size="10"
            font-weight="600"
          >{{ pt.date }}</text>

          <!-- Y 轴单位 -->
          <text :x="CHART_PAD.left - 6" :y="CHART_PAD.top - 6" text-anchor="end" fill="#cbd5e1" font-size="10" font-weight="700">分</text>
        </svg>

        <div
          v-if="hoveredPoint"
          class="pointer-events-none absolute z-10 -translate-x-1/2 -translate-y-full whitespace-nowrap rounded-lg bg-gray-900/90 px-2.5 py-1.5 text-xs font-bold text-white shadow-lg"
          :style="{ left: hoveredPoint.left, top: hoveredPoint.top }"
        >
          {{ hoveredPoint.date }} · {{ hoveredPoint.score }} 分 · {{ hoveredPoint.turnCount ?? '—' }} 轮 · 覆盖 {{ hoveredPoint.coverageRate ?? '—' }}%
        </div>
      </div>
    </section>

    <!-- Mode Filter -->
    <div class="fade-in-up delay-100 relative z-10 mb-6 flex gap-2">
      <button
        v-for="opt in [{ value: '', label: '全部' }, { value: 'COMPREHENSIVE', label: '综合面试' }, { value: 'ALGORITHM', label: '算法面试' }]"
        :key="opt.value"
        type="button"
        class="rounded-xl px-4 py-2 text-sm font-bold transition-all"
        :class="modeFilter === (opt.value as ModeFilter)
          ? 'bg-violet-500 text-white shadow-[0_4px_12px_rgba(139,92,246,0.3)]'
          : 'border border-white bg-white/80 text-gray-500 hover:bg-violet-50 hover:text-violet-500'"
        @click="onModeFilterChange(opt.value as ModeFilter)"
      >
        {{ opt.label }}
      </button>
    </div>

    <!-- Error -->
    <div v-if="error" class="relative z-10 mb-4 rounded-2xl border border-rose-100 bg-rose-50/80 p-4 text-sm font-bold text-rose-500">
      {{ error }}
      <button type="button" class="ml-3 underline underline-offset-4" @click="fetchReports">重试</button>
    </div>

    <!-- Loading -->
    <div v-if="loading" class="relative z-10 mb-4">
      <AppLoading :rows="3" text="正在加载面试记录…" />
    </div>

    <!-- Report List -->
    <div v-if="listReady" class="relative z-10 space-y-4">
      <article
        v-for="(item, index) in reports"
        :key="item.sessionId"
        class="fade-in-up group relative cursor-pointer overflow-hidden rounded-3xl border border-white bg-white/80 p-5 shadow-raised backdrop-blur-md transition-all hover:-translate-y-1 hover:shadow-[0_12px_35px_rgba(139,92,246,0.1)] sm:p-6"
        :class="index % 2 === 0 ? 'delay-100' : 'delay-200'"
        @click="openDetail(item)"
      >
        <div class="absolute bottom-0 left-0 top-0 w-1.5 bg-violet-400 opacity-0 transition-opacity group-hover:opacity-100" />
        <div class="flex items-center justify-between gap-4">
          <div class="min-w-0 flex-1">
            <h3 class="mb-2 truncate text-base font-extrabold text-gray-800">{{ item.title }}</h3>
            <div class="flex flex-wrap items-center gap-2">
              <span class="rounded-lg border border-violet-100 bg-violet-50 px-2 py-0.5 text-xs font-bold text-violet-500">
                {{ getModeLabel(item.mode) }}
              </span>
              <span class="rounded-lg border border-orange-100 bg-orange-50 px-2 py-0.5 text-xs font-bold text-orange-500">
                {{ getStyleLabel(item.style) }}
              </span>
              <span class="text-xs font-bold text-gray-400">{{ formatTime(item.finishedAt) }}</span>
              <!-- T-17：报告口径——轮次与覆盖率 -->
              <span
                v-if="item.turnCount != null"
                class="rounded-lg border border-teal-100 bg-teal-50 px-2 py-0.5 text-xs font-bold text-teal-600"
              >
                {{ item.turnCount }} 轮<template v-if="item.coverageRate != null"> · 覆盖 {{ item.coverageRate }}%</template>
              </span>
            </div>
          </div>
          <div class="flex flex-shrink-0 flex-col items-center gap-1">
            <span class="text-3xl font-extrabold" :class="getScoreTextClass(item.totalScore)">
              {{ item.totalScore ?? '--' }}
            </span>
            <span class="rounded-full px-2 py-0.5 text-xs font-bold" :class="getScoreClass(item.totalScore)">
              {{ getScoreLabel(item.totalScore) }}
            </span>
          </div>
        </div>
      </article>
    </div>

    <!-- Empty -->
    <div v-if="empty" class="relative z-10 mt-4 rounded-2xl border border-white bg-white/80 p-6 text-center text-sm font-bold text-gray-500 shadow-card backdrop-blur-sm">
      还没有面试记录，去完成一场 AI 模拟面试吧。
    </div>

    <!-- Pagination -->
    <div v-if="listReady && !empty" class="fade-in-up delay-200 relative z-10 mt-10 flex justify-center">
      <nav class="flex items-center space-x-2 rounded-2xl border border-white bg-white/80 p-1.5 shadow-card backdrop-blur-sm">
        <button aria-label="上一页"
          type="button"
          class="rounded-xl p-2 transition-colors"
          :class="canPrev ? 'text-gray-600 hover:bg-violet-50 hover:text-violet-500' : 'cursor-not-allowed text-gray-400'"
          :disabled="!canPrev"
          @click="prevPage"
        >
          <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M15 19l-7-7 7-7" />
          </svg>
        </button>
        <button
          v-for="n in totalPages"
          :key="n"
          type="button"
          class="flex h-10 w-10 items-center justify-center rounded-xl text-sm font-bold transition-colors"
          :class="page === n
            ? 'bg-gradient-to-r from-violet-400 to-purple-400 text-white shadow-[0_4px_10px_rgba(139,92,246,0.3)]'
            : 'text-gray-600 hover:bg-violet-50 hover:text-violet-500'"
          @click="page = n; fetchReports()"
        >
          {{ n }}
        </button>
        <button aria-label="下一页"
          type="button"
          class="rounded-xl p-2 transition-colors"
          :class="canNext ? 'text-gray-600 hover:bg-violet-50 hover:text-violet-500' : 'cursor-not-allowed text-gray-400'"
          :disabled="!canNext"
          @click="nextPage"
        >
          <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M9 5l7 7-7 7" />
          </svg>
        </button>
      </nav>
    </div>
  </main>

  <!-- Detail overlay: loading -->
  <AppModal
    :open="detailVisible && detailLoading"
    aria-label="正在加载评估详情"
    panel-class="w-auto rounded-2xl border border-white bg-white px-8 py-6 shadow-overlay-lg"
    @close="closeDetail"
  >
    <AppLoading variant="spinner" size="sm" text="正在加载评估详情…" />
  </AppModal>

  <!-- Detail overlay: error -->
  <AppModal
    :open="detailVisible && !!detailError"
    aria-label="评估详情加载失败"
    panel-class="max-w-sm rounded-2xl border border-red-100 bg-white p-6 text-sm font-bold text-red-500 shadow-overlay-lg"
    @close="closeDetail"
  >
    {{ detailError }}
    <button type="button" class="mt-3 w-full rounded-xl bg-red-50 px-3 py-2 font-bold text-red-500 hover:bg-red-100" @click="closeDetail">关闭</button>
  </AppModal>

  <!-- Detail overlay: tabbed content -->
  <AppModal
    :open="detailVisible && !detailLoading && !detailError && !!detailEvaluation"
    aria-label="面试评估报告详情"
    panel-class="flex max-h-[90vh] w-full max-w-2xl flex-col overflow-hidden rounded-3xl border border-white/30 bg-white/95 shadow-overlay-lg backdrop-blur-xl"
    @close="closeDetail"
  >
    <!-- v-if 放在这里才能让 TS 对 detailEvaluation 做非空收窄 -->
    <template v-if="detailEvaluation">
          <!-- Tab Header -->
          <div class="flex flex-shrink-0 border-b border-gray-100">
            <button
              v-for="tab in [
                { key: 'evaluation' as const, label: '评估报告' },
                { key: 'replay' as const, label: '对话回放' },
              ]"
              :key="tab.key"
              type="button"
              class="flex-1 px-4 py-3.5 text-sm font-bold transition-colors"
              :class="activeTab === tab.key
                ? 'border-b-2 border-violet-500 text-violet-600'
                : 'text-gray-400 hover:text-gray-600'"
              @click="activeTab = tab.key"
            >
              {{ tab.label }}
            </button>
            <button
              type="button"
              class="flex items-center gap-1.5 px-2 py-3.5 text-sm font-bold text-gray-400 transition-colors hover:text-rose-500 sm:px-4"
              :disabled="exporting"
              @click="handleExportPdf"
            >
              <svg v-if="exporting" class="h-4 w-4 animate-spin" fill="none" viewBox="0 0 24 24">
                <circle class="opacity-25" cx="12" cy="12" r="10" stroke="currentColor" stroke-width="4" />
                <path class="opacity-75" fill="currentColor" d="M4 12a8 8 0 018-8V0C5.373 0 0 5.373 0 12h4z" />
              </svg>
              <svg v-else class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 10v6m0 0l-3-3m3 3l3-3m2 8H7a2 2 0 01-2-2V5a2 2 0 012-2h5.586a1 1 0 01.707.293l5.414 5.414a1 1 0 01.293.707V19a2 2 0 01-2 2z" />
              </svg>
              <span class="hidden sm:inline">导出 PDF</span>
            </button>
            <button aria-label="关闭报告详情"
              type="button"
              class="px-4 py-3.5 text-gray-400 transition-colors hover:text-gray-600"
              @click="closeDetail"
            >
              <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M6 18L18 6M6 6l12 12" />
              </svg>
            </button>
          </div>

          <!-- Tab Content: Evaluation -->
          <div v-if="activeTab === 'evaluation'" class="flex-1 overflow-y-auto px-6 py-6 sm:px-8">
            <!-- Score circle -->
            <div class="mb-8 text-center">
              <div
                class="mx-auto mb-3 flex h-24 w-24 items-center justify-center rounded-full text-3xl font-extrabold text-white shadow-lg"
                :style="{ background: `linear-gradient(135deg, ${getEvalScoreColor(animatedScore)}, ${getEvalScoreColor(animatedScore)}dd)` }"
              >
                {{ animatedScore }}
              </div>
              <span class="rounded-full px-3 py-1 text-xs font-bold text-white" :style="{ background: getEvalScoreColor(detailEvaluation.totalScore) }">
                {{ getEvalScoreLabel(detailEvaluation.totalScore) }}
              </span>
              <h2 class="mt-3 text-lg font-extrabold text-gray-800">
                面试评估报告
                <span
                  v-if="detailIsRetrain"
                  class="ml-2 rounded-full bg-orange-100 px-2 py-0.5 text-xs font-extrabold text-orange-600"
                >
                  专项练习
                </span>
              </h2>
              <!-- T-17：报告口径（轮次 · 覆盖数 · 完成度） -->
              <p class="mt-1 text-xs font-bold text-gray-400">
                {{ detailTurnCount }} 轮
                <template v-if="detailEvaluation?.coveragePlan?.length">
                  · 覆盖 {{ detailCoveredCount }}/{{ detailEvaluation.coveragePlan.length }} 项能力
                </template>
                <template v-if="detailCompletionRate !== null">
                  · 完成度 {{ detailCompletionRate }}%
                </template>
              </p>
            </div>

            <!-- T-15：参考答法（后台异步生成，骨架占位） -->
            <SampleAnswerPanel
              v-if="detailVisible && detailSessionInfo?.featureFlags?.prescriptionReport && detailSessionId && sampleAnswerDimensions.length"
              :session-id="detailSessionId"
              :dimension-names="sampleAnswerDimensions"
              class="mb-6"
            />

            <!-- T-14：降级说明（预检未完成 → 固定轮次，覆盖率不参与结论） -->
            <div
              v-if="detailEvaluation.sessionDegraded"
              class="mb-4 rounded-2xl border border-amber-100 bg-amber-50/80 p-4"
            >
              <h3 class="mb-1 text-sm font-extrabold text-amber-700">本场按固定轮次进行</h3>
              <p class="text-xs font-medium leading-relaxed text-amber-700/90">
                {{
                  detailEvaluation.sessionDegradedNotice ||
                  '资料预检未完成或功能位未放开，本场按固定轮次进行；评分不参考岗位能力覆盖清单，覆盖率不参与本次结论。'
                }}
              </p>
            </div>

            <!-- IM-08：岗位能力覆盖率（降级场次不展示，避免误导） -->
            <div
              v-if="detailEvaluation.coveragePlan?.length && !detailEvaluation.sessionDegraded"
              class="mb-6 rounded-2xl border border-teal-100 bg-teal-50/60 p-4"
            >
              <div class="flex items-center justify-between">
                <h3 class="text-sm font-extrabold text-teal-700">岗位能力覆盖</h3>
                <span class="text-xs font-extrabold text-teal-600">
                  覆盖率 {{ detailEvaluation.coverageRate ?? 0 }}%
                </span>
              </div>
              <div class="mt-3 space-y-2">
                <div
                  v-for="(item, index) in detailEvaluation.coveragePlan"
                  :key="index"
                  class="flex items-start gap-2 rounded-xl bg-white/80 px-3 py-2"
                >
                  <span
                    class="mt-0.5 h-2 w-2 shrink-0 rounded-full"
                    :class="item.covered ? 'bg-emerald-400' : 'bg-gray-300'"
                  />
                  <div class="min-w-0 flex-1">
                    <p class="text-xs font-extrabold text-gray-700">{{ item.ability }}</p>
                    <p v-if="item.covered" class="mt-0.5 text-xs leading-relaxed text-gray-500">
                      <span v-if="item.turnNo">第 {{ item.turnNo }} 轮 · </span>{{ item.performance || '已覆盖' }}
                    </p>
                    <p v-else class="mt-0.5 text-xs font-bold text-gray-400">本场未覆盖到</p>
                  </div>
                </div>
              </div>
              <p class="mt-2 text-xs font-bold text-teal-600/80">
                覆盖率低的项说明面试没有问到或你没展开，建议下次面试前主动准备。
              </p>
            </div>

            <!-- Dimensions -->
            <div v-if="detailEvaluation.dimensions?.length" class="mb-6 space-y-4">
              <div v-for="(dim, i) in detailEvaluation.dimensions" :key="dim.name">
                <div class="mb-1 flex items-center justify-between text-sm">
                  <span class="font-bold text-gray-700">{{ dim.name }}</span>
                  <span
                    class="text-xs font-bold"
                    :class="dim.evidenceInsufficient || dim.score === null ? 'text-gray-400' : 'text-gray-500'"
                  >
                    {{ dim.evidenceInsufficient || dim.score === null ? '证据不足，未给分' : `${dim.score} / ${dim.maxScore}` }}
                  </span>
                </div>
                <div class="h-2 w-full overflow-hidden rounded-full bg-gray-100">
                  <div
                    class="h-full rounded-full transition-all duration-700 ease-out"
                    :style="{
                      width:
                        barsVisible && dim.score !== null && dim.maxScore > 0
                          ? `${(dim.score / dim.maxScore) * 100}%`
                          : '0%',
                      background: computeBarColor(dim.score ?? 0, dim.maxScore),
                      transitionDelay: `${i * 100}ms`,
                    }"
                  />
                </div>
                <p v-if="dim.comment" class="mt-1 text-xs text-gray-500">{{ dim.comment }}</p>
                <!-- IM-09：证据锚点，展示引用片段并可直接跳到该会话继续查看 -->
                <div v-if="dim.evidence && dim.evidence.length" class="mt-1.5 flex flex-wrap gap-1.5">
                  <span
                    v-for="(item, evIndex) in dim.evidence"
                    :key="evIndex"
                    class="max-w-full truncate rounded-full border border-sky-200 bg-sky-50 px-2 py-0.5 text-xs font-bold text-sky-600"
                    :title="item.quote"
                  >
                    第 {{ item.turnNo }} 轮 · {{ item.quote }}
                  </span>
                </div>
              </div>
            </div>

            <!-- Summary -->
            <div class="mb-4 rounded-2xl bg-blue-50/80 p-4">
              <h3 class="mb-2 text-sm font-extrabold text-blue-600">总体评价</h3>
              <p class="text-sm leading-relaxed text-gray-700 whitespace-pre-wrap">{{ detailEvaluation.summary }}</p>
            </div>

            <!-- Highlights -->
            <div v-if="detailEvaluation.highlights" class="mb-4 rounded-2xl bg-emerald-50/80 p-4">
              <h3 class="mb-2 text-sm font-extrabold text-emerald-600">亮点</h3>
              <p class="text-sm leading-relaxed text-gray-700 whitespace-pre-wrap">{{ detailEvaluation.highlights }}</p>
            </div>

            <!-- Improvements -->
            <div v-if="detailEvaluation.improvements" class="mb-4 rounded-2xl bg-amber-50/80 p-4">
              <h3 class="mb-2 text-sm font-extrabold text-amber-600">改进方向</h3>
              <p class="text-sm leading-relaxed text-gray-700 whitespace-pre-wrap">{{ detailEvaluation.improvements }}</p>
            </div>

            <!-- T-17：节奏分区（各轮作答用时，只展示不入总分） -->
            <div v-if="detailPace.length" class="mb-4 rounded-2xl border border-indigo-100 bg-indigo-50/70 p-4">
              <h3 class="mb-2 text-sm font-extrabold text-indigo-700">
                答题节奏
                <span class="ml-1 rounded bg-white/70 px-1.5 py-0.5 text-xs font-bold text-indigo-500">
                  不计入总分
                </span>
              </h3>
              <div class="flex flex-wrap gap-2">
                <span
                  v-for="item in detailPace"
                  :key="item.turn"
                  class="rounded-lg border border-white bg-white/80 px-2.5 py-1 text-xs font-bold text-indigo-600"
                >
                  第 {{ item.turn }} 轮 · {{ Math.round(item.ms / 1000) }} 秒
                </span>
              </div>
            </div>

            <ReverseQaPanel v-if="detailVisible && detailSessionId" :session-id="detailSessionId" />

            <!-- T-17：由本场衍生（专项结论只在来源报告展示，不与全场次混排） -->
            <div v-if="derivedSessions.length" class="mb-4 rounded-2xl border border-orange-100 bg-orange-50/60 p-4">
              <h3 class="mb-2 text-sm font-extrabold text-orange-700">由本场衍生</h3>
              <div class="space-y-2">
                <button
                  v-for="item in derivedSessions"
                  :key="item.sessionId"
                  type="button"
                  class="flex w-full items-center justify-between rounded-xl border border-white bg-white/90 px-3 py-2 text-left transition hover:border-orange-200"
                  @click="openDerived(item.sessionId)"
                >
                  <span class="text-xs font-bold text-gray-600">{{ item.title }}</span>
                  <span class="text-xs font-extrabold text-orange-600">
                    {{ item.turnCount ?? 0 }} 轮 · {{ item.totalScore ?? '—' }} 分
                  </span>
                </button>
              </div>
            </div>

            <!-- T-10：训练辅助中性标注，不做贬义表述 -->
            <div
              v-if="trainingTotals"
              class="mb-4 rounded-2xl border border-sky-100 bg-sky-50/70 p-4"
            >
              <h3 class="mb-1 text-sm font-extrabold text-sky-700">训练辅助</h3>
              <p class="text-xs font-medium leading-relaxed text-sky-700/90">
                本场使用提示 {{ trainingTotals.hint }} 次、跳过 {{ trainingTotals.skip }} 次。
                <template v-if="trainingTotals.abilities.length">
                  跳过涉及：{{ trainingTotals.abilities.join('、') }}。
                </template>
                使用过辅助的轮次评级上限为「待改进」，辅助记录本身不计入总分。
              </p>
            </div>

            <!-- T-16：专项未完成标注 -->
            <div
              v-if="detailEvaluation.retrainNotice"
              class="mb-4 rounded-2xl border border-orange-100 bg-orange-50/80 p-4"
            >
              <h3 class="mb-1 text-sm font-extrabold text-orange-700">专项练习未完成</h3>
              <p class="text-xs font-medium text-orange-700/90">{{ detailEvaluation.retrainNotice }}</p>
            </div>

            <!-- Suggestion -->
            <div v-if="detailEvaluation.suggestion" class="mb-4 rounded-2xl bg-violet-50/80 p-4">
              <h3 class="mb-2 text-sm font-extrabold text-violet-600">学习建议</h3>
              <p class="text-sm leading-relaxed text-gray-700 whitespace-pre-wrap">{{ detailEvaluation.suggestion }}</p>
            </div>

            <!-- Resume Advice -->
            <div v-if="detailEvaluation.resumeAdvice" class="rounded-2xl border border-teal-200 bg-teal-50/80 p-4">
              <h3 class="mb-2 text-sm font-extrabold text-teal-600">简历优化建议</h3>
              <p class="text-sm leading-relaxed text-gray-700 whitespace-pre-wrap">{{ detailEvaluation.resumeAdvice }}</p>
            </div>
          </div>

          <!-- Tab Content: Replay -->
          <div v-else-if="activeTab === 'replay'" class="flex-1 overflow-hidden">
            <InterviewReplayTab :messages="detailMessages" />
          </div>
    </template>
  </AppModal>
</template>
