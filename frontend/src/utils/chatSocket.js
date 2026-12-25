/**
 * 统一 WebSocket 客户端（聊天 + 站内通知实时推送）
 * 地址通过 config/index.js 的 resolveWsUrl 推导或由 VITE_WS_BASE_URL 独立配置，禁止硬编码。
 */
import { ref } from 'vue'
import { resolveWsUrl } from '../config'

export const socketState = ref('disconnected') // disconnected | connecting | connected

let socket = null
let manualClose = false
let retryCount = 0
let reconnectTimer = null
let heartbeatTimer = null
let currentUserId = null
const listeners = new Set()

function emit (payload) {
  listeners.forEach((fn) => {
    try { fn(payload) } catch (e) { /* 忽略单个监听器异常 */ }
  })
}

function clearTimers () {
  if (reconnectTimer) { clearTimeout(reconnectTimer); reconnectTimer = null }
  if (heartbeatTimer) { clearInterval(heartbeatTimer); heartbeatTimer = null }
}

function scheduleReconnect () {
  if (manualClose || !currentUserId) return
  const delay = Math.min(15000, 1000 * Math.pow(2, Math.min(retryCount, 4)))
  retryCount++
  socketState.value = 'disconnected'
  reconnectTimer = setTimeout(() => { reconnectTimer = null; openSocket() }, delay)
}

function openSocket () {
  if (!currentUserId || manualClose) return
  if (socket && (socket.readyState === WebSocket.OPEN || socket.readyState === WebSocket.CONNECTING)) return
  let url
  try { url = resolveWsUrl('/ws/chat') } catch (e) { scheduleReconnect(); return }
  // 同一浏览器可能同时登录买家与后台账号，握手时明确当前门户，后端据此选择对应令牌
  const portal = typeof window !== 'undefined' && window.location.pathname.startsWith('/admin') ? 'admin' : 'mall'
  url += (url.includes('?') ? '&' : '?') + 'portal=' + portal
  socketState.value = 'connecting'
  let ws
  try { ws = new WebSocket(url) } catch (e) { scheduleReconnect(); return }
  socket = ws

  ws.onopen = () => {
    if (socket !== ws) return
    socketState.value = 'connected'
    retryCount = 0
    heartbeatTimer = setInterval(() => {
      if (ws.readyState === WebSocket.OPEN) {
        try { ws.send(JSON.stringify({ type: 'PING' })) } catch (e) { /* ignore */ }
      }
    }, 25000)
  }
  ws.onmessage = (event) => {
    if (socket !== ws) return
    let payload
    try { payload = JSON.parse(event.data) } catch (e) { return }
    if (!payload || payload.type === 'PONG') return
    emit(payload)
  }
  ws.onerror = () => { /* onclose 统一处理重连 */ }
  ws.onclose = () => {
    if (socket !== ws) return
    socket = null
    clearTimers()
    socketState.value = 'disconnected'
    emit({ type: 'SOCKET_CLOSED' })
    scheduleReconnect()
  }
}

export function connectChatSocket (userId) {
  const uid = userId ? Number(userId) : null
  if (!uid) return
  if (currentUserId === uid && socket && (socket.readyState === WebSocket.OPEN || socket.readyState === WebSocket.CONNECTING)) return
  disconnectChatSocket()
  currentUserId = uid
  manualClose = false
  retryCount = 0
  openSocket()
}

export function disconnectChatSocket () {
  manualClose = true
  currentUserId = null
  clearTimers()
  const ws = socket
  socket = null
  if (ws) {
    ws.onopen = ws.onmessage = ws.onerror = ws.onclose = null
    try { ws.close() } catch (e) { /* ignore */ }
  }
  socketState.value = 'disconnected'
}

export function isSocketConnected () {
  return !!socket && socket.readyState === WebSocket.OPEN
}

export function sendSocketPayload (payload) {
  if (!isSocketConnected()) return false
  try {
    socket.send(JSON.stringify(payload))
    return true
  } catch (e) {
    return false
  }
}

/** 订阅服务端推送（CHAT/ACK/NOTIFICATION/CONNECTED/ERROR 等），返回取消订阅函数 */
export function onSocketMessage (handler) {
  listeners.add(handler)
  return () => listeners.delete(handler)
}