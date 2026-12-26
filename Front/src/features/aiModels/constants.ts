import type {
  AiBillingType,
  AiBindingSource,
  AiCatalogSource,
  AiCatalogStatus,
  AiChannelType,
  AiDiscoveryMode,
  AiPurpose,
  AiRefreshStatus,
  AiUsagePolicy,
} from '@/api/modules/aiModels'

/** 五个实际生效用途的展示文案，顺序与业务配置页一致 */
export const AI_PURPOSES: AiPurpose[] = [
  'INTERVIEW',
  'INTERVIEW_REPORT',
  'RESUME',
  'QUESTION_GENERATE',
  'QUESTION_REVIEW',
]

export const AI_PURPOSE_META: Record<
  AiPurpose,
  { label: string; scene: string; requirement: string }
> = {
  INTERVIEW: {
    label: '模拟面试',
    scene: '预检、开场、追问、流式对话、提示、换问、反问、专项续练',
    requirement: '文本 + 流式输出 + 结构化 JSON 解析',
  },
  INTERVIEW_REPORT: {
    label: '面试报告',
    scene: '结束评估、参考答法、点评分类',
    requirement: '文本 + 结构化 JSON',
  },
  RESUME: {
    label: '简历优化',
    scene: '同步与异步简历优化',
    requirement: '原生 JSON mode + 输出上限 ≥ 32768，截断即失败',
  },
  QUESTION_GENERATE: {
    label: '题库生成',
    scene: '后台 AI 智能生成题目',
    requirement: '文本 / 结构化 JSON',
  },
  QUESTION_REVIEW: {
    label: 'AI 审核',
    scene: '题库草稿审核',
    requirement: '文本 / 结构化 JSON',
  },
}

export const CHANNEL_TYPE_LABEL: Record<AiChannelType, string> = {
  OFFICIAL: '官方',
  AGGREGATOR: '聚合',
  CUSTOM: '自定义中转',
  PLAN: '套餐',
}

export const BILLING_TYPE_LABEL: Record<AiBillingType, string> = {
  PAYG: '按量计费',
  SUBSCRIPTION: '套餐计费',
  UNKNOWN: '计费未知',
}

export const USAGE_POLICY_LABEL: Record<AiUsagePolicy, string> = {
  ALLOWED: '允许业务使用',
  RESTRICTED: '用途受限',
  UNKNOWN: '授权未知',
}

export const DISCOVERY_MODE_LABEL: Record<AiDiscoveryMode, string> = {
  ACCOUNT_API: '账号接口实时发现（/models）',
  OFFICIAL_CATALOG: '官方目录（非账号授权，非实时）',
  MANUAL: '手工维护（非实时）',
}

export const CATALOG_SOURCE_LABEL: Record<AiCatalogSource, string> = {
  ACCOUNT_API: '账号接口（实时）',
  OFFICIAL_CATALOG: '官方目录（非账号授权）',
  MANUAL: '手工添加',
}

export const CATALOG_STATUS_LABEL: Record<AiCatalogStatus, string> = {
  PRESENT: '在目录中',
  MISSING: '不在当前目录',
  UNKNOWN: '目录状态未知',
}

export const REFRESH_STATUS_LABEL: Record<AiRefreshStatus, string> = {
  SUCCESS: '同步成功',
  FAILED: '同步失败',
  NOT_SUPPORTED: '不支持实时目录',
  NOT_RUN: '尚未同步',
}

export const BINDING_SOURCE_LABEL: Record<AiBindingSource, string> = {
  LEGACY: '环境默认',
  MANAGED: '后台配置',
}

/** 目录缓存 TTL：超过该时长视为过期，进入页面时自动同步一次 */
export const CATALOG_TTL_MS = 5 * 60 * 1000
/** 手动刷新限频：同一渠道两次刷新最小间隔 */
export const CATALOG_REFRESH_COOLDOWN_MS = 30 * 1000
/** 探测结果有效期，与后端建议的 30 分钟一致 */
export const PROBE_TTL_MS = 30 * 60 * 1000
/** 简历用途要求的最小输出预算 */
export const RESUME_MIN_OUTPUT_TOKENS = 32768

/** 探测检查项名称到中文的映射，未知名保留原样 */
export const PROBE_CHECK_LABEL: Record<string, string> = {
  TEXT: '文本对话',
  STREAM: '流式输出',
  JSON_MODE: '原生 JSON mode',
  STRUCTURED_JSON: '结构化 JSON 解析',
  OUTPUT_BUDGET: '输出预算证据',
}
