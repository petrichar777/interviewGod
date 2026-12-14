<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import {
  checkinToday,
  dismissDashboardReminder,
  getCheckinHeatmap,
  getDashboardSummary,
  getDashboardToday,
  saveLearningGoal,
  type CheckinHeatmap,
  type DashboardSummary,
  type DashboardToday,
} from '@/api/modules/dashboard'
import { getResumeQuota } from '@/api/modules/interview'
import { recentLearningPath, reminderPath } from '@/utils/dashboard'
import { showErrorToast, showSuccessToast } from '@/utils/toast'
import OnboardingGuide from '@/components/features/OnboardingGuide.vue'
import WeeklyGoalCard from '@/features/dashboard/WeeklyGoalCard.vue'
import TodayTasksCard from '@/features/dashboard/TodayTasksCard.vue'
import WeakPointsCard from '@/features/dashboard/WeakPointsCard.vue'
import { useOnboarding } from '@/composables/useOnboarding'

/**
 * 首页与个人看板（V1.3）。
 *
 * 数据全部来自本地接口：摘要（累计 + 本周）、今日聚合（任务/薄弱点/模块/最近学习/提醒）、
 * 打卡热力图与简历额度。首次加载不发起任何 AI 请求。
 * 「暂无」与真实 0 分开显示：没有作答时正确率不显示 0%。
 */
type HeatCell = {
  day: number | null
  checked: boolean
}

const weekLabels = ['一', '二', '三', '四', '五', '六', '日']
const monthKey = ref(formatMonthKey(new Date()))
const loading = ref(true)
const summaryLoading = ref(true)
const summaryError = ref('')
const summary = ref<DashboardSummary | null>(null)
const today = ref<DashboardToday | null>(null)
const todayLoading = ref(true)
const todayError = ref('')
const heatmap = ref<CheckinHeatmap | null>(null)
const heatmapError = ref(false)
const checkedDays = ref<number[]>([])
const checkedInToday = ref(false)
const checkinSubmitting = ref(false)
const goalSaving = ref(false)
const goalError = ref('')
const reminderDismissing = ref(false)
const reminderHidden = ref(false)
const resumeRemaining = ref<number | null>(null)
const authStore = useAuthStore()
const { shouldShow: showOnboarding, complete: completeOnboarding } = useOnboarding()

const weekGoal = computed(() => today.value?.goal ?? null)
const weekStats = computed(() => today.value?.week ?? summary.value?.week ?? null)
const weekLoading = computed(() => summaryLoading.value || todayLoading.value)
const weekLoadError = computed(() => !weekStats.value && !!(summaryError.value || todayError.value))
const tasks = computed(() => today.value?.tasks ?? [])
const weakPoints = computed(() => today.value?.weakPoints ?? [])
const moduleProgress = computed(() => today.value?.moduleProgress ?? [])
const recentLearning = computed(() => today.value?.recentLearning ?? null)
const reminder = computed(() => (reminderHidden.value ? null : (today.value?.reminder ?? null)))

const doneQuestionCount = computed(() => summary.value?.doneQuestionCount ?? 0)
const totalPracticeCount = computed(() => summary.value?.totalPracticeCount ?? 0)
const correctRate = computed(() => Math.round((summary.value?.correctRate ?? 0) * 100))
const correctRateText = computed(() => (totalPracticeCount.value > 0 ? `${correctRate.value}%` : '暂无'))
const interviewCount = computed(() => summary.value?.interviewCount ?? 0)
const totalPracticeTimeMinutes = computed(() => summary.value?.totalPracticeTimeMinutes ?? 0)
const remainingDailyInterviews = computed(() => summary.value?.remainingDailyInterviews ?? 6)
const maxDailyInterviews = computed(() => summary.value?.maxDailyInterviews ?? 6)
const continuousDays = computed(() => summary.value?.continuousCheckinDays ?? 0)
const monthCheckedCount = computed(() => checkedDays.value.length)

