<script setup>
import { onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { adminPaymentApi } from '../../api'

const loading = ref(true)
const rows = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const status = ref('PENDING')
const actingId = ref(null)

const tabs = [
  { label: '待审核', value: 'PENDING' },
  { label: '已通过', value: 'SUCCESS' },
  { label: '已驳回', value: 'FAILED' },
  { label: '全部', value: '' }
]

const payStatusMeta = {
  PENDING: { text: '待审核', type: 'warning' },
  SUCCESS: { text: '已通过', type: 'success' },
  FAILED: { text: '已驳回', type: 'danger' },
  CANCELLED: { text: '已取消', type: 'info' }
}
const orderStatusText = {
  PENDING_PAYMENT: '待支付',
  PAYMENT_REVIEW: '审核中',
  PAID: '已支付',
  CANCELLED: '已取消'
}

async function load () {
  loading.value = true
  try {
    const res = await adminPaymentApi.offlineList({
      status: status.value || undefined,
      page: page.value,
      size: size.value
    })
    rows.value = res.list || []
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

function approve (row) {
  ElMessageBox.confirm(
    `确认已收到付款人「${row.payerName}」的转账 ¥${Number(row.amount).toFixed(2)}（流水号 ${row.channelTxnNo}）吗？确认后订单将标记为已支付并确认库存/发放卡密。`,
    '确认收款',
    { type: 'warning', confirmButtonText: '确认到账', cancelButtonText: '取消' }
  )
    .then(async () => {
      actingId.value = row.id
      try {
        await adminPaymentApi.approve(row.id)
        ElMessage.success('已确认收款，订单支付成功')
        await load()
      } finally {
        actingId.value = null
      }
    })
    .catch(() => {})
}

function reject (row) {
  ElMessageBox.prompt('请填写驳回原因（买家可见），驳回后订单将恢复为待支付，买家可重新支付或提交新的转账凭证。', '驳回线下转账', {
    confirmButtonText: '确认驳回',
    cancelButtonText: '取消',
    inputType: 'textarea',
    inputPlaceholder: '如：未查询到对应金额到账 / 流水号有误',
    inputValidator: (v) => {
      if (!v || v.trim().length < 2) return '驳回原因至少 2 个字符'
      if (v.trim().length > 200) return '驳回原因不能超过 200 个字符'
      return true
    }
  })
    .then(async ({ value }) => {
      actingId.value = row.id
      try {
        await adminPaymentApi.reject(row.id, value.trim())
        ElMessage.success('已驳回该转账凭证')
        await load()
      } finally {
        actingId.value = null
      }
    })
    .catch(() => {})
}

watch(page, load)
onMounted(load)
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <h2 class="mm-title" style="margin-bottom: 6px">🏦 线下转账审核</h2>
        <div class="mm-muted">核对买家提交的转账凭证，确认到账后通过；驳回后订单恢复待支付并重新计时</div>
      </div>
      <el-button :icon="Refresh" @click="load">刷新</el-button>
    </div>

    <div class="mm-card filter-card">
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

    <div class="mm-card table-card">
      <el-table :data="rows" v-loading="loading" style="width: 100%" empty-text="暂无线下转账记录">
        <el-table-column label="支付单号 / 订单号" min-width="230">
          <template #default="{ row }">
            <div class="mono strong">{{ row.paymentNo }}</div>
            <div class="mono muted">{{ row.orderNo }}</div>
          </template>
        </el-table-column>
        <el-table-column label="买家" min-width="120">
          <template #default="{ row }">
            <div>{{ row.buyerName }}</div>
            <div class="muted">订单：{{ orderStatusText[row.orderStatus] || row.orderStatus }}</div>
          </template>
        </el-table-column>
        <el-table-column label="付款人 / 流水号" min-width="200">
          <template #default="{ row }">
            <div class="strong">{{ row.payerName || '-' }}</div>
            <div class="mono muted">{{ row.channelTxnNo || '-' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="转账金额" width="120" align="right">
          <template #default="{ row }">
            <span class="amount">¥{{ Number(row.amount).toFixed(2) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="备注 / 提交时间" min-width="190">
          <template #default="{ row }">
            <div class="remark">{{ row.remark || '无备注' }}</div>
            <div class="muted">{{ row.createdAt?.replace('T', ' ') }}</div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="payStatusMeta[row.status]?.type || 'info'" size="small" effect="light" round>
              {{ payStatusMeta[row.status]?.text || row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="审核意见" min-width="160">
          <template #default="{ row }">
            <div v-if="row.reviewRemark" class="remark">{{ row.reviewRemark }}</div>
            <span v-else class="muted">-</span>
            <div v-if="row.reviewedAt" class="muted">{{ row.reviewedAt.replace('T', ' ') }}</div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="170" fixed="right">
          <template #default="{ row }">
            <template v-if="row.status === 'PENDING' && row.orderStatus === 'PAYMENT_REVIEW'">
              <el-button type="success" size="small" :loading="actingId === row.id" @click="approve(row)">确认到账</el-button>
              <el-button type="danger" size="small" plain :loading="actingId === row.id" @click="reject(row)">驳回</el-button>
            </template>
            <span v-else class="muted">已处理</span>
          </template>
        </el-table-column>
      </el-table>

      <div class="mm-pagination">
        <el-pagination
          v-model:current-page="page"
          :page-size="size"
          :total="total"
          layout="total, prev, pager, next"
          background
        />
      </div>
    </div>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}
.filter-card {
  padding: 10px 14px;
  margin-bottom: 14px;
}
.status-tabs {
  display: flex;
  gap: 6px;
  overflow-x: auto;
}
.status-tab {
  border: none;
  background: transparent;
  padding: 7px 16px;
  border-radius: 999px;
  cursor: pointer;
  font-size: 14px;
  color: var(--mm-text-secondary);
  white-space: nowrap;
  font-family: inherit;
  transition: all 0.2s;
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
.table-card {
  padding: 14px;
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 12px;
  word-break: break-all;
}
.strong {
  font-weight: 600;
  font-size: 13px;
  color: var(--mm-text);
}
.muted {
  color: var(--mm-text-secondary);
  font-size: 12px;
  margin-top: 2px;
  line-height: 1.5;
}
.amount {
  color: var(--mm-primary);
  font-weight: 700;
  font-size: 15px;
}
.remark {
  font-size: 13px;
  line-height: 1.5;
  word-break: break-all;
}
</style>