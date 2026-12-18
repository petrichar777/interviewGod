import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { useRoute, useRouter } from 'vue-router'

const api = vi.hoisted(() => ({
  listPracticeModules: vi.fn(),
  getNextQuestion: vi.fn(),
  getPrevQuestion: vi.fn(),
  submitAnswer: vi.fn(),
  addQuestionToMistakes: vi.fn(),
  listPracticeFavorites: vi.fn(),
  addPracticeFavorite: vi.fn(),
  removePracticeFavorite: vi.fn(),
  getPracticeQuestion: vi.fn(),
  getPracticeQuestionHistory: vi.fn(),
}))

const mistakesApi = vi.hoisted(() => ({
  getMistakeDetail: vi.fn(),
  getMistakeStudy: vi.fn(),
  updateMistakeStudy: vi.fn(),
  removeMistake: vi.fn(),
}))

const toasts = vi.hoisted(() => ({
  showErrorToast: vi.fn(),
  showSuccessToast: vi.fn(),
}))

vi.mock('@/api/modules/practice', () => api)
vi.mock('@/api/modules/mistakes', () => mistakesApi)
vi.mock('@/utils/toast', () => toasts)
vi.mock('vue-router', async () => {
  const { reactive } = await import('vue')
  const route = reactive({
    params: { moduleId: '1' } as Record<string, string>,
    query: {} as Record<string, string | string[]>,
    path: '/app/practice/1',
    fullPath: '/app/practice/1',
  })
  const router = {
    push: vi.fn(),
    replace: vi.fn(),
    resolve: vi.fn((location: { path: string; query?: Record<string, string | string[]> }) => {
      const params = new URLSearchParams()
      for (const [key, value] of Object.entries(location.query ?? {})) {
        if (Array.isArray(value)) value.forEach((item) => params.append(key, item))
        else params.append(key, value)
      }
      const search = params.toString()
      return { fullPath: search ? `${location.path}?${search}` : location.path }
    }),
  }
  return { useRoute: () => route, useRouter: () => router }
})

import PracticeDetailPage from './PracticeDetailPage.vue'
import { usePracticeStore } from '@/stores/practice'
import { useAuthStore } from '@/stores/auth'

const modalStub = {
  props: ['open'],
  template: '<div v-if="open" class="modal-stub"><slot /></div>',
}

function detailResponse(id = 11, overrides: Record<string, unknown> = {}) {
  return {
    id,
    moduleId: '1',
    type: 'SINGLE' as const,
    typeText: '单选题',
    difficulty: 2,
    difficultyText: '中等',
    stem: `题目 ${id}`,
    options: [
      { key: 'A', text: '选项 A' },
      { key: 'B', text: '选项 B' },
    ],
    progressCurrent: 1,
    progressTotal: 2,
    progressPercent: 50,
    hasPrev: false,
    hasNext: true,
    favorited: false,
    ...overrides,
  }
}

function nextResponse(id = 12, overrides: Record<string, unknown> = {}) {
  return detailResponse(id, {
    moduleName: 'Java',
    mode: 'normal',
    progressCurrent: 2,
    progressTotal: 2,
    progressPercent: 100,
    hasPrev: true,
    hasNext: false,
    ...overrides,
  })
}

function setupRoute(query: Record<string, string> = {}, moduleId = '1') {
  const route = useRoute() as unknown as {
    params: Record<string, string>
    query: Record<string, string | string[]>
    path: string
    fullPath: string
  }
  route.params = { moduleId }
  route.query = { ...query }
  route.path = `/app/practice/${moduleId}`
  const search = new URLSearchParams(query).toString()
  route.fullPath = search ? `${route.path}?${search}` : route.path

  const router = useRouter() as unknown as {
    push: ReturnType<typeof vi.fn>
    replace: ReturnType<typeof vi.fn>
    resolve: ReturnType<typeof vi.fn>
  }
  router.push.mockReset()
  router.resolve.mockImplementation((location: { path: string; query?: Record<string, string | string[]> }) => {
    const params = new URLSearchParams()
    for (const [key, value] of Object.entries(location.query ?? {})) {
      if (Array.isArray(value)) value.forEach((item) => params.append(key, item))
      else params.append(key, value)
    }
    const qs = params.toString()
    return { fullPath: qs ? `${location.path}?${qs}` : location.path }
  })
  router.replace.mockReset()
  router.replace.mockImplementation(async (location: { path: string; query?: Record<string, string | string[]> }) => {
    const params = new URLSearchParams()
    for (const [key, value] of Object.entries(location.query ?? {})) {
      if (Array.isArray(value)) value.forEach((item) => params.append(key, item))
      else params.append(key, value)
    }
    const qs = params.toString()
    route.query = { ...(location.query ?? {}) }
    route.path = location.path
    route.fullPath = qs ? `${location.path}?${qs}` : location.path
  })
}

