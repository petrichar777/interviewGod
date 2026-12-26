<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import type { AiAuditItem, AiPurpose } from '@/api/modules/aiModels'
import { listAiAudit } from '@/api/modules/aiModels'
import { AI_PURPOSES, AI_PURPOSE_META } from './constants'
import { aiErrorMessage, isForbiddenError } from './errors'
import { describeAuditPayload } from './auditView'
import AppEmptyState from '@/components/common/AppEmptyState.vue'
import AppErrorState from '@/components/common/AppErrorState.vue'
import AppLoading from '@/components/common/AppLoading.vue'
import AppSelect from '@/components/common/AppSelect.vue'
import { formatDateTime } from '@/utils/date'

/**
 * 操作记录页签（B-07）。
 *
 * 只读：展示时间、管理员、动作、影响用途、变更前后摘要与结果；
 * 不展示 Key、密文或请求正文 —— before/after 由后端脱敏，前端再做一层过滤。
 */
const purposeFilter = ref<string>('ALL')
const page = ref(1)
const pageSize = 20
const items = ref<AiAuditItem[]>([])
const total = ref(0)
const loading = ref(false)
const errorMessage = ref('')
const forbidden = ref(false)
let requestSeq = 0

const purposeOptions = [
  { label: '全部用途', value: 'ALL' },
  ...AI_PURPOSES.map((purpose) => ({ label: AI_PURPOSE_META[purpose].label, value: purpose })),
]

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize)))

