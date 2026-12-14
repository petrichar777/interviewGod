<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showErrorToast, showSuccessToast } from '@/utils/toast'
import AppSelect from '@/components/common/AppSelect.vue'
import AppLoading from '@/components/common/AppLoading.vue'
import AppModal from '@/components/common/AppModal.vue'
import ConfirmModal from '@/components/common/ConfirmModal.vue'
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

/** 12-D 学习档案筛选 */
const masteryFilter = ref<SelectValue | null>(null)
const starredFilter = ref<SelectValue | null>(null)
const masteryOptions: { value: SelectValue; label: string }[] = [
  { value: '', label: '全部掌握状态' },
  { value: 0, label: '未掌握' },
  { value: 1, label: '复习中' },
  { value: 2, label: '已掌握' },
]
const starredOptions: { value: SelectValue; label: string }[] = [
  { value: '', label: '全部标记' },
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

type MistakeTone = 'rose' | 'orange' | 'emerald'
type SelectValue = string | number

const router = useRouter()
const page = ref(1)
// P-10：原先 pageSize=4 且页码全量渲染，40 道错题就是 10 个页码按钮
const pageSize = ref(6)
const selectedModuleId = ref<SelectValue | null>(null)
const loading = ref(false)
const error = ref('')
const parseOpen = ref(false)
const parseLoading = ref(false)
const parseError = ref('')
const resolvedToday = ref(0)
const weeklyResolved = ref(0)
const consecutiveReviewDays = ref(0)
const totalMistakesInStats = ref(0)
const statsLoading = ref(false)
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
  fetchMistakes()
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
  return typeof masteryFilter.value === 'number' ? (masteryFilter.value as MistakeMastery) : undefined
})
const starredFilterValue = computed<0 | 1 | undefined>(() => {
  return typeof starredFilter.value === 'number' ? (starredFilter.value as 0 | 1) : undefined
})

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
    return 'bg-emerald-50 text-emerald-600 border-emerald-100'
  }
  if (mastery === 1) {
    return 'bg-amber-50 text-amber-600 border-amber-100'
  }
  return 'bg-gray-50 text-gray-500 border-gray-200'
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

function goRetry(item: MistakeItem) {
  router.push({
    path: `/app/practice/${item.moduleId}`,
    query: {
      mode: 'mistake',
      index: '0',
      questionIds: String(item.questionId),
    },
  })
}

async function startRetry() {
  if (loading.value) {
    return
  }
  loading.value = true
  error.value = ''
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
    error.value = err instanceof Error ? err.message : '随机抽题失败'
  } finally {
    loading.value = false
  }
}

function prevPage() {
  if (canPrev.value) {
    page.value -= 1
    fetchMistakes()
  }
}

