<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import {
  checkinToday,
  dismissDashboardReminder,
  getCheckinHeatmap,
  getDashboardSummary,
  getDashboardToday,
  saveLearningGoal,
  type CheckinHeatmap,
  type DashboardLearningGoal,
  type DashboardRecentReport,
  type DashboardSummary,
  type DashboardToday,
  type DashboardWeekStats,
} from '@/api/modules/dashboard'
import { getResumeQuota } from '@/api/modules/interview'
import {
  buildHeatmapCells,
  formatActivityTime,
  formatMonthKey,
  recentLearningPath,
  reminderPath,
  type HeatCell,
} from '@/utils/dashboard'
import { showErrorToast, showSuccessToast } from '@/utils/toast'
import OnboardingGuide from '@/components/features/OnboardingGuide.vue'
import UserNavIcon from '@/components/layout/UserNavIcon.vue'
import WeeklyGoalCard from '@/features/dashboard/WeeklyGoalCard.vue'
import TodayTasksCard from '@/features/dashboard/TodayTasksCard.vue'
import RecentActivityCard from '@/features/dashboard/RecentActivityCard.vue'
import LearningOverview from '@/features/dashboard/LearningOverview.vue'
import { useOnboarding } from '@/composables/useOnboarding'

/**
 * 工作台（`/app/dashboard`）与学习概览（`/app/dashboard?view=overview`）——UIX-01 A02。
 *
 * 工作台首屏只保留 4 个主要内容块：继续学习主卡、本周目标+今日签到（含面试额度）、
 * 今日任务、最近活动（含需要加强）；模块进度、打卡日历、完整累计统计和全部薄弱知识点
 * 收进学习概览，复用同一批已加载数据，不重复请求接口。
 *
 * 状态口径保持既有语义：正确率无样本显示「暂无」而不是 0%；面试/简历额度读取失败
 * 显示失败提示与重试而不是 0 或满额；周数据/任务/最近活动读取失败分别提示并重试。
 * 首次加载不发起任何 AI 请求。
 */
const route = useRoute()
const authStore = useAuthStore()
const { shouldShow: showOnboarding, complete: completeOnboarding } = useOnboarding()

const isOverview = computed(() => route.query.view === 'overview')

const monthKey = ref(formatMonthKey(new Date()))
const loading = ref(true)
const summaryLoading = ref(true)
const summaryError = ref('')
const summary = ref<DashboardSummary | null>(null)
const today = ref<DashboardToday | null>(null)
const todayLoading = ref(true)
const todayError = ref('')
const heatmap = ref<CheckinHeatmap | null>(null)
const heatmapLoading = ref(true)
const heatmapError = ref(false)
const checkedDays = ref<number[]>([])
const checkedInToday = ref(false)
const checkinSubmitting = ref(false)
const goalSaving = ref(false)
const goalError = ref('')
const reminderDismissing = ref(false)
const reminderHidden = ref(false)
const resumeRemaining = ref<number | null>(null)
const resumeQuotaFailed = ref(false)

const weekGoal = computed<DashboardLearningGoal | null>(() => today.value?.goal ?? null)
const weekStats = computed<DashboardWeekStats | null>(() => today.value?.week ?? summary.value?.week ?? null)
const weekLoading = computed(() => summaryLoading.value || todayLoading.value)
const weekLoadError = computed(() => !weekStats.value && !!(summaryError.value || todayError.value))
const goalLoadError = computed(() => !!todayError.value && !weekGoal.value)
const tasks = computed(() => today.value?.tasks ?? [])
const weakPoints = computed(() => today.value?.weakPoints ?? [])
const recentLearning = computed(() => today.value?.recentLearning ?? null)
const reminder = computed(() => (reminderHidden.value ? null : (today.value?.reminder ?? null)))

/** UX-01：未处理复盘提醒已占据顶部操作位，最近活动不再重复同一场报告 */
const activityReport = computed<DashboardRecentReport | null>(() => {
  const recent = today.value?.recentReport ?? null
  const activeReminder = reminder.value
  if (!recent) return null
  if (activeReminder && activeReminder.sessionId === recent.sessionId) return null
  return recent
})

