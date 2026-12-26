import type { AiChannel, AiModel, AiProbe, AiPurpose } from '@/api/modules/aiModels'
import { PROBE_CHECK_LABEL, RESUME_MIN_OUTPUT_TOKENS } from './constants'

/** 各用途探测必须拿到「通过」证据的检查项，与后端探测契约一致 */
const REQUIRED_PROBE_CHECKS: Record<AiPurpose, string[]> = {
  INTERVIEW: ['TEXT', 'STREAM', 'STRUCTURED_JSON'],
  INTERVIEW_REPORT: ['TEXT', 'STRUCTURED_JSON'],
  RESUME: ['TEXT', 'STRUCTURED_JSON', 'JSON_MODE', 'OUTPUT_BUDGET'],
  QUESTION_GENERATE: ['TEXT', 'STRUCTURED_JSON'],
  QUESTION_REVIEW: ['TEXT', 'STRUCTURED_JSON'],
}

/**
 * 渠道级阻断原因（B-05 / B-06 / A07）。
 *
 * 受限与授权未知渠道一律不允许文本测试和业务绑定：个人套餐明确禁止业务调用，
 * 未知授权在核实前同样不能放开，不能靠前端「勾选确认」绕过。
 */
export function channelUsageBlockReason(channel: AiChannel | null): string | null {
  if (!channel) return '请先选择渠道'
  if (channel.protocol !== 'OPENAI_CHAT') {
    return '该渠道协议暂不支持（本期仅支持 OpenAI-compatible Chat Completions）'
  }
  if (!channel.enabled) return '渠道已停用，请先启用后再测试或绑定'
  if (channel.usagePolicy === 'RESTRICTED') {
    return '该渠道用途受限（个人套餐 / 授权限制），禁止文本测试与业务绑定'
  }
  if (channel.usagePolicy === 'UNKNOWN') {
    return '该渠道的对外业务用途尚未核实，确认授权前不可测试或绑定'
  }
  return null
}

/** 与用途能力无关的硬性阻断：模型不存在、已停用或已不在目录快照中 */
export function modelHardBlockReason(model: AiModel | null): string | null {
  if (!model) return '请先选择模型'
  if (!model.enabled) return '该模型已停用，请先启用'
  if (model.catalogStatus === 'MISSING') {
    return '该模型不在当前渠道目录（快照缺失），不允许新绑定'
  }
  return null
}

/**
 * 测试/绑定前的硬性阻断（B-06 / R01 / RV-03）。
 *
 * 流式 / 原生 JSON mode 为 null（未知）或 false（可能来自目录元数据或上次探测的
 * 协议解析失败）都**不再阻断探测**：管理员始终可以手动重新测试，只有本次用途探测
 * 通过并取得对应检查项证据后才能绑定。若确实不支持，探测会失败，绑定仍被 `probeEvidenceGap`
 * 拦住，不存在绕过能力验证的路径。
 *
 * 仍保留的硬阻断：
 * - 模型不存在、已停用、已不在目录快照；
 * - 简历用途的输出预算：必须知道且 ≥32768、并有官方依据，未知或不足都不能激活，也不能靠探测绕过。
 */
export function modelBlockReason(model: AiModel | null, purpose: AiPurpose): string | null {
  const hard = modelHardBlockReason(model)
  if (hard) return hard
  const current = model as AiModel
  if (purpose === 'RESUME') {
    if (current.maxOutputTokens == null) {
      return `简历优化需要明确的输出上限（≥${RESUME_MIN_OUTPUT_TOKENS}），当前未知；请先通过「编辑预算」补充官方输出上限依据，未知预算不可激活`
    }
    if (current.maxOutputTokens < RESUME_MIN_OUTPUT_TOKENS) {
      return `简历优化要求输出上限 ≥ ${RESUME_MIN_OUTPUT_TOKENS} tokens（当前 ${current.maxOutputTokens}）`
    }
    if (!current.metadataEvidence || !current.metadataEvidence.trim()) {
      return '输出上限缺少官方依据；请先通过「编辑预算」补充官方文档或条款说明后再测试/激活'
    }
  }
  return null
}

