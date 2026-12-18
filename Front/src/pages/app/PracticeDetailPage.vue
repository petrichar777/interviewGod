<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppLoading from '@/components/common/AppLoading.vue'
import AppErrorState from '@/components/common/AppErrorState.vue'
import AppModal from '@/components/common/AppModal.vue'
import AppSelect from '@/components/common/AppSelect.vue'
import UserNavIcon from '@/components/layout/UserNavIcon.vue'
import {
  getPracticeQuestion,
  getPracticeQuestionHistory,
  type PracticeHistoryItem,
  type QuestionDetail,
  type SubmitAnswerResponse,
} from '@/api/modules/practice'
import {
  getMistakeDetail,
  getMistakeStudy,
  updateMistakeStudy,
  type MistakeMastery,
  type MistakeStudyReasonCode,
} from '@/api/modules/mistakes'
import { usePracticeStore } from '@/stores/practice'
import { useAuthStore } from '@/stores/auth'
import { showErrorToast, showSuccessToast } from '@/utils/toast'
import { practiceReturn } from '@/utils/practiceReturn'

/**
 * 题目详情 / 答题专注页（M02 练习 / M03 错题重练；UIX-01 A04）。
 *
 * 两种入口共用本页：
 * 1. 模块练习 `/app/practice/:moduleId?questionId=`；
 * 2. 错题重练 `/app/practice/:moduleId?mode=mistake&index=&questionIds=`，
 *    队列由错题本拼装后传入，本页只按 index 取题，不改服务端顺序。
 *
 * 单题作答结果按题目 ID 缓存在本页，前后翻题不重复请求判题。
 * 布局：focus 模式（无侧栏/底栏/页脚）；作答前只突出题目与提交，收藏/错题本/学习档案/
 * 作答历史收进「更多」菜单；提交后集中展示结果与解析，失败保留选项可直接重试。
 */
const route = useRoute()
const router = useRouter()
const store = usePracticeStore()
const authStore = useAuthStore()

/** 组件生命周期/身份代次：卸载、换号、同号重登或账号资料切换后，旧详情响应一律丢弃 */
let pageEpoch = 0

function captureScope() {
  return {
    epoch: pageEpoch,
    token: authStore.token,
    userId: authStore.userProfile?.id ?? null,
  }
}

function isScopeActive(scope: { epoch: number; token: string; userId: number | null }) {
  return (
    scope.epoch === pageEpoch &&
    scope.token === authStore.token &&
    scope.userId === (authStore.userProfile?.id ?? null)
  )
}

function invalidatePageAsync() {
  pageEpoch += 1
  loadSeq += 1
  historySeq += 1
}

type NoticeTone = 'gray' | 'rose' | 'emerald' | 'orange'

const selected = ref<string[]>([])
const addedToMistakes = ref(false)
const submitError = ref('')
const noticeText = ref('请选择一个选项并提交答案')
const noticeTone = ref<NoticeTone>('gray')
const startedAt = ref(0)
/** 每题的作答快照：翻回上一题时直接回显，不再请求判题 */
const cachedResults = new Map<number, { answers: string[]; submitResult: SubmitAnswerResponse }>()
/** 本次会话内已加入错题本的题目，避免翻题后收藏态丢失 */
const addedIds = new Set<number>()
/** 请求代次：路由变化时旧响应直接丢弃 */
let loadSeq = 0

const mistakeLoading = ref(false)
const mistakeError = ref('')

// —— 顶部「更多」菜单（UIX-01 A04：次级操作收纳）——
const moreOpen = ref(false)
const moreMenuRef = ref<HTMLElement | null>(null)

function toggleMoreMenu() {
  moreOpen.value = !moreOpen.value
}

function onDocumentPointerDown(event: Event) {
  if (!moreOpen.value) return
  const target = event.target as Node | null
  if (target && moreMenuRef.value?.contains(target)) return
  moreOpen.value = false
}

function onDocumentKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape' && moreOpen.value) {
    moreOpen.value = false
  }
}

// —— 12-C 独立题目收藏（与错题本收藏分开）——
const favoriteBusy = ref(false)
const isFavorited = computed(() =>
  question.value ? store.isFavorited(question.value.id) : false,
)

// —— 12-E 作答历史抽屉 ——
const historyOpen = ref(false)
const historyLoading = ref(false)
const historyError = ref('')
const historyItems = ref<PracticeHistoryItem[]>([])
const historyPage = ref(1)
const historySize = 5
const historyTotal = ref(0)
let historySeq = 0
const historyTotalPages = computed(() =>
  Math.max(1, Math.ceil(historyTotal.value / historySize)),
)

// —— 12-D/E 学习档案（独立于活动错题集合，答对移出后仍可查看/编辑）——
const studyOpen = ref(false)
const studyLoading = ref(false)
const studySaving = ref(false)
const studyError = ref('')
const studyReason = ref<MistakeStudyReasonCode | ''>('')
const studyNote = ref('')
const studyStarred = ref(false)
const studyMastery = ref<MistakeMastery>(0)
const studyBaseline = ref({
  reasonCode: '' as MistakeStudyReasonCode | '',
  note: '',
  starred: false,
  mastery: 0 as MistakeMastery,
})
const studyReasonOptions: { code: MistakeStudyReasonCode; name: string }[] = [
  { code: 'KNOWLEDGE_GAP', name: '知识盲区' },
  { code: 'UNDERSTANDING', name: '理解偏差' },
  { code: 'MEMORY', name: '记忆错误' },
  { code: 'CARELESS', name: '审题粗心' },
  { code: 'OTHER', name: '其他' },
]
/** 直接题号是否已消费：直达后点下一题不再重复请求原题号 */
let consumedDirectQuestionKey = ''
/** 内部移除 questionId 后的目标 fullPath：该次路由变化不触发重复加载 */
let suppressedRouteFullPath: string | null = null

const isMistakeMode = computed(() => route.query.mode === 'mistake')
const mistakeIdList = computed<number[]>(() => {
  const raw = route.query.questionIds
  const value = Array.isArray(raw) ? raw[0] : raw
  if (!value) {
    return []
  }
  return value
    .split(',')
    .map((item) => Number(item.trim()))
    .filter((item) => Number.isFinite(item) && item > 0)
    .map((item) => Math.floor(item))
})
const hasMistakeQueue = computed(() => isMistakeMode.value && mistakeIdList.value.length > 0)
const mistakeIndex = computed(() => {
  const raw = Number(route.query.index ?? 0)
  if (!Number.isFinite(raw)) {
    return 0
  }
  const index = Math.max(0, Math.floor(raw))
  return hasMistakeQueue.value ? Math.min(mistakeIdList.value.length - 1, index) : index
})

