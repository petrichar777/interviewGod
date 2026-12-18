<script setup lang="ts">
import { computed } from 'vue'
import type {
  DashboardRecentLearning,
  DashboardRecentReport,
  DashboardWeakPoint,
} from '@/api/modules/dashboard'
import {
  formatActivityTime,
  pointCorrectRateText,
  recentLearningPath,
  reminderPath,
} from '@/utils/dashboard'
import UserNavIcon from '@/components/layout/UserNavIcon.vue'

/**
 * 最近活动（UIX-01 A02 / UX-01 / UX-02）。
 *
 * - 只展示接口实际字段：报告标题/时间/分数、最近学习模块/时间/完成数、薄弱知识点原因/正确率；
 *   不使用全局或本周正确率冒充某次学习表现，也不编造单次活动题数。
 * - 未处理复盘提醒与同一场报告由工作台去重后只会出现在一处（提醒条保留查看/关闭），
 *   这里不再重复占一行。
 */
const props = defineProps<{
  report: DashboardRecentReport | null
  recentLearning: DashboardRecentLearning | null
  weakPoints: DashboardWeakPoint[]
  loading: boolean
  error: string
  hasReminder: boolean
}>()

const emit = defineEmits<{ (e: 'retry'): void }>()

const overviewLink = '/app/dashboard?view=overview'
const reportsLink = '/app/reports'
const topWeakPoints = computed(() => props.weakPoints.slice(0, 2))
const reportTime = computed(() => formatActivityTime(props.report?.finishedAt))
const learningTime = computed(() => formatActivityTime(props.recentLearning?.answeredAt))
const hasContent = computed(
  () => !!props.report || !!props.recentLearning || props.weakPoints.length > 0,
)
const emptyText = computed(() =>
  props.hasReminder ? '暂无更多最近学习或面试记录' : '还没有学习或面试记录',
)
</script>

