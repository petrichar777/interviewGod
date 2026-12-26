import axios, { AxiosError, type AxiosResponse } from 'axios'
import type { ApiResponse } from '@/api/types'
import { BACKEND_BASE_URL } from '@/config/backend'
import { clearAuthStorage, getAuthToken } from '@/utils/guard'
import { showErrorToast } from '@/utils/toast'

declare module 'axios' {
  export interface AxiosRequestConfig {
    /**
     * 调用方需要自行区分 502/504 等业务失败原因时开启：
     * 保留 ApiResponse 中的业务码交给页面处理；未开启的普通请求保持原有全局 toast 行为。
     */
    preserveBusinessErrorCode?: boolean
  }
}

const apiBaseUrl = BACKEND_BASE_URL
const authHeader = (import.meta.env.VITE_AUTH_HEADER as string) || 'Authorization'
const authScheme = (import.meta.env.VITE_AUTH_SCHEME as string) || 'Bearer'

// Prevent the 401 interceptor from clearing auth state during login flow.
// If getCurrentUser() fails during doLogin(), the token from the login
// response is still valid — we must not wipe it.
let loginInProgress = false
export function setLoginInProgress(v: boolean) {
  loginInProgress = v
}

export const apiClient = axios.create({
  baseURL: apiBaseUrl,
  timeout: 15000,
})

apiClient.interceptors.request.use((config) => {
  const token = getAuthToken()
  if (token) {
    config.headers = config.headers ?? {}
    config.headers[authHeader] = authScheme ? `${authScheme} ${token}` : token
  }
  return config
})

apiClient.interceptors.response.use(
  (resp) => resp,
  (error: AxiosError<ApiResponse<unknown>>) => {
    // 调用方主动取消（如等待过久的探测）：静默拒绝，不当作网络错误弹全局提示
    if (axios.isCancel(error) || error.code === 'ERR_CANCELED' || error.name === 'CanceledError') {
      return Promise.reject(error)
    }
    const status = error.response?.status
    if (status === 401) {
      // During login, a 401 from the login endpoint means bad credentials,
      // not an expired token. Preserve the backend's actual error message.
      if (loginInProgress) {
        const backendMessage = error.response?.data?.message
        const message = typeof backendMessage === 'string' && backendMessage.trim()
          ? backendMessage
          : '账号或密码错误'
        return Promise.reject(new Error(message))
      }
      clearAuthStorage()
      window.location.href = '/login'
      return Promise.reject(new Error('未登录，请重新登录'))
    }
    // For HTTP-level errors (network, 5xx, etc.), auto-show toast.
    // Business errors from backend responses are handled by page-level catch blocks.
    if (!status || status >= 500) {
      // 仅在请求显式声明 preserveBusinessErrorCode 时保留 502/504 等业务码给页面，
      // 普通接口保持原有全局 toast 与纯 message 行为，避免扩大公共层影响面。
      const bodyCode = error.response?.data?.code
      const bodyMessage = error.response?.data?.message
      if (
        status !== undefined &&
        status >= 500 &&
        error.config?.preserveBusinessErrorCode &&
        typeof bodyCode === 'number'
      ) {
        return Promise.reject(
          Object.assign(
            new Error(typeof bodyMessage === 'string' && bodyMessage ? bodyMessage : error.message || '请求失败'),
            { code: bodyCode },
          ),
        )
      }
      const reason = error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT'
        ? '请求超时，请稍后重试'
        : status ? '服务器异常，请稍后重试' : '网络连接失败，请检查网络后重试'
      showErrorToast(reason, '请求失败', 'top-center')
      return Promise.reject(new Error(error.response?.data?.message || reason))
    }
    const backendMessage = error.response?.data?.message
    const message = typeof backendMessage === 'string' && backendMessage.trim()
      ? backendMessage
      : (error.message || '请求失败')
    return Promise.reject(Object.assign(new Error(message), { code: error.response?.data?.code ?? status }))
  },
)

export type ApiError = Error & { code: number }

export async function unwrap<T>(promise: Promise<AxiosResponse<ApiResponse<T>>>): Promise<T> {
  const response = await promise
  const body = response.data
  if (body.code !== 0) {
    const err = new Error(body.message || '请求失败') as ApiError
    err.code = body.code
    throw err
  }
  return body.data
}
