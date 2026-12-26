<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import type {
  AiAuditItem,
  AiBinding,
  AiBindingSource,
  AiChannel,
  AiModel,
  AiProbe,
  AiPurpose,
} from '@/api/modules/aiModels'
import {
  getAiChannelCatalog,
  listAiAudit,
  listAiBindings,
  listAiChannels,
  restoreAiBinding,
} from '@/api/modules/aiModels'
import { AI_PURPOSES, AI_PURPOSE_META, BINDING_SOURCE_LABEL } from './constants'
import { aiErrorMessage, isConflictError, isForbiddenError } from './errors'
import {
  capabilityText,
  channelUsageBlockReason,
  isProbeUsable,
  modelBlockReason,
  probeEvidenceGap,
} from './requirements'
import { restorableBindingTargets, type RestorableBindingTarget } from './restoreTargets'
import AppEmptyState from '@/components/common/AppEmptyState.vue'
import AppErrorState from '@/components/common/AppErrorState.vue'
import AppLoading from '@/components/common/AppLoading.vue'
import AppModal from '@/components/common/AppModal.vue'
import AppSelect from '@/components/common/AppSelect.vue'
import AiProbePanel from './AiProbePanel.vue'
import { formatDateTime } from '@/utils/date'
import { showActionSuccessToast, showErrorToast } from '@/utils/toast'

/**
 * 业务配置页签（B-03 / B-06 / B-07 / R02 / R05）。
 *
 * - 区分「后台配置来源」与「运行时实际生效来源」：总开关关闭时后台配置仅预置、未生效，禁止变更；
 * - 更换走探测 + 确认，恢复需二次确认并重新验证，且只影响当前用途；
 * - 历史恢复只列出该用途成功切换过的后台配置，必须对目标模型重新探测并提交 probeId；
 * - 恢复环境默认需显式勾选确认，失败不改变当前绑定。
 */
const emit = defineEmits<{
  switch: [purpose: AiPurpose, binding: AiBinding]
  changed: []
}>()

const bindings = ref<AiBinding[]>([])
const loading = ref(false)
const errorMessage = ref('')
const forbidden = ref(false)

const bindingMap = computed(() => {
  const map = new Map<AiPurpose, AiBinding>()
  bindings.value.forEach((item) => map.set(item.purpose, item))
  return map
})

/** 配置管理总开关：后端未返回该字段的旧版本按开启兼容 */
const configEnabled = computed(() => {
  const first = bindings.value[0]
  return first ? first.configEnabled !== false : true
})

const configuredManagedCount = computed(
  () => bindings.value.filter((item) => item.source === 'MANAGED').length,
)
const effectiveManagedCount = computed(
  () => bindings.value.filter((item) => effectiveSourceOf(item) === 'MANAGED').length,
)

function effectiveSourceOf(binding?: AiBinding | null): AiBindingSource {
  if (!binding) return 'LEGACY'
  if (!configEnabled.value) return 'LEGACY'
  return binding.effectiveSource ?? binding.source
}

function isPreconfiguredNotEffective(binding?: AiBinding | null): boolean {
  return Boolean(binding && binding.source === 'MANAGED' && effectiveSourceOf(binding) === 'LEGACY')
}

async function load() {
  loading.value = true
  errorMessage.value = ''
  forbidden.value = false
  try {
    bindings.value = await listAiBindings()
  } catch (error) {
    forbidden.value = isForbiddenError(error)
    errorMessage.value = aiErrorMessage(error, '业务配置读取失败')
  } finally {
    loading.value = false
  }
}

onMounted(load)
defineExpose({ reload: load })

// ── 恢复配置 ──

const restoreState = reactive({
  open: false,
  purpose: 'INTERVIEW' as AiPurpose,
  target: 'LEGACY' as 'LEGACY' | 'AUDIT',
  auditId: null as number | null,
  revision: 0,
  currentModelRecordId: null as number | null,
  submitting: false,
  error: '',
  loadingRecords: false,
  recordsError: '',
  legacyConfirmed: false,
  loadingTarget: false,
  targetError: '',
  outcome: '' as '' | 'FAILED' | 'UNKNOWN',
  statusRefreshFailed: false,
  refreshingStatus: false,
})

