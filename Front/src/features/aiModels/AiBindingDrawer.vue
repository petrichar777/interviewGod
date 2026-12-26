<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { AiBinding, AiChannel, AiModel, AiProbe, AiPurpose } from '@/api/modules/aiModels'
import {
  getAiChannelCatalog,
  listAiChannels,
  updateAiBinding,
} from '@/api/modules/aiModels'
import {
  AI_PURPOSE_META,
  BILLING_TYPE_LABEL,
  BINDING_SOURCE_LABEL,
  CHANNEL_TYPE_LABEL,
  USAGE_POLICY_LABEL,
} from './constants'
import { aiErrorMessage, isConflictError } from './errors'
import {
  capabilityText,
  channelUsageBlockReason,
  isProbeUsable,
  modelBlockReason,
  modelCapabilityNotice,
  probeEvidenceGap,
} from './requirements'
import AiProbePanel from './AiProbePanel.vue'
import AppModal from '@/components/common/AppModal.vue'
import AppSelect from '@/components/common/AppSelect.vue'
import { useDebounceRef } from '@/composables/useDebounceRef'
import { showActionSuccessToast } from '@/utils/toast'

/**
 * 业务用途绑定切换（B-06）。
 *
 * 流程固定为：选择候选 → 按用途探测（提示会消耗上游额度）→ 查看影响 → 确认切换。
 * 提交使用服务器返回的 probeId 与当前 revision；409 时刷新当前值并要求重新测试，
 * 取消不改动绑定，恢复后重新读取真实状态。
 */
const props = defineProps<{
  open: boolean
  purpose: AiPurpose
  binding: AiBinding | null
}>()

const emit = defineEmits<{
  close: []
  changed: []
  conflict: []
}>()

const channels = ref<AiChannel[]>([])
const channelsLoading = ref(false)
const channelError = ref('')
const selectedChannelId = ref<number | null>(null)

const models = ref<AiModel[]>([])
const modelsLoading = ref(false)
const modelError = ref('')
const modelSearch = ref('')
const debouncedModelSearch = useDebounceRef(modelSearch, 350)
const selectedModelId = ref<number | null>(null)

const probe = ref<AiProbe | null>(null)
const submitting = ref(false)
const errorMessage = ref('')

/** 目录请求序号：渠道或搜索词变化后丢弃过期响应，避免慢请求覆盖新结果（R09） */
let modelRequestSeq = 0

const purposeMeta = computed(() => AI_PURPOSE_META[props.purpose])
const selectedChannel = computed(
  () => channels.value.find((channel) => channel.id === selectedChannelId.value) ?? null,
)
const selectedModel = computed(
  () => models.value.find((model) => model.id === selectedModelId.value) ?? null,
)

const channelOptions = computed(() =>
  channels.value.map((channel) => ({
    label: `${channel.name}（${CHANNEL_TYPE_LABEL[channel.channelType]} · ${USAGE_POLICY_LABEL[channel.usagePolicy]}）`,
    value: channel.id,
  })),
)

const channelBlockedReason = computed(() => channelUsageBlockReason(selectedChannel.value))
const modelBlockedReason = computed(() =>
  selectedModel.value ? modelBlockReason(selectedModel.value, props.purpose) : null,
)
const probeReady = computed(() => {
  const model = selectedModel.value
  if (!model || !probe.value) return false
  if (!isProbeUsable(probe.value, model.id, props.purpose)) return false
  return probeEvidenceGap(probe.value, model, props.purpose) === null
})
const currentText = computed(() => {
  const binding = props.binding
  if (!binding) return '读取中…'
  if (binding.source === 'LEGACY') return '环境默认配置（未在后台绑定）'
  return `${binding.channelName} / ${binding.modelId}`
})

async function loadChannels() {
  channelsLoading.value = true
  channelError.value = ''
  try {
    const data = await listAiChannels({ page: 1, size: 100 })
    channels.value = data.items
  } catch (error) {
    channelError.value = aiErrorMessage(error, '渠道列表加载失败')
  } finally {
    channelsLoading.value = false
  }
}

