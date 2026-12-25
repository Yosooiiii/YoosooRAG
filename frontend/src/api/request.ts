import axios from 'axios'
import { MessagePlugin } from 'tdesign-vue-next'

export interface ApiResult<T> {
  code: number
  message: string
  data: T
  timestamp: number
}

export const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL || '/api').replace(/\/$/, '')

const request = axios.create({
  baseURL: API_BASE_URL,
  timeout: 45000
})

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
      MessagePlugin.error(res.message || '请求失败')
      if (res.code === 401) {
        localStorage.removeItem('yosoo_token')
        localStorage.removeItem('yosoo_user')
        if (window.location.pathname !== '/login') {
          window.location.href = '/login'
        }
      }
      return Promise.reject(new Error(res.message || '请求失败'))
    }
    return response
  },
  (error) => {
    const status = error?.response?.status
    const msg = error?.response?.data?.message || error.message || '网络异常，请检查服务连接'
    MessagePlugin.error(msg)
    if (status === 401) {
      localStorage.removeItem('yosoo_token')
      localStorage.removeItem('yosoo_user')
      if (window.location.pathname !== '/login') {
        window.location.href = '/login'
      }
    }
    return Promise.reject(error)
  }
)

export default request
