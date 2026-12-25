<template>
  <div class="chat-page">
    <div class="chat-shell">
      <!-- 左侧会话 -->
      <aside class="sidebar">
        <div class="side-head">
          <div class="side-title">{{ pageTitle }}</div>
          <div class="side-actions">
            <el-button v-if="showContacts" size="small" round @click="openContacts">发起对话</el-button>
            <el-button v-if="!canMerchantSide" size="small" round @click="startPlatform">平台客服</el-button>
          </div>
        </div>
        <div class="conn-state" :class="socketState">
          <span class="dot" />
          {{ socketState === 'connected' ? '实时连接中' : socketState === 'connecting' ? '连接中…' : '离线（自动重连）' }}
        </div>
        <el-empty v-if="!visibleConversations.length && !activeKey" :image-size="70" :description="isAdminPortal ? '暂无平台客服会话' : emptyText" />
        <div v-else class="conv-list">
          <div
            v-for="c in visibleConversations"
            :key="c.conversationKey"
            class="conv-item"
            :class="{ active: activeKey === c.conversationKey }"
            @click="openConversation(c)"
          >
            <el-badge :value="c.unreadCount" :hidden="!c.unreadCount" :max="99" class="conv-badge">
              <el-avatar :size="40" class="conv-avatar">{{ (c.title || '喵').slice(0, 1) }}</el-avatar>
            </el-badge>
            <div class="conv-main">
              <div class="conv-top">
                <span class="conv-name">
                  {{ c.title }}
                  <span v-if="c.peerOnline" class="online-dot" title="在线" />
                </span>
                <span class="conv-time">{{ shortTime(c.createdAt) }}</span>
              </div>
              <div class="conv-last">
                <span v-if="c.kind === 'SHOP'" class="shop-tag">{{ c.isShopSide ? '店铺接待' : '店铺会话' }}</span>
                <span v-else-if="c.kind === 'PLATFORM'" class="platform-tag">平台客服</span>
                {{ c.isMine ? '我：' : '' }}{{ previewText(c) }}
              </div>
            </div>
          </div>
        </div>
      </aside>

      <!-- 右侧聊天窗口 -->
      <section class="main">
        <template v-if="activeKey || activeShopId || activePeer">
          <div class="chat-head">
            <div>
              <div class="peer-name">
                {{ activeTitle || '对方' }}
                <span v-if="peerOnline" class="online-tag">在线</span>
                <span v-else class="offline-tag">离线</span>
              </div>
              <div v-if="activeKind === 'SHOP'" class="shop-line">
                {{ activeShopSide ? '店铺客服工作台' : '咨询店铺' }}<template v-if="activeShopName">：{{ activeShopName }}</template>
              </div>
              <div v-else-if="activeKind === 'PLATFORM'" class="shop-line">喵喵购物平台官方客服 · 不与店铺会话混在一起</div>
            </div>
          </div>

          <div ref="msgBox" class="msg-area" v-loading="loadingMsgs">
            <div v-if="!messages.length && !loadingMsgs" class="empty-tip">
              {{ activeKind === 'PLATFORM' ? '平台客服已就绪，请描述您的问题并附上订单号' : '还没有聊天记录，打个招呼吧～' }}
            </div>
            <div
              v-for="m in messages"
              :key="m.id"
              class="msg-row"
              :class="{ mine: m.isMine }"
            >
              <el-avatar :size="34" class="msg-avatar">{{ (m.senderName || '喵').slice(0, 1) }}</el-avatar>
              <div class="msg-body">
                <div class="msg-meta">
                  <span>{{ m.isMine ? '我' : (m.senderName || activeTitle) }}</span>
                  <span v-if="m.senderRole === 'SHOP' && m.shopName" class="shop-tag">{{ m.shopName }}</span>
                  <span v-else-if="m.senderRole === 'PLATFORM'" class="platform-tag">平台客服</span>
                  <span class="msg-time">{{ shortTime(m.createdAt) }}</span>
                </div>

                <!-- 商品卡片 -->
                <div v-if="m.context && m.msgType === 'PRODUCT'" class="ctx-card">
                  <img v-if="m.context.mainImage" :src="resolveFileUrl(m.context.mainImage)" class="ctx-img" alt="商品" />
                  <div class="ctx-body">
                    <div class="ctx-name">{{ m.context.name }}</div>
                    <div class="ctx-price">¥{{ Number(m.context.price || 0).toFixed(2) }}</div>
                    <div class="ctx-shop">{{ m.context.shopName || activeShopName }}</div>
                    <router-link class="ctx-link" :to="`/products/${m.context.id}`">查看商品 →</router-link>
                  </div>
                </div>

                <!-- 订单卡片 -->
                <div v-else-if="m.context && m.msgType === 'ORDER'" class="ctx-card order">
                  <img v-if="m.context.imageUrl" :src="resolveFileUrl(m.context.imageUrl)" class="ctx-img" alt="订单商品" />
                  <div class="ctx-body">
                    <div class="ctx-name">{{ m.context.name || '订单商品' }}</div>
                    <div class="ctx-sub">订单号 {{ m.context.orderNo }}</div>
                    <div class="ctx-sub">状态 {{ orderStatusText(m.context.status) }} · 实付 ¥{{ Number(m.context.paidAmount || m.context.payableAmount || 0).toFixed(2) }}</div>
                    <router-link class="ctx-link" :to="`/orders/${m.context.id}`">查看订单 →</router-link>
                  </div>
                </div>

                <div v-else class="msg-bubble">
                  <el-image
                    v-if="imageUrl(m)"
                    :src="imageUrl(m)"
                    :preview-src-list="[imageUrl(m)]"
                    :preview-teleported="true"
                    fit="cover"
                    class="msg-image"
                    alt="聊天图片"
                  />
                  <span v-else>{{ m.content }}</span>
                </div>

                <div v-if="m.riskWarning" class="risk-tip">{{ m.riskWarning }}</div>
              </div>
            </div>
          </div>

          <div class="composer">
            <div v-if="showQuickReplies" class="quick-replies">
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
              @keydown="onComposerKeydown"
            />
            <div class="composer-foot">
              <span class="tip">{{ socketState === 'connected' ? '实时送达' : '离线状态将自动走接口发送' }} · 站外转账/联系方式会被平台拦截提醒</span>
              <div style="display:flex;gap:8px;align-items:center">
                <el-upload :show-file-list="false" :http-request="sendImage" accept="image/*">
                  <el-button round :loading="uploadingImg">图片</el-button>
                </el-upload>
                <el-button type="primary" round :loading="sending" :disabled="!input.trim()" @click="sendText">发送</el-button>
              </div>
            </div>
          </div>
        </template>
        <div v-else class="placeholder">
          <div class="placeholder-icon">消</div>
          <div class="placeholder-title">{{ emptyTitle }}</div>
          <div class="placeholder-sub">{{ emptySub }}</div>
          <el-button v-if="!canMerchantSide" type="primary" round @click="startPlatform">联系平台客服</el-button>
          <el-button v-else-if="showContacts" type="primary" round @click="openContacts">选择买家</el-button>
        </div>
      </section>
    </div>

    <!-- 商家发起对话：只列本店有订单的买家，避免全站用户泄露 -->
    <el-dialog v-model="contactsVisible" title="发起对话" width="440px">
      <el-input v-model="contactKw" placeholder="搜索买家昵称" clearable style="margin-bottom: 10px" />
      <div class="contact-list">
        <div v-if="!filteredContacts.length" class="empty-tip" style="padding: 20px 0">未找到买家</div>
        <div v-for="u in filteredContacts" :key="u.userId" class="contact-item" @click="pickContact(u)">
          <el-avatar :size="34">{{ (u.nickname || '喵').slice(0, 1) }}</el-avatar>
          <div>
            <div class="contact-name">{{ u.nickname || ('用户' + u.userId) }}</div>
            <div class="contact-sub">本店买家</div>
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
  socketState, sendSocketPayload, onSocketMessage
} from '../../utils/chatSocket'

