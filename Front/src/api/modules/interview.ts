import { apiClient, unwrap } from '@/api/client'
import { getAuthToken } from '@/utils/guard'
import { BACKEND_BASE_URL } from '@/config/backend'

export type InterviewMessage = {
  id: string
  role: 'USER' | 'AI' | 'SYSTEM'
  content: string
  createdAt: string
  kind?: string
  contentFormat?: 'MARKDOWN' | string
  turnNo?: number
  typing?: boolean
  reviewTitle?: string | null
  reviewType?: 'POSITIVE' | 'NEUTRAL' | 'IMPROVE' | null
  /** 逐轮标签仍在异步判定中（不要显示「未评定」，避免闪烁） */
  reviewPending?: boolean
  /** 逐轮点评原文（T-08）；为空时回退按标题切分 */
  reviewContent?: string | null
  /** AI 点评不可用的降级回合 */
  degraded?: boolean
  errorRetryable?: boolean
  /** 本轮请求标识（11-C / B07）：手动重试必须沿用，避免服务端落两条 */
  requestId?: string
  durationMs?: number
}

export type CreateInterviewSessionRequest = {
  jobTitle?: string
  jdText?: string
  resumeFileId?: string
  extractedResumeText?: string
  resumeText?: string
  algorithmDirection?: string
  mode: 'COMPREHENSIVE' | 'ALGORITHM'
  style: 'GUIDED' | 'PRESSURE'
  /** 训练双模（FR-03）：全真 / 训练。开关未放开时后端强制回落 FULL_SIM */
  simulationMode?: InterviewSimulationMode
  /** 目标职级（FR-01），默认 MID */
  targetLevel?: InterviewTargetLevel
  /** 面试轮次（FR-01），默认 FIRST */
  interviewRound?: InterviewRound
  /** 目标公司（FR-01），可空 */
  targetCompany?: string
}

export type InterviewTargetLevel = 'INTERN' | 'JUNIOR' | 'MID' | 'SENIOR' | 'EXPERT'
export type InterviewRound = 'FIRST' | 'SECOND' | 'THIRD' | 'FINAL' | 'HR'

export type InterviewSimulationMode = 'FULL_SIM' | 'TRAINING'

/** 本场生效的功能位（T-03），由服务端按用户稳定分桶计算 */
export type InterviewFeatureFlags = {
  minTurns?: number
  maxTurns?: number
  fallbackTurns?: number
  coverageDriven: boolean
  trainingMode: boolean
  prescriptionReport: boolean
}

/** 会话阶段（T-02）；历史会话为 null，前端按旧版渲染 */
export type InterviewPhase = 'INIT' | 'PRECHECK' | 'OPENING' | 'QA' | 'REVERSE_QA' | 'EVALUATING' | null

export type InterviewAlgoFlow = {
  enabled: boolean
  steps: string[]
  currentStep: number
}

/** 阶段进度与时长预期（IM-07）。综合与算法模式共用同一结构 */
export type InterviewStageFlow = {
  steps: string[]
  /** 第 N 轮对应的阶段序号（1 起），下标 0 对应第 1 轮 */
  turnStageMap: number[]
  expectedTurns: number
  minMinutes: number
  maxMinutes: number
}

