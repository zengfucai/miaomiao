/**
 * 前端统一运行时配置入口：
 * 所有环境相关地址均来自 Vite 环境变量（VITE_*），业务代码只从这里读取。
 * 默认 API 使用相对路径 /api，配合同域反向代理；前后端分离时可设置 VITE_API_BASE_URL。
 */
const env = import.meta.env || {}

function trimTrailingSlash (value) {
  return (value || '').trim().replace(/\/+$/, '')
}

function normalizeBase (value, fallback = '') {
  const normalized = trimTrailingSlash(value)
  return normalized || fallback
}

function isAbsoluteUrl (url) {
  return /^(?:[a-z][a-z\d+\-.]*:)?\/\//i.test(url || '') || /^(?:data|blob):/i.test(url || '')
}

function joinUrl (base, path = '') {
  if (!path) return base
  if (isAbsoluteUrl(path)) return path
  return `${trimTrailingSlash(base)}/${String(path).replace(/^\/+/, '')}`
}

export const appConfig = {
  appTitle: env.VITE_APP_TITLE || '喵喵购物',
  /** 后端 API 基础地址，默认相对路径 /api */
  apiBaseUrl: normalizeBase(env.VITE_API_BASE_URL, '/api'),
  /** WebSocket 基础地址，例如 wss://api.example.com/ws；留空时按当前站点与 API 地址自动推导 */
  wsBaseUrl: normalizeBase(env.VITE_WS_BASE_URL, ''),
  /** 文件/CDN 资源访问基础地址；留空时相对资源保持原样（同域访问） */
  fileBaseUrl: normalizeBase(env.VITE_FILE_BASE_URL, ''),
  /** 站点部署基础路径，例如子目录部署时的 /mall/ */
  publicBasePath: normalizeBase(env.VITE_APP_BASE_PATH, '/') || '/',
  /** 请求超时时间（毫秒） */
  apiTimeout: Number(env.VITE_API_TIMEOUT || 30000)
}

/** 拼接 API 请求地址（一般由 axios baseURL 处理，特殊场景可直接使用） */
export function resolveApiUrl (path = '') {
  return joinUrl(appConfig.apiBaseUrl, path)
}

/** 解析文件/CDN 资源地址：绝对地址保持不变，相对地址按 VITE_FILE_BASE_URL 拼接 */
export function resolveFileUrl (url) {
  if (!url) return url
  if (isAbsoluteUrl(url)) return url
  if (!appConfig.fileBaseUrl) return url
  return joinUrl(appConfig.fileBaseUrl, url)
}

/** 解析 WebSocket 地址，支持通过 VITE_WS_BASE_URL 独立配置，或按当前站点自动推导 */
export function resolveWsUrl (path = '/ws') {
  if (isAbsoluteUrl(path)) return path
  if (appConfig.wsBaseUrl) return joinUrl(appConfig.wsBaseUrl, path)
  const apiUrl = new URL(appConfig.apiBaseUrl, window.location.origin)
  const protocol = apiUrl.protocol === 'https:' ? 'wss:' : 'ws:'
  // 相对 API 基础路径（如 /api）作为 WS 前缀，复用同域反向代理；绝对 API 地址则沿用其主机
  const apiPrefix = appConfig.apiBaseUrl.startsWith('/') ? trimTrailingSlash(apiUrl.pathname) : ''
  const normalizedPrefix = apiPrefix && apiPrefix !== '/' ? apiPrefix : ''
  return `${protocol}//${apiUrl.host}${normalizedPrefix}${String(path).startsWith('/') ? path : `/${path}`}`
}

/** 充值收款码图片（放在 frontend/public/images/pay/，上线前直接替换同名文件即可） */
export const PAY_QR = {
  WECHAT: '/images/pay/wechat-qr.png',
  ALIPAY: '/images/pay/alipay-qr.png'
}

export default appConfig