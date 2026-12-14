<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { getInterviewSessionInfo, type InterviewSessionInfoResponse } from '@/api/modules/interview'
const props = defineProps<{ sessionId: string | number }>()
const info = ref<InterviewSessionInfoResponse | null>(null)
let version = 0
watch(() => props.sessionId, async () => {
  const current = ++version
  try {
    const value = await getInterviewSessionInfo(props.sessionId)
    if (current === version) info.value = value
  } catch { if (current === version) info.value = null }
}, { immediate: true })
onBeforeUnmount(() => { version++ })
const turns = computed(() => Math.max(0, (info.value?.turnPlan?.currentTurn ?? 1) - 1))
const durations = computed(() => Object.entries(info.value?.questionDurations ?? {}).sort(([a], [b]) => Number(a) - Number(b)))
</script>
<template>
  <section v-if="info" class="mb-4 space-y-2 rounded-2xl border border-gray-100 bg-white/80 p-4 text-sm text-gray-600">
    <p>{{ turns }} 轮 <span v-if="info.retrain">· {{ turns < 3 ? `未完成专项（${turns}/3 轮）` : '专项练习' }}</span></p>
    <p v-if="info.trainingSummary && (info.trainingSummary.hintCount || info.trainingSummary.skipCount)">
      训练辅助：使用提示 {{ info.trainingSummary.hintCount }} 次 · 跳过 {{ info.trainingSummary.skipCount }} 次
    </p>
    <div v-if="durations.length">
      <p class="text-xs font-bold text-gray-500">答题节奏 · 不计入总分</p>
      <p v-for="[turn, milliseconds] in durations" :key="turn">第 {{ turn }} 轮 · {{ Math.round(Number(milliseconds) / 1000) }} 秒</p>
    </div>
  </section>
</template>
