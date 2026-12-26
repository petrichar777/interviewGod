import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import AiBindingDrawer from '../AiBindingDrawer.vue'
import type { AiBinding } from '@/api/modules/aiModels'
import {
  fixtureAllowedChannel,
  fixtureBindings,
  fixtureCatalog,
  fixtureManagedBinding,
  fixtureProbePass,
  fixtureRestrictedChannel,
  fixtureResumeModel,
  fixtureStreamingModel,
  fixtureUnknownCapabilityModel,
} from '../__fixtures__/aiModelFixtures'

const api = vi.hoisted(() => ({
  AI_PROBE_TIMEOUT_MS: 180000,
  listAiChannels: vi.fn(),
  getAiChannelCatalog: vi.fn(),
  updateAiBinding: vi.fn(),
  probeAiModel: vi.fn(),
}))

vi.mock('@/api/modules/aiModels', () => api)
vi.mock('@/utils/toast', () => ({
  showActionSuccessToast: vi.fn(),
  showErrorToast: vi.fn(),
  showSuccessToast: vi.fn(),
  showWarningToast: vi.fn(),
}))

const wrappers: Array<ReturnType<typeof mount>> = []

beforeEach(() => {
  Object.defineProperty(HTMLElement.prototype, 'offsetParent', {
    configurable: true,
    get: () => document.body,
  })
  api.listAiChannels.mockResolvedValue({
    items: [fixtureAllowedChannel, fixtureRestrictedChannel],
    total: 2,
    page: 1,
    size: 100,
  })
  api.getAiChannelCatalog.mockResolvedValue(fixtureCatalog)
})

afterEach(() => {
  wrappers.forEach((wrapper) => wrapper.unmount())
  wrappers.length = 0
  vi.clearAllMocks()
  document.body.innerHTML = ''
  document.body.style.overflow = ''
  document.documentElement.style.overflow = ''
})

