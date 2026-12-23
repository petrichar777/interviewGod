<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  listPracticeKnowledgePoints,
  listPracticeModules,
  listPracticeQuestions,
  type PracticePoint,
  type PracticeQuestionListItem,
} from '@/api/modules/practice'
import AppEmptyState from '@/components/common/AppEmptyState.vue'
import AppErrorState from '@/components/common/AppErrorState.vue'
import AppLoading from '@/components/common/AppLoading.vue'
import AppSelect from '@/components/common/AppSelect.vue'
import UserNavIcon from '@/components/layout/UserNavIcon.vue'
import { usePracticeStore } from '@/stores/practice'
import { showErrorToast, showSuccessToast } from '@/utils/toast'
import { formatPercent } from '@/utils/format'

/**
 * 题库练习（UIX-01 A03；F02 路由 query 与页面视图双向同步；第二轮复审 N01 跨视图异步竞态）。
 *
 * 互斥三视图：全部题库 / 我的收藏 / 搜索题目，同屏只渲染一个。
 * URL 合同（兼容旧链接）：
 * - 无参数 → 全部题库；`view=search` → 搜索题目（含无条件）；`view=favorites` → 我的收藏
 * - 旧链接无 view：`favoritePage` → 我的收藏；`keyword/moduleId/difficulty/pointId/page` → 搜索题目
 * - 搜索：view=search + keyword/moduleId/difficulty/pointId/page（page>1 才带）
 * - 收藏：view=favorites + favoritePage + 可选 moduleId；返回参数仍透传
 *
 * 并发原则（N01）：
 * 1. 视图/查询代次 `viewSeq` 是异步响应与 URL 写回的前置条件，切换视图即作废旧请求；
 * 2. URL 只在「用户动作发生时」立即写回，异步结果不再回写 URL，避免迟到响应把视图改回去；
 * 3. 路由状态同步应用与异步数据加载解耦，外部导航期间不长时间禁用用户操作；
 * 4. 内部导航标记按具体导航清理，成功/失败/取消都不残留。
 */
type SelectValue = string | number
type PracticeView = 'modules' | 'favorites' | 'search'
type FilterModuleItem = { id: string; name: string }

const QUERY_KEYS = ['view', 'keyword', 'moduleId', 'difficulty', 'pointId', 'page', 'favoritePage'] as const

const practiceStore = usePracticeStore()
const route = useRoute()
const router = useRouter()

function firstQueryValue(value: unknown): string {
  if (Array.isArray(value)) {
    return typeof value[0] === 'string' ? value[0] : ''
  }
  return typeof value === 'string' ? value : ''
}

function parseNumberQuery(value: unknown): number | null {
  const text = firstQueryValue(value)
  if (!text.trim()) {
    return null
  }
  const parsed = Number(text)
  return Number.isFinite(parsed) && parsed > 0 ? Math.floor(parsed) : null
}

function viewFromQuery(query: Record<string, unknown>): PracticeView {
  const explicit = firstQueryValue(query.view)
  if (explicit === 'search' || explicit === 'favorites' || explicit === 'modules') {
    return explicit
  }
  if (firstQueryValue(query.favoritePage)) return 'favorites'
  if (
    firstQueryValue(query.keyword) ||
    parseNumberQuery(query.difficulty) !== null ||
    parseNumberQuery(query.moduleId) !== null ||
    parseNumberQuery(query.pointId) !== null ||
    parseNumberQuery(query.page) !== null
  ) {
    return 'search'
  }
  return 'modules'
}

/** 已知 query 参数规范化指纹：比较 URL 与本地状态，避免内部 replace 回流触发二次同步。 */
function canonicalQueryKey(query: Record<string, unknown>): string {
  const parts: string[] = []
  for (const key of QUERY_KEYS) {
    const text = firstQueryValue(query[key]).trim()
    if (text) {
      parts.push(`${key}=${text}`)
    }
  }
  return parts.join('&')
}

/* ── 模块视图：方向 / 分类 ── */
const activeCategory = ref<string>('all')
const directionButtons = computed(() => practiceStore.directions)
const activeDirectionCode = ref<string | null>(null)
const activeDirection = computed(
  () => practiceStore.directions.find((item) => item.code === activeDirectionCode.value) ?? null,
)
/** 分类作为方向下的二级导航：只展示当前方向分类；跨方向分类不混入（全部分类 sentinel 不展示） */
const categoryButtons = computed(() => {
  const direction = activeDirection.value
  if (!direction) return []
  return practiceStore.categories.filter((c) => c.directionId === direction.id)
})
const filteredModules = computed(() => practiceStore.modules)

type CardTheme = {
  container: string
  bar: string
  iconBg: string
  iconColor: string
  buttonClass: string
  progressTrack: string
  progressText: string
  completeText: string
}

