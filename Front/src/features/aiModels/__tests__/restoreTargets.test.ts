import { describe, expect, it } from 'vitest'
import type { AiAuditItem } from '@/api/modules/aiModels'
import { restorableBindingTargets } from '../restoreTargets'

function audit(overrides: Partial<AiAuditItem>): AiAuditItem {
  return {
    id: 1,
    actorId: 1,
    action: 'BINDING_ACTIVATE',
    purpose: 'INTERVIEW',
    target: 'model:21',
    before: null,
    after: null,
    result: 'SUCCESS',
    createdAt: '2026-12-21T08:00:00Z',
    ...overrides,
  }
}

describe('历史恢复目标过滤（R02）', () => {
  it('只保留该用途成功切换到后台模型的记录，并展示明确目标', () => {
    const records: AiAuditItem[] = [
      // 旧版本 A：历史成功切换到模型 21（after 为 JSON 字符串）
      audit({
        id: 10,
        after: JSON.stringify({
          purpose: 'INTERVIEW',
          source: 'MANAGED',
          modelRecordId: 21,
          channelId: 11,
          channelName: '渠道 A',
          modelId: 'model-a',
        }),
        createdAt: '2026-12-20T08:00:00Z',
      }),
      // 失败记录不可恢复
      audit({
        id: 11,
        before: null,
        after: JSON.stringify({ source: 'MANAGED', modelRecordId: 22, channelId: 11, modelId: 'model-b' }),
        result: 'FAILED',
        createdAt: '2026-12-20T09:00:00Z',
      }),
      // 渠道操作不在恢复范围
      audit({
        id: 12,
        action: 'CHANNEL_CREATE',
        target: 'channel:11',
        after: JSON.stringify({ source: 'MANAGED', modelRecordId: 23, modelId: 'model-c' }),
        createdAt: '2026-12-20T10:00:00Z',
      }),
      // 切回 legacy 的记录没有可恢复的后台模型
      audit({
        id: 13,
        action: 'BINDING_RESTORE',
        after: JSON.stringify({ source: 'LEGACY', modelRecordId: null, modelId: 'legacy-model' }),
        createdAt: '2026-12-20T11:00:00Z',
      }),
      // 其他用途不属于当前用途
      audit({
        id: 14,
        purpose: 'RESUME',
        after: { source: 'MANAGED', modelRecordId: 24, channelId: 11, modelId: 'model-d' },
        createdAt: '2026-12-20T12:00:00Z',
      }),
      // 同一模型 21 的最近一次记录应保留
      audit({
        id: 15,
        action: 'BINDING_RESTORE',
        after: { source: 'MANAGED', modelRecordId: 21, channelId: 11, channelName: '渠道 A', modelId: 'model-a' },
        createdAt: '2026-12-21T08:00:00Z',
      }),
      // 当前配置（22）不作为可恢复目标
      audit({
        id: 16,
        after: { source: 'MANAGED', modelRecordId: 22, channelId: 12, channelName: '渠道 B', modelId: 'model-b' },
        createdAt: '2026-12-21T09:00:00Z',
      }),
    ]

    const targets = restorableBindingTargets(records, 'INTERVIEW', 22)
    expect(targets).toHaveLength(1)
    expect(targets[0]).toMatchObject({
      auditId: 15,
      modelRecordId: 21,
      modelId: 'model-a',
      channelId: 11,
      channelName: '渠道 A',
    })
  })

  it('过滤损坏的 after 或缺少模型主键的记录，并给出渠道兜底名称', () => {
    const records: AiAuditItem[] = [
      audit({ id: 1, after: '{not-json' }),
      audit({ id: 2, after: { source: 'MANAGED', modelRecordId: null, modelId: 'x' } }),
      audit({ id: 3, after: { source: 'MANAGED', modelRecordId: 7, modelId: '' } }),
      audit({
        id: 4,
        after: { source: 'MANAGED', modelRecordId: 9, channelId: 5, modelId: 'model-e' },
        createdAt: '2026-12-22T00:00:00Z',
      }),
    ]
    const targets = restorableBindingTargets(records, 'QUESTION_REVIEW', null)
    expect(restorableBindingTargets(records, 'INTERVIEW', null)).toHaveLength(1)
    expect(targets).toHaveLength(0)
  })

  it('无有效历史记录时返回空列表', () => {
    expect(restorableBindingTargets([], 'RESUME', null)).toEqual([])
  })
})
