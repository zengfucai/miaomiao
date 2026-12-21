<script setup>
import { resolveFileUrl } from '../../config'
import { onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, ShoppingBag } from '@element-plus/icons-vue'
import { orderApi } from '../../api'

const router = useRouter()
const loading = ref(true)
const orders = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(6)
const status = ref('')
const keyword = ref('')

const tabs = [
  { label: '全部订单', value: '' },
  { label: '待支付', value: 'PENDING_PAYMENT' },
  { label: '转账审核中', value: 'PAYMENT_REVIEW' },
  { label: '待发货', value: 'PAID' },
  { label: '已发货', value: 'SHIPPED' },
  { label: '已完成', value: 'COMPLETED' },
  { label: '已退款', value: 'REFUNDED' },
  { label: '已取消', value: 'CANCELLED' }
]

const statusMeta = {
  PENDING_PAYMENT: { text: '待支付', type: 'warning' },
  PAYMENT_REVIEW: { text: '线下转账审核中', type: 'primary' },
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
  try {
    const res = await orderApi.list({
      status: status.value || undefined,
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size: size.value
    })
    orders.value = res.list || []
    total.value = res.total || 0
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

function cancelOrder (order) {
  ElMessageBox.confirm(`确定取消订单 ${order.orderNo} 吗？取消后占用的库存会立即释放。`, '取消订单', {
    type: 'warning',
    confirmButtonText: '确定取消',
    cancelButtonText: '再想想'
  })
    .then(async () => {
      await orderApi.cancel(order.id)
      ElMessage.success('订单已取消')
      load()
    })
    .catch(() => {})
}

watch(page, load)
onMounted(load)
</script>

<template>
  <div class="mm-page orders-page">
    <div class="page-head">
      <div>
        <h1 class="page-title">📦 我的订单</h1>
        <div class="mm-muted">多店铺订单统一结算，按店铺拆分子订单</div>
      </div>
      <div class="head-search">
        <el-button @click="router.push('/aftersales')">🛡️ 退款/售后</el-button>
        <el-button @click="router.push('/addresses')">收货地址</el-button>
        <el-input v-model="keyword" placeholder="搜索订单号" clearable style="width: 220px" @keyup.enter="doSearch" @clear="doSearch">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-button @click="doSearch">搜索</el-button>
      </div>
    </div>

    <div class="mm-card tab-card">
      <div class="status-tabs">
        <button
          v-for="t in tabs"
          :key="t.value"
          class="status-tab"
          :class="{ active: status === t.value }"
          @click="changeTab(t.value)"
        >
          {{ t.label }}
        </button>
      </div>
    </div>

    <div v-if="loading" class="mm-card" style="min-height: 220px" v-loading="true"></div>

    <div v-else-if="!orders.length" class="mm-card empty-box">
      <div class="empty-emoji">🧾</div>
      <div class="empty-title">暂无相关订单</div>
      <div class="mm-muted">去商城逛逛，发现喜欢的商品吧</div>
      <el-button type="primary" round style="margin-top: 16px" @click="router.push('/products')">去逛逛</el-button>
    </div>

    <template v-else>
      <div v-for="o in orders" :key="o.id" class="mm-card order-card">
        <div class="order-head">
          <div class="order-meta">
            <span class="order-no">订单号：{{ o.orderNo }}</span>
            <span class="order-time">{{ o.createdAt?.replace('T', ' ') }}</span>
          </div>
          <el-tag :type="statusMeta[o.status]?.type || 'info'" effect="light" round>
            {{ statusMeta[o.status]?.text || o.statusText }}
          </el-tag>
        </div>

        <div class="order-body" @click="router.push(`/orders/${o.id}`)">
          <div v-for="shop in o.shops" :key="shop.subOrderId" class="shop-row">
            <div class="shop-label">🏪 {{ shop.shopName }}</div>
            <div class="shop-goods">
              <div v-for="it in shop.items" :key="it.id" class="mini-item">
                <div class="mini-img">
                  <img v-if="it.imageUrl" :src="resolveFileUrl(it.imageUrl)" :alt="it.spuName" />
                  <span v-else>🐱</span>
                </div>
                <div class="mini-info">
                  <div class="mini-name">{{ it.spuName }}</div>
                  <div class="mini-spec">
                    <span v-if="specText(it.spec)">{{ specText(it.spec) }}</span>
                    <span v-else class="mm-muted">默认规格</span>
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
            共 {{ o.totalQuantity }} 件 · 货款 ¥{{ Number(o.goodsAmount).toFixed(2) }} · 运费 ¥{{ Number(o.freightAmount).toFixed(2) }}
            <span v-if="Number(o.refundedAmount || 0) > 0" class="refunded">已退款 ¥{{ Number(o.refundedAmount).toFixed(2) }}</span>
            <span class="payable">实付/应付 <b>¥{{ Number(o.payableAmount).toFixed(2) }}</b></span>
          </div>
          <div class="foot-actions">
            <el-button v-if="o.status === 'PENDING_PAYMENT'" @click="cancelOrder(o)">取消订单</el-button>
            <el-button v-if="o.status === 'PENDING_PAYMENT'" type="primary" round @click="router.push(`/orders/${o.id}`)">
              去支付
            </el-button>
            <el-button v-else @click="router.push(`/orders/${o.id}`)">查看详情</el-button>
          </div>
        </div>
      </div>

      <div class="mm-pagination">
        <el-pagination
          v-model:current-page="page"
          :page-size="size"
          :total="total"
          layout="total, prev, pager, next"
          background
        />
      </div>
    </template>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 12px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}
.page-title {
  margin: 0 0 6px;
  font-size: 24px;
}
.head-search {
  display: flex;
  gap: 8px;
}
.tab-card {
  padding: 10px 14px;
  margin-bottom: 16px;
}
.status-tabs {
  display: flex;
  gap: 6px;
  overflow-x: auto;
}
.status-tab {
  border: none;
  background: transparent;
  padding: 8px 16px;
  border-radius: 999px;
  cursor: pointer;
  font-size: 14px;
  color: var(--mm-text-secondary);
  white-space: nowrap;
  transition: all 0.2s;
  font-family: inherit;
}
.status-tab:hover {
  color: var(--mm-primary);
  background: var(--mm-primary-soft);
}
.status-tab.active {
  background: var(--mm-primary);
  color: #fff;
  font-weight: 600;
}
.empty-box {
  text-align: center;
  padding: 54px 20px;
}
.empty-emoji {
  font-size: 42px;
  margin-bottom: 8px;
}
.empty-title {
  font-size: 17px;
  font-weight: 600;
  margin-bottom: 6px;
}
.order-card {
  padding: 0;
  overflow: hidden;
}
.order-card + .order-card {
  margin-top: 14px;
}
.order-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  padding: 12px 18px;
  background: #fafbfc;
  border-bottom: 1px solid var(--mm-border);
  flex-wrap: wrap;
}
.order-meta {
  display: flex;
  gap: 14px;
  align-items: center;
  flex-wrap: wrap;
  font-size: 13px;
}
.order-no {
  font-weight: 600;
  color: var(--mm-text);
}
.order-time {
  color: var(--mm-text-secondary);
}
.order-body {
  padding: 6px 18px;
  cursor: pointer;
}
.shop-row {
  padding: 10px 0;
}
.shop-row + .shop-row {
  border-top: 1px dashed var(--mm-border);
}
.shop-label {
  font-size: 13px;
  font-weight: 600;
  margin-bottom: 8px;
  color: var(--mm-text-secondary);
}
.shop-goods {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.mini-item {
  display: flex;
  align-items: center;
  gap: 12px;
}
.mini-img {
  width: 52px;
  height: 52px;
  border-radius: 8px;
  overflow: hidden;
  background: #f5f6f8;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
}
.mini-img img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.mini-info {
  flex: 1;
  min-width: 0;
}
.mini-name {
  font-size: 14px;
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.mini-spec {
  margin-top: 3px;
  font-size: 12px;
  color: var(--mm-text-secondary);
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.virtual-chip {
  background: #eef6ff;
  color: #3b82f6;
  padding: 1px 6px;
  border-radius: 4px;
  font-size: 11px;
}
.mini-price {
  font-size: 13px;
  color: var(--mm-text-secondary);
  white-space: nowrap;
}
.order-foot {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  padding: 12px 18px;
  border-top: 1px solid var(--mm-border);
}
.foot-summary {
  font-size: 13px;
  color: var(--mm-text-secondary);
}
.refunded {
  margin-left: 10px;
  color: #d94b4b;
}
.payable {
  margin-left: 10px;
  color: var(--mm-text);
}
.payable b {
  color: var(--mm-primary);
  font-size: 19px;
}
.foot-actions {
  display: flex;
  gap: 8px;
}

@media (max-width: 768px) {
  .page-title {
    font-size: 20px;
  }

  .head-search {
    width: 100%;
    flex-wrap: wrap;
  }

  .head-search .el-input {
    flex: 1 1 160px;
    width: auto !important;
    min-width: 0;
  }

  .head-search .el-button {
    margin-left: 0;
  }

  .tab-card {
    padding: 8px 10px;
    margin-bottom: 12px;
  }

  .status-tabs {
    scrollbar-width: none;
    -webkit-overflow-scrolling: touch;
  }

  .status-tabs::-webkit-scrollbar {
    display: none;
  }

  .order-head {
    padding: 10px 12px;
  }

  .order-meta {
    gap: 4px 10px;
    font-size: 12px;
  }

  .order-body {
    padding: 4px 12px;
  }

  .mini-item {
    gap: 10px;
  }

  .mini-img {
    width: 46px;
    height: 46px;
  }

  .mini-name {
    font-size: 13px;
  }

  .mini-price {
    font-size: 12px;
  }

  .order-foot {
    padding: 10px 12px;
  }

  .foot-summary {
    width: 100%;
    font-size: 12px;
    line-height: 1.7;
  }

  .payable {
    display: block;
    margin-left: 0;
  }

  .foot-actions {
    width: 100%;
    justify-content: flex-end;
  }

  .foot-actions :deep(.el-button) {
    margin-left: 0;
  }
}
</style>