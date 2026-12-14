<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  listPracticeKnowledgePoints,
  listPracticeQuestions,
  type PracticePoint,
  type PracticeQuestionListItem,
} from '@/api/modules/practice'
import AppEmptyState from '@/components/common/AppEmptyState.vue'
import AppErrorState from '@/components/common/AppErrorState.vue'
import AppLoading from '@/components/common/AppLoading.vue'
import AppSelect from '@/components/common/AppSelect.vue'
import { usePracticeStore } from '@/stores/practice'
import { showErrorToast, showSuccessToast } from '@/utils/toast'
import { formatPercent } from '@/utils/format'

type SelectValue = string | number

const practiceStore = usePracticeStore()
const activeCategory = ref<string>('all')

const directionButtons = computed(() => practiceStore.directions)
const activeDirectionCode = ref<string | null>(null)
const categoryButtons = computed(() => practiceStore.categories.filter((c) => c.directionId !== null))

const cardThemes = [
  {
    container: 'from-orange-50/50',
    bar: 'from-orange-400 to-amber-400',
    iconBg: 'bg-orange-50',
    iconColor: 'text-orange-400',
    hoverTitle: 'group-hover:text-orange-500',
    buttonClass:
      'bg-orange-50 text-orange-600 border border-orange-100 hover:bg-orange-100 shadow-sm transform active:scale-95',
    progressTrack: 'bg-gradient-to-r from-orange-400 to-amber-400',
    progressText: 'text-orange-500',
    completeText: 'text-emerald-500',
    completeButton: 'hover:text-orange-500',
  },
  {
    container: 'from-rose-50/50',
    bar: 'from-rose-400 to-pink-400',
    iconBg: 'bg-rose-50',
    iconColor: 'text-rose-400',
    hoverTitle: 'group-hover:text-rose-500',
    buttonClass:
      'bg-rose-50 text-rose-600 border border-rose-100 hover:bg-rose-100 shadow-sm transform active:scale-95',
    progressTrack: 'bg-gradient-to-r from-rose-400 to-pink-400',
    progressText: 'text-rose-500',
    completeText: 'text-emerald-500',
    completeButton: 'hover:text-rose-500',
  },
  {
    container: 'from-emerald-50/50',
    bar: 'from-emerald-400 to-teal-400',
    iconBg: 'bg-emerald-50',
    iconColor: 'text-emerald-400',
    hoverTitle: 'group-hover:text-emerald-500',
    buttonClass:
      'bg-emerald-50 text-emerald-600 border border-emerald-100 hover:bg-emerald-100 shadow-sm transform active:scale-95',
    progressTrack: 'bg-emerald-400',
    progressText: 'text-emerald-500',
    completeText: 'text-emerald-500',
    completeButton: 'hover:text-emerald-500',
  },
  {
    container: 'from-violet-50/50',
    bar: 'from-violet-400 to-indigo-400',
    iconBg: 'bg-violet-50',
    iconColor: 'text-violet-500',
    hoverTitle: 'group-hover:text-violet-500',
    buttonClass:
      'bg-violet-50 text-violet-600 border border-violet-100 hover:bg-violet-100 shadow-sm transform active:scale-95',
    progressTrack: 'bg-gradient-to-r from-violet-400 to-indigo-400',
    progressText: 'text-violet-500',
    completeText: 'text-emerald-500',
    completeButton: 'hover:text-violet-500',
  },
  {
    container: 'from-cyan-50/60',
    bar: 'from-cyan-400 to-sky-400',
    iconBg: 'bg-cyan-50',
    iconColor: 'text-cyan-500',
    hoverTitle: 'group-hover:text-cyan-500',
    buttonClass:
      'bg-cyan-50 text-cyan-600 border border-cyan-100 hover:bg-cyan-100 shadow-sm transform active:scale-95',
    progressTrack: 'bg-gradient-to-r from-cyan-400 to-sky-400',
    progressText: 'text-cyan-500',
    completeText: 'text-emerald-500',
    completeButton: 'hover:text-cyan-500',
  },
]