async function loadModels() {
  const channelId = selectedChannelId.value
  const keyword = debouncedModelSearch.value.trim() || undefined
  const seq = ++modelRequestSeq
  if (channelId == null) {
    models.value = []
    modelError.value = ''
    modelsLoading.value = false
    return
  }
  modelsLoading.value = true
  modelError.value = ''
  try {
    const data = await getAiChannelCatalog(channelId, {
      q: keyword,
      page: 1,
      size: 100,
    })
    // 渠道或搜索词已变化：丢弃过期响应，防止旧结果覆盖新结果（R09）
    if (
      seq !== modelRequestSeq ||
      channelId !== selectedChannelId.value ||
      (debouncedModelSearch.value.trim() || undefined) !== keyword
    ) {
      return
    }
    models.value = data.items
  } catch (error) {
    if (seq !== modelRequestSeq || channelId !== selectedChannelId.value) return
    models.value = []
    modelError.value = aiErrorMessage(error, '模型目录读取失败')
  } finally {
    if (seq === modelRequestSeq) modelsLoading.value = false
  }
}

function resetState() {
  modelRequestSeq += 1
  modelsLoading.value = false
  selectedChannelId.value = null
  selectedModelId.value = null
  models.value = []
  modelSearch.value = ''
  probe.value = null
  errorMessage.value = ''
  channelError.value = ''
  modelError.value = ''
  submitting.value = false
}

watch(
  () => props.open,
  (open) => {
    if (!open) {
      resetState()
      return
    }
    resetState()
    void loadChannels().then(() => {
      const binding = props.binding
      if (binding?.source === 'MANAGED' && binding.channelId != null) {
        const match = channels.value.find((channel) => channel.id === binding.channelId)
        if (match) {
          // 由 selectedChannelId 的 watcher 统一触发一次目录加载，避免重复请求
          selectedChannelId.value = match.id
        }
      }
    })
  },
  { immediate: true },
)

watch(selectedChannelId, () => {
  selectedModelId.value = null
  probe.value = null
  void loadModels()
})

watch(debouncedModelSearch, () => {
  if (props.open && selectedChannelId.value != null) void loadModels()
})

watch(selectedModelId, () => {
  probe.value = null
})

function selectModel(model: AiModel) {
  if (selectedModelId.value === model.id) return
  selectedModelId.value = model.id
}

function onChannelChange(value: string | number) {
  const next = Number(value)
  selectedChannelId.value = Number.isFinite(next) ? next : null
}

