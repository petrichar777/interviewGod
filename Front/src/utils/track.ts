import { apiClient } from '@/api/client'

/**
 * 核心链路埋点（COM-01）。
 *
 * 设计约束：
 * 1. 埋点绝不能影响主流程 —— 所有失败静默吞掉，不弹 toast、不抛异常。
 * 2. 只上报行为与关联标识，禁止携带简历正文、回答正文等个人内容。
 * 3. 批量上报：满 10 条或 2 秒后 flush，页面隐藏时立即 flush。
 */
export type TrackOptions = {
  /** 关联会话ID或任务ID，用于按场次去重 */
  sessionKey?: string | number | null
  /** 事件属性，只放数值或短枚举 */
  props?: Record<string, unknown>
}

type QueuedEvent = {
  eventName: string
  sessionKey?: string
  props?: Record<string, unknown>
  clientTs: number
}

const queue: QueuedEvent[] = []
const MAX_QUEUE = 10
const FLUSH_DELAY_MS = 2000
const MAX_STRING_LENGTH = 32
let flushTimer: ReturnType<typeof setTimeout> | null = null
let flushing = false

/**
 * U-03：属性运行时白名单。
 *
 * 只允许 number / boolean / ≤32 字符的短字符串；超长字符串大概率是正文，
 * 直接丢弃并 warn，避免「禁止携带简历正文」这条约束只靠调用方自觉。
 */
function sanitizeProps(props?: Record<string, unknown>): Record<string, unknown> | undefined {
  if (!props) return undefined
  const safe: Record<string, unknown> = {}
  const numeric = new Set(['turnNo', 'remaining', 'afterTurnNo', 'answered', 'code', 'matched', 'score', 'sections', 'textLength', 'adopted', 'durationMs', 'elapsedMs', 'abilityId'])
  const booleans = new Set(['degraded', 'skipped', 'hasQuestion', 'manual', 'hasJd'])
  const enums = new Set(['from', 'to', 'source', 'mode', 'type', 'dimension'])
  for (const [key, value] of Object.entries(props)) {
    if (numeric.has(key) && typeof value === 'number') {
      if (Number.isFinite(value)) safe[key] = value
      continue
    }
    if (booleans.has(key) && typeof value === 'boolean') {
      safe[key] = value
      continue
    }
    if (enums.has(key) && typeof value === 'string') {
      if (value.length <= MAX_STRING_LENGTH) {
        safe[key] = value
      } else {
        console.warn(`[track] 已丢弃过长属性 ${key}（>${MAX_STRING_LENGTH} 字符），埋点不应携带正文`)
      }
      continue
    }
    console.warn(`[track] 已丢弃非法属性 ${key}（仅允许 number / boolean / 短字符串）`)
  }
  return Object.keys(safe).length > 0 ? safe : undefined
}

export function track(eventName: string, options?: TrackOptions) {
  try {
    queue.push({
      eventName,
      sessionKey: options?.sessionKey != null ? String(options.sessionKey) : undefined,
      props: sanitizeProps(options?.props),
      clientTs: Date.now(),
    })
    if (queue.length >= MAX_QUEUE) {
      void flush()
      return
    }
    if (!flushTimer) {
      flushTimer = setTimeout(() => {
        flushTimer = null
        void flush()
      }, FLUSH_DELAY_MS)
    }
  } catch {
    // 埋点失败不影响业务
  }
}

async function flush() {
  if (flushing || queue.length === 0) return
  flushing = true
  const batch = queue.splice(0, MAX_QUEUE)
  try {
    await apiClient.post('/api/analytics/events', { events: batch })
  } catch {
    // 静默丢弃：埋点不是业务数据，不重试以免放大失败
  } finally {
    flushing = false
    if (queue.length > 0 && !flushTimer) {
      flushTimer = setTimeout(() => {
        flushTimer = null
        void flush()
      }, FLUSH_DELAY_MS)
    }
  }
}

if (typeof document !== 'undefined') {
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'hidden') {
      void flush()
    }
  })
}