export type InterviewSessionInfoResponse = {
  sessionId: number
  sessionCode: string
  title: string
  mode: 'COMPREHENSIVE' | 'ALGORITHM'
  style: 'GUIDED' | 'PRESSURE'
  status: 'IN_PROGRESS' | 'FINISHED'
  welcomeText: string
  algoFlow: InterviewAlgoFlow | null
  stageFlow?: InterviewStageFlow | null
  startedAt: string
  finishedAt: string | null
  /** true 表示简历/JD 上下文已丢失，需补录后才能继续作答（IM-03） */
  contextIncomplete?: boolean
  /** 会话阶段（T-02），历史会话为 null */
  interviewPhase?: InterviewPhase
  /** 训练双模（T-06） */
  simulationMode?: InterviewSimulationMode
  /** 本场生效的功能位（T-03） */
  featureFlags?: InterviewFeatureFlags
  /** 面试场景（T-05），历史会话为默认值 */
  targetLevel?: InterviewTargetLevel
  interviewRound?: InterviewRound
  targetCompany?: string | null
  /** 训练动作剩余次数（T-10），全真模式为 0 */
  hintRemaining?: number
  rephraseRemaining?: number
  /** 各轮作答用时（毫秒，T-09），key 为轮次 */
  questionDurations?: Record<string, number>
  /** 预检载荷（T-11） */
  precheck?: InterviewPrecheck
  /** 轮次计划（T-12） */
  turnPlan?: InterviewTurnPlan
  /** 本场是否降级（T-14） */
  degraded?: boolean
  degradedReason?: string | null
  /** 本场是否专项续练（T-17） */
  retrain?: boolean
  /** 专项来源会话 ID（T-17） */
  retrainFromSessionId?: number | null
  /** 训练辅助小结（T-10）：提示/跳过次数与被跳过的能力项 */
  trainingSummary?: InterviewTrainingSummary | null
}

/** 训练辅助小结（T-10）：报告里中性标注，不用贬义措辞 */
export type InterviewTrainingSummary = {
  hintCount: number
  skipCount: number
  skippedAbilities: string[]
}

export type InterviewFirstMessage = {
  messageId: number
  role: 'assistant'
  kind: 'QUESTION'
  turnNo: number
  content: string
  createdAt: string
}

export type CreateInterviewSessionResponse = {
  sessionId: number
  sessionCode: string
  title: string
  mode: 'COMPREHENSIVE' | 'ALGORITHM'
  status: 'IN_PROGRESS'
  quotaExhausted: boolean
  welcomeText: string
  algoFlow: InterviewAlgoFlow | null
  stageFlow?: InterviewStageFlow | null
  /** 预检阶段创建时为 null，开场首问在预检提交后下发（T-11） */
  firstMessage: InterviewFirstMessage | null
  /** 新会话为 OPENING（T-02） */
  interviewPhase?: InterviewPhase
  simulationMode?: InterviewSimulationMode
  featureFlags?: InterviewFeatureFlags
  hintRemaining?: number
  rephraseRemaining?: number
  /** 资料预检载荷（T-11）；预检阶段创建时返回 */
  precheck?: InterviewPrecheck
}

export function getInterviewFeatureFlags() {
  return unwrap<InterviewFeatureFlags>(apiClient.get('/api/interviews/feature-flags'))
}

export type ResumeParseResult = {
  resumeFileId: string
  fileName: string
  fileSize: number
  parseStatus: 'SUCCESS' | 'PARTIAL' | 'FAILED'
  extractedText: string
  warnings: string[]
}

export type InterviewSessionMessage = {
  id: number
  role: 'user' | 'assistant' | 'system'
  kind: 'WELCOME' | 'QUESTION' | 'ANSWER' | 'ASSISTANT' | 'SYSTEM' | 'REVIEW' | 'FOLLOWUP'
  turnNo: number
  content: string
  contentFormat?: 'MARKDOWN' | string
  reviewTitle?: string | null
  reviewType?: 'POSITIVE' | 'NEUTRAL' | 'IMPROVE' | null
  /** 逐轮点评原文（T-08） */
  reviewContent?: string | null
  /** AI 点评不可用的降级回合 */
  degraded?: boolean
  typing: boolean
  createdAt: string
}

export type SubmitInterviewAnswerRequest = {
  content: string
  turnNo: number
  /**
   * 请求唯一标识，用于幂等性保护
   */
  requestId?: string
  /** 本题作答用时（毫秒，T-09）：只用于节奏展示，不计入总分 */
  durationMs?: number
}

/** 训练模式动作（T-10） */
export type InterviewActionType = 'HINT' | 'REPHRASE'

export type InterviewActionResponse = {
  type: InterviewActionType
  content: string
  messageId: number
  turnNo: number
  /** 该动作剩余次数 */
  remaining: number
  /** 用过提示后本轮评级封顶 */
  capped: boolean
  degraded?: boolean
}

export function runInterviewAction(sessionId: string | number, type: InterviewActionType) {
  return unwrap<InterviewActionResponse>(
    apiClient.post(`/api/interviews/sessions/${sessionId}/actions`, { type }),
  )
}