// 功能分组色只用于图标、浅底与局部强调；文字统一用足够深的 700 语义色保证对比度
const cardThemes: CardTheme[] = [
  {
    container: 'from-orange-50/60',
    bar: 'from-orange-400 to-amber-400',
    iconBg: 'bg-orange-50',
    iconColor: 'text-orange-700',
    buttonClass: 'border border-orange-200 bg-orange-50 text-orange-700 hover:bg-orange-100',
    progressTrack: 'bg-gradient-to-r from-orange-400 to-amber-400',
    progressText: 'text-orange-700',
    completeText: 'text-emerald-700',
  },
  {
    container: 'from-rose-50/60',
    bar: 'from-rose-400 to-pink-400',
    iconBg: 'bg-rose-50',
    iconColor: 'text-rose-700',
    buttonClass: 'border border-rose-200 bg-rose-50 text-rose-700 hover:bg-rose-100',
    progressTrack: 'bg-gradient-to-r from-rose-400 to-pink-400',
    progressText: 'text-rose-700',
    completeText: 'text-emerald-700',
  },
  {
    container: 'from-emerald-50/60',
    bar: 'from-emerald-400 to-teal-400',
    iconBg: 'bg-emerald-50',
    iconColor: 'text-emerald-700',
    buttonClass: 'border border-emerald-200 bg-emerald-50 text-emerald-700 hover:bg-emerald-100',
    progressTrack: 'bg-emerald-400',
    progressText: 'text-emerald-700',
    completeText: 'text-emerald-700',
  },
  {
    container: 'from-violet-50/60',
    bar: 'from-violet-400 to-indigo-400',
    iconBg: 'bg-violet-50',
    iconColor: 'text-violet-700',
    buttonClass: 'border border-violet-200 bg-violet-50 text-violet-700 hover:bg-violet-100',
    progressTrack: 'bg-gradient-to-r from-violet-400 to-indigo-400',
    progressText: 'text-violet-700',
    completeText: 'text-emerald-700',
  },
  {
    container: 'from-sky-50/60',
    bar: 'from-cyan-400 to-sky-400',
    iconBg: 'bg-sky-50',
    iconColor: 'text-sky-700',
    buttonClass: 'border border-sky-200 bg-sky-50 text-sky-700 hover:bg-sky-100',
    progressTrack: 'bg-gradient-to-r from-cyan-400 to-sky-400',
    progressText: 'text-sky-700',
    completeText: 'text-emerald-700',
  },
]

function isFrontendModule(name: string) {
  return /vue|javascript|前端|react|css|html/i.test(name)
}

function isAlgorithmModule(name: string) {
  return /算法|双指针|树|图|二分|动态规划|滑动窗口/i.test(name)
}

function getTheme(index: number) {
  return cardThemes[index % cardThemes.length]
}

function getCategory(name: string) {
  if (isAlgorithmModule(name)) {
    return '算法'
  }
  return isFrontendModule(name) ? '前端' : '后端'
}

function getCategoryDisplay(item: { categoryName?: string; categoryCode?: string; name: string }) {
  if (item.categoryName?.trim()) {
    return item.categoryName
  }
  if (item.categoryCode === 'algorithm') {
    return '算法'
  }
  if (item.categoryCode === 'frontend') {
    return '前端'
  }
  if (item.categoryCode === 'backend') {
    return '后端'
  }
  return getCategory(item.name)
}

function getIconPath(name: string) {
  if (isAlgorithmModule(name)) {
    return 'M3 15a4 4 0 014-4h10a4 4 0 014 4M8 15v1a4 4 0 008 0v-1M9 7h6M12 4v6'
  }
  if (isFrontendModule(name)) {
    return 'M13 10V3L4 14h7v7l9-11h-7z'
  }
  if (/spring|框架|原理/i.test(name)) {
    return 'M19.428 15.428a2 2 0 00-1.022-.547l-2.387-.477a6 6 0 00-3.86.517l-.318.158a6 6 0 01-3.86.517L6.05 15.21a2 2 0 00-1.806.547M8 4h8l-1 1v5.172a2 2 0 00.586 1.414l5 5c1.26 1.26.367 3.414-1.415 3.414H4.828c-1.782 0-2.674-2.154-1.414-3.414l5-5A2 2 0 009 10.172V5L8 4z'
  }
  return 'M5 12h14M5 12a2 2 0 01-2-2V6a2 2 0 012-2h14a2 2 0 012 2v4a2 2 0 01-2 2M5 12a2 2 0 00-2 2v4a2 2 0 002 2h14a2 2 0 002-2v-4a2 2 0 00-2-2m-2-4h.01M17 16h.01'
}

function getModuleDescription(item: { name: string; description?: string }) {
  if (item.description?.trim()) {
    return item.description
  }
  const { name } = item
  if (isAlgorithmModule(name)) {
    return '覆盖数组、双指针、树图等高频题型，强化思路表达、复杂度分析与边界处理。'
  }
  if (isFrontendModule(name)) {
    return '闭包、原型链、事件循环、Promise、工程化能力等前端核心面试考点。'
  }
  if (/spring|框架|原理/i.test(name)) {
    return 'IOC、AOP、自动装配、事务传播等进阶知识点，面向中高级后端面试。'
  }
  return '包含面向对象、集合框架、异常处理、并发基础等后端高频面试题。'
}

function getPracticeLink(moduleId: string, name: string) {
  if (isAlgorithmModule(name)) {
    return `/app/practice/${moduleId}?category=algorithm`
  }
  return `/app/practice/${moduleId}`
}

function getActionText(item: { done: number; total: number; name: string; ctaText?: string }) {
  if (item.ctaText) {
    return item.ctaText
  }
  const { done, total, name } = item
  if (isAlgorithmModule(name) && done === 0) {
    return '开始算法练习'
  }
  if (done === 0) {
    return '开始练习'
  }
  if (done === total && total > 0) {
    return '重新练习'
  }
  return '继续练习'
}

let modulesSeq = 0 // 方向/分类模块列表代次：迟到的分类响应不覆盖最新分类

/** 方向/分类切换：store 内部无代次保护，这里在页面层补一层，迟到响应按最新分类纠正。 */
async function loadModules(category: string) {
  const seq = (modulesSeq += 1)
  await practiceStore.fetchModules(category)
  if (seq !== modulesSeq) {
    await practiceStore.fetchModules(activeCategory.value)
  }
}

function onSelectDirection(directionCode: string | null) {
  activeDirectionCode.value = directionCode
  activeCategory.value = 'all'
  if (directionCode) {
    const dirCats = practiceStore.categories.filter((c) => {
      const d = practiceStore.directions.find((dd) => dd.code === directionCode)
      return d && c.directionId === d.id
    })
    if (dirCats.length > 0) {
      activeCategory.value = dirCats[0].code
    }
  }
  void loadModules(activeCategory.value)
}

