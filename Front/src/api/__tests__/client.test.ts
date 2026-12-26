import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { AxiosResponse, InternalAxiosRequestConfig } from 'axios'
import type { ApiResponse } from '@/api/types'

// Mock dependencies before importing the module
vi.mock('@/config/backend', () => ({
  BACKEND_BASE_URL: 'http://localhost:8084',
}))

vi.mock('@/utils/guard', () => ({
  getAuthToken: vi.fn(() => ''),
  clearAuthStorage: vi.fn(),
}))

vi.mock('@/utils/toast', () => ({
  showErrorToast: vi.fn(),
}))

describe('apiClient', () => {
  beforeEach(() => {
    vi.resetModules()
  })

  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('creates axios instance with correct baseURL', async () => {
    const { apiClient } = await import('@/api/client')
    expect(apiClient.defaults.baseURL).toBe('http://localhost:8084')
    expect(apiClient.defaults.timeout).toBe(15000)
  })

  it('injects auth token in request interceptor', async () => {
    const { getAuthToken } = await import('@/utils/guard')
    vi.mocked(getAuthToken).mockReturnValue('test-token')

    const { apiClient } = await import('@/api/client')

    const config = { headers: {} } as InternalAxiosRequestConfig
    const interceptor = (apiClient.interceptors.request as unknown as { handlers: Array<{ fulfilled: (config: InternalAxiosRequestConfig) => InternalAxiosRequestConfig }> }).handlers[0]
    const result = interceptor.fulfilled(config)

    expect(result.headers['Authorization']).toBe('Bearer test-token')
  })

  it('does not inject auth header when no token', async () => {
    const { getAuthToken } = await import('@/utils/guard')
    vi.mocked(getAuthToken).mockReturnValue('')

    const { apiClient } = await import('@/api/client')

    const config = { headers: {} } as InternalAxiosRequestConfig
    const interceptor = (apiClient.interceptors.request as unknown as { handlers: Array<{ fulfilled: (config: InternalAxiosRequestConfig) => InternalAxiosRequestConfig }> }).handlers[0]
    const result = interceptor.fulfilled(config)

    expect(result.headers['Authorization']).toBeUndefined()
  })
})

describe('apiClient response interceptor（RRR-02）', () => {
  function rejectWith(error: unknown) {
    return import('@/api/client').then(({ apiClient }) => {
      const interceptor = (
        apiClient.interceptors.response as unknown as {
          handlers: Array<{ rejected: (error: unknown) => Promise<unknown> }>
        }
      ).handlers[0]
      return interceptor.rejected(error)
    })
  }

  it('普通 HTTP 401 仍按会话失效清理登录态，不因恢复接口跳过', async () => {
    const { clearAuthStorage } = await import('@/utils/guard')
    vi.mocked(clearAuthStorage).mockClear()
    await expect(
      rejectWith({
        config: { preserveBusinessErrorCode: true },
        response: { status: 401, data: { code: 401, message: '未登录' } },
      }),
    ).rejects.toThrow('未登录，请重新登录')
    expect(clearAuthStorage).toHaveBeenCalledTimes(1)
  })

  it('声明 preserveBusinessErrorCode 时，HTTP 500 内的 502/504 业务码保留且不重复弹 toast', async () => {
    const { showErrorToast } = await import('@/utils/toast')
    vi.mocked(showErrorToast).mockClear()
    await expect(
      rejectWith({
        config: { preserveBusinessErrorCode: true },
        message: 'Request failed with status code 500',
        response: { status: 500, data: { code: 504, message: '环境配置验证失败：上游超时' } },
      }),
    ).rejects.toMatchObject({ code: 504, message: '环境配置验证失败：上游超时' })
    expect(showErrorToast).not.toHaveBeenCalled()
  })

  it('未声明 preserveBusinessErrorCode 的普通请求保持原有 HTTP 5xx 全局 toast 行为', async () => {
    const { showErrorToast } = await import('@/utils/toast')
    vi.mocked(showErrorToast).mockClear()
    await expect(
      rejectWith({
        config: {},
        message: 'Request failed with status code 500',
        response: { status: 500, data: { code: 504, message: '其他接口错误' } },
      }),
    ).rejects.toThrow('其他接口错误')
    expect(showErrorToast).toHaveBeenCalledTimes(1)
  })
})

describe('unwrap', () => {
  it('returns data when code is 0', async () => {
    const { unwrap } = await import('@/api/client')
    const response = {
      data: { code: 0, message: 'OK', data: { id: 1, name: 'test' } },
    } as AxiosResponse<ApiResponse<{ id: number; name: string }>>

    const result = await unwrap(Promise.resolve(response))
    expect(result).toEqual({ id: 1, name: 'test' })
  })

  it('throws when code is not 0', async () => {
    const { unwrap } = await import('@/api/client')
    const response = {
      data: { code: 400, message: 'Bad Request', data: null },
    } as AxiosResponse<ApiResponse<unknown>>

    await expect(unwrap(Promise.resolve(response))).rejects.toThrow('Bad Request')
  })

  it('includes error code in thrown error', async () => {
    const { unwrap } = await import('@/api/client')
    const response = {
      data: { code: 401, message: 'Unauthorized', data: null },
    } as AxiosResponse<ApiResponse<unknown>>

    try {
      await unwrap(Promise.resolve(response))
      expect.fail('should have thrown')
    } catch (err) {
      expect((err as { code?: number }).code).toBe(401)
    }
  })
})
