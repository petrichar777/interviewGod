import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { reactive } from 'vue'

const api = vi.hoisted(() => ({
  getReportList: vi.fn(),
  getTrendScores: vi.fn(),
  getReportDetail: vi.fn(),
  getDerivedSessions: vi.fn(),
  getInterviewSessionInfo: vi.fn(),
  listInterviewMessages: vi.fn(),
  downloadReportPdf: vi.fn(),
  getSampleAnswers: vi.fn(),
  generateSampleAnswer: vi.fn(),
  getInterviewReverseQa: vi.fn(),
  getRelatedQuestions: vi.fn(),
  createRetrainSession: vi.fn(),
}))
const dash = vi.hoisted(() => ({ getDashboardSummary: vi.fn() }))
const toasts = vi.hoisted(() => ({ showErrorToast: vi.fn(), showSuccessToast: vi.fn(), showWarningToast: vi.fn() }))
const routeState = vi.hoisted(() => ({ current: { path: '/app/reports', query: {} as Record<string, string> } }))
const pushMock = vi.hoisted(() => vi.fn())

vi.mock('vue-router', () => ({
  useRoute: () => routeState.current,
  useRouter: () => ({ push: pushMock }),
}))
vi.mock('@/utils/toast', () => toasts)
vi.mock('@/utils/track', () => ({ track: vi.fn() }))
vi.mock('@/api/modules/interview', () => api)
vi.mock('@/api/modules/dashboard', () => dash)

import InterviewReportPage from './InterviewReportPage.vue'

function reportItem(overrides: Record<string, unknown> = {}) {
  return {
    sessionId: 10,
    title: 'Java 后端开发工程师（实习） - 模拟面试',
    mode: 'COMPREHENSIVE',
    style: 'GUIDED',
    totalScore: 82,
    finishedAt: '2026-12-16T20:14:00',
    turnCount: 6,
    coverageRate: 67,
    isRetrain: false,
    ...overrides,
  }
}

function evaluation(overrides: Record<string, unknown> = {}) {
  return {
    totalScore: 82,
    summary: '整体表现稳健：基础概念回答准确，能回到真实项目说明取舍。',
    dimensions: [
      {
        name: '专业知识',
        score: 32,
        maxScore: 40,
        comment: '基础概念准确，能区分聚簇索引与二级索引。',
        evidence: [{ turnNo: 1, quote: '联合索引遵循最左前缀' }],
      },
      {
        name: '项目经历',
        score: 26,
        maxScore: 35,
        comment: '能讲清职责边界，但量化结果不足。',
        evidence: [{ turnNo: 2, quote: '接口耗时从 180ms 降到 45ms' }],
      },
      {
        name: '系统设计',
        score: null,
        maxScore: 25,
        comment: '',
        evidenceInsufficient: true,
      },
    ],
    highlights: '能结合订单中心重构的真实经历说明索引设计依据。',
    improvements: '补充可核实的量化结果与高并发场景下的降级顺序。',
    suggestion: '先补齐 Redis 与数据库的一致性取舍，再练 2 道系统设计口述题。',
    resumeAdvice: '订单中心重构这一条替换为可核实的指标对比。',
    coveragePlan: [
      { ability: 'Java 基础与集合', covered: true, turnNo: 1, performance: '能说明集合选型与扩容影响' },
      { ability: 'MySQL 索引与事务', covered: true, turnNo: 2, performance: '联合索引顺序与最左前缀解释清晰' },
      { ability: '分布式与高并发', covered: false, performance: null },
    ],
    coverageRate: 67,
    sessionDegraded: false,
    retrainNotice: null,
    ...overrides,
  }
}

function messages() {
  return [
    { id: 1, role: 'assistant', kind: 'QUESTION', turnNo: 1, content: '先做个简单的自我介绍。', createdAt: '2026-12-16T20:14:00' },
    { id: 2, role: 'user', kind: 'ANSWER', turnNo: 1, content: '我的回答 A：我负责查询链路改造。', createdAt: '2026-12-16T20:15:00' },
    { id: 3, role: 'assistant', kind: 'ASSISTANT', turnNo: 2, content: '联合索引的顺序怎么设计？', reviewType: 'POSITIVE', reviewContent: '回答有条理。', createdAt: '2026-12-16T20:16:00' },
    { id: 4, role: 'user', kind: 'ANSWER', turnNo: 2, content: '我的回答 B：等值列在前范围列在后。', createdAt: '2026-12-16T20:17:00' },
  ]
}