async function onSelectCategory(categoryCode: string) {
  activeCategory.value = categoryCode
  await loadModules(categoryCode)
}

/* ── 检索与筛选（12-B；B08 条件与页码写回路由） ── */
const initialQuery = route.query
const initialView = viewFromQuery(initialQuery)
const initialModuleId = parseNumberQuery(initialQuery.moduleId)
const activeView = ref<PracticeView>(initialView)
const keyword = ref(firstQueryValue(initialQuery.keyword))
const difficulty = ref<SelectValue | null>(parseNumberQuery(initialQuery.difficulty))
const moduleFilter = ref<SelectValue | null>(initialView === 'favorites' ? null : initialModuleId)
const favoriteModuleFilter = ref<SelectValue | null>(
  initialView === 'favorites' ? initialModuleId : null,
)
const pointFilter = ref<SelectValue | null>(parseNumberQuery(initialQuery.pointId))
const page = ref(parseNumberQuery(initialQuery.page) ?? 1)
const pageSize = ref(10)
const results = ref<PracticeQuestionListItem[]>([])
const total = ref(0)
const resultsLoading = ref(false)
const resultsError = ref('')
const points = ref<PracticePoint[]>([])
const searchAdvanced = ref(false)
const favoritePage = ref(parseNumberQuery(initialQuery.favoritePage) ?? 1)
const favoritePageSize = 10
const filterModuleItems = ref<FilterModuleItem[]>([])

const difficultyOptions: { value: SelectValue; label: string }[] = [
  { value: '', label: '全部难度' },
  { value: 1, label: '简单' },
  { value: 2, label: '中等' },
  { value: 3, label: '困难' },
]
const moduleOptions = computed(() => {
  // F02：筛选候选使用全量模块，避免切换方向/分类后搜索与收藏的模块范围被缩小
  const source: FilterModuleItem[] = filterModuleItems.value.length
    ? filterModuleItems.value
    : practiceStore.modules.map((item) => ({ id: String(item.id), name: item.name }))
  const list: { value: SelectValue; label: string }[] = [{ value: '', label: '全部模块' }]
  for (const item of source) {
    list.push({ value: Number(item.id), label: item.name })
  }
  return list
})
const pointOptions = computed(() => {
  const list: { value: SelectValue; label: string }[] = [{ value: '', label: '全部知识点' }]
  for (const point of points.value) {
    list.push({ value: point.id, label: point.name })
  }
  return list
})
const hasFilter = computed(
  () =>
    Boolean(keyword.value.trim()) ||
    typeof difficulty.value === 'number' ||
    typeof moduleFilter.value === 'number' ||
    typeof pointFilter.value === 'number',
)
const advancedFilterCount = computed(
  () =>
    [
      typeof difficulty.value === 'number',
      typeof moduleFilter.value === 'number',
      typeof pointFilter.value === 'number',
    ].filter(Boolean).length,
)
const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize.value)))
const canPrev = computed(() => page.value > 1)
const canNext = computed(() => page.value < totalPages.value)
const favoriteTotalPages = computed(() =>
  Math.max(1, Math.ceil(practiceStore.favoriteCount / favoritePageSize)),
)

function toNumber(value: SelectValue | null): number | undefined {
  return typeof value === 'number' ? value : undefined
}

/* ── 并发与导航控制 ── */
let viewSeq = 0            // 视图/查询代次：切换视图或应用外部路由即作废旧请求
let searchSeq = 0          // 检索请求代次
let pointsSeq = 0          // 知识点字典代次
let navToken = 0            // 内部导航标记令牌
let pendingInternal: { fingerprint: string; token: number } | null = null
let suppressFilterWatch = 0

function runSilently(action: () => void) {
  suppressFilterWatch += 1
  action()
  void nextTick(() => {
    suppressFilterWatch = Math.max(0, suppressFilterWatch - 1)
  })
}

function filterWatchActive() {
  return suppressFilterWatch === 0
}

async function loadFilterModuleOptions() {
  try {
    const data = await listPracticeModules('all')
    filterModuleItems.value = (data.list || []).map((item) => ({
      id: String(item.id),
      name: item.name,
    }))
  } catch {
    // 全量模块字典不可用时回退到当前题库模块列表，不影响检索主流程
    filterModuleItems.value = []
  }
}

async function fetchPoints() {
  const seq = (pointsSeq += 1)
  const gen = viewSeq
  const moduleId = toNumber(moduleFilter.value)
  try {
    const data = await listPracticeKnowledgePoints(moduleId)
    // 迟到响应直接丢弃：视图已切换或模块筛选已变时不再覆盖知识点字典
    if (seq !== pointsSeq || gen !== viewSeq) return
    if (activeView.value !== 'search') return
    if (toNumber(moduleFilter.value) !== moduleId) return
    points.value = data
  } catch {
    if (seq !== pointsSeq || gen !== viewSeq) return
    points.value = []
  }
}

function listQuery(view: PracticeView = activeView.value): Record<string, string> {
  const query: Record<string, string> = {}
  if (view === 'modules') {
    return query
  }
  if (view === 'favorites') {
    query.view = 'favorites'
    query.favoritePage = String(favoritePage.value)
    const moduleValue = toNumber(favoriteModuleFilter.value)
    if (moduleValue !== undefined) query.moduleId = String(moduleValue)
    return query
  }
  query.view = 'search'
  const keywordText = keyword.value.trim()
  if (keywordText) {
    query.keyword = keywordText
  }
  if (typeof moduleFilter.value === 'number') {
    query.moduleId = String(moduleFilter.value)
  }
  if (typeof difficulty.value === 'number') {
    query.difficulty = String(difficulty.value)
  }
  if (typeof pointFilter.value === 'number') {
    query.pointId = String(pointFilter.value)
  }
  if (page.value > 1) {
    query.page = String(page.value)
  }
  return query
}

