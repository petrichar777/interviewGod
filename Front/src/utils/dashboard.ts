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
