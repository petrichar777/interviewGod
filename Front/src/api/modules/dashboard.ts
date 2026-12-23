import { apiClient, unwrap } from '@/api/client'

/** 本周作答（13-A）：时间范围为 Asia/Shanghai 本周，完成题数按去重题目计 */
export type DashboardWeekStats = {
  startDate: string
  endDate: string
  practiceCount: number
  doneQuestionCount: number
  correctRate: number
  practiceTimeMinutes: number
  activeDays: number
}

export type DashboardSummary = {
  doneQuestionCount: number
  /** 累计有效作答次数：为 0 时正确率显示「暂无」而不是 0% */
  totalPracticeCount?: number
  correctRate: number
  interviewCount: number
  totalPracticeTimeMinutes: number
  continuousCheckinDays: number
  /** 读取额度异常时为 null，不能当作真实剩余次数 */
  remainingDailyInterviews: number | null
  /** false 表示每日额度读取失败，需提示恢复而不是展示满额或 0 */
  interviewQuotaAvailable?: boolean
  maxDailyInterviews: number
  week?: DashboardWeekStats | null
}

export type CheckinResult = {
  checkedIn: boolean
  continuousDays: number
}

export type CheckinHeatmap = {
  month: string
  checkedDays: number[]
  continuousDays: number
}

export type DashboardRecommendedPracticeItem = {
  moduleId: number
  moduleName: string
  description: string
  ctaText: string
  ctaType: 'START' | 'CONTINUE'
  categoryCode: 'backend' | 'frontend' | 'algorithm'
}

export type DashboardRecommendedPractices = {
  list: DashboardRecommendedPracticeItem[]
}

/** 个人周目标（13-C）：未保存过目标时后端返回默认目标，updatedAt 为空 */
export type DashboardLearningGoal = {
  weeklyQuestionGoal: number
  doneQuestionCount: number
  progressPercent: number
  achieved: boolean
  updatedAt?: string | null
}

/** 今日任务（13-B）：可用题数为 0 的任务后端不会下发 */
export type DashboardTask = {
  type: 'MISTAKE' | 'WEAK_POINT' | 'MODULE'
  title: string
  reason: string
  availableCount: number
  ctaText: string
  actionType: 'MISTAKES' | 'PRACTICE_POINT' | 'PRACTICE_MODULE'
  moduleId?: number | null
  pointId?: number | null
}

export type DashboardWeakPoint = {
  pointId: number
  pointName: string
  sampleCount: number
  wrongCount: number
  correctRate: number
  availableCount: number
  reason: string
}

export type DashboardModuleProgress = {
  moduleId: number
  moduleName: string
  /** 所属分类（用于同名模块区分与方向筛选；旧接口可能缺省） */
  categoryName?: string | null
  /** 所属学习方向（题库方向） */
  directionCode?: string | null
  directionName?: string | null
  availableCount: number
  doneCount: number
  progressPercent: number
  ctaType: 'START' | 'CONTINUE'
}

export type DashboardRecentLearning = {
  moduleId: number
  moduleName: string
  questionId?: number | null
  answeredAt?: string | null
  doneCount: number
  availableCount: number
}

export type DashboardRecentReport = {
  sessionId: number
  title?: string | null
  finishedAt?: string | null
  totalScore?: number | null
}

export type DashboardToday = {
  week: DashboardWeekStats
  goal: DashboardLearningGoal
  weakPoints: DashboardWeakPoint[]
  tasks: DashboardTask[]
  moduleProgress: DashboardModuleProgress[]
  recentLearning?: DashboardRecentLearning | null
  recentReport?: DashboardRecentReport | null
  reminder?: DashboardRecentReport | null
}

export function getDashboardSummary() {
  return unwrap<DashboardSummary>(apiClient.get('/api/dashboard/summary'))
}

/** 首页「今天先练什么」（13-B / 13-C / 13-D）：只用本地数据，不触发 AI */
export function getDashboardToday() {
  return unwrap<DashboardToday>(apiClient.get('/api/dashboard/today'))
}

/** 保存个人周目标（13-C）：按用户唯一，重复保存即覆盖 */
export function saveLearningGoal(weeklyQuestionGoal: number) {
  return unwrap<DashboardLearningGoal>(
    apiClient.put('/api/users/me/learning-goal', { weeklyQuestionGoal }),
  )
}

/** 关闭复盘提醒（13-D）：同一场报告关闭后不再弹出 */
export function dismissDashboardReminder(sessionId: number) {
  return unwrap<{ sessionId: number; dismissed: boolean }>(
    apiClient.put(`/api/dashboard/reminders/${sessionId}/dismiss`),
  )
}

export function checkinToday() {
  return unwrap<CheckinResult>(apiClient.post('/api/checkin'))
}

export function getCheckinHeatmap(month: string) {
  return unwrap<CheckinHeatmap>(apiClient.get('/api/checkin/heatmap', { params: { month } }))
}

export function getRecommendedPractices(limit = 2) {
  return unwrap<DashboardRecommendedPractices>(apiClient.get('/api/dashboard/recommended-practices', { params: { limit } }))
}
