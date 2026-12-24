<script setup>
import { resolveFileUrl } from '../../config'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { ArrowLeft, Search } from '@element-plus/icons-vue'
import { shopAftersaleApi } from '../../api'

const props = defineProps({ id: { type: String, required: true } })
const shopId = computed(() => Number(props.id))
const router = useRouter()

const loading = ref(true)
const list = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(6)
const status = ref('NEED_ACTION')
const keyword = ref('')

const tabs = [
  { label: '待处理（含待收货）', value: 'NEED_ACTION' },
  { label: '待买家退货', value: 'WAIT_RETURN' },
  { label: '待商家收货', value: 'RETURNED' },
  { label: '已退款', value: 'REFUNDED' },
  { label: '换货已寄出', value: 'EXCHANGED' },
  { label: '商家已驳回', value: 'REJECTED' },
  { label: '平台介入中', value: 'PLATFORM' },
  { label: '已关闭/撤销', value: 'CLOSED' },
  { label: '全部', value: '' }
]

const statusMeta = {
  PENDING: { text: '待商家处理', type: 'warning' },
  WAIT_RETURN: { text: '待买家退货', type: 'primary' },
  RETURNED: { text: '待商家收货', type: 'primary' },
  REFUNDED: { text: '已退款', type: 'success' },
  EXCHANGED: { text: '换货已寄出', type: 'success' },
  REJECTED: { text: '商家已驳回', type: 'danger' },
  PLATFORM: { text: '平台介入中', type: 'danger' },
  CLOSED: { text: '已关闭', type: 'info' },
  CANCELLED: { text: '买家已撤销', type: 'info' }
}
const typeMeta = {
  REFUND_ONLY: { text: '仅退款', type: 'warning' },
  RETURN_REFUND: { text: '退货退款', type: 'danger' },
  EXCHANGE: { text: '换货', type: 'primary' }
}

const rejectDialog = ref(false)
const rejectRow = ref(null)
const rejectForm = reactive({ reason: '', remark: '' })
const rejectSubmitting = ref(false)

const returnDialog = ref(false)
const returnRow = ref(null)
const returnForm = reactive({ remark: '', exchangeCarrier: '', exchangeTrackingNo: '' })
const returnSubmitting = ref(false)

const detailDialog = ref(false)
const detailRow = ref(null)
const detailLoading = ref(false)

function specText (spec) {
  if (!spec || typeof spec !== 'object') return ''
  return Object.entries(spec).map(([k, v]) => `${k}：${v}`).join(' / ')
}

