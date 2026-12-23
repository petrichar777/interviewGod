/**
 * 操作记录的脱敏展示（B-07）。
 *
 * 后端已保证不返回 Key / 请求正文，这里再做一层防御：
 * 任何疑似密钥、凭据、提示词或正文的字段都不渲染，只展示可用于核对的可识别配置项。
 */
const SENSITIVE_KEY_PATTERN =
  /(key|secret|token|cipher|password|credential|prompt|content|resume|payload|body|authorization)/i

const SECRET_VALUE_PATTERN =
  /([a-z_]*(?:key|token|secret|password)[a-z_]*\s*[:=]\s*)([^\s,;]+)/gi

function sanitizeText(text: string): string {
  return text.replace(SECRET_VALUE_PATTERN, '$1***').slice(0, 300)
}

function formatScalar(value: unknown): string {
  if (value === null || value === undefined || value === '') return '—'
  if (typeof value === 'string') return sanitizeText(value)
  if (typeof value === 'number' || typeof value === 'boolean') return String(value)
  return ''
}

/** 把 before/after 的脱敏 JSON 转成一行可核对摘要 */
export function describeAuditPayload(payload: unknown): string {
  if (payload === null || payload === undefined) return '—'
  if (typeof payload === 'string') return payload.trim() ? sanitizeText(payload) : '—'
  const scalar = formatScalar(payload)
  if (scalar) return scalar
  if (Array.isArray(payload)) {
    const parts = payload.map((item) => describeAuditPayload(item)).filter((item) => item !== '—')
    return parts.length ? parts.join(' → ') : '—'
  }
  if (typeof payload === 'object') {
    const parts = Object.entries(payload as Record<string, unknown>)
      .filter(([name]) => !SENSITIVE_KEY_PATTERN.test(name))
      .map(([name, value]) => {
        const text = formatScalar(value)
        return text ? `${name}: ${text}` : ''
      })
      .filter(Boolean)
    return parts.length ? parts.join('，') : '（已脱敏）'
  }
  return '—'
}
