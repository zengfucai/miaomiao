<script setup>
import { onMounted, reactive, ref } from 'vue'
import { adminApi } from '../../api'
import { formatTime } from '../../utils/format'

const loading = ref(true)
const rows = ref([])
const total = ref(0)
const query = reactive({ keyword: '', status: '', page: 1, size: 20 })
const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref(null)
const statusText = { PENDING_PAYMENT: '待支付', PAID: '待发货', SHIPPED: '已发货', COMPLETED: '已完成', CANCELLED: '已取消', REFUNDED: '已退款', CLOSED: '已关闭' }

async function load () {
  loading.value = true
  try {
    const data = await adminApi.orders({ ...query, keyword: query.keyword || undefined, status: query.status || undefined })
    rows.value = data.list || []
    total.value = data.total || 0
  } finally {
    loading.value = false
  }
}
function search () { query.page = 1; load() }
async function openDetail (row) {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  try { detail.value = await adminApi.orderDetail(row.id) } finally { detailLoading.value = false }
}
onMounted(load)
</script>

<template>
  <div>
    <div class="page-head">
      <div><h2 class="mm-title">订单管理</h2><div class="mm-muted">查询平台全部订单、查看订单明细与物流信息</div></div>
      <el-button :loading="loading" @click="load">刷新</el-button>
    </div>
    <div class="mm-card" style="padding: 16px; margin-bottom: 16px; display: flex; gap: 10px; flex-wrap: wrap">
      <el-input v-model="query.keyword" placeholder="订单号 / 用户名 / 昵称" clearable style="width: 260px" @keyup.enter="search" />
      <el-select v-model="query.status" placeholder="全部状态" clearable style="width: 150px" @change="search">
        <el-option v-for="(label, key) in statusText" :key="key" :label="label" :value="key" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
    </div>
    <div class="mm-card" style="padding: 16px">
      <el-table v-loading="loading" :data="rows" style="width: 100%" empty-text="暂无订单">
        <el-table-column prop="orderNo" label="订单号" min-width="190" />
        <el-table-column label="买家" min-width="150"><template #default="{ row }">{{ row.nickname || row.username }}（ID {{ row.userId }}）</template></el-table-column>
        <el-table-column label="状态" width="110"><template #default="{ row }">{{ statusText[row.status] || row.status }}</template></el-table-column>
        <el-table-column label="应付金额" width="120" align="right"><template #default="{ row }">¥{{ Number(row.payableAmount || 0).toFixed(2) }}</template></el-table-column>
        <el-table-column label="商品数" width="90" align="center"><template #default="{ row }">{{ row.itemCount }}</template></el-table-column>
        <el-table-column label="下单时间" width="180"><template #default="{ row }">{{ formatTime(row.createdAt) }}</template></el-table-column>
        <el-table-column label="操作" width="100" fixed="right"><template #default="{ row }"><el-button link type="primary" @click="openDetail(row)">查看详情</el-button></template></el-table-column>
      </el-table>
      <div style="margin-top: 16px; display: flex; justify-content: flex-end">
        <el-pagination v-model:current-page="query.page" :page-size="query.size" :total="total" layout="total, prev, pager, next" @current-change="load" />
      </div>
    </div>
    <el-drawer v-model="detailVisible" title="订单详情" size="680px">
      <div v-loading="detailLoading">
        <template v-if="detail">
          <el-descriptions :column="2" border>
            <el-descriptions-item label="订单号">{{ detail.order.order_no }}</el-descriptions-item>
            <el-descriptions-item label="状态">{{ statusText[detail.order.status] || detail.order.status }}</el-descriptions-item>
            <el-descriptions-item label="买家">{{ detail.order.nickname || detail.order.username }}</el-descriptions-item>
            <el-descriptions-item label="应付金额">¥{{ Number(detail.order.payable_amount || 0).toFixed(2) }}</el-descriptions-item>
            <el-descriptions-item label="收货人">{{ detail.order.receiver_name }} {{ detail.order.receiver_phone }}</el-descriptions-item>
            <el-descriptions-item label="收货地址">{{ detail.order.receiver_region }} {{ detail.order.receiver_address }}</el-descriptions-item>
            <el-descriptions-item label="下单时间" :span="2">{{ formatTime(detail.order.created_at) }}</el-descriptions-item>
          </el-descriptions>
          <div v-for="sub in detail.subs" :key="sub.id" class="mm-card" style="padding: 14px; margin-top: 14px">
            <div style="font-weight: 700; margin-bottom: 8px">子订单 {{ sub.sub_order_no }} · {{ statusText[sub.status] || sub.status }}</div>
            <div v-for="it in sub.items" :key="it.id" style="display: flex; justify-content: space-between; padding: 4px 0">
              <span>{{ it.spu_name }} × {{ it.quantity }}</span><span>¥{{ Number(it.paid_amount || it.subtotal_amount || 0).toFixed(2) }}</span>
            </div>
            <div v-for="d in sub.deliveries" :key="d.id" style="margin-top: 8px; color: #666">物流：{{ d.carrier }} {{ d.tracking_no }}</div>
          </div>
        </template>
      </div>
    </el-drawer>
  </div>
</template>