const interviewCount = computed(() => summary.value?.interviewCount ?? 0)
const interviewQuotaAvailable = computed(
  () =>
    !!summary.value &&
    summary.value.interviewQuotaAvailable !== false &&
    typeof summary.value.remainingDailyInterviews === 'number',
)
const remainingDailyInterviews = computed(() => summary.value?.remainingDailyInterviews ?? 0)
const maxDailyInterviews = computed(() => summary.value?.maxDailyInterviews ?? 6)
const continuousDays = computed(() => summary.value?.continuousCheckinDays ?? 0)
const monthCheckedCount = computed(() => checkedDays.value.length)

const monthLabel = computed(() => {
  const [year, month] = monthKey.value.split('-')
  return `${year} 年 ${month} 月`
})
const canGoNextMonth = computed(() => monthKey.value < formatMonthKey(new Date()))
const hasCheckinReward = computed(() => continuousDays.value >= 7)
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
const heatmapCells = computed<HeatCell[]>(() => buildHeatmapCells(monthKey.value, checkedDays.value))
const checkinButtonText = computed(() => (checkedInToday.value ? '今日已打卡' : '立即打卡'))
const checkinStatusText = computed(() => (checkedInToday.value ? '已打卡' : '待打卡'))

const continueLearningTo = computed(() => recentLearningPath(recentLearning.value))
const continueLearningText = computed(() => {
  if (!recentLearning.value) return '从题库开始第一题'
  return recentLearning.value.questionId ? '继续下一题' : '模块已全部完成'
})
const recentLearningPercent = computed(() => {
  const recent = recentLearning.value
  if (!recent || recent.availableCount <= 0) return 0
  return Math.max(0, Math.min(100, Math.round((recent.doneCount / recent.availableCount) * 100)))
})
const recentLearningTime = computed(
  () => formatActivityTime(recentLearning.value?.answeredAt) || '学习时间未知',
)
const reminderTime = computed(
  () => formatActivityTime(reminder.value?.finishedAt) || '完成时间未知',
)

const greetingText = computed(() => {
  const hour = new Date().getHours()
  if (hour < 12) return '上午好'
  if (hour < 18) return '下午好'
  return '晚上好'
})
const dateText = computed(() => {
  const now = new Date()
  const weeks = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
  return `${now.getMonth() + 1} 月 ${now.getDate()} 日 ${weeks[now.getDay()]}`
})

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
  heatmapLoading.value = true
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
  } finally {
    heatmapLoading.value = false
  }
}

