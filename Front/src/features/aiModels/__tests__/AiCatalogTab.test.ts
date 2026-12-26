import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import AiCatalogTab from '../AiCatalogTab.vue'
import {
  fixtureAllowedChannel,
  fixtureCatalog,
  fixtureCatalogNotSupported,
  fixturePresets,
  fixtureRestrictedChannel,
  fixtureResumeModel,
  fixtureStreamingModel,
  fixtureUnknownCapabilityModel,
} from '../__fixtures__/aiModelFixtures'

const api = vi.hoisted(() => ({
  listAiProviders: vi.fn(),
  listAiChannels: vi.fn(),
  getAiChannelCatalog: vi.fn(),
  refreshAiChannelCatalog: vi.fn(),
  createAiManualModel: vi.fn(),
  patchAiModel: vi.fn(),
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
  api.listAiProviders.mockResolvedValue(fixturePresets)
  api.listAiChannels.mockResolvedValue({
    items: [fixtureAllowedChannel],
    total: 1,
    page: 1,
    size: 100,
  })
})

afterEach(() => {
  wrappers.forEach((wrapper) => wrapper.unmount())
  wrappers.length = 0
  vi.clearAllMocks()
  document.body.innerHTML = ''
})

function mountTab() {
  const wrapper = mount(AiCatalogTab, { attachTo: document.body })
  wrappers.push(wrapper)
  return wrapper
}

async function typeSearch(value: string) {
  const input = document.querySelector<HTMLInputElement>('#ai-catalog-search')
  if (!input) throw new Error('找不到目录搜索框')
  input.value = value
  input.dispatchEvent(new Event('input'))
  await nextTick()
}

/**
 * B-05：目录不支持 / 失败 / 未知能力必须区分；过期响应不得覆盖新结果；符合 TTL 才自动同步。
 */
describe('模型目录页签', () => {
  it('不支持实时目录时明确说明，且不自动刷新', async () => {
    api.getAiChannelCatalog.mockResolvedValue({
      ...fixtureCatalogNotSupported,
      items: [fixtureUnknownCapabilityModel],
      total: 1,
    })
    mountTab()
    await flushPromises()
    await nextTick()

    expect(document.body.textContent).toContain('不支持实时目录')
    expect(api.refreshAiChannelCatalog).not.toHaveBeenCalled()
    // 未知能力不能显示为支持
    expect(document.body.textContent).toContain('流式：未知')
    expect(document.body.textContent).not.toContain('流式：支持')
  })

  it('目录同步失败时保留快照并标记过期', async () => {
    const failedCatalog = {
      ...fixtureCatalog,
      refreshStatus: 'FAILED' as const,
      stale: true,
      errorCode: 'UPSTREAM_TIMEOUT',
    }
    api.getAiChannelCatalog.mockResolvedValue(failedCatalog)
    // 快照已过期会触发一次自动同步，这里模拟上游仍失败、保留快照
    api.refreshAiChannelCatalog.mockResolvedValue(failedCatalog)
    mountTab()
    await flushPromises()
    await nextTick()

    expect(document.body.textContent).toContain('目录同步失败')
    expect(document.body.textContent).toContain('快照已过期')
    expect(document.body.textContent).toContain(fixtureStreamingModel.modelId)
  })

  it('搜索后旧请求返回不会覆盖新结果', async () => {
    let resolveFirst: (value: unknown) => void = () => undefined
    const first = new Promise((resolve) => {
      resolveFirst = resolve
    })
    api.getAiChannelCatalog
      .mockImplementationOnce(() => first)
      .mockResolvedValueOnce({
        ...fixtureCatalog,
        items: [fixtureResumeModel],
        total: 1,
      })

    mountTab()
    await flushPromises()
    await nextTick()
    expect(api.getAiChannelCatalog).toHaveBeenCalledTimes(1)

    await typeSearch('json')
    // 搜索防抖 350ms 后才发起第二次请求
    await new Promise((resolve) => setTimeout(resolve, 420))
    await flushPromises()
    expect(api.getAiChannelCatalog).toHaveBeenCalledTimes(2)
    expect(document.body.textContent).toContain(fixtureResumeModel.modelId)

    resolveFirst({
      ...fixtureCatalog,
      items: [fixtureStreamingModel],
      total: 1,
    })
    await flushPromises()
    await nextTick()

    expect(document.body.textContent).toContain(fixtureResumeModel.modelId)
    expect(document.body.textContent).not.toContain(fixtureStreamingModel.modelId)
  })

  it('快照超过 TTL 时自动同步一次', async () => {
    api.getAiChannelCatalog.mockResolvedValue({
      ...fixtureCatalog,
      fetchedAt: '2020-01-01T00:00:00Z',
      lastAttemptAt: '2020-01-01T00:00:00Z',
    })
    api.refreshAiChannelCatalog.mockResolvedValue({
      ...fixtureCatalog,
      fetchedAt: new Date().toISOString(),
      refreshStatus: 'SUCCESS',
    })

    mountTab()
    await flushPromises()
    await nextTick()

    expect(api.refreshAiChannelCatalog).toHaveBeenCalledTimes(1)
    expect(api.refreshAiChannelCatalog).toHaveBeenCalledWith(fixtureAllowedChannel.id)
  })

  it('R04：受限套餐渠道仍可同步目录，但明确标注仅作配置资料且目录不代表可调用', async () => {
    api.listAiChannels.mockResolvedValue({
      items: [fixtureRestrictedChannel],
      total: 1,
      page: 1,
      size: 100,
    })
    const freshAt = new Date().toISOString()
    api.getAiChannelCatalog.mockResolvedValue({
      ...fixtureCatalog,
      items: [fixtureResumeModel],
      total: 1,
      fetchedAt: freshAt,
      lastAttemptAt: freshAt,
    })
    mountTab()
    await flushPromises()
    await nextTick()

    const syncButton = Array.from(document.querySelectorAll<HTMLButtonElement>('button')).find(
      (item) => item.textContent?.includes('同步目录'),
    )
    expect(syncButton).toBeTruthy()
    expect(syncButton?.disabled ?? false).toBe(false)
    const text = document.body.textContent || ''
    expect(text).toContain('仅可查看/同步目录作配置资料')
    expect(text).toContain('目录来源：该渠道账号接口实时同步')
    expect(text).toContain('不代表允许业务调用')
  })

  it('R01：维护输出预算必须填写官方依据，保存后提交 PATCH', async () => {
    api.getAiChannelCatalog.mockResolvedValue(fixtureCatalog)
    api.patchAiModel.mockResolvedValue({
      ...fixtureUnknownCapabilityModel,
      maxOutputTokens: 32768,
      metadataEvidence: '官方文档：max_output_tokens=32768',
    })
    mountTab()
    await flushPromises()
    await nextTick()

    const modelRow = Array.from(document.querySelectorAll<HTMLTableRowElement>('tr')).find((row) =>
      row.textContent?.includes(fixtureUnknownCapabilityModel.modelId),
    )
    const budgetButton = modelRow
      ? Array.from(modelRow.querySelectorAll<HTMLButtonElement>('button')).find((item) =>
          item.textContent?.includes('编辑预算'),
        )
      : null
    if (!budgetButton) throw new Error('找不到编辑预算按钮')
    budgetButton.click()
    await nextTick()

    const outputInput = document.querySelector<HTMLInputElement>('#ai-budget-output')
    const evidenceInput = document.querySelector<HTMLTextAreaElement>('#ai-budget-evidence')
    if (!outputInput || !evidenceInput) throw new Error('找不到预算输入框')
    outputInput.value = '32768'
    outputInput.dispatchEvent(new Event('input'))
    await nextTick()

    const saveButton = Array.from(document.querySelectorAll<HTMLButtonElement>('button')).find(
      (item) => item.textContent?.includes('保存预算元数据'),
    )
    if (!saveButton) throw new Error('找不到保存预算按钮')
    saveButton.click()
    await nextTick()
    expect(api.patchAiModel).not.toHaveBeenCalled()
    expect(document.body.textContent).toContain('必须填写官方依据')

    evidenceInput.value = '官方文档：max_output_tokens=32768'
    evidenceInput.dispatchEvent(new Event('input'))
    await nextTick()
    saveButton.click()
    await flushPromises()

    expect(api.patchAiModel).toHaveBeenCalledWith(fixtureUnknownCapabilityModel.id, {
      maxOutputTokens: 32768,
      metadataEvidence: '官方文档：max_output_tokens=32768',
    })
  })

  it('手工添加模型只提交 modelId 与可选显示名', async () => {
    api.getAiChannelCatalog.mockResolvedValue(fixtureCatalog)
    api.createAiManualModel.mockResolvedValue(fixtureUnknownCapabilityModel)
    mountTab()
    await flushPromises()
    await nextTick()

    const idInput = document.querySelector<HTMLInputElement>('input[aria-label="手工模型 ID"]')
    const nameInput = document.querySelector<HTMLInputElement>('input[aria-label="模型显示名"]')
    if (!idInput || !nameInput) throw new Error('找不到手工添加输入框')
    idInput.value = 'DeepSeek-Chat'
    idInput.dispatchEvent(new Event('input'))
    nameInput.value = '对话模型'
    nameInput.dispatchEvent(new Event('input'))
    await nextTick()

    const submit = Array.from(document.querySelectorAll<HTMLButtonElement>('button')).find(
      (item) => item.textContent?.trim() === '添加',
    )
    if (!submit) throw new Error('找不到添加上游模型按钮')
    submit.click()
    await flushPromises()

    expect(api.createAiManualModel).toHaveBeenCalledWith(fixtureAllowedChannel.id, {
      modelId: 'DeepSeek-Chat',
      displayName: '对话模型',
    })
  })
})
