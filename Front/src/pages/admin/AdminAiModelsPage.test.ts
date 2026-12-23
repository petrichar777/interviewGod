import { describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import AdminAiModelsPage from './AdminAiModelsPage.vue'

vi.mock('@/api/modules/aiModels', () => ({
  listAiProviders: vi.fn(async () => []),
  listAiBindings: vi.fn(async () => []),
}))

vi.mock('@/utils/toast', () => ({
  showActionSuccessToast: vi.fn(),
  showErrorToast: vi.fn(),
  showSuccessToast: vi.fn(),
  showWarningToast: vi.fn(),
}))

const stubs = {
  AiBindingsTab: { template: '<div data-test="tab-bindings" />' },
  AiChannelsTab: { template: '<div data-test="tab-channels" />' },
  AiCatalogTab: { template: '<div data-test="tab-catalog" />' },
  AiAuditTab: { template: '<div data-test="tab-audit" />' },
  AiChannelDrawer: { template: '<div />' },
  AiBindingDrawer: { template: '<div />' },
}

async function mountPage(initial: string) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/admin/ai-models', name: 'admin-ai-models', component: AdminAiModelsPage },
      { path: '/:pathMatch(.*)*', component: { template: '<div />' } },
    ],
  })
  await router.push(initial)
  await router.isReady()
  const wrapper = mount(AdminAiModelsPage, {
    global: { plugins: [router], stubs },
  })
  await flushPromises()
  return { wrapper, router }
}

/**
 * B-01 / B-03：默认业务配置、页签写入 query、支持深链接与浏览器前进后退。
 */
describe('AI 模型管理页面', () => {
  it('不带 query 时默认展示业务配置', async () => {
    const { wrapper } = await mountPage('/admin/ai-models')
    expect(wrapper.find('[data-test="tab-bindings"]').exists()).toBe(true)
    expect(wrapper.find('[role="tab"][aria-selected="true"]').text()).toBe('业务配置')
  })

  it('深链接直接进入指定页签', async () => {
    const { wrapper } = await mountPage('/admin/ai-models?tab=catalog')
    expect(wrapper.find('[data-test="tab-catalog"]').exists()).toBe(true)
    expect(wrapper.find('[role="tab"][aria-selected="true"]').text()).toBe('模型目录')
  })

  it('点击页签写回 query，地址变化时视图同步更新', async () => {
    const { wrapper, router } = await mountPage('/admin/ai-models')
    const channelsTab = wrapper
      .findAll('[role="tab"]')
      .find((item) => item.text() === '服务渠道')
    if (!channelsTab) throw new Error('找不到服务渠道页签')
    await channelsTab.trigger('click')
    await flushPromises()

    expect(router.currentRoute.value.query.tab).toBe('channels')
    expect(wrapper.find('[data-test="tab-channels"]').exists()).toBe(true)

    await router.push({ query: { tab: 'audit' } })
    await flushPromises()
    expect(wrapper.find('[data-test="tab-audit"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="tab-channels"]').exists()).toBe(false)
  })
})
