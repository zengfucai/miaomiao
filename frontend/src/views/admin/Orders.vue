<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { adminApi } from '../../api'
import { useUserStore } from '../../stores/user'
import { formatTime } from '../../utils/format'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'

const store = useUserStore()
const canManageStatus = computed(() => store.hasPermission('admin:order:manage'))
const canForceRefund = computed(() => store.hasPermission('admin:order:refund') && store.roles.includes('SUPER_ADMIN'))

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
function canChangeStatus (row) {
  return canManageStatus.value && ['PENDING_PAYMENT', 'PAID', 'SHIPPED'].includes(row.status)
}
function hasOrderActions (row) {
  return canChangeStatus(row) || canRefundOrder(row)
}
function handleOrderAction (cmd, row) {
  if (cmd === 'status') openStatus(row)
  else if (cmd === 'refund') openRefund(row)
}

async function openDetail (row) {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  try { detail.value = await adminApi.orderDetail(row.id) } finally { detailLoading.value = false }
}
const statusDialog = ref(false)
const statusSubmitting = ref(false)
const statusRow = ref(null)
const statusForm = reactive({ status: '', reason: '' })

const statusOptions = computed(() => {
  const st = statusRow.value?.status
  if (st === 'PENDING_PAYMENT') return [{ value: 'CANCELLED', label: '取消订单（仅待支付）' }]
  if (st === 'PAID') return [{ value: 'SHIPPED', label: '已发货' }, { value: 'COMPLETED', label: '已完成' }]
  if (st === 'SHIPPED') return [{ value: 'COMPLETED', label: '已完成' }]
  return []
})

function openStatus (row) {
  statusRow.value = row
  const opts = row.status === 'PENDING_PAYMENT' ? ['CANCELLED'] : row.status === 'PAID' ? ['SHIPPED', 'COMPLETED'] : row.status === 'SHIPPED' ? ['COMPLETED'] : []
  if (!opts.length) {
    ElMessage.info('当前状态没有可安全修改的目标状态；已支付订单退款请使用强制退款')
    return
  }
  statusForm.status = opts[0]
  statusForm.reason = ''
  statusDialog.value = true
}
async function submitStatus () {
  if (!statusRow.value || statusSubmitting.value) return
  if (statusForm.reason.trim().length < 2) {
    ElMessage.warning('请填写至少 2 个字的状态变更原因')
    return
  }
  statusSubmitting.value = true
  try {
    await adminApi.updateOrderStatus(statusRow.value.id, statusForm.status, statusForm.reason.trim())
    ElMessage.success('订单状态已更新')
    statusDialog.value = false
    await load()
    if (detail.value?.order?.id === statusRow.value.id) await openDetail(statusRow.value)
  } catch (e) {
    ElMessage.error(e?.message || '修改状态失败')
  } finally {
    statusSubmitting.value = false
  }
}

const refundDialog = ref(false)
const refundSubmitting = ref(false)
const refundRow = ref(null)
const refundReason = ref('')

