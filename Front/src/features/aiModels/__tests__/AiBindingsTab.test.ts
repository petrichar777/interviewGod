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

// 关闭弹窗带离开过渡，重开时始终取最后一个对话框避免读到正在离开的节点
function activeDialog(): HTMLElement {
  const list = Array.from(document.querySelectorAll<HTMLElement>('[role="dialog"][aria-label="恢复配置"]'))
  const last = list[list.length - 1]
  if (!last) throw new Error('恢复弹窗未打开')
  return last
}

function dialogButtons(text: string): HTMLButtonElement[] {
  return Array.from(activeDialog().querySelectorAll<HTMLButtonElement>('button')).filter((item) =>
    item.textContent?.includes(text),
  )
}

function dialogButton(text: string): HTMLButtonElement | undefined {
  return Array.from(activeDialog().querySelectorAll<HTMLButtonElement>('button')).find(
    (item) => item.textContent?.trim() === text,
  )
}

function openPurposeRestore(label: string) {
  const card = Array.from(document.querySelectorAll('article')).find((el) =>
    el.querySelector('h3')?.textContent?.includes(label),
  )
  const button = card
    ? Array.from(card.querySelectorAll('button')).find((item) => item.textContent?.trim() === '恢复')
    : undefined
  if (!button) throw new Error(`找不到「${label}」的恢复按钮`)
  button.click()
}

async function checkLegacyConfirm() {
  const checkbox = activeDialog().querySelector<HTMLInputElement>('input[type="checkbox"]')
  if (!checkbox) throw new Error('找不到环境配置确认勾选框')
  checkbox.checked = true
  checkbox.dispatchEvent(new Event('change'))
  await nextTick()
}

async function closeRestoreDialog() {
  const cancel = dialogButton('取消')
  if (!cancel) throw new Error('找不到弹窗取消按钮')
  cancel.click()
  await flushPromises()
  await nextTick()
}

