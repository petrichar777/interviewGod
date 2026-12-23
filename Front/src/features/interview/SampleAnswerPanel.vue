<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { getSampleAnswers, generateSampleAnswer, type SampleAnswerItem } from '@/api/modules/interview'
import { track } from '@/utils/track'
import RetrainActions from './RetrainActions.vue'

const props = defineProps<{ sessionId: string | number; dimensionNames: string[] }>()
const items = ref<Record<string, SampleAnswerItem>>({})
const expanded = ref<Record<string, boolean>>({})
const slow = ref(false)
const retrying = ref<string | null>(null)
let epoch = 0
let pollTimer: ReturnType<typeof setTimeout> | undefined
let slowTimer: ReturnType<typeof setTimeout> | undefined
let controller: AbortController | undefined
let attempt = 0
const reported = new Set<string>()

function cancel() {
  clearTimeout(pollTimer)
  clearTimeout(slowTimer)
  controller?.abort()
  epoch++
}

function needsPolling() {
  return props.dimensionNames.some((name) => !items.value[name] || items.value[name]?.status === 'PENDING')
}

function schedule(token: number) {
  if (token !== epoch || !needsPolling()) return
  pollTimer = setTimeout(() => void poll(token), attempt++ < 3 ? 2000 : 10000)
}

async function poll(token: number) {
  if (token !== epoch) return
  controller = new AbortController()
  try {
    const response = await getSampleAnswers(props.sessionId, controller.signal)
    if (token !== epoch) return
    for (const name of props.dimensionNames) {
      if (!response.items[name] && items.value[name]?.status !== 'READY') {
        items.value[name] = { status: 'INSUFFICIENT', message: '本场报告暂未提供该维度的参考表达' }
      }
    }
    for (const [name, item] of Object.entries(response.items)) {
      if (items.value[name]?.status === 'READY' && item.status !== 'READY') continue
      if (items.value[name]?.status === 'INSUFFICIENT' && item.status !== 'READY') continue
      items.value[name] = item
      if (item.status === 'READY' && !reported.has(name)) {
        reported.add(name)
        track('interview_report_advice_expanded', { sessionKey: props.sessionId, props: { dimension: name } })
      }
    }
  } catch (error) {
    if (token !== epoch) return
    const code = (error as { code?: number })?.code
    if (code === 409) {
      // 整场尚未评估：与「缺证据/缺维度」区分，且不再轮询或提供生成按钮
      const message =
        error instanceof Error && error.message
          ? error.message
          : '本场面试尚未完成评估，暂无法提供参考表达'
      for (const name of props.dimensionNames) {
        items.value[name] = { status: 'UNEVALUATED', message }
      }
      return
    }
    // Cancelled contexts never schedule another read.
  }
  schedule(token)
}

async function generate(name: string) {
  if (retrying.value || items.value[name]?.status === 'INSUFFICIENT' || items.value[name]?.status === 'UNEVALUATED') return
  cancel()
  const token = epoch
  retrying.value = name
  items.value[name] = { status: 'PENDING' }
  slowTimer = setTimeout(() => { if (token === epoch) slow.value = true }, 12000)
  try {
    const result = await generateSampleAnswer(props.sessionId, name)
    if (token !== epoch) return
    items.value[name] = result
  } catch (error) {
    if (token === epoch) {
      // The request may time out while the server task is still running. Query its durable state.
      const code = (error as { code?: number })?.code
      const unavailable = code === 404 || code === 403
      const status =
        code === 409
          ? 'UNEVALUATED'
          : unavailable
            ? 'INSUFFICIENT'
            : code && code >= 400 && code < 500
              ? 'ERROR'
              : 'PENDING'
      items.value[name] = {
        status,
        message:
          error instanceof Error && error.message
            ? error.message
            : status === 'UNEVALUATED'
              ? '本场面试尚未完成评估，暂无法提供参考表达'
              : '生成失败，点击重试',
      }
      slow.value = true
    }
  } finally {
    if (token === epoch) { retrying.value = null; schedule(token) }
  }
}

