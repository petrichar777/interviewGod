<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import type { AiCatalog, AiChannel, AiModel, AiPurpose } from '@/api/modules/aiModels'
import {
  createAiManualModel,
  getAiChannelCatalog,
  listAiChannels,
  patchAiModel,
  refreshAiChannelCatalog,
} from '@/api/modules/aiModels'
import {
  AI_PURPOSES,
  AI_PURPOSE_META,
  CATALOG_REFRESH_COOLDOWN_MS,
  CATALOG_SOURCE_LABEL,
  CATALOG_STATUS_LABEL,
  CATALOG_TTL_MS,
  REFRESH_STATUS_LABEL,
} from './constants'
import { aiErrorMessage, isForbiddenError, isRateLimitedError } from './errors'
import { capabilityText, capabilityTone } from './requirements'
import AiProbePanel from './AiProbePanel.vue'
import AppEmptyState from '@/components/common/AppEmptyState.vue'
import AppErrorState from '@/components/common/AppErrorState.vue'
import AppLoading from '@/components/common/AppLoading.vue'
import AppModal from '@/components/common/AppModal.vue'
import AppSelect from '@/components/common/AppSelect.vue'
import ConfirmModal from '@/components/common/ConfirmModal.vue'
import { useDebounceRef } from '@/composables/useDebounceRef'
import { formatDateTime } from '@/utils/date'
import { showActionSuccessToast, showErrorToast } from '@/utils/toast'

/**
 * 模型目录页签（B-05）。
 *
 * 目录按渠道隔离：进入时读取快照（符合 TTL 才直接使用），过期/未同步才自动刷新；
 * 手动刷新受 30 秒限频约束。搜索只查本地快照，不会每次输入都打上游。
 * 上游失败保留最后成功快照并标记过期；空列表只在真实成功且为空时展示。
 */
const channels = ref<AiChannel[]>([])
const channelsLoading = ref(false)
const channelError = ref('')
const selectedChannelId = ref<number | null>(null)

const catalog = ref<AiCatalog | null>(null)
const loading = ref(false)
const refreshing = ref(false)
const errorMessage = ref('')
const forbidden = ref(false)
const page = ref(1)
const pageSize = 20
const keyword = ref('')
const debouncedKeyword = useDebounceRef(keyword, 350)

const requestSeq = ref(0)
const lastRefreshAt = reactive<Record<number, number>>({})
const autoAttempted = new Set<number>()
/** 限频倒计时的时钟源，保证按钮文案随时间恢复可用 */
const nowTick = ref(Date.now())
let tickTimer: ReturnType<typeof setInterval> | null = null

const manual = reactive({ modelId: '', displayName: '', submitting: false, error: '' })
const probeModal = reactive({
  open: false,
  model: null as AiModel | null,
  purpose: 'INTERVIEW' as AiPurpose,
})
const confirm = reactive({ open: false, model: null as AiModel | null, loading: false })
const togglingId = ref<number | null>(null)

const selectedChannel = computed(
  () => channels.value.find((channel) => channel.id === selectedChannelId.value) ?? null,
)
const channelOptions = computed(() =>
  channels.value.map((channel) => ({
    label: `${channel.name}（${channel.enabled ? '已启用' : '已停用'}）`,
    value: channel.id,
  })),
)
const purposeOptions = AI_PURPOSES.map((purpose) => ({
  label: AI_PURPOSE_META[purpose].label,
  value: purpose,
}))

const totalPages = computed(() => {
  if (!catalog.value) return 1
  return Math.max(1, Math.ceil(catalog.value.total / (catalog.value.size || pageSize)))
})

const cooldownRemaining = computed(() => {
  const channelId = selectedChannelId.value
  if (channelId == null) return 0
  const last = lastRefreshAt[channelId] ?? 0
  const remain = last + CATALOG_REFRESH_COOLDOWN_MS - nowTick.value
  return remain > 0 ? Math.ceil(remain / 1000) : 0
})