export type SubmitInterviewAssistantMessage = {
  id: number
  role: 'assistant'
  kind: 'ASSISTANT'
  turnNo: number
  content: string
  contentFormat: 'MARKDOWN' | string
  typing: boolean
  createdAt: string
}

export type SubmitInterviewAnswerResponse = {
  assistantMessage: SubmitInterviewAssistantMessage
  algoFlow: InterviewAlgoFlow | null
  isFinished: boolean
}

export type FinishInterviewRequest = {
  reason?: string
}

export type FinishInterviewResponse = {
  sessionId: number
  status: 'FINISHED'
  finishedAt: string
}

export function createInterviewSession(body: CreateInterviewSessionRequest) {
  return unwrap<CreateInterviewSessionResponse>(apiClient.post('/api/interviews/sessions', body))
}

export function getInterviewSessionInfo(sessionId: string | number) {
  return unwrap<InterviewSessionInfoResponse>(apiClient.get(`/api/interviews/sessions/${sessionId}`))
}

/**
 * 补录会话上下文（简历/JD），用于 Redis 过期后上下文丢失的会话继续作答（IM-03）。
 */
export function updateInterviewSessionContext(
  sessionId: string | number,
  body: { resumeText?: string; jdText?: string },
) {
  return unwrap<InterviewSessionInfoResponse>(
    apiClient.post(`/api/interviews/sessions/${sessionId}/context`, body),
  )
}

export function listInterviewMessages(sessionId: string | number, params?: { sinceId?: number; limit?: number }) {
  return unwrap<InterviewSessionMessage[]>(apiClient.get(`/api/interviews/sessions/${sessionId}/messages`, { params }))
}

export type MessageReviewTypeResponse = {
  messageId: number
  reviewType: 'POSITIVE' | 'NEUTRAL' | 'IMPROVE' | null
  pending: boolean
}

/**
 * 流式输出结束后，逐轮评价标签由后端异步判定，前端用该接口增量刷新。
 */
export function getMessageReviewType(sessionId: string | number, messageId: string | number) {
  return unwrap<MessageReviewTypeResponse>(
    apiClient.get(`/api/interviews/sessions/${sessionId}/messages/${messageId}/review-type`),
  )
}

export function submitInterviewAnswer(sessionId: string | number, body: SubmitInterviewAnswerRequest) {
  return unwrap<SubmitInterviewAnswerResponse>(apiClient.post(`/api/interviews/sessions/${sessionId}/answer`, body))
}

export function finishInterviewSession(sessionId: string | number, body?: FinishInterviewRequest) {
  return unwrap<FinishInterviewResponse>(apiClient.post(`/api/interviews/sessions/${sessionId}/finish`, body))
}

export function parseInterviewResume(file: File) {
  const formData = new FormData()
  formData.append('file', file)
  return unwrap<ResumeParseResult>(
    apiClient.post('/api/interviews/resume/parse', formData, {
      headers: {
        'Content-Type': 'multipart/form-data',
      },
    }),
  )
}

export type StreamDeltaEvent = { content: string }
export type StreamDoneEvent = {
  messageId: number
  turnNo: number
  content?: string
  /** 逐轮点评原文（T-08） */
  reviewContent?: string | null
  isFinished: boolean
  reviewType?: string | null
  degraded?: boolean
  /** 会话阶段（T-13）：主体问答结束后为 REVERSE_QA */
  interviewPhase?: string
  algoFlow?: InterviewAlgoFlow | null
}

