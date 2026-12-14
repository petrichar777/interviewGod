import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import type {
  InterviewMessage,
  InterviewSessionMessage,
  StreamDoneEvent,
  SubmitInterviewAnswerRequest,
} from '@/api/modules/interview'

/**
 * 面试作答失败后的恢复与手动重试单测（重写）。
 *
 * 2026-12-14 原文件内容损坏为二进制，已备份至
 * logs/interviewRetry.test.ts.corrupted-20261214.bin。
 * 本文件按 stores/interview.ts 的当前实现重写，覆盖 IM-06 与 B07：
 * 服务端已有产出时只恢复不重发；服务端无产出时沿用原 requestId 重新生成本轮，
 * 且不产生重复的用户消息。
 */

const api = vi.hoisted(() => ({
  createInterviewSession: vi.fn(),
  finishInterviewSession: vi.fn(),
  getInterviewSessionInfo: vi.fn(),
  submitInterviewPrecheck: vi.fn(),
  getInterviewPrecheck: vi.fn(),
  getInterviewReverseQa: vi.fn(),
  submitInterviewReverseQa: vi.fn(),
  listInterviewMessages: vi.fn(),
  getMessageReviewType: vi.fn(),
  updateInterviewSessionContext: vi.fn(),
  streamSubmitAnswer: vi.fn(),
  evaluateInterview: vi.fn(),
  getCoveragePlan: vi.fn(),
  runInterviewAction: vi.fn(),
}))

vi.mock('@/api/modules/interview', () => api)
vi.mock('@/utils/track', () => ({ track: vi.fn() }))
vi.mock('@/utils/toast', () => ({ showWarningToast: vi.fn() }))

import { useInterviewStore } from '@/stores/interview'

const ORIGINAL_REQUEST_ID = 'req-1'
const FAILED_MESSAGE_ID = 'ph-1'

function userAnswer(): InterviewMessage {
  return {
    id: 'u-1',
    role: 'USER',
    content: '我的回答',
    createdAt: '2026-12-14T01:00:00.000Z',
    kind: 'ANSWER',
    turnNo: 1,
    typing: false,
    requestId: ORIGINAL_REQUEST_ID,
    durationMs: 5000,
  }
}

function failedAssistant(): InterviewMessage {
  return {
    id: FAILED_MESSAGE_ID,
    role: 'AI',
    content: '网络连接中断，本轮点评未生成',
    createdAt: '2026-12-14T01:00:01.000Z',
    kind: 'ASSISTANT',
    turnNo: 2,
    typing: false,
    requestId: ORIGINAL_REQUEST_ID,
    errorRetryable: true,
  }
}

function serverAssistant(turnNo: number): InterviewSessionMessage {
  return {
    id: 900 + turnNo,
    role: 'assistant',
    kind: 'ASSISTANT',
    turnNo,
    content: '服务端已产出的点评',
    typing: false,
    createdAt: '2026-12-14T01:00:02.000Z',
  }
}

function doneEvent(turnNo = 2): StreamDoneEvent {
  return {
    messageId: 901,
    turnNo,
    content: '重新生成的点评',
    isFinished: false,
    reviewType: 'POSITIVE',
  }
}

function streamBody(callIndex: number): SubmitInterviewAnswerRequest {
  return api.streamSubmitAnswer.mock.calls[callIndex][1] as SubmitInterviewAnswerRequest
}

function setupFailedTurn() {
  const store = useInterviewStore()
  store.sessionId = '9'
  store.currentTurnNo = 2
  store.messages = [userAnswer(), failedAssistant()]
  return store
}

