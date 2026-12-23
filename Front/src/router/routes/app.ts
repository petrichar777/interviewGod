import type { RouteRecordRaw } from 'vue-router'
import AppLayout from '@/layouts/AppLayout.vue'

/**
 * 用户端路由。UIX-01 仅补充 `meta.layout`（workspace / studio / focus），
 * 路径、name、鉴权与 query 合同保持不变；新增路由需由 A 在此登记。
 */
export const appRoutes: RouteRecordRaw[] = [
  {
    path: '/app',
    component: AppLayout,
    meta: { requiresAuth: true },
    children: [
      {
        path: '',
        redirect: '/app/dashboard',
      },
      {
        path: 'dashboard',
        name: 'app-dashboard',
        component: () => import('@/pages/app/DashboardPage.vue'),
        meta: { title: '首页', layout: 'workspace' },
      },
      {
        path: 'practice',
        name: 'app-practice',
        component: () => import('@/pages/app/PracticeListPage.vue'),
        meta: { title: '题库练习', layout: 'workspace' },
      },
      {
        path: 'practice/:moduleId',
        name: 'app-practice-detail',
        component: () => import('@/pages/app/PracticeDetailPage.vue'),
        meta: { title: '题目详情', layout: 'focus' },
      },
      {
        path: 'mistakes',
        name: 'app-mistakes',
        component: () => import('@/pages/app/MistakeBookPage.vue'),
        meta: { title: '错题本', layout: 'workspace' },
      },
      {
        path: 'interview/setup',
        name: 'app-interview-setup',
        component: () => import('@/pages/app/InterviewSetupPage.vue'),
        meta: { title: 'AI 模拟面试', layout: 'workspace' },
      },
      {
        path: 'interview/:sessionId/precheck',
        name: 'app-interview-precheck',
        component: () => import('@/pages/app/InterviewPrecheckPage.vue'),
        meta: { title: '资料预检', layout: 'workspace' },
      },
      {
        path: 'interview/:sessionId',
        name: 'app-interview-chat',
        component: () => import('@/pages/app/InterviewChatPage.vue'),
        meta: { title: '面试对话', layout: 'focus' },
      },
      {
        path: 'reports',
        name: 'app-reports',
        component: () => import('@/pages/app/InterviewReportPage.vue'),
        meta: { title: '面试记录', layout: 'studio' },
      },
      {
        path: 'resume-optimizer',
        name: 'app-resume-optimizer',
        component: () => import('@/pages/app/ResumeOptimizerPage.vue'),
        meta: { title: '简历优化', layout: 'studio' },
      },
    ],
  },
]