export async function streamSubmitAnswer(
  sessionId: string | number,
  body: SubmitInterviewAnswerRequest,
  callbacks: {
    onDelta: (content: string) => void
    onDone: (result: StreamDoneEvent) => void
    onError: (error: Error) => void
  },
  abortController: AbortController,
) {
  const token = getAuthToken()
  const url = `${BACKEND_BASE_URL}/api/interviews/sessions/${sessionId}/stream-answer`

  try {
    const response = await fetch(url, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: token ? `Bearer ${token}` : '',
      },
      body: JSON.stringify(body),
      signal: abortController.signal,
    })

    if (!response.ok) {
      let message = '请求失败'
      try {
        const errorText = await response.text()
        const errorJson = JSON.parse(errorText)
        message = errorJson.message || message
      } catch {}
      throw new Error(message)
    }

    const reader = response.body?.getReader()
    if (!reader) {
      throw new Error('浏览器不支持流式读取')
    }

    const decoder = new TextDecoder()
    let buffer = ''
    let currentEvent = ''
    let doneReceived = false

    while (true) {
      const { done, value } = await reader.read()
      if (done) break

      buffer += decoder.decode(value, { stream: true })
      const lines = buffer.split('\n')
      buffer = lines.pop() || ''

      for (const rawLine of lines) {
        const line = rawLine.trimEnd()
        if (!line) continue
        if (line.startsWith('event:')) {
          currentEvent = line.slice(6).trim()
          continue
        }
        if (line.startsWith('data:')) {
          const dataStr = line.slice(5).trim()
          if (!dataStr) continue
          try {
            const data = JSON.parse(dataStr)
            if (currentEvent === 'delta') {
              callbacks.onDelta(data.content || '')
            } else if (currentEvent === 'done') {
              doneReceived = true
              callbacks.onDone(data)
            }
          } catch {
            // skip unparseable lines
          }
        }
      }
    }

    if (!doneReceived) {
      throw new Error('流式连接意外关闭')
    }
  } catch (error) {
    if (error instanceof Error && error.name === 'AbortError') return
    callbacks.onError(error instanceof Error ? error : new Error(String(error)))
    throw error instanceof Error ? error : new Error(String(error))
  }
}

export type DimensionEvidence = {
  turnNo: number
  quote: string
}

export type DimensionScore = {
  name: string
  /** 证据不足时为 null：此时不给印象分 */
  score: number | null
  maxScore: number
  comment: string
  /** 证据锚点（IM-09），可定位到具体轮次与回答原文 */
  evidence?: DimensionEvidence[]
  /** 对话中找不到支撑证据 */
  evidenceInsufficient?: boolean
}

/** 岗位能力覆盖项（IM-08） */
export type CoveragePlanItem = {
  ability: string
  expectedEvidence?: string | null
  covered?: boolean | null
  turnNo?: number | null
  performance?: string | null
  fromResume?: boolean | null
}

/** 结构化资料 brief（T-11） */
export type InterviewBrief = {
  summary: string
  requirements: string[]
  highlights: string[]
  gaps: string[]
}

/** 预检澄清问题（T-11） */
export type PrecheckQuestion = {
  question: string
  reason?: string | null
}

/** 反问环节（T-13） */
export type InterviewReverseQa = {
  /** PENDING 生成中 / READY 已就绪 */
  status: 'PENDING' | 'READY' | string
  /** 反问建议卡片 */
  suggestions: string[]
  /** 候选人提交的反问 */
  submittedQuestion?: string | null
  /** 是否跳过反问 */
  skipped?: boolean
  answer?: string | null
  feedbackStatus?: string
  quality?: string | null
  comment?: string | null
  interviewPhase?: string | null
}

export function getInterviewReverseQa(sessionId: string | number) {
  return unwrap<InterviewReverseQa>(apiClient.get(`/api/interviews/sessions/${sessionId}/reverse-qa`))
}

/** 提交反问或跳过（T-13）：两种路径都会结束会话并触发评估 */
export function submitInterviewReverseQa(
  sessionId: string | number,
  body: { question?: string; skipped?: boolean },
) {
  return unwrap<{ sessionId: number; status: string; finishedAt: string | null; reverseAnswer?: string | null }>(
    apiClient.post(`/api/interviews/sessions/${sessionId}/reverse-qa`, body),
  )
}

/** 专项续练（T-16）：继承来源会话资料，绑定弱项能力，固定 3 轮 */
export type RetrainSessionResponse = CreateInterviewSessionResponse & {
  /** 专项绑定能力项 */
  retrainAbility?: string | null
  /** 专项来源会话 ID */
  retrainSourceSessionId?: number | null
}