function isFrontendModule(name: string) {
  return /vue|javascript|前端|react|css|html/i.test(name)
}

function isAlgorithmModule(name: string) {
  return /算法|双指针|树|图|二分|动态规划|滑动窗口/i.test(name)
}

const filteredModules = computed(() => practiceStore.modules)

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
  practiceStore.fetchModules(activeCategory.value)
}

async function onSelectCategory(categoryCode: string) {
  activeCategory.value = categoryCode
  await practiceStore.fetchModules(categoryCode)
}

/** ── 12-B 检索与筛选 ── */
const route = useRoute()
const router = useRouter()
/** B08：筛选条件与页码写回路由，直达链接与浏览器返回能恢复原位置 */
function parseNumberQuery(value: unknown): number | null {
  const text = Array.isArray(value) ? value[0] : value
  if (typeof text !== 'string' || !text.trim()) {
    return null
  }
  const parsed = Number(text)
  return Number.isFinite(parsed) && parsed > 0 ? Math.floor(parsed) : null
}

const keyword = ref((route.query.keyword as string) || '')
const difficulty = ref<SelectValue | null>(parseNumberQuery(route.query.difficulty))
const moduleFilter = ref<SelectValue | null>(parseNumberQuery(route.query.moduleId))
const pointFilter = ref<SelectValue | null>(parseNumberQuery(route.query.pointId))
const page = ref(parseNumberQuery(route.query.page) ?? 1)
const pageSize = ref(10)
const results = ref<PracticeQuestionListItem[]>([])
const total = ref(0)
const resultsLoading = ref(false)
const resultsError = ref('')
const points = ref<PracticePoint[]>([])

const difficultyOptions: { value: SelectValue; label: string }[] = [
  { value: '', label: '全部难度' },
  { value: 1, label: '简单' },
  { value: 2, label: '中等' },
  { value: 3, label: '困难' },
]
const moduleOptions = computed(() => {
  const list: { value: SelectValue; label: string }[] = [{ value: '', label: '全部模块' }]
  for (const item of practiceStore.modules) {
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
    difficulty.value !== null ||
    moduleFilter.value !== null ||
    pointFilter.value !== null,
)
const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize.value)))
const canPrev = computed(() => page.value > 1)
const canNext = computed(() => page.value < totalPages.value)

function toNumber(value: SelectValue | null): number | undefined {
  return typeof value === 'number' ? value : undefined
}

async function fetchPoints() {
  try {
    points.value = await listPracticeKnowledgePoints(toNumber(moduleFilter.value))
  } catch {
    // 知识点字典不可用时只是少一个筛选项，不影响检索
    points.value = []
  }
}

async function runSearch(resetPage = true) {
  if (!hasFilter.value) {
    results.value = []
    total.value = 0
    resultsError.value = ''
    return
  }
  if (resetPage) {
    page.value = 1
  }
  resultsLoading.value = true
  resultsError.value = ''
  try {
    const data = await listPracticeQuestions({
      keyword: keyword.value.trim() || undefined,
      moduleId: toNumber(moduleFilter.value),
      difficulty: toNumber(difficulty.value),
      pointId: toNumber(pointFilter.value),
      page: page.value,
      size: pageSize.value,
    })
    results.value = data.list
    total.value = data.total
    syncRouteQuery()
  } catch (err) {
    results.value = []
    total.value = 0
    resultsError.value = err instanceof Error ? err.message : '题库检索失败'
  } finally {
    resultsLoading.value = false
  }
}

function clearFilters() {
  keyword.value = ''
  difficulty.value = null
  moduleFilter.value = null
  pointFilter.value = null
  results.value = []
  total.value = 0
  resultsError.value = ''
  page.value = 1
  router.replace({ path: '/app/practice' })
}

