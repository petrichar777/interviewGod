<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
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
import { getScoreLabel, getScoreLevel } from '@/utils/score'
import { showErrorToast } from '@/utils/toast'
import { track } from '@/utils/track'

type ModeFilter = '' | 'COMPREHENSIVE' | 'ALGORITHM'
type ReportTab = 'overview' | 'ability' | 'replay' | 'plan'

const route = useRoute()
const router = useRouter()

// ── 分数等级配色：阈值统一来自 utils/score.ts（getScoreLevel / getScoreLabel），颜色加深满足对比度 ──
const LEVEL_ACCENT: Record<
  ReturnType<typeof getScoreLevel>,
  { text: string; ring: string; badge: string; card: string }
> = {
  excellent: {
    text: 'text-emerald-700',
    ring: '#047857',
    badge: 'border-emerald-200 bg-emerald-50 text-emerald-800',
    card: 'border-emerald-200 bg-emerald-50/70',
  },
  good: {
    text: 'text-blue-700',
    ring: '#1d4ed8',
    badge: 'border-blue-200 bg-blue-50 text-blue-800',
    card: 'border-blue-200 bg-blue-50/70',
  },
  fair: {
    text: 'text-amber-800',
    ring: '#b45309',
    badge: 'border-amber-200 bg-amber-50 text-amber-800',
    card: 'border-amber-200 bg-amber-50/70',
  },
  weak: {
    text: 'text-red-700',
    ring: '#b91c1c',
    badge: 'border-red-200 bg-red-50 text-red-800',
    card: 'border-red-200 bg-red-50/70',
  },
  none: {
    text: 'text-gray-600',
    ring: '#6b7280',
    badge: 'border-gray-200 bg-gray-100 text-gray-700',
    card: 'border-gray-200 bg-gray-50',
  },
}
function scoreAccent(score: number | null | undefined) {
  return LEVEL_ACCENT[getScoreLevel(score)] ?? LEVEL_ACCENT.none
}
function dimBarClass(score: number | null | undefined, maxScore: number) {
  if (score == null || maxScore <= 0) return 'bg-gray-300'
  const ratio = score / maxScore
  if (ratio >= 0.75) return 'bg-emerald-600'
  if (ratio >= 0.5) return 'bg-amber-600'
  return 'bg-red-600'
}

// ===================== 列表视图 =====================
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

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize.value)))
const canPrev = computed(() => page.value > 1)
const canNext = computed(() => page.value < totalPages.value)
const listReady = computed(() => !loading.value && !error.value)
const empty = computed(() => listReady.value && total.value === 0)
const hasScored = computed(() => scoredCount.value > 0)

const stats = computed(() => ({
  count: total.value,
  scoredCount: scoredCount.value,
  avgScore: avgScore.value,
  maxScore: maxScore.value,
}))

const modeScopeLabel = computed(() => (modeFilter.value === 'ALGORITHM' ? '算法面试' : modeFilter.value === 'COMPREHENSIVE' ? '综合面试' : '全部面试'))
const emptyTitle = computed(() => (modeFilter.value ? `当前筛选（${modeScopeLabel.value}）下暂无面试记录` : '还没有面试记录'))
const emptyDesc = computed(() =>
  modeFilter.value
    ? '可以切换回全部面试查看其他场次，或重新开始一场模拟面试。'
    : '完成一场 AI 模拟面试后，完整评估、能力证据与改进建议会出现在这里，随时可以回看。',
)

// ── 趋势图 ──
const trendScores = ref<ReportItem[]>([])
const trendLoading = ref(false)
const chartWidth = 600
const chartHeight = 150
const chartPad = { top: 14, right: 20, bottom: 28, left: 38 }
const trendExpanded = ref(!isNarrowViewport())

function isNarrowViewport(): boolean {
  if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') return false
  return window.matchMedia('(max-width: 639px)').matches
}

function toggleTrend() {
  trendExpanded.value = !trendExpanded.value
}

interface ChartPoint {
  x: number
  y: number
  score: number
  date: string
  title: string
  turnCount?: number | null
  coverageRate?: number | null
}