const route = useRoute()
const router = useRouter()
const store = useUserStore()

const conversations = ref([])
const isAdminPortal = computed(() => route.path.startsWith('/admin'))
const visibleConversations = computed(() =>
  isAdminPortal.value ? conversations.value.filter((c) => c.kind === 'PLATFORM') : conversations.value
)
const messages = ref([])
const activeKey = ref('')
const activeKind = ref('')
const activeTitle = ref('')
const activePeer = ref(null)
const activeShopId = ref(null)
const activeShopName = ref('')
const activeShopSide = ref(false)
const peerOnline = ref(false)
const input = ref('')
const quickReplies = ['在的，请问有什么可以帮您？', '亲，商品有现货，下单后 48 小时内发出。', '已为您登记，稍后回复处理结果。', '平台仅支持站内下单付款，请勿私下转账。']
const sending = ref(false)
const uploadingImg = ref(false)
const loadingMsgs = ref(false)
const msgBox = ref(null)
const contactsVisible = ref(false)
const contacts = ref([])
const contactKw = ref('')
let unsubscribe = null
let pollTimer = null
let presenceTimer = null

const canMerchantSide = computed(() => route.path.startsWith('/merchant') || store.isPlatformUser || conversations.value.some((c) => c.isShopSide))
const showContacts = computed(() => route.path.startsWith('/merchant') || conversations.value.some((c) => c.kind === 'SHOP' && c.isShopSide))
const showQuickReplies = computed(() => activeShopSide.value)
const pageTitle = computed(() => route.path.startsWith('/merchant') ? '店铺客服' : route.path.startsWith('/admin') ? '平台客服工作台' : '消息聊天')
const emptyText = computed(() => canMerchantSide.value ? '暂无会话，有买家咨询时会出现在这里' : '暂无会话，可联系平台客服')
const emptyTitle = computed(() => canMerchantSide.value ? '暂无买家咨询' : '有问题找平台客服')
const emptySub = computed(() => canMerchantSide.value ? '有客服权限的店员与店主会看到同一批店铺会话' : '账号、订单、退款问题都可以在这里咨询')

