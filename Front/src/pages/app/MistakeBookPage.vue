<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showErrorToast, showSuccessToast } from '@/utils/toast'
import AppSelect from '@/components/common/AppSelect.vue'
import AppLoading from '@/components/common/AppLoading.vue'
import AppModal from '@/components/common/AppModal.vue'
import ConfirmModal from '@/components/common/ConfirmModal.vue'
import UserNavIcon from '@/components/layout/UserNavIcon.vue'
import {
  getMistakeDetail,
  getMistakeStats,
  listMistakes,
  randomMistakes,
  removeMistake,
  updateMistakeStudy,
  type MistakeDetail,
  type MistakeItem,
  type MistakeMastery,
  type MistakeStudyReasonCode,
} from '@/api/modules/mistakes'

/**
 * 错题本（M03；UIX-01 A05）。
 *
 * 每张错题卡只有一个主操作「复习这道题」，查看解析 / 学习档案 / 移除收进「更多」菜单，
 * 移除仍走二次确认；掌握状态与重点/非重点改为明确的分段筛选，排序与模块筛选保留。
 * 统计读取失败显示「— + 重试提示」，不伪装为 0 天 / 0 题；列表与重练不受统计失败影响。
 */
type SelectValue = string | number

const retryCountOptions: { value: SelectValue; label: string }[] = [
  { value: 3, label: '3 题' },
  { value: 5, label: '5 题' },
  { value: 10, label: '10 题' },
  { value: 20, label: '20 题' },
]
const retryCount = ref<SelectValue>(10)

const sortBy = ref<SelectValue>('')
const sortOptions: { value: SelectValue; label: string }[] = [
  { value: '', label: '最近错题' },
  { value: 'module', label: '按模块' },
  { value: 'difficulty_desc', label: '难度高→低' },
  { value: 'difficulty_asc', label: '难度低→高' },
]

/** 12-D 学习档案筛选：掌握状态与重点标记用分段按钮，值对应接口 mastery/starred */
const masteryFilter = ref<MistakeMastery | null>(null)
const starredFilter = ref<0 | 1 | null>(null)
const masteryFilters: { value: MistakeMastery | null; label: string }[] = [
  { value: null, label: '全部掌握状态' },
  { value: 0, label: '未掌握' },
  { value: 1, label: '复习中' },
  { value: 2, label: '已掌握' },
]
const starredFilters: { value: 0 | 1 | null; label: string }[] = [
  { value: null, label: '全部标记' },
  { value: 1, label: '仅重点' },
  { value: 0, label: '非重点' },
]
const reasonOptions: { code: MistakeStudyReasonCode; name: string }[] = [
  { code: 'KNOWLEDGE_GAP', name: '知识盲区' },
  { code: 'UNDERSTANDING', name: '理解偏差' },
  { code: 'MEMORY', name: '记忆错误' },
  { code: 'CARELESS', name: '审题粗心' },
  { code: 'OTHER', name: '其他' },
]

/** 12-D 学习档案编辑面板 */
const studyOpen = ref(false)
const studySaving = ref(false)
const studyError = ref('')
const studyTarget = ref<MistakeItem | null>(null)
const studyReason = ref<MistakeStudyReasonCode | ''>('')
const studyNote = ref('')
const studyStarred = ref(false)
const studyMastery = ref<MistakeMastery>(0)

const router = useRouter()
const page = ref(1)
// P-10：原先 pageSize=4 且页码全量渲染，40 道错题就是 10 个页码按钮
const pageSize = ref(6)
const selectedModuleId = ref<SelectValue | null>(null)
const loading = ref(false)
const retryLoading = ref(false)
const error = ref('')
const parseOpen = ref(false)
const parseLoading = ref(false)
const parseError = ref('')
const resolvedToday = ref(0)
const weeklyResolved = ref(0)
const consecutiveReviewDays = ref(0)
const totalMistakesInStats = ref(0)
const statsLoading = ref(true)
const statsError = ref(false)
const parseTarget = ref<MistakeItem | null>(null)
const parseDetail = ref<MistakeDetail | null>(null)
const mistakes = ref<MistakeItem[]>([])
const total = ref(0)

// P-09：移除错题是破坏性操作，先二次确认
const removeTarget = ref<MistakeItem | null>(null)
const removeLoading = ref(false)
const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize.value)))
const pagedMistakes = computed(() => mistakes.value)
const canPrev = computed(() => page.value > 1)
const canNext = computed(() => page.value < totalPages.value)
const empty = computed(() => total.value === 0)
const hasActiveFilter = computed(
  () => masteryFilter.value !== null || starredFilter.value !== null || typeof filterModuleId.value === 'number',
)

