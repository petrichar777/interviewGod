<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { DashboardLearningGoal, DashboardWeekStats } from '@/api/modules/dashboard'
import { formatWeekRange, weekCorrectRateText } from '@/utils/dashboard'

/**
 * 本周进度与周目标（13-A / 13-C）。
 *
 * 周题量、正确率、时长、活跃天数全部来自本周聚合；
 * 目标编辑只提交题量，保存后以服务端返回的进度为准，不在前端自行推算。
 */
const props = defineProps<{
  week: DashboardWeekStats | null
  goal: DashboardLearningGoal | null
  loading: boolean
  loadError: boolean
  goalLoadError: boolean
  saving: boolean
  error: string
}>()

const emit = defineEmits<{ (e: 'save-goal', value: number): void; (e: 'retry'): void }>()

const editing = ref(false)
const draft = ref(20)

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
  <section class="fade-in-up rounded-3xl border border-gray-50 bg-white p-6 shadow-card">
    <div class="mb-5 flex flex-wrap items-center justify-between gap-3">
      <div>
        <h2 class="text-xl font-extrabold text-gray-900">本周学习</h2>
        <p class="mt-1 text-xs font-bold text-gray-400">
          {{ weekRange || '本周' }} · 周一起算，重做同题不重复计数
        </p>
      </div>
      <button
        v-if="!editing && !goalLoadError && goal"
        type="button"
        class="rounded-full border border-gray-100 bg-white px-4 py-2 text-sm font-bold text-gray-600 shadow-sm transition-all hover:text-rose-500 hover:shadow-md"
        @click="startEdit"
      >
        设置周目标
      </button>
    </div>

    <div v-if="loading && !week" class="mb-5 text-sm text-gray-500" role="status">正在加载本周数据…</div>
    <div v-else-if="loadError" class="mb-5 rounded-2xl bg-rose-50 p-4 text-sm text-rose-600" role="alert">
      本周数据加载失败，请重试。
      <button type="button" class="ml-2 font-bold underline" @click="emit('retry')">重试</button>
    </div>
    <dl v-else-if="week" class="mb-5 grid grid-cols-2 gap-3 sm:grid-cols-4">
      <div class="rounded-2xl bg-orange-50/70 px-4 py-3">
        <dt class="mb-1 text-xs font-bold text-gray-500">本周练习</dt>
        <dd class="text-xl font-extrabold text-gray-900">
          {{ week?.doneQuestionCount ?? 0 }} <span class="text-xs font-bold text-gray-400">道</span>
        </dd>
        <p class="mt-1 text-[11px] font-bold text-gray-400">共 {{ week?.practiceCount ?? 0 }} 次作答</p>
      </div>
      <div class="rounded-2xl bg-emerald-50/70 px-4 py-3">
        <dt class="mb-1 text-xs font-bold text-gray-500">本周正确率</dt>
        <dd class="text-xl font-extrabold text-gray-900">{{ correctRateText }}</dd>
        <p class="mt-1 text-[11px] font-bold text-gray-400">按有效作答次数</p>
      </div>
      <div class="rounded-2xl bg-rose-50/70 px-4 py-3">
        <dt class="mb-1 text-xs font-bold text-gray-500">本周时长</dt>
        <dd class="text-xl font-extrabold text-gray-900">
          {{ week?.practiceTimeMinutes ?? 0 }} <span class="text-xs font-bold text-gray-400">分钟</span>
        </dd>
      </div>
      <div class="rounded-2xl bg-gray-50 px-4 py-3">
        <dt class="mb-1 text-xs font-bold text-gray-500">本周活跃</dt>
        <dd class="text-xl font-extrabold text-gray-900">
          {{ week?.activeDays ?? 0 }} <span class="text-xs font-bold text-gray-400">天</span>
        </dd>
      </div>
    </dl>

    <div v-if="goalLoadError" class="rounded-2xl bg-rose-50 p-4 text-sm text-rose-600" role="alert">
      周目标加载失败，请重试。
      <button type="button" class="ml-2 font-bold underline" :disabled="loading" @click="emit('retry')">重试</button>
    </div>
    <div v-else-if="goal" class="rounded-2xl border border-amber-100 bg-amber-50/60 p-4">
      <div class="mb-2 flex items-center justify-between gap-2">
        <p class="text-sm font-extrabold text-amber-700">
          周目标 · {{ goalText }}
          <span v-if="goal?.achieved" class="ml-2 rounded-full bg-emerald-100 px-2 py-0.5 text-[11px] font-extrabold text-emerald-600">已达成</span>
        </p>
        <span class="text-xs font-bold text-amber-600">完成度 {{ goalPercent }}%</span>
      </div>
      <div class="h-2 w-full overflow-hidden rounded-full bg-white">
        <div class="h-full rounded-full bg-gradient-to-r from-amber-400 to-orange-400 transition-all duration-500" :style="{ width: `${goalPercent}%` }" />
      </div>
      <p v-if="!goal?.updatedAt" class="mt-2 text-[11px] font-bold text-amber-600">
        当前为默认目标，可按自己的节奏调整
      </p>

      <form v-if="editing" class="mt-3 flex flex-wrap items-center gap-2" @submit.prevent="submit">
        <label class="text-xs font-bold text-gray-600" for="weekly-goal">每周计划做</label>
        <input
          id="weekly-goal"
          v-model.number="draft"
          type="number"
          min="1"
          max="1000"
          class="w-24 rounded-xl border border-amber-200 bg-white px-3 py-2 text-sm font-bold text-gray-800 outline-none focus:border-amber-400"
        />
        <span class="text-xs font-bold text-gray-600">道</span>
        <button
          type="submit"
          class="rounded-xl bg-amber-500 px-4 py-2 text-sm font-extrabold text-white shadow-sm transition-colors hover:bg-amber-600 disabled:cursor-not-allowed disabled:bg-gray-300"
          :disabled="saving || draft < 1 || draft > 1000"
        >
          {{ saving ? '保存中…' : '保存' }}
        </button>
        <button
          type="button"
          class="rounded-xl border border-gray-200 bg-white px-3 py-2 text-sm font-bold text-gray-500"
          :disabled="saving"
          @click="cancelEdit"
        >
          取消
        </button>
      </form>
      <p v-if="error" class="mt-2 text-xs font-bold text-rose-500">{{ error }}</p>
    </div>
  </section>
</template>
