<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import type { AiChannel, AiChannelType, AiBillingType, AiProviderPreset } from '@/api/modules/aiModels'
import { createAiChannel, patchAiChannel, rotateAiChannel } from '@/api/modules/aiModels'
import {
  BILLING_TYPE_LABEL,
  CHANNEL_TYPE_LABEL,
  DISCOVERY_MODE_LABEL,
  USAGE_POLICY_LABEL,
} from './constants'
import { aiErrorMessage } from './errors'
import AppModal from '@/components/common/AppModal.vue'
import AppSelect from '@/components/common/AppSelect.vue'
import { showActionSuccessToast } from '@/utils/toast'

/**
 * 渠道抽屉（B-04）。
 *
 * - 新增：厂商预设 + 自定义，官方 / 聚合 / 中转 / 套餐类型，Base URL、Key、名称、用途说明。
 * - 编辑：仅名称（URL/Key 不可覆盖，必须走 rotate 新建候选，旧渠道与绑定保留）。
 * - 换 Key/URL：POST /channels/{id}/rotate 新建候选渠道。
 * - API Key 只写：不拉取旧值、不回显、不写 localStorage/sessionStorage、不进错误文案；
 *   抽屉关闭或组件销毁即清空 DOM 与内存中的输入。
 */
const props = defineProps<{
  open: boolean
  mode: 'create' | 'edit' | 'rotate'
  channel: AiChannel | null
  presets: AiProviderPreset[]
}>()

const emit = defineEmits<{
  close: []
  saved: [channel: AiChannel]
  requestRotate: [channel: AiChannel]
}>()

const CUSTOM_PROVIDER = 'CUSTOM'

const form = reactive({
  providerCode: CUSTOM_PROVIDER,
  name: '',
  channelType: 'CUSTOM' as AiChannelType,
  billingType: 'PAYG' as AiBillingType,
  baseUrl: '',
  apiKey: '',
  policyEvidence: '',
})

const submitting = ref(false)
const errorMessage = ref('')

const isCreate = computed(() => props.mode === 'create')
const isRotate = computed(() => props.mode === 'rotate')
const title = computed(() => {
  if (isCreate.value) return '新增服务渠道'
  if (isRotate.value) return '换 Key / URL（新建候选渠道）'
  return '编辑渠道'
})

const providerOptions = computed(() => [
  { label: '自定义 API / 中转站', value: CUSTOM_PROVIDER },
  ...props.presets.map((preset) => ({ label: preset.name, value: preset.code })),
])

const selectedPreset = computed(
  () => props.presets.find((preset) => preset.code === form.providerCode) ?? null,
)

const channelTypeOptions = (Object.keys(CHANNEL_TYPE_LABEL) as AiChannelType[]).map((value) => ({
  label: CHANNEL_TYPE_LABEL[value],
  value,
}))

const billingTypeOptions = (Object.keys(BILLING_TYPE_LABEL) as AiBillingType[]).map((value) => ({
  label: BILLING_TYPE_LABEL[value],
  value,
}))

/** 套餐/自定义渠道需要显式填写对外业务用途与授权依据，页面只做提示，判定仍在后端 */
const needsPolicyNote = computed(
  () => form.channelType === 'PLAN' || form.channelType === 'CUSTOM' || form.channelType === 'AGGREGATOR',
)

const presetWarning = computed(() => {
  if (selectedPreset.value) {
    const preset = selectedPreset.value
    const discovery = `目录方式：${DISCOVERY_MODE_LABEL[preset.discoveryMode]}。`
    if (preset.usagePolicy === 'RESTRICTED') {
      return `${preset.name}：${preset.policyNote || '该预设明确限制业务调用'}。保存后仅作配置资料与合规目录管理，不可绑定业务用途，也不可做文本测试。${discovery}`
    }
    if (preset.usagePolicy === 'UNKNOWN') {
      return `${preset.name}：${preset.policyNote || '对外业务用途尚未核实'}。授权确认前后端会阻断测试与绑定。${discovery}`
    }
    return `${preset.name}：${USAGE_POLICY_LABEL[preset.usagePolicy]}。${discovery}目录来源会明确标注是账号实时接口还是官方公开目录，后者不代表账号已授权。`
  }
  return '自定义 API / 中转站：保存后同步目录时会优先尝试标准 GET {Base URL}/models 获取真实目录；若上游返回 404/405 不支持，则降级为手工模型 ID。目录可见不代表账号可调用，必须测试通过。渠道必须使用可信公网 HTTPS 域名，并确认对外业务用途、隐私与数据处理条款。'
})