const question = computed(() => store.currentQuestion)
const hasResult = computed(() => !!store.submitResult)
const typeText = computed(() => {
  if (store.currentQuestion?.typeText) {
    return store.currentQuestion.typeText
  }
  const type = store.currentQuestion?.type ?? 'SINGLE'
  return type === 'MULTI' ? '多选题' : type === 'JUDGE' ? '判断题' : '单选题'
})
const correctSet = computed(() => new Set(store.submitResult?.correctAnswers ?? []))
const explanationList = computed(() => {
  if (!store.submitResult) {
    return []
  }
  if (store.submitResult.explanations?.length) {
    return store.submitResult.explanations
  }
  return store.submitResult.analysis ? [store.submitResult.analysis] : []
})
const tagList = computed(() => store.submitResult?.tags ?? [])
const correctAnswerText = computed(() => store.submitResult?.correctAnswers.join('、') || '-')
const difficultyText = computed(() => store.currentQuestion?.difficultyText || '中等')
const currentIndex = computed(() =>
  hasMistakeQueue.value ? mistakeIndex.value + 1 : store.currentQuestion?.progressCurrent || 1,
)
const totalCount = computed(() =>
  hasMistakeQueue.value ? mistakeIdList.value.length : store.currentQuestion?.progressTotal || 1,
)
const canPrevInMistake = computed(() =>
  isMistakeMode.value
    ? hasMistakeQueue.value
      ? mistakeIndex.value > 0
      : !!store.currentQuestion?.hasPrev
    : false,
)
const hasPrev = computed(() => !!store.currentQuestion?.hasPrev)
const prevDisabled = computed(() =>
  isMistakeMode.value ? !canPrevInMistake.value && mistakeIndex.value === 0 : !hasPrev.value,
)
const loadingState = computed(() =>
  isMistakeMode.value && hasMistakeQueue.value ? mistakeLoading.value : store.loading,
)
const errorState = computed(() =>
  isMistakeMode.value && hasMistakeQueue.value ? mistakeError.value : store.error,
)
const showNotice = computed(() => noticeTone.value !== 'gray' && !!noticeText.value)

const noticeClass = computed(() => {
  if (noticeTone.value === 'rose') {
    return 'border-red-200 bg-red-50 text-red-700'
  }
  if (noticeTone.value === 'emerald') {
    return 'border-emerald-200 bg-emerald-50 text-emerald-700'
  }
  if (noticeTone.value === 'orange') {
    return 'border-amber-200 bg-amber-50 text-amber-800'
  }
  return 'border-gray-200 bg-gray-50 text-gray-600'
})

const submitButtonText = computed(() => {
  if (store.loading) {
    return '处理中...'
  }
  if (!store.submitResult) {
    return '提交答案'
  }
  if (isMistakeMode.value) {
    const isLast =
      (hasMistakeQueue.value && mistakeIndex.value >= mistakeIdList.value.length - 1) ||
      (!hasMistakeQueue.value && (store.submitResult.finished || store.submitResult.hasNext === false))
    return isLast ? '完成练习' : '下一题'
  }
  return store.submitResult.finished ? '完成练习' : '下一题'
})

function typeNumberToText(type: number) {
  return type === 2 ? '多选题' : type === 3 ? '判断题' : '单选题'
}

function typeNumberToCode(type: number): QuestionDetail['type'] {
  return type === 2 ? 'MULTI' : type === 3 ? 'JUDGE' : 'SINGLE'
}

function difficultyNumberToText(level: number) {
  return level === 3 ? '困难' : level === 2 ? '中等' : '简单'
}

/** 清空本题交互状态：选择、结果、提示与计时 */
function resetInteraction() {
  selected.value = []
  addedToMistakes.value = false
  submitError.value = ''
  noticeText.value = '请选择一个选项并提交答案'
  noticeTone.value = 'gray'
  moreOpen.value = false
  store.clearSubmitResult()
}

/** 翻题时优先回显本题缓存，没有缓存才回到初始态 */
function restoreFromCache() {
  const questionId = store.currentQuestion?.id
  if (questionId && cachedResults.has(questionId)) {
    const cached = cachedResults.get(questionId)!
    store.submitResult = cached.submitResult
    selected.value = [...cached.answers]
    refreshResultNotice()
  } else {
    resetInteraction()
  }
  addedToMistakes.value = questionId ? addedIds.has(questionId) : false
}

/** 移除直达 questionId，保留题库筛选、分页等返回参数；内部跳转不触发二次加载 */
async function clearDirectQuestionQuery() {
  if (route.query.questionId === undefined) {
    return
  }
  consumedDirectQuestionKey = ''
  const rest: Record<string, string | string[]> = {}
  for (const [key, value] of Object.entries(route.query)) {
    if (key === 'questionId' || value === undefined) {
      continue
    }
    rest[key] = value as string | string[]
  }
  const target = router.resolve({ path: route.path, query: rest }).fullPath
  suppressedRouteFullPath = target
  try {
    await router.replace({ path: route.path, query: rest })
  } finally {
    if (suppressedRouteFullPath === target && route.fullPath !== target) {
      suppressedRouteFullPath = null
    }
  }
}

async function loadQuestion() {
  const moduleId = String(route.params.moduleId || '')
  if (!moduleId) {
    return
  }
  const seq = ++loadSeq
  const scope = captureScope()
  resetInteraction()
  // 加载/失败/有效题互斥：先清空旧题，避免失效题继续展示或提交
  store.setCurrentQuestion(null)
  store.error = ''
  const rawDirect = route.query.questionId
  const directQuestionId =
    typeof rawDirect === 'string' && /^\d+$/.test(rawDirect) ? rawDirect : null
  const directKey = directQuestionId ? `${moduleId}:${directQuestionId}` : ''
  if (directQuestionId && consumedDirectQuestionKey !== directKey) {
    store.loading = true
    store.error = ''
    try {
      const detail = await getPracticeQuestion(moduleId, directQuestionId)
      if (seq !== loadSeq || !isScopeActive(scope)) {
        return
      }
      consumedDirectQuestionKey = directKey
      store.setCurrentQuestion(detail)
      store.clearSubmitResult()
    } catch (err) {
      if (seq !== loadSeq || !isScopeActive(scope)) {
        return
      }
      store.setCurrentQuestion(null)
      store.error = err instanceof Error ? err.message : '题目加载失败'
    } finally {
      if (seq === loadSeq && isScopeActive(scope)) {
        store.loading = false
      }
    }
  } else {
    await store.fetchNextQuestion(moduleId, 'normal')
    if (seq !== loadSeq || !isScopeActive(scope)) {
      return
    }
  }
  if (seq !== loadSeq || !isScopeActive(scope)) {
    return
  }
  restoreFromCache()
  startedAt.value = Date.now()
}

