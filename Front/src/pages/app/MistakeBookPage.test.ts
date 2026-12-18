import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import MistakeBookPage from './MistakeBookPage.vue'

const api = vi.hoisted(() => ({
  getMistakeDetail: vi.fn(),
  getMistakeStats: vi.fn(),
  listMistakes: vi.fn(),
  randomMistakes: vi.fn(),
  removeMistake: vi.fn(),
  updateMistakeStudy: vi.fn(),
}))
const toasts = vi.hoisted(() => ({
  showErrorToast: vi.fn(),
  showSuccessToast: vi.fn(),
}))
const router = vi.hoisted(() => ({ push: vi.fn() }))

vi.mock('@/api/modules/mistakes', () => api)
vi.mock('@/utils/toast', () => toasts)
vi.mock('vue-router', () => ({ useRouter: () => router }))

const modalStub = {
  props: ['open'],
  template: '<div v-if="open" class="modal-stub"><slot /></div>',
}
const confirmStub = {
  props: ['open', 'title', 'message', 'confirmText', 'loading'],
  emits: ['confirm', 'cancel'],
  template:
    '<div v-if="open" class="confirm-stub"><button type="button" class="confirm-ok" @click="$emit(\'confirm\')">ok</button></div>',
}

function mistakeItem(overrides: Record<string, unknown> = {}) {
  return {
    questionId: 11,
    moduleId: 1,
    moduleName: 'Java 集合',
    type: 1,
    difficulty: 2,
    stem: 'HashMap 的底层结构与扩容机制',
    lastWrongAt: '2026-12-16 10:00:00',
    mastery: 0,
    starred: false,
    reasonCode: 'MEMORY',
    note: '记住负载因子 0.75',
    points: ['HashMap'],
    ...overrides,
  }
}

function mountPage() {
  return mount(MistakeBookPage, {
    global: {
      stubs: {
        AppModal: modalStub,
        ConfirmModal: confirmStub,
        RouterLink: true,
      },
    },
  })
}

describe('错题本', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    api.getMistakeStats.mockResolvedValue({
      todayResolved: 2,
      consecutiveReviewDays: 4,
      weeklyResolved: 3,
      totalMistakes: 1,
    })
    api.listMistakes.mockResolvedValue({ list: [mistakeItem()], total: 1, page: 1 })
  })

  it('统计读取失败显示「—」与重试，不伪装为 0', async () => {
    api.getMistakeStats.mockRejectedValue(new Error('统计服务不可用'))
    const wrapper = mountPage()
    await flushPromises()

    expect(wrapper.text()).toContain('HashMap 的底层结构与扩容机制')
    const stats = wrapper.findAll('.ui-card-stat').map((item) => item.text())
    expect(stats).toHaveLength(3)
    expect(stats.every((text) => text.includes('—'))).toBe(true)
    expect(wrapper.text()).toContain('错题统计读取失败')
    expect(stats.every((text) => !text.includes('0 天') && !text.includes('0 题'))).toBe(true)

    api.getMistakeStats.mockResolvedValue({
      todayResolved: 2,
      consecutiveReviewDays: 4,
      weeklyResolved: 3,
      totalMistakes: 1,
    })
    const retry = wrapper.findAll('button').find((item) => item.text() === '重试')
    await retry!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('75%')
    expect(wrapper.text()).toContain('4 天')
    expect(wrapper.text()).toContain('2 题')
    expect(wrapper.text()).not.toContain('错题统计读取失败')
    wrapper.unmount()
  })

  it('掌握状态与重点分段筛选、复习主操作、更多菜单解析与移除确认', async () => {
    api.getMistakeDetail.mockResolvedValue({
      questionId: 11,
      moduleId: 1,
      moduleName: 'Java 集合',
      type: 1,
      difficulty: 2,
      stem: 'HashMap 的底层结构与扩容机制',
      options: [{ key: 'A', text: '默认容量 16，负载因子 0.75' }],
      correctAnswers: ['A'],
      lastWrongAnswers: ['B'],
      lastWrongAt: '2026-12-16 10:00:00',
      explanations: ['解析内容：扩容为原来的 2 倍'],
      points: ['HashMap'],
      tags: [],
      mastery: 0,
      starred: false,
      reasonCode: 'MEMORY',
      note: '记住负载因子 0.75',
    })
    api.removeMistake.mockResolvedValue({ removed: true })
    const wrapper = mountPage()
    await flushPromises()

    expect(api.listMistakes).toHaveBeenLastCalledWith(1, 6, {
      moduleId: undefined,
      sortBy: undefined,
      mastery: undefined,
      starred: undefined,
    })

    const findTextButton = (text: string) =>
      wrapper.findAll('button').find((item) => item.text().includes(text))!

    await findTextButton('未掌握').trigger('click')
    await flushPromises()
    expect(api.listMistakes).toHaveBeenLastCalledWith(1, 6, {
      moduleId: undefined,
      sortBy: undefined,
      mastery: 0,
      starred: undefined,
    })

    await findTextButton('仅重点').trigger('click')
    await flushPromises()
    expect(api.listMistakes).toHaveBeenLastCalledWith(1, 6, {
      moduleId: undefined,
      sortBy: undefined,
      mastery: 0,
      starred: 1,
    })

    // 主操作直达错题队列，保留 index/questionIds 队列参数
    await findTextButton('复习这道题').trigger('click')
    expect(router.push).toHaveBeenCalledWith({
      path: '/app/practice/1',
      query: { mode: 'mistake', index: '0', questionIds: '11' },
    })

    // 更多菜单：查看解析
    await findTextButton('更多').trigger('click')
    expect(wrapper.find('[role="menu"]').exists()).toBe(true)
    await findTextButton('查看解析').trigger('click')
    await flushPromises()
    expect(api.getMistakeDetail).toHaveBeenCalledWith(11)
    expect(wrapper.get('.modal-stub').text()).toContain('解析内容：扩容为原来的 2 倍')
    expect(wrapper.find('[role="menu"]').exists()).toBe(false)

    // 更多菜单：移除走二次确认，确认后才调用接口
    await findTextButton('更多').trigger('click')
    await findTextButton('从错题本移除').trigger('click')
    expect(api.removeMistake).not.toHaveBeenCalled()
    expect(wrapper.find('.confirm-stub').exists()).toBe(true)
    await wrapper.get('.confirm-ok').trigger('click')
    await flushPromises()
    expect(api.removeMistake).toHaveBeenCalledWith(11)
    expect(toasts.showSuccessToast).toHaveBeenCalled()
    wrapper.unmount()
  })

  it('筛选无匹配与无错题给出不同空态，筛选空态可清空筛选', async () => {
    api.listMistakes.mockResolvedValue({ list: [], total: 0, page: 1 })
    const wrapper = mountPage()
    await flushPromises()
    expect(wrapper.text()).toContain('当前没有错题')

    const filter = wrapper.findAll('button').find((item) => item.text().includes('已掌握'))!
    await filter.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('没有符合当前筛选条件的错题')
    const clear = wrapper.findAll('button').find((item) => item.text().includes('清空筛选'))!
    await clear.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('当前没有错题')
    expect(api.listMistakes).toHaveBeenLastCalledWith(1, 6, {
      moduleId: undefined,
      sortBy: undefined,
      mastery: undefined,
      starred: undefined,
    })
    wrapper.unmount()
  })
})
