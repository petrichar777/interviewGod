<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import type { AiChannel } from '@/api/modules/aiModels'
import { listAiChannels, patchAiChannel } from '@/api/modules/aiModels'
import {
  BILLING_TYPE_LABEL,
  CHANNEL_TYPE_LABEL,
  USAGE_POLICY_LABEL,
} from './constants'
import { aiErrorMessage, isForbiddenError } from './errors'
import AppEmptyState from '@/components/common/AppEmptyState.vue'
import AppErrorState from '@/components/common/AppErrorState.vue'
import AppLoading from '@/components/common/AppLoading.vue'
import ConfirmModal from '@/components/common/ConfirmModal.vue'
import { useDebounceRef } from '@/composables/useDebounceRef'
import { formatDateTime } from '@/utils/date'
import { showActionSuccessToast, showErrorToast } from '@/utils/toast'

/**
 * 服务渠道页签（B-04 / B-07）。
 *
 * 渠道是凭据与计费入口：列表只展示脱敏元数据（hasKey / keyHint），
 * 启停需确认并提示「使用中不可停用」的服务端约束，URL/Key 变更只能走候选渠道。
 */
const emit = defineEmits<{
  create: []
  edit: [channel: AiChannel]
  rotate: [channel: AiChannel]
}>()

const channels = ref<AiChannel[]>([])
const total = ref(0)
const page = ref(1)
const pageSize = 20
const keyword = ref('')
const debouncedKeyword = useDebounceRef(keyword, 350)
const loading = ref(false)
const errorMessage = ref('')
const forbidden = ref(false)
const togglingId = ref<number | null>(null)
let requestSeq = 0

const confirm = reactive({
  open: false,
  channel: null as AiChannel | null,
  nextEnabled: false,
  loading: false,
})

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize)))

