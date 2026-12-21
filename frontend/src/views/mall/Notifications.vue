<template>
  <div class="notify-page">
    <div class="head">
      <h2>消息通知 <el-badge v-if="unread > 0" :value="unread" :max="99" class="badge" /></h2>
      <el-button :disabled="!unread" @click="readAll">全部标为已读</el-button>
    </div>
    <el-skeleton v-if="loading" :rows="5" animated />
    <el-empty v-else-if="!list.length" description="暂时没有新消息" />
    <div v-else class="list">
      <div v-for="n in list" :key="n.id" class="item" :class="{ unread: !n.readFlag }" @click="open(n)">
        <div class="dot" />
        <div class="body">
          <div class="top">
            <span class="title">{{ n.title }}</span>
            <el-tag size="small" effect="plain">{{ typeLabel(n.type) }}</el-tag>
            <span class="time">{{ fmt(n.createdAt) }}</span>
          </div>
          <div class="content">{{ n.content }}</div>
        </div>
      </div>
    </div>
    <div v-if="total > size" class="pager">
      <el-pagination layout="prev, pager, next" :total="total" :page-size="size" :current-page="page" @current-change="(p) => { page = p; load() }" />
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { operationApi } from '../../api'

const router = useRouter()
const list = ref([])
const total = ref(0)
const unread = ref(0)
const page = ref(1)
const size = 10
const loading = ref(false)

function fmt (v) { return v ? String(v).replace('T', ' ').slice(0, 16) : '' }
function typeLabel (t) {
  return { ORDER: '订单', PAYMENT: '支付', SYSTEM: '系统', AFTERSALE: '售后', ACTIVITY: '活动' }[t] || t || '系统'
}
async function load () {
  loading.value = true
  try {
    const res = await operationApi.notifications({ page: page.value, size })
    list.value = res.list || []
    total.value = res.total || 0
    const u = await operationApi.unreadCount()
    unread.value = u.count || 0
  } finally { loading.value = false }
}
async function open (n) {
  if (!n.readFlag) { await operationApi.markRead(n.id); n.readFlag = true; unread.value = Math.max(0, unread.value - 1) }
  if (n.bizType === 'ORDER' && n.bizId) router.push(`/orders/${n.bizId}`)
}
async function readAll () {
  await operationApi.markAllRead()
  list.value.forEach((n) => { n.readFlag = true })
  unread.value = 0
}
onMounted(load)
</script>

<style scoped>
.notify-page { max-width: 860px; margin: 0 auto; padding: 20px 16px 48px; }
.head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; }
.head h2 { margin: 0; font-size: 22px; color: #1f2937; }
.badge { margin-left: 6px; vertical-align: middle; }
.list { background: #fff; border-radius: 12px; box-shadow: 0 2px 12px rgba(15, 23, 42, .06); overflow: hidden; }
.item { display: flex; gap: 12px; padding: 15px 18px; border-bottom: 1px solid #f1f5f9; cursor: pointer; transition: background .15s; }
.item:last-child { border-bottom: none; }
.item:hover { background: #f8fafc; }
.item.unread { background: #fff7f0; }
.dot { width: 8px; height: 8px; border-radius: 50%; background: #cbd5e1; margin-top: 7px; flex: none; }
.item.unread .dot { background: #ff7a45; }
.body { flex: 1; min-width: 0; }
.top { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.title { font-weight: 600; color: #1f2937; }
.time { margin-left: auto; font-size: 12px; color: #94a3b8; }
.content { margin-top: 6px; font-size: 13px; color: #475569; line-height: 1.6; }
.pager { display: flex; justify-content: center; margin-top: 18px; }
@media (max-width: 768px) {
  .notify-page { padding: 14px 12px calc(28px + env(safe-area-inset-bottom)); }
  .head { gap: 10px; flex-wrap: wrap; }
  .head h2 { font-size: 20px; }
  .head :deep(.el-button) { margin-left: auto; }
  .item { padding: 12px 12px; gap: 8px; }
  .top { gap: 4px 8px; }
  .time { margin-left: 0; width: 100%; }
  .content { font-size: 13px; word-break: break-word; }
}
</style>