const monthLabel = computed(() => {
  const [year, month] = monthKey.value.split('-')
  return `${year} 年 ${month} 月`
})
const canGoNextMonth = computed(() => monthKey.value < formatMonthKey(new Date()))
const checkinHint = computed(() => {
  if (checkedInToday.value && hasCheckinReward.value) {
    return '已解锁 7 天连续签到奖励，今日面试次数 +1！继续保持！'
  }
  if (checkedInToday.value) {
    return `今天已完成学习打卡，再坚持 ${7 - continuousDays.value} 天即可解锁额外面试次数奖励。`
  }
  if (hasCheckinReward.value) {
    return '已解锁连续签到奖励，今日面试次数 +1！'
  }
  return '完成今日打卡即可保持连续学习势头，连续 7 天可解锁奖励。'
})
const heatmapCells = computed<HeatCell[]>(() => {
  const [yearText, monthText] = monthKey.value.split('-')
  const year = Number(yearText)
  const month = Number(monthText)
  if (!year || !month) {
    return []
  }
  const firstWeekDay = (new Date(year, month - 1, 1).getDay() + 6) % 7
  const daysInMonth = new Date(year, month, 0).getDate()
  const cells: HeatCell[] = []
  for (let i = 0; i < firstWeekDay; i += 1) {
    cells.push({ day: null, checked: false })
  }
  const checkedSet = new Set(checkedDays.value)
  for (let day = 1; day <= daysInMonth; day += 1) {
    cells.push({ day, checked: checkedSet.has(day) })
  }
  while (cells.length % 7 !== 0) {
    cells.push({ day: null, checked: false })
  }
  return cells
})
const checkinButtonText = computed(() => (checkedInToday.value ? '今日已打卡' : '立即打卡'))
const checkinStatusText = computed(() => (checkedInToday.value ? '已打卡' : '待打卡'))
const checkinStatusClass = computed(() => (checkedInToday.value ? 'text-emerald-500' : 'text-orange-500'))
const hasCheckinReward = computed(() => continuousDays.value >= 7)
const interviewRemainingColor = computed(() => {
  const v = remainingDailyInterviews.value
  if (v <= 1) return 'text-red-500'
  if (v <= 3) return 'text-orange-500'
  return 'text-emerald-500'
})
const interviewRemainingBg = computed(() => {
  const v = remainingDailyInterviews.value
  if (v <= 1) return 'bg-red-500'
  if (v <= 3) return 'bg-orange-500'
  return 'bg-emerald-500'
})
const interviewRemainingProgress = computed(() => {
  if (!maxDailyInterviews.value) return 0
  return Math.round(((maxDailyInterviews.value - remainingDailyInterviews.value) / maxDailyInterviews.value) * 100)
})
const continueLearningTo = computed(() => recentLearningPath(recentLearning.value))
const continueLearningText = computed(() => {
  if (!recentLearning.value) return '从题库开始第一题'
  return recentLearning.value.questionId ? '继续下一题' : '模块已全部完成'
})

function formatMonthKey(date: Date) {
  const month = `${date.getMonth() + 1}`.padStart(2, '0')
  return `${date.getFullYear()}-${month}`
}

function isCurrentMonth() {
  return monthKey.value === formatMonthKey(new Date())
}

function syncTodayCheckinStatus() {
  if (!isCurrentMonth()) {
    checkedInToday.value = false
    return
  }
  checkedInToday.value = checkedDays.value.includes(new Date().getDate())
}

function getCellClass(cell: HeatCell) {
  if (cell.day === null) {
    return 'h-10 rounded-xl bg-transparent'
  }
  return cell.checked
    ? 'h-10 rounded-xl bg-rose-300 text-white text-xs font-bold flex items-center justify-center'
    : 'h-10 rounded-xl bg-gray-50 text-gray-300 text-xs font-bold flex items-center justify-center'
}

/** 请求代次：只有最后一次发起的请求可以写入数据、错误与加载状态，避免旧响应覆盖新结果。 */
let summaryRequestSeq = 0
let todayRequestSeq = 0

