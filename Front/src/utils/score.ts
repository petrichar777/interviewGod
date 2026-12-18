/**
 * 分数等级单一来源（P-24 / F-02）。
 *
 * 历史问题：报告列表用 85/70/60、评估弹窗与详情用 90/75/60，
 * 同一分数在两个视图里被判成不同等级、不同颜色。
 * 现在所有视图（列表卡片、评估弹窗、报告详情、PDF 口径）统一引用这里。
 *
 * 阈值取 85 / 70 / 60：与「优秀 / 良好 / 一般 / 需努力」四档对齐，
 * 60 为及格线（趋势图上的橙色参考线）。
 */
export const SCORE_THRESHOLDS = {
  excellent: 85,
  good: 70,
  fair: 60,
} as const

export type ScoreLevel = 'excellent' | 'good' | 'fair' | 'weak' | 'none'

export function getScoreLevel(score: number | null | undefined): ScoreLevel {
  if (score == null || !Number.isFinite(score)) return 'none'
  if (score >= SCORE_THRESHOLDS.excellent) return 'excellent'
  if (score >= SCORE_THRESHOLDS.good) return 'good'
  if (score >= SCORE_THRESHOLDS.fair) return 'fair'
  return 'weak'
}

export function getScoreLabel(score: number | null | undefined): string {
  switch (getScoreLevel(score)) {
    case 'excellent':
      return '优秀'
    case 'good':
      return '良好'
    case 'fair':
      return '一般'
    case 'weak':
      return '需努力'
    default:
      return '未评估'
  }
}

/** 纯文字颜色（大号分数） */
export function getScoreTextClass(score: number | null | undefined): string {
  switch (getScoreLevel(score)) {
    case 'excellent':
      return 'text-emerald-500'
    case 'good':
      return 'text-blue-500'
    case 'fair':
      return 'text-amber-500'
    case 'weak':
      return 'text-red-500'
    default:
      return 'text-gray-400'
  }
}

/** 药丸底色（等级标签） */
export function getScoreChipClass(score: number | null | undefined): string {
  switch (getScoreLevel(score)) {
    case 'excellent':
      return 'bg-emerald-50 text-emerald-600'
    case 'good':
      return 'bg-blue-50 text-blue-600'
    case 'fair':
      return 'bg-amber-50 text-amber-600'
    case 'weak':
      return 'bg-red-50 text-red-600'
    default:
      return 'bg-gray-50 text-gray-400'
  }
}

/** 十六进制色（SVG / 渐变 / 内联 style） */
export function getScoreColor(score: number | null | undefined): string {
  switch (getScoreLevel(score)) {
    case 'excellent':
      return '#10b981'
    case 'good':
      return '#3b82f6'
    case 'fair':
      return '#f59e0b'
    case 'weak':
      return '#ef4444'
    default:
      return '#d1d5db'
  }
}
