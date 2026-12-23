import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { reactive } from 'vue'

const routerPush = vi.hoisted(() => vi.fn())
const routerReplace = vi.hoisted(() => vi.fn())
const routeState = vi.hoisted(() => ({ current: { params: { sessionId: '5' } as Record<string, string>, query: {} as Record<string, string> } }))
const toasts = vi.hoisted(() => ({ showErrorToast: vi.fn(), showSuccessToast: vi.fn(), showWarningToast: vi.fn() }))
const storeHolder = vi.hoisted(() => ({ current: null as null | Record<string, unknown> }))

vi.mock('vue-router', () => ({
  useRoute: () => routeState.current,
  useRouter: () => ({ push: routerPush, replace: routerReplace }),
}))
vi.mock('@/utils/toast', () => toasts)
vi.mock('@/utils/track', () => ({ track: vi.fn() }))
vi.mock('@/stores/interview', () => ({ useInterviewStore: () => storeHolder.current }))
vi.mock('@/stores/auth', () => ({ useAuthStore: () => ({ avatarText: '文' }) }))
vi.mock('@/composables/useAnswerTimer', async () => {
  const { ref: vueRef } = await import('vue')
  return {
    useAnswerTimer: () => ({
      elapsedMs: vueRef(0),
      running: vueRef(false),
      elapsedText: vueRef('00:00'),
      stop: vi.fn(() => 0),
      start: vi.fn(),
    }),
  }
})
vi.mock('@/api/modules/interview', () => ({
  getSampleAnswers: vi.fn().mockResolvedValue({ items: {}, totalCount: 0, readyCount: 0 }),
  generateSampleAnswer: vi.fn(),
  getInterviewReverseQa: vi.fn().mockResolvedValue({ status: 'READY', suggestions: [] }),
  createRetrainSession: vi.fn(),
  getRelatedQuestions: vi.fn().mockResolvedValue({ count: 0, questions: [] }),
}))
vi.mock('@/api/modules/dashboard', () => ({ getDashboardSummary: vi.fn().mockResolvedValue({}) }))

import InterviewChatPage from './InterviewChatPage.vue'

function aiMessage(overrides: Record<string, unknown> = {}) {
  return {
    id: '101',
    role: 'AI',
    content: '请先做个简单的自我介绍，重点讲讲与岗位最匹配的一段项目经历。',
    createdAt: '2026-12-18T10:00:00',
    kind: 'QUESTION',
    contentFormat: 'MARKDOWN',
    turnNo: 1,
    typing: false,
    reviewType: null,
    reviewContent: null,
    ...overrides,
  }
}

function userMessage(overrides: Record<string, unknown> = {}) {
  return {
    id: '102',
    role: 'USER',
    content: '我主要负责订单中心查询链路改造。',
    createdAt: '2026-12-18T10:01:00',
    kind: 'ANSWER',
    turnNo: 1,
    typing: false,
    ...overrides,
  }
}

function makeStore(overrides: Record<string, unknown> = {}) {
  return reactive({
    sessionId: '5',
    messages: [aiMessage()] as Array<Record<string, unknown>>,
    connecting: false,
    finishing: false,
    evaluating: false,
    interviewTitle: 'Java 后端开发工程师（实习）',
    interviewMode: 'comprehensive',
    interviewStyle: 'GUIDED',
    interviewStatus: 'ongoing',
    welcomeText: '面试已开始，本次对话记录将被保存。',
    algoFlow: null,
    stageFlow: null,
    currentTurnNo: 1,
    evaluation: null,
    showEvaluation: false,
    evaluationError: null,
    evaluationPending: false,
    contextIncomplete: false,
    coveragePlan: [] as Array<Record<string, unknown>>,
    coverageStatus: null,
    simulationMode: 'FULL_SIM',
    featureFlags: { coverageDriven: true, trainingMode: false, prescriptionReport: false },
    hintRemaining: 0,
    rephraseRemaining: 0,
    precheck: null,
    interviewPhase: 'QA',
    turnPlan: null,
    reverseQa: null,
    sessionDegraded: false,
    degradedReason: null,
    restoreSession: vi.fn().mockResolvedValue(undefined),
    openStream: vi.fn(),
    closeStream: vi.fn(),
    loadCoveragePlan: vi.fn().mockResolvedValue(undefined),
    fetchEvaluation: vi.fn().mockResolvedValue(undefined),
    submitUserMessage: vi.fn().mockResolvedValue(undefined),
    endInterview: vi.fn().mockResolvedValue(undefined),
    refreshReverseQa: vi.fn().mockResolvedValue(null),
    submitReverseQa: vi.fn().mockResolvedValue(null),
    runTrainingAction: vi.fn().mockResolvedValue(null),
    retryFailedMessage: vi.fn().mockResolvedValue(undefined),
    saveSessionContext: vi.fn().mockResolvedValue(undefined),
    ...overrides,
  })
}

