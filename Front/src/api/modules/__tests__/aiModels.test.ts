import { beforeEach, describe, expect, it, vi } from 'vitest'
import type {
  CreateAiChannelRequest,
  RestoreAiBindingRequest,
  RotateAiChannelRequest,
  UpdateAiBindingRequest,
} from '../aiModels'
import {
  createAiChannel,
  createAiManualModel,
  getAiChannelCatalog,
  listAiAudit,
  listAiBindings,
  listAiChannels,
  listAiProviders,
  patchAiChannel,
  patchAiModel,
  probeAiModel,
  refreshAiChannelCatalog,
  restoreAiBinding,
  rotateAiChannel,
  updateAiBinding,
} from '../aiModels'

const http = vi.hoisted(() => ({
  get: vi.fn(async () => ({ data: { code: 0, message: 'ok', data: null } })),
  post: vi.fn(async () => ({ data: { code: 0, message: 'ok', data: null } })),
  put: vi.fn(async () => ({ data: { code: 0, message: 'ok', data: null } })),
  patch: vi.fn(async () => ({ data: { code: 0, message: 'ok', data: null } })),
}))

vi.mock('@/api/client', () => ({
  apiClient: http,
  unwrap: async (promise: Promise<unknown>) => {
    const response = (await promise) as { data: { data: unknown } }
    return response.data.data
  },
}))

const BASE = '/api/admin/ai'

beforeEach(() => {
  http.get.mockClear()
  http.post.mockClear()
  http.put.mockClear()
  http.patch.mockClear()
})

/**
 * B-02：请求方法、路径、参数必须与冻结契约一致。
 * 任何路径漂移都会让真实联调失败，因此逐条锁住。
 */
describe('AI 模型管理接口契约', () => {
  it('预设与渠道列表', async () => {
    await listAiProviders()
    expect(http.get).toHaveBeenCalledWith(`${BASE}/providers`)

    await listAiChannels({ q: 'deep', page: 2, size: 20 })
    expect(http.get).toHaveBeenCalledWith(`${BASE}/channels`, {
      params: { q: 'deep', page: 2, size: 20 },
    })
  })

  it('创建渠道只提交允许写入的字段', async () => {
    const body: CreateAiChannelRequest = {
      providerCode: 'DEEPSEEK',
      name: '主账号',
      baseUrl: 'https://api.deepseek.example/v1',
      apiKey: 'TEST-ONLY-KEY',
      channelType: 'OFFICIAL',
      billingType: 'PAYG',
      policyEvidence: '官方按量渠道',
    }
    await createAiChannel(body)
    expect(http.post).toHaveBeenCalledWith(`${BASE}/channels`, body)
  })

  it('编辑渠道不携带 URL / Key 字段', async () => {
    await patchAiChannel(7, { name: '改名', enabled: false, revision: 3 })
    expect(http.patch).toHaveBeenCalledWith(`${BASE}/channels/7`, {
      name: '改名',
      enabled: false,
      revision: 3,
    })
  })

  it('换 Key/URL 使用 rotate 新建候选', async () => {
    const body: RotateAiChannelRequest = {
      name: '主账号（新凭据）',
      baseUrl: 'https://api.deepseek.example/v1',
      apiKey: 'TEST-ONLY-KEY-2',
      revision: 3,
    }
    await rotateAiChannel(7, body)
    expect(http.post).toHaveBeenCalledWith(`${BASE}/channels/7/rotate`, body)
  })

  it('目录查询只读快照，刷新单独 POST 且放宽超时', async () => {
    await getAiChannelCatalog(7, { q: 'chat', page: 1, size: 20 })
    expect(http.get).toHaveBeenCalledWith(`${BASE}/channels/7/models`, {
      params: { q: 'chat', page: 1, size: 20 },
    })

    await refreshAiChannelCatalog(7)
    expect(http.post).toHaveBeenCalledWith(`${BASE}/channels/7/models/refresh`, null, {
      timeout: 60000,
    })
  })

  it('手工模型与模型启停', async () => {
    await createAiManualModel(7, { modelId: 'DeepSeek-Chat', displayName: '对话' })
    expect(http.post).toHaveBeenCalledWith(`${BASE}/channels/7/models`, {
      modelId: 'DeepSeek-Chat',
      displayName: '对话',
    })

    await patchAiModel(21, { enabled: false })
    expect(http.patch).toHaveBeenCalledWith(`${BASE}/models/21`, { enabled: false })

    await patchAiModel(22, { maxOutputTokens: 32768, metadataEvidence: '官方文档：输出上限 32768' })
    expect(http.patch).toHaveBeenLastCalledWith(`${BASE}/models/22`, {
      maxOutputTokens: 32768,
      metadataEvidence: '官方文档：输出上限 32768',
    })
  })

  it('探测提交用途并放宽等待上限（R03）', async () => {
    await probeAiModel(21, { purpose: 'RESUME' })
    expect(http.post).toHaveBeenCalledWith(
      `${BASE}/models/21/probe`,
      { purpose: 'RESUME' },
      { timeout: 180000 },
    )

    const controller = new AbortController()
    await probeAiModel(21, { purpose: 'INTERVIEW' }, { signal: controller.signal })
    expect(http.post).toHaveBeenLastCalledWith(
      `${BASE}/models/21/probe`,
      { purpose: 'INTERVIEW' },
      { timeout: 180000, signal: controller.signal },
    )
  })

  it('绑定读取、切换与恢复', async () => {
    await listAiBindings()
    expect(http.get).toHaveBeenCalledWith(`${BASE}/bindings`)

    const update: UpdateAiBindingRequest = { modelRecordId: 21, probeId: 31, revision: 3 }
    await updateAiBinding('INTERVIEW', update)
    expect(http.put).toHaveBeenCalledWith(`${BASE}/bindings/INTERVIEW`, update)

    const restore: RestoreAiBindingRequest = { auditId: null, probeId: null, revision: 3 }
    await restoreAiBinding('RESUME', restore)
    expect(http.post).toHaveBeenCalledWith(`${BASE}/bindings/RESUME/restore`, restore, {
      timeout: 60000,
      preserveBusinessErrorCode: true,
    })
  })

  it('操作记录按用途筛选分页', async () => {
    await listAiAudit({ purpose: 'QUESTION_GENERATE', page: 1, size: 20 })
    expect(http.get).toHaveBeenCalledWith(`${BASE}/audit`, {
      params: { purpose: 'QUESTION_GENERATE', page: 1, size: 20 },
    })
  })
})
