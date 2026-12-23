import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'
import PracticeListPage from './PracticeListPage.vue'

const data = vi.hoisted(() => ({
  allModules: [
    { id: '1', name: 'Java 后端', categoryCode: 'backend_cat', done: 0, total: 5 },
    { id: '2', name: '前端 Vue', categoryCode: 'frontend_cat', done: 0, total: 5 },
    { id: '3', name: '算法专项', categoryCode: 'algorithm_cat', done: 0, total: 5 },
  ],
  store: null as unknown as {
    directions: unknown[]
    categories: unknown[]
    modules: unknown[]
    favorites: unknown[]
    favoriteCount: number
    favoritesLoading: boolean
    favoritesError: string
    mistakeEntry: { enabled: boolean; buttonText: string; mistakeCount: number }
    fetchModules: ReturnType<typeof vi.fn>
    fetchFavorites: ReturnType<typeof vi.fn>
    toggleFavorite: ReturnType<typeof vi.fn>
  },
}))

const requests = vi.hoisted(() => ({
  listPracticeModules: vi.fn(),
  listPracticeKnowledgePoints: vi.fn(),
  listPracticeQuestions: vi.fn(),
}))

vi.mock('@/api/modules/practice', () => requests)
vi.mock('@/stores/practice', async () => {
  const { reactive } = await import('vue')
  const store = reactive({
    directions: [
      { id: 1, code: 'backend', name: '后端', active: true },
      { id: 2, code: 'frontend', name: '前端', active: false },
    ],
    categories: [
      { directionId: 1, code: 'backend_cat', name: 'Java', active: true },
      { directionId: 2, code: 'frontend_cat', name: '前端', active: false },
    ],
    modules: data.allModules as unknown[],
    favorites: [] as unknown[],
    favoriteCount: 0,
    favoritesLoading: false,
    favoritesError: '',
    mistakeEntry: { enabled: false, buttonText: '错题本', mistakeCount: 0 },
    fetchModules: vi.fn(),
    fetchFavorites: vi.fn(),
    toggleFavorite: vi.fn(),
  })
  data.store = store as unknown as typeof data.store
  return { usePracticeStore: () => store }
})

function questionItem(id: number, stem: string) {
  return {
    id,
    moduleId: 1,
    stem,
    moduleName: 'Java 后端',
    difficulty: 2,
    difficultyText: '中等',
    type: 1,
    typeText: '单选题',
    tags: [],
    points: [],
    favorited: false,
  }
}

function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((res) => {
    resolve = res
  })
  return { promise, resolve }
}

let router: Router

function createTestRouter() {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/app/practice', name: 'app-practice', component: PracticeListPage },
      {
        path: '/app/practice/:moduleId',
        name: 'app-practice-detail',
        component: { template: '<div class="detail-stub">detail</div>' },
      },
    ],
  })
}

async function settle() {
  for (let i = 0; i < 6; i += 1) {
    await flushPromises()
    await nextTick()
  }
}

async function mountAt(path: string) {
  router = createTestRouter()
  await router.push(path)
  await router.isReady()
  const wrapper = mount(
    { template: '<RouterView />' },
    { global: { plugins: [router] } },
  )
  await settle()
  return wrapper
}

function activeTabText(wrapper: ReturnType<typeof mount>) {
  const tab = wrapper.findAll('[role="tab"]').find((item) => item.attributes('aria-selected') === 'true')
  return tab?.text() ?? ''
}

