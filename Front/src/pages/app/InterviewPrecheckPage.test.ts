import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { reactive } from 'vue'

const routerReplace = vi.hoisted(() => vi.fn())
const routeState = vi.hoisted(() => ({ current: { params: { sessionId: '9' } as Record<string, string>, query: {} as Record<string, string> } }))
const toasts = vi.hoisted(() => ({ showErrorToast: vi.fn(), showSuccessToast: vi.fn(), showWarningToast: vi.fn() }))
const storeHolder = vi.hoisted(() => ({ current: null as null | Record<string, unknown> }))

vi.mock('vue-router', () => ({
  useRoute: () => routeState.current,
  useRouter: () => ({ replace: routerReplace, push: vi.fn() }),
}))
vi.mock('@/utils/toast', () => toasts)
vi.mock('@/utils/track', () => ({ track: vi.fn() }))
vi.mock('@/stores/interview', () => ({ useInterviewStore: () => storeHolder.current }))

import InterviewPrecheckPage from './InterviewPrecheckPage.vue'

const READY_PRECHECK = {
  status: 'READY',
  degraded: false,
  brief: {
    summary: '计算机相关专业，主攻 Java 后端',
    requirements: ['熟悉 Java、Spring Boot'],
    highlights: ['订单中心接口优化'],
    gaps: ['量化成果是否可复述'],
  },
  abilities: [{ ability: 'Java 基础与集合' }, { ability: 'MySQL 索引与事务' }],
  questions: [
    { question: '订单中心重构里你负责哪一部分？', reason: '确认职责边界' },
    { question: '算法题更习惯用哪种语言？', reason: '' },
  ],
}

function makeStore(overrides: Record<string, unknown> = {}) {
  return reactive({
    precheck: READY_PRECHECK as Record<string, unknown> | null,
    interviewMode: 'comprehensive',
    sessionId: '9',
    interviewPhase: 'PRECHECK',
    interviewStatus: 'ongoing',
    restoreSession: vi.fn().mockResolvedValue(undefined),
    refreshPrecheck: vi.fn().mockResolvedValue(null),
    submitPrecheck: vi.fn().mockResolvedValue(null),
    ...overrides,
  })
}

async function mountPage() {
  const wrapper = mount(InterviewPrecheckPage)
  await flushPromises()
  return wrapper
}

function buttonByText(wrapper: ReturnType<typeof mount>, text: string) {
  return wrapper.findAll('button').find((item) => item.text().includes(text))
}

