import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

const api = vi.hoisted(() => ({
  getInterviewFeatureFlags: vi.fn(),
  parseInterviewResume: vi.fn(),
}))
const dash = vi.hoisted(() => ({ getDashboardSummary: vi.fn() }))
const toasts = vi.hoisted(() => ({
  showErrorToast: vi.fn(),
  showSuccessToast: vi.fn(),
  showWarningToast: vi.fn(),
}))
const routerPush = vi.hoisted(() => vi.fn())
const fakeStore = vi.hoisted(() => ({ current: null as null | Record<string, unknown> }))

vi.mock('@/api/modules/interview', () => api)
vi.mock('@/api/modules/dashboard', () => dash)
vi.mock('@/utils/toast', () => toasts)
vi.mock('@/utils/track', () => ({ track: vi.fn() }))
vi.mock('vue-router', () => ({ useRouter: () => ({ push: routerPush }) }))
vi.mock('@/stores/interview', () => ({ useInterviewStore: () => fakeStore.current }))

import InterviewSetupPage from './InterviewSetupPage.vue'

function makeStore(overrides: Record<string, unknown> = {}) {
  return {
    initSession: vi.fn().mockResolvedValue(undefined),
    interviewMode: 'comprehensive',
    sessionId: '77',
    precheck: { status: 'READY', brief: {}, abilities: [], questions: [] },
    ...overrides,
  }
}

async function mountPage() {
  const wrapper = mount(InterviewSetupPage)
  await flushPromises()
  return wrapper
}

function buttonByText(wrapper: ReturnType<typeof mount>, text: string) {
  return wrapper.findAll('button').find((item) => item.text().includes(text))
}