beforeEach(() => {
  vi.clearAllMocks()
  const store = data.store
  store.directions = [
    { id: 1, code: 'backend', name: '后端', active: true },
    { id: 2, code: 'frontend', name: '前端', active: false },
  ]
  store.categories = [
    { directionId: 1, code: 'backend_cat', name: 'Java', active: true },
    { directionId: 2, code: 'frontend_cat', name: '前端', active: false },
  ]
  store.modules = [...data.allModules]
  store.favorites = []
  store.favoriteCount = 0
  store.favoritesLoading = false
  store.favoritesError = ''
  store.mistakeEntry = { enabled: false, buttonText: '错题本', mistakeCount: 0 }
  store.fetchModules.mockImplementation(async (category: string = 'all') => {
    store.modules =
      category === 'all'
        ? [...data.allModules]
        : data.allModules.filter((item) => item.categoryCode === category)
  })
  store.fetchFavorites.mockImplementation(async () => {})
  store.toggleFavorite.mockImplementation(async () => false)
  requests.listPracticeModules.mockResolvedValue({
    directions: [],
    categories: [],
    list: data.allModules,
    mistakeEntry: { enabled: false, mistakeCount: 0, buttonText: '错题本' },
  })
  requests.listPracticeKnowledgePoints.mockResolvedValue([{ id: 1, name: '集合框架' }])
  requests.listPracticeQuestions.mockResolvedValue({ list: [], total: 0 })
})

