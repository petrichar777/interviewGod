<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import type { AiChannel, AiModel, AiProbe, AiPurpose } from '@/api/modules/aiModels'
import { AI_PROBE_TIMEOUT_MS, probeAiModel } from '@/api/modules/aiModels'
import { AI_PURPOSE_META, PROBE_CHECK_LABEL } from './constants'
import { aiErrorMessage, isCanceledError } from './errors'
import {
  capabilityText,
  channelUsageBlockReason,
  modelBlockReason,
  modelCapabilityNotice,
  probeEvidenceGap,
} from './requirements'
import { formatDateTime } from '@/utils/date'

/**
 * 用途探测面板（B-05 / B-06 / R01 / R03）。
 *
 * 探测会向上游发起真实短请求并可能产生少量费用，因此：
 * - 必须由管理员显式点击，选择候选/用途后自动清空上一次结果；
 * - 只展示服务器返回的探测结论与证据，不做「本地按钮变色即生效」的假成功；
 * - 未知流式/JSON 能力允许测试（解除死锁），但必须取得对应检查项通过证据才能绑定；
 * - 测试由服务端统一限时，前端等待上限更长，并展示已等待时长与取消入口；
 * - 取消只停止本次等待，不宣称已终止服务器执行，也不把取消当作测试失败。
 */
const props = withDefaults(
  defineProps<{
    model: AiModel | null
    channel: AiChannel | null
    purpose: AiPurpose
    /** 额外阻断原因（如用途级限制），优先于默认规则 */
    blockedReason?: string | null
  }>(),
  { blockedReason: null },
)

const emit = defineEmits<{
  probed: [probe: AiProbe]
  reset: []
}>()

const probing = ref(false)
const probe = ref<AiProbe | null>(null)
const errorMessage = ref('')
const canceledMessage = ref('')
const elapsedSeconds = ref(0)

let activeSeq = 0
let controller: AbortController | null = null
let timer: ReturnType<typeof setInterval> | null = null
let startedAt = 0

const blocked = computed(
  () =>
    props.blockedReason ||
    channelUsageBlockReason(props.channel) ||
    modelBlockReason(props.model, props.purpose),
)

const capabilityNotice = computed(() => modelCapabilityNotice(props.model, props.purpose))
const checkList = computed(() => (Array.isArray(probe.value?.checks) ? probe.value!.checks : []))
const evidenceGap = computed(() => {
  if (!probe.value || probe.value.status !== 'PASS' || blocked.value) return null
  return probeEvidenceGap(probe.value, props.model, props.purpose)
})

function clearTimer() {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
}

/** 使当前等待失效：中止客户端请求（若仍在飞行）并清理计时器 */
function invalidateActive() {
  activeSeq += 1
  if (controller) {
    controller.abort()
    controller = null
  }
  clearTimer()
  probing.value = false
}

function startTimer() {
  startedAt = Date.now()
  elapsedSeconds.value = 0
  clearTimer()
  timer = setInterval(() => {
    elapsedSeconds.value = Math.max(0, Math.floor((Date.now() - startedAt) / 1000))
  }, 1000)
}

watch(
  () => [props.model?.id ?? null, props.purpose, props.channel?.id ?? null] as const,
  () => {
    invalidateActive()
    probe.value = null
    errorMessage.value = ''
    canceledMessage.value = ''
    emit('reset')
  },
)

onBeforeUnmount(invalidateActive)

function checkLabel(name: string) {
  return PROBE_CHECK_LABEL[name] || name
}

async function runProbe() {
  if (!props.model || blocked.value || probing.value) return
  invalidateActive()
  const modelId = props.model.id
  const purpose = props.purpose
  const seq = ++activeSeq
  probing.value = true
  errorMessage.value = ''
  canceledMessage.value = ''
  probe.value = null
  startTimer()
  controller = new AbortController()
  try {
    const result = await probeAiModel(modelId, { purpose }, { signal: controller.signal })
    if (seq !== activeSeq) return
    probe.value = result
    emit('probed', result)
  } catch (error) {
    if (seq !== activeSeq) return
    if (isCanceledError(error)) {
      canceledMessage.value = '已取消等待本次测试结果；如需结论请重新测试。'
      return
    }
    errorMessage.value = aiErrorMessage(error, '探测失败，请稍后重试')
  } finally {
    if (seq === activeSeq) {
      probing.value = false
      controller = null
      clearTimer()
    }
  }
}

function cancelWait() {
  if (!probing.value) return
  invalidateActive()
  canceledMessage.value =
    '已取消等待本次测试结果；服务器可能仍在执行该次请求并产生少量费用，如需结论请重新测试。'
}
</script>