/* ── 卡片「更多」菜单 ── */
const openMenuId = ref<number | null>(null)

function toggleMenu(questionId: number) {
  openMenuId.value = openMenuId.value === questionId ? null : questionId
}

function closeMenu() {
  openMenuId.value = null
}

function onDocumentPointerDown(event: Event) {
  if (openMenuId.value === null) return
  const target = event.target as HTMLElement | null
  if (target?.closest('[data-mistake-menu]')) return
  openMenuId.value = null
}

function onDocumentKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') {
    openMenuId.value = null
  }
}

/** P-10：页码折叠为「首页 / … / 当前 ±1 / … / 末页」，最多 7 个按钮 */
type PageItem = { type: 'page'; num: number } | { type: 'ellipsis'; key: string }
const visiblePages = computed<PageItem[]>(() => {
  const last = totalPages.value
  const current = page.value
  const items: PageItem[] = []
  if (last <= 7) {
    for (let i = 1; i <= last; i += 1) items.push({ type: 'page', num: i })
    return items
  }
  items.push({ type: 'page', num: 1 })
  const start = Math.max(2, current - 1)
  const end = Math.min(last - 1, current + 1)
  if (start > 2) items.push({ type: 'ellipsis', key: 'left' })
  for (let i = start; i <= end; i += 1) items.push({ type: 'page', num: i })
  if (end < last - 1) items.push({ type: 'ellipsis', key: 'right' })
  items.push({ type: 'page', num: last })
  return items
})

function goPage(target: number) {
  if (target === page.value) return
  page.value = target
  void fetchMistakes()
}
const moduleOptions = computed(() => {
  const map = new Map<number, string>()
  for (const item of mistakes.value) {
    map.set(item.moduleId, item.moduleName)
  }
  const list: { value: SelectValue; label: string }[] = [{ value: '', label: '全部模块' }]
  for (const [value, label] of map.entries()) {
    list.push({ value, label })
  }
  return list
})
const filterModuleId = computed<number | undefined>(() => {
  return typeof selectedModuleId.value === 'number' ? selectedModuleId.value : undefined
})
const masteryFilterValue = computed<MistakeMastery | undefined>(() => {
  return masteryFilter.value === null ? undefined : masteryFilter.value
})
const starredFilterValue = computed<0 | 1 | undefined>(() => {
  return starredFilter.value === null ? undefined : starredFilter.value
})

function setMasteryFilter(value: MistakeMastery | null) {
  if (masteryFilter.value === value) return
  masteryFilter.value = value
  page.value = 1
  closeMenu()
  void fetchMistakes()
}

function setStarredFilter(value: 0 | 1 | null) {
  if (starredFilter.value === value) return
  starredFilter.value = value
  page.value = 1
  closeMenu()
  void fetchMistakes()
}

function applyFilterChange() {
  page.value = 1
  closeMenu()
  void fetchMistakes()
}

function clearFilters() {
  masteryFilter.value = null
  starredFilter.value = null
  selectedModuleId.value = null
  page.value = 1
  closeMenu()
  void fetchMistakes()
}

async function fetchMistakes() {
  loading.value = true
  error.value = ''
  try {
    const data = await listMistakes(page.value, pageSize.value, {
      moduleId: filterModuleId.value,
      sortBy: sortBy.value ? String(sortBy.value) : undefined,
      mastery: masteryFilterValue.value,
      starred: starredFilterValue.value,
    })
    mistakes.value = data.list
    total.value = data.total
    page.value = data.page
  } catch (err) {
    error.value = err instanceof Error ? err.message : '获取错题列表失败'
  } finally {
    loading.value = false
  }
}

async function openParseModal(item: MistakeItem) {
  parseTarget.value = item
  parseDetail.value = null
  parseError.value = ''
  parseLoading.value = true
  parseOpen.value = true
  try {
    parseDetail.value = await getMistakeDetail(item.questionId)
  } catch (err) {
    parseError.value = err instanceof Error ? err.message : '获取错题详情失败'
  } finally {
    parseLoading.value = false
  }
}

function closeParseModal() {
  parseOpen.value = false
  parseDetail.value = null
  parseError.value = ''
  parseLoading.value = false
}

function askRemove(item: MistakeItem) {
  removeTarget.value = item
}

function closeRemoveConfirm() {
  if (removeLoading.value) return
  removeTarget.value = null
}

