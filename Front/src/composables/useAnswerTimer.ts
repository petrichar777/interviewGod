import { computed, onBeforeUnmount, ref } from 'vue'

/**
 * 单题作答计时（T-09 / FR-09）。
 *
 * <p>只在页面可见时累加：切标签页、锁屏不计时（EX-16），
 * 因此上报的 durationMs 小于等于墙钟时长。计时结果只用于展示节奏，不参与评分。</p>
 */
export function useAnswerTimer() {
  const elapsedMs = ref(0)
  const running = ref(false)
  let accumulated = 0
  let lastResumeAt = 0
  let ticker: ReturnType<typeof setInterval> | null = null

  const isVisible = () => typeof document === 'undefined' || document.visibilityState === 'visible'

  function flush() {
    if (!running.value || !isVisible()) {
      return
    }
    const now = Date.now()
    accumulated += Math.max(0, now - lastResumeAt)
    lastResumeAt = now
    elapsedMs.value = accumulated
  }

  function handleVisibilityChange() {
    if (!running.value) {
      return
    }
    if (isVisible()) {
      lastResumeAt = Date.now()
    } else {
      flush()
    }
  }

  function stopTicker() {
    if (ticker) {
      clearInterval(ticker)
      ticker = null
    }
  }

  function start() {
    // U-02：先 reset 摘掉可能残留的 visibilitychange 监听。
    // 原先 start() 每次都 addEventListener，而 stopTicker() 只清 interval 不摘监听，
    // 长面试里每来一轮新问题就多挂一个，一次 stop() 只能摘掉一个。
    reset()
    running.value = true
    lastResumeAt = Date.now()
    ticker = setInterval(flush, 1000)
    if (typeof document !== 'undefined') {
      document.addEventListener('visibilitychange', handleVisibilityChange)
    }
  }

  /** 停止计时并返回本题用时（毫秒） */
  function stop(): number {
    flush()
    running.value = false
    stopTicker()
    if (typeof document !== 'undefined') {
      document.removeEventListener('visibilitychange', handleVisibilityChange)
    }
    return Math.round(accumulated)
  }

  function reset() {
    stopTicker()
    if (typeof document !== 'undefined') {
      document.removeEventListener('visibilitychange', handleVisibilityChange)
    }
    running.value = false
    accumulated = 0
    elapsedMs.value = 0
  }

  const elapsedText = computed(() => {
    const totalSeconds = Math.floor(elapsedMs.value / 1000)
    const minutes = Math.floor(totalSeconds / 60)
    const seconds = totalSeconds % 60
    return `${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`
  })

  onBeforeUnmount(reset)

  return { elapsedMs, elapsedText, running, start, stop, reset }
}
