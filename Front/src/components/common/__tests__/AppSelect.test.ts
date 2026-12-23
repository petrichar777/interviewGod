import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mount, type VueWrapper } from '@vue/test-utils'
import { nextTick } from 'vue'
import AppSelect from '../AppSelect.vue'
import AppModal from '../AppModal.vue'

const wrappers: VueWrapper[] = []

const options = [
  { label: '实习', value: 'INTERN' },
  { label: '初级', value: 'JUNIOR' },
  { label: '中级', value: 'MID' },
  { label: '高级', value: 'SENIOR' },
  { label: '专家', value: 'EXPERT' },
]

function mountSelect(props: Record<string, unknown> = {}) {
  const wrapper = mount(AppSelect, {
    props: { modelValue: 'MID', options, ...props },
    attachTo: document.body,
  })
  wrappers.push(wrapper)
  vi.spyOn(wrapper.get('button[role="combobox"]').element as HTMLElement, 'getBoundingClientRect').mockReturnValue(
    rect(200, 240),
  )
  return wrapper
}

function rect(top: number, bottom: number, left = 100, width = 240): DOMRect {
  return {
    x: left,
    y: top,
    top,
    bottom,
    left,
    right: left + width,
    width,
    height: bottom - top,
    toJSON: () => ({}),
  } as DOMRect
}

beforeEach(() => {
  Object.defineProperty(window, 'innerHeight', { configurable: true, value: 800 })
  Object.defineProperty(window, 'innerWidth', { configurable: true, value: 1440 })
})

afterEach(() => {
  wrappers.forEach((wrapper) => wrapper.unmount())
  wrappers.length = 0
  document.body.innerHTML = ''
  vi.restoreAllMocks()
})

