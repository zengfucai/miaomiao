import axios from 'axios'
import { ElMessage } from 'element-plus'
import { appConfig } from '../config'

const http = axios.create({
  baseURL: appConfig.apiBaseUrl,
  withCredentials: true,
  timeout: appConfig.apiTimeout
})

http.interceptors.request.use((config) => {
  const path = window.location.pathname
  const hasAdminCookie = document.cookie.split('; ').some((c) => c.startsWith('MM_ADMIN_TOKEN='))
  const adminPortal = path.startsWith('/admin') || (path.startsWith('/merchant') && !path.startsWith('/merchant/login') && !path.startsWith('/merchant/apply') && hasAdminCookie)
  config.headers = config.headers || {}
  config.headers['X-Portal'] = adminPortal ? 'admin' : 'mall'
  return config
})

let onUnauthorized = null

export function setUnauthorizedHandler (handler) {
  onUnauthorized = handler
}

http.interceptors.response.use(
  (response) => {
    const data = response.data
    if (data instanceof Blob) return data
    if (data && data.success === false) {
      const message = data.message || '请求失败'
      if (!response.config.silent) {
        ElMessage.error(message)
      }
      return Promise.reject(new Error(message))
    }
    return data.data
  },
  (error) => {
    const status = error.response?.status
    const message = error.response?.data?.message || error.message || '网络请求失败'
    if (status === 401) {
      if (onUnauthorized) {
        onUnauthorized()
      }
      if (!error.config?.silent) {
        ElMessage.warning(message || '请先登录')
      }
    } else if (!error.config?.silent) {
      ElMessage.error(message)
    }
    return Promise.reject(new Error(message))
  }
)

export default http