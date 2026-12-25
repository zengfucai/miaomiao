<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { Search } from '@element-plus/icons-vue'
import { resolveFileUrl } from '../../config'
import { chatApi, orderApi } from '../../api'
import { useBreakpoint } from '../../composables/useBreakpoint'
import MmPrice from '../../components/ui/MmPrice.vue'
import MmButton from '../../components/ui/MmButton.vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmEmpty from '../../components/ui/MmEmpty.vue'
import MmError from '../../components/ui/MmError.vue'

const router = useRouter()

async function contactService (order) {
  const shop = (order.shops || []).find((x) => x.shopId)
  if (!shop) {
    ElMessage.warning('该订单暂无可咨询的店铺客服')
    return
  }
  try {
    const c = await chatApi.shopContact(shop.shopId)
    const q = new URLSearchParams({
      shopId: String(shop.shopId),
      peerId: String(c.userId),
      name: String(c.nickname || ''),
      orderId: String(order.id),
      subOrderId: String(shop.subOrderId)
    })
    router.replace(`/chat?${q.toString()}`)
  } catch (e) {
    ElMessage.error(e.message || '暂时无法联系客服')
  }
}
const { isMobile } = useBreakpoint()
const loading = ref(true)
const error = ref(false)
const orders = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(6)
const status = ref('')
const keyword = ref('')

const tabs = [
  { label: '全部订单', value: '' },
  { label: '待支付', value: 'PENDING_PAYMENT' },
  { label: '待发货', value: 'PAID' },
  { label: '已发货', value: 'SHIPPED' },
  { label: '已完成', value: 'COMPLETED' },
  { label: '已退款', value: 'REFUNDED' },
  { label: '已取消', value: 'CANCELLED' }
]

const statusMeta = {
  PENDING_PAYMENT: { text: '待支付', type: 'warning' },
  PAID: { text: '已支付 · 待发货', type: 'success' },
  SHIPPED: { text: '已发货', type: 'primary' },
  COMPLETED: { text: '已完成', type: 'success' },
  REFUNDED: { text: '已退款', type: 'info' },
  CANCELLED: { text: '已取消', type: 'info' }
}

function specText (spec) {
  if (!spec || typeof spec !== 'object') return ''
  return Object.entries(spec).map(([k, v]) => `${k}：${v}`).join(' / ')
}

async function load () {
  loading.value = true
  error.value = false
  try {
    const res = await orderApi.list({
      status: status.value || undefined,
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size: size.value
    })
    orders.value = res.list || []
    total.value = res.total || 0
  } catch (e) {
    error.value = true
  } finally {
    loading.value = false
  }
}

function changeTab (val) {
  status.value = val
  page.value = 1
  load()
}

function doSearch () {
  page.value = 1
  load()
}

