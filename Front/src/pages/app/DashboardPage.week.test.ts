import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import DashboardPage from './DashboardPage.vue'
import WeeklyGoalCard from '@/features/dashboard/WeeklyGoalCard.vue'
import type { DashboardSummary } from '@/api/modules/dashboard'

const requests = vi.hoisted(() => ({
  getDashboardToday: vi.fn(),
  getDashboardSummary: vi.fn(),
  getCheckinHeatmap: vi.fn(),
  checkinToday: vi.fn(),
}))
const routeState = vi.hoisted(() => ({
  path: '/app/dashboard',
  query: {} as Record<string, string>,
}))
vi.mock('vue-router', () => ({ useRoute: () => routeState }))
vi.mock('@/api/modules/dashboard', () => requests)
vi.mock('@/api/modules/interview', () => ({ getResumeQuota: async () => ({ totalRemaining: 1 }) }))
vi.mock('@/stores/auth', () => ({ useAuthStore: () => ({ displayName: '测试账号' }) }))

function mountPage() {
  return mount(DashboardPage, {
    global: { stubs: { RouterLink: true, OnboardingGuide: true } },
  })
}

describe('首页周数据读取', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    routeState.path = '/app/dashboard'
    routeState.query = {}
    requests.getDashboardToday.mockRejectedValue(new Error('今日看板请求失败'))
    requests.getDashboardSummary.mockRejectedValue(new Error('摘要请求失败'))
    requests.getCheckinHeatmap.mockResolvedValue({ checkedDays: [] })
  })

  it('学习概览视图复用同一批请求，不重复调用接口', async () => {
    routeState.query = { view: 'overview' }
    requests.getDashboardSummary.mockResolvedValue({
      ...summaryOf(8),
      totalPracticeCount: 2,
      remainingDailyInterviews: 2,
      interviewQuotaAvailable: true,
      maxDailyInterviews: 6,
      interviewCount: 1,
      totalPracticeTimeMinutes: 30,
    })
    requests.getDashboardToday.mockResolvedValue(todayOf(1))
    requests.getCheckinHeatmap.mockResolvedValue({ month: '2026-12', checkedDays: [1, 2, 3], continuousDays: 8 })
    const page = mountPage()
    await flushPromises()
    expect(page.text()).toContain('学习概览')
    expect(page.text()).toContain('累计刷题时长')
    expect(page.text()).toContain('模块进度')
    expect(page.text()).toContain('本月已打卡 3 天')
    expect(page.text()).toContain('暂无薄弱知识点')
    expect(requests.getDashboardSummary).toHaveBeenCalledTimes(1)
    expect(requests.getDashboardToday).toHaveBeenCalledTimes(1)
    expect(requests.getCheckinHeatmap).toHaveBeenCalledTimes(1)
    page.unmount()
  })

  it('热力图尚在加载时也能显示周数据的双来源错误', async () => {
    requests.getCheckinHeatmap.mockReturnValue(new Promise(() => {}))
    const page = mountPage()
    await flushPromises()
    expect(page.getComponent(WeeklyGoalCard).text()).toContain('本周数据加载失败')
    page.unmount()
  })

  it('周卡重试期间合并连续点击，摘要先恢复即可显示有效零值', async () => {
    const page = mountPage()
    await flushPromises()
    const card = page.getComponent(WeeklyGoalCard)
    let finishSummary!: (value: Pick<DashboardSummary, 'week'>) => void
    requests.getDashboardSummary.mockImplementation(() => new Promise((resolve) => { finishSummary = resolve }))
    const retry = card.get('button').element
    retry.click()
    retry.click()
    await flushPromises()
    expect(requests.getDashboardSummary).toHaveBeenCalledTimes(2)
    expect(requests.getDashboardToday).toHaveBeenCalledTimes(2)
    expect(card.text()).toContain('正在加载本周数据')
    finishSummary({ week: {
      startDate: '2026-12-14', endDate: '2026-12-21', practiceCount: 1,
      doneQuestionCount: 1, correctRate: 0, practiceTimeMinutes: 1, activeDays: 1,
    } })
    await flushPromises()
    expect(card.text()).toContain('0%')
    page.unmount()
  })

  it('R10：额度读取失败时提示重试，不展示为 0 次或满额', async () => {
    requests.getDashboardSummary.mockResolvedValue({
      ...summaryOf(0),
      remainingDailyInterviews: null,
      interviewQuotaAvailable: false,
      maxDailyInterviews: 6,
      interviewCount: 0,
      totalPracticeTimeMinutes: 0,
    })
    requests.getDashboardToday.mockResolvedValue(todayOf(0))
    const page = mountPage()
    await flushPromises()

    expect(page.text()).toContain('面试额度读取失败')
    expect(page.text()).not.toContain('今日面试次数已用完')

    const retry = page.findAll('button').find((item) => item.text().includes('点击重试'))
    await retry!.trigger('click')
    await flushPromises()
    expect(requests.getDashboardSummary).toHaveBeenCalledTimes(2)
    page.unmount()
  })

  it('UI-03：今日面试剩余与累计完成场次分开表述，不再混写为今日已完成', async () => {
    requests.getDashboardSummary.mockResolvedValue({
      ...summaryOf(4),
      remainingDailyInterviews: 4,
      interviewQuotaAvailable: true,
      maxDailyInterviews: 6,
      interviewCount: 30,
      totalPracticeTimeMinutes: 0,
    })
    requests.getDashboardToday.mockResolvedValue(todayOf(0))
    const page = mountPage()
    await flushPromises()

    expect(page.text()).toContain('今日剩余 4 / 6 次')
    expect(page.text()).toContain('累计完成 30 场')
    expect(page.text()).not.toContain('今日面试额度')
    expect(page.text()).not.toContain('已完成 30 场')
    page.unmount()
  })

  it('R10：额度读取成功且剩余为 0 时才提示已用完', async () => {
    requests.getDashboardSummary.mockResolvedValue({
      ...summaryOf(0),
      remainingDailyInterviews: 0,
      interviewQuotaAvailable: true,
      maxDailyInterviews: 6,
      interviewCount: 1,
      totalPracticeTimeMinutes: 0,
    })
    requests.getDashboardToday.mockResolvedValue(todayOf(0))
    const page = mountPage()
    await flushPromises()

    expect(page.text()).toContain('今日面试次数已用完')
    expect(page.text()).not.toContain('面试额度读取失败')
    page.unmount()
  })
})