async function submit() {
  if (submitting.value) return
  if (!selectedModel.value || !probe.value) {
    errorMessage.value = '请先完成探测，探测通过后才能切换'
    return
  }
  if (!probeReady.value) {
    errorMessage.value = '探测结果已失效或与当前候选不匹配，请重新测试'
    return
  }
  if (channelBlockedReason.value || modelBlockedReason.value) {
    errorMessage.value = channelBlockedReason.value || modelBlockedReason.value || '当前候选不可绑定'
    return
  }
  submitting.value = true
  errorMessage.value = ''
  try {
    await updateAiBinding(props.purpose, {
      modelRecordId: selectedModel.value.id,
      probeId: probe.value.id,
      revision: props.binding?.revision ?? 0,
    })
    showActionSuccessToast(`${purposeMeta.value.label}已切换到新配置`, 'top-right')
    emit('changed')
    emit('close')
  } catch (error) {
    errorMessage.value = aiErrorMessage(error, '切换失败，原绑定保持不变')
    if (isConflictError(error)) {
      probe.value = null
      emit('conflict')
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <AppModal
    :open="open"
    :aria-label="`更换${purposeMeta.label}模型`"
    :z-index="280"
    panel-class="max-w-3xl rounded-panel border border-white bg-white/95 shadow-overlay-lg backdrop-blur-xl"
    @close="emit('close')"
  >
    <div class="border-b border-gray-100 px-5 py-4 sm:px-6">
      <h2 class="text-lg font-extrabold text-gray-900">更换「{{ purposeMeta.label }}」模型</h2>
      <p class="mt-1 text-sm font-medium text-gray-600">
        能力要求：{{ purposeMeta.requirement }}。只影响该用途，其余用途与进行中的任务不变。
      </p>
    </div>

    <div class="max-h-[70vh] space-y-5 overflow-y-auto px-5 py-5 sm:px-6">
      <section class="rounded-2xl border border-gray-100 bg-white p-4">
        <h3 class="text-sm font-extrabold text-gray-900">1. 选择候选渠道与模型</h3>
        <p class="mt-1 text-xs font-bold text-gray-500">
          当前生效：{{ currentText }}（{{ BINDING_SOURCE_LABEL[binding?.source ?? 'LEGACY'] }}，版本 v{{ binding?.revision ?? 0 }}）
        </p>

        <p v-if="channelError" class="ui-error-box mt-3">{{ channelError }}</p>

        <div class="mt-3">
          <label class="mb-1.5 block text-xs font-extrabold text-gray-600">服务渠道</label>
          <AppSelect
            :model-value="selectedChannelId"
            :options="channelOptions"
            :disabled="channelsLoading"
            :placeholder="channelsLoading ? '渠道加载中…' : '请选择渠道'"
            aria-label="选择服务渠道"
            @update:model-value="onChannelChange"
          />
          <p v-if="selectedChannel" class="mt-1.5 break-all text-xs font-bold text-gray-500">
            {{ CHANNEL_TYPE_LABEL[selectedChannel.channelType] }} ·
            {{ BILLING_TYPE_LABEL[selectedChannel.billingType] }} ·
            {{ selectedChannel.baseUrl }}
          </p>
          <p v-if="channelBlockedReason" class="mt-2 rounded-xl border border-red-200 bg-red-50 px-3 py-2 text-xs font-bold text-red-700">
            {{ channelBlockedReason }}
          </p>
        </div>

        <div class="mt-4">
          <label for="ai-binding-model-search" class="mb-1.5 block text-xs font-extrabold text-gray-600">筛选模型</label>
          <input
            id="ai-binding-model-search"
            v-model="modelSearch"
            type="search"
            class="ui-input"
            placeholder="按模型名称或 ID 搜索（搜索本地目录快照）"
          />
        </div>

        <p v-if="modelError" class="ui-error-box mt-3">{{ modelError }}</p>
        <p v-else-if="modelsLoading" class="mt-3 text-xs font-bold text-gray-500">模型目录读取中…</p>
        <p v-else-if="selectedChannelId != null && !models.length" class="mt-3 rounded-xl border border-dashed border-gray-300 bg-white px-3 py-4 text-center text-xs font-bold text-gray-500">
          该渠道目录中暂无匹配模型。可在「模型目录」页签同步或手工添加模型 ID 后再绑定。
        </p>

        <ul v-if="models.length" class="mt-3 max-h-64 space-y-2 overflow-y-auto" role="radiogroup" aria-label="候选模型">
          <li v-for="model in models" :key="model.id">
            <button
              type="button"
              role="radio"
              :aria-checked="selectedModelId === model.id"
              class="flex w-full flex-col gap-1 rounded-xl border px-3 py-2.5 text-left transition-colors"
              :class="
                selectedModelId === model.id
                  ? 'border-rose-300 bg-rose-50'
                  : 'border-gray-200 bg-white hover:border-rose-200 hover:bg-rose-50/40'
              "
              @click="selectModel(model)"
            >
              <span class="flex flex-wrap items-center gap-2">
                <span class="break-all font-mono text-xs font-extrabold text-gray-800">{{ model.modelId }}</span>
                <span class="ui-chip bg-gray-100 text-gray-600">{{ model.displayName }}</span>
                <span v-if="model.catalogStatus !== 'PRESENT'" class="ui-chip bg-amber-50 text-amber-700">
                  不在当前目录
                </span>
                <span v-if="!model.enabled" class="ui-chip bg-red-50 text-red-700">已停用</span>
              </span>
              <span class="text-xs font-bold text-gray-500">
                流式 {{ capabilityText(model.streaming) }} · JSON mode {{ capabilityText(model.jsonMode) }} ·
                输出上限 {{ model.maxOutputTokens ?? '未知' }}
              </span>
              <span
                v-if="modelBlockReason(model, purpose)"
                class="text-xs font-bold text-red-600"
              >
                {{ modelBlockReason(model, purpose) }}
              </span>
              <span
                v-else-if="modelCapabilityNotice(model, purpose)"
                class="text-xs font-bold text-amber-700"
              >
                {{ modelCapabilityNotice(model, purpose) }}
              </span>
            </button>
          </li>
        </ul>
      </section>

      <section class="rounded-2xl border border-gray-100 bg-white p-4">
        <h3 class="text-sm font-extrabold text-gray-900">2. 按用途探测</h3>
        <p class="mt-1 text-xs font-bold text-gray-500">
          探测通过且取得该用途要求的检查项证据后，30 分钟内可提交切换；更换候选或用途需重新测试。
          流式 / 原生 JSON mode 未知或标记不支持的模型都可重新测试验证，取得对应证据前不能绑定；简历用途的输出预算未知则必须先补充官方依据。
        </p>
        <div class="mt-3">
          <AiProbePanel
            :model="selectedModel"
            :channel="selectedChannel"
            :purpose="purpose"
            @probed="probe = $event"
            @reset="probe = null"
          />
        </div>
      </section>

      <section class="rounded-2xl border border-gray-100 bg-white p-4">
        <h3 class="text-sm font-extrabold text-gray-900">3. 确认影响</h3>
        <dl class="mt-2 space-y-2 text-xs font-bold text-gray-600">
          <div class="flex flex-col gap-1 rounded-xl bg-gray-50 px-3 py-2 sm:flex-row sm:items-center sm:justify-between">
            <dt>切换前</dt>
            <dd class="break-all text-gray-800">{{ currentText }}</dd>
          </div>
          <div class="flex flex-col gap-1 rounded-xl bg-rose-50 px-3 py-2 sm:flex-row sm:items-center sm:justify-between">
            <dt>切换后</dt>
            <dd class="break-all text-rose-700">
              {{ selectedChannel?.name || '未选择渠道' }} / {{ selectedModel?.modelId || '未选择模型' }}
            </dd>
          </div>
          <div class="rounded-xl bg-gray-50 px-3 py-2">
            <dt>影响范围</dt>
            <dd class="mt-1 font-medium leading-relaxed text-gray-600">
              仅「{{ purposeMeta.label }}」用途切换，其余 4 个用途保持不变；正在执行的任务不会中途换配置，下一次新调用才使用新渠道。
              探测结果：{{ probeReady ? '有效且证据完整' : '未通过、证据不完整或已过期' }}。
            </dd>
          </div>
        </dl>

        <p v-if="errorMessage" class="ui-error-box mt-3">{{ errorMessage }}</p>

        <div class="mt-3 flex flex-col gap-2 sm:flex-row sm:justify-end">
          <button type="button" class="ui-btn-secondary" :disabled="submitting" @click="emit('close')">取消</button>
          <button
            type="button"
            class="ui-btn-primary"
            :disabled="submitting || !probeReady || Boolean(channelBlockedReason) || Boolean(modelBlockedReason)"
            @click="submit"
          >
            {{ submitting ? '切换中…' : '确认切换' }}
          </button>
        </div>
        <p class="mt-2 text-right text-xs font-bold text-gray-500">取消不会改变当前绑定。</p>
      </section>
    </div>
  </AppModal>
</template>