async function mountPage() {
  const wrapper = mount(InterviewChatPage)
  await flushPromises()
  return wrapper
}

function bodyButton(text: string) {
  return Array.from(document.body.querySelectorAll('button')).find(
    (item) => item.textContent?.trim() === text,
  )
}

describe('InterviewChatPage · 专注对话与渐进信息（UX-07）', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    routeState.current = { params: { sessionId: '5' }, query: {} }
    storeHolder.current = makeStore()
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  it('顶栏展示完整标题与服务端下发的轮次，不伪造预计总轮数', async () => {
    const wrapper = await mountPage()
    const title = 'Java 后端开发工程师（实习） - 模拟面试'
    expect(wrapper.get('h1').text()).toBe(title)
    expect(wrapper.get('h1').attributes('title')).toBe(title)
    // 无服务端总轮次时只显示当前轮
    expect(wrapper.get('[data-testid="chat-round"]').text()).toBe('第 1 轮')
    expect(wrapper.text()).toContain('面试进行中')

    // 传入服务端轮次计划与当前题目轮次
    const store = storeHolder.current as unknown as { turnPlan: unknown; messages: Array<Record<string, unknown>> }
    store.turnPlan = {
      strategy: 'COVERAGE_DRIVEN',
      totalTurns: 6,
      plannedAbilities: 4,
      coveredAbilities: 1,
      currentTurn: 3,
      goals: [],
    }
    store.messages = [aiMessage({ id: '301', turnNo: 3, content: '联合索引的顺序怎么设计？' })]
    await flushPromises()
    expect(wrapper.get('[data-testid="chat-round"]').text()).toBe('第 3 / 6 轮')
    wrapper.unmount()
  })

  it('逐轮点评默认收起，点击后可展开并保持读屏可读的按钮文案', async () => {
    storeHolder.current = makeStore({
      messages: [
        aiMessage({ kind: 'ASSISTANT', content: '为什么给订单列表加这个索引？', reviewContent: '点评内容：能从查询模式回到索引顺序说明依据。', reviewType: 'POSITIVE' }),
      ],
    })
    const wrapper = await mountPage()
    expect(wrapper.text()).not.toContain('点评内容：能从查询模式回到索引顺序说明依据')
    const toggle = wrapper.findAll('button').find((item) => item.text().includes('本轮点评'))
    expect(toggle).toBeTruthy()
    expect(toggle!.text()).toContain('展开')
    await toggle!.trigger('click')
    expect(wrapper.text()).toContain('点评内容：能从查询模式回到索引顺序说明依据')
    expect(toggle!.text()).toContain('收起')
    wrapper.unmount()
  })

  it('面试信息默认不在消息流中铺开，可通过抽屉查看阶段、轮次计划与覆盖清单', async () => {
    storeHolder.current = makeStore({
      stageFlow: {
        steps: ['基础能力', '项目经历', '技术深挖', '反问与总结'],
        turnStageMap: [1, 2, 2, 3, 3, 4],
        expectedTurns: 6,
        minMinutes: 15,
        maxMinutes: 30,
      },
      turnPlan: {
        strategy: 'COVERAGE_DRIVEN',
        totalTurns: 6,
        plannedAbilities: 4,
        coveredAbilities: 1,
        currentTurn: 2,
        goals: [{ turnNo: 2, ability: 'MySQL 索引与事务', angle: 'TRADEOFF', angleLabel: '深挖取舍' }],
      },
      coveragePlan: [
        { ability: 'MySQL 索引与事务', expectedEvidence: '熟悉 MySQL 索引优化' },
        { ability: '分布式与高并发', expectedEvidence: '' },
      ],
      coverageStatus: 'READY',
    })
    const wrapper = await mountPage()
    // 消息流里不再重复铺开阶段进度与覆盖清单
    expect(wrapper.text()).not.toContain('面试阶段进度')
    expect(wrapper.text()).not.toContain('本场应覆盖的岗位能力')

    await wrapper.get('button[aria-label="面试信息"]').trigger('click')
    await flushPromises()
    expect(document.body.textContent).toContain('面试阶段进度 · 预计 6 轮')
    expect(document.body.textContent).toContain('考纲驱动 · 计划 6 轮 · 已覆盖 1/4 项能力')
    expect(document.body.textContent).toContain('本轮：MySQL 索引与事务 · 深挖取舍')

    const expand = Array.from(document.body.querySelectorAll('button')).find((item) =>
      item.textContent?.includes('展开'),
    )
    expect(expand).toBeTruthy()
    expand!.click()
    await flushPromises()
    expect(document.body.textContent).toContain('MySQL 索引与事务')
    expect(document.body.textContent).toContain('简历中没有找到对应证据，建议提前补准备')
    wrapper.unmount()
  })

  it('降级说明在消息流中常显，不依赖展开或抽屉', async () => {
    storeHolder.current = makeStore({
      sessionDegraded: true,
      degradedReason: '资料预检未完成，本场按固定轮次进行，评分不参考岗位能力覆盖清单。',
    })
    const wrapper = await mountPage()
    expect(wrapper.text()).toContain('资料预检未完成，本场按固定轮次进行，评分不参考岗位能力覆盖清单。')
    wrapper.unmount()
  })

  it('训练辅助动作仅在训练模式且有功能位时出现，并透传动作类型', async () => {
    storeHolder.current = makeStore({
      simulationMode: 'TRAINING',
      featureFlags: { coverageDriven: true, trainingMode: true, prescriptionReport: false },
      hintRemaining: 2,
      rephraseRemaining: 1,
    })
    const wrapper = await mountPage()
    const hintButton = wrapper.findAll('button').find((item) => item.text().includes('给点提示'))
    expect(hintButton).toBeTruthy()
    expect(hintButton!.text()).toContain('2')
    expect(wrapper.text()).toContain('换个角度问')
    await hintButton!.trigger('click')
    expect(storeHolder.current!.runTrainingAction).toHaveBeenCalledWith('HINT')
    wrapper.unmount()

    // 全真模式：即使功能位放开也不显示训练动作
    storeHolder.current = makeStore({
      simulationMode: 'FULL_SIM',
      featureFlags: { coverageDriven: true, trainingMode: true, prescriptionReport: false },
      hintRemaining: 2,
    })
    const fullSim = await mountPage()
    expect(fullSim.text()).not.toContain('给点提示')
    fullSim.unmount()
  })

  it('反问环节可点选建议、提交反问并透传内容', async () => {
    storeHolder.current = makeStore({
      interviewPhase: 'REVERSE_QA',
      reverseQa: { status: 'READY', suggestions: ['团队目前最大的技术挑战是什么？'] },
    })
    const wrapper = await mountPage()
    await flushPromises()
    expect(wrapper.text()).toContain('轮到你反问了')
    const suggestion = wrapper.findAll('button').find((item) => item.text().includes('团队目前最大的技术挑战是什么？'))
    await suggestion!.trigger('click')
    const textarea = wrapper.get('textarea')
    expect((textarea.element as HTMLTextAreaElement).value).toBe('团队目前最大的技术挑战是什么？')
    await wrapper.findAll('button').find((item) => item.text().includes('提交反问'))!.trigger('click')
    await flushPromises()
    expect(storeHolder.current!.submitReverseQa).toHaveBeenCalledWith('团队目前最大的技术挑战是什么？', false)
    wrapper.unmount()
  })

  it('已结束状态：显示本轮次统计、禁用输入并允许触发评估', async () => {
    storeHolder.current = makeStore({
      interviewStatus: 'ended',
      messages: [aiMessage({ id: '1' }), userMessage({ id: '2' }), userMessage({ id: '3', turnNo: 2 }), aiMessage({ id: '4', turnNo: 2 })],
    })
    const wrapper = await mountPage()
    expect(wrapper.get('[data-testid="chat-round"]').text()).toBe('本场作答 2 轮')
    expect(wrapper.text()).toContain('面试已结束')
    const textarea = wrapper.get('textarea')
    expect((textarea.element as HTMLTextAreaElement).disabled).toBe(true)
    expect(textarea.attributes('placeholder')).toBe('面试已结束，无法继续发送')
    expect(wrapper.text()).toContain('生成评估报告')
    wrapper.unmount()
  })

  it('发送回答透传内容，结束面试需二次确认', async () => {
    const wrapper = await mountPage()
    await wrapper.get('textarea').setValue('我的真实回答')
    await wrapper.get('button[aria-label="发送回答"]').trigger('click')
    await flushPromises()
    expect(storeHolder.current!.submitUserMessage).toHaveBeenCalledWith('我的真实回答', 0, undefined, 0)

    await wrapper.findAll('button').find((item) => item.text().includes('结束面试'))!.trigger('click')
    await flushPromises()
    expect(document.body.textContent).toContain('结束本场面试')
    const confirm = bodyButton('结束并评估')
    expect(confirm).toBeTruthy()
    confirm!.click()
    await flushPromises()
    expect(storeHolder.current!.endInterview).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('输入框空闲紧凑、聚焦展开、随内容增长并封顶，失焦保留草稿，清空后收起', async () => {
    Object.defineProperty(window, 'innerHeight', { configurable: true, value: 900 })
    const wrapper = await mountPage()
    const textarea = wrapper.get('textarea')
    const el = textarea.element as HTMLTextAreaElement
    Object.defineProperty(el, 'scrollHeight', {
      configurable: true,
      get: () => el.value.split('\n').length * 26 + 28,
    })
    expect(el.style.height).toBe('56px')

    await textarea.trigger('focus')
    await flushPromises()
    expect(el.style.height).toBe('112px')

    el.value = Array.from({ length: 20 }, (_, i) => `第 ${i + 1} 行`).join('\n')
    await textarea.trigger('input')
    await flushPromises()
    expect(el.style.height).toBe('320px')

    // 失焦但保留草稿：不折叠掉内容
    await textarea.trigger('blur')
    await flushPromises()
    expect(el.style.height).toBe('320px')

    // 清空后失焦回到紧凑
    await textarea.setValue('')
    await flushPromises()
    expect(el.style.height).toBe('56px')
    expect((wrapper.get('textarea').element as HTMLTextAreaElement).value).toBe('')
    wrapper.unmount()
  })

  it('中文输入法组合输入期间按 Enter 不发送，组合结束后 Enter 才发送', async () => {
    const wrapper = await mountPage()
    const textarea = wrapper.get('textarea')
    await textarea.setValue('候选词')
    const composingEnter = new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true, isComposing: true })
    textarea.element.dispatchEvent(composingEnter)
    await flushPromises()
    expect(storeHolder.current!.submitUserMessage).not.toHaveBeenCalled()
    expect(composingEnter.defaultPrevented).toBe(false)

    await textarea.trigger('compositionstart')
    await textarea.trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(storeHolder.current!.submitUserMessage).not.toHaveBeenCalled()

    await textarea.trigger('compositionend')
    await textarea.trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(storeHolder.current!.submitUserMessage).toHaveBeenCalledWith('候选词', 0, undefined, 0)
    wrapper.unmount()
  })

  it('发送失败时恢复输入内容并重新计算高度', async () => {
    storeHolder.current = makeStore({
      submitUserMessage: vi.fn().mockRejectedValueOnce(new Error('网络异常，请稍后重试')),
    })
    const wrapper = await mountPage()
    const textarea = wrapper.get('textarea')
    const el = textarea.element as HTMLTextAreaElement
    Object.defineProperty(el, 'scrollHeight', {
      configurable: true,
      get: () => el.value.split('\n').length * 26 + 28,
    })
    await textarea.trigger('focus')
    await textarea.setValue('第一行\n第二行\n第三行\n第四行')
    await flushPromises()
    const heightBefore = parseInt(el.style.height, 10)
    expect(heightBefore).toBeGreaterThan(112)

    await wrapper.get('button[aria-label="发送回答"]').trigger('click')
    await flushPromises()
    expect(toasts.showErrorToast).toHaveBeenCalled()
    expect(el.value).toBe('第一行\n第二行\n第三行\n第四行')
    expect(parseInt(el.style.height, 10)).toBe(heightBefore)
    wrapper.unmount()
  })

  it('向上查看历史消息时，新消息到达不会强制拉回底部', async () => {
    const wrapper = await mountPage()
    const main = wrapper.get('main[aria-label="面试对话"]')
    const el = main.element as HTMLElement
    Object.defineProperty(el, 'scrollHeight', { configurable: true, get: () => 1000 })
    Object.defineProperty(el, 'clientHeight', { configurable: true, get: () => 500 })
    el.scrollTop = 0
    await main.trigger('scroll')
    ;(storeHolder.current!.messages as Array<Record<string, unknown>>).push(aiMessage({ id: '201', turnNo: 2 }))
    await flushPromises()
    expect(el.scrollTop).toBe(0)

    el.scrollTop = 480
    await main.trigger('scroll')
    ;(storeHolder.current!.messages as Array<Record<string, unknown>>).push(aiMessage({ id: '202', turnNo: 3 }))
    await flushPromises()
    expect(el.scrollTop).toBe(1000)
    wrapper.unmount()
  })
})
