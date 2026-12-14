<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { getAnalyticsSummary, type AdminAnalyticsSummary } from '@/api/modules/admin'
import AppLoading from '@/components/common/AppLoading.vue'
import AppErrorState from '@/components/common/AppErrorState.vue'

const loading = ref(true)
const error = ref<string | null>(null)
const summary = ref<AdminAnalyticsSummary | null>(null)
const rangeDays = ref(7)

async function load() {
  loading.value = true
  error.value = null
  try {
    summary.value = await getAnalyticsSummary(rangeDays.value)
  } catch (err) {
    error.value = err instanceof Error ? err.message : '指标加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(load)

function changeRange(days: number) {
  rangeDays.value = days
  void load()
}

type MetricCard = {
  label: string
  value: string
  hint: string
  numerator: number
  denominator: number
  /** warn 用于「越低越好」的指标（预检流失率），进度条走琥珀色而不是玫红 */
  tone?: 'default' | 'warn'
}

const metrics = computed<MetricCard[]>(() => {
  const data = summary.value
  if (!data) return []
  const finished = data.interviewFinished ?? 0
  const answered = data.interviewAnswered ?? 0
  const finishedAnswered = data.interviewFinishedAnswered ?? 0
  const reportOpened = data.reportOpenedSessions ?? 0
  const retrainClicked = data.retrainClickedSessions ?? 0
  const precheckShown = data.precheckShownSessions ?? 0
  const precheckEntered = data.precheckEnteredSessions ?? 0
  const precheckDropped = Math.max(0, precheckShown - precheckEntered)
  const percent = (rate: number | null | undefined) => (rate === null || rate === undefined ? '—' : `${rate}%`)

  return [
    {
      label: '面试完成率',
      value: percent(data.interviewCompletionRate),
      hint: `已完成 ${finishedAnswered} / 至少作答一轮 ${answered} 场`,
      numerator: finishedAnswered,
      denominator: answered,
    },
    {
      label: '报告打开率',
      value: percent(data.reportOpenRate),
      hint: `打开 ${reportOpened} / 完成 ${finished} 场`,
      numerator: reportOpened,
      denominator: finished,
    },
    {
      label: '续练转化率',
      value: percent(data.retrainConversionRate),
      hint: `续练或题库 ${retrainClicked} / 打开报告 ${reportOpened} 场`,
      numerator: retrainClicked,
      denominator: reportOpened,
    },
    {
      label: '预检流失率',
      value: percent(data.precheckDropRate),
      hint: `流失 ${precheckDropped} / 进预检 ${precheckShown} 场`,
      numerator: precheckDropped,
      denominator: precheckShown,
      tone: 'warn',
    },
    {
      label: '报告成功率',
      value: percent(data.reportSuccessRate),
      hint: `成功 ${data.evalSuccess} / 请求 ${data.evalAttempts} 次`,
      numerator: data.evalSuccess,
      denominator: data.evalAttempts,
    },
    {
      label: '简历分析成功率',
      value: percent(data.resumeSuccessRate),
      hint: `完成 ${data.resumeCompleted} / 提交 ${data.resumeSubmitted} 次`,
      numerator: data.resumeCompleted,
      denominator: data.resumeSubmitted,
    },
    {
      label: '建议采纳率',
      value: percent(data.adviceAdoptionRate),
      hint: `采纳 ${data.adviceAdoptedSections} / 展示 ${data.adviceShownSections} 段`,
      numerator: data.adviceAdoptedSections,
      denominator: data.adviceShownSections,
    },
  ]
})

/** 轮次分布：3~8 档补零展示，8 档含 8 轮及以上 */
const turnBuckets = computed(() => {
  const data = summary.value
  const rows = data?.turnDistribution ?? []
  const counts = new Map<number, number>()
  for (const row of rows) {
    const bucket = Number(row.bucket ?? 0)
    if (bucket > 0) {
      counts.set(bucket, Number(row.count ?? 0))
    }
  }
  const total = data?.turnSampleSize ?? 0
  const max = Math.max(1, ...Array.from(counts.values()))
  return [3, 4, 5, 6, 7, 8].map((bucket) => {
    const count = counts.get(bucket) ?? 0
    return {
      bucket,
      label: bucket === 8 ? '8 轮及以上' : `${bucket} 轮`,
      count,
      width: max > 0 ? Math.round((count / max) * 100) : 0,
      share: total > 0 ? Math.round((count / total) * 100) : 0,
    }
  })
})

const costStats = computed(() => {
  const data = summary.value
  if (!data) return []
  const tokens = (data.aiPromptTokens ?? 0) + (data.aiCompletionTokens ?? 0)
  const degradation = data.degradationCount
  const tokenEstimate = data.tokenPerSessionEstimate
  const calls = data.aiCalls
  return [
    {
      label: '降级场次',
      value: degradation === null || degradation === undefined ? '—' : String(degradation),
      hint: '未进入考纲驱动，按固定轮次进行',
    },
    {
      label: '单场 token 估算',
      value: tokenEstimate === null || tokenEstimate === undefined ? '—' : tokenEstimate.toLocaleString(),
      hint: `窗口内累计 ${tokens.toLocaleString()} token`,
    },
    {
      label: 'AI 调用次数',
      value: calls === null || calls === undefined ? '—' : String(calls),
      hint: '面试链路（流式按字符估算）',
    },
  ]
})

const emptyHint = computed(() => {
  if (!summary.value) return ''
  return summary.value.interviewCreated === 0 && summary.value.resumeSubmitted === 0
    ? '该时间窗口内还没有事件上报，先去跑一场面试或做一次简历优化。'
    : ''
})
</script>

<template>
  <div class="mx-auto max-w-6xl px-6 py-8">
    <section v-if="summary?.simulationModeStats?.length" class="mb-6 grid gap-3 sm:grid-cols-2" aria-label="按练习方式统计">
      <div v-for="item in summary.simulationModeStats" :key="item.mode" class="rounded-2xl border border-white bg-white/80 p-4 shadow-card">
        <h2 class="text-sm font-bold text-gray-600">{{ item.mode === 'TRAINING' ? '训练陪练' : '全真模拟' }}</h2>
        <p class="mt-2 text-sm text-gray-500">{{ item.count }} 场 · 平均 {{ item.avgScore == null ? '—' : Number(item.avgScore).toFixed(1) }} 分</p>
      </div>
    </section>
    <div class="flex flex-wrap items-end justify-between gap-4">
      <div>
        <h1 class="text-2xl font-extrabold text-gray-800">核心指标</h1>
        <p class="mt-1 text-sm font-medium text-gray-500">
          数据来自前端埋点，按事件发生的服务端时间统计；分母为 0 时显示「—」，不假装是 0%。
        </p>
      </div>
      <div class="flex gap-2">
        <button
          v-for="days in [7, 30, 90]"
          :key="days"
          type="button"
          class="rounded-xl border px-3 py-1.5 text-xs font-bold transition"
          :class="
            rangeDays === days
              ? 'border-rose-300 bg-rose-50 text-rose-600'
              : 'border-gray-200 bg-white text-gray-500 hover:bg-gray-50'
          "
          @click="changeRange(days)"
        >
          近 {{ days }} 天
        </button>
      </div>
    </div>

    <AppLoading v-if="loading" />
    <AppErrorState v-else-if="error" :message="error" @retry="load" />

    <template v-else>
      <div class="mt-6 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <div
          v-for="metric in metrics"
          :key="metric.label"
          class="rounded-2xl border border-gray-100 bg-white p-5 shadow-sm"
        >
          <p class="text-xs font-extrabold tracking-wide text-gray-400">{{ metric.label }}</p>
          <p class="mt-2 text-3xl font-extrabold tabular-nums text-gray-800">{{ metric.value }}</p>
          <div class="mt-3 h-1.5 w-full overflow-hidden rounded-full bg-gray-100">
            <div
              class="h-full rounded-full"
              :class="
                metric.tone === 'warn'
                  ? 'bg-gradient-to-r from-amber-400 to-rose-400'
                  : 'bg-gradient-to-r from-rose-400 to-orange-400'
              "
              :style="{
                width:
                  metric.denominator > 0 ? `${Math.min(100, (metric.numerator / metric.denominator) * 100)}%` : '0%',
              }"
            />
          </div>
          <p class="mt-2 text-xs font-bold text-gray-400">{{ metric.hint }}</p>
        </div>
      </div>

      <p
        v-if="emptyHint"
        class="mt-6 rounded-2xl border border-amber-100 bg-amber-50 px-4 py-3 text-sm font-bold text-amber-600"
      >
        {{ emptyHint }}
      </p>

      <div class="mt-6 grid gap-4 lg:grid-cols-3">
        <div class="rounded-2xl border border-gray-100 bg-white p-5 shadow-sm lg:col-span-2">
          <div class="flex flex-wrap items-baseline justify-between gap-2">
            <h2 class="text-sm font-extrabold text-gray-700">轮次分布</h2>
            <span class="text-xs font-bold text-gray-400">
              样本 {{ summary?.turnSampleSize ?? 0 }} 场（不含专项）
            </span>
          </div>
          <div class="mt-4 space-y-2.5">
            <div v-for="bucket in turnBuckets" :key="bucket.bucket" class="flex items-center gap-3">
              <span class="w-20 shrink-0 text-xs font-bold text-gray-500">{{ bucket.label }}</span>
              <div class="h-2.5 flex-1 overflow-hidden rounded-full bg-gray-100">
                <div
                  class="h-full rounded-full bg-gradient-to-r from-sky-400 to-indigo-400 transition-all"
                  :style="{ width: `${bucket.width}%` }"
                />
              </div>
              <span class="w-16 shrink-0 text-right text-xs font-extrabold tabular-nums text-gray-600">
                {{ bucket.count }} 场
              </span>
              <span class="w-10 shrink-0 text-right text-xs font-bold tabular-nums text-gray-400">
                {{ bucket.share }}%
              </span>
            </div>
          </div>
          <p class="mt-3 text-xs font-medium text-gray-400">
            考纲驱动下轮次随覆盖进度在 3~8 轮浮动，8 档含 8 轮及以上；降级场次固定 6 轮。
          </p>
        </div>

        <div class="rounded-2xl border border-gray-100 bg-white p-5 shadow-sm">
          <h2 class="text-sm font-extrabold text-gray-700">成本与降级</h2>
          <div class="mt-4 space-y-4">
            <div v-for="stat in costStats" :key="stat.label">
              <p class="text-xs font-extrabold tracking-wide text-gray-400">{{ stat.label }}</p>
              <p class="mt-1 text-xl font-extrabold tabular-nums text-gray-800">{{ stat.value }}</p>
              <p class="mt-0.5 text-xs font-bold text-gray-400">{{ stat.hint }}</p>
            </div>
          </div>
        </div>
      </div>

      <div class="mt-8 rounded-2xl border border-gray-100 bg-white p-5 shadow-sm">
        <h2 class="text-sm font-extrabold text-gray-700">口径说明</h2>
        <ul class="mt-3 space-y-1.5 text-xs leading-relaxed text-gray-500">
          <li>· 面试完成率 = 上报 interview_finished 的会话数 / 上报 interview_session_created 的会话数（按 sessionKey 去重）。</li>
          <li>· 报告打开率 = 上报 interview_report_opened 的会话数 / 已完成场次，弹窗与报告页都算，同场只计一次。</li>
          <li>· 续练转化率 = 点过「再练 3 轮」或「去题库练相关题」的会话数 / 打开过报告的会话数。</li>
          <li>· 预检流失率 =（进过预检页 − 进入问答）/ 进过预检页；进入问答以阶段迁移到 OPENING 为准。</li>
          <li>· 轮次分布与降级场次直接查会话表（不含专项）：降级 = 走完问答却没有覆盖清单，含预检失败、跳过与开关关闭。</li>
          <li>· 单场 token 估算 = 窗口内面试链路的 token 总量 / 创建场次；流式响应无 usage 时按字符折算，仅用于窗口间对比。</li>
          <li>· 报告成功率 = interview_eval_success 次数 / interview_eval_attempt 次数，含自动重试后的每一次请求。</li>
          <li>· 建议采纳率 = 累计采纳段落数 / 累计展示段落数，只统计「从未采纳变为采纳」，重复点击不重复计。</li>
          <li>· 埋点不采集简历正文、回答正文；事件名与属性由后端白名单校验，未登记事件直接丢弃。</li>
        </ul>
      </div>
    </template>
  </div>
</template>
