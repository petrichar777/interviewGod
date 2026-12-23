<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { AiBinding, AiChannel, AiProviderPreset, AiPurpose } from '@/api/modules/aiModels'
import { listAiBindings, listAiProviders } from '@/api/modules/aiModels'
import AiBindingsTab from '@/features/aiModels/AiBindingsTab.vue'
import AiChannelsTab from '@/features/aiModels/AiChannelsTab.vue'
import AiCatalogTab from '@/features/aiModels/AiCatalogTab.vue'
import AiAuditTab from '@/features/aiModels/AiAuditTab.vue'
import AiChannelDrawer from '@/features/aiModels/AiChannelDrawer.vue'
import AiBindingDrawer from '@/features/aiModels/AiBindingDrawer.vue'
import { aiErrorMessage } from '@/features/aiModels/errors'
import { showErrorToast } from '@/utils/toast'

/**
 * AI 模型管理（B-01 / B-03）。
 *
 * 后台单一入口 /admin/ai-models：业务配置为默认页签，另有服务渠道、模型目录、操作记录。
 * 页签状态写入 query，支持深链接、刷新与浏览器前进/后退；导航项由 adminNav.ts 单一来源提供。
 */
type TabKey = 'bindings' | 'channels' | 'catalog' | 'audit'

const TAB_LIST: Array<{ key: TabKey; label: string; hint: string }> = [
  { key: 'bindings', label: '业务配置', hint: '五个实际生效用途的渠道与模型，切换只影响单个用途。' },
  { key: 'channels', label: '服务渠道', hint: '厂商 / 中转 / 套餐渠道与凭据入口；换 Key 通过新候选渠道完成。' },
  { key: 'catalog', label: '模型目录', hint: '按渠道查看实时目录快照，支持同步、搜索、手工 ID 与测试。' },
  { key: 'audit', label: '操作记录', hint: '切换、启停与恢复留痕，只读且不含 Key 与请求正文。' },
]

const route = useRoute()
const router = useRouter()

function normalizeTab(value: unknown): TabKey {
  const raw = Array.isArray(value) ? value[0] : value
  if (raw === 'channels' || raw === 'catalog' || raw === 'audit') return raw
  return 'bindings'
}

const activeTab = ref<TabKey>(normalizeTab(route.query.tab))
const activeMeta = computed(() => TAB_LIST.find((tab) => tab.key === activeTab.value) ?? TAB_LIST[0])

watch(
  () => route.query.tab,
  (value) => {
    const next = normalizeTab(value)
    if (next !== activeTab.value) activeTab.value = next
  },
)

function selectTab(key: TabKey) {
  if (key === activeTab.value) return
  activeTab.value = key
  void router.push({ query: { ...route.query, tab: key } })
}

const bindingsTabRef = ref<InstanceType<typeof AiBindingsTab> | null>(null)
const channelsTabRef = ref<InstanceType<typeof AiChannelsTab> | null>(null)

const presets = ref<AiProviderPreset[]>([])
const channelDrawer = reactive({
  open: false,
  mode: 'create' as 'create' | 'edit' | 'rotate',
  channel: null as AiChannel | null,
})

const bindingDrawer = reactive({
  open: false,
  purpose: 'INTERVIEW' as AiPurpose,
  binding: null as AiBinding | null,
})

async function ensurePresets() {
  if (presets.value.length) return
  try {
    presets.value = await listAiProviders()
  } catch (error) {
    showErrorToast(aiErrorMessage(error, '厂商预设加载失败，仅可使用自定义渠道'), '加载失败', 'top-right')
  }
}

async function openChannelDrawer(mode: 'create' | 'edit' | 'rotate', channel: AiChannel | null) {
  await ensurePresets()
  channelDrawer.mode = mode
  channelDrawer.channel = channel
  channelDrawer.open = true
}

function closeChannelDrawer() {
  channelDrawer.open = false
  channelDrawer.channel = null
}