const emptyReason = computed(() => {
  const data = catalog.value
  if (!data) return ''
  if (data.refreshStatus === 'NOT_SUPPORTED') {
    return '该渠道不支持实时目录：请参考官方目录链接或使用手工模型 ID，不要把它当作「目录为空」。'
  }
  if (data.refreshStatus === 'FAILED' && !data.fetchedAt) {
    return `目录同步失败${data.errorCode ? `（${data.errorCode}）` : ''}，尚无可用快照。可检查 Base URL / Key 后重试。`
  }
  if (!data.fetchedAt) return '尚未同步目录，请点击「同步目录」获取该渠道的实时模型列表。'
  return '该渠道目录真实返回 0 个模型；可手工添加模型 ID，或确认账号权限与地区后重试。'
})

async function loadChannels() {
  channelsLoading.value = true
  channelError.value = ''
  try {
    const data = await listAiChannels({ page: 1, size: 100 })
    channels.value = data.items
    if (selectedChannelId.value == null && data.items.length) {
      const preferred = data.items.find((channel) => channel.enabled) ?? data.items[0]
      selectedChannelId.value = preferred.id
    }
  } catch (error) {
    if (isForbiddenError(error)) forbidden.value = true
    channelError.value = aiErrorMessage(error, '渠道列表加载失败')
  } finally {
    channelsLoading.value = false
  }
}

function applyCatalog(data: AiCatalog) {
  catalog.value = data
}

async function loadCatalog(options: { auto?: boolean } = {}) {
  const channelId = selectedChannelId.value
  if (channelId == null) {
    catalog.value = null
    return
  }
  const seq = ++requestSeq.value
  loading.value = true
  errorMessage.value = ''
  try {
    const data = await getAiChannelCatalog(channelId, {
      q: debouncedKeyword.value.trim() || undefined,
      page: page.value,
      size: pageSize,
    })
    // 渠道切换 / 搜索变更后丢弃过期响应，避免旧结果覆盖新结果
    if (seq !== requestSeq.value || channelId !== selectedChannelId.value) return
    applyCatalog(data)
    if (options.auto) maybeAutoRefresh(data)
  } catch (error) {
    if (seq !== requestSeq.value) return
    if (isForbiddenError(error)) forbidden.value = true
    errorMessage.value = aiErrorMessage(error, '模型目录读取失败')
  } finally {
    if (seq === requestSeq.value) loading.value = false
  }
}

function shouldAutoRefresh(data: AiCatalog) {
  if (data.refreshStatus === 'NOT_SUPPORTED') return false
  if (data.refreshStatus === 'NOT_RUN') return true
  if (!data.fetchedAt) return false
  const fetchedAt = Date.parse(data.fetchedAt)
  if (Number.isNaN(fetchedAt)) return false
  return Date.now() - fetchedAt > CATALOG_TTL_MS
}

function maybeAutoRefresh(data: AiCatalog) {
  const channelId = selectedChannelId.value
  if (channelId == null) return
  if (autoAttempted.has(channelId)) return
  if (!shouldAutoRefresh(data)) return
  if (cooldownRemaining.value > 0) return
  autoAttempted.add(channelId)
  void runRefresh({ auto: true })
}

