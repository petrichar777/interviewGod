import { ref, shallowRef } from 'vue'
import { defineStore } from 'pinia'
import {
  createInterviewSession,
  type CreateInterviewSessionRequest,
  finishInterviewSession,
  type InterviewAlgoFlow,
  type InterviewSimulationMode,
  type InterviewStageFlow,
  type InterviewMessage,
  getInterviewSessionInfo,
  type InterviewSessionInfoResponse,
  type InterviewSessionMessage,
  type InterviewFeatureFlags,
  type InterviewPrecheck,
  type InterviewTurnPlan,
  type InterviewReverseQa,
  type InterviewPrecheckAnswer,
  submitInterviewPrecheck,
  getInterviewPrecheck,
  getInterviewReverseQa,
  submitInterviewReverseQa,
  listInterviewMessages,
  getMessageReviewType,
  updateInterviewSessionContext,
  streamSubmitAnswer,
  type StreamDoneEvent,
  evaluateInterview,
  type EvaluateResult,
  getCoveragePlan,
  type CoveragePlanItem,
  runInterviewAction,
  type InterviewActionType,
} from '@/api/modules/interview'
import type { ApiError } from '@/api/client'
import { showWarningToast } from '@/utils/toast'
import { track } from '@/utils/track'
import { stripInterviewMeta } from '@/utils/markdown'

function createMessage(role: InterviewMessage['role'], content: string): InterviewMessage {
  return {
    id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
    role,
    content,
    createdAt: new Date().toISOString(),
  }
}

