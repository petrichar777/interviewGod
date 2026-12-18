/**
 * 简历逐段采纳与合并（FE-01 / 11-D）。
 *
 * 约束：
 * 1. 合并稿以本次确认的完整原稿为底，只替换能唯一定位且非空的改写，不重排、不丢段。
 * 2. suggestion 只是操作建议，绝不当作改写正文；originalSummary 不是原文，不能参与定位。
 * 3. 同一段原文出现多次、与其他段重叠、或原文为空时，都视为不可替换，保留原稿。
 * 4. 每段用 索引 + 段名 + 原文指纹 作为稳定键，同名段落不会互相覆盖。
 */

export type ResumeSectionAdviceLike = {
  sectionName?: string | null
  originalText?: string | null
  originalSummary?: string | null
  suggestion?: string | null
  rewrittenText?: string | null
  needsSupplement?: boolean | null
  supplementHint?: string | null
}

export type AdoptionState = 'adopted' | 'ignored' | 'pending'

export type ResumeSectionModel = {
  key: string
  name: string
  originalText: string
  originalSummary: string
  rewrittenText: string
  suggestion: string
  locatable: boolean
  replaceable: boolean
  start: number | null
  end: number | null
  /** 原文区间与本段重叠的其他段键，不能同时采纳 */
  conflictKeys: string[]
  needsVerify: boolean
  verifyHints: string[]
  needsSupplement: boolean
  supplementHint: string
}

/** 轻量稳定指纹（djb2），用于段落键与本地缓存版本隔离；不承载安全语义 */
export function fingerprint(text: string): string {
  let hash = 5381
  for (let i = 0; i < text.length; i += 1) {
    hash = ((hash << 5) + hash + text.charCodeAt(i)) >>> 0
  }
  return hash.toString(36)
}

export function sectionKey(index: number, name: string, originalText: string): string {
  return `${index}:${name}:${fingerprint(originalText)}`
}

/** 统计 needle 在 source 中出现的次数（允许重叠），用于判断能否唯一定位 */
function countOverlappingOccurrences(source: string, needle: string): number {
  if (!needle) {
    return 0
  }
  let count = 0
  let from = 0
  while (from <= source.length - needle.length) {
    const index = source.indexOf(needle, from)
    if (index < 0) {
      break
    }
    count += 1
    if (count > 1) {
      return count
    }
    from = index + 1
  }
  return count
}

export function extractNumbers(text: string): string[] {
  return (text.match(/\d+(?:\.\d+)?%?/g) || []).map((item) => item.replace(/%$/, ''))
}

export function diffNumbers(originalText: string, rewrittenText: string): string[] {
  const existing = new Set(extractNumbers(originalText))
  return Array.from(new Set(extractNumbers(rewrittenText))).filter((item) => !existing.has(item))
}

/**
 * 把后端的 sectionAdvice + 用户草稿整理为可渲染、可合并的段落模型。
 * 草稿只按「当前段键」读取，不再按段名共享。
 */
export function buildResumeSections(
  sourceText: string,
  advices: ResumeSectionAdviceLike[],
  drafts: Record<string, string | undefined> = {},
): ResumeSectionModel[] {
  const source = sourceText ?? ''
  const models: ResumeSectionModel[] = advices.map((advice, index) => {
    const name = advice.sectionName?.trim() || '未命名模块'
    const originalText = (advice.originalText ?? '').trim()
    const originalSummary = (advice.originalSummary ?? '').trim()
    const suggestion = (advice.suggestion ?? '').trim()
    const backendRewrite = (advice.rewrittenText ?? '').trim()
    const key = sectionKey(index, name, originalText)
    const hasDraft = Object.prototype.hasOwnProperty.call(drafts, key)
    const draftValue = hasDraft ? drafts[key] : undefined
    const rewrittenText = hasDraft ? (draftValue ?? '') : backendRewrite

    let start: number | null = null
    let end: number | null = null
    let locatable = false
    if (originalText && source) {
      if (countOverlappingOccurrences(source, originalText) === 1) {
        start = source.indexOf(originalText)
        end = start + originalText.length
        locatable = start >= 0
      }
    }
    const replaceable = locatable && rewrittenText.trim().length > 0
    const unverifiedNumbers = rewrittenText.trim() ? diffNumbers(originalText, rewrittenText) : []
    return {
      key,
      name,
      originalText,
      originalSummary,
      rewrittenText,
      suggestion,
      locatable,
      replaceable,
      start,
      end,
      conflictKeys: [],
      needsVerify: unverifiedNumbers.length > 0,
      verifyHints: unverifiedNumbers,
      needsSupplement: advice.needsSupplement === true,
      supplementHint: advice.supplementHint || '',
    }
  })
  // 原文区间重叠的段落显式标出冲突，避免用户同时采纳却只有一段生效
  for (let i = 0; i < models.length; i += 1) {
    const current = models[i]
    if (current.start === null || current.end === null) {
      continue
    }
    for (let j = 0; j < models.length; j += 1) {
      if (i === j) continue
      const other = models[j]
      if (other.start === null || other.end === null) continue
      if (current.start < other.end && other.start < current.end) {
        current.conflictKeys.push(other.key)
      }
    }
  }
  return models
}

