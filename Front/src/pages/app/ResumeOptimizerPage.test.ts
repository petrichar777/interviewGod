import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'

const api = vi.hoisted(() => ({
  getResumeHistory: vi.fn(),
  getResumeOptimizeLatest: vi.fn(),
  getResumeOptimizeResult: vi.fn(),
  getResumeQuota: vi.fn(),
  optimizeResumeAsync: vi.fn(),
  parseInterviewResume: vi.fn(),
}))

const toasts = vi.hoisted(() => ({
  showErrorToast: vi.fn(),
  showSuccessToast: vi.fn(),
  showWarningToast: vi.fn(),
}))

vi.mock('@/api/modules/interview', () => api)
vi.mock('@/utils/toast', () => toasts)
vi.mock('@/utils/track', () => ({ track: vi.fn() }))

import ResumeOptimizerPage from './ResumeOptimizerPage.vue'
import { useAuthStore } from '@/stores/auth'

function resultOf(overrides: Record<string, unknown> = {}) {
  return {
    overallScore: 80,
    summary: '总结',
    dimensions: [],
    sectionAdvice: [
      {
        sectionName: '项目',
        originalText: '项目甲',
        originalSummary: '项目甲',
        suggestion: '请补充数据',
        rewrittenText: '优化甲',
      },
      {
        sectionName: '项目',
        originalText: '项目乙',
        originalSummary: '项目乙',
        suggestion: '请补充量化结果',
      },
    ],
    interviewInsights: [],
    ...overrides,
  }
}

async function mountPage() {
  const pinia = createPinia()
  setActivePinia(pinia)
  const auth = useAuthStore()
  auth.userProfile = {
    id: 7,
    username: '甲',
    email: 'a@example.com',
    role: 'USER',
    status: 1,
    continuousCheckinDays: 0,
    doneQuestionCount: 0,
  }
  const wrapper = mount(ResumeOptimizerPage, {
    global: { plugins: [pinia], stubs: { AppSelect: true } },
  })
  await flushPromises()
  return wrapper
}

function textValue(wrapper: ReturnType<typeof mount>, selector: string) {
  return (wrapper.get(selector).element as HTMLInputElement | HTMLTextAreaElement).value
}