async function runRefresh(options: { auto?: boolean } = {}) {
  const channelId = selectedChannelId.value
  if (channelId == null || refreshing.value) return
  if (cooldownRemaining.value > 0) {
    showErrorToast(`同一渠道刷新需间隔 30 秒，请 ${cooldownRemaining.value} 秒后重试`, '操作过于频繁', 'top-right')
    return
  }
  refreshing.value = true
  errorMessage.value = ''
  const seq = ++requestSeq.value
  try {
    const data = await refreshAiChannelCatalog(channelId)
    lastRefreshAt[channelId] = Date.now()
    if (seq !== requestSeq.value) return
    page.value = 1
    applyCatalog(data)
    if (data.refreshStatus === 'SUCCESS') {
      showActionSuccessToast(options.auto ? '目录已自动同步' : '目录已同步', 'top-right')
      return
    }
    if (data.refreshStatus === 'NOT_SUPPORTED') return
    showErrorToast(
      `目录同步失败${data.errorCode ? `（${data.errorCode}）` : ''}，已保留上次成功快照，可稍后重试`,
      '同步失败',
      'top-right',
    )
  } catch (error) {
    if (seq !== requestSeq.value) return
    if (isRateLimitedError(error)) lastRefreshAt[channelId] = Date.now()
    errorMessage.value = aiErrorMessage(error, '目录同步失败，已保留上次成功快照')
  } finally {
    refreshing.value = false
    loading.value = false
  }
}

function onChannelChange(value: string | number) {
  const next = Number(value)
  const id = Number.isFinite(next) ? next : null
  if (id === selectedChannelId.value) return
  selectedChannelId.value = id
  page.value = 1
  keyword.value = ''
  catalog.value = null
  requestSeq.value += 1
  void loadCatalog({ auto: true })
}

watch(debouncedKeyword, () => {
  if (selectedChannelId.value == null) return
  page.value = 1
  void loadCatalog()
})

onMounted(() => {
  tickTimer = setInterval(() => {
    nowTick.value = Date.now()
  }, 1000)
  void loadChannels().then(() => {
    if (selectedChannelId.value != null) void loadCatalog({ auto: true })
  })
})

onBeforeUnmount(() => {
  if (tickTimer) clearInterval(tickTimer)
  tickTimer = null
})

async function goPage(delta: number) {
  const next = page.value + delta
  if (next < 1 || next > totalPages.value) return
  page.value = next
  await loadCatalog()
}

async function submitManualModel() {
  const channelId = selectedChannelId.value
  if (channelId == null) return
  if (!manual.modelId.trim()) {
    manual.error = '请填写上游模型 ID（大小写敏感，不能由显示名推断）'
    return
  }
  if (manual.submitting) return
  manual.submitting = true
  manual.error = ''
  try {
    await createAiManualModel(channelId, {
      modelId: manual.modelId.trim(),
      displayName: manual.displayName.trim() || undefined,
    })
    showActionSuccessToast('已添加手工模型，需测试通过才能绑定', 'top-right')
    manual.modelId = ''
    manual.displayName = ''
    page.value = 1
    await loadCatalog()
  } catch (error) {
    manual.error = aiErrorMessage(error, '手工模型添加失败')
  } finally {
    manual.submitting = false
  }
}

function openProbe(model: AiModel) {
  probeModal.model = model
  probeModal.purpose = 'INTERVIEW'
  probeModal.open = true
}

function closeProbe() {
  probeModal.open = false
  probeModal.model = null
}

function onProbePurposeChange(value: string | number) {
  probeModal.purpose = String(value) as AiPurpose
}

function askToggle(model: AiModel) {
  if (model.enabled) {
    confirm.model = model
    confirm.open = true
    confirm.loading = false
    return
  }
  void toggleModel(model)
}

function closeConfirm() {
  if (confirm.loading) return
  confirm.open = false
  confirm.model = null
}

