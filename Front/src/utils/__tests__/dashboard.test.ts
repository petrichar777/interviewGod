import { describe, expect, it } from 'vitest'
import {
  buildHeatmapCells,
  formatActivityTime,
  formatMonthKey,
  formatWeekRange,
  moduleProgressText,
  pointCorrectRateText,
  recentLearningPath,
  reminderPath,
  taskPath,
  weekCorrectRateText,
} from '@/utils/dashboard'
import type { DashboardTask, DashboardWeekStats } from '@/api/modules/dashboard'

const week: DashboardWeekStats = {
  startDate: '2026-12-14',
  endDate: '2026-12-21',
  practiceCount: 8,
  doneQuestionCount: 6,
  correctRate: 0.75,
  practiceTimeMinutes: 12,
  activeDays: 3,
}

describe('formatWeekRange', () => {
  it('shows monday to sunday, end date is exclusive', () => {
    expect(formatWeekRange(week)).toBe('12.14 – 12.20')
  })

  it('returns empty for missing week', () => {
    expect(formatWeekRange(null)).toBe('')
  })
})

describe('weekCorrectRateText', () => {
  it('shows percentage when there are attempts', () => {
    expect(weekCorrectRateText(week)).toBe('75%')
  })

  it('shows 暂无 instead of 0% when no attempts', () => {
    expect(weekCorrectRateText({ ...week, practiceCount: 0, correctRate: 0 })).toBe('暂无')
    expect(weekCorrectRateText(null)).toBe('暂无')
  })
})

describe('pointCorrectRateText', () => {
  it('hides rate without samples', () => {
    expect(pointCorrectRateText(0, 0)).toBe('暂无')
    expect(pointCorrectRateText(0.25, 4)).toBe('25%')
  })
})

describe('taskPath', () => {
  const base: DashboardTask = {
    type: 'MODULE',
    title: '',
    reason: '',
    availableCount: 1,
    ctaText: '',
    actionType: 'PRACTICE_MODULE',
    moduleId: 12,
  }

  it('routes mistakes and points', () => {
    expect(taskPath({ ...base, actionType: 'MISTAKES' })).toBe('/app/mistakes')
    expect(taskPath({ ...base, actionType: 'PRACTICE_POINT', pointId: 5 })).toBe('/app/practice?pointId=5')
  })

  it('routes module tasks and falls back to the list', () => {
    expect(taskPath(base)).toBe('/app/practice/12')
    expect(taskPath({ ...base, moduleId: null })).toBe('/app/practice')
    expect(taskPath({ ...base, actionType: 'PRACTICE_POINT', pointId: null })).toBe('/app/practice')
  })
})

describe('recentLearningPath', () => {
  it('opens the next question when available', () => {
    expect(recentLearningPath({ moduleId: 3, moduleName: 'Java', questionId: 88, doneCount: 1, availableCount: 5 }))
      .toBe('/app/practice/3?questionId=88')
  })

  it('opens the module when all questions are done', () => {
    expect(recentLearningPath({ moduleId: 3, moduleName: 'Java', questionId: null, doneCount: 5, availableCount: 5 }))
      .toBe('/app/practice/3')
  })

  it('falls back to the list without recent practice', () => {
    expect(recentLearningPath(null)).toBe('/app/practice')
  })
})

describe('reminderPath', () => {
  it('links to the report list with a target session', () => {
    expect(reminderPath(77)).toBe('/app/reports?sessionId=77')
  })
})

describe('moduleProgressText', () => {
  it('shows progress or 暂无 for empty modules', () => {
    expect(moduleProgressText({
      moduleId: 1, moduleName: 'Java', availableCount: 10, doneCount: 4, progressPercent: 40, ctaType: 'CONTINUE',
    })).toBe('4/10 道 · 40%')
    expect(moduleProgressText({
      moduleId: 2, moduleName: '空模块', availableCount: 0, doneCount: 0, progressPercent: 0, ctaType: 'START',
    })).toBe('暂无可用题')
  })
})

describe('buildHeatmapCells', () => {
  it('pads leading/trailing days and marks checked dates', () => {
    const cells = buildHeatmapCells('2026-12', [1, 17])
    expect(cells.length % 7).toBe(0)
    // 2026-12-01 是周二 → 周一补 1 格
    expect(cells[0]).toEqual({ day: null, checked: false })
    expect(cells[1]).toEqual({ day: 1, checked: true })
    expect(cells.filter((cell) => cell.day !== null)).toHaveLength(31)
    expect(cells.find((cell) => cell.day === 17)?.checked).toBe(true)
    expect(cells.find((cell) => cell.day === 2)?.checked).toBe(false)
  })

  it('returns empty cells for an invalid month key', () => {
    expect(buildHeatmapCells('', [1])).toEqual([])
  })
})

describe('formatMonthKey / formatActivityTime', () => {
  it('formats month keys with zero padding', () => {
    expect(formatMonthKey(new Date(2026, 0, 5))).toBe('2026-01')
  })

  it('formats real timestamps and keeps unknown values honest', () => {
    expect(formatActivityTime(null)).toBe('')
    expect(formatActivityTime('')).toBe('')
    expect(formatActivityTime('2026-12-17 21:40:00')).toBe('12-17 21:40')
    expect(formatActivityTime('2026-12-17T09:05:00')).toBe('12-17 09:05')
  })
})