function canRefundOrder (row) {
  return canForceRefund.value && ['PAID', 'SHIPPED', 'COMPLETED', 'REFUNDED'].includes(row.status) &&
    Number(row.paidAmount || 0) - Number(row.refundedAmount || 0) > 0
}
function openRefund (row) {
  refundRow.value = row
  refundReason.value = ''
  refundDialog.value = true
}
async function submitRefund () {
  if (!refundRow.value || refundSubmitting.value) return
  if (refundReason.value.trim().length < 2) {
    ElMessage.warning('请填写至少 2 个字的强制退款原因')
    return
  }
  const remaining = Number(refundRow.value.paidAmount || 0) - Number(refundRow.value.refundedAmount || 0)
  try {
    await ElMessageBox.confirm(
      `将强制退款订单 ${refundRow.value.orderNo} 剩余实付金额 ¥${remaining.toFixed(2)} 到买家喵币钱包，订单状态变为已退款，且不可撤销。确认继续？`,
      '强制退款二次确认',
      { type: 'warning', confirmButtonText: '确认强制退款', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  refundSubmitting.value = true
  try {
    const res = await adminApi.forceRefundOrder(refundRow.value.id, refundReason.value.trim())
    ElMessage.success(`强制退款成功，已退回 ¥${Number(res.refundAmount || remaining).toFixed(2)}`)
    refundDialog.value = false
    await load()
    if (detailVisible.value && detail.value?.order?.id === refundRow.value.id) await openDetail(refundRow.value)
  } catch (e) {
    ElMessage.error(e?.message || '强制退款失败')
  } finally {
    refundSubmitting.value = false
  }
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
      <MmSkeleton v-if="loading && !rows.length" type="list" :count="5" />
      <el-table v-else v-loading="loading" :data="rows" style="width: 100%" empty-text="暂无订单">
        <el-table-column label="订单号" min-width="190">
          <template #default="{ row }">
            <MmCopyId :value="row.orderNo" tip="点击复制订单号" />
          </template>
        </el-table-column>
        <el-table-column label="买家" min-width="150"><template #default="{ row }">{{ row.nickname || row.username }}（ID {{ row.userId }}）</template></el-table-column>
        <el-table-column label="状态" width="110"><template #default="{ row }">{{ statusText[row.status] || row.status }}</template></el-table-column>
        <el-table-column label="应付金额" width="120" align="right"><template #default="{ row }">¥{{ Number(row.payableAmount || 0).toFixed(2) }}</template></el-table-column>
        <el-table-column label="商品数" width="90" align="center"><template #default="{ row }">{{ row.itemCount }}</template></el-table-column>
        <el-table-column label="下单时间" width="180"><template #default="{ row }">{{ formatTime(row.createdAt) }}</template></el-table-column>
        <el-table-column label="操作" width="150">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
            <el-dropdown v-if="hasOrderActions(row)" trigger="click" style="margin-left: 10px; vertical-align: middle" @command="cmd => handleOrderAction(cmd, row)">
              <el-button link type="primary">更多 ▾</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item v-if="canChangeStatus(row)" command="status">改状态</el-dropdown-item>
                  <el-dropdown-item v-if="canRefundOrder(row)" command="refund" :divided="canChangeStatus(row)">强制退款</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
        </el-table-column>
      </el-table>
      <div style="margin-top: 16px; display: flex; justify-content: flex-end">
        <el-pagination v-model:current-page="query.page" :page-size="query.size" :total="total" layout="total, prev, pager, next" @current-change="load" />
      </div>
    </div>
    <el-drawer v-model="detailVisible" title="订单详情" size="680px">
      <div v-loading="detailLoading">
        <template v-if="detail">
          <el-alert
            v-if="detail.receiverMasked"
            type="info"
            :closable="false"
            show-icon
            :title="detail.receiverPolicy || '当前账号仅可查看脱敏收货信息'"
            style="margin-bottom: 12px"
          />
          <el-descriptions :column="2" border>
            <el-descriptions-item label="订单号">{{ detail.order.order_no }}</el-descriptions-item>
            <el-descriptions-item label="状态">{{ statusText[detail.order.status] || detail.order.status }}</el-descriptions-item>
            <el-descriptions-item label="买家">{{ detail.order.nickname || detail.order.username }}</el-descriptions-item>
            <el-descriptions-item label="应付金额">¥{{ Number(detail.order.payable_amount || 0).toFixed(2) }}</el-descriptions-item>
            <el-descriptions-item :label="detail.receiverMasked ? '收货人（脱敏）' : '收货人'">{{ detail.order.receiver_name }} {{ detail.order.receiver_phone }}</el-descriptions-item>
            <el-descriptions-item :label="detail.receiverMasked ? '收货地址（脱敏）' : '收货地址'">{{ detail.order.receiver_address || detail.order.receiver_region || '-' }}</el-descriptions-item>
            <el-descriptions-item label="实付金额">¥{{ Number(detail.order.paid_amount || 0).toFixed(2) }}</el-descriptions-item>
            <el-descriptions-item label="已退款金额">¥{{ Number(detail.order.refunded_amount || 0).toFixed(2) }}</el-descriptions-item>
            <el-descriptions-item label="下单时间" :span="2">{{ formatTime(detail.order.created_at) }}</el-descriptions-item>
          </el-descriptions>
          <div v-if="detail.order.status === 'PENDING_PAYMENT' && canManageStatus" style="margin-top: 12px; display: flex; gap: 8px">
            <el-button type="warning" @click="openStatus({ id: detail.order.id, orderNo: detail.order.order_no, status: detail.order.status })">修改状态</el-button>
          </div>
          <div v-if="canRefundOrder({ id: detail.order.id, status: detail.order.status, paidAmount: detail.order.paid_amount, refundedAmount: detail.order.refunded_amount, orderNo: detail.order.order_no })" style="margin-top: 12px">
            <el-button type="danger" @click="openRefund({ id: detail.order.id, orderNo: detail.order.order_no, status: detail.order.status, paidAmount: detail.order.paid_amount, refundedAmount: detail.order.refunded_amount })">强制退款剩余实付</el-button>
          </div>
          <div v-for="sub in detail.subs" :key="sub.id" class="mm-card" style="padding: 14px; margin-top: 14px">
            <div style="font-weight: 700; margin-bottom: 8px">子订单 {{ sub.sub_order_no }} · {{ statusText[sub.status] || sub.status }}</div>
            <div class="mm-muted" style="margin-bottom: 6px">
              商品金额 ¥{{ Number(sub.goods_amount || 0).toFixed(2) }}（不含运费 ¥{{ Number(sub.freight_amount || 0).toFixed(2) }}）
              · 子单实付 ¥{{ Number(sub.payable_amount || 0).toFixed(2) }}<span v-if="Number(sub.refunded_amount || 0) > 0"> · 已退款 ¥{{ Number(sub.refunded_amount).toFixed(2) }}</span>
            </div>
            <div v-for="it in sub.items" :key="it.id" style="display: flex; justify-content: space-between; padding: 4px 0">
              <span>{{ it.spu_name }} × {{ it.quantity }}</span><span>¥{{ Number(it.total_amount || 0).toFixed(2) }}<span v-if="Number(it.coupon_amount || 0) > 0" class="mm-muted">（优惠 ¥{{ Number(it.coupon_amount).toFixed(2) }}）</span></span>
            </div>
            <div v-for="d in sub.deliveries" :key="d.id" style="margin-top: 8px; color: #666">物流：{{ d.carrier }} {{ d.tracking_no }}</div>
          </div>
          <div class="mm-card" style="padding: 14px; margin-top: 14px">
            <div style="font-weight: 700; margin-bottom: 8px">状态变更记录</div>
            <div v-if="!detail.logs?.length" class="mm-muted">暂无变更记录</div>
            <div v-for="l in detail.logs || []" :key="l.id" style="padding: 4px 0; font-size: 13px">
              {{ formatTime(l.created_at) }}：
              {{ statusText[l.from_status] || l.from_status || '初始' }} → {{ statusText[l.to_status] || l.to_status }}
              <span class="mm-muted">（{{ l.operator_type }}{{ l.remark ? '：' + l.remark : '' }}）</span>
            </div>
          </div>
        </template>
      </div>
    </el-drawer>

    <el-dialog v-model="statusDialog" title="修改订单状态" width="480px" :close-on-click-modal="false">
      <div v-if="statusRow" style="margin-bottom: 12px">
        订单 <b>{{ statusRow.orderNo }}</b> · 当前状态：<b>{{ statusText[statusRow.status] || statusRow.status }}</b>
      </div>
      <el-form label-position="top">
        <el-form-item label="目标状态" required>
          <el-select v-model="statusForm.status" style="width: 100%">
            <el-option v-for="o in statusOptions" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="变更原因（必填，记入订单状态日志和操作日志）" required>
          <el-input v-model="statusForm.reason" type="textarea" :rows="3" maxlength="200" show-word-limit placeholder="请说明修改原因" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="statusSubmitting" @click="statusDialog = false">取消</el-button>
        <el-button type="primary" :loading="statusSubmitting" @click="submitStatus">确认修改</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="refundDialog" title="强制退款" width="520px" :close-on-click-modal="false">
      <el-alert
        v-if="refundRow"
        type="error"
        :closable="false"
        show-icon
        :title="`订单 ${refundRow.orderNo} 将退款剩余实付 ¥${(Number(refundRow.paidAmount || 0) - Number(refundRow.refundedAmount || 0)).toFixed(2)}（含运费）至买家喵币钱包，订单状态置为已退款。`"
      />
      <el-form label-position="top" style="margin-top: 14px">
        <el-form-item label="强制退款原因（必填，记入订单日志和操作日志）" required>
          <el-input v-model="refundReason" type="textarea" :rows="3" maxlength="200" show-word-limit placeholder="例如：平台核实商家无法履约，全额退款" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="refundSubmitting" @click="refundDialog = false">取消</el-button>
        <el-button type="danger" :loading="refundSubmitting" @click="submitRefund">确认强制退款</el-button>
      </template>
    </el-dialog>
  </div>
</template>
<style scoped>
.copy-id { display: inline-block; max-width: 170px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; cursor: pointer; font-family: ui-monospace, SFMono-Regular, Menlo, monospace; }
.copy-id:hover { color: var(--mm-brand); }
</style>
