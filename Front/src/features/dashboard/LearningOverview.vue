<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type {
  DashboardLearningGoal,
  DashboardSummary,
  DashboardToday,
  DashboardWeekStats,
  CheckinHeatmap,
} from '@/api/modules/dashboard'
import {
  OVERVIEW_MODULE_LIMIT,
  buildOverviewDirectionOptions,
  filterOverviewModulesByDirection,
  formatWeekRange,
  overviewModuleContext,
  sortOverviewModules,
  type HeatCell,
} from '@/utils/dashboard'
import WeeklyGoalCard from '@/features/dashboard/WeeklyGoalCard.vue'
import WeakPointsCard from '@/features/dashboard/WeakPointsCard.vue'
import UserNavIcon from '@/components/layout/UserNavIcon.vue'

/**
 * 学习概览（`/app/dashboard?view=overview`，UIX-01 A02）。
 *
 * 承载完整统计、模块进度、打卡日历与薄弱知识点；数据全部复用工作台已加载状态，
 * 本组件不发起任何请求。真实零值、暂无样本、读取失败分别展示：
 * - 无有效作答时正确率显示「暂无」而不是 0%；
 * - 额度/累计/打卡读取失败显示「—」或失败提示与重试，不伪装为 0。
 */
const props = defineProps<{
  summary: DashboardSummary | null
  summaryLoading: boolean
  summaryError: string
  today: DashboardToday | null
  todayLoading: boolean
  todayError: string
  resumeRemaining: number | null
  resumeQuotaFailed: boolean
  heatmap: CheckinHeatmap | null
  heatmapLoading: boolean
  heatmapError: boolean
  monthKey: string
  monthLabel: string
  canGoNextMonth: boolean
  heatmapCells: HeatCell[]
  monthCheckedCount: number
  weekGoal: DashboardLearningGoal | null
  weekLoading: boolean
  weekLoadError: boolean
  goalLoadError: boolean
  goalSaving: boolean
  goalError: string
}>()

const emit = defineEmits<{
  (e: 'retry-week'): void
  (e: 'retry-summary'): void
  (e: 'retry-heatmap'): void
  (e: 'save-goal', value: number): void
  (e: 'change-month', delta: number): void
}>()

const weekLabels = ['一', '二', '三', '四', '五', '六', '日']

const weekStats = computed<DashboardWeekStats | null>(() => props.today?.week ?? props.summary?.week ?? null)
const moduleProgress = computed(() => props.today?.moduleProgress ?? [])
const weakPoints = computed(() => props.today?.weakPoints ?? [])
const weekRange = computed(() => formatWeekRange(weekStats.value))

/** 模块进度默认只展示 6 个（最近学习/正在学习优先），按方向筛选与展开全部均按需触发 */
const activeDirection = ref<string>('all')
const modulesExpanded = ref(false)
const sortedModules = computed(() =>
  sortOverviewModules(moduleProgress.value, props.today?.recentLearning?.moduleId),
)
const directionOptions = computed(() => buildOverviewDirectionOptions(sortedModules.value))
const filteredModules = computed(() =>
  filterOverviewModulesByDirection(sortedModules.value, activeDirection.value),
)
const visibleModules = computed(() =>
  modulesExpanded.value ? filteredModules.value : filteredModules.value.slice(0, OVERVIEW_MODULE_LIMIT),
)
const hasMoreModules = computed(() => filteredModules.value.length > OVERVIEW_MODULE_LIMIT)

watch(directionOptions, (options) => {
  if (activeDirection.value !== 'all' && !options.some((option) => option.code === activeDirection.value)) {
    activeDirection.value = 'all'
  }
})

function selectDirection(code: string) {
  if (activeDirection.value === code) return
  activeDirection.value = code
  modulesExpanded.value = false
}

const doneQuestionCount = computed(() => props.summary?.doneQuestionCount ?? 0)
const totalPracticeCount = computed(() => props.summary?.totalPracticeCount ?? 0)
const correctRateText = computed(() => {
  if (!props.summary || totalPracticeCount.value <= 0) return '暂无'
  return `${Math.round((props.summary.correctRate ?? 0) * 100)}%`
})
const totalPracticeTime = computed(() => props.summary?.totalPracticeTimeMinutes ?? 0)
const continuousDays = computed(() => props.summary?.continuousCheckinDays ?? 0)