describe('ResumeOptimizerPage · 恢复、原文保护与上传校验（FE-01/02）', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    localStorage.clear()
    api.getResumeQuota.mockResolvedValue({
      remainingResumeOptimizations: 2,
      maxResumeOptimizations: 3,
      totalRemaining: 2,
    })
    api.getResumeHistory.mockResolvedValue([])
    api.getResumeOptimizeLatest.mockResolvedValue(null)
  })

  it('程序回填 DONE 结果时保留报告，不因监听输入被清空', async () => {
    api.getResumeOptimizeLatest.mockResolvedValue({
      status: 'DONE',
      taskId: 'task-1',
      resumeText: '教育经历\n项目甲\n项目乙',
      jobDescription: '岗位 JD',
      result: resultOf(),
    })
    const wrapper = await mountPage()
    await flushPromises()

    expect(wrapper.text()).toContain('简历综合评分')
    expect(textValue(wrapper, 'textarea')).toBe('教育经历\n项目甲\n项目乙')
    const textareas = wrapper.findAll('textarea')
    expect((textareas[1].element as HTMLTextAreaElement).value).toBe('岗位 JD')
  })

  it('用户真的修改简历后旧评分失效', async () => {
    api.getResumeOptimizeLatest.mockResolvedValue({
      status: 'DONE',
      taskId: 'task-1',
      resumeText: '原稿',
      result: resultOf({ sectionAdvice: [] }),
    })
    const wrapper = await mountPage()
    await flushPromises()
    expect(wrapper.text()).toContain('简历综合评分')

    await wrapper.get('textarea').setValue('用户改过的简历')
    await flushPromises()

    expect(wrapper.text()).not.toContain('简历综合评分')
  })

  it('恢复 FAILED 任务展示错误且不残留加载态', async () => {
    api.getResumeOptimizeLatest.mockResolvedValue({
      status: 'FAILED',
      taskId: 'task-f',
      resumeText: '原稿',
      errorMessage: '分析失败：模型超时',
    })
    const wrapper = await mountPage()
    await flushPromises()
    expect(wrapper.text()).toContain('分析失败：模型超时')
    expect(wrapper.find('input[type="file"]').exists()).toBe(true)
  })

  it('历史加载失败与真实空数据分开呈现，并可重试', async () => {
    api.getResumeHistory.mockRejectedValueOnce(new Error('历史服务不可用'))
    const wrapper = await mountPage()
    await flushPromises()

    expect(wrapper.text()).toContain('历史版本（0）')
    const toggle = wrapper.findAll('button').find((item) => item.text().includes('历史版本'))
    await toggle!.trigger('click')
    await flushPromises()
    expect(document.body.textContent).toContain('历史版本加载失败：历史服务不可用')

    api.getResumeHistory.mockResolvedValueOnce([])
    const retry = Array.from(document.body.querySelectorAll('button')).find(
      (item) => item.textContent?.trim() === '重试',
    )
    retry!.click()
    await flushPromises()
    expect(document.body.textContent).toContain('暂无历史版本')
    wrapper.unmount()
  })

  it('损坏的 PDF 在上传前被拦截，不发起解析请求', async () => {
    const wrapper = await mountPage()
    const input = wrapper.get('input[type="file"]')
    const badFile = new File(['plain text pretending to be pdf'], 'resume.pdf', {
      type: 'application/pdf',
    })
    Object.defineProperty(input.element, 'files', { value: [badFile], configurable: true })
    await input.trigger('change')
    await flushPromises()

    expect(api.parseInterviewResume).not.toHaveBeenCalled()
    expect(toasts.showErrorToast).toHaveBeenCalled()
  })

  it('合法 PDF 头尾完整时允许上传解析', async () => {
    api.parseInterviewResume.mockResolvedValue({
      resumeFileId: 'f1',
      fileName: 'resume.pdf',
      fileSize: 20,
      parseStatus: 'SUCCESS',
      extractedText: '识别出的简历',
      warnings: [],
    })
    const wrapper = await mountPage()
    const input = wrapper.get('input[type="file"]')
    const pdf = new File(['%PDF-1.7\nbody\n%%EOF'], 'resume.pdf', { type: 'application/pdf' })
    Object.defineProperty(input.element, 'files', { value: [pdf], configurable: true })
    await input.trigger('change')
    await flushPromises()

    expect(api.parseInterviewResume).toHaveBeenCalledTimes(1)
    expect(textValue(wrapper, 'textarea')).toBe('识别出的简历')
  })

  it('进行中任务只按本人作用域暂存键接回，不读取旧的全局键', async () => {
    vi.useFakeTimers()
    try {
      localStorage.setItem('resume_optimize_pending_task', 'legacy-task')
      localStorage.setItem('resume_optimize_pending_task:v2:7', 'task-user-7')
      api.getResumeOptimizeLatest.mockResolvedValue({
        status: 'PROCESSING',
        resumeText: '进行中的原稿',
        jobDescription: '',
      })
      api.getResumeOptimizeResult.mockResolvedValue({
        status: 'DONE',
        taskId: 'task-user-7',
        result: resultOf({ sectionAdvice: [] }),
      })
      const wrapper = await mountPage()
      await flushPromises()
      expect(api.getResumeOptimizeResult).not.toHaveBeenCalled()

      await vi.advanceTimersByTimeAsync(3000)
      await flushPromises()

      expect(api.getResumeOptimizeResult).toHaveBeenCalledWith('task-user-7')
      expect(api.getResumeOptimizeResult).not.toHaveBeenCalledWith('legacy-task')
      expect(wrapper.text()).toContain('简历综合评分')
      expect(localStorage.getItem('resume_optimize_pending_task:v2:7')).toBeNull()
      expect(localStorage.getItem('resume_optimize_pending_task')).toBe('legacy-task')
      wrapper.unmount()
    } finally {
      vi.useRealTimers()
    }
  })

  it('切换账号时清空上一个用户的简历、结果与采纳状态', async () => {
    api.getResumeOptimizeLatest.mockResolvedValue({
      status: 'DONE',
      taskId: 'task-1',
      resumeText: '甲的原稿',
      result: resultOf(),
    })
    const wrapper = await mountPage()
    await flushPromises()
    expect(textValue(wrapper, 'textarea')).toBe('甲的原稿')

    const auth = useAuthStore()
    auth.userProfile = {
      id: 8,
      username: '乙',
      email: 'b@example.com',
      role: 'USER',
      status: 1,
      continuousCheckinDays: 0,
      doneQuestionCount: 0,
    }
    api.getResumeOptimizeLatest.mockResolvedValue(null)
    await flushPromises()

    expect(textValue(wrapper, 'textarea')).toBe('')
    expect(wrapper.text()).not.toContain('甲的原稿')
    expect(wrapper.text()).not.toContain('简历综合评分')
  })

  it('R01：甲上传后的解析响应迟到，切到乙后不会把甲的内容写入乙的输入框', async () => {
    let resolveParse!: (value: unknown) => void
    api.parseInterviewResume.mockImplementation(
      () => new Promise((resolve) => {
        resolveParse = resolve
      }),
    )
    const wrapper = await mountPage()
    const input = wrapper.get('input[type="file"]')
    const pdf = new File(['%PDF-1.7\nbody\n%%EOF'], 'resume.pdf', { type: 'application/pdf' })
    Object.defineProperty(input.element, 'files', { value: [pdf], configurable: true })
    await input.trigger('change')
    await flushPromises()
    expect(api.parseInterviewResume).toHaveBeenCalledTimes(1)

    const auth = useAuthStore()
    api.getResumeOptimizeLatest.mockResolvedValue(null)
    auth.userProfile = {
      id: 8,
      username: '乙',
      email: 'b@example.com',
      role: 'USER',
      status: 1,
      continuousCheckinDays: 0,
      doneQuestionCount: 0,
    }
    await flushPromises()
    resolveParse({
      resumeFileId: 'f1',
      fileName: 'resume.pdf',
      fileSize: 20,
      parseStatus: 'SUCCESS',
      extractedText: '合成账号甲专属简历',
      warnings: [],
    })
    await flushPromises()

    expect(textValue(wrapper, 'textarea')).toBe('')
    expect(wrapper.text()).not.toContain('合成账号甲专属简历')
    wrapper.unmount()
  })

  it('R01：甲的提交响应迟到，不会把任务写入乙的待接回键或启动轮询', async () => {
    let resolveSubmit!: (value: { taskId: string }) => void
    api.optimizeResumeAsync.mockImplementation(
      () => new Promise((resolve) => {
        resolveSubmit = resolve
      }),
    )
    const wrapper = await mountPage()
    await wrapper.get('textarea').setValue('甲的简历')
    await flushPromises()
    const startButton = wrapper.findAll('button').find((item) => item.text().includes('开始分析'))
    await startButton!.trigger('click')
    await flushPromises()
    expect(api.optimizeResumeAsync).toHaveBeenCalledTimes(1)

    const auth = useAuthStore()
    api.getResumeOptimizeLatest.mockResolvedValue(null)
    auth.userProfile = {
      id: 8,
      username: '乙',
      email: 'b@example.com',
      role: 'USER',
      status: 1,
      continuousCheckinDays: 0,
      doneQuestionCount: 0,
    }
    await flushPromises()
    expect(textValue(wrapper, 'textarea')).toBe('')

    resolveSubmit({ taskId: 'task-user-7' })
    await flushPromises()

    expect(localStorage.getItem('resume_optimize_pending_task:v2:8')).toBeNull()
    expect(wrapper.text()).not.toContain('AI 正在分析简历')
    expect(wrapper.text()).not.toContain('简历综合评分')
    wrapper.unmount()
  })

  it('R01：甲的历史与额度响应迟到，不会回填到乙的页面', async () => {
    let resolveHistory!: (value: unknown) => void
    let resolveQuota!: (value: unknown) => void
    api.getResumeHistory.mockImplementationOnce(
      () => new Promise((resolve) => {
        resolveHistory = resolve
      }),
    )
    api.getResumeQuota.mockImplementationOnce(
      () => new Promise((resolve) => {
        resolveQuota = resolve
      }),
    )
    const wrapper = await mountPage()

    const auth = useAuthStore()
    api.getResumeHistory.mockResolvedValue([])
    api.getResumeQuota.mockResolvedValue({
      remainingResumeOptimizations: 5,
      maxResumeOptimizations: 5,
      totalRemaining: 5,
    })
    auth.userProfile = {
      id: 8,
      username: '乙',
      email: 'b@example.com',
      role: 'USER',
      status: 1,
      continuousCheckinDays: 0,
      doneQuestionCount: 0,
    }
    await flushPromises()

    resolveHistory([
      { taskId: 'task-1', resumeName: '甲的旧版本', overallScore: 88, status: 'DONE' },
    ])
    resolveQuota({
      remainingResumeOptimizations: 0,
      maxResumeOptimizations: 5,
      totalRemaining: 0,
    })
    await flushPromises()

    expect(wrapper.text()).not.toContain('甲的旧版本')
    expect(wrapper.text()).toContain('今日剩余 5 次')
    wrapper.unmount()
  })

  it('R04：原文重叠的两段不能同时采纳，统计与合并稿一致', async () => {
    localStorage.clear()
    api.getResumeOptimizeLatest.mockResolvedValue({
      status: 'DONE',
      taskId: 'task-overlap',
      resumeText: '项目甲后段项目乙',
      result: resultOf({
        sectionAdvice: [
          { sectionName: 'A', originalText: '项目甲', rewrittenText: '优化甲' },
          { sectionName: 'B', originalText: '甲后段项目', rewrittenText: '优化重叠' },
        ],
      }),
    })
    const wrapper = await mountPage()
    await flushPromises()

    // 恢复的 DONE 结果先进入「结果总览」，再进入「逐段优化」
    const startOptimize = wrapper.findAll('button').find((item) => item.text().includes('开始逐段优化'))
    await startOptimize!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('原文位置重叠')

    const sectionItems = wrapper.findAll('[data-section-index]')
    expect(sectionItems).toHaveLength(2)
    const adoptOne = () => wrapper.findAll('button').find((item) => item.text().trim() === '采纳')
    await sectionItems[0].trigger('click')
    await adoptOne()!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('已采纳 1')

    // 选择第二段并采纳：重叠约束保证两段不能同时生效，统计仍为已采纳 1
    await sectionItems[1].trigger('click')
    await adoptOne()!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('已采纳 1')

    const mergeButton = wrapper.findAll('button').find((item) => item.text().includes('生成简历'))
    await mergeButton!.trigger('click')
    await flushPromises()
    const merged = wrapper.get('pre').text()
    expect(merged).toContain('优化重叠')
    expect(merged).not.toContain('优化甲')
    wrapper.unmount()
  })

  it('Q05：额度接口失败时显示未知并允许重试，不渲染为 0 次或满额', async () => {
    api.getResumeQuota.mockRejectedValueOnce(new Error('暂时无法确认额度'))
    api.getResumeQuota.mockResolvedValueOnce({
      remainingResumeOptimizations: 3,
      maxResumeOptimizations: 5,
      totalRemaining: 3,
      baseRemaining: 3,
      extraRemaining: 0,
    })
    const wrapper = await mountPage()
    await flushPromises()

    expect(wrapper.text()).toContain('剩余额度暂时无法确认')
    expect(wrapper.text()).not.toContain('今日剩余 0 次')
    expect(wrapper.text()).not.toContain('今日剩余 5 次')

    const retry = wrapper.findAll('button').find((item) => item.text().trim() === '重试')
    await retry!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('今日剩余 3 次')
    wrapper.unmount()
  })

  it('R04：旧缓存里同时采纳的重叠段落在加载后收敛为实际可应用的一段', async () => {
    const advice = [
      { sectionName: 'A', originalText: '项目甲', rewrittenText: '优化甲' },
      { sectionName: 'B', originalText: '甲后段项目', rewrittenText: '优化重叠' },
    ]
    api.getResumeOptimizeLatest.mockResolvedValue({
      status: 'DONE',
      taskId: 'task-overlap-legacy',
      resumeText: '项目甲后段项目乙',
      result: resultOf({ sectionAdvice: advice }),
    })
    // 0:A 与 1:B 的段键按索引+段名+原文指纹生成；直接写入“两段都已采纳”的旧状态
    const sections = await import('@/utils/resumeAdoption')
    const keys = advice.map((item, index) =>
      sections.sectionKey(index, item.sectionName, item.originalText),
    )
    localStorage.setItem(
      'resume_optimize_adoptions:v2:7:task-overlap-legacy',
      JSON.stringify({ adoptions: { [keys[0]]: 'adopted', [keys[1]]: 'adopted' }, rewrites: {} }),
    )
    const wrapper = await mountPage()
    await flushPromises()

    const startOptimize = wrapper.findAll('button').find((item) => item.text().includes('开始逐段优化'))
    await startOptimize!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('已采纳 1')
    expect(wrapper.text()).toContain('原文位置重叠')
    wrapper.unmount()
  })

  it('结果总览：岗位匹配子标签可筛选缺失项，不丢失数据口径', async () => {
    api.getResumeOptimizeLatest.mockResolvedValue({
      status: 'DONE',
      taskId: 'task-jd',
      resumeText: '简历原文',
      jobDescription: '岗位 JD',
      result: resultOf({
        sectionAdvice: [],
        jdMatch: '整体匹配度较高。',
        jdRequirements: [
          { requirement: '熟悉 Java 与 Spring Boot', evidence: '项目使用 Java + Spring Boot', status: '已具备', action: '保留' },
          { requirement: '高并发与分布式经验', evidence: '', status: '缺失', action: '补充真实经历，不要虚构' },
        ],
      }),
    })
    const wrapper = await mountPage()
    await flushPromises()
    expect(wrapper.text()).toContain('简历综合评分')
    expect(wrapper.find('[data-result-tab="jd"]').exists()).toBe(true)

    await wrapper.get('[data-result-tab="jd"]').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('JD 匹配分析')
    expect(wrapper.text()).toContain('整体匹配度较高。')
    expect(wrapper.text()).toContain('熟悉 Java 与 Spring Boot')
    expect(wrapper.text()).toContain('高并发与分布式经验')
    expect(wrapper.text()).toContain('简历中没有找到支撑该要求的原文')

    const missingTab = wrapper.findAll('button').find((item) => item.text().trim().startsWith('缺失'))
    await missingTab!.trigger('click')
    expect(wrapper.text()).toContain('高并发与分布式经验')
    expect(wrapper.text()).not.toContain('熟悉 Java 与 Spring Boot')

    const allTab = wrapper.findAll('button').find((item) => item.text().trim().startsWith('全部'))
    await allTab!.trigger('click')
    expect(wrapper.text()).toContain('熟悉 Java 与 Spring Boot')
    wrapper.unmount()
  })

  it('结果总览可返回准备阶段修改，再回到结果总览时结果仍保留', async () => {
    api.getResumeOptimizeLatest.mockResolvedValue({
      status: 'DONE',
      taskId: 'task-stages',
      resumeText: '教育背景\n技能',
      result: resultOf({ sectionAdvice: [] }),
    })
    const wrapper = await mountPage()
    await flushPromises()
    expect(wrapper.text()).toContain('简历综合评分')
    const prepareSection = () => wrapper.get('section[aria-label="准备简历"]')
    expect(prepareSection().attributes('style') || '').toContain('display: none')

    const back = wrapper.findAll('button').find((item) => item.text().trim() === '返回修改简历')
    await back!.trigger('click')
    expect(prepareSection().attributes('style') || '').not.toContain('display: none')

    const resultStep = wrapper.findAll('button').find((item) => item.text().includes('结果总览'))
    await resultStep!.trigger('click')
    expect(wrapper.text()).toContain('简历综合评分')
    wrapper.unmount()
  })

  it('逐段优化切换段落：显示待补充指标与改写说明，并保留空改写稿提示', async () => {
    api.getResumeOptimizeLatest.mockResolvedValue({
      status: 'DONE',
      taskId: 'task-sections',
      resumeText: '教育背景甲\n技能乙',
      result: resultOf({
        sectionAdvice: [
          { sectionName: '教育', originalText: '教育背景甲', originalSummary: '教育背景甲', suggestion: '统一时间格式', rewrittenText: '教育背景甲（优化）' },
          { sectionName: '技能', originalText: '', originalSummary: '', suggestion: '仅说明建议', rewrittenText: '', needsSupplement: true, supplementHint: '补充可核实的量化结果' },
        ],
      }),
    })
    const wrapper = await mountPage()
    await flushPromises()
    await wrapper.findAll('button').find((item) => item.text().includes('开始逐段优化'))!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('逐段优化')
    expect(wrapper.text()).toContain('改写说明')
    const sectionButtons = wrapper.findAll('[data-section-index]')
    expect(sectionButtons).toHaveLength(2)
    await sectionButtons[1].trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('待补充指标')
    expect(wrapper.text()).toContain('补充可核实的量化结果')
    expect(wrapper.text()).toContain('未提供该段原文，仅展示建议，不参与替换')
    wrapper.unmount()
  })
})


