import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import AiBindingsTab from '../AiBindingsTab.vue'
import type { AiAuditItem, AiProbe } from '@/api/modules/aiModels'
import { showActionSuccessToast } from '@/utils/toast'
import {
  fixtureAllowedChannel,
  fixtureBindings,
  fixtureCatalog,
  fixtureProbePass,
  fixtureResumeModel,
  fixtureStreamingModel,
} from '../__fixtures__/aiModelFixtures'

const api = vi.hoisted(() => ({
  AI_PROBE_TIMEOUT_MS: 180000,
  listAiBindings: vi.fn(),
  listAiAudit: vi.fn(),
  listAiChannels: vi.fn(),
  getAiChannelCatalog: vi.fn(),
  restoreAiBinding: vi.fn(),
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

function historyAudit(overrides: Partial<AiAuditItem> = {}): AiAuditItem {
  return {
    id: 41,
    actorId: 1,
    action: 'BINDING_ACTIVATE',
    purpose: 'INTERVIEW',
    target: 'model:22',
    before: null,
    after: JSON.stringify({
      source: 'MANAGED',
      modelRecordId: fixtureResumeModel.id,
      channelId: fixtureAllowedChannel.id,
      channelName: fixtureAllowedChannel.name,
      modelId: fixtureResumeModel.modelId,
    }),
    result: 'SUCCESS',
    createdAt: '2026-12-20T08:00:00Z',
    ...overrides,
  }
}

beforeEach(() => {
  Object.defineProperty(HTMLElement.prototype, 'offsetParent', {
    configurable: true,
    get: () => document.body,
  })
  api.listAiBindings.mockResolvedValue(fixtureBindings())
  api.listAiAudit.mockResolvedValue({ items: [], total: 0, page: 1, size: 100 })
  api.listAiChannels.mockResolvedValue({
    items: [fixtureAllowedChannel],
    total: 1,
    page: 1,
    size: 100,
  })
  api.getAiChannelCatalog.mockResolvedValue(fixtureCatalog)
  api.probeAiModel.mockReset()
  api.restoreAiBinding.mockReset()
})

afterEach(() => {
  wrappers.forEach((wrapper) => wrapper.unmount())
  wrappers.length = 0
  vi.resetAllMocks()
  document.body.innerHTML = ''
  document.body.style.overflow = ''
  document.documentElement.style.overflow = ''
})

function mountTab() {
  const wrapper = mount(AiBindingsTab, { attachTo: document.body })
  wrappers.push(wrapper)
  return wrapper
}

function buttons(text: string) {
  return Array.from(document.querySelectorAll<HTMLButtonElement>('button')).filter((item) =>
    item.textContent?.includes(text),
  )
}

function exactButton(text: string): HTMLButtonElement | undefined {
  return Array.from(document.querySelectorAll<HTMLButtonElement>('button')).find(
    (item) => item.textContent?.trim() === text,
  )
}

function clickButton(text: string, options: { enabledOnly?: boolean } = {}) {
  const candidates = buttons(text).filter((item) => !options.enabledOnly || !item.disabled)
  const button = candidates[0]
  if (!button) throw new Error(`找不到可用按钮 ${text}`)
  button.click()
}

async function selectOption(ariaLabel: string, optionText: string) {
  const trigger = document.querySelector<HTMLButtonElement>(`button[aria-label="${ariaLabel}"]`)
  if (!trigger) throw new Error(`找不到下拉 ${ariaLabel}`)
  trigger.click()
  await nextTick()
  const option = Array.from(document.querySelectorAll<HTMLButtonElement>('[role="option"]')).find(
    (item) => item.textContent?.includes(optionText),
  )
  if (!option) throw new Error(`找不到选项 ${optionText}`)
  option.click()
  await nextTick()
}

describe('业务配置页签', () => {
  it('R05：总开关关闭时明确说明后台配置未生效，并禁止更换与恢复', async () => {
    api.listAiBindings.mockResolvedValue(
      fixtureBindings().map((binding) => ({
        ...binding,
        configEnabled: false,
        effectiveSource: 'LEGACY' as const,
      })),
    )
    mountTab()
    await flushPromises()
    await nextTick()

    const text = document.body.textContent || ''
    expect(text).toContain('配置管理总开关已关闭')
    expect(text).toContain('后台配置未生效')
    expect(text).toContain('后台已预置')
    expect(text).not.toContain('当前实际生效\n' + fixtureAllowedChannel.name)

    const switchButtons = buttons('更换')
    expect(switchButtons.length).toBeGreaterThan(0)
    expect(switchButtons.every((button) => button.disabled)).toBe(true)
    const restoreButtons = buttons('恢复')
    expect(restoreButtons.length).toBeGreaterThan(0)
    expect(restoreButtons.every((button) => button.disabled)).toBe(true)
  })

  it('R05：开关开启时按 effectiveSource 展示实际生效配置', async () => {
    mountTab()
    await flushPromises()
    await nextTick()

    const text = document.body.textContent || ''
    expect(text).not.toContain('配置管理总开关已关闭')
    expect(text).toContain(fixtureAllowedChannel.name)
    expect(text).toContain(fixtureStreamingModel.modelId)
    expect(buttons('更换').some((button) => !button.disabled)).toBe(true)
    expect(buttons('恢复').some((button) => !button.disabled)).toBe(true)
  })

  it('R02：恢复历史配置需重新探测并提交 auditId + probeId + revision', async () => {
    api.listAiAudit.mockResolvedValue({
      items: [
        historyAudit(),
        historyAudit({
          id: 42,
          after: JSON.stringify({
            source: 'MANAGED',
            modelRecordId: 99,
            channelId: fixtureAllowedChannel.id,
            channelName: '失败记录渠道',
            modelId: 'failed-model',
          }),
          result: 'FAILED',
        }),
        historyAudit({
          id: 43,
          action: 'CHANNEL_CREATE',
          target: 'channel:11',
          after: JSON.stringify({
            source: 'MANAGED',
            modelRecordId: 98,
            channelId: fixtureAllowedChannel.id,
            modelId: 'channel-op-model',
          }),
        }),
      ],
      total: 3,
      page: 1,
      size: 100,
    })
    const targetProbe: AiProbe = {
      ...fixtureProbePass,
      id: 33,
      modelRecordId: fixtureResumeModel.id,
      purpose: 'INTERVIEW',
    }
    api.probeAiModel.mockResolvedValue(targetProbe)
    api.restoreAiBinding.mockResolvedValue({
      purpose: 'INTERVIEW',
      source: 'MANAGED',
      effectiveSource: 'MANAGED',
      configEnabled: true,
      modelRecordId: fixtureResumeModel.id,
      channelId: fixtureAllowedChannel.id,
      channelName: fixtureAllowedChannel.name,
      modelId: fixtureResumeModel.modelId,
      revision: 4,
      updatedAt: '2026-12-23T10:00:00Z',
    })

    const wrapper = mountTab()
    await flushPromises()
    await nextTick()

    clickButton('恢复', { enabledOnly: true })
    await flushPromises()
    await nextTick()

    expect(document.body.textContent).toContain('恢复「模拟面试」配置')
    // 历史记录需成功、属于绑定操作且匹配当前用途：失败记录与渠道操作不应出现
    await selectOption('恢复目标', '从历史成功配置恢复')
    await flushPromises()
    await nextTick()

    const text = document.body.textContent || ''
    expect(text).toContain(fixtureResumeModel.modelId)
    expect(text).not.toContain('failed-model')
    expect(text).not.toContain('channel-op-model')

    // 选择恢复目标
    const targetButton = Array.from(document.querySelectorAll<HTMLButtonElement>('[role="radio"]')).find(
      (item) => item.textContent?.includes(fixtureResumeModel.modelId),
    )
    if (!targetButton) throw new Error('找不到历史恢复目标')
    targetButton.click()
    await flushPromises()
    await nextTick()

    expect(document.body.textContent).toContain('恢复目标：')
    const confirmBeforeProbe = buttons('确认恢复')[0]
    expect(confirmBeforeProbe?.disabled).toBe(true)

    clickButton('开始测试', { enabledOnly: true })
    await flushPromises()
    await nextTick()
    expect(api.probeAiModel).toHaveBeenCalledWith(
      fixtureResumeModel.id,
      { purpose: 'INTERVIEW' },
      expect.objectContaining({ signal: expect.any(AbortSignal) }),
    )

    const confirmAfterProbe = buttons('确认恢复')[0]
    expect(confirmAfterProbe?.disabled).toBe(false)
    confirmAfterProbe?.click()
    await flushPromises()
    await nextTick()

    expect(api.restoreAiBinding).toHaveBeenCalledWith('INTERVIEW', {
      auditId: 41,
      probeId: 33,
      revision: fixtureBindings()[0].revision,
    })
    expect(wrapper.emitted('changed')).toBeTruthy()
  })

  it('RR-01：恢复环境默认前说明进行基础可用性检测，成功后刷新来源并反馈检测通过', async () => {
    const legacyBinding = {
      purpose: 'INTERVIEW' as const,
      source: 'LEGACY' as const,
      effectiveSource: 'LEGACY' as const,
      configEnabled: true,
      modelRecordId: null,
      channelId: null,
      channelName: 'DeepSeek（环境配置）',
      modelId: 'deepseek-chat',
      revision: 4,
      updatedAt: '2026-12-24T10:00:00Z',
    }
    const legacyList = fixtureBindings().map((item) =>
      item.purpose === 'INTERVIEW' ? legacyBinding : item,
    )
    api.listAiBindings.mockResolvedValueOnce(fixtureBindings()).mockResolvedValue(legacyList)
    api.restoreAiBinding.mockResolvedValue(legacyBinding)

    const wrapper = mountTab()
    await flushPromises()
    await nextTick()

    clickButton('恢复', { enabledOnly: true })
    await flushPromises()
    await nextTick()

    const text = document.body.textContent || ''
    expect(text).toContain('恢复环境默认（恢复前进行基础可用性检测）')
    expect(text).toContain('网络连通、API Key 鉴权与短文本响应')
    expect(text).toContain('不保证长文本/流式/额度持续可用')
    expect(text).not.toContain('未经可用性验证')
    expect(text).not.toContain('应急恢复')
    expect(exactButton('恢复环境默认')?.disabled).toBe(true)

    const checkbox = document.querySelector<HTMLInputElement>('input[type="checkbox"]')
    if (!checkbox) throw new Error('找不到环境配置确认勾选框')
    checkbox.checked = true
    checkbox.dispatchEvent(new Event('change'))
    await nextTick()

    const confirm = exactButton('恢复环境默认')
    expect(confirm?.disabled).toBe(false)
    confirm?.click()
    await flushPromises()
    await nextTick()

    expect(api.restoreAiBinding).toHaveBeenCalledWith('INTERVIEW', {
      auditId: null,
      probeId: null,
      revision: fixtureBindings()[0].revision,
    })
    expect(showActionSuccessToast).toHaveBeenCalledWith(
      expect.stringContaining('基础可用性检测已通过'),
      'top-right',
    )
    // 重新读取列表后以服务端返回的实际来源为准：INTERVIEW 已回到环境默认，不再展示原后台模型
    const afterText = document.body.textContent || ''
    expect(afterText).toContain('配置来源：环境默认')
    expect(afterText).not.toContain(fixtureStreamingModel.modelId)
    expect(wrapper.emitted('changed')).toBeTruthy()
  })

  it.each([
    { code: 502, message: '环境配置验证失败：上游鉴权失败（上游 401 归为 502）', expected: '上游服务异常' },
    { code: 502, message: '环境配置验证失败：上游服务异常', expected: '上游服务异常' },
    { code: 429, message: '环境配置验证失败：上游限流', expected: '操作过于频繁' },
    { code: 504, message: '环境配置验证失败：上游响应超时', expected: '上游响应超时' },
  ])(
    'RRR-02：服务端明确拒绝恢复（$code）判定为未执行成功并刷新真实来源',
    async ({ code, message, expected }) => {
      api.restoreAiBinding.mockRejectedValue(Object.assign(new Error(message), { code }))
      const wrapper = mountTab()
      await flushPromises()
      await nextTick()

      clickButton('恢复', { enabledOnly: true })
      await flushPromises()
      const checkbox = document.querySelector<HTMLInputElement>('input[type="checkbox"]')
      if (!checkbox) throw new Error('找不到环境配置确认勾选框')
      checkbox.checked = true
      checkbox.dispatchEvent(new Event('change'))
      await nextTick()

      exactButton('恢复环境默认')?.click()
      await flushPromises()
      await nextTick()

      const text = document.body.textContent || ''
      expect(text).toContain(expected)
      expect(text).toContain('本次恢复未执行成功')
      expect(text).toContain('已刷新当前配置状态')
      expect(text).not.toContain('当前绑定保持不变')
      expect(text).toContain('配置来源：后台配置')
      expect(text).toContain(fixtureStreamingModel.modelId)
      expect(wrapper.emitted('changed')).toBeFalsy()
    },
  )

  it('RRR-02：恢复遇到 409 冲突时不声称绑定未变，刷新他人变更后的状态与 revision', async () => {
    const refreshedBindings = fixtureBindings().map((item) =>
      item.purpose === 'INTERVIEW'
        ? {
            ...item,
            source: 'LEGACY' as const,
            effectiveSource: 'LEGACY' as const,
            modelRecordId: null,
            channelName: '他人切到的环境配置',
            modelId: 'other-model-by-admin',
            revision: 8,
          }
        : item,
    )
    api.listAiBindings
      .mockResolvedValueOnce(fixtureBindings())
      .mockResolvedValueOnce(refreshedBindings)
    api.restoreAiBinding.mockRejectedValue(
      Object.assign(new Error('配置已被其他管理员修改，请刷新后重试'), { code: 409 }),
    )
    const wrapper = mountTab()
    await flushPromises()
    await nextTick()

    clickButton('恢复', { enabledOnly: true })
    await flushPromises()
    const checkbox = document.querySelector<HTMLInputElement>('input[type="checkbox"]')
    if (!checkbox) throw new Error('找不到环境配置确认勾选框')
    checkbox.checked = true
    checkbox.dispatchEvent(new Event('change'))
    await nextTick()

    exactButton('恢复环境默认')?.click()
    await flushPromises()
    await nextTick()

    expect(document.body.textContent).toContain('本次恢复未提交成功（配置冲突）')
    expect(document.body.textContent).toContain('当前配置可能已被其他操作更新')
    expect(document.body.textContent).not.toContain('当前绑定保持不变')
    expect(document.body.textContent).toContain('other-model-by-admin')
    expect(wrapper.emitted('changed')).toBeFalsy()

    // 再次提交验证已采用刷新后的 revision
    api.restoreAiBinding.mockRejectedValueOnce(
      Object.assign(new Error('配置已被其他管理员修改，请刷新后重试'), { code: 409 }),
    )
    exactButton('恢复环境默认')?.click()
    await flushPromises()
    expect(api.restoreAiBinding).toHaveBeenLastCalledWith('INTERVIEW', {
      auditId: null,
      probeId: null,
      revision: 8,
    })
  })

  it('RRR-02：客户端超时导致结果未知时，刷新后发现服务端已完成恢复，按最新真实状态展示', async () => {
    const committedLegacy = fixtureBindings().map((item) =>
      item.purpose === 'INTERVIEW'
        ? {
            ...item,
            source: 'LEGACY' as const,
            effectiveSource: 'LEGACY' as const,
            modelRecordId: null,
            channelName: 'DeepSeek（环境配置）',
            modelId: 'deepseek-committed-after-timeout',
            revision: 5,
          }
        : item,
    )
    api.listAiBindings.mockResolvedValueOnce(fixtureBindings()).mockResolvedValue(committedLegacy)
    api.restoreAiBinding.mockRejectedValue(new Error('请求超时，请稍后重试'))
    const wrapper = mountTab()
    await flushPromises()
    await nextTick()

    clickButton('恢复', { enabledOnly: true })
    await flushPromises()
    const checkbox = document.querySelector<HTMLInputElement>('input[type="checkbox"]')
    if (!checkbox) throw new Error('找不到环境配置确认勾选框')
    checkbox.checked = true
    checkbox.dispatchEvent(new Event('change'))
    await nextTick()

    exactButton('恢复环境默认')?.click()
    await flushPromises()
    await nextTick()

    const text = document.body.textContent || ''
    expect(text).toContain('本次恢复结果未知')
    expect(text).toContain('不能假定绑定未变')
    expect(text).toContain('已刷新当前配置状态')
    expect(text).toContain('deepseek-committed-after-timeout')
    expect(wrapper.emitted('changed')).toBeFalsy()
    expect(exactButton('恢复环境默认')?.disabled).toBe(false)
  })

  it('RRR-02：结果未知且无法自动读取最新状态时禁止重提，手动重新读取成功后再放行', async () => {
    const committedLegacy = fixtureBindings().map((item) =>
      item.purpose === 'INTERVIEW'
        ? { ...item, revision: 6 }
        : item,
    )
    api.listAiBindings
      .mockResolvedValueOnce(fixtureBindings())
      .mockRejectedValueOnce(new Error('读取失败'))
      .mockResolvedValue(committedLegacy)
    api.restoreAiBinding.mockRejectedValue(new Error('网络连接失败，请检查网络后重试'))
    mountTab()
    await flushPromises()
    await nextTick()

    clickButton('恢复', { enabledOnly: true })
    await flushPromises()
    const checkbox = document.querySelector<HTMLInputElement>('input[type="checkbox"]')
    if (!checkbox) throw new Error('找不到环境配置确认勾选框')
    checkbox.checked = true
    checkbox.dispatchEvent(new Event('change'))
    await nextTick()

    exactButton('恢复环境默认')?.click()
    await flushPromises()
    await nextTick()

    expect(document.body.textContent).toContain('本次恢复结果未知')
    expect(document.body.textContent).toContain('暂勿重复提交')
    expect(exactButton('恢复环境默认')?.disabled).toBe(true)

    clickButton('重新读取当前状态', { enabledOnly: true })
    await flushPromises()
    await nextTick()
    expect(document.body.textContent).toContain('已重新读取当前配置')
    expect(exactButton('恢复环境默认')?.disabled).toBe(false)
  })

  it('RRR-02：历史恢复失败（如探测过期 409）提示未提交成功并清空探测结果', async () => {
    api.listAiAudit.mockResolvedValue({ items: [historyAudit()], total: 1, page: 1, size: 100 })
    api.probeAiModel.mockResolvedValue({
      ...fixtureProbePass,
      id: 33,
      modelRecordId: fixtureResumeModel.id,
    })
    api.restoreAiBinding.mockRejectedValue(Object.assign(new Error('探测结果已过期，请重新测试'), { code: 409 }))

    mountTab()
    await flushPromises()
    await nextTick()

    clickButton('恢复', { enabledOnly: true })
    await flushPromises()
    await selectOption('恢复目标', '从历史成功配置恢复')
    await flushPromises()
    const targetButton = Array.from(document.querySelectorAll<HTMLButtonElement>('[role="radio"]')).find(
      (item) => item.textContent?.includes(fixtureResumeModel.modelId),
    )
    targetButton?.click()
    await flushPromises()
    clickButton('开始测试', { enabledOnly: true })
    await flushPromises()
    clickButton('确认恢复', { enabledOnly: true })
    await flushPromises()

    expect(api.restoreAiBinding).toHaveBeenCalledTimes(1)
    expect(document.body.textContent).toContain('探测结果已过期')
    expect(document.body.textContent).toContain('本次恢复未提交成功')
    expect(buttons('确认恢复')[0]?.disabled).toBe(true)
    // 主视图仍保持原绑定
    expect(document.body.textContent).toContain(fixtureStreamingModel.modelId)
  })
})