/**
 * 内部导航：写回 URL 前登记指纹，路由 watcher 命中即视为本次导航的回流并跳过同步；
 * 导航失败/取消时按令牌清理标记，避免误吞后续外部导航。
 */
function replaceQuery(query: Record<string, string>) {
  const fingerprint = canonicalQueryKey(query)
  if (fingerprint === canonicalQueryKey(route.query)) {
    return
  }
  const token = (navToken += 1)
  pendingInternal = { fingerprint, token }
  const navigation: unknown = router.replace({ path: '/app/practice', query })
  if (navigation && typeof (navigation as Promise<unknown>).then === 'function') {
    void (navigation as Promise<unknown>).then(
      (failure) => {
        if (failure && pendingInternal?.token === token) {
          pendingInternal = null
        }
      },
      () => {
        if (pendingInternal?.token === token) {
          pendingInternal = null
        }
      },
    )
  }
}

/** URL 只在用户动作发生时立即写回；异步结果不再回写 URL */
function syncRouteQuery(view: PracticeView = activeView.value) {
  replaceQuery(listQuery(view))
}

async function runSearch(resetPage = true, writeUrl = true) {
  if (!hasFilter.value) {
    searchSeq += 1
    results.value = []
    total.value = 0
    resultsError.value = ''
    resultsLoading.value = false
    if (writeUrl && activeView.value === 'search') {
      syncRouteQuery('search')
    }
    return
  }
  if (resetPage) {
    page.value = 1
  }
  const seq = (searchSeq += 1)
  const gen = viewSeq
  resultsLoading.value = true
  resultsError.value = ''
  if (writeUrl) {
    // 用户意图先落 URL：迟到响应不会再把视图改回搜索
    syncRouteQuery('search')
  }
  try {
    const data = await listPracticeQuestions({
      keyword: keyword.value.trim() || undefined,
      moduleId: toNumber(moduleFilter.value),
      difficulty: toNumber(difficulty.value),
      pointId: toNumber(pointFilter.value),
      page: page.value,
      size: pageSize.value,
    })
    if (seq !== searchSeq || gen !== viewSeq || activeView.value !== 'search') {
      return
    }
    results.value = data.list
    total.value = data.total
  } catch (err) {
    if (seq !== searchSeq || gen !== viewSeq || activeView.value !== 'search') {
      return
    }
    results.value = []
    total.value = 0
    resultsError.value = err instanceof Error ? err.message : '题库检索失败'
  } finally {
    if (seq === searchSeq) {
      resultsLoading.value = false
    }
  }
}

function clearFilters() {
  searchSeq += 1
  keyword.value = ''
  difficulty.value = null
  moduleFilter.value = null
  pointFilter.value = null
  results.value = []
  total.value = 0
  resultsError.value = ''
  resultsLoading.value = false
  page.value = 1
  // 清空条件仍停留在「搜索题目」视图，地址栏同步为 view=search
  syncRouteQuery('search')
}

function goResultPage(target: number) {
  if (target < 1 || target > totalPages.value) {
    return
  }
  page.value = target
  void runSearch(false)
}

function openResult(item: PracticeQuestionListItem) {
  if (!item.moduleId) {
    showErrorToast('该题目暂无归属模块，无法进入练习', '无法打开', 'top-right')
    return
  }
  router.push({
    path: `/app/practice/${item.moduleId}`,
    query: {
      questionId: String(item.id),
      ...listQuery('search'),
    },
  })
}

/* ── 我的收藏（12-C）：统一受控加载 / 页码校正（N01-R1） ── */
type FavoritesRequestSnapshot = { page: number; moduleId: number | undefined }

function favoritesRequestIsCurrent(gen: number, snapshot: FavoritesRequestSnapshot): boolean {
  return (
    gen === viewSeq &&
    activeView.value === 'favorites' &&
    favoritePage.value === snapshot.page &&
    toNumber(favoriteModuleFilter.value) === snapshot.moduleId
  )
}

/**
 * 收藏加载与越界页码校正的唯一入口（首次挂载 / 外部路由 / 标签切换 / 翻页 / 取消收藏 / 模块筛选 / 重试共用）。
 * - 请求前固化「代次 + 视图 + 页码 + 模块筛选」快照；
 * - 响应返回后只有快照仍是当前状态，才允许校正页码、写回 URL 与二次请求；
 * - 用户已切到搜索/全部题库或改了 query/模块时直接丢弃，不产生任何副作用。
 */
async function loadFavoritesForView(): Promise<void> {
  const requested: FavoritesRequestSnapshot = {
    page: favoritePage.value,
    moduleId: toNumber(favoriteModuleFilter.value),
  }
  const gen = viewSeq
  await practiceStore.fetchFavorites(requested.page, favoritePageSize, requested.moduleId)
  if (!favoritesRequestIsCurrent(gen, requested)) return
  if (practiceStore.favoritesError) return
  const lastPage = favoriteTotalPages.value
  if (requested.page <= lastPage) return
  const corrected: FavoritesRequestSnapshot = { page: lastPage, moduleId: requested.moduleId }
  favoritePage.value = corrected.page
  syncRouteQuery('favorites')
  await practiceStore.fetchFavorites(corrected.page, favoritePageSize, corrected.moduleId)
}

async function changeFavoritePage(target: number) {
  if (target < 1 || target > favoriteTotalPages.value) {
    return
  }
  favoritePage.value = target
  // 先落 URL，再请求；等待期间离开视图也不会回写旧 query
  syncRouteQuery('favorites')
  await loadFavoritesForView()
}

