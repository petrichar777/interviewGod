import { apiClient, unwrap } from '@/api/client'

/**
 * AI 模型管理接口（M07-AI-01 / B-02）。
 *
 * 字段、路径与枚举严格对齐《面试达人-M07-AI模型管理设计与接口契约》第 6 节冻结契约：
 * - 路径前缀 /api/admin/ai，ADMIN 鉴权；id/revision 为数字；时间 ISO-8601，可空用 null。
 * - 列表统一 {items,total,page,size}（page 从 1 开始，size 1–100）。
 * - 不在此层做字段改名或含义补充；契约变化由主 Agent 统一更新后再同步。
 */
export type AiChannelType = 'OFFICIAL' | 'AGGREGATOR' | 'CUSTOM' | 'PLAN'
export type AiBillingType = 'PAYG' | 'SUBSCRIPTION' | 'UNKNOWN'
export type AiUsagePolicy = 'ALLOWED' | 'RESTRICTED' | 'UNKNOWN'
export type AiDiscoveryMode = 'ACCOUNT_API' | 'OFFICIAL_CATALOG' | 'MANUAL'
export type AiCatalogSource = 'ACCOUNT_API' | 'OFFICIAL_CATALOG' | 'MANUAL'
export type AiCatalogStatus = 'PRESENT' | 'MISSING' | 'UNKNOWN'
export type AiRefreshStatus = 'SUCCESS' | 'FAILED' | 'NOT_SUPPORTED' | 'NOT_RUN'
export type AiBindingSource = 'LEGACY' | 'MANAGED'
export type AiProbeStatus = 'PASS' | 'FAIL'

/** 五个实际生效用途，与后端 purpose 枚举一一对应 */
export type AiPurpose =
  | 'INTERVIEW'
  | 'INTERVIEW_REPORT'
  | 'RESUME'
  | 'QUESTION_GENERATE'
  | 'QUESTION_REVIEW'

export type AiProviderPreset = {
  code: string
  name: string
  channelType: AiChannelType
  billingType: AiBillingType
  baseUrlTemplate: string | null
  discoveryMode: AiDiscoveryMode
  docsUrl: string
  usagePolicy: AiUsagePolicy
  policyNote: string
}

export type AiChannel = {
  id: number
  providerCode: string
  name: string
  channelType: AiChannelType
  baseUrl: string
  protocol: string
  billingType: AiBillingType
  usagePolicy: AiUsagePolicy
  policyEvidence?: string | null
  hasKey: boolean
  keyHint: string | null
  enabled: boolean
  revision: number
  lastSuccessAt: string | null
  lastAttemptAt: string | null
  createdAt: string
  updatedAt: string
}

export type AiModel = {
  id: number
  channelId: number
  modelId: string
  displayName: string
  source: AiCatalogSource
  catalogStatus: AiCatalogStatus
  contextTokens: number | null
  maxOutputTokens: number | null
  streaming: boolean | null
  jsonMode: boolean | null
  /** 输出/上下文预算依据（如账号接口元数据或管理员填写的官方文档）；null 表示尚无依据 */
  metadataEvidence?: string | null
  enabled: boolean
  lastSeenAt: string | null
}

export type AiBinding = {
  purpose: AiPurpose
  /** 后台配置的绑定来源，不代表当前一定生效 */
  source: AiBindingSource
  /** 运行时实际生效来源：总开关关闭时恒为 LEGACY（后端 R05 新增字段，旧版未返回时按开启兼容） */
  effectiveSource?: AiBindingSource
  /** 后台配置总开关 ai.config.enabled（后端 R05 新增字段） */
  configEnabled?: boolean
  modelRecordId: number | null
  channelId: number | null
  channelName: string
  modelId: string
  revision: number
  updatedAt: string | null
}

export type AiProbeCheck = {
  name: string
  passed: boolean
  detail: string
}

export type AiProbe = {
  id: number
  modelRecordId: number
  purpose: AiPurpose
  status: AiProbeStatus
  checks: AiProbeCheck[]
  latencyMs: number
  errorCode: string | null
  createdAt: string
  expiresAt: string
}

export type AiCatalog = {
  items: AiModel[]
  total: number
  page: number
  size: number
  fetchedAt: string | null
  lastAttemptAt: string | null
  source: AiCatalogSource | null
  stale: boolean
  refreshStatus: AiRefreshStatus
  errorCode: string | null
}

export type AiAuditItem = {
  id: number
  actorId: number
  action: string
  purpose: AiPurpose | null
  target: string
  before: unknown
  after: unknown
  result: string
  createdAt: string
}

export type AiPage<T> = {
  items: T[]
  total: number
  page: number
  size: number
}

export type AiPageParams = {
  q?: string
  page?: number
  size?: number
}