function changePage (p) {
  page.value = p
  load()
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function cancelOrder (order) {
  ElMessageBox.confirm(`确定取消订单 ${order.orderNo} 吗？取消后占用的库存会立即释放。`, '取消订单', {
    type: 'warning',
    confirmButtonText: '确定取消',
    cancelButtonText: '再想想'
  })
    .then(async () => {
      try {
        await orderApi.cancel(order.id)
        ElMessage.success('订单已取消')
        load()
      } catch (e) {
        ElMessage.error(e?.message || '取消订单失败，请稍后再试')
      }
    })
    .catch(() => {})
}

onMounted(load)
</script>

<template>
  <div class="mm-page orders-page">
    <div class="page-head">
      <div>
        <h1 class="page-title">我的订单</h1>
        <div class="mm-muted page-sub">多店铺订单统一结算，按店铺拆分子订单</div>
      </div>
      <div class="head-search">
        <MmButton @click="router.push('/aftersales')">退款/售后</MmButton>
        <MmButton @click="router.push('/addresses')">收货地址</MmButton>
        <el-input
          v-model="keyword"
          placeholder="搜索订单号"
          clearable
          class="order-search-input"
          @keyup.enter="doSearch"
          @clear="doSearch"
        >
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <MmButton type="primary" @click="doSearch">搜索</MmButton>
      </div>
    </div>

    <!-- 状态筛选 -->
    <div class="tab-card">
      <div class="status-tabs">
        <button
          v-for="t in tabs"
          :key="t.value"
          type="button"
          class="status-tab"
          :class="{ active: status === t.value }"
          @click="changeTab(t.value)"
        >
          {{ t.label }}
        </button>
      </div>
    </div>

    <!-- 加载中：骨架屏 -->
    <MmSkeleton v-if="loading" type="list" :count="3" />

    <!-- 加载失败：错误重试 -->
    <div v-else-if="error" class="state-card">
      <MmError title="订单加载失败了" description="网络好像开小差了，点一下再试试" @retry="load" />
    </div>

    <!-- 空状态 -->
    <div v-else-if="!orders.length" class="state-card">
      <MmEmpty icon="document" title="暂无相关订单" description="去商城逛逛，发现喜欢的商品吧">
        <MmButton type="primary" @click="router.push('/products')">去逛逛</MmButton>
      </MmEmpty>
    </div>

    <!-- 订单列表 -->
    <template v-else>
      <div class="order-list">
        <div v-for="o in orders" :key="o.id" class="order-card">
          <div class="order-head">
            <div class="order-meta">
              <span class="order-no">订单号：{{ o.orderNo }}</span>
              <span class="order-time">{{ o.createdAt?.replace('T', ' ') }}</span>
            </div>
            <span class="status-tag" :class="`st-${statusMeta[o.status]?.type || 'info'}`">
              {{ statusMeta[o.status]?.text || o.statusText }}
            </span>
          </div>

          <div class="order-body" @click="router.push(`/orders/${o.id}`)">
            <div v-for="shop in o.shops" :key="shop.subOrderId" class="shop-row">
              <div class="shop-label"><span aria-hidden="true"></span> {{ shop.shopName }}</div>
              <div class="shop-goods">
                <div v-for="it in shop.items" :key="it.id" class="mini-item">
                  <div class="mini-img">
                    <img v-if="it.imageUrl" :src="resolveFileUrl(it.imageUrl)" :alt="it.spuName" loading="lazy" decoding="async" />
                    <span v-else aria-hidden="true">🐱</span>
                  </div>
                  <div class="mini-info">
                    <div class="mini-name">{{ it.spuName }}</div>
                    <div class="mini-spec">
                      <span v-if="specText(it.spec)">{{ specText(it.spec) }}</span>
                      <span v-else>默认规格</span>
                      <span v-if="it.productType === 'VIRTUAL'" class="virtual-chip">虚拟</span>
                    </div>
                  </div>
                  <div class="mini-price">¥{{ Number(it.unitPrice).toFixed(2) }} × {{ it.quantity }}</div>
                </div>
              </div>
            </div>
          </div>

          <div class="order-foot">
            <div class="foot-summary">
              <span class="fs-meta">共 {{ o.totalQuantity }} 件 · 货款 ¥{{ Number(o.goodsAmount).toFixed(2) }} · 运费 ¥{{ Number(o.freightAmount).toFixed(2) }}</span>
              <span v-if="Number(o.refundedAmount || 0) > 0" class="refunded">已退款 ¥{{ Number(o.refundedAmount).toFixed(2) }}</span>
              <span class="payable">
                <span class="payable-label">实付/应付</span>
                <MmPrice :value="o.payableAmount" size="md" />
              </span>
            </div>
            <div class="foot-actions">
              <MmButton v-if="o.status === 'PENDING_PAYMENT'" @click="cancelOrder(o)">取消订单</MmButton>
              <MmButton v-if="o.status === 'PENDING_PAYMENT'" type="primary" @click="router.push(`/orders/${o.id}`)">去支付</MmButton>
              <MmButton v-else @click="router.push(`/orders/${o.id}`)">查看详情</MmButton>
              <MmButton v-if="(o.shops || []).length" @click="contactService(o)">联系客服</MmButton>
            </div>
          </div>
        </div>
      </div>

      <div class="mm-pagination" v-if="total > size">
        <el-pagination
          :current-page="page"
          :page-size="size"
          :total="total"
          :small="isMobile"
          :pager-count="isMobile ? 5 : 7"
          layout="total, prev, pager, next"
          background
          @current-change="changePage"
        />
      </div>
    </template>
  </div>
</template>

<style scoped>
.orders-page {
  padding-top: var(--mm-space-4);
}

.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: var(--mm-space-3);
  margin-bottom: var(--mm-space-4);
}

.page-head .page-title {
  margin-bottom: var(--mm-space-1);
}

.page-sub {
  font-size: var(--mm-font-xs);
}

.head-search {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--mm-space-2);
}

.order-search-input {
  width: 220px;
}

.tab-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
  padding: var(--mm-space-2) var(--mm-space-3);
  margin-bottom: var(--mm-space-4);
}

.status-tabs {
  display: flex;
  gap: var(--mm-space-1);
  overflow-x: auto;
  scrollbar-width: none;
}

.status-tabs::-webkit-scrollbar {
  display: none;
}