function mountDrawer(binding: AiBinding) {
  const wrapper = mount(AiBindingDrawer, {
    props: { open: true, purpose: binding.purpose, binding },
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

function clickButton(text: string) {
  const button = findButton(text)
  if (!button) throw new Error(`找不到按钮 ${text}`)
  button.click()
}

/**
 * B-06：受限渠道阻断探测；409 时刷新当前值、要求重新测试，且不关闭抽屉。
 */
describe('绑定切换抽屉', () => {
  it('受限渠道禁止探测，并说明原因', async () => {
    const binding: AiBinding = {
      ...fixtureManagedBinding,
      channelId: fixtureRestrictedChannel.id,
      channelName: fixtureRestrictedChannel.name,
      revision: 2,
    }
    mountDrawer(binding)
    await flushPromises()
    await nextTick()

    expect(document.body.textContent).toContain('用途受限')
    expect(document.body.textContent).toContain('当前生效')
    const probeButton = findButton('开始测试')
    expect(probeButton).not.toBeNull()
    expect(probeButton?.disabled).toBe(true)
  })

  it('探测通过后提交使用服务器 probeId 与 revision；409 刷新并清空探测结果', async () => {
    api.probeAiModel.mockResolvedValue(fixtureProbePass)
    api.updateAiBinding.mockRejectedValue(Object.assign(new Error('配置版本冲突'), { code: 409 }))

    const wrapper = mountDrawer(fixtureManagedBinding)
    await flushPromises()
    await nextTick()

    // 自动选中当前绑定渠道，加载目录后选择候选模型
    clickButton(fixtureStreamingModel.modelId)
    await nextTick()
    expect(document.body.textContent).toContain('切换后')

    clickButton('开始测试')
    await flushPromises()
    expect(api.probeAiModel).toHaveBeenCalledTimes(1)
    const probeCall = api.probeAiModel.mock.calls[0]
    expect(probeCall[0]).toBe(fixtureStreamingModel.id)
    expect(probeCall[1]).toEqual({ purpose: 'INTERVIEW' })
    expect(probeCall[2]?.signal).toBeInstanceOf(AbortSignal)
    expect(document.body.textContent).toContain('探测通过')

    clickButton('确认切换')
    await flushPromises()

    expect(api.updateAiBinding).toHaveBeenCalledWith('INTERVIEW', {
      modelRecordId: fixtureStreamingModel.id,
      probeId: fixtureProbePass.id,
      revision: fixtureManagedBinding.revision,
    })
    expect(wrapper.emitted('conflict')).toBeTruthy()
    expect(wrapper.emitted('close')).toBeFalsy()
    expect(document.body.textContent).toContain('已为你刷新当前值')
    expect(findButton('确认切换')?.disabled).toBe(true)
  })

  it('尚未探测时不提交，并提示先测试', async () => {
    const wrapper = mountDrawer(fixtureBindings()[0])
    await flushPromises()
    await nextTick()

    clickButton(fixtureStreamingModel.modelId)
    await nextTick()
    clickButton('确认切换')
    await flushPromises()

    expect(api.updateAiBinding).not.toHaveBeenCalled()
    expect(wrapper.emitted('changed')).toBeFalsy()
    expect(document.body.textContent).toContain('未通过、证据不完整或已过期')
  })

  it('R01：未知流式能力的手工模型可进入测试，不再被死锁', async () => {
    mountDrawer(fixtureManagedBinding)
    await flushPromises()
    await nextTick()

    clickButton(fixtureUnknownCapabilityModel.modelId)
    await nextTick()

    expect(document.body.textContent).toContain('流式能力未知')
    const probeButton = findButton('开始测试')
    expect(probeButton).not.toBeNull()
    expect(probeButton?.disabled).toBe(false)
  })

  it('RV-03：能力标记为不支持的模型仍可重测，取得通过证据后可提交绑定', async () => {
    const flaggedModel = {
      ...fixtureStreamingModel,
      id: 24,
      modelId: 'test-chat-streaming-flagged-false',
      streaming: false,
    }
    api.getAiChannelCatalog.mockResolvedValue({
      ...fixtureCatalog,
      items: [flaggedModel],
      total: 1,
    })
    api.probeAiModel.mockResolvedValue({
      ...fixtureProbePass,
      id: 35,
      modelRecordId: flaggedModel.id,
    })
    api.updateAiBinding.mockResolvedValue(fixtureManagedBinding)

    mountDrawer(fixtureManagedBinding)
    await flushPromises()
    await nextTick()

    clickButton(flaggedModel.modelId)
    await nextTick()
    expect(document.body.textContent).toContain('当前标记为不支持')
    const probeButton = findButton('开始测试')
    expect(probeButton).not.toBeNull()
    expect(probeButton?.disabled).toBe(false)

    probeButton?.click()
    await flushPromises()
    await nextTick()
    expect(document.body.textContent).toContain('探测通过')

    const confirm = findButton('确认切换')
    expect(confirm).not.toBeNull()
    expect(confirm?.disabled).toBe(false)
    confirm?.click()
    await flushPromises()
    expect(api.updateAiBinding).toHaveBeenCalledWith('INTERVIEW', {
      modelRecordId: flaggedModel.id,
      probeId: 35,
      revision: fixtureManagedBinding.revision,
    })
  })

  it('R09：搜索时慢响应返回不会覆盖后发起的新结果', async () => {
    let resolveOld: (value: unknown) => void = () => undefined
    const oldRequest = new Promise((resolve) => {
      resolveOld = resolve
    })
    api.getAiChannelCatalog
      .mockImplementationOnce(() => oldRequest)
      .mockResolvedValueOnce({
        ...fixtureCatalog,
        items: [fixtureResumeModel],
        total: 1,
      })

    mountDrawer(fixtureManagedBinding)
    await flushPromises()
    await nextTick()
    expect(api.getAiChannelCatalog).toHaveBeenCalledTimes(1)

    const searchInput = document.querySelector<HTMLInputElement>('#ai-binding-model-search')
    if (!searchInput) throw new Error('找不到模型筛选输入框')
    searchInput.value = 'json'
    searchInput.dispatchEvent(new Event('input'))
    await nextTick()
    await new Promise((resolve) => setTimeout(resolve, 420))
    await flushPromises()

    expect(api.getAiChannelCatalog).toHaveBeenCalledTimes(2)
    expect(
      Array.from(document.querySelectorAll('[role="radio"]')).map((item) => item.textContent),
    ).toContainEqual(expect.stringContaining(fixtureResumeModel.modelId))

    resolveOld({
      ...fixtureCatalog,
      items: [fixtureStreamingModel],
      total: 1,
    })
    await flushPromises()
    await nextTick()

    const radios = Array.from(document.querySelectorAll('[role="radio"]')).map((item) => item.textContent)
    expect(radios.some((item) => item?.includes(fixtureResumeModel.modelId))).toBe(true)
    expect(radios.some((item) => item?.includes(fixtureStreamingModel.modelId))).toBe(false)
  })
})
