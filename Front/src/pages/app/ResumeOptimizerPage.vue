<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import {
  getResumeHistory,
  getResumeOptimizeLatest,
  getResumeOptimizeResult,
  getResumeQuota,
  optimizeResumeAsync,
  parseInterviewResume,
  type ResumeHistoryItem,
  type ResumeOptimizeResult,
  type ResumeParseResult,
} from '@/api/modules/interview'
import AppLoading from '@/components/common/AppLoading.vue'
import AppModal from '@/components/common/AppModal.vue'
import AppSelect from '@/components/common/AppSelect.vue'
import FileDropZone from '@/components/common/FileDropZone.vue'
import { checkResumeContent } from '@/utils/resumeFile'
import {
  adoptionStorageKey,
  buildResumeSections,
  mergeResumeText,
  parseStoredAdoptions,
  pendingTaskStorageKey,
  resolveApplicableSections,
  type AdoptionState,
  type ResumeSectionModel,
} from '@/utils/resumeAdoption'
import { showErrorToast, showSuccessToast, showWarningToast } from '@/utils/toast'
import { track } from '@/utils/track'
import { useAuthStore } from '@/stores/auth'

/**
 * 简历优化页（M06）。
 *
 * 职责：
 * 1. 采集输入：上传 PDF/Word 由后端解析成文本，也允许直接粘贴；JD、版本名、目标岗位可选。
 * 2. 发起异步分析：提交后只拿到 taskId，结果靠轮询取回；任务 id 落 localStorage，
 *    离开页面或刷新后仍能接回，避免重复消耗次数。
 * 3. 展示结果：分阶段——准备 → 分析中 → 结果总览（综合评分 / 岗位匹配）→ 逐段优化
 *    （原文 / 改写稿对照、采纳 / 忽略 / 撤回、合并预览与导出）。
 * 4. 导出：按「采纳 / 忽略」合并成完整简历，支持复制与导出 md/txt，并提示数字需核实。
 *
 * 关键约束：改写稿只做表达优化。改写稿里出现原文没有的数字会标「需核实」，
 * 缺量化结果会标「待补充」，页面不替用户编造经历、技术或数据。
 */

/** 单次分析的最长等待（5 分钟）；超时只暂停查询，不清理待接回任务，避免误以为白扣一次 */
const POLL_TIMEOUT_MS = 300 * 1000
/** 连续网络异常上限，达到后暂停轮询，刷新页面仍可接回 */
const MAX_CONSECUTIVE_ERRORS = 3
/** 轮询退避间隔：前几次密、之后疏，兼顾出结果速度与服务端压力 */
const POLL_DELAYS = [3000, 5000, 8000, 10000]

type SelectValue = string | number
/** JD 要求项与其匹配状态（后端返回中文枚举，未判定时为 null） */
type JdRequirementItem = NonNullable<ResumeOptimizeResult['jdRequirements']>[number]
type JdStatus = NonNullable<JdRequirementItem['status']>
type JdFilter = JdStatus | '全部'
type ResumeStage = 'prepare' | 'analyzing' | 'overview' | 'optimize'

// —— 输入区 ——
const resumeText = ref('')
const jobDescription = ref('')
const resumeName = ref('')
const targetJob = ref('')

// —— 请求状态 ——
const authStore = useAuthStore()
const parsing = ref(false)
const submitting = ref(false)
const result = ref<ResumeOptimizeResult | null>(null)
const errorMessage = ref<string | null>(null)
const pollingTaskId = ref<string | null>(null)
const pollPaused = ref(false)
/** 当前结果对应的任务 id 与原稿快照，用于隔离采纳状态与合并导出 */
const activeTaskId = ref<string | null>(null)
const resultOriginText = ref('')
const resultOriginJobDesc = ref('')
/** 非响应式的本轮提交快照：轮询/DONE 时以它作为原稿兜底 */
let activeOrigin = { resumeText: '', jobDescription: '' }
/** 输入基线：程序回填后与基线一致，只有用户真正改动才让结果/错误失效 */
let inputBaseline = { resumeText: '', jobDescription: '' }

function syncInputBaseline() {
  inputBaseline = {
    resumeText: resumeText.value,
    jobDescription: jobDescription.value,
  }
}

function isUserModifiedInput() {
  return (
    resumeText.value.trim() !== inputBaseline.resumeText.trim() ||
    jobDescription.value.trim() !== inputBaseline.jobDescription.trim()
  )
}

// —— 剩余额度 ——
const quotaRemaining = ref<number | null>(null)
const quotaMax = ref(0)
const quotaBase = ref(0)
const quotaExtra = ref(0)
const quotaUnavailable = ref(false)

// —— 上传与解析结果 ——
const uploadedFile = ref<File | null>(null)
const parseStatus = ref<ResumeParseResult['parseStatus'] | null>(null)
const parseWarnings = ref<string[]>([])
const parseFailedNoText = ref(false)

// —— 结果展示动画 ——
const displayScore = ref(0)
const barsReady = ref(false)

// —— 分阶段与逐段定位 ——
const stage = ref<ResumeStage>('prepare')
const resultView = ref<'score' | 'jd'>('score')
const selectedIndex = ref(0)
const profileMetaOpen = ref(false)

// —— 逐段采纳 ——
const adoptions = ref<Record<string, AdoptionState | undefined>>({})
const rewrittenDrafts = ref<Record<string, string | undefined>>({})
const mergedVisible = ref(false)
const rewriteTextareaRef = ref<HTMLTextAreaElement | null>(null)
const REWRITE_TEXTAREA_MIN_HEIGHT = 144
const REWRITE_TEXTAREA_MAX_HEIGHT = 480

// —— JD 状态过滤 ——
const jdFilter = ref<JdFilter>('全部')

// —— 历史版本与版本对比 ——
const history = ref<ResumeHistoryItem[]>([])
const historyLoading = ref(false)
const historyError = ref('')
const historyOpen = ref(false)
const compareOldId = ref<SelectValue>('')
const compareNewId = ref<SelectValue>('')

/**
 * 轮询控制变量。放在模块作用域而不是 ref：它们只影响定时器，不需要触发渲染。
 * - pollAttempt：本次任务的第几次查询，用于取退避间隔
 * - pollStartedAt：本次任务开始轮询的时间，用于判断整体超时
 * - consecutiveErrors：连续请求失败次数（拿到任何响应就清零）
 */
let pollTimer: ReturnType<typeof setTimeout> | null = null
let pollAttempt = 0
let pollStartedAt = 0
let consecutiveErrors = 0
let pollGeneration = 0
let restoreSeq = 0
let scoreFrame = 0
/** 账号/生命周期代次：切号或卸载后旧异步响应一律丢弃，避免跨账号回填 */
let scopeEpoch = 0

/** 当前展示阶段：结果被清空（用户改了输入/失败）时自动回落到准备阶段 */
const displayStage = computed<ResumeStage>(() => {
  if (stage.value === 'overview' || stage.value === 'optimize') {
    return result.value ? stage.value : 'prepare'
  }
  if (stage.value === 'analyzing') {
    if (submitting.value && !result.value) return 'analyzing'
    return result.value ? 'overview' : 'prepare'
  }
  return 'prepare'
})

/** 文本已填写即可提交，也用于上传区的「已上传」视觉 */
const hasResumeText = computed(() => resumeText.value.trim().length > 0)

/** 上传按钮的视觉随「识别中 / 已填充」变化；类名保持完整字符串，交给 Tailwind 静态扫描 */
const uploadButtonClass = computed(() =>
  [
    'flex min-h-[72px] w-full items-center gap-3.5 rounded-2xl border-2 px-4 py-3.5 text-left transition-colors',
    parsing.value ? 'cursor-wait opacity-80' : '',
    hasResumeText.value ? 'border-emerald-300 bg-emerald-50' : 'border-dashed border-rose-300 bg-white hover:border-rose-400 hover:bg-rose-50/50',
  ].join(' '),
)

/** 解析状态徽标文案；空态（未上传）不展示，因此返回空串 */
const parseStatusLabel = computed(() =>
  parseStatus.value === 'SUCCESS'
    ? '识别成功'
    : parseStatus.value === 'PARTIAL'
      ? '部分识别'
      : parseStatus.value === 'FAILED'
        ? '未识别到文本'
        : '',
)

const canSeeJdResult = computed(
  () => Boolean(result.value?.jdMatch) || jdRequirements.value.length > 0,
)
const effectiveResultView = computed(() => (canSeeJdResult.value ? resultView.value : 'score'))

/** 历史版本下拉选项：同一列表给「较早 / 较新」两个选择器复用 */
const historyOptions = computed(() =>
  history.value.map((item) => ({
    value: item.taskId,
    label: `${item.resumeName}（${item.overallScore ?? '—'} 分）`,
  })),
)

/** 取两次历史结果里出现过的全部维度名，逐项给出分数与差值；缺任一侧就不算差值 */
const compareRows = computed(() => {
  const older = history.value.find((item) => item.taskId === compareOldId.value)
  const newer = history.value.find((item) => item.taskId === compareNewId.value)
  if (!older || !newer) {
    return []
  }
  const names = Array.from(
    new Set([
      ...(older.dimensions ?? []).map((dimension) => dimension.name),
      ...(newer.dimensions ?? []).map((dimension) => dimension.name),
    ]),
  )
  return names.map((name) => {
    const scoreA = older.dimensions?.find((dimension) => dimension.name === name)?.score ?? null
    const scoreB = newer.dimensions?.find((dimension) => dimension.name === name)?.score ?? null
    return {
      name,
      scoreA,
      scoreB,
      delta: scoreA != null && scoreB != null ? scoreB - scoreA : null,
    }
  })
})

/** 必须选了两个不同版本才展示对比，避免「自己比自己」的无效结果 */
const canCompare = computed(() =>
  Boolean(compareOldId.value && compareNewId.value && compareOldId.value !== compareNewId.value),
)

/**
 * 逐段建议的展示模型：以本次确认原稿为底，只把可唯一定位且非空的改写标为可替换。
 * suggestion 仅作改写说明；originalSummary 仅作展示提示，都不参与替换。
 */
const sectionAdvices = computed(() =>
  buildResumeSections(
    resultOriginText.value,
    result.value?.sectionAdvice ?? [],
    rewrittenDrafts.value,
  ),
)

/** 当前位置的段落（逐段优化阶段一次只展示一段，移动端用上一段/下一段切换） */
const currentAdvice = computed<ResumeSectionModel | null>(
  () => sectionAdvices.value[selectedIndex.value] ?? null,
)

watch(
  () => sectionAdvices.value.length,
  (len) => {
    if (selectedIndex.value >= len) selectedIndex.value = 0
  },
)

/** 统计口径与实际合并结果一致：重叠冲突时只计入真正应用的段落 */
const adoptedCount = computed(
  () => resolveApplicableSections(sectionAdvices.value, adoptions.value).length,
)

function conflictNames(advice: ResumeSectionModel) {
  return advice.conflictKeys
    .map((key) => sectionAdvices.value.find((item) => item.key === key)?.name)
    .filter((name): name is string => Boolean(name))
    .join('、')
}

const ignoredCount = computed(
  () => sectionAdvices.value.filter((advice) => adoptions.value[advice.key] === 'ignored').length,
)

const hasMergedSource = computed(() => resultOriginText.value.trim().length > 0)

/** 合并稿始终以完整原稿为底，未采纳/不可定位的段落保持原文 */
const mergedText = computed(() =>
  mergeResumeText(resultOriginText.value, sectionAdvices.value, adoptions.value),
)

const jdRequirements = computed(() => result.value?.jdRequirements ?? [])

const jdCounts = computed(() => {
  const counts: Record<JdFilter, number> = {
    全部: jdRequirements.value.length,
    已具备: 0,
    表达不足: 0,
    缺失: 0,
  }
  for (const item of jdRequirements.value) {
    if (item.status) {
      counts[item.status] += 1
    }
  }
  return counts
})

/** 过滤标签的数据源：文案即后端状态枚举，数量来自 jdCounts */
const jdTabs = computed(() => [
  { key: '全部' as const, count: jdCounts.value['全部'] },
  { key: '已具备' as const, count: jdCounts.value['已具备'] },
  { key: '表达不足' as const, count: jdCounts.value['表达不足'] },
  { key: '缺失' as const, count: jdCounts.value['缺失'] },
])

