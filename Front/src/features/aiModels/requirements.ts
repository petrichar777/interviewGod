import type { AiChannel, AiModel, AiProbe, AiPurpose } from '@/api/modules/aiModels'
import { RESUME_MIN_OUTPUT_TOKENS } from './constants'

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

/**
 * 模型对指定用途的能力要求（B-05 / B-06）。
 * 返回 null 表示可以进入探测；任何未知能力都不当作「支持」。
 */
export function modelUsageBlockReason(
  model: AiModel | null,
  purpose: AiPurpose,
): string | null {
  if (!model) return '请先选择模型'
  if (!model.enabled) return '该模型已停用，请先启用'
  if (model.catalogStatus === 'MISSING') {
    return '该模型不在当前渠道目录（快照缺失），不允许新绑定'
  }
  if (purpose === 'RESUME') {
    if (model.jsonMode !== true) return '简历优化需要原生 JSON mode 的模型'
    if (model.maxOutputTokens == null) {
      return `简历优化需要明确的输出上限（≥${RESUME_MIN_OUTPUT_TOKENS}），当前未知，不能启用`
    }
    if (model.maxOutputTokens < RESUME_MIN_OUTPUT_TOKENS) {
      return `简历优化要求输出上限 ≥ ${RESUME_MIN_OUTPUT_TOKENS} tokens（当前 ${model.maxOutputTokens}）`
    }
  }
  if (purpose === 'INTERVIEW' && model.streaming !== true) {
    return '模拟面试需要支持流式输出的模型'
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