async function executeRemove() {
  const target = removeTarget.value
  if (!target?.questionId) return
  removeLoading.value = true
  try {
    const data = await removeMistake(target.questionId)
    // P-11：操作反馈走 toast，不再在列表末尾单独留一行文字
    showSuccessToast(data.removed ? '已从错题本移除该题' : '该题已不在错题本中', '移除完成', 'top-right')
    if (mistakes.value.length === 1 && page.value > 1) {
      page.value -= 1
    }
    removeTarget.value = null
    await fetchMistakes()
  } catch (err) {
    showErrorToast(err instanceof Error ? err.message : '移除失败，请稍后重试', '移除失败', 'top-right')
  } finally {
    removeLoading.value = false
  }
}

function masteryText(mastery?: number) {
  if (mastery === 2) {
    return '已掌握'
  }
  if (mastery === 1) {
    return '复习中'
  }
  return '未掌握'
}

function masteryClass(mastery?: number) {
  if (mastery === 2) {
    return 'border-emerald-200 bg-emerald-50 text-emerald-700'
  }
  if (mastery === 1) {
    return 'border-amber-200 bg-amber-50 text-amber-800'
  }
  return 'border-gray-200 bg-gray-50 text-gray-700'
}

function reasonText(code?: string | null) {
  return reasonOptions.find((item) => item.code === code)?.name ?? ''
}

/** 打开学习档案编辑面板，可跳过填写 */
function openStudy(item: MistakeItem) {
  studyTarget.value = item
  studyReason.value = (item.reasonCode as MistakeStudyReasonCode | null) ?? ''
  studyNote.value = item.note ?? ''
  studyStarred.value = Boolean(item.starred)
  studyMastery.value = (item.mastery ?? 0) as MistakeMastery
  studyError.value = ''
  studyOpen.value = true
}

function closeStudy() {
  if (studySaving.value) {
    return
  }
  studyOpen.value = false
  studyTarget.value = null
}

async function saveStudy() {
  const target = studyTarget.value
  if (!target) {
    return
  }
  studySaving.value = true
  studyError.value = ''
  try {
    const data = await updateMistakeStudy(target.questionId, {
      reasonCode: studyReason.value === (target.reasonCode ?? '') ? undefined : studyReason.value,
      note: studyNote.value === (target.note ?? '') ? undefined : studyNote.value,
      starred: studyStarred.value === Boolean(target.starred) ? undefined : studyStarred.value ? 1 : 0,
      mastery: studyMastery.value === (target.mastery ?? 0) ? undefined : studyMastery.value,
    })
    const index = mistakes.value.findIndex((item) => item.questionId === target.questionId)
    if (index >= 0) {
      const next = [...mistakes.value]
      next[index] = {
        ...next[index],
        reasonCode: data.reasonCode ?? null,
        note: data.note ?? null,
        starred: data.starred,
        mastery: data.mastery,
      }
      mistakes.value = next
    }
    showSuccessToast('学习档案已保存，移出错题本后笔记仍会保留', '已保存', 'top-right')
    studyOpen.value = false
    studyTarget.value = null
  } catch (err) {
    studyError.value = err instanceof Error ? err.message : '保存失败，请稍后重试'
  } finally {
    studySaving.value = false
  }
}

/** 卡片主操作：进入错题队列重练当前题 */
function goRetry(item: MistakeItem) {
  closeMenu()
  router.push({
    path: `/app/practice/${item.moduleId}`,
    query: {
      mode: 'mistake',
      index: '0',
      questionIds: String(item.questionId),
    },
  })
}

function handleParseFromMenu(item: MistakeItem) {
  closeMenu()
  void openParseModal(item)
}

function handleStudyFromMenu(item: MistakeItem) {
  closeMenu()
  openStudy(item)
}

function handleRemoveFromMenu(item: MistakeItem) {
  closeMenu()
  askRemove(item)
}

function goPractice() {
  router.push('/app/practice')
}

async function startRetry() {
  if (retryLoading.value || loading.value) {
    return
  }
  retryLoading.value = true
  try {
    const data = await randomMistakes({
      count: typeof retryCount.value === 'number' ? retryCount.value : 10,
      moduleId: filterModuleId.value,
    })
    if (!data.questionIds.length) {
      showErrorToast('当前没有可重练的错题，先去题库练几道吧', '暂无错题', 'top-right')
      return
    }
    const firstQuestionId = data.questionIds[0]
    const match = mistakes.value.find((item) => item.questionId === firstQuestionId)
    const moduleId = match?.moduleId ?? (await getMistakeDetail(firstQuestionId)).moduleId
    router.push({
      path: `/app/practice/${moduleId}`,
      query: {
        mode: 'mistake',
        index: '0',
        questionIds: data.questionIds.join(','),
      },
    })
  } catch (err) {
    showErrorToast(err instanceof Error ? err.message : '随机抽题失败，请稍后重试', '随机抽题失败', 'top-right')
  } finally {
    retryLoading.value = false
  }
}