describe('题库真实路由切换（F02）', () => {
  it('搜索状态点击侧栏题库练习（同组件复用）回到全部题库，不重复请求', async () => {
    requests.listPracticeQuestions.mockResolvedValue({
      list: [questionItem(1, 'Java 集合题目')],
      total: 1,
    })
    const wrapper = await mountAt('/app/practice?view=search&keyword=Java')
    expect(activeTabText(wrapper)).toContain('搜索题目')
    expect(wrapper.text()).toContain('Java 集合题目')
    const searchCalls = requests.listPracticeQuestions.mock.calls.length

    await router.push('/app/practice')
    await settle()

    expect(router.currentRoute.value.fullPath).toBe('/app/practice')
    expect(activeTabText(wrapper)).toContain('全部题库')
    expect(wrapper.find('[aria-label="全部题库"]').exists()).toBe(true)
    expect(wrapper.find('section:has(form)').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('Java 集合题目')
    expect(requests.listPracticeQuestions.mock.calls.length).toBe(searchCalls)
    wrapper.unmount()
  })

  it('搜索/收藏 query 变化经浏览器后退与前进正确恢复，并加载对应数据', async () => {
    data.store.favoriteCount = 25
    data.store.favorites = [
      { questionId: 9, stem: '收藏题目', moduleId: 1, moduleName: 'Java 后端', difficultyText: '中等', available: true },
    ]
    requests.listPracticeQuestions.mockResolvedValue({
      list: [questionItem(2, '搜索恢复题目')],
      total: 1,
    })
    const wrapper = await mountAt('/app/practice')
    expect(activeTabText(wrapper)).toContain('全部题库')

    await router.push('/app/practice?view=search&keyword=Java&difficulty=2')
    await settle()
    expect(activeTabText(wrapper)).toContain('搜索题目')
    const keywordInput = wrapper.get('input[type="search"]').element as HTMLInputElement
    expect(keywordInput.value).toBe('Java')
    expect(requests.listPracticeQuestions).toHaveBeenLastCalledWith({
      keyword: 'Java',
      moduleId: undefined,
      difficulty: 2,
      pointId: undefined,
      page: 1,
      size: 10,
    })
    expect(wrapper.text()).toContain('搜索恢复题目')

    await router.push('/app/practice?view=favorites&favoritePage=2&moduleId=1')
    await settle()
    expect(activeTabText(wrapper)).toContain('我的收藏')
    expect(data.store.fetchFavorites).toHaveBeenCalledWith(2, 10, 1)
    expect(wrapper.text()).toContain('收藏题目')

    router.back()
    await settle()
    expect(router.currentRoute.value.fullPath).toBe('/app/practice?view=search&keyword=Java&difficulty=2')
    expect(activeTabText(wrapper)).toContain('搜索题目')
    expect((wrapper.get('input[type="search"]').element as HTMLInputElement).value).toBe('Java')
    expect(wrapper.text()).toContain('搜索恢复题目')
    expect(requests.listPracticeQuestions).toHaveBeenLastCalledWith({
      keyword: 'Java',
      moduleId: undefined,
      difficulty: 2,
      pointId: undefined,
      page: 1,
      size: 10,
    })

    router.forward()
    await settle()
    expect(activeTabText(wrapper)).toContain('我的收藏')
    expect(data.store.fetchFavorites).toHaveBeenLastCalledWith(2, 10, 1)
    wrapper.unmount()
  })

  it('快速切换搜索条件时丢弃旧请求结果，只展示当前查询', async () => {
    const javaRequest = deferred<{ list: ReturnType<typeof questionItem>[]; total: number }>()
    requests.listPracticeQuestions.mockImplementation((params: { keyword?: string }) => {
      if (params.keyword === 'Java') return javaRequest.promise
      return Promise.resolve({ list: [questionItem(9, 'Redis 缓存题目')], total: 1 })
    })
    const wrapper = await mountAt('/app/practice')
    await router.push('/app/practice?view=search&keyword=Java')
    await settle()
    await router.push('/app/practice?view=search&keyword=Redis')
    await settle()
    expect(wrapper.text()).toContain('Redis 缓存题目')

    javaRequest.resolve({ list: [questionItem(8, '过期的 Java 结果')], total: 1 })
    await settle()
    expect(wrapper.text()).toContain('Redis 缓存题目')
    expect(wrapper.text()).not.toContain('过期的 Java 结果')
    expect(requests.listPracticeQuestions).toHaveBeenLastCalledWith({
      keyword: 'Redis',
      moduleId: undefined,
      difficulty: undefined,
      pointId: undefined,
      page: 1,
      size: 10,
    })
    wrapper.unmount()
  })

  it('清空条件保留搜索视图并同步 URL，标签切换写回对应 query', async () => {
    requests.listPracticeQuestions.mockResolvedValue({ list: [], total: 0 })
    const wrapper = await mountAt('/app/practice?view=search&keyword=Java')
    const clear = wrapper.findAll('button').find((item) => item.text().includes('清空条件'))!
    await clear.trigger('click')
    await settle()
    expect(router.currentRoute.value.fullPath).toBe('/app/practice?view=search')
    expect(activeTabText(wrapper)).toContain('搜索题目')
    expect(wrapper.text()).toContain('输入关键词或选择筛选条件后开始检索')

    await wrapper.findAll('[role="tab"]')[0]!.trigger('click')
    await settle()
    expect(router.currentRoute.value.fullPath).toBe('/app/practice')
    expect(activeTabText(wrapper)).toContain('全部题库')

    await wrapper.findAll('[role="tab"]')[1]!.trigger('click')
    await settle()
    expect(router.currentRoute.value.fullPath).toBe('/app/practice?view=favorites&favoritePage=1')
    expect(activeTabText(wrapper)).toContain('我的收藏')
    expect(data.store.fetchFavorites).toHaveBeenLastCalledWith(1, 10, undefined)
    wrapper.unmount()
  })

  it('答题页返回恢复搜索与收藏原始条件（兼容旧返回链接）', async () => {
    requests.listPracticeQuestions.mockResolvedValue({
      list: [questionItem(7, '搜索题目 A')],
      total: 1,
    })
    const wrapper = await mountAt('/app/practice?view=search&keyword=Java')
    const result = wrapper.findAll('button').find((item) => item.text().includes('搜索题目 A'))!
    await result.trigger('click')
    await settle()
    expect(router.currentRoute.value.path).toBe('/app/practice/1')
    expect(router.currentRoute.value.query).toMatchObject({
      questionId: '7',
      view: 'search',
      keyword: 'Java',
    })
    expect(wrapper.find('.detail-stub').exists()).toBe(true)

    // 完成练习后的返回链接沿用 practiceReturn（不带 view，仅 keyword），由参数推断搜索视图
    await router.push('/app/practice?keyword=Java')
    await settle()
    expect(activeTabText(wrapper)).toContain('搜索题目')
    expect((wrapper.get('input[type="search"]').element as HTMLInputElement).value).toBe('Java')
    expect(wrapper.text()).toContain('搜索题目 A')

    data.store.favoriteCount = 1
    data.store.favorites = [
      { questionId: 9, stem: '收藏题目 B', moduleId: 1, moduleName: 'Java 后端', difficultyText: '中等', available: true },
    ]
    await router.push('/app/practice?view=favorites&favoritePage=1')
    await settle()
    const continueBtn = wrapper.findAll('button').find((item) => item.text().includes('继续练习'))!
    await continueBtn.trigger('click')
    await settle()
    expect(router.currentRoute.value.query).toMatchObject({
      questionId: '9',
      view: 'favorites',
      favoritePage: '1',
    })
    await router.push('/app/practice?favoritePage=1')
    await settle()
    expect(activeTabText(wrapper)).toContain('我的收藏')
    expect(wrapper.text()).toContain('收藏题目 B')
    wrapper.unmount()
  })

  it('N01-a：搜索请求未返回时切到我的收藏，迟到响应不得把 URL 改回搜索', async () => {
    const javaRequest = deferred<{ list: ReturnType<typeof questionItem>[]; total: number }>()
    requests.listPracticeQuestions.mockImplementation((params: { keyword?: string }) => {
      if (params.keyword === 'Java') return javaRequest.promise
      return Promise.resolve({ list: [], total: 0 })
    })
    const wrapper = await mountAt('/app/practice?view=search')

    await wrapper.get('input[type="search"]').setValue('Java')
    await wrapper.get('section:has(form) form').trigger('submit')
    await settle()
    expect(router.currentRoute.value.query.view).toBe('search')

    await wrapper.findAll('[role="tab"]')[1]!.trigger('click')
    await settle()
    expect(router.currentRoute.value.query.view).toBe('favorites')
    expect(activeTabText(wrapper)).toContain('我的收藏')

    javaRequest.resolve({ list: [questionItem(5, '迟到的 Java 结果')], total: 1 })
    await settle()
    expect(router.currentRoute.value.query.view).toBe('favorites')
    expect(activeTabText(wrapper)).toContain('我的收藏')
    expect(wrapper.text()).not.toContain('迟到的 Java 结果')
    wrapper.unmount()
  })

  it('N01-b：外部导航进入搜索（请求挂起）后立即切收藏，URL 与页面即时一致', async () => {
    const javaRequest = deferred<{ list: ReturnType<typeof questionItem>[]; total: number }>()
    requests.listPracticeQuestions.mockImplementation((params: { keyword?: string }) => {
      if (params.keyword === 'Java') return javaRequest.promise
      return Promise.resolve({ list: [], total: 0 })
    })
    const wrapper = await mountAt('/app/practice')

    await router.push('/app/practice?view=search&keyword=Java')
    await settle()
    expect(activeTabText(wrapper)).toContain('搜索题目')

    await wrapper.findAll('[role="tab"]')[1]!.trigger('click')
    await settle()
    expect(router.currentRoute.value.query.view).toBe('favorites')
    expect(activeTabText(wrapper)).toContain('我的收藏')

    javaRequest.resolve({ list: [questionItem(6, '更晚的 Java 结果')], total: 1 })
    await settle()
    expect(router.currentRoute.value.query.view).toBe('favorites')
    expect(activeTabText(wrapper)).toContain('我的收藏')
    wrapper.unmount()
  })

  it('N01-c：收藏翻页请求等待期间切到全部题库，不回写旧收藏 query', async () => {
    const favoritesRequest = deferred<void>()
    data.store.favoriteCount = 25
    data.store.favorites = [
      { questionId: 9, stem: '收藏题目', moduleId: 1, moduleName: 'Java 后端', difficultyText: '中等', available: true },
    ]
    data.store.fetchFavorites.mockImplementation(
      () => favoritesRequest.promise as unknown as Promise<void>,
    )
    const wrapper = await mountAt('/app/practice?view=favorites&favoritePage=1')
    await settle()

    const next = wrapper.findAll('button').find((item) => item.text().includes('下一页'))
    await next!.trigger('click')
    await settle()
    expect(router.currentRoute.value.query.favoritePage).toBe('2')

    await wrapper.findAll('[role="tab"]')[0]!.trigger('click')
    await settle()
    expect(router.currentRoute.value.fullPath).toBe('/app/practice')

    favoritesRequest.resolve()
    await settle()
    expect(router.currentRoute.value.fullPath).toBe('/app/practice')
    expect(activeTabText(wrapper)).toContain('全部题库')
    wrapper.unmount()
  })

  it('N01-d：知识点字典旧响应迟到时不覆盖当前模块的字典', async () => {
    const oldPoints = deferred<{ id: number; name: string }[]>()
    requests.listPracticeKnowledgePoints.mockImplementation((moduleId?: number) => {
      if (moduleId === 1) return oldPoints.promise
      return Promise.resolve([{ id: 2, name: '并发容器' }])
    })
    const wrapper = await mountAt('/app/practice?view=search&moduleId=1')
    await settle()

    await router.push('/app/practice?view=search&moduleId=2')
    await settle()

    const readPointOptions = async () => {
      const section = wrapper.get('section:has(form)')
      const toggle = section.findAll('button').find((item) => item.text().includes('高级筛选'))!
      if (toggle.attributes('aria-expanded') !== 'true') {
        await toggle.trigger('click')
        await settle()
      }
      const live = wrapper.get('section:has(form)')
      const trigger = live.findAll('[role="combobox"]')[2]!
      await trigger.trigger('click')
      await settle()
      const listboxes = document.body.querySelectorAll('[role="listbox"]')
      const text = listboxes[listboxes.length - 1]?.textContent || ''
      const closeTrigger = wrapper.get('section:has(form)').findAll('[role="combobox"]')[2]!
      await closeTrigger.trigger('click')
      await settle()
      return text
    }

    expect(await readPointOptions()).toContain('并发容器')

    oldPoints.resolve([{ id: 1, name: '集合框架（旧）' }])
    await settle()
    const lateOptions = await readPointOptions()
    expect(lateOptions).toContain('并发容器')
    expect(lateOptions).not.toContain('集合框架（旧）')
    wrapper.unmount()
  })

  it('N01-e：浏览器后退后立即手动切换视图，URL 与选中标签保持一致', async () => {
    requests.listPracticeQuestions.mockResolvedValue({ list: [], total: 0 })
    const wrapper = await mountAt('/app/practice')
    await router.push('/app/practice?view=search&keyword=Java')
    await settle()
    expect(activeTabText(wrapper)).toContain('搜索题目')

    router.back()
    await settle()
    await wrapper.findAll('[role="tab"]')[2]!.trigger('click')
    await settle()
    expect(router.currentRoute.value.query.view).toBe('search')
    expect(activeTabText(wrapper)).toContain('搜索题目')
    expect(router.currentRoute.value.fullPath).toBe('/app/practice?view=search')
    wrapper.unmount()
  })

  it('N01-R1：首次收藏深链越界页加载中切到搜索/全部题库，旧初始化响应不校正、不写 URL', async () => {
    const firstFavorites = deferred<void>()
    data.store.favoriteCount = 0
    data.store.fetchFavorites.mockImplementationOnce(
      () => firstFavorites.promise as unknown as Promise<void>,
    )
    const wrapper = await mountAt('/app/practice?view=favorites&favoritePage=3')
    expect(data.store.fetchFavorites).toHaveBeenCalledTimes(1)

    // 收藏请求挂起期间用户切到搜索题目
    await wrapper.findAll('[role="tab"]')[2]!.trigger('click')
    await settle()
    expect(router.currentRoute.value.query.view).toBe('search')
    expect(activeTabText(wrapper)).toContain('搜索题目')

    // 旧收藏初始化响应迟到（收藏数为 0，原页码 3 越界），不得把 URL 改回 favorites 或补发校正请求
    data.store.favoriteCount = 0
    firstFavorites.resolve()
    await settle()
    expect(router.currentRoute.value.query.view).toBe('search')
    expect(activeTabText(wrapper)).toContain('搜索题目')
    expect(data.store.fetchFavorites).toHaveBeenCalledTimes(1)
    expect(wrapper.find('[aria-label="搜索题目"]').exists()).toBe(true)
    wrapper.unmount()

    // 同样场景切到全部题库
    const callsBeforeMount2 = data.store.fetchFavorites.mock.calls.length
    const secondFavorites = deferred<void>()
    data.store.fetchFavorites.mockImplementationOnce(
      () => secondFavorites.promise as unknown as Promise<void>,
    )
    const wrapper2 = await mountAt('/app/practice?view=favorites&favoritePage=3')
    const callsAfterMount2 = data.store.fetchFavorites.mock.calls.length
    expect(callsAfterMount2).toBe(callsBeforeMount2 + 1)
    await wrapper2.findAll('[role="tab"]')[0]!.trigger('click')
    await settle()
    expect(router.currentRoute.value.fullPath).toBe('/app/practice')
    data.store.favoriteCount = 0
    secondFavorites.resolve()
    await settle()
    expect(router.currentRoute.value.fullPath).toBe('/app/practice')
    expect(activeTabText(wrapper2)).toContain('全部题库')
    expect(data.store.fetchFavorites.mock.calls.length).toBe(callsAfterMount2)
    wrapper2.unmount()
  })

  it('N01-R1：停留收藏视图时越界页码仍正常校正并二次加载，返回收藏后也可恢复', async () => {
    const firstFavorites = deferred<void>()
    let call = 0
    data.store.fetchFavorites.mockImplementation(() => {
      call += 1
      if (call === 1) {
        data.store.favoriteCount = 15 // 共 2 页，原页码 3 越界
        return firstFavorites.promise as unknown as Promise<void>
      }
      data.store.favoriteCount = 15
      data.store.favorites = [
        { questionId: 21, stem: '第二页收藏题', moduleId: 1, moduleName: 'Java 后端', difficultyText: '中等', available: true },
      ]
      return Promise.resolve()
    })
    const wrapper = await mountAt('/app/practice?view=favorites&favoritePage=3')
    expect(data.store.fetchFavorites).toHaveBeenCalledTimes(1)

    firstFavorites.resolve()
    await settle()
    expect(router.currentRoute.value.query).toMatchObject({ view: 'favorites', favoritePage: '2' })
    expect(activeTabText(wrapper)).toContain('我的收藏')
    expect(data.store.fetchFavorites).toHaveBeenCalledTimes(2)
    expect(data.store.fetchFavorites).toHaveBeenLastCalledWith(2, 10, undefined)
    expect(wrapper.text()).toContain('第二页收藏题')

    // 切走再返回收藏：重新按当前页加载且不残留旧初始化校正
    await wrapper.findAll('[role="tab"]')[0]!.trigger('click')
    await settle()
    expect(router.currentRoute.value.fullPath).toBe('/app/practice')
    await wrapper.findAll('[role="tab"]')[1]!.trigger('click')
    await settle()
    expect(router.currentRoute.value.query).toMatchObject({ view: 'favorites', favoritePage: '1' })
    expect(data.store.fetchFavorites).toHaveBeenLastCalledWith(1, 10, undefined)
    wrapper.unmount()
  })

  it('N01-R1：快切不同收藏 query 与模块筛选时，迟到的旧加载不覆盖 URL/列表', async () => {
    const d1 = deferred<void>()
    const d2 = deferred<void>()
    const d3 = deferred<void>()
    let call = 0
    data.store.fetchFavorites.mockImplementation(() => {
      call += 1
      if (call === 1) return d1.promise as unknown as Promise<void>
      if (call === 2) return d2.promise as unknown as Promise<void>
      return d3.promise as unknown as Promise<void>
    })
    const wrapper = await mountAt('/app/practice?view=favorites&favoritePage=1')
    expect(data.store.fetchFavorites).toHaveBeenLastCalledWith(1, 10, undefined)

    await router.push('/app/practice?view=favorites&favoritePage=2&moduleId=1')
    await settle()
    expect(data.store.fetchFavorites).toHaveBeenLastCalledWith(2, 10, 1)

    await router.push('/app/practice?view=favorites&favoritePage=1&moduleId=2')
    await settle()
    expect(data.store.fetchFavorites).toHaveBeenLastCalledWith(1, 10, 2)
    expect(router.currentRoute.value.query).toMatchObject({ view: 'favorites', favoritePage: '1', moduleId: '2' })

    // 旧的两次响应乱序返回，且此时收藏数变为 0（旧页码/模块均越界）：不得校正页码或写 URL
    data.store.favoriteCount = 0
    d2.resolve()
    await settle()
    d1.resolve()
    await settle()
    expect(router.currentRoute.value.query).toMatchObject({ view: 'favorites', favoritePage: '1', moduleId: '2' })
    expect(data.store.fetchFavorites).toHaveBeenCalledTimes(3)

    // 最新模块 2 的响应返回后按当前数据校正（共 11 条 → 2 页，第 1 页有效）：不触发越界校正
    data.store.favoriteCount = 11
    data.store.favorites = [
      { questionId: 33, stem: '模块 2 收藏题', moduleId: 2, moduleName: '前端 Vue', difficultyText: '中等', available: true },
    ]
    d3.resolve()
    await settle()
    expect(router.currentRoute.value.query).toMatchObject({ view: 'favorites', favoritePage: '1', moduleId: '2' })
    expect(data.store.fetchFavorites).toHaveBeenCalledTimes(3)
    expect(wrapper.text()).toContain('模块 2 收藏题')
    wrapper.unmount()
  })

  it('N01-c2：真实点击取消收藏请求等待期间切到全部题库，不写回收藏 query 也不再刷新', async () => {
    const toggleRequest = deferred<boolean>()
    data.store.favoriteCount = 1
    data.store.favorites = [
      { questionId: 9, stem: '待取消收藏题', moduleId: 1, moduleName: 'Java 后端', difficultyText: '中等', available: true },
    ]
    data.store.toggleFavorite.mockImplementationOnce(
      () => toggleRequest.promise as unknown as Promise<boolean>,
    )
    const wrapper = await mountAt('/app/practice?view=favorites&favoritePage=1')
    const fetchCalls = data.store.fetchFavorites.mock.calls.length

    const remove = wrapper.findAll('button').find((item) => item.text().includes('取消收藏'))!
    await remove.trigger('click')
    await settle()
    expect(data.store.toggleFavorite).toHaveBeenCalledWith(9)

    await wrapper.findAll('[role="tab"]')[0]!.trigger('click')
    await settle()
    expect(router.currentRoute.value.fullPath).toBe('/app/practice')

    toggleRequest.resolve(false)
    await settle()
    expect(router.currentRoute.value.fullPath).toBe('/app/practice')
    expect(activeTabText(wrapper)).toContain('全部题库')
    expect(data.store.fetchFavorites.mock.calls.length).toBe(fetchCalls)
    wrapper.unmount()
  })

  it('N01-R1：首次收藏等待中切到搜索并提交，仅发起一次知识点与检索请求', async () => {
    const firstFavorites = deferred<void>()
    data.store.favoriteCount = 0
    data.store.fetchFavorites.mockImplementationOnce(
      () => firstFavorites.promise as unknown as Promise<void>,
    )
    requests.listPracticeQuestions.mockResolvedValue({ list: [], total: 0 })
    const wrapper = await mountAt('/app/practice?view=favorites&favoritePage=1')

    await wrapper.findAll('[role="tab"]')[2]!.trigger('click')
    await settle()
    await wrapper.get('input[type="search"]').setValue('Java')
    await wrapper.get('section:has(form) form').trigger('submit')
    await settle()
    const pointsCalls = requests.listPracticeKnowledgePoints.mock.calls.length
    const questionCalls = requests.listPracticeQuestions.mock.calls.length
    expect(pointsCalls).toBe(1)
    expect(questionCalls).toBe(1)
    expect(router.currentRoute.value.query).toMatchObject({ view: 'search', keyword: 'Java' })

    firstFavorites.resolve()
    await settle()
    expect(requests.listPracticeKnowledgePoints.mock.calls.length).toBe(pointsCalls)
    expect(requests.listPracticeQuestions.mock.calls.length).toBe(questionCalls)
    expect(router.currentRoute.value.query).toMatchObject({ view: 'search', keyword: 'Java' })
    expect(activeTabText(wrapper)).toContain('搜索题目')
    wrapper.unmount()
  })

  it('切换方向/分类后搜索与收藏的模块筛选仍使用全量模块范围', async () => {
    const wrapper = await mountAt('/app/practice')
    expect(data.store.fetchModules).toHaveBeenCalledWith('backend_cat')
    expect(data.store.modules.map((item) => (item as { name: string }).name)).toEqual(['Java 后端'])

    await wrapper.findAll('[role="tab"]')[2]!.trigger('click')
    await settle()
    const searchSection = wrapper.get('section:has(form)')
    const toggle = searchSection.findAll('button').find((item) => item.text().includes('高级筛选'))!
    await toggle.trigger('click')
    await settle()
    const moduleTrigger = searchSection.findAll('[role="combobox"]')[0]!
    await moduleTrigger.trigger('click')
    await settle()
    const moduleListboxes = document.body.querySelectorAll('[role="listbox"]')
    const moduleOptionsText = moduleListboxes[moduleListboxes.length - 1]?.textContent || ''
    expect(moduleOptionsText).toContain('Java 后端')
    expect(moduleOptionsText).toContain('前端 Vue')
    expect(moduleOptionsText).toContain('算法专项')

    await wrapper.findAll('[role="tab"]')[1]!.trigger('click')
    await settle()
    const favoriteFilter = wrapper.get('[aria-label="按模块筛选收藏"]')
    await favoriteFilter.trigger('click')
    await settle()
    const favoriteListboxes = document.body.querySelectorAll('[role="listbox"]')
    const favoriteOptionsText = favoriteListboxes[favoriteListboxes.length - 1]?.textContent || ''
    expect(favoriteOptionsText).toContain('Java 后端')
    expect(favoriteOptionsText).toContain('前端 Vue')
    wrapper.unmount()
  })
})


describe('题库方向与分类层级（UI-05）', () => {
  it('分类仅展示当前方向下的分类，切换方向后同步切换分类与模块', async () => {
    data.store.categories = [
      { directionId: 1, code: 'backend_cat', name: 'Java', active: true },
      { directionId: 2, code: 'frontend_cat', name: '前端', active: false },
    ]
    const wrapper = await mountAt('/app/practice')
    expect(wrapper.find('[data-category="backend_cat"]').exists()).toBe(true)
    expect(wrapper.find('[data-category="frontend_cat"]').exists()).toBe(false)
    expect(wrapper.get('[data-direction="backend"]').attributes('aria-pressed')).toBe('true')

    await wrapper.get('[data-direction="frontend"]').trigger('click')
    await settle()
    expect(wrapper.find('[data-category="backend_cat"]').exists()).toBe(false)
    expect(wrapper.find('[data-category="frontend_cat"]').exists()).toBe(true)
    expect(data.store.fetchModules).toHaveBeenLastCalledWith('frontend_cat')
    wrapper.unmount()
  })
})
