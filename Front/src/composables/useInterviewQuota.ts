import { ref } from 'vue'
import { getDashboardSummary } from '@/api/modules/dashboard'

const remaining = ref<number | null>(null)
const failed = ref(false)
let request: Promise<void> | null = null
let refreshedAt = 0

export function useInterviewQuota() {
  async function refresh(force = false) {
    if (request) return request
    if (!force && Date.now() - refreshedAt < 15000 && remaining.value !== null) return
    request = getDashboardSummary().then((data) => {
      remaining.value = data.remainingDailyInterviews
      failed.value = false
      refreshedAt = Date.now()
    }).catch(() => { remaining.value = null; failed.value = true }).finally(() => { request = null })
    return request
  }
  return { remaining, failed, refresh }
}