const auditRecords = ref<AiAuditItem[]>([])
const restorableTargets = computed(() =>
  restorableBindingTargets(auditRecords.value, restoreState.purpose, restoreState.currentModelRecordId),
)
const selectedRestoreTarget = computed(
  () => restorableTargets.value.find((item) => item.auditId === restoreState.auditId) ?? null,
)

const channels = ref<AiChannel[]>([])
const channelsError = ref('')
let channelsPromise: Promise<void> | null = null

const targetChannel = ref<AiChannel | null>(null)
const targetModel = ref<AiModel | null>(null)
const restoreProbe = ref<AiProbe | null>(null)

let auditSeq = 0
let targetSeq = 0

async function loadChannels(force = false) {
  if (channelsPromise) return channelsPromise
  if (!force && channels.value.length) return
  channelsError.value = ''
  channelsPromise = (async () => {
    try {
      const data = await listAiChannels({ page: 1, size: 100 })
      channels.value = data.items
    } catch (error) {
      channels.value = []
      channelsError.value = aiErrorMessage(error, '渠道列表读取失败，无法解析历史恢复目标')
    } finally {
      channelsPromise = null
    }
  })()
  return channelsPromise
}

async function loadAuditRecords(purpose: AiPurpose) {
  const seq = ++auditSeq
  restoreState.loadingRecords = true
  restoreState.recordsError = ''
  try {
    const data = await listAiAudit({ purpose, page: 1, size: 100 })
    if (seq !== auditSeq || purpose !== restoreState.purpose) return
    auditRecords.value = data.items
  } catch (error) {
    if (seq !== auditSeq) return
    auditRecords.value = []
    restoreState.recordsError = aiErrorMessage(error, '操作记录读取失败，仍可恢复环境默认配置')
  } finally {
    if (seq === auditSeq) restoreState.loadingRecords = false
  }
}

const restoreChannelBlocked = computed(() =>
  restoreState.target === 'AUDIT' && targetChannel.value
    ? channelUsageBlockReason(targetChannel.value)
    : null,
)
const restoreModelBlocked = computed(() =>
  restoreState.target === 'AUDIT' && targetModel.value
    ? modelBlockReason(targetModel.value, restoreState.purpose)
    : null,
)
const restoreProbeReady = computed(() => {
  if (!targetModel.value || !restoreProbe.value) return false
  if (!isProbeUsable(restoreProbe.value, targetModel.value.id, restoreState.purpose)) return false
  return probeEvidenceGap(restoreProbe.value, targetModel.value, restoreState.purpose) === null
})

const restoreCurrentText = computed(() => {
  const binding = bindingMap.value.get(restoreState.purpose)
  if (!binding) return '读取中…'
  return `${BINDING_SOURCE_LABEL[effectiveSourceOf(binding)]}：${binding.channelName} / ${binding.modelId}`
})

/** 是否收到了服务端返回的业务响应（带数字业务码）；无业务码多为客户端超时/断网或网关错误 */
function hasServerBusinessCode(error: unknown): boolean {
  return Boolean(error && typeof error === 'object' && typeof (error as { code?: unknown }).code === 'number')
}

/** 仅刷新恢复弹窗关心的绑定与版本，避免失败时清空主列表视图 */
async function reloadRestoreState(): Promise<boolean> {
  restoreState.refreshingStatus = true
  try {
    const list = await listAiBindings()
    bindings.value = list
    const refreshed = list.find((item) => item.purpose === restoreState.purpose)
    if (refreshed) {
      restoreState.revision = refreshed.revision
      restoreState.currentModelRecordId = refreshed.modelRecordId
    }
    restoreState.statusRefreshFailed = false
    return true
  } catch {
    restoreState.statusRefreshFailed = true
    return false
  } finally {
    restoreState.refreshingStatus = false
  }
}