<template>
  <div class="rounded-2xl border border-orange-100 bg-orange-50/60 p-4">
    <div class="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
      <div class="min-w-0">
        <p class="text-sm font-extrabold text-orange-800">按用途探测</p>
        <p class="mt-1 text-xs font-bold leading-relaxed text-orange-700">
          测试会按「{{ AI_PURPOSE_META[purpose].label }}」用途向上游发起真实短请求，可能产生少量费用（不扣站内用户次数）。
          请勿使用真实简历或面试内容；测试通过只代表本次调用与列出的检查项可用，不宣称全面适配。
        </p>
      </div>
      <button
        type="button"
        class="ui-btn-primary ui-btn-sm flex-shrink-0 disabled:cursor-not-allowed disabled:opacity-50"
        :disabled="Boolean(blocked) || probing || !model"
        @click="runProbe"
      >
        {{ probing ? '测试中…' : probe ? '重新测试' : '开始测试' }}
      </button>
    </div>

    <p v-if="blocked" class="mt-3 rounded-xl border border-red-200 bg-red-50 px-3 py-2 text-xs font-bold text-red-700">
      无法测试：{{ blocked }}
    </p>

    <div v-else class="mt-3 grid gap-2 text-xs font-bold text-gray-600 sm:grid-cols-3">
      <p class="break-all">候选模型：<span class="font-mono text-gray-800">{{ model?.modelId }}</span></p>
      <p>流式：{{ capabilityText(model?.streaming ?? null) }}</p>
      <p>JSON mode：{{ capabilityText(model?.jsonMode ?? null) }}</p>
    </div>

    <p
      v-if="!blocked && capabilityNotice"
      class="mt-3 rounded-xl border border-amber-200 bg-amber-50 px-3 py-2 text-xs font-bold text-amber-800"
    >
      {{ capabilityNotice }}
    </p>

    <div
      v-if="probing"
      class="mt-3 rounded-xl border border-orange-200 bg-white/80 px-3 py-3 text-xs font-bold text-orange-800"
      role="status"
      aria-live="polite"
    >
      <p>正在测试中… 已等待 {{ elapsedSeconds }} 秒</p>
      <p class="mt-1 font-medium leading-relaxed text-orange-700">
        服务器会统一限时执行本用途需要的检查项，前端最多等待约 {{ Math.round(AI_PROBE_TIMEOUT_MS / 1000) }} 秒，
        请勿重复点击或关闭页面。取消只会停止本次等待，上游请求可能仍会完成并产生少量费用。
      </p>
      <button type="button" class="ui-btn-secondary ui-btn-sm mt-2" @click="cancelWait">取消等待</button>
    </div>

    <p v-if="canceledMessage" class="mt-3 rounded-xl border border-gray-200 bg-white px-3 py-2 text-xs font-bold text-gray-700" role="status">
      {{ canceledMessage }}
    </p>

    <p v-if="errorMessage" class="ui-error-box mt-3" role="alert">{{ errorMessage }}</p>

    <div v-if="probe" class="mt-3 rounded-xl border border-white bg-white/80 p-3">
      <div class="flex flex-wrap items-center gap-2 text-xs font-extrabold">
        <span
          class="ui-chip"
          :class="probe.status === 'PASS' ? 'bg-emerald-50 text-emerald-700' : 'bg-red-50 text-red-700'"
        >
          {{ probe.status === 'PASS' ? '探测通过' : '探测失败' }}
        </span>
        <span class="text-gray-500">耗时 {{ probe.latencyMs }} ms</span>
        <span class="text-gray-500">有效期至 {{ formatDateTime(probe.expiresAt) }}</span>
        <span v-if="probe.errorCode" class="text-red-600">错误码：{{ probe.errorCode }}</span>
      </div>
      <ul class="mt-2 space-y-1">
        <li
          v-for="check in checkList"
          :key="check.name"
          class="flex flex-wrap items-start gap-2 text-xs font-bold"
          :class="check.passed ? 'text-emerald-700' : 'text-red-700'"
        >
          <span aria-hidden="true">{{ check.passed ? '✓' : '✗' }}</span>
          <span class="text-gray-800">{{ checkLabel(check.name) }}</span>
          <span class="text-gray-500">{{ check.detail }}</span>
        </li>
      </ul>
      <p v-if="!checkList.length" class="mt-2 text-xs font-bold text-gray-500">
        服务器未返回检查明细，仅以整体结论为准；缺少必要证据时不能完成绑定。
      </p>
      <p
        v-if="evidenceGap"
        class="mt-2 rounded-lg border border-amber-200 bg-amber-50 px-2.5 py-2 text-xs font-bold text-amber-800"
      >
        {{ evidenceGap }}
      </p>
      <p v-else-if="probe.status === 'PASS'" class="mt-2 text-xs font-bold text-emerald-700">
        已取得本用途要求的检查项证据，可在有效期内提交绑定或恢复。
      </p>
    </div>
  </div>
</template>
