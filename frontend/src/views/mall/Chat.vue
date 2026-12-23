<template>
  <div class="chat-page">
    <div class="chat-shell">
      <!-- 左侧会话 -->
      <aside class="sidebar">
        <div class="side-head">
          <div class="side-title">消息聊天</div>
          <el-button size="small" round @click="openContacts">发起对话</el-button>
        </div>
        <div class="conn-state" :class="socketState">
          <span class="dot" />
          {{ socketState === 'connected' ? '实时连接中' : socketState === 'connecting' ? '连接中…' : '离线（自动重连）' }}
        </div>
        <el-empty v-if="!conversations.length && !activePeer" :image-size="70" description="暂无会话，点击右上角发起对话" />
        <div v-else class="conv-list">
          <div
            v-for="c in conversations"
            :key="c.peerId"
            class="conv-item"
            :class="{ active: activePeer === c.peerId }"
            @click="openPeer(c.peerId, c.peerName, c.shopId)"
          >
            <el-badge :value="c.unreadCount" :hidden="!c.unreadCount" :max="99" class="conv-badge">
              <el-avatar :size="40" class="conv-avatar">{{ (c.peerName || '喵').slice(0, 1) }}</el-avatar>
            </el-badge>
            <div class="conv-main">
              <div class="conv-top">
                <span class="conv-name">
                  {{ c.peerName }}
                  <span v-if="c.peerOnline" class="online-dot" title="在线" />
                </span>
                <span class="conv-time">{{ shortTime(c.createdAt) }}</span>
              </div>
              <div class="conv-last">
                <span v-if="c.shopName" class="shop-tag">{{ c.shopName }}</span>
                {{ c.isMine ? '我：' : '' }}{{ /^\[IMG\]/.test(c.content || '') ? '[图片]' : c.content }}
              </div>
            </div>
          </div>
        </div>
      </aside>

      <!-- 右侧聊天窗口 -->
      <section class="main">
        <template v-if="activePeer">
          <div class="chat-head">
            <div>
              <div class="peer-name">
                {{ activePeerName || '对方' }}
                <span v-if="peerOnline" class="online-tag">在线</span>
                <span v-else class="offline-tag">离线</span>
              </div>
              <div v-if="activeShopId" class="shop-line">咨询店铺 #{{ activeShopId }}</div>
            </div>
          </div>

          <div ref="msgBox" class="msg-area" v-loading="loadingMsgs">
            <div v-if="!messages.length && !loadingMsgs" class="empty-tip">还没有聊天记录，打个招呼吧～</div>
            <div
              v-for="m in messages"
              :key="m.id"
              class="msg-row"
              :class="{ mine: m.isMine }"
            >
              <el-avatar :size="34" class="msg-avatar">{{ (m.senderName || '喵').slice(0, 1) }}</el-avatar>
              <div class="msg-body">
                <div class="msg-meta">
                  <span>{{ m.isMine ? '我' : (m.senderName || activePeerName) }}</span>
                  <span v-if="m.shopName" class="shop-tag">{{ m.shopName }}</span>
                  <span class="msg-time">{{ shortTime(m.createdAt) }}</span>
                </div>
                <div class="msg-bubble">
                  <img v-if="/^\[IMG\]/.test(m.content || '')" :src="resolveFileUrl(String(m.content).replace('[IMG]', ''))" style="max-width:220px;max-height:220px;border-radius:8px;display:block" alt="聊天图片" />
                  <span v-else>{{ m.content }}</span>
                </div>
              </div>
            </div>
          </div>

          <div class="composer">
            <div class="quick-replies">
              <el-button v-for="q in quickReplies" :key="q" size="small" @click="input = q">{{ q }}</el-button>
            </div>
            <el-input
              v-model="input"
              type="textarea"
              :rows="3"
              resize="none"
              maxlength="1000"
              show-word-limit
              placeholder="输入消息，Enter 发送，Shift+Enter 换行"
              @keydown.enter.exact.prevent="send"
            />
            <div class="composer-foot">
              <span class="tip">{{ socketState === 'connected' ? '将通过 WebSocket 实时发送' : '离线状态将自动走接口发送' }}</span>
              <div style="display:flex;gap:8px;align-items:center">
                <el-upload :show-file-list="false" :http-request="sendImage" accept="image/*">
                  <el-button round :loading="uploadingImg">图片</el-button>
                </el-upload>
                <el-button type="primary" round :loading="sending" :disabled="!input.trim()" @click="send">发送</el-button>
              </div>
            </div>
          </div>
        </template>
        <div v-else class="placeholder">
          <div class="placeholder-icon">消</div>
          <div class="placeholder-title">选择一个会话开始聊天</div>
          <div class="placeholder-sub">支持买家与商家实时沟通，消息通过 WebSocket 即时送达</div>
          <el-button type="primary" round @click="openContacts">发起新对话</el-button>
        </div>
      </section>
    </div>

    <!-- 选择联系人 -->
    <el-dialog v-model="contactsVisible" title="发起对话" width="440px">
      <el-input v-model="contactKw" placeholder="搜索用户名 / 昵称" clearable style="margin-bottom: 10px" />
      <div class="contact-list">
        <div v-if="!filteredContacts.length" class="empty-tip" style="padding: 20px 0">未找到联系人</div>
        <div v-for="u in filteredContacts" :key="u.userId" class="contact-item" @click="pickContact(u)">
          <el-avatar :size="34">{{ (u.nickname || u.username || '喵').slice(0, 1) }}</el-avatar>
          <div>
            <div class="contact-name">{{ u.nickname || u.username }}</div>
            <div class="contact-sub">@{{ u.username }} · ID {{ u.userId }}</div>
          </div>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, nextTick, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { chatApi } from '../../api'