async function removeFavorite(questionId: number) {
  const gen = viewSeq
  try {
    await practiceStore.toggleFavorite(questionId)
    showSuccessToast('已取消收藏', '收藏', 'top-right')
    // 已离开收藏视图则不再回写页码/刷新列表
    if (gen !== viewSeq || activeView.value !== 'favorites') return
    if (practiceStore.favorites.length === 0 && favoritePage.value > 1) {
      favoritePage.value -= 1
    }
    results.value.forEach((item) => {
      if (item.id === questionId) item.favorited = false
    })
    syncRouteQuery('favorites')
    await loadFavoritesForView()
  } catch (err) {
    showErrorToast(err instanceof Error ? err.message : '取消收藏失败', '收藏', 'top-right')
  }
}

function openFavorite(item: { questionId: number; moduleId: number | null; available: boolean }) {
  if (!item.available || !item.moduleId) {
    showErrorToast('该题目已下架，无法继续练习', '无法打开', 'top-right')
    return
  }
  router.push({
    path: `/app/practice/${item.moduleId}`,
    query: { ...listQuery('favorites'), questionId: String(item.questionId) },
  })
}

function goMistakeBook() {
  if (!practiceStore.mistakeEntry.enabled) {
    return
  }
  router.push('/app/mistakes')
}

/** 视图标签切换：只渲染当前视图；URL 立即写回，旧请求按代次作废 */
function selectView(view: PracticeView) {
  if (activeView.value === view) return
  viewSeq += 1
  searchSeq += 1
  pointsSeq += 1
  if (view === 'modules') {
    runSilently(() => {
      activeView.value = 'modules'
      keyword.value = ''
      difficulty.value = null
      moduleFilter.value = null
      pointFilter.value = null
      page.value = 1
      favoritePage.value = 1
      favoriteModuleFilter.value = null
    })
    results.value = []
    total.value = 0
    resultsError.value = ''
    resultsLoading.value = false
    syncRouteQuery('modules')
    return
  }
  if (view === 'favorites') {
    runSilently(() => {
      activeView.value = 'favorites'
      favoritePage.value = 1
      favoriteModuleFilter.value = null
    })
    syncRouteQuery('favorites')
    void loadFavoritesForView()
    return
  }
  // 搜索题目：保留上次搜索条件（如有），地址栏立即同步当前视图
  activeView.value = 'search'
  syncRouteQuery('search')
  void fetchPoints()
  if (hasFilter.value) {
    void runSearch(false, false)
    return
  }
  searchSeq += 1
  results.value = []
  total.value = 0
  resultsError.value = ''
  resultsLoading.value = false
}

/**
 * 外部路由变化（侧栏/深链/浏览器前进后退）应用到本地视图状态。
 * 状态同步为原子操作（不跨 await），异步加载随后按代次校验，迟到响应一律丢弃。
 */
function applyQueryFromRoute(query: Record<string, unknown>) {
  const view = viewFromQuery(query)
  const moduleId = parseNumberQuery(query.moduleId)
  viewSeq += 1
  searchSeq += 1
  pointsSeq += 1
  runSilently(() => {
    activeView.value = view
    keyword.value = firstQueryValue(query.keyword)
    difficulty.value = parseNumberQuery(query.difficulty)
    moduleFilter.value = view === 'search' ? moduleId : null
    favoriteModuleFilter.value = view === 'favorites' ? moduleId : null
    pointFilter.value = parseNumberQuery(query.pointId)
    page.value = parseNumberQuery(query.page) ?? 1
    favoritePage.value = parseNumberQuery(query.favoritePage) ?? 1
    results.value = []
    total.value = 0
    resultsError.value = ''
    resultsLoading.value = false
  })
  if (view === 'search') {
    void fetchPoints()
    if (hasFilter.value) {
      void runSearch(false, false)
    }
    return
  }
  if (view === 'favorites') {
    void loadFavoritesForView()
  }
}

/** 路由 query 外部变化监听：内部 replace 回流命中指纹直接跳过，其余应用到本地状态 */
watch(
  () => canonicalQueryKey(route.query),
  () => {
    const fingerprint = canonicalQueryKey(route.query)
    const pending = pendingInternal
    if (pending && pending.fingerprint === fingerprint) {
      pendingInternal = null
      return
    }
    pendingInternal = null
    applyQueryFromRoute(route.query)
  },
)

watch(moduleFilter, () => {
  if (!filterWatchActive()) return
  pointFilter.value = null
  void fetchPoints()
})

watch(favoriteModuleFilter, () => {
  if (!filterWatchActive()) return
  favoritePage.value = 1
  if (activeView.value === 'favorites') {
    syncRouteQuery('favorites')
    void loadFavoritesForView()
  }
})

onMounted(async () => {
  void loadFilterModuleOptions()
  const mountGen = viewSeq
  if (activeView.value === 'favorites') {
    // 首次收藏加载与越界页码校正走同一受控流程；等待期间用户切换视图时不产生副作用
    await loadFavoritesForView()
  } else if (activeView.value === 'search') {
    await fetchPoints()
    // 等待知识点字典期间用户已切换视图或代次已变时，不再补发检索请求
    if (viewSeq === mountGen && activeView.value === 'search' && hasFilter.value) {
      // 带回参直达时保留页码与全部筛选条件
      await runSearch(false, false)
    }
  }
  await loadModules('all')
  if (practiceStore.directions.length > 0) {
    activeDirectionCode.value = practiceStore.directions[0].code
    const dirCats = practiceStore.categories.filter(
      (c) => c.directionId === practiceStore.directions[0].id,
    )
    activeCategory.value = dirCats.length > 0 ? dirCats[0].code : 'all'
    await loadModules(activeCategory.value)
  }
})
</script>

