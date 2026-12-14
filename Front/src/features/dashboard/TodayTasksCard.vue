<script setup lang="ts">
import type { DashboardTask } from '@/api/modules/dashboard'
import { taskPath } from '@/utils/dashboard'

/**
 * 今日任务（13-B）：最多 3 项，每项必须显示推荐原因与真实可练数量。
 *
 * 无任务时给入门入口，不显示「今日无任务」这类空话。
 */
defineProps<{
  tasks: DashboardTask[]
  loading: boolean
  error: string
}>()

const typeMeta: Record<DashboardTask['type'], { label: string; badge: string }> = {
  MISTAKE: { label: '重点错题', badge: 'bg-rose-100 text-rose-500' },
  WEAK_POINT: { label: '薄弱知识点', badge: 'bg-orange-100 text-orange-500' },
  MODULE: { label: '未完成模块', badge: 'bg-violet-100 text-violet-500' },
}
</script>

<template>
  <section class="fade-in-up">
    <div class="mb-5 flex items-center justify-between">
      <div class="flex items-center gap-2">
        <h2 class="text-xl font-extrabold text-gray-900">今天先练这些</h2>
        <span class="rounded-full bg-orange-50 px-2 py-0.5 text-xs font-bold text-orange-500">按真实记录推荐</span>
        <span class="text-[11px] font-bold text-gray-400">入口可练数不叠加</span>
      </div>
      <RouterLink
        to="/app/practice"
        class="flex items-center gap-1 rounded-full border border-gray-100 bg-white px-4 py-2 text-sm font-bold text-gray-600 shadow-sm transition-all hover:text-rose-500 hover:shadow-md"
      >
        题库
      </RouterLink>
    </div>

    <div v-if="loading" class="space-y-3">
      <div v-for="index in 2" :key="`task-skeleton-${index}`" class="h-20 animate-pulse rounded-2xl border border-gray-50 bg-white shadow-card" />
    </div>
    <p v-else-if="error" class="rounded-2xl border border-rose-100 bg-rose-50/60 p-6 text-center text-sm font-bold text-rose-500">
      {{ error }}
    </p>
    <div
      v-else-if="tasks.length === 0"
      class="flex flex-col items-center justify-center rounded-3xl border border-gray-50 bg-white p-10 text-center shadow-card"
    >
      <div class="mb-3 flex h-14 w-14 items-center justify-center rounded-full bg-emerald-50">
        <svg class="h-7 w-7 text-emerald-400" fill="none" stroke="currentColor" viewBox="0 0 24 24">
          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M13 7l5 5m0 0l-5 5m5-5H6" />
        </svg>
      </div>
      <p class="text-sm font-bold text-gray-500">还没有可推荐的内容</p>
      <p class="mt-1 text-xs text-gray-400">先从题库挑一个模块练几道，系统会按真实作答记录给出下一步</p>
      <RouterLink
        to="/app/practice"
        class="mt-4 rounded-xl bg-rose-500 px-4 py-2 text-sm font-extrabold text-white shadow-sm transition-colors hover:bg-rose-600"
      >
        进入题库
      </RouterLink>
    </div>
    <div v-else class="space-y-3">
      <article
        v-for="task in tasks"
        :key="`${task.type}-${task.moduleId ?? task.pointId ?? task.title}`"
        class="hover-card rounded-2xl border border-gray-50 bg-white p-4 shadow-card transition-all"
      >
        <div class="flex items-start gap-3">
          <span class="mt-0.5 rounded-lg px-2 py-0.5 text-[11px] font-extrabold" :class="typeMeta[task.type].badge">
            {{ typeMeta[task.type].label }}
          </span>
          <div class="min-w-0 flex-1">
            <h3 class="truncate text-base font-extrabold text-gray-900">{{ task.title }}</h3>
            <p class="mt-1 text-xs font-medium text-gray-400">
              {{ task.reason }} · 可练 {{ task.availableCount }} 道
            </p>
          </div>
          <RouterLink
            :to="taskPath(task)"
            class="flex-shrink-0 rounded-xl bg-gradient-to-r from-rose-400 to-orange-400 px-3 py-2 text-xs font-extrabold text-white shadow-sm transition-all hover:from-rose-500 hover:to-orange-500"
          >
            {{ task.ctaText }}
          </RouterLink>
        </div>
      </article>
    </div>
  </section>
</template>
