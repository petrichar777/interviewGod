<script setup lang="ts">
import type { DashboardWeakPoint } from '@/api/modules/dashboard'
import { pointCorrectRateText } from '@/utils/dashboard'

/**
 * 薄弱知识点排行（13-B）：近 30 天每题最后一次结果，至少 3 道不同题。
 *
 * 每项显示真实样本、错误数与可练数；无可练题时不给开始按钮，直接回题库列表。
 */
defineProps<{
  weakPoints: DashboardWeakPoint[]
  loading: boolean
  error: string
}>()
</script>

<template>
  <section class="fade-in-up">
    <div class="mb-5 flex items-center justify-between">
      <div class="flex items-center gap-2">
        <h2 class="text-xl font-extrabold text-gray-900">薄弱知识点</h2>
        <span class="rounded-full bg-rose-50 px-2 py-0.5 text-xs font-bold text-rose-500">近 30 天</span>
      </div>
      <RouterLink
        to="/app/mistakes"
        class="flex items-center gap-1 rounded-full border border-gray-100 bg-white px-4 py-2 text-sm font-bold text-gray-600 shadow-sm transition-all hover:text-rose-500 hover:shadow-md"
      >
        错题本
      </RouterLink>
    </div>

    <div v-if="loading" class="space-y-3">
      <div v-for="index in 2" :key="`weak-skeleton-${index}`" class="h-16 animate-pulse rounded-2xl border border-gray-50 bg-white shadow-card" />
    </div>
    <p v-else-if="error" class="rounded-2xl border border-rose-100 bg-rose-50/60 p-6 text-center text-sm font-bold text-rose-500">
      {{ error }}
    </p>
    <div
      v-else-if="weakPoints.length === 0"
      class="flex flex-col items-center justify-center rounded-3xl border border-gray-50 bg-white p-10 text-center shadow-card"
    >
      <div class="mb-3 flex h-14 w-14 items-center justify-center rounded-full bg-emerald-50">
        <svg class="h-7 w-7 text-emerald-400" fill="none" stroke="currentColor" viewBox="0 0 24 24">
          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M9 12l2 2 4-4m6 2a9 9 0 11-18 0 9 9 0 0118 0z" />
        </svg>
      </div>
      <p class="text-sm font-bold text-gray-500">暂无薄弱知识点</p>
      <p class="mt-1 text-xs text-gray-400">至少 3 道不同题出现同类错误才会进入排行，避免只凭一两道题下结论</p>
    </div>
    <div v-else class="space-y-3">
      <article
        v-for="(item, index) in weakPoints"
        :key="item.pointId"
        class="hover-card rounded-2xl border border-gray-50 bg-white p-4 shadow-card transition-all"
      >
        <div class="flex items-center gap-3">
          <div
            class="flex h-9 w-9 flex-shrink-0 items-center justify-center rounded-xl text-sm font-extrabold"
            :class="index === 0 ? 'bg-rose-100 text-rose-500' : index === 1 ? 'bg-orange-100 text-orange-500' : 'bg-gray-100 text-gray-500'"
          >
            {{ index + 1 }}
          </div>
          <div class="min-w-0 flex-1">
            <h3 class="truncate text-base font-extrabold text-gray-900">{{ item.pointName }}</h3>
            <p class="mt-1 text-xs font-medium text-gray-400">
              {{ item.reason }} · 正确率 {{ pointCorrectRateText(item.correctRate, item.sampleCount) }}
            </p>
          </div>
          <RouterLink
            v-if="item.availableCount > 0"
            :to="`/app/practice?pointId=${item.pointId}`"
            class="flex-shrink-0 rounded-xl border border-rose-100 bg-white px-3 py-2 text-xs font-extrabold text-rose-500 transition-all hover:bg-rose-50"
          >
            练 {{ item.availableCount }} 道
          </RouterLink>
          <span v-else class="flex-shrink-0 rounded-xl bg-gray-50 px-3 py-2 text-xs font-bold text-gray-400">暂无可用题</span>
        </div>
      </article>
    </div>
  </section>
</template>