export type ApplicableResumeSection = {
  section: ResumeSectionModel
  start: number
  end: number
}

/**
 * 在“已采纳 + 可替换”的候选中按文档顺序选出最终会被合并的段落。
 * 重叠冲突时按起点更靠前、同起点更长者优先，结果同时供合并与页面统计使用。
 */
export function resolveApplicableSections(
  sections: ResumeSectionModel[],
  adoptions: Record<string, AdoptionState | undefined>,
): ApplicableResumeSection[] {
  const candidates = sections
    .filter(
      (section) =>
        adoptions[section.key] === 'adopted' &&
        section.replaceable &&
        section.start !== null &&
        section.end !== null &&
        section.end > section.start &&
        section.rewrittenText.trim().length > 0,
    )
    .map((section) => ({
      section,
      start: section.start as number,
      end: section.end as number,
    }))
    .sort((a, b) => a.start - b.start || b.end - b.start - (a.end - a.start))

  const accepted: ApplicableResumeSection[] = []
  let cursor = 0
  for (const candidate of candidates) {
    if (candidate.start < cursor) {
      continue
    }
    accepted.push(candidate)
    cursor = candidate.end
  }
  return accepted
}

/**
 * 以完整原稿为底生成合并稿。
 *
 * - 仅替换「已采纳 + 可唯一且非空定位」的段落。
 * - 重叠区间按文档顺序确定性保留首个（起点更靠前、同起点更长者优先），其余保持原稿。
 * - 应用时从后往前替换，保证前面区间下标不漂移。
 */
export function mergeResumeText(
  sourceText: string,
  sections: ResumeSectionModel[],
  adoptions: Record<string, AdoptionState | undefined>,
): string {
  const source = sourceText ?? ''
  if (!source) {
    return ''
  }
  const accepted = resolveApplicableSections(sections, adoptions)

  let merged = source
  for (let i = accepted.length - 1; i >= 0; i -= 1) {
    const span = accepted[i]
    merged = merged.slice(0, span.start) + span.section.rewrittenText + merged.slice(span.end)
  }
  return merged
}

export function adoptionStorageKey(userId: number | string | null | undefined, taskId: string | null | undefined): string | null {
  if (userId === null || userId === undefined || userId === '' || !taskId) {
    return null
  }
  return `resume_optimize_adoptions:v2:${userId}:${taskId}`
}

export function pendingTaskStorageKey(userId: number | string | null | undefined): string | null {
  if (userId === null || userId === undefined || userId === '') {
    return null
  }
  return `resume_optimize_pending_task:v2:${userId}`
}

export type StoredAdoptionState = {
  adoptions: Record<string, AdoptionState>
  rewrites: Record<string, string>
}

/** 读取并校验本地采纳缓存；损坏、缺失或字段非法时忽略，不做跨用户/跨任务回退 */
export function parseStoredAdoptions(raw: string | null): StoredAdoptionState {
  const empty: StoredAdoptionState = { adoptions: {}, rewrites: {} }
  if (!raw) {
    return empty
  }
  try {
    const parsed = JSON.parse(raw) as { adoptions?: unknown; rewrites?: unknown }
    const adoptions: Record<string, AdoptionState> = {}
    if (parsed.adoptions && typeof parsed.adoptions === 'object') {
      for (const [key, value] of Object.entries(parsed.adoptions as Record<string, unknown>)) {
        if (value === 'adopted' || value === 'ignored' || value === 'pending') {
          adoptions[key] = value
        }
      }
    }
    const rewrites: Record<string, string> = {}
    if (parsed.rewrites && typeof parsed.rewrites === 'object') {
      for (const [key, value] of Object.entries(parsed.rewrites as Record<string, unknown>)) {
        if (typeof value === 'string') {
          rewrites[key] = value
        }
      }
    }
    return { adoptions, rewrites }
  } catch {
    return empty
  }
}