/** 预设厂商的类型与计费由预设决定，页面不再允许手动覆盖（提交内容仍与预设一致） */
const presetTypesLocked = computed(() => selectedPreset.value !== null)

function resetForm() {
  const current = props.channel
  if (props.mode === 'create' || !current) {
    form.providerCode = CUSTOM_PROVIDER
    form.name = ''
    form.channelType = 'CUSTOM'
    form.billingType = 'PAYG'
    form.baseUrl = ''
    form.policyEvidence = ''
  } else {
    form.providerCode = current.providerCode
    form.name = isRotate.value ? `${current.name}（新凭据）` : current.name
    form.channelType = current.channelType
    form.billingType = current.billingType
    form.baseUrl = isRotate.value ? current.baseUrl : ''
    form.policyEvidence = current.policyEvidence ?? ''
  }
  form.apiKey = ''
  errorMessage.value = ''
  submitting.value = false
}

function clearSecret() {
  form.apiKey = ''
}

watch(
  () => [props.open, props.mode, props.channel?.id] as const,
  ([open]) => {
    if (open) {
      resetForm()
      return
    }
    clearSecret()
  },
  { immediate: true },
)

onBeforeUnmount(clearSecret)

watch(
  () => form.providerCode,
  (code) => {
    if (!isCreate.value) return
    const preset = props.presets.find((item) => item.code === code)
    if (!preset) {
      form.channelType = 'CUSTOM'
      form.billingType = 'PAYG'
      form.baseUrl = ''
      return
    }
    form.channelType = preset.channelType
    form.billingType = preset.billingType
    form.baseUrl = preset.baseUrlTemplate || ''
    if (!form.name.trim()) form.name = preset.name
  },
)

