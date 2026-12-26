import { describe, expect, it } from 'vitest'
import {
  capabilityText,
  capabilityTone,
  channelUsageBlockReason,
  isProbeUsable,
  modelBindingBlockReason,
  modelBlockReason,
  modelCapabilityNotice,
  probeEvidenceGap,
} from '../requirements'
import type { AiProbe } from '@/api/modules/aiModels'
import {
  fixtureAllowedChannel,
  fixtureProbePass,
  fixtureRestrictedChannel,
  fixtureResumeModel,
  fixtureResumeProbePass,
  fixtureStreamingModel,
  fixtureUnknownCapabilityModel,
  fixtureUnknownPolicyChannel,
} from '../__fixtures__/aiModelFixtures'

/**
 * B-05 / B-06 / A07 / R01：
 * - 受限渠道、未知授权必须阻断；
 * - 未知流式/JSON 允许安全探测（解除死锁），但探测通过并取得对应证据前不能绑定；
 * - 简历输出预算未知或不足一律不可激活，不能靠探测绕过。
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

  it('简历用途要求明确的 32768 输出预算与官方依据，能力 false 不阻断重测', () => {
    expect(modelBlockReason(fixtureResumeModel, 'RESUME')).toBeNull()
    expect(modelBlockReason(fixtureStreamingModel, 'RESUME')).toContain('32768')
    expect(modelBlockReason({ ...fixtureResumeModel, maxOutputTokens: null }, 'RESUME')).toContain(
      '当前未知',
    )
    expect(modelBlockReason({ ...fixtureResumeModel, maxOutputTokens: 8192 }, 'RESUME')).toContain(
      '32768',
    )
    expect(modelBlockReason({ ...fixtureResumeModel, maxOutputTokens: 32768, metadataEvidence: null }, 'RESUME')).toContain(
      '缺少官方依据',
    )
    // RV-03：能力标记为 false 仍允许重新测试，不能把管理员锁死在误判结果上
    expect(modelBlockReason({ ...fixtureResumeModel, jsonMode: false }, 'RESUME')).toBeNull()
    expect(modelCapabilityNotice({ ...fixtureResumeModel, jsonMode: false }, 'RESUME')).toContain(
      '标记为不支持',
    )
  })

  it('目录缺失与停用不可绑定；能力 false 仅提示而不阻断探测', () => {
    expect(modelBlockReason(fixtureStreamingModel, 'INTERVIEW')).toBeNull()
    expect(modelBlockReason({ ...fixtureStreamingModel, catalogStatus: 'MISSING' }, 'INTERVIEW')).toContain(
      '不在当前渠道目录',
    )
    expect(modelBlockReason({ ...fixtureStreamingModel, enabled: false }, 'INTERVIEW')).toContain(
      '已停用',
    )
    const streamingFalse = { ...fixtureStreamingModel, streaming: false }
    expect(modelBlockReason(streamingFalse, 'INTERVIEW')).toBeNull()
    expect(modelCapabilityNotice(streamingFalse, 'INTERVIEW')).toContain('标记为不支持')
    expect(modelCapabilityNotice(streamingFalse, 'INTERVIEW')).toContain('重新测试')
  })

  it('R01/RV-03：未知能力可探测，能力 false 也可重测；绑定必须有覆盖用途的证据', () => {
    expect(modelBlockReason(fixtureUnknownCapabilityModel, 'INTERVIEW')).toBeNull()
    expect(modelCapabilityNotice(fixtureUnknownCapabilityModel, 'INTERVIEW')).toContain('流式')
    expect(modelCapabilityNotice(fixtureStreamingModel, 'INTERVIEW')).toBeNull()

    const unknownJsonWithBudget = {
      ...fixtureUnknownCapabilityModel,
      maxOutputTokens: 32768,
      metadataEvidence: '官方文档：max_output_tokens=32768',
    }
    expect(modelBlockReason(unknownJsonWithBudget, 'RESUME')).toBeNull()
    expect(modelCapabilityNotice(unknownJsonWithBudget, 'RESUME')).toContain('JSON mode')

    const now = new Date('2026-12-21T08:30:00Z').getTime()
    const falseStreaming = { ...fixtureStreamingModel, streaming: false }
    const passForFalse: AiProbe = { ...fixtureProbePass, modelRecordId: falseStreaming.id }
    expect(modelBindingBlockReason(falseStreaming, 'INTERVIEW', passForFalse, now)).toBeNull()
    const resumeFalseJson = { ...fixtureResumeModel, jsonMode: false }
    expect(
      modelBindingBlockReason(resumeFalseJson, 'RESUME', fixtureResumeProbePass, now),
    ).toBeNull()
  })

  it('R01：未知能力可探测，但绑定必须有覆盖该用途的探测证据', () => {
    const unknown = fixtureUnknownCapabilityModel
    const baseProbe: AiProbe = {
      ...fixtureProbePass,
      modelRecordId: unknown.id,
      purpose: 'INTERVIEW',
      checks: [
        { name: 'TEXT', passed: true, detail: 'ok' },
        { name: 'STRUCTURED_JSON', passed: true, detail: 'ok' },
      ],
    }
    const now = new Date('2026-12-21T08:30:00Z').getTime()

    expect(modelBindingBlockReason(unknown, 'INTERVIEW', null, now)).toContain('尚未完成')
    // 只有 TEXT + STRUCTURED_JSON，没有 STREAM 证据 → 不能绑定
    expect(modelBindingBlockReason(unknown, 'INTERVIEW', baseProbe, now)).toContain('流式输出')

    const withStream: AiProbe = {
      ...baseProbe,
      checks: [...baseProbe.checks, { name: 'STREAM', passed: true, detail: 'ok' }],
    }
    expect(probeEvidenceGap(withStream, unknown, 'INTERVIEW')).toBeNull()
    expect(modelBindingBlockReason(unknown, 'INTERVIEW', withStream, now)).toBeNull()
  })

  it('R01：简历输出预算未知时，即使探测通过也不能绑定', () => {
    const unknownBudget = { ...fixtureResumeModel, maxOutputTokens: null }
    const now = new Date('2026-12-21T08:30:00Z').getTime()
    const probeForUnknown: AiProbe = fixtureResumeProbePass
    expect(isProbeUsable(probeForUnknown, unknownBudget.id, 'RESUME', now)).toBe(true)
    expect(modelBindingBlockReason(unknownBudget, 'RESUME', probeForUnknown, now)).toContain('当前未知')
  })

  it('R01/R03：探测证据必须包含通过项且未过期', () => {
    const now = new Date('2026-12-21T08:30:00Z').getTime()
    expect(isProbeUsable(fixtureProbePass, fixtureStreamingModel.id, 'INTERVIEW', now)).toBe(true)
    expect(isProbeUsable(fixtureProbePass, fixtureResumeModel.id, 'INTERVIEW', now)).toBe(false)
    expect(isProbeUsable(fixtureProbePass, fixtureStreamingModel.id, 'RESUME', now)).toBe(false)
    const failed: AiProbe = { ...fixtureProbePass, status: 'FAIL' }
    expect(isProbeUsable(failed, fixtureStreamingModel.id, 'INTERVIEW', now)).toBe(false)
    const expired: AiProbe = { ...fixtureProbePass, expiresAt: '2026-12-21T08:10:00Z' }
    expect(isProbeUsable(expired, fixtureStreamingModel.id, 'INTERVIEW', now)).toBe(false)
    expect(isProbeUsable(null, fixtureStreamingModel.id, 'INTERVIEW', now)).toBe(false)

    expect(probeEvidenceGap(fixtureProbePass, fixtureStreamingModel, 'INTERVIEW')).toBeNull()
    expect(probeEvidenceGap(fixtureResumeProbePass, fixtureResumeModel, 'RESUME')).toBeNull()

    const resumeProbeMissingBudget: AiProbe = {
      ...fixtureResumeProbePass,
      checks: fixtureResumeProbePass.checks.filter((check) => check.name !== 'OUTPUT_BUDGET'),
    }
    expect(probeEvidenceGap(resumeProbeMissingBudget, fixtureResumeModel, 'RESUME')).toContain(
      '输出预算证据',
    )
    expect(modelBindingBlockReason(fixtureResumeModel, 'RESUME', resumeProbeMissingBudget, now)).toContain(
      '证据不完整',
    )
    expect(
      modelBindingBlockReason(
        fixtureStreamingModel,
        'INTERVIEW',
        { ...fixtureProbePass, expiresAt: '2026-12-21T08:10:00Z' },
        now,
      ),
    ).toContain('已过期')
  })

  it('未知能力不显示为支持', () => {
    expect(capabilityText(null)).toBe('未知')
    expect(capabilityText(false)).toBe('不支持')
    expect(capabilityText(true)).toBe('支持')
    expect(capabilityTone(null)).toBe('unknown')
    expect(capabilityTone(false)).toBe('bad')
    expect(capabilityTone(true)).toBe('ok')
  })
})