export const useInterviewStore = defineStore('interview', () => {
  const sessionId = ref('')
  const messages = ref<InterviewMessage[]>([])
  const connecting = ref(false)
  const finishing = ref(false)
  const interviewTitle = ref('')
  const interviewMode = ref<'comprehensive' | 'algorithm'>('comprehensive')
  const interviewStyle = ref<'GUIDED' | 'PRESSURE'>('GUIDED')
  const interviewStatus = ref<'ongoing' | 'ended'>('ongoing')
  const welcomeText = ref('')
  const algoFlow = ref<InterviewAlgoFlow | null>(null)
  // 阶段进度与时长预期（IM-07）：综合模式也有阶段条，不再只有算法模式可见
  const stageFlow = ref<InterviewStageFlow | null>(null)
  const currentTurnNo = ref(1)
  const evaluation = ref<EvaluateResult | null>(null)
  const showEvaluation = ref(false)
  const evaluating = ref(false)
  const evaluationError = ref<string | null>(null)
  // 评估仍在后台生成（IM-05）：用于常驻提示，而非当作失败处理
  const evaluationPending = ref(false)
  // 会话上下文不完整（IM-03）：简历/JD 无法从库中恢复
  const contextIncomplete = ref(false)
  // 岗位能力覆盖清单（IM-08）：进入会话后异步生成，可能短暂处于 PENDING
  const coveragePlan = ref<CoveragePlanItem[]>([])
  const coverageStatus = ref<'PENDING' | 'READY' | 'EMPTY' | null>(null)
  // 训练双模（T-06）：FULL_SIM 全真 / TRAINING 训练，刷新后以服务端为准
  const simulationMode = ref<InterviewSimulationMode>('FULL_SIM')
  // 本场生效的功能位（T-03）
  const featureFlags = ref<InterviewFeatureFlags | null>(null)
  // 训练动作剩余次数（T-10）；全真模式恒为 0，按钮不渲染
  const hintRemaining = ref(0)
  const rephraseRemaining = ref(0)
  // 资料预检（T-11）：创建后进入预检阶段，完成或跳过后才生成开场首问
  const precheck = ref<InterviewPrecheck | null>(null)
  // 会话阶段（T-02/T-11）：PRECHECK 表示还要先走预检页
  const interviewPhase = ref<string | null>(null)
  // 轮次计划（T-12）：考纲驱动的计划轮次与覆盖进度
  const turnPlan = ref<InterviewTurnPlan | null>(null)
  // 反问环节（T-13）：建议卡片与提交状态
  const reverseQa = ref<InterviewReverseQa | null>(null)
  // 降级状态（T-14）：预检未完成或功能位未放开 → 固定轮次
  const sessionDegraded = ref(false)
  const degradedReason = ref<string | null>(null)

  /**
   * 阶段迁移的唯一写入口（T-18）。
   *
   * <p>前端是 phase 变化的观测点：创建、详情回放、SSE done、反问收尾都走这里，
   * 埋点只带 from/to 与来源，禁止带任何答案或点评正文。</p>
   */
  function patchPhase(
    next: string | null | undefined,
    source: 'create' | 'detail' | 'stream' | 'reverse-qa',
  ) {
    if (!next || interviewPhase.value === next) {
      return
    }
    const from = interviewPhase.value ?? 'INIT'
    interviewPhase.value = next
    track('interview_phase_changed', {
      sessionKey: sessionId.value,
      props: { from, to: next, source, turnNo: currentTurnNo.value },
    })
  }

  function mapInterviewMode(mode?: string): 'comprehensive' | 'algorithm' {
    return mode === 'ALGORITHM' ? 'algorithm' : 'comprehensive'
  }

  function mapInterviewStatus(status?: string): 'ongoing' | 'ended' {
    return status === 'FINISHED' ? 'ended' : 'ongoing'
  }

  function normalizeMessageRole(role?: string): InterviewMessage['role'] {
    if (role?.toLowerCase() === 'user') {
      return 'USER'
    }
    if (role?.toLowerCase() === 'system') {
      return 'SYSTEM'
    }
    return 'AI'
  }

  function applySessionInfo(data: InterviewSessionInfoResponse) {
    const mode = mapInterviewMode(data.mode)
    interviewMode.value = mode
    interviewStyle.value = data.style
    interviewTitle.value = data.title || (mode === 'algorithm' ? '算法工程师实习生' : '未命名面试')
    interviewStatus.value = mapInterviewStatus(data.status)
    welcomeText.value = data.welcomeText || ''
    algoFlow.value = data.algoFlow
    stageFlow.value = data.stageFlow ?? null
    contextIncomplete.value = data.contextIncomplete === true
    simulationMode.value = data.simulationMode === 'TRAINING' ? 'TRAINING' : 'FULL_SIM'
    featureFlags.value = data.featureFlags ?? null
    hintRemaining.value = data.hintRemaining ?? 0
    rephraseRemaining.value = data.rephraseRemaining ?? 0
    patchPhase(data.interviewPhase, 'detail')
    turnPlan.value = data.turnPlan ?? null
    sessionDegraded.value = data.degraded === true
    degradedReason.value = data.degradedReason ?? null
    precheck.value = data.precheck ?? null
  }

  function mapServerMessage(message: InterviewSessionMessage): InterviewMessage {
    return {
      id: String(message.id),
      role: normalizeMessageRole(message.role),
      content: stripInterviewMeta(message.content),
      createdAt: message.createdAt,
      kind: message.kind,
      contentFormat: message.contentFormat,
      turnNo: message.turnNo,
      typing: message.typing,
      reviewTitle: message.reviewTitle ?? null,
      reviewType: message.reviewType ?? null,
      reviewContent: message.reviewContent == null ? null : stripInterviewMeta(message.reviewContent),
      degraded: message.degraded === true,
      reviewPending: false,
    }
  }

  // ── 逐轮标签增量刷新 ──
  // 流式输出结束后标签由后端异步判定，前端短暂轮询该消息的标签接口，
  // 判定不出来就保持 null（显示「本轮未评定」），绝不回退为「回答一般」。
  const REVIEW_POLL_MAX_ATTEMPTS = 6
  const REVIEW_POLL_INTERVAL_MS = 1500

  async function refreshReviewType(targetMessageId: string) {
    const mark = (patch: Partial<InterviewMessage>) => {
      const idx = messages.value.findIndex((m) => m.id === targetMessageId)
      if (idx >= 0) {
        messages.value[idx] = { ...messages.value[idx], ...patch }
      }
      return idx >= 0
    }
    for (let attempt = 0; attempt < REVIEW_POLL_MAX_ATTEMPTS; attempt += 1) {
      if (!sessionId.value) return
      await new Promise((resolve) => setTimeout(resolve, REVIEW_POLL_INTERVAL_MS))
      try {
        const data = await getMessageReviewType(sessionId.value, targetMessageId)
        if (data.reviewType) {
          mark({ reviewType: data.reviewType, reviewPending: false })
          return
        }
        if (!data.pending) {
          mark({ reviewType: null, reviewPending: false })
          return
        }
      } catch {
        // 单次查询失败不中断，继续短轮询
      }
    }
    mark({ reviewType: null, reviewPending: false })
  }


  function deriveCurrentTurnNoFromMessages(list: InterviewMessage[]) {
    const turnCandidates = list
      .map((item) => item.turnNo)
      .filter((turnNo): turnNo is number => typeof turnNo === 'number' && turnNo >= 1)
    if (turnCandidates.length === 0) {
      currentTurnNo.value = 1
      return
    }
    currentTurnNo.value = Math.max(...turnCandidates)
  }

  function getLastMessageId() {
    const idCandidates = messages.value
      .map((item) => Number(item.id))
      .filter((item) => Number.isFinite(item) && item > 0)
    if (!idCandidates.length) {
      return 0
    }
    return Math.max(...idCandidates)
  }

  const currentAbortController = shallowRef<AbortController | null>(null)

  function closeStream() {
    if (currentAbortController.value) {
      currentAbortController.value.abort()
      currentAbortController.value = null
    }
    connecting.value = false
    // 中止后不残留「思考中」占位
    let changed = false
    const cleaned = messages.value.map((message) => {
      if (!message.typing) {
        return message
      }
      changed = true
      return {
        ...message,
        typing: false,
        content: message.content || '生成已停止',
        errorRetryable: message.role === 'AI',
      }
    })
    if (changed) {
      messages.value = cleaned
    }
  }

  async function initSession(payload: CreateInterviewSessionRequest) {
    const data = await createInterviewSession(payload)
    sessionId.value = String(data.sessionId)
    interviewMode.value = mapInterviewMode(data.mode)
    interviewStyle.value = payload.style
    interviewTitle.value = data.title || (interviewMode.value === 'algorithm' ? '算法工程师实习生' : '未命名面试')
    interviewStatus.value = mapInterviewStatus(data.status)
    welcomeText.value = data.welcomeText || ''
    if (data.quotaExhausted) {
      showWarningToast('今日面试次数已用完，本次面试为超额使用，请明日再使用', '额度用尽')
    }
    algoFlow.value = data.algoFlow
    stageFlow.value = data.stageFlow ?? null
    // 以服务端回写的模式为准：开关未放开时后端会把 TRAINING 回落成 FULL_SIM
    simulationMode.value = data.simulationMode === 'TRAINING' ? 'TRAINING' : 'FULL_SIM'
    featureFlags.value = data.featureFlags ?? null
    hintRemaining.value = data.hintRemaining ?? 0
    rephraseRemaining.value = data.rephraseRemaining ?? 0
    patchPhase(data.interviewPhase, 'create')
    track('interview_session_created', { sessionKey: sessionId.value, props: { mode: data.mode } })
    // T-11：创建后进入预检阶段，开场首问要等预检提交后才下发
    precheck.value = data.precheck ?? null
    messages.value = data.firstMessage
      ? [
          {
            id: String(data.firstMessage.messageId),
            role: normalizeMessageRole(data.firstMessage.role),
            content: data.firstMessage.content,
            createdAt: data.firstMessage.createdAt,
            kind: data.firstMessage.kind,
            turnNo: data.firstMessage.turnNo,
            typing: false,
          },
        ]
      : []
    deriveCurrentTurnNoFromMessages(messages.value)
  }

  async function restoreSession(targetSessionId: string) {
    if (!targetSessionId) {
      return
    }
    const [sessionInfo, historyMessages] = await Promise.all([
      getInterviewSessionInfo(targetSessionId),
      listInterviewMessages(targetSessionId),
    ])
    sessionId.value = String(sessionInfo.sessionId)
    applySessionInfo(sessionInfo)
    messages.value = historyMessages.map(mapServerMessage)
    messages.value = messages.value.map((message) => ({
      ...message,
      typing: false,
    }))
    deriveCurrentTurnNoFromMessages(messages.value)
  }

  function openStream() {
    connecting.value = false
  }

  async function submitUserMessage(content: string, retryCount = 0, reuseRequestId?: string, durationMs?: number) {
    if (!content.trim() || interviewStatus.value === 'ended' || connecting.value) {
      return
    }
    connecting.value = true
    const sessionAtStart = sessionId.value
    const normalizedContent = content.trim()
    const turnNo = currentTurnNo.value

    // 复用 requestId 以保持幂等性，重试时传入相同的 requestId
    const requestId = reuseRequestId || `${Date.now()}-${Math.random().toString(36).slice(2, 11)}`

    const userMsgId = `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`
    messages.value.push({
      ...createMessage('USER', normalizedContent),
      id: userMsgId,
      kind: 'ANSWER',
      turnNo,
      typing: false,
      // B07：把本轮 requestId 挂在用户消息上，手动重试可沿用同一标识
      requestId,
      durationMs,
    })

    const placeholderId = `${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
    const aiPlaceholder: InterviewMessage = {
      id: placeholderId,
      requestId,
      role: 'AI',
      content: '',
      createdAt: new Date().toISOString(),
      kind: 'ASSISTANT',
      contentFormat: 'MARKDOWN',
      turnNo: turnNo + 1,
      typing: true,
    }
    messages.value.push(aiPlaceholder)

    const controller = new AbortController()
    currentAbortController.value = controller
    // 原始流单独缓冲：元数据注释可能跨分片，必须在完整原文上剥离后再派生展示文本
    let rawContent = ''
    try {
      await streamSubmitAnswer(sessionId.value, {
        content: normalizedContent,
        turnNo,
        requestId,
        durationMs,
      }, {
        onDelta: (delta) => {
          if (sessionId.value !== sessionAtStart) {
            return
          }
          rawContent += delta
          const idx = messages.value.findIndex((m) => m.id === placeholderId)
          if (idx >= 0) {
            messages.value[idx] = {
              ...messages.value[idx],
              content: stripInterviewMeta(rawContent),
            }
          }
        },
        onDone: (result: StreamDoneEvent) => {
          if (sessionId.value !== sessionAtStart) {
            return
          }
          const idx = messages.value.findIndex((m) => m.id === placeholderId)
          const degraded = result.degraded === true
          const reviewType = (result.reviewType as 'POSITIVE' | 'NEUTRAL' | 'IMPROVE' | null) ?? null
          if (idx >= 0) {
            const mergedContent = result.content || rawContent || messages.value[idx].content || '（AI 未返回内容）'
            messages.value[idx] = {
              ...messages.value[idx],
              id: String(result.messageId),
              content: stripInterviewMeta(mergedContent),
              turnNo: result.turnNo,
              typing: false,
              reviewType,
              reviewContent: result.reviewContent == null ? null : stripInterviewMeta(result.reviewContent),
              degraded,
              reviewPending: reviewType === null && !degraded,
            }
          }
          algoFlow.value = result.algoFlow ?? null
          // T-13：主体问答结束进入反问环节，会话并未结束，等反问提交/跳过才收尾
          patchPhase(result.interviewPhase, 'stream')
          interviewStatus.value = result.isFinished ? 'ongoing' : 'ongoing'
          currentTurnNo.value = result.turnNo
          track('interview_turn_submitted', {
            sessionKey: sessionId.value,
            props: { turnNo: result.turnNo, degraded: degraded === true },
          })
          if (reviewType === null && !degraded) {
            void refreshReviewType(String(result.messageId))
          }
        },
        onError: () => {
          // Handled in catch block via recoverStream
        },
      }, controller)
    } catch (err) {
      // SSE 连接失败，尝试从服务器恢复消息
      if (controller.signal.aborted || !messages.value.some(m => m.id === placeholderId)) return
      if (sessionId.value !== sessionAtStart) return
      const recovered = await recoverStream(placeholderId, turnNo)
      if (sessionId.value !== sessionAtStart) return
      if (!recovered && retryCount < 1 && !controller.signal.aborted) {
        await new Promise((resolve) => setTimeout(resolve, 1000))
        if (controller.signal.aborted || sessionId.value !== sessionAtStart || !messages.value.some(m => m.id === placeholderId)) return
        // 清理本次失败尝试的消息，避免 UI 出现重复消息
        messages.value = messages.value.filter(
          (m) => m.id !== userMsgId && m.id !== placeholderId,
        )
        connecting.value = false
        await submitUserMessage(normalizedContent, retryCount + 1, requestId, durationMs)
        return
      }
    } finally {
      if (currentAbortController.value === controller) {
        connecting.value = false
        currentAbortController.value = null
      }
    }
  }

  /**
   * 尝试从服务端恢复本轮 AI 回复。
   * @returns true 表示已恢复；false 表示服务端没有产出（可重新生成本轮）
   */
  async function recoverStream(placeholderId: string, userTurnNo: number) {
    const sessionAtStart = sessionId.value
    try {
      const latestMessages = await listInterviewMessages(sessionAtStart, { limit: 10 })
      // 请求期间切换了会话：丢弃旧场次结果，避免覆盖当前消息
      if (!sessionAtStart || sessionId.value !== sessionAtStart) {
        return false
      }

      // 核对场次、轮次与消息种类：只认本轮对应的助手回复，不误取下一问/系统消息
      const aiMessage =
        latestMessages.find(
          (m) =>
            m.role === 'assistant' &&
            m.turnNo === userTurnNo + 1 &&
            (m.kind === 'ASSISTANT' || m.kind === 'FOLLOWUP'),
        ) ??
        latestMessages.find(
          (m) =>
            m.role === 'assistant' &&
            m.turnNo === userTurnNo + 1 &&
            m.kind !== 'QUESTION',
        )

      if (aiMessage) {
        const idx = messages.value.findIndex((m) => m.id === placeholderId)
        const alreadyPresent = messages.value.some(
          (m) => m.id === String(aiMessage.id) && m.id !== placeholderId,
        )

        // 关键检查：如果 placeholder 已经被 onDone 更新为真实 ID，则跳过
        // 防止 onDone 和 recoverStream 竞态时重复更新/重复计轮
        if (alreadyPresent) {
          if (idx >= 0) {
            messages.value = messages.value.filter((m) => m.id !== placeholderId)
          }
        } else if (idx >= 0 && messages.value[idx].id === placeholderId) {
          messages.value[idx] = { ...mapServerMessage(aiMessage), typing: false }
        }
        deriveCurrentTurnNoFromMessages(messages.value)
        algoFlow.value = latestMessages.some((m) => m.kind === 'REVIEW' && m.content?.includes('面试结束'))
          ? null
          : algoFlow.value
        track('interview_stream_recovered', { sessionKey: sessionAtStart, props: { turnNo: userTurnNo } })
        return true
      }
    } catch {
      // Recovery fetch failed, fall through to error display
    }
    if (sessionId.value !== sessionAtStart) {
      return false
    }
    // 如果 placeholder 消息仍然存在（未被 onDone 更新），显示错误
    const idx = messages.value.findIndex((m) => m.id === placeholderId)
    if (idx >= 0) {
      messages.value[idx] = {
        ...messages.value[idx],
        content: '网络连接中断，本轮点评未生成',
        typing: false,
        errorRetryable: true,
      }
    }
    return false
  }

  /**
   * 重试本轮：先尝试恢复服务端已产出的内容；
   * 若服务端无产出（断连时 AI 尚未输出），则用原回答显式重新生成本轮（IM-06）。
   */
  async function retryFailedMessage(messageId: string) {
    const msg = messages.value.find((m) => m.id === messageId)
    if (connecting.value || !msg || !msg.errorRetryable) {
      return
    }
    const sessionAtStart = sessionId.value
    const userTurnNo = (msg.turnNo ?? 1) - 1
    messages.value = messages.value.map((m) =>
      m.id === messageId
        ? { ...m, content: '', typing: true, errorRetryable: false }
        : m,
    )
    const recovered = await recoverStream(messageId, userTurnNo)
    if (sessionId.value !== sessionAtStart) {
      messages.value = messages.value.map((item) =>
        item.id === messageId ? { ...msg, errorRetryable: true } : item,
      )
      return
    }
    if (recovered) {
      return
    }

    // 服务端没有内容：找到本轮原始回答，重新生成
    if (connecting.value || !messages.value.some(m => m.id === messageId)) return
    const userMessages = messages.value.slice(0, messages.value.findIndex(m => m.id === messageId)).filter(
      (m) => m.role === 'USER' && (!msg.requestId || msg.requestId === m.requestId) && m.turnNo === userTurnNo && (m.kind === 'ANSWER' || !m.kind),
    )
    const originalAnswer = userMessages[userMessages.length - 1]
    if (!originalAnswer || !originalAnswer.content.trim()) {
      return
    }
    // 清掉旧的用户消息与失败占位，避免重新生成后出现重复
    const originalRequestId = originalAnswer.requestId
    messages.value = messages.value.filter((m) => m.id !== messageId && m.id !== originalAnswer.id)
    currentTurnNo.value = userTurnNo
    // B07：沿用原 requestId，服务端按同一轮幂等，不会因手动重试多落一条
    await submitUserMessage(originalAnswer.content, 0, originalRequestId, originalAnswer.durationMs)
  }

  /**
   * 拉取岗位能力覆盖清单（IM-08）。
   * 清单在会话创建后异步生成，首次可能拿到 PENDING，这里最多重试一次。
   */
  async function loadCoveragePlan() {
    if (!sessionId.value) return
    try {
      const data = await getCoveragePlan(sessionId.value)
      coveragePlan.value = data.items ?? []
      coverageStatus.value = data.status
      if (data.status === 'PENDING') {
        setTimeout(() => {
          void getCoveragePlan(sessionId.value)
            .then((retry) => {
              coveragePlan.value = retry.items ?? []
              coverageStatus.value = retry.status
            })
            .catch(() => {
              // 重试失败保持 PENDING，用户可刷新页面再次获取
            })
        }, 3000)
      }
    } catch {
      coverageStatus.value = 'EMPTY'
    }
  }

  /**
   * 补录简历/JD 后清除上下文不完整标记（IM-03）。
   */
  async function saveSessionContext(payload: { resumeText?: string; jdText?: string }) {
    const info = await updateInterviewSessionContext(sessionId.value, payload)
    applySessionInfo(info)
    contextIncomplete.value = info.contextIncomplete === true
    return info
  }

  /**
   * 轮询预检状态（T-11）：后台异步生成，就绪后回填 brief 与澄清问题。
   */
  async function refreshPrecheck() {
    if (!sessionId.value) {
      return null
    }
    const data = await getInterviewPrecheck(sessionId.value)
    precheck.value = data
    return data
  }

  /**
   * 拉取反问状态（T-13）：反问阶段前端轮询用。
   */
  async function refreshReverseQa() {
    if (!sessionId.value) {
      return null
    }
    const data = await getInterviewReverseQa(sessionId.value)
    reverseQa.value = data
    return data
  }

  /**
   * 提交反问或跳过（T-13）：提交后进入评估阶段。
   */
  async function submitReverseQa(question: string, skipped: boolean) {
    if (!sessionId.value) {
      return null
    }
    const data = await submitInterviewReverseQa(sessionId.value, {
      question: question.trim() || undefined,
      skipped,
    })
    // 反问也走评估，但反问不占轮次，埋点里单独记一次便于对比「提问/跳过」分布
    track('interview_reverse_qa_submitted', {
      sessionKey: sessionId.value,
      props: { skipped, hasQuestion: Boolean(question.trim()), afterTurnNo: currentTurnNo.value },
    })
    await restoreSession(sessionId.value)
    patchPhase('EVALUATING', 'reverse-qa')
    return data
  }

  /**
   * 提交资料预检（T-11）：回答或跳过都走同一个接口，完成后拿到开场首问。
   */
  async function submitPrecheck(answers: InterviewPrecheckAnswer[], skipped: boolean) {
    if (!sessionId.value) {
      return null
    }
    const data = await submitInterviewPrecheck(sessionId.value, { answers, skipped })
    precheck.value = null
    coveragePlan.value = data.coveragePlan ?? []
    coverageStatus.value = data.coveragePlan?.length ? 'READY' : 'EMPTY'
    if (data.firstMessage) {
      messages.value = [
        {
          id: String(data.firstMessage.messageId),
          role: normalizeMessageRole(data.firstMessage.role),
          content: data.firstMessage.content,
          createdAt: data.firstMessage.createdAt,
          kind: data.firstMessage.kind,
          turnNo: data.firstMessage.turnNo,
          typing: false,
        },
      ]
      deriveCurrentTurnNoFromMessages(messages.value)
    }
    track(skipped ? 'interview_precheck_skipped' : 'interview_precheck_submitted', {
      sessionKey: sessionId.value,
      props: { skipped: skipped === true, answered: answers.length },
    })
    // 拿到开场首问即代表真正进入问答，预检流失率的分母/分子都靠这一步区分
    if (data.firstMessage) {
      patchPhase('OPENING', 'stream')
    }
    return data
  }

  /**
   * 训练动作（T-10）：提示 / 换角度问。
   * 服务端产出的一条消息直接插进消息流，不占用轮次、不新增占位消息。
   */
  async function runTrainingAction(type: InterviewActionType) {
    if (!sessionId.value) {
      return null
    }
    const data = await runInterviewAction(sessionId.value, type)
    await restoreSession(sessionId.value)
    if (type === 'HINT') {
      hintRemaining.value = data.remaining
      track('interview_hint_used', {
        sessionKey: sessionId.value,
        props: { turnNo: data.turnNo, remaining: data.remaining },
      })
    } else {
      rephraseRemaining.value = data.remaining
      // 「换个角度问」= 跳过当前问法重问（PRD FR-07），报告中按「跳过」口径统计
      track('interview_question_skipped', {
        sessionKey: sessionId.value,
        props: { turnNo: data.turnNo, remaining: data.remaining },
      })
    }
    return data
  }

  async function endInterview(reason?: string) {
    if (!sessionId.value || finishing.value) {
      return
    }
    finishing.value = true
    try {
      const data = await finishInterviewSession(sessionId.value, reason?.trim() ? { reason: reason.trim() } : undefined)
      interviewStatus.value = data.status === 'FINISHED' ? 'ended' : 'ongoing'
      track('interview_finished', {
        sessionKey: sessionId.value,
        props: { turnNo: currentTurnNo.value, manual: Boolean(reason?.trim()) },
      })
      const lastMessageId = getLastMessageId()
      const latestMessages = await listInterviewMessages(sessionId.value, { sinceId: lastMessageId, limit: 10 })
      if (latestMessages.length) {
        messages.value.push(...latestMessages.map(mapServerMessage))
        deriveCurrentTurnNoFromMessages(messages.value)
      }
      closeStream()
    } finally {
      finishing.value = false
    }
    // Trigger evaluation in background — modal auto-shows when ready, user can leave anytime
    fetchEvaluation()
  }

  // 评估轮询：指数退避 2s→4s→6s→8s→8s...，总时长放宽到 90 秒（IM-05）
  const EVAL_POLL_MAX_DURATION_MS = 90 * 1000
  const EVAL_POLL_MAX_ATTEMPTS = 20
  const EVAL_POLL_BASE_DELAY_MS = 2000
  const EVAL_POLL_MAX_DELAY_MS = 8000

  async function fetchEvaluation() {
    if (!sessionId.value || evaluating.value) return
    evaluationError.value = null
    evaluationPending.value = false
    evaluating.value = true
    track('interview_eval_attempt', { sessionKey: sessionId.value })
    try {
      // 首次请求：命中缓存直接出分，202 表示服务端仍在生成
      const immediate = await tryFetchEvaluationOnce()
      if (immediate) return

      evaluationPending.value = true
      const startedAt = Date.now()
      for (let attempt = 0; attempt < EVAL_POLL_MAX_ATTEMPTS; attempt += 1) {
        if (Date.now() - startedAt > EVAL_POLL_MAX_DURATION_MS) break
        const delay = Math.min(EVAL_POLL_BASE_DELAY_MS * (attempt + 1), EVAL_POLL_MAX_DELAY_MS)
        await new Promise((resolve) => setTimeout(resolve, delay))
        if (await tryFetchEvaluationOnce()) return
      }
      // 90 秒仍未就绪：不再报「失败」，提示可重新获取
      evaluationError.value = '评估仍在生成中，可稍后重新获取；也可在「我的面试」中查看结果'
    } finally {
      evaluationPending.value = false
      evaluating.value = false
    }
  }

  /**
   * 拉取一次评估结果。
   * @returns true 表示已拿到分数；false 表示服务端仍在生成（202）
   */
  async function tryFetchEvaluationOnce() {
    try {
      evaluation.value = await evaluateInterview(sessionId.value)
      showEvaluation.value = true
      evaluationError.value = null
      track('interview_eval_success', { sessionKey: sessionId.value })
      return true
    } catch (err) {
      if ((err as ApiError).code === 202) {
        return false
      }
      evaluationError.value = '评估获取失败，请点击「重新生成评估」再试一次'
      track('interview_eval_failed', {
        sessionKey: sessionId.value,
        props: { code: (err as ApiError)?.code ?? 0 },
      })
      console.warn('Interview evaluation failed', err)
      return true
    }
  }

  return {
    sessionId,
    messages,
    connecting,
    finishing,
    evaluating,
    interviewTitle,
    interviewMode,
    interviewStyle,
    interviewStatus,
    welcomeText,
    algoFlow,
    stageFlow,
    currentTurnNo,
    evaluation,
    showEvaluation,
    evaluationError,
    evaluationPending,
    contextIncomplete,
    coveragePlan,
    coverageStatus,
    simulationMode,
    featureFlags,
    hintRemaining,
    rephraseRemaining,
    precheck,
    interviewPhase,
    turnPlan,
    reverseQa,
    sessionDegraded,
    degradedReason,
    refreshReverseQa,
    submitReverseQa,
    refreshPrecheck,
    submitPrecheck,
    runTrainingAction,
    loadCoveragePlan,
    saveSessionContext,
    initSession,
    restoreSession,
    openStream,
    closeStream,
    submitUserMessage,
    endInterview,
    fetchEvaluation,
    retryFailedMessage,
  }
})