async function loadMistakeQuestion() {
  const questionId = mistakeIdList.value[mistakeIndex.value]
  if (!questionId) {
    store.setCurrentQuestion(null)
    mistakeError.value = '错题队列为空，无法开始练习'
    return
  }
  const seq = ++loadSeq
  const scope = captureScope()
  mistakeLoading.value = true
  mistakeError.value = ''
  resetInteraction()
  store.setCurrentQuestion(null)
  store.error = ''
  try {
    const detail = await getMistakeDetail(questionId)
    if (seq !== loadSeq || !isScopeActive(scope)) {
      return
    }
    const view: QuestionDetail = {
      id: detail.questionId,
      moduleId: String(detail.moduleId),
      moduleName: detail.moduleName,
      mode: 'mistake',
      type: typeNumberToCode(detail.type),
      typeText: typeNumberToText(detail.type),
      difficulty: detail.difficulty,
      difficultyText: difficultyNumberToText(detail.difficulty),
      stem: detail.stem,
      options: detail.options,
      favorited: detail.favorited ?? false,
      progressCurrent: mistakeIndex.value + 1,
      progressTotal: mistakeIdList.value.length,
      progressPercent: Math.round(((mistakeIndex.value + 1) / Math.max(1, mistakeIdList.value.length)) * 100),
      hasPrev: mistakeIndex.value > 0,
      hasNext: mistakeIndex.value < mistakeIdList.value.length - 1,
    }
    store.setCurrentQuestion(view)
    restoreFromCache()
    startedAt.value = Date.now()
  } catch (err) {
    if (seq !== loadSeq || !isScopeActive(scope)) {
      return
    }
    store.setCurrentQuestion(null)
    mistakeError.value = err instanceof Error ? err.message : '获取错题失败'
  } finally {
    if (seq === loadSeq && isScopeActive(scope)) {
      mistakeLoading.value = false
    }
  }
}

async function reloadCurrent() {
  mistakeError.value = ''
  if (hasMistakeQueue.value) {
    await loadMistakeQuestion()
    return
  }
  const seq = ++loadSeq
  const scope = captureScope()
  resetInteraction()
  store.setCurrentQuestion(null)
  store.error = ''
  const moduleId = String(route.params.moduleId || '')
  if (!moduleId) {
    return
  }
  await store.fetchNextQuestion(moduleId, 'mistake')
  if (seq === loadSeq && isScopeActive(scope)) {
    restoreFromCache()
    startedAt.value = Date.now()
  }
}

async function load() {
  if (isMistakeMode.value) {
    await reloadCurrent()
    return
  }
  await loadQuestion()
}

function selectOption(key: string) {
  if (hasResult.value || !question.value) {
    return
  }
  if (question.value.type === 'MULTI') {
    if (selected.value.includes(key)) {
      selected.value = selected.value.filter((item) => item !== key)
      return
    }
    selected.value = [...selected.value, key]
    return
  }
  selected.value = [key]
}

function isSelected(key: string) {
  return selected.value.includes(key)
}

function isCorrectOption(key: string) {
  return correctSet.value.has(key)
}

function optionClass(key: string) {
  if (hasResult.value) {
    if (isCorrectOption(key)) {
      return 'selected option-correct'
    }
    if (isSelected(key)) {
      return 'selected option-wrong'
    }
    return 'option-disabled border-gray-100 bg-white/70'
  }
  return isSelected(key)
    ? 'selected border-orange-400 bg-orange-50'
    : 'border-gray-200 bg-white hover:border-orange-200 hover:bg-orange-50/40'
}

function optionTextClass(key: string) {
  if (hasResult.value) {
    if (isCorrectOption(key)) return 'font-bold text-emerald-800'
    if (isSelected(key)) return 'font-bold text-rose-800'
    return 'font-semibold text-gray-600'
  }
  return isSelected(key) ? 'font-bold text-gray-900' : 'font-semibold text-gray-700'
}

function optionDotClass(key: string) {
  if (hasResult.value) {
    if (isCorrectOption(key)) return 'border-emerald-600 bg-emerald-600 text-white'
    if (isSelected(key)) return 'border-rose-600 bg-rose-600 text-white'
    return 'border-gray-300 bg-white text-gray-600'
  }
  return isSelected(key)
    ? 'border-orange-600 bg-orange-600 text-white'
    : 'border-gray-400 bg-white text-gray-700'
}

function markAddedNotice() {
  noticeTone.value = 'orange'
  noticeText.value = '已加入错题本，稍后可在错题本重练'
}

async function toggleMistake() {
  if (store.loading || !store.currentQuestion) {
    return
  }
  const scope = captureScope()
  const questionId = store.currentQuestion.id
  if (addedToMistakes.value) {
    const removed = await store.removeCurrentQuestionFromMistakes()
    if (!isScopeActive(scope)) {
      return
    }
    if (!removed) {
      showErrorToast(store.error || '移出错题本失败', '操作失败', 'top-right')
      return
    }
    addedToMistakes.value = false
    addedIds.delete(questionId)
    if (!isMistakeMode.value) {
      noticeTone.value = 'gray'
      noticeText.value = '已移出错题本'
    }
    showSuccessToast('已移出错题本', '已移出错题本', 'top-right')
    return
  }
  if (!isMistakeMode.value) {
    const added = await store.addCurrentQuestionToMistakes()
    if (!isScopeActive(scope)) {
      return
    }
    if (!added) {
      noticeTone.value = 'rose'
      noticeText.value = store.error || '加入错题本失败'
      showErrorToast(store.error || '加入错题本失败', '加入错题本失败', 'top-right')
      return
    }
    addedToMistakes.value = true
    addedIds.add(questionId)
    markAddedNotice()
    showSuccessToast('已加入错题本，可在错题本中重练', '已加入错题本', 'top-right')
  }
}

