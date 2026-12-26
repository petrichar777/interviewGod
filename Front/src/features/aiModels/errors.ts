/**
 * AI 模型管理统一错误文案（B-03 / B-06 / B-07）。
 *
 * 只解释「发生了什么 + 管理员下一步做什么」，不透传上游 body，也不回显任何密钥。
 */
function errorCode(error: unknown): number | null {
  if (error && typeof error === 'object' && 'code' in error) {
    const value = (error as { code?: unknown }).code
    if (typeof value === 'number') return value
  }
  return null
}

export function isForbiddenError(error: unknown): boolean {
  return errorCode(error) === 403
}

export function isConflictError(error: unknown): boolean {
  return errorCode(error) === 409
}

export function isRateLimitedError(error: unknown): boolean {
  return errorCode(error) === 429
}

export function isNotFoundError(error: unknown): boolean {
  return errorCode(error) === 404
}

/** 请求被调用方取消（AbortController） */
export function isCanceledError(error: unknown): boolean {
  if (!error || typeof error !== 'object') return false
  const candidate = error as { code?: unknown; name?: unknown }
  return candidate.code === 'ERR_CANCELED' || candidate.name === 'CanceledError'
}

export function aiErrorMessage(error: unknown, fallback: string): string {
  const raw = error instanceof Error && error.message ? error.message : fallback
  const code = errorCode(error)
  if (code === 403) {
    return `权限不足：${raw}。请确认当前账号为管理员，并检查该渠道/用途的授权限制。`
  }
  if (code === 404) {
    return `对象不存在或已被删除：${raw}。请刷新列表后重试。`
  }
  if (code === 409) {
    return `配置已被他人修改或探测结果失效：${raw}。已为你刷新当前值，请重新测试后再确认。`
  }
  if (code === 429) {
    return `操作过于频繁：${raw}。同渠道刷新需间隔至少 30 秒，请稍后再试。`
  }
  if (code === 502) {
    return `上游服务异常：${raw}。请检查渠道 Base URL、Key、启用状态与上游账号额度。`
  }
  if (code === 504) {
    return `上游响应超时：${raw}。可稍后重试，或改用响应更稳定的模型/渠道。`
  }
  return raw
}