function prevPage() {
  if (canPrev.value) {
    page.value -= 1
    void fetchMistakes()
  }
}

function nextPage() {
  if (canNext.value) {
    page.value += 1
    void fetchMistakes()
  }
}

function getTypeLabel(type: number) {
  if (type === 2) {
    return '多选题'
  }
  if (type === 3) {
    return '判断题'
  }
  return '单选题'
}

function getTypeClass(type: number) {
  if (type === 2) {
    return 'border-orange-200 bg-orange-50 text-orange-800'
  }
  if (type === 3) {
    return 'border-emerald-200 bg-emerald-50 text-emerald-700'
  }
  return 'border-rose-200 bg-rose-50 text-rose-700'
}

function formatAnswers(answers: string[]) {
  if (!answers.length) {
    return '暂无'
  }
  return answers.join('、')
}

const parseExplanations = computed(() => {
  return parseDetail.value?.explanations?.length ? parseDetail.value.explanations : ['暂无解析']
})

const parseTags = computed(() => {
  return parseDetail.value?.tags?.length ? parseDetail.value.tags : []
})

const weeklyRate = computed(() => {
  const denominator = weeklyResolved.value + totalMistakesInStats.value
  if (denominator === 0) {
    return '暂无重练记录'
  }
  const rate = Math.min(100, Math.round((weeklyResolved.value / denominator) * 100))
  return `${rate}%`
})

function getDifficultyText(difficulty: number) {
  if (difficulty === 3) {
    return '困难'
  }
  if (difficulty === 2) {
    return '中等'
  }
  return '简单'
}

function formatTime(value?: string) {
  if (!value) {
    return '暂无记录'
  }
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    return value
  }
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')} ${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
}

async function fetchStats() {
  statsLoading.value = true
  try {
    const stats = await getMistakeStats()
    resolvedToday.value = stats.todayResolved
    consecutiveReviewDays.value = stats.consecutiveReviewDays
    weeklyResolved.value = stats.weeklyResolved
    totalMistakesInStats.value = stats.totalMistakes
    statsError.value = false
  } catch {
    // 统计失败不伪装成 0：保留「—」与失败提示，列表与重练不受影响
    statsError.value = true
  } finally {
    statsLoading.value = false
  }
}

onMounted(() => {
  document.addEventListener('pointerdown', onDocumentPointerDown)
  document.addEventListener('keydown', onDocumentKeydown)
  void fetchMistakes()
  void fetchStats()
})

onUnmounted(() => {
  document.removeEventListener('pointerdown', onDocumentPointerDown)
  document.removeEventListener('keydown', onDocumentKeydown)
})
</script>