/** 12-C 独立题目收藏：与错题本分开，成功更新状态，失败回滚并提示 */
async function toggleFavoriteQuestion() {
  if (!question.value || favoriteBusy.value) {
    return
  }
  const scope = captureScope()
  const questionId = question.value.id
  const previous = store.isFavorited(questionId)
  favoriteBusy.value = true
  try {
    const next = await store.toggleFavorite(questionId)
    if (!isScopeActive(scope) || store.currentQuestion?.id !== questionId) {
      return
    }
    store.currentQuestion.favorited = next
    showSuccessToast(
      next ? '已收藏题目，可在“我的收藏”中查看' : '已取消收藏该题目',
      next ? '收藏成功' : '已取消收藏',
      'top-right',
    )
  } catch (err) {
    if (!isScopeActive(scope)) {
      return
    }
    store.setFavoriteState(questionId, previous)
    if (store.currentQuestion?.id === questionId) {
      store.currentQuestion.favorited = previous
    }
    showErrorToast(err instanceof Error ? err.message : '收藏操作失败', '操作失败', 'top-right')
  } finally {
    if (isScopeActive(scope)) {
      favoriteBusy.value = false
    }
  }
}

// 「更多」菜单动作：先收起菜单再执行，保持键盘/触控语义清晰
function handleFavoriteFromMenu() {
  moreOpen.value = false
  void toggleFavoriteQuestion()
}

function handleMistakeFromMenu() {
  moreOpen.value = false
  void toggleMistake()
}

function handleStudyFromMenu() {
  moreOpen.value = false
  void openStudy()
}

function handleHistoryFromMenu() {
  moreOpen.value = false
  toggleHistory()
}

// —— 12-E 作答历史 ——
const answerCorrect = computed(() => store.submitResult?.correct === true)

function formatDuration(ms: number | null) {
  if (ms === null || ms === undefined || !Number.isFinite(ms) || ms < 0) {
    return '未知用时（旧记录）'
  }
  if (ms < 1000) {
    return `${ms} 毫秒`
  }
  const seconds = Math.round(ms / 1000)
  if (seconds < 60) {
    return `${seconds} 秒`
  }
  return `${Math.floor(seconds / 60)} 分 ${seconds % 60} 秒`
}

function formatHistoryTime(value?: string | null) {
  if (!value) {
    return '时间未知'
  }
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    return value
  }
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')} ${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
}

function closeHistory() {
  historyOpen.value = false
  historySeq += 1
  historyLoading.value = false
  historyItems.value = []
  historyError.value = ''
  historyPage.value = 1
  historyTotal.value = 0
}

function toggleHistory() {
  if (historyOpen.value) {
    closeHistory()
    return
  }
  historyOpen.value = true
  historyPage.value = 1
  void loadHistory(1)
}

async function loadHistory(page = historyPage.value) {
  const questionId = question.value?.id
  if (!questionId) {
    return
  }
  const scope = captureScope()
  const seq = (historySeq += 1)
  historyLoading.value = true
  historyError.value = ''
  try {
    const data = await getPracticeQuestionHistory(questionId, page, historySize)
    if (seq !== historySeq || question.value?.id !== questionId || !isScopeActive(scope)) {
      return
    }
    historyItems.value = data.list ?? []
    historyTotal.value = data.total ?? 0
    historyPage.value = data.page || page
  } catch (err) {
    if (seq !== historySeq || question.value?.id !== questionId || !isScopeActive(scope)) {
      return
    }
    historyError.value = err instanceof Error ? err.message : '获取作答历史失败'
  } finally {
    if (seq === historySeq && isScopeActive(scope)) {
      historyLoading.value = false
    }
  }
}

/** 再次练习：清空本地缓存与本题提交标识，生成新的 attemptId */
function restartPractice() {
  const questionId = question.value?.id
  if (!questionId) {
    return
  }
  cachedResults.delete(questionId)
  store.resetAttemptIds()
  resetInteraction()
  startedAt.value = Date.now()
  if (historyOpen.value) {
    void loadHistory(1)
  }
}

// —— 12-D/E 学习档案 ——
function applyStudyFields(data: {
  reasonCode?: MistakeStudyReasonCode | '' | null
  note?: string | null
  starred?: boolean
  mastery?: MistakeMastery | number | null
}) {
  const reason = (data.reasonCode as MistakeStudyReasonCode | null | undefined) ?? ''
  const note = data.note ?? ''
  const starred = Boolean(data.starred)
  const mastery = ((data.mastery ?? 0) as MistakeMastery)
  studyReason.value = reason
  studyNote.value = note
  studyStarred.value = starred
  studyMastery.value = mastery
  studyBaseline.value = {
    reasonCode: reason,
    note,
    starred,
    mastery,
  }
}

async function openStudy() {
  const target = question.value
  if (!target) {
    return
  }
  const scope = captureScope()
  studyOpen.value = true
  studyLoading.value = true
  studyError.value = ''
  applyStudyFields({ reasonCode: '', note: '', starred: false, mastery: 0 })
  try {
    const data = await getMistakeStudy(target.id)
    if (question.value?.id !== target.id || !isScopeActive(scope)) {
      return
    }
    applyStudyFields(data)
  } catch (err) {
    if (question.value?.id !== target.id || !isScopeActive(scope)) {
      return
    }
    studyError.value =
      err instanceof Error ? err.message : '学习档案读取失败，请先完成一次作答后再试'
  } finally {
    if (question.value?.id === target.id && isScopeActive(scope)) {
      studyLoading.value = false
    }
  }
}

function closeStudy() {
  if (studySaving.value) {
    return
  }
  studyOpen.value = false
  studyError.value = ''
}

async function saveStudy() {
  const target = question.value
  if (!target || studySaving.value) {
    return
  }
  const scope = captureScope()
  const baseline = studyBaseline.value
  const payload: {
    reasonCode?: MistakeStudyReasonCode | ''
    note?: string
    starred?: 0 | 1
    mastery?: MistakeMastery
  } = {}
  if (studyReason.value !== baseline.reasonCode) {
    payload.reasonCode = studyReason.value
  }
  if (studyNote.value !== baseline.note) {
    payload.note = studyNote.value
  }
  if (studyStarred.value !== baseline.starred) {
    payload.starred = studyStarred.value ? 1 : 0
  }
  if (studyMastery.value !== baseline.mastery) {
    payload.mastery = studyMastery.value
  }
  if (Object.keys(payload).length === 0) {
    studyOpen.value = false
    return
  }
  studySaving.value = true
  studyError.value = ''
  try {
    const data = await updateMistakeStudy(target.id, payload)
    if (question.value?.id !== target.id || !isScopeActive(scope)) {
      return
    }
    applyStudyFields(data)
    showSuccessToast('学习档案已保存，移出错题本后笔记仍会保留', '已保存', 'top-right')
    studyOpen.value = false
  } catch (err) {
    if (question.value?.id === target.id && isScopeActive(scope)) {
      studyError.value = err instanceof Error ? err.message : '保存失败，请稍后重试'
    }
  } finally {
    if (isScopeActive(scope)) {
      studySaving.value = false
    }
  }
}

