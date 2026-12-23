<script setup lang="ts">
import type { DashboardWeakPoint } from '@/api/modules/dashboard'
import { pointCorrectRateText } from '@/utils/dashboard'

/**
 * 薄弱知识点排行（13-B；UIX-01 视觉调整）：近 30 天每题最后一次结果，至少 3 道不同题。
 *
 * 每项显示真实样本、错误数与可练数；无可练题时不给开始按钮，直接回题库列表。
 */
defineProps<{
  weakPoints: DashboardWeakPoint[]
  loading: boolean
  error: string
}>()

const emit = defineEmits<{ (e: 'retry'): void }>()
</script>

<template>
  <section class="ui-card-feature">
    <div class="mb-4 flex flex-wrap items-start justify-between gap-2">
      <div>
        <div class="flex flex-wrap items-center gap-2">
          <h2 class="ui-section-title">薄弱知识点</h2>
          <span class="ui-chip bg-rose-50 text-rose-700">近 30 天</span>
        </div>
        <p class="ui-section-sub">至少 3 道不同题出现同类错误才会进入排行</p>
      </div>
      <RouterLink
        to="/app/mistakes"
        class="inline-flex min-h-[36px] items-center gap-1 rounded-xl px-2 py-1 text-xs font-bold text-rose-700 hover:bg-rose-50 hover:text-rose-800"
      >
        错题本
      </RouterLink>
    </div>

    <div v-if="loading" class="space-y-2.5" aria-hidden="true">
      <div v-for="index in 2" :key="`weak-skeleton-${index}`" class="ui-skeleton h-16"></div>
    </div>
    <div
      v-else-if="error"
      class="ui-error-box flex flex-wrap items-center justify-between gap-3"
      role="alert"
    >
      <span>薄弱知识点加载失败，请稍后重试。</span>
      <button type="button" class="ui-btn-secondary ui-btn-sm" @click="emit('retry')">重试</button>
    </div>
    <div
      v-else-if="weakPoints.length === 0"
      class="ui-empty-box flex flex-col items-center"
    >
      <div class="mb-2 flex h-11 w-11 items-center justify-center rounded-full bg-emerald-50 text-emerald-700">
        <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M9 12l2 2 4-4m6 2a9 9 0 11-18 0 9 9 0 0118 0z" />
        </svg>
      </div>
      <p class="m-0 text-sm font-extrabold text-gray-700">暂无薄弱知识点</p>
      <p class="m-0 mt-1 text-xs font-medium text-gray-600">
        至少 3 道不同题出现同类错误才会进入排行，避免只凭一两道题下结论
      </p>
    </div>
    <div v-else class="space-y-2.5">
      <article
        v-for="(item, index) in weakPoints"
        :key="item.pointId"
        class="ui-card-record flex items-center gap-3"
      >
        <div
          class="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl text-sm font-extrabold"
          :class="
            index === 0
              ? 'bg-rose-100 text-rose-700'
              : index === 1
                ? 'bg-orange-100 text-orange-700'
                : 'bg-gray-100 text-gray-700'
          "
        >
          {{ index + 1 }}
        </div>
        <div class="min-w-0 flex-1">
          <h3 class="m-0 truncate text-sm font-extrabold text-gray-900 sm:text-base">{{ item.pointName }}</h3>
          <p class="m-0 mt-1 text-xs font-medium text-gray-600">
            {{ item.reason }} · 正确率 {{ pointCorrectRateText(item.correctRate, item.sampleCount) }}
          </p>
        </div>
        <RouterLink
          v-if="item.availableCount > 0"
          :to="`/app/practice?pointId=${item.pointId}`"
          class="inline-flex min-h-[40px] shrink-0 items-center rounded-xl border border-rose-200 bg-rose-50 px-3 py-1.5 text-xs font-extrabold text-rose-700 transition-colors hover:bg-rose-100"
        >
          练 {{ item.availableCount }} 道
        </RouterLink>
        <span
          v-else
          class="shrink-0 rounded-xl bg-gray-100 px-3 py-1.5 text-xs font-bold text-gray-600"
        >
          暂无可用题
        </span>
      </article>
    </div>
  </section>
</template>
