<script setup lang="ts">
import type { DashboardTask } from '@/api/modules/dashboard'
import { taskPath } from '@/utils/dashboard'

/**
 * 今日任务（13-B；UIX-01 视觉调整）：最多 3 项，每项必须显示推荐原因与真实可练数量。
 *
 * 无任务时给入门入口，不显示「今日无任务」这类空话；读取失败单独展示重试。
 */
defineProps<{
  tasks: DashboardTask[]
  loading: boolean
  error: string
}>()

const emit = defineEmits<{ (e: 'retry'): void }>()

const typeMeta: Record<DashboardTask['type'], { label: string; badge: string }> = {
  MISTAKE: { label: '重点错题', badge: 'bg-rose-50 text-rose-700' },
  WEAK_POINT: { label: '薄弱知识点', badge: 'bg-amber-50 text-amber-800' },
  MODULE: { label: '未完成模块', badge: 'bg-violet-50 text-violet-700' },
}
</script>

<template>
  <section class="ui-card-feature">
    <div class="mb-4 flex flex-wrap items-start justify-between gap-2">
      <div>
        <h2 class="ui-section-title">今日任务</h2>
        <p class="ui-section-sub">按真实作答记录推荐 · 入口可练数不叠加</p>
      </div>
      <RouterLink
        to="/app/practice"
        class="inline-flex min-h-[36px] items-center gap-1 rounded-xl px-2 py-1 text-xs font-bold text-rose-700 hover:bg-rose-50 hover:text-rose-800"
      >
        去题库
      </RouterLink>
    </div>

    <div v-if="loading" class="space-y-2.5" aria-hidden="true">
      <div v-for="index in 2" :key="`task-skeleton-${index}`" class="ui-skeleton h-[68px]"></div>
    </div>
    <div
      v-else-if="error"
      class="ui-error-box flex flex-wrap items-center justify-between gap-3"
      role="alert"
    >
      <span>今日看板加载失败，请稍后重试。</span>
      <button type="button" class="ui-btn-secondary ui-btn-sm" @click="emit('retry')">重试</button>
    </div>
    <div
      v-else-if="tasks.length === 0"
      class="ui-empty-box flex flex-col items-center"
    >
      <div class="mb-2 flex h-11 w-11 items-center justify-center rounded-full bg-emerald-50 text-emerald-700">
        <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M13 7l5 5m0 0l-5 5m5-5H6" />
        </svg>
      </div>
      <p class="m-0 text-sm font-extrabold text-gray-700">还没有可推荐的内容</p>
      <p class="m-0 mt-1 text-xs font-medium text-gray-600">
        先从题库挑一个模块练几道，系统会按真实作答记录给出下一步
      </p>
      <RouterLink to="/app/practice" class="ui-btn-primary ui-btn-sm mt-3">进入题库</RouterLink>
    </div>
    <div v-else class="space-y-2.5">
      <article
        v-for="task in tasks"
        :key="`${task.type}-${task.moduleId ?? task.pointId ?? task.title}`"
        class="ui-card-record flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between"
      >
        <div class="min-w-0 flex-1">
          <div class="mb-1 flex flex-wrap items-center gap-2">
            <span class="ui-chip" :class="typeMeta[task.type].badge">{{ typeMeta[task.type].label }}</span>
            <h3 class="m-0 truncate text-sm font-extrabold text-gray-900 sm:text-base">{{ task.title }}</h3>
          </div>
          <p class="m-0 text-xs font-medium text-gray-600">
            {{ task.reason }} · 可练 {{ task.availableCount }} 道
          </p>
        </div>
        <RouterLink :to="taskPath(task)" class="ui-btn-primary ui-btn-sm shrink-0">
          {{ task.ctaText }}
        </RouterLink>
      </article>
    </div>
  </section>
</template>
