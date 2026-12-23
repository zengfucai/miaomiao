import axios from 'axios'
import { ElMessage } from 'element-plus/es/components/message/index'
import { appConfig } from '../config'

const http = axios.create({
  baseURL: appConfig.apiBaseUrl,
  withCredentials: true,
  timeout: appConfig.apiTimeout
})

http.interceptors.request.use((config) => {
  const path = window.location.pathname
  const adminPortal = path.startsWith('/admin')
  config.headers = config.headers || {}
  config.headers['X-Portal'] = adminPortal ? 'admin' : 'mall'
  return config
})

let onUnauthorized = null
let unauthorizedAt = 0
let lastMessage = ''
let lastMessageAt = 0

export function setUnauthorizedHandler (handler) {
  onUnauthorized = handler
}

function toastOnce (type, message) {
  const now = Date.now()
  if (message === lastMessage && now - lastMessageAt < 1800) return
  lastMessage = message
  lastMessageAt = now
  ElMessage[type](message)
}

http.interceptors.response.use(
  (response) => {
    const data = response.data
    if (data instanceof Blob) return data
    if (data && data.success === false) {
      const message = data.message || '请求失败'
      if (!response.config.silent) {
        toastOnce('error', message)
      }
      return Promise.reject(new Error(message))
    }
    // 写操作成功后广播，布局与列表页据此刷新角标/数据，避免用户手动刷新
    const method = String(response.config?.method || 'get').toLowerCase()
    const url = String(response.config?.url || '')
    if (method !== 'get' && !url.includes('/auth/') && typeof window !== 'undefined') {
      window.dispatchEvent(new CustomEvent('mm:data-changed', { detail: { method, url } }))
      window.dispatchEvent(new Event(window.location.pathname.startsWith('/admin')
        ? 'mm:admin-badges-refresh'
        : 'mm:badges-refresh'))
    }
    return data.data
  },
  (error) => {
    const status = error.response?.status
    const rawMsg = error.response?.data?.message || error.message || ''
    const message = (!error.response && /timeout/i.test(rawMsg)) ? '请求超时，请检查网络后重试' : (rawMsg || '网络请求失败')
    const isLoginRequest = String(error.config?.url || '').includes('/auth/login')
    if (status === 401 && !isLoginRequest) {
      // 登录失效：同一时刻多个并发接口只提示一次，并触发一次统一重登引导
      const now = Date.now()
      if (now - unauthorizedAt > 3000) {
        unauthorizedAt = now
        if (onUnauthorized) onUnauthorized()
        if (!error.config?.silent) {
          toastOnce('warning', '登录状态已失效，请重新登录')
        }
      }
      const authError = new Error(message || '请先登录')
      authError.isAuth = true
      return Promise.reject(authError)
    }
    if (!error.config?.silent) {
      if (status === 401) {
        toastOnce('warning', message || '账号或密码不正确')
      } else {
        toastOnce('error', message)
      }
    }
    return Promise.reject(Object.assign(new Error(message), {
      status,
      isForbidden: status === 403
    }))
  }
)

export default http