async function load() {
  const seq = ++requestSeq
  const purposeAtRequest = purposeFilter.value
  const pageAtRequest = page.value
  loading.value = true
  errorMessage.value = ''
  forbidden.value = false
  try {
    const data = await listAiAudit({
      purpose: purposeAtRequest === 'ALL' ? undefined : (purposeAtRequest as AiPurpose),
      page: pageAtRequest,
      size: pageSize,
    })
    if (seq !== requestSeq) return
    items.value = data.items
    total.value = data.total
  } catch (error) {
    if (seq !== requestSeq) return
    forbidden.value = isForbiddenError(error)
    errorMessage.value = aiErrorMessage(error, '操作记录加载失败')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

onMounted(load)

function onPurposeChange(value: string | number) {
  purposeFilter.value = String(value)
  page.value = 1
  void load()
}

async function goPage(delta: number) {
  const next = page.value + delta
  if (next < 1 || next > totalPages.value) return
  page.value = next
  await load()
}

function purposeLabel(purpose: AiPurpose | null) {
  return purpose ? AI_PURPOSE_META[purpose].label : '—'
}

function resultTone(result: string) {
  if (/success|ok|pass|成功/i.test(result)) return 'bg-emerald-50 text-emerald-700'
  if (/fail|error|失败/i.test(result)) return 'bg-red-50 text-red-700'
  return 'bg-gray-100 text-gray-700'
}
</script>

<template>
  <div class="space-y-4">
    <div class="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
      <div class="w-full sm:w-64">
        <label class="mb-1.5 block text-xs font-extrabold text-gray-600">按用途筛选</label>
        <AppSelect
          :model-value="purposeFilter"
          :options="purposeOptions"
          aria-label="按用途筛选操作记录"
          @update:model-value="onPurposeChange"
        />
      </div>
      <button type="button" class="ui-btn-secondary ui-btn-sm" :disabled="loading" @click="load">
        {{ loading ? '刷新中…' : '刷新记录' }}
      </button>
    </div>

    <AppLoading v-if="loading && !items.length" :rows="4" text="正在读取操作记录…" />

    <div v-else-if="forbidden" class="ui-error-box" role="alert">
      权限不足：当前账号无权查看操作记录。请使用管理员账号。
    </div>

    <AppErrorState v-else-if="errorMessage" :message="errorMessage" retry-text="重新加载" @retry="load" />

    <AppEmptyState
      v-else-if="!items.length"
      message="暂无操作记录"
      hint="新增渠道、切换绑定、启停与恢复都会在这里留痕；记录只读，不含 Key 与请求正文。"
    />

    <template v-else>
      <div class="hidden overflow-hidden rounded-panel border border-white bg-white/85 shadow-card backdrop-blur-md md:block">
        <div class="overflow-x-auto">
          <table class="min-w-full divide-y divide-gray-100 text-sm">
            <thead class="bg-gray-50/80">
              <tr>
                <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">时间</th>
                <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">管理员</th>
                <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">动作</th>
                <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">用途</th>
                <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">变更前 → 变更后</th>
                <th class="px-4 py-3 text-left text-xs font-extrabold text-gray-500">结果</th>
              </tr>
            </thead>
            <tbody class="divide-y divide-gray-100">
              <tr v-for="record in items" :key="record.id" class="align-top hover:bg-rose-50/30">
                <td class="whitespace-nowrap px-4 py-3 text-xs font-bold text-gray-600">
                  {{ formatDateTime(record.createdAt) }}
                </td>
                <td class="whitespace-nowrap px-4 py-3 text-xs font-bold text-gray-600">#{{ record.actorId }}</td>
                <td class="px-4 py-3 text-xs font-bold text-gray-800">
                  <p>{{ record.action }}</p>
                  <p class="mt-0.5 break-all text-gray-500">{{ record.target }}</p>
                </td>
                <td class="whitespace-nowrap px-4 py-3 text-xs font-bold text-gray-600">{{ purposeLabel(record.purpose) }}</td>
                <td class="max-w-[320px] px-4 py-3 text-xs font-bold text-gray-600">
                  <p class="break-all">{{ describeAuditPayload(record.before) }}</p>
                  <p class="mt-0.5 break-all text-gray-800">→ {{ describeAuditPayload(record.after) }}</p>
                </td>
                <td class="px-4 py-3">
                  <span class="ui-chip" :class="resultTone(record.result)">{{ record.result }}</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>

      <div class="space-y-3 md:hidden">
        <article v-for="record in items" :key="`m-${record.id}`" class="ui-card-record">
          <div class="flex items-start justify-between gap-2">
            <div class="min-w-0">
              <p class="truncate text-sm font-extrabold text-gray-900">{{ record.action }}</p>
              <p class="mt-0.5 text-xs font-bold text-gray-500">{{ formatDateTime(record.createdAt) }} · 管理员 #{{ record.actorId }}</p>
            </div>
            <span class="ui-chip flex-shrink-0" :class="resultTone(record.result)">{{ record.result }}</span>
          </div>
          <dl class="mt-2 space-y-1.5 text-xs font-bold">
            <div class="rounded-xl bg-gray-50 px-3 py-2">
              <dt class="text-gray-500">目标 / 用途</dt>
              <dd class="mt-0.5 break-all text-gray-800">{{ record.target }} · {{ purposeLabel(record.purpose) }}</dd>
            </div>
            <div class="rounded-xl bg-gray-50 px-3 py-2">
              <dt class="text-gray-500">变更前</dt>
              <dd class="mt-0.5 break-all text-gray-800">{{ describeAuditPayload(record.before) }}</dd>
            </div>
            <div class="rounded-xl bg-rose-50 px-3 py-2">
              <dt class="text-rose-600">变更后</dt>
              <dd class="mt-0.5 break-all text-rose-800">{{ describeAuditPayload(record.after) }}</dd>
            </div>
          </dl>
        </article>
      </div>

      <div class="flex flex-wrap items-center justify-between gap-3 rounded-panel border border-white bg-white/85 p-4 shadow-card">
        <p class="text-sm font-bold text-gray-600">共 {{ total }} 条记录 · 第 {{ page }} / {{ totalPages }} 页</p>
        <div class="flex gap-2">
          <button type="button" class="ui-btn-secondary ui-btn-sm" :disabled="page <= 1 || loading" @click="goPage(-1)">上一页</button>
          <button type="button" class="ui-btn-secondary ui-btn-sm" :disabled="page >= totalPages || loading" @click="goPage(1)">下一页</button>
        </div>
      </div>
    </template>
  </div>
</template>
