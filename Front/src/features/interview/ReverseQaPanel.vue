<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { apiClient, unwrap } from '@/api/client'
import { getInterviewReverseQa, type InterviewReverseQa } from '@/api/modules/interview'

const props = defineProps<{ sessionId: string | number }>()
const data = ref<InterviewReverseQa | null>(null)
const error = ref(false)
let token = 0
let timer: ReturnType<typeof setTimeout> | undefined

async function load(current: number) {
  try {
    const next = await getInterviewReverseQa(props.sessionId)
    if (current !== token) return
    data.value = next
    error.value = false
    if (next.feedbackStatus === 'PENDING') timer = setTimeout(() => void load(current), 2000)
  } catch { if (current === token) error.value = true }
}

async function retry() {
  clearTimeout(timer)
  const current = ++token
  try {
    await unwrap(apiClient.post(`/api/interviews/sessions/${props.sessionId}/reverse-qa/retry`))
    if (current === token) await load(current)
  } catch { if (current === token) error.value = true }
}

watch(() => props.sessionId, () => { clearTimeout(timer); data.value = null; void load(++token) }, { immediate: true })
onBeforeUnmount(() => { token++; clearTimeout(timer) })
</script>

<template>
  <section v-if="data?.submittedQuestion || data?.skipped || error" class="my-4 rounded-2xl border border-sky-200 bg-sky-50/80 p-4">
    <h3 class="mb-2 text-sm font-bold text-sky-700">反问环节 <span class="text-xs">不计入总分</span></h3>
    <p v-if="data?.skipped" class="text-sm text-gray-600">本场未提问</p>
    <template v-else>
      <p class="text-sm font-bold text-gray-700">{{ data?.submittedQuestion }}</p>
      <p v-if="data?.answer" class="mt-2 text-sm leading-relaxed text-gray-600">面试官：{{ data.answer }}</p>
      <p v-if="data?.feedbackStatus === 'PENDING'" role="status" class="mt-2 text-sm text-sky-600">反问点评生成中，总分可正常查看…</p>
      <div v-else-if="data?.feedbackStatus === 'READY'" class="mt-2 text-sm text-gray-700">
        <p :aria-label="`反问质量${data.quality === 'good' ? 5 : data.quality === 'weak' ? 1 : 3}星，独立评价，不计总分`">{{ data.quality === 'good' ? '★★★★★' : data.quality === 'weak' ? '★☆☆☆☆' : '★★★☆☆' }}</p>
        <p>{{ data.comment }}</p>
      </div>
      <button v-if="error || data?.feedbackStatus === 'ERROR'" type="button" class="mt-2 rounded-lg bg-white px-3 text-sm text-red-600" @click="retry">反问点评生成失败，点击重试</button>
    </template>
  </section>
</template>
