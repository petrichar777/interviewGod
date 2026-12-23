import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import RecentActivityCard from '../RecentActivityCard.vue'

const RouterLinkStub = {
  props: ['to'],
  template: '<a :href="typeof to === \'string\' ? to : \'#\'"><slot /></a>',
}

function baseProps(overrides: Record<string, unknown> = {}) {
  return {
    report: null,
    recentLearning: null,
    weakPoints: [],
    loading: false,
    error: '',
    hasReminder: false,
    ...overrides,
  }
}

function mountCard(props = baseProps()) {
  return mount(RecentActivityCard, {
    props,
    global: { stubs: { RouterLink: RouterLinkStub } },
  })
}

function linkByText(wrapper: ReturnType<typeof mountCard>, text: string) {
  return wrapper.findAll('a').find((item) => item.text().includes(text))
}

describe('RecentActivityCard（F01 入口语义）', () => {
  it('入口名称与跳转目标一致：面试记录直达 /app/reports，学习概览直达 overview', () => {
    const wrapper = mountCard(
      baseProps({
        report: { sessionId: 88, title: 'Java 后端模拟面试', finishedAt: '2026-12-17 22:10:00', totalScore: 82 },
        recentLearning: { moduleId: 2, moduleName: 'Java 集合框架', doneCount: 25, availableCount: 60 },
        weakPoints: [
          { pointId: 101, pointName: '集合框架', sampleCount: 7, wrongCount: 4, correctRate: 0.42, availableCount: 6, reason: '近 30 天 7 道题中错 4 道' },
        ],
      }),
    )

    expect(wrapper.text()).not.toContain('全部记录')
    expect(linkByText(wrapper, '面试记录')?.attributes('href')).toBe('/app/reports')
    expect(linkByText(wrapper, '学习概览')?.attributes('href')).toBe('/app/dashboard?view=overview')
    expect(linkByText(wrapper, '查看报告')?.attributes('href')).toBe('/app/reports?sessionId=88')
    expect(linkByText(wrapper, '查看薄弱知识点')?.attributes('href')).toBe('/app/dashboard?view=overview')
    expect(wrapper.text()).toContain('Java 后端模拟面试')
    wrapper.unmount()
  })

  it('加载中仍保留面试记录入口', () => {
    const wrapper = mountCard(baseProps({ loading: true }))
    expect(linkByText(wrapper, '面试记录')?.attributes('href')).toBe('/app/reports')
    expect(linkByText(wrapper, '学习概览')?.attributes('href')).toBe('/app/dashboard?view=overview')
    wrapper.unmount()
  })

  it('读取失败时仍可直接进入面试记录，且可重试', async () => {
    const wrapper = mountCard(baseProps({ error: '今日看板加载失败' }))
    expect(wrapper.text()).toContain('最近活动加载失败')
    expect(linkByText(wrapper, '面试记录')?.attributes('href')).toBe('/app/reports')
    expect(linkByText(wrapper, '查看面试记录')?.attributes('href')).toBe('/app/reports')
    const retry = wrapper.findAll('button').find((item) => item.text().includes('重试'))!
    await retry.trigger('click')
    expect(wrapper.emitted('retry')).toHaveLength(1)
    wrapper.unmount()
  })

  it('空数据时给出面试记录与题库入口，不显示虚假指标', () => {
    const wrapper = mountCard(baseProps())
    expect(wrapper.text()).toContain('还没有学习或面试记录')
    expect(linkByText(wrapper, '查看面试记录')?.attributes('href')).toBe('/app/reports')
    expect(linkByText(wrapper, '去题库练习')?.attributes('href')).toBe('/app/practice')
    expect(wrapper.text()).not.toContain('正确率')
    wrapper.unmount()
  })
})
