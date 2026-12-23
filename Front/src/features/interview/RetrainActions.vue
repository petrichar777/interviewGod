<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { createRetrainSession, getRelatedQuestions } from '@/api/modules/interview'
import { showErrorToast, showSuccessToast } from '@/utils/toast'
import { track } from '@/utils/track'
import { useInterviewQuota } from '@/composables/useInterviewQuota'

/**
 * 弱项续练与题库跳转（T-16 / FR-12）。
 *
 * <p>「再练 3 轮」创建专项续练会话（固定 3 轮三角度、不早停）；
 * 「去题库练相关题」按能力关键词映射，没有匹配题目时置灰（EX-12）。</p>
 */
const props = defineProps<{
  /** 来源会话 ID */
  sessionId: string | number
  /** 弱项能力项；留空由后端自动取最弱一项 */
  ability?: string | null
}>()

const router = useRouter()
const quota = useInterviewQuota()
const remainingQuota = quota.remaining
let stopped = false
onBeforeUnmount(() => { stopped = true })
const creating = ref(false)
const relatedCount = ref<number | null>(null)
const relatedAbility = ref<string | null>(null)
/** F-05：接口失败时置真，按钮禁用并给出原因，不再静默跳转到通用题库 */
const relatedError = ref(false)

const disabled = computed(() => relatedCount.value === null || relatedCount.value === 0)

onMounted(async () => {
  void quota.refresh()
  try {
    const data = await getRelatedQuestions(props.sessionId, props.ability ?? undefined)
    if (stopped) return
    relatedCount.value = data.count ?? 0
    relatedAbility.value = data.questions?.[0]?.matchedKeyword ?? data.ability ?? null
    relatedError.value = false
  } catch {
    // 匹配失败：入口置灰并说明原因（原先 null !== 0 导致按钮仍可点，点了被静默送到通用题库）
    relatedCount.value = 0
    relatedAbility.value = null
    relatedError.value = true
  }
})

async function onRetrain() {
  if (creating.value || remainingQuota.value === null || remainingQuota.value <= 0) {
    return
  }
  creating.value = true
  try {
    const data = await createRetrainSession({
      sourceSessionId: Number(props.sessionId),
      ability: props.ability ?? undefined,
    })
    showSuccessToast(`已创建「${data.retrainAbility ?? '专项'}」续练，固定 3 轮`, '续练已创建', 'top-right')
    await quota.refresh(true)
    track('interview_report_retrain_clicked', { sessionKey: props.sessionId })
    await router.push(`/app/interview/${data.sessionId}`)
  } catch (error) {
    showErrorToast(error instanceof Error ? error.message : '创建专项续练失败，请稍后重试。', '操作失败', 'top-right')
  } finally {
    creating.value = false
  }
}

function onGoPractice() {
  if (disabled.value) {
    return
  }
  const keyword = relatedAbility.value ?? props.ability ?? ''
  track('interview_report_question_bank_clicked', {
    sessionKey: props.sessionId,
    props: { matched: relatedCount.value ?? 0 },
  })
  router.push({ path: '/app/practice', query: keyword ? { keyword } : {} })
}

const practiceButtonTitle = computed(() => {
  if (relatedError.value) return '题库匹配失败，请稍后重试'
  if (disabled.value) return '题库里暂时没有该能力相关的题目'
  return '按能力关键词去题库练习'
})
</script>

<template>
  <div class="flex flex-wrap items-center gap-2">
    <span class="w-full text-xs font-semibold text-gray-600">{{ remainingQuota === null ? '正在获取剩余次数…' : remainingQuota > 0 ? `今日剩余 ${remainingQuota} 次` : '今日次数已用完，明日恢复' }}</span>
    <button v-if="quota.failed.value" type="button" class="text-sm text-red-600" @click="quota.refresh(true)">次数获取失败，点击重试</button>
    <button
      type="button"
      class="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl bg-gradient-to-r from-rose-600 to-orange-700 px-4 py-2 text-sm font-extrabold text-white shadow-[0_6px_16px_rgba(190,18,60,0.22)] transition active:scale-95 hover:from-rose-700 hover:to-orange-800 disabled:cursor-not-allowed disabled:opacity-60 disabled:shadow-none"
      :disabled="creating || remainingQuota === null || remainingQuota <= 0"
      @click="onRetrain"
    >
      {{ creating ? '创建中...' : '针对这个能力再练 3 轮' }}
    </button>

    <button
      type="button"
      class="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl border border-emerald-300 bg-emerald-50 px-4 py-2 text-sm font-extrabold text-emerald-800 transition hover:bg-emerald-100 disabled:cursor-not-allowed disabled:opacity-50"
      :disabled="disabled"
      :title="practiceButtonTitle"
      @click="onGoPractice"
    >
      去题库练相关题
    </button>

    <span v-if="disabled" class="text-xs font-bold text-gray-600">
      {{ relatedError ? '题库匹配失败，请稍后重试' : '题库暂无相关题目' }}
    </span>
  </div>
</template>
