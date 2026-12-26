import type {
  AiAuditItem,
  AiBinding,
  AiCatalog,
  AiChannel,
  AiModel,
  AiProbe,
  AiProviderPreset,
} from '@/api/modules/aiModels'

/**
 * 单元测试专用脱敏 fixture（B-08）。
 *
 * 仅允许被 *.test.ts 引用；生产代码不得 import 本文件。
 * 所有 Key / 账号均为占位字符串，不含真实凭据、真实模型可用性或真实上游响应。
 */
export const fixturePresets: AiProviderPreset[] = [
  {
    code: 'DEEPSEEK',
    name: 'DeepSeek 深度求索',
    channelType: 'OFFICIAL',
    billingType: 'PAYG',
    baseUrlTemplate: 'https://api.deepseek.com/v1',
    discoveryMode: 'ACCOUNT_API',
    docsUrl: 'https://api-docs.deepseek.com/api/list-models/',
    usagePolicy: 'ALLOWED',
    policyNote: '官方按量渠道，允许业务使用',
  },
  {
    code: 'ARK_AGENT_PLAN',
    name: '火山方舟 Agent Plan（个人版）',
    channelType: 'PLAN',
    billingType: 'SUBSCRIPTION',
    baseUrlTemplate: 'https://ark.cn-beijing.volces.com/api/plan/v3',
    discoveryMode: 'OFFICIAL_CATALOG',
    docsUrl: 'https://docs.volcengine.com/docs/ark/agent-plan-personal-other-tools',
    usagePolicy: 'RESTRICTED',
    policyNote: '个人版套餐限制文本生成用于 API 调用，禁止业务绑定与文本测试',
  },
]

export const fixtureAllowedChannel: AiChannel = {
  id: 11,
  providerCode: 'DEEPSEEK',
  name: 'DeepSeek 官方-主账号（测试）',
  channelType: 'OFFICIAL',
  baseUrl: 'https://api.deepseek.example/v1',
  protocol: 'OPENAI_CHAT',
  billingType: 'PAYG',
  usagePolicy: 'ALLOWED',
  policyEvidence: null,
  hasKey: true,
  keyHint: '…tst1',
  enabled: true,
  revision: 5,
  lastSuccessAt: '2026-12-21T08:00:00Z',
  lastAttemptAt: '2026-12-21T08:05:00Z',
  createdAt: '2026-12-20T02:00:00Z',
  updatedAt: '2026-12-21T08:00:00Z',
}

export const fixtureRestrictedChannel: AiChannel = {
  id: 12,
  providerCode: 'ARK_AGENT_PLAN',
  name: '方舟个人套餐（测试）',
  channelType: 'PLAN',
  baseUrl: 'https://ark.example.invalid/api/plan/v3',
  protocol: 'OPENAI_CHAT',
  billingType: 'SUBSCRIPTION',
  usagePolicy: 'RESTRICTED',
  policyEvidence: '官方套餐概览：个人版禁止业务 API 调用',
  hasKey: true,
  keyHint: '…tst2',
  enabled: true,
  revision: 2,
  lastSuccessAt: null,
  lastAttemptAt: null,
  createdAt: '2026-12-20T03:00:00Z',
  updatedAt: '2026-12-20T03:00:00Z',
}

export const fixtureUnknownPolicyChannel: AiChannel = {
  ...fixtureAllowedChannel,
  id: 13,
  providerCode: 'CUSTOM',
  name: '自定义中转（测试）',
  channelType: 'CUSTOM',
  baseUrl: 'https://relay.example.invalid/v1',
  usagePolicy: 'UNKNOWN',
  revision: 1,
}

export const fixtureStreamingModel: AiModel = {
  id: 21,
  channelId: fixtureAllowedChannel.id,
  modelId: 'test-chat-streaming',
  displayName: '测试对话模型',
  source: 'ACCOUNT_API',
  catalogStatus: 'PRESENT',
  contextTokens: 65536,
  maxOutputTokens: 8192,
  streaming: true,
  jsonMode: false,
  metadataEvidence: null,
  enabled: true,
  lastSeenAt: '2026-12-21T08:00:00Z',
}

export const fixtureResumeModel: AiModel = {
  id: 22,
  channelId: fixtureAllowedChannel.id,
  modelId: 'test-chat-json-long',
  displayName: '测试长输出 JSON 模型',
  source: 'ACCOUNT_API',
  catalogStatus: 'PRESENT',
  contextTokens: 131072,
  maxOutputTokens: 32768,
  streaming: true,
  jsonMode: true,
  metadataEvidence: 'ACCOUNT_API:/models',
  enabled: true,
  lastSeenAt: '2026-12-21T08:00:00Z',
}

export const fixtureUnknownCapabilityModel: AiModel = {
  id: 23,
  channelId: fixtureAllowedChannel.id,
  modelId: 'test-manual-unknown',
  displayName: '手工添加（能力未知）',
  source: 'MANUAL',
  catalogStatus: 'UNKNOWN',
  contextTokens: null,
  maxOutputTokens: null,
  streaming: null,
  jsonMode: null,
  metadataEvidence: null,
  enabled: true,
  lastSeenAt: null,
}