async function retryReloadRestoreState() {
  if (restoreState.refreshingStatus || restoreState.submitting) return
  const ok = await reloadRestoreState()
  if (ok) {
    restoreState.error = `已重新读取当前配置：${restoreCurrentText.value}。请核对后再决定是否重试。`
  } else {
    restoreState.error = '重新读取最新配置仍未成功。请先手动刷新页面核实当前绑定，再决定是否恢复。'
  }
}

const restoreSubmitDisabled = computed(() => {
  if (restoreState.submitting || restoreState.refreshingStatus || restoreState.statusRefreshFailed) return true
  if (restoreState.target === 'LEGACY') return !restoreState.legacyConfirmed
  if (!restoreState.auditId || !selectedRestoreTarget.value) return true
  if (restoreState.loadingTarget || restoreState.targetError) return true
  if (!targetModel.value || !targetChannel.value) return true
  if (restoreChannelBlocked.value || restoreModelBlocked.value) return true
  return !restoreProbeReady.value
})

function openRestore(binding: AiBinding) {
  if (!configEnabled.value) return
  auditSeq += 1
  targetSeq += 1
  restoreState.purpose = binding.purpose
  restoreState.target = 'LEGACY'
  restoreState.auditId = null
  restoreState.revision = binding.revision
  restoreState.currentModelRecordId = binding.source === 'MANAGED' ? binding.modelRecordId : null
  restoreState.submitting = false
  restoreState.error = ''
  restoreState.loadingRecords = false
  restoreState.recordsError = ''
  restoreState.legacyConfirmed = false
  restoreState.loadingTarget = false
  restoreState.targetError = ''
  restoreState.outcome = ''
  restoreState.statusRefreshFailed = false
  restoreState.refreshingStatus = false
  restoreState.open = true
  auditRecords.value = []
  targetChannel.value = null
  targetModel.value = null
  restoreProbe.value = null
  void loadChannels(true)
  void loadAuditRecords(binding.purpose)
}

function closeRestore() {
  if (restoreState.submitting) return
  targetSeq += 1
  auditSeq += 1
  restoreState.open = false
  restoreState.auditId = null
  restoreState.error = ''
  restoreState.loadingTarget = false
  restoreState.targetError = ''
  restoreState.outcome = ''
  restoreState.statusRefreshFailed = false
}

function onTargetChange(value: string | number) {
  if (restoreState.submitting) return
  restoreState.target = value === 'AUDIT' ? 'AUDIT' : 'LEGACY'
  restoreState.error = ''
  restoreState.outcome = ''
  restoreState.statusRefreshFailed = false
  restoreState.legacyConfirmed = false
  if (restoreState.target === 'LEGACY') {
    targetSeq += 1
    restoreState.auditId = null
    restoreState.loadingTarget = false
    restoreState.targetError = ''
    targetChannel.value = null
    targetModel.value = null
    restoreProbe.value = null
  }
}

async function loadRestoreTarget(target: RestorableBindingTarget) {
  const seq = ++targetSeq
  restoreState.loadingTarget = true
  restoreState.targetError = ''
  restoreState.error = ''
  targetChannel.value = null
  targetModel.value = null
  restoreProbe.value = null
  try {
    if (!channels.value.length) await loadChannels()
    if (seq !== targetSeq) return
    if (channelsError.value) {
      restoreState.targetError = channelsError.value
      return
    }
    const channel =
      target.channelId != null
        ? channels.value.find((item) => item.id === target.channelId) ?? null
        : null
    if (!channel) {
      restoreState.targetError = '历史配置对应的渠道已不存在或不在可读取列表中，无法恢复'
      return
    }
    targetChannel.value = channel
    let model: AiModel | null = null
    try {
      const catalog = await getAiChannelCatalog(channel.id, {
        q: target.modelId,
        page: 1,
        size: 100,
      })
      if (seq !== targetSeq) return
      model = catalog.items.find((item) => item.id === target.modelRecordId) ?? null
    } catch (error) {
      if (seq !== targetSeq) return
      restoreState.targetError = aiErrorMessage(error, '历史配置目标模型读取失败')
      return
    }
    if (seq !== targetSeq) return
    if (!model) {
      restoreState.targetError = '历史配置对应的模型已不存在或不在该渠道目录记录中，无法恢复'
      return
    }
    targetModel.value = model
  } finally {
    if (seq === targetSeq) restoreState.loadingTarget = false
  }
}

