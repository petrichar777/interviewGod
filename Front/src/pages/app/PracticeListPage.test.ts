import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import PracticeListPage from './PracticeListPage.vue'

const requests = vi.hoisted(() => ({
  listPracticeModules: vi.fn(),
  listPracticeKnowledgePoints: vi.fn(),
  listPracticeQuestions: vi.fn(),
}))
const routeState = vi.hoisted(() => ({
  query: {} as Record<string, unknown>,
  path: '/app/practice',
}))
const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn() }))
const store = vi.hoisted(() => ({
  directions: [] as unknown[],
  categories: [] as unknown[],
  modules: [] as unknown[],
  favorites: [] as unknown[],
  favoriteCount: 0,
  favoritesLoading: false,
  favoritesError: '',
  mistakeEntry: { enabled: false, buttonText: '错题本', mistakeCount: 0 },
  fetchModules: vi.fn(),
  fetchFavorites: vi.fn(),
  toggleFavorite: vi.fn(),
}))

vi.mock('@/api/modules/practice', () => requests)
vi.mock('vue-router', () => ({
  useRoute: () => routeState,
  useRouter: () => router,
}))
vi.mock('@/stores/practice', () => ({
  usePracticeStore: () => store,
}))

function mountPage() {
  return mount(PracticeListPage, { global: { stubs: { RouterLink: true } } })
}

beforeEach(() => {
  vi.clearAllMocks()
  routeState.query = {}
  routeState.path = '/app/practice'
  store.directions = []
  store.categories = []
  store.modules = [{ id: '1', name: 'Java 集合', done: 0, total: 10, description: '集合模块描述' }]
  store.favorites = []
  store.favoriteCount = 0
  store.favoritesLoading = false
  store.favoritesError = ''
  store.mistakeEntry = { enabled: false, buttonText: '错题本', mistakeCount: 0 }
  requests.listPracticeModules.mockResolvedValue({
    directions: [],
    categories: [],
    list: [{ id: 1, name: 'Java 集合' }],
    mistakeEntry: { enabled: false, mistakeCount: 0, buttonText: '错题本' },
  })
  requests.listPracticeKnowledgePoints.mockResolvedValue([{ id: 1, name: '集合' }])
  requests.listPracticeQuestions.mockResolvedValue({ list: [], total: 0 })
  store.toggleFavorite.mockResolvedValue(false)
})

describe('题库三视图', () => {
  it('同一时刻只渲染一个视图，标签切换把 view 写回地址', async () => {
    const page = mountPage()
    await flushPromises()

    const tabs = page.findAll('[role="tab"]')
    expect(tabs).toHaveLength(3)
    expect(tabs[0]!.attributes('aria-selected')).toBe('true')
    expect(page.text()).toContain('全部题库')
    expect(page.text()).toContain('我的收藏（0）')
    expect(page.find('[aria-label="全部题库"]').exists()).toBe(true)
    expect(page.find('section:has(form)').exists()).toBe(false)
    expect(page.text()).toContain('Java 集合')

    await tabs[1]!.trigger('click')
    await flushPromises()
    expect(store.fetchFavorites).toHaveBeenCalledWith(1, 10, undefined)
    expect(router.replace).toHaveBeenCalledWith({
      path: '/app/practice',
      query: { view: 'favorites', favoritePage: '1' },
    })
    expect(page.find('[aria-label="我的收藏"]').exists()).toBe(true)
    expect(page.find('[aria-label="全部题库"]').exists()).toBe(false)
    expect(page.find('section:has(form)').exists()).toBe(false)
    expect(page.text()).toContain('还没有收藏题目')

    await page.findAll('[role="tab"]')[2]!.trigger('click')
    await flushPromises()
    expect(page.find('[aria-label="搜索题目"]').exists()).toBe(true)
    expect(page.find('section:has(form)').exists()).toBe(true)
    expect(router.replace).toHaveBeenCalledWith({
      path: '/app/practice',
      query: { view: 'search' },
    })
    expect(page.text()).toContain('输入关键词或选择筛选条件后开始检索')
    page.unmount()
  })

  it('收藏直达链接恢复模块筛选与分页，并可取消收藏', async () => {
    routeState.query = { favoritePage: '2', moduleId: '1' }
    store.favoriteCount = 11
    store.favorites = [
      {
        questionId: 9,
        stem: '收藏题干',
        moduleId: 1,
        moduleName: 'Java 集合',
        difficultyText: '中等',
        available: true,
      },
    ]
    const page = mountPage()
    await flushPromises()

    expect(store.fetchFavorites).toHaveBeenCalledWith(2, 10, 1)
    expect(page.find('[aria-label="我的收藏"]').exists()).toBe(true)
    expect(page.text()).toContain('收藏题干')

    const remove = page.findAll('button').find((item) => item.text().includes('取消收藏'))
    await remove!.trigger('click')
    await flushPromises()
    expect(store.toggleFavorite).toHaveBeenCalledWith(9)
    expect(store.fetchFavorites).toHaveBeenCalledTimes(2)
    page.unmount()
  })
})

