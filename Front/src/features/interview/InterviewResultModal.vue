<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import type { EvaluateResult } from '@/api/modules/interview'
import ReverseQaPanel from './ReverseQaPanel.vue'
import SessionFacts from './SessionFacts.vue'
import SampleAnswerPanel from './SampleAnswerPanel.vue'
import AppModal from '@/components/common/AppModal.vue'
import { getScoreColor, getScoreLabel } from '@/utils/score'
import { track } from '@/utils/track'

const props = defineProps<{
  visible: boolean
  evaluation: EvaluateResult | null
  /** 所属会话 ID（T-15：参考答法按会话生成与轮询） */
  sessionId?: string | number | null
  prescriptionEnabled?: boolean
  /** 评估仍在后台生成（IM-05） */
  pending?: boolean
  /** 评估获取失败原因（IM-05） */
  error?: string | null
}>()

/** 按得分展示全部维度，不改变原报告顺序。 */
const sampleAnswerDimensions = computed(() => {
  const dims = (props.evaluation?.dimensions ?? [])
    .filter((dim) => dim?.name?.trim())
    .sort((a, b) => (a.score ?? Infinity) - (b.score ?? Infinity))
  return dims.map((dim) => dim.name)
})

const emit = defineEmits<{
  close: []
  retry: []
  /** 点击证据锚点：跳转到对应轮次的回答（IM-09） */
  jumpToTurn: [turnNo: number]
}>()

function evidenceLabel(turnNo: number) {
  return `第 ${turnNo} 轮`
}

const router = useRouter()

function goToSetup() {
  router.push('/app/interview/setup')
}

function goToReport() {
  emit('close')
  router.push('/app/reports')
}

const animatedScore = ref(0)
const barsVisible = ref(false)

let openedTimer: ReturnType<typeof setTimeout> | undefined
watch(() => [props.visible, props.evaluation, props.sessionId] as const, ([visible, evaluation]) => {
  clearTimeout(openedTimer)
  if (!visible || !evaluation) return
  openedTimer = setTimeout(() => track('interview_report_opened', {
    sessionKey: props.sessionId, props: { source: 'modal' },
  }), 3000)
}, { immediate: true })
onBeforeUnmount(() => clearTimeout(openedTimer))

function computeBarColor(score: number, maxScore: number) {
  if (maxScore <= 0) return '#d1d5db'
  const ratio = score / maxScore
  if (ratio >= 0.75) return '#10b981'
  if (ratio >= 0.5) return '#f59e0b'
  return '#ef4444'
}

watch(
  () => props.visible,
  (val) => {
    if (val && props.evaluation) {
      animatedScore.value = 0
      barsVisible.value = false
      const target = props.evaluation.totalScore
      const duration = 800
      const start = performance.now()
      const tick = (now: number) => {
        const elapsed = now - start
        const progress = Math.min(elapsed / duration, 1)
        const eased = 1 - Math.pow(1 - progress, 3)
        animatedScore.value = Math.round(eased * target)
        if (progress < 1) {
          requestAnimationFrame(tick)
        }
      }
      requestAnimationFrame(tick)
      setTimeout(() => {
        barsVisible.value = true
      }, 400)
    }
  },
  { immediate: true },
)

function onBack() {
  emit('close')
  goToSetup()
}

function onClose() {
  emit('close')
}
</script>

