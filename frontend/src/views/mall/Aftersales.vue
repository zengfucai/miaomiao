<script setup>
import { resolveFileUrl } from '../../config'
import { onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { ArrowLeft } from '@element-plus/icons-vue'
import { aftersaleApi, mallApi } from '../../api'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmEmpty from '../../components/ui/MmEmpty.vue'
import MmError from '../../components/ui/MmError.vue'
import MmButton from '../../components/ui/MmButton.vue'
import { chatApi } from '../../api'

const router = useRouter()
const loading = ref(true)
const error = ref(false)
const list = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(6)
const status = ref('')
const platformConfig = ref({ aftersale: { waitReturnTimeoutDays: 7 } })
const waitReturnDays = () => Number(platformConfig.value.aftersale?.waitReturnTimeoutDays ?? 7)

const tabs = [
  { label: '全部', value: '' },
  { label: '待商家处理', value: 'PENDING' },
  { label: '待我退货', value: 'WAIT_RETURN' },
  { label: '待商家收货', value: 'RETURNED' },
  { label: '平台介入中', value: 'PLATFORM' },
  { label: '已退款', value: 'REFUNDED' },
  { label: '换货已寄出', value: 'EXCHANGED' },
  { label: '商家已驳回', value: 'REJECTED' }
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

function specText (spec) {
  if (!spec || typeof spec !== 'object') return ''
  return Object.entries(spec).map(([k, v]) => `${k}：${v}`).join(' / ')
}

async function load () {
  loading.value = true
  error.value = false
  try {
    const res = await aftersaleApi.list({ status: status.value || undefined, page: page.value, size: size.value })
    list.value = res.list || []
    total.value = res.total || 0
  } catch (e) {
    error.value = true
  } finally { loading.value = false }
}
function changeTab (val) { status.value = val; page.value = 1; load() }

const shipDialog = ref(false)
const shipRow = ref(null)
const shipForm = reactive({ returnCarrier: '顺丰速运', returnTrackingNo: '' })
const shipSubmitting = ref(false)

function openShip (row) {
  shipRow.value = row
  shipForm.returnCarrier = '顺丰速运'
  shipForm.returnTrackingNo = ''
  shipDialog.value = true
}
async function submitShip () {
  if (shipForm.returnCarrier.trim().length < 2) return ElMessage.warning('请填写退货物流公司')
  if (shipForm.returnTrackingNo.trim().length < 4) return ElMessage.warning('请填写退货物流单号（至少 4 位）')
  shipSubmitting.value = true
  try {
    await aftersaleApi.returnShipment(shipRow.value.id, {
      returnCarrier: shipForm.returnCarrier.trim(),
      returnTrackingNo: shipForm.returnTrackingNo.trim()
    })
    shipDialog.value = false
    ElMessage.success('退货物流已提交，等待商家确认收货')
    await load()
  } finally { shipSubmitting.value = false }
}

const interveneDialog = ref(false)
const interveneRow = ref(null)
const interveneReason = ref('')
const interveneSubmitting = ref(false)
function openIntervene (row) {
  interveneRow.value = row
  interveneReason.value = ''
  interveneDialog.value = true
}
async function submitIntervene () {
  if (interveneReason.value.trim().length < 2) return ElMessage.warning('请填写至少 2 个字符的介入说明')
  interveneSubmitting.value = true
  try {
    await aftersaleApi.platformIntervene(interveneRow.value.id, { reason: interveneReason.value.trim() })
    interveneDialog.value = false
    ElMessage.success('已申请平台介入，请等待平台核实处理')
    await load()
  } finally { interveneSubmitting.value = false }
}

async function cancel (row) {
  await ElMessageBox.confirm('确定要撤销这条售后申请吗？撤销后如仍有问题可重新申请。', '撤销售后', {
    type: 'warning', confirmButtonText: '确定撤销', cancelButtonText: '再想想'
  })
  try {
    await aftersaleApi.cancel(row.id)
    ElMessage.success('售后申请已撤销')
    await load()
  } catch (e) {}
}

const detailDialog = ref(false)
const detailRow = ref(null)
const detailLoading = ref(false)
async function contactService (row) {
  if (!row?.shopId) {
    ElMessage.warning('该售后单暂无可咨询的店铺客服')
    return
  }
  try {
    const c = await chatApi.shopContact(row.shopId)
    router.push({
      path: '/chat',
      query: { shopId: row.shopId, peerId: c.userId, name: c.shopName || c.nickname, orderId: row.orderId }
    })
  } catch (e) {
    ElMessage.error(e.message || '暂时无法联系客服')
  }
}

async function openDetail (row) {
  detailRow.value = row
  detailDialog.value = true
  detailLoading.value = true
  try { detailRow.value = await aftersaleApi.detail(row.id) } finally { detailLoading.value = false }
}
function goodsRefund (row) {
  return Math.max(0, Number(row?.refundAmount || 0) - Number(row?.freightRefundAmount || 0))
}
function remainText (row) {
  if (!row || row.remainingSeconds == null) return ''
  if (row.overdue) return '已超时，平台将自动介入'
  const s = Number(row.remainingSeconds)
  const h = Math.floor(s / 3600)
  const m = Math.floor((s % 3600) / 60)
  return `剩余处理时间 ${h} 小时 ${m} 分`
}

watch(page, load)
onMounted(() => {
  mallApi.platformConfig().then((cfg) => { platformConfig.value = cfg }).catch(() => {})
  load()
})
</script>

<template>
  <div class="mm-page buyer-as-page">
    <div class="page-head">
      <div>
        <el-button text :icon="ArrowLeft" @click="router.push('/orders')">返回我的订单</el-button>
        <h1 class="page-title" style="margin-top: 6px"> 退款/售后</h1>
        <div class="mm-muted">查看售后进度、填写退货物流，商家驳回时可申请平台介入</div>
      </div>
    </div>

    <div class="mm-card tab-card">
      <div class="status-tabs">
        <button v-for="t in tabs" :key="t.value" class="status-tab" :class="{ active: status === t.value }" @click="changeTab(t.value)">{{ t.label }}</button>
      </div>
    </div>

    <MmSkeleton v-if="loading && !list.length" type="list" :count="3" />
    <div v-else-if="error" class="mm-card state-box">
      <MmError title="售后记录加载失败了" description="网络好像开小差了，点一下再试试" :loading="loading" @retry="load" />
    </div>
    <div v-else-if="!list.length" class="mm-card empty-box">
      <MmEmpty icon="document" title="暂无售后记录" description="在订单详情中可以对已支付商品申请仅退款、退货退款或换货">
        <MmButton type="primary" @click="router.push('/orders')">去我的订单</MmButton>
      </MmEmpty>
    </div>

    <div v-else class="as-list" :class="{ 'is-refreshing': loading }">
      <div v-for="row in list" :key="row.id" class="mm-card as-card">
        <div class="as-top">
          <div>
            <div class="as-no">售后单 <b>{{ row.afterSaleNo }}</b> <span class="mm-muted">订单 {{ row.orderNo }}</span></div>
            <div class="as-sub">{{ row.shopName }} · {{ row.createdAt?.replace('T', ' ') }}</div>
          </div>
          <div class="as-tags">
            <el-tag :type="typeMeta[row.type]?.type || 'info'" effect="plain">{{ typeMeta[row.type]?.text || row.type }}</el-tag>
            <el-tag :type="statusMeta[row.status]?.type || 'info'" effect="light" round>{{ statusMeta[row.status]?.text || row.statusText }}</el-tag>
          </div>
        </div>

        <div class="as-body">
          <div class="as-goods">
            <div class="goods-img">
              <img v-if="row.imageUrl" :src="resolveFileUrl(row.imageUrl)" :alt="row.spuName" loading="lazy" decoding="async" />
              <span v-else>🐱</span>
            </div>
            <div>
              <div class="goods-name">{{ row.spuName }}</div>
              <div class="mm-muted" style="font-size: 12px">{{ specText(row.spec) || '默认规格' }} · {{ row.quantity }} 件</div>
            </div>
          </div>
          <div class="as-amount">
            <span class="mm-muted">退款金额</span>
            <b>¥{{ Number(row.refundAmount).toFixed(2) }}</b>
            <span class="mm-muted" style="font-size:11px">货款 ¥{{ goodsRefund(row).toFixed(2) }}<template v-if="Number(row.freightRefundAmount) > 0"> + 运费 ¥{{ Number(row.freightRefundAmount).toFixed(2) }}</template></span>
          </div>
        </div>

        <div class="as-info">
          <div><span class="lbl">申请原因</span>{{ row.reason }}</div>
          <div v-if="row.description"><span class="lbl">问题描述</span>{{ row.description }}</div>
          <div v-if="row.rejectReason" class="danger"><span class="lbl">商家驳回</span>{{ row.rejectReason }}</div>
          <div v-if="row.platformRemark" class="platform"><span class="lbl">平台处理</span>{{ row.platformRemark }}</div>
          <div v-if="row.returnTrackingNo" class="info"><span class="lbl">我的退货</span>{{ row.returnCarrier }} {{ row.returnTrackingNo }}</div>
          <div v-if="row.exchangeTrackingNo" class="ok"><span class="lbl">换货寄出</span>{{ row.exchangeCarrier }} {{ row.exchangeTrackingNo }}（{{ row.exchangeShippedAt?.replace('T', ' ') }}）</div>
          <div v-if="row.status === 'WAIT_RETURN'" class="hint">商家已同意，请在 {{ waitReturnDays() }} 天内填写退货物流寄回商品</div>
          <div v-if="row.status === 'REJECTED'" class="hint warn">如对商家处理结果有异议，可申请平台介入</div>
        </div>

        <div class="as-actions">
          <el-button text size="small" @click="openDetail(row)">查看进度</el-button>
          <el-button text size="small" @click="contactService(row)">联系客服</el-button>
          <span class="spacer"></span>
          <template v-if="row.status === 'WAIT_RETURN'">
            <el-button type="primary" round size="small" @click="openShip(row)">填写退货物流</el-button>
            <el-button text size="small" @click="cancel(row)">撤销售后</el-button>
          </template>
          <template v-else-if="row.status === 'REJECTED'">
            <el-button type="danger" round size="small" @click="openIntervene(row)">申请平台介入</el-button>
            <el-button text size="small" @click="cancel(row)">撤销售后</el-button>
          </template>
          <template v-else-if="row.status === 'PENDING'">
            <el-button text size="small" @click="cancel(row)">撤销售后</el-button>
          </template>
        </div>
      </div>
      <div class="pager">
        <el-pagination v-model:current-page="page" :page-size="size" :total="total" layout="prev, pager, next, total" background />
      </div>
    </div>

    <el-dialog v-model="shipDialog" title="填写退货物流" width="460px" append-to-body>
      <el-form label-position="top">
        <el-form-item label="退货物流公司" required>
          <el-input v-model="shipForm.returnCarrier" maxlength="60" placeholder="例如 顺丰速运" />
        </el-form-item>
        <el-form-item label="退货物流单号" required>
          <el-input v-model="shipForm.returnTrackingNo" maxlength="80" placeholder="寄回商品的物流单号" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="shipDialog = false">取消</el-button>
        <el-button type="primary" :loading="shipSubmitting" @click="submitShip">提交</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="interveneDialog" title="申请平台介入" width="480px" append-to-body>
      <div class="mm-muted" style="margin-bottom: 10px">平台将核实售后情况并作出处理：支持退款/换货或驳回申请。</div>
      <el-input v-model="interveneReason" type="textarea" :rows="3" maxlength="200" show-word-limit placeholder="请说明您认为商家处理不合理的原因（2~200 个字符）" />
      <template #footer>
        <el-button @click="interveneDialog = false">取消</el-button>
        <el-button type="danger" :loading="interveneSubmitting" @click="submitIntervene">提交平台介入</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="detailDialog" :title="`售后进度 · ${detailRow?.afterSaleNo || ''}`" width="540px" append-to-body>
      <div v-loading="detailLoading">
        <template v-if="detailRow">
          <div class="progress-status">
            <el-tag :type="statusMeta[detailRow.status]?.type || 'info'" effect="dark" round>{{ statusMeta[detailRow.status]?.text || detailRow.statusText }}</el-tag>
            <span class="mm-muted">{{ typeMeta[detailRow.type]?.text }} · 退款 ¥{{ Number(detailRow.refundAmount).toFixed(2) }}</span>
            <span v-if="remainText(detailRow)" class="as-deadline" :class="{ overdue: detailRow.overdue }">{{ remainText(detailRow) }}</span>
          </div>
          <div class="refund-breakdown">
            <div><span>退款构成</span><b>货款 ¥{{ goodsRefund(detailRow).toFixed(2) }}<template v-if="Number(detailRow.freightRefundAmount) > 0"> + 运费 ¥{{ Number(detailRow.freightRefundAmount).toFixed(2) }}</template></b></div>
            <div><span>优惠券</span><b>{{ detailRow.refundAmount ? '整单全部退款且券未过期时自动退回；部分退款不返还券，券抵扣金额已从货款中扣除' : '无优惠券' }}</b></div>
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
            <div v-for="r in detailRow.refunds" :key="r.id" class="refund-row">
              <span>{{ r.refundNo }}</span><b>¥{{ Number(r.amount).toFixed(2) }}</b>
              <el-tag size="small" type="success" effect="plain">已退回喵币钱包</el-tag>
            </div>
          </div>
        </template>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head { margin-bottom: 14px; }
.tab-card { padding: 8px 14px; margin-bottom: 14px; }
.status-tabs { display: flex; gap: 6px; flex-wrap: wrap; }
.status-tab { border: none; background: transparent; padding: 8px 14px; border-radius: 999px; cursor: pointer; font-size: 13px; color: var(--mm-text-secondary); transition: all .15s; }
.status-tab:hover { color: var(--mm-primary); background: var(--mm-primary-soft); }
.status-tab.active { background: var(--mm-gradient-primary); color: var(--mm-bg-card); font-weight: 600; box-shadow: 0 3px 8px rgba(var(--mm-color-primary-rgb), 0.22); }
.as-card { margin-bottom: 14px; padding: 18px; }
.as-top { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; }
.as-no { font-size: 14px; }
.as-no span { margin-left: 10px; font-size: 12px; }
.as-sub { font-size: 12px; color: var(--mm-text-secondary); margin-top: 4px; }
.as-tags { display: flex; gap: 8px; }
.as-body { display: flex; justify-content: space-between; align-items: center; gap: 16px; margin-top: 12px; padding: 12px; background: var(--mm-bg-page); border-radius: var(--mm-radius-md); flex-wrap: wrap; }
.as-goods { display: flex; gap: 10px; align-items: center; flex: 1; min-width: 200px; }
.goods-img { width: 52px; height: 52px; border-radius: 8px; background: var(--mm-bg-page); overflow: hidden; display: flex; align-items: center; justify-content: center; flex-shrink: 0; font-size: 22px; }
.goods-img img { width: 100%; height: 100%; object-fit: cover; }
.goods-name { font-weight: 600; font-size: 14px; }
.as-amount { display: flex; flex-direction: column; align-items: flex-end; font-size: 12px; }
.as-amount b { font-size: 17px; color: var(--mm-color-error); }
.as-info { margin-top: 10px; display: flex; flex-direction: column; gap: 5px; font-size: 13px; line-height: 1.6; }
.lbl { display: inline-block; width: 72px; color: var(--mm-text-secondary); }
.danger { color: var(--mm-color-error); }
.info { color: var(--mm-color-info); }
.ok { color: var(--mm-color-success); }
.platform { color: var(--mm-color-warning); }
.hint { background: var(--mm-color-info-soft); color: var(--mm-color-info); border-radius: 8px; padding: 7px 10px; font-size: 12px; }
.hint.warn { background: var(--mm-color-warning-soft); color: var(--mm-color-warning); }
.as-actions { margin-top: 12px; display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.spacer { flex: 1; }
.empty-box { text-align: center; padding: 48px 20px; }
.state-box { min-height: 260px; }
.as-list.is-refreshing { opacity: .6; pointer-events: none; transition: opacity .15s; }
.empty-emoji { font-size: 44px; }
.empty-title { font-size: 16px; font-weight: 600; margin: 8px 0 4px; }
.pager { display: flex; justify-content: center; margin-top: 16px; }
.refund-breakdown { margin: 0 0 14px; padding: 10px 12px; background: var(--mm-bg-page); border-radius: 8px; display: flex; flex-direction: column; gap: 6px; font-size: 12px; }
.refund-breakdown div { display: flex; justify-content: space-between; gap: 16px; }
.refund-breakdown span { color: var(--mm-text-secondary); flex: none; }
.refund-breakdown b { font-weight: 500; text-align: right; }
.progress-status { display: flex; align-items: center; gap: 10px; margin-bottom: 14px; flex-wrap: wrap; }
.as-deadline { font-size: 12px; color: var(--mm-text-secondary); background: #f5f6f8; border-radius: 999px; padding: 2px 8px; }
.as-deadline.overdue { color: #c2410c; background: #fff1e7; }
.timeline { display: flex; flex-direction: column; gap: 14px; border-left: 2px solid var(--mm-border); margin-left: 6px; padding-left: 16px; }
.tl-item { position: relative; }
.tl-dot { position: absolute; left: -23px; top: 4px; width: 10px; height: 10px; border-radius: 50%; background: var(--mm-border-strong); }
.tl-item.last .tl-dot { background: var(--mm-primary); box-shadow: 0 0 0 3px var(--mm-primary-soft); }
.tl-title { font-weight: 600; font-size: 14px; display: flex; gap: 8px; align-items: center; }
.tl-op { font-size: 11px; font-weight: 400; background: var(--mm-bg-subtle); color: var(--mm-text-secondary); padding: 1px 6px; border-radius: 4px; }
.tl-desc { font-size: 13px; color: var(--mm-text-secondary); margin-top: 2px; }
.tl-time { font-size: 12px; color: var(--mm-text-3); margin-top: 2px; }
.refund-list { margin-top: 16px; background: var(--mm-color-success-soft); border-radius: 10px; padding: 10px 12px; display: flex; flex-direction: column; gap: 6px; }
.refund-row { display: flex; align-items: center; gap: 10px; font-size: 12px; flex-wrap: wrap; }
@media (max-width: 768px) {
  .as-card { padding: 14px; }
}
</style>