function listQuery() {
  const query: Record<string, string> = {}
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
  if (showFavorites.value) query.favoritePage = String(favoritePage.value)
  return query
}

function syncRouteQuery() {
  router.replace({ path: '/app/practice', query: listQuery() })
}

function goResultPage(target: number) {
  if (target < 1 || target > totalPages.value) {
    return
  }
  page.value = target
  runSearch(false)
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
      ...listQuery(),
    },
  })
}

/** ── 12-C 我的收藏 ── */
const favoritePage = ref(parseNumberQuery(route.query.favoritePage) ?? 1)
const showFavorites = ref(Boolean(route.query.favoritePage))
const favoritePageSize = 10
const favoriteTotalPages = computed(() =>
  Math.max(1, Math.ceil(practiceStore.favoriteCount / favoritePageSize)),
)

async function toggleFavorites() {
  showFavorites.value = !showFavorites.value
  if (showFavorites.value) {
    favoritePage.value = 1
    await practiceStore.fetchFavorites(favoritePage.value, favoritePageSize, toNumber(moduleFilter.value))
  }
}

async function changeFavoritePage(target: number) {
  if (target < 1 || target > favoriteTotalPages.value) {
    return
  }
  favoritePage.value = target
  await practiceStore.fetchFavorites(favoritePage.value, favoritePageSize, toNumber(moduleFilter.value))
}

async function removeFavorite(questionId: number) {
  try {
    await practiceStore.toggleFavorite(questionId)
    showSuccessToast('已取消收藏', '收藏', 'top-right')
    if (practiceStore.favorites.length === 0 && favoritePage.value > 1) {
      favoritePage.value -= 1
    }
    await practiceStore.fetchFavorites(favoritePage.value, favoritePageSize, toNumber(moduleFilter.value))
    results.value.forEach(item => { if (item.id === questionId) item.favorited = false })
  } catch (err) {
    showErrorToast(err instanceof Error ? err.message : '取消收藏失败', '收藏', 'top-right')
  }
}

function openFavorite(item: { questionId: number; moduleId: number | null; available: boolean }) {
  if (!item.available || !item.moduleId) {
    showErrorToast('该题目已下架，无法继续练习', '无法打开', 'top-right')
    return
  }
  router.push({ path: `/app/practice/${item.moduleId}`, query: { ...listQuery(), questionId: String(item.questionId) } })
}

function goMistakeBook() {
  if (!practiceStore.mistakeEntry.enabled) {
    return
  }
  router.push('/app/mistakes')
}

watch(moduleFilter, () => {
  pointFilter.value = null
  if (showFavorites.value) {
    favoritePage.value = 1
    void practiceStore.fetchFavorites(1, favoritePageSize, toNumber(moduleFilter.value))
  }
  fetchPoints()
})

onMounted(async () => {
  if (showFavorites.value) {
    await practiceStore.fetchFavorites(favoritePage.value, favoritePageSize, toNumber(moduleFilter.value))
    if (!practiceStore.favoritesError && favoritePage.value > favoriteTotalPages.value) {
      await changeFavoritePage(favoriteTotalPages.value)
    }
  }
  await fetchPoints()
  if (hasFilter.value) {
    // 带回参直达时保留页码与全部筛选条件
    await runSearch(false)
  }
  await practiceStore.fetchModules('all')
  if (practiceStore.directions.length > 0) {
    activeDirectionCode.value = practiceStore.directions[0].code
    const dirCats = practiceStore.categories.filter(
      (c) => c.directionId === practiceStore.directions[0].id,
    )
    activeCategory.value = dirCats.length > 0 ? dirCats[0].code : 'all'
    await practiceStore.fetchModules(activeCategory.value)
  }
})
</script>