describe('搜索题目与高级筛选', () => {
  it('高级筛选默认收起，展开后三个下拉可打开选择，层级独立不被结果遮挡', async () => {
    routeState.query = { keyword: 'Java' }
    requests.listPracticeQuestions.mockResolvedValue({ list: [], total: 0 })
    const page = mountPage()
    await flushPromises()

    expect(requests.listPracticeQuestions).toHaveBeenCalledWith({
      keyword: 'Java',
      moduleId: undefined,
      difficulty: undefined,
      pointId: undefined,
      page: 1,
      size: 10,
    })
    // happy-dom 不执行真实渲染；锁定造成遮挡的父层叠上下文，实际覆盖关系仍需在浏览器验收。
    const filters = page.get('section:has(form)')
    expect(filters.classes()).toEqual(expect.arrayContaining(['relative', 'z-20']))
    expect(filters.findAll('[role="combobox"]')).toHaveLength(0)

    const toggle = filters.findAll('button').find((item) => item.text().includes('高级筛选'))!
    expect(toggle.attributes('aria-expanded')).toBe('false')
    await toggle.trigger('click')
    expect(toggle.attributes('aria-expanded')).toBe('true')

    const triggers = filters.findAll('[role="combobox"]')
    expect(triggers).toHaveLength(3)
    for (const [index, label] of ['Java 集合', '困难', '集合'].entries()) {
      const trigger = triggers[index]!
      await trigger.trigger('click')
      expect(trigger.attributes('aria-expanded')).toBe('true')
      // 下拉菜单 Teleport 到 body，不再受筛选卡片层叠上下文影响
      const listboxes = document.body.querySelectorAll('[role="listbox"]')
      const listbox = listboxes[listboxes.length - 1] as HTMLElement | undefined
      expect(listbox).toBeTruthy()
      const option = Array.from(listbox!.querySelectorAll<HTMLButtonElement>('[role="option"]')).find(
        (item) => item.textContent?.trim() === label,
      )
      expect(option).toBeDefined()
      option!.click()
      await flushPromises()
      expect(trigger.attributes('aria-expanded')).toBe('false')
      expect(trigger.text()).toContain(label)
    }

    await filters.get('form').trigger('submit')
    await flushPromises()
    expect(requests.listPracticeQuestions).toHaveBeenLastCalledWith({
      keyword: 'Java',
      moduleId: 1,
      difficulty: 3,
      pointId: 1,
      page: 1,
      size: 10,
    })
    expect(router.replace).toHaveBeenLastCalledWith({
      path: '/app/practice',
      query: { view: 'search', keyword: 'Java', moduleId: '1', difficulty: '3', pointId: '1' },
    })
    page.unmount()
  })

  it('无匹配结果给出明确空态，结果点击保留 questionId 与筛选分页参数', async () => {
    routeState.query = { view: 'search', keyword: '集合', difficulty: '2', page: '2' }
    requests.listPracticeQuestions.mockResolvedValue({
      list: [
        {
          id: 88,
          moduleId: 1,
          stem: '关于集合框架的题目',
          moduleName: 'Java 集合',
          difficultyText: '中等',
          typeText: '单选题',
          points: [{ id: 5, name: 'List' }],
          tags: [],
          favorited: false,
        },
      ],
      total: 12,
    })
    const page = mountPage()
    await flushPromises()
    expect(page.text()).toContain('共匹配 12 道可答题目 · 第 2 / 2 页')

    const result = page.findAll('button').find((item) => item.text().includes('关于集合框架的题目'))
    await result!.trigger('click')
    expect(router.push).toHaveBeenCalledWith({
      path: '/app/practice/1',
      query: { questionId: '88', view: 'search', keyword: '集合', difficulty: '2', page: '2' },
    })

    const emptyCase = (() => {
      routeState.query = { view: 'search', keyword: '不存在' }
      requests.listPracticeQuestions.mockResolvedValue({ list: [], total: 0 })
      return mountPage()
    })()
    await flushPromises()
    expect(emptyCase.text()).toContain('暂无符合条件的可答题目')
    page.unmount()
    emptyCase.unmount()
  })
})
