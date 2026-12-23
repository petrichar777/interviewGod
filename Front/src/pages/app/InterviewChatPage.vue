<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useInterviewStore } from '@/stores/interview'
import { useAuthStore } from '@/stores/auth'
import { showErrorToast, showSuccessToast } from '@/utils/toast'
import { renderMarkdownText, renderMessageContent, splitAssistantMessage } from '@/utils/markdown'
import type { InterviewMessage } from '@/api/modules/interview'
import { useAnswerTimer } from '@/composables/useAnswerTimer'
import InterviewResultModal from '@/features/interview/InterviewResultModal.vue'
import ConfirmModal from '@/components/common/ConfirmModal.vue'
import AppModal from '@/components/common/AppModal.vue'

const route = useRoute()
const router = useRouter()
const interviewStore = useInterviewStore()
const authStore = useAuthStore()
const inputValue = ref('')
const chatContainerRef = ref<HTMLElement | null>(null)
const inputTextareaRef = ref<HTMLTextAreaElement | null>(null)
const INPUT_COLLAPSED_HEIGHT = 56
const INPUT_EXPANDED_MIN_HEIGHT = 112
const INPUT_MAX_HEIGHT = 320
const inputFocused = ref(false)
const inputHeight = ref(INPUT_COLLAPSED_HEIGHT)
const isComposing = ref(false)
const stickToBottom = ref(true)
const initialLoadDone = ref(false)
// 面试信息抽屉（阶段进度 / 轮次计划 / 覆盖清单）默认收起，不干扰作答
const auxOpen = ref(false)
const coverageExpanded = ref(false)

const isAlgorithmMode = computed(() => {
  return interviewStore.interviewMode === 'algorithm'
})
const isPressureStyle = computed(() => {
  return interviewStore.interviewStyle === 'PRESSURE'
})
const styleLabel = computed(() => {
  return isPressureStyle.value ? '压力模式' : '引导模式'
})
const styleBadgeClass = computed(() => {
  if (isPressureStyle.value) {
    return 'border-red-200 bg-red-50 text-red-700'
  }
  return 'border-emerald-200 bg-emerald-50 text-emerald-800'
})
const pageTitle = computed(() => {
  if (isAlgorithmMode.value) {
    return '算法工程师实习生 - 算法面试模式'
  }
  const base = (interviewStore.interviewTitle || '').trim()
  if (!base) return '模拟面试'
  // 后端会话标题已形如「岗位 - 模拟面试」时不再重复拼接后缀
  return /模拟面试$/.test(base) ? base : `${base} - 模拟面试`
})
function reviewLabel(type: string | null | undefined) {
  if (type === 'POSITIVE') return '答得不错'
  if (type === 'IMPROVE') return '可以改进'
  if (type === 'NEUTRAL') return '回答一般'
  // 未评定：分类失败或降级回合，绝不回退为「回答一般」
  return '本轮未评定'
}

function reviewBadgeClass(type: string | null | undefined) {
  if (type === 'POSITIVE') return 'bg-emerald-700 text-white'
  if (type === 'IMPROVE') return 'bg-amber-700 text-white'
  if (type === 'NEUTRAL') return 'bg-blue-700 text-white'
  return 'bg-gray-200 text-gray-700'
}

function reviewBorderClass(type: string | null | undefined) {
  if (type === 'POSITIVE') return 'border-l-emerald-400 border-l-[3px]'
  if (type === 'IMPROVE') return 'border-l-amber-400 border-l-[3px]'
  if (type === 'NEUTRAL') return 'border-l-blue-400 border-l-[3px]'
  return 'border-l-gray-200 border-l-[3px]'
}

const welcomeText = computed(() => {
  if (interviewStore.welcomeText) {
    return interviewStore.welcomeText
  }
  if (isAlgorithmMode.value) {
    return '算法面试模式已开启，系统将按照固定追问链路进行逐问式对话。'
  }
  return '面试已开始，本次对话记录将被保存。深呼吸，放轻松。'
})
const algoFlowSteps = computed(() => {
  if (interviewStore.algoFlow?.steps?.length) {
    return interviewStore.algoFlow.steps
  }
  return ['朴素解法', '优化思路', '复杂度', '边界 Case', '同类变式']
})
const algoCurrentStep = computed(() => {
  return interviewStore.algoFlow?.currentStep ?? 1
})

// IM-07：阶段进度条。综合模式也有阶段（基础能力→项目经历→技术深挖→反问与总结），
// 不再只有算法模式可见。轮次→阶段的映射由后端下发，前端不重复维护分段规则。
const stageSteps = computed(() => {
  const flow = interviewStore.stageFlow
  if (flow?.steps?.length) return flow.steps
  return isAlgorithmMode.value ? algoFlowSteps.value : []
})
const answeredTurns = computed(() => {
  const turns = interviewStore.messages
    .filter((message) => message.role === 'USER' && typeof message.turnNo === 'number')
    .map((message) => message.turnNo as number)
  return turns.length ? Math.max(...turns) : 0
})
const currentStageIndex = computed(() => {
  const flow = interviewStore.stageFlow
  if (flow?.turnStageMap?.length) {
    // 正在作答第 answeredTurns + 1 轮，据此定位所处阶段
    const turn = Math.min(Math.max(answeredTurns.value + 1, 1), flow.turnStageMap.length)
    return flow.turnStageMap[turn - 1] ?? 1
  }
  return isAlgorithmMode.value ? algoCurrentStep.value : 0
})
const stageProgressTitle = computed(() =>
  interviewStore.stageFlow?.expectedTurns
    ? `面试阶段进度 · 预计 ${interviewStore.stageFlow.expectedTurns} 轮`
    : '算法追问链路进度',
)
const stageHints = [
  '正在竖起耳朵仔细听...',
  'AI 面试官推了推眼镜，陷入沉思...',
  '正在翻阅面试宝典找茬中...',
  '正在脑海中回溯你的项目经历...',
  '正在对照 JD 逐条打分...',
  '键盘敲得飞起，点评马上到...',
  '正在酝酿一个刁钻的追问...',
  '面试官在笔记本上奋笔疾书...',
  '正在回忆大厂面试题库...',
  '正在组织犀利的点评语言...',
  '思考中，这次追问角度会很刁钻...',
  '面试官露出神秘的微笑...',
]

const showReportTip = ref(false)
let reportTipTimer: ReturnType<typeof setTimeout> | null = null

const isOngoing = computed(() => interviewStore.interviewStatus === 'ongoing')
const hasTypingMessage = computed(() => interviewStore.messages.some((message) => message.typing))
const showStandaloneTyping = computed(() => interviewStore.connecting && !hasTypingMessage.value)

const currentStageHint = ref('')
let stageTimer: ReturnType<typeof setInterval> | null = null

function startStageCycle() {
  if (stageTimer) return
  let index = 0
  currentStageHint.value = stageHints[index]
  stageTimer = setInterval(() => {
    index = (index + 1) % stageHints.length
    currentStageHint.value = stageHints[index]
  }, 2500)
}

function stopStageCycle() {
  if (stageTimer) {
    clearInterval(stageTimer)
    stageTimer = null
  }
  currentStageHint.value = ''
}

watch(hasTypingMessage, (typing) => {
  if (typing) {
    startStageCycle()
  } else {
    stopStageCycle()
  }
})

async function initPage() {
  const targetSessionId = String(route.params.sessionId || '')
  if (!targetSessionId) {
    await router.replace('/app/interview/setup')
    return
  }
  await interviewStore.restoreSession(targetSessionId)
  // T-11：预检未完成的会话先回到预检页，避免出现「没有开场却能作答」的空白会话
  if (interviewStore.interviewPhase === 'PRECHECK') {
    await router.replace(`/app/interview/${targetSessionId}/precheck`)
    return
  }
  if (interviewStore.contextIncomplete) {
    contextModalVisible.value = true
  }
  interviewStore.openStream()
  await nextTick()
  initialLoadDone.value = true
}

