<script setup>
import { resolveFileUrl } from '../../config'
import { onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { Search } from '@element-plus/icons-vue'
import { adminAftersaleApi } from '../../api'

const loading = ref(true)
const list = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(6)
const status = ref('PLATFORM')
const keyword = ref('')

const tabs = [
  { label: '平台介入中', value: 'PLATFORM' },
  { label: '待商家处理', value: 'PENDING' },
  { label: '待买家退货', value: 'WAIT_RETURN' },
  { label: '待商家收货', value: 'RETURNED' },
  { label: '已退款', value: 'REFUNDED' },
  { label: '换货已寄出', value: 'EXCHANGED' },
  { label: '已关闭', value: 'CLOSED' },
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

const detailDialog = ref(false)
const detailRow = ref(null)
const detailLoading = ref(false)

const resolveDialog = ref(false)
const resolveRow = ref(null)
const resolveForm = reactive({ result: 'APPROVE', remark: '' })
const resolveSubmitting = ref(false)

function specText (spec) {
  if (!spec || typeof spec !== 'object') return ''
  return Object.entries(spec).map(([k, v]) => `${k}：${v}`).join(' / ')
}

async function load () {
  loading.value = true
  try {
    const res = await adminAftersaleApi.list({
      status: status.value || undefined,
      page: page.value,
      size: size.value
    })
    let rows = res.list || []
    if (keyword.value.trim()) {
      const kw = keyword.value.trim().toLowerCase()
      rows = rows.filter((r) => [r.afterSaleNo, r.orderNo, r.spuName, r.buyerName, r.shopName].some((x) => (x || '').toLowerCase().includes(kw)))
    }
    list.value = rows
    total.value = keyword.value.trim() ? rows.length : (res.total || 0)
  } finally { loading.value = false }
}
function changeTab (val) { status.value = val; page.value = 1; load() }
function doSearch () { page.value = 1; load() }

async function openDetail (row) {
  detailRow.value = row
  detailDialog.value = true
  detailLoading.value = true
  try {
    detailRow.value = await adminAftersaleApi.detail(row.id)
  } finally { detailLoading.value = false }
}
function evidenceImages (row) {
  return String(row?.evidence || '').split(/\s+/).filter(x => /^(https?:\/\/|\/api\/|\/uploads\/|\/files\/)/.test(x))
}
function evidenceText (row) {
  return String(row?.evidence || '').split(/\s+/).filter(x => x && !/^(https?:\/\/|\/api\/|\/uploads\/|\/files\/)/.test(x)).join(' ')
}
function remainText (row) {
  if (!row || row.remainingSeconds == null) return ''
  if (row.overdue) return '已超时，平台可直接处理'
  const s = Number(row.remainingSeconds)
  const h = Math.floor(s / 3600)
  const m = Math.floor((s % 3600) / 60)
  return `剩余 ${h} 小时 ${m} 分`
}

function openResolve (row, result) {
  resolveRow.value = row
  resolveForm.result = result
  resolveForm.remark = ''
  resolveDialog.value = true
}
async function submitResolve () {
  if (resolveForm.remark.trim().length < 2) return ElMessage.warning('请填写 2~200 个字符的平台处理说明')
  resolveSubmitting.value = true
  try {
    await adminAftersaleApi.resolve(resolveRow.value.id, { result: resolveForm.result, remark: resolveForm.remark.trim() })
    resolveDialog.value = false
    ElMessage.success(resolveForm.result === 'APPROVE' ? '已支持买家并完成处理' : '已驳回买家申请')
    await load()
  } finally { resolveSubmitting.value = false }
}

watch(page, load)
onMounted(load)
</script>

<template>
  <div class="mm-page admin-as-page">
    <div class="page-head">
      <div>
        <h1 class="page-title">售后介入处理</h1>
        <div class="mm-muted">商家驳回后买家可申请平台介入；平台核实后可支持买家退款/换货，或驳回关闭售后单</div>
      </div>
      <div class="head-actions">
        <el-input v-model="keyword" placeholder="搜索售后单/订单/商品/买家/店铺" clearable style="width: 260px" @keyup.enter="doSearch" @clear="doSearch">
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
      <div class="empty-emoji">🐱</div>
      <div class="empty-title">暂无售后单</div>
      <div class="mm-muted">当前筛选条件下没有售后记录</div>
    </div>

    <template v-else>
      <div v-for="row in list" :key="row.id" class="mm-card as-card">
        <div class="as-top">
          <div>
            <div class="as-no">售后单 <b>{{ row.afterSaleNo }}</b> <span class="mm-muted">订单 {{ row.orderNo }}</span></div>
            <div class="as-sub">{{ row.shopName }} · 买家 {{ row.buyerName || '-' }} · {{ row.createdAt?.replace('T', ' ') }}</div>
          </div>
          <div class="as-tags">
            <el-tag :type="typeMeta[row.type]?.type || 'info'" effect="plain">{{ typeMeta[row.type]?.text || row.type }}</el-tag>
            <el-tag :type="statusMeta[row.status]?.type || 'info'" effect="dark" round>{{ statusMeta[row.status]?.text || row.statusText }}</el-tag>
          </div>
        </div>

        <div class="as-body">
          <div class="as-goods">
            <div class="goods-img">
              <img v-if="row.imageUrl" :src="resolveFileUrl(row.imageUrl)" :alt="row.spuName" />
              <span v-else>🐱</span>
            </div>
            <div>
              <div class="goods-name">{{ row.spuName }}</div>
              <div class="mm-muted" style="font-size: 12px">{{ specText(row.spec) || '默认规格' }} · ¥{{ Number(row.unitPrice).toFixed(2) }} × {{ row.quantity }}</div>
            </div>
          </div>
          <div class="as-metrics">
            <div class="metric"><span class="mm-muted">申请退款</span><b class="amount">¥{{ Number(row.refundAmount).toFixed(2) }}</b></div>
            <div class="metric"><span class="mm-muted">申请数量</span><b>{{ row.quantity }} 件</b></div>
          </div>
        </div>

        <div class="as-reason">
          <div><span class="lbl">买家原因</span>{{ row.reason }}<template v-if="row.description">；{{ row.description }}</template></div>
          <div v-if="row.evidence"><span class="lbl">买家凭证</span>
            <div class="evidence-box">
              <el-image v-for="(img, i) in evidenceImages(row)" :key="img + i" :src="resolveFileUrl(img)" :preview-src-list="evidenceImages(row).map(resolveFileUrl)" :initial-index="i" fit="cover" class="evidence-img" preview-teleported />
              <span v-if="evidenceText(row)" class="evidence-note">{{ evidenceText(row) }}</span>
              <span v-if="!evidenceImages(row).length && !evidenceText(row)" class="mm-muted">-</span>
            </div>
          </div>
          <div v-if="row.rejectReason" class="danger"><span class="lbl">商家驳回</span>{{ row.rejectReason }}</div>
          <div v-if="row.returnTrackingNo" class="info"><span class="lbl">买家退货</span>{{ row.returnCarrier }} {{ row.returnTrackingNo }}</div>
          <div v-if="row.exchangeTrackingNo" class="ok"><span class="lbl">换货寄出</span>{{ row.exchangeCarrier }} {{ row.exchangeTrackingNo }}</div>
          <div v-if="row.platformRemark" class="platform"><span class="lbl">平台意见</span>{{ row.platformRemark }}</div>
        </div>

        <div class="as-actions">
          <el-button text size="small" @click="openDetail(row)">查看详情与进度</el-button>
          <span class="spacer"></span>
          <template v-if="row.status === 'PLATFORM'">
            <el-button type="danger" plain round size="small" @click="openResolve(row, 'REJECT')">驳回买家</el-button>
            <el-button type="primary" round size="small" @click="openResolve(row, 'APPROVE')">{{ row.type === 'EXCHANGE' ? '支持换货' : '支持退款' }}</el-button>
          </template>
          <span v-else-if="row.status === 'PENDING'" style="font-size:12px;color:#909399">等待商家处理，超时自动转平台</span>
        </div>
      </div>
      <div class="pager">
        <el-pagination v-model:current-page="page" :page-size="size" :total="total" layout="prev, pager, next, total" background />
      </div>
    </template>

    <el-dialog v-model="detailDialog" :title="`售后详情 · ${detailRow?.afterSaleNo || ''}`" width="600px" append-to-body>
      <div v-loading="detailLoading">
        <template v-if="detailRow">
          <div class="detail-grid">
            <div><span class="mm-muted">售后单号</span><b>{{ detailRow.afterSaleNo }}</b></div>
            <div><span class="mm-muted">订单号</span><b>{{ detailRow.orderNo }}</b></div>
            <div><span class="mm-muted">店铺</span><b>{{ detailRow.shopName }}</b></div>
            <div><span class="mm-muted">买家</span><b>{{ detailRow.buyerName || '-' }}</b></div>
            <div><span class="mm-muted">类型</span><b>{{ detailRow.typeText }}</b></div>
            <div><span class="mm-muted">状态</span><b>{{ detailRow.statusText }}</b></div>
            <div><span class="mm-muted">商品</span><b>{{ detailRow.spuName }} × {{ detailRow.quantity }}</b></div>
            <div><span class="mm-muted">退款金额</span><b class="amount">¥{{ Number(detailRow.refundAmount).toFixed(2) }}</b></div>
            <div v-if="remainText(detailRow)"><span class="mm-muted">处理时限</span><b :class="{ overdue: detailRow.overdue }">{{ remainText(detailRow) }}</b></div>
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
              <el-tag size="small" type="success" effect="plain">已退回买家喵币钱包</el-tag>
            </div>
          </div>
        </template>
      </div>
    </el-dialog>

    <el-dialog v-model="resolveDialog" :title="resolveForm.result === 'APPROVE' ? '支持买家申请' : '驳回买家申请'" width="500px" append-to-body>
      <div v-if="resolveRow" class="resolve-summary">
        <div><b>{{ resolveRow.afterSaleNo }}</b> · {{ typeMeta[resolveRow.type]?.text }} · 申请退款 <b class="amount">¥{{ Number(resolveRow.refundAmount).toFixed(2) }}</b></div>
        <div class="mm-muted" style="margin-top: 4px">买家原因：{{ resolveRow.reason }}</div>
        <div class="resolve-hint">
          {{ resolveForm.result === 'APPROVE'
            ? (resolveRow.type === 'EXCHANGE' ? '支持换货：售后单将进入「待买家退货」，买家寄回后由商家确认并重新寄出换货商品。' : '支持退款：将立即把上述金额退回买家喵币钱包，并将对应数量回补可售库存（若子订单全部退款则订单变为已退款）。')
            : '驳回买家：售后单将关闭（CLOSED），不再退款。' }}
        </div>
      </div>
      <el-form label-position="top" style="margin-top: 12px">
        <el-form-item label="平台处理说明" required>
          <el-input v-model="resolveForm.remark" type="textarea" :rows="3" maxlength="200" show-word-limit placeholder="请填写核实情况与处理依据（2~200 个字符）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="resolveDialog = false">取消</el-button>
        <el-button :type="resolveForm.result === 'APPROVE' ? 'primary' : 'danger'" :loading="resolveSubmitting" @click="submitResolve">确认处理</el-button>
      </template>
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
.as-sub { font-size: 12px; color: var(--mm-text-secondary); margin-top: 4px; }
.as-tags { display: flex; gap: 8px; align-items: center; }
.as-body { display: flex; justify-content: space-between; gap: 16px; margin-top: 12px; padding: 12px; background: var(--mm-bg-page); border-radius: var(--mm-radius-md); flex-wrap: wrap; }
.as-goods { display: flex; gap: 10px; align-items: center; flex: 1; min-width: 220px; }
.goods-img { width: 52px; height: 52px; border-radius: 8px; background: #f0f0f0; overflow: hidden; display: flex; align-items: center; justify-content: center; flex-shrink: 0; font-size: 22px; }
.goods-img img { width: 100%; height: 100%; object-fit: cover; }
.goods-name { font-weight: 600; font-size: 14px; }
.as-metrics { display: flex; gap: 24px; align-items: center; }
.metric { display: flex; flex-direction: column; gap: 2px; font-size: 12px; }
.metric b { font-size: 15px; }
.amount { color: #d94b4b; }
.as-reason { margin-top: 10px; font-size: 13px; display: flex; flex-direction: column; gap: 5px; line-height: 1.6; }
.evidence-box { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; margin-top: 4px; }
.evidence-img { width: 56px; height: 56px; border-radius: 8px; border: 1px solid var(--mm-border); overflow: hidden; }
.evidence-note { font-size: 12px; color: var(--mm-text-secondary); }
.lbl { display: inline-block; width: 72px; color: var(--mm-text-secondary); }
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
.detail-grid { display: grid; grid-template-columns: repeat(2, 1fr); gap: 10px 16px; background: #fafafa; border-radius: 10px; padding: 12px 14px; margin-bottom: 14px; font-size: 13px; }
.detail-grid div { display: flex; flex-direction: column; gap: 2px; }
.detail-grid b.overdue { color: #c2410c; }
.timeline { display: flex; flex-direction: column; gap: 14px; border-left: 2px solid var(--mm-border); margin-left: 6px; padding-left: 16px; }
.tl-item { position: relative; }
.tl-dot { position: absolute; left: -23px; top: 4px; width: 10px; height: 10px; border-radius: 50%; background: #c9cdd4; }
.tl-item.last .tl-dot { background: var(--mm-primary); box-shadow: 0 0 0 3px var(--mm-primary-soft); }
.tl-title { font-weight: 600; font-size: 14px; display: flex; gap: 8px; align-items: center; }
.tl-op { font-size: 11px; font-weight: 400; background: #f2f3f5; color: var(--mm-text-secondary); padding: 1px 6px; border-radius: 4px; }
.tl-desc { font-size: 13px; color: var(--mm-text-secondary); margin-top: 2px; }
.tl-time { font-size: 12px; color: #9aa0a6; margin-top: 2px; }
.refund-list { margin-top: 16px; background: #f7fbf9; border-radius: 10px; padding: 10px 12px; display: flex; flex-direction: column; gap: 6px; }
.refund-row { display: flex; align-items: center; gap: 10px; font-size: 12px; flex-wrap: wrap; }
.resolve-summary { background: #fafafa; border-radius: 10px; padding: 12px 14px; font-size: 13px; }
.resolve-hint { margin-top: 8px; color: #b26a00; background: #fff7e8; border-radius: 8px; padding: 8px 10px; font-size: 12px; line-height: 1.6; }
@media (max-width: 768px) {
  .head-actions { width: 100%; }
  .head-actions .el-input { flex: 1; width: auto !important; }
  .as-card { padding: 14px; }
  .detail-grid { grid-template-columns: 1fr; }
}
</style>