async function loadSummary() {
  const requestId = (summaryRequestSeq += 1)
  summaryLoading.value = true
  try {
    const data = await getDashboardSummary()
    if (requestId !== summaryRequestSeq) return
    summary.value = data
    summaryError.value = ''
  } catch (err) {
    if (requestId !== summaryRequestSeq) return
    summaryError.value = err instanceof Error ? err.message : '累计数据加载失败'
  } finally {
    if (requestId === summaryRequestSeq) {
      summaryLoading.value = false
    }
  }
}

async function loadToday() {
  const requestId = (todayRequestSeq += 1)
  todayLoading.value = true
  try {
    const data = await getDashboardToday()
    if (requestId !== todayRequestSeq) return
    today.value = data
    todayError.value = ''
  } catch (err) {
    if (requestId !== todayRequestSeq) return
    todayError.value = err instanceof Error ? err.message : '今日看板加载失败'
  } finally {
    if (requestId === todayRequestSeq) {
      todayLoading.value = false
    }
  }
}

async function retryWeekData() {
  if (weekLoading.value) return
  await Promise.all([loadSummary(), loadToday()])
}

async function loadHeatmap() {
  try {
    const data = await getCheckinHeatmap(monthKey.value)
    heatmap.value = data
    heatmapError.value = false
    checkedDays.value = data.checkedDays.filter((day) => day >= 1 && day <= 31)
    syncTodayCheckinStatus()
  } catch {
    heatmap.value = null
    heatmapError.value = true
    checkedDays.value = []
    syncTodayCheckinStatus()
  }
}

async function loadResumeQuota() {
  try {
    const data = await getResumeQuota()
    resumeRemaining.value = data.totalRemaining ?? data.remainingResumeOptimizations ?? null
  } catch {
    resumeRemaining.value = null
  }
}

async function changeMonth(delta: number) {
  const [yearText, monthText] = monthKey.value.split('-')
  const date = new Date(Number(yearText), Number(monthText) - 1 + delta, 1)
  const nextKey = formatMonthKey(date)
  if (nextKey > formatMonthKey(new Date())) {
    return
  }
  monthKey.value = nextKey
  await loadHeatmap()
}

async function handleCheckin() {
  if (checkedInToday.value || checkinSubmitting.value) {
    return
  }
  checkinSubmitting.value = true
  try {
    const data = await checkinToday()
    checkedInToday.value = data.checkedIn
    if (isCurrentMonth()) {
      const todayDate = new Date().getDate()
      if (!checkedDays.value.includes(todayDate)) {
        checkedDays.value = [...checkedDays.value, todayDate].sort((a, b) => a - b)
      }
    }
    showSuccessToast(`已连续打卡${data.continuousDays}天`, '打卡成功', 'top-right')
    await Promise.all([loadSummary(), loadToday()])
  } catch (error) {
    const message = error instanceof Error ? error.message : '打卡失败，请稍后重试'
    showErrorToast(message, '打卡失败', 'top-right')
  } finally {
    checkinSubmitting.value = false
  }
}

async function handleSaveGoal(value: number) {
  goalSaving.value = true
  goalError.value = ''
  try {
    const goal = await saveLearningGoal(value)
    if (today.value) {
      today.value = { ...today.value, goal }
    }
    showSuccessToast(`周目标已设为 ${goal.weeklyQuestionGoal} 道`, '已保存', 'top-right')
  } catch (err) {
    goalError.value = err instanceof Error ? err.message : '保存失败，请稍后重试'
  } finally {
    goalSaving.value = false
  }
}

async function handleDismissReminder() {
  const target = reminder.value
  if (!target || reminderDismissing.value) {
    return
  }
  reminderDismissing.value = true
  try {
    await dismissDashboardReminder(target.sessionId)
    reminderHidden.value = true
    if (today.value) {
      today.value = { ...today.value, reminder: null }
    }
  } catch (err) {
    showErrorToast(err instanceof Error ? err.message : '关闭失败，请稍后重试', '关闭提醒', 'top-right')
  } finally {
    reminderDismissing.value = false
  }
}

