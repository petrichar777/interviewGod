/**
 * 后台导航项单一来源（L-03 / C-05）。
 *
 * 侧边栏（md 以上）与移动抽屉共用这份列表，避免两处各写一份导致漂移。
 */
export interface AdminNavItem {
  to: string
  label: string
  icon: string
}

export const adminNavItems: AdminNavItem[] = [
  {
    to: '/admin/analytics',
    label: '核心指标',
    icon: 'M9 19v-6a2 2 0 00-2-2H5a2 2 0 00-2 2v6a2 2 0 002 2h2a2 2 0 002-2zm0 0V9a2 2 0 012-2h2a2 2 0 012 2v10m-6 0a2 2 0 002 2h2a2 2 0 002-2m0 0V5a2 2 0 012-2h2a2 2 0 012 2v14a2 2 0 01-2 2h-2a2 2 0 01-2-2z',
  },
  {
    to: '/admin/users',
    label: '用户管理',
    icon: 'M12 4.354a4 4 0 110 5.292M15 21H3v-1a6 6 0 0112 0v1zm0 0h6v-1a6 6 0 00-9-5.197M13 7a4 4 0 11-8 0 4 4 0 018 0z',
  },
  {
    to: '/admin/categories',
    label: '分类与模块',
    icon: 'M4 6h16M4 12h16M4 18h7',
  },
  {
    to: '/admin/questions',
    label: '题库管理',
    icon: 'M9 5H7a2 2 0 00-2 2v12a2 2 0 002 2h10a2 2 0 002-2V7a2 2 0 00-2-2h-2M9 5a2 2 0 002 2h2a2 2 0 002-2M9 5a2 2 0 012-2h2a2 2 0 012 2m-3 7h3m-3 4h3m-6-4h.01M9 16h.01',
  },
  {
    to: '/admin/ai-models',
    label: 'AI 模型管理',
    icon: 'M9.75 17L9 20l-1 1h8l-1-1-.75-3M3 13h18M5 17h14a2 2 0 002-2V5a2 2 0 00-2-2H5a2 2 0 00-2 2v10a2 2 0 002 2z',
  },
]

/** 把子路由归并到顶层模块，用于高亮 */
export function resolveAdminActiveGroup(path: string) {
  if (path.startsWith('/admin/questions')) return '/admin/questions'
  if (path.startsWith('/admin/categories')) return '/admin/categories'
  return path
}