function selectRestoreTarget(target: RestorableBindingTarget) {
  if (restoreState.submitting) return
  if (restoreState.auditId === target.auditId && targetModel.value) return
  restoreState.auditId = target.auditId
  restoreState.error = ''
  void loadRestoreTarget(target)
}

async function submitRestore() {
  if (restoreState.submitting) return
  if (restoreState.target === 'AUDIT') {
    if (!restoreState.auditId || !selectedRestoreTarget.value) {
      restoreState.error = '请选择要恢复的历史配置'
      return
    }
    if (restoreState.loadingTarget || restoreState.targetError) {
      restoreState.error = restoreState.targetError || '恢复目标尚未读取完成'
      return
    }
    if (!targetModel.value || !targetChannel.value) {
      restoreState.error = '恢复目标尚未就绪，请重新选择历史记录'
      return
    }
    if (restoreChannelBlocked.value || restoreModelBlocked.value) {
      restoreState.error = restoreChannelBlocked.value || restoreModelBlocked.value || '当前恢复目标不可用'
      return
    }
    if (!restoreProbeReady.value || !restoreProbe.value) {
      restoreState.error = '请先对恢复目标完成该用途的探测，探测通过且证据完整后才能恢复'
      return
    }
  } else if (!restoreState.legacyConfirmed) {
    restoreState.error = '请先确认部署侧环境默认配置可用'
    return
  }
  restoreState.submitting = true
  restoreState.error = ''
  restoreState.outcome = ''
  restoreState.statusRefreshFailed = false
  try {
    const updated = await restoreAiBinding(restoreState.purpose, {
      auditId: restoreState.target === 'AUDIT' ? restoreState.auditId : null,
      probeId: restoreState.target === 'AUDIT' ? restoreProbe.value?.id ?? null : null,
      revision: restoreState.revision,
    })
    if (restoreState.target === 'LEGACY') {
      showActionSuccessToast(
        `基础可用性检测已通过，「${AI_PURPOSE_META[restoreState.purpose].label}」已恢复为环境默认配置`,
        'top-right',
      )
    } else {
      showActionSuccessToast(
        `已恢复「${AI_PURPOSE_META[restoreState.purpose].label}」配置：${updated.channelName} / ${updated.modelId}`,
        'top-right',
      )
    }
    restoreState.open = false
    await load()
    emit('changed')
  } catch (error) {
    const knownServerFailure = hasServerBusinessCode(error)
    restoreState.outcome = knownServerFailure ? 'FAILED' : 'UNKNOWN'
    restoreProbe.value = null
    const baseMessage = aiErrorMessage(error, '服务端未返回明确结果').replace(/[。\s]+$/, '')
    if (isConflictError(error)) {
      restoreState.error = `本次恢复未提交成功（配置冲突）：${baseMessage}。当前配置可能已被其他操作更新。`
    } else if (knownServerFailure) {
      restoreState.error = `${baseMessage}。本次恢复未执行成功（服务端明确拒绝或基础检测未通过）。`
    } else {
      restoreState.error = `${baseMessage}。本次恢复结果未知：客户端超时或连接中断，服务端可能已完成也可能未完成恢复，不能假定绑定未变。`
    }
    const refreshed = await reloadRestoreState()
    if (refreshed) {
      restoreState.error += ` 已刷新当前配置状态：${restoreCurrentText.value}。请核对后再决定是否重试。`
    } else {
      restoreState.error += ' 暂时无法读取最新配置，请先点击「重新读取当前状态」或手动刷新核实，暂勿重复提交。'
    }
  } finally {
    restoreState.submitting = false
  }
}

async function copyModelId(modelId: string) {
  if (!modelId || !navigator.clipboard) return
  try {
    await navigator.clipboard.writeText(modelId)
    showActionSuccessToast('模型 ID 已复制', 'top-right')
  } catch {
    showErrorToast('复制失败，请手动选择文本复制', '复制失败', 'top-right')
  }
}

