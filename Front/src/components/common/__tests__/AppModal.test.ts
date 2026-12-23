import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import AppModal from '../AppModal.vue'

const wrappers: ReturnType<typeof mount>[] = []
beforeEach(() => Object.defineProperty(HTMLElement.prototype, 'offsetParent', { configurable: true, get: () => document.body }))
afterEach(() => { wrappers.forEach((wrapper) => wrapper.unmount()); wrappers.length = 0; vi.restoreAllMocks(); document.body.innerHTML = ''; document.body.style.overflow = ''; document.documentElement.style.overflow = ''; document.body.style.paddingRight = ''; document.documentElement.style.paddingRight = '' })
function create(close: () => void) {
  const wrapper = mount(AppModal, { props: { open: true, onClose: close }, slots: { default: '<button>首项</button><button>末项</button>' }, attachTo: document.body })
  wrappers.push(wrapper)
  return wrapper
}

describe('共享弹窗键盘与滚动状态', () => {
  it('打开时锁定背景，Tab在弹窗中循环，关闭后恢复', async () => {
    const wrapper = create(vi.fn())
    await nextTick()
    expect(document.body.style.overflow).toBe('hidden')
    const buttons = document.querySelectorAll('[role="dialog"] button')
    ;(buttons[1] as HTMLButtonElement).focus()
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true }))
    expect(document.activeElement).toBe(buttons[0])
    await wrapper.setProps({ open: false })
    expect(document.body.style.overflow).toBe('')
  })

  it('叠加弹窗时ESC只关闭最上层，内层关闭不会解开外层滚动锁', async () => {
    const outerClose = vi.fn(), innerClose = vi.fn()
    create(outerClose)
    const inner = create(innerClose)
    await nextTick()
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }))
    expect(innerClose).toHaveBeenCalledOnce()
    expect(outerClose).not.toHaveBeenCalled()
    await inner.setProps({ open: false })
    expect(document.body.style.overflow).toBe('hidden')
  })

  it('只锁 body 滚动（不锁 html，避免破坏 sticky 侧栏），并让 #app 背景 inert；关闭后恢复', async () => {
    const app = document.createElement('div')
    app.id = 'app'
    app.innerHTML = '<button id="background-action">背景按钮</button>'
    document.body.appendChild(app)
    const wrapper = create(vi.fn())
    await nextTick()
    expect(document.documentElement.style.overflow).toBe('')
    expect(document.body.style.overflow).toBe('hidden')
    expect(app.hasAttribute('inert')).toBe(true)
    await wrapper.setProps({ open: false })
    expect(document.documentElement.style.overflow).toBe('')
    expect(document.body.style.overflow).toBe('')
    expect(app.hasAttribute('inert')).toBe(false)
  })

  it('遮罩固定覆盖视口并隐藏于读屏，面板采用可滚动布局类', async () => {
    const wrapper = create(vi.fn())
    await nextTick()
    const dialog = document.querySelector('[role="dialog"]') as HTMLElement
    const overlay = dialog.previousElementSibling as HTMLElement
    expect(overlay.getAttribute('aria-hidden')).toBe('true')
    expect(overlay.className).toContain('fixed')
    expect(overlay.className).toContain('inset-0')
    expect(dialog.parentElement?.className).toContain('overflow-y-auto')
    expect(dialog.parentElement?.className).toContain('overscroll-contain')
    expect(dialog.className).toContain('my-auto')
    await wrapper.setProps({ align: 'sheet', open: true })
    expect(dialog.className).toContain('max-sm:mt-auto')
    expect(dialog.className).toContain('sm:my-auto')
  })
})