function onStudyReasonChange(value: string | number | null) {
  studyReason.value = (value === null ? '' : String(value)) as MistakeStudyReasonCode | ''
}

function onStudyMasteryChange(value: string | number | null) {
  studyMastery.value = (typeof value === 'number' ? value : 0) as MistakeMastery
}

/** 判题后按结果更新提示条：全对、错题自动收录、自动移出分别给不同文案 */
function refreshResultNotice() {
  if (!store.submitResult) {
    return
  }
  const correct = correctSet.value
  const allCorrect =
    selected.value.length > 0 &&
    selected.value.every((key) => correct.has(key)) &&
    selected.value.length === correct.size
  if (allCorrect) {
    noticeTone.value = 'emerald'
    if (store.submitResult.autoRemovedFromMistakes) {
      noticeText.value = '回答正确，已从错题本移除'
    } else if (store.submitResult.finished || store.submitResult.hasNext === false) {
      noticeText.value = '回答正确，已完成本轮练习'
    } else {
      noticeText.value = '回答正确，继续下一题'
    }
    return
  }
  noticeTone.value = store.submitResult.autoAddedToMistakes ? 'orange' : 'rose'
  noticeText.value = store.submitResult.autoAddedToMistakes
    ? '回答错误，已自动加入错题本'
    : '回答错误，先看解析再继续'
}

/** 错题队列内部跳转：保留整份队列，避免返回时丢失顺序 */
function mistakeStepPath(index: number) {
  if (!hasMistakeQueue.value) {
    return '/app/mistakes'
  }
  const moduleId = String(route.params.moduleId || store.currentQuestion?.moduleId || '')
  if (!moduleId) {
    return '/app/mistakes'
  }
  return {
    path: `/app/practice/${moduleId}`,
    query: { mode: 'mistake', index: String(index), questionIds: mistakeIdList.value.join(',') },
  }
}

async function handleSubmit() {
  if (!question.value) {
    return
  }
  if (!store.submitResult && selected.value.length === 0) {
    noticeTone.value = 'rose'
    noticeText.value = '请先选择答案'
    return
  }
  if (store.submitResult) {
    if (!isMistakeMode.value) {
      if (store.submitResult.finished || store.submitResult.hasNext === false) {
        router.push(practiceReturn(route.query))
        return
      }
      await clearDirectQuestionQuery()
      await loadQuestion()
      return
    }
    if (hasMistakeQueue.value) {
      if (mistakeIndex.value < mistakeIdList.value.length - 1) {
        router.push(mistakeStepPath(mistakeIndex.value + 1))
        return
      }
      router.push('/app/mistakes')
      return
    }
    if (store.submitResult.finished || store.submitResult.hasNext === false) {
      router.push('/app/mistakes')
      return
    }
    const moduleId = String(route.params.moduleId || '')
    if (!moduleId) {
      router.push('/app/mistakes')
      return
    }
    const scope = captureScope()
    const seq = ++loadSeq
    await store.fetchNextQuestion(moduleId, 'mistake')
    if (seq !== loadSeq || !isScopeActive(scope)) {
      return
    }
    resetInteraction()
    startedAt.value = Date.now()
    return
  }
  const timeCostMs = startedAt.value > 0 ? Math.max(0, Date.now() - startedAt.value) : undefined
  const scope = captureScope()
  submitError.value = ''
  const result = await store.submitCurrentAnswer(selected.value, {
    mode: isMistakeMode.value ? 'mistake' : 'normal',
    timeCostMs,
  })
  if (!isScopeActive(scope)) {
    return
  }
  if (!result) {
    submitError.value = store.error || '提交失败，请稍后重试'
    return
  }
  if (question.value) {
    cachedResults.set(question.value.id, { answers: [...selected.value], submitResult: { ...result } })
  }
  refreshResultNotice()
  if (historyOpen.value) {
    void loadHistory(1)
  }
}

async function goPrev() {
  if (isMistakeMode.value) {
    if (hasMistakeQueue.value) {
      if (mistakeIndex.value > 0) {
        router.push(mistakeStepPath(mistakeIndex.value - 1))
        return
      }
      router.push('/app/mistakes')
      return
    }
    if (!store.currentQuestion?.hasPrev) {
      router.push('/app/mistakes')
      return
    }
    const moduleId = String(route.params.moduleId || '')
    if (!moduleId) {
      router.push('/app/mistakes')
      return
    }
    const scope = captureScope()
    const seq = ++loadSeq
    await store.fetchPrevQuestion(moduleId, 'mistake')
    if (seq !== loadSeq || !isScopeActive(scope)) {
      return
    }
    restoreFromCache()
    startedAt.value = Date.now()
    return
  }
  if (!hasPrev.value) {
    return
  }
  const moduleId = String(route.params.moduleId || '')
  if (!moduleId) {
    router.push(practiceReturn(route.query))
    return
  }
  const scope = captureScope()
  const seq = ++loadSeq
  await clearDirectQuestionQuery()
  if (seq !== loadSeq || !isScopeActive(scope)) {
    return
  }
  await store.fetchPrevQuestion(moduleId, 'normal')
  if (seq !== loadSeq || !isScopeActive(scope)) {
    return
  }
  restoreFromCache()
  startedAt.value = Date.now()
}

function handleIdentityChange() {
  invalidatePageAsync()
  store.invalidatePendingQuestionRequest()
  store.setCurrentQuestion(null)
  store.error = ''
  mistakeError.value = ''
  resetInteraction()
  cachedResults.clear()
  addedIds.clear()
  favoriteBusy.value = false
  moreOpen.value = false
  historyOpen.value = false
  studyOpen.value = false
  consumedDirectQuestionKey = ''
  suppressedRouteFullPath = null
  if (authStore.token) {
    void load()
  }
}

onMounted(() => {
  store.resetAttemptIds()
  document.addEventListener('pointerdown', onDocumentPointerDown)
  document.addEventListener('keydown', onDocumentKeydown)
  void load()
})

onUnmounted(() => {
  document.removeEventListener('pointerdown', onDocumentPointerDown)
  document.removeEventListener('keydown', onDocumentKeydown)
  invalidatePageAsync()
  store.invalidatePendingQuestionRequest()
})