export function createRetrainSession(body: { sourceSessionId: number; ability?: string }) {
  return unwrap<RetrainSessionResponse>(apiClient.post('/api/interviews/sessions/retrain', body))
}

/** 能力 → 题库映射（T-16）：count=0 时前端把入口置灰 */
export type RelatedQuestions = {
  ability?: string | null
  count: number
  questions: Array<{
    id: number
    moduleId?: number | null
    stem?: string | null
    difficulty?: number | null
    matchedKeyword?: string | null
  }>
  practicePath: string
}

export function getRelatedQuestions(sessionId: string | number, ability?: string) {
  return unwrap<RelatedQuestions>(
    apiClient.get(`/api/interviews/sessions/${sessionId}/related-questions`, { params: { ability } }),
  )
}

/** 报告列表项（T-17）：轮次 / 覆盖率 / 专项标记 */
export type InterviewReportItem = {
  sessionId: number
  title: string
  mode?: string
  style?: string
  totalScore?: number | null
  finishedAt?: string | null
  /** 实际作答轮数 */
  turnCount?: number | null
  /** 岗位能力覆盖率（0-100） */
  coverageRate?: number | null
  /** 是否专项续练 */
  isRetrain?: boolean | null
  retrainFromSessionId?: number | null
}

/** 来源会话衍生的专项（T-17） */
export type DerivedSessions = {
  items: Array<{
    sessionId: number
    title?: string | null
    finishedAt?: string | null
    turnCount?: number | null
    totalScore?: number | null
  }>
}

export function getDerivedSessions(sessionId: string | number) {
  return unwrap<DerivedSessions>(
    apiClient.get(`/api/interviews/sessions/${sessionId}/derived-sessions`),
  )
}

/** 参考答法（T-15）：与总分接口解耦，后台异步生成 */
export type SampleAnswerItem = {
  message?: string | null
  /** PENDING 生成中 / READY 已就绪 */
  status: 'PENDING' | 'READY' | string
  /** 参考答法正文 */
  content?: string | null
  /** 三要素：这类问题应该覆盖什么 */
  keyPoints?: string[]
  /** 证据锚点原文，用于「你的原话 vs 建议表达」对照 */
  evidenceQuotes?: string[]
}

export type SampleAnswerResponse = {
  /** 维度名 → 答法状态 */
  items: Record<string, SampleAnswerItem>
  readyCount: number
  totalCount: number
}

export function getSampleAnswers(sessionId: string | number, signal?: AbortSignal) {
  return unwrap<SampleAnswerResponse>(
    apiClient.get(`/api/interviews/sessions/${sessionId}/sample-answers`, { signal }),
  )
}

/** 按需生成某个维度的参考答法（T-15） */
export function generateSampleAnswer(sessionId: string | number, dimension: string) {
  return unwrap<SampleAnswerItem>(
    apiClient.post(`/api/interviews/sessions/${sessionId}/sample-answers`, { dimension }),
  )
}

/** 轮次计划（T-12）：考纲驱动轮次 */
export type InterviewTurnPlan = {
  /** COVERAGE_DRIVEN 考纲驱动 / FIXED_3 专项固定三轮 */
  strategy: 'COVERAGE_DRIVEN' | 'FIXED_3' | string
  /** 计划总轮次 */
  totalTurns: number
  /** 计划覆盖的能力项数量 */
  plannedAbilities: number
  /** 已覆盖的能力项数量 */
  coveredAbilities: number
  currentTurn?: number | null
  goals: Array<{
    turnNo: number
    ability: string | null
    angle: 'PRINCIPLE' | 'EXECUTION' | 'TRADEOFF' | string
    angleLabel: string
    covered?: boolean | null
  }>
}

/** 资料预检载荷（T-11） */
export type InterviewPrecheck = {
  brief: InterviewBrief
  abilities: CoveragePlanItem[]
  questions: PrecheckQuestion[]
  /** true 表示预检超时或失败，已按固定轮次降级 */
  degraded?: boolean
  degradedReason?: string | null
  /** PENDING 生成中 / READY 已就绪 / EMPTY 已降级为空 */
  status?: 'PENDING' | 'READY' | 'EMPTY'
}

