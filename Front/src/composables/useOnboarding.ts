import { ref } from 'vue'

/**
 * 新用户引导状态（P-03 / F-01）。
 *
 * 原先在 setup 体内裸读 `localStorage`：隐私模式或存储被禁用时会直接抛异常，
 * 导致整个首页 setup 失败。这里统一包 try/catch，并给 key 加命名空间前缀。
 */
const STORAGE_KEY = 'im:onboarding_completed'
/** 旧版 key，保留读写兼容，避免已引导过的用户再看一次 */
const LEGACY_KEY = 'onboarding_completed'

function safeGet(key: string): string | null {
  try {
    return window.localStorage.getItem(key)
  } catch {
    return null
  }
}

function safeSet(key: string, value: string) {
  try {
    window.localStorage.setItem(key, value)
  } catch {
    // 存储不可用（隐私模式 / 配额满）时静默忽略，不影响页面
  }
}

export function isOnboardingCompleted(): boolean {
  return safeGet(STORAGE_KEY) === 'true' || safeGet(LEGACY_KEY) === 'true'
}

export function markOnboardingCompleted() {
  safeSet(STORAGE_KEY, 'true')
  safeSet(LEGACY_KEY, 'true')
}

export function useOnboarding() {
  const shouldShow = ref(!isOnboardingCompleted())

  function complete() {
    markOnboardingCompleted()
    shouldShow.value = false
  }

  return { shouldShow, complete }
}
