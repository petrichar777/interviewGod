import { describe, expect, it } from 'vitest'
import {
  capabilityText,
  channelUsageBlockReason,
  isProbeUsable,
  modelUsageBlockReason,
} from '../requirements'
import type { AiProbe } from '@/api/modules/aiModels'
import {
  fixtureAllowedChannel,
  fixtureProbePass,
  fixtureRestrictedChannel,
  fixtureResumeModel,
  fixtureStreamingModel,
  fixtureUnknownCapabilityModel,
  fixtureUnknownPolicyChannel,
} from '../__fixtures__/aiModelFixtures'

/**
 * B-05 / B-06 / A07：受限渠道、未知授权、能力不匹配必须被阻断，
 * 未知能力不能当作支持，探测必须匹配候选、用途且未过期。
 */
describe('渠道与模型绑定前置条件', () => {
  it('仅 ALLOWED 渠道允许测试与绑定', () => {
    expect(channelUsageBlockReason(fixtureAllowedChannel)).toBeNull()
    expect(channelUsageBlockReason(fixtureRestrictedChannel)).toContain('用途受限')
    expect(channelUsageBlockReason(fixtureUnknownPolicyChannel)).toContain('尚未核实')
    expect(channelUsageBlockReason({ ...fixtureAllowedChannel, enabled: false })).toContain('已停用')
    expect(channelUsageBlockReason({ ...fixtureAllowedChannel, protocol: 'ANTHROPIC' })).toContain(
      '协议暂不支持',
    )
    expect(channelUsageBlockReason(null)).toContain('请先选择渠道')
  })

  it('简历用途要求原生 JSON mode 与明确的 32768 输出预算', () => {
    expect(modelUsageBlockReason(fixtureResumeModel, 'RESUME')).toBeNull()
    expect(modelUsageBlockReason(fixtureStreamingModel, 'RESUME')).toContain('原生 JSON mode')
    expect(
      modelUsageBlockReason({ ...fixtureResumeModel, maxOutputTokens: null }, 'RESUME'),
    ).toContain('当前未知')
    expect(
      modelUsageBlockReason({ ...fixtureResumeModel, maxOutputTokens: 8192 }, 'RESUME'),
    ).toContain('32768')
  })

  it('模拟面试要求流式；目录缺失与停用不可绑定', () => {
    expect(modelUsageBlockReason(fixtureStreamingModel, 'INTERVIEW')).toBeNull()
    expect(
      modelUsageBlockReason({ ...fixtureStreamingModel, streaming: null }, 'INTERVIEW'),
    ).toContain('流式')
    expect(
      modelUsageBlockReason({ ...fixtureStreamingModel, catalogStatus: 'MISSING' }, 'INTERVIEW'),
    ).toContain('不在当前渠道目录')
    expect(
      modelUsageBlockReason({ ...fixtureStreamingModel, enabled: false }, 'INTERVIEW'),
    ).toContain('已停用')
  })

  it('未知能力不显示为支持', () => {
    expect(capabilityText(null)).toBe('未知')
    expect(capabilityText(false)).toBe('不支持')
    expect(capabilityText(true)).toBe('支持')
    expect(modelUsageBlockReason(fixtureUnknownCapabilityModel, 'INTERVIEW')).toContain('流式')
  })

  it('探测必须通过、匹配候选与用途且未过期', () => {
    const now = new Date('2026-12-21T08:30:00Z').getTime()
    expect(isProbeUsable(fixtureProbePass, fixtureStreamingModel.id, 'INTERVIEW', now)).toBe(true)
    expect(isProbeUsable(fixtureProbePass, fixtureResumeModel.id, 'INTERVIEW', now)).toBe(false)
    expect(isProbeUsable(fixtureProbePass, fixtureStreamingModel.id, 'RESUME', now)).toBe(false)
    const failed: AiProbe = { ...fixtureProbePass, status: 'FAIL' }
    expect(isProbeUsable(failed, fixtureStreamingModel.id, 'INTERVIEW', now)).toBe(false)
    const expired: AiProbe = { ...fixtureProbePass, expiresAt: '2026-12-21T08:10:00Z' }
    expect(isProbeUsable(expired, fixtureStreamingModel.id, 'INTERVIEW', now)).toBe(false)
    expect(isProbeUsable(null, fixtureStreamingModel.id, 'INTERVIEW', now)).toBe(false)
  })
})