import { uploadImageFile } from '../../utils/upload'
import { resolveFileUrl } from '../../config'
import { useUserStore } from '../../stores/user'
import {
  socketState, isSocketConnected, sendSocketPayload, onSocketMessage
} from '../../utils/chatSocket'

const route = useRoute()
const router = useRouter()
const store = useUserStore()

const conversations = ref([])
const messages = ref([])
const activePeer = ref(null)
const activePeerName = ref('')
const activeShopId = ref(null)
const peerOnline = ref(false)
const input = ref('')
const quickReplies = ['在的，请问有什么可以帮您？', '亲，商品有现货，下单后 48 小时内发出。', '已为您登记，稍后回复处理结果。', '感谢理解，祝您生活愉快！']
const sending = ref(false)
const uploadingImg = ref(false)
async function sendImage(options) {
  if (!activePeer.value) return
  uploadingImg.value = true
  try {
    const url = await uploadImageFile(options.file)
    input.value = `[IMG]${url}`
    await send()
    options.onSuccess?.(url)
  } catch (e) {
    ElMessage.error(e?.message || '图片发送失败')
    options.onError?.(e)
  } finally {
    uploadingImg.value = false
  }
}
const loadingMsgs = ref(false)
const msgBox = ref(null)
const contactsVisible = ref(false)
const contacts = ref([])
const contactKw = ref('')
let unsubscribe = null
let pollTimer = null

const filteredContacts = computed(() => {
  const kw = contactKw.value.trim().toLowerCase()
  if (!kw) return contacts.value
  return contacts.value.filter((u) =>
    (u.username || '').toLowerCase().includes(kw) || (u.nickname || '').toLowerCase().includes(kw))
})

