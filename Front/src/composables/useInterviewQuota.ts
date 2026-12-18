import { getCurrentInstance, ref, watch } from 'vue'
import { getDashboardSummary } from '@/api/modules/dashboard'
import { useAuthStore } from '@/stores/auth'

const remaining = ref<number | null>(null)
const failed = ref(false)
let request: Promise<void> | null = null
let requestIdentity = ''
let cacheIdentity = ''
let refreshedAt = 0

function identityOf(auth: ReturnType<typeof useAuthStore>) {
  return `${auth.userProfile?.id ?? ''}:${auth.token ?? ''}`
}

function resetQuotaCache(nextIdentity: string) {
  cacheIdentity = nextIdentity
  request = null
  requestIdentity = ''
  refreshedAt = 0
  remaining.value = null
  failed.value = false
}

export function useInterviewQuota() {
  const auth = useAuthStore()

  function ensureIdentity() {
    const identity = identityOf(auth)
    if (identity !== cacheIdentity) {
      resetQuotaCache(identity)
    }
    return identity
  }

  if (getCurrentInstance()) {
    watch(
      () => [auth.token, auth.userProfile?.id],
      () => {
        ensureIdentity()
      },
    )
  }

  async function refresh(force = false) {
    const identity = ensureIdentity()
    if (request && requestIdentity === identity) return request
    if (!force && Date.now() - refreshedAt < 15000 && remaining.value !== null) return
    const currentRequest: Promise<void> = getDashboardSummary().then((data) => {
      // 切号/退出后迟到的响应不得回写到新账号
      if (cacheIdentity !== identity) return
      const unavailable =
        data.interviewQuotaAvailable === false || data.remainingDailyInterviews == null
      remaining.value = unavailable ? null : data.remainingDailyInterviews
      failed.value = unavailable
      refreshedAt = unavailable ? 0 : Date.now()
    }).catch(() => {
      if (cacheIdentity !== identity) return
      remaining.value = null
      failed.value = true
    }).finally(() => {
      if (request === currentRequest) {
        request = null
        requestIdentity = ''
      }
    })
    request = currentRequest
    requestIdentity = identity
    return currentRequest
  }
  return { remaining, failed, refresh }
}