<template>
  <main class="ui-page">
    <div class="ui-page-head">
      <div>
        <h1 class="ui-page-title">题库练习</h1>
        <p class="ui-page-sub">按模块系统练习，答错自动收录错题本 · 支持后端 / 前端 / 算法</p>
      </div>
      <button
        type="button"
        class="ui-btn-secondary ui-btn-sm"
        :class="!practiceStore.mistakeEntry.enabled ? 'cursor-not-allowed opacity-60' : ''"
        :disabled="!practiceStore.mistakeEntry.enabled"
        :title="
          practiceStore.mistakeEntry.enabled
            ? '进入错题本'
            : '答错的题会自动进入错题本，当前还没有错题'
        "
        @click="goMistakeBook"
      >
        <UserNavIcon name="bookmark" size="sm" />
        {{ practiceStore.mistakeEntry.buttonText }}
        <template v-if="practiceStore.mistakeEntry.enabled">（{{ practiceStore.mistakeEntry.mistakeCount }}）</template>
      </button>
    </div>

    <!-- 三视图标签：同一时刻只渲染一个视图 -->
    <div class="mb-5">
      <div
        class="inline-flex flex-wrap gap-1 rounded-2xl border border-gray-100 bg-white p-1 shadow-card"
        role="tablist"
        aria-label="题库视图"
      >
        <button
          type="button"
          role="tab"
          :aria-selected="activeView === 'modules'"
          class="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl px-4 py-2 text-sm font-bold transition-colors"
          :class="
            activeView === 'modules'
              ? 'bg-rose-50 font-extrabold text-rose-700'
              : 'text-gray-600 hover:bg-rose-50/60 hover:text-rose-700'
          "
          @click="selectView('modules')"
        >
          <UserNavIcon name="book" size="sm" />
          全部题库
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="activeView === 'favorites'"
          class="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl px-4 py-2 text-sm font-bold transition-colors"
          :class="
            activeView === 'favorites'
              ? 'bg-rose-50 font-extrabold text-rose-700'
              : 'text-gray-600 hover:bg-rose-50/60 hover:text-rose-700'
          "
          @click="selectView('favorites')"
        >
          <UserNavIcon name="star" size="sm" />
          我的收藏（{{ practiceStore.favoriteCount }}）
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="activeView === 'search'"
          class="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl px-4 py-2 text-sm font-bold transition-colors"
          :class="
            activeView === 'search'
              ? 'bg-rose-50 font-extrabold text-rose-700'
              : 'text-gray-600 hover:bg-rose-50/60 hover:text-rose-700'
          "
          @click="selectView('search')"
        >
          <UserNavIcon name="search" size="sm" />
          搜索题目
        </button>
      </div>
    </div>

    <!-- 视图一：全部题库（模块卡片） -->
    <section v-if="activeView === 'modules'" aria-label="全部题库">
      <div class="mb-3 flex flex-wrap items-center gap-2">
        <span class="text-xs font-bold text-gray-600">方向</span>
        <div v-if="directionButtons.length > 0" class="flex flex-wrap gap-1.5">
          <button
            v-for="d in directionButtons"
            :key="d.code"
            type="button"
            :data-direction="d.code"
            :aria-pressed="activeDirectionCode === d.code"
            class="inline-flex min-h-[40px] items-center rounded-xl border px-4 py-1.5 text-sm font-bold transition-colors"
            :class="
              activeDirectionCode === d.code
                ? 'border-emerald-200 bg-emerald-50 text-emerald-700'
                : 'border-gray-200 bg-white text-gray-600 hover:bg-gray-50 hover:text-emerald-700'
            "
            @click="onSelectDirection(d.code)"
          >
            {{ d.name }}
          </button>
        </div>
      </div>
      <div
        v-if="categoryButtons.length > 0"
        class="mb-5 flex flex-wrap items-center gap-2"
        role="group"
        :aria-label="`${activeDirection?.name || '当前方向'}下的分类`"
      >
        <span class="text-xs font-bold text-gray-600">
          {{ activeDirection ? `${activeDirection.name}分类` : '分类' }}
        </span>
        <div class="flex flex-wrap gap-1.5">
          <button
            v-for="item in categoryButtons"
            :key="item.code"
            type="button"
            :data-category="item.code"
            class="inline-flex min-h-[40px] items-center rounded-xl border px-4 py-1.5 text-sm font-bold transition-colors"
            :class="
              activeCategory === item.code
                ? 'border-rose-200 bg-rose-50 text-rose-700'
                : 'border-gray-200 bg-white text-gray-600 hover:bg-gray-50 hover:text-rose-700'
            "
            :aria-pressed="activeCategory === item.code"
            @click="onSelectCategory(item.code)"
          >
            {{ item.name }}
          </button>
        </div>
      </div>

      <AppLoading v-if="practiceStore.loading" :rows="4" text="正在加载题库模块…" />
      <AppErrorState
        v-else-if="practiceStore.error"
        :message="practiceStore.error"
        @retry="practiceStore.fetchModules()"
      />
      <AppEmptyState v-else-if="filteredModules.length === 0" message="暂无可练习模块" hint="题库上架新模块后会显示在这里" />
      <div v-else class="grid grid-cols-1 gap-5 md:grid-cols-2 lg:grid-cols-3">
        <article
          v-for="(item, index) in filteredModules"
          :key="item.id"
          class="group relative flex flex-col overflow-hidden rounded-card border border-gray-100 bg-white shadow-card transition-shadow hover:shadow-raised"
        >
          <div
            class="card-bg-overlay pointer-events-none absolute inset-0 bg-gradient-to-br to-transparent"
            :class="getTheme(index).container"
            aria-hidden="true"
          />
          <div class="relative h-1.5 overflow-hidden bg-gray-100" aria-hidden="true">
            <div class="card-bar-overlay absolute inset-0 bg-gradient-to-r" :class="getTheme(index).bar" />
          </div>
          <div class="relative z-10 flex flex-1 flex-col p-5 sm:p-6">
            <div class="mb-3 flex items-start justify-between gap-2">
              <div class="flex min-w-0 items-center gap-3">
                <div
                  class="flex h-11 w-11 shrink-0 items-center justify-center rounded-2xl"
                  :class="[getTheme(index).iconBg, getTheme(index).iconColor]"
                >
                  <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                    <path
                      stroke-linecap="round"
                      stroke-linejoin="round"
                      stroke-width="2"
                      :d="getIconPath(item.name)"
                    />
                  </svg>
                </div>
                <h3 class="m-0 truncate text-lg font-extrabold text-gray-900">{{ item.name }}</h3>
              </div>
              <span class="shrink-0 rounded-lg bg-gray-100 px-2.5 py-1 text-xs font-bold text-gray-600">
                {{ getCategoryDisplay(item) }}
              </span>
            </div>
            <p
              class="mb-4 line-clamp-2 text-sm font-medium leading-relaxed text-gray-600"
              :title="getModuleDescription(item)"
            >
              {{ getModuleDescription(item) }}
            </p>
            <div class="mt-auto">
              <div class="mb-1.5 flex justify-between text-xs font-bold">
                <span class="text-gray-600">进度：{{ item.done }}/{{ item.total }} 题</span>
                <span
                  :class="
                    item.done === item.total && item.total > 0
                      ? getTheme(index).completeText
                      : getTheme(index).progressText
                  "
                >
                  {{ formatPercent(item.done, item.total) }}
                </span>
              </div>
              <div class="h-2 w-full overflow-hidden rounded-full bg-gray-100">
                <div
                  class="h-full rounded-full"
                  :class="item.done === 0 ? 'bg-gray-300' : getTheme(index).progressTrack"
                  :style="{
                    width: `${Math.max(0, Math.min(100, item.total > 0 ? Math.round((item.done / item.total) * 100) : 0))}%`,
                  }"
                />
              </div>
            </div>
          </div>
          <div class="relative z-10 px-5 pb-5 pt-3 sm:px-6 sm:pb-6">
            <RouterLink
              :to="getPracticeLink(item.id, item.name)"
              class="flex min-h-[44px] w-full items-center justify-center rounded-xl px-4 py-2.5 text-center text-sm font-extrabold transition-colors"
              :class="
                item.done === item.total && item.total > 0
                  ? 'border border-gray-300 bg-white text-gray-700 hover:bg-gray-50'
                  : getTheme(index).buttonClass
              "
            >
              {{ getActionText(item) }}
            </RouterLink>
          </div>
        </article>
      </div>
    </section>

    <!-- 视图二：搜索题目（高级筛选默认收起） -->
    <div v-if="activeView === 'search'" aria-label="搜索题目">
      <!-- 入场动画和背景模糊会创建层叠上下文；筛选区须位于后续卡片之上，避免下拉选项被遮挡。 -->
      <section class="relative z-20 mb-5 rounded-card border border-gray-100 bg-white/90 p-4 shadow-card backdrop-blur-md sm:p-5">
        <form class="flex flex-col gap-3" @submit.prevent="runSearch()">
          <div class="flex flex-col gap-2 sm:flex-row">
            <input
              v-model="keyword"
              type="search"
              placeholder="搜索题干、解析或标签关键词"
              aria-label="题库关键词"
              class="ui-input flex-1"
            />
            <button type="submit" class="ui-btn-primary shrink-0">搜索</button>
          </div>
          <div class="flex flex-wrap items-center justify-between gap-2">
            <button
              type="button"
              class="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl px-2 text-sm font-bold text-gray-700 transition-colors hover:bg-rose-50 hover:text-rose-700"
              :aria-expanded="searchAdvanced"
              aria-controls="practice-advanced-filters"
              @click="searchAdvanced = !searchAdvanced"
            >
              <UserNavIcon name="filter" size="sm" />
              高级筛选
              <span v-if="advancedFilterCount > 0" class="ui-chip bg-rose-50 text-rose-700">
                {{ advancedFilterCount }}
              </span>
              <UserNavIcon
                name="chevronDown"
                size="sm"
                :class="searchAdvanced ? 'rotate-180 transition-transform' : 'transition-transform'"
              />
            </button>
            <button type="button" class="ui-btn-secondary ui-btn-sm" @click="clearFilters">清空条件</button>
          </div>
          <div
            v-if="searchAdvanced"
            id="practice-advanced-filters"
            class="grid grid-cols-1 gap-3 border-t border-dashed border-gray-200 pt-3 sm:grid-cols-3"
          >
            <AppSelect
              v-model="moduleFilter"
              :options="moduleOptions"
              placeholder="全部模块"
              variant="rose"
              aria-label="模块筛选"
            />
            <AppSelect
              v-model="difficulty"
              :options="difficultyOptions"
              placeholder="全部难度"
              variant="rose"
              aria-label="难度筛选"
            />
            <AppSelect
              v-model="pointFilter"
              :options="pointOptions"
              placeholder="全部知识点"
              variant="rose"
              aria-label="知识点筛选"
            />
          </div>
        </form>
      </section>

      <section aria-label="检索结果">
        <p class="mb-3 text-xs font-bold text-gray-600">
          <template v-if="hasFilter">
            共匹配 {{ total }} 道可答题目 · 第 {{ page }} / {{ totalPages }} 页
          </template>
          <template v-else>输入关键词或选择筛选条件后开始检索</template>
        </p>

        <template v-if="hasFilter">
          <AppLoading v-if="resultsLoading" :rows="3" text="正在检索题目…" />
          <AppErrorState
            v-else-if="resultsError"
            :message="resultsError"
            @retry="runSearch(false)"
          />
          <div v-else-if="!results.length" class="ui-empty-box">
            <p class="m-0 text-sm font-extrabold text-gray-700">暂无符合条件的可答题目</p>
            <p class="m-0 mt-1 text-xs font-medium text-gray-600">换个关键词或减少筛选条件试试</p>
          </div>
          <template v-else>
            <div class="space-y-2.5">
              <article v-for="item in results" :key="item.id" class="ui-card-record p-0">
                <button
                  type="button"
                  class="flex min-h-[44px] w-full flex-col items-start rounded-2xl px-3.5 py-3 text-left transition-colors hover:bg-rose-50/50"
                  @click="openResult(item)"
                >
                  <p class="m-0 text-sm font-bold leading-relaxed text-gray-800">{{ item.stem }}</p>
                  <div class="mt-2 flex flex-wrap items-center gap-1.5 text-xs font-bold">
                    <span class="ui-chip bg-gray-100 text-gray-700">{{ item.moduleName || '未知模块' }}</span>
                    <span class="ui-chip bg-violet-50 text-violet-700">{{ item.difficultyText || '难度未知' }}</span>
                    <span class="ui-chip bg-amber-50 text-amber-800">{{ item.typeText || '题型未知' }}</span>
                    <span
                      v-for="point in item.points || []"
                      :key="point.id"
                      class="ui-chip bg-sky-50 text-sky-700"
                    >
                      {{ point.name }}
                    </span>
                    <span v-if="!(item.points?.length) && item.tags?.length" class="text-gray-600">
                      # {{ item.tags.join(' / ') }}
                    </span>
                    <span v-if="item.favorited" class="ui-chip bg-amber-50 text-amber-800">已收藏</span>
                  </div>
                </button>
              </article>
            </div>
            <div class="mt-4 flex items-center justify-between gap-3">
              <button
                type="button"
                class="ui-btn-secondary ui-btn-sm"
                :disabled="!canPrev"
                @click="goResultPage(page - 1)"
              >
                上一页
              </button>
              <span class="text-xs font-bold text-gray-600">第 {{ page }} / {{ totalPages }} 页</span>
              <button
                type="button"
                class="ui-btn-secondary ui-btn-sm"
                :disabled="!canNext"
                @click="goResultPage(page + 1)"
              >
                下一页
              </button>
            </div>
          </template>
        </template>
      </section>
    </div>

    <!-- 视图三：我的收藏 -->
    <section v-if="activeView === 'favorites'" aria-label="我的收藏">
      <div class="mb-4 flex flex-wrap items-end justify-between gap-3">
        <div>
          <h2 class="ui-section-title">我的收藏（{{ practiceStore.favoriteCount }}）</h2>
          <p class="ui-section-sub">收藏的题目可随时继续练习，已下架题目不可开练</p>
        </div>
        <div class="w-48">
          <AppSelect
            v-model="favoriteModuleFilter"
            :options="moduleOptions"
            placeholder="全部模块"
            variant="rose"
            aria-label="按模块筛选收藏"
          />
        </div>
      </div>

      <AppLoading v-if="practiceStore.favoritesLoading" :rows="2" text="正在加载收藏…" />
      <div
        v-else-if="practiceStore.favoritesError"
        class="ui-error-box flex flex-wrap items-center justify-between gap-3"
        role="alert"
      >
        <span>{{ practiceStore.favoritesError }}</span>
        <button type="button" class="ui-btn-secondary ui-btn-sm" @click="loadFavoritesForView">重试</button>
      </div>
      <div v-else-if="!practiceStore.favorites.length" class="ui-empty-box">
        <p class="m-0 text-sm font-extrabold text-gray-700">还没有收藏题目</p>
        <p class="m-0 mt-1 text-xs font-medium text-gray-600">
          在题目详情点「收藏」即可加入，方便之后集中练习
        </p>
        <button type="button" class="ui-btn-primary ui-btn-sm mt-3" @click="selectView('modules')">
          去题库看看
        </button>
      </div>
      <template v-else>
        <div class="space-y-2.5">
          <article
            v-for="item in practiceStore.favorites"
            :key="item.questionId"
            class="ui-card-record flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between"
          >
            <div class="min-w-0">
              <p class="m-0 truncate text-sm font-extrabold text-gray-800">{{ item.stem }}</p>
              <p class="m-0 mt-1 text-xs font-medium text-gray-600">
                {{ item.moduleName || '未知模块' }} · {{ item.difficultyText || '难度未知' }}
                <span v-if="!item.available" class="ml-2 font-bold text-red-700">已下架，不可开练</span>
              </p>
            </div>
            <div class="flex shrink-0 gap-2">
              <button
                type="button"
                class="ui-btn-soft ui-btn-sm"
                :disabled="!item.available"
                @click="openFavorite(item)"
              >
                继续练习
              </button>
              <button
                type="button"
                class="ui-btn-secondary ui-btn-sm"
                @click="removeFavorite(item.questionId)"
              >
                取消收藏
              </button>
            </div>
          </article>
        </div>
        <div v-if="favoriteTotalPages > 1" class="mt-4 flex items-center justify-between gap-3">
          <button
            type="button"
            class="ui-btn-secondary ui-btn-sm"
            :disabled="favoritePage <= 1"
            @click="changeFavoritePage(favoritePage - 1)"
          >
            上一页
          </button>
          <span class="text-xs font-bold text-gray-600">
            第 {{ favoritePage }} / {{ favoriteTotalPages }} 页
          </span>
          <button
            type="button"
            class="ui-btn-secondary ui-btn-sm"
            :disabled="favoritePage >= favoriteTotalPages"
            @click="changeFavoritePage(favoritePage + 1)"
          >
            下一页
          </button>
        </div>
      </template>
    </section>
  </main>
</template>

<style scoped>
.card-bg-overlay,
.card-bar-overlay {
  opacity: 0;
  transition: opacity 0.3s ease;
}

.group:hover .card-bg-overlay,
.group:hover .card-bar-overlay {
  opacity: 1;
}
</style>