async function mountPage(query: Record<string, string> = {}, moduleId = '1') {
  setupRoute(query, moduleId)
  const pinia = createPinia()
  setActivePinia(pinia)
  const wrapper = mount(PracticeDetailPage, {
    global: {
      plugins: [pinia],
      stubs: { AppModal: modalStub },
    },
  })
  await flushPromises()
  return wrapper
}

function findButton(wrapper: ReturnType<typeof mount>, label: string) {
  const button = wrapper.findAll('button').find((item) => item.text().includes(label))
  if (!button) throw new Error(`未找到按钮：${label}`)
  return button
}

async function openMore(wrapper: ReturnType<typeof mount>) {
  await wrapper.get('button[aria-label="更多操作"]').trigger('click')
}

async function answerCurrent(wrapper: ReturnType<typeof mount>, response: Record<string, unknown>) {
  api.submitAnswer.mockResolvedValue({
    correct: false,
    correctAnswers: ['B'],
    analysis: '解析',
    tags: [],
    hasNext: true,
    finished: false,
    ...response,
  })
  const option = wrapper.findAll('label.option-label')[0]
  await option.find('input').setValue(true)
  await findButton(wrapper, '提交答案').trigger('click')
  await flushPromises()
}

describe('PracticeDetailPage · 直达、翻题与独立能力', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    api.getPracticeQuestion.mockResolvedValue(detailResponse())
    api.getNextQuestion.mockResolvedValue(nextResponse())
    api.getPrevQuestion.mockResolvedValue(detailResponse(10))
    api.addPracticeFavorite.mockResolvedValue({ questionId: 11, favorited: true, favoriteCount: 1 })
    api.removePracticeFavorite.mockResolvedValue({ questionId: 11, favorited: false, favoriteCount: 0 })
    api.getPracticeQuestionHistory.mockResolvedValue({
      questionId: 11,
      list: [],
      page: 1,
      size: 5,
      total: 0,
    })
    mistakesApi.updateMistakeStudy.mockResolvedValue({
      questionId: 11,
      reasonCode: 'MEMORY',
      note: '新笔记',
      starred: false,
      mastery: 1,
    })
  })

  it('直达题只按题号取一次；下一题按顺序取并保留筛选参数', async () => {
    api.getPracticeQuestion.mockResolvedValue(detailResponse(11, { favorited: true }))
    const wrapper = await mountPage({ questionId: '11', keyword: 'java', page: '2' })

    expect(api.getPracticeQuestion).toHaveBeenCalledWith('1', '11')
    const store = usePracticeStore()
    expect(store.currentQuestion?.id).toBe(11)
    expect(store.isFavorited(11)).toBe(true)

    await answerCurrent(wrapper, { hasNext: true, finished: false })
    await findButton(wrapper, '下一题').trigger('click')
    await flushPromises()

    expect(api.getPracticeQuestion).toHaveBeenCalledTimes(1)
    expect(api.getNextQuestion).toHaveBeenCalledWith('1', 'normal')
    expect(store.currentQuestion?.id).toBe(12)
    const router = useRouter() as unknown as { replace: ReturnType<typeof vi.fn> }
    expect(router.replace).toHaveBeenCalledWith({
      path: '/app/practice/1',
      query: { keyword: 'java', page: '2' },
    })
    wrapper.unmount()
  })

  it('完成本轮后返回题库保留筛选条件', async () => {
    const wrapper = await mountPage({ questionId: '11', keyword: 'redis', difficulty: '2' })
    await answerCurrent(wrapper, { hasNext: false, finished: true })
    await findButton(wrapper, '完成练习').trigger('click')
    await flushPromises()
    const router = useRouter() as unknown as { push: ReturnType<typeof vi.fn> }
    expect(router.push).toHaveBeenCalledWith({
      path: '/app/practice',
      query: { keyword: 'redis', difficulty: '2' },
    })
    wrapper.unmount()
  })

  it('次级操作默认收进更多菜单，独立收藏与错题本分开且失败回滚', async () => {
    const wrapper = await mountPage({ questionId: '11' })
    // 默认收起：顶部不再并排 4 个图标
    expect(wrapper.find('button[aria-label="收藏题目"]').exists()).toBe(false)
    expect(wrapper.find('button[aria-label="作答历史"]').exists()).toBe(false)

    await openMore(wrapper)
    expect(wrapper.get('button[aria-label="更多操作"]').attributes('aria-expanded')).toBe('true')
    const favoriteButton = wrapper.get('button[aria-label="收藏题目"]')
    expect(favoriteButton.attributes('aria-pressed')).toBe('false')

    await favoriteButton.trigger('click')
    await flushPromises()
    expect(api.addPracticeFavorite).toHaveBeenCalledWith(11)
    expect(api.addQuestionToMistakes).not.toHaveBeenCalled()
    // 操作后菜单自动收起
    expect(wrapper.find('button[aria-label="收藏题目"]').exists()).toBe(false)

    await openMore(wrapper)
    expect(wrapper.get('button[aria-label="取消收藏题目"]').attributes('aria-pressed')).toBe('true')
    await wrapper.get('button[aria-label="取消收藏题目"]').trigger('click')
    await flushPromises()
    expect(api.removePracticeFavorite).toHaveBeenCalledWith(11)
    await openMore(wrapper)
    expect(wrapper.get('button[aria-label="收藏题目"]').attributes('aria-pressed')).toBe('false')
    wrapper.unmount()
  })

  it('收藏失败时保持原状态并提示，不误显示已收藏', async () => {
    api.addPracticeFavorite.mockRejectedValue(new Error('收藏服务异常'))
    const wrapper = await mountPage({ questionId: '11' })

    await openMore(wrapper)
    await wrapper.get('button[aria-label="收藏题目"]').trigger('click')
    await flushPromises()
    await openMore(wrapper)

    expect(wrapper.get('button[aria-label="收藏题目"]').attributes('aria-pressed')).toBe('false')
    expect(toasts.showErrorToast).toHaveBeenCalledWith('收藏服务异常', '操作失败', 'top-right')
    wrapper.unmount()
  })

  it('更多菜单支持 Esc 关闭且不改变当前题目', async () => {
    const wrapper = await mountPage({ questionId: '11' })
    await openMore(wrapper)
    expect(wrapper.find('[role="menu"]').exists()).toBe(true)
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }))
    await flushPromises()
    expect(wrapper.find('[role="menu"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('题目 11')
    wrapper.unmount()
  })

  it('作答历史展示旧记录未知用时；提交成功后刷新已展开的历史', async () => {
    api.getPracticeQuestionHistory.mockResolvedValue({
      questionId: 11,
      list: [
        {
          recordId: null,
          answers: ['A'],
          correct: false,
          timeCostMs: null,
          answeredAt: '2026-12-01T08:00:00',
        },
      ],
      page: 1,
      size: 5,
      total: 1,
    })
    const wrapper = await mountPage({ questionId: '11' })
    await openMore(wrapper)
    await wrapper.get('button[aria-label="作答历史"]').trigger('click')
    await flushPromises()

    expect(api.getPracticeQuestionHistory).toHaveBeenCalledWith(11, 1, 5)
    const modal = wrapper.get('.modal-stub')
    expect(modal.text()).toContain('旧记录')
    expect(modal.text()).toContain('未知用时（旧记录）')
    expect(modal.text()).toContain('你的答案：A')

    await answerCurrent(wrapper, { correct: false, hasNext: true })
    expect(api.getPracticeQuestionHistory).toHaveBeenCalledTimes(2)
    wrapper.unmount()
  })

  it('学习档案预填已有笔记，只差量提交修改字段', async () => {
    mistakesApi.getMistakeStudy.mockResolvedValue({
      questionId: 11,
      reasonCode: 'MEMORY',
      note: '旧笔记',
      starred: false,
      mastery: 1,
    })
    const wrapper = await mountPage({ questionId: '11' })
    await openMore(wrapper)
    await wrapper.get('button[aria-label="学习档案"]').trigger('click')
    await flushPromises()

    expect(mistakesApi.getMistakeStudy).toHaveBeenCalledWith(11)
    const textarea = wrapper.get('.modal-stub textarea')
    expect((textarea.element as HTMLTextAreaElement).value).toBe('旧笔记')

    await textarea.setValue('新笔记')
    await findButton(wrapper, '保存').trigger('click')
    await flushPromises()

    expect(mistakesApi.updateMistakeStudy).toHaveBeenCalledWith(11, { note: '新笔记' })
    expect(toasts.showSuccessToast).toHaveBeenCalled()
    wrapper.unmount()
  })

  it('答错后可跳过填写，仍可打开学习档案', async () => {
    mistakesApi.getMistakeStudy.mockResolvedValue({
      questionId: 11,
      note: null,
      starred: false,
      mastery: 0,
    })
    const wrapper = await mountPage({ questionId: '11' })
    await answerCurrent(wrapper, { correct: false, hasNext: true })

    expect(wrapper.text()).toContain('填写学习档案')
    await findButton(wrapper, '填写学习档案').trigger('click')
    await flushPromises()
    expect(mistakesApi.getMistakeStudy).toHaveBeenCalledWith(11)
    wrapper.unmount()
  })

  it('R05：直达题加载失败后不残留旧题，不允许提交旧题', async () => {
    const wrapper = await mountPage({ questionId: '11' })
    expect(wrapper.text()).toContain('题目 11')

    api.getPracticeQuestion.mockRejectedValueOnce(new Error('题目已下架'))
    const route = useRoute() as unknown as { query: Record<string, string> }
    route.query = { questionId: '999' }
    await flushPromises()

    expect(wrapper.text()).not.toContain('题目 11')
    expect(wrapper.text()).toContain('题目已下架')
    expect(wrapper.findAll('button').some((item) => item.text().includes('提交答案'))).toBe(false)
    expect(usePracticeStore().currentQuestion).toBeNull()
    expect(api.submitAnswer).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('R05：慢响应晚到时不会把旧题覆盖回当前页面', async () => {
    let resolveOld!: (value: unknown) => void
    let resolveNew!: (value: unknown) => void
    api.getPracticeQuestion
      .mockImplementationOnce(() => new Promise((resolve) => { resolveOld = resolve }))
      .mockImplementationOnce(() => new Promise((resolve) => { resolveNew = resolve }))
    const wrapper = await mountPage({ questionId: '11' })

    const route = useRoute() as unknown as { query: Record<string, string> }
    route.query = { questionId: '12' }
    await flushPromises()
    resolveNew(detailResponse(12))
    await flushPromises()
    expect(wrapper.text()).toContain('题目 12')

    resolveOld(detailResponse(11))
    await flushPromises()
    expect(wrapper.text()).toContain('题目 12')
    expect(wrapper.text()).not.toContain('题目 11')
    wrapper.unmount()
  })

  it('R05：翻题请求失败时不残留上一题', async () => {
    const wrapper = await mountPage()
    expect(wrapper.text()).toContain('题目 12')

    api.getNextQuestion.mockRejectedValueOnce(new Error('模块已停用'))
    const route = useRoute() as unknown as { params: Record<string, string> }
    route.params = { moduleId: '2' }
    await flushPromises()

    expect(wrapper.text()).not.toContain('题目 12')
    expect(wrapper.text()).toContain('模块已停用')
    expect(usePracticeStore().currentQuestion).toBeNull()
    wrapper.unmount()
  })

  it('Q03：实际点击上一题失败时只显示错误重试，不残留旧题且禁提交', async () => {
    const wrapper = await mountPage()
    expect(wrapper.text()).toContain('题目 12')

    api.getPrevQuestion.mockRejectedValueOnce(new Error('上一题已下架'))
    await findButton(wrapper, '上一题').trigger('click')
    await flushPromises()

    expect(wrapper.text()).not.toContain('题目 12')
    expect(wrapper.text()).toContain('上一题已下架')
    expect(wrapper.findAll('button').some((item) => item.text().includes('提交答案'))).toBe(false)
    expect(usePracticeStore().currentQuestion).toBeNull()
    wrapper.unmount()
  })

  it('Q03：非队列错题点击下一题失败时不残留旧题', async () => {
    api.getNextQuestion
      .mockResolvedValueOnce(nextResponse(12, { mode: 'mistake' }))
      .mockRejectedValueOnce(new Error('错题下一题获取失败'))
    const wrapper = await mountPage({ mode: 'mistake' })
    expect(wrapper.text()).toContain('题目 12')

    await answerCurrent(wrapper, { correct: false, hasNext: true })
    await findButton(wrapper, '下一题').trigger('click')
    await flushPromises()

    expect(wrapper.text()).not.toContain('题目 12')
    expect(wrapper.text()).toContain('错题下一题获取失败')
    expect(usePracticeStore().currentQuestion).toBeNull()
    expect(wrapper.findAll('button').some((item) => item.text().includes('提交答案'))).toBe(false)
    wrapper.unmount()
  })

  it('Q02：直达题慢响应在卸载并切换账号后不会回填题目或收藏态', async () => {
    let resolveDetail!: (value: unknown) => void
    api.getPracticeQuestion.mockImplementationOnce(
      () => new Promise((resolve) => { resolveDetail = resolve }),
    )
    const wrapper = await mountPage({ questionId: '11' })
    const store = usePracticeStore()

    wrapper.unmount()
    store.resetUserState()
    resolveDetail(detailResponse(11, { favorited: true }))
    await flushPromises()

    expect(store.currentQuestion).toBeNull()
    expect(store.isFavorited(11)).toBe(false)
  })

  it('Q02：错题详情慢响应在卸载后不会回填', async () => {
    let resolveDetail!: (value: unknown) => void
    mistakesApi.getMistakeDetail.mockImplementationOnce(
      () => new Promise((resolve) => { resolveDetail = resolve }),
    )
    const wrapper = await mountPage({ mode: 'mistake', questionIds: '21', index: '0' })
    const store = usePracticeStore()

    wrapper.unmount()
    store.resetUserState()
    resolveDetail({
      questionId: 21,
      moduleId: 1,
      moduleName: 'Java',
      type: 1,
      difficulty: 2,
      stem: '错题 21',
      options: [{ key: 'A', text: 'A' }],
      favorited: true,
    })
    await flushPromises()

    expect(store.currentQuestion).toBeNull()
    expect(store.isFavorited(21)).toBe(false)
  })

  it('Q02：同号重新登录（token 变化）时旧详情响应不会回填', async () => {
    setupRoute({ questionId: '11' })
    const pinia = createPinia()
    setActivePinia(pinia)
    const auth = useAuthStore()
    const profile = {
      id: 1,
      username: '甲',
      email: 'a@example.com',
      role: 'USER' as const,
      status: 1,
      continuousCheckinDays: 0,
      doneQuestionCount: 0,
    }
    auth.token = 'token-a'
    auth.userProfile = profile
    let resolveOld!: (value: unknown) => void
    let resolveNew!: (value: unknown) => void
    api.getPracticeQuestion
      .mockImplementationOnce(() => new Promise((resolve) => { resolveOld = resolve }))
      .mockImplementationOnce(() => new Promise((resolve) => { resolveNew = resolve }))
    const wrapper = mount(PracticeDetailPage, {
      global: { plugins: [pinia], stubs: { AppModal: modalStub } },
    })
    await flushPromises()
    const store = usePracticeStore()

    auth.token = 'token-b'
    await flushPromises()
    resolveNew(detailResponse(11, { stem: '重新登录后的题目' }))
    await flushPromises()
    expect(store.currentQuestion?.stem).toBe('重新登录后的题目')

    resolveOld(detailResponse(11, { stem: '旧请求题目', favorited: true }))
    await flushPromises()
    expect(store.currentQuestion?.stem).toBe('重新登录后的题目')
    expect(store.isFavorited(11)).toBe(false)
    wrapper.unmount()
  })

  it('Q02：切换账号后迟到的甲详情响应不会回填乙的题目与收藏态', async () => {
    setupRoute({ questionId: '11' })
    const pinia = createPinia()
    setActivePinia(pinia)
    const auth = useAuthStore()
    auth.token = 'token-a'
    auth.userProfile = {
      id: 1,
      username: '甲',
      email: 'a@example.com',
      role: 'USER',
      status: 1,
      continuousCheckinDays: 0,
      doneQuestionCount: 0,
    }
    let resolveJia!: (value: unknown) => void
    let resolveYi!: (value: unknown) => void
    api.getPracticeQuestion
      .mockImplementationOnce(() => new Promise((resolve) => { resolveJia = resolve }))
      .mockImplementationOnce(() => new Promise((resolve) => { resolveYi = resolve }))
    const wrapper = mount(PracticeDetailPage, {
      global: { plugins: [pinia], stubs: { AppModal: modalStub } },
    })
    await flushPromises()
    const store = usePracticeStore()

    auth.token = 'token-b'
    auth.userProfile = { ...auth.userProfile, id: 2, username: '乙' }
    await flushPromises()
    resolveYi(detailResponse(11, { stem: '乙的题目' }))
    await flushPromises()
    expect(store.currentQuestion?.stem).toBe('乙的题目')

    resolveJia(detailResponse(11, { stem: '甲迟到的题目', favorited: true }))
    await flushPromises()
    expect(store.currentQuestion?.stem).toBe('乙的题目')
    expect(store.isFavorited(11)).toBe(false)
    wrapper.unmount()
  })
})
