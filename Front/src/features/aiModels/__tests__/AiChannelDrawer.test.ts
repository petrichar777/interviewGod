import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import AiChannelDrawer from '../AiChannelDrawer.vue'
import type { AiChannel } from '@/api/modules/aiModels'
import { fixtureAllowedChannel, fixturePresets } from '../__fixtures__/aiModelFixtures'

const api = vi.hoisted(() => ({
  createAiChannel: vi.fn(),
  patchAiChannel: vi.fn(),
  rotateAiChannel: vi.fn(),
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
})

afterEach(() => {
  wrappers.forEach((wrapper) => wrapper.unmount())
  wrappers.length = 0
  vi.clearAllMocks()
  localStorage.clear()
  sessionStorage.clear()
  document.body.innerHTML = ''
  document.body.style.overflow = ''
  document.documentElement.style.overflow = ''
})

function mountDrawer(props: {
  open: boolean
  mode: 'create' | 'edit' | 'rotate'
  channel: AiChannel | null
}) {
  const wrapper = mount(AiChannelDrawer, {
    props: { ...props, presets: fixturePresets },
    attachTo: document.body,
  })
  wrappers.push(wrapper)
  return wrapper
}

function inputBySelector(selector: string) {
  const input = document.querySelector<HTMLInputElement>(selector)
  if (!input) throw new Error(`找不到输入框 ${selector}`)
  return input
}

async function typeInto(selector: string, value: string) {
  const input = inputBySelector(selector)
  input.value = value
  input.dispatchEvent(new Event('input'))
  await nextTick()
}

function clickButton(text: string) {
  const button = Array.from(document.querySelectorAll<HTMLButtonElement>('button')).find((item) =>
    item.textContent?.includes(text),
  )
  if (!button) throw new Error(`找不到按钮 ${text}`)
  button.click()
}

/**
 * B-04：API Key 只写、不存浏览器、关闭即清空；换 Key 走 rotate 新建候选且必须填新 Key。
 */
describe('渠道抽屉的 Key 生命周期', () => {
  it('提交只发送本次输入，且不写入 localStorage/sessionStorage', async () => {
    api.createAiChannel.mockResolvedValue(fixtureAllowedChannel)
    const wrapper = mountDrawer({ open: true, mode: 'create', channel: null })
    await nextTick()
    expect(document.body.textContent).toContain('404/405')

    await typeInto('#ai-channel-name', 'DeepSeek 主账号')
    await typeInto('#ai-channel-base-url', 'https://api.deepseek.example/v1')
    await typeInto('#ai-channel-key', 'TEST-ONLY-KEY')

    clickButton('保存渠道')
    await flushPromises()

    expect(api.createAiChannel).toHaveBeenCalledTimes(1)
    expect(api.createAiChannel.mock.calls[0][0]).toMatchObject({
      name: 'DeepSeek 主账号',
      baseUrl: 'https://api.deepseek.example/v1',
      apiKey: 'TEST-ONLY-KEY',
    })
    expect(localStorage.length).toBe(0)
    expect(sessionStorage.length).toBe(0)
    expect(wrapper.emitted('saved')).toBeTruthy()
    expect(wrapper.emitted('close')).toBeTruthy()
  })

  it('关闭抽屉后重新打开，Key 输入被清空且不回显', async () => {
    const wrapper = mountDrawer({ open: true, mode: 'create', channel: null })
    await nextTick()
    await typeInto('#ai-channel-key', 'TEST-ONLY-KEY')
    expect(inputBySelector('#ai-channel-key').value).toBe('TEST-ONLY-KEY')

    await wrapper.setProps({ open: false })
    await nextTick()
    await wrapper.setProps({ open: true })
    await nextTick()

    expect(inputBySelector('#ai-channel-key').value).toBe('')
    expect(document.body.textContent).not.toContain('TEST-ONLY-KEY')
  })

  it('换 Key/URL 未填新 Key 时拦截，不调用 rotate', async () => {
    mountDrawer({ open: true, mode: 'rotate', channel: fixtureAllowedChannel })
    await nextTick()

    clickButton('创建候选渠道')
    await flushPromises()
    expect(api.rotateAiChannel).not.toHaveBeenCalled()
    expect(document.body.textContent).toContain('请填写 API Key')

    await typeInto('#ai-channel-key', 'TEST-ONLY-NEW-KEY')
    clickButton('创建候选渠道')
    await flushPromises()

    expect(api.rotateAiChannel).toHaveBeenCalledTimes(1)
    expect(api.rotateAiChannel.mock.calls[0]).toEqual([
      fixtureAllowedChannel.id,
      expect.objectContaining({
        baseUrl: fixtureAllowedChannel.baseUrl,
        apiKey: 'TEST-ONLY-NEW-KEY',
        revision: fixtureAllowedChannel.revision,
      }),
    ])
  })

  it('提交失败时保留非秘密输入并立即清空 Key', async () => {
    api.createAiChannel.mockRejectedValue(Object.assign(new Error('版本冲突'), { code: 409 }))
    mountDrawer({ open: true, mode: 'create', channel: null })
    await nextTick()

    await typeInto('#ai-channel-name', '待重试渠道')
    await typeInto('#ai-channel-base-url', 'https://api.deepseek.example/v1')
    await typeInto('#ai-channel-key', 'TEST-ONLY-KEY')
    clickButton('保存渠道')
    await flushPromises()

    expect(inputBySelector('#ai-channel-name').value).toBe('待重试渠道')
    expect(inputBySelector('#ai-channel-key').value).toBe('')
    expect(document.body.textContent).toContain('已为你刷新当前值')
  })
})