// ── 考纲驱动的轮次计划（T-12）──
const turnPlan = computed(() => interviewStore.turnPlan)
const currentGoal = computed(() => {
  const plan = turnPlan.value
  if (!plan) return null
  const turn = plan.currentTurn ?? interviewStore.currentTurnNo ?? 1
  return plan.goals?.find((goal) => goal.turnNo === turn) ?? null
})
const coverageText = computed(() => {
  const plan = turnPlan.value
  if (!plan) return ''
  if (plan.strategy === 'FIXED_3') {
    return `专项固定 3 轮 · ${plan.goals?.[0]?.angleLabel ? '原理 → 落地 → 取舍' : ''}`
  }
  return `考纲驱动 · 计划 ${plan.totalTurns} 轮 · 已覆盖 ${plan.coveredAbilities}/${plan.plannedAbilities} 项能力`
})

/** 是否有辅助信息可展示（阶段进度 / 降级 / 轮次计划 / 覆盖清单） */
const hasAuxInfo = computed(
  () =>
    stageSteps.value.length > 0 ||
    interviewStore.sessionDegraded ||
    Boolean(coverageText.value) ||
    interviewStore.coveragePlan.length > 0 ||
    interviewStore.coverageStatus === 'PENDING',
)

async function onSend() {
  if (!inputValue.value.trim() || !isOngoing.value || interviewStore.connecting || interviewStore.finishing) {
    return
  }
  if (interviewStore.contextIncomplete) {
    openContextModal()
    return
  }
  const content = inputValue.value.trim()
  inputValue.value = ''
  stickToBottom.value = true
  // 本题用时（T-09）：切后台不计时，提交后停表；只作节奏展示，不参与评分
  const durationMs = answerTimer.stop()
  try {
    await interviewStore.submitUserMessage(content, 0, undefined, durationMs)
    // 流式回答期间用户若已向上查看历史，不再强制拉回底部
    if (stickToBottom.value) {
      await nextTick()
      scrollToBottom()
    }
  } catch (error) {
    inputValue.value = content
    showErrorToast(error instanceof Error ? error.message : '提交回答失败，请稍后重试。', '提交失败', 'top-right')
  }
}

function onKeydown(event: KeyboardEvent) {
  if (event.key !== 'Enter' || event.shiftKey) return
  // 中文输入法选字确认的 Enter 不触发发送
  if (event.isComposing || isComposing.value || event.keyCode === 229) return
  event.preventDefault()
  onSend()
}

function onCompositionStart() {
  isComposing.value = true
}

function onCompositionEnd() {
  isComposing.value = false
  void nextTick().then(resizeInputArea)
}

// ── 建议作答时长（T-09）──
// 综合 2 分钟 / 算法 5 分钟；超过 1.5 倍只提示一次，不打断、不计入总分。
const answerTimer = useAnswerTimer()
const suggestedSeconds = computed(() => (isAlgorithmMode.value ? 300 : 120))
const timerHintShown = ref(false)
const timerOvertime = ref(false)
const timerTurnNo = ref(0)

const suggestedText = computed(() =>
  suggestedSeconds.value >= 60 ? `${Math.round(suggestedSeconds.value / 60)} 分钟` : `${suggestedSeconds.value} 秒`,
)

const lastMessageSignature = computed(() => {
  const list = interviewStore.messages
  const last = list[list.length - 1]
  return last ? `${last.id}:${last.typing ? 1 : 0}` : ''
})

function syncAnswerTimer() {
  if (!isOngoing.value || interviewStore.connecting) {
    return
  }
  const list = interviewStore.messages
  const last = list[list.length - 1]
  if (!last || last.role !== 'AI' || last.typing) {
    return
  }
  const turn = last.turnNo ?? 0
  if (turn === timerTurnNo.value) {
    return
  }
  timerTurnNo.value = turn
  timerHintShown.value = false
  timerOvertime.value = false
  answerTimer.start()
}

watch(lastMessageSignature, () => syncAnswerTimer(), { immediate: true })

watch(
  () => answerTimer.elapsedMs.value,
  (elapsed) => {
    if (timerHintShown.value || !answerTimer.running.value) {
      return
    }
    if (elapsed >= suggestedSeconds.value * 1.5 * 1000) {
      timerHintShown.value = true
      timerOvertime.value = true
    }
  },
)

// ── 反问环节（T-13）──
const reverseQaPhase = computed(() => interviewStore.interviewPhase === 'REVERSE_QA')
const reverseSuggestions = computed(() => interviewStore.reverseQa?.suggestions ?? [])

// ── 顶栏当前轮次 / 状态（UX-07：只用服务端真实轮次数据，不伪造预计总轮数）──
/** 已作答轮数：按用户消息的 turnNo 去重计数 */
const answeredTurnCount = computed(() => {
  const turns = new Set<number>()
  for (const message of interviewStore.messages) {
    if (message.role === 'USER' && typeof message.turnNo === 'number') {
      turns.add(message.turnNo)
    }
  }
  return turns.size
})

/** 当前所处轮次：已作答轮数 + 1，至少与当前题目轮次、轮次计划一致 */
const currentRound = computed(() => {
  const questionTurn = interviewStore.messages.reduce((max, message) => {
    if (
      message.role === 'AI' &&
      typeof message.turnNo === 'number' &&
      (message.kind === 'QUESTION' || message.kind === 'ASSISTANT' || message.kind === 'FOLLOWUP')
    ) {
      return Math.max(max, message.turnNo)
    }
    return max
  }, 0)
  const planTurn = interviewStore.turnPlan?.currentTurn ?? 0
  return Math.max(answeredTurnCount.value + 1, questionTurn, planTurn, 1)
})

/** 服务端下发的计划/预计总轮次（没有时不展示分母） */
const roundTotal = computed(() => {
  const planTotal = interviewStore.turnPlan?.totalTurns
  if (typeof planTotal === 'number' && planTotal > 0) return planTotal
  const expected = interviewStore.stageFlow?.expectedTurns
  if (typeof expected === 'number' && expected > 0) return expected
  return null
})

const roundLabel = computed(() => {
  if (!isOngoing.value) {
    const done = answeredTurnCount.value
    return done > 0 ? `本场作答 ${done} 轮` : '面试已结束'
  }
  const turn = currentRound.value
  return roundTotal.value && roundTotal.value >= turn ? `第 ${turn} / ${roundTotal.value} 轮` : `第 ${turn} 轮`
})

const sessionStateLabel = computed(() => {
  if (!isOngoing.value) {
    return interviewStore.evaluationPending || interviewStore.evaluating ? '面试已结束 · 评估生成中' : '面试已结束'
  }
  if (reverseQaPhase.value) return '反问环节'
  return '面试进行中'
})
const reverseQuestionInput = ref('')
const reverseSubmitting = ref(false)

watch(
  () => interviewStore.interviewPhase,
  async (phase) => {
    if (phase !== 'REVERSE_QA') {
      return
    }
    try {
      await interviewStore.refreshReverseQa()
    } catch {
      // 拉取失败不阻塞：候选人仍可自己写反问或跳过
    }
  },
  { immediate: true },
)

function useSuggestion(text: string) {
  reverseQuestionInput.value = text
}

async function submitReverseQuestion() {
  if (reverseSubmitting.value) {
    return
  }
  const question = reverseQuestionInput.value.trim()
  if (!question) {
    showErrorToast('先写下你的反问，或者选择跳过反问。', '提示', 'top-right')
    return
  }
  reverseSubmitting.value = true
  try {
    await interviewStore.submitReverseQa(question, false)
    reverseQuestionInput.value = ''
    await nextTick()
    scrollToBottom()
  } catch (error) {
    showErrorToast(error instanceof Error ? error.message : '提交反问失败，请稍后重试。', '操作失败', 'top-right')
  } finally {
    reverseSubmitting.value = false
  }
}