export type InterviewPrecheckAnswer = {
  question: string
  answer: string
}

/** 预检提交结果（T-11） */
export type PrecheckSubmitResponse = {
  sessionId: number
  firstMessage: InterviewFirstMessage | null
  brief: InterviewBrief
  coveragePlan: CoveragePlanItem[]
  skipped: boolean
  interviewPhase: string
}

export function submitInterviewPrecheck(
  sessionId: string | number,
  body: { answers?: InterviewPrecheckAnswer[]; skipped?: boolean },
) {
  return unwrap<PrecheckSubmitResponse>(
    apiClient.post(`/api/interviews/sessions/${sessionId}/precheck`, body),
  )
}

/** 轮询预检状态（T-11）：PENDING 时前端继续等，READY 后展示 brief 与澄清问题 */
export function getInterviewPrecheck(sessionId: string | number) {
  return unwrap<InterviewPrecheck>(apiClient.get(`/api/interviews/sessions/${sessionId}/precheck`))
}

export type EvaluateResult = {
  totalScore: number
  summary: string
  dimensions: DimensionScore[]
  highlights: string
  improvements: string
  suggestion: string
  resumeAdvice?: string
  coveragePlan?: CoveragePlanItem[]
  coverageRate?: number | null
  /** 本场是否降级（T-14） */
  sessionDegraded?: boolean | null
  /** 本场是否专项续练（T-16） */
  retrainSession?: boolean | null
  /** 专项已完成轮数 */
  retrainCompletedTurns?: number | null
  /** 专项计划总轮数 */
  retrainTotalTurns?: number | null
  /** 专项未完成提示 */
  retrainNotice?: string | null
  /** 降级说明 */
  sessionDegradedNotice?: string | null
  /** 候选人的反问与评价（T-13），不计入维度评分与总分 */
  reverseQuestion?: {
    question: string
    quality?: string | null
    comment?: string | null
  } | null
}

export type CoveragePlanResponse = {
  status: 'PENDING' | 'READY' | 'EMPTY'
  items: CoveragePlanItem[]
}

export function getCoveragePlan(sessionId: string | number) {
  return unwrap<CoveragePlanResponse>(apiClient.get(`/api/interviews/sessions/${sessionId}/coverage`))
}

export function evaluateInterview(sessionId: string | number) {
  return unwrap<EvaluateResult>(apiClient.post(`/api/interviews/sessions/${sessionId}/evaluate`))
}

export type ReportItem = {
  sessionId: number
  title: string
  mode: 'COMPREHENSIVE' | 'ALGORITHM'
  style: 'GUIDED' | 'PRESSURE'
  totalScore: number | null
  finishedAt: string
  /** 实际作答轮数（T-17） */
  turnCount?: number | null
  /** 岗位能力覆盖率（T-17） */
  coverageRate?: number | null
  /** 是否专项续练（T-17） */
  isRetrain?: boolean | null
  retrainFromSessionId?: number | null
}

export type ReportListResponse = {
  list: ReportItem[]
  page: number
  size: number
  total: number
  /** 已评估场次（平均分分母） */
  scoredCount?: number
  /** 当前筛选条件下的全量平均分 */
  avgScore?: number
  /** 当前筛选条件下的全量最高分 */
  maxScore?: number
}

export function getReportList(params?: { page?: number; size?: number; mode?: string }) {
  return unwrap<ReportListResponse>(apiClient.get('/api/interviews/reports', { params }))
}

export function getReportDetail(sessionId: string | number) {
  return unwrap<EvaluateResult>(apiClient.get(`/api/interviews/reports/${sessionId}`))
}

// Resume optimization types
export type ResumeDimension = {
  name: string
  score: number
  maxScore: number
  comment: string
}

export type SectionAdvice = {
  sectionName: string
  originalSummary: string
  suggestion: string
  /** 该模块原文（逐段采纳的回退内容） */
  originalText?: string
  /** 改写后的完整段落 */
  rewrittenText?: string
  /** 原文缺少量化结果（RS-07）：为 true 时提示「待补充」，而不是放任模型编数字 */
  needsSupplement?: boolean
  /** 待补充的指标建议 */
  supplementHint?: string
}

