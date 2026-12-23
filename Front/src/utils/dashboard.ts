import type {
  DashboardModuleProgress,
  DashboardRecentLearning,
  DashboardTask,
  DashboardWeekStats,
} from '@/api/modules/dashboard'

/**
 * 首页看板的纯展示换算（13-A / 13-B / 13-C）。
 *
 * 抽成纯函数便于单测，同时保证「无数据」与「真实零值」展示不同：
 * 没有作答时显示「暂无」，不显示 0%。
 */

/** 本周区间文案：结束日由后端按下周一（不含）返回，这里回退一天用于展示。 */
export function formatWeekRange(week?: DashboardWeekStats | null): string {
  if (!week?.startDate || !week?.endDate) {
    return ''
  }
  const start = toMonthDay(week.startDate)
  const endDate = new Date(`${week.endDate}T00:00:00`)
  if (Number.isNaN(endDate.getTime())) {
    return start
  }
  endDate.setDate(endDate.getDate() - 1)
  const end = `${pad(endDate.getMonth() + 1)}.${pad(endDate.getDate())}`
  return `${start} – ${end}`
}

/** 本周正确率：没有有效作答时返回 null，由页面显示「暂无」。 */
export function weekCorrectRateText(week?: DashboardWeekStats | null): string {
  if (!week || week.practiceCount <= 0) {
    return '暂无'
  }
  return `${Math.round(week.correctRate * 100)}%`
}

/** 知识点正确率同样区分零样本。 */
export function pointCorrectRateText(correctRate: number, sampleCount: number): string {
  if (sampleCount <= 0) {
    return '暂无'
  }
  return `${Math.round(correctRate * 100)}%`
}

/** 任务跳转路径：知识点或模块失效时统一回到题库列表，不留下死链。 */
export function taskPath(task: DashboardTask): string {
  if (task.actionType === 'MISTAKES') {
    return '/app/mistakes'
  }
  if (task.actionType === 'PRACTICE_POINT' && typeof task.pointId === 'number' && task.pointId > 0) {
    return `/app/practice?pointId=${task.pointId}`
  }
  if (task.actionType === 'PRACTICE_MODULE' && typeof task.moduleId === 'number' && task.moduleId > 0) {
    return `/app/practice/${task.moduleId}`
  }
  return '/app/practice'
}

/** 继续学习：有下一题就直达题目，模块已全部做完则只进模块，不重复提交最后一题。 */
export function recentLearningPath(recent?: DashboardRecentLearning | null): string {
  if (!recent || !recent.moduleId) {
    return '/app/practice'
  }
  if (typeof recent.questionId === 'number' && recent.questionId > 0) {
    return `/app/practice/${recent.moduleId}?questionId=${recent.questionId}`
  }
  return `/app/practice/${recent.moduleId}`
}

/** 复盘提醒跳转到对应报告的详情（13-D）。 */
export function reminderPath(sessionId: number): string {
  return `/app/reports?sessionId=${sessionId}`
}

/** 模块进度文案：分母为 0 时不展示百分比。 */
export function moduleProgressText(module: DashboardModuleProgress): string {
  if (module.availableCount <= 0) {
    return '暂无可用题'
  }
  return `${module.doneCount}/${module.availableCount} 道 · ${module.progressPercent}%`
}

/** 学习概览默认展示的模块数量：即使题库扩展到上百模块，首屏密度也不随总量增长。 */
export const OVERVIEW_MODULE_LIMIT = 6

export type OverviewDirectionOption = {
  code: string
  name: string
}

/**
 * 学习概览模块排序：最近学习置顶，其次正在学习（有进度未完成）、已完成，最后是未开始；
 * 同组内保持服务端顺序，保证 100 个模块时默认 6 个仍然是最相关的入口。
 */
export function sortOverviewModules(
  modules: DashboardModuleProgress[],
  recentModuleId?: number | null,
): DashboardModuleProgress[] {
  const rank = (item: DashboardModuleProgress): number => {
    if (recentModuleId != null && item.moduleId === recentModuleId) return 0
    if (item.doneCount > 0 && item.availableCount > 0 && item.doneCount < item.availableCount) return 1
    if (item.doneCount > 0) return 2
    return 3
  }
  return modules
    .map((item, index) => ({ item, index, order: rank(item) }))
    .sort((a, b) => a.order - b.order || a.index - b.index)
    .map((entry) => entry.item)
}

/** 从模块进度里汇总可选学习方向；旧接口没有方向字段时不渲染筛选条。 */
export function buildOverviewDirectionOptions(
  modules: DashboardModuleProgress[],
): OverviewDirectionOption[] {
  const seen = new Map<string, string>()
  for (const item of modules) {
    const code = item.directionCode?.trim()
    if (!code || seen.has(code)) continue
    seen.set(code, item.directionName?.trim() || code)
  }
  return Array.from(seen.entries()).map(([code, name]) => ({ code, name }))
}

/** 按学习方向筛选模块；'all' 或空值表示全部。 */
export function filterOverviewModulesByDirection(
  modules: DashboardModuleProgress[],
  directionCode: string,
): DashboardModuleProgress[] {
  if (!directionCode || directionCode === 'all') {
    return modules
  }
  return modules.filter((item) => item.directionCode === directionCode)
}

/** 同名模块的区分信息：优先展示「方向 · 分类」，缺方向时仅显示分类。 */
export function overviewModuleContext(module: DashboardModuleProgress): string {
  const parts = [module.directionName?.trim(), module.categoryName?.trim()].filter(
    (part): part is string => Boolean(part),
  )
  return parts.join(' · ')
}

function toMonthDay(value: string): string {
  const [, month, day] = value.split('-')
  if (!month || !day) {
    return value
  }
  return `${month}.${day}`
}

function pad(value: number): string {
  return `${value}`.padStart(2, '0')
}

/** 打卡日历单元格：day 为 null 表示月初/月末补位 */
export type HeatCell = {
  day: number | null
  checked: boolean
}

/** 月份 key：YYYY-MM（本地时区） */
export function formatMonthKey(date: Date): string {
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}`
}

/** 按月份与已打卡日期生成按周对齐的日历格子（周一为每周第一天）。 */
export function buildHeatmapCells(monthKey: string, checkedDays: number[]): HeatCell[] {
  const [yearText, monthText] = monthKey.split('-')
  const year = Number(yearText)
  const month = Number(monthText)
  if (!year || !month) {
    return []
  }
  const firstWeekDay = (new Date(year, month - 1, 1).getDay() + 6) % 7
  const daysInMonth = new Date(year, month, 0).getDate()
  const cells: HeatCell[] = []
  for (let i = 0; i < firstWeekDay; i += 1) {
    cells.push({ day: null, checked: false })
  }
  const checkedSet = new Set(checkedDays)
  for (let day = 1; day <= daysInMonth; day += 1) {
    cells.push({ day, checked: checkedSet.has(day) })
  }
  while (cells.length % 7 !== 0) {
    cells.push({ day: null, checked: false })
  }
  return cells
}

/**
 * 最近活动时间展示：只格式化接口实际返回的 answeredAt / finishedAt。
 * 空值返回空串（由页面显示“时间未知”），不伪造时间。
 */
export function formatActivityTime(value?: string | null): string {
  if (!value) {
    return ''
  }
  const normalized = value.includes('T') ? value : value.replace(' ', 'T')
  const date = new Date(normalized)
  if (Number.isNaN(date.getTime())) {
    return value
  }
  return `${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}
