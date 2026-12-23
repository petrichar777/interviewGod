<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { DashboardLearningGoal, DashboardWeekStats } from '@/api/modules/dashboard'
import { formatWeekRange, weekCorrectRateText } from '@/utils/dashboard'

/**
 * 本周进度与周目标（13-A / 13-C；UIX-01 视觉与布局调整）。
 *
 * 周题量、正确率、时长、活跃天数全部来自本周聚合；
 * 目标编辑只提交题量，保存后以服务端返回的进度为准，不在前端自行推算。
 * variant=compact 用于工作台首屏（目标 + 摘要 + 可插入签到区），full 用于学习概览。
 */
const props = withDefaults(
  defineProps<{
    week: DashboardWeekStats | null
    goal: DashboardLearningGoal | null
    loading: boolean
    loadError: boolean
    goalLoadError: boolean
    saving: boolean
    error: string
    variant?: 'full' | 'compact'
  }>(),
  { variant: 'full' },
)

const emit = defineEmits<{ (e: 'save-goal', value: number): void; (e: 'retry'): void }>()

const editing = ref(false)
const draft = ref(20)

const isCompact = computed(() => props.variant === 'compact')
const weekRange = computed(() => formatWeekRange(props.week))
const correctRateText = computed(() => weekCorrectRateText(props.week))
const goalPercent = computed(() => {
  if (!props.goal) return 0
  return Math.max(0, Math.min(100, props.goal.progressPercent))
})
const goalText = computed(() => {
  if (!props.goal) return '—'
  return `${props.goal.doneQuestionCount}/${props.goal.weeklyQuestionGoal} 道`
})

watch(
  () => props.goal?.weeklyQuestionGoal,
  (value) => {
    if (typeof value === 'number' && value > 0) {
      draft.value = value
    }
  },
  { immediate: true },
)

function startEdit() {
  draft.value = props.goal?.weeklyQuestionGoal ?? 20
  editing.value = true
}

function cancelEdit() {
  editing.value = false
}

function submit() {
  const value = Number(draft.value)
  if (!Number.isFinite(value) || value < 1 || value > 1000) {
    return
  }
  emit('save-goal', Math.floor(value))
}

watch(
  () => props.saving,
  (value, previous) => {
    if (previous && !value && !props.error) {
      editing.value = false
    }
  },
)
</script>

