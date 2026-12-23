<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import type { AiAuditItem, AiBinding, AiPurpose } from '@/api/modules/aiModels'
import { listAiAudit, listAiBindings, restoreAiBinding } from '@/api/modules/aiModels'
import { AI_PURPOSES, AI_PURPOSE_META, BINDING_SOURCE_LABEL } from './constants'
import { aiErrorMessage, isConflictError, isForbiddenError } from './errors'
import { describeAuditPayload } from './auditView'
import AppEmptyState from '@/components/common/AppEmptyState.vue'
import AppErrorState from '@/components/common/AppErrorState.vue'
import AppLoading from '@/components/common/AppLoading.vue'
import AppModal from '@/components/common/AppModal.vue'
import AppSelect from '@/components/common/AppSelect.vue'
import { formatDateTime } from '@/utils/date'
import { showActionSuccessToast, showErrorToast } from '@/utils/toast'

/**
 * 业务配置页签（B-03 / B-06 / B-07）。
 *
 * 一处管理五个实际生效用途：默认展示当前作用对象、来源（后台/环境）与版本；
 * 更换走探测 + 确认，恢复需二次确认并重新验证，且只影响当前用途。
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

const managedCount = computed(() => bindings.value.filter((item) => item.source === 'MANAGED').length)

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

const restoreState = reactive({
  open: false,
  purpose: 'INTERVIEW' as AiPurpose,
  target: 'LEGACY' as 'LEGACY' | 'AUDIT',
  auditId: null as number | null,
  revision: 0,
  submitting: false,
  error: '',
  loadingRecords: false,
})

const auditRecords = ref<AiAuditItem[]>([])
const auditOptions = computed(() =>
  auditRecords.value.map((record) => ({
    value: record.id,
    label: `${formatDateTime(record.createdAt)} · ${record.action} · ${record.target}`,
  })),
)
const selectedAuditRecord = computed(
  () => auditRecords.value.find((record) => record.id === restoreState.auditId) ?? null,
)

async function loadAuditRecords(purpose: AiPurpose) {
  restoreState.loadingRecords = true
  try {
    const data = await listAiAudit({ purpose, page: 1, size: 20 })
    auditRecords.value = data.items
  } catch (error) {
    auditRecords.value = []
    restoreState.error = aiErrorMessage(error, '操作记录读取失败，仅可恢复到环境默认')
  } finally {
    restoreState.loadingRecords = false
  }
}

function openRestore(binding: AiBinding) {
  restoreState.purpose = binding.purpose
  restoreState.target = 'LEGACY'
  restoreState.auditId = null
  restoreState.revision = binding.revision
  restoreState.submitting = false
  restoreState.error = ''
  restoreState.open = true
  auditRecords.value = []
  void loadAuditRecords(binding.purpose)
}

function closeRestore() {
  if (restoreState.submitting) return
  restoreState.open = false
  restoreState.auditId = null
  restoreState.error = ''
}

function onTargetChange(value: string | number) {
  restoreState.target = value === 'AUDIT' ? 'AUDIT' : 'LEGACY'
  if (restoreState.target === 'LEGACY') restoreState.auditId = null
}

function onAuditChange(value: string | number) {
  const next = Number(value)
  restoreState.auditId = Number.isFinite(next) ? next : null
}

async function submitRestore() {
  if (restoreState.submitting) return
  if (restoreState.target === 'AUDIT' && restoreState.auditId == null) {
    restoreState.error = '请选择要恢复的历史记录'
    return
  }
  restoreState.submitting = true
  restoreState.error = ''
  try {
    await restoreAiBinding(restoreState.purpose, {
      auditId: restoreState.target === 'AUDIT' ? restoreState.auditId : null,
      probeId: null,
      revision: restoreState.revision,
    })
    showActionSuccessToast(`已恢复「${AI_PURPOSE_META[restoreState.purpose].label}」配置`, 'top-right')
    restoreState.open = false
    await load()
    emit('changed')
  } catch (error) {
    restoreState.error = aiErrorMessage(error, '恢复失败，当前绑定保持不变')
    if (isConflictError(error)) {
      await load()
      const refreshed = bindingMap.value.get(restoreState.purpose)
      if (refreshed) restoreState.revision = refreshed.revision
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
  { label: '恢复环境默认（legacy 配置）', value: 'LEGACY' },
  { label: '从操作记录恢复历史配置', value: 'AUDIT' },
]

function lastUpdatedText(purpose: AiPurpose) {
  const updatedAt = bindingMap.value.get(purpose)?.updatedAt
  return updatedAt ? formatDateTime(updatedAt) : '未知'
}
</script>

<template>
  <div class="space-y-4">
    <div class="flex flex-wrap items-center justify-between gap-3">
      <p class="text-sm font-bold text-gray-600">
        共 5 个用途，其中 <span class="font-extrabold text-rose-700">{{ managedCount }}</span> 项使用后台配置，
        <span class="font-extrabold text-gray-800">{{ 5 - managedCount }}</span> 项沿用环境默认。
      </p>
      <button type="button" class="ui-btn-secondary ui-btn-sm" :disabled="loading" @click="load">
        {{ loading ? '刷新中…' : '刷新当前状态' }}
      </button>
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
              {{ BINDING_SOURCE_LABEL[bindingMap.get(purpose)?.source ?? 'LEGACY'] }}
            </span>
            <span class="ui-chip bg-gray-100 text-gray-600">v{{ bindingMap.get(purpose)?.revision ?? 0 }}</span>
          </div>
          <p class="mt-1 text-xs font-bold leading-relaxed text-gray-500">
            {{ AI_PURPOSE_META[purpose].scene }}<br />
            能力要求：{{ AI_PURPOSE_META[purpose].requirement }}
          </p>

          <div class="mt-3 rounded-xl bg-gray-50 px-3 py-2">
            <p class="text-xs font-bold text-gray-500">当前实际生效</p>
            <template v-if="bindingMap.get(purpose)?.source === 'MANAGED'">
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
            <p v-else class="mt-1 text-sm font-extrabold text-gray-700">环境默认配置（未在后台绑定）</p>
            <p class="mt-1 text-xs font-bold text-gray-500">
              最近变更：{{ lastUpdatedText(purpose) }}
            </p>
          </div>
        </div>

        <div class="flex flex-wrap items-center gap-2">
          <button
            type="button"
            class="ui-btn-primary ui-btn-sm flex-1"
            @click="bindingMap.get(purpose) && emit('switch', purpose, bindingMap.get(purpose)!)"
          >
            更换
          </button>
          <button
            type="button"
            class="ui-btn-secondary ui-btn-sm flex-1 disabled:cursor-not-allowed disabled:opacity-50"
            :disabled="bindingMap.get(purpose)?.source === 'LEGACY'"
            :title="
              bindingMap.get(purpose)?.source === 'LEGACY'
                ? '当前已是环境默认配置'
                : '恢复环境默认或历史配置（会重新验证）'
            "
            @click="bindingMap.get(purpose) && openRestore(bindingMap.get(purpose)!)"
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
      panel-class="max-w-xl rounded-panel border border-white bg-white/95 shadow-overlay-lg backdrop-blur-xl"
      @close="closeRestore"
    >
      <div class="border-b border-gray-100 px-5 py-4">
        <h3 class="text-lg font-extrabold text-gray-900">恢复「{{ AI_PURPOSE_META[restoreState.purpose].label }}」配置</h3>
        <p class="mt-1 text-sm font-medium text-gray-600">
          恢复只影响该用途，且需通过后端可用性验证；失败不会改变当前绑定。
        </p>
      </div>
      <div class="space-y-4 px-5 py-4">
        <div>
          <label class="mb-1.5 block text-sm font-extrabold text-gray-700">恢复目标</label>
          <AppSelect
            :model-value="restoreState.target"
            :options="restoreTargetOptions"
            aria-label="恢复目标"
            @update:model-value="onTargetChange"
          />
        </div>

        <div v-if="restoreState.target === 'AUDIT'">
          <label class="mb-1.5 block text-sm font-extrabold text-gray-700">历史记录</label>
          <AppSelect
            :model-value="restoreState.auditId"
            :options="auditOptions"
            :disabled="restoreState.loadingRecords"
            :placeholder="restoreState.loadingRecords ? '读取中…' : auditOptions.length ? '请选择记录' : '暂无可恢复记录'"
            aria-label="历史操作记录"
            @update:model-value="onAuditChange"
          />
          <p v-if="selectedAuditRecord" class="mt-2 rounded-xl bg-gray-50 px-3 py-2 text-xs font-bold text-gray-600">
            目标：{{ selectedAuditRecord.target }}<br />
            变更前：{{ describeAuditPayload(selectedAuditRecord.before) }}<br />
            变更后：{{ describeAuditPayload(selectedAuditRecord.after) }}
          </p>
        </div>
        <p v-else class="rounded-xl bg-amber-50 px-3 py-2 text-xs font-bold text-amber-800">
          恢复到环境默认后，该用途将使用部署时的厂商与模型；请确认部署侧 legacy 配置仍然可用。
        </p>

        <p v-if="restoreState.error" class="ui-error-box">{{ restoreState.error }}</p>
      </div>
      <div class="flex flex-col gap-2 border-t border-gray-100 px-5 py-4 sm:flex-row sm:justify-end">
        <button type="button" class="ui-btn-secondary" :disabled="restoreState.submitting" @click="closeRestore">取消</button>
        <button type="button" class="ui-btn-primary" :disabled="restoreState.submitting" @click="submitRestore">
          {{ restoreState.submitting ? '恢复中…' : '确认恢复' }}
        </button>
      </div>
    </AppModal>
  </div>
</template>