type Deferred = { resolve: (value: unknown) => void; reject: (reason: unknown) => void }

function defer(): Deferred & { promise: Promise<unknown> } {
  let resolve!: (value: unknown) => void
  let reject!: (reason: unknown) => void
  const promise = new Promise<unknown>((res, rej) => { resolve = res; reject = rej })
  return { promise, resolve, reject }
}

function summaryOf(continuousCheckinDays: number) {
  return { continuousCheckinDays, doneQuestionCount: 1, correctRate: 0, totalPracticeCount: 1 }
}

function todayOf(practiceCount: number) {
  return {
    week: {
      startDate: '2026-12-14', endDate: '2026-12-21', practiceCount,
      doneQuestionCount: practiceCount, correctRate: 0, practiceTimeMinutes: 1, activeDays: 1,
    },
    goal: { weeklyQuestionGoal: 20, doneQuestionCount: 1, progressPercent: 5, achieved: false },
    weakPoints: [], tasks: [], moduleProgress: [],
  }
}

async function clickCheckin(page: ReturnType<typeof mountPage>) {
  const button = page.findAll('button').find((item) => item.text().includes('立即打卡'))
  if (!button) throw new Error('未找到打卡按钮')
  await button.trigger('click')
  await flushPromises()
}

describe('首页周数据并发顺序', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    routeState.path = '/app/dashboard'
    routeState.query = {}
    requests.getDashboardToday.mockRejectedValue(new Error('今日看板请求失败'))
    requests.getDashboardSummary.mockRejectedValue(new Error('摘要请求失败'))
    requests.getCheckinHeatmap.mockResolvedValue({ checkedDays: [] })
    requests.checkinToday.mockResolvedValue({ checkedIn: true, continuousDays: 8 })
  })

  it('打卡触发的重新加载晚于重试返回时，旧响应不覆盖新数据', async () => {
    const page = mountPage()
    await flushPromises()
    const card = page.getComponent(WeeklyGoalCard)

    const retrySummary = defer()
    const retryToday = defer()
    const checkinSummary = defer()
    const checkinToday = defer()
    requests.getDashboardSummary
      .mockImplementationOnce(() => retrySummary.promise)
      .mockImplementationOnce(() => checkinSummary.promise)
    requests.getDashboardToday
      .mockImplementationOnce(() => retryToday.promise)
      .mockImplementationOnce(() => checkinToday.promise)

    card.get('button').element.click()
    await flushPromises()
    await clickCheckin(page)

    checkinSummary.resolve(summaryOf(8))
    checkinToday.resolve(todayOf(2))
    await flushPromises()
    retrySummary.resolve(summaryOf(3))
    retryToday.resolve(todayOf(1))
    await flushPromises()

    expect(page.text()).toContain('连续学习 8 天')
    expect(card.props('week')).toMatchObject({ practiceCount: 2 })
    page.unmount()
  })

  it('旧请求晚到的成功结果不会清掉新请求的失败状态', async () => {
    const page = mountPage()
    await flushPromises()
    const card = page.getComponent(WeeklyGoalCard)

    const retrySummary = defer()
    const retryToday = defer()
    const checkinSummary = defer()
    const checkinToday = defer()
    requests.getDashboardSummary
      .mockImplementationOnce(() => retrySummary.promise)
      .mockImplementationOnce(() => checkinSummary.promise)
    requests.getDashboardToday
      .mockImplementationOnce(() => retryToday.promise)
      .mockImplementationOnce(() => checkinToday.promise)

    card.get('button').element.click()
    await flushPromises()
    await clickCheckin(page)

    checkinSummary.reject(new Error('摘要请求失败'))
    checkinToday.reject(new Error('今日看板请求失败'))
    await flushPromises()
    expect(card.text()).toContain('本周数据加载失败')
    retrySummary.resolve(summaryOf(3))
    retryToday.resolve(todayOf(1))
    await flushPromises()

    expect(card.text()).toContain('本周数据加载失败')
    expect(page.text()).toContain('累计数据加载失败')
    page.unmount()
  })
})