/** 能力未确认为支持的提示：未知或标记不支持均允许重新测试，取得通过证据前不能绑定（RV-03） */
export function modelCapabilityNotice(model: AiModel | null, purpose: AiPurpose): string | null {
  if (!model) return null
  if (purpose === 'INTERVIEW' && model.streaming !== true) {
    return model.streaming === false
      ? '流式能力当前标记为不支持（可能来自目录元数据或上次探测失败）：可重新测试验证；实际支持并取得流式通过证据后才能绑定'
      : '流式能力未知：可先测试验证，取得流式通过证据后才能绑定'
  }
  if (purpose === 'RESUME' && model.jsonMode !== true) {
    return model.jsonMode === false
      ? '原生 JSON mode 当前标记为不支持（可能来自目录元数据或上次探测失败）：可重新测试验证；实际支持并取得通过证据后才能绑定'
      : '原生 JSON mode 未知：可先测试验证，取得原生 JSON mode 通过证据后才能绑定'
  }
  return null
}

/** 探测结果是否可用于当前候选与用途：必须通过、匹配且未过期 */
export function isProbeUsable(
  probe: AiProbe | null,
  modelRecordId: number | null,
  purpose: AiPurpose,
  now = Date.now(),
): boolean {
  if (!probe || probe.status !== 'PASS') return false
  if (modelRecordId == null || probe.modelRecordId !== modelRecordId) return false
  if (probe.purpose !== purpose) return false
  const expiresAt = new Date(probe.expiresAt).getTime()
  if (Number.isNaN(expiresAt)) return false
  return expiresAt > now
}

/** 探测结论是否覆盖该用途要求的证据（缺少任一通过项都不算完整） */
export function probeEvidenceGap(
  probe: AiProbe | null,
  model: AiModel | null,
  purpose: AiPurpose,
): string | null {
  if (!probe || !model) return '尚未完成该用途的探测'
  if (probe.status !== 'PASS') return '探测未通过，请根据检查项修复后重新测试'
  const required = REQUIRED_PROBE_CHECKS[purpose]
  const checks = Array.isArray(probe.checks) ? probe.checks : []
  const missing = required.filter(
    (name) => !checks.some((check) => check.name === name && check.passed === true),
  )
  if (missing.length) {
    const labels = missing.map((name) => PROBE_CHECK_LABEL[name] || name)
    return `探测证据不完整（缺少通过项：${labels.join('、')}），请重新测试`
  }
  return null
}

/**
 * 候选模型是否已满足「可按该用途绑定」：硬性条件 + 有效探测 + 完整证据。
 * 前端仅用于交互提示，服务端仍会独立校验 probe、revision 与渠道版本。
 */
export function modelBindingBlockReason(
  model: AiModel | null,
  purpose: AiPurpose,
  probe: AiProbe | null,
  now = Date.now(),
): string | null {
  const base = modelBlockReason(model, purpose)
  if (base) return base
  const current = model as AiModel
  if (!probe) return '尚未完成该用途的探测，请先测试'
  if (probe.status !== 'PASS') return '探测未通过，请根据检查项修复后重新测试'
  if (probe.modelRecordId !== current.id) return '探测结果与当前候选模型不匹配，请重新测试'
  if (probe.purpose !== purpose) return '探测用途与当前用途不一致，请重新测试'
  if (!isProbeUsable(probe, current.id, purpose, now)) {
    return '探测结果已过期，请重新测试'
  }
  return probeEvidenceGap(probe, current, purpose)
}

/** 能力值三态展示：未知不能显示为支持 */
export function capabilityText(value: boolean | null): string {
  if (value === true) return '支持'
  if (value === false) return '不支持'
  return '未知'
}

export function capabilityTone(value: boolean | null): 'ok' | 'bad' | 'unknown' {
  if (value === true) return 'ok'
  if (value === false) return 'bad'
  return 'unknown'
}