async function loadResumeQuota() {
  try {
    const data = await getResumeQuota()
    resumeRemaining.value = data.totalRemaining ?? data.remainingResumeOptimizations ?? null
    resumeQuotaFailed.value = false
  } catch {
    resumeRemaining.value = null
    resumeQuotaFailed.value = true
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

const overviewLink = computed(() => ({ path: '/app/dashboard', query: { view: 'overview' } }))

onMounted(async () => {
  try {
    await Promise.all([loadSummary(), loadToday(), loadHeatmap(), loadResumeQuota()])
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <LearningOverview
    v-if="isOverview"
    :summary="summary"
    :summary-loading="summaryLoading"
    :summary-error="summaryError"
    :today="today"
    :today-loading="todayLoading"
    :today-error="todayError"
    :resume-remaining="resumeRemaining"
    :resume-quota-failed="resumeQuotaFailed"
    :heatmap="heatmap"
    :heatmap-loading="heatmapLoading"
    :heatmap-error="heatmapError"
    :month-key="monthKey"
    :month-label="monthLabel"
    :can-go-next-month="canGoNextMonth"
    :heatmap-cells="heatmapCells"
    :month-checked-count="monthCheckedCount"
    :week-goal="weekGoal"
    :week-loading="weekLoading"
    :week-load-error="weekLoadError"
    :goal-load-error="goalLoadError"
    :goal-saving="goalSaving"
    :goal-error="goalError"
    @retry-week="retryWeekData"
    @retry-summary="loadSummary"
    @retry-heatmap="loadHeatmap"
    @save-goal="handleSaveGoal"
    @change-month="changeMonth"
  />

  <main v-else class="ui-page">
    <!-- 页头 -->
    <div class="mb-5 flex flex-wrap items-end justify-between gap-3">
      <div>
        <h1 class="ui-page-title">{{ greetingText }}，{{ authStore.displayName || '同学' }}</h1>
        <p class="ui-page-sub">今天也一起进步吧 · {{ dateText }}</p>
      </div>
    </div>

    <!-- 复盘提醒（13-D）：同一场报告的查看与关闭入口只在这里出现一次 -->
    <div
      v-if="reminder"
      class="mb-5 flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-violet-200 bg-violet-50 p-4"
    >
      <div class="min-w-0">
        <p class="m-0 text-sm font-extrabold text-violet-800">
          刚完成的面试可以复盘一下
          <span
            v-if="reminder.totalScore != null"
            class="ml-1 rounded-full bg-white px-2 py-0.5 text-xs font-extrabold text-violet-800"
          >
            {{ Math.round(reminder.totalScore) }} 分
          </span>
        </p>
        <p class="m-0 mt-1 truncate text-xs font-medium text-gray-600">
          {{ reminder.title || '模拟面试' }} · {{ reminderTime }}
        </p>
      </div>
      <div class="flex flex-wrap items-center gap-2">
        <RouterLink
          :to="reminderPath(reminder.sessionId)"
          class="inline-flex min-h-[44px] items-center rounded-xl bg-violet-700 px-4 py-2 text-sm font-extrabold text-white shadow-sm transition-colors hover:bg-violet-800"
        >
          查看报告
        </RouterLink>
        <button
          type="button"
          class="ui-btn-secondary ui-btn-sm"
          :disabled="reminderDismissing"
          @click="handleDismissReminder"
        >
          {{ reminderDismissing ? '关闭中…' : '关闭提醒' }}
        </button>
      </div>
    </div>

    <!-- 累计数据读取失败：独立提示 + 重试，不伪装为 0 -->
    <p
      v-if="summaryError"
      class="mb-5 flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-red-200 bg-red-50 p-4 text-sm font-bold text-red-700"
      role="alert"
    >
      <span>累计数据加载失败：{{ summaryError }}</span>
      <button type="button" class="ui-btn-secondary ui-btn-sm" :disabled="summaryLoading" @click="loadSummary">
        {{ summaryLoading ? '重试中…' : '重试' }}
      </button>
    </p>

    <!-- 首屏 4 块：桌面左右两列（继续学习 → 今日任务 / 目标签到 → 最近活动）；移动端按 DOM 顺序 继续学习 → 今日任务 → 目标签到 → 最近活动 -->
    <div class="grid grid-cols-1 gap-5 lg:grid-cols-12 lg:items-start">
      <div class="flex min-w-0 flex-col gap-5 lg:col-span-7">
      <!-- ① 继续学习 -->
      <section class="ui-card-hero" aria-label="继续学习">
        <div
          class="pointer-events-none absolute -right-10 -top-10 h-48 w-48 rounded-full bg-white/60 blur-2xl"
          aria-hidden="true"
        />
        <div v-if="todayLoading && !today" class="relative" aria-hidden="true">
          <div class="ui-skeleton h-6 w-24 rounded-full bg-white/70"></div>
          <div class="ui-skeleton mt-4 h-8 w-3/5 bg-white/70"></div>
          <div class="ui-skeleton mt-3 h-4 w-2/5 bg-white/70"></div>
          <div class="ui-skeleton mt-4 h-2.5 w-full bg-white/70"></div>
          <div class="mt-4 flex items-center justify-between">
            <div class="ui-skeleton h-4 w-32 bg-white/70"></div>
            <div class="ui-skeleton h-11 w-32 bg-white/70"></div>
          </div>
        </div>
        <div v-else-if="todayError && !today" class="relative">
          <span class="inline-flex items-center gap-1.5 rounded-full border border-rose-200 bg-white/80 px-2.5 py-1 text-xs font-extrabold text-rose-700">
            <UserNavIcon name="play" size="sm" />
            继续学习
          </span>
          <h2 class="m-0 mt-3.5 text-2xl font-extrabold tracking-tight text-gray-900">
            暂时无法读取最近学习
          </h2>
          <p class="m-0 mt-1.5 text-sm font-medium text-gray-600">
            今日看板加载失败，未显示为「尚未开始」或 0 道
          </p>
          <div class="mt-4 flex flex-wrap items-center justify-between gap-3">
            <span class="text-xs font-bold text-red-700">最近学习读取失败</span>
            <button
              type="button"
              class="ui-btn-primary"
              :disabled="weekLoading"
              @click="retryWeekData"
            >
              {{ weekLoading ? '读取中…' : '重试' }}
            </button>
          </div>
        </div>
        <div v-else-if="recentLearning" class="relative">
          <span class="inline-flex items-center gap-1.5 rounded-full border border-rose-200 bg-white/80 px-2.5 py-1 text-xs font-extrabold text-rose-700">
            <UserNavIcon name="play" size="sm" />
            继续学习
          </span>
          <h2 class="m-0 mt-3.5 truncate text-2xl font-extrabold tracking-tight text-gray-900">
            {{ recentLearning.moduleName || '最近学习' }}
          </h2>
          <p class="m-0 mt-1.5 text-sm font-medium text-gray-600">
            {{ recentLearningTime }} · 已完成 {{ recentLearning.doneCount }}/{{ recentLearning.availableCount }} 道
          </p>
          <div
            class="mt-4 h-2.5 w-full overflow-hidden rounded-full bg-white/80"
            role="progressbar"
            :aria-valuenow="recentLearningPercent"
            aria-valuemin="0"
            aria-valuemax="100"
            :aria-label="`${recentLearning.moduleName || '最近学习'} 完成进度`"
          >
            <div
              class="h-full rounded-full bg-gradient-to-r from-rose-600 to-orange-700"
              :style="{ width: `${recentLearningPercent}%` }"
            />
          </div>
          <div class="mt-4 flex flex-wrap items-center justify-between gap-3">
            <span class="text-xs font-extrabold text-gray-700">
              最近学习模块完成 {{ recentLearningPercent }}%
            </span>
            <RouterLink :to="continueLearningTo" class="ui-btn-primary">
              {{ continueLearningText }}
              <UserNavIcon name="arrowRight" size="sm" />
            </RouterLink>
          </div>
        </div>
        <div v-else class="relative">
          <span class="inline-flex items-center gap-1.5 rounded-full border border-rose-200 bg-white/80 px-2.5 py-1 text-xs font-extrabold text-rose-700">
            <UserNavIcon name="play" size="sm" />
            继续学习
          </span>
          <h2 class="m-0 mt-3.5 text-2xl font-extrabold tracking-tight text-gray-900">
            从题库开始第一题
          </h2>
          <p class="m-0 mt-1.5 text-sm font-medium text-gray-600">
            完成第一道题后，这里会记住你的学习进度
          </p>
          <div class="mt-4 flex flex-wrap items-center justify-between gap-3">
            <span class="text-xs font-bold text-gray-700">还没有学习记录</span>
            <RouterLink to="/app/practice" class="ui-btn-primary">
              去题库练习
              <UserNavIcon name="arrowRight" size="sm" />
            </RouterLink>
          </div>
        </div>
      </section>
        <TodayTasksCard
          :tasks="tasks"
          :loading="todayLoading && !today"
          :error="!today && !todayLoading ? todayError : ''"
          @retry="retryWeekData"
        />
      </div>
      <div class="flex min-w-0 flex-col gap-5 lg:col-span-5">
        <!-- ② 本周目标 + 今日签到（+ 面试额度摘要） -->
        <WeeklyGoalCard
          variant="compact"
          :week="weekStats"
          :goal="weekGoal"
          :loading="weekLoading"
          :load-error="weekLoadError"
          :goal-load-error="goalLoadError"
          :saving="goalSaving"
          :error="goalError"
          @retry="retryWeekData"
          @save-goal="handleSaveGoal"
        >
          <div class="mt-4 border-t border-gray-100 pt-4">
            <div class="flex items-start gap-3">
              <span
                class="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-amber-50 text-amber-800"
                aria-hidden="true"
              >
                <UserNavIcon name="calendar" />
              </span>
              <div class="min-w-0 flex-1">
                <div v-if="loading && !summary" class="ui-skeleton h-5 w-36" aria-hidden="true"></div>
                <template v-else-if="summaryError && !summary">
                  <h3 class="m-0 text-base font-extrabold text-gray-900">连续学习记录读取失败</h3>
                  <p class="m-0 mt-0.5 text-xs font-medium leading-relaxed text-gray-600">
                    累计数据读取失败，未显示为「连续 0 天」
                  </p>
                </template>
                <template v-else>
                  <h3 class="m-0 text-base font-extrabold text-gray-900">连续学习 {{ continuousDays }} 天</h3>
                  <p class="m-0 mt-0.5 text-xs font-medium leading-relaxed text-gray-600">{{ checkinHint }}</p>
                </template>
              </div>
              <span
                v-if="!((loading && !summary) || (summaryError && !summary))"
                class="ui-chip shrink-0"
                :class="checkedInToday ? 'bg-emerald-50 text-emerald-700' : 'bg-amber-50 text-amber-800'"
              >
                {{ checkinStatusText }}
              </span>
            </div>

            <div
              v-if="hasCheckinReward"
              class="mt-3 rounded-xl border border-amber-200 bg-amber-50 px-3 py-2 text-xs font-bold text-amber-800"
            >
              连续签到 7 天奖励已解锁：今日面试次数 +1
            </div>

            <button
              type="button"
              class="mt-3 w-full rounded-xl px-4 py-3 text-sm font-extrabold text-white shadow-sm transition-colors"
              :class="
                checkedInToday || checkinSubmitting
                  ? 'cursor-not-allowed bg-gray-500'
                  : 'bg-rose-600 hover:bg-rose-700'
              "
              :disabled="checkedInToday || checkinSubmitting"
              @click="handleCheckin"
            >
              <span v-if="loading && !summary" class="inline-block h-5 w-16 animate-pulse rounded bg-white/40" />
              <span v-else>{{ checkinSubmitting ? '打卡中…' : checkinButtonText }}</span>
            </button>

            <!-- 今日面试额度：成功 / 用完 / 读取失败分别展示 -->
            <div class="mt-3 flex flex-wrap items-center justify-between gap-2 rounded-xl bg-gray-50 px-3 py-2 text-xs font-bold">
              <template v-if="summaryLoading && !summary">
                <div class="ui-skeleton h-4 w-40" aria-hidden="true"></div>
              </template>
              <template v-else-if="!interviewQuotaAvailable">
                <span class="text-amber-800">面试额度读取失败</span>
                <button
                  type="button"
                  class="inline-flex min-h-[36px] items-center text-amber-800 underline underline-offset-2 hover:text-amber-900 disabled:opacity-60"
                  :disabled="summaryLoading"
                  @click="loadSummary"
                >
                  点击重试
                </button>
              </template>
              <template v-else>
                <span class="flex flex-wrap items-center gap-x-1.5 gap-y-0.5">
                  <span :class="remainingDailyInterviews === 0 ? 'text-red-700' : 'text-gray-700'">
                    {{
                      remainingDailyInterviews === 0
                        ? '今日面试次数已用完'
                        : `今日剩余 ${remainingDailyInterviews} / ${maxDailyInterviews} 次`
                    }}
                  </span>
                  <span class="text-gray-600">· 累计完成 {{ interviewCount }} 场</span>
                </span>
                <RouterLink
                  to="/app/interview/setup"
                  class="inline-flex min-h-[36px] items-center text-rose-700 hover:text-rose-800 hover:underline"
                >
                  去面试
                </RouterLink>
              </template>
            </div>

            <RouterLink
              :to="overviewLink"
              class="mt-3 inline-flex min-h-[36px] items-center gap-1 text-xs font-bold text-rose-700 hover:text-rose-800 hover:underline"
            >
              查看学习概览与打卡日历
              <UserNavIcon name="chevronRight" size="sm" />
            </RouterLink>
          </div>
        </WeeklyGoalCard>
        <RecentActivityCard
          :report="activityReport"
          :recent-learning="recentLearning"
          :weak-points="weakPoints"
          :loading="todayLoading && !today"
          :error="!today && !todayLoading ? todayError : ''"
          :has-reminder="!!reminder"
          @retry="retryWeekData"
        />
      </div>
    </div>

    <OnboardingGuide v-if="showOnboarding" @close="completeOnboarding" />
  </main>
</template>