async function load() {
  const seq = ++requestSeq
  const pageAtRequest = page.value
  const keywordAtRequest = debouncedKeyword.value.trim() || undefined
  loading.value = true
  errorMessage.value = ''
  forbidden.value = false
  try {
    const data = await listAiChannels({
      q: keywordAtRequest,
      page: pageAtRequest,
      size: pageSize,
    })
    if (seq !== requestSeq || pageAtRequest !== page.value) return
    const lastPage = Math.max(1, Math.ceil(data.total / (data.size || pageSize)))
    if (page.value > lastPage) {
      page.value = lastPage
      return
    }
    channels.value = data.items
    total.value = data.total
  } catch (error) {
    if (seq !== requestSeq) return
    forbidden.value = isForbiddenError(error)
    errorMessage.value = aiErrorMessage(error, '渠道列表加载失败')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

onMounted(load)
defineExpose({ reload: load })

watch(page, () => {
  void load()
})

watch(debouncedKeyword, () => {
  if (page.value !== 1) {
    page.value = 1
    return
  }
  void load()
})

function askToggle(channel: AiChannel) {
  confirm.channel = channel
  confirm.nextEnabled = !channel.enabled
  confirm.open = true
  confirm.loading = false
}

function closeConfirm() {
  if (confirm.loading) return
  confirm.open = false
  confirm.channel = null
}

async function executeToggle() {
  const channel = confirm.channel
  if (!channel) return
  confirm.loading = true
  togglingId.value = channel.id
  try {
    const updated = await patchAiChannel(channel.id, {
      enabled: confirm.nextEnabled,
      revision: channel.revision,
    })
    channels.value = channels.value.map((item) => (item.id === updated.id ? updated : item))
    showActionSuccessToast(confirm.nextEnabled ? '渠道已启用' : '渠道已停用', 'top-right')
    confirm.open = false
    confirm.channel = null
  } catch (error) {
    showErrorToast(aiErrorMessage(error, '渠道状态更新失败'), '操作失败', 'top-right')
    if (isForbiddenError(error)) forbidden.value = true
  } finally {
    confirm.loading = false
    togglingId.value = null
  }
}

const confirmMessage = computed(() => {
  const channel = confirm.channel
  if (!channel) return ''
  if (confirm.nextEnabled) {
    return `启用渠道「${channel.name}」后，可对其模型做探测并按用途绑定；仍受用途许可与计费规则约束。`
  }
  return `停用渠道「${channel.name}」后，该渠道的模型将无法用于新的测试与绑定；若仍有业务用途绑定，服务端会拒绝停用（409）。已有绑定不会自动切换到其他渠道。`
})

function policyTone(policy: AiChannel['usagePolicy']) {
  if (policy === 'ALLOWED') return 'bg-emerald-50 text-emerald-700'
  if (policy === 'RESTRICTED') return 'bg-red-50 text-red-700'
  return 'bg-amber-50 text-amber-800'
}

function pagedLabel() {
  if (!total.value) return '共 0 个渠道'
  const start = (page.value - 1) * pageSize + 1
  const end = Math.min(total.value, start + channels.value.length - 1)
  return `显示 ${start}–${end}，共 ${total.value} 个渠道`
}
</script>

<template>
  <div class="space-y-4">
    <div class="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
      <div class="relative w-full sm:w-80">
        <input
          v-model="keyword"
          type="search"
          class="ui-input pl-10"
          placeholder="搜索渠道名 / 厂商代码…"
          aria-label="搜索渠道"
        />
        <svg
          class="pointer-events-none absolute left-3.5 top-3.5 h-5 w-5 text-gray-500"
          fill="none"
          stroke="currentColor"
          viewBox="0 0 24 24"
          aria-hidden="true"
        >
          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M21 21l-6-6m2-5a7 7 0 11-14 0 7 7 0 0114 0z" />
        </svg>
      </div>
      <div class="flex gap-2">
        <button type="button" class="ui-btn-secondary ui-btn-sm" :disabled="loading" @click="load">刷新</button>
        <button type="button" class="ui-btn-primary ui-btn-sm" @click="emit('create')">新增渠道</button>
      </div>
    </div>

    <AppLoading v-if="loading && !channels.length" :rows="4" text="正在读取渠道…" />

    <div v-else-if="forbidden" class="ui-error-box" role="alert">
      权限不足：当前账号无权查看或修改 AI 渠道配置。请使用管理员账号，或联系管理员检查角色。
    </div>

    <AppErrorState v-else-if="errorMessage" :message="errorMessage" retry-text="重新加载" @retry="load" />

    <AppEmptyState
      v-else-if="!channels.length"
      message="还没有配置任何渠道"
      hint="先新增官方、聚合、自定义中转或套餐渠道，保存后再同步目录并测试绑定。"
    />

    <template v-else>
      <!-- 桌面表格 -->
      <div class="hidden overflow-hidden rounded-panel border border-white bg-white/85 shadow-card backdrop-blur-md md:block">
        <div class="overflow-x-auto">
          <table class="min-w-full divide-y divide-gray-100 text-sm">
            <thead class="bg-gray-50/80">
              <tr>
                <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">渠道</th>
                <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">类型 / 计费</th>
                <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">Base URL</th>
                <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">Key</th>
                <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">目录最近成功</th>
                <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">状态</th>
                <th class="px-4 py-3 text-right text-xs font-extrabold text-gray-500">操作</th>
              </tr>
            </thead>
            <tbody class="divide-y divide-gray-100">
              <tr v-for="channel in channels" :key="channel.id" class="align-top transition-colors hover:bg-rose-50/30">
                <td class="px-4 py-3">
                  <p class="font-extrabold text-gray-900">{{ channel.name }}</p>
                  <p class="mt-0.5 text-xs font-bold text-gray-500">
                    {{ channel.providerCode }} · v{{ channel.revision }}
                  </p>
                  <span
                    class="ui-chip mt-1"
                    :class="policyTone(channel.usagePolicy)"
                  >
                    {{ USAGE_POLICY_LABEL[channel.usagePolicy] }}
                  </span>
                </td>
                <td class="px-4 py-3 text-xs font-bold text-gray-600">
                  {{ CHANNEL_TYPE_LABEL[channel.channelType] }}<br />
                  {{ BILLING_TYPE_LABEL[channel.billingType] }}
                </td>
                <td class="max-w-[220px] px-4 py-3">
                  <p class="break-all font-mono text-xs font-bold text-gray-700">{{ channel.baseUrl }}</p>
                  <p class="mt-0.5 text-xs font-bold text-gray-500">{{ channel.protocol }}</p>
                </td>
                <td class="px-4 py-3 text-xs font-bold text-gray-600">
                  <span v-if="channel.hasKey">已配置<span v-if="channel.keyHint" class="text-gray-500">（{{ channel.keyHint }}）</span></span>
                  <span v-else class="text-red-600">未配置</span>
                </td>
                <td class="px-4 py-3 text-xs font-bold text-gray-600">
                  <p>{{ channel.lastSuccessAt ? formatDateTime(channel.lastSuccessAt) : '尚未成功' }}</p>
                  <p class="text-gray-500">尝试：{{ channel.lastAttemptAt ? formatDateTime(channel.lastAttemptAt) : '—' }}</p>
                </td>
                <td class="px-4 py-3">
                  <span
                    class="ui-chip"
                    :class="channel.enabled ? 'bg-emerald-50 text-emerald-700' : 'bg-gray-100 text-gray-600'"
                  >
                    {{ channel.enabled ? '已启用' : '已停用' }}
                  </span>
                </td>
                <td class="px-4 py-3">
                  <div class="flex flex-wrap items-center justify-end gap-1.5">
                    <button type="button" class="ui-btn-secondary ui-btn-sm" @click="emit('edit', channel)">编辑</button>
                    <button type="button" class="ui-btn-secondary ui-btn-sm" @click="emit('rotate', channel)">换 Key</button>
                    <button
                      type="button"
                      class="ui-btn-secondary ui-btn-sm"
                      :disabled="togglingId === channel.id"
                      @click="askToggle(channel)"
                    >
                      {{ togglingId === channel.id ? '提交中…' : channel.enabled ? '停用' : '启用' }}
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
        <article v-for="channel in channels" :key="`m-${channel.id}`" class="ui-card-record">
          <div class="flex items-start justify-between gap-2">
            <div class="min-w-0">
              <p class="truncate text-sm font-extrabold text-gray-900">{{ channel.name }}</p>
              <p class="mt-0.5 text-xs font-bold text-gray-500">{{ channel.providerCode }} · v{{ channel.revision }}</p>
            </div>
            <span
              class="ui-chip flex-shrink-0"
              :class="channel.enabled ? 'bg-emerald-50 text-emerald-700' : 'bg-gray-100 text-gray-600'"
            >
              {{ channel.enabled ? '已启用' : '已停用' }}
            </span>
          </div>
          <div class="mt-2 space-y-1 text-xs font-bold text-gray-600">
            <p class="break-all font-mono">{{ channel.baseUrl }}</p>
            <p>
              {{ CHANNEL_TYPE_LABEL[channel.channelType] }} · {{ BILLING_TYPE_LABEL[channel.billingType] }} ·
              Key {{ channel.hasKey ? '已配置' : '未配置' }}
            </p>
            <p class="flex flex-wrap items-center gap-1.5">
              <span class="ui-chip" :class="policyTone(channel.usagePolicy)">{{ USAGE_POLICY_LABEL[channel.usagePolicy] }}</span>
              <span class="text-gray-500">最近成功：{{ channel.lastSuccessAt ? formatDateTime(channel.lastSuccessAt) : '尚未成功' }}</span>
            </p>
          </div>
          <div class="mt-3 flex flex-wrap gap-2">
            <button type="button" class="ui-btn-secondary ui-btn-sm flex-1" @click="emit('edit', channel)">编辑</button>
            <button type="button" class="ui-btn-secondary ui-btn-sm flex-1" @click="emit('rotate', channel)">换 Key</button>
            <button
              type="button"
              class="ui-btn-secondary ui-btn-sm flex-1"
              :disabled="togglingId === channel.id"
              @click="askToggle(channel)"
            >
              {{ channel.enabled ? '停用' : '启用' }}
            </button>
          </div>
        </article>
      </div>

      <div class="flex flex-wrap items-center justify-between gap-3 rounded-panel border border-white bg-white/85 p-4 shadow-card">
        <p class="text-sm font-bold text-gray-600">{{ pagedLabel() }}</p>
        <div class="flex gap-2">
          <button
            type="button"
            class="ui-btn-secondary ui-btn-sm"
            :disabled="page <= 1 || loading"
            @click="page -= 1"
          >
            上一页
          </button>
          <span class="self-center text-sm font-extrabold text-gray-700">{{ page }} / {{ totalPages }}</span>
          <button
            type="button"
            class="ui-btn-secondary ui-btn-sm"
            :disabled="page >= totalPages || loading"
            @click="page += 1"
          >
            下一页
          </button>
        </div>
      </div>
    </template>

    <ConfirmModal
      :open="confirm.open"
      title="确认变更渠道状态"
      :message="confirmMessage"
      :confirm-text="confirm.nextEnabled ? '确认启用' : '确认停用'"
      :loading="confirm.loading"
      @cancel="closeConfirm"
      @confirm="executeToggle"
    />
  </div>
</template>