describe('interview 失败恢复与手动重试', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.resetAllMocks()
  })

  describe('retryFailedMessage', () => {
    it('服务端已有本轮产出时只恢复，不重新提交', async () => {
      api.listInterviewMessages.mockResolvedValue([serverAssistant(2)])
      const store = setupFailedTurn()

      await store.retryFailedMessage(FAILED_MESSAGE_ID)

      expect(api.listInterviewMessages).toHaveBeenCalledWith('9', { limit: 10 })
      expect(api.streamSubmitAnswer).not.toHaveBeenCalled()
      const last = store.messages[store.messages.length - 1]
      expect(last.id).toBe('902')
      expect(last.content).toBe('服务端已产出的点评')
      expect(last.typing).toBe(false)
      expect(last.errorRetryable).toBeFalsy()
      expect(store.currentTurnNo).toBe(2)
    })

    it('服务端无产出时沿用原 requestId 重新生成本轮', async () => {
      api.listInterviewMessages.mockResolvedValue([])
      api.streamSubmitAnswer.mockImplementation(
        async (
          _sessionId: string | number,
          _body: SubmitInterviewAnswerRequest,
          callbacks: { onDelta: (content: string) => void; onDone: (result: StreamDoneEvent) => void },
        ) => {
          callbacks.onDelta('重新生成')
          callbacks.onDone(doneEvent())
        },
      )
      const store = setupFailedTurn()

      await store.retryFailedMessage(FAILED_MESSAGE_ID)

      expect(api.streamSubmitAnswer).toHaveBeenCalledTimes(1)
      const body = streamBody(0)
      expect(body.content).toBe('我的回答')
      expect(body.turnNo).toBe(1)
      expect(body.requestId).toBe(ORIGINAL_REQUEST_ID)
      expect(body.durationMs).toBe(5000)
    })

    it('重新生成后不留下重复的用户消息与失败占位', async () => {
      api.listInterviewMessages.mockResolvedValue([])
      api.streamSubmitAnswer.mockImplementation(
        async (
          _sessionId: string | number,
          _body: SubmitInterviewAnswerRequest,
          callbacks: { onDone: (result: StreamDoneEvent) => void },
        ) => {
          callbacks.onDone(doneEvent())
        },
      )
      const store = setupFailedTurn()

      await store.retryFailedMessage(FAILED_MESSAGE_ID)

      const sameRequestAnswers = store.messages.filter(
        (message) => message.role === 'USER' && message.requestId === ORIGINAL_REQUEST_ID,
      )
      expect(sameRequestAnswers).toHaveLength(1)
      expect(store.messages.some((message) => message.id === FAILED_MESSAGE_ID)).toBe(false)
      expect(store.messages.some((message) => message.id === 'u-1')).toBe(false)
      const last = store.messages[store.messages.length - 1]
      expect(last.id).toBe('901')
      expect(last.content).toBe('重新生成的点评')
      expect(store.connecting).toBe(false)
    })

    it('消息不可重试时不发任何请求', async () => {
      const store = setupFailedTurn()
      store.messages = [userAnswer(), { ...failedAssistant(), errorRetryable: false }]

      await store.retryFailedMessage(FAILED_MESSAGE_ID)

      expect(api.listInterviewMessages).not.toHaveBeenCalled()
      expect(api.streamSubmitAnswer).not.toHaveBeenCalled()
    })

    it('消息不存在时不发任何请求', async () => {
      const store = setupFailedTurn()

      await store.retryFailedMessage('not-exist')

      expect(api.listInterviewMessages).not.toHaveBeenCalled()
      expect(api.streamSubmitAnswer).not.toHaveBeenCalled()
    })

    it('已有连接进行中时不重试', async () => {
      const store = setupFailedTurn()
      store.connecting = true

      await store.retryFailedMessage(FAILED_MESSAGE_ID)

      expect(api.listInterviewMessages).not.toHaveBeenCalled()
      expect(api.streamSubmitAnswer).not.toHaveBeenCalled()
    })

    it('找不到原始回答时不重新提交', async () => {
      api.listInterviewMessages.mockResolvedValue([])
      const store = useInterviewStore()
      store.sessionId = '9'
      store.currentTurnNo = 2
      store.messages = [failedAssistant()]

      await store.retryFailedMessage(FAILED_MESSAGE_ID)

      expect(api.streamSubmitAnswer).not.toHaveBeenCalled()
    })

    it('只按同一 requestId 与轮次匹配原始回答', async () => {
      api.listInterviewMessages.mockResolvedValue([])
      api.streamSubmitAnswer.mockImplementation(
        async (
          _sessionId: string | number,
          _body: SubmitInterviewAnswerRequest,
          callbacks: { onDone: (result: StreamDoneEvent) => void },
        ) => {
          callbacks.onDone(doneEvent())
        },
      )
      const store = setupFailedTurn()
      store.messages = [
        { ...userAnswer(), id: 'u-other', requestId: 'req-other', content: '别的轮次' },
        userAnswer(),
        failedAssistant(),
      ]

      await store.retryFailedMessage(FAILED_MESSAGE_ID)

      expect(streamBody(0).content).toBe('我的回答')
      expect(streamBody(0).requestId).toBe(ORIGINAL_REQUEST_ID)
    })
  })

  describe('submitUserMessage 自动重试', () => {
    it('流式失败且服务端无产出时自动重试一次并沿用同一 requestId', async () => {
      api.listInterviewMessages.mockResolvedValue([])
      let attempt = 0
      api.streamSubmitAnswer.mockImplementation(
        async (
          _sessionId: string | number,
          _body: SubmitInterviewAnswerRequest,
          callbacks: { onDone: (result: StreamDoneEvent) => void },
        ) => {
          attempt += 1
          if (attempt === 1) {
            throw new Error('SSE 连接中断')
          }
          callbacks.onDone(doneEvent())
        },
      )
      const store = useInterviewStore()
      store.sessionId = '9'
      store.currentTurnNo = 1

      await store.submitUserMessage('我的回答', 0, undefined, 3000)

      expect(api.streamSubmitAnswer).toHaveBeenCalledTimes(2)
      const first = streamBody(0)
      const second = streamBody(1)
      expect(first.requestId).toBeTruthy()
      expect(second.requestId).toBe(first.requestId)
      expect(second.durationMs).toBe(3000)
      const answers = store.messages.filter((message) => message.role === 'USER')
      expect(answers).toHaveLength(1)
      expect(store.connecting).toBe(false)
    }, 10000)

    it('流式失败但服务端已有产出时直接恢复，不再重试', async () => {
      api.listInterviewMessages.mockResolvedValue([serverAssistant(2)])
      api.streamSubmitAnswer.mockImplementation(async () => {
        throw new Error('SSE 连接中断')
      })
      const store = useInterviewStore()
      store.sessionId = '9'
      store.currentTurnNo = 1

      await store.submitUserMessage('我的回答')

      expect(api.streamSubmitAnswer).toHaveBeenCalledTimes(1)
      const last = store.messages[store.messages.length - 1]
      expect(last.content).toBe('服务端已产出的点评')
      expect(store.connecting).toBe(false)
    })

    it('内容为空或会话已结束时直接返回', async () => {
      const store = useInterviewStore()
      store.sessionId = '9'

      await store.submitUserMessage('   ')
      store.interviewStatus = 'ended'
      await store.submitUserMessage('我的回答')

      expect(api.streamSubmitAnswer).not.toHaveBeenCalled()
    })
  })
})