const chartPoints = computed<ChartPoint[]>(() => {
  const scored = trendScores.value.filter((r) => r.totalScore != null)
  if (scored.length === 0) return []
  const plotW = chartWidth - chartPad.left - chartPad.right
  const plotH = chartHeight - chartPad.top - chartPad.bottom
  return scored.map((r, i) => ({
    x: chartPad.left + (scored.length === 1 ? plotW / 2 : (i / (scored.length - 1)) * plotW),
    y: chartPad.top + (1 - Math.min(Math.max((r.totalScore ?? 0), 0), 100) / 100) * plotH,
    score: r.totalScore ?? 0,
    date: formatDateShort(r.finishedAt),
    title: r.title,
    turnCount: r.turnCount != null && r.turnCount > 0 ? r.turnCount : null,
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
  const bottom = chartHeight - chartPad.bottom
  const last = chartPoints.value[chartPoints.value.length - 1]
  const first = chartPoints.value[0]
  return `${chartLinePath.value} L ${last.x} ${bottom} L ${first.x} ${bottom} Z`
})
const chartYLabels = [0, 20, 40, 60, 80, 100]
const hoveredIndex = ref<number | null>(null)
const xLabelStep = computed(() => Math.max(1, Math.ceil(chartPoints.value.length / 6)))
const hoveredPoint = computed(() => {
  const index = hoveredIndex.value
  if (index == null) return null
  const point = chartPoints.value[index]
  if (!point) return null
  return {
    ...point,
    left: `${(point.x / chartWidth) * 100}%`,
    top: `${(point.y / chartHeight) * 100}%`,
  }
})

/** T-17：最近两场轮次差 ≥3 时提示（分数差异可能来自被追问的深度不同）。 */
const turnGapNotice = computed(() => {
  const scored = trendScores.value.filter((r) => r.totalScore != null && r.turnCount != null && r.turnCount > 0)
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
    // 趋势图为补充信息：读取失败不阻断列表（列表仍可正常查看）
  } finally {
    trendLoading.value = false
  }
}

function getModeLabel(mode?: string | null) {
  return mode === 'ALGORITHM' ? '算法面试' : '综合面试'
}

function getStyleLabel(style?: string | null) {
  return style === 'PRESSURE' ? '压力式' : '引导式'
}

function formatTime(value?: string | null) {
  if (!value) return '暂无记录'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
}

function formatDateTime(value?: string | null) {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')} ${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
}

function formatDateShort(value?: string | null) {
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

function onModeFilterChange(value: ModeFilter) {
  modeFilter.value = value
  page.value = 1
  fetchReports()
}

function prevPage() {
  if (canPrev.value) {
    page.value -= 1
    fetchReports()
  }
}

function nextPage() {
  if (canNext.value) {
    page.value += 1
    fetchReports()
  }
}

function goPage(n: number) {
  if (n === page.value) return
  page.value = n
  fetchReports()
}

function clearOpenTimer() {
  if (reportOpenTimer) {
    clearTimeout(reportOpenTimer)
    reportOpenTimer = undefined
  }
  if (highlightTimer) {
    clearTimeout(highlightTimer)
    highlightTimer = undefined
  }
  highlightedTurn.value = null
}

onBeforeUnmount(() => {
  detailSeq += 1
  clearOpenTimer()
})

onMounted(() => {
  fetchReports()
  fetchTrendScores()
})

function goSetup() {
  router.push('/app/interview/setup')
}

// ===================== 单场报告阅读视图（/app/reports?sessionId=...） =====================
const detailSessionId = ref<number | null>(null)
const detailTitle = ref('')
const detailSeed = ref<Partial<ReportItem> | null>(null)
const detailEvaluation = ref<EvaluateResult | null>(null)
const detailMessages = ref<InterviewMessage[]>([])
const detailSessionInfo = ref<InterviewSessionInfoResponse | null>(null)
const detailLoading = ref(false)
const detailError = ref('')
const detailUnevaluated = ref(false)
/** F03：消息明细与会话计划独立加载状态，任一部分失败不拖垮整份报告，也不伪装成真实零值 */
type DetailLoadState = 'idle' | 'loading' | 'ready' | 'error'
const messagesState = ref<DetailLoadState>('idle')
const messagesError = ref('')
const sessionState = ref<DetailLoadState>('idle')
const sessionError = ref('')
const derivedSessions = ref<DerivedSessions['items']>([])
const activeTab = ref<ReportTab>('overview')
const exporting = ref(false)

let detailSeq = 0
let reportOpenTimer: ReturnType<typeof setTimeout> | undefined
const loadedSessionId = ref<number | null>(null)

/**
 * 统一校验 seed（N02）：只允许与指定场次匹配的种子。
 * 优先级：当前场次的手动 seed（列表点击 / 衍生专项）→ 同场次的记录列表项（回退/前进后重新取得）；
 * 不匹配一律视为无种子，禁止跨场次借用轮数、模式、风格、日期或标题。
 */
function resolveSeedForSession(sessionId: number): Partial<ReportItem> | null {
  const manualSeed = detailSeed.value
  if (manualSeed && manualSeed.sessionId === sessionId) return manualSeed
  return reports.value.find((item) => item.sessionId === sessionId) ?? null
}

/** 当前阅读场次对应的权威列表 seed；跨场次时自动失效 */
const currentSeed = computed<Partial<ReportItem> | null>(() => {
  const sessionId = detailSessionId.value
  if (sessionId == null) return null
  return resolveSeedForSession(sessionId)
})

const displayTitle = computed(() => {
  const fromInfo = detailSessionInfo.value?.title?.trim()
  if (fromInfo) return fromInfo
  const fromSeed = currentSeed.value?.title?.trim()
  if (fromSeed) return fromSeed
  if (detailTitle.value.trim()) return detailTitle.value.trim()
  return sessionState.value === 'error' ? '模拟面试报告（标题未知）' : '模拟面试报告'
})
const detailMode = computed(() => detailSessionInfo.value?.mode || currentSeed.value?.mode || '')
const detailStyle = computed(() => detailSessionInfo.value?.style || currentSeed.value?.style || '')
const detailFinishedAt = computed(() => detailSessionInfo.value?.finishedAt || currentSeed.value?.finishedAt || '')

const sessionInfoReady = computed(() => sessionState.value === 'ready')

/** 消息明细中按用户消息 turnNo 去重得到的作答轮数 */
const messageTurnCount = computed(() => {
  const turns = new Set<number>()
  for (const message of detailMessages.value) {
    if (message.role === 'USER' && typeof message.turnNo === 'number') turns.add(message.turnNo)
  }
  return turns.size
})

/**
 * 作答轮数口径（F03）：
 * - 消息明细已加载且非空 → 以明细为准（source=messages）
 * - 明细加载失败，或旧场次明细为空但记录列表带轮数 → 使用记录列表的权威轮数（source=list，界面标注「列表口径」）
 * - 两者都不可用 → count=null（显示未知，不当作 0 轮）
 */
const detailTurnInfo = computed<{ count: number | null; source: 'messages' | 'list' | 'unknown' }>(() => {
  const rawSeedTurns =
    typeof currentSeed.value?.turnCount === 'number' && Number.isFinite(currentSeed.value.turnCount)
      ? (currentSeed.value.turnCount as number)
      : null
  // 已完成且有评估的场次不可能真实为 0 轮；0 只代表历史记录缺少可统计的消息行，按未知处理而非伪造 0 轮
  const seedTurns = rawSeedTurns != null && rawSeedTurns > 0 ? rawSeedTurns : null
  if (messagesState.value === 'ready') {
    if (detailMessages.value.length > 0) {
      if (messageTurnCount.value > 0) return { count: messageTurnCount.value, source: 'messages' }
      if (seedTurns != null) return { count: seedTurns, source: 'list' }
      return { count: null, source: 'unknown' }
    }
    if (seedTurns != null) return { count: seedTurns, source: 'list' }
    return { count: null, source: 'unknown' }
  }
  if (messagesState.value === 'error') {
    if (seedTurns != null) return { count: seedTurns, source: 'list' }
    return { count: null, source: 'unknown' }
  }
  return { count: null, source: 'unknown' }
})

/** 旧场次有评估但对话明细缺失/轮次为 0：说明数据来源缺口，保留原评估分值，不用 0 轮/0% 伪装正常值 */
const detailTurnMissingNote = computed(() => {
  if (detailTurnInfo.value.count !== null) return ''
  if (messagesState.value !== 'ready' || detailMessages.value.length > 0) return ''
  if (!detailEvaluation.value) return ''
  return '该历史报告缺少可统计的对话明细，作答轮次与完成度暂无法还原；分数与评估内容仍按原记录展示，未改写原始统计。'
})

const detailTurnFactText = computed(() => {
  const info = detailTurnInfo.value
  if (info.count == null) return '作答轮次未知'
  return info.source === 'list' ? `作答 ${info.count} 轮（列表口径）` : `作答 ${info.count} 轮`
})

const detailTurnCountText = computed(() => {
  const info = detailTurnInfo.value
  if (info.count == null) return '轮次未知'
  return info.source === 'list' ? `${info.count} 轮 · 列表口径` : `${info.count} 轮`
})

const detailCoveredCount = computed(() => {
  const plan = detailEvaluation.value?.coveragePlan ?? []
  return plan.filter((item) => item.covered).length
})

/** 计划轮次只取会话信息里的轮次计划；会话信息未就绪或无计划时为未知，不用实际轮数回填分母 */
const detailPlannedTurns = computed<number | null>(() => {
  if (!sessionInfoReady.value) return null
  const plan = detailSessionInfo.value?.turnPlan
  if (typeof plan?.totalTurns === 'number' && plan.totalTurns > 0) return plan.totalTurns
  return null
})

/**
 * 完成度：计划轮次与作答轮次均有明确来源时才计算。
 * 既有完整覆盖规则（FINISHED + 非专项 + 覆盖清单全部覆盖 → 100%）保留，但需会话信息已读取。
 */
const detailCompletionRate = computed<number | null>(() => {
  const evaluation = detailEvaluation.value
  if (!evaluation) return null
  if (
    sessionInfoReady.value &&
    detailSessionInfo.value?.status === 'FINISHED' &&
    !detailIsRetrain.value &&
    evaluation.coveragePlan?.length &&
    detailCoveredCount.value === evaluation.coveragePlan.length
  ) {
    return 100
  }
  const planned = detailPlannedTurns.value
  const turns = detailTurnInfo.value.count
  if (!planned || turns == null) return null
  return Math.min(100, Math.round((turns / planned) * 100))
})

const detailPace = computed(() => {
  const durations = detailSessionInfo.value?.questionDurations ?? {}
  return Object.entries(durations)
    .map(([turn, ms]) => ({ turn: Number(turn), ms: Number(ms) }))
    .filter((item) => Number.isFinite(item.turn) && Number.isFinite(item.ms) && item.ms > 0)
    .sort((a, b) => a.turn - b.turn)
})

const detailIsRetrain = computed(() => detailSessionInfo.value?.retrain === true || detailEvaluation.value?.retrainSession === true)

/** T-10：提示/跳过次数，全为 0 时不占版面 */
const trainingTotals = computed(() => {
  const summary = detailSessionInfo.value?.trainingSummary
  if (!summary) return null
  const hint = summary.hintCount ?? 0
  const skip = summary.skipCount ?? 0
  if (hint === 0 && skip === 0) return null
  return { hint, skip, abilities: summary.skippedAbilities ?? [] }
})

/** 按得分展示全部维度，不改变原报告顺序。 */
const sampleAnswerDimensions = computed(() => {
  const dims = (detailEvaluation.value?.dimensions ?? [])
    .filter((dim) => dim?.name?.trim())
    .sort((a, b) => (a.score ?? Infinity) - (b.score ?? Infinity))
  return dims.map((dim) => dim.name)
})

const scoreTotal = computed(() => detailEvaluation.value?.totalScore ?? null)
const totalAccent = computed(() => scoreAccent(scoreTotal.value))
const totalLabel = computed(() => getScoreLabel(scoreTotal.value))
const RING_RADIUS = 52
const RING_CIRC = 2 * Math.PI * RING_RADIUS
const ringOffset = computed(() => {
  const score = Math.max(0, Math.min(100, scoreTotal.value ?? 0))
  return (RING_CIRC * (1 - score / 100)).toFixed(1)
})

/** 覆盖摘要：降级场次不展示覆盖率（不参与结论） */
const coverageSummary = computed(() => {
  const evaluation = detailEvaluation.value
  if (!evaluation || evaluation.sessionDegraded) return ''
  const plan = evaluation.coveragePlan ?? []
  if (!plan.length) return ''
  const covered = plan.filter((item) => item.covered).length
  const rate = typeof evaluation.coverageRate === 'number' ? evaluation.coverageRate : Math.round((covered / plan.length) * 100)
  return `岗位能力覆盖 ${covered} / ${plan.length} 项（${rate}%）`
})

function normalizeMessageRole(role: string): InterviewMessage['role'] {
  if (role === 'user') return 'USER'
  if (role === 'system') return 'SYSTEM'
  return 'AI'
}

function clearDetailContent() {
  detailEvaluation.value = null
  detailMessages.value = []
  detailSessionInfo.value = null
  derivedSessions.value = []
  detailError.value = ''
  detailUnevaluated.value = false
  detailTitle.value = ''
  loadedSessionId.value = null
  messagesState.value = 'idle'
  messagesError.value = ''
  sessionState.value = 'idle'
  sessionError.value = ''
}

function errorText(error: unknown, fallback: string) {
  return error instanceof Error && error.message ? error.message : fallback
}

function mapSessionMessages(list: InterviewSessionMessage[] | null | undefined): InterviewMessage[] {
  return (list ?? []).map((msg: InterviewSessionMessage): InterviewMessage => ({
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
}

/** F03：仅重试对话回放（不重新请求报告详情，不影响已展示的评分与证据） */
async function retryMessages() {
  const id = detailSessionId.value
  if (!id || messagesState.value === 'loading') return
  const seq = detailSeq
  messagesState.value = 'loading'
  messagesError.value = ''
  try {
    const list = await listInterviewMessages(id)
    if (seq !== detailSeq || detailSessionId.value !== id) return
    detailMessages.value = mapSessionMessages(list)
    messagesState.value = 'ready'
  } catch (err) {
    if (seq !== detailSeq || detailSessionId.value !== id) return
    messagesState.value = 'error'
    messagesError.value = errorText(err, '获取对话记录失败')
  }
}

/** F03：仅重试会话信息（轮次计划/节奏/训练辅助），不重新请求报告详情 */
async function retrySessionInfo() {
  const id = detailSessionId.value
  if (!id || sessionState.value === 'loading') return
  const seq = detailSeq
  sessionState.value = 'loading'
  sessionError.value = ''
  try {
    const info = await getInterviewSessionInfo(id)
    if (seq !== detailSeq || detailSessionId.value !== id) return
    detailSessionInfo.value = info
    sessionState.value = 'ready'
    if (!detailTitle.value && info?.title) detailTitle.value = info.title
  } catch (err) {
    if (seq !== detailSeq || detailSessionId.value !== id) return
    sessionState.value = 'error'
    sessionError.value = errorText(err, '获取会话信息失败')
  }
}

function resetDetailState() {
  detailSeq += 1
  if (reportOpenTimer) {
    clearTimeout(reportOpenTimer)
    reportOpenTimer = undefined
  }
  detailSessionId.value = null
  detailSeed.value = null
  detailLoading.value = false
  activeTab.value = 'overview'
  clearDetailContent()
}

function scrollPageTop() {
  if (typeof window !== 'undefined' && typeof window.scrollTo === 'function') {
    window.scrollTo({ top: 0, behavior: 'auto' })
  }
}

/**
 * 加载单场报告（页内阅读视图）。
 * 路由 query 是唯一入口：/app/reports?sessionId=...；列表筛选与页码保留在本组件内。
 */
async function loadDetail(sessionId: number, force = false) {
  if (!force && loadedSessionId.value === sessionId && detailEvaluation.value && !detailError.value) {
    detailSessionId.value = sessionId
    return
  }
  const seq = (detailSeq += 1)
  if (reportOpenTimer) clearTimeout(reportOpenTimer)
  clearDetailContent()
  detailSessionId.value = sessionId
  detailLoading.value = true
  activeTab.value = 'overview'
  scrollPageTop()
  // N02：跨场次加载先丢弃上一场的手动 seed，再按 sessionId 重新解析（必要时回落到同场次的列表项）
  if (detailSeed.value && detailSeed.value.sessionId !== sessionId) {
    detailSeed.value = null
  }
  const seed = resolveSeedForSession(sessionId)
  detailTitle.value = seed?.title || ''
  const fromList = !!seed
  messagesState.value = 'loading'
  sessionState.value = 'loading'
  try {
    // 三个数据源独立收敛：只有评估详情失败才整页失败；消息/会话失败分别标注并支持单独重试
    const [evaluationResult, messagesResult, sessionInfoResult] = await Promise.allSettled([
      getReportDetail(sessionId),
      listInterviewMessages(sessionId),
      getInterviewSessionInfo(sessionId),
    ])
    if (seq !== detailSeq || detailSessionId.value !== sessionId) return
    if (evaluationResult.status === 'rejected') throw evaluationResult.reason
    const evaluation = evaluationResult.value
    if (sessionInfoResult.status === 'fulfilled') {
      const sessionInfo = sessionInfoResult.value
      detailSessionInfo.value = sessionInfo
      sessionState.value = 'ready'
      if (!detailTitle.value && sessionInfo?.title) detailTitle.value = sessionInfo.title
    } else {
      detailSessionInfo.value = null
      sessionState.value = 'error'
      sessionError.value = errorText(sessionInfoResult.reason, '获取会话信息失败')
    }
    if (messagesResult.status === 'fulfilled') {
      detailMessages.value = mapSessionMessages(messagesResult.value)
      messagesState.value = 'ready'
    } else {
      detailMessages.value = []
      messagesState.value = 'error'
      messagesError.value = errorText(messagesResult.reason, '获取对话记录失败')
    }
    try {
      const derived = await getDerivedSessions(sessionId)
      if (seq !== detailSeq || detailSessionId.value !== sessionId) return
      derivedSessions.value = derived.items ?? []
    } catch {
      derivedSessions.value = []
    }
    if (seq !== detailSeq || detailSessionId.value !== sessionId) return
    detailEvaluation.value = evaluation
    loadedSessionId.value = sessionId
    if (fromList) {
      reportOpenTimer = setTimeout(() => {
        if (detailSessionId.value === sessionId && detailEvaluation.value) {
          track('interview_report_opened', { sessionKey: sessionId, props: { source: 'list' } })
        }
      }, 3000)
    }
  } catch (err) {
    if (seq !== detailSeq || detailSessionId.value !== sessionId) return
    const code = (err as { code?: number })?.code
    if (code === 40401) {
      // 整场未评估与「缺维度 / 证据不足」分开提示
      detailUnevaluated.value = true
      detailError.value = '本场面试尚未生成评估报告（整场未评估），暂无法查看维度与点评。'
    } else {
      detailError.value = err instanceof Error && err.message ? err.message : '获取报告详情失败，请稍后重试。'
    }
  } finally {
    if (seq === detailSeq) detailLoading.value = false
  }
}

function openDetail(item: ReportItem) {
  detailSeed.value = { ...item }
  if (detailSessionId.value === item.sessionId) {
    void loadDetail(item.sessionId)
    return
  }
  void router.push({ path: '/app/reports', query: { sessionId: String(item.sessionId) } })
}

/** T-17：打开衍生专项的详情（专项报告单独看，不进全局列表） */
function openDerived(sessionId: number, title?: string | null) {
  // 只带同场次且已知的标题；模式/风格/日期/轮数以该场次会话信息与列表为准，不用占位值冒充
  detailSeed.value = { sessionId, title: title?.trim() || '专项练习' }
  void router.push({ path: '/app/reports', query: { sessionId: String(sessionId) } })
}

function closeDetail() {
  void router.push({ path: '/app/reports' })
}

function retryDetail() {
  if (detailSessionId.value) void loadDetail(detailSessionId.value, true)
}

function goChatForEvaluation() {
  const id = detailSessionId.value
  if (!id) return
  const mode = detailMode.value === 'ALGORITHM' ? 'algorithm' : 'comprehensive'
  void router.push(`/app/interview/${id}?mode=${mode}`)
}

function querySessionId(): number | null {
  const raw = route.query.sessionId
  const text = Array.isArray(raw) ? raw[0] : raw
  const sessionId = Number(text)
  if (!text || !Number.isFinite(sessionId) || sessionId <= 0) return null
  return sessionId
}

watch(
  () => route.query.sessionId,
  () => {
    const sessionId = querySessionId()
    if (!sessionId) {
      resetDetailState()
      return
    }
    if (detailSessionId.value !== sessionId || (!detailEvaluation.value && !detailLoading.value && !detailError.value)) {
      void loadDetail(sessionId)
    }
  },
  { immediate: true },
)

function onKeyOpen(item: ReportItem, event: KeyboardEvent) {
  event.preventDefault()
  openDetail(item)
}

// ── 标签切换 / 证据定位 / 导出 ──
function switchTab(tab: ReportTab) {
  activeTab.value = tab
}

const TABS: Array<{ key: ReportTab; label: string }> = [
  { key: 'overview', label: '综合评估' },
  { key: 'ability', label: '能力分析' },
  { key: 'replay', label: '面试回放' },
  { key: 'plan', label: '改进计划' },
]

const highlightedTurn = ref<number | null>(null)
let highlightTimer: ReturnType<typeof setTimeout> | undefined

function jumpToTurn(turnNo: number) {
  highlightedTurn.value = turnNo
  activeTab.value = 'replay'
  if (highlightTimer) clearTimeout(highlightTimer)
  highlightTimer = setTimeout(() => {
    highlightedTurn.value = null
  }, 2400)
  void nextTick().then(() => {
    const target = document.querySelector(`#report-replay [data-turn-no="${turnNo}"]`) as HTMLElement | null
    if (target && typeof target.scrollIntoView === 'function') {
      target.scrollIntoView({ behavior: 'smooth', block: 'center' })
    }
  })
}

async function handleExportPdf() {
  if (exporting.value || !detailSessionId.value) return
  exporting.value = true
  try {
    await downloadReportPdf(detailSessionId.value)
  } catch (err) {
    showErrorToast(err instanceof Error && err.message ? err.message : '导出失败，请稍后重试。', '导出失败', 'top-right')
  } finally {
    exporting.value = false
  }
}
</script>

<template>
  <!-- ==================== 单场报告阅读视图（/app/reports?sessionId=...） ==================== -->
  <main v-if="detailSessionId" class="mx-auto w-full max-w-[1080px] px-4 py-5 sm:px-6 lg:px-8 lg:py-8">
    <!-- 页首：唯一完整标题 + 元信息 + 导出（不再叠加第二个标题） -->
    <div class="mb-4 flex flex-wrap items-start justify-between gap-3">
      <div class="flex min-w-0 flex-1 items-start gap-2.5">
        <button
          type="button"
          class="flex h-11 w-11 flex-shrink-0 items-center justify-center rounded-xl border border-gray-200 bg-white text-gray-700 shadow-sm transition hover:bg-gray-50"
          aria-label="返回面试记录"
          title="返回面试记录"
          @click="closeDetail"
        >
          <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M10 19l-7-7m0 0l7-7m-7 7h18" />
          </svg>
        </button>
        <div class="min-w-0">
          <h1 :title="displayTitle" class="break-words text-lg font-extrabold leading-snug tracking-tight text-gray-900 sm:text-xl">
            {{ displayTitle }}
          </h1>
          <div class="mt-1 flex flex-wrap items-center gap-1.5 text-xs font-bold">
            <span v-if="detailMode" class="rounded-md border border-violet-200 bg-violet-50 px-2 py-0.5 text-violet-800">
              {{ getModeLabel(detailMode) }}
            </span>
            <span v-if="detailStyle" class="rounded-md border border-orange-200 bg-orange-50 px-2 py-0.5 text-orange-800">
              {{ getStyleLabel(detailStyle) }}
            </span>
            <span v-if="detailIsRetrain" class="rounded-md border border-amber-200 bg-amber-50 px-2 py-0.5 text-amber-800">
              专项练习
            </span>
            <span v-if="detailFinishedAt" class="text-gray-600">{{ formatDateTime(detailFinishedAt) }}</span>
          </div>
        </div>
      </div>
      <button
        type="button"
        class="inline-flex h-11 flex-shrink-0 items-center gap-1.5 rounded-xl border border-violet-200 bg-violet-50 px-4 text-sm font-extrabold text-violet-800 shadow-sm transition hover:bg-violet-100 disabled:cursor-not-allowed disabled:opacity-60"
        :disabled="exporting || !detailEvaluation"
        @click="handleExportPdf"
      >
        <svg v-if="exporting" class="h-4 w-4 animate-spin" fill="none" viewBox="0 0 24 24" aria-hidden="true">
          <circle class="opacity-25" cx="12" cy="12" r="10" stroke="currentColor" stroke-width="4" />
          <path class="opacity-75" fill="currentColor" d="M4 12a8 8 0 018-8V0C5.373 0 0 5.373 0 12h4z" />
        </svg>
        <svg v-else class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 10v6m0 0l-3-3m3 3l3-3m2 8H7a2 2 0 01-2-2V5a2 2 0 012-2h5.586a1 1 0 01.707.293l5.414 5.414a1 1 0 01.293.707V19a2 2 0 01-2 2z" />
        </svg>
        {{ exporting ? '导出中...' : '导出 PDF' }}
      </button>
    </div>

    <!-- 加载中骨架 -->
    <div v-if="detailLoading" class="space-y-4" role="status" aria-label="正在加载评估详情">
      <div class="rounded-3xl border border-white bg-white/85 p-5 shadow-card sm:p-6">
        <div class="flex flex-col items-center gap-5 sm:flex-row">
          <div class="h-28 w-28 animate-pulse rounded-full bg-gray-100" />
          <div class="w-full flex-1">
            <div class="h-5 w-52 max-w-full animate-pulse rounded bg-gray-100" />
            <div class="mt-3 h-3 w-72 max-w-full animate-pulse rounded bg-gray-100" />
            <div class="mt-3 flex gap-2">
              <div class="h-7 w-24 animate-pulse rounded-full bg-gray-100" />
              <div class="h-7 w-24 animate-pulse rounded-full bg-gray-100" />
            </div>
          </div>
        </div>
      </div>
      <div class="rounded-3xl border border-white bg-white/85 p-5 shadow-card"><div class="h-4 w-32 animate-pulse rounded bg-gray-100" /><div class="mt-3 h-3 w-11/12 animate-pulse rounded bg-gray-100" /><div class="mt-2 h-3 w-9/12 animate-pulse rounded bg-gray-100" /></div>
      <div class="rounded-3xl border border-white bg-white/85 p-5 shadow-card"><div class="h-4 w-24 animate-pulse rounded bg-gray-100" /><div class="mt-3 h-2.5 w-full animate-pulse rounded-full bg-gray-100" /><div class="mt-3 h-2.5 w-full animate-pulse rounded-full bg-gray-100" /></div>
    </div>

    <!-- 加载失败 / 整场未评估 -->
    <section v-else-if="detailError" class="rounded-3xl border border-white bg-white/90 p-8 text-center shadow-raised backdrop-blur-md" role="alert">
      <div class="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl" :class="detailUnevaluated ? 'bg-amber-50 text-amber-700' : 'bg-red-50 text-red-700'">
        <svg class="h-7 w-7" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 9v2m0 4h.01M5.07 19h13.86a2 2 0 001.74-2.99L13.74 4a2 2 0 00-3.48 0L3.33 16.01A2 2 0 005.07 19z" />
        </svg>
      </div>
      <h2 class="mt-4 text-lg font-extrabold text-gray-900">{{ detailUnevaluated ? '本场面试尚未生成评估报告' : '报告加载失败' }}</h2>
      <p class="mx-auto mt-2 max-w-md text-sm font-medium leading-relaxed text-gray-600">{{ detailError }}</p>
      <div class="mt-5 flex flex-col justify-center gap-2 sm:flex-row">
        <button
          v-if="detailUnevaluated"
          type="button"
          class="inline-flex min-h-[48px] items-center justify-center rounded-2xl bg-gradient-to-r from-rose-600 to-orange-700 px-6 text-sm font-extrabold text-white shadow-[0_6px_18px_rgba(190,18,60,0.28)] transition hover:from-rose-700 hover:to-orange-800"
          @click="goChatForEvaluation"
        >
          去面试对话页生成评估
        </button>
        <button
          v-else
          type="button"
          class="inline-flex min-h-[48px] items-center justify-center rounded-2xl bg-gradient-to-r from-rose-600 to-orange-700 px-6 text-sm font-extrabold text-white shadow-[0_6px_18px_rgba(190,18,60,0.28)] transition hover:from-rose-700 hover:to-orange-800"
          @click="retryDetail"
        >
          重试
        </button>
        <button
          type="button"
          class="inline-flex min-h-[48px] items-center justify-center rounded-2xl border border-gray-300 bg-white px-6 text-sm font-extrabold text-gray-700 transition hover:bg-gray-50"
          @click="closeDetail"
        >
          返回面试记录
        </button>
      </div>
    </section>

    <!-- 报告正文 -->
    <template v-else-if="detailEvaluation">
      <!-- 必要事实常驻可见：降级 / 专项未完成 -->
      <div v-if="detailEvaluation.sessionDegraded" role="status" class="mb-3 rounded-2xl border border-amber-200 bg-amber-50/90 px-4 py-3 text-xs font-bold leading-relaxed text-amber-800">
        <span class="font-extrabold">本场按固定轮次进行。</span>
        {{ detailEvaluation.sessionDegradedNotice || '资料预检未完成或功能位未放开，本场按固定轮次进行；评分不参考岗位能力覆盖清单，覆盖率不参与本次结论。' }}
      </div>
      <div v-if="detailEvaluation.retrainNotice" role="status" class="mb-3 rounded-2xl border border-orange-200 bg-orange-50/90 px-4 py-3 text-xs font-bold leading-relaxed text-orange-800">
        <span class="font-extrabold">专项练习未完成。</span>{{ detailEvaluation.retrainNotice }}
      </div>

      <!-- F03：部分数据源读取失败时明确口径与来源，并可单独重试；不伪装成真实零值 -->
      <div v-if="messagesState === 'error' || sessionState === 'error'" class="mb-3 space-y-2">
        <div
          v-if="messagesState === 'error'"
          role="alert"
          class="flex flex-wrap items-center justify-between gap-2 rounded-2xl border border-amber-200 bg-amber-50/90 px-4 py-3 text-xs font-bold leading-relaxed text-amber-800"
        >
          <span>
            对话记录读取失败（{{ messagesError || '请求失败' }}）：回放暂不可用，{{
              detailTurnInfo.source === 'list'
                ? `作答轮次改用记录列表口径（${detailTurnInfo.count} 轮）`
                : '作答轮次显示为未知'
            }}。
          </span>
          <button
            type="button"
            class="min-h-[40px] flex-shrink-0 rounded-xl border border-amber-300 bg-white px-3.5 font-extrabold text-amber-800 transition hover:bg-amber-100"
            @click="retryMessages"
          >
            重试回放
          </button>
        </div>
        <div
          v-if="sessionState === 'error'"
          role="alert"
          class="flex flex-wrap items-center justify-between gap-2 rounded-2xl border border-amber-200 bg-amber-50/90 px-4 py-3 text-xs font-bold leading-relaxed text-amber-800"
        >
          <span>会话计划读取失败（{{ sessionError || '请求失败' }}）：计划轮次与阶段信息暂不可用，完成度显示为未知。</span>
          <button
            type="button"
            class="min-h-[40px] flex-shrink-0 rounded-xl border border-amber-300 bg-white px-3.5 font-extrabold text-amber-800 transition hover:bg-amber-100"
            @click="retrySessionInfo"
          >
            重试会话信息
          </button>
        </div>
      </div>

      <div
        v-if="detailTurnMissingNote"
        role="status"
        class="mb-3 rounded-2xl border border-amber-200 bg-amber-50/90 px-4 py-3 text-xs font-bold leading-relaxed text-amber-800"
      >
        {{ detailTurnMissingNote }}
      </div>

      <!-- 分数概览 -->
      <section class="rounded-3xl border border-rose-100 bg-gradient-to-br from-rose-50 via-orange-50/70 to-violet-50 p-5 shadow-raised sm:p-6">
        <div class="flex flex-col items-center gap-5 text-center sm:flex-row sm:text-left">
          <div class="relative h-28 w-28 flex-shrink-0" role="img" :aria-label="`综合得分 ${scoreTotal ?? 0} 分，${totalLabel}`">
            <svg viewBox="0 0 120 120" class="h-28 w-28 -rotate-90" aria-hidden="true">
              <circle cx="60" cy="60" :r="RING_RADIUS" fill="none" stroke="#ffffff" stroke-opacity="0.9" stroke-width="9" />
              <circle
                cx="60"
                cy="60"
                :r="RING_RADIUS"
                fill="none"
                :stroke="totalAccent.ring"
                stroke-width="9"
                stroke-linecap="round"
                :stroke-dasharray="RING_CIRC"
                :stroke-dashoffset="ringOffset"
                class="transition-all duration-700 ease-out"
              />
            </svg>
            <div class="absolute inset-0 flex flex-col items-center justify-center">
              <b class="text-4xl font-black leading-none" :class="totalAccent.text">{{ scoreTotal ?? '—' }}</b>
              <span class="mt-1 text-[11px] font-bold text-gray-600">/ 100</span>
            </div>
          </div>
          <div class="min-w-0 flex-1">
            <span class="inline-flex items-center rounded-full border px-3 py-1 text-xs font-extrabold" :class="totalAccent.badge">
              {{ totalLabel }}
            </span>
            <div class="mt-2.5 flex flex-wrap justify-center gap-2 text-xs font-extrabold sm:justify-start">
              <span
                class="rounded-full border px-3 py-1"
                :class="detailTurnInfo.count == null ? 'border-amber-200 bg-amber-50 text-amber-800' : 'border-white bg-white/85 text-gray-800'"
              >{{ detailTurnFactText }}</span>
              <span v-if="coverageSummary" class="rounded-full border border-white bg-white/85 px-3 py-1 text-gray-800">{{ coverageSummary }}</span>
              <span v-else-if="detailEvaluation.sessionDegraded" class="rounded-full border border-white bg-white/85 px-3 py-1 text-gray-800">固定轮次 · 覆盖率不参与结论</span>
              <span v-if="detailCompletionRate !== null" class="rounded-full border border-white bg-white/85 px-3 py-1 text-gray-800">完成度 {{ detailCompletionRate }}%</span>
              <span v-else class="rounded-full border border-amber-200 bg-amber-50 px-3 py-1 text-amber-800">完成度未知</span>
            </div>
            <p class="mt-2.5 text-xs font-semibold leading-relaxed text-gray-600">
              评分依据本场真实作答；维度证据与覆盖详情见「能力分析」，参考表达与后续练习见「改进计划」。
            </p>
          </div>
        </div>
      </section>

      <!-- 四视图标签 -->
      <div class="mt-4" role="tablist" aria-label="报告视图">
        <div class="grid grid-cols-4 gap-1 rounded-2xl border border-white bg-white/90 p-1 shadow-card">
          <button
            v-for="tab in TABS"
            :key="tab.key"
            type="button"
            role="tab"
            :data-tab="tab.key"
            :aria-selected="activeTab === tab.key"
            class="min-h-[44px] rounded-xl px-2 py-2 text-xs font-extrabold transition-colors sm:text-sm"
            :class="activeTab === tab.key ? 'bg-violet-700 text-white shadow-sm' : 'text-gray-700 hover:bg-violet-50 hover:text-violet-800'"
            @click="switchTab(tab.key)"
          >
            {{ tab.label }}
          </button>
        </div>
      </div>

      <!-- ============ 综合评估：只保留总评 / 亮点 / 优先改进 + 下一步 ============ -->
      <section v-if="activeTab === 'overview'" class="mt-4 space-y-4" role="tabpanel" aria-label="综合评估">
        <div class="rounded-3xl border border-sky-100 bg-sky-50/70 p-5 shadow-card sm:p-6">
          <h2 class="text-sm font-extrabold text-sky-800">总体评价</h2>
          <p class="mt-2 whitespace-pre-wrap text-sm font-medium leading-relaxed text-gray-800">{{ detailEvaluation.summary }}</p>
        </div>

        <div class="grid gap-4 sm:grid-cols-2">
          <div v-if="detailEvaluation.highlights" class="rounded-3xl border border-emerald-100 bg-emerald-50/70 p-5 shadow-card sm:p-6">
            <h2 class="flex items-center gap-2 text-sm font-extrabold text-emerald-800">亮点</h2>
            <p class="mt-2 whitespace-pre-wrap text-sm font-medium leading-relaxed text-gray-800">{{ detailEvaluation.highlights }}</p>
          </div>
          <div v-if="detailEvaluation.improvements" class="rounded-3xl border border-amber-100 bg-amber-50/70 p-5 shadow-card sm:p-6">
            <h2 class="flex items-center gap-2 text-sm font-extrabold text-amber-800">优先改进</h2>
            <p class="mt-2 whitespace-pre-wrap text-sm font-medium leading-relaxed text-gray-800">{{ detailEvaluation.improvements }}</p>
          </div>
        </div>

        <div class="flex flex-wrap items-center justify-between gap-2 rounded-3xl border border-white bg-white/85 p-4 shadow-card sm:p-5">
          <p class="text-xs font-semibold leading-relaxed text-gray-600">
            看完结论后，可以继续查看维度证据，或直接按改进建议开始下一步练习。
          </p>
          <div class="flex flex-wrap gap-2">
            <button type="button" class="inline-flex min-h-[44px] items-center rounded-xl border border-gray-300 bg-white px-4 text-sm font-extrabold text-gray-700 transition hover:bg-gray-50" @click="switchTab('ability')">
              查看能力分析
            </button>
            <button type="button" class="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl bg-gradient-to-r from-rose-600 to-orange-700 px-4 text-sm font-extrabold text-white shadow-[0_6px_16px_rgba(190,18,60,0.24)] transition hover:from-rose-700 hover:to-orange-800" @click="switchTab('plan')">
              查看改进计划
              <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M5 12h14m-6-6l6 6-6 6" />
              </svg>
            </button>
          </div>
        </div>
      </section>

      <!-- ============ 能力分析：维度 / 维度证据 / 详细覆盖 ============ -->
      <section v-else-if="activeTab === 'ability'" class="mt-4 space-y-4" role="tabpanel" aria-label="能力分析">
        <div class="rounded-2xl border border-gray-200 bg-gray-50 px-4 py-3 text-xs font-bold leading-relaxed text-gray-700">
          <span class="font-extrabold text-gray-900">评分口径：</span>评分依据来自本场真实作答；证据不足的维度留空、不生成无依据的参考答法。点击证据可跳到「面试回放」对应轮次。
        </div>

        <div v-if="detailEvaluation.dimensions?.length" class="space-y-3">
          <div
            v-for="dim in detailEvaluation.dimensions"
            :key="dim.name"
            class="rounded-3xl border p-5 shadow-card sm:p-5"
            :class="dim.evidenceInsufficient || dim.score === null ? 'border-dashed border-gray-300 bg-gray-50/80' : 'border-white bg-white/90'"
          >
            <div class="flex flex-wrap items-center justify-between gap-2">
              <h3 class="text-sm font-extrabold text-gray-900">{{ dim.name }}</h3>
              <span
                class="text-sm font-extrabold tabular-nums"
                :class="dim.evidenceInsufficient || dim.score === null ? 'text-gray-600' : 'text-gray-900'"
              >
                {{ dim.evidenceInsufficient || dim.score === null ? '证据不足，未给分' : `${dim.score} / ${dim.maxScore}` }}
              </span>
            </div>
            <div
              v-if="!(dim.evidenceInsufficient || dim.score === null) && dim.maxScore > 0"
              class="mt-2 h-2.5 w-full overflow-hidden rounded-full bg-gray-100"
              role="img"
              :aria-label="`${dim.name} 得分 ${dim.score} / ${dim.maxScore}`"
            >
              <div
                class="h-full rounded-full transition-all duration-700 ease-out"
                :class="dimBarClass(dim.score, dim.maxScore)"
                :style="{ width: `${Math.min(100, Math.max(0, ((dim.score ?? 0) / dim.maxScore) * 100))}%` }"
              />
            </div>
            <p v-if="dim.comment" class="mt-2 text-sm font-medium leading-relaxed text-gray-700">{{ dim.comment }}</p>
            <div v-if="dim.evidence && dim.evidence.length" class="mt-2.5 flex flex-wrap gap-1.5">
              <button
                v-for="(item, evIndex) in dim.evidence"
                :key="evIndex"
                type="button"
                class="inline-flex max-w-full items-center gap-1 rounded-full border border-sky-300 bg-sky-50 px-2.5 py-1 text-xs font-extrabold text-sky-800 transition hover:bg-sky-100"
                :title="`点击跳到回放第 ${item.turnNo} 轮：${item.quote}`"
                @click="jumpToTurn(item.turnNo)"
              >
                <span class="flex-shrink-0">第 {{ item.turnNo }} 轮</span>
                <span class="truncate">· {{ item.quote }}</span>
              </button>
            </div>
            <p v-else-if="dim.evidenceInsufficient || dim.score === null" class="mt-1 text-xs font-semibold text-gray-600">
              本场没有展开到该维度的有效作答，因此未给分，也不生成参考表达。
            </p>
          </div>
        </div>

        <!-- 详细岗位能力覆盖 -->
        <div
          v-if="detailEvaluation.coveragePlan?.length && !detailEvaluation.sessionDegraded"
          class="rounded-3xl border border-teal-200 bg-teal-50/70 p-5 shadow-card sm:p-6"
        >
          <div class="flex flex-wrap items-center justify-between gap-2">
            <h3 class="text-sm font-extrabold text-teal-900">岗位能力覆盖详情</h3>
            <span class="rounded-full border border-teal-200 bg-white px-2.5 py-1 text-xs font-extrabold text-teal-800">
              覆盖率 {{ detailEvaluation.coverageRate ?? 0 }}%
            </span>
          </div>
          <div class="mt-3 space-y-2">
            <div
              v-for="(item, index) in detailEvaluation.coveragePlan"
              :key="index"
              class="flex items-start gap-2.5 rounded-2xl bg-white/90 px-3.5 py-2.5"
            >
              <span class="mt-1.5 h-2 w-2 flex-shrink-0 rounded-full" :class="item.covered ? 'bg-emerald-600' : 'bg-gray-400'" aria-hidden="true" />
              <div class="min-w-0 flex-1">
                <p class="text-sm font-extrabold text-gray-800">{{ item.ability }}</p>
                <p v-if="item.covered" class="mt-0.5 text-xs font-medium leading-relaxed text-gray-600">
                  <span v-if="item.turnNo">第 {{ item.turnNo }} 轮 · </span>{{ item.performance || '已覆盖' }}
                </p>
                <p v-else class="mt-0.5 text-xs font-bold text-gray-600">本场未覆盖到</p>
              </div>
            </div>
          </div>
          <p class="mt-2.5 text-xs font-semibold leading-relaxed text-teal-800">
            覆盖率低的项说明面试没有问到或没有展开，建议下次面试前主动准备。
          </p>
        </div>
        <div
          v-else-if="detailEvaluation.sessionDegraded && detailEvaluation.coveragePlan?.length"
          class="rounded-2xl border border-amber-200 bg-amber-50/80 px-4 py-3 text-xs font-bold leading-relaxed text-amber-800"
        >
          本场按固定轮次进行，不展示岗位能力覆盖详情。
        </div>
      </section>

      <!-- ============ 面试回放：回放 / 反问 / 答题节奏 / 训练辅助 ============ -->
      <section v-else-if="activeTab === 'replay'" id="report-replay" class="mt-4 space-y-4" role="tabpanel" aria-label="面试回放">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div class="flex flex-wrap gap-1.5 text-xs font-bold">
            <span class="rounded-md border border-violet-200 bg-violet-50 px-2 py-0.5 text-violet-800">{{ getModeLabel(detailMode) }}</span>
            <span class="rounded-md border border-orange-200 bg-orange-50 px-2 py-0.5 text-orange-800">{{ getStyleLabel(detailStyle) }}</span>
            <span class="rounded-md border border-gray-200 bg-gray-50 px-2 py-0.5 text-gray-700">{{ detailTurnCountText }}</span>
          </div>
          <span class="text-xs font-semibold text-gray-600">回放仅用于复盘，逐轮点评只代表当轮表现</span>
        </div>

        <div
          v-if="messagesState === 'error'"
          role="alert"
          class="rounded-3xl border border-amber-200 bg-amber-50/80 p-5 text-center shadow-card sm:p-6"
        >
          <p class="text-sm font-extrabold text-amber-900">对话回放加载失败</p>
          <p class="mx-auto mt-1.5 max-w-md text-xs font-semibold leading-relaxed text-amber-800">
            {{ messagesError || '请求失败' }}。报告维度、点评与改进建议不受影响，可单独重试回放。
          </p>
          <button
            type="button"
            class="mt-3 inline-flex min-h-[44px] items-center justify-center rounded-xl border border-amber-300 bg-white px-5 text-sm font-extrabold text-amber-800 transition hover:bg-amber-100"
            @click="retryMessages"
          >
            重试回放
          </button>
        </div>
        <div
          v-else-if="messagesState === 'loading' || messagesState === 'idle'"
          role="status"
          aria-label="正在加载对话回放"
          class="rounded-3xl border border-white bg-white/90 p-5 shadow-card sm:p-6"
        >
          <div class="h-4 w-28 animate-pulse rounded bg-gray-100" />
          <div class="mt-3 h-3 w-11/12 animate-pulse rounded bg-gray-100" />
          <div class="mt-2 h-3 w-9/12 animate-pulse rounded bg-gray-100" />
        </div>
        <div v-else class="rounded-3xl border border-white bg-white/90 p-4 shadow-card sm:p-5">
          <InterviewReplayTab :messages="detailMessages" :highlight-turn="highlightedTurn" />
        </div>

        <!-- 反问环节（不计入总分） -->
        <div class="rounded-3xl border border-sky-200 bg-sky-50/60 p-4 sm:p-5">
          <h3 class="mb-1 text-sm font-extrabold text-sky-900">反问环节 <span class="font-semibold text-sky-800">（不计入总分）</span></h3>
          <ReverseQaPanel v-if="detailSessionId" :session-id="detailSessionId" class="[&>section]:!my-0 [&>section]:!border-0 [&>section]:!bg-transparent [&>section]:!p-0" />
        </div>

        <div
          v-if="sessionState === 'error'"
          role="alert"
          class="flex flex-wrap items-center justify-between gap-2 rounded-2xl border border-amber-200 bg-amber-50/90 px-4 py-3 text-xs font-bold leading-relaxed text-amber-800"
        >
          <span>会话计划读取失败（{{ sessionError || '请求失败' }}）：答题节奏与训练辅助暂不可用。</span>
          <button
            type="button"
            class="min-h-[40px] flex-shrink-0 rounded-xl border border-amber-300 bg-white px-3.5 font-extrabold text-amber-800 transition hover:bg-amber-100"
            @click="retrySessionInfo"
          >
            重试会话信息
          </button>
        </div>

        <!-- T-17：答题节奏（各轮作答用时，只展示不计入总分） -->
        <div v-if="detailPace.length" class="rounded-3xl border border-indigo-200 bg-indigo-50/70 p-5 shadow-card sm:p-6">
          <h3 class="text-sm font-extrabold text-indigo-900">
            答题节奏
            <span class="ml-1 rounded-md bg-white px-2 py-0.5 text-xs font-bold text-indigo-800">不计入总分</span>
          </h3>
          <div class="mt-3 flex flex-wrap gap-2">
            <span
              v-for="item in detailPace"
              :key="item.turn"
              class="rounded-lg border border-indigo-200 bg-white px-2.5 py-1 text-xs font-bold text-indigo-900"
            >
              第 {{ item.turn }} 轮 · {{ Math.round(item.ms / 1000) }} 秒
            </span>
          </div>
        </div>

        <!-- T-10：训练辅助中性标注，不做贬义表述 -->
        <div v-if="trainingTotals" class="rounded-3xl border border-sky-200 bg-sky-50/70 p-5 shadow-card sm:p-6">
          <h3 class="text-sm font-extrabold text-sky-900">训练辅助 <span class="font-semibold text-sky-800">（中性标注，不计入总分）</span></h3>
          <p class="mt-2 text-xs font-medium leading-relaxed text-sky-900">
            本场使用提示 {{ trainingTotals.hint }} 次、跳过 {{ trainingTotals.skip }} 次。
            <template v-if="trainingTotals.abilities.length">
              跳过涉及：{{ trainingTotals.abilities.join('、') }}。
            </template>
            使用过辅助的轮次评级上限为「待改进」，辅助记录本身不计入总分。
          </p>
        </div>
      </section>

      <!-- ============ 改进计划：学习建议 / 简历建议 / 参考表达与专项练习 / 衍生专项 / 下一步 ============ -->
      <section v-else class="mt-4 space-y-4" role="tabpanel" aria-label="改进计划">
        <div class="grid gap-4 sm:grid-cols-2">
          <div v-if="detailEvaluation.suggestion" class="rounded-3xl border border-violet-200 bg-violet-50/70 p-5 shadow-card sm:p-6">
            <h3 class="text-sm font-extrabold text-violet-900">学习建议</h3>
            <p class="mt-2 whitespace-pre-wrap text-sm font-medium leading-relaxed text-gray-800">{{ detailEvaluation.suggestion }}</p>
          </div>
          <div v-if="detailEvaluation.resumeAdvice" class="rounded-3xl border border-teal-200 bg-teal-50/70 p-5 shadow-card sm:p-6">
            <h3 class="text-sm font-extrabold text-teal-900">简历优化建议</h3>
            <p class="mt-2 whitespace-pre-wrap text-sm font-medium leading-relaxed text-gray-800">{{ detailEvaluation.resumeAdvice }}</p>
          </div>
        </div>

        <!-- 参考表达与专项练习（后台异步生成；证据不足不生成） -->
        <div
          v-if="detailSessionInfo?.featureFlags?.prescriptionReport && detailSessionId && sampleAnswerDimensions.length"
          class="rounded-3xl border border-white bg-white/90 p-5 shadow-card sm:p-6"
        >
          <SampleAnswerPanel :session-id="detailSessionId" :dimension-names="sampleAnswerDimensions" />
        </div>

        <!-- 由本场衍生（专项结论只在来源报告展示，不与全场次混排） -->
        <div v-if="derivedSessions.length" class="rounded-3xl border border-orange-200 bg-orange-50/70 p-5 shadow-card sm:p-6">
          <h3 class="text-sm font-extrabold text-orange-900">由本场衍生</h3>
          <p class="mt-1 text-xs font-semibold leading-relaxed text-gray-600">从本场弱项发起的专项续练单独展示，不与全局面试记录混排。</p>
          <div class="mt-3 space-y-2">
            <button
              v-for="item in derivedSessions"
              :key="item.sessionId"
              type="button"
              class="flex w-full items-center justify-between gap-3 rounded-2xl border border-orange-200 bg-white px-4 py-3 text-left transition hover:border-orange-300 hover:bg-orange-50"
              @click="openDerived(item.sessionId, item.title)"
            >
              <span class="min-w-0 truncate text-sm font-extrabold text-gray-800">{{ item.title }}</span>
              <span class="flex-shrink-0 text-xs font-extrabold text-orange-800">
                {{ item.turnCount ?? 0 }} 轮 · {{ item.totalScore ?? '—' }} 分
              </span>
            </button>
          </div>
        </div>

        <!-- 下一步 -->
        <div class="rounded-3xl border border-rose-100 bg-gradient-to-br from-rose-50 to-orange-50 p-5 shadow-card sm:p-6">
          <div class="flex flex-wrap items-center justify-between gap-3">
            <div class="min-w-0">
              <h3 class="text-sm font-extrabold text-gray-900">下一步</h3>
              <p class="mt-1 text-xs font-semibold leading-relaxed text-gray-600">
                把这次的弱项再练一轮，或回到面试记录继续查看其他场次。
              </p>
            </div>
            <div class="flex flex-wrap gap-2">
              <button type="button" class="inline-flex min-h-[44px] items-center rounded-xl border border-gray-300 bg-white px-4 text-sm font-extrabold text-gray-700 transition hover:bg-gray-50" @click="closeDetail">
                返回面试记录
              </button>
              <button type="button" class="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl bg-gradient-to-r from-rose-600 to-orange-700 px-4 text-sm font-extrabold text-white shadow-[0_6px_16px_rgba(190,18,60,0.24)] transition hover:from-rose-700 hover:to-orange-800" @click="goSetup">
                再进行一场模拟面试
              </button>
            </div>
          </div>
        </div>
      </section>
    </template>
  </main>

  <!-- ==================== 面试记录列表（/app/reports） ==================== -->
  <main v-else class="mx-auto w-full max-w-[1080px] px-4 py-6 sm:px-6 lg:px-8 lg:py-8">
    <header class="mb-5 flex flex-wrap items-end justify-between gap-3">
      <div class="min-w-0">
        <div class="mb-3 inline-flex h-11 w-11 items-center justify-center rounded-2xl bg-gradient-to-br from-violet-600 to-indigo-700 text-white shadow-[0_8px_20px_rgba(109,40,217,0.22)]">
          <svg class="h-6 w-6" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M9 19v-6a2 2 0 00-2-2H5a2 2 0 00-2 2v6a2 2 0 002 2h2a2 2 0 002-2zm0 0V9a2 2 0 012-2h2a2 2 0 012 2v10m-6 0a2 2 0 002 2h2a2 2 0 002-2m0 0V5a2 2 0 012-2h2a2 2 0 012 2v14a2 2 0 01-2 2h-2a2 2 0 01-2-2z" />
          </svg>
        </div>
        <h1 class="text-2xl font-extrabold tracking-tight text-gray-900 sm:text-3xl">面试记录</h1>
        <p v-if="listReady && !empty" class="mt-1.5 text-sm font-medium text-gray-600">
          共 <span class="mx-0.5 rounded-lg bg-violet-50 px-2 py-0.5 font-extrabold text-violet-800">{{ total }}</span> 次面试记录 · 点开任意一场查看完整评估与改进建议
        </p>
      </div>
      <div class="flex gap-1.5 rounded-2xl border border-white bg-white/85 p-1 shadow-card" role="tablist" aria-label="按面试模式筛选">
        <button
          v-for="opt in [{ value: '' as ModeFilter, label: '全部' }, { value: 'COMPREHENSIVE' as ModeFilter, label: '综合面试' }, { value: 'ALGORITHM' as ModeFilter, label: '算法面试' }]"
          :key="opt.value"
          type="button"
          role="tab"
          :aria-selected="modeFilter === opt.value"
          :data-filter="opt.value || 'all'"
          class="min-h-[40px] rounded-xl px-3.5 text-xs font-extrabold transition-colors sm:text-sm"
          :class="modeFilter === opt.value ? 'bg-violet-700 text-white shadow-sm' : 'text-gray-700 hover:bg-violet-50 hover:text-violet-800'"
          @click="onModeFilterChange(opt.value)"
        >
          {{ opt.label }}
        </button>
      </div>
    </header>

    <!-- 数据概览（仅在有记录时展示；无已评估场次时平均值显示 — 而非 0 分） -->
    <section v-if="listReady && !empty" class="mb-4 space-y-3">
      <div class="grid grid-cols-3 gap-2 sm:gap-3">
        <div class="rounded-2xl border border-white bg-white/85 p-3 shadow-card sm:rounded-3xl sm:p-4">
          <p class="text-[11px] font-bold leading-tight text-gray-600 sm:text-xs">累计面试 · {{ modeScopeLabel }}</p>
          <p class="mt-1 text-lg font-extrabold text-violet-800 sm:mt-1.5 sm:text-2xl">{{ stats.count }} <span class="text-[11px] font-bold text-gray-600 sm:text-xs">次</span></p>
          <p class="mt-0.5 text-[10px] font-semibold leading-snug text-gray-600 sm:mt-1 sm:text-xs">其中已评估 {{ stats.scoredCount }} 次</p>
        </div>
        <div class="rounded-2xl border border-white bg-white/85 p-3 shadow-card sm:rounded-3xl sm:p-4">
          <p class="text-[11px] font-bold leading-tight text-gray-600 sm:text-xs">平均得分 · 已评估场次</p>
          <p class="mt-1 text-lg font-extrabold text-emerald-700 sm:mt-1.5 sm:text-2xl">{{ hasScored ? `${stats.avgScore} 分` : '—' }}</p>
          <p class="mt-0.5 text-[10px] font-semibold leading-snug text-gray-600 sm:mt-1 sm:text-xs">{{ hasScored ? `基于 ${stats.scoredCount} 场已评估面试` : '暂无已评估面试' }}</p>
        </div>
        <div class="rounded-2xl border border-white bg-white/85 p-3 shadow-card sm:rounded-3xl sm:p-4">
          <p class="text-[11px] font-bold leading-tight text-gray-600 sm:text-xs">最高得分 · 已评估场次</p>
          <p class="mt-1 text-lg font-extrabold text-orange-800 sm:mt-1.5 sm:text-2xl">{{ hasScored ? `${stats.maxScore} 分` : '—' }}</p>
          <p class="mt-0.5 text-[10px] font-semibold leading-snug text-gray-600 sm:mt-1 sm:text-xs">{{ hasScored ? `${modeScopeLabel}范围内最高` : '暂无已评估面试' }}</p>
        </div>
      </div>

      <!-- T-17：轮次差 ≥3 提示（分数差异可能来自答题深度不同） -->
      <div v-if="turnGapNotice" role="status" class="flex items-start gap-2 rounded-2xl border border-amber-200 bg-amber-50/90 px-4 py-3">
        <svg class="mt-0.5 h-4 w-4 flex-shrink-0 text-amber-700" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 9v2m0 4h.01M5.07 19h13.86a2 2 0 001.74-2.99L13.74 4a2 2 0 00-3.48 0L3.33 16.01A2 2 0 005.07 19z" />
        </svg>
        <span class="text-xs font-bold leading-relaxed text-amber-800">{{ turnGapNotice }}</span>
      </div>

      <!-- 分数趋势：移动端默认收起，历史记录列表优先；桌面默认展开，可手动折叠 -->
      <section v-if="chartPoints.length >= 2" class="rounded-2xl border border-white bg-white/85 p-4 shadow-card sm:rounded-3xl sm:p-6">
        <div class="flex flex-wrap items-center justify-between gap-2" :class="trendExpanded ? 'mb-3' : ''">
          <div class="min-w-0">
            <h3 class="text-sm font-extrabold text-gray-900 sm:text-base">分数趋势</h3>
            <p class="text-xs font-semibold text-gray-600">最近 {{ chartPoints.length }} 次已评估面试</p>
          </div>
          <div class="flex items-center gap-2 sm:gap-3">
            <div v-if="trendExpanded" class="hidden items-center gap-3 text-xs font-bold text-gray-700 sm:flex">
              <span class="flex items-center gap-1.5">
                <span class="h-2 w-2 rounded-full bg-violet-600" aria-hidden="true" /> 趋势
              </span>
              <span class="flex items-center gap-1.5">
                <span class="inline-block h-px w-3 rounded bg-amber-600" aria-hidden="true" /> 60分及格线
              </span>
            </div>
            <button
              type="button"
              class="inline-flex min-h-[36px] items-center rounded-xl border border-gray-300 bg-white px-3 py-1 text-xs font-extrabold text-gray-700 transition hover:bg-gray-50"
              :aria-expanded="trendExpanded"
              aria-controls="report-trend-chart"
              @click="toggleTrend"
            >
              {{ trendExpanded ? '收起趋势图' : '展开趋势图' }}
            </button>
          </div>
        </div>
        <div v-if="trendExpanded" id="report-trend-chart" class="relative w-full">
          <svg :viewBox="`0 0 ${chartWidth} ${chartHeight}`" class="h-auto w-full" preserveAspectRatio="xMidYMid meet" role="img" aria-label="历次已评估面试分数趋势图">
            <defs>
              <linearGradient id="trendLineGrad" x1="0" y1="0" x2="1" y2="0">
                <stop offset="0%" stop-color="#6d28d9" />
                <stop offset="100%" stop-color="#4f46e5" />
              </linearGradient>
              <linearGradient id="trendAreaGrad" x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stop-color="#7c3aed" stop-opacity="0.16" />
                <stop offset="100%" stop-color="#7c3aed" stop-opacity="0.02" />
              </linearGradient>
            </defs>

            <template v-for="yVal in chartYLabels" :key="'y' + yVal">
              <line
                v-if="yVal > 0 && yVal < 100"
                :x1="chartPad.left"
                :x2="chartWidth - chartPad.right"
                :y1="chartPad.top + (1 - yVal / 100) * (chartHeight - chartPad.top - chartPad.bottom)"
                :y2="chartPad.top + (1 - yVal / 100) * (chartHeight - chartPad.top - chartPad.bottom)"
                stroke="#e2e8f0"
                stroke-dasharray="3 4"
                stroke-width="0.8"
              />
              <line
                v-if="yVal === 60"
                :x1="chartPad.left"
                :x2="chartWidth - chartPad.right"
                :y1="chartPad.top + (1 - yVal / 100) * (chartHeight - chartPad.top - chartPad.bottom)"
                :y2="chartPad.top + (1 - yVal / 100) * (chartHeight - chartPad.top - chartPad.bottom)"
                stroke="#b45309"
                stroke-dasharray="6 3"
                stroke-width="1.2"
                opacity="0.5"
              />
              <text
                :x="chartPad.left - 6"
                :y="chartPad.top + (1 - yVal / 100) * (chartHeight - chartPad.top - chartPad.bottom) + 3.5"
                text-anchor="end"
                fill="#64748b"
                font-size="10"
                font-weight="700"
              >{{ yVal }}</text>
            </template>

            <path v-if="chartAreaPath" :d="chartAreaPath" fill="url(#trendAreaGrad)" />
            <path v-if="chartLinePath" :d="chartLinePath" fill="none" stroke="url(#trendLineGrad)" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" />

            <template v-for="(pt, i) in chartPoints" :key="'pt' + i">
              <circle :cx="pt.x" :cy="pt.y" r="4" fill="white" stroke="#6d28d9" stroke-width="2.5" />
              <circle :cx="pt.x" :cy="pt.y" r="1.8" fill="#6d28d9" />
              <circle
                :cx="pt.x"
                :cy="pt.y"
                r="14"
                fill="transparent"
                class="cursor-pointer"
                @mouseenter="hoveredIndex = i"
                @mouseleave="hoveredIndex = null"
                @focus="hoveredIndex = i"
                @blur="hoveredIndex = null"
                tabindex="0"
                role="button"
                :aria-label="`${pt.date} ${pt.title}：${pt.score} 分，${pt.turnCount ?? '未知'} 轮，覆盖 ${pt.coverageRate ?? '未知'}%`"
              >
                <title>{{ pt.date }} · {{ pt.score }} 分 · {{ pt.turnCount ?? '—' }} 轮 · 覆盖 {{ pt.coverageRate ?? '—' }}% · {{ pt.title }}</title>
              </circle>
            </template>

            <text
              v-for="(pt, i) in chartPoints"
              v-show="i % xLabelStep === 0 || i === chartPoints.length - 1"
              :key="'xl' + i"
              :x="pt.x"
              :y="chartHeight - 6"
              text-anchor="middle"
              fill="#64748b"
              font-size="10"
              font-weight="600"
            >{{ pt.date }}</text>
            <text :x="chartPad.left - 6" :y="chartPad.top - 6" text-anchor="end" fill="#64748b" font-size="10" font-weight="700">分</text>
          </svg>
          <div
            v-if="hoveredPoint"
            class="pointer-events-none absolute z-10 hidden -translate-x-1/2 -translate-y-full whitespace-nowrap rounded-lg bg-gray-900 px-2.5 py-1.5 text-xs font-bold text-white shadow-lg sm:block"
            :style="{ left: hoveredPoint.left, top: hoveredPoint.top }"
          >
            {{ hoveredPoint.date }} · {{ hoveredPoint.score }} 分 · {{ hoveredPoint.turnCount ?? '—' }} 轮 · 覆盖 {{ hoveredPoint.coverageRate ?? '—' }}%
          </div>
        </div>
      </section>
    </section>

    <!-- 错误 -->
    <div v-if="error" role="alert" class="mb-4 flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-red-200 bg-red-50/90 px-4 py-3 text-sm font-bold text-red-800">
      <span class="min-w-0 break-words">获取面试记录失败：{{ error }}</span>
      <button type="button" class="min-h-[40px] flex-shrink-0 rounded-xl border border-red-300 bg-white px-4 text-sm font-extrabold text-red-800 hover:bg-red-50" @click="fetchReports">重试</button>
    </div>

    <!-- 加载骨架 -->
    <div v-if="loading" class="space-y-3" role="status" aria-label="正在加载面试记录">
      <div v-for="n in 3" :key="n" class="rounded-3xl border border-white bg-white/85 p-5 shadow-card">
        <div class="flex items-center justify-between gap-4">
          <div class="min-w-0 flex-1">
            <div class="h-4 w-2/3 max-w-xs animate-pulse rounded bg-gray-100" />
            <div class="mt-3 flex flex-wrap gap-2">
              <div class="h-5 w-16 animate-pulse rounded-md bg-gray-100" />
              <div class="h-5 w-16 animate-pulse rounded-md bg-gray-100" />
              <div class="h-5 w-24 animate-pulse rounded-md bg-gray-100" />
            </div>
          </div>
          <div class="h-10 w-12 animate-pulse rounded-lg bg-gray-100" />
        </div>
      </div>
    </div>

    <!-- 面试记录列表 -->
    <div v-if="listReady && !empty" class="space-y-3">
      <article
        v-for="item in reports"
        :key="item.sessionId"
        role="button"
        tabindex="0"
        :data-session-id="item.sessionId"
        :aria-label="`查看面试报告：${item.title}`"
        class="group cursor-pointer rounded-3xl border border-white bg-white/90 p-4 shadow-card transition hover:border-violet-200 hover:shadow-raised sm:p-5"
        @click="openDetail(item)"
        @keydown.enter="onKeyOpen(item, $event)"
        @keydown.space="onKeyOpen(item, $event)"
      >
        <div class="flex items-center justify-between gap-3">
          <div class="min-w-0 flex-1">
            <h3 class="break-words text-sm font-extrabold leading-snug text-gray-900 sm:text-base">{{ item.title }}</h3>
            <div class="mt-2 flex flex-wrap items-center gap-1.5 text-xs font-bold">
              <span class="rounded-md border border-violet-200 bg-violet-50 px-2 py-0.5 text-violet-800">{{ getModeLabel(item.mode) }}</span>
              <span class="rounded-md border border-orange-200 bg-orange-50 px-2 py-0.5 text-orange-800">{{ getStyleLabel(item.style) }}</span>
              <span class="text-gray-600">{{ formatTime(item.finishedAt) }}</span>
              <span v-if="item.turnCount != null && item.turnCount > 0" class="rounded-md border border-teal-200 bg-teal-50 px-2 py-0.5 text-teal-800">
                {{ item.turnCount }} 轮<template v-if="item.coverageRate != null"> · 覆盖 {{ item.coverageRate }}%</template>
              </span>
              <span v-else-if="item.turnCount === 0" class="rounded-md border border-gray-200 bg-gray-50 px-2 py-0.5 text-gray-600">
                轮次暂无<template v-if="item.coverageRate != null"> · 覆盖 {{ item.coverageRate }}%</template>
              </span>
              <span v-if="item.isRetrain" class="rounded-md border border-amber-200 bg-amber-50 px-2 py-0.5 text-amber-800">专项练习</span>
            </div>
          </div>
          <div class="flex flex-shrink-0 flex-col items-center gap-1">
            <span class="text-2xl font-extrabold tabular-nums sm:text-3xl" :class="scoreAccent(item.totalScore).text">
              {{ item.totalScore ?? '--' }}
            </span>
            <span class="whitespace-nowrap rounded-full border px-2 py-0.5 text-[11px] font-extrabold" :class="scoreAccent(item.totalScore).badge">
              {{ getScoreLabel(item.totalScore) }}
            </span>
          </div>
        </div>
      </article>
    </div>

    <!-- 空态：区分筛选后为空与从未有过记录 -->
    <div v-if="empty" class="rounded-3xl border border-white bg-white/90 p-8 text-center shadow-raised">
      <div class="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-violet-50 text-violet-700">
        <svg class="h-7 w-7" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M9 12h6m-6 4h4m2 5H7a2 2 0 01-2-2V5a2 2 0 012-2h5.586a1 1 0 01.707.293l5.414 5.414a1 1 0 01.293.707V19a2 2 0 01-2 2z" />
        </svg>
      </div>
      <h3 class="mt-4 text-base font-extrabold text-gray-900">{{ emptyTitle }}</h3>
      <p class="mx-auto mt-2 max-w-md text-sm font-medium leading-relaxed text-gray-600">{{ emptyDesc }}</p>
      <div class="mt-5 flex flex-col justify-center gap-2 sm:flex-row">
        <button
          v-if="modeFilter"
          type="button"
          class="inline-flex min-h-[44px] items-center justify-center rounded-2xl border border-gray-300 bg-white px-5 text-sm font-extrabold text-gray-700 transition hover:bg-gray-50"
          @click="onModeFilterChange('')"
        >
          查看全部面试
        </button>
        <button
          type="button"
          class="inline-flex min-h-[44px] items-center justify-center gap-1.5 rounded-2xl bg-gradient-to-r from-rose-600 to-orange-700 px-5 text-sm font-extrabold text-white shadow-[0_6px_16px_rgba(190,18,60,0.24)] transition hover:from-rose-700 hover:to-orange-800"
          @click="goSetup"
        >
          去开始一场 AI 模拟面试
        </button>
      </div>
    </div>

    <!-- 分页 -->
    <div v-if="listReady && !empty" class="mt-6 flex justify-center">
      <nav class="flex items-center gap-1.5 rounded-2xl border border-white bg-white/85 p-1.5 shadow-card" aria-label="面试记录分页">
        <button
          type="button"
          aria-label="上一页"
          class="flex h-10 w-10 items-center justify-center rounded-xl transition-colors"
          :class="canPrev ? 'text-gray-700 hover:bg-violet-50 hover:text-violet-800' : 'cursor-not-allowed text-gray-400'"
          :disabled="!canPrev"
          @click="prevPage"
        >
          <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M15 19l-7-7 7-7" />
          </svg>
        </button>
        <button
          v-for="n in totalPages"
          :key="n"
          type="button"
          class="h-10 w-10 rounded-xl text-sm font-extrabold transition-colors"
          :class="page === n ? 'bg-violet-700 text-white shadow-sm' : 'text-gray-700 hover:bg-violet-50 hover:text-violet-800'"
          :aria-current="page === n ? 'page' : undefined"
          @click="goPage(n)"
        >
          {{ n }}
        </button>
        <button
          type="button"
          aria-label="下一页"
          class="flex h-10 w-10 items-center justify-center rounded-xl transition-colors"
          :class="canNext ? 'text-gray-700 hover:bg-violet-50 hover:text-violet-800' : 'cursor-not-allowed text-gray-400'"
          :disabled="!canNext"
          @click="nextPage"
        >
          <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M9 5l7 7-7 7" />
          </svg>
        </button>
      </nav>
    </div>
  </main>
</template>