const filteredContacts = computed(() => {
  const kw = contactKw.value.trim().toLowerCase()
  if (!kw) return contacts.value
  return contacts.value.filter((u) => String(u.nickname || '').toLowerCase().includes(kw))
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

function previewText (c) {
  if (c.msgType === 'PRODUCT') return '[商品卡片]'
  if (c.msgType === 'ORDER') return '[订单卡片]'
  if (c.msgType === 'IMAGE' || /^\[IMG\]/.test(c.content || '')) return '[图片]'
  return c.content || ''
}

function rawImageUrl (m) {
  const c = String(m.content || '')
  if (/^\[IMG\]/.test(c)) return c.replace('[IMG]', '')
  // 图片消息直接存 URL；文本里的 [IMG] 前缀兼容历史数据
  if (m.msgType === 'IMAGE' && /^(https?:\/\/|\/)/.test(c)) return c
  return ''
}
function imageUrl (m) {
  const raw = rawImageUrl(m)
  return raw ? resolveFileUrl(raw) : ''
}

function orderStatusText (s) {
  return ({
    PENDING_PAYMENT: '待付款', PAID: '待发货', SHIPPED: '待收货', COMPLETED: '已完成',
    REFUND_REQUESTED: '退款中', REFUNDING: '退款中', REFUNDED: '已退款', CANCELLED: '已取消'
  })[s] || s || '-'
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

function resetActive () {
  messages.value = []
  activeKey.value = ''
  activeKind.value = ''
  activeTitle.value = ''
  activePeer.value = null
  activeShopId.value = null
  activeShopName.value = ''
  activeShopSide.value = false
  peerOnline.value = false
}

async function loadConversations () {
  try {
    conversations.value = (await chatApi.conversations()) || []
    if (activeKey.value) {
      const hit = conversations.value.find((c) => c.conversationKey === activeKey.value)
      if (hit) peerOnline.value = !!hit.peerOnline
    }
  } catch (e) { /* 登录失效等由拦截器处理 */ }
}

async function loadMessages () {
  if (!activeKey.value && !activeShopId.value && !activePeer.value) return
  loadingMsgs.value = true
  try {
    const res = await chatApi.messages(activePeer.value || undefined, {
      conversationKey: activeKey.value || undefined,
      shopId: activeShopId.value || undefined,
      page: 1,
      size: 100
    })
    messages.value = (res.list || []).map((m) => ({ ...m, isMine: Number(m.senderId) === Number(store.user?.userId) }))
    if (res.conversationKey) activeKey.value = res.conversationKey
    if (res.peer) {
      activeKind.value = res.peer.kind || activeKind.value
      if (res.peer.peerId) activePeer.value = res.peer.peerId
      if (res.peer.shopId) activeShopId.value = res.peer.shopId
      if (res.peer.shopName) activeShopName.value = res.peer.shopName
      if (res.peer.isShopSide != null) activeShopSide.value = !!res.peer.isShopSide
      const buyerSide = res.peer.kind === 'SHOP' && !res.peer.isShopSide
      if (buyerSide && res.peer.shopName) activeTitle.value = res.peer.shopName
      else if (!activeTitle.value && res.peer.peerName) activeTitle.value = res.peer.peerName
    }
    peerOnline.value = !!res.peerOnline
    scrollToBottom()
    await markActiveRead()
  } catch (e) {
    ElMessage.error(e.message || '加载聊天记录失败')
  } finally {
    loadingMsgs.value = false
  }
}

async function markActiveRead () {
  if (!activeKey.value) return
  try {
    await chatApi.markRead({ conversationKey: activeKey.value })
    const hit = conversations.value.find((c) => c.conversationKey === activeKey.value)
    if (hit) hit.unreadCount = 0
    window.dispatchEvent(new Event('mm:badges-refresh'))
  } catch (e) { /* ignore */ }
}

async function openConversation (c) {
  activeKey.value = c.conversationKey
  activeKind.value = c.kind || ''
  activeTitle.value = c.title || '对方'
  activePeer.value = c.peerId || null
  activeShopId.value = c.shopId || null
  activeShopName.value = c.shopName || ''
  activeShopSide.value = !!c.isShopSide
  peerOnline.value = !!c.peerOnline
  messages.value = []
  await loadMessages()
  await loadConversations()
}

async function openShopConversation (shopId, peerId, productId, orderId, subOrderId) {
  resetActive()
  activeShopId.value = Number(shopId)
  activePeer.value = peerId ? Number(peerId) : null
  activeKind.value = 'SHOP'
  try {
    const c = await chatApi.shopContact(shopId)
    activeShopName.value = c.shopName || ''
    activeTitle.value = c.shopName ? `${c.shopName}客服` : '店铺客服'
    if (!activePeer.value) activePeer.value = c.userId
    await loadMessages()
    if (productId) {
      await chatApi.ensureContext({ shopId: Number(shopId), contextId: Number(productId), contextType: 'PRODUCT' })
      await loadMessages()
    } else if (orderId) {
      await chatApi.ensureContext({ shopId: Number(shopId), contextId: Number(subOrderId || orderId), contextType: 'ORDER', subOrderId: subOrderId ? Number(subOrderId) : undefined })
      await loadMessages()
    }
    if (!activeKey.value) {
      activeKey.value = `SHOP:${shopId}:${store.user?.userId}`
    }
    if (activePeer.value) {
    }
    await loadConversations()
  } catch (e) {
    ElMessage.error(e.message || '暂时无法联系店铺客服')
  }
}

async function startPlatform () {
  try {
    const c = await chatApi.platformContact()
    resetActive()
    activeKey.value = c.conversationKey
    activeKind.value = 'PLATFORM'
    activeTitle.value = '平台客服'
    activePeer.value = c.peerId
    activeShopSide.value = store.isPlatformUser
    await loadMessages()
    await loadConversations()
  } catch (e) {
    ElMessage.error(e.message || '平台客服暂时不可用')
  }
}

async function openLegacyPeer (peerId, name, shopId) {
  resetActive()
  activePeer.value = Number(peerId)
  activeTitle.value = name || '对方'
  activeShopId.value = shopId || null
  await loadMessages()
  if (shopId) activeShopId.value = Number(shopId)
  await loadConversations()
}

function sendText () {
  return send('TEXT')
}

function onComposerKeydown (e) {
  if (e.key !== 'Enter') return
  // Shift+Enter / Ctrl+Enter 保留换行；只有纯 Enter 才发送
  if (e.shiftKey || e.ctrlKey || e.metaKey || e.altKey) return
  e.preventDefault()
  sendText()
}

async function send (msgType = 'TEXT', overrideContent = null) {
  const text = overrideContent == null ? input.value.trim() : String(overrideContent)
  if (!text || sending.value) return
  if (!activeKey.value && !activeShopId.value && !activePeer.value) return
  sending.value = true
  const payload = {
    type: 'CHAT',
    toUserId: activePeer.value || undefined,
    shopId: activeShopId.value || undefined,
    conversationKey: activeKey.value || undefined,
    content: text,
    msgType
  }
  try {
    if (sendSocketPayload(payload)) {
      input.value = ''
      setTimeout(() => { loadConversations() }, 400)
    } else {
      const saved = await chatApi.sendMessage({
        toUserId: activePeer.value || undefined,
        shopId: activeShopId.value || undefined,
        conversationKey: activeKey.value || undefined,
        content: text,
        msgType
      })
      if (saved?.conversationKey) activeKey.value = saved.conversationKey
      appendMessage({ ...saved, isMine: true })
      input.value = ''
      await loadConversations()
    }
  } catch (e) {
    ElMessage.error(e.message || '发送失败')
  } finally {
    sending.value = false
  }
}

async function sendImage (options) {
  if (!activeKey.value && !activeShopId.value) return
  uploadingImg.value = true
  try {
    const url = await uploadImageFile(options.file)
    await send('IMAGE', url)
    options.onSuccess?.(url)
  } catch (e) {
    ElMessage.error(e?.message || '图片发送失败')
    options.onError?.(e)
  } finally {
    uploadingImg.value = false
  }
}

async function onSocketEvent (payload) {
  if (!payload) return
  if (payload.type === 'ERROR') {
    ElMessage.warning(payload.message || '发送失败')
    return
  }
  if (payload.type === 'ACK' && payload.data) {
    const m = payload.data
    if (!activeKey.value && m.conversationKey) activeKey.value = m.conversationKey
    if (m.conversationKey === activeKey.value || Number(m.receiverId) === Number(activePeer.value)) {
      appendMessage({ ...m, isMine: true })
    }
    loadConversations()
    return
  }
  if (payload.type === 'CHAT' && payload.data) {
    const m = payload.data
    if (m.conversationKey === activeKey.value || Number(m.senderId) === Number(activePeer.value)) {
      appendMessage({ ...m, isMine: false })
      if (activeKey.value) {
        chatApi.markRead({ conversationKey: activeKey.value })
          .then(() => window.dispatchEvent(new Event('mm:badges-refresh')))
          .catch(() => {})
        sendSocketPayload({ type: 'READ', conversationKey: activeKey.value })
      }
    }
    loadConversations()
    return
  }
  if (payload.type === 'CONNECTED') {
    if (activeKey.value) loadMessages()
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
  const shopId = conversations.value.find((c) => c.kind === 'SHOP' && c.isShopSide)?.shopId
  if (!shopId) {
    ElMessage.warning('请先从店铺工作台进入客服会话')
    return
  }
  activeKind.value = 'SHOP'
  activeShopId.value = shopId
  activeShopSide.value = true
  activePeer.value = u.userId
  activeTitle.value = u.nickname || `用户${u.userId}`
  activeKey.value = `SHOP:${shopId}:${u.userId}`
  await loadMessages()
  await loadConversations()
}

async function openFromRoute () {
  const q = route.query
  if (q.conversationKey) {
    const hit = conversations.value.find((c) => c.conversationKey === q.conversationKey)
    if (hit) { await openConversation(hit); return }
    resetActive()
    activeKey.value = String(q.conversationKey)
    activeKind.value = activeKey.value.startsWith('PLATFORM:') ? 'PLATFORM' : 'SHOP'
    activeTitle.value = activeKind.value === 'PLATFORM' ? '平台客服' : '店铺客服'
    await loadMessages()
    return
  }
  if (q.platform === '1') { await startPlatform(); return }
  if (q.shopId) {
    await openShopConversation(q.shopId, q.peerId, q.productId, q.orderId, q.subOrderId)
    return
  }
  if (q.peerId) { await openLegacyPeer(q.peerId, q.name, q.shopId) }
}

onMounted(async () => {
  if (!store.user) await store.fetchMe()
  unsubscribe = onSocketMessage(onSocketEvent)
  pollTimer = setInterval(() => {
    if (socketState.value === 'connected') return
    if (activeKey.value || activeShopId.value) loadMessages()
    loadConversations()
  }, 5000)
  presenceTimer = setInterval(() => { loadConversations() }, 8000)
  await loadConversations()
  await openFromRoute()
})

onUnmounted(() => {
  if (unsubscribe) unsubscribe()
  if (pollTimer) { clearInterval(pollTimer); pollTimer = null }
  if (presenceTimer) { clearInterval(presenceTimer); presenceTimer = null }
})
</script>

<style scoped>
.chat-page { max-width: 1180px; margin: 0 auto; padding: 20px 16px 40px; }
.chat-shell { display: flex; height: 680px; background: var(--mm-bg-card); border-radius: var(--mm-radius-lg); overflow: hidden; box-shadow: var(--mm-shadow-2); border: 1px solid var(--mm-border); }
.sidebar { width: 310px; flex: none; border-right: 1px solid var(--mm-bg-subtle); display: flex; flex-direction: column; background: var(--mm-bg-page); }
.side-head { display: flex; align-items: center; justify-content: space-between; padding: 16px 14px 8px; gap: 8px; }
.side-actions { display: flex; gap: 6px; flex-wrap: wrap; justify-content: flex-end; }
.side-title { font-size: 17px; font-weight: 700; color: var(--mm-text-1); white-space: nowrap; }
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
.conv-name { font-size: 14px; font-weight: 600; color: var(--mm-text-1); display: inline-flex; align-items: center; gap: 5px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; max-width: 150px; }
.online-dot { width: 7px; height: 7px; border-radius: 50%; background: var(--mm-color-success); display: inline-block; flex: none; }
.conv-time { font-size: 11px; color: var(--mm-text-3); flex: none; }
.conv-last { font-size: 12px; color: var(--mm-text-2); margin-top: 4px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.shop-tag { display: inline-block; font-size: 11px; color: var(--mm-color-primary); background: var(--mm-color-primary-soft); border-radius: var(--mm-radius-sm); padding: 1px 5px; margin-right: 4px; }
.platform-tag { display: inline-block; font-size: 11px; color: var(--mm-color-warning, #b45309); background: #fff7e6; border-radius: var(--mm-radius-sm); padding: 1px 5px; margin-right: 4px; }
.main { flex: 1; display: flex; flex-direction: column; min-width: 0; background: var(--mm-bg-page); }
.chat-head { padding: 14px 18px; background: var(--mm-bg-card); border-bottom: 1px solid var(--mm-bg-subtle); display: flex; align-items: center; }
.peer-name { font-size: 16px; font-weight: 700; color: var(--mm-text-1); display: flex; align-items: center; gap: 8px; }
.online-tag { font-size: 11px; font-weight: 500; color: var(--mm-color-success); background: var(--mm-color-success-soft); border-radius: 10px; padding: 1px 8px; }
.offline-tag { font-size: 11px; font-weight: 500; color: var(--mm-text-2); background: var(--mm-bg-subtle); border-radius: 10px; padding: 1px 8px; }
.shop-line { font-size: 12px; color: var(--mm-text-3); margin-top: 3px; }
.msg-area { flex: 1; overflow-y: auto; padding: 18px; display: flex; flex-direction: column; gap: 14px; }
.empty-tip { color: var(--mm-text-3); font-size: 13px; text-align: center; margin: auto; }
.msg-row { display: flex; gap: 8px; align-items: flex-start; max-width: 82%; }
.msg-row.mine { flex-direction: row-reverse; align-self: flex-end; }
.msg-avatar { flex: none; background: var(--mm-text-3); color: var(--mm-bg-card); font-size: 13px; }
.msg-row.mine .msg-avatar { background: linear-gradient(135deg, var(--mm-primary-5), var(--mm-color-error)); }
.msg-body { min-width: 0; }
.msg-row.mine .msg-body { text-align: right; }
.msg-meta { font-size: 11px; color: var(--mm-text-3); margin-bottom: 4px; display: flex; gap: 6px; align-items: center; flex-wrap: wrap; }
.msg-row.mine .msg-meta { justify-content: flex-end; }
.msg-bubble { display: inline-block; text-align: left; padding: 9px 13px; border-radius: 14px; background: var(--mm-bg-card); color: var(--mm-text-1); font-size: 14px; line-height: 1.55; box-shadow: 0 1px 4px var(--mm-overlay-soft); white-space: pre-wrap; word-break: break-word; }
.msg-bubble span { white-space: pre-wrap; }
.msg-row.mine .msg-bubble { background: linear-gradient(135deg, var(--mm-primary-5), var(--mm-color-error)); color: var(--mm-bg-card); }
.msg-image { max-width: 240px; max-height: 240px; border-radius: 10px; display: block; cursor: zoom-in; }
.ctx-card { display: flex; gap: 10px; width: 300px; max-width: 100%; padding: 10px; background: var(--mm-bg-card); border: 1px solid var(--mm-border); border-radius: 12px; text-align: left; box-shadow: 0 1px 4px var(--mm-overlay-soft); }
.ctx-card.order { border-left: 3px solid var(--mm-color-primary); }
.ctx-img { width: 72px; height: 72px; border-radius: 8px; object-fit: cover; flex: none; background: var(--mm-bg-subtle); }
.ctx-body { min-width: 0; flex: 1; }
.ctx-name { font-size: 14px; font-weight: 600; color: var(--mm-text-1); line-height: 1.35; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.ctx-price { color: var(--mm-color-price, #e5484d); font-weight: 700; margin-top: 3px; }
.ctx-shop, .ctx-sub { font-size: 11px; color: var(--mm-text-3); margin-top: 3px; }
.ctx-link { display: inline-block; margin-top: 6px; font-size: 12px; color: var(--mm-color-primary); text-decoration: none; }
.risk-tip { margin-top: 6px; max-width: 300px; padding: 7px 9px; border-radius: 8px; background: #fff4e5; color: #a15c00; font-size: 11px; line-height: 1.5; text-align: left; }
.composer { padding: 12px 14px 14px; background: var(--mm-bg-card); border-top: 1px solid var(--mm-bg-subtle); }
.quick-replies { display: flex; gap: 6px; flex-wrap: wrap; margin-bottom: 8px; }
.composer-foot { display: flex; align-items: center; justify-content: space-between; margin-top: 8px; gap: 8px; }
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
  .conv-item { flex: 0 0 auto; max-width: 190px; padding: 8px 10px; border: 1px solid var(--mm-bg-subtle); background: var(--mm-bg-card); }
  .conv-item.active { border-color: var(--mm-primary-5); }
  .conv-main { max-width: 120px; }
  .conv-name { display: block; font-size: 13px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .conv-last, .conv-time { display: none; }
  .conv-avatar { width: 32px !important; height: 32px !important; }
  .main { min-height: 0; }
  .chat-head { padding: 10px 12px; }
  .peer-name { font-size: 14px; }
  .msg-area { padding: 12px; gap: 10px; }
  .msg-row { max-width: 90%; }
  .composer { padding: 8px 10px 10px; }
  .quick-replies { display: flex; gap: 6px; flex-wrap: wrap; margin-bottom: 8px; }
  .composer-foot { gap: 8px; }
  .tip { display: none; }
  .ctx-card { width: 240px; }
}
</style>
