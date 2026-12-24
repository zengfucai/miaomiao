const CHANNEL_NAME = 'mm:data-changed'
const STORAGE_KEY = 'mm:data-changed'

let bc = null
try {
  if (typeof BroadcastChannel !== 'undefined') bc = new BroadcastChannel(CHANNEL_NAME)
} catch (e) {
  bc = null
}

/**
 * 通知其它已打开的同源页面刷新数据。
 * scope 可按业务域区分，例如 withdrawals / reports / products。
 */
export function notifyDataChanged (scope = 'all', detail = {}) {
  const payload = { scope, detail, at: Date.now() }
  try {
    bc?.postMessage(payload)
  } catch (e) {
    // ignore
  }
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(payload))
  } catch (e) {
    // ignore
  }
}

/**
 * 监听其它页面的数据变更通知，返回取消监听函数。
 */
export function onDataChanged (handler) {
  const onMessage = (event) => {
    if (event?.data) handler(event.data)
  }
  const onStorage = (event) => {
    if (event.key !== STORAGE_KEY || !event.newValue) return
    try {
      handler(JSON.parse(event.newValue))
    } catch (e) {
      handler({ scope: 'all' })
    }
  }
  try {
    bc?.addEventListener('message', onMessage)
  } catch (e) {
    // ignore
  }
  window.addEventListener('storage', onStorage)
  return () => {
    try {
      bc?.removeEventListener('message', onMessage)
    } catch (e) {
      // ignore
    }
    window.removeEventListener('storage', onStorage)
  }
}