<template>
  <AppModal
    :open="visible && !!(evaluation || pending || error)"
    aria-label="面试评估报告"
    panel-class="flex max-h-[90vh] w-full max-w-lg flex-col overflow-hidden rounded-3xl border border-white/30 bg-white/95 shadow-overlay-lg backdrop-blur-xl"
    :z-index="10000"
    @close="onClose"
  >
          <!-- 评估未就绪：生成中 / 失败（IM-05，替代原先塞在 header 的错误文本） -->
          <template v-if="!evaluation">
            <div class="flex flex-col items-center px-8 py-14 text-center">
              <div
                v-if="pending"
                class="flex h-16 w-16 items-center justify-center rounded-full border-4 border-dashed border-indigo-200"
              >
                <span class="h-8 w-8 animate-spin rounded-full border-[3px] border-indigo-100 border-t-indigo-500" />
              </div>
              <div
                v-else
                class="flex h-16 w-16 items-center justify-center rounded-full bg-rose-50 text-rose-400"
              >
                <svg class="h-8 w-8" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                  <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 8v4m0 4h.01M21 12a9 9 0 11-18 0 9 9 0 0118 0z" />
                </svg>
              </div>
              <h2 class="mt-5 text-lg font-extrabold text-gray-800">
                {{ pending ? '评估仍在生成' : '评估暂未生成' }}
              </h2>
              <p class="mt-2 max-w-sm text-sm leading-relaxed text-gray-500">
                {{
                  pending
                    ? 'AI 正在复盘本场问答，通常需要 30-60 秒；你可以留在本页等待，也可以稍后在「我的面试」中查看。'
                    : (error || '评估生成失败，可重新生成一次。你的对话记录已完整保存，不会丢失。')
                }}
              </p>
              <div class="mt-6 flex flex-wrap items-center justify-center gap-3">
                <button
                  v-if="!pending"
                  type="button"
                  class="rounded-xl bg-gradient-to-r from-indigo-500 to-violet-500 px-5 py-2 text-sm font-extrabold text-white shadow-md shadow-indigo-200 transition hover:-translate-y-0.5 hover:shadow-lg"
                  @click="emit('retry')"
                >
                  重新生成评估
                </button>
                <button
                  v-else
                  type="button"
                  class="rounded-xl bg-gradient-to-r from-indigo-500 to-violet-500 px-5 py-2 text-sm font-extrabold text-white shadow-md shadow-indigo-200 transition hover:-translate-y-0.5 hover:shadow-lg"
                  @click="emit('retry')"
                >
                  立即刷新
                </button>
                <button
                  type="button"
                  class="rounded-xl border border-gray-200 bg-white px-5 py-2 text-sm font-bold text-gray-500 transition hover:bg-gray-50"
                  @click="goToReport"
                >
                  去「我的面试」查看
                </button>
              </div>
            </div>
          </template>

          <template v-else>
          <!-- Header with score -->
          <div
            class="flex flex-col items-center bg-gradient-to-b from-slate-50 to-white px-6 pb-6 pt-10"
          >
            <div
              class="flex h-28 w-28 items-center justify-center rounded-full border-4 text-4xl font-black shadow-lg transition-colors duration-700"
              :style="{
                borderColor: getScoreColor(animatedScore),
                color: getScoreColor(animatedScore),
              }"
            >
              {{ animatedScore }}
            </div>
            <span
              class="mt-2 rounded-full px-3 py-0.5 text-sm font-bold text-white"
              :style="{ backgroundColor: getScoreColor(animatedScore) }"
            >
              {{ getScoreLabel(animatedScore) }}
            </span>
            <h2 class="mt-3 text-xl font-extrabold text-gray-800">面试评估报告</h2>
          </div>

          <!-- Scrollable body -->
          <div class="flex-1 overflow-y-auto px-6 py-4 space-y-5">
            <!-- Dimension score bars -->
            <div>
              <h3 class="mb-3 text-sm font-extrabold text-gray-500">各维度得分</h3>
              <div class="space-y-3">
                <div
                  v-for="(dim, index) in evaluation.dimensions"
                  :key="dim.name"
                  class="space-y-1"
                >
                  <div class="flex items-center justify-between text-xs font-bold">
                    <span class="text-gray-600">{{ dim.name }}</span>
                    <span :class="dim.evidenceInsufficient || dim.score === null ? 'text-gray-400' : 'text-gray-800'">
                      {{ dim.evidenceInsufficient || dim.score === null ? '证据不足' : `${dim.score} / ${dim.maxScore}` }}
                    </span>
                  </div>
                  <div class="h-2.5 w-full overflow-hidden rounded-full bg-gray-100">
                    <div
                      class="h-full rounded-full transition-all duration-700 ease-out"
                      :style="{
                        width:
                          barsVisible && dim.score !== null && dim.maxScore > 0
                            ? (dim.score / dim.maxScore) * 100 + '%'
                            : '0%',
                        backgroundColor: computeBarColor(dim.score ?? 0, dim.maxScore),
                        transitionDelay: index * 100 + 'ms',
                      }"
                    />
                  </div>
                  <p class="text-xs leading-relaxed text-gray-500">{{ dim.comment }}</p>
                  <!-- IM-09：证据锚点，点击定位到该轮回答 -->
                  <div v-if="dim.evidence && dim.evidence.length" class="flex flex-wrap gap-1.5 pt-1">
                    <button
                      v-for="(item, evIndex) in dim.evidence"
                      :key="evIndex"
                      type="button"
                      class="max-w-full truncate rounded-full border border-sky-200 bg-sky-50 px-2 py-0.5 text-xs font-bold text-sky-600 transition hover:bg-sky-100"
                      :title="item.quote"
                      @click="emit('jumpToTurn', item.turnNo)"
                    >
                      {{ evidenceLabel(item.turnNo) }} · {{ item.quote }}
                    </button>
                  </div>
                </div>
              </div>
            </div>

            <SessionFacts v-if="visible && sessionId" :session-id="sessionId" />
            <ReverseQaPanel v-if="visible && sessionId" :session-id="sessionId" />

            <!-- T-15：参考答法（后台异步生成，骨架占位） -->
            <SampleAnswerPanel
              v-if="visible && prescriptionEnabled && sessionId && sampleAnswerDimensions.length"
              :session-id="sessionId"
              :dimension-names="sampleAnswerDimensions"
            />

            <!-- Summary -->
            <div>
              <h3 class="mb-2 text-sm font-extrabold text-gray-500">总体评价</h3>
              <p class="rounded-xl bg-blue-50/70 px-4 py-3 text-sm leading-relaxed text-gray-700">
                {{ evaluation.summary }}
              </p>
            </div>

            <!-- Highlights -->
            <div v-if="evaluation.highlights">
              <h3 class="mb-2 text-sm font-extrabold text-emerald-600">亮点</h3>
              <div class="rounded-xl bg-emerald-50/70 px-4 py-3">
                <p class="text-sm leading-relaxed text-gray-700">{{ evaluation.highlights }}</p>
              </div>
            </div>

            <!-- Improvements -->
            <div v-if="evaluation.improvements">
              <h3 class="mb-2 text-sm font-extrabold text-amber-600">改进方向</h3>
              <div class="rounded-xl bg-amber-50/70 px-4 py-3">
                <p class="text-sm leading-relaxed text-gray-700">{{ evaluation.improvements }}</p>
              </div>
            </div>

            <!-- Suggestion -->
            <div v-if="evaluation.suggestion">
              <h3 class="mb-2 text-sm font-extrabold text-violet-600">学习建议</h3>
              <div class="rounded-xl bg-violet-50/70 px-4 py-3">
                <p class="text-sm leading-relaxed text-gray-700">{{ evaluation.suggestion }}</p>
              </div>
            </div>

            <!-- Resume Advice -->
            <div v-if="evaluation.resumeAdvice">
              <h3 class="mb-2 text-sm font-extrabold text-teal-600">简历优化建议</h3>
              <div class="rounded-xl border border-teal-200 bg-teal-50/70 px-4 py-3">
                <p class="text-sm leading-relaxed text-gray-700">{{ evaluation.resumeAdvice }}</p>
              </div>
            </div>
          </div>

          <!-- Footer -->
          <div class="flex-shrink-0 border-t border-gray-100 px-6 py-4 space-y-2">
            <button
              type="button"
              class="w-full rounded-2xl bg-gradient-to-r from-orange-400 to-rose-400 py-3 text-sm font-extrabold text-white shadow-lg transition-all active:scale-95 hover:-translate-y-0.5 hover:from-orange-500 hover:to-rose-500"
              @click="onBack"
            >
              返回面试设置
            </button>
            <button
              type="button"
              class="w-full rounded-2xl border border-violet-200 bg-violet-50 py-2.5 text-sm font-bold text-violet-600 shadow-sm transition-all hover:bg-violet-100 hover:border-violet-300 active:scale-95"
              @click="goToReport"
            >
              查看完整报告与对话回放 →
            </button>
            <button
              type="button"
              class="w-full rounded-2xl border border-gray-200 bg-white py-2.5 text-sm font-bold text-gray-400 transition-colors hover:bg-gray-50 hover:text-gray-500"
              @click="onClose"
            >
              继续查看对话
            </button>
          </div>
          </template>
  </AppModal>
</template>