describe('InterviewPrecheckPage · 资料预检（workspace 流程）', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    routeState.current = { params: { sessionId: '9' }, query: {} }
    storeHolder.current = makeStore()
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  it('展示画像、考察能力与澄清问题；提交时只提交已填写的问题', async () => {
    const wrapper = await mountPage()
    expect(wrapper.text()).toContain('确认一下我的情况')
    expect(wrapper.text()).toContain('计算机相关专业，主攻 Java 后端')
    expect(wrapper.text()).toContain('Java 基础与集合')
    expect(wrapper.text()).toContain('订单中心重构里你负责哪一部分？')

    const textareas = wrapper.findAll('textarea')
    expect(textareas).toHaveLength(2)
    await textareas[0].setValue('我负责查询链路改造和慢 SQL 优化')

    await buttonByText(wrapper, '开始面试')!.trigger('click')
    await flushPromises()
    expect(storeHolder.current!.submitPrecheck).toHaveBeenCalledWith(
      [{ question: '订单中心重构里你负责哪一部分？', answer: '我负责查询链路改造和慢 SQL 优化' }],
      false,
    )
    expect(routerReplace).toHaveBeenCalledWith('/app/interview/9?mode=comprehensive')
  })

  it('跳过预检：以 skipped=true 提交空回答，直接进入对话', async () => {
    const wrapper = await mountPage()
    await buttonByText(wrapper, '跳过预检，直接开始')!.trigger('click')
    await flushPromises()
    expect(storeHolder.current!.submitPrecheck).toHaveBeenCalledWith([], true)
    expect(routerReplace).toHaveBeenCalledWith('/app/interview/9?mode=comprehensive')
  })

  it('提交失败保留输入并允许直接重试', async () => {
    storeHolder.current!.submitPrecheck = vi
      .fn()
      .mockRejectedValueOnce(new Error('预检提交超时'))
      .mockResolvedValueOnce(null)
    const wrapper = await mountPage()
    await wrapper.findAll('textarea')[0].setValue('我的职责说明')
    await buttonByText(wrapper, '开始面试')!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('提交预检失败：预检提交超时')
    expect(wrapper.text()).toContain('你填写的内容已保留')
    expect(wrapper.text()).not.toContain('正在准备...')
    const textarea = wrapper.findAll('textarea')[0].element as HTMLTextAreaElement
    expect(textarea.value).toBe('我的职责说明')

    await buttonByText(wrapper, '开始面试')!.trigger('click')
    await flushPromises()
    expect(storeHolder.current!.submitPrecheck).toHaveBeenCalledTimes(2)
    expect(routerReplace).toHaveBeenCalledWith('/app/interview/9?mode=comprehensive')
  })

  it('生成中 8 秒后提示可跳过；不把用户卡在加载态', async () => {
    vi.useFakeTimers()
    storeHolder.current = makeStore({
      precheck: { status: 'PENDING', brief: null, abilities: [], questions: [] },
      refreshPrecheck: vi.fn().mockResolvedValue(null),
    })
    const wrapper = mount(InterviewPrecheckPage)
    await vi.advanceTimersByTimeAsync(100)
    expect(wrapper.text()).toContain('正在整理你的资料…')
    expect(wrapper.text()).not.toContain('生成较慢')

    await vi.advanceTimersByTimeAsync(8500)
    expect(wrapper.text()).toContain('生成较慢，可以直接跳过开始面试')
    // 跳过按钮始终可用（除提交中）
    const skip = buttonByText(wrapper, '直接开始')
    expect(skip).toBeTruthy()
    expect((skip!.element as HTMLButtonElement).disabled).toBe(false)
    wrapper.unmount()
  })

  it('预检降级时显示固定轮次说明', async () => {
    storeHolder.current = makeStore({
      precheck: { status: 'EMPTY', degraded: true, brief: null, abilities: [], questions: [] },
    })
    const wrapper = await mountPage()
    expect(wrapper.text()).toContain('资料预检未在时限内完成，已按固定轮次进行面试，不影响作答')
  })

  it('读取失败时给出明确出口，可重新加载恢复', async () => {
    const restoreGate: { resolve?: () => void } = {}
    storeHolder.current = makeStore({
      precheck: null,
      restoreSession: vi.fn().mockRejectedValueOnce(new Error('会话不存在')).mockImplementationOnce(
        () => new Promise<void>((resolve) => { restoreGate.resolve = resolve }),
      ),
    })
    const wrapper = await mountPage()
    expect(wrapper.text()).toContain('没有找到这场面试的预检信息')
    expect(wrapper.text()).toContain('重新加载')
    expect(routerReplace).not.toHaveBeenCalled()

    // 重新加载：恢复成功且预检就绪
    await buttonByText(wrapper, '重新加载')!.trigger('click')
    storeHolder.current!.precheck = READY_PRECHECK
    restoreGate.resolve?.()
    await flushPromises()
    expect(storeHolder.current!.restoreSession).toHaveBeenCalledTimes(2)
    expect(wrapper.text()).toContain('计算机相关专业，主攻 Java 后端')
  })

  it('会话已进入问答阶段时自动回到对话页，避免重复提交预检', async () => {
    storeHolder.current = makeStore({ precheck: null, interviewPhase: 'QA' })
    await mountPage()
    expect(routerReplace).toHaveBeenCalledWith('/app/interview/9?mode=comprehensive')
  })
})