/** JD 结构化要求（RS-06）：一条要求对应一条简历证据与一个匹配状态 */
export type JdRequirement = {
  requirement: string
  evidence: string
  status: '已具备' | '表达不足' | '缺失' | null
  action: string
}

export type ResumeOptimizeResult = {
  overallScore: number
  summary: string
  dimensions: ResumeDimension[]
  jdMatch?: string
  jdRequirements?: JdRequirement[]
  sectionAdvice: SectionAdvice[]
  interviewInsights: string[]
}

export function optimizeResume(resumeText: string, jobDescription?: string) {
  return unwrap<ResumeOptimizeResult>(
    apiClient.post('/api/interviews/resume/optimize', { resumeText, jobDescription }, {
      timeout: 120000,
    }),
  )
}

export function downloadReportPdf(sessionId: number) {
  const token = getAuthToken()
  const headers: Record<string, string> = token ? { Authorization: `Bearer ${token}` } : {}
  const url = `${BACKEND_BASE_URL}/api/interviews/reports/${sessionId}/pdf`
  return fetch(url, { headers }).then(async (res) => {
    if (!res.ok) {
      const text = await res.text().catch(() => '导出失败')
      throw new Error(text)
    }
    const blob = await res.blob()
    const downloadUrl = window.URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = downloadUrl
    a.download = `interview-report-${sessionId}.pdf`
    document.body.appendChild(a)
    a.click()
    a.remove()
    window.URL.revokeObjectURL(downloadUrl)
  })
}

export function getTrendScores(limit?: number) {
  return unwrap<ReportItem[]>(apiClient.get('/api/interviews/reports/trend', { params: limit ? { limit } : undefined }))
}

export type ResumeQuotaInfo = {
  remainingResumeOptimizations: number
  maxResumeOptimizations: number
  /** 每日基础额度剩余 */
  baseRemaining?: number
  /** 管理员赠送额度剩余 */
  extraRemaining?: number
  /** 总剩余（主文案） */
  totalRemaining?: number
}

export function getResumeQuota() {
  return unwrap<ResumeQuotaInfo>(apiClient.get('/api/interviews/resume/quota'))
}

// Async resume optimization
export type OptimizeAsyncResponse = {
  taskId: string
}

export type OptimizeResultResponse = {
  status: 'PROCESSING' | 'DONE' | 'FAILED' | 'NOT_FOUND'
  result?: ResumeOptimizeResult
  errorMessage?: string
  resumeText?: string
  jobDescription?: string
  taskId?: string
}

export type OptimizeResumeOptions = {
  /** 简历版本名称（RS-05），留空由后端按目标岗位与时间生成 */
  resumeName?: string
  /** 目标岗位（RS-05），用于多岗位版本区分 */
  targetJob?: string
}

export function optimizeResumeAsync(
  resumeText: string,
  jobDescription?: string,
  options?: OptimizeResumeOptions,
) {
  return unwrap<OptimizeAsyncResponse>(
    apiClient.post('/api/interviews/resume/optimize-async', {
      resumeText,
      jobDescription,
      resumeName: options?.resumeName,
      targetJob: options?.targetJob,
    }),
  )
}

/** 简历历史版本条目（RS-05） */
export type ResumeHistoryItem = {
  taskId: string
  resumeName: string
  targetJob?: string | null
  status: string
  overallScore?: number | null
  summary?: string | null
  dimensions?: ResumeDimension[]
  createdAt?: string | null
}

export function getResumeHistory(limit?: number) {
  return unwrap<ResumeHistoryItem[]>(
    apiClient.get('/api/interviews/resume/optimize-history', { params: limit ? { limit } : undefined }),
  )
}

export function getResumeOptimizeResult(taskId: string) {
  return unwrap<OptimizeResultResponse>(apiClient.get(`/api/interviews/resume/optimize-result/${taskId}`))
}

export function getResumeOptimizeLatest() {
  return unwrap<OptimizeResultResponse | null>(apiClient.get('/api/interviews/resume/optimize-latest'))
}