function onChannelSaved() {
  void channelsTabRef.value?.reload()
}

function onChannelRotateRequest(channel: AiChannel) {
  channelDrawer.mode = 'rotate'
  channelDrawer.channel = channel
  channelDrawer.open = true
}

async function refreshBindingForDrawer(purpose: AiPurpose) {
  try {
    const list = await listAiBindings()
    const fresh = list.find((item) => item.purpose === purpose)
    if (fresh) bindingDrawer.binding = fresh
  } catch {
    // 保留调用方传入的绑定信息，提交时若版本过期由服务端 409 处理
  }
}

async function openBindingDrawer(purpose: AiPurpose, binding: AiBinding) {
  bindingDrawer.purpose = purpose
  bindingDrawer.binding = binding
  bindingDrawer.open = true
  await refreshBindingForDrawer(purpose)
}

function closeBindingDrawer() {
  bindingDrawer.open = false
  bindingDrawer.binding = null
}

function onBindingChanged() {
  void bindingsTabRef.value?.reload()
}

function onBindingConflict() {
  void refreshBindingForDrawer(bindingDrawer.purpose)
  void bindingsTabRef.value?.reload()
}
</script>

<template>
  <section class="px-4 py-6 sm:px-6 lg:px-8">
    <div class="mx-auto w-full max-w-[1120px]">
      <div class="ui-page-head">
        <div class="min-w-0">
          <h1 class="ui-page-title">AI 模型管理</h1>
          <p class="ui-page-sub">
            一处管理五个实际生效用途的渠道与模型；保存的候选需测试通过并确认切换才生效，失败时旧配置继续工作。
          </p>
        </div>
      </div>

      <div class="rounded-panel border border-white bg-white/85 p-2 shadow-card backdrop-blur-md">
        <div class="flex gap-1 overflow-x-auto" role="tablist" aria-label="AI 模型管理页签">
          <button
            v-for="tab in TAB_LIST"
            :key="tab.key"
            type="button"
            role="tab"
            :aria-selected="activeTab === tab.key"
            :id="`ai-tab-${tab.key}`"
            class="min-h-[44px] flex-shrink-0 rounded-xl px-4 py-2 text-sm font-extrabold transition-colors"
            :class="
              activeTab === tab.key
                ? 'bg-rose-50 text-rose-700 shadow-sm'
                : 'text-gray-600 hover:bg-rose-50/50 hover:text-rose-700'
            "
            @click="selectTab(tab.key)"
          >
            {{ tab.label }}
          </button>
        </div>
      </div>

      <p class="mt-3 px-1 text-xs font-bold text-gray-600">{{ activeMeta.hint }}</p>

      <div class="mt-4" role="tabpanel" :aria-labelledby="`ai-tab-${activeTab}`">
        <AiBindingsTab
          v-if="activeTab === 'bindings'"
          ref="bindingsTabRef"
          @switch="openBindingDrawer"
          @changed="onBindingChanged"
        />
        <AiChannelsTab
          v-else-if="activeTab === 'channels'"
          ref="channelsTabRef"
          @create="openChannelDrawer('create', null)"
          @edit="openChannelDrawer('edit', $event)"
          @rotate="openChannelDrawer('rotate', $event)"
        />
        <AiCatalogTab v-else-if="activeTab === 'catalog'" />
        <AiAuditTab v-else />
      </div>
    </div>

    <AiChannelDrawer
      :open="channelDrawer.open"
      :mode="channelDrawer.mode"
      :channel="channelDrawer.channel"
      :presets="presets"
      @close="closeChannelDrawer"
      @saved="onChannelSaved"
      @request-rotate="onChannelRotateRequest"
    />

    <AiBindingDrawer
      :open="bindingDrawer.open"
      :purpose="bindingDrawer.purpose"
      :binding="bindingDrawer.binding"
      @close="closeBindingDrawer"
      @changed="onBindingChanged"
      @conflict="onBindingConflict"
    />
  </section>
</template>