async function skipReverseQuestion() {
  if (reverseSubmitting.value) {
    return
  }
  reverseSubmitting.value = true
  try {
    await interviewStore.submitReverseQa('', true)
    await nextTick()
    scrollToBottom()
  } catch (error) {
    showErrorToast(error instanceof Error ? error.message : '跳过反问失败，请稍后重试。', '操作失败', 'top-right')
  } finally {
    reverseSubmitting.value = false
  }
}

// ── 训练模式动作（T-10）──
const trainingPending = ref<'' | 'HINT' | 'REPHRASE'>('')
const trainingAvailable = computed(
  () => interviewStore.featureFlags?.trainingMode === true && interviewStore.simulationMode === 'TRAINING' && isOngoing.value,
)

async function onTrainingAction(type: 'HINT' | 'REPHRASE') {
  if (trainingPending.value || interviewStore.connecting) {
    return
  }
  trainingPending.value = type
  try {
    await interviewStore.runTrainingAction(type)
    await nextTick()
    scrollToBottom()
  } catch (error) {
    showErrorToast(
      error instanceof Error ? error.message : '训练动作失败，请稍后重试。',
      '操作失败',
      'top-right',
    )
  } finally {
    trainingPending.value = ''
  }
}

// P-20：结束面试不可恢复，先二次确认
const endConfirmOpen = ref(false)

function askEndInterview() {
  if (interviewStore.finishing) return
  endConfirmOpen.value = true
}

function confirmEndInterview() {
  endConfirmOpen.value = false
  onEndInterview()
}

function onEndInterview() {
  interviewStore.endInterview().catch((error) => {
    showErrorToast(error instanceof Error ? error.message : '结束面试失败，请稍后重试。', '结束失败', 'top-right')
  })
}

function onRetryEvaluation() {
  interviewStore.showEvaluation = true
  interviewStore.fetchEvaluation()
}

/**
 * IM-09：点击证据锚点，关闭弹窗并定位到对应轮次的回答。
 */
function jumpToTurn(turnNo: number) {
  interviewStore.showEvaluation = false
  void nextTick(() => {
    const target = document.querySelector(`[data-turn-no="${turnNo}"]`) as HTMLElement | null
    if (!target) return
    target.scrollIntoView({ behavior: 'smooth', block: 'center' })
    target.classList.add('ring-2', 'ring-sky-300', 'rounded-2xl')
    setTimeout(() => target.classList.remove('ring-2', 'ring-sky-300', 'rounded-2xl'), 1600)
  })
}

function openEvaluationPanel() {
  interviewStore.showEvaluation = true
}

// ── IM-03：上下文不完整时先补录，避免 AI 编造项目经历 ──
const contextModalVisible = ref(false)
const contextResumeText = ref('')
const contextJdText = ref('')
const contextSaving = ref(false)

function openContextModal() {
  contextModalVisible.value = true
}

async function submitSessionContext() {
  if (!contextResumeText.value.trim() && !contextJdText.value.trim()) {
    showErrorToast('请至少填写简历或岗位 JD 其中一项', '无法保存')
    return
  }
  contextSaving.value = true
  try {
    await interviewStore.saveSessionContext({
      resumeText: contextResumeText.value.trim() || undefined,
      jdText: contextJdText.value.trim() || undefined,
    })
    contextModalVisible.value = false
    showSuccessToast('资料已补充，可以继续作答')
  } catch (err) {
    showErrorToast(err instanceof Error ? err.message : '保存失败，请稍后重试', '保存失败')
  } finally {
    contextSaving.value = false
  }
}

function goCreateNewInterview() {
  contextModalVisible.value = false
  router.push('/app/interview/setup')
}

function backToSetup() {
  router.push('/app/interview/setup')
}

function dismissTip() {
  showReportTip.value = false
  if (reportTipTimer) {
    clearTimeout(reportTipTimer)
    reportTipTimer = null
  }
}

function goToReports() {
  dismissTip()
  router.push('/app/reports')
}

function isNearBottom() {
  const container = chatContainerRef.value
  if (!container) return true
  return container.scrollHeight - container.scrollTop - container.clientHeight < 96
}

function onChatScroll() {
  stickToBottom.value = isNearBottom()
}

function scrollToBottom() {
  if (!chatContainerRef.value) {
    return
  }
  chatContainerRef.value.scrollTop = chatContainerRef.value.scrollHeight
  stickToBottom.value = true
}

// ── 逐轮点评折叠（T-08）──
// 状态只存内存（不落库），按消息独立记忆；展开时保持滚动锚点，避免视口跳动。
const reviewExpandedMap = reactive<Record<string, boolean>>({})

function isReviewExpanded(messageId: string) {
  return reviewExpandedMap[messageId] === true
}

function toggleReview(messageId: string) {
  const container = chatContainerRef.value
  const anchorTop = container ? container.scrollTop : 0
  reviewExpandedMap[messageId] = !reviewExpandedMap[messageId]
  void nextTick(() => {
    if (container) {
      container.scrollTop = anchorTop
    }
  })
}

function messageParts(message: InterviewMessage) {
  return splitAssistantMessage(message.content, message.reviewContent)
}

function hasReview(message: InterviewMessage) {
  return Boolean(messageParts(message).review)
}

function questionHtml(message: InterviewMessage) {
  const parts = messageParts(message)
  return renderMessageContent({ ...message, content: parts.question })
}

function reviewHtml(message: InterviewMessage) {
  const parts = messageParts(message)
  return parts.review ? renderMarkdownText(parts.review) : ''
}

function maxInputHeight() {
  const viewportHeight = typeof window !== 'undefined' ? window.innerHeight : 800
  return Math.min(INPUT_MAX_HEIGHT, Math.max(120, Math.floor(viewportHeight * 0.4)))
}

/**
 * 输入框随使用状态伸缩：
 * - 空白且未聚焦：紧凑（56px）；
 * - 聚焦：至少展开到 112px，内容变多继续增长，达到上限后内部滚动；
 * - 失焦但有草稿：按草稿内容高度保留，不把正在查看的内容折叠掉；
 * - 发送成功清空后回到对应状态，失败恢复内容后重新计算高度。
 */
function resizeInputArea() {
  const textarea = inputTextareaRef.value
  if (!textarea) return
  const hasDraft = inputValue.value.trim().length > 0
  if (!inputFocused.value && !hasDraft) {
    inputHeight.value = INPUT_COLLAPSED_HEIGHT
    return
  }
  textarea.classList.add('input-measuring')
  const previousHeight = textarea.style.height
  textarea.style.height = '0px'
  const contentHeight = textarea.scrollHeight
  textarea.style.height = previousHeight
  textarea.classList.remove('input-measuring')
  const minHeight = inputFocused.value ? INPUT_EXPANDED_MIN_HEIGHT : INPUT_COLLAPSED_HEIGHT
  inputHeight.value = Math.round(Math.min(Math.max(contentHeight, minHeight), maxInputHeight()))
}

function onInputFocus() {
  inputFocused.value = true
  void nextTick().then(resizeInputArea)
}

function onInputBlur() {
  inputFocused.value = false
  void nextTick().then(resizeInputArea)
}

// 新消息 / 历史消息入场动画：初次加载的历史消息不重复逐条入场
const animatedMessageIds = reactive<Record<string, boolean>>({})
const knownMessageIds = new Set<string>()
watch(
  () => interviewStore.messages.map((message) => message.id),
  (ids) => {
    for (const id of ids) {
      if (knownMessageIds.has(id)) continue
      knownMessageIds.add(id)
      if (initialLoadDone.value) animatedMessageIds[id] = true
    }
  },
  { immediate: true },
)

