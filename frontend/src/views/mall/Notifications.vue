<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { operationApi } from '../../api'
import { useBreakpoint } from '../../composables/useBreakpoint'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmEmpty from '../../components/ui/MmEmpty.vue'
import MmError from '../../components/ui/MmError.vue'
import MmButton from '../../components/ui/MmButton.vue'

const router = useRouter()
const { isMobile } = useBreakpoint()

const list = ref([])
const total = ref(0)
const unread = ref(0)
const page = ref(1)
const size = 10
const loading = ref(false)
const error = ref(false)
const marking = ref(false)

function fmt (v) { return v ? String(v).replace('T', ' ').slice(0, 16) : '' }
function typeLabel (t) {
  return { ORDER: '订单', PAYMENT: '支付', SYSTEM: '系统', AFTERSALE: '售后', ACTIVITY: '活动' }[t] || t || '系统'
}

async function load () {
  loading.value = true
  error.value = false
  try {
    const res = await operationApi.notifications({ page: page.value, size })
    list.value = res.list || []
    total.value = res.total || 0
    const u = await operationApi.unreadCount()
    unread.value = u.count || 0
  } catch (e) {
    error.value = true
  } finally {
    loading.value = false
  }
}

async function open (n) {
  try {
    if (!n.readFlag) {
      await operationApi.markRead(n.id)
      n.readFlag = true
      unread.value = Math.max(0, unread.value - 1)
    }
  } catch (e) {
    ElMessage.error('标记已读失败，请稍后再试')
  }
  if (n.bizType === 'ORDER' && n.bizId) router.push(`/orders/${n.bizId}`)
}

async function readAll () {
  if (marking.value) return
  marking.value = true
  try {
    await operationApi.markAllRead()
    list.value.forEach((n) => { n.readFlag = true })
    unread.value = 0
    ElMessage.success('全部标为已读')
  } catch (e) {
    ElMessage.error('操作失败，请稍后再试')
  } finally {
    marking.value = false
  }
}

function changePage (p) {
  page.value = p
  load()
}

onMounted(load)
</script>

<template>
  <div class="notify-page">
    <div class="head">
      <h1 class="page-title">消息通知</h1>
      <MmButton size="sm" :disabled="!unread || loading" :loading="marking" @click="readAll">全部标为已读{{ unread ? ` (${unread})` : '' }}</MmButton>
    </div>

    <!-- 加载中：骨架屏 -->
    <MmSkeleton v-if="loading" type="list" :count="4" />

    <!-- 加载失败：错误重试 -->
    <div v-else-if="error" class="state-card">
      <MmError title="消息加载失败了" description="网络好像开小差了，点一下再试试" @retry="load" />
    </div>

    <!-- 空状态 -->
    <div v-else-if="!list.length" class="state-card">
      <MmEmpty icon="🔔" title="暂时没有新消息" description="有订单、支付或售后动态时，会第一时间通知你" />
    </div>

    <!-- 列表 -->
    <div v-else class="list">
      <button
        v-for="n in list"
        :key="n.id"
        type="button"
        class="item"
        :class="{ unread: !n.readFlag }"
        @click="open(n)"
      >
        <span class="dot" aria-hidden="true"></span>
        <span class="body">
          <span class="top">
            <span class="title">{{ n.title }}</span>
            <span class="type-tag">{{ typeLabel(n.type) }}</span>
            <span class="time">{{ fmt(n.createdAt) }}</span>
          </span>
          <span class="content">{{ n.content }}</span>
        </span>
      </button>
    </div>

    <div v-if="total > size && !loading && !error" class="pager">
      <el-pagination
        layout="prev, pager, next"
        :total="total"
        :page-size="size"
        :current-page="page"
        :small="isMobile"
        :pager-count="isMobile ? 5 : 7"
        @current-change="changePage"
      />
    </div>
  </div>
</template>

<style scoped>
.notify-page {
  max-width: 860px;
  margin: 0 auto;
  padding: var(--mm-space-4) var(--mm-space-4) var(--mm-space-5);
}

.head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: var(--mm-space-3);
  margin-bottom: var(--mm-space-4);
}

.head .page-title {
  margin: 0;
}

.state-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-md);
  box-shadow: var(--mm-shadow-1);
  min-height: 240px;
}

.list {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-md);
  box-shadow: var(--mm-shadow-1);
  overflow: hidden;
}

.item {
  display: flex;
  gap: var(--mm-space-3);
  width: 100%;
  padding: var(--mm-space-4);
  border: none;
  border-bottom: 1px solid var(--mm-border);
  background: transparent;
  text-align: left;
  cursor: pointer;
  transition: background var(--mm-transition);
  min-height: var(--mm-control-h);
}

.item:last-child {
  border-bottom: none;
}

.item:hover {
  background: var(--mm-bg-page);
}

.item.unread {
  background: var(--mm-color-primary-softer);
}

.dot {
  width: 8px;
  height: 8px;
  border-radius: var(--mm-radius-circle);
  background: var(--mm-text-3);
  margin-top: var(--mm-space-2);
  flex: none;
}

.item.unread .dot {
  background: var(--mm-color-primary);
}

.body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-1);
}

.top {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  flex-wrap: wrap;
}

.title {
  font-size: var(--mm-font-sm);
  font-weight: 600;
  color: var(--mm-text-1);
}

.type-tag {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
  background: var(--mm-bg-subtle);
  border-radius: var(--mm-radius-sm);
  padding: 0 var(--mm-space-2);
}

.time {
  margin-left: auto;
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

.content {
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
  line-height: 1.6;
  word-break: break-word;
}

.pager {
  display: flex;
  justify-content: center;
  margin-top: var(--mm-space-4);
}

@media (max-width: 767px) {
  .notify-page {
    padding: var(--mm-space-3) var(--mm-space-3) calc(var(--mm-space-5) + var(--mm-tabbar-h));
  }

  .item {
    padding: var(--mm-space-3);
    gap: var(--mm-space-2);
  }

  .time {
    margin-left: 0;
    width: 100%;
  }
}
</style>