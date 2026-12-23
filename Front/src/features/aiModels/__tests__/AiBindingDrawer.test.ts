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
  fixtureStreamingModel,
} from '../__fixtures__/aiModelFixtures'

const api = vi.hoisted(() => ({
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
    expect(api.probeAiModel).toHaveBeenCalledWith(fixtureStreamingModel.id, { purpose: 'INTERVIEW' })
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
    expect(document.body.textContent).toContain('未通过或已过期')
  })
})