watch(
  () => [authStore.token, authStore.userProfile?.id],
  (next, previous) => {
    if (next[0] === previous[0] && next[1] === previous[1]) {
      return
    }
    handleIdentityChange()
  },
)

watch(
  () => [route.params.moduleId, route.query.mode, route.query.index, route.query.questionIds, route.query.questionId],
  () => {
    if (suppressedRouteFullPath && route.fullPath === suppressedRouteFullPath) {
      suppressedRouteFullPath = null
      return
    }
    suppressedRouteFullPath = null
    if (route.query.questionId === undefined) {
      consumedDirectQuestionKey = ''
    }
    void load()
  },
)

watch(
  () => store.currentQuestion?.id,
  (questionId, previous) => {
    if (questionId === previous) {
      return
    }
    moreOpen.value = false
    favoriteBusy.value = false
    historySeq += 1
    historyItems.value = []
    historyError.value = ''
    historyLoading.value = false
    historyPage.value = 1
    historyTotal.value = 0
    if (historyOpen.value && questionId) {
      void loadHistory(1)
    }
    if (studyOpen.value) {
      closeStudy()
    }
  },
)
</script>

<template>
  <main class="ui-page-focus flex w-full flex-grow flex-col">
    <AppLoading v-if="loadingState && !question" />
    <AppErrorState v-else-if="errorState && !question" :message="errorState" @retry="load" />

    <section v-else-if="question" class="w-full">
      <!-- 题目标记 + 进度 + 更多（收藏/错题本/学习档案/作答历史收纳于此） -->
      <div class="mb-4 flex flex-wrap items-center gap-2">
        <span class="inline-flex items-center rounded-xl border border-orange-200 bg-orange-50 px-3 py-1.5 text-sm font-bold text-orange-800">
          {{ typeText }}
        </span>
        <span class="inline-flex items-center gap-1.5 rounded-xl border border-violet-200 bg-violet-50 px-3 py-1.5 text-sm font-bold text-violet-700">
          <UserNavIcon name="chart" size="sm" />
          {{ difficultyText }}
        </span>
        <span class="inline-flex items-center gap-1.5 rounded-xl border border-gray-200 bg-white px-3 py-1.5 text-sm font-bold text-gray-600">
          <span class="text-base font-extrabold text-orange-700">{{ currentIndex }}</span>
          <span class="text-gray-400" aria-hidden="true">/</span>
          <span>{{ totalCount }}</span>
        </span>
        <span class="hidden text-xs font-bold text-gray-600 sm:inline">
          {{ hasResult ? '已提交 · 可查看解析或继续' : '选择答案后提交' }}
        </span>

        <div ref="moreMenuRef" class="relative ml-auto">
          <button
            type="button"
            class="ui-btn-secondary ui-btn-sm"
            aria-haspopup="menu"
            aria-label="更多操作"
            :aria-expanded="moreOpen"
            aria-controls="practice-more-menu"
            @click="toggleMoreMenu"
          >
            更多
            <UserNavIcon
              name="chevronDown"
              size="sm"
              :class="moreOpen ? 'rotate-180 transition-transform' : 'transition-transform'"
            />
          </button>
          <div
            v-if="moreOpen"
            id="practice-more-menu"
            class="ui-menu w-52"
            role="menu"
            aria-label="题目更多操作"
          >
            <button
              type="button"
              role="menuitem"
              class="ui-menu-item disabled:cursor-wait disabled:opacity-50"
              :disabled="favoriteBusy || store.loading"
              :aria-label="isFavorited ? '取消收藏题目' : '收藏题目'"
              :aria-pressed="isFavorited"
              @click="handleFavoriteFromMenu"
            >
              <UserNavIcon name="star" size="sm" />
              {{ isFavorited ? '取消收藏题目' : '收藏题目' }}
            </button>
            <button
              type="button"
              role="menuitem"
              class="ui-menu-item disabled:cursor-wait disabled:opacity-50"
              :disabled="store.loading"
              :aria-label="addedToMistakes ? '移出错题本' : '加入错题本'"
              @click="handleMistakeFromMenu"
            >
              <UserNavIcon name="bookmark" size="sm" />
              {{ addedToMistakes ? '移出错题本' : '加入错题本' }}
            </button>
            <div class="my-1 h-px bg-gray-100" role="separator"></div>
            <button
              type="button"
              role="menuitem"
              class="ui-menu-item"
              aria-label="学习档案"
              @click="handleStudyFromMenu"
            >
              <UserNavIcon name="folder" size="sm" />
              学习档案
            </button>
            <button
              type="button"
              role="menuitem"
              class="ui-menu-item"
              aria-label="作答历史"
              @click="handleHistoryFromMenu"
            >
              <UserNavIcon name="clock" size="sm" />
              作答历史
            </button>
          </div>
        </div>
      </div>

      <!-- 题目卡：作答前突出题干与选项，提交后正误标记直接落在选项上 -->
      <div class="ui-card-feature mb-4">
        <div
          v-if="showNotice"
          class="mb-4 flex items-center gap-2 rounded-2xl border px-4 py-3 text-sm font-bold"
          :class="noticeClass"
          role="status"
          aria-live="polite"
        >
          <UserNavIcon
            :name="noticeTone === 'emerald' ? 'checkCircle' : 'alert'"
            size="sm"
          />
          {{ noticeText }}
        </div>

        <h2 class="m-0 mb-5 text-xl font-extrabold leading-relaxed text-gray-900 sm:text-2xl">
          {{ question.stem }}
        </h2>

        <div class="space-y-3" role="group" aria-label="题目选项">
          <label
            v-for="option in question.options"
            :key="option.key"
            class="option-label block rounded-2xl border-2 p-3.5 transition-colors focus-within:ring-2 focus-within:ring-rose-500 focus-within:ring-offset-2 sm:p-4"
            :class="optionClass(option.key)"
          >
            <input
              class="sr-only"
              :type="!isMistakeMode && question.type === 'MULTI' ? 'checkbox' : 'radio'"
              name="answer"
              :checked="isSelected(option.key)"
              @change="selectOption(option.key)"
              @keydown.enter.prevent="selectOption(option.key)"
            />
            <div class="flex items-start">
              <div
                class="radio-custom mt-0.5 flex h-7 w-7 shrink-0 items-center justify-center rounded-full border-2"
                :class="optionDotClass(option.key)"
                aria-hidden="true"
              >
                <span v-if="hasResult && isCorrectOption(option.key)" class="text-sm font-extrabold">√</span>
                <span v-else-if="hasResult && isSelected(option.key)" class="text-sm font-extrabold">✗</span>
                <span v-else class="text-sm font-bold">{{ option.key }}</span>
              </div>
              <span class="ml-3.5 text-base leading-relaxed sm:ml-4" :class="optionTextClass(option.key)">
                {{ option.text }}
              </span>
            </div>
          </label>
        </div>
      </div>

      <!-- 提交后集中展示解析与知识点 -->
      <section
        v-if="hasResult"
        class="ui-card-feature mb-4"
        aria-label="解析与知识点"
      >
        <h3 class="m-0 mb-4 flex items-center gap-2.5 text-base font-extrabold text-gray-900">
          <span class="flex h-8 w-8 shrink-0 items-center justify-center rounded-xl border border-rose-200 bg-rose-50 text-rose-700" aria-hidden="true">
            <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M13 16h-1v-4h-1m1-4h.01M21 12a9 9 0 11-18 0 9 9 0 0118 0z" />
            </svg>
          </span>
          解析与知识点
        </h3>
        <p class="m-0 mb-3 flex items-center gap-2 text-sm font-extrabold text-emerald-700">
          <UserNavIcon name="checkCircle" size="sm" />
          正确答案：{{ correctAnswerText }}
        </p>
        <div class="space-y-2 text-sm leading-relaxed text-gray-700 sm:text-base">
          <p v-for="item in explanationList" :key="item" class="m-0">{{ item }}</p>
        </div>
        <div v-if="tagList.length" class="mt-5 border-t border-gray-100 pt-4">
          <span class="mb-2 block text-xs font-bold tracking-wide text-gray-600">相关知识点标签</span>
          <div class="flex flex-wrap gap-2">
            <span
              v-for="tag in tagList"
              :key="tag"
              class="inline-flex items-center rounded-xl border border-orange-200 bg-orange-50 px-3 py-1.5 text-sm font-bold text-orange-800"
            >
              # {{ tag }}
            </span>
          </div>
        </div>
      </section>

      <!-- 答错后的档案提醒：可跳过，不阻塞继续 -->
      <div
        v-if="hasResult && !answerCorrect"
        class="mb-4 flex flex-wrap items-center justify-between gap-2 rounded-2xl border border-indigo-200 bg-indigo-50 px-4 py-3 text-xs font-bold text-indigo-800"
      >
        <span>记录这次错因、笔记或掌握状态，方便之后复习（可跳过）</span>
        <button
          type="button"
          class="inline-flex min-h-[40px] items-center rounded-xl border border-indigo-200 bg-white px-3 py-1.5 text-xs font-extrabold text-indigo-700 transition-colors hover:bg-indigo-100"
          @click="openStudy"
        >
          填写学习档案
        </button>
      </div>

      <p
        v-if="submitError"
        role="alert"
        class="mb-4 rounded-xl border border-red-200 bg-red-50 px-4 py-3 text-sm font-bold text-red-700"
      >
        {{ submitError }}
      </p>

      <!-- 底部主操作：上一题 / 提交答案或下一题 -->
      <div class="flex items-center justify-between gap-3 pb-2">
        <button
          type="button"
          class="ui-btn-secondary disabled:cursor-not-allowed disabled:opacity-50"
          :disabled="prevDisabled"
          @click="goPrev"
        >
          <UserNavIcon name="chevronLeft" size="sm" />
          <span class="hidden sm:inline">上一题</span>
        </button>
        <button
          type="button"
          :disabled="store.loading"
          class="inline-flex min-h-[48px] items-center justify-center rounded-2xl bg-gradient-to-r from-rose-600 to-orange-700 px-6 py-3 text-sm font-extrabold text-white shadow-sm transition-colors hover:from-rose-700 hover:to-orange-700 active:scale-95 disabled:cursor-not-allowed disabled:opacity-70 sm:px-8"
          @click="handleSubmit"
        >
          {{ submitButtonText }}
          <UserNavIcon name="chevronRight" size="sm" />
        </button>
      </div>
    </section>
  </main>

  <!-- 12-E 作答历史抽屉：按题 ID 隔离，关闭/切题丢弃迟到响应 -->
  <AppModal
    :open="historyOpen"
    side="right"
    aria-label="作答历史"
    panel-class="flex h-full w-full max-w-md flex-col bg-white shadow-overlay"
    @close="closeHistory"
  >
    <div class="flex flex-shrink-0 items-center justify-between border-b border-gray-100 px-5 py-4">
      <div class="min-w-0">
        <p class="m-0 text-xs font-bold text-indigo-700">作答历史</p>
        <h3 class="m-0 mt-0.5 truncate text-base font-extrabold text-gray-800">{{ question?.stem || '题目' }}</h3>
      </div>
      <button
        type="button"
        class="flex h-11 w-11 flex-shrink-0 items-center justify-center rounded-xl bg-gray-100 text-gray-600 transition-colors hover:bg-indigo-50 hover:text-indigo-700"
        aria-label="关闭作答历史"
        @click="closeHistory"
      >
        <UserNavIcon name="x" size="sm" />
      </button>
    </div>
    <div class="flex-1 overflow-y-auto px-5 py-4">
      <p class="m-0 mb-3 rounded-xl bg-gray-50 px-3 py-2 text-xs font-bold text-gray-600">
        历史记录按作答当时结果展示，不会用当前题目答案重新判定旧记录。
      </p>
      <div v-if="historyLoading" class="py-6">
        <AppLoading variant="spinner" size="sm" text="正在加载作答历史…" />
      </div>
      <div
        v-else-if="historyError"
        class="rounded-xl border border-red-200 bg-red-50 px-4 py-3 text-xs font-bold text-red-700"
        role="alert"
      >
        {{ historyError }}
        <button type="button" class="ml-2 underline" @click="loadHistory(historyPage)">重试</button>
      </div>
      <p
        v-else-if="!historyItems.length"
        class="m-0 rounded-xl border border-gray-200 bg-gray-50 px-4 py-6 text-center text-xs font-bold text-gray-600"
      >
        这道题还没有作答记录
      </p>
      <div v-else class="space-y-3">
        <article
          v-for="(item, index) in historyItems"
          :key="item.recordId ?? `legacy-${index}`"
          class="rounded-2xl border border-gray-200 bg-white p-3 shadow-sm"
        >
          <div class="flex items-center justify-between gap-2">
            <span class="text-xs font-bold text-gray-600">
              {{ formatHistoryTime(item.answeredAt) }}
              <span v-if="item.recordId === null" class="ml-1 rounded bg-amber-50 px-1.5 py-0.5 text-amber-800">旧记录</span>
            </span>
            <span
              class="rounded-full px-2 py-0.5 text-xs font-extrabold"
              :class="item.correct ? 'bg-emerald-50 text-emerald-700' : 'bg-rose-50 text-rose-700'"
            >
              {{ item.correct ? '回答正确' : '回答错误' }}
            </span>
          </div>
          <p class="m-0 mt-2 text-sm font-bold text-gray-800">
            你的答案：{{ item.answers.length ? item.answers.join('、') : '暂无' }}
          </p>
          <p class="m-0 mt-1 text-xs font-bold text-gray-600">
            用时：{{ formatDuration(item.timeCostMs) }}
          </p>
        </article>
        <div v-if="historyTotalPages > 1" class="flex items-center justify-between pt-1">
          <button
            type="button"
            class="inline-flex min-h-[40px] items-center text-xs font-bold text-indigo-700 disabled:opacity-40"
            :disabled="historyPage <= 1 || historyLoading"
            @click="loadHistory(historyPage - 1)"
          >
            上一页
          </button>
          <span class="text-xs font-bold text-gray-600">第 {{ historyPage }} / {{ historyTotalPages }} 页 · 共 {{ historyTotal }} 条</span>
          <button
            type="button"
            class="inline-flex min-h-[40px] items-center text-xs font-bold text-indigo-700 disabled:opacity-40"
            :disabled="historyPage >= historyTotalPages || historyLoading"
            @click="loadHistory(historyPage + 1)"
          >
            下一页
          </button>
        </div>
      </div>
    </div>
    <div class="flex-shrink-0 border-t border-gray-100 px-5 py-4">
      <button
        type="button"
        class="ui-btn-primary w-full"
        @click="restartPractice"
      >
        再次练习本题
      </button>
    </div>
  </AppModal>

  <!-- 12-D 学习档案：读取已有档案，差量提交，可跳过填写 -->
  <AppModal
    :open="studyOpen"
    aria-label="学习档案"
    align="sheet"
    :z-index="80"
    panel-class="rounded-t-3xl border border-gray-100 bg-white p-6 shadow-overlay sm:mx-auto sm:max-w-[560px] sm:rounded-3xl sm:p-8"
    @close="closeStudy"
  >
    <div class="mb-4 flex items-start justify-between gap-3">
      <div class="min-w-0">
        <p class="m-0 mb-1 text-xs font-bold text-indigo-700">学习档案</p>
        <h3 class="m-0 line-clamp-2 text-base font-extrabold text-gray-800">{{ question?.stem }}</h3>
        <p class="m-0 mt-1 text-xs font-bold text-gray-600">笔记与掌握状态独立保存，答对移出错题本后仍会保留</p>
      </div>
      <button
        type="button"
        class="flex h-11 w-11 flex-shrink-0 items-center justify-center rounded-xl bg-gray-100 text-gray-600 transition-colors hover:bg-indigo-50 hover:text-indigo-700"
        aria-label="关闭学习档案"
        @click="closeStudy"
      >
        <UserNavIcon name="x" size="sm" />
      </button>
    </div>

    <div v-if="studyLoading" class="py-6">
      <AppLoading variant="spinner" size="sm" text="正在读取学习档案…" />
    </div>
    <div v-else class="space-y-4">
      <p
        v-if="studyError"
        class="m-0 rounded-xl border border-red-200 bg-red-50 px-3 py-2 text-xs font-bold text-red-700"
        role="alert"
      >
        {{ studyError }}
      </p>
      <div>
        <label class="mb-1 block text-xs font-bold text-gray-700">错误原因（可不填）</label>
        <AppSelect
          :model-value="studyReason"
          :options="[{ value: '', label: '未填写' }, ...studyReasonOptions.map((item) => ({ value: item.code, label: item.name }))]"
          placeholder="未填写"
          variant="rose"
          @update:model-value="onStudyReasonChange"
        />
      </div>
      <div>
        <label class="mb-1 block text-xs font-bold text-gray-700">掌握状态</label>
        <AppSelect
          :model-value="studyMastery"
          :options="[
            { value: 0, label: '未掌握' },
            { value: 1, label: '复习中' },
            { value: 2, label: '已掌握' },
          ]"
          placeholder="未掌握"
          variant="rose"
          @update:model-value="onStudyMasteryChange"
        />
      </div>
      <label class="flex min-h-[44px] items-center gap-2 text-sm font-bold text-gray-700">
        <input v-model="studyStarred" type="checkbox" class="h-4 w-4 rounded border-gray-400 text-indigo-600" />
        标记为重点，后续优先复习
      </label>
      <div>
        <label class="mb-1 block text-xs font-bold text-gray-700">个人笔记（可不填，最多 2000 字）</label>
        <textarea
          v-model="studyNote"
          rows="4"
          maxlength="2000"
          placeholder="记录这道题错在哪、正确思路是什么"
          class="w-full rounded-xl border border-gray-300 px-3 py-2 text-sm font-medium text-gray-800 outline-none transition placeholder:text-gray-500 focus:border-indigo-500 focus:ring-2 focus:ring-indigo-100"
        />
      </div>
      <div class="flex justify-end gap-2">
        <button
          type="button"
          class="ui-btn-secondary"
          :disabled="studySaving"
          @click="closeStudy"
        >
          取消
        </button>
        <button
          type="button"
          class="inline-flex min-h-[44px] items-center rounded-xl bg-gradient-to-r from-indigo-600 to-violet-700 px-5 py-2 text-sm font-extrabold text-white shadow-sm transition-colors hover:from-indigo-700 hover:to-violet-700 disabled:opacity-60"
          :disabled="studySaving"
          @click="saveStudy"
        >
          {{ studySaving ? '保存中…' : '保存' }}
        </button>
      </div>
    </div>
  </AppModal>
</template>

<style scoped>
.option-label {
  transition: border-color 0.2s ease, background-color 0.2s ease;
}
.option-label.option-correct {
  background-color: rgba(5, 150, 105, 0.08);
  border-color: #059669;
}
.option-label.option-wrong {
  background-color: rgba(225, 29, 72, 0.08);
  border-color: #e11d48;
}
.option-label.option-disabled {
  pointer-events: none;
}
.radio-custom {
  transition: background-color 0.2s ease, border-color 0.2s ease;
}
</style>