function toggle(name: string) {
  expanded.value[name] = !expanded.value[name]
  if (expanded.value[name] && items.value[name]?.status === 'AVAILABLE') void generate(name)
}

watch(() => [props.sessionId, props.dimensionNames.join('\u0000')] as const, () => {
  cancel()
  items.value = {}
  expanded.value = Object.fromEntries(props.dimensionNames.map((name, index) => [name, index < 2]))
  reported.clear()
  retrying.value = null
  slow.value = false
  attempt = 0
  const token = epoch
  slowTimer = setTimeout(() => { if (token === epoch && needsPolling()) slow.value = true }, 12000)
  void poll(token)
}, { immediate: true })

onBeforeUnmount(cancel)
</script>

<template>
  <section v-if="dimensionNames.length" class="space-y-3" aria-label="参考表达与专项练习">
    <div class="flex flex-wrap items-center justify-between gap-2">
      <h3 class="text-sm font-extrabold text-gray-500">参考表达</h3>
      <span class="text-xs font-semibold text-gray-600">参考思路，非唯一答案</span>
    </div>
    <div v-for="name in dimensionNames" :key="name" class="rounded-2xl border border-violet-100 bg-violet-50/50 p-4">
      <button type="button" class="flex w-full items-center justify-between text-left text-sm font-bold text-violet-700"
        :aria-expanded="!!expanded[name]" @click="toggle(name)">
        <span>{{ name }}</span><span aria-hidden="true">{{ expanded[name] ? '收起' : '展开' }}</span>
      </button>
      <div v-if="expanded[name]" class="space-y-3">
        <template v-if="items[name]?.status === 'READY'">
          <p v-for="(point, index) in items[name]?.keyPoints" :key="index" class="text-sm leading-relaxed text-violet-800">
            {{ ['结论', '依据', '边界'][index] ?? '补充' }}：{{ point }}
          </p>
          <div class="rounded-xl bg-white/80 p-3">
            <p class="text-xs font-bold text-gray-500">你的原话</p>
            <p v-for="quote in items[name]?.evidenceQuotes" :key="quote" class="text-sm text-gray-600">「{{ quote }}」</p>
          </div>
          <div class="rounded-xl bg-white/90 p-3">
            <p class="text-xs font-bold text-violet-600">建议表达</p>
            <p class="text-sm leading-relaxed text-gray-700">{{ items[name]?.content }}</p>
          </div>
        </template>
        <p v-else-if="items[name]?.status === 'INSUFFICIENT'" class="text-sm font-medium text-gray-600">{{ items[name]?.message }}</p>
        <p v-else-if="items[name]?.status === 'UNEVALUATED'" class="text-sm text-amber-700">{{ items[name]?.message }}</p>
        <p v-else-if="items[name]?.status === 'ERROR'" role="status" class="text-sm text-red-600">{{ items[name]?.message }}</p>
        <p v-else-if="items[name]?.status === 'AVAILABLE'" class="text-sm font-medium text-gray-600">点击生成该维度的参考表达</p>
        <div v-else role="status" aria-label="参考表达生成中" class="space-y-2">
          <div class="h-3 w-3/4 animate-pulse rounded bg-violet-100" />
          <div class="h-3 w-full animate-pulse rounded bg-violet-100" />
          <p v-if="slow" class="text-sm text-amber-700">参考表达生成较慢，可稍后重试</p>
        </div>
        <button v-if="items[name]?.status !== 'READY' && items[name]?.status !== 'INSUFFICIENT' && items[name]?.status !== 'UNEVALUATED'" type="button"
          class="rounded-xl border border-violet-200 bg-white px-3 text-sm text-violet-700 disabled:opacity-50"
          :disabled="!!retrying" @click="generate(name)">
          {{ retrying === name ? '生成中…' : items[name]?.status === 'AVAILABLE' ? '生成参考表达' : '重试' }}
        </button>
        <RetrainActions :session-id="sessionId" :ability="name" />
      </div>
    </div>
  </section>
</template>