function sessionInfo(overrides: Record<string, unknown> = {}) {
  return {
    sessionId: 10,
    sessionCode: 'S-10',
    title: 'Java 后端开发工程师（实习） - 模拟面试',
    mode: 'COMPREHENSIVE',
    style: 'GUIDED',
    status: 'FINISHED',
    welcomeText: '',
    algoFlow: null,
    startedAt: '2026-12-16T20:14:00',
    finishedAt: '2026-12-16T20:40:00',
    interviewPhase: 'EVALUATING',
    featureFlags: { coverageDriven: true, trainingMode: true, prescriptionReport: true },
    turnPlan: {
      strategy: 'COVERAGE_DRIVEN',
      totalTurns: 6,
      plannedAbilities: 4,
      coveredAbilities: 2,
      goals: [],
    },
    questionDurations: { 1: 82000, 2: 64000 },
    trainingSummary: { hintCount: 1, skipCount: 0, skippedAbilities: [] },
    ...overrides,
  }
}

function defaultMocks() {
  api.getReportList.mockResolvedValue({
    list: [reportItem(), reportItem({ sessionId: 9, title: '算法工程师实习生 - 算法面试', mode: 'ALGORITHM', style: 'PRESSURE', totalScore: 68 })],
    page: 1,
    size: 8,
    total: 2,
    scoredCount: 2,
    avgScore: 75,
    maxScore: 82,
  })
  api.getTrendScores.mockResolvedValue([
    reportItem({ sessionId: 8, totalScore: 64, turnCount: 3 }),
    reportItem({ sessionId: 9, totalScore: 68, turnCount: 4 }),
    reportItem({ sessionId: 10, totalScore: 82, turnCount: 6 }),
  ])
  api.getReportDetail.mockResolvedValue(evaluation())
  api.listInterviewMessages.mockResolvedValue(messages())
  api.getInterviewSessionInfo.mockImplementation((id: number) =>
    Promise.resolve(
      id === 11
        ? sessionInfo({ sessionId: 11, title: '专项练习 · MySQL 索引与事务', status: 'FINISHED' })
        : sessionInfo(),
    ),
  )
  api.getDerivedSessions.mockImplementation((id: number) =>
    Promise.resolve(
      id === 10
        ? { items: [{ sessionId: 11, title: '专项练习 · MySQL 索引与事务', turnCount: 3, totalScore: 71 }] }
        : { items: [] },
    ),
  )
  api.downloadReportPdf.mockResolvedValue(undefined)
  api.getSampleAnswers.mockResolvedValue({ items: {}, totalCount: 0, readyCount: 0 })
  api.generateSampleAnswer.mockResolvedValue({ status: 'INSUFFICIENT', message: '缺证据' })
  api.getInterviewReverseQa.mockResolvedValue({ status: 'READY', suggestions: [] })
  api.getRelatedQuestions.mockResolvedValue({ count: 0, questions: [], practicePath: '' })
  api.createRetrainSession.mockResolvedValue({})
  dash.getDashboardSummary.mockResolvedValue({
    remainingInterviews: 4,
    interviewQuotaAvailable: true,
    remainingDailyInterviews: 4,
    maxDailyInterviews: 6,
  })
}

async function mountPage(query: Record<string, string> = {}) {
  const pinia = createPinia()
  setActivePinia(pinia)
  routeState.current = reactive({ path: '/app/reports', query: { ...query } })
  const wrapper = mount(InterviewReportPage, { global: { plugins: [pinia] } })
  await flushPromises()
  return wrapper
}

function tab(wrapper: ReturnType<typeof mount>, key: string) {
  return wrapper.get(`[data-tab="${key}"]`)
}