async function load () {
  loading.value = true
  try {
    const res = await shopAftersaleApi.list(shopId.value, {
      status: status.value || undefined,
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size: size.value
    })
    list.value = res.list || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}
function changeTab (val) { status.value = val; page.value = 1; load() }
function doSearch () { page.value = 1; load() }

async function approve (row) {
  await ElMessageBox.confirm(
    row.type === 'REFUND_ONLY'
      ? `同意仅退款将立即把 ¥${Number(row.refundAmount).toFixed(2)} 退回买家喵币钱包，并从商家待结算金额中扣除对应货款，确定同意吗？`
      : `同意后买家可填写退货物流寄回商品，确定同意「${typeMeta[row.type]?.text}」吗？`,
    '同意售后',
    { type: 'warning', confirmButtonText: '确认同意', cancelButtonText: '取消' }
  )
  try {
    await shopAftersaleApi.approve(shopId.value, row.id, {})
    ElMessage.success('已同意售后申请')
    await load()
  } catch (e) {}
}

function openReject (row) {
  rejectRow.value = row
  rejectForm.reason = ''
  rejectForm.remark = ''
  rejectDialog.value = true
}
async function submitReject () {
  if (rejectForm.reason.trim().length < 2) return ElMessage.warning('请填写至少 2 个字符的驳回原因')
  rejectSubmitting.value = true
  try {
    await shopAftersaleApi.reject(shopId.value, rejectRow.value.id, {
      reason: rejectForm.reason.trim(),
      remark: rejectForm.remark.trim() || undefined
    })
    rejectDialog.value = false
    ElMessage.success('已驳回售后申请')
    await load()
  } finally { rejectSubmitting.value = false }
}

function openConfirmReturn (row) {
  returnRow.value = row
  returnForm.remark = ''
  returnForm.exchangeCarrier = '顺丰速运'
  returnForm.exchangeTrackingNo = ''
  returnDialog.value = true
}
async function submitConfirmReturn () {
  if (returnRow.value.type === 'EXCHANGE') {
    if (returnForm.exchangeCarrier.trim().length < 2) return ElMessage.warning('请填写换货物流公司')
    if (returnForm.exchangeTrackingNo.trim().length < 4) return ElMessage.warning('请填写换货物流单号（至少 4 位）')
  }
  returnSubmitting.value = true
  try {
    await shopAftersaleApi.confirmReturn(shopId.value, returnRow.value.id, {
      remark: returnForm.remark.trim() || undefined,
      exchangeCarrier: returnForm.exchangeCarrier.trim() || undefined,
      exchangeTrackingNo: returnForm.exchangeTrackingNo.trim() || undefined
    })
    returnDialog.value = false
    ElMessage.success(returnRow.value.type === 'EXCHANGE' ? '已确认换货并登记新物流' : '已确认收货，退款已完成')
    await load()
  } finally { returnSubmitting.value = false }
}

async function openDetail (row) {
  detailRow.value = row
  detailDialog.value = true
  detailLoading.value = true
  try {
    detailRow.value = await shopAftersaleApi.detail(shopId.value, row.id)
  } finally { detailLoading.value = false }
}
function evidenceImages (row) {
  return String(row?.evidence || '').split(/\s+/).filter(x => /^(https?:\/\/|\/api\/|\/uploads\/|\/files\/)/.test(x))
}
function evidenceText (row) {
  return String(row?.evidence || '').split(/\s+/).filter(x => x && !/^(https?:\/\/|\/api\/|\/uploads\/|\/files\/)/.test(x)).join(' ')
}
function remainText (row) {  if (!row || row.remainingSeconds == null) return ''
  if (row.overdue) return '已超时，平台将自动介入'
  const s = Number(row.remainingSeconds)
  const h = Math.floor(s / 3600)
  const m = Math.floor((s % 3600) / 60)
  return `剩余处理时间 ${h} 小时 ${m} 分`
}

watch(page, load)
onMounted(load)
</script>

<template>
  <div class="mm-page as-page">
    <div class="page-head">
      <div>
        <el-button text :icon="ArrowLeft" @click="router.push(`/merchant/shops/${shopId}`)">返回店铺管理</el-button>
        <h1 class="page-title" style="margin-top: 6px"> 售后处理</h1>
        <div class="mm-muted">及时处理买家的仅退款、退货退款与换货申请，超时未处理买家可申请平台介入</div>
      </div>
      <div class="head-actions">
        <el-button @click="router.push(`/merchant/shops/${shopId}/orders`)">订单履约</el-button>
        <el-input v-model="keyword" placeholder="搜索售后单号/订单号/商品" clearable style="width: 230px" @keyup.enter="doSearch" @clear="doSearch">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-button type="primary" @click="doSearch">搜索</el-button>
      </div>
    </div>

    <div class="mm-card tab-card">
      <div class="status-tabs">
        <button v-for="t in tabs" :key="t.value" class="status-tab" :class="{ active: status === t.value }" @click="changeTab(t.value)">{{ t.label }}</button>
      </div>
    </div>

    <div v-if="loading" class="mm-card" style="min-height: 220px" v-loading="true"></div>
    <div v-else-if="!list.length" class="mm-card empty-box">
      <div class="empty-emoji"></div>
      <div class="empty-title">暂无售后单</div>
      <div class="mm-muted">当前筛选条件下没有需要处理的售后申请</div>
    </div>

    <template v-else>
      <div v-for="row in list" :key="row.id" class="mm-card as-card">
        <div class="as-top">
          <div>
            <div class="as-no">
              售后单 <b>{{ row.afterSaleNo }}</b>
              <span class="mm-muted">订单 {{ row.orderNo }}</span>
            </div>
            <div class="as-time">{{ row.createdAt?.replace('T', ' ') }} · 买家 {{ row.buyerName || '-' }}</div>
          </div>
          <div class="as-tags">
            <el-tag :type="typeMeta[row.type]?.type || 'info'" effect="plain">{{ typeMeta[row.type]?.text || row.type }}</el-tag>
            <el-tag :type="statusMeta[row.status]?.type || 'info'" effect="light" round>{{ statusMeta[row.status]?.text || row.statusText }}</el-tag>
          </div>
        </div>

        <div class="as-body">
          <div class="as-goods">
            <div class="goods-img">
              <img v-if="row.imageUrl" :src="resolveFileUrl(row.imageUrl)" :alt="row.spuName" />
              <span v-else>🐱</span>
            </div>
            <div class="goods-info">
              <div class="goods-name">{{ row.spuName }}</div>
              <div class="mm-muted" style="font-size: 12px">{{ specText(row.spec) || '默认规格' }} · 单价 ¥{{ Number(row.unitPrice).toFixed(2) }}</div>
            </div>
          </div>
          <div class="as-metrics">
            <div class="metric"><span class="mm-muted">申请数量</span><b>{{ row.quantity }} 件</b></div>
            <div class="metric"><span class="mm-muted">退款金额</span><b class="amount">¥{{ Number(row.refundAmount).toFixed(2) }}</b></div>
          </div>
        </div>

        <div class="as-reason">
          <div><span class="lbl">申请原因</span>{{ row.reason }}</div>
          <div v-if="row.description"><span class="lbl">问题描述</span>{{ row.description }}</div>
          <div v-if="row.evidence"><span class="lbl">买家凭证</span>
            <div class="evidence-box">
              <el-image v-for="(img, i) in evidenceImages(row)" :key="img + i" :src="resolveFileUrl(img)" :preview-src-list="evidenceImages(row).map(resolveFileUrl)" :initial-index="i" fit="cover" class="evidence-img" preview-teleported />
              <span v-if="evidenceText(row)" class="evidence-note">{{ evidenceText(row) }}</span>
              <span v-if="!evidenceImages(row).length && !evidenceText(row)" class="mm-muted">-</span>
            </div>
          </div>
          <div v-if="row.rejectReason" class="danger"><span class="lbl">驳回原因</span>{{ row.rejectReason }}</div>
          <div v-if="row.returnTrackingNo" class="info"><span class="lbl">买家退货</span>{{ row.returnCarrier }} {{ row.returnTrackingNo }}（{{ row.returnShippedAt?.replace('T', ' ') }}）</div>
          <div v-if="row.exchangeTrackingNo" class="ok"><span class="lbl">换货寄出</span>{{ row.exchangeCarrier }} {{ row.exchangeTrackingNo }}（{{ row.exchangeShippedAt?.replace('T', ' ') }}）</div>
          <div v-if="row.platformRemark" class="platform"><span class="lbl">平台处理</span>{{ row.platformRemark }}</div>
        </div>

        <div class="as-actions">
          <el-button text size="small" @click="openDetail(row)">查看进度</el-button>
          <span class="spacer"></span>
          <template v-if="row.status === 'PENDING'">
            <el-button type="danger" plain round size="small" @click="openReject(row)">驳回</el-button>
            <el-button type="primary" round size="small" @click="approve(row)">同意{{ row.type === 'REFUND_ONLY' ? '并退款' : '售后' }}</el-button>
          </template>
          <template v-else-if="row.status === 'RETURNED'">
            <el-button type="primary" round size="small" @click="openConfirmReturn(row)">{{ row.type === 'EXCHANGE' ? '确认收货并登记换货物流' : '确认收货并退款' }}</el-button>
          </template>
          <span v-else-if="row.status === 'PLATFORM'" class="mm-muted" style="font-size: 12px">等待平台介入裁定</span>
          <span v-else-if="row.status === 'WAIT_RETURN'" class="mm-muted" style="font-size: 12px">等待买家填写退货物流</span>
        </div>
      </div>

      <div class="pager">
        <el-pagination v-model:current-page="page" :page-size="size" :total="total" layout="prev, pager, next, total" background />
      </div>
    </template>

    <!-- 驳回弹窗 -->
    <el-dialog v-model="rejectDialog" title="驳回售后申请" width="480px" append-to-body>
      <el-form label-position="top">
        <el-form-item label="驳回原因" required>
          <el-input v-model="rejectForm.reason" type="textarea" :rows="3" maxlength="200" show-word-limit placeholder="请向买家说明驳回原因，买家可据此申请平台介入" />
        </el-form-item>
        <el-form-item label="内部备注（选填）">
          <el-input v-model="rejectForm.remark" maxlength="200" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectDialog = false">取消</el-button>
        <el-button type="danger" :loading="rejectSubmitting" @click="submitReject">确认驳回</el-button>
      </template>
    </el-dialog>

    <!-- 确认收货弹窗 -->
    <el-dialog v-model="returnDialog" :title="returnRow?.type === 'EXCHANGE' ? '确认收到退货并寄出换货商品' : '确认收到退货并退款'" width="500px" append-to-body>
      <el-form label-position="top">
        <template v-if="returnRow?.type === 'EXCHANGE'">
          <el-form-item label="换货物流公司" required>
            <el-input v-model="returnForm.exchangeCarrier" maxlength="60" placeholder="例如 顺丰速运" />
          </el-form-item>
          <el-form-item label="换货物流单号" required>
            <el-input v-model="returnForm.exchangeTrackingNo" maxlength="80" placeholder="新包裹的物流单号" />
          </el-form-item>
        </template>
        <div v-else class="refund-tip">
          确认收货后将立即把 <b>¥{{ Number(returnRow?.refundAmount || 0).toFixed(2) }}</b>，并将退回商品回补可售库存。
        </div>
        <el-form-item label="商家备注（选填）" style="margin-top: 12px">
          <el-input v-model="returnForm.remark" maxlength="200" placeholder="如：已验货无误" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="returnDialog = false">取消</el-button>
        <el-button type="primary" :loading="returnSubmitting" @click="submitConfirmReturn">确认</el-button>
      </template>
    </el-dialog>

    <!-- 进度详情 -->
    <el-dialog v-model="detailDialog" :title="`售后进度 · ${detailRow?.afterSaleNo || ''}`" width="560px" append-to-body>
      <div v-loading="detailLoading">
        <template v-if="detailRow">
          <div class="progress-status">
            <el-tag :type="statusMeta[detailRow.status]?.type || 'info'" effect="dark" round>{{ statusMeta[detailRow.status]?.text || detailRow.statusText }}</el-tag>
            <span class="mm-muted">申请时间 {{ detailRow.createdAt?.replace('T', ' ') }}</span>
            <span v-if="remainText(detailRow)" class="as-deadline" :class="{ overdue: detailRow.overdue }">{{ remainText(detailRow) }}</span>
          </div>
          <div class="timeline">
            <div v-for="(l, idx) in detailRow.logs" :key="l.id" class="tl-item" :class="{ last: idx === detailRow.logs.length - 1 }">
              <div class="tl-dot"></div>
              <div class="tl-body">
                <div class="tl-title">{{ l.toStatusText }} <span class="tl-op">{{ l.operatorTypeText }}</span></div>
                <div class="tl-desc">{{ l.remark }}</div>
                <div class="tl-time">{{ l.createdAt?.replace('T', ' ') }}</div>
              </div>
            </div>
          </div>
          <div v-if="detailRow.refunds && detailRow.refunds.length" class="refund-list">
            <div class="refund-title">退款记录</div>
            <div v-for="r in detailRow.refunds" :key="r.id" class="refund-row">
              <span>{{ r.refundNo }}</span>
              <b>¥{{ Number(r.amount).toFixed(2) }}</b>
              <el-tag size="small" type="success" effect="plain">已退回买家喵币钱包</el-tag>
            </div>
          </div>
        </template>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head { display: flex; justify-content: space-between; align-items: flex-end; gap: 14px; flex-wrap: wrap; margin-bottom: 14px; }
.head-actions { display: flex; gap: 10px; align-items: center; flex-wrap: wrap; }
.tab-card { padding: 8px 14px; margin-bottom: 14px; }
.status-tabs { display: flex; gap: 6px; flex-wrap: wrap; }
.status-tab { border: none; background: transparent; padding: 8px 14px; border-radius: 999px; cursor: pointer; font-size: 13px; color: var(--mm-text-secondary); transition: all .15s; }
.status-tab:hover { color: var(--mm-primary); background: var(--mm-primary-soft); }
.status-tab.active { background: var(--mm-gradient-primary); color: #fff; font-weight: 600; box-shadow: 0 3px 8px rgba(var(--mm-color-primary-rgb), 0.22); }
.as-card { margin-bottom: 14px; padding: 18px; }
.as-top { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; }
.as-no { font-size: 14px; }
.as-no span { margin-left: 10px; font-size: 12px; }
.as-time { font-size: 12px; color: var(--mm-text-secondary); margin-top: 4px; }
.as-tags { display: flex; gap: 8px; align-items: center; }
.as-body { display: flex; justify-content: space-between; gap: 16px; margin-top: 12px; padding: 12px; background: var(--mm-bg-page); border-radius: var(--mm-radius-md); flex-wrap: wrap; }
.as-goods { display: flex; gap: 10px; align-items: center; flex: 1; min-width: 220px; }
.goods-img { width: 52px; height: 52px; border-radius: 8px; background: #f0f0f0; overflow: hidden; display: flex; align-items: center; justify-content: center; flex-shrink: 0; font-size: 22px; }
.goods-img img { width: 100%; height: 100%; object-fit: cover; }
.goods-name { font-weight: 600; font-size: 14px; }
.as-metrics { display: flex; gap: 24px; align-items: center; }
.metric { display: flex; flex-direction: column; gap: 2px; font-size: 12px; }
.metric b { font-size: 15px; }
.metric .amount { color: #d94b4b; }
.as-reason { margin-top: 10px; font-size: 13px; display: flex; flex-direction: column; gap: 5px; line-height: 1.6; }
.evidence-box { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; margin-top: 4px; }
.evidence-img { width: 56px; height: 56px; border-radius: 8px; border: 1px solid var(--mm-border); overflow: hidden; }
.evidence-note { font-size: 12px; color: var(--mm-text-secondary); }
.lbl { display: inline-block; width: 72px; color: var(--mm-text-secondary); flex-shrink: 0; }
.danger { color: #c0392b; }
.info { color: #2b6cb0; }
.ok { color: #1f8a55; }
.platform { color: #b26a00; }
.as-actions { margin-top: 12px; display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.spacer { flex: 1; }
.empty-box { text-align: center; padding: 48px 20px; }
.empty-emoji { font-size: 44px; }
.empty-title { font-size: 16px; font-weight: 600; margin: 8px 0 4px; }
.pager { display: flex; justify-content: center; margin-top: 16px; }
.refund-tip { background: #fff7f0; border: 1px solid #ffe2cc; border-radius: 10px; padding: 12px 14px; font-size: 13px; }
.refund-tip b { color: #d94b4b; font-size: 16px; }
.progress-status { display: flex; align-items: center; gap: 10px; margin-bottom: 14px; flex-wrap: wrap; }
.as-deadline { font-size: 12px; color: var(--mm-text-secondary); background: #f5f6f8; border-radius: 999px; padding: 2px 8px; }
.as-deadline.overdue { color: #c2410c; background: #fff1e7; }
.timeline { display: flex; flex-direction: column; gap: 14px; border-left: 2px solid var(--mm-border); margin-left: 6px; padding-left: 16px; }
.tl-item { position: relative; }
.tl-dot { position: absolute; left: -23px; top: 4px; width: 10px; height: 10px; border-radius: 50%; background: #c9cdd4; }
.tl-item.last .tl-dot { background: var(--mm-primary); box-shadow: 0 0 0 3px var(--mm-primary-soft); }
.tl-title { font-weight: 600; font-size: 14px; display: flex; gap: 8px; align-items: center; }
.tl-op { font-size: 11px; font-weight: 400; background: #f2f3f5; color: var(--mm-text-secondary); padding: 1px 6px; border-radius: 4px; }
.tl-desc { font-size: 13px; color: var(--mm-text-secondary); margin-top: 2px; }
.tl-time { font-size: 12px; color: #9aa0a6; margin-top: 2px; }
.refund-list { margin-top: 16px; background: #f7fbf9; border-radius: 10px; padding: 10px 12px; }
.refund-title { font-weight: 600; font-size: 13px; margin-bottom: 6px; }
.refund-row { display: flex; align-items: center; gap: 10px; font-size: 12px; padding: 4px 0; flex-wrap: wrap; }
@media (max-width: 768px) {
  .head-actions { width: 100%; }
  .head-actions .el-input { flex: 1; width: auto !important; }
  .as-card { padding: 14px; }
  .as-metrics { width: 100%; justify-content: space-between; }
}
</style>