export const fixtureCatalog: AiCatalog = {
  items: [fixtureStreamingModel, fixtureResumeModel, fixtureUnknownCapabilityModel],
  total: 3,
  page: 1,
  size: 20,
  fetchedAt: '2026-12-21T08:00:00Z',
  lastAttemptAt: '2026-12-21T08:00:00Z',
  source: 'ACCOUNT_API',
  stale: false,
  refreshStatus: 'SUCCESS',
  errorCode: null,
}

export const fixtureCatalogNotSupported: AiCatalog = {
  ...fixtureCatalog,
  items: [],
  total: 0,
  fetchedAt: null,
  lastAttemptAt: '2026-12-21T09:00:00Z',
  source: null,
  stale: false,
  refreshStatus: 'NOT_SUPPORTED',
  errorCode: null,
}

export const fixtureCatalogFailed: AiCatalog = {
  ...fixtureCatalog,
  fetchedAt: null,
  lastAttemptAt: '2026-12-21T09:30:00Z',
  stale: true,
  refreshStatus: 'FAILED',
  errorCode: 'UPSTREAM_TIMEOUT',
}

export const fixtureLegacyBinding: AiBinding = {
  purpose: 'QUESTION_REVIEW',
  source: 'LEGACY',
  effectiveSource: 'LEGACY',
  configEnabled: true,
  modelRecordId: null,
  channelId: null,
  channelName: 'zhipu（环境默认）',
  modelId: 'glm-test',
  revision: 0,
  updatedAt: null,
}

export const fixtureManagedBinding: AiBinding = {
  purpose: 'INTERVIEW',
  source: 'MANAGED',
  effectiveSource: 'MANAGED',
  configEnabled: true,
  modelRecordId: fixtureStreamingModel.id,
  channelId: fixtureAllowedChannel.id,
  channelName: fixtureAllowedChannel.name,
  modelId: fixtureStreamingModel.modelId,
  revision: 3,
  updatedAt: '2026-12-21T08:10:00Z',
}

export function fixtureBindings(): AiBinding[] {
  const purposes = [
    'INTERVIEW',
    'INTERVIEW_REPORT',
    'RESUME',
    'QUESTION_GENERATE',
    'QUESTION_REVIEW',
  ] as const
  return purposes.map((purpose) =>
    purpose === 'INTERVIEW' ? fixtureManagedBinding : { ...fixtureLegacyBinding, purpose },
  )
}

export const fixtureProbePass: AiProbe = {
  id: 31,
  modelRecordId: fixtureStreamingModel.id,
  purpose: 'INTERVIEW',
  status: 'PASS',
  checks: [
    { name: 'TEXT', passed: true, detail: '返回可解析文本' },
    { name: 'STREAM', passed: true, detail: '流式增量与终止事件正常' },
    { name: 'STRUCTURED_JSON', passed: true, detail: '可解析结构化 JSON' },
  ],
  latencyMs: 820,
  errorCode: null,
  createdAt: '2026-12-21T08:20:00Z',
  expiresAt: '2099-12-21T08:50:00Z',
}

/** 简历用途探测：必须包含 JSON_MODE 与 OUTPUT_BUDGET 通过证据 */
export const fixtureResumeProbePass: AiProbe = {
  id: 32,
  modelRecordId: fixtureResumeModel.id,
  purpose: 'RESUME',
  status: 'PASS',
  checks: [
    { name: 'TEXT', passed: true, detail: '返回可解析文本' },
    { name: 'STRUCTURED_JSON', passed: true, detail: '可解析结构化 JSON' },
    { name: 'JSON_MODE', passed: true, detail: '原生 JSON mode 可用' },
    { name: 'OUTPUT_BUDGET', passed: true, detail: '官方输出上限 32768 满足 ≥32768' },
  ],
  latencyMs: 1180,
  errorCode: null,
  createdAt: '2026-12-21T08:25:00Z',
  expiresAt: '2099-12-21T08:55:00Z',
}

export const fixtureAuditItems: AiAuditItem[] = [
  {
    id: 41,
    actorId: 1,
    action: 'BIND_SWITCH',
    purpose: 'INTERVIEW',
    target: 'purpose=INTERVIEW',
    before: { source: 'LEGACY', modelId: 'legacy-test', apiKey: 'must-not-render' },
    after: { source: 'MANAGED', channelName: fixtureAllowedChannel.name, modelId: fixtureStreamingModel.modelId },
    result: 'SUCCESS',
    createdAt: '2026-12-21T08:20:00Z',
  },
  {
    id: 42,
    actorId: 1,
    action: 'CHANNEL_DISABLE',
    purpose: null,
    target: 'channel=12',
    before: { enabled: true },
    after: { enabled: false },
    result: 'FAILED',
    createdAt: '2026-12-21T09:00:00Z',
  },
]