describe('InterviewSetupPage · 分步骤配置（UX-04）', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    fakeStore.current = makeStore()
    api.getInterviewFeatureFlags.mockResolvedValue({
      coverageDriven: true,
      minTurns: 5,
      maxTurns: 8,
      trainingMode: true,
      prescriptionReport: true,
      fallbackTurns: 5,
    })
    dash.getDashboardSummary.mockResolvedValue({
      interviewQuotaAvailable: true,
      remainingDailyInterviews: 4,
      maxDailyInterviews: 6,
      continuousCheckinDays: 8,
    })
  })

  it('第一步只突出面试模式，不提前创建会话', async () => {
    const wrapper = await mountPage()

    expect(wrapper.text()).toContain('面试模式')
    expect(wrapper.find('#setup-job-title').exists()).toBe(false)
    expect(wrapper.find('#setup-job-desc').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('面试官风格')
    expect(fakeStore.current!.initSession).not.toHaveBeenCalled()

    await buttonByText(wrapper, '下一步：准备资料')!.trigger('click')
    expect(wrapper.find('#setup-job-title').exists()).toBe(true)
    expect(wrapper.find('#setup-job-desc').exists()).toBe(true)
  })

  it('综合模式资料校验：缺失字段内联提示且不进入确认步', async () => {
    const wrapper = await mountPage()
    await buttonByText(wrapper, '下一步：准备资料')!.trigger('click')
    await buttonByText(wrapper, '下一步：确认设置')!.trigger('click')

    expect(wrapper.text()).toContain('请填写意向岗位')
    expect(wrapper.text()).toContain('请填写岗位要求')
    expect(wrapper.text()).toContain('综合面试请先上传简历，AI 需要依据简历追问项目细节')
    expect(toasts.showErrorToast).toHaveBeenCalledWith('请填写意向岗位', '请完善资料', 'top-right')
    // 仍在资料步，未创建会话
    expect(wrapper.find('#setup-job-title').exists()).toBe(true)
    expect(fakeStore.current!.initSession).not.toHaveBeenCalled()
  })

  it('返回上一步再回来时保留已填输入', async () => {
    const wrapper = await mountPage()
    await buttonByText(wrapper, '下一步：准备资料')!.trigger('click')
    await wrapper.get('#setup-job-title').setValue('Java 后端工程师')
    await buttonByText(wrapper, '上一步')!.trigger('click')
    expect(wrapper.find('#setup-job-title').exists()).toBe(false)
    await buttonByText(wrapper, '下一步：准备资料')!.trigger('click')

    expect((wrapper.get('#setup-job-title').element as HTMLInputElement).value).toBe('Java 后端工程师')
  })

  it('算法模式准备资料只要求算法方向，第三步默认值可直接确认并进入预检', async () => {
    fakeStore.current = makeStore({ interviewMode: 'algorithm' })
    const wrapper = await mountPage()
    await wrapper.get('input[type="radio"][value="ALGORITHM"]').setValue()
    await buttonByText(wrapper, '下一步：准备资料')!.trigger('click')

    expect(wrapper.find('#setup-job-title').exists()).toBe(false)
    expect(wrapper.find('#setup-algo-dir').exists()).toBe(true)
    await wrapper.get('#setup-algo-dir').setValue('树、动态规划')

    await buttonByText(wrapper, '下一步：确认设置')!.trigger('click')
    expect(wrapper.text()).toContain('确认后才会创建面试')
    expect(wrapper.text()).toContain('算法面试模式')
    // 风格 / 方式默认值可直接确认
    expect(wrapper.text()).toContain('面试官风格')
    expect(wrapper.text()).toContain('面试方式')
    expect(wrapper.text()).toContain('中级 · 一面 · 未填公司')

    await buttonByText(wrapper, '开始面试')!.trigger('click')
    await flushPromises()
    expect(fakeStore.current!.initSession).toHaveBeenCalledTimes(1)
    expect(fakeStore.current!.initSession).toHaveBeenCalledWith({
      jobTitle: undefined,
      jdText: undefined,
      resumeFileId: undefined,
      extractedResumeText: undefined,
      resumeText: undefined,
      algorithmDirection: '树、动态规划',
      mode: 'ALGORITHM',
      style: 'GUIDED',
      simulationMode: 'FULL_SIM',
      targetLevel: 'MID',
      interviewRound: 'FIRST',
      targetCompany: undefined,
    })
    expect(routerPush).toHaveBeenCalledWith('/app/interview/77/precheck?mode=algorithm')
  })

  it('确认步修改风格 / 方式 / 场景，并按 store.precheck 决定是否进入预检', async () => {
    fakeStore.current = makeStore({ precheck: null, interviewMode: 'algorithm' })
    const wrapper = await mountPage()
    await wrapper.get('input[type="radio"][value="ALGORITHM"]').setValue()
    await buttonByText(wrapper, '下一步：准备资料')!.trigger('click')
    await buttonByText(wrapper, '下一步：确认设置')!.trigger('click')

    await wrapper.get('input[type="radio"][value="PRESSURE"]').setValue()
    await wrapper.get('input[type="radio"][value="TRAINING"]').setValue()
    await buttonByText(wrapper, '场景与轮次')!.trigger('click')
    await wrapper.get('#setup-company').setValue('示例公司')
    expect(wrapper.text()).toContain('中级 · 一面 · 示例公司')

    await buttonByText(wrapper, '开始面试')!.trigger('click')
    await flushPromises()

    const payload = (fakeStore.current!.initSession as ReturnType<typeof vi.fn>).mock.calls[0][0]
    expect(payload.style).toBe('PRESSURE')
    expect(payload.simulationMode).toBe('TRAINING')
    expect(payload.targetCompany).toBe('示例公司')
    expect(payload.targetLevel).toBe('MID')
    // 无 precheck 数据时直接进入对话页
    expect(routerPush).toHaveBeenCalledWith('/app/interview/77?mode=algorithm')
  })

  it('训练开关未放开时隐藏面试方式区块，且不提交 simulationMode', async () => {
    api.getInterviewFeatureFlags.mockResolvedValue({
      coverageDriven: false,
      trainingMode: false,
      prescriptionReport: false,
      fallbackTurns: 5,
    })
    const wrapper = await mountPage()
    await wrapper.get('input[type="radio"][value="ALGORITHM"]').setValue()
    await buttonByText(wrapper, '下一步：准备资料')!.trigger('click')
    await buttonByText(wrapper, '下一步：确认设置')!.trigger('click')

    expect(wrapper.text()).not.toContain('面试方式')
    await buttonByText(wrapper, '开始面试')!.trigger('click')
    await flushPromises()
    const payload = (fakeStore.current!.initSession as ReturnType<typeof vi.fn>).mock.calls[0][0]
    expect(payload.simulationMode).toBeUndefined()
  })

  it('综合模式上传简历成功后，确认页可创建会话并带上岗位、JD 与简历资料', async () => {
    api.parseInterviewResume.mockResolvedValue({
      resumeFileId: 'file-1',
      fileName: 'resume.pdf',
      fileSize: 20,
      parseStatus: 'SUCCESS',
      extractedText: '识别出的简历正文',
      warnings: [],
    })
    const wrapper = await mountPage()
    await buttonByText(wrapper, '下一步：准备资料')!.trigger('click')
    await wrapper.get('#setup-job-title').setValue('Java 后端工程师')
    await wrapper.get('#setup-job-desc').setValue('熟悉 Java、Spring Boot、MySQL')

    const input = wrapper.get('input[type="file"]')
    const pdf = new File(['%PDF-1.7\nbody\n%%EOF'], 'resume.pdf', { type: 'application/pdf' })
    Object.defineProperty(input.element, 'files', { value: [pdf], configurable: true })
    await input.trigger('change')
    await flushPromises()

    await buttonByText(wrapper, '下一步：确认设置')!.trigger('click')
    expect(wrapper.text()).toContain('Java 后端工程师')
    await buttonByText(wrapper, '开始面试')!.trigger('click')
    await flushPromises()

    expect(fakeStore.current!.initSession).toHaveBeenCalledWith(
      expect.objectContaining({
        jobTitle: 'Java 后端工程师',
        jdText: '熟悉 Java、Spring Boot、MySQL',
        resumeFileId: 'file-1',
        extractedResumeText: '识别出的简历正文',
        resumeText: '识别出的简历正文',
        algorithmDirection: undefined,
        mode: 'COMPREHENSIVE',
      }),
    )
    expect(routerPush).toHaveBeenCalledWith('/app/interview/77/precheck?mode=comprehensive')
  })

  it('额度用完时禁用开始并给出重置说明；额度不可用可重试', async () => {
    dash.getDashboardSummary.mockResolvedValueOnce({
      interviewQuotaAvailable: true,
      remainingDailyInterviews: 0,
      maxDailyInterviews: 6,
      continuousCheckinDays: 3,
    })
    const wrapper = await mountPage()
    expect(wrapper.text()).toContain('今日面试次数已用完')

    await wrapper.get('input[type="radio"][value="ALGORITHM"]').setValue()
    await buttonByText(wrapper, '下一步：准备资料')!.trigger('click')
    await buttonByText(wrapper, '下一步：确认设置')!.trigger('click')
    const start = buttonByText(wrapper, '今日面试次数已用完')
    expect(start).toBeTruthy()
    expect((start!.element as HTMLButtonElement).disabled).toBe(true)
    expect(wrapper.text()).toContain('连续签到 7 天可每天额外获得 1 次面试机会')

    // 额度不可用：不显示 0 次，提供重试
    dash.getDashboardSummary
      .mockRejectedValueOnce(new Error('网络异常'))
      .mockResolvedValueOnce({
        interviewQuotaAvailable: true,
        remainingDailyInterviews: 2,
        maxDailyInterviews: 6,
        continuousCheckinDays: 3,
      })
    const unavailableWrapper = await mountPage()
    expect(unavailableWrapper.text()).toContain('面试额度暂不可用')
    expect(unavailableWrapper.text()).not.toContain('今日剩余面试次数 0/')
    await buttonByText(unavailableWrapper, '重试')!.trigger('click')
    await flushPromises()
    expect(unavailableWrapper.text()).toContain('今日剩余面试次数 2/6 次')
  })

  it('F01：始终展示面试记录次级入口，正常/额度用完/额度不可用均可直达报告列表', async () => {
    const wrapper = await mountPage()
    const entry = () => wrapper.get('[data-testid="setup-reports-entry"]')
    expect(entry().attributes('aria-label')).toBe('查看面试记录')
    await entry().trigger('click')
    expect(routerPush).toHaveBeenLastCalledWith('/app/reports')
    wrapper.unmount()

    // 额度用完（正常有数据但无额度）仍可见
    dash.getDashboardSummary.mockResolvedValueOnce({
      interviewQuotaAvailable: true,
      remainingDailyInterviews: 0,
      maxDailyInterviews: 6,
      continuousCheckinDays: 3,
    })
    const exhausted = await mountPage()
    expect(exhausted.text()).toContain('今日面试次数已用完')
    expect(exhausted.find('[data-testid="setup-reports-entry"]').exists()).toBe(true)
    await exhausted.get('[data-testid="setup-reports-entry"]').trigger('click')
    expect(routerPush).toHaveBeenLastCalledWith('/app/reports')
    exhausted.unmount()

    // 首页/额度接口失败时仍可见且可进入
    dash.getDashboardSummary.mockRejectedValueOnce(new Error('首页接口 500'))
    const failed = await mountPage()
    expect(failed.text()).toContain('面试额度暂不可用')
    expect(failed.find('[data-testid="setup-reports-entry"]').exists()).toBe(true)
    await failed.get('[data-testid="setup-reports-entry"]').trigger('click')
    expect(routerPush).toHaveBeenLastCalledWith('/app/reports')
    failed.unmount()
  })
})


describe('InterviewSetupPage · 移动端步骤标题（UI-02）', () => {
  it('移动端使用精简完整标题，桌面端保留完整标题并补充可访问名称', async () => {
    fakeStore.current = makeStore()
    const wrapper = await mountPage()
    const stepButtons = wrapper.findAll('[data-step]')
    expect(stepButtons).toHaveLength(3)
    expect(stepButtons[0]!.text()).toContain('选模式')
    expect(stepButtons[1]!.text()).toContain('填资料')
    expect(stepButtons[2]!.text()).toContain('确认')
    expect(stepButtons[0]!.attributes('aria-label')).toContain('步骤 1：选择模式')
    expect(stepButtons[1]!.attributes('aria-label')).toContain('步骤 2：准备资料')
    expect(stepButtons[2]!.attributes('aria-label')).toContain('步骤 3：确认设置')
    const mobileTitles = wrapper.findAll('[data-step] .sm\\:hidden')
    expect(mobileTitles.map((item) => item.text())).toEqual(['选模式', '填资料', '确认'])
    wrapper.unmount()
  })
})