<template>
  <main class="ui-page">
    <!-- 页头：重练入口 + 题量选择 -->
    <div class="ui-page-head">
      <div>
        <h1 class="ui-page-title">错题本</h1>
        <p class="ui-page-sub">
          共
          <span class="mx-1 rounded-lg bg-rose-50 px-2 py-0.5 font-extrabold text-rose-700">{{ total }}</span>
          道错题待复习 · 每张卡片主操作是「复习这道题」，解析、档案与移除收在「更多」里
        </p>
      </div>
      <div class="flex flex-wrap items-center gap-2">
        <div class="w-28">
          <AppSelect
            v-model="retryCount"
            :options="retryCountOptions"
            variant="rose"
            aria-label="重练题量"
          />
        </div>
        <button
          type="button"
          class="ui-btn-primary"
          :disabled="retryLoading || loading"
          @click="startRetry"
        >
          <UserNavIcon name="play" size="sm" />
          {{ retryLoading ? '抽题中…' : '开始错题重练' }}
        </button>
      </div>
    </div>

    <!-- 统计卡：读取失败显示「—」与重试，不显示为 0 -->
    <section class="mb-4 grid grid-cols-1 gap-3 sm:grid-cols-3" aria-label="错题统计">
      <div class="ui-card-stat">
        <p class="m-0 text-xs font-bold text-gray-600">本周重练完成率</p>
        <div v-if="statsLoading" class="ui-skeleton mt-2 h-7 w-20" aria-hidden="true"></div>
        <p v-else class="m-0 mt-1 text-2xl font-extrabold text-rose-700">{{ statsError ? '—' : weeklyRate }}</p>
      </div>
      <div class="ui-card-stat">
        <p class="m-0 text-xs font-bold text-gray-600">连续复习天数</p>
        <div v-if="statsLoading" class="ui-skeleton mt-2 h-7 w-16" aria-hidden="true"></div>
        <p v-else class="m-0 mt-1 text-2xl font-extrabold text-emerald-700">
          {{ statsError ? '—' : `${consecutiveReviewDays} 天` }}
        </p>
      </div>
      <div class="ui-card-stat">
        <p class="m-0 text-xs font-bold text-gray-600">今日已解决错题</p>
        <div v-if="statsLoading" class="ui-skeleton mt-2 h-7 w-16" aria-hidden="true"></div>
        <p v-else class="m-0 mt-1 text-2xl font-extrabold text-orange-700">
          {{ statsError ? '—' : `${resolvedToday} 题` }}
        </p>
      </div>
    </section>
    <div
      v-if="statsError && !statsLoading"
      class="mb-4 flex flex-wrap items-center justify-between gap-2 rounded-2xl border border-amber-200 bg-amber-50 px-4 py-3 text-xs font-bold text-amber-800"
      role="alert"
    >
      <span>错题统计读取失败，数值暂以「—」显示，不影响错题列表与重练。</span>
      <button type="button" class="inline-flex min-h-[36px] items-center rounded-lg px-2 font-extrabold underline underline-offset-2 hover:text-amber-900" @click="fetchStats">
        重试
      </button>
    </div>

    <!-- 筛选：掌握状态 / 重点标签为明确分段按钮，排序与模块保留下拉 -->
    <div class="mb-4 flex flex-wrap items-center gap-2">
      <div
        class="inline-flex flex-wrap gap-0.5 rounded-xl border border-gray-200 bg-white p-1 shadow-card"
        role="group"
        aria-label="掌握状态筛选"
      >
        <button
          v-for="opt in masteryFilters"
          :key="String(opt.value)"
          type="button"
          class="inline-flex min-h-[40px] items-center rounded-lg px-3 py-1.5 text-xs font-bold transition-colors"
          :class="
            masteryFilter === opt.value
              ? 'bg-rose-50 font-extrabold text-rose-700'
              : 'text-gray-600 hover:bg-rose-50/60 hover:text-rose-700'
          "
          :aria-pressed="masteryFilter === opt.value"
          @click="setMasteryFilter(opt.value)"
        >
          {{ opt.label }}
        </button>
      </div>
      <div
        class="inline-flex flex-wrap gap-0.5 rounded-xl border border-gray-200 bg-white p-1 shadow-card"
        role="group"
        aria-label="重点标记筛选"
      >
        <button
          v-for="opt in starredFilters"
          :key="String(opt.value)"
          type="button"
          class="inline-flex min-h-[40px] items-center rounded-lg px-3 py-1.5 text-xs font-bold transition-colors"
          :class="
            starredFilter === opt.value
              ? 'bg-amber-50 font-extrabold text-amber-800'
              : 'text-gray-600 hover:bg-amber-50/60 hover:text-amber-800'
          "
          :aria-pressed="starredFilter === opt.value"
          @click="setStarredFilter(opt.value)"
        >
          {{ opt.label }}
        </button>
      </div>
      <div class="ml-auto flex flex-wrap items-center gap-2">
        <div class="w-36">
          <AppSelect
            v-model="sortBy"
            :options="sortOptions"
            placeholder="最近错题"
            variant="rose"
            aria-label="错题排序"
            @change="applyFilterChange"
          />
        </div>
        <div class="w-40">
          <AppSelect
            v-model="selectedModuleId"
            :options="moduleOptions"
            placeholder="全部模块"
            variant="rose"
            aria-label="按模块筛选错题"
            @change="applyFilterChange"
          />
        </div>
      </div>
    </div>

    <!-- 列表错误 -->
    <div
      v-if="error"
      class="mb-4 flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-red-200 bg-red-50 p-4 text-sm font-bold text-red-700"
      role="alert"
    >
      <span>{{ error }}</span>
      <button type="button" class="ui-btn-secondary ui-btn-sm" @click="fetchMistakes">重试</button>
    </div>

    <AppLoading v-if="loading" :rows="3" text="正在加载错题列表…" />

    <template v-else-if="!error">
      <div v-if="pagedMistakes.length" class="space-y-3">
        <article
          v-for="item in pagedMistakes"
          :key="item.questionId"
          class="rounded-card border border-gray-100 bg-white p-4 shadow-card transition-shadow hover:shadow-raised sm:p-5"
        >
          <div class="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
            <div class="min-w-0 flex-1">
              <div class="mb-2 flex flex-wrap items-center gap-1.5">
                <span class="ui-chip border" :class="getTypeClass(item.type)">{{ getTypeLabel(item.type) }}</span>
                <span class="ui-chip bg-gray-100 text-gray-700">{{ item.moduleName }}</span>
                <span class="ui-chip bg-violet-50 text-violet-700">{{ getDifficultyText(item.difficulty) }}</span>
                <span class="ui-chip border" :class="masteryClass(item.mastery)">{{ masteryText(item.mastery) }}</span>
                <span v-if="item.starred" class="ui-chip border border-amber-200 bg-amber-50 text-amber-800">★ 重点</span>
                <span v-if="reasonText(item.reasonCode)" class="ui-chip bg-sky-50 text-sky-700">
                  {{ reasonText(item.reasonCode) }}
                </span>
              </div>
              <h3 class="m-0 mb-2 line-clamp-2 text-base font-extrabold leading-relaxed text-gray-900">
                {{ item.stem }}
              </h3>
              <p class="m-0 flex items-center gap-1.5 text-xs font-bold text-gray-600">
                <UserNavIcon name="clock" size="sm" />
                最近错题：{{ formatTime(item.lastWrongAt) }}
              </p>
              <div class="mt-2 flex flex-wrap items-center gap-1.5">
                <span v-for="point in item.points || []" :key="point" class="ui-chip bg-violet-50 text-violet-700">
                  {{ point }}
                </span>
              </div>
              <p v-if="item.note" class="m-0 mt-2 line-clamp-2 text-xs font-medium text-gray-600">
                笔记：{{ item.note }}
              </p>
            </div>

            <!-- 主操作 + 更多（解析 / 档案 / 移除确认） -->
            <div class="flex w-full shrink-0 flex-wrap items-center gap-2 sm:w-auto sm:flex-nowrap">
              <button type="button" class="ui-btn-primary ui-btn-sm flex-1 sm:flex-none" @click="goRetry(item)">
                复习这道题
              </button>
              <div class="relative" data-mistake-menu>
                <button
                  type="button"
                  class="ui-btn-secondary ui-btn-sm"
                  aria-haspopup="menu"
                  :aria-expanded="openMenuId === item.questionId"
                  :aria-label="`更多操作：${getTypeLabel(item.type)} · ${item.moduleName}`"
                  @click="toggleMenu(item.questionId)"
                >
                  <UserNavIcon name="more" size="sm" />
                  更多
                </button>
                <div
                  v-if="openMenuId === item.questionId"
                  class="ui-menu w-48"
                  role="menu"
                  :aria-label="`${item.moduleName} 更多操作`"
                >
                  <button type="button" role="menuitem" class="ui-menu-item" @click="handleParseFromMenu(item)">
                    <UserNavIcon name="book" size="sm" />
                    查看解析
                  </button>
                  <button type="button" role="menuitem" class="ui-menu-item" @click="handleStudyFromMenu(item)">
                    <UserNavIcon name="folder" size="sm" />
                    学习档案
                  </button>
                  <div class="my-1 h-px bg-gray-100" role="separator"></div>
                  <button
                    type="button"
                    role="menuitem"
                    class="ui-menu-item text-red-700 hover:bg-red-50 hover:text-red-800"
                    @click="handleRemoveFromMenu(item)"
                  >
                    <UserNavIcon name="trash" size="sm" />
                    从错题本移除
                  </button>
                </div>
              </div>
            </div>
          </div>
        </article>
      </div>

      <!-- 空态：区分「当前没有错题」与「筛选无匹配」 -->
      <div v-else-if="empty" class="ui-empty-box">
        <template v-if="hasActiveFilter">
          <p class="m-0 text-sm font-extrabold text-gray-700">没有符合当前筛选条件的错题</p>
          <p class="m-0 mt-1 text-xs font-medium text-gray-600">可以清空筛选查看全部错题</p>
          <button type="button" class="ui-btn-primary ui-btn-sm mt-3" @click="clearFilters">清空筛选</button>
        </template>
        <template v-else>
          <p class="m-0 text-sm font-extrabold text-gray-700">当前没有错题，继续保持</p>
          <p class="m-0 mt-1 text-xs font-medium text-gray-600">去题库挑战新题，答错的题会自动收录到这里</p>
          <button type="button" class="ui-btn-primary ui-btn-sm mt-3" @click="goPractice">去题库练习</button>
        </template>
      </div>

      <!-- 分页 -->
      <div v-if="!empty && pagedMistakes.length" class="mt-6 flex justify-center">
        <nav
          class="flex items-center gap-1 rounded-2xl border border-gray-100 bg-white p-1.5 shadow-card"
          aria-label="错题分页"
        >
          <button
            type="button"
            class="inline-flex h-11 w-11 items-center justify-center rounded-xl transition-colors disabled:cursor-not-allowed disabled:opacity-40"
            :class="canPrev ? 'text-gray-700 hover:bg-rose-50 hover:text-rose-700' : 'text-gray-500'"
            :disabled="!canPrev"
            aria-label="上一页"
            @click="prevPage"
          >
            <UserNavIcon name="chevronLeft" size="sm" />
          </button>
          <template v-for="item in visiblePages" :key="item.type === 'ellipsis' ? item.key : item.num">
            <span v-if="item.type === 'ellipsis'" class="px-1 text-sm font-bold text-gray-600">…</span>
            <button
              v-else
              type="button"
              class="inline-flex h-11 w-11 items-center justify-center rounded-xl text-sm font-bold transition-colors"
              :class="
                page === item.num
                  ? 'bg-gradient-to-r from-rose-600 to-orange-700 text-white'
                  : 'text-gray-700 hover:bg-rose-50 hover:text-rose-700'
              "
              :aria-current="page === item.num ? 'page' : undefined"
              @click="goPage(item.num)"
            >
              {{ item.num }}
            </button>
          </template>
          <button
            type="button"
            class="inline-flex h-11 w-11 items-center justify-center rounded-xl transition-colors disabled:cursor-not-allowed disabled:opacity-40"
            :class="canNext ? 'text-gray-700 hover:bg-rose-50 hover:text-rose-700' : 'text-gray-500'"
            :disabled="!canNext"
            aria-label="下一页"
            @click="nextPage"
          >
            <UserNavIcon name="chevronRight" size="sm" />
          </button>
        </nav>
      </div>
    </template>

    <!-- 题目解析弹窗（保留原字段与加载/失败重置逻辑） -->
    <AppModal
      :open="parseOpen && !!parseTarget"
      aria-label="题目解析"
      align="sheet"
      :z-index="80"
      panel-class="rounded-t-3xl border border-gray-100 bg-white p-6 shadow-overlay sm:mx-auto sm:max-w-[680px] sm:rounded-3xl sm:p-8"
      @close="closeParseModal"
    >
      <div class="mb-4 flex items-start justify-between gap-3">
        <div class="min-w-0">
          <p class="m-0 mb-1 text-xs font-bold text-rose-700">题目解析</p>
          <h3 class="m-0 text-lg font-extrabold text-gray-900">{{ parseDetail?.stem || parseTarget?.stem }}</h3>
        </div>
        <button
          type="button"
          class="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl bg-gray-100 text-gray-600 transition-colors hover:bg-rose-50 hover:text-rose-700"
          aria-label="关闭解析"
          @click="closeParseModal"
        >
          <UserNavIcon name="x" size="sm" />
        </button>
      </div>
      <div v-if="parseLoading" class="rounded-2xl border border-gray-100 bg-white p-4">
        <AppLoading variant="spinner" size="sm" text="正在加载解析…" />
      </div>
      <div
        v-else-if="parseError"
        class="rounded-2xl border border-red-200 bg-red-50 p-4 text-sm font-bold text-red-700"
        role="alert"
      >
        {{ parseError }}
      </div>
      <div v-else-if="parseDetail" class="space-y-3 text-sm font-bold">
        <div class="rounded-2xl border border-rose-200 bg-rose-50 p-3">
          <p class="m-0 mb-1 text-gray-700">最近错题时间</p>
          <p class="m-0 text-rose-700">{{ formatTime(parseDetail.lastWrongAt) }}</p>
        </div>
        <div class="rounded-2xl border border-gray-200 bg-white p-3">
          <p class="m-0 mb-1 text-gray-700">题型 / 难度</p>
          <p class="m-0 leading-relaxed text-gray-800">{{ getTypeLabel(parseDetail.type) }} / {{ getDifficultyText(parseDetail.difficulty) }}</p>
        </div>
        <div class="rounded-2xl border border-emerald-200 bg-emerald-50 p-3">
          <p class="m-0 mb-1 text-gray-700">正确答案</p>
          <p class="m-0 text-emerald-700">{{ formatAnswers(parseDetail.correctAnswers) }}</p>
        </div>
        <div class="rounded-2xl border border-orange-200 bg-orange-50 p-3">
          <p class="m-0 mb-1 text-gray-700">最近错误答案</p>
          <p class="m-0 text-orange-800">{{ formatAnswers(parseDetail.lastWrongAnswers) }}</p>
        </div>
        <div class="rounded-2xl border border-gray-200 bg-white p-3">
          <p class="m-0 mb-2 text-gray-700">选项</p>
          <div class="space-y-2">
            <p v-for="option in parseDetail.options" :key="option.key" class="m-0 leading-relaxed text-gray-800">
              <span class="mr-1 font-extrabold">{{ option.key }}.</span>{{ option.text }}
            </p>
          </div>
        </div>
        <div class="rounded-2xl border border-gray-200 bg-white p-3">
          <p class="m-0 mb-2 text-gray-700">解析</p>
          <div class="space-y-2">
            <p v-for="(line, idx) in parseExplanations" :key="idx" class="m-0 leading-relaxed text-gray-800">{{ line }}</p>
          </div>
        </div>
        <div v-if="parseDetail?.points?.length || parseTags.length" class="rounded-2xl border border-indigo-200 bg-indigo-50 p-3">
          <p class="m-0 mb-2 text-gray-700">知识点</p>
          <div class="flex flex-wrap gap-2">
            <span
              v-for="point in parseDetail?.points || []"
              :key="point"
              class="rounded-lg bg-indigo-100 px-2 py-1 text-xs font-extrabold text-indigo-700"
            >{{ point }}</span>
            <span
              v-for="tag in parseDetail?.points?.length ? [] : parseTags"
              :key="tag"
              class="rounded-lg bg-indigo-100 px-2 py-1 text-xs font-extrabold text-indigo-700"
            >{{ tag }}</span>
          </div>
        </div>
        <div class="rounded-2xl border border-gray-200 bg-white p-3">
          <p class="m-0 mb-1 text-gray-700">学习档案</p>
          <p class="m-0 leading-relaxed text-gray-800">
            {{ masteryText(parseDetail.mastery) }}
            <template v-if="parseDetail.starred"> · 重点</template>
            <template v-if="reasonText(parseDetail.reasonCode)"> · {{ reasonText(parseDetail.reasonCode) }}</template>
          </p>
          <p v-if="parseDetail.note" class="m-0 mt-1 leading-relaxed text-gray-700">笔记：{{ parseDetail.note }}</p>
          <p v-else class="m-0 mt-1 text-xs font-bold text-gray-600">还没有填写笔记，可在「更多 → 学习档案」补充原因和笔记</p>
        </div>
      </div>
    </AppModal>

    <!-- 12-D 学习档案编辑：可跳过填写 -->
    <AppModal
      :open="studyOpen && !!studyTarget"
      aria-label="错题学习档案"
      align="sheet"
      :z-index="80"
      panel-class="rounded-t-3xl border border-gray-100 bg-white p-6 shadow-overlay sm:mx-auto sm:max-w-[560px] sm:rounded-3xl sm:p-8"
      @close="closeStudy"
    >
      <div class="mb-4 flex items-start justify-between gap-3">
        <div class="min-w-0">
          <p class="m-0 mb-1 text-xs font-bold text-indigo-700">学习档案</p>
          <h3 class="m-0 line-clamp-2 text-base font-extrabold text-gray-900">{{ studyTarget?.stem }}</h3>
          <p class="m-0 mt-1 text-xs font-bold text-gray-600">笔记与掌握状态独立保存，答对移出错题本后仍会保留</p>
        </div>
        <button
          type="button"
          class="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl bg-gray-100 text-gray-600 transition-colors hover:bg-indigo-50 hover:text-indigo-700"
          aria-label="关闭学习档案"
          @click="closeStudy"
        >
          <UserNavIcon name="x" size="sm" />
        </button>
      </div>

      <div class="space-y-4">
        <div>
          <label class="mb-1 block text-xs font-bold text-gray-700">错误原因（可不填）</label>
          <AppSelect
            :model-value="studyReason"
            :options="[{ value: '', label: '未填写' }, ...reasonOptions.map((item) => ({ value: item.code, label: item.name }))]"
            placeholder="未填写"
            variant="rose"
            @update:model-value="(value: SelectValue) => (studyReason = (value === null ? '' : String(value)) as MistakeStudyReasonCode | '')"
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
            @update:model-value="(value: SelectValue) => (studyMastery = (typeof value === 'number' ? value : 0) as MistakeMastery)"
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
        <p
          v-if="studyError"
          class="m-0 rounded-xl border border-red-200 bg-red-50 px-3 py-2 text-xs font-bold text-red-700"
          role="alert"
        >
          {{ studyError }}
        </p>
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

    <!-- P-09：移除错题二次确认 -->
    <ConfirmModal
      :open="!!removeTarget"
      title="移除错题"
      :message="`确定把这道题从错题本移除吗？移除后可在题库中重新练习并再次收藏。`"
      confirm-text="确认移除"
      :loading="removeLoading"
      @confirm="executeRemove"
      @cancel="closeRemoveConfirm"
    />
  </main>
</template>