.status-tab {
  flex-shrink: 0;
  border: none;
  background: transparent;
  color: var(--mm-text-2);
  font-size: var(--mm-font-sm);
  font-weight: 500;
  padding: var(--mm-space-2) var(--mm-space-3);
  min-height: var(--mm-control-h-pc);
  border-radius: var(--mm-radius-sm);
  cursor: pointer;
  white-space: nowrap;
  transition: color var(--mm-transition), background-color var(--mm-transition);
}

.status-tab:hover {
  color: var(--mm-color-primary);
}

.status-tab.active {
  color: var(--mm-color-primary);
  background: var(--mm-color-primary-soft);
  font-weight: 600;
}

.state-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-md);
  box-shadow: var(--mm-shadow-1);
  padding: var(--mm-space-4);
  min-height: 240px;
}

.order-list {
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-3);
}

.order-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
  overflow: hidden;
  transition: box-shadow var(--mm-transition);
}

.order-card:hover {
  box-shadow: var(--mm-shadow-hover);
}

.order-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--mm-space-2);
  padding: var(--mm-space-3) var(--mm-space-4);
  border-bottom: 1px solid var(--mm-border);
}

.order-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--mm-space-1) var(--mm-space-3);
  min-width: 0;
}

.order-no {
  font-size: var(--mm-font-sm);
  font-weight: 600;
  color: var(--mm-text-1);
}

.order-time {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

.status-tag {
  flex-shrink: 0;
  padding: 2px var(--mm-space-2);
  border-radius: var(--mm-radius-sm);
  font-size: var(--mm-font-xs);
  font-weight: 600;
}

.st-warning {
  color: var(--mm-color-warning);
  background: var(--mm-color-warning-soft);
}

.st-primary {
  color: var(--mm-color-primary);
  background: var(--mm-color-primary-soft);
}

.st-success {
  color: var(--mm-color-success);
  background: var(--mm-color-success-soft);
}

.st-info {
  color: var(--mm-text-2);
  background: var(--mm-bg-subtle);
}

.order-body {
  padding: var(--mm-space-3) var(--mm-space-4);
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-3);
  cursor: pointer;
}

.shop-row {
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-2);
}

.shop-label {
  font-size: var(--mm-font-xs);
  font-weight: 600;
  color: var(--mm-text-2);
}

.shop-goods {
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-2);
}

.mini-item {
  display: flex;
  align-items: center;
  gap: var(--mm-space-3);
}

.mini-img {
  width: 56px;
  height: 56px;
  flex-shrink: 0;
  aspect-ratio: 1 / 1;
  border-radius: var(--mm-radius-sm);
  overflow: hidden;
  background: var(--mm-bg-subtle);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 24px;
  color: var(--mm-text-3);
}

.mini-img img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.mini-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.mini-name {
  font-size: var(--mm-font-sm);
  color: var(--mm-text-1);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.mini-spec {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--mm-space-1);
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

.virtual-chip {
  padding: 0 var(--mm-space-1);
  border-radius: var(--mm-radius-sm);
  background: var(--mm-color-accent-soft);
  color: var(--mm-color-accent);
  font-size: var(--mm-font-xs);
}

.mini-price {
  flex-shrink: 0;
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
  white-space: nowrap;
}

.order-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: var(--mm-space-3);
  padding: var(--mm-space-3) var(--mm-space-4);
  background: var(--mm-bg-page);
}

.foot-summary {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: var(--mm-space-1) var(--mm-space-3);
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
}

.fs-meta {
  color: var(--mm-text-3);
}

.refunded {
  color: var(--mm-color-success);
}

.payable {
  display: inline-flex;
  align-items: baseline;
  gap: var(--mm-space-1);
}

.payable-label {
  color: var(--mm-text-2);
}

.foot-actions {
  display: flex;
  gap: var(--mm-space-2);
  margin-left: auto;
}

@media (max-width: 767px) {
  .orders-page {
    padding-top: var(--mm-space-3);
  }

  .page-sub {
    display: none;
  }

  .head-search {
    width: 100%;
  }

  .order-search-input {
    flex: 1;
    min-width: 140px;
    width: auto;
  }

  .status-tab {
    min-height: var(--mm-control-h);
  }

  .order-head {
    padding: var(--mm-space-3);
  }

  .order-body {
    padding: var(--mm-space-3);
  }

  .order-foot {
    padding: var(--mm-space-3);
    flex-direction: column;
    align-items: stretch;
  }

  .foot-actions {
    width: 100%;
    margin-left: 0;
  }

  .foot-actions > :deep(.mm-btn) {
    flex: 1;
  }
}
</style>