export type CreateAiChannelRequest = {
  providerCode: string
  name: string
  baseUrl: string
  apiKey: string
  channelType: AiChannelType
  billingType: AiBillingType
  policyEvidence?: string
}

export type PatchAiChannelRequest = {
  name?: string
  enabled?: boolean
  revision: number
}

export type RotateAiChannelRequest = {
  name?: string
  baseUrl: string
  apiKey: string
  revision: number
}

export type CreateAiModelRequest = {
  modelId: string
  displayName?: string
  /** 可选：带官方依据的预算元数据；streaming/jsonMode 不允许手工填写 */
  contextTokens?: number
  maxOutputTokens?: number
  metadataEvidence?: string
}

export type PatchAiModelRequest = {
  enabled?: boolean
  contextTokens?: number
  maxOutputTokens?: number
  metadataEvidence?: string
}

export type ProbeAiModelRequest = {
  purpose: AiPurpose
}

export type ProbeAiModelOptions = {
  signal?: AbortSignal
}

export type UpdateAiBindingRequest = {
  modelRecordId: number
  probeId: number
  revision: number
}

export type RestoreAiBindingRequest = {
  auditId: number | null
  probeId: number | null
  revision: number
}

const BASE = '/api/admin/ai'

export function listAiProviders() {
  return unwrap<AiProviderPreset[]>(apiClient.get(`${BASE}/providers`))
}

export function listAiChannels(params: AiPageParams) {
  return unwrap<AiPage<AiChannel>>(apiClient.get(`${BASE}/channels`, { params }))
}

export function createAiChannel(body: CreateAiChannelRequest) {
  return unwrap<AiChannel>(apiClient.post(`${BASE}/channels`, body))
}

export function patchAiChannel(channelId: number, body: PatchAiChannelRequest) {
  return unwrap<AiChannel>(apiClient.patch(`${BASE}/channels/${channelId}`, body))
}

/** 复制渠道版本：新建候选，原渠道与已有绑定不动 */
export function rotateAiChannel(channelId: number, body: RotateAiChannelRequest) {
  return unwrap<AiChannel>(apiClient.post(`${BASE}/channels/${channelId}/rotate`, body))
}

/** 搜索已有目录快照/手工 ID，不触发上游请求 */
export function getAiChannelCatalog(channelId: number, params: AiPageParams) {
  return unwrap<AiCatalog>(apiClient.get(`${BASE}/channels/${channelId}/models`, { params }))
}

/** 主动同步上游目录；失败时返回保留快照的 FAILED 结果 */
export function refreshAiChannelCatalog(channelId: number) {
  return unwrap<AiCatalog>(
    apiClient.post(`${BASE}/channels/${channelId}/models/refresh`, null, { timeout: 60000 }),
  )
}

export function createAiManualModel(channelId: number, body: CreateAiModelRequest) {
  return unwrap<AiModel>(apiClient.post(`${BASE}/channels/${channelId}/models`, body))
}

/** 模型启停，或维护带官方依据的输出/上下文预算（streaming/jsonMode 不接受手工覆盖） */
export function patchAiModel(modelId: number, body: PatchAiModelRequest) {
  return unwrap<AiModel>(apiClient.patch(`${BASE}/models/${modelId}`, body))
}

/**
 * 探测等待时限：服务端会统一限制整体探测时长（probe-total-timeout-ms），
 * 前端等待必须明显长于服务端上限，避免服务端尚未返回就被客户端提前判超时。
 */
export const AI_PROBE_TIMEOUT_MS = 180000

/** 按用途探测；会消费少量上游额度，仅由管理员显式触发；支持取消等待 */
export function probeAiModel(
  modelId: number,
  body: ProbeAiModelRequest,
  options: ProbeAiModelOptions = {},
) {
  const config: { timeout: number; signal?: AbortSignal } = { timeout: AI_PROBE_TIMEOUT_MS }
  if (options.signal) config.signal = options.signal
  return unwrap<AiProbe>(apiClient.post(`${BASE}/models/${modelId}/probe`, body, config))
}

export function listAiBindings() {
  return unwrap<AiBinding[]>(apiClient.get(`${BASE}/bindings`))
}

export function updateAiBinding(purpose: AiPurpose, body: UpdateAiBindingRequest) {
  return unwrap<AiBinding>(apiClient.put(`${BASE}/bindings/${purpose}`, body))
}

export function restoreAiBinding(purpose: AiPurpose, body: RestoreAiBindingRequest) {
  return unwrap<AiBinding>(
    apiClient.post(`${BASE}/bindings/${purpose}/restore`, body, {
      timeout: 60000,
      preserveBusinessErrorCode: true,
    }),
  )
}

export function listAiAudit(params: { purpose?: AiPurpose; page?: number; size?: number }) {
  return unwrap<AiPage<AiAuditItem>>(apiClient.get(`${BASE}/audit`, { params }))
}