onMounted(() => {
  window.scrollTo(0, 0)
  initPage()
  void interviewStore.loadCoveragePlan()
  nextTick().then(resizeInputArea)
  window.addEventListener('resize', resizeInputArea)
})

onBeforeUnmount(() => {
  interviewStore.closeStream()
  stopStageCycle()
  window.removeEventListener('resize', resizeInputArea)
  if (reportTipTimer) clearTimeout(reportTipTimer)
})

watch(
  () => interviewStore.showEvaluation,
  (visible, wasVisible) => {
    if (wasVisible && !visible && interviewStore.interviewStatus === 'ended') {
      showReportTip.value = true
      if (reportTipTimer) clearTimeout(reportTipTimer)
      reportTipTimer = setTimeout(() => {
        showReportTip.value = false
      }, 8000)
    }
  },
)

watch(
  () => interviewStore.messages.length,
  () => {
    // 用户正在向上查看历史消息时，新消息不强制拉回底部
    if (initialLoadDone.value && stickToBottom.value) {
      nextTick().then(scrollToBottom)
    }
  },
)

watch(
  () => inputValue.value,
  () => {
    nextTick().then(resizeInputArea)
  },
)
</script>

<template>
  <!-- P-19：h-dvh 避免 iOS Safari 地址栏遮挡底部；布局层已不再渲染 footer，全页只有一层滚动 -->
  <div class="relative flex h-dvh flex-col overflow-hidden bg-slate-50 text-gray-800">
    <div class="pointer-events-none fixed left-0 top-0 -z-10 h-full w-full overflow-hidden">
      <div class="absolute left-[-10%] top-[-10%] h-[40%] w-[40%] rounded-full bg-rose-400 opacity-20 blur-3xl" />
      <div class="absolute right-[-10%] top-[-10%] h-[40%] w-[40%] rounded-full bg-emerald-400 opacity-20 blur-3xl" />
      <div class="absolute bottom-[-20%] left-[20%] h-[40%] w-[40%] rounded-full bg-orange-400 opacity-20 blur-3xl" />
    </div>

    <!-- 顶栏（56px 精简栏）：返回 + 完整标题（最多两行）+ 模式/轮次/状态 + 面试信息 + 结束/评估 -->
    <header
      class="z-10 flex-shrink-0 border-b shadow-raised backdrop-blur-xl transition-colors duration-300"
      :class="isPressureStyle ? 'border-b-slate-200/70 bg-slate-100/85' : 'border-b-white/70 bg-white/85'"
    >
      <div class="mx-auto flex min-h-14 w-full max-w-[1080px] items-center gap-2 px-4 py-1.5 sm:gap-2.5 sm:px-6">
        <button
          type="button"
          class="flex h-10 w-10 flex-shrink-0 items-center justify-center rounded-full border border-gray-200 bg-white text-gray-700 shadow-sm transition-colors hover:bg-orange-50 hover:text-orange-800"
          aria-label="返回面试配置"
          title="返回面试配置"
          @click="backToSetup"
        >
          <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M10 19l-7-7m0 0l7-7m-7 7h18" />
          </svg>
        </button>
        <div class="min-w-0 flex-1">
          <h1 :title="pageTitle" class="line-clamp-2 break-words text-sm font-extrabold leading-snug text-gray-900 sm:text-base">
            {{ pageTitle }}
          </h1>
          <div class="mt-0.5 flex flex-wrap items-center gap-x-1.5 gap-y-1 text-[11px] font-bold leading-none">
            <span class="inline-flex flex-shrink-0 items-center gap-1 rounded-md border px-2 py-0.5" :class="styleBadgeClass">
              <span class="h-1.5 w-1.5 rounded-full" :class="isPressureStyle ? 'bg-red-600' : 'bg-emerald-600'" aria-hidden="true" />
              {{ styleLabel }}
            </span>
            <span class="inline-flex flex-shrink-0 items-center rounded-md border border-sky-200 bg-sky-50 px-2 py-0.5 text-sky-800" data-testid="chat-round">
              {{ roundLabel }}
            </span>
            <span class="inline-flex flex-shrink-0 items-center gap-1 text-gray-700">
              <span v-if="isOngoing" class="relative flex h-2 w-2" aria-hidden="true">
                <span class="absolute inline-flex h-full w-full animate-ping rounded-full bg-emerald-500 opacity-70" />
                <span class="relative inline-flex h-2 w-2 rounded-full bg-emerald-600" />
              </span>
              {{ sessionStateLabel }}
            </span>
          </div>
        </div>
        <button
          type="button"
          class="inline-flex h-10 flex-shrink-0 items-center gap-1 rounded-xl border border-gray-200 bg-white px-2.5 text-xs font-extrabold text-gray-700 shadow-sm transition-colors hover:bg-gray-50"
          aria-label="面试信息"
          aria-haspopup="dialog"
          :aria-expanded="auxOpen"
          @click="auxOpen = true"
        >
          <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 16v-4m0-4h.01M12 21a9 9 0 100-18 9 9 0 000 18z" />
          </svg>
          <span class="hidden sm:inline">面试信息</span>
        </button>
        <button
          v-if="isOngoing || interviewStore.finishing"
          type="button"
          class="inline-flex h-10 flex-shrink-0 items-center whitespace-nowrap rounded-xl border border-rose-200 bg-rose-50 px-3 text-xs font-extrabold text-rose-700 shadow-sm transition-colors hover:bg-rose-100 disabled:cursor-not-allowed disabled:opacity-70 sm:px-4 sm:text-sm"
          :disabled="interviewStore.finishing"
          @click="askEndInterview"
        >
          <span v-if="interviewStore.finishing" class="flex items-center gap-1.5">
            <span class="h-2 w-2 animate-pulse rounded-full bg-rose-600" aria-hidden="true" />
            结束中...
          </span>
          <span v-else>结束面试</span>
        </button>
        <button
          v-if="!isOngoing && !interviewStore.finishing"
          type="button"
          class="h-10 flex-shrink-0 whitespace-nowrap rounded-xl border border-violet-200 bg-violet-50 px-3 text-xs font-extrabold text-violet-700 shadow-sm transition-colors hover:bg-violet-100 disabled:opacity-60 sm:px-4 sm:text-sm"
          :disabled="interviewStore.evaluating"
          @click="interviewStore.fetchEvaluation()"
        >
          {{ interviewStore.evaluating ? '生成中...' : interviewStore.evaluation ? '查看评估' : '生成评估报告' }}
        </button>
      </div>
    </header>

    <main
      ref="chatContainerRef"
      class="relative z-10 mx-auto flex min-h-0 w-full max-w-[1080px] flex-grow flex-col space-y-4 overflow-y-auto p-4 sm:p-6"
      role="log"
      aria-live="polite"
      aria-relevant="additions"
      aria-label="面试对话"
      @scroll.passive="onChatScroll"
    >
      <Transition name="tip">
        <div
          v-if="showReportTip"
          class="flex items-center justify-between rounded-2xl border border-violet-200 bg-violet-50/80 px-5 py-3 backdrop-blur-sm"
        >
          <span class="text-sm font-bold text-violet-700">
            完整报告与对话回放可在 <span class="text-violet-900">面试记录</span> 中查看
          </span>
          <div class="flex items-center gap-2">
            <button
              type="button"
              class="rounded-xl bg-violet-600 px-4 py-1.5 text-xs font-extrabold text-white shadow-sm transition-all hover:bg-violet-700 active:scale-95"
              @click="goToReports"
            >
              立即查看
            </button>
            <button aria-label="关闭报告提示"
              type="button"
              class="flex h-7 w-7 items-center justify-center rounded-full text-violet-400 transition-colors hover:bg-violet-100 hover:text-violet-600"
              @click="dismissTip"
            >
              <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M6 18L18 6M6 6l12 12" />
              </svg>
            </button>
          </div>
        </div>
      </Transition>

      <!-- IM-05：评估后台生成中的常驻提示 + 失败重试入口（不再塞在 header） -->
      <div
        v-if="interviewStore.evaluationPending || (interviewStore.evaluationError && !interviewStore.evaluation)"
        class="flex flex-wrap items-center justify-between gap-3 rounded-2xl border px-5 py-3 backdrop-blur-sm"
        :class="interviewStore.evaluationPending ? 'border-indigo-200 bg-indigo-50/80' : 'border-rose-200 bg-rose-50/80'"
      >
        <span class="flex items-center gap-2 text-sm font-bold" :class="interviewStore.evaluationPending ? 'text-indigo-700' : 'text-rose-700'">
          <span
            v-if="interviewStore.evaluationPending"
            class="h-3.5 w-3.5 animate-spin rounded-full border-2 border-indigo-200 border-t-indigo-500"
          />
          {{ interviewStore.evaluationPending ? '评估正在后台生成，可稍后查看' : interviewStore.evaluationError }}
        </span>
        <div class="flex items-center gap-2">
          <button
            type="button"
            class="rounded-xl px-4 py-1.5 text-xs font-extrabold text-white shadow-sm transition-all active:scale-95"
            :class="interviewStore.evaluationPending ? 'bg-indigo-600 hover:bg-indigo-700' : 'bg-rose-600 hover:bg-rose-700'"
            @click="onRetryEvaluation"
          >
            {{ interviewStore.evaluationPending ? '查看进度' : '重新生成评估' }}
          </button>
          <button
            v-if="!interviewStore.evaluationPending"
            type="button"
            class="rounded-xl border border-gray-300 bg-white px-3 py-1.5 text-xs font-bold text-gray-700 transition hover:bg-gray-50"
            @click="openEvaluationPanel"
          >
            查看弹窗
          </button>
        </div>
      </div>

      <div class="my-2 text-center">
        <span
          class="inline-block rounded-full border border-gray-100 bg-white/85 px-4 py-1.5 text-xs font-bold text-gray-700 shadow-sm backdrop-blur-sm"
        >
          {{ welcomeText }}
        </span>
      </div>

      <!-- T-14：降级提示（预检未完成 → 固定轮次）：常显，不折叠 -->
      <div
        v-if="interviewStore.sessionDegraded"
        role="status"
        class="flex items-start gap-2 rounded-2xl border border-amber-200 bg-amber-50/90 px-4 py-3 text-xs font-bold leading-relaxed text-amber-800"
      >
        <svg class="mt-0.5 h-4 w-4 flex-shrink-0" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 9v2m0 4h.01M5.07 19h13.86a2 2 0 001.74-2.99L13.74 4a2 2 0 00-3.48 0L3.33 16.01A2 2 0 005.07 19z" />
        </svg>
        <span>
          {{ interviewStore.degradedReason || '资料预检未完成，本场按固定轮次进行，评分不参考岗位能力覆盖清单。' }}
        </span>
      </div>

      <div
        v-for="message in interviewStore.messages"
        :key="message.id"
        :data-turn-no="message.turnNo ?? null"
        class="flex w-full items-start"
        :class="[
          message.role === 'USER' ? 'self-end flex-row-reverse' : message.role === 'SYSTEM' ? 'self-center justify-center' : '',
          animatedMessageIds[message.id]
            ? message.role === 'USER'
              ? 'msg-enter-user'
              : 'msg-enter'
            : '',
        ]"
      >
        <div
          v-if="message.role === 'AI'"
          class="mt-1 flex h-10 w-10 flex-shrink-0 items-center justify-center rounded-2xl bg-gradient-to-br from-rose-600 to-orange-700 text-white shadow-[0_4px_10px_rgba(190,18,60,0.22)]"
        >
          <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
            <path
              stroke-linecap="round"
              stroke-linejoin="round"
              stroke-width="2"
              d="M9.75 17L9 20l-1 1h8l-1-1-.75-3M3 13h18M5 17h14a2 2 0 002-2V5a2 2 0 00-2-2H5a2 2 0 00-2 2v10a2 2 0 002 2z"
            />
          </svg>
        </div>
        <div
          v-else-if="message.role === 'USER'"
          class="mt-1 flex h-10 w-10 flex-shrink-0 items-center justify-center rounded-2xl border-2 border-gray-200 bg-white font-extrabold text-gray-700 shadow-sm"
        >
          {{ authStore.avatarText }}
        </div>

        <div
          class="min-w-0 px-6 py-4 [overflow-wrap:anywhere]"
          :class="[
            message.role === 'USER'
              ? 'mr-4 max-w-[min(85%,760px)] rounded-3xl rounded-tr-none bg-gradient-to-br from-rose-600 to-orange-700 text-white shadow-[0_8px_20px_rgba(190,18,60,0.22)]'
              : message.role === 'SYSTEM'
                ? 'max-w-full rounded-2xl border border-slate-200 bg-slate-100/90 px-4 py-2 text-center text-xs font-semibold text-slate-700'
                : 'ml-4 max-w-[min(100%,900px)] rounded-3xl rounded-tl-none border border-gray-100 bg-white/90 text-gray-800 shadow-raised backdrop-blur-md',
            message.role === 'AI' && !message.typing && !message.reviewPending && (message.kind === 'ASSISTANT' || message.reviewType)
              ? reviewBorderClass(message.reviewType)
              : '',
          ]"
        >
          <div
            v-if="message.role === 'AI' && !message.typing && !message.reviewPending && (message.kind === 'ASSISTANT' || message.reviewType) && !hasReview(message)"
            class="-mx-6 -mt-4 mb-3 rounded-t-3xl rounded-tl-none px-6 py-2 text-xs font-extrabold"
            :class="reviewBadgeClass(message.reviewType)"
          >
            {{ reviewLabel(message.reviewType) }}
          </div>
          <div
            v-if="!(message.typing && !message.content)"
            class="text-sm font-medium leading-relaxed sm:text-base"
            :class="[
              message.role === 'AI' && message.typing ? 'typing-cursor' : '',
              message.role === 'SYSTEM' ? 'text-xs sm:text-xs' : '',
              message.role === 'AI' && message.contentFormat === 'MARKDOWN' ? 'markdown-content' : 'whitespace-pre-wrap',
            ]"
            v-html="message.role === 'AI' && message.kind === 'ASSISTANT' ? questionHtml(message) : renderMessageContent(message)"
          />
          <!-- FR-08：点评默认收起，标题带评级；展开状态按消息独立记忆 -->
          <div
            v-if="message.role === 'AI' && !message.typing && message.kind === 'ASSISTANT' && hasReview(message)"
            class="mt-3 border-t border-gray-100 pt-2"
          >
            <button
              type="button"
              class="flex w-full items-center justify-between gap-2 rounded-lg px-1 py-1 text-left transition-colors hover:bg-gray-50"
              @click="toggleReview(message.id)"
            >
              <span class="flex items-center gap-2 text-xs font-extrabold text-gray-600">
                <svg
                  class="h-3.5 w-3.5 text-gray-600 transition-transform"
                  :class="isReviewExpanded(message.id) ? 'rotate-90' : ''"
                  fill="none"
                  stroke="currentColor"
                  viewBox="0 0 24 24"
                >
                  <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M9 5l7 7-7 7" />
                </svg>
                本轮点评
                <span
                  v-if="!message.reviewPending"
                  class="rounded px-1.5 py-0.5 text-xs font-bold"
                  :class="reviewBadgeClass(message.reviewType)"
                >
                  {{ reviewLabel(message.reviewType) }}
                </span>
              </span>
              <span class="text-xs font-bold text-gray-600">
                {{ isReviewExpanded(message.id) ? '收起' : '展开' }}
              </span>
            </button>
            <div
              v-if="isReviewExpanded(message.id)"
              class="markdown-content mt-2 rounded-xl border border-gray-100 bg-gray-50/70 px-3 py-2 text-sm font-medium leading-relaxed text-gray-600"
              v-html="reviewHtml(message)"
            />
          </div>
          <div v-if="message.role === 'AI' && message.typing && !message.content" class="flex items-center gap-2 py-1">
            <span class="text-sm font-bold text-gray-600">{{ currentStageHint || '思考中...' }}</span>
            <span class="flex gap-1">
              <span class="h-1.5 w-1.5 animate-bounce rounded-full bg-rose-500 [animation-delay:0ms]" />
              <span class="h-1.5 w-1.5 animate-bounce rounded-full bg-rose-500 [animation-delay:150ms]" />
              <span class="h-1.5 w-1.5 animate-bounce rounded-full bg-rose-500 [animation-delay:300ms]" />
            </span>
          </div>
          <button
            v-if="message.errorRetryable"
            type="button"
            class="mt-2 inline-flex items-center gap-1 rounded-lg border border-orange-300 bg-orange-50 px-3 py-1.5 text-xs font-extrabold text-orange-800 shadow-sm transition-colors hover:bg-orange-100 active:scale-95"
            @click="interviewStore.retryFailedMessage(message.id)"
          >
            <svg class="h-3.5 w-3.5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M4 4v5h.582m15.356 2A8.001 8.001 0 004.582 9m0 0H9m11 11v-5h-.581m0 0a8.003 8.003 0 01-15.357-2m15.357 2H15" />
            </svg>
            点击重试
          </button>
        </div>
      </div>

      <div v-if="showStandaloneTyping" class="flex w-full items-start">
        <div
          class="mt-1 flex h-10 w-10 flex-shrink-0 items-center justify-center rounded-2xl bg-gradient-to-br from-rose-600 to-orange-700 text-white shadow-[0_4px_10px_rgba(190,18,60,0.22)]"
        >
          <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
            <path
              stroke-linecap="round"
              stroke-linejoin="round"
              stroke-width="2"
              d="M9.75 17L9 20l-1 1h8l-1-1-.75-3M3 13h18M5 17h14a2 2 0 002-2V5a2 2 0 00-2-2H5a2 2 0 00-2 2v10a2 2 0 002 2z"
            />
          </svg>
        </div>
        <div
          class="ml-4 flex items-center gap-2 rounded-3xl rounded-tl-none border border-gray-100 bg-white/90 px-6 py-4 text-gray-700 shadow-raised backdrop-blur-md"
        >
          <span class="text-sm font-bold text-gray-600">{{ currentStageHint || '思考中...' }}</span>
          <span class="flex gap-1">
            <span class="h-1.5 w-1.5 animate-bounce rounded-full bg-rose-500 [animation-delay:0ms]" />
            <span class="h-1.5 w-1.5 animate-bounce rounded-full bg-rose-500 [animation-delay:150ms]" />
            <span class="h-1.5 w-1.5 animate-bounce rounded-full bg-rose-500 [animation-delay:300ms]" />
          </span>
        </div>
      </div>

      <div class="h-4" />
    </main>

    <footer
      class="z-10 flex-shrink-0 border-t border-white/70 bg-white/85 pt-4 pb-[max(1rem,env(safe-area-inset-bottom))] shadow-raised backdrop-blur-xl"
    >
      <div class="mx-auto w-full max-w-[1080px] px-4 sm:px-6">
        <!-- T-09：建议作答时长（用时不参与评分） -->
        <div v-if="isOngoing" class="mb-2 flex flex-wrap items-center justify-between gap-2 px-1">
          <span
            class="inline-flex items-center gap-1.5 rounded-full border px-3 py-1 text-xs font-bold"
            :class="timerOvertime ? 'border-amber-300 bg-amber-50 text-amber-800' : 'border-gray-200 bg-white text-gray-700'"
          >
            <svg class="h-3.5 w-3.5 flex-shrink-0" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 8v4l3 2m-3 8a9 9 0 110-18 9 9 0 010 18z" />
            </svg>
            建议 {{ suggestedText }}内作答 · 已用 {{ answerTimer.elapsedText }}
            <span class="font-semibold text-gray-600">（用时不参与评分）</span>
          </span>

          <!-- T-10：训练动作，仅训练模式渲染；次数由服务端返回 -->
          <div v-if="trainingAvailable" class="flex items-center gap-2">
            <button
              type="button"
              class="inline-flex items-center gap-1.5 rounded-full border border-emerald-300 bg-emerald-50 px-3 py-1.5 text-xs font-extrabold text-emerald-800 transition hover:bg-emerald-100 disabled:cursor-not-allowed disabled:opacity-50"
              :disabled="interviewStore.hintRemaining <= 0 || !!trainingPending || interviewStore.connecting"
              @click="onTrainingAction('HINT')"
            >
              {{ trainingPending === 'HINT' ? '生成中...' : '给点提示' }}
              <span class="rounded bg-white/80 px-1.5 py-0.5 text-xs text-emerald-800">
                {{ interviewStore.hintRemaining }}
              </span>
            </button>
            <button
              type="button"
              class="inline-flex items-center gap-1.5 rounded-full border border-sky-300 bg-sky-50 px-3 py-1.5 text-xs font-extrabold text-sky-800 transition hover:bg-sky-100 disabled:cursor-not-allowed disabled:opacity-50"
              :disabled="interviewStore.rephraseRemaining <= 0 || !!trainingPending || interviewStore.connecting"
              @click="onTrainingAction('REPHRASE')"
            >
              {{ trainingPending === 'REPHRASE' ? '生成中...' : '换个角度问' }}
              <span class="rounded bg-white/80 px-1.5 py-0.5 text-xs text-sky-800">
                {{ interviewStore.rephraseRemaining }}
              </span>
            </button>
          </div>
        </div>

        <!-- 超时的轻提示：每题只出现一次，不打断输入 -->
        <div
          v-if="timerOvertime && isOngoing"
          class="mb-2 flex items-center justify-between gap-2 rounded-xl border border-amber-200 bg-amber-50/90 px-3 py-2 text-xs font-bold text-amber-800"
        >
          <span>本题已超过建议时长，可以先把结论说清楚，再补一两个关键细节。</span>
          <button type="button" class="flex-shrink-0 rounded-lg px-2 py-1 font-extrabold text-amber-800 underline underline-offset-2" @click="timerOvertime = false">知道了</button>
        </div>

        <!-- T-13：反问环节 -->
        <div
          v-if="reverseQaPhase"
          class="rounded-3xl border-2 border-white bg-white/90 p-4 shadow-raised sm:p-5"
        >
          <div class="mb-3 flex items-center justify-between gap-3">
            <div>
              <p class="text-sm font-extrabold text-gray-900">轮到你反问了</p>
              <p class="mt-0.5 text-xs font-medium leading-relaxed text-gray-600">
                挑一个想问面试官的问题，或自己写一个；也可以直接跳过进入评估。
              </p>
            </div>
            <button
              type="button"
              class="flex-shrink-0 rounded-xl border border-gray-300 bg-white px-3 py-1.5 text-xs font-extrabold text-gray-700 transition hover:bg-gray-50 disabled:cursor-not-allowed disabled:opacity-60"
              :disabled="reverseSubmitting"
              @click="skipReverseQuestion"
            >
              跳过反问
            </button>
          </div>

          <div v-if="reverseSuggestions.length" class="mb-3 flex flex-wrap gap-2">
            <button
              v-for="(item, index) in reverseSuggestions"
              :key="index"
              type="button"
              class="rounded-2xl border border-sky-200 bg-sky-50 px-3 py-2 text-left text-xs font-bold text-sky-800 transition hover:bg-sky-100 disabled:cursor-not-allowed disabled:opacity-60"
              :disabled="reverseSubmitting"
              @click="useSuggestion(item)"
            >
              {{ item }}
            </button>
          </div>

          <textarea
            v-model="reverseQuestionInput"
            rows="3"
            maxlength="1000"
            class="w-full resize-none rounded-2xl border border-gray-200 bg-white p-3 text-sm font-medium leading-relaxed text-gray-800 placeholder:text-gray-500 focus:border-sky-300 focus:outline-none focus:ring-2 focus:ring-sky-100"
            placeholder="例如：这个岗位半年后会被用什么标准衡量做得好不好？"
          />
          <div class="mt-3 flex justify-end">
            <button
              type="button"
              class="inline-flex items-center gap-2 rounded-2xl bg-gradient-to-r from-sky-700 to-indigo-700 px-6 py-2.5 text-sm font-extrabold text-white shadow-[0_6px_16px_rgba(3,105,161,0.28)] transition active:scale-95 disabled:cursor-not-allowed disabled:opacity-60"
              :disabled="reverseSubmitting"
              @click="submitReverseQuestion"
            >
              {{ reverseSubmitting ? '提交中...' : '提交反问' }}
            </button>
          </div>
        </div>

        <div
          v-else
          class="flex items-end overflow-hidden rounded-3xl border-2 border-white bg-white/60 shadow-sm transition-all duration-200 focus-within:border-orange-300 focus-within:bg-white focus-within:shadow-raised"
        >
          <textarea
            ref="inputTextareaRef"
            v-model="inputValue"
            rows="1"
            class="input-grow w-full resize-none overflow-y-auto bg-transparent px-5 py-3.5 text-base font-medium leading-relaxed text-gray-800 placeholder:text-gray-500 focus:outline-none disabled:cursor-not-allowed disabled:bg-gray-50 disabled:text-gray-600"
            :style="{ height: `${inputHeight}px` }"
            :placeholder="isOngoing ? '输入您的回答...' : '面试已结束，无法继续发送'"
            aria-label="输入您的回答"
            :disabled="!isOngoing || interviewStore.finishing"
            @keydown="onKeydown"
            @input="resizeInputArea"
            @focus="onInputFocus"
            @blur="onInputBlur"
            @compositionstart="onCompositionStart"
            @compositionend="onCompositionEnd"
          />
          <div class="p-1.5 pr-2.5">
            <button aria-label="发送回答"
              type="button"
              class="group flex h-11 w-11 items-center justify-center rounded-2xl bg-gradient-to-r from-rose-600 to-orange-700 text-white shadow-[0_4px_15px_rgba(190,18,60,0.3)] transition-all active:scale-95 hover:from-rose-700 hover:to-orange-800 disabled:cursor-not-allowed disabled:opacity-60 disabled:shadow-none"
              :disabled="!isOngoing || !inputValue.trim() || interviewStore.connecting || interviewStore.finishing"
              @click="onSend"
            >
              <svg
                class="h-5 w-5 transition-transform group-hover:-translate-y-0.5 group-hover:translate-x-0.5"
                fill="none"
                stroke="currentColor"
                viewBox="0 0 24 24"
              >
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M22 2L11 13" />
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M22 2l-7 20-4-9-9-4 20-7z" />
              </svg>
            </button>
          </div>
        </div>
        <div class="mt-3 flex items-center justify-center">
          <!-- P-20：结束面试已移到 header，footer 只保留快捷键提示，避免移动端误触 -->
          <div class="flex items-center gap-4 text-center">
            <span class="flex items-center gap-1 text-xs font-bold text-gray-600">
              <kbd class="rounded-lg border border-gray-200 bg-white px-2 py-0.5 text-gray-700 shadow-sm">Enter</kbd> 发送
            </span>
            <span class="flex items-center gap-1 text-xs font-bold text-gray-600">
              <kbd class="rounded-lg border border-gray-200 bg-white px-2 py-0.5 text-gray-700 shadow-sm">Shift</kbd> +
              <kbd class="rounded-lg border border-gray-200 bg-white px-2 py-0.5 text-gray-700 shadow-sm">Enter</kbd> 换行
            </span>
          </div>
        </div>
      </div>
    </footer>

    <!-- 面试信息抽屉：阶段进度 / 轮次计划 / 覆盖清单渐进查看，不干扰作答 -->
    <AppModal
      :open="auxOpen"
      side="right"
      aria-label="面试信息"
      panel-class="flex h-full w-[88vw] max-w-sm flex-col bg-white shadow-overlay-lg"
      @close="auxOpen = false"
    >
      <div class="flex items-start justify-between gap-3 border-b border-gray-100 px-5 py-4">
        <div>
          <h2 class="text-base font-extrabold text-gray-900">面试信息</h2>
          <p class="mt-0.5 text-xs font-semibold text-gray-600">{{ roundLabel }} · {{ sessionStateLabel }}</p>
        </div>
        <button
          type="button"
          class="flex h-9 w-9 items-center justify-center rounded-xl text-gray-600 transition-colors hover:bg-gray-100"
          aria-label="关闭面试信息"
          @click="auxOpen = false"
        >
          <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M6 18L18 6M6 6l12 12" />
          </svg>
        </button>
      </div>
      <div class="flex-1 space-y-3 overflow-y-auto px-5 py-4">
        <!-- IM-07：综合与算法模式共用阶段进度条 -->
        <div
          v-if="stageSteps.length"
          class="rounded-2xl border p-4"
          :class="isAlgorithmMode ? 'border-violet-200 bg-violet-50/70' : 'border-sky-200 bg-sky-50/70'"
        >
          <p class="mb-3 text-xs font-extrabold" :class="isAlgorithmMode ? 'text-violet-800' : 'text-sky-800'">
            {{ stageProgressTitle }}
          </p>
          <div class="grid grid-cols-2 gap-2">
            <div
              v-for="(step, index) in stageSteps"
              :key="step"
              class="rounded-xl border px-2 py-2 text-center text-xs font-bold"
              :class="
                index + 1 <= currentStageIndex
                  ? isAlgorithmMode
                    ? 'border-violet-300 bg-violet-100 text-violet-800'
                    : 'border-sky-300 bg-sky-100 text-sky-800'
                  : isAlgorithmMode
                    ? 'border-violet-100 bg-white text-violet-700'
                    : 'border-sky-100 bg-white text-sky-700'
              "
            >
              {{ step }}
            </div>
          </div>
          <p v-if="!isAlgorithmMode && interviewStore.stageFlow" class="mt-2 text-xs font-bold text-sky-800">
            预计 {{ interviewStore.stageFlow.minMinutes }}-{{ interviewStore.stageFlow.maxMinutes }} 分钟，当前第
            {{ Math.min(answeredTurns + 1, interviewStore.stageFlow.expectedTurns) }} /
            {{ interviewStore.stageFlow.expectedTurns }} 轮
          </p>
        </div>

        <!-- T-12：考纲驱动的轮次计划与本轮考察目标 -->
        <div v-if="coverageText" class="rounded-2xl border border-teal-200 bg-teal-50/70 px-4 py-3">
          <p class="text-xs font-extrabold text-teal-800">{{ coverageText }}</p>
          <p v-if="currentGoal" class="mt-1 text-xs font-bold text-teal-800">
            本轮：{{ currentGoal.ability || '综合追问' }} · {{ currentGoal.angleLabel }}
          </p>
        </div>

        <!-- IM-08：岗位能力覆盖清单，进入会话后可按需查看本场应覆盖的能力 -->
        <div
          v-if="interviewStore.coveragePlan.length || interviewStore.coverageStatus === 'PENDING'"
          class="rounded-2xl border border-teal-200 bg-teal-50/70 p-4"
        >
          <button
            type="button"
            class="flex w-full items-center justify-between gap-2 text-left"
            :aria-expanded="coverageExpanded"
            aria-controls="chat-coverage-panel"
            @click="coverageExpanded = !coverageExpanded"
          >
            <span class="text-xs font-extrabold text-teal-800">
              本场应覆盖的岗位能力（{{ interviewStore.coveragePlan.length }}）
            </span>
            <span class="text-xs font-bold text-teal-700">
              {{ interviewStore.coverageStatus === 'PENDING' ? '生成中...' : coverageExpanded ? '收起' : '展开' }}
            </span>
          </button>
          <div v-if="coverageExpanded" id="chat-coverage-panel" class="mt-3 space-y-2">
            <div
              v-for="(item, index) in interviewStore.coveragePlan"
              :key="index"
              class="rounded-xl bg-white px-3 py-2"
            >
              <p class="text-xs font-extrabold text-gray-800">{{ item.ability }}</p>
              <p v-if="item.expectedEvidence" class="mt-0.5 text-xs leading-relaxed text-gray-600">
                {{ item.expectedEvidence }}
              </p>
              <p v-else class="mt-0.5 text-xs font-bold text-amber-800">简历中没有找到对应证据，建议提前补准备</p>
            </div>
            <p v-if="!interviewStore.coveragePlan.length" class="text-xs font-semibold text-gray-600">
              能力覆盖清单生成中，稍候可再次打开查看。
            </p>
          </div>
        </div>

        <p v-if="!hasAuxInfo" class="rounded-2xl bg-gray-50 px-4 py-3 text-xs font-semibold leading-relaxed text-gray-600">
          本场暂无阶段进度或能力覆盖信息，不影响作答与评分。
        </p>
      </div>
    </AppModal>

    <!-- IM-03：上下文不完整拦截（必须显式补录或新建，不静默放行） -->
    <AppModal
      :open="contextModalVisible"
      aria-label="补充会话上下文"
      panel-class="max-w-lg overflow-hidden rounded-3xl border border-white/40 bg-white shadow-overlay-lg"
      @close="contextModalVisible = false"
    >
            <div class="flex items-start gap-3 border-b border-amber-100 bg-amber-50/70 px-6 py-5">
              <span class="mt-0.5 flex h-9 w-9 flex-shrink-0 items-center justify-center rounded-xl bg-amber-100 text-amber-600">
                <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                  <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 9v2m0 4h.01M5.07 19h13.86a2 2 0 001.74-2.99L13.74 4a2 2 0 00-3.48 0L3.33 16.01A2 2 0 005.07 19z" />
                </svg>
              </span>
              <div>
                <h3 class="text-base font-extrabold text-amber-800">会话上下文不完整</h3>
                <p class="mt-1 text-sm leading-relaxed text-amber-700">
                  本次会话的简历与岗位信息已超过存储期限，继续作答会让 AI 失去你的项目背景。
                  补充资料后可无缝继续，也可以新建一场面试。
                </p>
              </div>
            </div>
            <div class="space-y-4 px-6 py-5">
              <div>
                <label class="mb-1.5 block text-xs font-extrabold text-gray-600">简历内容（可粘贴或填要点）</label>
                <textarea
                  v-model="contextResumeText"
                  rows="4"
                  class="w-full rounded-xl border border-gray-200 bg-gray-50 p-3 text-sm leading-relaxed focus:border-amber-300 focus:bg-white focus:outline-none focus:ring-2 focus:ring-amber-100"
                  placeholder="例如：3 年 Java 后端，主导过订单中心重构，QPS 提升 3 倍..."
                />
              </div>
              <div>
                <label class="mb-1.5 block text-xs font-extrabold text-gray-600">岗位 JD</label>
                <textarea
                  v-model="contextJdText"
                  rows="3"
                  class="w-full rounded-xl border border-gray-200 bg-gray-50 p-3 text-sm leading-relaxed focus:border-amber-300 focus:bg-white focus:outline-none focus:ring-2 focus:ring-amber-100"
                  placeholder="粘贴目标岗位的 JD，可留空"
                />
              </div>
            </div>
            <div class="flex flex-col gap-2 border-t border-gray-100 px-6 py-4 sm:flex-row-reverse">
              <button
                type="button"
                class="w-full rounded-xl bg-orange-700 py-2.5 text-sm font-extrabold text-white shadow-md transition hover:bg-orange-800 disabled:cursor-not-allowed disabled:opacity-60 sm:w-auto sm:px-6"
                :disabled="contextSaving"
                @click="submitSessionContext"
              >
                {{ contextSaving ? '保存中...' : '保存并继续作答' }}
              </button>
              <button
                type="button"
                class="w-full rounded-xl border border-gray-300 bg-white py-2.5 text-sm font-bold text-gray-700 transition hover:bg-gray-50 sm:w-auto sm:px-6"
                @click="goCreateNewInterview"
              >
                新建面试
              </button>
            </div>
    </AppModal>

    <!-- P-20：结束面试二次确认 -->
    <ConfirmModal
      :open="endConfirmOpen"
      title="结束本场面试"
      message="结束后将进入评估，无法继续作答，也无法撤销。确定现在结束吗？"
      confirm-text="结束并评估"
      cancel-text="继续作答"
      @confirm="confirmEndInterview"
      @cancel="endConfirmOpen = false"
    />

    <InterviewResultModal
      :visible="interviewStore.showEvaluation"
      :evaluation="interviewStore.evaluation"
      :session-id="interviewStore.sessionId"
      :prescription-enabled="interviewStore.featureFlags?.prescriptionReport === true"
      :pending="interviewStore.evaluationPending"
      :error="interviewStore.evaluationError"
      @close="interviewStore.showEvaluation = false"
      @retry="onRetryEvaluation"
      @jump-to-turn="jumpToTurn"
    />
  </div>