<template>
  <section class="ui-card-feature">
    <div class="mb-4 flex flex-wrap items-start justify-between gap-2">
      <div>
        <h2 class="ui-section-title">最近活动</h2>
        <p class="ui-section-sub">最近面试与学习记录</p>
      </div>
      <!-- F01：入口名称与目标一致，分别直达面试历史列表与学习概览；数据加载/失败/空态下都保留 -->
      <div class="flex flex-wrap items-center gap-1">
        <RouterLink
          :to="reportsLink"
          class="inline-flex min-h-[36px] items-center gap-1 rounded-xl px-2 py-1 text-xs font-bold text-rose-700 hover:bg-rose-50 hover:text-rose-800"
        >
          面试记录
          <UserNavIcon name="chevronRight" size="sm" />
        </RouterLink>
        <RouterLink
          :to="overviewLink"
          class="inline-flex min-h-[36px] items-center gap-1 rounded-xl px-2 py-1 text-xs font-bold text-gray-700 hover:bg-rose-50 hover:text-rose-800"
        >
          学习概览
          <UserNavIcon name="chevronRight" size="sm" />
        </RouterLink>
      </div>
    </div>

    <div v-if="loading" class="space-y-2.5" aria-hidden="true">
      <div v-for="index in 3" :key="`activity-skeleton-${index}`" class="ui-skeleton h-14"></div>
    </div>
    <div
      v-else-if="error"
      class="ui-error-box flex flex-wrap items-center justify-between gap-3"
      role="alert"
    >
      <span>最近活动加载失败，请稍后重试。</span>
      <div class="flex flex-wrap items-center gap-2">
        <RouterLink :to="reportsLink" class="ui-btn-secondary ui-btn-sm">查看面试记录</RouterLink>
        <button type="button" class="ui-btn-secondary ui-btn-sm" @click="emit('retry')">重试</button>
      </div>
    </div>
    <div v-else-if="!hasContent" class="ui-empty-box flex flex-col items-center">
      <div class="mb-2 flex h-11 w-11 items-center justify-center rounded-full bg-rose-50 text-rose-700">
        <UserNavIcon name="clock" />
      </div>
      <p class="m-0 text-sm font-extrabold text-gray-700">{{ emptyText }}</p>
      <p class="m-0 mt-1 text-xs font-medium text-gray-600">
        完成一次练习或模拟面试后，这里会显示最近动态
      </p>
      <div class="mt-3 flex flex-wrap items-center justify-center gap-2">
        <RouterLink :to="reportsLink" class="ui-btn-secondary ui-btn-sm">查看面试记录</RouterLink>
        <RouterLink to="/app/practice" class="ui-btn-primary ui-btn-sm">去题库练习</RouterLink>
      </div>
    </div>
    <div v-else class="space-y-2.5">
      <article v-if="report" class="flex items-center gap-3 rounded-xl bg-violet-50 p-3">
        <span class="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-white text-violet-700">
          <UserNavIcon name="clipboard" size="sm" />
        </span>
        <div class="min-w-0 flex-1">
          <h3 class="m-0 truncate text-sm font-extrabold text-gray-900">
            {{ report.title || '模拟面试' }}
            <span
              v-if="typeof report.totalScore === 'number'"
              class="ml-1 rounded-full bg-white px-2 py-0.5 text-xs font-extrabold text-violet-700"
            >
              {{ Math.round(report.totalScore) }} 分
            </span>
          </h3>
          <p class="m-0 mt-0.5 text-xs font-medium text-gray-600">
            {{ reportTime || '完成时间未知' }} · 查看面试报告
          </p>
        </div>
        <RouterLink :to="reminderPath(report.sessionId)" class="ui-btn-secondary ui-btn-sm shrink-0">
          查看报告
        </RouterLink>
      </article>

      <article v-if="recentLearning" class="flex items-center gap-3 rounded-xl bg-orange-50 p-3">
        <span class="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-white text-orange-700">
          <UserNavIcon name="book" size="sm" />
        </span>
        <div class="min-w-0 flex-1">
          <h3 class="m-0 truncate text-sm font-extrabold text-gray-900">
            {{ recentLearning.moduleName || '最近学习' }}
          </h3>
          <p class="m-0 mt-0.5 text-xs font-medium text-gray-600">
            {{ learningTime || '学习时间未知' }} · 已完成 {{ recentLearning.doneCount }}/{{
              recentLearning.availableCount
            }} 道
          </p>
        </div>
        <RouterLink :to="recentLearningPath(recentLearning)" class="ui-btn-secondary ui-btn-sm shrink-0">
          继续练习
        </RouterLink>
      </article>

      <div class="pt-1">
        <div class="mb-1.5 flex items-center justify-between gap-2">
          <p class="m-0 text-xs font-extrabold tracking-wide text-gray-600">需要加强 · 近 30 天</p>
          <RouterLink :to="overviewLink" class="inline-flex min-h-[32px] items-center text-xs font-bold text-rose-700 hover:text-rose-800 hover:underline">
            查看薄弱知识点
          </RouterLink>
        </div>
        <div v-if="topWeakPoints.length" class="space-y-2">
          <div
            v-for="(item, index) in topWeakPoints"
            :key="item.pointId"
            class="flex items-center gap-2.5 rounded-xl bg-gray-50 px-3 py-2"
          >
            <span
              class="flex h-7 w-7 shrink-0 items-center justify-center rounded-lg text-xs font-extrabold"
              :class="index === 0 ? 'bg-rose-100 text-rose-700' : 'bg-orange-100 text-orange-700'"
            >
              {{ index + 1 }}
            </span>
            <div class="min-w-0 flex-1">
              <p class="m-0 truncate text-sm font-extrabold text-gray-800">{{ item.pointName }}</p>
              <p class="m-0 mt-0.5 text-xs font-medium text-gray-600">
                {{ item.reason }} · 正确率
                {{ pointCorrectRateText(item.correctRate, item.sampleCount) }}
              </p>
            </div>
            <RouterLink
              v-if="item.availableCount > 0"
              :to="`/app/practice?pointId=${item.pointId}`"
              class="shrink-0 rounded-xl border border-rose-200 bg-rose-50 px-3 py-1.5 text-xs font-extrabold text-rose-700 hover:bg-rose-100"
            >
              练 {{ item.availableCount }} 道
            </RouterLink>
            <span
              v-else
              class="shrink-0 rounded-xl bg-gray-100 px-2.5 py-1.5 text-xs font-bold text-gray-600"
            >
              暂无可用题
            </span>
          </div>
        </div>
        <p v-else class="m-0 rounded-xl bg-gray-50 px-3 py-2.5 text-xs font-medium text-gray-600">
          暂无薄弱知识点：至少 3 道不同题出现同类错误才会进入排行。
        </p>
      </div>
    </div>
  </section>
</template>
