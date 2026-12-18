import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import SampleAnswerPanel from '../SampleAnswerPanel.vue'
import { getSampleAnswers, generateSampleAnswer, type SampleAnswerResponse } from '@/api/modules/interview'

vi.mock('@/api/modules/interview', () => ({ getSampleAnswers: vi.fn(), generateSampleAnswer: vi.fn() }))
vi.mock('@/utils/track', () => ({ track: vi.fn() }))

function response(status: string, content = ''): SampleAnswerResponse {
  return { items: { 技术深度: { status, content, message: '本维度缺少作答证据' } }, totalCount: 1, readyCount: status === 'READY' ? 1 : 0 }
}
const wrappers: ReturnType<typeof mount>[] = []
function create() {
  const wrapper = mount(SampleAnswerPanel, { props: { sessionId: 1, dimensionNames: ['技术深度'] }, global: { stubs: { RetrainActions: true } } })
  wrappers.push(wrapper)
  return wrapper
}
beforeEach(() => { vi.useFakeTimers(); vi.clearAllMocks() })
afterEach(() => { wrappers.forEach((w) => w.unmount()); wrappers.length = 0; vi.useRealTimers() })

describe('参考表达任务生命周期', () => {
  it('自动填充就绪结果，停止后续轮询', async () => {
    vi.mocked(getSampleAnswers).mockResolvedValueOnce(response('PENDING')).mockResolvedValue(response('READY', '正确的新表达'))
    const wrapper = create()
    await flushPromises()
    await vi.advanceTimersByTimeAsync(2000)
    expect(wrapper.text()).toContain('正确的新表达')
    await vi.advanceTimersByTimeAsync(30000)
    expect(getSampleAnswers).toHaveBeenCalledTimes(2)
  })

  it('切换会话后丢弃旧请求结果', async () => {
    let finish!: (result: SampleAnswerResponse) => void
    vi.mocked(getSampleAnswers).mockImplementationOnce(() => new Promise((resolve) => { finish = resolve }))
      .mockResolvedValue(response('READY', '新会话'))
    const wrapper = create()
    await wrapper.setProps({ sessionId: 2 })
    await flushPromises()
    finish(response('READY', '旧会话'))
    await flushPromises()
    expect(wrapper.text()).toContain('新会话')
    expect(wrapper.text()).not.toContain('旧会话')
  })

  it('无证据时给出原因且不提供无效生成入口', async () => {
    vi.mocked(getSampleAnswers).mockResolvedValue(response('INSUFFICIENT'))
    const wrapper = create()
    await flushPromises()
    expect(wrapper.text()).toContain('本维度缺少作答证据')
    expect(wrapper.text()).not.toContain('重试')
    expect(generateSampleAnswer).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(20000)
    expect(getSampleAnswers).toHaveBeenCalledTimes(1)
  })

  it('旧报告缺少对应维度时不循环请求，也不显示无效重试按钮', async () => {
    vi.mocked(getSampleAnswers).mockResolvedValue({ items: {}, totalCount: 0, readyCount: 0 })
    const wrapper = create()
    await flushPromises()
    expect(wrapper.text()).toContain('暂未提供')
    expect(wrapper.text()).not.toContain('重试')
    await vi.advanceTimersByTimeAsync(30000)
    expect(getSampleAnswers).toHaveBeenCalledTimes(1)
  })

  it('生成被明确拒绝时直接展示原因，不误报生成中', async () => {
    vi.mocked(getSampleAnswers).mockResolvedValue(response('AVAILABLE'))
    vi.mocked(generateSampleAnswer).mockRejectedValueOnce(Object.assign(new Error('该维度不在本场评估结果中'), { code: 404 }))
    const wrapper = create()
    await flushPromises()
    await wrapper.findAll('button').find(b => b.text() === '生成参考表达')!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('该维度不在本场评估结果中')
    expect(wrapper.text()).not.toContain('重试')
    await vi.advanceTimersByTimeAsync(30000)
    expect(getSampleAnswers).toHaveBeenCalledTimes(1)
  })

  it('整场未评估（409）与缺证据分开提示，且不再轮询或提供生成按钮', async () => {
    vi.mocked(getSampleAnswers).mockRejectedValue(
      Object.assign(new Error('本场面试尚未完成评估，请结束后再查看参考表达'), { code: 409 }),
    )
    const wrapper = create()
    await flushPromises()
    expect(wrapper.text()).toContain('本场面试尚未完成评估')
    expect(wrapper.text()).not.toContain('重试')
    expect(wrapper.text()).not.toContain('生成参考表达')
    expect(generateSampleAnswer).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(30000)
    expect(getSampleAnswers).toHaveBeenCalledTimes(1)
  })

  it('生成时遇到整场未评估（409）展示原因且不能反复重试', async () => {
    vi.mocked(getSampleAnswers).mockResolvedValue(response('AVAILABLE'))
    vi.mocked(generateSampleAnswer).mockRejectedValueOnce(
      Object.assign(new Error('本场面试尚未完成评估'), { code: 409 }),
    )
    const wrapper = create()
    await flushPromises()
    await wrapper.findAll('button').find(b => b.text() === '生成参考表达')!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('本场面试尚未完成评估')
    expect(wrapper.text()).not.toContain('重试')
  })

  it('离开页面后不再轮询', async () => {
    vi.mocked(getSampleAnswers).mockResolvedValue(response('PENDING'))
    const wrapper = create()
    await flushPromises()
    wrapper.unmount()
    await vi.advanceTimersByTimeAsync(30000)
    expect(getSampleAnswers).toHaveBeenCalledTimes(1)
  })
})
