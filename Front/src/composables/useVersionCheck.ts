import { onMounted, onUnmounted, ref } from 'vue'

/**
 * 前端版本检测（U-01 / U-04）。
 *
 * 历史问题：`/version.json` 从未被生成过，请求恒定 404，
 * 于是「检测到新版本」横幅永远不可达，同时每个标签页每 3 分钟发一次必然失败的请求。
 * 现在由 `vite.config.ts` 的 `emitVersionJson` 插件在 build 时产出该文件（dev 下中间件直出），
 * 并且横幅支持关闭 —— 关闭即记住当前版本，不会反复弹。
 */
const POLL_INTERVAL = 3 * 60 * 1000
const STORAGE_KEY = 'im:app_version'

export function useVersionCheck() {
  const hasUpdate = ref(false)
  const newVersion = ref('')
  let timer: ReturnType<typeof setInterval> | null = null

  function readCached(): string | null {
    try {
      return localStorage.getItem(STORAGE_KEY)
    } catch {
      return null
    }
  }

  function writeCached(version: string) {
    try {
      localStorage.setItem(STORAGE_KEY, version)
    } catch {
      // 存储不可用时只是下次仍会提示，不影响功能
    }
  }

  async function check() {
    // 后台标签页不做无谓轮询
    if (typeof document !== 'undefined' && document.visibilityState === 'hidden') return
    try {
      const res = await fetch(`/version.json?t=${Date.now()}`, { cache: 'no-store' })
      if (!res.ok) return
      const data = (await res.json()) as { version?: string }
      if (!data.version) return

      const cached = readCached()
      if (!cached) {
        writeCached(data.version)
        return
      }
      if (cached !== data.version) {
        hasUpdate.value = true
        newVersion.value = data.version
      }
    } catch {
      // 开发环境或网络异常时静默忽略
    }
  }

  /** 刷新页面拿到新版本 */
  function applyUpdate() {
    writeCached(newVersion.value)
    window.location.reload()
  }

  /** 用户选择「本次不刷新」：记住新版本号，横幅不再出现（U-04 复位路径） */
  function dismiss() {
    if (newVersion.value) {
      writeCached(newVersion.value)
    }
    hasUpdate.value = false
  }

  onMounted(() => {
    void check()
    timer = setInterval(() => {
      void check()
    }, POLL_INTERVAL)
  })

  onUnmounted(() => {
    if (timer) {
      clearInterval(timer)
      timer = null
    }
  })

  return { hasUpdate, newVersion, applyUpdate, dismiss }
}
