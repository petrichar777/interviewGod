/**
 * 用户端导航配置（UIX-01 A01）。
 *
 * 只列已有可用入口：桌面侧栏分组与移动端 5 项底部导航共用同一份激活判定，
 * 避免两套菜单各自维护导致高亮不一致；未来版本入口未上线前不得登记。
 */
export type UserNavIconName =
  | 'home'
  | 'book'
  | 'bookmark'
  | 'chat'
  | 'clipboard'
  | 'file'
  | 'chart'
  | 'user'
  | 'help'
  | 'shield'
  | 'logout'
  | 'calendar'
  | 'star'
  | 'clock'
  | 'chevronDown'
  | 'chevronRight'
  | 'chevronLeft'
  | 'arrowRight'
  | 'arrowLeft'
  | 'more'
  | 'search'
  | 'filter'
  | 'check'
  | 'checkCircle'
  | 'alert'
  | 'x'
  | 'folder'
  | 'trash'
  | 'play'
  | 'sparkles'

export type UserNavItem = {
  key: string
  label: string
  to: string
  icon: UserNavIconName
}

export type UserNavGroup = {
  label: string
  items: UserNavItem[]
}

export type MobileNavItem = UserNavItem & {
  /** 该底部导航项归属的桌面激活 key；不填按自身 key 匹配 */
  matchKeys: string[]
}

export const userNavGroups: UserNavGroup[] = [
  {
    label: '工作台',
    items: [{ key: 'dashboard', label: '首页', to: '/app/dashboard', icon: 'home' }],
  },
  {
    label: '学习提升',
    items: [
      { key: 'practice', label: '题库练习', to: '/app/practice', icon: 'book' },
      { key: 'mistakes', label: '错题本', to: '/app/mistakes', icon: 'bookmark' },
    ],
  },
  {
    label: '面试训练',
    items: [
      { key: 'interview', label: 'AI 模拟面试', to: '/app/interview/setup', icon: 'chat' },
      { key: 'reports', label: '面试记录', to: '/app/reports', icon: 'clipboard' },
    ],
  },
  {
    label: '求职准备',
    items: [{ key: 'resume', label: '简历优化', to: '/app/resume-optimizer', icon: 'file' }],
  },
  {
    label: '个人成长',
    items: [{ key: 'overview', label: '学习概览', to: '/app/dashboard?view=overview', icon: 'chart' }],
  },
]

/** 移动端底部导航：首页 / 学习 / 面试 / 求职 / 我的（直达学习概览，不设空壳中转页） */
export const mobileNavItems: MobileNavItem[] = [
  { key: 'dashboard', label: '首页', to: '/app/dashboard', icon: 'home', matchKeys: ['dashboard'] },
  { key: 'practice', label: '学习', to: '/app/practice', icon: 'book', matchKeys: ['practice', 'mistakes'] },
  { key: 'interview', label: '面试', to: '/app/interview/setup', icon: 'chat', matchKeys: ['interview', 'reports'] },
  { key: 'resume', label: '求职', to: '/app/resume-optimizer', icon: 'file', matchKeys: ['resume'] },
  { key: 'overview', label: '我的', to: '/app/dashboard?view=overview', icon: 'user', matchKeys: ['overview'] },
]

export const OVERVIEW_PATH = '/app/dashboard?view=overview'

export function resolveActiveNavKey(route: {
  path?: string
  query?: Record<string, unknown>
}): string {
  const path = route.path || ''
  const query = route.query || {}
  if (path.startsWith('/app/dashboard')) {
    return query.view === 'overview' ? 'overview' : 'dashboard'
  }
  if (path.startsWith('/app/practice')) return 'practice'
  if (path.startsWith('/app/mistakes')) return 'mistakes'
  if (path.startsWith('/app/interview')) return 'interview'
  if (path.startsWith('/app/reports')) return 'reports'
  if (path.startsWith('/app/resume-optimizer')) return 'resume'
  return ''
}

export function resolveMobileActiveKey(activeKey: string): string {
  const matched = mobileNavItems.find((item) => item.matchKeys.includes(activeKey))
  return matched?.key || 'dashboard'
}

export function itemGroupToneClass(key: string): string {
  switch (key) {
    case 'practice':
      return 'text-sky-700'
    case 'mistakes':
      return 'text-emerald-700'
    case 'interview':
      return 'text-rose-700'
    case 'reports':
      return 'text-violet-700'
    case 'resume':
      return 'text-violet-700'
    case 'overview':
      return 'text-amber-700'
    default:
      return 'text-rose-700'
  }
}