const restoreTargetOptions = [
  { label: '恢复环境默认（恢复前进行基础可用性检测）', value: 'LEGACY' },
  { label: '从历史成功配置恢复（需重新测试）', value: 'AUDIT' },
]

function lastUpdatedText(purpose: AiPurpose) {
  const updatedAt = bindingMap.value.get(purpose)?.updatedAt
  return updatedAt ? formatDateTime(updatedAt) : '未知'
}
</script>

<template>
  <div class="space-y-4">
    <div class="flex flex-wrap items-center justify-between gap-3">
      <p v-if="configEnabled" class="text-sm font-bold text-gray-600">
        共 {{ bindings.length }} 个用途，其中
        <span class="font-extrabold text-rose-700">{{ effectiveManagedCount }}</span> 项实际使用后台配置，
        <span class="font-extrabold text-gray-800">{{ bindings.length - effectiveManagedCount }}</span> 项实际沿用环境默认。
      </p>
      <p v-else class="text-sm font-bold text-amber-900">
        后台配置总开关已关闭：{{ configuredManagedCount }} 项后台配置仅预置、未生效，当前
        <span class="font-extrabold">{{ bindings.length }}</span> 个用途实际运行环境默认配置。
      </p>
      <button type="button" class="ui-btn-secondary ui-btn-sm" :disabled="loading" @click="load">
        {{ loading ? '刷新中…' : '刷新当前状态' }}
      </button>
    </div>

    <div
      v-if="!loading && !errorMessage && !forbidden && bindings.length && !configEnabled"
      class="rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-xs font-bold leading-relaxed text-amber-900"
      role="alert"
    >
      配置管理总开关已关闭（ai.config.enabled=false）：后台保存的绑定仅作预置、当前未生效，所有用途实际运行环境默认（legacy）配置。
      关闭期间禁止更换与恢复；如需启用后台配置，请由运维在服务端开启开关后再刷新本页。
    </div>

    <AppLoading v-if="loading && !bindings.length" :rows="4" text="正在读取当前生效配置…" />

    <div v-else-if="forbidden" class="ui-error-box" role="alert">
      权限不足：当前账号无权查看 AI 模型配置。请使用管理员账号登录；该限制由服务端鉴权决定，隐藏入口不能替代。
    </div>

    <AppErrorState
      v-else-if="errorMessage"
      :message="errorMessage"
      retry-text="重新读取"
      @retry="load"
    />

    <AppEmptyState
      v-else-if="!bindings.length"
      message="暂无生效配置"
      hint="后端未返回任何用途绑定，请确认服务版本与迁移是否已执行。"
    />

    <div v-else class="grid gap-3 lg:grid-cols-2">
      <article
        v-for="purpose in AI_PURPOSES"
        :key="purpose"
        class="ui-card-feature flex flex-col justify-between gap-3"
      >
        <div>
          <div class="flex flex-wrap items-center gap-2">
            <h3 class="text-base font-extrabold text-gray-900">{{ AI_PURPOSE_META[purpose].label }}</h3>
            <span
              class="ui-chip"
              :class="
                bindingMap.get(purpose)?.source === 'MANAGED'
                  ? 'bg-rose-50 text-rose-700'
                  : 'bg-gray-100 text-gray-600'
              "
            >
              配置来源：{{ BINDING_SOURCE_LABEL[bindingMap.get(purpose)?.source ?? 'LEGACY'] }}
            </span>
            <span
              v-if="isPreconfiguredNotEffective(bindingMap.get(purpose))"
              class="ui-chip bg-amber-50 text-amber-800"
            >
              实际：{{ BINDING_SOURCE_LABEL[effectiveSourceOf(bindingMap.get(purpose))] }}（未生效）
            </span>
            <span class="ui-chip bg-gray-100 text-gray-600">v{{ bindingMap.get(purpose)?.revision ?? 0 }}</span>
          </div>
          <p class="mt-1 text-xs font-bold leading-relaxed text-gray-500">
            {{ AI_PURPOSE_META[purpose].scene }}<br />
            能力要求：{{ AI_PURPOSE_META[purpose].requirement }}
          </p>

          <div class="mt-3 rounded-xl bg-gray-50 px-3 py-2">
            <p class="text-xs font-bold text-gray-500">当前实际生效</p>
            <template v-if="effectiveSourceOf(bindingMap.get(purpose)) === 'MANAGED'">
              <p class="mt-1 break-all text-sm font-extrabold text-gray-800">
                {{ bindingMap.get(purpose)?.channelName }}
              </p>
              <button
                type="button"
                class="mt-0.5 block max-w-full break-all text-left font-mono text-xs font-bold text-rose-700 underline-offset-2 hover:underline"
                :title="`复制模型 ID：${bindingMap.get(purpose)?.modelId}`"
                @click="copyModelId(bindingMap.get(purpose)?.modelId || '')"
              >
                {{ bindingMap.get(purpose)?.modelId }}
              </button>
            </template>
            <template v-else>
              <p class="mt-1 text-sm font-extrabold text-gray-700">
                {{ isPreconfiguredNotEffective(bindingMap.get(purpose)) ? '环境默认配置（后台配置未生效）' : '环境默认配置（未在后台绑定）' }}
              </p>
              <p v-if="isPreconfiguredNotEffective(bindingMap.get(purpose))" class="mt-1 break-all text-xs font-bold text-amber-800">
                后台已预置：{{ bindingMap.get(purpose)?.channelName }} / {{ bindingMap.get(purpose)?.modelId }}
              </p>
            </template>
            <p class="mt-1 text-xs font-bold text-gray-500">
              最近变更：{{ lastUpdatedText(purpose) }}
            </p>
          </div>
        </div>

        <div class="flex flex-wrap items-center gap-2">
          <button
            type="button"
            class="ui-btn-primary ui-btn-sm flex-1 disabled:cursor-not-allowed disabled:opacity-50"
            :disabled="!configEnabled || !bindingMap.get(purpose)"
            :title="!configEnabled ? '配置管理总开关已关闭，后台配置未生效，禁止变更' : ''"
            @click="configEnabled && bindingMap.get(purpose) && emit('switch', purpose, bindingMap.get(purpose)!)"
          >
            更换
          </button>
          <button
            type="button"
            class="ui-btn-secondary ui-btn-sm flex-1 disabled:cursor-not-allowed disabled:opacity-50"
            :disabled="!configEnabled || bindingMap.get(purpose)?.source === 'LEGACY'"
            :title="
              !configEnabled
                ? '配置管理总开关已关闭，后台配置未生效，禁止变更'
                : bindingMap.get(purpose)?.source === 'LEGACY'
                  ? '当前配置来源已是环境默认，无可恢复的历史配置'
                  : '恢复环境默认或历史成功配置（会重新验证）'
            "
            @click="configEnabled && bindingMap.get(purpose) && openRestore(bindingMap.get(purpose)!)"
          >
            恢复
          </button>
        </div>
      </article>
    </div>

    <AppModal
      :open="restoreState.open"
      aria-label="恢复配置"
      :z-index="260"
      panel-class="max-w-2xl rounded-panel border border-white bg-white/95 shadow-overlay-lg backdrop-blur-xl"
      @close="closeRestore"
    >
      <div class="border-b border-gray-100 px-5 py-4">
        <h3 class="text-lg font-extrabold text-gray-900">恢复「{{ AI_PURPOSE_META[restoreState.purpose].label }}」配置</h3>
        <p class="mt-1 text-sm font-medium text-gray-600">
          恢复只影响该用途；历史配置需对目标重新测试，环境默认恢复前进行基础可用性检测。服务端明确拒绝时不改变配置；客户端超时或断网时结果可能未知，请先核实。
        </p>
        <p class="mt-2 rounded-xl bg-gray-50 px-3 py-2 text-xs font-bold text-gray-700">
          当前读取到的状态：{{ restoreCurrentText }}
        </p>
      </div>
      <div class="max-h-[70vh] space-y-4 overflow-y-auto px-5 py-4">
        <div>
          <label class="mb-1.5 block text-sm font-extrabold text-gray-700">恢复目标</label>
          <AppSelect
            :model-value="restoreState.target"
            :options="restoreTargetOptions"
            :disabled="restoreState.submitting"
            aria-label="恢复目标"
            @update:model-value="onTargetChange"
          />
        </div>

        <template v-if="restoreState.target === 'AUDIT'">
          <div>
            <p class="mb-1.5 text-sm font-extrabold text-gray-700">可恢复的历史成功配置</p>
            <p v-if="restoreState.loadingRecords" class="rounded-xl bg-gray-50 px-3 py-3 text-xs font-bold text-gray-600" role="status">
              正在读取该用途的历史成功配置…
            </p>
            <div v-else-if="restoreState.recordsError" class="rounded-xl border border-red-200 bg-red-50 px-3 py-2 text-xs font-bold text-red-700">
              <p>{{ restoreState.recordsError }}</p>
              <button
                type="button"
                class="ui-btn-secondary ui-btn-sm mt-2"
                :disabled="restoreState.loadingRecords"
                @click="loadAuditRecords(restoreState.purpose)"
              >
                重新读取历史记录
              </button>
            </div>
            <p v-else-if="!restorableTargets.length" class="rounded-xl border border-dashed border-gray-300 bg-white px-3 py-4 text-center text-xs font-bold text-gray-500">
              暂无可恢复的历史后台配置。仅列出该用途成功切换过、且不是当前配置的目标；恢复环境默认请选择上方选项。
            </p>
            <ul v-else class="max-h-56 space-y-2 overflow-y-auto" role="radiogroup" aria-label="可恢复的历史配置">
              <li v-for="target in restorableTargets" :key="target.auditId">
                <button
                  type="button"
                  role="radio"
                  :aria-checked="restoreState.auditId === target.auditId"
                  class="flex w-full flex-col gap-1 rounded-xl border px-3 py-2.5 text-left transition-colors"
                  :class="
                    restoreState.auditId === target.auditId
                      ? 'border-rose-300 bg-rose-50'
                      : 'border-gray-200 bg-white hover:border-rose-200 hover:bg-rose-50/40'
                  "
                  @click="selectRestoreTarget(target)"
                >
                  <span class="flex flex-wrap items-center gap-2">
                    <span class="break-all font-mono text-xs font-extrabold text-gray-800">{{ target.modelId }}</span>
                    <span class="ui-chip bg-gray-100 text-gray-600">{{ target.channelName }}</span>
                  </span>
                  <span class="text-xs font-bold text-gray-500">
                    {{ formatDateTime(target.createdAt) }} · {{ target.action }} · 记录 #{{ target.auditId }}
                  </span>
                </button>
              </li>
            </ul>
          </div>

          <div v-if="restoreState.auditId && restoreState.loadingTarget" class="rounded-xl bg-gray-50 px-3 py-3 text-xs font-bold text-gray-600" role="status">
            正在读取恢复目标的渠道与模型状态…
          </div>
          <p v-else-if="restoreState.auditId && restoreState.targetError" class="ui-error-box" role="alert">
            {{ restoreState.targetError }}
          </p>
          <template v-else-if="selectedRestoreTarget && targetChannel && targetModel">
            <div class="rounded-xl bg-gray-50 px-3 py-2 text-xs font-bold text-gray-600">
              <p>
                恢复目标：<span class="text-gray-800">{{ targetChannel.name }}</span> /
                <span class="break-all font-mono text-gray-800">{{ targetModel.modelId }}</span>
              </p>
              <p class="mt-1 break-all text-gray-500">{{ targetChannel.baseUrl }}</p>
              <p class="mt-1">
                流式 {{ capabilityText(targetModel.streaming) }} · JSON mode {{ capabilityText(targetModel.jsonMode) }} ·
                输出上限 {{ targetModel.maxOutputTokens ?? '未知' }}
              </p>
              <p v-if="targetModel.metadataEvidence" class="mt-1 break-words text-gray-500">
                预算依据：{{ targetModel.metadataEvidence }}
              </p>
            </div>
            <p
              v-if="restoreChannelBlocked"
              class="mt-2 rounded-xl border border-red-200 bg-red-50 px-3 py-2 text-xs font-bold text-red-700"
            >
              {{ restoreChannelBlocked }}
            </p>
            <p
              v-else-if="restoreModelBlocked"
              class="mt-2 rounded-xl border border-red-200 bg-red-50 px-3 py-2 text-xs font-bold text-red-700"
            >
              {{ restoreModelBlocked }}
            </p>
            <div v-else class="mt-2">
              <AiProbePanel
                :model="targetModel"
                :channel="targetChannel"
                :purpose="restoreState.purpose"
                @probed="restoreProbe = $event"
                @reset="restoreProbe = null"
              />
              <p class="mt-2 text-xs font-bold text-gray-500">
                恢复前必须对上述目标重新测试（与更换模型相同）；探测通过且证据完整后，30 分钟内可提交恢复。
              </p>
            </div>
          </template>
        </template>

        <template v-else>
          <div class="rounded-xl border border-sky-200 bg-sky-50/80 px-3 py-2 text-xs font-bold leading-relaxed text-sky-900">
            <p class="text-sky-900">恢复环境默认（恢复前进行基础可用性检测）</p>
            <p class="mt-1 font-medium leading-relaxed text-sky-800">提交前服务端会向环境配置发起一次固定脱敏短文本检测，验证网络连通、API Key 鉴权与短文本响应；同时检查 Key 是否已配置。</p>
            <p class="mt-1 font-medium leading-relaxed text-sky-800">基础检测不代表长文本、流式输出或额度持续可用；请恢复后结合业务实测观察。恢复失败会拒绝变更并保持当前绑定；不会自动跨渠道切换，也不隐藏调用费用。</p>
          </div>
          <label class="flex items-start gap-2 rounded-xl border border-gray-200 bg-white px-3 py-2.5 text-xs font-bold text-gray-700">
            <input
              v-model="restoreState.legacyConfirmed"
              type="checkbox"
              class="mt-0.5 h-4 w-4 flex-shrink-0 accent-rose-600"
              :disabled="restoreState.submitting"
            />
            <span>我了解恢复前会进行基础可用性检测（网络、Key 与短文本响应），该检测不保证长文本/流式/额度持续可用；检测通过后该用途将立即切换到环境默认配置。</span>
          </label>
        </template>

        <div v-if="restoreState.error" class="space-y-2">
          <p class="ui-error-box" role="alert">{{ restoreState.error }}</p>
          <button
            v-if="restoreState.outcome || restoreState.statusRefreshFailed"
            type="button"
            class="ui-btn-secondary ui-btn-sm"
            :disabled="restoreState.refreshingStatus || restoreState.submitting"
            @click="retryReloadRestoreState"
          >
            {{ restoreState.refreshingStatus ? '读取中…' : '重新读取当前状态' }}
          </button>
        </div>
      </div>
      <div class="flex flex-col gap-2 border-t border-gray-100 px-5 py-4 sm:flex-row sm:items-center sm:justify-between">
        <p class="text-xs font-bold text-gray-500">关闭弹窗不会撤回已发出的恢复请求。</p>
        <div class="flex flex-col gap-2 sm:flex-row">
          <button type="button" class="ui-btn-secondary" :disabled="restoreState.submitting" @click="closeRestore">取消</button>
          <button
            type="button"
            class="ui-btn-primary disabled:cursor-not-allowed disabled:opacity-50"
            :disabled="restoreSubmitDisabled"
            @click="submitRestore"
          >
            {{
              restoreState.submitting
                ? restoreState.target === 'LEGACY' ? '基础检测中…' : '恢复中…'
                : restoreState.target === 'LEGACY' ? '恢复环境默认' : '确认恢复'
            }}
          </button>
        </div>
      </div>
    </AppModal>
  </div>
</template>