const filteredJdRequirements = computed(() =>
  jdFilter.value === '全部'
    ? jdRequirements.value
    : jdRequirements.value.filter((item) => item.status === jdFilter.value),
)

/** JD 状态徽标的配色 */
function jdStatusClass(status: JdStatus | null) {
  if (status === '已具备') {
    return 'bg-emerald-50 text-emerald-800 border-emerald-200'
  }
  if (status === '表达不足') {
    return 'bg-amber-50 text-amber-800 border-amber-200'
  }
  if (status === '缺失') {
    return 'bg-rose-50 text-rose-800 border-rose-200'
  }
  return 'bg-gray-50 text-gray-700 border-gray-200'
}

/** 综合分对应的主色，分数越低越警示 */
function scoreColor(score: number) {
  if (score >= 80) {
    return '#047857'
  }
  if (score >= 60) {
    return '#1d4ed8'
  }
  if (score >= 40) {
    return '#b45309'
  }
  return '#b91c1c'
}

/** 综合分档位文案，与 scoreColor 同一套阈值 */
function scoreLabel(score: number) {
  if (score >= 80) {
    return '优秀'
  }
  if (score >= 60) {
    return '良好'
  }
  if (score >= 40) {
    return '一般'
  }
  return '需改进'
}

/** 档位徽标的底色（深色底保证白字对比度） */
function scoreBadgeClass(score: number) {
  if (score >= 80) {
    return 'bg-emerald-700'
  }
  if (score >= 60) {
    return 'bg-blue-700'
  }
  if (score >= 40) {
    return 'bg-amber-700'
  }
  return 'bg-red-700'
}

/** 单维度得分率对应的颜色（圆点与边框共用一个值） */
function dimensionColor(score: number, maxScore: number) {
  const ratio = score / maxScore
  if (ratio >= 0.75) {
    return '#047857'
  }
  if (ratio >= 0.5) {
    return '#b45309'
  }
  return '#b91c1c'
}

/** 单维度进度条配色，阈值与 dimensionColor 一致 */
function dimensionBarClass(score: number, maxScore: number) {
  const ratio = score / maxScore
  if (ratio >= 0.75) {
    return 'bg-emerald-600'
  }
  if (ratio >= 0.5) {
    return 'bg-amber-600'
  }
  return 'bg-red-600'
}

/** 当前段落详情卡的底色随采纳状态变化：已采纳绿、已忽略灰、待处理白 */
function adviceCardClass(key: string) {
  const state = adoptions.value[key]
  if (state === 'adopted') {
    return 'border-emerald-200 bg-emerald-50/40'
  }
  if (state === 'ignored') {
    return 'border-gray-200 bg-gray-50/80'
  }
  return 'border-teal-200 bg-white'
}

/** 段落状态文案（列表与详情共用） */
function adviceStatusMeta(key: string) {
  const state = adoptions.value[key]
  if (state === 'adopted') {
    return { label: '已采纳', cls: 'border-emerald-200 bg-emerald-50 text-emerald-800' }
  }
  if (state === 'ignored') {
    return { label: '已忽略', cls: 'border-gray-300 bg-gray-100 text-gray-700' }
  }
  return { label: '待处理', cls: 'border-teal-200 bg-teal-50 text-teal-800' }
}