async function submitUnknownRestoreWithFailedRefresh() {
  openPurposeRestore('模拟面试')
  await flushPromises()
  await nextTick()
  await checkLegacyConfirm()
  const confirm = dialogButton('恢复环境默认')
  if (!confirm || confirm.disabled) throw new Error('恢复提交按钮未就绪')
  confirm.click()
  await flushPromises()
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

  it('P2-UNCONFIRMED：结果未知且回读失败后，切换恢复目标与选择历史记录不解除限制', async () => {
    api.listAiAudit.mockResolvedValue({ items: [historyAudit()], total: 1, page: 1, size: 100 })
    api.listAiBindings
      .mockReset()
      .mockResolvedValueOnce(fixtureBindings())
      .mockRejectedValue(new Error('读取最新配置失败'))
    api.restoreAiBinding.mockRejectedValue(new Error('网络连接失败，请检查网络后重试'))

    mountTab()
    await flushPromises()
    await nextTick()
    await submitUnknownRestoreWithFailedRefresh()

    expect(api.restoreAiBinding).toHaveBeenCalledTimes(1)
    expect(dialogButton('恢复环境默认')?.disabled).toBe(true)

    // 切到历史恢复：探测与确认恢复均不得在未确认状态下放行
    await selectOption('恢复目标', '从历史成功配置恢复')
    await flushPromises()
    const radio = activeDialog().querySelector<HTMLButtonElement>('[role="radio"]')
    if (!radio) throw new Error('找不到历史配置目标')
    radio.click()
    await flushPromises()
    await nextTick()

    expect(activeDialog().textContent).toContain('开始测试')
    expect(dialogButtons('开始测试')[0]?.disabled).toBe(true)
    expect(api.probeAiModel).not.toHaveBeenCalled()
    expect(dialogButton('确认恢复')?.disabled).toBe(true)
    // 选择历史目标清空通用 error 后，仍须保留未确认提示与重新读取入口
    expect(activeDialog().textContent).toContain('尚未成功读取最新配置')
    expect(dialogButtons('重新读取当前状态').length).toBeGreaterThan(0)

    // 切回环境默认并重新勾选确认：仍未回读成功，不能提交
    await selectOption('恢复目标', '恢复环境默认')
    await checkLegacyConfirm()
    expect(dialogButton('恢复环境默认')?.disabled).toBe(true)
    expect(api.restoreAiBinding).toHaveBeenCalledTimes(1)
  })

  it('P2-UNCONFIRMED：关闭弹窗重开同一用途仍保留未确认状态，回读成功后按新 revision 放行', async () => {
    const refreshed = fixtureBindings().map((item) =>
      item.purpose === 'INTERVIEW' ? { ...item, revision: 9, modelId: 'test-model-committed-rev9' } : item,
    )
    api.listAiBindings
      .mockReset()
      .mockResolvedValueOnce(fixtureBindings())
      .mockRejectedValueOnce(new Error('自动回读失败'))
      .mockResolvedValue(refreshed)
    api.restoreAiBinding
      .mockRejectedValueOnce(new Error('请求超时，请稍后重试'))
      .mockResolvedValueOnce(refreshed[0])

    mountTab()
    await flushPromises()
    await nextTick()
    await submitUnknownRestoreWithFailedRefresh()
    expect(dialogButton('恢复环境默认')?.disabled).toBe(true)

    await closeRestoreDialog()
    openPurposeRestore('模拟面试')
    await flushPromises()
    await nextTick()

    expect(activeDialog().textContent).toContain('尚未成功读取最新配置')
    await checkLegacyConfirm()
    expect(dialogButton('恢复环境默认')?.disabled).toBe(true)

    dialogButtons('重新读取当前状态')[0]?.click()
    await flushPromises()
    await nextTick()
    expect(activeDialog().textContent).toContain('已重新读取当前配置')
    expect(activeDialog().textContent).toContain('test-model-committed-rev9')
    expect(dialogButton('恢复环境默认')?.disabled).toBe(false)

    dialogButton('恢复环境默认')?.click()
    await flushPromises()
    await nextTick()
    expect(api.restoreAiBinding).toHaveBeenCalledTimes(2)
    expect(api.restoreAiBinding).toHaveBeenLastCalledWith('INTERVIEW', {
      auditId: null,
      probeId: null,
      revision: 9,
    })
  })

  it('P2-UNCONFIRMED：未确认状态按用途隔离，不影响其他用途恢复', async () => {
    const twoManaged = fixtureBindings().map((item) =>
      item.purpose === 'RESUME'
        ? {
            ...item,
            source: 'MANAGED' as const,
            effectiveSource: 'MANAGED' as const,
            modelRecordId: fixtureResumeModel.id,
            channelId: fixtureAllowedChannel.id,
            channelName: fixtureAllowedChannel.name,
            modelId: fixtureResumeModel.modelId,
            revision: 4,
          }
        : item,
    )
    api.listAiBindings
      .mockReset()
      .mockResolvedValueOnce(twoManaged)
      .mockRejectedValue(new Error('读取失败'))
    api.restoreAiBinding.mockRejectedValue(new Error('网络连接失败'))

    mountTab()
    await flushPromises()
    await nextTick()
    await submitUnknownRestoreWithFailedRefresh()
    expect(dialogButton('恢复环境默认')?.disabled).toBe(true)
    await closeRestoreDialog()

    // 打开简历优化的恢复弹窗：不受模拟面试未确认状态影响
    openPurposeRestore('简历优化')
    await flushPromises()
    await nextTick()
    expect(activeDialog().textContent).toContain('恢复「简历优化」配置')
    await checkLegacyConfirm()
    expect(dialogButton('恢复环境默认')?.disabled).toBe(false)
    await closeRestoreDialog()

    // 再打开模拟面试：未确认状态仍未被其他用途操作清除
    openPurposeRestore('模拟面试')
    await flushPromises()
    await nextTick()
    await checkLegacyConfirm()
    expect(dialogButton('恢复环境默认')?.disabled).toBe(true)
    expect(dialogButtons('重新读取当前状态').length).toBeGreaterThan(0)
    expect(api.restoreAiBinding).toHaveBeenCalledTimes(1)
  })

  it('P2-UNCONFIRMED：手动回读在途时关闭并打开其他用途，迟到响应不串改新弹窗 revision 与提示', async () => {
    const twoManaged = fixtureBindings().map((item) =>
      item.purpose === 'RESUME'
        ? {
            ...item,
            source: 'MANAGED' as const,
            effectiveSource: 'MANAGED' as const,
            modelRecordId: fixtureResumeModel.id,
            channelId: fixtureAllowedChannel.id,
            channelName: fixtureAllowedChannel.name,
            modelId: fixtureResumeModel.modelId,
            revision: 12,
          }
        : item,
    )
    const lateRefresh = twoManaged.map((item) =>
      item.purpose === 'INTERVIEW' ? { ...item, revision: 77 } : item,
    )
    let resolveLateRefresh: ((value: typeof twoManaged) => void) | undefined
    const latePromise = new Promise<typeof twoManaged>((resolve) => {
      resolveLateRefresh = resolve
    })

    api.listAiBindings
      .mockReset()
      .mockResolvedValueOnce(twoManaged)
      .mockRejectedValueOnce(new Error('自动回读失败'))
      .mockReturnValueOnce(latePromise)
      .mockResolvedValue(lateRefresh)
    api.restoreAiBinding
      .mockRejectedValueOnce(new Error('请求超时'))
      .mockResolvedValue({ ...lateRefresh[2], source: 'LEGACY' as const })

    mountTab()
    await flushPromises()
    await nextTick()
    await submitUnknownRestoreWithFailedRefresh()

    dialogButtons('重新读取当前状态')[0]?.click()
    await nextTick()
    const readingButton = dialogButtons('读取中')[0]
    expect(readingButton?.textContent).toContain('读取中')
    expect(readingButton?.disabled).toBe(true)
    await closeRestoreDialog()

    openPurposeRestore('简历优化')
    await flushPromises()
    await nextTick()
    expect(activeDialog().textContent).toContain('恢复「简历优化」配置')

    // 模拟面试的旧回读迟到返回：只更新共享绑定列表，不得把 revision=77 或提示写进简历弹窗
    resolveLateRefresh?.(lateRefresh)
    await flushPromises()
    await nextTick()
    expect(activeDialog().textContent).toContain('恢复「简历优化」配置')
    expect(activeDialog().textContent).not.toContain('已重新读取当前配置')

    await checkLegacyConfirm()
    expect(dialogButton('恢复环境默认')?.disabled).toBe(false)
    dialogButton('恢复环境默认')?.click()
    await flushPromises()
    expect(api.restoreAiBinding).toHaveBeenLastCalledWith('RESUME', {
      auditId: null,
      probeId: null,
      revision: 12,
    })
  })

  it('P2-UNCONFIRMED：页面顶部「刷新当前状态」成功读取最新配置后也解除未确认限制', async () => {
    const refreshed = fixtureBindings().map((item) =>
      item.purpose === 'INTERVIEW' ? { ...item, revision: 8 } : item,
    )
    api.listAiBindings
      .mockReset()
      .mockResolvedValueOnce(fixtureBindings())
      .mockRejectedValueOnce(new Error('自动回读失败'))
      .mockResolvedValue(refreshed)
    api.restoreAiBinding
      .mockRejectedValueOnce(new Error('网络连接失败'))
      .mockResolvedValueOnce(refreshed[0])

    mountTab()
    await flushPromises()
    await nextTick()
    await submitUnknownRestoreWithFailedRefresh()
    await closeRestoreDialog()

    const refreshPage = exactButton('刷新当前状态')
    if (!refreshPage) throw new Error('找不到页面刷新当前状态按钮')
    refreshPage.click()
    await flushPromises()
    await nextTick()

    openPurposeRestore('模拟面试')
    await flushPromises()
    await nextTick()
    await checkLegacyConfirm()
    expect(dialogButton('恢复环境默认')?.disabled).toBe(false)
    dialogButton('恢复环境默认')?.click()
    await flushPromises()
    expect(api.restoreAiBinding).toHaveBeenLastCalledWith('INTERVIEW', {
      auditId: null,
      probeId: null,
      revision: 8,
    })
  })

  it('P2-UNCONFIRMED：失败前已发出的旧页面刷新快照晚到，不得清除锁定或回退 revision', async () => {
    const freshAfterFailure = fixtureBindings().map((item) =>
      item.purpose === 'INTERVIEW' ? { ...item, revision: 10 } : item,
    )
    let resolveStaleLoad: ((value: ReturnType<typeof fixtureBindings>) => void) | undefined
    const staleLoadPromise = new Promise<ReturnType<typeof fixtureBindings>>((resolve) => {
      resolveStaleLoad = resolve
    })

    api.listAiBindings
      .mockReset()
      .mockResolvedValueOnce(fixtureBindings()) // 1 初次挂载（seq 1）
      .mockReturnValueOnce(staleLoadPromise) // 2 失败前发出的页面刷新（seq 2）
      .mockRejectedValueOnce(new Error('自动回读失败')) // 3 恢复失败后自动回读失败
      .mockResolvedValue(freshAfterFailure) // 4+ 手动重新读取成功
    api.restoreAiBinding
      .mockRejectedValueOnce(new Error('请求超时'))
      .mockResolvedValueOnce(freshAfterFailure[0])

    mountTab()
    await flushPromises()
    await nextTick()

    exactButton('刷新当前状态')?.click()
    await nextTick()
    expect(api.listAiBindings).toHaveBeenCalledTimes(2)

    await submitUnknownRestoreWithFailedRefresh()
    expect(activeDialog().textContent).toContain('尚未成功读取最新配置')
    expect(dialogButton('恢复环境默认')?.disabled).toBe(true)

    // 失败前发出的旧快照晚到（seq=2 不晚于锁定产生时的 readSeq=2）：不能清锁
    resolveStaleLoad?.(fixtureBindings())
    await flushPromises()
    await nextTick()
    expect(activeDialog().textContent).toContain('尚未成功读取最新配置')
    expect(dialogButton('恢复环境默认')?.disabled).toBe(true)

    // 失败之后新发起的读取（seq=4 > 2）成功后才解除锁定并采用新 revision
    dialogButtons('重新读取当前状态')[0]?.click()
    await flushPromises()
    await nextTick()
    expect(activeDialog().textContent).toContain('已重新读取当前配置')
    await checkLegacyConfirm()
    expect(dialogButton('恢复环境默认')?.disabled).toBe(false)
    dialogButton('恢复环境默认')?.click()
    await flushPromises()
    expect(api.restoreAiBinding).toHaveBeenLastCalledWith('INTERVIEW', {
      auditId: null,
      probeId: null,
      revision: 10,
    })
  })

  it('P2-UNCONFIRMED：手动回读在途时关窗重开同一用途，读取中状态保留且重读失败给出明确反馈', async () => {
    let rejectFirstManual: ((reason?: unknown) => void) | undefined
    const firstManual = new Promise<Awaited<ReturnType<typeof api.listAiBindings>>>((_, reject) => {
      rejectFirstManual = reject
    })
    const verified = fixtureBindings().map((item) =>
      item.purpose === 'INTERVIEW' ? { ...item, revision: 11 } : item,
    )
    api.listAiBindings
      .mockReset()
      .mockResolvedValueOnce(fixtureBindings())
      .mockRejectedValueOnce(new Error('自动回读失败'))
      .mockReturnValueOnce(firstManual)
      .mockResolvedValue(verified)
    api.restoreAiBinding.mockRejectedValue(new Error('网络连接失败'))

    mountTab()
    await flushPromises()
    await nextTick()
    await submitUnknownRestoreWithFailedRefresh()

    dialogButtons('重新读取当前状态')[0]?.click()
    await nextTick()
    expect(api.listAiBindings).toHaveBeenCalledTimes(3)

    await closeRestoreDialog()
    openPurposeRestore('模拟面试')
    await flushPromises()
    await nextTick()

    // openRestore 不得把仍在途的读取标记重置为 false，也不得并发再发一次读取
    const readingButton = dialogButtons('读取中')[0]
    expect(readingButton?.disabled).toBe(true)
    await checkLegacyConfirm()
    expect(dialogButton('恢复环境默认')?.disabled).toBe(true)
    expect(api.listAiBindings).toHaveBeenCalledTimes(3)

    // 第一次手动回读失败：给出本次重读失败反馈且保持锁定
    rejectFirstManual?.(new Error('第二次读取仍失败'))
    await flushPromises()
    await nextTick()
    expect(activeDialog().textContent).toContain('本次重新读取最新配置仍未成功')
    expect(dialogButton('恢复环境默认')?.disabled).toBe(true)

    // 再次重读成功：解除锁定
    dialogButtons('重新读取当前状态')[0]?.click()
    await flushPromises()
    await nextTick()
    expect(activeDialog().textContent).toContain('已重新读取当前配置')
    expect(dialogButton('恢复环境默认')?.disabled).toBe(false)
  })

  it('P2-UNCONFIRMED：旧手动回读晚失败不得覆盖更新的成功读取结果（不重复加锁）', async () => {
    let rejectOldManual: ((reason?: unknown) => void) | undefined
    const oldManual = new Promise<Awaited<ReturnType<typeof api.listAiBindings>>>((_, reject) => {
      rejectOldManual = reject
    })
    const freshList = fixtureBindings().map((item) =>
      item.purpose === 'INTERVIEW' ? { ...item, revision: 12 } : item,
    )
    api.listAiBindings
      .mockReset()
      .mockResolvedValueOnce(fixtureBindings()) // 1 挂载
      .mockRejectedValueOnce(new Error('自动回读失败')) // 2 失败后自动回读
      .mockReturnValueOnce(oldManual) // 3 旧手动回读（挂起）
      .mockResolvedValue(freshList) // 4 更新的页面刷新成功
    api.restoreAiBinding
      .mockRejectedValueOnce(new Error('网络连接失败'))
      .mockResolvedValueOnce(freshList[0])

    mountTab()
    await flushPromises()
    await nextTick()
    await submitUnknownRestoreWithFailedRefresh()

    dialogButtons('重新读取当前状态')[0]?.click()
    await nextTick()

    // 弹窗内「刷新当前状态」不可用（有顶部按钮），点击页面顶部刷新成功解除锁定并同步 revision=12
    exactButton('刷新当前状态')?.click()
    await flushPromises()
    await nextTick()
    expect(dialogButton('恢复环境默认')?.disabled).toBe(true) // legacyConfirmed 尚未勾选

    // 旧手动回读随后失败晚到：seq(3) < lastAppliedReadSeq(4)，不得重新加锁
    rejectOldManual?.(new Error('旧回读超时'))
    await flushPromises()
    await nextTick()
    expect(activeDialog().textContent).not.toContain('尚未成功读取最新配置')

    await checkLegacyConfirm()
    expect(dialogButton('恢复环境默认')?.disabled).toBe(false)
    dialogButton('恢复环境默认')?.click()
    await flushPromises()
    expect(api.restoreAiBinding).toHaveBeenLastCalledWith('INTERVIEW', {
      auditId: null,
      probeId: null,
      revision: 12,
    })
  })
})