const quotaAvailable = computed(
  () =>
    !!props.summary &&
    props.summary.interviewQuotaAvailable !== false &&
    typeof props.summary.remainingDailyInterviews === 'number',
)
const remainingInterviews = computed(() => props.summary?.remainingDailyInterviews ?? 0)
const maxInterviews = computed(() => props.summary?.maxDailyInterviews ?? 0)
const interviewCount = computed(() => props.summary?.interviewCount ?? 0)
const quotaFoot = computed(() => {
  if (remainingInterviews.value <= 0) return `今日面试次数已用完 · 累计完成 ${interviewCount.value} 场`
  return `累计完成 ${interviewCount.value} 场`
})

const resumeFoot = computed(() => {
  if (props.resumeQuotaFailed) return '额度读取失败'
  if (props.resumeRemaining === null) return '暂无可展示额度'
  return '今日剩余'
})
const checkedCellClass = 'bg-rose-600 text-white'
const uncheckedCellClass = 'bg-gray-50 text-gray-700'
</script>

<template>
  <main class="ui-page">
    <RouterLink to="/app/dashboard" class="ui-link mb-3 text-gray-700 hover:text-rose-700">
      <UserNavIcon name="arrowLeft" size="sm" />
      返回工作台
    </RouterLink>

    <div class="ui-page-head">
      <div>
        <h1 class="ui-page-title">学习概览</h1>
        <p class="ui-page-sub">累计与本周学习数据、模块进度、打卡日历和薄弱知识点</p>
      </div>
      <span class="ui-chip bg-white text-gray-700 shadow-card">
        {{ weekRange ? `本周 ${weekRange}` : '本周' }} · 累计截至今天
      </span>
    </div>

    <!-- 统计卡 -->
    <div class="mb-5 grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-5">
      <!-- 已刷题目 -->
      <div class="ui-card-stat">
        <p class="m-0 text-xs font-bold text-gray-600">已刷题目</p>
        <div v-if="summaryLoading && !summary" class="mt-2 space-y-2" aria-hidden="true">
          <div class="ui-skeleton h-7 w-16"></div>
          <div class="ui-skeleton h-3 w-24"></div>
        </div>
        <template v-else-if="summary">
          <p class="m-0 mt-1 text-2xl font-extrabold tracking-tight text-gray-900">
            {{ doneQuestionCount }} <span class="text-xs font-bold text-gray-600">道</span>
          </p>
          <p class="m-0 mt-1 text-xs font-medium text-gray-600">
            正确率 {{ correctRateText }}
            <template v-if="totalPracticeCount > 0"> · 有效作答 {{ totalPracticeCount }} 次</template>
          </p>
        </template>
        <template v-else>
          <p class="m-0 mt-1 text-2xl font-extrabold text-gray-500">—</p>
          <p class="m-0 mt-1 text-xs font-medium text-red-700">累计数据读取失败</p>
        </template>
      </div>

      <!-- 累计时长 -->
      <div class="ui-card-stat">
        <p class="m-0 text-xs font-bold text-gray-600">累计刷题时长</p>
        <div v-if="summaryLoading && !summary" class="mt-2 space-y-2" aria-hidden="true">
          <div class="ui-skeleton h-7 w-16"></div>
          <div class="ui-skeleton h-3 w-20"></div>
        </div>
        <template v-else-if="summary">
          <p class="m-0 mt-1 text-2xl font-extrabold tracking-tight text-gray-900">
            {{ totalPracticeTime }} <span class="text-xs font-bold text-gray-600">分钟</span>
          </p>
          <p class="m-0 mt-1 text-xs font-medium text-gray-600">来自练习计时</p>
        </template>
        <template v-else>
          <p class="m-0 mt-1 text-2xl font-extrabold text-gray-500">—</p>
          <p class="m-0 mt-1 text-xs font-medium text-red-700">累计数据读取失败</p>
        </template>
      </div>

      <!-- 连续学习 -->
      <div class="ui-card-stat">
        <p class="m-0 text-xs font-bold text-gray-600">连续学习</p>
        <div v-if="summaryLoading && !summary" class="mt-2 space-y-2" aria-hidden="true">
          <div class="ui-skeleton h-7 w-12"></div>
          <div class="ui-skeleton h-3 w-20"></div>
        </div>
        <template v-else-if="summary">
          <p class="m-0 mt-1 text-2xl font-extrabold tracking-tight text-amber-800">
            {{ continuousDays }} <span class="text-xs font-bold text-gray-600">天</span>
          </p>
          <p class="m-0 mt-1 text-xs font-medium text-gray-600">
            <template v-if="heatmapError">本月打卡数据读取失败</template>
            <template v-else>本月已打卡 {{ monthCheckedCount }} 天</template>
          </p>
        </template>
        <template v-else>
          <p class="m-0 mt-1 text-2xl font-extrabold text-gray-500">—</p>
          <p class="m-0 mt-1 text-xs font-medium text-red-700">累计数据读取失败</p>
        </template>
      </div>

      <!-- 今日面试剩余（与累计完成场次分开表述，避免与今日额度混淆） -->
      <div class="ui-card-stat">
        <p class="m-0 text-xs font-bold text-gray-600">今日面试剩余</p>
        <div v-if="summaryLoading && !summary" class="mt-2 space-y-2" aria-hidden="true">
          <div class="ui-skeleton h-7 w-16"></div>
          <div class="ui-skeleton h-3 w-20"></div>
        </div>
        <template v-else-if="quotaAvailable">
          <p class="m-0 mt-1 text-2xl font-extrabold tracking-tight text-violet-700">
            {{ remainingInterviews }}
            <span class="text-xs font-bold text-gray-600">/ {{ maxInterviews }} 次</span>
          </p>
          <p class="m-0 mt-1 text-xs font-medium" :class="remainingInterviews <= 0 ? 'text-red-700' : 'text-gray-600'">
            {{ quotaFoot }}
          </p>
        </template>
        <template v-else>
          <p class="m-0 mt-1 text-2xl font-extrabold text-gray-500">—</p>
          <p class="m-0 mt-1 flex flex-wrap items-center gap-1 text-xs font-bold text-red-700">
            面试额度读取失败
            <button
              type="button"
              class="inline-flex min-h-[28px] items-center underline underline-offset-2 hover:text-red-800 disabled:opacity-60"
              :disabled="summaryLoading"
              @click="emit('retry-summary')"
            >
              点击重试
            </button>
          </p>
        </template>
      </div>

      <!-- 简历优化额度 -->
      <div class="ui-card-stat">
        <p class="m-0 text-xs font-bold text-gray-600">简历优化额度</p>
        <template v-if="resumeQuotaFailed || resumeRemaining === null">
          <p class="m-0 mt-1 text-2xl font-extrabold text-gray-500">—</p>
          <p
            class="m-0 mt-1 text-xs font-medium"
            :class="resumeQuotaFailed ? 'text-red-700' : 'text-gray-600'"
          >
            {{ resumeFoot }}
          </p>
        </template>
        <template v-else>
          <p class="m-0 mt-1 text-2xl font-extrabold tracking-tight text-emerald-700">
            {{ resumeRemaining }} <span class="text-xs font-bold text-gray-600">次</span>
          </p>
          <p class="m-0 mt-1 text-xs font-medium text-gray-600">{{ resumeFoot }}</p>
        </template>
      </div>
    </div>

    <!-- 本周学习与周目标 -->
    <div class="mb-5">
      <WeeklyGoalCard
        variant="full"
        :week="weekStats"
        :goal="weekGoal"
        :loading="weekLoading"
        :load-error="weekLoadError"
        :goal-load-error="goalLoadError"
        :saving="goalSaving"
        :error="goalError"
        @retry="emit('retry-week')"
        @save-goal="emit('save-goal', $event)"
      />
    </div>

    <!-- 模块进度 -->
    <section class="ui-card-feature mb-5">
      <div class="mb-4 flex flex-wrap items-start justify-between gap-2">
        <div>
          <h2 class="ui-section-title">模块进度</h2>
          <p class="ui-section-sub">
            默认展示最近学习或正在学习的 6 个模块
            <template v-if="moduleProgress.length > 0"> · 当前方向共 {{ filteredModules.length }} 个</template>
          </p>
        </div>
        <RouterLink to="/app/practice" class="ui-link text-xs">去题库</RouterLink>
      </div>
      <div v-if="todayLoading && !today" class="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3" aria-hidden="true">
        <div v-for="index in 6" :key="`module-skeleton-${index}`" class="ui-skeleton h-[86px]"></div>
      </div>
      <div
        v-else-if="todayError && !today"
        class="ui-error-box flex flex-wrap items-center justify-between gap-3"
        role="alert"
      >
        <span>模块进度读取失败，请稍后重试。</span>
        <button type="button" class="ui-btn-secondary ui-btn-sm" @click="emit('retry-week')">重试</button>
      </div>
      <div v-else-if="moduleProgress.length === 0" class="ui-empty-box">
        <p class="m-0 text-sm font-extrabold text-gray-700">暂无可练模块</p>
        <p class="m-0 mt-1 text-xs font-medium text-gray-600">题库上架新模块后会显示在这里</p>
      </div>
      <template v-else>
        <div
          v-if="directionOptions.length > 0"
          class="mb-3 flex flex-wrap items-center gap-2"
          role="group"
          aria-label="按学习方向筛选模块"
        >
          <span class="text-xs font-bold text-gray-600">学习方向</span>
          <button
            type="button"
            class="inline-flex min-h-[36px] items-center rounded-xl border px-3 py-1.5 text-xs font-bold transition-colors"
            :class="
              activeDirection === 'all'
                ? 'border-rose-200 bg-rose-50 text-rose-700'
                : 'border-gray-200 bg-white text-gray-600 hover:bg-rose-50/60 hover:text-rose-700'
            "
            :aria-pressed="activeDirection === 'all'"
            @click="selectDirection('all')"
          >
            全部
          </button>
          <button
            v-for="option in directionOptions"
            :key="option.code"
            type="button"
            class="inline-flex min-h-[36px] items-center rounded-xl border px-3 py-1.5 text-xs font-bold transition-colors"
            :class="
              activeDirection === option.code
                ? 'border-rose-200 bg-rose-50 text-rose-700'
                : 'border-gray-200 bg-white text-gray-600 hover:bg-rose-50/60 hover:text-rose-700'
            "
            :data-direction="option.code"
            :aria-pressed="activeDirection === option.code"
            @click="selectDirection(option.code)"
          >
            {{ option.name }}
          </button>
        </div>
        <div class="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3">
          <RouterLink
            v-for="item in visibleModules"
            :key="item.moduleId"
            :to="`/app/practice/${item.moduleId}`"
            class="block rounded-2xl border border-gray-100 bg-white p-3.5 transition-shadow hover:shadow-raised"
            :title="overviewModuleContext(item) ? `${item.moduleName} · ${overviewModuleContext(item)}` : item.moduleName"
          >
            <div class="mb-1.5 flex items-start justify-between gap-2">
              <div class="min-w-0">
                <p
                  v-if="overviewModuleContext(item)"
                  class="m-0 mb-0.5 truncate text-[11px] font-bold text-gray-500"
                >
                  {{ overviewModuleContext(item) }}
                </p>
                <span class="block truncate text-sm font-extrabold text-gray-900">{{ item.moduleName }}</span>
              </div>
              <span class="shrink-0 text-xs font-bold text-gray-600">{{ item.progressPercent }}%</span>
            </div>
            <div class="h-1.5 w-full overflow-hidden rounded-full bg-gray-100">
              <div
                class="h-full rounded-full bg-gradient-to-r from-rose-500 to-orange-600"
                :style="{ width: `${Math.max(0, Math.min(100, item.progressPercent))}%` }"
              />
            </div>
            <p class="m-0 mt-2 text-xs font-medium text-gray-600">
              已完成 {{ item.doneCount }}/{{ item.availableCount }} 道 ·
              {{ item.ctaType === 'CONTINUE' ? '继续练习' : '开始练习' }}
            </p>
          </RouterLink>
        </div>
        <div
          v-if="hasMoreModules"
          class="mt-3 flex flex-wrap items-center justify-between gap-2"
        >
          <span class="text-xs font-medium text-gray-600">
            已显示 {{ visibleModules.length }} / {{ filteredModules.length }} 个模块
          </span>
          <button
            type="button"
            class="ui-btn-secondary ui-btn-sm"
            :aria-expanded="modulesExpanded"
            @click="modulesExpanded = !modulesExpanded"
          >
            {{ modulesExpanded ? `收起，仅看 ${OVERVIEW_MODULE_LIMIT} 个` : `查看全部模块（${filteredModules.length}）` }}
          </button>
        </div>
      </template>
    </section>

    <!-- 打卡日历 + 薄弱知识点 -->
    <div class="grid grid-cols-1 gap-5 lg:grid-cols-2">
      <section class="ui-card-feature">
        <div class="mb-4 flex flex-wrap items-start justify-between gap-2">
          <div>
            <h2 class="ui-section-title">打卡日历</h2>
            <p class="ui-section-sub">{{ monthLabel }}</p>
          </div>
          <div class="flex items-center gap-1.5">
            <button
              type="button"
              class="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-gray-200 bg-white text-gray-700 transition-colors hover:bg-rose-50 hover:text-rose-700"
              aria-label="上个月"
              @click="emit('change-month', -1)"
            >
              <UserNavIcon name="chevronLeft" size="sm" />
            </button>
            <button
              type="button"
              class="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-gray-200 bg-white text-gray-700 transition-colors hover:bg-rose-50 hover:text-rose-700 disabled:cursor-not-allowed disabled:opacity-40 disabled:hover:bg-white"
              :disabled="!canGoNextMonth"
              aria-label="下个月"
              @click="emit('change-month', 1)"
            >
              <UserNavIcon name="chevronRight" size="sm" />
            </button>
          </div>
        </div>

        <div v-if="heatmapLoading && !heatmap && !heatmapError" role="status">
          <p class="m-0 mb-3 text-sm font-bold text-gray-600">正在加载打卡记录…</p>
          <div class="ui-skeleton h-52"></div>
        </div>
        <div v-else-if="heatmapError" class="ui-empty-box">
          <p class="m-0 text-sm font-extrabold text-gray-700">该月打卡数据读取失败</p>
          <p class="m-0 mt-1 text-xs font-medium text-gray-600">可点击重试或切换月份，不显示为 0 天</p>
          <button type="button" class="ui-btn-secondary ui-btn-sm mt-3" @click="emit('retry-heatmap')">重试</button>
        </div>
        <template v-else>
          <div class="grid grid-cols-7 gap-1.5 text-center text-xs font-bold text-gray-600">
            <span v-for="label in weekLabels" :key="label">{{ label }}</span>
          </div>
          <div class="mt-1.5 grid grid-cols-7 gap-1.5">
            <div
              v-for="(cell, index) in heatmapCells"
              :key="`cell-${monthKey}-${index}`"
              class="flex h-9 items-center justify-center rounded-lg text-xs font-bold"
              :class="cell.day === null ? '' : cell.checked ? checkedCellClass : uncheckedCellClass"
              :title="cell.day !== null ? (cell.checked ? '已打卡' : '未打卡') : undefined"
            >
              <span v-if="cell.day !== null">{{ cell.day }}</span>
            </div>
          </div>
          <div class="mt-3 flex flex-wrap items-center gap-x-4 gap-y-1 text-xs font-bold text-gray-600">
            <span class="inline-flex items-center gap-1.5">
              <span class="h-3.5 w-3.5 rounded border border-gray-200 bg-gray-50" aria-hidden="true"></span>未打卡
            </span>
            <span class="inline-flex items-center gap-1.5">
              <span class="h-3.5 w-3.5 rounded bg-rose-600" aria-hidden="true"></span>已打卡
            </span>
            <span class="ml-auto">本月已打卡 {{ monthCheckedCount }} 天</span>
          </div>
        </template>
      </section>

      <WeakPointsCard
        :weak-points="weakPoints"
        :loading="todayLoading && !today"
        :error="todayError && !today ? todayError : ''"
        @retry="emit('retry-week')"
      />
    </div>

    <p v-if="summaryError" class="mt-4 text-xs font-bold text-red-700" role="alert">
      累计数据加载失败：{{ summaryError }}
    </p>
  </main>
</template>
