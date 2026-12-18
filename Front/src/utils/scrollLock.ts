/**
 * body 滚动锁（X-06）。
 *
 * 弹窗可能叠多层（报告页 → 回放），用模块级计数器统一管理，
 * 避免内层关闭时把外层的滚动锁一起解掉。
 */
let lockCount = 0
let savedOverflow = ''
let savedPadding = ''

export function lockBodyScroll() {
  if (typeof document === 'undefined') return
  if (lockCount === 0) {
    savedOverflow = document.body.style.overflow
    savedPadding = document.body.style.paddingRight
    const scrollbar = window.innerWidth - document.documentElement.clientWidth
    document.body.style.overflow = 'hidden'
    if (scrollbar > 0) document.body.style.paddingRight = `${scrollbar}px`
  }
  lockCount += 1
}

export function unlockBodyScroll() {
  if (typeof document === 'undefined') return
  lockCount = Math.max(0, lockCount - 1)
  if (lockCount === 0) {
    document.body.style.overflow = savedOverflow
    document.body.style.paddingRight = savedPadding
  }
}