function shortTime (v) {
  if (!v) return ''
  const s = String(v).replace('T', ' ')
  const d = new Date(s.replace(/-/g, '/'))
  if (Number.isNaN(d.getTime())) return s.slice(5, 16)
  const now = new Date()
  const sameDay = d.toDateString() === now.toDateString()
  const hm = `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
  if (sameDay) return hm
  return `${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')} ${hm}`
}

function scrollToBottom () {
  nextTick(() => {
    if (msgBox.value) msgBox.value.scrollTop = msgBox.value.scrollHeight
  })
}

function appendMessage (m) {
  if (!m || m.id == null) return
  if (messages.value.some((x) => x.id === m.id)) return
  messages.value.push(m)
  messages.value.sort((a, b) => a.id - b.id)
  scrollToBottom()
}

async function loadConversations () {
  try {
    conversations.value = (await chatApi.conversations()) || []
  } catch (e) { /* 登录失效等由拦截器处理 */ }
}

async function loadMessages (peerId) {
  loadingMsgs.value = true
  try {
    const res = await chatApi.messages(peerId, { page: 1, size: 100 })
    messages.value = (res.list || []).map((m) => ({ ...m, isMine: Number(m.senderId) === Number(store.user?.userId) }))
    if (res.peer) activePeerName.value = res.peer.peerName || res.peer.nickname || activePeerName.value
    peerOnline.value = !!res.peerOnline
    scrollToBottom()
  } catch (e) { ElMessage.error(e.message || '加载聊天记录失败') }
  finally { loadingMsgs.value = false }
}

async function openPeer (peerId, peerName, shopId) {
  const pid = Number(peerId)
  if (!pid) return
  activePeer.value = pid
  activePeerName.value = peerName || '对方'
  activeShopId.value = shopId || null
  messages.value = []
  await loadMessages(pid)
  await loadConversations()
  if (String(route.query.peerId || '') !== String(pid)) {
    router.replace({ path: '/chat', query: { peerId: pid, ...(shopId ? { shopId } : {}) } })
  }
}

async function send () {
  const text = input.value.trim()
  if (!text || !activePeer.value || sending.value) return
  sending.value = true
  const payload = { type: 'CHAT', toUserId: activePeer.value, content: text, shopId: activeShopId.value || undefined }
  try {
    if (sendSocketPayload(payload)) {
      // 已通过 WebSocket 发送，等待服务端 ACK 回填消息；先清空输入框
      input.value = ''
      setTimeout(() => { loadConversations() }, 400)
    } else {
      const saved = await chatApi.sendMessage({
        toUserId: activePeer.value, content: text, shopId: activeShopId.value || undefined
      })
      appendMessage({ ...saved, isMine: true })
      input.value = ''
      loadConversations()
    }
  } catch (e) {
    ElMessage.error(e.message || '发送失败')
  } finally {
    sending.value = false
  }
}

async function onSocketEvent (payload) {
  if (!payload) return
  if (payload.type === 'ACK' && payload.data) {
    if (Number(payload.data.receiverId) === Number(activePeer.value)) {
      appendMessage({ ...payload.data, isMine: true })
    }
    loadConversations()
    return
  }
  if (payload.type === 'CHAT' && payload.data) {
    const m = payload.data
    const fromId = Number(m.senderId)
    if (fromId === Number(activePeer.value)) {
      appendMessage({ ...m, isMine: false })
      chatApi.markRead(fromId).then(() => { if (typeof window !== 'undefined') window.dispatchEvent(new Event('mm:badges-refresh')) }).catch(() => {})
      sendSocketPayload({ type: 'READ', peerId: fromId })
    }
    loadConversations()
    return
  }
  if (payload.type === 'CONNECTED') {
    if (activePeer.value) loadMessages(activePeer.value)
    loadConversations()
  }
}

async function openContacts () {
  contactsVisible.value = true
  contactKw.value = ''
  try { contacts.value = (await chatApi.contacts()) || [] } catch (e) { contacts.value = [] }
}

async function pickContact (u) {
  contactsVisible.value = false
  await openPeer(u.userId, u.nickname || u.username, null)
}

onMounted(async () => {
  if (!store.user) await store.fetchMe()
  unsubscribe = onSocketMessage(onSocketEvent)
  // WebSocket 不可用（如反向代理未放行 Upgrade）时自动降级轮询，保证消息仍可送达
  pollTimer = setInterval(() => {
    if (socketState.value === 'connected') return
    if (activePeer.value) loadMessages(activePeer.value)
    loadConversations()
  }, 5000)
  await loadConversations()
  const qPeer = route.query.peerId
  if (qPeer) {
    const pid = Number(qPeer)
    const found = conversations.value.find((c) => Number(c.peerId) === pid)
    let name = route.query.name || found?.peerName || ''
    let shopId = route.query.shopId || found?.shopId || null
    if (!name) {
      try {
        const res = await chatApi.messages(pid, { page: 1, size: 1 })
        name = res.peer?.peerName || `用户${pid}`
        shopId = shopId || null
        messages.value = (res.list || []).map((m) => ({ ...m, isMine: Number(m.senderId) === Number(store.user?.userId) }))
        activePeer.value = pid
        activePeerName.value = name
        activeShopId.value = shopId
        peerOnline.value = !!res.peerOnline
        scrollToBottom()
        await loadConversations()
        return
      } catch (e) { /* fall through */ }
    }
    await openPeer(pid, name, shopId)
  }
})

onUnmounted(() => {
  if (unsubscribe) unsubscribe()
  if (pollTimer) { clearInterval(pollTimer); pollTimer = null }
})
</script>

<style scoped>
.chat-page { max-width: 1120px; margin: 0 auto; padding: 20px 16px 40px; }
.chat-shell { display: flex; height: 640px; background: var(--mm-bg-card); border-radius: var(--mm-radius-lg); overflow: hidden; box-shadow: var(--mm-shadow-2); border: 1px solid var(--mm-border); }
.sidebar { width: 300px; flex: none; border-right: 1px solid var(--mm-bg-subtle); display: flex; flex-direction: column; background: var(--mm-bg-page); }
.side-head { display: flex; align-items: center; justify-content: space-between; padding: 16px 14px 8px; }
.side-title { font-size: 17px; font-weight: 700; color: var(--mm-text-1); }
.conn-state { display: flex; align-items: center; gap: 6px; font-size: 12px; color: var(--mm-text-3); padding: 0 16px 10px; }
.conn-state .dot { width: 8px; height: 8px; border-radius: 50%; background: var(--mm-text-3); }
.conn-state.connected .dot { background: var(--mm-color-success); box-shadow: 0 0 0 3px var(--mm-color-success-soft); }
.conn-state.connecting .dot { background: var(--mm-color-warning); }
.conv-list { flex: 1; overflow-y: auto; padding: 4px 8px 10px; }
.conv-item { display: flex; align-items: center; gap: 10px; padding: 10px; border-radius: var(--mm-radius-md); cursor: pointer; transition: background .15s, box-shadow .15s; }
.conv-item:hover { background: var(--mm-color-primary-softer); }
.conv-item.active { background: var(--mm-color-primary-soft); box-shadow: inset 3px 0 0 var(--mm-color-primary); }
.conv-badge { flex: none; }
.conv-avatar { background: linear-gradient(135deg, var(--mm-primary-5), var(--mm-color-error)); color: var(--mm-bg-card); font-weight: 600; }
.conv-main { flex: 1; min-width: 0; }
.conv-top { display: flex; align-items: center; justify-content: space-between; gap: 6px; }
.conv-name { font-size: 14px; font-weight: 600; color: var(--mm-text-1); display: inline-flex; align-items: center; gap: 5px; }
.online-dot { width: 7px; height: 7px; border-radius: 50%; background: var(--mm-color-success); display: inline-block; }
.conv-time { font-size: 11px; color: var(--mm-text-3); flex: none; }
.conv-last { font-size: 12px; color: var(--mm-text-2); margin-top: 4px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.shop-tag { display: inline-block; font-size: 11px; color: var(--mm-color-primary); background: var(--mm-color-primary-soft); border-radius: var(--mm-radius-sm); padding: 1px 5px; margin-right: 4px; }
.main { flex: 1; display: flex; flex-direction: column; min-width: 0; background: var(--mm-bg-page); }
.chat-head { padding: 14px 18px; background: var(--mm-bg-card); border-bottom: 1px solid var(--mm-bg-subtle); display: flex; align-items: center; }
.peer-name { font-size: 16px; font-weight: 700; color: var(--mm-text-1); display: flex; align-items: center; gap: 8px; }
.online-tag { font-size: 11px; font-weight: 500; color: var(--mm-color-success); background: var(--mm-color-success-soft); border-radius: 10px; padding: 1px 8px; }
.offline-tag { font-size: 11px; font-weight: 500; color: var(--mm-text-2); background: var(--mm-bg-subtle); border-radius: 10px; padding: 1px 8px; }
.shop-line { font-size: 12px; color: var(--mm-text-3); margin-top: 3px; }
.msg-area { flex: 1; overflow-y: auto; padding: 18px; display: flex; flex-direction: column; gap: 14px; }
.empty-tip { color: var(--mm-text-3); font-size: 13px; text-align: center; margin: auto; }
.msg-row { display: flex; gap: 8px; align-items: flex-start; max-width: 78%; }
.msg-row.mine { flex-direction: row-reverse; align-self: flex-end; }
.msg-avatar { flex: none; background: var(--mm-text-3); color: var(--mm-bg-card); font-size: 13px; }
.msg-row.mine .msg-avatar { background: linear-gradient(135deg, var(--mm-primary-5), var(--mm-color-error)); }
.msg-body { min-width: 0; }
.msg-row.mine .msg-body { text-align: right; }
.msg-meta { font-size: 11px; color: var(--mm-text-3); margin-bottom: 4px; display: flex; gap: 6px; align-items: center; }
.msg-row.mine .msg-meta { justify-content: flex-end; }
.msg-bubble { display: inline-block; text-align: left; padding: 9px 13px; border-radius: 14px; background: var(--mm-bg-card); color: var(--mm-text-1); font-size: 14px; line-height: 1.55; box-shadow: 0 1px 4px var(--mm-overlay-soft); white-space: pre-wrap; word-break: break-word; }
.msg-row.mine .msg-bubble { background: linear-gradient(135deg, var(--mm-primary-5), var(--mm-color-error)); color: var(--mm-bg-card); }
.composer { padding: 12px 14px 14px; background: var(--mm-bg-card); border-top: 1px solid var(--mm-bg-subtle); }
.quick-replies { display: flex; gap: 6px; flex-wrap: wrap; margin-bottom: 8px; }
.composer-foot { display: flex; align-items: center; justify-content: space-between; margin-top: 8px; }
.tip { font-size: 12px; color: var(--mm-text-3); }
.placeholder { flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 10px; color: var(--mm-text-2); }
.placeholder-icon { font-size: 44px; }
.placeholder-title { font-size: 17px; font-weight: 600; color: var(--mm-text-2); }
.placeholder-sub { font-size: 13px; color: var(--mm-text-3); margin-bottom: 8px; }
.contact-list { max-height: 320px; overflow-y: auto; }
.contact-item { display: flex; align-items: center; gap: 10px; padding: 9px 6px; border-radius: 10px; cursor: pointer; }
.contact-item:hover { background: var(--mm-bg-subtle); }
.contact-name { font-size: 14px; font-weight: 600; color: var(--mm-text-1); }
.contact-sub { font-size: 12px; color: var(--mm-text-3); }
@media (max-width: 760px) {
  .chat-page { padding: 12px 10px calc(20px + env(safe-area-inset-bottom)); }
  .chat-shell { flex-direction: column; height: calc(100dvh - 280px); min-height: 420px; border-radius: 14px; }
  .sidebar { width: 100%; max-height: none; flex: none; border-right: none; border-bottom: 1px solid var(--mm-bg-subtle); }
  .side-head { flex-direction: row; align-items: center; padding: 10px 12px 4px; }
  .side-title { font-size: 15px; }
  .conn-state { display: none; }
  .sidebar :deep(.el-empty) { padding: 2px 0 8px; }
  .sidebar :deep(.el-empty__image) { display: none; }
  .sidebar :deep(.el-empty__description) { margin-top: 0; font-size: 12px; padding: 0 8px; }
  .conv-list { display: flex; gap: 8px; overflow-x: auto; overflow-y: hidden; padding: 4px 12px 10px; }
  .conv-item { flex: 0 0 auto; max-width: 180px; padding: 8px 10px; border: 1px solid var(--mm-bg-subtle); background: var(--mm-bg-card); }
  .conv-item.active { border-color: var(--mm-primary-5); }
  .conv-main { max-width: 120px; }
  .conv-name { display: block; font-size: 13px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .conv-last, .conv-time { display: none; }
  .conv-avatar { width: 32px !important; height: 32px !important; }
  .main { min-height: 0; }
  .chat-head { padding: 10px 12px; }
  .peer-name { font-size: 14px; }
  .msg-area { padding: 12px; gap: 10px; }
  .msg-row { max-width: 88%; }
  .composer { padding: 8px 10px 10px; }
  .quick-replies { display: flex; gap: 6px; flex-wrap: wrap; margin-bottom: 8px; }
.composer-foot { gap: 8px; }
  .tip { display: none; }
}
</style>