async function toggleModel(model: AiModel) {
  togglingId.value = model.id
  confirm.loading = true
  try {
    const updated = await patchAiModel(model.id, { enabled: !model.enabled })
    if (catalog.value) {
      catalog.value = {
        ...catalog.value,
        items: catalog.value.items.map((item) => (item.id === updated.id ? updated : item)),
      }
    }
    showActionSuccessToast(updated.enabled ? '模型已启用' : '模型已停用', 'top-right')
    confirm.open = false
    confirm.model = null
  } catch (error) {
    showErrorToast(aiErrorMessage(error, '模型状态更新失败'), '操作失败', 'top-right')
  } finally {
    confirm.loading = false
    togglingId.value = null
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

function capabilityClass(tone: 'ok' | 'bad' | 'unknown') {
  if (tone === 'ok') return 'text-emerald-700'
  if (tone === 'bad') return 'text-red-600'
  return 'text-gray-500'
}
</script>

<template>
  <div class="space-y-4">
    <div class="grid gap-3 lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]">
      <div>
        <label class="mb-1.5 block text-xs font-extrabold text-gray-600">渠道</label>
        <AppSelect
          :model-value="selectedChannelId"
          :options="channelOptions"
          :disabled="channelsLoading"
          :placeholder="channelsLoading ? '渠道加载中…' : '请选择渠道'"
          aria-label="选择渠道查看模型目录"
          @update:model-value="onChannelChange"
        />
      </div>
      <div>
        <label for="ai-catalog-search" class="mb-1.5 block text-xs font-extrabold text-gray-600">搜索模型（本地快照）</label>
        <input
          id="ai-catalog-search"
          v-model="keyword"
          type="search"
          class="ui-input"
          placeholder="模型 ID 或显示名"
        />
      </div>
    </div>

    <p v-if="channelError" class="ui-error-box">{{ channelError }}</p>
    <div v-else-if="forbidden" class="ui-error-box" role="alert">
      权限不足：当前账号无权查看模型目录。请使用管理员账号。
    </div>
    <AppEmptyState
      v-else-if="!channelsLoading && !channels.length"
      message="还没有可用渠道"
      hint="先在「服务渠道」页签新增渠道，再回到这里同步模型目录。"
    />

    <template v-else-if="selectedChannel">
      <div class="ui-card-feature">
        <div class="flex flex-wrap items-start justify-between gap-3">
          <div class="min-w-0">
            <p class="text-sm font-extrabold text-gray-900">{{ selectedChannel.name }}</p>
            <p class="mt-1 break-all text-xs font-bold text-gray-500">{{ selectedChannel.baseUrl }}</p>
            <p class="mt-1 flex flex-wrap items-center gap-1.5 text-xs font-bold text-gray-600">
              <span class="ui-chip bg-gray-100 text-gray-600">{{ REFRESH_STATUS_LABEL[catalog?.refreshStatus ?? 'NOT_RUN'] }}</span>
              <span v-if="catalog?.source" class="ui-chip bg-blue-50 text-blue-700">
                来源：{{ CATALOG_SOURCE_LABEL[catalog.source] }}
              </span>
              <span v-if="catalog?.stale" class="ui-chip bg-amber-50 text-amber-800">快照已过期</span>
              <span>最后获取：{{ catalog?.fetchedAt ? formatDateTime(catalog.fetchedAt) : '尚未成功' }}</span>
              <span>最后尝试：{{ catalog?.lastAttemptAt ? formatDateTime(catalog.lastAttemptAt) : '—' }}</span>
            </p>
          </div>
          <div class="flex flex-wrap gap-2">
            <button type="button" class="ui-btn-secondary ui-btn-sm" :disabled="loading" @click="loadCatalog()">
              {{ loading ? '读取中…' : '重新读取' }}
            </button>
            <button
              type="button"
              class="ui-btn-primary ui-btn-sm"
              :disabled="refreshing || cooldownRemaining > 0 || selectedChannel.usagePolicy === 'RESTRICTED'"
              @click="runRefresh()"
            >
              {{ refreshing ? '同步中…' : cooldownRemaining > 0 ? `${cooldownRemaining}s 后可刷新` : '同步目录' }}
            </button>
          </div>
        </div>

        <p
          v-if="selectedChannel.usagePolicy !== 'ALLOWED'"
          class="mt-3 rounded-xl border border-amber-200 bg-amber-50 px-3 py-2 text-xs font-bold text-amber-800"
        >
          该渠道{{ selectedChannel.usagePolicy === 'RESTRICTED' ? '用途受限（个人套餐 / 授权限制）' : '授权用途未知' }}：
          目录查询只代表可见性，不代表允许业务调用；不可文本测试或绑定业务用途。
        </p>
        <p
          v-if="catalog?.refreshStatus === 'FAILED'"
          class="mt-3 rounded-xl border border-red-200 bg-red-50 px-3 py-2 text-xs font-bold text-red-700"
        >
          目录同步失败{{ catalog?.errorCode ? `（${catalog.errorCode}）` : '' }}：当前展示的是
          {{ catalog?.fetchedAt ? `上次成功快照（${formatDateTime(catalog.fetchedAt)}）` : '本地已有记录' }}，
          不表示上游当前可用模型。请检查渠道状态后重试。
        </p>
        <p v-else-if="catalog?.refreshStatus === 'NOT_SUPPORTED'" class="mt-3 rounded-xl border border-gray-200 bg-gray-50 px-3 py-2 text-xs font-bold text-gray-700">
          该渠道不支持实时目录同步：请使用官方目录链接核对，或手工添加模型 ID。手工添加不表示账号可调用，仍需测试确认。
        </p>
      </div>

      <AppLoading v-if="loading && !catalog" :rows="3" text="正在读取目录快照…" />
      <AppErrorState v-else-if="errorMessage" :message="errorMessage" retry-text="重新读取" @retry="loadCatalog()" />

      <AppEmptyState v-else-if="catalog && !catalog.items.length" message="没有可展示的模型" :hint="emptyReason" />

      <template v-else-if="catalog">
        <!-- 桌面表格 -->
        <div class="hidden overflow-hidden rounded-panel border border-white bg-white/85 shadow-card backdrop-blur-md md:block">
          <div class="overflow-x-auto">
            <table class="min-w-full divide-y divide-gray-100 text-sm">
              <thead class="bg-gray-50/80">
                <tr>
                  <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">模型 ID / 名称</th>
                  <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">来源 / 状态</th>
                  <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">上下文 / 输出上限</th>
                  <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">能力</th>
                  <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">最近出现在目录</th>
                  <th class="px-4 py-3 text-right text-xs font-extrabold text-gray-500">操作</th>
                </tr>
              </thead>
              <tbody class="divide-y divide-gray-100">
                <tr v-for="model in catalog.items" :key="model.id" class="align-top hover:bg-rose-50/30">
                  <td class="max-w-[260px] px-4 py-3">
                    <button
                      type="button"
                      class="block max-w-full break-all text-left font-mono text-xs font-extrabold text-gray-900 underline-offset-2 hover:underline"
                      :title="`复制模型 ID：${model.modelId}`"
                      @click="copyModelId(model.modelId)"
                    >
                      {{ model.modelId }}
                    </button>
                    <p class="mt-0.5 text-xs font-bold text-gray-500">{{ model.displayName }}</p>
                  </td>
                  <td class="px-4 py-3 text-xs font-bold text-gray-600">
                    {{ CATALOG_SOURCE_LABEL[model.source] }}<br />
                    <span :class="model.catalogStatus === 'MISSING' ? 'text-amber-700' : 'text-gray-500'">
                      {{ CATALOG_STATUS_LABEL[model.catalogStatus] }}
                    </span>
                  </td>
                  <td class="px-4 py-3 text-xs font-bold text-gray-600">
                    {{ model.contextTokens ?? '未知' }} / {{ model.maxOutputTokens ?? '未知' }}
                  </td>
                  <td class="px-4 py-3 text-xs font-bold">
                    <p :class="capabilityClass(capabilityTone(model.streaming))">流式：{{ capabilityText(model.streaming) }}</p>
                    <p :class="capabilityClass(capabilityTone(model.jsonMode))">JSON：{{ capabilityText(model.jsonMode) }}</p>
                  </td>
                  <td class="px-4 py-3 text-xs font-bold text-gray-600">
                    {{ model.lastSeenAt ? formatDateTime(model.lastSeenAt) : '未知' }}
                  </td>
                  <td class="px-4 py-3">
                    <div class="flex flex-wrap items-center justify-end gap-1.5">
                      <span v-if="!model.enabled" class="ui-chip bg-gray-100 text-gray-600">已停用</span>
                      <button type="button" class="ui-btn-secondary ui-btn-sm" @click="openProbe(model)">测试</button>
                      <button
                        type="button"
                        class="ui-btn-secondary ui-btn-sm"
                        :disabled="togglingId === model.id"
                        @click="askToggle(model)"
                      >
                        {{ model.enabled ? '停用' : '启用' }}
                      </button>
                    </div>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>

        <!-- 移动端卡片 -->
        <div class="space-y-3 md:hidden">
          <article v-for="model in catalog.items" :key="`m-${model.id}`" class="ui-card-record">
            <div class="flex items-start justify-between gap-2">
              <button
                type="button"
                class="min-w-0 break-all text-left font-mono text-xs font-extrabold text-gray-900"
                :title="`复制模型 ID：${model.modelId}`"
                @click="copyModelId(model.modelId)"
              >
                {{ model.modelId }}
              </button>
              <span
                class="ui-chip flex-shrink-0"
                :class="model.enabled ? 'bg-emerald-50 text-emerald-700' : 'bg-gray-100 text-gray-600'"
              >
                {{ model.enabled ? '已启用' : '已停用' }}
              </span>
            </div>
            <p class="mt-1 text-xs font-bold text-gray-500">{{ model.displayName }}</p>
            <dl class="mt-2 grid grid-cols-2 gap-2 text-xs font-bold">
              <div class="rounded-xl bg-gray-50 px-3 py-2">
                <dt class="text-gray-500">来源</dt>
                <dd class="mt-0.5 text-gray-800">{{ CATALOG_SOURCE_LABEL[model.source] }}</dd>
              </div>
              <div class="rounded-xl bg-gray-50 px-3 py-2">
                <dt class="text-gray-500">目录状态</dt>
                <dd class="mt-0.5" :class="model.catalogStatus === 'MISSING' ? 'text-amber-700' : 'text-gray-800'">
                  {{ CATALOG_STATUS_LABEL[model.catalogStatus] }}
                </dd>
              </div>
              <div class="rounded-xl bg-gray-50 px-3 py-2">
                <dt class="text-gray-500">流式</dt>
                <dd class="mt-0.5" :class="capabilityClass(capabilityTone(model.streaming))">{{ capabilityText(model.streaming) }}</dd>
              </div>
              <div class="rounded-xl bg-gray-50 px-3 py-2">
                <dt class="text-gray-500">JSON mode</dt>
                <dd class="mt-0.5" :class="capabilityClass(capabilityTone(model.jsonMode))">{{ capabilityText(model.jsonMode) }}</dd>
              </div>
              <div class="rounded-xl bg-gray-50 px-3 py-2">
                <dt class="text-gray-500">上下文</dt>
                <dd class="mt-0.5 text-gray-800">{{ model.contextTokens ?? '未知' }}</dd>
              </div>
              <div class="rounded-xl bg-gray-50 px-3 py-2">
                <dt class="text-gray-500">输出上限</dt>
                <dd class="mt-0.5 text-gray-800">{{ model.maxOutputTokens ?? '未知' }}</dd>
              </div>
            </dl>
            <div class="mt-3 flex gap-2">
              <button type="button" class="ui-btn-secondary ui-btn-sm flex-1" @click="openProbe(model)">测试</button>
              <button
                type="button"
                class="ui-btn-secondary ui-btn-sm flex-1"
                :disabled="togglingId === model.id"
                @click="askToggle(model)"
              >
                {{ model.enabled ? '停用' : '启用' }}
              </button>
            </div>
          </article>
        </div>

        <div class="flex flex-wrap items-center justify-between gap-3 rounded-panel border border-white bg-white/85 p-4 shadow-card">
          <p class="text-sm font-bold text-gray-600">
            共 {{ catalog.total }} 个模型 · 第 {{ catalog.page }} / {{ totalPages }} 页
          </p>
          <div class="flex gap-2">
            <button type="button" class="ui-btn-secondary ui-btn-sm" :disabled="page <= 1 || loading" @click="goPage(-1)">上一页</button>
            <button type="button" class="ui-btn-secondary ui-btn-sm" :disabled="page >= totalPages || loading" @click="goPage(1)">下一页</button>
          </div>
        </div>
      </template>

      <section class="ui-card-feature">
        <h3 class="text-sm font-extrabold text-gray-900">手工添加模型 ID</h3>
        <p class="mt-1 text-xs font-bold text-gray-500">
          用于官方无机器可读目录、或账号无目录权限的渠道。ID 大小写敏感，不能从显示名推断；添加后仍需测试才能绑定。
        </p>
        <div class="mt-3 grid gap-2 sm:grid-cols-[minmax(0,1fr)_minmax(0,1fr)_auto]">
          <input
            v-model="manual.modelId"
            type="text"
            class="ui-input font-mono text-xs sm:text-sm"
            placeholder="上游模型 ID，例如 deepseek-chat"
            aria-label="手工模型 ID"
          />
          <input
            v-model="manual.displayName"
            type="text"
            class="ui-input"
            placeholder="显示名（可选）"
            aria-label="模型显示名"
          />
          <button type="button" class="ui-btn-primary" :disabled="manual.submitting" @click="submitManualModel">
            {{ manual.submitting ? '添加中…' : '添加' }}
          </button>
        </div>
        <p v-if="manual.error" class="ui-error-box mt-2">{{ manual.error }}</p>
      </section>
    </template>

    <AppModal
      :open="probeModal.open"
      aria-label="测试模型"
      :z-index="280"
      panel-class="max-w-2xl rounded-panel border border-white bg-white/95 shadow-overlay-lg backdrop-blur-xl"
      @close="closeProbe"
    >
      <div class="border-b border-gray-100 px-5 py-4">
        <h3 class="text-lg font-extrabold text-gray-900">测试模型</h3>
        <p class="mt-1 break-all font-mono text-xs font-bold text-gray-600">{{ probeModal.model?.modelId }}</p>
      </div>
      <div class="max-h-[65vh] space-y-3 overflow-y-auto px-5 py-4">
        <div>
          <label class="mb-1.5 block text-xs font-extrabold text-gray-600">目标用途</label>
          <AppSelect
            :model-value="probeModal.purpose"
            :options="purposeOptions"
            aria-label="测试目标用途"
            @update:model-value="onProbePurposeChange"
          />
          <p class="mt-1.5 text-xs font-bold text-gray-500">{{ AI_PURPOSE_META[probeModal.purpose].requirement }}</p>
        </div>
        <AiProbePanel :model="probeModal.model" :channel="selectedChannel" :purpose="probeModal.purpose" />
      </div>
      <div class="border-t border-gray-100 px-5 py-4 text-right">
        <button type="button" class="ui-btn-secondary" @click="closeProbe">关闭</button>
      </div>
    </AppModal>

    <ConfirmModal
      :open="confirm.open"
      title="停用模型"
      :message="`停用「${confirm.model?.modelId ?? ''}」后，该模型不能用于新的测试与绑定；若仍被业务用途使用，服务端会拒绝停用（409）。已有绑定不会自动替换。`"
      confirm-text="确认停用"
      :loading="confirm.loading"
      @cancel="closeConfirm"
      @confirm="confirm.model && toggleModel(confirm.model)"
    />
  </div>
</template>
