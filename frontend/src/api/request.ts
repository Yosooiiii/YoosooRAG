import axios from 'axios'
import { MessagePlugin } from 'tdesign-vue-next'

export interface ApiResult<T> {
  code: number
  message: string
  data: T
  timestamp: number
  traceId?: string
}

export const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL || '/api').replace(/\/$/, '')

const request = axios.create({
  baseURL: API_BASE_URL,
  timeout: 45000
})

let isRedirecting401 = false
function handleAuthExpired() {
  if (isRedirecting401) return
  isRedirecting401 = true
  localStorage.removeItem('yosoo_token')
  localStorage.removeItem('yosoo_user')
  if (window.location.pathname !== '/login') {
    window.location.href = '/login'
  }
  setTimeout(() => { isRedirecting401 = false }, 2000)
}

request.interceptors.request.use((config) => {
  const token = localStorage.getItem('yosoo_token')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

request.interceptors.response.use(
  (response) => {
    if (response.config.responseType === 'blob') {
      return response
    }
    const res = response.data as ApiResult<unknown>
    if (res && typeof res.code === 'number' && res.code !== 200) {
      const baseMsg = res.message || '请求失败'
      const msg = res.traceId ? `${baseMsg} (TraceId: ${res.traceId})` : baseMsg
      if (res.code === 401) {
        if (!isRedirecting401) MessagePlugin.error(msg)
        handleAuthExpired()
      } else {
        MessagePlugin.error(msg)
      }
      return Promise.reject(new Error(baseMsg))
    }
    return response
  },
  async (error) => {
    const config = error?.config as (typeof error.config & { _retried?: boolean }) | undefined
    const status = error?.response?.status
    const isTransient = !status || status === 502 || status === 503 || status === 504
    // 幂等 GET 请求遇到瞬时网络波动或网关重启时自动指数退避重试 1 次
    if (config && config.method?.toLowerCase() === 'get' && isTransient && !config._retried) {
      config._retried = true
      await new Promise((r) => setTimeout(r, 600))
      return request(config)
    }

    const errData = error?.response?.data
    const baseMsg = errData?.message || error.message || '网络异常，请检查服务连接'
    const msg = errData?.traceId ? `${baseMsg} (TraceId: ${errData.traceId})` : baseMsg
    if (status === 401) {
      if (!isRedirecting401) MessagePlugin.error(msg)
      handleAuthExpired()
    } else {
      MessagePlugin.error(msg)
    }
    return Promise.reject(error)
  }
)

export default request