<template>
  <main class="relative z-10 mx-auto max-w-7xl px-4 py-8 sm:px-6 sm:py-12 lg:px-8">
    <div class="fade-in-up mb-10 flex flex-col items-start justify-between gap-4 sm:flex-row sm:items-center">
      <div>
        <h1 class="mb-2 text-3xl font-extrabold text-gray-900">选择题库模块</h1>
        <p class="font-medium text-gray-400">支持后端 / 前端 / 算法，题型覆盖单选、多选、判断</p>
      </div>
      <div class="flex flex-col gap-2">
        <div v-if="directionButtons.length > 0" class="flex flex-wrap gap-2 rounded-xl border border-gray-100 bg-white p-1.5 shadow-sm">
          <button
            v-for="d in directionButtons"
            :key="d.code"
            type="button"
            class="rounded-lg px-5 py-2 text-sm font-bold transition-colors"
            :class="
              activeDirectionCode === d.code
                ? 'bg-emerald-50 text-emerald-600 shadow-sm'
                : 'bg-transparent text-gray-600 hover:bg-gray-50 hover:text-emerald-500'
            "
            @click="onSelectDirection(d.code)"
          >
            {{ d.name }}
          </button>
        </div>
        <div class="flex flex-wrap gap-2 rounded-xl border border-gray-100 bg-white p-1.5 shadow-sm">
          <button
            v-for="item in categoryButtons"
            :key="item.code"
            type="button"
            class="rounded-lg px-5 py-2 text-sm font-bold transition-colors"
            :class="
              activeCategory === item.code
                ? 'bg-rose-50 text-rose-500 shadow-sm'
                : 'bg-transparent text-gray-600 hover:bg-gray-50 hover:text-rose-500'
            "
            @click="onSelectCategory(item.code)"
          >
            {{ item.name }}
          </button>
        </div>
      </div>
    </div>

    <!-- 12-B：关键词 + 模块 + 难度 + 知识点组合检索 -->
    <section class="fade-in-up mb-6 rounded-2xl border border-white bg-white/85 p-4 shadow-card backdrop-blur-md sm:p-5">
      <form class="flex flex-col gap-3" @submit.prevent="runSearch()">
        <div class="flex flex-col gap-3 sm:flex-row">
          <input
            v-model="keyword"
            type="search"
            placeholder="搜索题干、解析或标签关键词"
            aria-label="题库关键词"
            class="w-full rounded-xl border border-gray-200 px-4 py-2.5 text-sm font-medium text-gray-700 outline-none transition focus:border-emerald-300 focus:ring-2 focus:ring-emerald-100"
          />
          <button
            type="submit"
            class="flex-shrink-0 rounded-xl bg-gradient-to-r from-emerald-400 to-teal-400 px-6 py-2.5 text-sm font-bold text-white shadow-sm transition active:scale-95"
          >
            搜索
          </button>
        </div>
        <div class="grid grid-cols-1 gap-3 sm:grid-cols-3">
          <AppSelect v-model="moduleFilter" :options="moduleOptions" placeholder="全部模块" variant="rose" />
          <AppSelect v-model="difficulty" :options="difficultyOptions" placeholder="全部难度" variant="rose" />
          <AppSelect v-model="pointFilter" :options="pointOptions" placeholder="全部知识点" variant="rose" />
        </div>
        <div class="flex flex-wrap items-center justify-between gap-2">
          <p class="text-xs font-bold text-gray-400">
            <template v-if="hasFilter">共匹配 {{ total }} 道可答题目</template>
            <template v-else>输入关键词或选择筛选条件后开始检索</template>
          </p>
          <div class="flex items-center gap-2">
            <button
              type="button"
              class="rounded-xl border border-gray-200 px-4 py-2 text-xs font-bold text-gray-500 transition hover:bg-gray-50"
              @click="clearFilters"
            >
              清空条件
            </button>
            <button
              type="button"
              class="rounded-xl border border-indigo-100 bg-indigo-50 px-4 py-2 text-xs font-bold text-indigo-600 transition hover:bg-indigo-100"
              @click="toggleFavorites"
            >
              {{ showFavorites ? '收起我的收藏' : '我的收藏' }}
            </button>
          </div>
        </div>
      </form>
    </section>

    <!-- 检索结果：超过 30 条可翻页，返回后条件保留 -->
    <section v-if="hasFilter" class="fade-in-up mb-8 rounded-2xl border border-emerald-100 bg-emerald-50/50 p-4 sm:p-5">
      <AppLoading v-if="resultsLoading" :rows="3" text="正在检索题目…" />
      <AppErrorState
        v-else-if="resultsError"
        :message="resultsError"
        @retry="runSearch(false)"
      />
      <div v-else-if="!results.length" class="py-6 text-center text-sm font-bold text-gray-500">
        暂无符合条件的可答题目，换个关键词或减少筛选条件试试
      </div>
      <div v-else class="space-y-2">
        <article
          v-for="item in results"
          :key="item.id"
          class="rounded-xl border border-white bg-white/95 p-3 transition hover:border-emerald-200"
        >
          <button type="button" class="w-full text-left" @click="openResult(item)">
            <p class="text-sm font-bold leading-relaxed text-gray-700">{{ item.stem }}</p>
            <div class="mt-2 flex flex-wrap items-center gap-2 text-xs font-bold">
              <span class="rounded-lg bg-gray-100 px-2 py-0.5 text-gray-500">{{ item.moduleName || '未知模块' }}</span>
              <span class="rounded-lg bg-violet-50 px-2 py-0.5 text-violet-500">{{ item.difficultyText || '难度未知' }}</span>
              <span class="rounded-lg bg-orange-50 px-2 py-0.5 text-orange-500">{{ item.typeText || '题型未知' }}</span>
              <span
                v-for="point in item.points"
                :key="point.id"
                class="rounded-lg bg-indigo-50 px-2 py-0.5 text-indigo-600"
              >
                {{ point.name }}
              </span>
              <span v-if="!item.points.length && item.tags.length" class="text-gray-400">
                # {{ item.tags.join(' / ') }}
              </span>
              <span v-if="item.favorited" class="rounded-lg bg-amber-50 px-2 py-0.5 text-amber-600">已收藏</span>
            </div>
          </button>
        </article>
        <div class="flex items-center justify-between pt-2">
          <button
            type="button"
            class="rounded-xl border border-gray-200 bg-white px-4 py-2 text-xs font-bold text-gray-600 transition disabled:opacity-40"
            :disabled="!canPrev"
            @click="goResultPage(page - 1)"
          >
            上一页
          </button>
          <span class="text-xs font-bold text-gray-500">第 {{ page }} / {{ totalPages }} 页</span>
          <button
            type="button"
            class="rounded-xl border border-gray-200 bg-white px-4 py-2 text-xs font-bold text-gray-600 transition disabled:opacity-40"
            :disabled="!canNext"
            @click="goResultPage(page + 1)"
          >
            下一页
          </button>
        </div>
      </div>
    </section>

    <!-- 12-C 我的收藏 -->
    <section v-if="showFavorites" class="fade-in-up mb-8 rounded-2xl border border-indigo-100 bg-indigo-50/40 p-4 sm:p-5">
      <div class="mb-3 flex items-center justify-between">
        <p class="text-sm font-extrabold text-indigo-700">我的收藏（{{ practiceStore.favoriteCount }}）</p>
        <button
          type="button"
          class="text-xs font-bold text-indigo-500 hover:text-indigo-600"
          @click="showFavorites = false"
        >
          收起
        </button>
      </div>
      <AppLoading v-if="practiceStore.favoritesLoading" :rows="2" text="正在加载收藏…" />
      <p v-else-if="practiceStore.favoritesError" class="py-3 text-center text-xs font-bold text-rose-500">
        {{ practiceStore.favoritesError }}
      </p>
      <p v-else-if="!practiceStore.favorites.length" class="py-4 text-center text-xs font-bold text-gray-500">
        还没有收藏题目，在题目详情点“收藏”即可加入
      </p>
      <div v-else class="space-y-2">
        <article
          v-for="item in practiceStore.favorites"
          :key="item.questionId"
          class="flex flex-col gap-2 rounded-xl border border-white bg-white/95 p-3 sm:flex-row sm:items-center sm:justify-between"
        >
          <div class="min-w-0">
            <p class="truncate text-sm font-bold text-gray-700">{{ item.stem }}</p>
            <p class="mt-1 text-xs font-bold text-gray-400">
              {{ item.moduleName || '未知模块' }} · {{ item.difficultyText || '难度未知' }}
              <span v-if="!item.available" class="ml-2 text-rose-500">已下架，不可开练</span>
            </p>
          </div>
          <div class="flex flex-shrink-0 gap-2">
            <button
              type="button"
              class="rounded-xl border border-indigo-100 bg-indigo-50 px-3 py-1.5 text-xs font-bold text-indigo-600 transition disabled:opacity-40"
              :disabled="!item.available"
              @click="openFavorite(item)"
            >
              继续练习
            </button>
            <button
              type="button"
              class="rounded-xl border border-gray-200 px-3 py-1.5 text-xs font-bold text-gray-500 transition hover:bg-gray-50"
              @click="removeFavorite(item.questionId)"
            >
              取消收藏
            </button>
          </div>
        </article>
        <div v-if="favoriteTotalPages > 1" class="flex items-center justify-between pt-1">
          <button
            type="button"
            class="text-xs font-bold text-indigo-600 disabled:opacity-40"
            :disabled="favoritePage <= 1"
            @click="changeFavoritePage(favoritePage - 1)"
          >
            上一页
          </button>
          <span class="text-xs font-bold text-gray-500">第 {{ favoritePage }} / {{ favoriteTotalPages }} 页</span>
          <button
            type="button"
            class="text-xs font-bold text-indigo-600 disabled:opacity-40"
            :disabled="favoritePage >= favoriteTotalPages"
            @click="changeFavoritePage(favoritePage + 1)"
          >
            下一页
          </button>
        </div>
      </div>
    </section>

    <div class="fade-in-up delay-100 mb-8 rounded-2xl border border-orange-100 bg-white p-4 shadow-card sm:p-5">
      <div class="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div>
          <p class="mb-1 text-sm font-extrabold text-gray-700">智能练习能力</p>
          <p class="text-xs font-medium text-gray-500 sm:text-sm">
            答题后即时展示解析与知识点标签，答错自动加入错题本并支持专项重练。
          </p>
        </div>
        <button
          type="button"
          class="inline-flex items-center justify-center rounded-xl border border-orange-100 px-4 py-2.5 text-sm font-bold transition-colors"
          :class="
            practiceStore.mistakeEntry.enabled
              ? 'bg-orange-50 text-orange-600 hover:bg-orange-100'
              : 'cursor-not-allowed border-gray-100 bg-gray-100 text-gray-400'
          "
          :disabled="!practiceStore.mistakeEntry.enabled"
          :title="practiceStore.mistakeEntry.enabled ? '进入错题本' : '答错的题会自动进入错题本，当前还没有错题'"
          @click="goMistakeBook"
        >
          {{ practiceStore.mistakeEntry.buttonText }}<template v-if="practiceStore.mistakeEntry.enabled">（{{ practiceStore.mistakeEntry.mistakeCount }}）</template>
        </button>
      </div>
    </div>

    <AppLoading v-if="practiceStore.loading" :rows="4" />
    <AppErrorState v-else-if="practiceStore.error" :message="practiceStore.error" @retry="practiceStore.fetchModules" />
    <AppEmptyState v-else-if="filteredModules.length === 0" message="暂无可练习模块" />

    <div v-else class="grid grid-cols-1 gap-6 sm:gap-8 md:grid-cols-2 lg:grid-cols-3">
      <article
        v-for="(item, index) in filteredModules"
        :key="item.id"
        class="hover-card fade-in-up group relative flex flex-col overflow-hidden rounded-3xl border border-gray-50 bg-white shadow-card"
        :class="index === 0 ? 'delay-100' : index === 1 ? 'delay-200' : 'delay-300'"
      >
        <div
          class="card-bg-overlay absolute inset-0 bg-gradient-to-br to-transparent"
          :class="getTheme(index).container"
        />
        <div class="relative h-2 overflow-hidden bg-gray-200">
          <div class="card-bar-overlay absolute inset-0 bg-gradient-to-r" :class="getTheme(index).bar" />
        </div>
        <div class="relative z-10 flex-grow p-6 sm:p-8">
          <div class="mb-4 flex items-start justify-between">
            <div class="flex items-center gap-3">
              <div
                class="icon-hover-target flex h-12 w-12 flex-shrink-0 items-center justify-center rounded-2xl transition-transform"
                :class="[getTheme(index).iconBg, getTheme(index).iconColor]"
              >
                <svg class="h-6 w-6" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                  <path
                    stroke-linecap="round"
                    stroke-linejoin="round"
                    stroke-width="2"
                    :d="getIconPath(item.name)"
                  />
                </svg>
              </div>
              <h3
                class="text-xl font-extrabold text-gray-900 transition-colors"
                :class="getTheme(index).hoverTitle"
              >
                {{ item.name }}
              </h3>
            </div>
            <span class="inline-flex items-center rounded-lg bg-gray-100 px-3 py-1 text-xs font-bold text-gray-500">
              {{ getCategoryDisplay(item) }}
            </span>
          </div>
          <p class="mb-8 text-sm font-medium leading-relaxed text-gray-400">
            {{ getModuleDescription(item) }}
          </p>
          <div class="mb-2 mt-auto">
            <div class="mb-2 flex justify-between text-sm font-bold">
              <span class="text-gray-500">进度: {{ item.done }}/{{ item.total }} 题</span>
              <span :class="item.done === item.total && item.total > 0 ? getTheme(index).completeText : getTheme(index).progressText">
                {{ formatPercent(item.done, item.total) }}
              </span>
            </div>
            <div class="h-2.5 w-full overflow-hidden rounded-full bg-gray-100">
              <div
                class="relative h-full rounded-full"
                :class="item.done === 0 ? 'bg-gray-300' : getTheme(index).progressTrack"
                :style="{ width: `${Math.max(0, Math.min(100, item.total > 0 ? Math.round((item.done / item.total) * 100) : 0))}%` }"
              >
                <div v-if="item.done > 0" class="absolute inset-0 animate-[shimmer_2s_infinite] bg-white/20" />
              </div>
            </div>
          </div>
        </div>
        <div class="relative z-10 px-6 pb-6 pt-2 sm:px-8 sm:pb-8">
          <RouterLink
            :to="getPracticeLink(item.id, item.name)"
            class="block w-full rounded-xl py-3.5 text-center text-sm font-bold transition-all"
            :class="
              item.done === item.total && item.total > 0
                ? `bg-white border border-gray-200 text-gray-600 ${getTheme(index).completeButton}`
                : getTheme(index).buttonClass
            "
          >
            {{ getActionText(item) }}
          </RouterLink>
        </div>
      </article>
    </div>
  </main>
</template>

<style scoped>
.hover-card {
  transition: all 0.3s cubic-bezier(0.4, 0, 0.2, 1);
}

.hover-card:hover {
  transform: translateY(-4px);
  border-color: transparent;
  box-shadow: 0 12px 24px -8px rgba(0, 0, 0, 0.08);
}

.card-bg-overlay,
.card-bar-overlay {
  opacity: 0;
  transition: opacity 0.3s ease;
}

.hover-card:hover .card-bg-overlay,
.hover-card:hover .card-bar-overlay {
  opacity: 1;
}

.hover-card:hover .icon-hover-target {
  transform: scale(1.1);
}
</style>