</template>

<style scoped>
.input-grow {
  transition: height 0.2s ease;
}

.input-grow.input-measuring {
  transition: none !important;
}

.typing-cursor::after {
  content: '|';
  animation: blink 1s step-end infinite;
  color: #6366f1;
}

.msg-enter {
  animation: msgEnter 0.4s cubic-bezier(0.175, 0.885, 0.32, 1.275) forwards;
  opacity: 0;
}

.msg-enter-user {
  animation: msgEnterUser 0.4s cubic-bezier(0.175, 0.885, 0.32, 1.275) forwards;
  opacity: 0;
}

/* F-04：`.markdown-content` 的排版已收敛到 styles/index.css，这里不再重复定义 */

@keyframes blink {
  50% {
    opacity: 0;
  }
}

@keyframes msgEnter {
  from {
    opacity: 0;
    transform: translateY(10px) scale(0.95);
    transform-origin: top left;
  }

  to {
    opacity: 1;
    transform: translateY(0) scale(1);
  }
}

@keyframes msgEnterUser {
  from {
    opacity: 0;
    transform: translateY(10px) scale(0.95);
    transform-origin: top right;
  }

  to {
    opacity: 1;
    transform: translateY(0) scale(1);
  }
}

.tip-enter-active {
  transition: all 0.35s cubic-bezier(0.175, 0.885, 0.32, 1.275);
}

.tip-leave-active {
  transition: all 0.2s ease-in;
}

.tip-enter-from {
  opacity: 0;
  transform: translateY(-12px) scale(0.95);
}

.tip-leave-to {
  opacity: 0;
  transform: translateY(-8px);
}
</style>
