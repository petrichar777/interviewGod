import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

const requests = vi.hoisted(() => ({
  getDashboardSummary: vi.fn(),
}))

vi.mock('@/api/modules/dashboard', () => requests)

import { useInterviewQuota } from '@/composables/useInterviewQuota'
import { useAuthStore } from '@/stores/auth'

function setAccount(id: number, token: string) {
  const auth = useAuthStore()
  auth.token = token
  auth.userProfile = {
    id,
    username: `user-${id}`,
    email: `u${id}@example.com`,
    role: 'USER',
    status: 1,
    continuousCheckinDays: 0,
    doneQuestionCount: 0,
  }
}

describe('useInterviewQuota · 账号隔离（Q06）', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.resetAllMocks()
  })

  it('切号后清除旧缓存并按新身份重新请求', async () => {
    requests.getDashboardSummary
      .mockResolvedValueOnce({ interviewQuotaAvailable: true, remainingDailyInterviews: 4 })
      .mockResolvedValueOnce({ interviewQuotaAvailable: true, remainingDailyInterviews: 1 })
    setAccount(1, 'token-a')
    const quota = useInterviewQuota()

    await quota.refresh()
    expect(quota.remaining.value).toBe(4)

    setAccount(2, 'token-b')
    await quota.refresh()

    expect(requests.getDashboardSummary).toHaveBeenCalledTimes(2)
    expect(quota.remaining.value).toBe(1)
  })

  it('同号重新登录（token 变化）也会失效旧缓存', async () => {
    requests.getDashboardSummary
      .mockResolvedValueOnce({ interviewQuotaAvailable: true, remainingDailyInterviews: 3 })
      .mockResolvedValueOnce({ interviewQuotaAvailable: true, remainingDailyInterviews: 2 })
    setAccount(1, 'token-old')
    const quota = useInterviewQuota()
    await quota.refresh()

    setAccount(1, 'token-new')
    await quota.refresh()

    expect(requests.getDashboardSummary).toHaveBeenCalledTimes(2)
    expect(quota.remaining.value).toBe(2)
  })

  it('A 的迟到响应不会覆盖 B 的额度', async () => {
    let resolveA!: (value: unknown) => void
    requests.getDashboardSummary
      .mockImplementationOnce(() => new Promise((resolve) => { resolveA = resolve }))
      .mockResolvedValueOnce({ interviewQuotaAvailable: true, remainingDailyInterviews: 2 })
    setAccount(1, 'token-a')
    const quota = useInterviewQuota()
    const pendingA = quota.refresh()

    setAccount(2, 'token-b')
    await quota.refresh()
    expect(quota.remaining.value).toBe(2)

    resolveA({ interviewQuotaAvailable: true, remainingDailyInterviews: 0 })
    await pendingA
    expect(quota.remaining.value).toBe(2)
  })
})