onMounted(async () => {
  try {
    await Promise.all([loadSummary(), loadToday(), loadHeatmap(), loadResumeQuota()])
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <main class="relative z-10 mx-auto max-w-7xl px-4 py-8 sm:px-6 sm:py-12 lg:px-8">
    <div class="fade-in-up mb-8">
      <h1 class="mb-2 text-3xl font-extrabold tracking-tight text-gray-900 sm:text-4xl">欢迎回来，{{ authStore.displayName }}</h1>
      <p class="text-lg font-medium text-gray-400">
        今天是您连续学习的第
        <span v-if="loading" class="mx-1 inline-block h-6 w-8 animate-pulse rounded-md bg-gray-200" />
        <span v-else class="mx-1 rounded-md border border-gray-100 bg-white px-2 py-0.5 font-extrabold text-rose-500 shadow-sm">
          {{ continuousDays }}
        </span>
        天，继续保持！
      </p>
    </div>

    <!-- 13-D 复盘提醒：只针对近期普通报告，关闭后同一场不再弹出 -->
    <div
      v-if="reminder"
      class="fade-in-up mb-8 flex flex-col gap-3 rounded-2xl border border-violet-100 bg-violet-50/70 p-4 sm:flex-row sm:items-center sm:justify-between"
    >
      <div class="min-w-0">
        <p class="text-sm font-extrabold text-violet-700">
          刚完成的面试可以复盘一下
          <span v-if="reminder.totalScore != null" class="ml-1 rounded-full bg-white px-2 py-0.5 text-xs font-extrabold text-violet-600">
            {{ Math.round(reminder.totalScore) }} 分
          </span>
        </p>
        <p class="mt-1 truncate text-xs font-medium text-violet-500">
          {{ reminder.title || '模拟面试' }} · {{ reminder.finishedAt || '' }}
        </p>
      </div>
      <div class="flex flex-shrink-0 items-center gap-2">
        <RouterLink
          :to="reminderPath(reminder.sessionId)"
          class="rounded-xl bg-violet-500 px-4 py-2 text-sm font-extrabold text-white shadow-sm transition-colors hover:bg-violet-600"
        >
          查看报告
        </RouterLink>
        <button
          type="button"
          class="rounded-xl border border-violet-200 bg-white px-3 py-2 text-sm font-bold text-violet-500 disabled:opacity-60"
          :disabled="reminderDismissing"
          @click="handleDismissReminder"
        >
          关闭
        </button>
      </div>
    </div>

    <p v-if="summaryError" class="mb-6 rounded-2xl border border-rose-100 bg-rose-50/60 p-4 text-sm font-bold text-rose-500">
      累计数据加载失败：{{ summaryError }}
      <button type="button" class="ml-2 underline" :disabled="summaryLoading" @click="loadSummary">重试</button>
    </p>

    <div class="mb-8 grid grid-cols-1 gap-6 md:grid-cols-3">
      <article class="hover-card fade-in-up delay-100 flex flex-col items-center justify-center rounded-3xl border border-gray-50 bg-white p-6 text-center shadow-card sm:p-8">
        <h3 class="mb-4 text-sm font-bold text-gray-500">已刷题目</h3>
        <div class="relative mb-4">
          <div class="relative flex h-16 w-16 items-center justify-center rounded-full bg-orange-50">
            <div class="absolute inset-0 rounded-full bg-orange-400 opacity-20 blur-md" />
            <svg class="relative z-10 h-8 w-8 text-orange-400" fill="currentColor" viewBox="0 0 20 20">
              <path d="M10 2a8 8 0 100 16 8 8 0 000-16zM8 11.5a1.5 1.5 0 113 0 1.5 1.5 0 01-3 0zM10 5a1 1 0 011 1v3a1 1 0 11-2 0V6a1 1 0 011-1z" />
            </svg>
          </div>
        </div>
        <div class="text-3xl font-extrabold text-gray-900">
          <span v-if="loading" class="inline-block h-8 w-16 animate-pulse rounded-lg bg-gray-200" />
          <span v-else>{{ doneQuestionCount }} <span class="text-sm font-bold text-gray-400">道</span></span>
        </div>
        <div class="mt-2 flex items-center justify-center gap-1 text-xs font-bold text-emerald-500">
          正确率 {{ correctRateText }}
        </div>
      </article>

      <article class="hover-card fade-in-up delay-200 flex flex-col items-center justify-center rounded-3xl border border-gray-50 bg-white p-6 text-center shadow-card sm:p-8">
        <h3 class="mb-4 text-sm font-bold text-gray-500">AI 模拟面试</h3>
        <div class="relative mb-4">
          <div class="relative flex h-16 w-16 items-center justify-center rounded-full bg-rose-50">
            <div class="absolute inset-0 rounded-full bg-rose-400 opacity-20 blur-md" />
            <svg class="relative z-10 h-8 w-8 text-rose-500" fill="currentColor" viewBox="0 0 20 20">
              <path d="M2 10a8 8 0 018-8v8h8a8 8 0 11-16 0z" />
              <path d="M12 2.252A8.014 8.014 0 0117.748 8H12V2.252z" />
            </svg>
          </div>
        </div>
        <div class="text-3xl font-extrabold" :class="interviewRemainingColor">
          <span v-if="loading" class="inline-block h-8 w-16 animate-pulse rounded-lg bg-gray-200" />
          <span v-else>{{ remainingDailyInterviews }} <span class="text-sm font-bold text-gray-400">/ {{ maxDailyInterviews }} 次</span></span>
        </div>
        <div class="mt-2 w-full max-w-[120px]">
          <div class="h-1.5 w-full overflow-hidden rounded-full bg-gray-100">
            <div class="h-full rounded-full transition-all duration-500" :class="interviewRemainingBg" :style="{ width: interviewRemainingProgress + '%' }" />
          </div>
        </div>
        <div class="mt-2 flex items-center justify-center gap-1 text-xs font-bold" :class="remainingDailyInterviews === 0 ? 'text-red-400' : 'text-gray-400'">
          {{ remainingDailyInterviews === 0 ? '今日面试次数已用完' : '今日剩余面试次数' }} · 已完成 {{ interviewCount }} 场
        </div>
        <RouterLink
          to="/app/interview/setup"
          class="mt-4 inline-flex items-center gap-1.5 rounded-xl bg-gradient-to-r from-rose-400 to-orange-400 px-4 py-2 text-sm font-extrabold text-white shadow-sm transition-all hover:from-rose-500 hover:to-orange-500"
        >
          创建新面试
          <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M14 5l7 7m0 0l-7 7m7-7H3" />
          </svg>
        </RouterLink>
      </article>

      <article class="hover-card fade-in-up delay-300 flex flex-col items-center justify-center rounded-3xl border border-gray-50 bg-white p-6 text-center shadow-card sm:p-8">
        <h3 class="mb-4 text-sm font-bold text-gray-500">累计刷题时长</h3>
        <div class="relative mb-4">
          <div class="relative flex h-16 w-16 items-center justify-center rounded-full bg-emerald-50">
            <div class="absolute inset-0 rounded-full bg-emerald-400 opacity-20 blur-md" />
            <svg class="relative z-10 h-8 w-8 text-emerald-400" fill="currentColor" viewBox="0 0 20 20">
              <path fill-rule="evenodd" d="M10 18a8 8 0 100-16 8 8 0 000 16zm3.707-9.293a1 1 0 00-1.414-1.414L9 10.586 7.707 9.293a1 1 0 00-1.414 1.414l2 2a1 1 0 001.414 0l4-4z" clip-rule="evenodd" />
            </svg>
          </div>
        </div>
        <div class="text-3xl font-extrabold text-gray-900">
          <span v-if="loading" class="inline-block h-8 w-12 animate-pulse rounded-lg bg-gray-200" />
          <span v-else>{{ totalPracticeTimeMinutes }} <span class="text-sm font-bold text-gray-400">分钟</span></span>
        </div>
        <div class="mt-2 flex items-center justify-center gap-1 text-xs font-bold text-emerald-500">
          连续 {{ continuousDays }} 天
        </div>
      </article>
    </div>

    <div class="mb-8 grid grid-cols-1 gap-6 xl:grid-cols-3">
      <div class="xl:col-span-2">
        <WeeklyGoalCard
          :week="weekStats"
          :goal="weekGoal"
          :loading="weekLoading"
          :load-error="weekLoadError"
          :goal-load-error="!!todayError && !weekGoal"
          :saving="goalSaving"
          :error="goalError"
          @retry="retryWeekData"
          @save-goal="handleSaveGoal"
        />
      </div>
      <div class="fade-in-up flex flex-col gap-3">
        <RouterLink
          :to="continueLearningTo"
          class="hover-card rounded-3xl border border-gray-50 bg-white p-5 shadow-card transition-all"
        >
          <p class="text-xs font-bold text-gray-400">最近学习 · {{ recentLearning?.moduleName || '尚未开始' }}</p>
          <p class="mt-2 text-lg font-extrabold text-gray-900">{{ continueLearningText }}</p>
          <p v-if="recentLearning" class="mt-1 text-xs font-medium text-gray-400">
            已完成 {{ recentLearning.doneCount }}/{{ recentLearning.availableCount }} 道
          </p>
          <p v-else class="mt-1 text-xs font-medium text-gray-400">完成第一道题后这里会记住进度</p>
        </RouterLink>
        <div class="rounded-3xl border border-gray-50 bg-white p-5 shadow-card">
          <p class="mb-3 text-xs font-bold text-gray-400">快捷入口</p>
          <div class="grid grid-cols-2 gap-2 text-sm font-bold">
            <RouterLink to="/app/practice?favoritePage=1" class="rounded-xl bg-gray-50 px-3 py-2 text-gray-700 transition-colors hover:bg-rose-50 hover:text-rose-500">
              我的收藏
            </RouterLink>
            <RouterLink to="/app/mistakes" class="rounded-xl bg-gray-50 px-3 py-2 text-gray-700 transition-colors hover:bg-rose-50 hover:text-rose-500">
              错题本
            </RouterLink>
            <RouterLink to="/app/interview/setup" class="rounded-xl bg-gray-50 px-3 py-2 text-gray-700 transition-colors hover:bg-rose-50 hover:text-rose-500">
              面试额度 {{ remainingDailyInterviews }} 次
            </RouterLink>
            <RouterLink to="/app/resume-optimizer" class="rounded-xl bg-gray-50 px-3 py-2 text-gray-700 transition-colors hover:bg-rose-50 hover:text-rose-500">
              简历额度 {{ resumeRemaining ?? '—' }} 次
            </RouterLink>
          </div>
        </div>
      </div>
    </div>

    <div class="mb-10 grid grid-cols-1 gap-8 lg:grid-cols-2">
      <TodayTasksCard :tasks="tasks" :loading="todayLoading" :error="todayError" />
      <WeakPointsCard :weak-points="weakPoints" :loading="todayLoading" :error="todayError" />
    </div>

    <!-- 13-A 模块进度 -->
    <section class="fade-in-up mb-10">
      <div class="mb-5 flex items-center justify-between">
        <h2 class="text-xl font-extrabold text-gray-900">模块进度</h2>
        <RouterLink to="/app/practice" class="text-sm font-bold text-gray-500 transition-colors hover:text-rose-500">
          查看全部模块
        </RouterLink>
      </div>
      <div v-if="moduleProgress.length === 0" class="rounded-3xl border border-gray-50 bg-white p-10 text-center shadow-card">
        <p class="text-sm font-bold text-gray-500">暂无可练模块</p>
        <p class="mt-1 text-xs text-gray-400">题库上架新模块后会显示在这里</p>
      </div>
      <div v-else class="grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-3">
        <RouterLink
          v-for="item in moduleProgress"
          :key="item.moduleId"
          :to="`/app/practice/${item.moduleId}`"
          class="hover-card rounded-2xl border border-gray-50 bg-white p-4 shadow-card transition-all"
        >
          <div class="mb-2 flex items-center justify-between gap-2">
            <p class="truncate text-sm font-extrabold text-gray-900">{{ item.moduleName }}</p>
            <span class="flex-shrink-0 text-xs font-bold text-gray-400">{{ item.progressPercent }}%</span>
          </div>
          <div class="h-1.5 w-full overflow-hidden rounded-full bg-gray-100">
            <div class="h-full rounded-full bg-gradient-to-r from-rose-400 to-orange-400" :style="{ width: `${item.progressPercent}%` }" />
          </div>
          <p class="mt-2 text-xs font-medium text-gray-400">
            已完成 {{ item.doneCount }}/{{ item.availableCount }} 道 · {{ item.ctaType === 'CONTINUE' ? '继续练习' : '开始练习' }}
          </p>
        </RouterLink>
      </div>
    </section>

    <div class="mb-10 grid grid-cols-1 gap-8 xl:grid-cols-3">
      <div class="fade-in-up xl:col-span-1">
        <div class="flex h-full flex-col justify-between rounded-3xl border border-gray-50 bg-white p-6 shadow-card">
          <div>
            <div class="mb-4 inline-flex items-center gap-2 rounded-full bg-orange-50 px-3 py-1 text-xs font-extrabold text-orange-500">
              <span class="h-2 w-2 rounded-full bg-orange-400" />
              今日打卡
            </div>
            <h2 class="mb-2 text-2xl font-extrabold text-gray-900">连续学习 {{ continuousDays }} 天</h2>
            <p class="text-sm font-medium leading-relaxed text-gray-400">{{ checkinHint }}</p>
            <div
              v-if="hasCheckinReward"
              class="mt-4 inline-flex items-center gap-2 rounded-2xl border border-amber-200 bg-gradient-to-r from-amber-50 to-orange-50 px-4 py-2.5 text-sm font-extrabold text-amber-700 shadow-sm"
            >
              连续签到 7 天奖励已解锁：今日面试次数 +1
            </div>
          </div>
          <div class="mt-6 grid grid-cols-2 gap-3">
            <div class="rounded-2xl bg-emerald-50/70 px-4 py-3">
              <p class="mb-1 text-xs font-bold text-gray-500">今日状态</p>
              <p class="text-sm font-extrabold" :class="checkinStatusClass">{{ checkinStatusText }}</p>
            </div>
            <div class="rounded-2xl bg-rose-50/70 px-4 py-3">
              <p class="mb-1 text-xs font-bold text-gray-500">本月累计</p>
              <p class="text-sm font-extrabold text-rose-500">{{ monthCheckedCount }} 天</p>
            </div>
          </div>
          <button
            type="button"
            class="mt-6 w-full rounded-xl py-3 font-extrabold text-white shadow-sm shadow-rose-500/25 transition-colors"
            :class="loading ? 'cursor-wait bg-gray-300' : (checkedInToday ? 'cursor-not-allowed bg-gray-300' : 'bg-rose-500 hover:bg-rose-600')"
            :disabled="loading || checkedInToday || checkinSubmitting"
            @click="handleCheckin"
          >
            <span v-if="loading" class="inline-block h-5 w-16 animate-pulse rounded bg-white/30" />
            <span v-else>{{ checkinButtonText }}</span>
          </button>
        </div>
      </div>

      <div class="fade-in-up xl:col-span-2">
        <div class="rounded-3xl border border-gray-50 bg-white p-6 shadow-card">
          <div class="mb-5 flex items-center justify-between gap-3">
            <h2 class="text-xl font-extrabold text-gray-900">打卡历史</h2>
            <div class="flex items-center gap-2">
              <button
                type="button"
                class="rounded-lg border border-gray-100 px-2 py-1 text-sm font-bold text-gray-500 transition-colors hover:text-rose-500"
                aria-label="上个月"
                @click="changeMonth(-1)"
              >
                ‹
              </button>
              <span class="text-sm font-bold text-gray-400">{{ monthLabel }}</span>
              <button
                type="button"
                class="rounded-lg border border-gray-100 px-2 py-1 text-sm font-bold text-gray-500 transition-colors hover:text-rose-500 disabled:text-gray-300"
                :disabled="!canGoNextMonth"
                aria-label="下个月"
                @click="changeMonth(1)"
              >
                ›
              </button>
            </div>
          </div>
          <div class="mb-3 grid grid-cols-7 gap-2 text-center text-xs font-bold text-gray-400">
            <span v-for="label in weekLabels" :key="label">{{ label }}</span>
          </div>
          <div class="grid grid-cols-7 gap-2">
            <div
              v-for="(cell, index) in heatmapCells"
              :key="`cell-${index}-${cell.day ?? 'blank'}`"
              :class="getCellClass(cell)"
              :title="cell.day !== null ? (cell.checked ? '已打卡' : '未打卡') : undefined"
            >
              <span v-if="cell.day !== null">{{ cell.day }}</span>
            </div>
          </div>
          <div class="mt-5 flex items-center gap-3 text-xs font-bold text-gray-400">
            <span class="flex items-center gap-1.5"><span class="h-4 w-4 rounded bg-gray-50" />未打卡</span>
            <span class="flex items-center gap-1.5"><span class="h-4 w-4 rounded bg-rose-300" />已打卡</span>
            <span class="ml-auto">本月已打卡 {{ monthCheckedCount }} 天</span>
          </div>
          <p v-if="heatmapError" class="mt-3 text-xs font-bold text-orange-500">该月打卡数据读取失败，可切换月份重试</p>
        </div>
      </div>
    </div>

    <section class="fade-in-up">
      <div class="mb-5 flex items-center justify-between">
        <h2 class="text-xl font-extrabold text-gray-900">实战模拟</h2>
      </div>
      <div class="group relative flex flex-col justify-between overflow-hidden rounded-3xl border border-rose-100 bg-gradient-to-br from-rose-50 to-orange-50 p-8 shadow-card">
        <div class="absolute right-0 top-0 -mr-10 -mt-10 h-40 w-40 rounded-full bg-white opacity-40 blur-2xl transition-transform duration-700 group-hover:scale-125" />
        <div class="relative z-10">
          <div class="mb-4 inline-flex items-center gap-2 rounded-full bg-white/60 px-3 py-1 text-xs font-extrabold text-rose-600 shadow-sm backdrop-blur-sm">
            <span class="h-2 w-2 animate-pulse rounded-full bg-rose-500" />
            AI 面试官在线
          </div>
          <h3 class="mb-3 text-2xl font-extrabold text-gray-900">沉浸式逐问模拟面试</h3>
          <p class="mb-8 max-w-2xl text-sm font-medium leading-relaxed text-gray-600">
            提供您的意向岗位 JD 和简历，AI 将扮演资深面试官与您进行深度的一对一对话，真实还原大厂面试场景，精准指出薄弱点。
          </p>
        </div>
        <RouterLink
          to="/app/interview/setup"
          class="group/btn relative z-10 inline-flex w-fit items-center justify-center gap-2 rounded-xl border border-rose-100 bg-white px-6 py-3.5 text-center font-extrabold text-rose-600 shadow-md transition-all hover:-translate-y-1 hover:shadow-lg"
        >
          创建新面试
          <svg class="h-5 w-5 transition-transform group-hover/btn:translate-x-1" fill="none" stroke="currentColor" viewBox="0 0 24 24">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="3" d="M14 5l7 7m0 0l-7 7m7-7H3" />
          </svg>
        </RouterLink>
      </div>
    </section>
    <OnboardingGuide v-if="showOnboarding" @close="completeOnboarding" />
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
</style>
