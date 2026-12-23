import { describe, expect, it } from 'vitest'
import { describeAuditPayload } from '../auditView'

/**
 * B-07：操作记录只展示可核对的配置摘要，任何 Key / 密文 / 正文都不渲染。
 */
describe('操作记录脱敏展示', () => {
  it('过滤敏感字段并保留可核对配置项', () => {
    const text = describeAuditPayload({
      source: 'MANAGED',
      channelName: 'DeepSeek 主账号',
      modelId: 'deepseek-chat',
      apiKey: 'TEST-ONLY-KEY',
      credentialCiphertext: 'cipher-text',
      prompt: '真实用户简历正文',
    })
    expect(text).toContain('source: MANAGED')
    expect(text).toContain('modelId: deepseek-chat')
    expect(text).not.toContain('TEST-ONLY-KEY')
    expect(text).not.toContain('cipher-text')
    expect(text).not.toContain('真实用户简历正文')
  })

  it('字符串中的密钥片段被替换', () => {
    const text = describeAuditPayload('apiKey=sk-live-abc, channel=1')
    expect(text).toContain('apiKey=***')
    expect(text).not.toContain('sk-live-abc')
  })

  it('空值与不可展示对象有明确占位', () => {
    expect(describeAuditPayload(null)).toBe('—')
    expect(describeAuditPayload('')).toBe('—')
    expect(describeAuditPayload({ apiKey: 'x' })).toBe('（已脱敏）')
    expect(describeAuditPayload([{ enabled: true }])).toBe('enabled: true')
  })
})
