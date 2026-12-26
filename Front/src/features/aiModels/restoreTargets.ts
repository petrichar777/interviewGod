import type { AiAuditItem, AiPurpose } from '@/api/modules/aiModels'

/**
 * 历史配置恢复目标解析（R02）。
 *
 * 审计记录只是操作日志：只有「该用途、成功、切换到后台模型」的记录才可能被恢复；
 * 渠道操作、失败记录、切回 legacy 的记录都不能作为历史恢复目标。
 */
export type RestorableBindingTarget = {
  auditId: number
  action: string
  createdAt: string
  modelRecordId: number
  modelId: string
  channelId: number | null
  channelName: string
}

const RESTORABLE_ACTIONS = /^(BINDING_(ACTIVATE|RESTORE)|BIND_SWITCH)$/i

function parsePayload(payload: unknown): Record<string, unknown> | null {
  if (payload == null) return null
  if (typeof payload === 'string') {
    const text = payload.trim()
    if (!text) return null
    try {
      const parsed: unknown = JSON.parse(text)
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        return parsed as Record<string, unknown>
      }
      return null
    } catch {
      return null
    }
  }
  if (typeof payload === 'object' && !Array.isArray(payload)) {
    return payload as Record<string, unknown>
  }
  return null
}

function positiveInt(value: unknown): number | null {
  if (typeof value === 'number' && Number.isInteger(value) && value > 0) return value
  if (typeof value === 'string' && /^\d+$/.test(value.trim())) {
    const parsed = Number(value.trim())
    return Number.isSafeInteger(parsed) && parsed > 0 ? parsed : null
  }
  return null
}

function text(value: unknown): string {
  return typeof value === 'string' ? value.trim() : ''
}

function timeValue(createdAt: string): number {
  const parsed = Date.parse(createdAt)
  return Number.isNaN(parsed) ? 0 : parsed
}

/**
 * 过滤出该用途可恢复的历史后台配置：
 * - 结果是 SUCCESS，且是针对绑定的操作；
 * - after 中 source=MANAGED 且带有效 modelRecordId（legacy 目标由独立入口恢复）；
 * - 排除与当前绑定相同的目标；
 * - 同一模型保留最近一次记录（按时间倒序去重）。
 */
export function restorableBindingTargets(
  records: AiAuditItem[],
  purpose: AiPurpose,
  currentModelRecordId: number | null,
): RestorableBindingTarget[] {
  const sorted = [...records].sort((a, b) => {
    const diff = timeValue(b.createdAt) - timeValue(a.createdAt)
    return diff !== 0 ? diff : b.id - a.id
  })
  const seen = new Set<number>()
  const targets: RestorableBindingTarget[] = []
  for (const record of sorted) {
    if (record.purpose !== purpose) continue
    if (text(record.result).toUpperCase() !== 'SUCCESS') continue
    if (!RESTORABLE_ACTIONS.test(text(record.action))) continue
    const after = parsePayload(record.after)
    if (!after) continue
    if (text(after.source).toUpperCase() !== 'MANAGED') continue
    const modelRecordId = positiveInt(after.modelRecordId)
    const modelId = text(after.modelId)
    if (modelRecordId == null || !modelId) continue
    if (currentModelRecordId != null && modelRecordId === currentModelRecordId) continue
    if (seen.has(modelRecordId)) continue
    seen.add(modelRecordId)
    const channelId = positiveInt(after.channelId)
    const channelName = text(after.channelName) || (channelId != null ? `渠道 #${channelId}` : '未知渠道')
    targets.push({
      auditId: record.id,
      action: text(record.action),
      createdAt: record.createdAt,
      modelRecordId,
      modelId,
      channelId,
      channelName,
    })
  }
  return targets
}