describe('InterviewReportPage · 面试记录与单场报告阅读（UX-05）', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    routeState.current = reactive({ path: '/app/reports', query: {} })
    pushMock.mockImplementation((location: string | { path?: string; query?: Record<string, string> }) => {
      if (typeof location === 'string') {
        routeState.current.path = location
        return Promise.resolve()
      }
      routeState.current.path = location.path ?? routeState.current.path
      routeState.current.query = location.query ?? {}
      return Promise.resolve()
    })
    defaultMocks()
  })

  it('列表视图：统计口径、轮次差提示、趋势图与点击进入同路由阅读视图', async () => {
    const wrapper = await mountPage()
    expect(wrapper.text()).toContain('面试记录')
    expect(wrapper.text()).toContain('共 2 次面试记录')
    expect(wrapper.text()).toContain('75 分')
    expect(wrapper.text()).toContain('82 分')
    // 最近两场相差 2 轮（不足 3 轮）时不提示
    expect(wrapper.text()).not.toContain('最近两场相差')
    expect(wrapper.find('svg[role="img"]').exists()).toBe(true)

    await wrapper.findAll('[data-session-id]')[0].trigger('click')
    await flushPromises()
    expect(pushMock).toHaveBeenCalledWith({ path: '/app/reports', query: { sessionId: '10' } })
    expect(wrapper.findAll('h1')).toHaveLength(1)
    expect(wrapper.get('h1').text()).toBe('Java 后端开发工程师（实习） - 模拟面试')
    wrapper.unmount()
  })

  it('UI-06：窄屏默认收起趋势图，历史列表优先，可手动展开/收起', async () => {
    const originalMatchMedia = window.matchMedia
    Object.defineProperty(window, 'matchMedia', {
      configurable: true,
      writable: true,
      value: vi.fn().mockReturnValue({ matches: true, media: '(max-width: 639px)', addEventListener: vi.fn(), removeEventListener: vi.fn() }),
    })
    try {
      const wrapper = await mountPage()
      expect(wrapper.find('svg[role="img"]').exists()).toBe(false)
      const toggle = wrapper.findAll('button').find((item) => item.text().includes('展开趋势图'))!
      expect(toggle.attributes('aria-expanded')).toBe('false')
      await toggle.trigger('click')
      expect(wrapper.find('svg[role="img"]').exists()).toBe(true)
      expect(wrapper.findAll('button').some((item) => item.text().includes('收起趋势图'))).toBe(true)
      await wrapper.findAll('button').find((item) => item.text().includes('收起趋势图'))!.trigger('click')
      expect(wrapper.find('svg[role="img"]').exists()).toBe(false)
      wrapper.unmount()
    } finally {
      Object.defineProperty(window, 'matchMedia', { configurable: true, writable: true, value: originalMatchMedia })
    }
  })

  it('UI-07：历史记录列表轮次为 0 时显示轮次暂无，详情不把缺失明细伪装成 0 轮或 0% 完成度', async () => {
    api.getReportList.mockResolvedValue({
      list: [reportItem({ sessionId: 10, totalScore: 64, coverageRate: 50, turnCount: 0 })],
      page: 1,
      size: 8,
      total: 1,
      scoredCount: 1,
      avgScore: 64,
      maxScore: 64,
    })
    const listWrapper = await mountPage()
    expect(listWrapper.text()).toContain('轮次暂无')
    expect(listWrapper.text()).toContain('覆盖 50%')
    expect(listWrapper.text()).not.toContain('0 轮')
    listWrapper.unmount()

    api.listInterviewMessages.mockResolvedValue([])
    api.getReportDetail.mockResolvedValue(evaluation({ totalScore: 64, coverageRate: 50 }))
    const detailWrapper = await mountPage({ sessionId: '10' })
    const text = detailWrapper.text()
    expect(text).toContain('64')
    expect(text).toContain('作答轮次未知')
    expect(text).toContain('完成度未知')
    expect(text).toContain('缺少可统计的对话明细')
    expect(text).toContain('未改写原始统计')
    expect(text).not.toContain('作答 0 轮')
    expect(text).not.toContain('完成度 0%')
    detailWrapper.unmount()
  })

  it('无已评估场次时平均/最高显示「—」而非 0 分', async () => {
    api.getReportList.mockResolvedValue({
      list: [reportItem({ sessionId: 20, totalScore: null, coverageRate: null, turnCount: 4 })],
      page: 1,
      size: 8,
      total: 1,
      scoredCount: 0,
      avgScore: 0,
      maxScore: 0,
    })
    const wrapper = await mountPage()
    expect(wrapper.text()).toContain('暂无已评估面试')
    expect(wrapper.text()).not.toContain('0 分')
    wrapper.unmount()
  })

  it('空列表与筛选为空分别给出可操作空态', async () => {
    api.getReportList.mockResolvedValueOnce({
      list: [],
      page: 1,
      size: 8,
      total: 0,
      scoredCount: 0,
      avgScore: 0,
      maxScore: 0,
    })
    const wrapper = await mountPage()
    expect(wrapper.text()).toContain('还没有面试记录')
    await wrapper.findAll('button').find((item) => item.text().includes('去开始一场 AI 模拟面试'))!.trigger('click')
    expect(pushMock).toHaveBeenCalledWith('/app/interview/setup')

    // 筛选后为空：提示可切回全部
    api.getReportList.mockResolvedValue({
      list: [],
      page: 1,
      size: 8,
      total: 0,
      scoredCount: 0,
      avgScore: 0,
      maxScore: 0,
    })
    const filtered = await mountPage()
    await filtered.get('[data-filter="ALGORITHM"]').trigger('click')
    await flushPromises()
    expect(filtered.text()).toContain('当前筛选（算法面试）下暂无面试记录')
    const resetButton = filtered.findAll('button').find((item) => item.text().includes('查看全部面试'))
    await resetButton!.trigger('click')
    await flushPromises()
    expect(api.getReportList).toHaveBeenLastCalledWith({ page: 1, size: 8 })
    filtered.unmount()
    wrapper.unmount()
  })

  it('深链阅读：标题只出现一次；四视图各司其职，证据可定位到回放轮次', async () => {
    const wrapper = await mountPage({ sessionId: '10' })
    expect(api.getReportDetail).toHaveBeenCalledWith(10)

    // 标题只出现一次
    const headings = wrapper.findAll('h1')
    expect(headings).toHaveLength(1)
    expect(headings[0].text()).toBe('Java 后端开发工程师（实习） - 模拟面试')
    expect(wrapper.text()).not.toContain('面试评估报告')

    // 综合评估：总评 / 亮点 / 优先改进；不重复覆盖详情、节奏、参考表达
    expect(tab(wrapper, 'overview').attributes('aria-selected')).toBe('true')
    expect(wrapper.text()).toContain('总体评价')
    expect(wrapper.text()).toContain('亮点')
    expect(wrapper.text()).toContain('优先改进')
    expect(wrapper.text()).toContain('岗位能力覆盖 2 / 3 项（67%）')
    expect(wrapper.text()).not.toContain('岗位能力覆盖详情')
    expect(wrapper.text()).not.toContain('答题节奏')
    expect(wrapper.text()).not.toContain('参考思路，非唯一答案')

    // 能力分析：维度证据 + 覆盖详情
    await tab(wrapper, 'ability').trigger('click')
    expect(wrapper.text()).toContain('专业知识')
    expect(wrapper.text()).toContain('证据不足，未给分')
    expect(wrapper.text()).toContain('岗位能力覆盖详情')
    expect(wrapper.text()).toContain('覆盖率 67%')
    expect(wrapper.text()).not.toContain('答题节奏')

    // 点击证据跳转到回放并高亮对应轮次
    const evidence = wrapper.findAll('button').find((item) => item.text().includes('第 2 轮') && item.text().includes('180ms'))
    expect(evidence).toBeTruthy()
    await evidence!.trigger('click')
    await flushPromises()
    expect(tab(wrapper, 'replay').attributes('aria-selected')).toBe('true')
    const target = wrapper.get('#report-replay [data-turn-no="2"]')
    expect(target.classes()).toContain('ring-2')
    expect(wrapper.text()).toContain('我的回答 B：等值列在前范围列在后。')
    expect(wrapper.text()).toContain('答题节奏')
    expect(wrapper.text()).toContain('第 1 轮 · 82 秒')
    expect(wrapper.text()).toContain('反问环节')
    expect(wrapper.text()).toContain('训练辅助')
    expect(wrapper.text()).toContain('使用提示 1 次')

    // 改进计划：学习建议 / 简历建议 / 参考表达 / 衍生专项 / 下一步；无未立项入口
    await tab(wrapper, 'plan').trigger('click')
    expect(wrapper.text()).toContain('学习建议')
    expect(wrapper.text()).toContain('简历优化建议')
    expect(wrapper.text()).toContain('参考思路，非唯一答案')
    expect(wrapper.text()).toContain('由本场衍生')
    expect(wrapper.text()).toContain('专项练习 · MySQL 索引与事务')
    expect(wrapper.text()).toContain('再进行一场模拟面试')
    expect(wrapper.text()).not.toContain('加入学习计划')

    // 点击衍生专项：同路由切换 sessionId 并加载对应报告
    const derivedButton = wrapper.findAll('button').find((item) => item.text().includes('专项练习 · MySQL 索引与事务') && item.text().includes('71 分'))
    await derivedButton!.trigger('click')
    await flushPromises()
    expect(pushMock).toHaveBeenCalledWith({ path: '/app/reports', query: { sessionId: '11' } })
    expect(api.getReportDetail).toHaveBeenCalledWith(11)
    expect(wrapper.get('h1').text()).toBe('专项练习 · MySQL 索引与事务')
    wrapper.unmount()
  })

  it('降级场次：不展示覆盖率结论，能力分析不展示覆盖详情', async () => {
    api.getReportDetail.mockResolvedValue(
      evaluation({ sessionDegraded: true, sessionDegradedNotice: '预检超时，本场按固定轮次进行。' }),
    )
    const wrapper = await mountPage({ sessionId: '10' })
    expect(wrapper.text()).toContain('预检超时，本场按固定轮次进行。')
    expect(wrapper.text()).toContain('固定轮次 · 覆盖率不参与结论')
    expect(wrapper.text()).not.toContain('覆盖率 67%')

    await tab(wrapper, 'ability').trigger('click')
    expect(wrapper.text()).toContain('不展示岗位能力覆盖详情')
    expect(wrapper.text()).not.toContain('覆盖率 67%')
    expect(wrapper.text()).not.toContain('分布式与高并发')
    wrapper.unmount()
  })

  it('整场未评估（40401）给出明确说明与回到对话页的出口', async () => {
    api.getReportDetail.mockRejectedValue(Object.assign(new Error('未评估'), { code: 40401 }))
    const wrapper = await mountPage({ sessionId: '10' })
    expect(wrapper.text()).toContain('本场面试尚未生成评估报告')
    await wrapper.findAll('button').find((item) => item.text().includes('去面试对话页生成评估'))!.trigger('click')
    expect(pushMock).toHaveBeenCalledWith('/app/interview/10?mode=comprehensive')
    wrapper.unmount()
  })

  it('详情加载失败显示重试并可恢复；导出 PDF 失败给出反馈', async () => {
    api.getReportDetail.mockRejectedValueOnce(new Error('网络异常'))
    const wrapper = await mountPage({ sessionId: '10' })
    expect(wrapper.text()).toContain('报告加载失败')
    await wrapper.findAll('button').find((item) => item.text().trim() === '重试')!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('总体评价')

    await wrapper.findAll('button').find((item) => item.text().includes('导出 PDF'))!.trigger('click')
    await flushPromises()
    expect(api.downloadReportPdf).toHaveBeenCalledWith(10)

    api.downloadReportPdf.mockRejectedValueOnce(new Error('导出服务不可用'))
    await wrapper.findAll('button').find((item) => item.text().includes('导出 PDF'))!.trigger('click')
    await flushPromises()
    expect(toasts.showErrorToast).toHaveBeenCalledWith('导出服务不可用', '导出失败', 'top-right')
    wrapper.unmount()
  })

  it('返回列表清除阅读视图并保留列表已加载的数据', async () => {
    const wrapper = await mountPage({ sessionId: '10' })
    await wrapper.get('button[aria-label="返回面试记录"]').trigger('click')
    await flushPromises()
    expect(pushMock).toHaveBeenCalledWith({ path: '/app/reports' })
    expect(wrapper.text()).toContain('面试记录')
    expect(wrapper.text()).toContain('共 2 次面试记录')
    expect(wrapper.findAll('h1')).toHaveLength(1)
    expect(wrapper.get('h1').text()).toBe('面试记录')
    wrapper.unmount()
  })

  it('F03：消息接口失败时保留报告，轮次/完成度显示未知，回放可单独重试', async () => {
    // 列表也不含该场次（无权威列表口径可用）→ 轮次必须显示未知，不能显示 0 轮或 100%
    api.getReportList.mockResolvedValue({
      list: [],
      page: 1,
      size: 8,
      total: 0,
      scoredCount: 0,
      avgScore: 0,
      maxScore: 0,
    })
    api.listInterviewMessages.mockRejectedValueOnce(new Error('消息服务 500'))
    const wrapper = await mountPage({ sessionId: '10' })

    // 报告其余内容仍可读
    expect(wrapper.text()).toContain('总体评价')
    expect(wrapper.text()).toContain('优先改进')
    // 不把失败显示为 0 轮或 100% 完成
    expect(wrapper.text()).not.toContain('作答 0 轮')
    expect(wrapper.text()).toContain('作答轮次未知')
    expect(wrapper.text()).toContain('完成度未知')
    expect(wrapper.text()).not.toContain('完成度 100%')
    expect(wrapper.text()).not.toContain('完成度 0%')
    expect(wrapper.text()).toContain('对话记录读取失败（消息服务 500）')
    expect(wrapper.text()).toContain('作答轮次显示为未知')

    // 回放标签：失败态 + 重试，不显示空回放
    await tab(wrapper, 'replay').trigger('click')
    expect(wrapper.text()).toContain('对话回放加载失败')
    expect(wrapper.text()).toContain('报告维度、点评与改进建议不受影响')
    expect(wrapper.text()).not.toContain('该面试暂无对话记录')

    // 单独重试回放成功：恢复消息、轮次与完成度，无需重取整份报告
    const detailCalls = api.getReportDetail.mock.calls.length
    const retry = wrapper.findAll('button').find((item) => item.text().trim() === '重试回放')
    expect(retry).toBeTruthy()
    await retry!.trigger('click')
    await flushPromises()
    expect(api.getReportDetail.mock.calls.length).toBe(detailCalls)
    expect(api.listInterviewMessages.mock.calls.length).toBe(2)
    expect(wrapper.text()).toContain('我的回答 A')
    expect(wrapper.text()).not.toContain('对话回放加载失败')
    expect(wrapper.text()).not.toContain('对话记录读取失败')
    await tab(wrapper, 'overview').trigger('click')
    expect(wrapper.text()).toContain('作答 2 轮')
    expect(wrapper.text()).toContain('完成度 33%')
    wrapper.unmount()
  })

  it('F03：消息失败但记录列表带权威轮数时，使用列表口径并明确标注来源', async () => {
    api.getReportList.mockResolvedValue({
      list: [reportItem({ sessionId: 10, turnCount: 6 })],
      page: 1,
      size: 8,
      total: 1,
      scoredCount: 1,
      avgScore: 82,
      maxScore: 82,
    })
    api.listInterviewMessages.mockRejectedValueOnce(new Error('回放服务不可用'))
    const wrapper = await mountPage()
    await wrapper.get('[data-session-id="10"]').trigger('click')
    await flushPromises()

    expect(wrapper.get('h1').text()).toBe('Java 后端开发工程师（实习） - 模拟面试')
    expect(wrapper.text()).toContain('作答 6 轮（列表口径）')
    expect(wrapper.text()).toContain('作答轮次改用记录列表口径（6 轮）')
    // 计划 6 轮（会话信息成功）与列表口径 6 轮均有来源
    expect(wrapper.text()).toContain('完成度 100%')
    expect(wrapper.text()).not.toContain('作答轮次未知')
    wrapper.unmount()
  })

  it('F03：会话计划失败时不用实际轮数推导完成度，回放节奏可单独重试恢复', async () => {
    api.getInterviewSessionInfo.mockRejectedValueOnce(new Error('会话服务超时'))
    const wrapper = await mountPage({ sessionId: '10' })

    expect(wrapper.text()).toContain('总体评价')
    expect(wrapper.text()).toContain('作答 2 轮')
    expect(wrapper.text()).toContain('完成度未知')
    expect(wrapper.text()).not.toContain('完成度 100%')
    expect(wrapper.text()).not.toContain('完成度 33%')
    expect(wrapper.text()).toContain('会话计划读取失败（会话服务超时）')

    await tab(wrapper, 'replay').trigger('click')
    // 回放不受会话信息失败影响
    expect(wrapper.text()).toContain('我的回答 A')
    expect(wrapper.text()).toContain('答题节奏与训练辅助暂不可用')
    expect(wrapper.text()).not.toContain('第 1 轮 · 82 秒')
    expect(wrapper.text()).not.toContain('使用提示 1 次')

    const retry = wrapper.findAll('button').find((item) => item.text().trim() === '重试会话信息')
    expect(retry).toBeTruthy()
    await retry!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).not.toContain('会话计划读取失败')
    expect(wrapper.text()).toContain('第 1 轮 · 82 秒')
    expect(wrapper.text()).toContain('使用提示 1 次')
    await tab(wrapper, 'overview').trigger('click')
    expect(wrapper.text()).toContain('完成度 33%')
    wrapper.unmount()
  })

  it('F03：会话信息成功但无轮次计划时完成度未知，不用实际轮数回填分母', async () => {
    api.getInterviewSessionInfo.mockResolvedValueOnce(sessionInfo({ turnPlan: null }))
    const wrapper = await mountPage({ sessionId: '10' })
    expect(wrapper.text()).toContain('作答 2 轮')
    expect(wrapper.text()).toContain('完成度未知')
    expect(wrapper.text()).not.toContain('完成度 100%')
    expect(wrapper.text()).not.toContain('完成度 33%')
    wrapper.unmount()
  })

  it('F03：旧场次无回放消息（读取成功但为空）与回放失败区分', async () => {
    api.listInterviewMessages.mockResolvedValue([])
    const wrapper = await mountPage({ sessionId: '10' })
    // 消息为空但同场次记录列表有权威轮数：使用列表口径而非 0 轮，且不视为加载失败
    expect(wrapper.text()).toContain('作答 6 轮（列表口径）')
    expect(wrapper.text()).not.toContain('作答轮次未知')
    expect(wrapper.text()).not.toContain('对话记录读取失败')

    await tab(wrapper, 'replay').trigger('click')
    expect(wrapper.text()).toContain('该面试暂无对话记录')
    expect(wrapper.text()).not.toContain('对话回放加载失败')
    expect(wrapper.findAll('button').filter((item) => item.text().trim() === '重试回放')).toHaveLength(0)
    wrapper.unmount()
  })

  it('F03：满足既有完整覆盖规则时仍按 100% 展示完成度', async () => {
    api.getReportDetail.mockResolvedValue(
      evaluation({
        coveragePlan: [
          { ability: 'Java 基础与集合', covered: true, turnNo: 1, performance: '已覆盖' },
          { ability: 'MySQL 索引与事务', covered: true, turnNo: 2, performance: '已覆盖' },
        ],
        coverageRate: 100,
      }),
    )
    api.listInterviewMessages.mockResolvedValue([])
    const wrapper = await mountPage({ sessionId: '10' })
    expect(wrapper.text()).toContain('完成度 100%')
    expect(wrapper.text()).not.toContain('完成度未知')
    wrapper.unmount()
  })

  it('N02：跨场次切换时列表 seed 按 sessionId 隔离，不借用上一场轮数与元信息', async () => {
    api.getInterviewSessionInfo.mockImplementation((id: number) =>
      Promise.resolve(
        id === 11
          ? sessionInfo({ sessionId: 11, title: '另一个场次', mode: 'ALGORITHM', style: 'PRESSURE', finishedAt: '2026-12-15T09:00:00' })
          : sessionInfo({ sessionId: 10 }),
      ),
    )
    api.listInterviewMessages.mockImplementation((id: number) =>
      id === 11 ? Promise.reject(new Error('消息服务 500')) : Promise.resolve(messages()),
    )
    const wrapper = await mountPage()
    await wrapper.get('[data-session-id="10"]').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('作答 2 轮')

    // 保持同一组件实例直接切到场次 11（场次 11 没有列表种子）
    routeState.current.query = { sessionId: '11' }
    await flushPromises()
    await flushPromises()

    expect(wrapper.get('h1').text()).toBe('另一个场次')
    // 不继承场次 10 的列表轮数 6，也不推导 100% 完成度
    expect(wrapper.text()).toContain('作答轮次未知')
    expect(wrapper.text()).toContain('完成度未知')
    expect(wrapper.text()).not.toContain('作答 6 轮（列表口径）')
    expect(wrapper.text()).not.toContain('完成度 100%')
    // 模式/风格来自场次 11 的会话信息，不借用场次 10 的引导式/综合
    expect(wrapper.text()).toContain('算法面试')
    expect(wrapper.text()).toContain('压力式')
    expect(wrapper.text()).not.toContain('引导式')
    expect(wrapper.text()).toContain('对话记录读取失败（消息服务 500）')
    wrapper.unmount()
  })

  it('N02：浏览器回退/前进与两场次不同轮数互不串用', async () => {
    api.getReportList.mockResolvedValue({
      list: [
        reportItem({ sessionId: 10, turnCount: 6 }),
        reportItem({ sessionId: 11, title: '另一个场次', mode: 'ALGORITHM', style: 'PRESSURE', turnCount: 3, totalScore: 71, coverageRate: 50 }),
      ],
      page: 1,
      size: 8,
      total: 2,
      scoredCount: 2,
      avgScore: 76,
      maxScore: 82,
    })
    api.getInterviewSessionInfo.mockImplementation((id: number) =>
      Promise.resolve(
        sessionInfo({
          sessionId: id,
          title: id === 11 ? '另一个场次' : 'Java 后端开发工程师（实习） - 模拟面试',
          mode: id === 11 ? 'ALGORITHM' : 'COMPREHENSIVE',
          style: id === 11 ? 'PRESSURE' : 'GUIDED',
          turnPlan: { strategy: 'COVERAGE_DRIVEN', totalTurns: id === 11 ? 3 : 6, plannedAbilities: 4, coveredAbilities: 2, goals: [] },
        }),
      ),
    )
    // 两场消息均失败：轮数/完成度只走同场次的列表口径
    api.listInterviewMessages.mockRejectedValue(new Error('回放服务不可用'))
    const wrapper = await mountPage()
    await wrapper.get('[data-session-id="10"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('h1').text()).toBe('Java 后端开发工程师（实习） - 模拟面试')
    expect(wrapper.text()).toContain('作答 6 轮（列表口径）')

    // 直接跳到场次 11：使用场次 11 自己的列表轮数 3，而非场次 10 的 6
    routeState.current.query = { sessionId: '11' }
    await flushPromises()
    await flushPromises()
    expect(wrapper.get('h1').text()).toBe('另一个场次')
    expect(wrapper.text()).toContain('作答 3 轮（列表口径）')
    expect(wrapper.text()).not.toContain('作答 6 轮（列表口径）')

    // 回退到列表（清空阅读态）再前进回场次 10：从同场次列表重新取得 6 轮
    routeState.current.query = {}
    await flushPromises()
    expect(wrapper.text()).toContain('面试记录')
    routeState.current.query = { sessionId: '10' }
    await flushPromises()
    await flushPromises()
    expect(wrapper.get('h1').text()).toBe('Java 后端开发工程师（实习） - 模拟面试')
    expect(wrapper.text()).toContain('作答 6 轮（列表口径）')
    expect(wrapper.text()).not.toContain('作答 3 轮（列表口径）')

    // 再前进到场次 11 仍为场次 11 的 3 轮
    routeState.current.query = { sessionId: '11' }
    await flushPromises()
    await flushPromises()
    expect(wrapper.text()).toContain('作答 3 轮（列表口径）')
    expect(wrapper.text()).not.toContain('作答 6 轮（列表口径）')
    wrapper.unmount()
  })

  it('N02：普通场进入衍生专项场时不继承上一场轮数与列表口径', async () => {
    api.getInterviewSessionInfo.mockImplementation((id: number) =>
      Promise.resolve(
        id === 11
          ? sessionInfo({
              sessionId: 11,
              title: '专项练习 · MySQL 索引与事务',
              retrain: true,
              turnPlan: { strategy: 'FIXED_3', totalTurns: 3, plannedAbilities: 1, coveredAbilities: 0, goals: [] },
            })
          : sessionInfo({ sessionId: 10 }),
      ),
    )
    api.getReportDetail.mockImplementation((id: number) =>
      Promise.resolve(
        id === 11
          ? evaluation({
              retrainSession: true,
              retrainNotice: '专项练习未完成：已完成 2 / 3 轮。',
              coveragePlan: [],
              coverageRate: null,
            })
          : evaluation(),
      ),
    )
    api.listInterviewMessages.mockImplementation((id: number) =>
      id === 11 ? Promise.reject(new Error('消息服务 500')) : Promise.resolve(messages()),
    )
    const wrapper = await mountPage()
    await wrapper.get('[data-session-id="10"]').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('作答 2 轮')

    // 改进计划 → 衍生专项（同一组件切换 sessionId=11，场次 11 不在列表种子中）
    await tab(wrapper, 'plan').trigger('click')
    const derivedButton = wrapper.findAll('button').find((item) => item.text().includes('专项练习 · MySQL 索引与事务'))
    expect(derivedButton).toBeTruthy()
    await derivedButton!.trigger('click')
    await flushPromises()
    await flushPromises()

    expect(wrapper.get('h1').text()).toBe('专项练习 · MySQL 索引与事务')
    expect(wrapper.text()).toContain('专项练习未完成：已完成 2 / 3 轮')
    expect(wrapper.text()).toContain('作答轮次未知')
    expect(wrapper.text()).not.toContain('作答 6 轮')
    expect(wrapper.text()).not.toContain('列表口径')
    expect(wrapper.text()).not.toContain('完成度 100%')
    expect(wrapper.text()).toContain('重试回放')
    wrapper.unmount()
  })
})
