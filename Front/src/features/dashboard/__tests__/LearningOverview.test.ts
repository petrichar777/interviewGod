import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import LearningOverview from '@/features/dashboard/LearningOverview.vue'
import type { DashboardModuleProgress, DashboardSummary, DashboardToday } from '@/api/modules/dashboard'

const RouterLinkStub = {
  props: ['to'],
  template: '<a :href="typeof to === \'string\' ? to : \'\'"><slot /></a>',
}

function buildModules(count: number): DashboardModuleProgress[] {
  return Array.from({ length: count }, (_, index) => {
    const backend = index % 3 !== 0
    return {
      moduleId: index + 1,
      moduleName: index === 0 || index === 1 ? 'Spring 专项' : `模块 ${index + 1}`,
      categoryName: index === 1 ? 'Spring 生态' : backend ? 'Java 生态' : '前端框架',
      directionCode: backend ? 'backend' : 'frontend',
      directionName: backend ? '后端' : '前端',
      availableCount: 20,
      doneCount: index === 0 || index === 1 ? 6 : 0,
      progressPercent: index === 0 || index === 1 ? 30 : 0,
      ctaType: index === 0 || index === 1 ? 'CONTINUE' : 'START',
    }
  })
}

function mountOverview(moduleCount = 46) {
  const modules = buildModules(moduleCount)
  const summary = {
    doneQuestionCount: 36,
    totalPracticeCount: 52,
    correctRate: 0.78,
    interviewCount: 30,
    totalPracticeTimeMinutes: 214,
    continuousCheckinDays: 4,
    remainingDailyInterviews: 6,
    interviewQuotaAvailable: true,
    maxDailyInterviews: 6,
  } as DashboardSummary
  const today = {
    week: {
      startDate: '2026-12-21',
      endDate: '2026-12-28',
      practiceCount: 18,
      doneQuestionCount: 12,
      correctRate: 0.8,
      practiceTimeMinutes: 46,
      activeDays: 2,
    },
    goal: { weeklyQuestionGoal: 30, doneQuestionCount: 12, progressPercent: 40, achieved: false },
    weakPoints: [],
    tasks: [],
    moduleProgress: modules,
    recentLearning: { moduleId: 5, moduleName: '模块 5', questionId: 101, doneCount: 6, availableCount: 20 },
  } as DashboardToday
  return mount(LearningOverview, {
    props: {
      summary,
      summaryLoading: false,
      summaryError: '',
      today,
      todayLoading: false,
      todayError: '',
      resumeRemaining: 3,
      resumeQuotaFailed: false,
      heatmap: { month: '2026-12', checkedDays: [1, 2], continuousDays: 4 },
      heatmapLoading: false,
      heatmapError: false,
      monthKey: '2026-12',
      monthLabel: '2026 年 12 月',
      canGoNextMonth: false,
      heatmapCells: [],
      monthCheckedCount: 2,
      weekGoal: today.goal,
      weekLoading: false,
      weekLoadError: false,
      goalLoadError: false,
      goalSaving: false,
      goalError: '',
    },
    global: { stubs: { RouterLink: RouterLinkStub } },
  })
}

function moduleCards(wrapper: ReturnType<typeof mount>) {
  return wrapper.findAll('a[href^="/app/practice/"]')
}

describe('LearningOverview · 模块进度信息收敛', () => {
  it('即使有 46/100 个模块，默认也只展示 6 个（最近学习优先），并可展开全部', async () => {
    const wrapper = mountOverview(100)
    expect(moduleCards(wrapper)).toHaveLength(6)
    expect(moduleCards(wrapper)[0]!.text()).toContain('模块 5')
    expect(moduleCards(wrapper)[0]!.text()).toContain('后端 · Java 生态')
    expect(wrapper.text()).toContain('已显示 6 / 100 个模块')

    const expand = wrapper.findAll('button').find((button) => button.text().includes('查看全部模块（100）'))!
    await expand.trigger('click')
    expect(moduleCards(wrapper)).toHaveLength(100)
    expect(wrapper.text()).toContain('收起，仅看 6 个')
    wrapper.unmount()
  })

  it('按学习方向筛选只保留当前方向模块，默认仍需展开；同名模块展示所属分类', async () => {
    const wrapper = mountOverview(46)
    const frontend = wrapper.get('[data-direction="frontend"]')
    await frontend.trigger('click')
    const cards = moduleCards(wrapper)
    expect(cards).toHaveLength(6)
    expect(cards.every((card) => card.text().includes('前端 · 前端框架'))).toBe(true)
    expect(wrapper.text()).toContain('已显示 6 / 16 个模块')

    await wrapper.findAll('button').find((button) => button.text().includes('全部'))!.trigger('click')
    await wrapper.findAll('button').find((button) => button.text().includes('查看全部模块'))!.trigger('click')
    const springCards = moduleCards(wrapper).filter((card) => card.text().includes('Spring 专项'))
    expect(springCards).toHaveLength(2)
    expect(springCards.some((card) => card.text().includes('前端 · 前端框架'))).toBe(true)
    expect(springCards.some((card) => card.text().includes('后端 · Spring 生态'))).toBe(true)
    wrapper.unmount()
  })

  it('今日剩余与累计完成分开表述', () => {
    const wrapper = mountOverview(6)
    expect(wrapper.text()).toContain('今日面试剩余')
    expect(wrapper.text()).toContain('6 / 6 次')
    expect(wrapper.text()).toContain('累计完成 30 场')
    expect(wrapper.text()).not.toContain('已完成 30 场')
    wrapper.unmount()
  })
})
