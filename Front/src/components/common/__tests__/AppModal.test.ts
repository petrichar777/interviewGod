import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import AppModal from '../AppModal.vue'

const wrappers: ReturnType<typeof mount>[] = []
beforeEach(() => Object.defineProperty(HTMLElement.prototype, 'offsetParent', { configurable: true, get: () => document.body }))
afterEach(() => { wrappers.forEach((wrapper) => wrapper.unmount()); wrappers.length = 0; vi.restoreAllMocks(); document.body.innerHTML = ''; document.body.style.overflow = '' })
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
})