/** 字节数转可读体积，上传信息行使用 */
function formatFileSize(bytes: number) {
  if (bytes < 1024) {
    return `${bytes} B`
  }
  if (bytes < 1024 * 1024) {
    return `${(bytes / 1024).toFixed(1)} KB`
  }
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

/** 历史条目时间展示；后端时间缺失或非法时原样返回，不显示 NaN */
function formatDateTime(value?: string | null) {
  if (!value) {
    return ''
  }
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    return value
  }
  return `${date.getMonth() + 1}月${date.getDate()}日 ${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
}

function currentUserId() {
  return authStore.userProfile?.id ?? null
}

function currentScope() {
  return { userId: currentUserId(), epoch: scopeEpoch }
}

function isScopeActive(scope: { userId: number | null; epoch: number }) {
  return scope.epoch === scopeEpoch && scope.userId === currentUserId()
}

function savePendingTask(taskId: string, userId: number | null = currentUserId()) {
  const key = pendingTaskStorageKey(userId)
  if (!key) {
    return
  }
  try {
    localStorage.setItem(key, taskId)
  } catch {
    // 存储不可用时仅影响刷新接回，不影响当前流程
  }
}

function readPendingTask(userId: number | null = currentUserId()) {
  const key = pendingTaskStorageKey(userId)
  if (!key) {
    return null
  }
  try {
    return localStorage.getItem(key)
  } catch {
    return null
  }
}

function clearPendingTask(userId: number | null = currentUserId()) {
  const key = pendingTaskStorageKey(userId)
  if (!key) {
    return
  }
  try {
    localStorage.removeItem(key)
  } catch {
    // 忽略存储异常
  }
}

function clearPollTimer() {
  if (pollTimer) {
    clearTimeout(pollTimer)
    pollTimer = null
  }
}

/** 启动轮询：重置计数并立刻排第一次查询（不等待即时请求，避免提交后再串一次长请求） */
function startPolling(taskId: string) {
  clearPollTimer()
  pollGeneration += 1
  const generation = pollGeneration
  pollAttempt = 0
  pollStartedAt = Date.now()
  consecutiveErrors = 0
  pollPaused.value = false
  schedulePoll(taskId, generation)
}

/** 按退避表排下一次查询；越靠后间隔越大，最多停在最后一个间隔 */
function schedulePoll(taskId: string, generation: number) {
  const delay = POLL_DELAYS[Math.min(pollAttempt, POLL_DELAYS.length - 1)]
  pollTimer = setTimeout(() => {
    pollTimer = null
    void pollOnce(taskId, generation)
  }, delay)
}

/** 进入终态（失败/不存在）：停表、清暂存、把错误展示到表单下方 */
function failTask(message: string) {
  clearPollTimer()
  pollGeneration += 1
  clearPendingTask()
  pollingTaskId.value = null
  submitting.value = false
  pollPaused.value = false
  stage.value = 'prepare'
  if (message) {
    errorMessage.value = message
  }
}

/**
 * 暂停查询（超时/连续网络异常）：只停定时器，保留任务号与待接回记录。
 * 刷新页面后可继续接回，页面内不允许重复提交。
 */
function pauseTask(message: string) {
  clearPollTimer()
  pollGeneration += 1
  pollPaused.value = true
  if (message) {
    errorMessage.value = message
  }
}

/** 把完成的任务结果写回页面，并切换到该任务的采纳状态 */
async function applyDoneResult(taskId: string, payload: Awaited<ReturnType<typeof getResumeOptimizeResult>>) {
  const resolvedTaskId = payload.taskId || taskId
  const originResume = (payload.resumeText ?? activeOrigin.resumeText ?? resumeText.value).trim()
  const originJd = (payload.jobDescription ?? activeOrigin.jobDescription ?? jobDescription.value).trim()
  activeTaskId.value = resolvedTaskId
  activeOrigin = { resumeText: originResume, jobDescription: originJd }
  resultOriginText.value = originResume
  resultOriginJobDesc.value = originJd
  result.value = payload.result ?? null
  loadAdoptionsForTask()
  normalizeConflictAdoptions()
  selectedIndex.value = 0
  finishDone(taskId, payload)
  if (result.value) {
    stage.value = 'overview'
    resultView.value = 'score'
  }
}

/** 完成后的统一收尾：清暂存、刷新额度与历史、启动动画 */
function finishDone(taskId: string, payload: Awaited<ReturnType<typeof getResumeOptimizeResult>>) {
  clearPollTimer()
  clearPendingTask()
  pollingTaskId.value = null
  submitting.value = false
  pollPaused.value = false
  errorMessage.value = null
  track('resume_completed', {
    sessionKey: taskId,
    props: {
      score: payload.result?.overallScore ?? 0,
      sections: payload.result?.sectionAdvice?.length ?? 0,
    },
  })
  track('resume_advice_shown', {
    sessionKey: taskId,
    props: { sections: payload.result?.sectionAdvice?.length ?? 0 },
  })
  void loadQuota()
  void nextTick().then(() => {
    animateScore()
    revealBars()
  })
  showSuccessToast('简历分析完成')
  void loadHistory()
}

/**
 * 查询一次任务状态。
 * - DONE：写回结果、刷新额度与历史，等 DOM 更新后启动分数与进度条动画
 * - FAILED / NOT_FOUND：终止轮询并给出可操作提示
 * - PROCESSING：继续排下一次
 * - 请求异常：累计到上限才暂停，否则继续重试（避免一次网络抖动就让用户重跑）
 */
async function pollOnce(taskId: string, generation: number) {
  if (generation !== pollGeneration) {
    return
  }
  const scope = currentScope()
  if (Date.now() - pollStartedAt > POLL_TIMEOUT_MS) {
    pauseTask('分析仍在进行，已暂停自动查询；可刷新页面继续接回结果，不会重复提交')
    return
  }
  pollAttempt += 1
  try {
    const payload = await getResumeOptimizeResult(taskId)
    if (generation !== pollGeneration || !isScopeActive(scope)) {
      return
    }
    consecutiveErrors = 0
    if (payload.status === 'DONE' && payload.result) {
      await applyDoneResult(taskId, payload)
      return
    }
    if (payload.status === 'FAILED') {
      track('resume_failed', { sessionKey: taskId })
      failTask(payload.errorMessage || '分析失败，请稍后重试')
      void loadQuota()
      return
    }
    if (payload.status === 'NOT_FOUND') {
      failTask('任务不存在或已过期，请重新分析')
      return
    }
    schedulePoll(taskId, generation)
  } catch {
    if (generation !== pollGeneration || !isScopeActive(scope)) {
      return
    }
    consecutiveErrors += 1
    if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
      pauseTask('网络异常，已暂停自动查询；请检查网络后刷新页面继续接回结果，不会重复提交')
      return
    }
    schedulePoll(taskId, generation)
  }
}

/** 读取剩余额度；失败时明确提示未知，不把读取失败渲染成 0 次或满额 */
async function loadQuota() {
  const scope = currentScope()
  try {
    const quota = await getResumeQuota()
    if (!isScopeActive(scope)) {
      return
    }
    const total = quota.totalRemaining ?? quota.remainingResumeOptimizations
    const extra = quota.extraRemaining ?? Math.max(0, total - quota.maxResumeOptimizations)
    quotaUnavailable.value = false
    quotaRemaining.value = total
    quotaMax.value = quota.maxResumeOptimizations
    quotaBase.value = quota.baseRemaining ?? Math.max(0, total - extra)
    quotaExtra.value = extra
  } catch {
    if (!isScopeActive(scope)) {
      return
    }
    quotaUnavailable.value = true
    quotaRemaining.value = null
  }
}

/** 程序回填输入：只替换值并更新基线，不触发「用户修改失效」逻辑 */
function applyRestoredInputs(resume?: string | null, jd?: string | null) {
  if (resume != null) {
    resumeText.value = resume
  }
  if (jd != null) {
    jobDescription.value = jd
  }
  syncInputBaseline()
}

/**
 * 页面打开时接回上一次的分析：结果直接展示，进行中的任务继续轮询。
 * 这是「分析在后台进行，可以离开页面」的实现基础。
 */
async function restoreLatest() {
  if (pollingTaskId.value || submitting.value) {
    return
  }
  const token = (restoreSeq += 1)
  const scope = currentScope()
  try {
    const latest = await getResumeOptimizeLatest()
    if (token !== restoreSeq || !isScopeActive(scope) || pollingTaskId.value || submitting.value) {
      return
    }
    const pendingTaskId = readPendingTask(scope.userId)
    if (!latest) {
      return
    }
    applyRestoredInputs(latest.resumeText, latest.jobDescription)
    if (latest.status === 'DONE' && latest.result) {
      const taskId = latest.taskId || pendingTaskId || ''
      activeTaskId.value = taskId || null
      activeOrigin = {
        resumeText: (latest.resumeText ?? resumeText.value).trim(),
        jobDescription: (latest.jobDescription ?? jobDescription.value).trim(),
      }
      resultOriginText.value = activeOrigin.resumeText
      resultOriginJobDesc.value = activeOrigin.jobDescription
      result.value = latest.result
      loadAdoptionsForTask()
      normalizeConflictAdoptions()
      selectedIndex.value = 0
      clearPendingTask(scope.userId)
      stage.value = 'overview'
      resultView.value = 'score'
      await nextTick()
      animateScore()
      revealBars()
      void loadHistory()
      return
    }
    if (latest.status === 'PROCESSING') {
      const taskId = latest.taskId || pendingTaskId
      if (!taskId) {
        return
      }
      activeTaskId.value = taskId
      activeOrigin = {
        resumeText: (latest.resumeText ?? resumeText.value).trim(),
        jobDescription: (latest.jobDescription ?? jobDescription.value).trim(),
      }
      pollingTaskId.value = taskId
      submitting.value = true
      errorMessage.value = null
      stage.value = 'analyzing'
      savePendingTask(taskId, scope.userId)
      startPolling(taskId)
      return
    }
    if (latest.status === 'FAILED') {
      clearPollTimer()
      pollGeneration += 1
      clearPendingTask(scope.userId)
      pollingTaskId.value = null
      submitting.value = false
      pollPaused.value = false
      stage.value = 'prepare'
      if (latest.errorMessage) {
        errorMessage.value = latest.errorMessage
      }
    }
  } catch {
    // 接不回不影响新分析，保持空状态
  }
}

/**
 * 上传并解析简历。
 * 依次处理：前端同步校验 → 后端解析 → 按 SUCCESS/PARTIAL/FAILED 给出不同反馈。
 * FAILED 且没有提取到文本时明确提示不支持 OCR，引导用户手动粘贴。
 */
async function handleFileChange(file: File) {
  const scope = currentScope()
  const basicError = await checkResumeContent(file)
  if (!isScopeActive(scope)) {
    return
  }
  if (basicError) {
    showErrorToast(basicError, '上传失败')
    return
  }
  parsing.value = true
  errorMessage.value = null
  try {
    const parsed = await parseInterviewResume(file)
    if (!isScopeActive(scope)) {
      return
    }
    const warnings = (parsed.warnings ?? []).filter((item) => item.trim())
    parseStatus.value = parsed.parseStatus
    track(
      parsed.parseStatus === 'SUCCESS'
        ? 'resume_parse_success'
        : parsed.parseStatus === 'PARTIAL'
          ? 'resume_parse_partial'
          : 'resume_parse_failed',
      { props: { textLength: (parsed.extractedText ?? '').length } },
    )
    parseWarnings.value = warnings
    parseFailedNoText.value =
      parsed.parseStatus === 'FAILED' && !(parsed.extractedText ?? '').trim()
    uploadedFile.value = file
    if (parsed.parseStatus === 'FAILED') {
      showErrorToast(
        warnings.join('；') ||
          '未识别到文本，可能是扫描件或图片型 PDF。系统不支持 OCR，请手动粘贴简历内容。',
        '未识别到文本',
      )
      return
    }
    if (parsed.parseStatus === 'PARTIAL') {
      showWarningToast(
        warnings.join('；') || '简历部分识别，内容可能不完整，请核对后再分析。',
        '上传提醒',
      )
    }
    resumeText.value = parsed.extractedText || ''
    // 版本名留空时用文件名兜底，方便之后在历史版本里认出版本
    if (!resumeName.value.trim()) {
      resumeName.value = file.name.replace(/\.[^.]+$/, '').slice(0, 40)
    }
  } catch (error) {
    if (!isScopeActive(scope)) {
      return
    }
    showErrorToast(error instanceof Error ? error.message : '简历解析失败', '上传失败')
  } finally {
    if (isScopeActive(scope)) {
      parsing.value = false
    }
  }
}

/** 提交异步分析：只拿 taskId，随后交给轮询；失败时保留输入，用户可直接重试 */
async function startAnalyze() {
  if (!resumeText.value.trim()) {
    errorMessage.value = '请先输入或上传简历内容'
    return
  }
  submitting.value = true
  errorMessage.value = null
  result.value = null
  pollPaused.value = false
  stage.value = 'analyzing'
  const submittedResume = resumeText.value.trim()
  const submittedJd = jobDescription.value.trim()
  const scope = currentScope()
  syncInputBaseline()
  restoreSeq += 1
  try {
    const { taskId } = await optimizeResumeAsync(
      submittedResume,
      submittedJd || undefined,
      {
        resumeName: resumeName.value.trim() || undefined,
        targetJob: targetJob.value.trim() || undefined,
      },
    )
    if (!isScopeActive(scope)) {
      return
    }
    activeTaskId.value = taskId
    activeOrigin = { resumeText: submittedResume, jobDescription: submittedJd }
    resultOriginText.value = submittedResume
    resultOriginJobDesc.value = submittedJd
    loadAdoptionsForTask()
    pollingTaskId.value = taskId
    savePendingTask(taskId, scope.userId)
    track('resume_submitted', {
      sessionKey: taskId,
      props: { hasJd: !!submittedJd },
    })
    startPolling(taskId)
  } catch (error) {
    if (!isScopeActive(scope)) {
      return
    }
    submitting.value = false
    stage.value = 'prepare'
    errorMessage.value = error instanceof Error ? error.message : '提交失败，请稍后重试'
  }
}

/** 分数从 0 缓动到目标分：1 秒、easeOutCubic，避免结果突然跳出 */
function animateScore() {
  cancelAnimationFrame(scoreFrame)
  displayScore.value = 0
  const target = result.value?.overallScore ?? 0
  const startAt = performance.now()
  const step = (now: number) => {
    const progress = Math.min((now - startAt) / 1000, 1)
    const eased = 1 - (1 - progress) ** 3
    displayScore.value = Math.round(eased * target)
    if (progress < 1) {
      scoreFrame = requestAnimationFrame(step)
    }
  }
  scoreFrame = requestAnimationFrame(step)
}

/** 维度进度条延迟展开：先归零再触发，宽度过渡才能被浏览器识别 */
function revealBars() {
  barsReady.value = false
  setTimeout(() => {
    barsReady.value = true
  }, 400)
}

/** 将旧缓存中同时采纳的重叠段落收敛为实际可应用的那一段，保证界面、统计与导出一致 */
function normalizeConflictAdoptions() {
  const chosen = new Set(
    resolveApplicableSections(sectionAdvices.value, adoptions.value).map((item) => item.section.key),
  )
  const next = { ...adoptions.value }
  let changed = false
  for (const advice of sectionAdvices.value) {
    if (next[advice.key] === 'adopted' && !chosen.has(advice.key)) {
      next[advice.key] = 'pending'
      changed = true
    }
  }
  if (changed) {
    adoptions.value = next
  }
}

/** 记录逐段采纳状态；首次采纳时上报一次埋点；重叠段落改为明确二选一 */
function setAdoption(key: string, state: AdoptionState) {
  const previous = adoptions.value[key]
  const next: Record<string, AdoptionState | undefined> = { ...adoptions.value, [key]: state }
  if (state === 'adopted') {
    const conflictKeys = sectionAdvices.value.find((advice) => advice.key === key)?.conflictKeys ?? []
    for (const conflictKey of conflictKeys) {
      if (next[conflictKey] === 'adopted') {
        next[conflictKey] = 'pending'
      }
    }
    if (previous !== 'adopted') {
      track('resume_section_adopted', { props: { sections: 1 } })
    }
  }
  adoptions.value = next
  persistAdoptions()
}

/** 保存用户手动改写的段落文本，导出时以它为准 */
function updateRewrite(key: string, text: string) {
  rewrittenDrafts.value = { ...rewrittenDrafts.value, [key]: text }
  persistAdoptions()
}

/** 改写框的输入回调：从原生事件里取当前段落的新文本 */
function onRewriteInput(key: string, event: Event) {
  const target = event.target as HTMLTextAreaElement
  updateRewrite(key, target.value)
  resizeRewriteTextarea()
}

/** 改写稿编辑框随内容自适应高度，封顶 480px 后内部滚动，避免超长简历无限撑开页面 */
function resizeRewriteTextarea() {
  const el = rewriteTextareaRef.value
  if (!el) return
  el.style.height = 'auto'
  const next = Math.min(
    REWRITE_TEXTAREA_MAX_HEIGHT,
    Math.max(REWRITE_TEXTAREA_MIN_HEIGHT, el.scrollHeight + 2),
  )
  el.style.height = `${next}px`
}

function scheduleRewriteResize() {
  void nextTick(() => resizeRewriteTextarea())
}

/** 一键采纳全部可替换段落；重叠冲突时按文档顺序只采纳不冲突的段落并提示 */
function adoptAll() {
  const replaceable = sectionAdvices.value
    .filter((advice) => advice.replaceable && advice.start !== null && advice.end !== null)
    .sort((a, b) => (a.start as number) - (b.start as number) || (b.end as number) - (b.start as number) - ((a.end as number) - (a.start as number)))
  const chosen = new Set<string>()
  let cursor = 0
  for (const advice of replaceable) {
    const start = advice.start as number
    const end = advice.end as number
    if (start < cursor) {
      continue
    }
    chosen.add(advice.key)
    cursor = end
  }
  if (chosen.size === 0) {
    showWarningToast('本次没有可定位且非空的改写稿，已保留全部原文', '无可采纳改写')
    return
  }
  const nextAdoptions: Record<string, AdoptionState | undefined> = { ...adoptions.value }
  for (const advice of sectionAdvices.value) {
    if (chosen.has(advice.key)) {
      nextAdoptions[advice.key] = 'adopted'
    } else if (advice.replaceable && nextAdoptions[advice.key] === 'adopted') {
      nextAdoptions[advice.key] = 'pending'
    }
  }
  const skipped = replaceable.length - chosen.size
  adoptions.value = nextAdoptions
  persistAdoptions()
  if (skipped > 0) {
    showWarningToast(
      `已采纳 ${chosen.size} 段，另有 ${skipped} 段因原文位置重叠未同时采纳，请逐段确认`,
      '存在重叠段落',
    )
  }
}

/** 复制合并稿到剪贴板；隐私内容只走系统剪贴板，不经埋点 */
async function copyMerged() {
  if (!hasMergedSource.value) {
    showErrorToast('未取得本次确认原稿，无法生成合并稿，请重新分析一次', '无法复制')
    return
  }
  try {
    await navigator.clipboard.writeText(mergedText.value)
    track('resume_exported', { props: { type: 'clipboard', adopted: adoptedCount.value } })
    showSuccessToast('已复制完整简历文本')
  } catch {
    showErrorToast('复制失败，请手动选择文本复制', '复制失败')
  }
}

/** 导出合并稿：复制、md、txt 全部来自同一份合并结果，不额外改写结构 */
function downloadMerged(extension: 'md' | 'txt') {
  if (!hasMergedSource.value) {
    showErrorToast('未取得本次确认原稿，无法生成合并稿，请重新分析一次', '无法导出')
    return
  }
  const text = mergedText.value
  const blob = new Blob([text], { type: 'text/plain;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `简历-优化稿.${extension}`
  link.click()
  URL.revokeObjectURL(url)
  track('resume_exported', { props: { type: extension, adopted: adoptedCount.value } })
  showSuccessToast(`已导出 .${extension}，请核对后使用`)
}

/** 按当前用户 + 任务读取采纳状态与草稿；无法归属的旧缓存不导入 */
function loadAdoptionsForTask() {
  const key = adoptionStorageKey(currentUserId(), activeTaskId.value)
  if (!key) {
    adoptions.value = {}
    rewrittenDrafts.value = {}
    return
  }
  let raw: string | null = null
  try {
    raw = localStorage.getItem(key)
  } catch {
    raw = null
  }
  const parsed = parseStoredAdoptions(raw)
  adoptions.value = parsed.adoptions
  rewrittenDrafts.value = parsed.rewrites
}

function persistAdoptions() {
  const key = adoptionStorageKey(currentUserId(), activeTaskId.value)
  if (!key) {
    return
  }
  try {
    localStorage.setItem(
      key,
      JSON.stringify({ adoptions: adoptions.value, rewrites: rewrittenDrafts.value }),
    )
  } catch {
    // 存储写满或被禁用时不影响使用
  }
}

/** 历史版本列表；失败与空数据分开呈现 */
async function loadHistory() {
  const scope = currentScope()
  historyLoading.value = true
  historyError.value = ''
  try {
    const items = await getResumeHistory(20)
    if (!isScopeActive(scope)) {
      return
    }
    history.value = items
  } catch (err) {
    if (!isScopeActive(scope)) {
      return
    }
    historyError.value = err instanceof Error ? err.message : '获取历史版本失败'
  } finally {
    if (isScopeActive(scope)) {
      historyLoading.value = false
    }
  }
}

/** 打开历史版本抽屉（失败时由用户点击「重试」，不自动消耗额外请求） */
function openHistory() {
  historyOpen.value = true
}

/**
 * 恢复被暂停的查询（超时/连续网络异常后）：只按原任务号继续查询，不重新提交、不重复扣次数。
 */
function resumePolling() {
  if (!pollingTaskId.value || !pollPaused.value) return
  pollPaused.value = false
  consecutiveErrors = 0
  errorMessage.value = null
  stage.value = 'analyzing'
  startPolling(pollingTaskId.value)
}

function goStage(next: ResumeStage) {
  if (next === 'prepare') {
    stage.value = 'prepare'
  } else if (next === 'overview') {
    if (result.value) stage.value = 'overview'
  } else if (next === 'optimize') {
    if (result.value) stage.value = 'optimize'
  } else if (next === 'analyzing') {
    if (submitting.value && !result.value) stage.value = 'analyzing'
  }
  if (typeof window !== 'undefined' && typeof window.scrollTo === 'function') {
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }
}

function canGoStage(target: ResumeStage) {
  if (target === 'prepare') return displayStage.value !== 'prepare' || true
  if (target === 'analyzing') return submitting.value && !result.value
  if (target === 'overview' || target === 'optimize') return Boolean(result.value)
  return false
}

function selectSection(index: number) {
  if (index < 0 || index >= sectionAdvices.value.length) return
  selectedIndex.value = index
}

watch(
  [selectedIndex, () => currentAdvice.value?.key, rewrittenDrafts, stage, resultView],
  scheduleRewriteResize,
  { flush: 'post' },
)

function prevSection() {
  selectSection(selectedIndex.value - 1)
}

function nextSection() {
  selectSection(selectedIndex.value + 1)
}

/** 切换账号/退出登录：清空上一个用户留在内存中的简历、结果与采纳状态 */
function resetUserScopedState() {
  clearPollTimer()
  pollGeneration += 1
  restoreSeq += 1
  scopeEpoch += 1
  resumeText.value = ''
  jobDescription.value = ''
  resumeName.value = ''
  targetJob.value = ''
  parsing.value = false
  submitting.value = false
  result.value = null
  errorMessage.value = null
  pollingTaskId.value = null
  pollPaused.value = false
  activeTaskId.value = null
  resultOriginText.value = ''
  resultOriginJobDesc.value = ''
  activeOrigin = { resumeText: '', jobDescription: '' }
  inputBaseline = { resumeText: '', jobDescription: '' }
  uploadedFile.value = null
  parseStatus.value = null
  parseWarnings.value = []
  parseFailedNoText.value = false
  adoptions.value = {}
  rewrittenDrafts.value = {}
  mergedVisible.value = false
  stage.value = 'prepare'
  resultView.value = 'score'
  selectedIndex.value = 0
  profileMetaOpen.value = false
  history.value = []
  historyError.value = ''
  historyLoading.value = false
  historyOpen.value = false
  compareOldId.value = ''
  compareNewId.value = ''
  quotaRemaining.value = null
  quotaMax.value = 0
  quotaBase.value = 0
  quotaExtra.value = 0
  quotaUnavailable.value = false
}

onMounted(() => {
  void loadQuota()
  void restoreLatest()
  void loadHistory()
  if (typeof window !== 'undefined') {
    window.addEventListener('resize', resizeRewriteTextarea)
  }
})

onUnmounted(() => {
  clearPollTimer()
  pollGeneration += 1
  scopeEpoch += 1
  cancelAnimationFrame(scoreFrame)
  if (typeof window !== 'undefined') {
    window.removeEventListener('resize', resizeRewriteTextarea)
  }
})

// 账号变化（含初始未加载→已登录、登录/退出/换号）时清理并重新拉取本人数据，避免串号
watch(
  () => authStore.userProfile?.id,
  (id, previous) => {
    if (id === previous) {
      return
    }
    resetUserScopedState()
    if (id != null) {
      void loadQuota()
      void restoreLatest()
      void loadHistory()
    }
  },
)

// 只有用户真的改了简历/JD 才让旧评分/错误提示失效；程序回填与基线一致时保留状态
watch([resumeText, jobDescription], () => {
  if (!isUserModifiedInput()) {
    return
  }
  result.value = null
  if (!submitting.value && !pollPaused.value) {
    errorMessage.value = null
  }
  if (stage.value === 'overview' || stage.value === 'optimize') {
    stage.value = 'prepare'
  }
  syncInputBaseline()
})
</script>

<template>
  <main class="mx-auto w-full max-w-[1080px] px-4 py-5 sm:px-6 lg:px-8 lg:py-6">
    <!-- 页头：标题（准备阶段给说明，进入结果/逐段后只留标题、额度与历史入口） -->
    <header class="mb-4 flex flex-wrap items-start justify-between gap-3">
      <div class="min-w-0">
        <h1 class="text-xl font-extrabold tracking-tight text-gray-900 sm:text-2xl">简历优化</h1>
        <p v-if="displayStage === 'prepare'" class="mt-1 max-w-2xl text-sm font-medium leading-relaxed text-gray-600">
          AI 将从<b class="text-gray-800">完整性、关键词、结构、表达</b>四个维度分析简历，给出逐段修改建议，并结合面试表现反向复盘。
        </p>
      </div>
      <div class="flex flex-wrap items-center gap-2">
        <span
          v-if="quotaRemaining !== null"
          class="inline-flex min-h-[40px] items-center gap-1.5 rounded-2xl border px-3 text-xs font-extrabold"
          :class="quotaRemaining > 0 ? 'border-emerald-200 bg-emerald-50 text-emerald-800' : 'border-red-200 bg-red-50 text-red-800'"
        >
          {{ quotaRemaining > 0 ? `今日剩余 ${quotaRemaining} 次` : '今日次数已用完' }}
        </span>
        <button
          type="button"
          class="inline-flex min-h-[40px] items-center gap-1.5 rounded-2xl border border-gray-300 bg-white px-3 text-xs font-extrabold text-gray-800 shadow-sm transition hover:bg-gray-50"
          @click="openHistory"
        >
          <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 8v4l3 3m6-3a9 9 0 11-18 0 9 9 0 0118 0z" />
          </svg>
          历史版本（{{ history.length }}）
        </button>
      </div>
    </header>

    <!-- 额度读取失败：明确未知并可重试，不按 0 次或满额展示 -->
    <div
      v-if="quotaUnavailable"
      role="status"
      class="mb-4 flex flex-wrap items-center justify-between gap-2 rounded-2xl border border-amber-200 bg-amber-50/90 px-4 py-3 text-xs font-bold text-amber-800"
    >
      <span>剩余额度暂时无法确认，请稍后重试（不会按 0 次或满额展示）</span>
      <button type="button" class="min-h-[36px] rounded-xl border border-amber-300 bg-white px-4 font-extrabold text-amber-800 hover:bg-amber-100" @click="loadQuota">重试</button>
    </div>

    <!-- 阶段步进（进入结果/逐段阶段保持紧凑；可回看已完成的阶段） -->
    <nav aria-label="简历优化阶段" class="mb-4 flex items-center gap-1 rounded-2xl border border-white bg-white/85 p-1.5 shadow-card backdrop-blur-md sm:gap-1.5 sm:p-2">
      <button
        type="button"
        class="flex min-h-[40px] min-w-0 flex-1 items-center justify-center gap-1.5 rounded-xl px-1.5 text-[11px] font-extrabold transition-colors sm:justify-start sm:gap-2 sm:px-2.5 sm:text-xs"
        :class="displayStage === 'prepare' ? 'bg-rose-50 text-gray-900' : 'text-gray-700 hover:bg-gray-50'"
        :aria-current="displayStage === 'prepare' ? 'step' : undefined"
        @click="goStage('prepare')"
      >
        <span class="flex h-6 w-6 flex-shrink-0 items-center justify-center rounded-full text-[11px]" :class="displayStage === 'prepare' ? 'bg-gradient-to-br from-rose-600 to-orange-700 text-white' : hasResumeText || result ? 'bg-emerald-100 text-emerald-800' : 'bg-gray-100 text-gray-600'">1</span>
        <span class="truncate"><span class="sm:hidden">准备</span><span class="hidden sm:inline">准备简历</span></span>
      </button>
      <span class="h-0.5 w-2 flex-shrink-0 rounded-full bg-gray-200" aria-hidden="true" />
      <button
        type="button"
        class="flex min-h-[40px] min-w-0 flex-1 items-center justify-center gap-1.5 rounded-xl px-1.5 text-[11px] font-extrabold transition-colors sm:justify-start sm:gap-2 sm:px-2.5 sm:text-xs"
        :class="displayStage === 'analyzing' ? 'bg-sky-50 text-gray-900' : 'text-gray-600'"
        :aria-current="displayStage === 'analyzing' ? 'step' : undefined"
        :disabled="!canGoStage('analyzing')"
        @click="goStage('analyzing')"
      >
        <span class="flex h-6 w-6 flex-shrink-0 items-center justify-center rounded-full text-[11px]" :class="displayStage === 'analyzing' ? 'bg-sky-700 text-white' : displayStage !== 'prepare' ? 'bg-emerald-100 text-emerald-800' : 'bg-gray-100 text-gray-600'">2</span>
        <span class="truncate"><span class="sm:hidden">分析</span><span class="hidden sm:inline">AI 分析</span></span>
      </button>
      <span class="h-0.5 w-2 flex-shrink-0 rounded-full bg-gray-200" aria-hidden="true" />
      <button
        type="button"
        class="flex min-h-[40px] min-w-0 flex-1 items-center justify-center gap-1.5 rounded-xl px-1.5 text-[11px] font-extrabold transition-colors sm:justify-start sm:gap-2 sm:px-2.5 sm:text-xs"
        :class="displayStage === 'overview' ? 'bg-violet-50 text-gray-900' : result ? 'text-gray-700 hover:bg-gray-50' : 'cursor-default text-gray-500'"
        :aria-current="displayStage === 'overview' ? 'step' : undefined"
        :disabled="!canGoStage('overview')"
        @click="goStage('overview')"
      >
        <span class="flex h-6 w-6 flex-shrink-0 items-center justify-center rounded-full text-[11px]" :class="displayStage === 'overview' ? 'bg-violet-700 text-white' : result ? 'bg-emerald-100 text-emerald-800' : 'bg-gray-100 text-gray-600'">3</span>
        <span class="truncate"><span class="sm:hidden">结果</span><span class="hidden sm:inline">结果总览</span></span>
      </button>
      <span class="h-0.5 w-2 flex-shrink-0 rounded-full bg-gray-200" aria-hidden="true" />
      <button
        type="button"
        class="flex min-h-[40px] min-w-0 flex-1 items-center justify-center gap-1.5 rounded-xl px-1.5 text-[11px] font-extrabold transition-colors sm:justify-start sm:gap-2 sm:px-2.5 sm:text-xs"
        :class="displayStage === 'optimize' ? 'bg-teal-50 text-gray-900' : result ? 'text-gray-700 hover:bg-gray-50' : 'cursor-default text-gray-500'"
        :aria-current="displayStage === 'optimize' ? 'step' : undefined"
        :disabled="!canGoStage('optimize')"
        @click="goStage('optimize')"
      >
        <span class="flex h-6 w-6 flex-shrink-0 items-center justify-center rounded-full text-[11px]" :class="displayStage === 'optimize' ? 'bg-teal-700 text-white' : 'bg-gray-100 text-gray-600'">4</span>
        <span class="truncate"><span class="sm:hidden">逐段</span><span class="hidden sm:inline">逐段优化</span></span>
      </button>
    </nav>

    <!-- ======================= 阶段 1：准备简历 ======================= -->
    <section v-show="displayStage === 'prepare'" aria-label="准备简历">
      <div class="grid gap-4 lg:grid-cols-[minmax(0,1fr)_320px] lg:items-start">
        <!-- 左列：上传与简历正文 -->
        <div class="min-w-0 space-y-4">
          <div class="rounded-3xl border border-white bg-white/85 p-5 shadow-raised backdrop-blur-md sm:p-6">
            <div class="mb-3 flex flex-wrap items-center justify-between gap-2">
              <h2 class="text-sm font-extrabold text-gray-900">上传简历</h2>
              <span class="text-xs font-semibold text-gray-600">支持 PDF、Word（DOC、DOCX），最大 5MB</span>
            </div>
            <FileDropZone
              accept=".pdf,.doc,.docx"
              :disabled="parsing"
              aria-label="上传简历文件"
              :button-class="uploadButtonClass"
              @change="handleFileChange"
            >
              <span
                class="inline-flex h-11 w-11 flex-shrink-0 items-center justify-center rounded-xl"
                :class="hasResumeText ? 'bg-emerald-100 text-emerald-700' : 'bg-rose-100 text-rose-700'"
              >
                <svg v-if="parsing" class="h-5 w-5 animate-spin" fill="none" viewBox="0 0 24 24" aria-hidden="true">
                  <circle class="opacity-25" cx="12" cy="12" r="10" stroke="currentColor" stroke-width="4" />
                  <path class="opacity-75" fill="currentColor" d="M4 12a8 8 0 018-8V0C5.373 0 0 5.373 0 12h4z" />
                </svg>
                <svg v-else-if="hasResumeText" class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                  <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.2" d="M5 13l4 4L19 7" />
                </svg>
                <svg v-else class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                  <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.2" d="M7 16a4 4 0 01-.88-7.903A5 5 0 1115.9 6L16 6a5 5 0 011 9.9M9 19l3 3m0 0l3-3-3 3V10" />
                </svg>
              </span>
              <span class="min-w-0 flex-1">
                <span class="block text-sm font-extrabold text-gray-900">
                  {{ parsing ? '简历识别中...' : hasResumeText ? '简历已填充，点击可重新上传' : '点击上传简历文件' }}
                </span>
                <span class="mt-0.5 block text-xs font-semibold text-gray-600">上传后自动提取文本并填入下方，可先核对再分析</span>
              </span>
            </FileDropZone>

            <!-- 解析结果：文件名、体积、识别状态；失败/部分识别给出可操作说明 -->
            <div
              v-if="uploadedFile"
              class="mt-3 rounded-2xl border px-4 py-3"
              :class="
                parseStatus === 'SUCCESS'
                  ? 'border-emerald-200 bg-emerald-50'
                  : parseStatus === 'PARTIAL'
                    ? 'border-amber-200 bg-amber-50'
                    : 'border-rose-200 bg-rose-50'
              "
            >
              <div class="flex items-center gap-3">
                <div class="min-w-0 flex-1">
                  <p class="truncate text-sm font-extrabold text-gray-900">{{ uploadedFile.name }}</p>
                  <p class="text-xs font-semibold text-gray-600">{{ formatFileSize(uploadedFile.size) }}</p>
                </div>
                <span
                  class="flex-shrink-0 rounded-full border px-2.5 py-0.5 text-xs font-extrabold"
                  :class="
                    parseStatus === 'SUCCESS'
                      ? 'border-emerald-200 bg-white text-emerald-800'
                      : parseStatus === 'PARTIAL'
                        ? 'border-amber-200 bg-white text-amber-800'
                        : 'border-rose-200 bg-white text-rose-800'
                  "
                >
                  {{ parseStatusLabel }}
                </span>
              </div>
              <p
                v-if="parseStatus === 'FAILED' && (parseWarnings.length || parseFailedNoText)"
                class="mt-2 text-xs font-bold leading-relaxed text-rose-800"
              >
                {{
                  parseWarnings.length
                    ? parseWarnings.join('；')
                    : '未识别到文本，可能是扫描件或图片型 PDF。系统不支持 OCR，请打开原文件复制文字后粘贴到下方文本框。'
                }}
              </p>
              <p
                v-else-if="parseStatus === 'PARTIAL' && parseWarnings.length"
                class="mt-2 text-xs font-bold leading-relaxed text-amber-800"
              >
                {{ parseWarnings.join('；') }}
              </p>
            </div>
          </div>

          <div class="rounded-3xl border border-white bg-white/85 p-5 shadow-raised backdrop-blur-md sm:p-6">
            <div class="mb-2 flex flex-wrap items-center justify-between gap-2">
              <label class="text-sm font-extrabold text-gray-900" for="resume-text-input">
                简历内容 <span class="font-semibold text-gray-600">— 上传后自动填充，请核对并按需修正</span>
              </label>
              <span class="text-xs font-semibold text-gray-600">{{ resumeText.trim().length }} 字</span>
            </div>
            <p
              v-if="parseStatus === 'SUCCESS' || parseStatus === 'PARTIAL'"
              class="mb-2 rounded-xl border border-emerald-200 bg-emerald-50 px-3 py-2 text-xs font-bold text-emerald-800"
            >
              这是从文件中提取的文本，可直接修改。确认无误后再开始分析，避免识别误差影响评分。
            </p>
            <textarea
              id="resume-text-input"
              v-model="resumeText"
              class="w-full resize-y rounded-2xl border border-gray-200 bg-white p-4 text-sm leading-relaxed text-gray-800 placeholder:text-gray-500 focus:border-rose-400 focus:outline-none focus:ring-2 focus:ring-rose-100"
              rows="12"
              placeholder="上传 PDF/Word 文件后这里会自动填充简历文本，您也可以直接在此粘贴简历内容...

示例结构：
教育背景：XX大学 计算机科学 本科 2019-2023
技术栈：Java、Spring Boot、MySQL、Redis、Docker...

项目经历：
1. XX商城后台系统 — 负责核心交易链路开发，基于 Spring Boot + MyBatis，日均处理订单 10w+
2. ..."
            />
          </div>
        </div>

        <!-- 右列：分析设置 + 额度与提交 -->
        <aside class="space-y-4 lg:sticky lg:top-4">
          <div class="rounded-3xl border border-white bg-white/85 p-5 shadow-raised backdrop-blur-md">
            <h2 class="text-sm font-extrabold text-gray-900">分析设置</h2>

            <div class="mt-3">
              <label class="mb-1.5 block text-xs font-extrabold text-gray-700" for="resume-jd-input">
                岗位描述（JD） <span class="font-semibold text-gray-600">可选，填写后可获得匹配度分析</span>
              </label>
              <textarea
                id="resume-jd-input"
                v-model="jobDescription"
                class="w-full resize-y rounded-2xl border border-gray-200 bg-white p-3 text-sm leading-relaxed text-gray-800 placeholder:text-gray-500 focus:border-rose-400 focus:outline-none focus:ring-2 focus:ring-rose-100"
                rows="5"
                placeholder="粘贴目标岗位的 JD 描述，AI 将分析简历与岗位的匹配程度，并指出需要加强的方向..."
              />
              <p v-if="jobDescription.trim()" class="mt-1.5 text-xs font-bold leading-relaxed text-sky-800">
                填写 JD 后可获得结构化要求清单：逐条判定「已具备 / 表达不足 / 缺失」并给出动作。
              </p>
            </div>

            <!-- 版本信息（选填）：默认收起，保留摘要 -->
            <div class="mt-3 overflow-hidden rounded-2xl border border-gray-200 bg-white">
              <button
                type="button"
                class="flex min-h-[44px] w-full items-center justify-between gap-2 px-3 text-left text-xs font-extrabold text-gray-800"
                :aria-expanded="profileMetaOpen"
                aria-controls="resume-meta-panel"
                @click="profileMetaOpen = !profileMetaOpen"
              >
                <span>版本信息 <span class="font-semibold text-gray-600">（可选）</span></span>
                <span class="flex min-w-0 items-center gap-1.5 font-bold text-gray-600">
                  <span class="truncate">{{ resumeName.trim() || targetJob.trim() ? `${resumeName.trim() || '未命名'}${targetJob.trim() ? ' · ' + targetJob.trim() : ''}` : '未填写' }}</span>
                  <svg class="h-4 w-4 flex-shrink-0 transition-transform" :class="profileMetaOpen ? 'rotate-180' : ''" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                    <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.4" d="M6 9l6 6 6-6" />
                  </svg>
                </span>
              </button>
              <div v-if="profileMetaOpen" id="resume-meta-panel" class="space-y-3 border-t border-gray-100 p-3">
                <div>
                  <label class="mb-1 block text-xs font-extrabold text-gray-700" for="resume-name-input">简历版本名称 <span class="font-semibold text-gray-600">用于历史版本区分</span></label>
                  <input
                    id="resume-name-input"
                    v-model="resumeName"
                    type="text"
                    maxlength="64"
                    class="w-full rounded-xl border border-gray-200 bg-white px-3 py-2.5 text-sm font-medium text-gray-800 placeholder:text-gray-500 focus:border-rose-400 focus:outline-none focus:ring-2 focus:ring-rose-100"
                    placeholder="例如：后端开发-主版本"
                  />
                </div>
                <div>
                  <label class="mb-1 block text-xs font-extrabold text-gray-700" for="resume-target-input">目标岗位 <span class="font-semibold text-gray-600">便于多岗位对比</span></label>
                  <input
                    id="resume-target-input"
                    v-model="targetJob"
                    type="text"
                    maxlength="128"
                    class="w-full rounded-xl border border-gray-200 bg-white px-3 py-2.5 text-sm font-medium text-gray-800 placeholder:text-gray-500 focus:border-rose-400 focus:outline-none focus:ring-2 focus:ring-rose-100"
                    placeholder="例如：Java 后端工程师"
                  />
                </div>
              </div>
            </div>
          </div>

          <div class="rounded-3xl border border-white bg-white/85 p-5 shadow-raised backdrop-blur-md">
            <template v-if="quotaRemaining !== null">
              <div class="flex items-start justify-between gap-3">
                <div class="min-w-0">
                  <p class="text-xs font-bold text-gray-600">今日剩余分析次数</p>
                  <p class="mt-1 text-2xl font-extrabold leading-none" :class="quotaRemaining > 0 ? 'text-emerald-700' : 'text-red-700'">
                    {{ quotaRemaining }} <span class="text-xs font-bold text-gray-600">次</span>
                  </p>
                  <p class="mt-1.5 text-xs font-semibold leading-relaxed" :class="quotaRemaining > 0 ? 'text-gray-600' : 'text-red-700'">
                    <template v-if="quotaRemaining > 0">
                      基础 {{ quotaBase }}/{{ quotaMax }} 次<template v-if="quotaExtra > 0">，另含赠送 {{ quotaExtra }} 次</template>
                    </template>
                    <template v-else>今日次数已用完，明天再来吧；已完成的结果仍可查看与导出。</template>
                  </p>
                </div>
                <div class="flex flex-shrink-0 flex-wrap justify-end gap-1 pt-5" aria-hidden="true">
                  <span
                    v-for="index in quotaMax"
                    :key="index"
                    class="h-2 w-2 rounded-full"
                    :class="index <= quotaBase ? 'bg-emerald-600' : index <= quotaBase + quotaExtra ? 'bg-violet-500' : 'bg-gray-200'"
                  />
                </div>
              </div>
              <p v-if="quotaExtra > 0" class="mt-1 text-right text-xs font-bold text-violet-800">含赠送 {{ quotaExtra }} 次</p>
            </template>

            <!-- 提交失败 / 任务失败的统一提示位（保留输入，可直接重试） -->
            <div
              v-if="errorMessage && !pollPaused"
              role="alert"
              class="mt-3 flex items-start gap-2 rounded-2xl border border-red-200 bg-red-50 px-3 py-2.5 text-xs font-bold leading-relaxed text-red-800"
            >
              <svg class="mt-0.5 h-4 w-4 flex-shrink-0" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 8v4m0 4h.01M21 12a9 9 0 11-18 0 9 9 0 0118 0z" />
              </svg>
              <span>{{ errorMessage }}（你的输入已保留，可直接重试）</span>
            </div>

            <button
              type="button"
              class="mt-3 flex min-h-[52px] w-full items-center justify-center gap-2 rounded-2xl bg-gradient-to-r from-rose-600 to-orange-700 px-5 text-base font-extrabold text-white shadow-[0_8px_20px_rgba(190,18,60,0.28)] transition hover:from-rose-700 hover:to-orange-800 disabled:cursor-not-allowed disabled:opacity-60 disabled:shadow-none"
              :disabled="submitting || !resumeText.trim()"
              @click="startAnalyze"
            >
              <span v-if="submitting" class="h-4 w-4 animate-spin rounded-full border-2 border-white/40 border-t-white" aria-hidden="true" />
              <svg v-else class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.2" d="M13 10V3L4 14h7v7l9-11h-7z" />
              </svg>
              {{ submitting ? 'AI 正在分析简历...' : '开始分析' }}
            </button>
            <p v-if="!resumeText.trim()" class="mt-2 text-center text-xs font-semibold text-gray-600">请先上传简历或粘贴正文，再开始分析。</p>
            <p v-else-if="submitting" class="mt-2 text-center text-xs font-semibold text-gray-600">正在提交分析任务…</p>
            <p v-else class="mt-2 text-center text-xs font-semibold leading-relaxed text-gray-600">
              从四个维度评估并给出逐段建议，约 10–20 秒；分析在后台进行，可离开页面。
            </p>
          </div>
        </aside>
      </div>
    </section>

    <!-- ======================= 阶段 2：AI 分析中 ======================= -->
    <section v-if="displayStage === 'analyzing'" aria-label="AI 正在分析简历">
      <div v-if="pollPaused" class="rounded-3xl border border-amber-200 bg-white/90 p-6 text-center shadow-raised sm:p-10" role="status">
        <div class="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-amber-50 text-amber-700">
          <svg class="h-7 w-7" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 8v4l3 3m6-3a9 9 0 11-18 0 9 9 0 0118 0z" />
          </svg>
        </div>
        <h2 class="mt-4 text-lg font-extrabold text-amber-900">分析查询已暂停</h2>
        <p class="mx-auto mt-2 max-w-md text-sm font-medium leading-relaxed text-gray-700">
          {{ errorMessage || '分析仍在后台进行，刷新页面可继续接回结果，不会重复提交。' }}
        </p>
        <p class="mx-auto mt-4 inline-flex rounded-2xl border border-amber-200 bg-amber-50 px-4 py-2 text-xs font-extrabold text-amber-800">
          已保留本次任务号，不会重复提交，也不会重复消耗次数
        </p>
        <div class="mt-5 flex flex-col justify-center gap-2 sm:flex-row">
          <button type="button" class="inline-flex min-h-[44px] items-center justify-center rounded-2xl bg-gradient-to-r from-rose-600 to-orange-700 px-5 text-sm font-extrabold text-white shadow-sm transition hover:from-rose-700 hover:to-orange-800" @click="resumePolling">
            继续查询进度
          </button>
          <button type="button" class="inline-flex min-h-[44px] items-center justify-center rounded-2xl border border-gray-300 bg-white px-5 text-sm font-extrabold text-gray-700 transition hover:bg-gray-50" @click="goStage('prepare')">
            查看本次输入
          </button>
        </div>
      </div>

      <div v-else class="rounded-3xl border border-white bg-white/90 p-6 text-center shadow-raised backdrop-blur-md sm:p-10" role="status" aria-live="polite">
        <AppLoading variant="spinner" size="lg" text="AI 正在分析简历…" />
        <p class="mt-3 text-sm font-medium text-gray-600">从四个维度综合评估，大约需要 10–20 秒</p>
        <div class="mx-auto mt-5 grid max-w-md grid-cols-2 gap-2 sm:grid-cols-4">
          <div class="rounded-xl border border-rose-200 bg-rose-50 px-2 py-2 text-xs font-extrabold text-rose-800">完整性</div>
          <div class="rounded-xl border border-gray-200 bg-gray-50 px-2 py-2 text-xs font-extrabold text-gray-700">关键词</div>
          <div class="rounded-xl border border-gray-200 bg-gray-50 px-2 py-2 text-xs font-extrabold text-gray-700">结构</div>
          <div class="rounded-xl border border-gray-200 bg-gray-50 px-2 py-2 text-xs font-extrabold text-gray-700">表达</div>
        </div>
        <p class="mx-auto mt-5 inline-flex max-w-md rounded-2xl border border-rose-200 bg-rose-50 px-4 py-2 text-xs font-bold leading-relaxed text-rose-800">
          分析在后台进行，您可以离开此页面，完成后将自动显示结果
        </p>
      </div>
    </section>

    <!-- ======================= 阶段 3：结果总览（综合评分 / 岗位匹配） ======================= -->
    <section v-if="displayStage === 'overview'" aria-label="结果总览" class="space-y-4">
      <template v-if="result">
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div v-if="canSeeJdResult" class="inline-flex gap-1 rounded-2xl border border-white bg-white/90 p-1 shadow-card" role="tablist" aria-label="结果视图">
          <button
            type="button"
            role="tab"
            data-result-tab="score"
            :aria-selected="effectiveResultView === 'score'"
            class="min-h-[40px] rounded-xl px-3.5 text-xs font-extrabold transition-colors sm:text-sm"
            :class="effectiveResultView === 'score' ? 'bg-violet-700 text-white' : 'text-gray-700 hover:bg-violet-50 hover:text-violet-800'"
            @click="resultView = 'score'"
          >
            综合评分
          </button>
          <button
            type="button"
            role="tab"
            data-result-tab="jd"
            :aria-selected="effectiveResultView === 'jd'"
            class="min-h-[40px] rounded-xl px-3.5 text-xs font-extrabold transition-colors sm:text-sm"
            :class="effectiveResultView === 'jd' ? 'bg-violet-700 text-white' : 'text-gray-700 hover:bg-violet-50 hover:text-violet-800'"
            @click="resultView = 'jd'"
          >
            岗位匹配 <span class="font-bold">{{ jdRequirements.length }}</span>
          </button>
        </div>
        <span v-else class="text-sm font-extrabold text-gray-900">综合评分</span>
        <div class="flex flex-wrap gap-2">
          <button type="button" class="inline-flex min-h-[40px] items-center rounded-xl border border-gray-300 bg-white px-3.5 text-xs font-extrabold text-gray-700 transition hover:bg-gray-50" @click="goStage('prepare')">
            返回修改简历
          </button>
          <button
            type="button"
            class="inline-flex min-h-[40px] items-center gap-1.5 rounded-xl bg-teal-700 px-4 text-xs font-extrabold text-white shadow-sm transition hover:bg-teal-800"
            @click="goStage('optimize')"
          >
            开始逐段优化
            <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M5 12h14m-6-6l6 6-6 6" />
            </svg>
          </button>
        </div>
      </div>

      <!-- 综合评分 -->
      <template v-if="effectiveResultView === 'score'">
        <div class="overflow-hidden rounded-3xl border border-white bg-white/90 shadow-raised backdrop-blur-md">
          <div class="flex flex-col items-center gap-5 p-5 sm:flex-row sm:items-center sm:p-6">
            <div class="flex flex-shrink-0 flex-col items-center">
              <div class="relative">
                <svg class="h-28 w-28 -rotate-90" viewBox="0 0 120 120" aria-hidden="true">
                  <circle cx="60" cy="60" r="52" fill="none" stroke="#e5e7eb" stroke-width="8" />
                  <circle
                    cx="60"
                    cy="60"
                    r="52"
                    fill="none"
                    :stroke="scoreColor(displayScore)"
                    stroke-width="8"
                    stroke-linecap="round"
                    :stroke-dasharray="2 * Math.PI * 52"
                    :stroke-dashoffset="2 * Math.PI * 52 * (1 - displayScore / 100)"
                    class="transition-all duration-700 ease-out"
                  />
                </svg>
                <div class="absolute inset-0 flex flex-col items-center justify-center">
                  <span class="text-4xl font-black leading-none transition-colors duration-700" :style="{ color: scoreColor(displayScore) }">
                    {{ displayScore }}
                  </span>
                  <span class="mt-0.5 text-xs font-bold text-gray-600">/ 100</span>
                </div>
              </div>
              <span class="mt-2 inline-flex items-center rounded-full px-3 py-1 text-xs font-extrabold text-white shadow-sm" :class="scoreBadgeClass(displayScore)">
                {{ scoreLabel(displayScore) }}
              </span>
            </div>
            <div class="min-w-0 flex-1 text-center sm:text-left">
              <h2 class="text-lg font-extrabold text-gray-900">简历综合评分</h2>
              <p class="mt-1.5 text-sm font-medium leading-relaxed text-gray-700">{{ result.summary }}</p>
              <div class="mt-3 flex flex-wrap justify-center gap-2 sm:justify-start">
                <span
                  v-for="dimension in result.dimensions"
                  :key="dimension.name"
                  class="inline-flex items-center gap-1 rounded-full border bg-white px-2.5 py-1 text-xs font-extrabold"
                  :style="{ borderColor: dimensionColor(dimension.score, dimension.maxScore), color: dimensionColor(dimension.score, dimension.maxScore) }"
                >
                  <span class="h-1.5 w-1.5 rounded-full" :style="{ backgroundColor: dimensionColor(dimension.score, dimension.maxScore) }" aria-hidden="true" />
                  {{ dimension.name }} {{ dimension.score }}
                </span>
              </div>
            </div>
          </div>

          <div class="border-t border-gray-100 bg-gray-50/70 px-5 py-5 sm:px-6">
            <div class="space-y-4">
              <div v-for="(dimension, index) in result.dimensions" :key="dimension.name">
                <div class="flex items-center justify-between text-sm font-extrabold">
                  <span class="text-gray-800">{{ dimension.name }}</span>
                  <span class="tabular-nums text-gray-700">
                    {{ dimension.score }}
                    <span class="font-semibold text-gray-500">/{{ dimension.maxScore }}</span>
                  </span>
                </div>
                <div class="mt-1.5 h-2.5 w-full overflow-hidden rounded-full bg-gray-200">
                  <div
                    class="h-full rounded-full transition-all duration-700 ease-out"
                    :class="dimensionBarClass(dimension.score, dimension.maxScore)"
                    :style="{
                      width: barsReady ? (dimension.score / dimension.maxScore) * 100 + '%' : '0%',
                      transitionDelay: index * 120 + 'ms',
                    }"
                  />
                </div>
                <p class="mt-1.5 text-xs font-medium leading-relaxed text-gray-600">{{ dimension.comment }}</p>
              </div>
            </div>
          </div>
        </div>

        <!-- 面试联动复盘 -->
        <div
          v-if="result.interviewInsights && result.interviewInsights.length > 0"
          class="rounded-3xl border border-violet-200 bg-violet-50/70 p-5 shadow-card sm:p-6"
        >
          <h3 class="text-sm font-extrabold text-violet-900">面试联动复盘</h3>
          <p class="mt-1 text-xs font-semibold leading-relaxed text-gray-600">基于过往模拟面试中暴露的弱点，建议在简历中重点关注以下方面。</p>
          <ul class="mt-3 space-y-2">
            <li
              v-for="(insight, index) in result.interviewInsights"
              :key="index"
              class="flex gap-2.5 rounded-2xl bg-white px-3.5 py-2.5 text-sm font-medium leading-relaxed text-gray-800"
            >
              <span class="mt-0.5 flex h-5 w-5 flex-shrink-0 items-center justify-center rounded-full bg-violet-700 text-xs font-extrabold text-white">{{ index + 1 }}</span>
              <span>{{ insight }}</span>
            </li>
          </ul>
        </div>

        <div class="flex flex-wrap items-center justify-between gap-2 rounded-3xl border border-white bg-white/85 p-4 shadow-card sm:p-5">
          <p class="text-xs font-semibold leading-relaxed text-gray-600">
            下一步：按段确认是否采纳改写稿，合并后可复制或下载完整简历。
          </p>
          <div class="flex flex-wrap gap-2">
            <button v-if="canSeeJdResult" type="button" class="inline-flex min-h-[44px] items-center rounded-xl border border-gray-300 bg-white px-4 text-sm font-extrabold text-gray-700 transition hover:bg-gray-50" @click="resultView = 'jd'">
              查看岗位匹配
            </button>
            <button type="button" class="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl bg-teal-700 px-5 text-sm font-extrabold text-white shadow-sm transition hover:bg-teal-800" @click="goStage('optimize')">
              开始逐段优化
              <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M5 12h14m-6-6l6 6-6 6" />
              </svg>
            </button>
          </div>
        </div>
      </template>

      <!-- 岗位匹配 -->
      <template v-else>
        <div class="rounded-3xl border border-sky-200 bg-sky-50/70 p-5 shadow-card sm:p-6">
          <h2 class="text-sm font-extrabold text-sky-900">JD 匹配分析</h2>
          <p v-if="result.jdMatch" class="mt-2 text-sm font-medium leading-relaxed text-gray-800">{{ result.jdMatch }}</p>
          <div v-if="jdRequirements.length" class="mt-3 flex flex-wrap gap-2">
            <button
              v-for="tab in jdTabs"
              :key="tab.key"
              type="button"
              class="min-h-[36px] rounded-full border px-3 text-xs font-extrabold transition"
              :class="jdFilter === tab.key ? 'border-sky-800 bg-sky-800 text-white' : 'border-sky-300 bg-white text-sky-900 hover:bg-sky-100'"
              :aria-pressed="jdFilter === tab.key"
              @click="jdFilter = tab.key"
            >
              {{ tab.key }} {{ tab.count }}
            </button>
          </div>
        </div>

        <div v-if="jdRequirements.length" class="space-y-2.5">
          <div
            v-for="(item, index) in filteredJdRequirements"
            :key="index"
            class="rounded-2xl border border-sky-200 bg-white p-4 shadow-card"
          >
            <div class="flex items-start justify-between gap-2.5">
              <p class="min-w-0 break-words text-sm font-extrabold leading-snug text-gray-900">{{ item.requirement }}</p>
              <span class="flex-shrink-0 rounded-full border px-2.5 py-0.5 text-xs font-extrabold" :class="jdStatusClass(item.status)">
                {{ item.status || '未判定' }}
              </span>
            </div>
            <p v-if="item.evidence" class="mt-1.5 text-xs font-medium leading-relaxed text-gray-700">
              <span class="font-extrabold text-gray-800">简历证据：</span>{{ item.evidence }}
            </p>
            <p v-else class="mt-1.5 text-xs font-bold text-rose-700">简历中没有找到支撑该要求的原文。</p>
            <p v-if="item.action" class="mt-1.5 text-xs font-bold leading-relaxed text-sky-900">
              <span class="font-extrabold">建议动作：</span>{{ item.action }}
            </p>
          </div>
          <p v-if="!filteredJdRequirements.length" class="rounded-2xl border border-gray-200 bg-white px-4 py-3 text-xs font-bold text-gray-600">
            该状态下没有要求项。
          </p>
        </div>
        <p v-else class="rounded-2xl border border-gray-200 bg-white px-4 py-3 text-xs font-semibold text-gray-600">
          本次分析未返回结构化的 JD 要求清单；以上「JD 匹配分析」为整体概述。
        </p>

        <div class="flex flex-wrap items-center justify-between gap-2 rounded-3xl border border-white bg-white/85 p-4 shadow-card sm:p-5">
          <button type="button" class="inline-flex min-h-[44px] items-center rounded-xl border border-gray-300 bg-white px-4 text-sm font-extrabold text-gray-700 transition hover:bg-gray-50" @click="resultView = 'score'">
            返回综合评分
          </button>
          <button type="button" class="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl bg-teal-700 px-5 text-sm font-extrabold text-white shadow-sm transition hover:bg-teal-800" @click="goStage('optimize')">
            开始逐段优化
            <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M5 12h14m-6-6l6 6-6 6" />
            </svg>
          </button>
        </div>
      </template>
      </template>
    </section>

    <!-- ======================= 阶段 4：逐段优化 ======================= -->
    <section v-if="displayStage === 'optimize' && result" aria-label="逐段优化" class="space-y-4">
      <template v-if="sectionAdvices.length === 0">
        <div class="rounded-3xl border border-white bg-white/85 p-6 text-center shadow-card">
          <p class="text-sm font-extrabold text-gray-900">本次没有可逐段对照的改写建议</p>
          <p class="mt-1 text-xs font-semibold leading-relaxed text-gray-600">可以直接生成合并稿（保持原稿）并按需导出，或返回准备阶段调整简历后重新分析。</p>
          <div class="mt-4 flex flex-wrap justify-center gap-2">
            <button type="button" class="inline-flex min-h-[44px] items-center rounded-xl border border-gray-300 bg-white px-4 text-sm font-extrabold text-gray-700 hover:bg-gray-50" @click="goStage('overview')">返回结果总览</button>
            <button type="button" class="inline-flex min-h-[44px] items-center rounded-xl bg-teal-700 px-4 text-sm font-extrabold text-white hover:bg-teal-800" @click="copyMerged">复制全文</button>
          </div>
        </div>
      </template>

      <template v-else>
        <!-- 顶部摘要（紧凑，只保留状态与操作） -->
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div class="min-w-0">
            <h2 class="text-base font-extrabold text-gray-900">逐段优化 <span class="text-xs font-semibold text-gray-600">原文 / 改写稿对照，由你决定是否采纳</span></h2>
            <p class="mt-0.5 flex flex-wrap items-center gap-1.5 text-xs font-extrabold">
              <span class="rounded-full border border-emerald-200 bg-emerald-50 px-2.5 py-0.5 text-emerald-800">已采纳 {{ adoptedCount }}</span>
              <span class="rounded-full border border-gray-300 bg-gray-100 px-2.5 py-0.5 text-gray-700">已忽略 {{ ignoredCount }}</span>
              <span class="rounded-full border border-teal-200 bg-teal-50 px-2.5 py-0.5 text-teal-800">共 {{ sectionAdvices.length }} 段</span>
            </p>
          </div>
          <div class="flex flex-wrap gap-2">
            <button type="button" class="inline-flex min-h-[40px] items-center rounded-xl border border-gray-300 bg-white px-3.5 text-xs font-extrabold text-gray-700 transition hover:bg-gray-50" @click="goStage('overview')">
              返回结果总览
            </button>
          </div>
        </div>

        <div class="grid gap-4 lg:grid-cols-[280px_minmax(0,1fr)] lg:items-start">
          <!-- 左：段落列表（桌面） -->
          <aside class="hidden rounded-3xl border border-white bg-white/85 p-2 shadow-card lg:sticky lg:top-4 lg:block" aria-label="分段列表">
            <div class="flex items-center justify-between px-2 pb-1.5 pt-1.5">
              <span class="text-sm font-extrabold text-gray-900">分段列表</span>
              <span class="text-xs font-semibold text-gray-600">{{ sectionAdvices.length }} 段</span>
            </div>
            <div class="space-y-0.5">
              <button
                v-for="(advice, index) in sectionAdvices"
                :key="advice.key"
                type="button"
                :data-section-index="index"
                class="flex min-h-[46px] w-full items-center gap-2 rounded-2xl px-2.5 py-2 text-left transition-colors"
                :class="index === selectedIndex ? 'bg-teal-50 ring-1 ring-teal-200' : 'hover:bg-gray-50'"
                :aria-current="index === selectedIndex ? 'true' : undefined"
                @click="selectSection(index)"
              >
                <span
                  class="flex h-6 w-6 flex-shrink-0 items-center justify-center rounded-lg text-xs font-extrabold"
                  :class="index === selectedIndex ? 'bg-teal-700 text-white' : 'bg-gray-100 text-gray-700'"
                >{{ index + 1 }}</span>
                <span class="min-w-0 flex-1 truncate text-sm font-extrabold text-gray-800">{{ advice.name }}</span>
                <span v-if="advice.needsVerify" class="flex-shrink-0 rounded-md border border-amber-200 bg-amber-50 px-1.5 py-0.5 text-[11px] font-extrabold text-amber-800" :title="`改写稿出现原文没有的数字：${advice.verifyHints.join('、')}`">需核实</span>
                <span v-else-if="advice.needsSupplement" class="flex-shrink-0 rounded-md border border-sky-200 bg-sky-50 px-1.5 py-0.5 text-[11px] font-extrabold text-sky-800" :title="advice.supplementHint">待补充</span>
                <span class="flex-shrink-0 rounded-md border px-1.5 py-0.5 text-[11px] font-extrabold" :class="adviceStatusMeta(advice.key).cls">{{ adviceStatusMeta(advice.key).label }}</span>
              </button>
            </div>
          </aside>

          <!-- 右：当前段落 + 合并导出 -->
          <div class="min-w-0 space-y-4">
            <!-- 移动端 / 窄屏：上一段 / 下一段切换 -->
            <div class="flex items-center gap-2 lg:hidden">
              <button
                type="button"
                class="flex h-11 w-11 flex-shrink-0 items-center justify-center rounded-xl border border-gray-300 bg-white text-gray-700 transition hover:bg-gray-50 disabled:cursor-not-allowed disabled:opacity-40"
                aria-label="上一段"
                :disabled="selectedIndex <= 0"
                @click="prevSection"
              >
                <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                  <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M15 6l-6 6 6 6" />
                </svg>
              </button>
              <div class="min-w-0 flex-1 text-center">
                <p class="truncate text-sm font-extrabold text-gray-900">第 {{ selectedIndex + 1 }} / {{ sectionAdvices.length }} 段 · {{ currentAdvice?.name }}</p>
                <p class="text-xs font-semibold text-gray-600">点下方按钮切换段落，或直接采纳 / 忽略 / 撤回</p>
              </div>
              <button
                type="button"
                class="flex h-11 w-11 flex-shrink-0 items-center justify-center rounded-xl border border-gray-300 bg-white text-gray-700 transition hover:bg-gray-50 disabled:cursor-not-allowed disabled:opacity-40"
                aria-label="下一段"
                :disabled="selectedIndex >= sectionAdvices.length - 1"
                @click="nextSection"
              >
                <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                  <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M9 6l6 6-6 6" />
                </svg>
              </button>
            </div>

            <!-- 当前段落详情 -->
            <div v-if="currentAdvice" class="rounded-3xl border-2 p-4 shadow-card sm:p-5" :class="adviceCardClass(currentAdvice.key)">
              <div class="flex flex-wrap items-start justify-between gap-2.5">
                <h3 class="flex min-w-0 flex-wrap items-center gap-1.5 text-sm font-extrabold text-teal-900">
                  <span class="text-teal-700">#{{ selectedIndex + 1 }}</span>
                  <span class="break-words">{{ currentAdvice.name }}</span>
                  <span v-if="currentAdvice.needsVerify" class="rounded-full border border-amber-300 bg-amber-50 px-2 py-0.5 text-[11px] font-extrabold text-amber-800" :title="`改写稿出现原文没有的数字：${currentAdvice.verifyHints.join('、')}`">
                    需核实 {{ currentAdvice.verifyHints.join('/') }}
                  </span>
                  <span v-if="currentAdvice.needsSupplement" class="rounded-full border border-sky-300 bg-sky-50 px-2 py-0.5 text-[11px] font-extrabold text-sky-800" :title="currentAdvice.supplementHint">
                    待补充指标
                  </span>
                  <span class="rounded-full border px-2 py-0.5 text-[11px] font-extrabold" :class="adviceStatusMeta(currentAdvice.key).cls">
                    {{ adviceStatusMeta(currentAdvice.key).label }}
                  </span>
                </h3>
                <div class="flex flex-wrap items-center gap-1.5">
                  <button
                    type="button"
                    class="min-h-[40px] rounded-xl px-3.5 text-xs font-extrabold transition disabled:cursor-not-allowed disabled:opacity-40"
                    :class="adoptions[currentAdvice.key] === 'adopted' ? 'bg-emerald-700 text-white' : 'border border-emerald-300 bg-white text-emerald-800 hover:bg-emerald-50'"
                    :disabled="!currentAdvice.replaceable"
                    :title="currentAdvice.replaceable ? '采纳该改写' : '无可定位的非空改写，保持原文'"
                    @click="setAdoption(currentAdvice.key, 'adopted')"
                  >
                    采纳
                  </button>
                  <button
                    type="button"
                    class="min-h-[40px] rounded-xl px-3.5 text-xs font-extrabold transition"
                    :class="adoptions[currentAdvice.key] === 'ignored' ? 'bg-gray-700 text-white' : 'border border-gray-300 bg-white text-gray-700 hover:bg-gray-50'"
                    @click="setAdoption(currentAdvice.key, 'ignored')"
                  >
                    忽略
                  </button>
                  <button
                    type="button"
                    class="min-h-[40px] rounded-xl border border-gray-300 bg-white px-3.5 text-xs font-extrabold text-gray-700 transition hover:bg-gray-50"
                    @click="setAdoption(currentAdvice.key, 'pending')"
                  >
                    撤回
                  </button>
                </div>
              </div>

              <p
                v-if="currentAdvice.conflictKeys.length"
                role="status"
                class="mt-2.5 rounded-xl border border-amber-200 bg-amber-50 px-3 py-2 text-xs font-bold leading-relaxed text-amber-800"
              >
                与「{{ conflictNames(currentAdvice) }}」的原文位置重叠，不能同时采纳；采纳本段会自动撤回对方。
              </p>

              <div class="mt-3 grid gap-3 sm:grid-cols-2 sm:items-stretch">
                <div class="flex flex-col rounded-2xl border border-gray-200 bg-white p-3.5">
                  <p class="mb-1.5 text-xs font-extrabold text-gray-600">
                    原文
                    <template v-if="!currentAdvice.originalText && currentAdvice.originalSummary">（原文摘要，不参与替换）</template>
                  </p>
                  <p class="max-h-[480px] flex-1 overflow-y-auto whitespace-pre-wrap break-words text-xs font-medium leading-relaxed text-gray-700">
                    {{ currentAdvice.originalText || currentAdvice.originalSummary || '（未识别到该段原文）' }}
                  </p>
                </div>
                <div class="flex flex-col rounded-2xl border border-teal-300 bg-white p-3.5">
                  <p class="mb-1.5 flex flex-wrap items-center justify-between gap-2 text-xs font-extrabold text-teal-800">
                    <span>改写稿（可直接编辑）</span>
                    <span class="flex items-center gap-2">
                      <span v-if="currentAdvice.needsSupplement" class="text-sky-700">缺量化结果</span>
                      <span v-if="currentAdvice.needsVerify" class="text-amber-800">数字需核实</span>
                    </span>
                  </p>
                  <textarea
                    ref="rewriteTextareaRef"
                    class="max-h-[480px] min-h-[144px] w-full flex-auto resize-y overflow-y-auto rounded-xl border border-gray-200 bg-gray-50 p-2.5 text-xs font-medium leading-relaxed text-gray-800 focus:border-teal-500 focus:bg-white focus:outline-none"
                    :value="currentAdvice.rewrittenText"
                    :placeholder="currentAdvice.suggestion ? '本次仅有改写说明，可在此手动填写改写稿' : ''"
                    :aria-label="`${currentAdvice.name} 改写稿`"
                    @input="onRewriteInput(currentAdvice.key, $event)"
                  />
                  <p
                    v-if="currentAdvice.originalText && !currentAdvice.locatable"
                    class="mt-2 rounded-lg border border-amber-200 bg-amber-50 px-2.5 py-1.5 text-xs font-bold leading-relaxed text-amber-800"
                  >
                    该段原文在本次原稿中无法唯一定位，采纳后也会保留原稿，请手动核对。
                  </p>
                  <p
                    v-else-if="!currentAdvice.originalText"
                    class="mt-2 rounded-lg border border-gray-200 bg-gray-50 px-2.5 py-1.5 text-xs font-bold leading-relaxed text-gray-700"
                  >
                    未提供该段原文，仅展示建议，不参与替换。
                  </p>
                  <p
                    v-if="currentAdvice.needsSupplement"
                    class="mt-2 rounded-lg border border-sky-200 bg-sky-50 px-2.5 py-1.5 text-xs font-bold leading-relaxed text-sky-800"
                  >
                    {{ currentAdvice.supplementHint }}。请填入真实数据后再投递，不要使用未经核实或推测的数字。
                  </p>
                </div>
              </div>

              <p v-if="currentAdvice.suggestion" class="mt-2.5 text-xs font-medium leading-relaxed text-gray-700">
                <span class="font-extrabold text-gray-800">改写说明</span>：{{ currentAdvice.suggestion }}
              </p>
            </div>

            <!-- 合并与导出（导出入口集中：1 个主操作 + 3 个次级操作） -->
            <div class="rounded-3xl border border-white bg-white/90 p-4 shadow-card sm:p-5">
              <div class="flex flex-wrap items-start justify-between gap-2">
                <div class="min-w-0">
                  <h3 class="text-sm font-extrabold text-gray-900">合并与导出</h3>
                  <p class="mt-0.5 text-xs font-semibold leading-relaxed text-gray-600">
                    以完整原稿为底，按采纳结果合并；未采纳或无法定位的段落保持原文。
                  </p>
                </div>
                <button
                  type="button"
                  class="inline-flex min-h-[40px] flex-shrink-0 items-center rounded-xl border border-teal-300 bg-teal-50 px-3.5 text-xs font-extrabold text-teal-800 transition hover:bg-teal-100"
                  @click="adoptAll"
                >
                  全部采纳
                </button>
              </div>

              <div class="mt-3 flex flex-wrap items-center gap-2">
                <button
                  type="button"
                  class="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl bg-teal-700 px-4 text-sm font-extrabold text-white shadow-sm transition hover:bg-teal-800"
                  @click="mergedVisible = !mergedVisible"
                >
                  {{ mergedVisible ? '收起合并结果' : '生成简历（按采纳结果合并）' }}
                </button>
                <span class="hidden h-6 w-px bg-gray-200 sm:inline-block" aria-hidden="true" />
                <button type="button" class="inline-flex min-h-[40px] items-center rounded-xl border border-gray-300 bg-white px-3 text-xs font-extrabold text-gray-700 transition hover:bg-gray-50" @click="copyMerged">
                  复制全文
                </button>
                <button type="button" class="inline-flex min-h-[40px] items-center rounded-xl border border-gray-300 bg-white px-3 text-xs font-extrabold text-gray-700 transition hover:bg-gray-50" @click="downloadMerged('md')">
                  下载 .md
                </button>
                <button type="button" class="inline-flex min-h-[40px] items-center rounded-xl border border-gray-300 bg-white px-3 text-xs font-extrabold text-gray-700 transition hover:bg-gray-50" @click="downloadMerged('txt')">
                  下载 .txt
                </button>
              </div>
              <p class="mt-2 text-xs font-bold leading-relaxed text-amber-800">
                导出前请核对：改写稿只做表达优化，不应出现原文没有的项目、公司或数据。
              </p>

              <div v-if="mergedVisible" class="mt-3 rounded-2xl border border-gray-200 bg-gray-50 p-3.5">
                <p v-if="!hasMergedSource" role="alert" class="text-xs font-bold text-amber-800">
                  未取得本次确认原稿，无法生成合并稿，请重新分析一次。
                </p>
                <pre v-else class="max-h-80 overflow-y-auto whitespace-pre-wrap break-words font-sans text-xs font-medium leading-relaxed text-gray-800">{{ mergedText }}</pre>
              </div>
            </div>
          </div>
        </div>
      </template>
    </section>

    <!-- 历史版本抽屉：失败与空数据分开呈现，可对比两次优化的维度变化 -->
    <AppModal
      :open="historyOpen"
      side="right"
      aria-label="历史版本"
      panel-class="flex h-full w-full max-w-md flex-col bg-white shadow-overlay-lg"
      @close="historyOpen = false"
    >
      <div class="flex items-start justify-between gap-3 border-b border-gray-100 px-5 py-4">
        <div>
          <h2 class="text-base font-extrabold text-gray-900">历史版本（{{ history.length }}）</h2>
          <p class="mt-0.5 text-xs font-semibold text-gray-600">最近 20 次分析记录；可对比两次优化的维度变化。</p>
        </div>
        <button
          type="button"
          class="flex h-9 w-9 items-center justify-center rounded-xl text-gray-700 transition hover:bg-gray-100"
          aria-label="关闭历史版本"
          @click="historyOpen = false"
        >
          <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M6 18L18 6M6 6l12 12" />
          </svg>
        </button>
      </div>
      <div class="flex-1 space-y-4 overflow-y-auto px-5 py-4">
        <div v-if="historyLoading" class="py-2">
          <AppLoading variant="spinner" size="sm" text="正在加载历史版本…" />
        </div>
        <div v-else-if="historyError" role="alert" class="rounded-2xl border border-red-200 bg-red-50 px-4 py-3 text-xs font-bold leading-relaxed text-red-800">
          历史版本加载失败：{{ historyError }}
          <button type="button" class="ml-2 min-h-[32px] rounded-lg border border-red-300 bg-white px-2.5 font-extrabold text-red-800 hover:bg-red-50" :disabled="historyLoading" @click="loadHistory">重试</button>
        </div>
        <p v-else-if="!history.length" class="rounded-2xl border border-gray-200 bg-gray-50 px-4 py-3 text-xs font-bold text-gray-700">
          暂无历史版本
        </p>
        <div v-else class="space-y-2">
          <div v-for="item in history" :key="item.taskId" class="rounded-2xl border border-gray-200 bg-gray-50 px-4 py-3">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <p class="min-w-0 break-words text-sm font-extrabold text-gray-900">{{ item.resumeName }}</p>
              <span class="flex-shrink-0 text-sm font-extrabold text-rose-700">{{ item.overallScore ?? '—' }} 分</span>
            </div>
            <p class="mt-0.5 text-xs font-semibold text-gray-600">
              <span v-if="item.targetJob">{{ item.targetJob }} · </span>{{ formatDateTime(item.createdAt) }}
            </p>
            <p v-if="item.summary" class="mt-1 line-clamp-2 text-xs font-medium leading-relaxed text-gray-600">{{ item.summary }}</p>
          </div>
        </div>

        <div v-if="history.length && !historyLoading && !historyError" class="border-t border-gray-100 pt-4">
          <p class="mb-2 text-sm font-extrabold text-gray-900">对比两次优化的维度变化</p>
          <div class="grid grid-cols-2 gap-2">
            <AppSelect v-model="compareOldId" :options="historyOptions" placeholder="选择较早版本" aria-label="选择较早版本" />
            <AppSelect v-model="compareNewId" :options="historyOptions" placeholder="选择较新版本" aria-label="选择较新版本" />
          </div>
          <div v-if="canCompare && compareRows.length" class="mt-3 space-y-1.5">
            <div v-for="row in compareRows" :key="row.name" class="flex items-center justify-between rounded-xl bg-gray-50 px-3 py-2 text-xs font-extrabold">
              <span class="text-gray-700">{{ row.name }}</span>
              <span class="flex items-center gap-1.5 tabular-nums">
                <span class="text-gray-500">{{ row.scoreA ?? '—' }}</span>
                <span class="text-gray-400">→</span>
                <span class="text-gray-900">{{ row.scoreB ?? '—' }}</span>
                <span
                  v-if="row.delta !== null"
                  :class="row.delta > 0 ? 'text-emerald-700' : row.delta < 0 ? 'text-rose-700' : 'text-gray-600'"
                >{{ (row.delta > 0 ? '+' : '') + row.delta }}</span>
              </span>
            </div>
          </div>
          <p v-else class="mt-3 text-xs font-semibold leading-relaxed text-gray-600">选择两个不同版本后显示各维度分数变化。</p>
        </div>
      </div>
    </AppModal>
  </main>
</template>
