import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import AppLayout from '@/layouts/AppLayout.vue'

const routeState = vi.hoisted(() => ({
  path: '/app/dashboard',
  name: 'app-dashboard',
  params: {} as Record<string, string>,
  query: {} as Record<string, string>,
  fullPath: '/app/dashboard',
  meta: { layout: 'workspace' } as Record<string, unknown>,
}))
const routerMock = vi.hoisted(() => ({ push: vi.fn() }))
const authState = vi.hoisted(() => ({
  isAuthed: true,
  isAdmin: false,
  role: 'USER',
  token: 'token',
  displayName: '文杰',
  displayEmail: 'demo@example.com',
  avatarText: '文',
  continuousCheckinDays: 3,
  doneQuestionCount: 12,
  userProfile: { id: 1 } as { id: number } | null,
  fetchCurrentUserProfile: vi.fn(),
  doLogout: vi.fn(async () => {}),
}))
const practiceState = vi.hoisted(() => ({
  modules: [] as unknown[],
  currentQuestion: null as { moduleId?: string; moduleName?: string } | null,
}))

vi.mock('vue-router', () => ({
  useRoute: () => routeState,
  useRouter: () => routerMock,
}))
vi.mock('@/stores/auth', () => ({ useAuthStore: () => authState }))
vi.mock('@/stores/practice', () => ({ usePracticeStore: () => practiceState }))
vi.mock('@/composables/useVersionCheck', () => ({
  useVersionCheck: () => ({ hasUpdate: false, applyUpdate: vi.fn(), dismiss: vi.fn() }),
}))
vi.mock('@/components/common/ContactDeveloperModal.vue', () => ({
  default: {
    template: '<div class="contact-stub" />',
    methods: { open: vi.fn() },
  },
}))

function setRoute(overrides: {
  path: string
  name: string
  layout?: 'workspace' | 'studio' | 'focus'
  query?: Record<string, string>
  params?: Record<string, string>
}) {
  routeState.path = overrides.path
  routeState.name = overrides.name
  routeState.query = overrides.query ?? {}
  routeState.params = overrides.params ?? {}
  routeState.fullPath = overrides.path
  routeState.meta = overrides.layout ? { layout: overrides.layout } : {}
}

const RouterLinkStub = {
  props: ['to'],
  template: '<a :href="typeof to === \'string\' ? to : (to && to.path) || \'#\'"><slot /></a>',
}

function mountLayout() {
  return mount(AppLayout, {
    global: {
      stubs: { RouterLink: RouterLinkStub, RouterView: true, Transition: false },
    },
  })
}

describe('AppLayout 三种布局模式', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    authState.isAdmin = false
    authState.role = 'USER'
    setRoute({ path: '/app/dashboard', name: 'app-dashboard', layout: 'workspace' })
  })

  it('普通工作台渲染分组侧栏、移动底部导航与页脚，普通用户不显示管理后台', async () => {
    const wrapper = mountLayout()
    await flushPromises()
    const text = wrapper.text()
    for (const label of ['工作台', '学习提升', '面试训练', '求职准备', '个人成长', '首页', '题库练习', '错题本', 'AI 模拟面试', '面试记录', '简历优化', '学习概览', '帮助与反馈']) {
      expect(text).toContain(label)
    }
    expect(text).not.toContain('管理后台')
    expect(text).toContain('蜀ICP备')
    const bottomNav = wrapper.get('nav[aria-label="底部导航"]')
    expect(bottomNav.text()).toContain('首页')
    expect(bottomNav.text()).toContain('学习')
    expect(bottomNav.text()).toContain('面试')
    expect(bottomNav.text()).toContain('求职')
    expect(bottomNav.text()).toContain('我的')
    wrapper.unmount()
  })

  it('管理员可见管理后台入口，账户菜单含进入管理后台与退出登录', async () => {
    authState.isAdmin = true
    authState.role = 'ADMIN'
    const wrapper = mountLayout()
    await flushPromises()
    expect(wrapper.text()).toContain('管理后台')
    await wrapper.get('button[aria-label^="账户菜单"]').trigger('click')
    expect(wrapper.text()).toContain('进入管理后台')
    expect(wrapper.text()).toContain('退出登录')
    expect(wrapper.text()).toContain('帮助与反馈')
    wrapper.unmount()
  })

  it('专注模式隐藏侧栏、底部导航与页脚，保留返回栏', async () => {
    setRoute({
      path: '/app/practice/1',
      name: 'app-practice-detail',
      layout: 'focus',
      params: { moduleId: '1' },
      query: { mode: 'mistake' },
    })
    const wrapper = mountLayout()
    await flushPromises()
    expect(wrapper.find('aside').exists()).toBe(false)
    expect(wrapper.find('nav[aria-label="底部导航"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('返回错题本')
    expect(wrapper.text()).not.toContain('蜀ICP备')
    wrapper.unmount()
  })

  it('专属工作区保留导航外壳但不渲染页脚', async () => {
    setRoute({ path: '/app/reports', name: 'app-reports', layout: 'studio' })
    const wrapper = mountLayout()
    await flushPromises()
    expect(wrapper.find('aside').exists()).toBe(true)
    expect(wrapper.find('nav[aria-label="底部导航"]').exists()).toBe(true)
    expect(wrapper.text()).not.toContain('蜀ICP备')
    wrapper.unmount()
  })

  it('面试记录路由在桌面侧栏高亮，并归属移动端面试分区（仍为五项底栏）', async () => {
    setRoute({ path: '/app/reports', name: 'app-reports', layout: 'studio' })
    const wrapper = mountLayout()
    await flushPromises()

    const sidebarCurrent = wrapper
      .findAll('aside [aria-current="page"]')
      .map((item) => item.text().trim())
    expect(sidebarCurrent).toContain('面试记录')

    const bottom = wrapper.get('nav[aria-label="底部导航"]')
    const links = bottom.findAll('a')
    expect(links).toHaveLength(5)
    const activeMobile = links.filter((item) => item.attributes('aria-current') === 'page')
    expect(activeMobile).toHaveLength(1)
    expect(activeMobile[0]!.text()).toContain('面试')
    expect(links.find((item) => item.text().includes('面试'))?.attributes('href')).toBe(
      '/app/interview/setup',
    )
    wrapper.unmount()
  })
})
