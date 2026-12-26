import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import AiProbePanel from '../AiProbePanel.vue'
import type { AiProbe } from '@/api/modules/aiModels'
import {
  fixtureAllowedChannel,
  fixtureProbePass,
  fixtureRestrictedChannel,
  fixtureStreamingModel,
  fixtureUnknownCapabilityModel,
} from '../__fixtures__/aiModelFixtures'

const api = vi.hoisted(() => ({
  AI_PROBE_TIMEOUT_MS: 180000,
  probeAiModel: vi.fn(),
}))

vi.mock('@/api/modules/aiModels', () => api)

const wrappers: Array<ReturnType<typeof mount>> = []

beforeEach(() => {
  Object.defineProperty(HTMLElement.prototype, 'offsetParent', {
    configurable: true,
    get: () => document.body,
  })
})

afterEach(() => {
  wrappers.forEach((wrapper) => wrapper.unmount())
  wrappers.length = 0
  vi.clearAllMocks()
  document.body.innerHTML = ''
})

function mountPanel(overrides: Partial<{
  model: typeof fixtureStreamingModel | null
  channel: typeof fixtureAllowedChannel | null
  purpose: 'INTERVIEW' | 'RESUME'
  blockedReason: string | null
}> = {}) {
  const wrapper = mount(AiProbePanel, {
    props: {
      model: fixtureStreamingModel,
      channel: fixtureAllowedChannel,
      purpose: 'INTERVIEW',
      blockedReason: null,
      ...overrides,
    },
    attachTo: document.body,
  })
  wrappers.push(wrapper)
  return wrapper
}

function findButton(text: string) {
  return (
    Array.from(document.querySelectorAll<HTMLButtonElement>('button')).find((item) =>
      item.textContent?.includes(text),
    ) ?? null
  )
}

/**
 * R01 / R03：未知能力可测试但需证据；等待过程展示时长并可取消；取消不覆盖新结果。
 */
describe('用途探测面板', () => {
  it('R01：未知流式能力允许发起测试并传递取消信号，通过后展示证据结论', async () => {
    let resolveProbe: (value: AiProbe) => void = () => undefined
    api.probeAiModel.mockImplementation(
      () =>
        new Promise<AiProbe>((resolve) => {
          resolveProbe = resolve
        }),
    )
    mountPanel({ model: fixtureUnknownCapabilityModel })
    await nextTick()

    expect(document.body.textContent).toContain('流式能力未知')
    const start = findButton('开始测试')
    expect(start).not.toBeNull()
    expect(start?.disabled).toBe(false)

    start?.click()
    await nextTick()
    expect(api.probeAiModel).toHaveBeenCalledTimes(1)
    const call = api.probeAiModel.mock.calls[0]
    expect(call[0]).toBe(fixtureUnknownCapabilityModel.id)
    expect(call[1]).toEqual({ purpose: 'INTERVIEW' })
    expect(call[2]?.signal).toBeInstanceOf(AbortSignal)
    expect(document.body.textContent).toContain('正在测试中')
    expect(document.body.textContent).toContain('取消等待')
    expect(findButton('测试中')?.disabled).toBe(true)

    resolveProbe({
      ...fixtureProbePass,
      modelRecordId: fixtureUnknownCapabilityModel.id,
    })
    await flushPromises()
    await nextTick()

    expect(document.body.textContent).toContain('探测通过')
    expect(document.body.textContent).toContain('已取得本用途要求的检查项证据')
  })

  it('R03：取消等待会中止请求并忽略迟到结果', async () => {
    let resolveProbe: (value: AiProbe) => void = () => undefined
    api.probeAiModel.mockImplementation(
      () =>
        new Promise<AiProbe>((resolve) => {
          resolveProbe = resolve
        }),
    )
    mountPanel({ model: fixtureStreamingModel })
    await nextTick()

    findButton('开始测试')?.click()
    await nextTick()
    const signal = api.probeAiModel.mock.calls[0][2]?.signal as AbortSignal
    expect(signal.aborted).toBe(false)

    findButton('取消等待')?.click()
    await nextTick()
    expect(signal.aborted).toBe(true)
    expect(document.body.textContent).toContain('已取消等待本次测试结果')

    resolveProbe(fixtureProbePass)
    await flushPromises()
    await nextTick()
    expect(document.body.textContent).not.toContain('探测通过')
    expect(findButton('开始测试')).not.toBeNull()
  })

  it('R03：后端返回失败时展示错误信息且不伪装成功', async () => {
    api.probeAiModel.mockRejectedValue(
      Object.assign(new Error('上游响应超时'), { code: 504 }),
    )
    mountPanel({ model: fixtureStreamingModel })
    await nextTick()

    findButton('开始测试')?.click()
    await flushPromises()

    expect(document.body.textContent).toContain('上游响应超时')
    expect(document.body.textContent).not.toContain('探测通过')
  })

  it('R01：探测通过但缺少必要证据项时明确提示证据不完整', async () => {
    api.probeAiModel.mockResolvedValue({
      ...fixtureProbePass,
      modelRecordId: fixtureUnknownCapabilityModel.id,
      checks: [
        { name: 'TEXT', passed: true, detail: 'ok' },
        { name: 'STRUCTURED_JSON', passed: true, detail: 'ok' },
      ],
    })
    mountPanel({ model: fixtureUnknownCapabilityModel })
    await nextTick()

    findButton('开始测试')?.click()
    await flushPromises()

    expect(document.body.textContent).toContain('探测通过')
    expect(document.body.textContent).toContain('探测证据不完整')
    expect(document.body.textContent).toContain('流式输出')
    expect(document.body.textContent).not.toContain('已取得本用途要求的检查项证据')
  })

  it('受限渠道直接阻断测试并说明原因', async () => {
    mountPanel({ channel: fixtureRestrictedChannel })
    await nextTick()
    expect(document.body.textContent).toContain('用途受限')
    expect(findButton('开始测试')?.disabled).toBe(true)
  })
})
