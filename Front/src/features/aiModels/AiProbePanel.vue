<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { AiChannel, AiModel, AiProbe, AiPurpose } from '@/api/modules/aiModels'
import { probeAiModel } from '@/api/modules/aiModels'
import { PROBE_CHECK_LABEL } from './constants'
import { aiErrorMessage } from './errors'
import { capabilityText, channelUsageBlockReason, modelUsageBlockReason } from './requirements'
import { formatDateTime } from '@/utils/date'

/**
 * 用途探测面板（B-05 / B-06）。
 *
 * 探测会向上游发起真实短请求并可能产生少量费用，因此：
 * - 必须由管理员显式点击，选择候选/用途后自动清空上一次结果；
 * - 只展示服务器返回的探测结论与 revision 依据，不做「本地按钮变色即生效」的假成功；
 * - 受限/未知授权、能力不匹配时直接阻断并说明原因。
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

const blocked = computed(
  () =>
    props.blockedReason ||
    channelUsageBlockReason(props.channel) ||
    modelUsageBlockReason(props.model, props.purpose),
)

const checkList = computed(() => probe.value?.checks ?? [])

watch(
  () => [props.model?.id ?? null, props.purpose, props.channel?.id ?? null] as const,
  () => {
    probe.value = null
    errorMessage.value = ''
    emit('reset')
  },
)

function checkLabel(name: string) {
  return PROBE_CHECK_LABEL[name] || name
}

async function runProbe() {
  if (!props.model || blocked.value || probing.value) return
  probing.value = true
  errorMessage.value = ''
  probe.value = null
  try {
    const result = await probeAiModel(props.model.id, { purpose: props.purpose })
    probe.value = result
    emit('probed', result)
  } catch (error) {
    errorMessage.value = aiErrorMessage(error, '探测失败，请稍后重试')
  } finally {
    probing.value = false
  }
}
</script>

<template>
  <div class="rounded-2xl border border-orange-100 bg-orange-50/60 p-4">
    <div class="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
      <div class="min-w-0">
        <p class="text-sm font-extrabold text-orange-800">按用途探测</p>
        <p class="mt-1 text-xs font-bold leading-relaxed text-orange-700">
          测试会向上游发起一次最小请求，可能产生少量费用（不扣站内用户次数）。请勿使用真实简历或面试内容。
          测试通过只代表本次调用可用，目录能力仍以来源标记为准。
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
      <p>候选模型：<span class="break-all font-mono text-gray-800">{{ model?.modelId }}</span></p>
      <p>流式：{{ capabilityText(model?.streaming ?? null) }}</p>
      <p>JSON mode：{{ capabilityText(model?.jsonMode ?? null) }}</p>
    </div>

    <p v-if="errorMessage" class="ui-error-box mt-3">{{ errorMessage }}</p>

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
        服务器未返回检查明细，仅以整体结论为准。
      </p>
    </div>
  </div>
</template>
