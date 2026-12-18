import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import WeeklyGoalCard from './WeeklyGoalCard.vue'
import type { DashboardWeekStats } from '@/api/modules/dashboard'

const week: DashboardWeekStats = {
  startDate: '2026-12-14', endDate: '2026-12-21', practiceCount: 0,
  doneQuestionCount: 0, correctRate: 0, practiceTimeMinutes: 0, activeDays: 0,
}
const base = { week: null, goal: null, loading: false, loadError: false, goalLoadError: false, saving: false, error: '' }

describe('WeeklyGoalCard data states', () => {
  it('distinguishes an empty week from a zero correct rate', async () => {
    const wrapper = mount(WeeklyGoalCard, { props: { ...base, week } })
    expect(wrapper.text()).toContain('暂无')
    await wrapper.setProps({ week: { ...week, practiceCount: 1 } })
    expect(wrapper.text()).toContain('0%')
  })

  it('shows an actionable error instead of empty or zero data', async () => {
    const wrapper = mount(WeeklyGoalCard, { props: { ...base, loadError: true, goalLoadError: true } })
    expect(wrapper.text()).toContain('本周数据加载失败')
    expect(wrapper.text()).not.toContain('暂无')
    expect(wrapper.text()).not.toContain('本周练习')
    await wrapper.find('button').trigger('click')
    expect(wrapper.emitted('retry')).toHaveLength(1)
    await wrapper.setProps({ week: { ...week, practiceCount: 1 }, loadError: false })
    expect(wrapper.text()).toContain('0%')
    expect(wrapper.text()).toContain('周目标加载失败')
  })

  it('shows loading rather than an empty week', () => {
    const wrapper = mount(WeeklyGoalCard, { props: { ...base, loading: true } })
    expect(wrapper.text()).toContain('正在加载本周数据')
    expect(wrapper.text()).not.toContain('暂无')
  })
})