function validate(): string {
  if (!form.name.trim()) return '请填写渠道名称'
  if (isCreate.value || isRotate.value) {
    if (!form.baseUrl.trim()) return '请填写 Base URL'
    if (!/^https:\/\//i.test(form.baseUrl.trim())) return 'Base URL 必须使用 HTTPS'
    if (!form.apiKey.trim()) return '请填写 API Key（仅本次提交使用，不会保存到浏览器）'
  }
  return ''
}

async function submit() {
  if (submitting.value) return
  const reason = validate()
  if (reason) {
    errorMessage.value = reason
    return
  }
  submitting.value = true
  errorMessage.value = ''
  try {
    if (isCreate.value) {
      const channel = await createAiChannel({
        providerCode: form.providerCode,
        name: form.name.trim(),
        baseUrl: form.baseUrl.trim(),
        apiKey: form.apiKey,
        channelType: form.channelType,
        billingType: form.billingType,
        policyEvidence: form.policyEvidence.trim() || undefined,
      })
      showActionSuccessToast('渠道已创建，请先测试再绑定', 'top-right')
      emit('saved', channel)
      emit('close')
      return
    }
    const current = props.channel
    if (!current) {
      errorMessage.value = '渠道信息缺失，请刷新列表后重试'
      return
    }
    if (isRotate.value) {
      const channel = await rotateAiChannel(current.id, {
        name: form.name.trim() || undefined,
        baseUrl: form.baseUrl.trim(),
        apiKey: form.apiKey,
        revision: current.revision,
      })
      showActionSuccessToast('已创建新候选渠道，原渠道与绑定保持不变', 'top-right')
      emit('saved', channel)
      emit('close')
      return
    }
    const channel = await patchAiChannel(current.id, {
      name: form.name.trim(),
      revision: current.revision,
    })
    showActionSuccessToast('渠道名称已更新', 'top-right')
    emit('saved', channel)
    emit('close')
  } catch (error) {
    errorMessage.value = aiErrorMessage(error, isCreate.value ? '创建渠道失败' : '保存渠道失败')
    // 失败保留非秘密输入，立即清理秘密字段
    clearSecret()
  } finally {
    submitting.value = false
  }
}

function onPresetChange(value: string | number) {
  form.providerCode = String(value)
}

function onChannelTypeChange(value: string | number) {
  form.channelType = value as AiChannelType
}

function onBillingTypeChange(value: string | number) {
  form.billingType = value as AiBillingType
}

function onRequestRotate() {
  if (!props.channel) return
  emit('requestRotate', props.channel)
}
</script>

<template>
  <AppModal
    :open="open"
    :aria-label="title"
    :z-index="300"
    panel-class="max-w-2xl rounded-panel border border-white bg-white/95 shadow-overlay-lg backdrop-blur-xl"
    @close="emit('close')"
  >
    <div class="border-b border-gray-100 px-5 py-4 sm:px-6">
      <h2 class="text-lg font-extrabold text-gray-900">{{ title }}</h2>
      <p class="mt-1 text-sm font-medium text-gray-600">
        <template v-if="isRotate">
          新建候选渠道后，现有业务绑定仍指向旧渠道；测试通过并确认切换才会生效。
        </template>
        <template v-else-if="isCreate">
          渠道是访问凭据与计费入口。保存后需先测试，再按用途绑定；同一厂商可建多个渠道。
        </template>
        <template v-else>
          名称变更不影响连接与鉴权；URL / Key 不可直接覆盖，请使用「换 Key / URL」。
        </template>
      </p>
    </div>

    <div class="max-h-[70vh] space-y-4 overflow-y-auto px-5 py-5 sm:px-6">
      <div v-if="isCreate" class="grid gap-4 sm:grid-cols-2">
        <div class="sm:col-span-2">
          <label class="mb-1.5 block text-sm font-extrabold text-gray-700">厂商预设</label>
          <AppSelect
            :model-value="form.providerCode"
            :options="providerOptions"
            aria-label="厂商预设"
            @update:model-value="onPresetChange"
          />
          <p class="mt-1.5 text-xs font-bold leading-relaxed text-gray-500">{{ presetWarning }}</p>
          <a
            v-if="selectedPreset?.docsUrl"
            :href="selectedPreset.docsUrl"
            target="_blank"
            rel="noopener noreferrer"
            class="ui-link mt-1 text-xs"
          >
            查看官方文档
          </a>
        </div>
        <template v-if="!presetTypesLocked">
          <div>
            <label class="mb-1.5 block text-sm font-extrabold text-gray-700">渠道类型</label>
            <AppSelect
              :model-value="form.channelType"
              :options="channelTypeOptions"
              aria-label="渠道类型"
              @update:model-value="onChannelTypeChange"
            />
          </div>
          <div>
            <label class="mb-1.5 block text-sm font-extrabold text-gray-700">计费类型</label>
            <AppSelect
              :model-value="form.billingType"
              :options="billingTypeOptions"
              aria-label="计费类型"
              @update:model-value="onBillingTypeChange"
            />
          </div>
        </template>
        <div v-else class="rounded-xl bg-gray-50 px-3 py-2.5 text-xs font-bold text-gray-600 sm:col-span-2">
          <p>渠道类型：<span class="text-gray-800">{{ CHANNEL_TYPE_LABEL[form.channelType] }}</span> · 计费类型：<span class="text-gray-800">{{ BILLING_TYPE_LABEL[form.billingType] }}</span></p>
          <p class="mt-1 font-medium text-gray-500">由所选厂商预设决定，不可手动覆盖；用途许可与计费判定以服务端为准，如需不同计费/授权请选择对应预设或自定义渠道。</p>
        </div>
      </div>

      <div v-else class="grid gap-3 rounded-2xl bg-gray-50 p-4 text-xs font-bold text-gray-600 sm:grid-cols-2">
        <p>渠道类型：{{ CHANNEL_TYPE_LABEL[form.channelType] }}</p>
        <p>计费类型：{{ BILLING_TYPE_LABEL[form.billingType] }}</p>
        <p class="break-all sm:col-span-2">
          当前 Base URL：<span class="font-mono text-gray-800">{{ channel?.baseUrl }}</span>
        </p>
        <p class="sm:col-span-2">
          Key：{{ channel?.hasKey ? `已配置（${channel?.keyHint || '末位不可见'}）` : '未配置' }}。旧 Key 不可查看或复制。
        </p>
      </div>

      <div>
        <label for="ai-channel-name" class="mb-1.5 block text-sm font-extrabold text-gray-700">渠道名称</label>
        <input
          id="ai-channel-name"
          v-model="form.name"
          type="text"
          maxlength="80"
          class="ui-input"
          placeholder="例如：DeepSeek 官方-主账号"
        />
      </div>

      <div v-if="isCreate || isRotate">
        <label for="ai-channel-base-url" class="mb-1.5 block text-sm font-extrabold text-gray-700">Base URL</label>
        <input
          id="ai-channel-base-url"
          v-model="form.baseUrl"
          type="url"
          inputmode="url"
          spellcheck="false"
          class="ui-input font-mono text-xs sm:text-sm"
          placeholder="https://api.deepseek.com"
        />
        <p class="mt-1.5 text-xs font-bold text-gray-500">
          仅允许 HTTPS 公网地址；服务器会拒绝内网、回环、元数据和重定向，跨域不会发送本渠道 Key。
        </p>
      </div>

      <div v-if="isCreate || isRotate">
        <label for="ai-channel-key" class="mb-1.5 block text-sm font-extrabold text-gray-700">API Key</label>
        <input
          id="ai-channel-key"
          v-model="form.apiKey"
          type="password"
          autocomplete="new-password"
          spellcheck="false"
          data-lpignore="true"
          class="ui-input font-mono"
          :placeholder="isRotate ? '必填：新凭据不能复用旧 Key' : '只写不读：不会回显，也不会保存到浏览器'"
        />
        <p class="mt-1.5 text-xs font-bold text-gray-500">
          Key 仅用于本次提交，关闭抽屉即从内存与输入框清除；页面不会请求、展示或记录旧 Key。
        </p>
      </div>

      <div v-if="isCreate && needsPolicyNote">
        <label for="ai-channel-policy" class="mb-1.5 block text-sm font-extrabold text-gray-700">
          用途说明 / 授权依据（可选）
        </label>
        <textarea
          id="ai-channel-policy"
          v-model="form.policyEvidence"
          rows="2"
          maxlength="300"
          class="ui-input resize-y"
          placeholder="例如：企业版协议允许业务系统调用，授权编号 / 官方条款链接"
        />
        <p class="mt-1.5 text-xs font-bold text-gray-500">
          请勿填写 Key 或其他凭据；该说明会随渠道保存，供后续合规核对。
        </p>
      </div>

      <p v-if="errorMessage" class="ui-error-box">{{ errorMessage }}</p>
    </div>

    <div class="flex flex-col gap-2 border-t border-gray-100 px-5 py-4 sm:flex-row sm:justify-between sm:px-6">
      <button
        v-if="!isCreate && !isRotate && channel"
        type="button"
        class="ui-btn-secondary ui-btn-sm"
        :disabled="submitting"
        @click="onRequestRotate"
      >
        换 Key / URL
      </button>
      <span v-else />
      <div class="flex flex-col gap-2 sm:flex-row">
        <button type="button" class="ui-btn-secondary" :disabled="submitting" @click="emit('close')">取消</button>
        <button type="button" class="ui-btn-primary" :disabled="submitting" @click="submit">
          {{ submitting ? '提交中…' : isRotate ? '创建候选渠道' : isCreate ? '保存渠道' : '保存名称' }}
        </button>
      </div>
    </div>
  </AppModal>
</template>
