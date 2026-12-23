/**
 * body 滚动锁（X-06）。
 *
 * 弹窗可能叠多层（报告页 → 回放），用模块级计数器统一管理，
 * 避免内层关闭时把外层的滚动锁一起解掉。
 *
 * 只锁 body 的 overflow，由浏览器传播到视口，不把 html 变成滚动容器：
 * 否则 `position: sticky`（用户端侧栏、移动顶栏）会相对 html 定位，
 * 页面已滚动时打开弹窗会让侧栏整体上移 scrollY 像素。
 */
let lockCount = 0
let savedOverflow = ''
let savedPadding = ''

export function lockBodyScroll() {
  if (typeof document === 'undefined') return
  if (lockCount === 0) {
    const root = document.documentElement
    savedOverflow = document.body.style.overflow
    savedPadding = document.body.style.paddingRight
    const scrollbar = window.innerWidth - root.clientWidth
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