<template>
  <section class="ui-card-feature">
    <div class="mb-3 flex flex-wrap items-start justify-between gap-3">
      <div>
        <h2 class="ui-section-title">{{ isCompact ? '本周学习目标' : '本周学习' }}</h2>
        <p class="ui-section-sub">
          {{ weekRange || '本周' }} · 周一起算，重做同题不重复计数
        </p>
      </div>
      <button
        v-if="!editing && !goalLoadError && goal"
        type="button"
        class="inline-flex min-h-[40px] items-center rounded-xl border border-gray-300 bg-white px-3.5 py-1.5 text-xs font-extrabold text-gray-700 transition-colors hover:bg-rose-50 hover:text-rose-700"
        @click="startEdit"
      >
        设置周目标
      </button>
    </div>

    <div v-if="loading && !week" class="mb-4" role="status">
      <p class="m-0 mb-2 text-sm font-bold text-gray-600">正在加载本周数据…</p>
      <div class="ui-skeleton h-8 w-28"></div>
    </div>
    <div
      v-else-if="loadError"
      class="mb-4 rounded-2xl border border-red-200 bg-red-50 p-4 text-sm font-bold text-red-700"
      role="alert"
    >
      本周数据加载失败，请重试。
      <button
        type="button"
        class="ml-2 inline-flex min-h-[36px] items-center rounded-lg px-2 py-1 font-extrabold text-red-700 underline underline-offset-2 hover:bg-red-100"
        @click="emit('retry')"
      >
        重试
      </button>
    </div>
    <dl v-else-if="week && !isCompact" class="mb-4 grid grid-cols-2 gap-3 sm:grid-cols-4">
      <div class="rounded-2xl bg-orange-50 px-4 py-3">
        <dt class="mb-1 text-xs font-bold text-gray-700">本周练习</dt>
        <dd class="m-0 text-xl font-extrabold text-gray-900">
          {{ week.doneQuestionCount ?? 0 }} <span class="text-xs font-bold text-gray-600">道</span>
        </dd>
        <p class="m-0 mt-1 text-xs font-bold text-gray-600">共 {{ week.practiceCount ?? 0 }} 次作答</p>
      </div>
      <div class="rounded-2xl bg-emerald-50 px-4 py-3">
        <dt class="mb-1 text-xs font-bold text-gray-700">本周正确率</dt>
        <dd class="m-0 text-xl font-extrabold text-gray-900">{{ correctRateText }}</dd>
        <p class="m-0 mt-1 text-xs font-bold text-gray-600">按有效作答次数</p>
      </div>
      <div class="rounded-2xl bg-rose-50 px-4 py-3">
        <dt class="mb-1 text-xs font-bold text-gray-700">本周时长</dt>
        <dd class="m-0 text-xl font-extrabold text-gray-900">
          {{ week.practiceTimeMinutes ?? 0 }} <span class="text-xs font-bold text-gray-600">分钟</span>
        </dd>
      </div>
      <div class="rounded-2xl bg-gray-50 px-4 py-3">
        <dt class="mb-1 text-xs font-bold text-gray-700">本周活跃</dt>
        <dd class="m-0 text-xl font-extrabold text-gray-900">
          {{ week.activeDays ?? 0 }} <span class="text-xs font-bold text-gray-600">天</span>
        </dd>
      </div>
    </dl>
    <p v-else-if="week && isCompact" class="m-0 mb-3 flex flex-wrap gap-x-3 gap-y-1 text-xs font-bold text-gray-600">
      <span>本周练习 {{ week.doneQuestionCount ?? 0 }} 道</span>
      <span>正确率 {{ correctRateText }}</span>
      <span>时长 {{ week.practiceTimeMinutes ?? 0 }} 分钟</span>
    </p>

    <div
      v-if="goalLoadError"
      class="rounded-2xl border border-red-200 bg-red-50 p-4 text-sm font-bold text-red-700"
      role="alert"
    >
      周目标加载失败，请重试。
      <button
        type="button"
        class="ml-2 inline-flex min-h-[36px] items-center rounded-lg px-2 py-1 font-extrabold text-red-700 underline underline-offset-2 hover:bg-red-100 disabled:opacity-60"
        :disabled="loading"
        @click="emit('retry')"
      >
        重试
      </button>
    </div>
    <div v-else-if="goal" class="rounded-2xl border border-amber-200 bg-amber-50 p-4">
      <div class="mb-2 flex flex-wrap items-center justify-between gap-2">
        <p class="m-0 text-sm font-extrabold text-amber-800">
          周目标 · {{ goalText }}
          <span
            v-if="goal.achieved"
            class="ml-2 rounded-full bg-emerald-100 px-2 py-0.5 text-xs font-extrabold text-emerald-700"
          >
            已达成
          </span>
        </p>
        <span class="text-xs font-bold text-amber-800">完成度 {{ goalPercent }}%</span>
      </div>
      <div class="h-2 w-full overflow-hidden rounded-full bg-white">
        <div
          class="h-full rounded-full bg-gradient-to-r from-amber-500 to-orange-600 transition-all duration-500"
          :style="{ width: `${goalPercent}%` }"
        />
      </div>
      <p v-if="!goal.updatedAt" class="m-0 mt-2 text-xs font-bold text-amber-800">
        当前为默认目标，可按自己的节奏调整
      </p>

      <form v-if="editing" class="mt-3 flex flex-wrap items-center gap-2" @submit.prevent="submit">
        <label class="text-xs font-bold text-gray-700" for="weekly-goal">每周计划做</label>
        <input
          id="weekly-goal"
          v-model.number="draft"
          type="number"
          min="1"
          max="1000"
          class="min-h-[44px] w-24 rounded-xl border border-amber-300 bg-white px-3 py-2 text-sm font-bold text-gray-800 outline-none focus:border-amber-500 focus:ring-2 focus:ring-amber-100"
        />
        <span class="text-xs font-bold text-gray-700">道</span>
        <button
          type="submit"
          class="inline-flex min-h-[44px] items-center rounded-xl bg-amber-700 px-4 py-2 text-sm font-extrabold text-white shadow-sm transition-colors hover:bg-amber-800 disabled:cursor-not-allowed disabled:bg-gray-400"
          :disabled="saving || draft < 1 || draft > 1000"
        >
          {{ saving ? '保存中…' : '保存' }}
        </button>
        <button
          type="button"
          class="inline-flex min-h-[44px] items-center rounded-xl border border-gray-300 bg-white px-3 py-2 text-sm font-bold text-gray-700 hover:bg-gray-50 disabled:opacity-60"
          :disabled="saving"
          @click="cancelEdit"
        >
          取消
        </button>
      </form>
      <p v-if="error" class="m-0 mt-2 text-xs font-bold text-red-700" role="alert">{{ error }}</p>
    </div>

    <slot />
  </section>
</template>