describe('ResumeOptimizerPage · 逐段优化编辑区（UI-04）', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    localStorage.clear()
    api.getResumeQuota.mockResolvedValue({ remainingResumeOptimizations: 2, maxResumeOptimizations: 3, totalRemaining: 2 })
    api.getResumeHistory.mockResolvedValue([])
    api.getResumeOptimizeLatest.mockResolvedValue({
      status: 'DONE',
      taskId: 'task-edit-area',
      resumeText: '项目经历：负责订单中心重构。\n'.repeat(12),
      result: resultOf({
        sectionAdvice: [
          {
            sectionName: '项目经历',
            originalText: '项目经历：负责订单中心重构。\n'.repeat(12),
            suggestion: '补充可核实的量化结果',
            rewrittenText: '优化后的项目经历：'.repeat(30),
          },
        ],
      }),
    })
  })

  it('改写框随内容自适应高度并封顶 480px，保留编辑/采纳/忽略/撤回', async () => {
    const wrapper = await mountPage()
    await flushPromises()
    await wrapper.findAll('button').find((item) => item.text().includes('开始逐段优化'))!.trigger('click')
    await flushPromises()

    const textarea = wrapper.get('textarea[aria-label$="改写稿"]')
    const el = textarea.element as HTMLTextAreaElement
    expect(textarea.classes()).toEqual(expect.arrayContaining(['min-h-[144px]', 'max-h-[480px]', 'flex-auto', 'resize-y']))
    expect(wrapper.text()).toContain('采纳')
    expect(wrapper.text()).toContain('忽略')
    expect(wrapper.text()).toContain('撤回')

    Object.defineProperty(el, 'scrollHeight', { configurable: true, get: () => 260 })
    await textarea.trigger('input')
    expect(el.style.height).toBe('262px')

    Object.defineProperty(el, 'scrollHeight', { configurable: true, get: () => 900 })
    await textarea.trigger('input')
    expect(el.style.height).toBe('480px')

    await textarea.setValue('手动补充了 35% 的真实指标')
    expect(el.value).toBe('手动补充了 35% 的真实指标')
    wrapper.unmount()
  })
})