describe('AppSelect · 浮层定位与键盘交互', () => {
  it('菜单 Teleport 到 body，不被父级 overflow-hidden 裁切；id 绑定到触发按钮', async () => {
    const wrapper = mount(AppSelect, {
      props: { modelValue: 'MID', options },
      attrs: { id: 'setup-level' },
      attachTo: document.body,
    })
    wrappers.push(wrapper)
    const trigger = wrapper.get('button[role="combobox"]')
    expect(trigger.attributes('id')).toBe('setup-level')
    expect(document.getElementById('setup-level')).toBe(trigger.element)
    vi.spyOn(trigger.element as HTMLElement, 'getBoundingClientRect').mockReturnValue(rect(200, 240))

    await trigger.trigger('click')
    await nextTick()
    const listbox = document.querySelector('[role="listbox"]') as HTMLElement
    expect(listbox).toBeTruthy()
    // 不在组件根节点内部，而是直接挂在 body 下
    expect(wrapper.element.contains(listbox)).toBe(false)
    expect(document.body.contains(listbox)).toBe(true)
    expect(listbox.parentElement).not.toBe(wrapper.element)
    expect(listbox.style.position).toBe('fixed')
    expect(listbox.querySelectorAll('[role="option"]')).toHaveLength(5)
  })

  it('支持方向键、Home/End、Enter 选择与 Esc 关闭', async () => {
    const wrapper = mountSelect()
    const trigger = wrapper.get('button[role="combobox"]')
    await trigger.trigger('keydown', { key: 'ArrowDown' })
    await nextTick()
    expect(trigger.attributes('aria-expanded')).toBe('true')
    expect(trigger.attributes('aria-activedescendant')).toContain('-opt-2')

    await trigger.trigger('keydown', { key: 'ArrowDown' })
    expect(trigger.attributes('aria-activedescendant')).toContain('-opt-3')
    await trigger.trigger('keydown', { key: 'End' })
    expect(trigger.attributes('aria-activedescendant')).toContain('-opt-4')
    await trigger.trigger('keydown', { key: 'Home' })
    expect(trigger.attributes('aria-activedescendant')).toContain('-opt-0')
    await trigger.trigger('keydown', { key: 'ArrowUp' })
    expect(trigger.attributes('aria-activedescendant')).toContain('-opt-4')

    await trigger.trigger('keydown', { key: 'Enter' })
    expect(wrapper.emitted('update:modelValue')?.[0]).toEqual(['EXPERT'])
    expect(wrapper.emitted('change')?.[0]).toEqual(['EXPERT'])
    expect(trigger.attributes('aria-expanded')).toBe('false')

    await trigger.trigger('keydown', { key: 'ArrowDown' })
    await nextTick()
    const esc = new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true })
    trigger.element.dispatchEvent(esc)
    await nextTick()
    expect(esc.defaultPrevented).toBe(true)
    expect(trigger.attributes('aria-expanded')).toBe('false')
  })

  it('点击外部关闭；点击选项选择后关闭', async () => {
    const wrapper = mountSelect()
    const trigger = wrapper.get('button[role="combobox"]')
    await trigger.trigger('click')
    await nextTick()
    const option = document.querySelectorAll<HTMLButtonElement>('[role="option"]')[0]
    option.click()
    await nextTick()
    expect(wrapper.emitted('update:modelValue')?.[0]).toEqual(['INTERN'])
    expect(trigger.attributes('aria-expanded')).toBe('false')

    await trigger.trigger('click')
    await nextTick()
    document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }))
    await nextTick()
    expect(trigger.attributes('aria-expanded')).toBe('false')
  })

  it('底部空间不足时向上展开并限制菜单高度', async () => {
    const wrapper = mountSelect()
    const trigger = wrapper.get('button[role="combobox"]')
    const triggerEl = trigger.element as HTMLElement
    vi.mocked(triggerEl.getBoundingClientRect).mockReturnValue(rect(700, 740))
    await trigger.trigger('click')
    await nextTick()
    const listbox = document.querySelector('[role="listbox"]') as HTMLElement
    expect(listbox.style.top).toBe('')
    expect(listbox.style.bottom).toBe('108px')
    expect((listbox.firstElementChild as HTMLElement).style.maxHeight).toBe('288px')

    // 上方空间不足时仍从下方展开
    vi.mocked(triggerEl.getBoundingClientRect).mockReturnValue(rect(100, 140))
    window.dispatchEvent(new Event('resize'))
    await nextTick()
    expect(listbox.style.top).toBe('148px')
    expect(listbox.style.bottom).toBe('')
  })

  it('禁用状态不展开菜单', async () => {
    const wrapper = mountSelect({ disabled: true })
    const trigger = wrapper.get('button[role="combobox"]')
    await trigger.trigger('click')
    await nextTick()
    expect(document.querySelector('[role="listbox"]')).toBeNull()
  })

  it('在 AppModal 弹窗内使用时：ESC 先关下拉再关弹窗，焦点与层级不受影响', async () => {
    const onClose = vi.fn()
    const Host = {
      components: { AppModal, AppSelect },
      setup: () => ({ onClose, options }),
      template: '<AppModal :open="true" aria-label="测试弹窗" @close="onClose"><AppSelect :model-value="\'MID\'" :options="options" /></AppModal>',
    }
    const wrapper = mount(Host, { attachTo: document.body })
    wrappers.push(wrapper)
    await nextTick()
    const trigger = document.querySelector('[role="combobox"]') as HTMLButtonElement
    vi.spyOn(trigger, 'getBoundingClientRect').mockReturnValue(rect(200, 240))
    trigger.click()
    await nextTick()
    const listbox = document.querySelector('[role="listbox"]') as HTMLElement
    expect(listbox).toBeTruthy()
    expect(listbox.style.zIndex).toBe('10050')
    expect(document.querySelector('[role="dialog"]')).toBeTruthy()

    const esc1 = new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true })
    trigger.dispatchEvent(esc1)
    await nextTick()
    expect(esc1.defaultPrevented).toBe(true)
    expect(trigger.getAttribute('aria-expanded')).toBe('false')
    expect(onClose).not.toHaveBeenCalled()

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }))
    expect(onClose).toHaveBeenCalledTimes(1)
  })
})
