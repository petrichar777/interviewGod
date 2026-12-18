import { mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { useAnswerTimer } from '@/composables/useAnswerTimer'

/**
 * T-09 / EX-16：切到后台不计时，恢复后继续累加。
 * happy-dom 的 visibilityState 可写，用它模拟标签页切换。
 */
describe('useAnswerTimer', () => {
  let holder: { timer: ReturnType<typeof useAnswerTimer> } | null = null

  beforeEach(() => {
    vi.useFakeTimers()
    Object.defineProperty(document, 'visibilityState', { configurable: true, value: 'visible' })
  })

  afterEach(() => {
    holder = null
    vi.useRealTimers()
    Object.defineProperty(document, 'visibilityState', { configurable: true, value: 'visible' })
  })

  function mountTimer() {
    const Comp = defineComponent({
      setup() {
        const timer = useAnswerTimer()
        holder = { timer }
        return () => h('div')
      },
    })
    mount(Comp)
    return holder!.timer
  }

  it('可见时按秒累加，stop 返回毫秒', () => {
    const timer = mountTimer()
    timer.start()
    vi.advanceTimersByTime(5000)
    const elapsed = timer.stop()
    expect(elapsed).toBeGreaterThanOrEqual(4000)
    expect(elapsed).toBeLessThan(7000)
    expect(timer.elapsedText.value).toMatch(/^00:0[45]$/)
  })

  it('切到后台的时间不计入作答时长', () => {
    const timer = mountTimer()
    timer.start()
    vi.advanceTimersByTime(3000)

    Object.defineProperty(document, 'visibilityState', { configurable: true, value: 'hidden' })
    document.dispatchEvent(new Event('visibilitychange'))
    vi.advanceTimersByTime(120000) // 后台待了 2 分钟

    Object.defineProperty(document, 'visibilityState', { configurable: true, value: 'visible' })
    document.dispatchEvent(new Event('visibilitychange'))
    vi.advanceTimersByTime(2000)

    const elapsed = timer.stop()
    expect(elapsed).toBeLessThan(10000)
  })

  it('start 会重置上一次的计时，reset 清零', () => {
    const timer = mountTimer()
    timer.start()
    vi.advanceTimersByTime(4000)
    timer.stop()

    timer.start()
    vi.advanceTimersByTime(1000)
    const elapsed = timer.stop()
    expect(elapsed).toBeLessThan(3000)

    timer.reset()
    expect(timer.elapsedMs.value).toBe(0)
    expect(timer.running.value).toBe(false)
  })
})