function nextPage() {
  if (canNext.value) {
    page.value += 1
    fetchMistakes()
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

function getTypeTone(type: number): MistakeTone {
  if (type === 2) {
    return 'orange'
  }
  if (type === 3) {
    return 'emerald'
  }
  return 'rose'
}

function getTypeClass(type: number) {
  const tone = getTypeTone(type)
  if (tone === 'orange') {
    return 'bg-orange-50 text-orange-500 border-orange-100'
  }
  if (tone === 'emerald') {
    return 'bg-emerald-50 text-emerald-500 border-emerald-100'
  }
  return 'bg-rose-50 text-rose-500 border-rose-100'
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
  } catch {
    // stats failure is non-blocking, keep default zeros
  } finally {
    statsLoading.value = false
  }
}

onMounted(() => {
  fetchMistakes()
  fetchStats()
})
</script>

<template>
  <main class="mx-auto max-w-4xl px-4 py-8 sm:px-6 sm:py-12">
    <div class="fade-in-up relative z-30 mb-8 flex flex-col items-start justify-between gap-4 border-b border-gray-200/50 pb-6 sm:flex-row sm:items-end">
      <div>
        <div class="mb-4 inline-flex h-12 w-12 items-center justify-center rounded-2xl border border-rose-200 bg-rose-100 text-rose-500 shadow-sm">
          <svg class="h-6 w-6" fill="none" stroke="currentColor" viewBox="0 0 24 24">
            <path
              stroke-linecap="round"
              stroke-linejoin="round"
              stroke-width="2"
              d="M12 6.253v13m0-13C10.832 5.477 9.246 5 7.5 5S4.168 5.477 3 6.253v13C4.168 18.477 5.754 18 7.5 18s3.332.477 4.5 1.253m0-13C13.168 5.477 14.754 5 16.5 5c1.747 0 3.332.477 4.5 1.253v13C19.832 18.477 18.247 18 16.5 18c-1.746 0-3.332.477-4.5 1.253"
            />
          </svg>
        </div>
        <h1 class="mb-2 text-3xl font-extrabold text-gray-800">错题本</h1>
        <p class="font-medium text-gray-500">
          你有 <span class="mx-1 rounded-lg bg-rose-50 px-2 py-0.5 font-extrabold text-rose-500 shadow-sm">{{ total }}</span> 道错题待复习。坚持就是胜利！
        </p>
      </div>
      <div class="flex items-center gap-3">
        <div class="w-28">
          <AppSelect v-model="retryCount" :options="retryCountOptions" variant="rose" />
        </div>
        <button
          type="button"
          class="flex items-center gap-2 rounded-2xl bg-gradient-to-r from-rose-400 to-orange-400 px-6 py-3 text-sm font-bold text-white shadow-[0_8px_20px_rgba(244,63,94,0.3)] transition-all hover:from-rose-500 hover:to-orange-500 hover:shadow-[0_10px_25px_rgba(244,63,94,0.4)] active:scale-95"
          :disabled="loading"
          @click="startRetry"
        >
          <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
            <path
              stroke-linecap="round"
              stroke-linejoin="round"
              stroke-width="2"
              d="M14.752 11.168l-3.197-2.132A1 1 0 0010 9.87v4.263a1 1 0 001.555.832l3.197-2.132a1 1 0 000-1.664z"
            />
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M21 12a9 9 0 11-18 0 9 9 0 0118 0z" />
          </svg>
          开始错题重练
        </button>
      </div>
    </div>

    <section class="fade-in-up delay-100 relative z-10 mb-6 grid grid-cols-1 gap-4 sm:grid-cols-3">
      <div class="rounded-2xl border border-white bg-white/80 p-4 shadow-card backdrop-blur-md">
        <p class="mb-2 text-xs font-bold text-gray-400">本周重练完成率</p>
        <p class="text-2xl font-extrabold text-rose-500">{{ weeklyRate }}</p>
      </div>
      <div class="rounded-2xl border border-white bg-white/80 p-4 shadow-card backdrop-blur-md">
        <p class="mb-2 text-xs font-bold text-gray-400">连续复习天数</p>
        <p class="text-2xl font-extrabold text-emerald-500">{{ consecutiveReviewDays }} 天</p>
      </div>
      <div class="rounded-2xl border border-white bg-white/80 p-4 shadow-card backdrop-blur-md">
        <p class="mb-2 text-xs font-bold text-gray-400">今日已解决错题</p>
        <p class="text-2xl font-extrabold text-orange-500">{{ resolvedToday }} 题</p>
      </div>
    </section>

    <div class="relative z-30 mb-4 flex flex-wrap justify-end gap-3">
      <div class="w-32">
        <AppSelect
          v-model="masteryFilter"
          :options="masteryOptions"
          placeholder="全部掌握状态"
          variant="rose"
          @change="page = 1; fetchMistakes()"
        />
      </div>
      <div class="w-28">
        <AppSelect
          v-model="starredFilter"
          :options="starredOptions"
          placeholder="全部标记"
          variant="rose"
          @change="page = 1; fetchMistakes()"
        />
      </div>
      <div class="w-32">
        <AppSelect
          v-model="sortBy"
          :options="sortOptions"
          placeholder="最近错题"
          variant="rose"
          @change="page = 1; fetchMistakes()"
        />
      </div>
      <div class="w-40">
        <AppSelect
          v-model="selectedModuleId"
          :options="moduleOptions"
          placeholder="全部模块"
          variant="rose"
          @change="page = 1; fetchMistakes()"
        />
      </div>
    </div>

    <div
      v-if="error"
      class="relative z-10 mb-4 rounded-2xl border border-rose-100 bg-rose-50/80 p-4 text-sm font-bold text-rose-500"
    >
      {{ error }}
    </div>

    <div
      v-if="loading"
      class="relative z-10 mb-4"
    >
      <AppLoading :rows="3" text="正在加载错题列表…" />
    </div>

    <div class="relative z-10 space-y-4">
      <article
        v-for="(item, index) in pagedMistakes"
        :key="item.questionId"
        class="mistake-item fade-in-up group relative flex flex-col justify-between gap-5 overflow-hidden rounded-3xl border border-white bg-white/80 p-5 shadow-raised backdrop-blur-md sm:flex-row sm:items-center sm:p-6"
        :class="index % 2 === 0 ? 'delay-100' : 'delay-200'"
      >
        <div class="absolute bottom-0 left-0 top-0 w-1.5 bg-rose-400 opacity-0 transition-opacity group-hover:opacity-100" />
        <div class="flex-grow">
          <div class="mb-3 flex items-center gap-3">
            <span class="rounded-xl border px-2.5 py-1 text-xs font-bold shadow-sm" :class="getTypeClass(item.type)">
              {{ getTypeLabel(item.type) }}
            </span>
            <span class="flex items-center gap-1 text-xs font-bold text-gray-400">
              <svg class="h-3.5 w-3.5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                <path
                  stroke-linecap="round"
                  stroke-linejoin="round"
                  stroke-width="2"
                  d="M7 7h.01M7 3h5c.512 0 1.024.195 1.414.586l7 7a2 2 0 010 2.828l-7 7a2 2 0 01-2.828 0l-7-7A1.994 1.994 0 013 12V7a4 4 0 014-4z"
                />
              </svg>
              {{ item.moduleName }}
            </span>
          </div>
          <h3 class="mb-2 line-clamp-2 text-base font-extrabold leading-relaxed text-gray-800">{{ item.stem }}</h3>
          <p class="flex w-fit items-center gap-1 rounded-xl border border-rose-100 bg-rose-50 px-2 py-1 text-sm font-bold text-rose-500 shadow-sm">
            <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 8v4l2.5 2.5M21 12a9 9 0 11-18 0 9 9 0 0118 0z" />
            </svg>
            最近错题时间: {{ formatTime(item.lastWrongAt) }}
          </p>
          <div class="mt-2 flex flex-wrap items-center gap-2 text-xs font-bold">
            <span class="text-gray-400">难度：{{ getDifficultyText(item.difficulty) }}</span>
            <span class="rounded-lg border px-2 py-0.5" :class="masteryClass(item.mastery)">
              {{ masteryText(item.mastery) }}
            </span>
            <span v-if="item.starred" class="rounded-lg border border-amber-100 bg-amber-50 px-2 py-0.5 text-amber-600">
              重点
            </span>
            <span v-if="reasonText(item.reasonCode)" class="rounded-lg bg-indigo-50 px-2 py-0.5 text-indigo-600">
              {{ reasonText(item.reasonCode) }}
            </span>
            <span v-for="point in item.points || []" :key="point" class="rounded-lg bg-violet-50 px-2 py-0.5 text-violet-600">
              {{ point }}
            </span>
          </div>
          <p v-if="item.note" class="mt-2 line-clamp-2 text-xs font-bold text-gray-500">笔记：{{ item.note }}</p>
        </div>
        <div class="flex flex-shrink-0 gap-2 sm:flex-col">
          <button
            type="button"
            class="w-full rounded-2xl border border-orange-100 bg-orange-50 px-4 py-2 text-sm font-bold text-orange-500 shadow-sm transition-colors hover:bg-orange-100 sm:w-auto"
            @click="openParseModal(item)"
          >
            查看解析
          </button>
          <button
            type="button"
            class="w-full rounded-2xl border border-indigo-100 bg-indigo-50 px-4 py-2 text-sm font-bold text-indigo-600 shadow-sm transition-colors hover:bg-indigo-100 sm:w-auto"
            @click="openStudy(item)"
          >
            学习档案
          </button>
          <button
            type="button"
            class="w-full rounded-2xl border border-rose-100 bg-rose-50 px-4 py-2 text-sm font-bold text-rose-500 shadow-sm transition-colors hover:bg-rose-100 sm:w-auto"
            @click="goRetry(item)"
          >
            错题跟练
          </button>
          <!-- P-09 / P-10：破坏性操作改用 red 语义 + 图标，并走二次确认 -->
          <button
            type="button"
            class="inline-flex w-full items-center justify-center gap-1.5 rounded-2xl border border-red-100 bg-white/60 px-4 py-2 text-sm font-bold text-red-500 shadow-sm transition-colors hover:bg-red-50 sm:w-auto"
            aria-label="从错题本移除该题"
            @click="askRemove(item)"
          >
            <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
              <path
                stroke-linecap="round"
                stroke-linejoin="round"
                stroke-width="2"
                d="M19 7l-.867 12.142A2 2 0 0116.138 21H7.862a2 2 0 01-1.995-1.858L5 7m5 4v6m4-6v6m1-10V4a1 1 0 00-1-1h-4a1 1 0 00-1 1v3M4 7h16"
              />
            </svg>
            移除
          </button>
        </div>
      </article>
    </div>

    <div
      v-if="empty"
      class="relative z-10 mt-4 rounded-2xl border border-white bg-white/80 p-6 text-center text-sm font-bold text-gray-500 shadow-card backdrop-blur-sm"
    >
      当前没有错题，继续保持，去题库挑战新题吧。
    </div>

    <div v-if="!empty" class="fade-in-up delay-200 relative z-10 mt-10 flex justify-center">
      <nav class="flex items-center space-x-2 rounded-2xl border border-white bg-white/80 p-1.5 shadow-card backdrop-blur-sm">
        <button
          type="button"
          class="rounded-xl p-2 transition-colors"
          :class="canPrev ? 'text-gray-600 hover:bg-rose-50 hover:text-rose-500' : 'cursor-not-allowed text-gray-400'"
          :disabled="!canPrev"
          aria-label="上一页"
          @click="prevPage"
        >
          <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M15 19l-7-7 7-7" />
          </svg>
        </button>
        <template v-for="item in visiblePages" :key="item.type === 'ellipsis' ? item.key : item.num">
          <span v-if="item.type === 'ellipsis'" class="px-1 text-sm font-bold text-gray-400">…</span>
          <button
            v-else
            type="button"
            class="flex h-10 w-10 items-center justify-center rounded-xl text-sm font-bold transition-colors"
            :class="
              page === item.num
                ? 'bg-gradient-to-r from-rose-400 to-orange-400 text-white shadow-[0_4px_10px_rgba(244,63,94,0.3)]'
                : 'text-gray-600 hover:bg-rose-50 hover:text-rose-500'
            "
            :aria-current="page === item.num ? 'page' : undefined"
            @click="goPage(item.num)"
          >
            {{ item.num }}
          </button>
        </template>
        <button
          type="button"
          class="rounded-xl p-2 transition-colors"
          :class="canNext ? 'text-gray-600 hover:bg-rose-50 hover:text-rose-500' : 'cursor-not-allowed text-gray-400'"
          :disabled="!canNext"
          aria-label="下一页"
          @click="nextPage"
        >
          <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M9 5l7 7-7 7" />
          </svg>
        </button>
      </nav>
    </div>
  </main>

  <AppModal
    :open="parseOpen && !!parseTarget"
    aria-label="题目解析"
    align="sheet"
    :z-index="80"
    panel-class="rounded-t-3xl border border-white bg-white p-6 shadow-overlay sm:mx-auto sm:max-w-[680px] sm:rounded-3xl sm:p-8"
    @close="closeParseModal"
  >
      <div class="mb-4 flex items-start justify-between gap-3">
        <div>
          <p class="mb-1 text-xs font-bold text-rose-500">题目解析</p>
          <h3 class="text-lg font-extrabold text-gray-800">{{ parseDetail?.stem || parseTarget?.stem }}</h3>
        </div>
        <button
          type="button"
          class="flex h-9 w-9 items-center justify-center rounded-xl bg-gray-100 text-gray-500 transition-colors hover:bg-rose-50 hover:text-rose-500"
          aria-label="关闭解析"
          @click="closeParseModal"
        >
          <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M6 18L18 6M6 6l12 12" />
          </svg>
        </button>
      </div>
      <div v-if="parseLoading" class="rounded-2xl border border-white bg-white/70 p-4">
        <AppLoading variant="spinner" size="sm" text="正在加载解析…" />
      </div>
      <div v-else-if="parseError" class="rounded-2xl border border-rose-100 bg-rose-50 p-4 text-sm font-bold text-rose-500">{{ parseError }}</div>
      <div v-else-if="parseDetail" class="space-y-3 text-sm font-bold">
        <div class="rounded-2xl border border-rose-100 bg-rose-50/70 p-3">
          <p class="mb-1 text-gray-500">最近错题时间</p>
          <p class="text-rose-500">{{ formatTime(parseDetail.lastWrongAt) }}</p>
        </div>
        <div class="rounded-2xl border border-gray-100 bg-white p-3">
          <p class="mb-1 text-gray-500">题型 / 难度</p>
          <p class="leading-relaxed text-gray-700">{{ getTypeLabel(parseDetail.type) }} / {{ getDifficultyText(parseDetail.difficulty) }}</p>
        </div>
        <div class="rounded-2xl border border-emerald-100 bg-emerald-50/60 p-3">
          <p class="mb-1 text-gray-500">正确答案</p>
          <p class="text-emerald-600">{{ formatAnswers(parseDetail.correctAnswers) }}</p>
        </div>
        <div class="rounded-2xl border border-orange-100 bg-orange-50/60 p-3">
          <p class="mb-1 text-gray-500">最近错误答案</p>
          <p class="text-orange-500">{{ formatAnswers(parseDetail.lastWrongAnswers) }}</p>
        </div>
        <div class="rounded-2xl border border-gray-100 bg-white p-3">
          <p class="mb-2 text-gray-500">选项</p>
          <div class="space-y-2">
            <p v-for="option in parseDetail.options" :key="option.key" class="leading-relaxed text-gray-700">
              <span class="mr-1 font-extrabold">{{ option.key }}.</span>{{ option.text }}
            </p>
          </div>
        </div>
        <div class="rounded-2xl border border-gray-100 bg-white p-3">
          <p class="mb-2 text-gray-500">解析</p>
          <div class="space-y-2">
            <p v-for="(line, idx) in parseExplanations" :key="idx" class="leading-relaxed text-gray-700">{{ line }}</p>
          </div>
        </div>
        <div v-if="parseDetail?.points?.length || parseTags.length" class="rounded-2xl border border-indigo-100 bg-indigo-50/60 p-3">
          <p class="mb-2 text-gray-500">知识点</p>
          <div class="flex flex-wrap gap-2">
            <span
              v-for="point in parseDetail?.points || []"
              :key="point"
              class="rounded-lg bg-indigo-100 px-2 py-1 text-xs font-extrabold text-indigo-600"
            >{{ point }}</span>
            <span
              v-for="tag in parseDetail?.points?.length ? [] : parseTags"
              :key="tag"
              class="rounded-lg bg-indigo-100 px-2 py-1 text-xs font-extrabold text-indigo-600"
            >{{ tag }}</span>
          </div>
        </div>
        <div class="rounded-2xl border border-gray-100 bg-white p-3">
          <p class="mb-1 text-gray-500">学习档案</p>
          <p class="leading-relaxed text-gray-700">
            {{ masteryText(parseDetail.mastery) }}
            <template v-if="parseDetail.starred"> · 重点</template>
            <template v-if="reasonText(parseDetail.reasonCode)"> · {{ reasonText(parseDetail.reasonCode) }}</template>
          </p>
          <p v-if="parseDetail.note" class="mt-1 leading-relaxed text-gray-600">笔记：{{ parseDetail.note }}</p>
          <p v-else class="mt-1 text-xs font-bold text-gray-400">还没有填写笔记，点“学习档案”可以补充原因和笔记</p>
        </div>
      </div>
  </AppModal>

  <!-- 12-D 学习档案编辑：可跳过填写 -->
  <AppModal
    :open="studyOpen && !!studyTarget"
    aria-label="错题学习档案"
    align="sheet"
    :z-index="80"
    panel-class="rounded-t-3xl border border-white bg-white p-6 shadow-overlay sm:mx-auto sm:max-w-[560px] sm:rounded-3xl sm:p-8"
    @close="closeStudy"
  >
    <div class="mb-4 flex items-start justify-between gap-3">
      <div>
        <p class="mb-1 text-xs font-bold text-indigo-500">学习档案</p>
        <h3 class="line-clamp-2 text-base font-extrabold text-gray-800">{{ studyTarget?.stem }}</h3>
        <p class="mt-1 text-xs font-bold text-gray-400">笔记与掌握状态独立保存，答对移出错题本后仍会保留</p>
      </div>
      <button
        type="button"
        class="flex h-9 w-9 items-center justify-center rounded-xl bg-gray-100 text-gray-500 transition-colors hover:bg-indigo-50 hover:text-indigo-600"
        aria-label="关闭学习档案"
        @click="closeStudy"
      >
        <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M6 18L18 6M6 6l12 12" />
        </svg>
      </button>
    </div>

    <div class="space-y-4">
      <div>
        <label class="mb-1 block text-xs font-bold text-gray-500">错误原因（可不填）</label>
        <AppSelect
          :model-value="studyReason"
          :options="[{ value: '', label: '未填写' }, ...reasonOptions.map((item) => ({ value: item.code, label: item.name }))]"
          placeholder="未填写"
          variant="rose"
          @update:model-value="(value: SelectValue) => (studyReason = (value === null ? '' : String(value)) as MistakeStudyReasonCode | '')"
        />
      </div>
      <div>
        <label class="mb-1 block text-xs font-bold text-gray-500">掌握状态</label>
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
      <label class="flex items-center gap-2 text-sm font-bold text-gray-600">
        <input v-model="studyStarred" type="checkbox" class="h-4 w-4 rounded border-gray-300 text-indigo-500" />
        标记为重点，后续优先复习
      </label>
      <div>
        <label class="mb-1 block text-xs font-bold text-gray-500">个人笔记（可不填，最多 2000 字）</label>
        <textarea
          v-model="studyNote"
          rows="4"
          maxlength="2000"
          placeholder="记录这道题错在哪、正确思路是什么"
          class="w-full rounded-xl border border-gray-200 px-3 py-2 text-sm font-medium text-gray-700 outline-none transition focus:border-indigo-300 focus:ring-2 focus:ring-indigo-100"
        />
      </div>
      <p v-if="studyError" class="rounded-xl bg-rose-50 px-3 py-2 text-xs font-bold text-rose-600">{{ studyError }}</p>
      <div class="flex justify-end gap-2">
        <button
          type="button"
          class="rounded-xl border border-gray-200 px-4 py-2 text-sm font-bold text-gray-500 transition hover:bg-gray-50"
          :disabled="studySaving"
          @click="closeStudy"
        >
          取消
        </button>
        <button
          type="button"
          class="rounded-xl bg-gradient-to-r from-indigo-400 to-violet-400 px-5 py-2 text-sm font-bold text-white shadow-sm transition active:scale-95 disabled:opacity-60"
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
</template>

<style scoped>
.mistake-item {
  transition: all 0.3s cubic-bezier(0.4, 0, 0.2, 1);
}

/* P-10：卡片本身不可点，hover 位移会产生「整卡可点」的错误预期 */
.mistake-item:hover {
  border-color: #fecdd3;
  box-shadow: 0 10px 25px -5px rgba(225, 29, 72, 0.1);
}
</style>
