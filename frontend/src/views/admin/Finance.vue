<script setup>
import { onMounted, reactive, ref } from 'vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { adminApi, adminCatalogApi, adminFinanceApi } from '../../api'
import { notifyDataChanged } from '../../utils/dataSync'

const overview = ref({})
const activeTab = ref('settlements')
const loading = ref(true)
const exporting = ref('')

const settlementStatus = { PENDING: { label: '待结算', type: 'warning' }, SETTLED: { label: '已结算', type: 'success' }, CANCELLED: { label: '已取消', type: 'info' }, FROZEN: { label: '冻结中', type: 'danger' } }
const withdrawalStatus = { PENDING: { label: '待审核', type: 'warning' }, PAYABLE: { label: '待打款', type: 'success' }, PAID: { label: '已打款', type: 'success' }, REJECTED: { label: '已驳回', type: 'danger' } }
const commissionStatus = { PENDING: { label: '待结算', type: 'warning' }, SETTLED: { label: '已结算', type: 'success' }, WAIVED: { label: '已冲销', type: 'info' } }
const ledgerTypes = {
  SETTLEMENT_INCOME: '结算入账',
  REFUND_ADJUSTMENT: '退款扣减',
  WITHDRAW_FREEZE: '提现冻结',
  WITHDRAW_PAID: '提现打款',
  WITHDRAW_REJECT: '提现驳回解冻'
}
const scopeLabels = { GLOBAL: '全平台', CATEGORY: '按类目', SHOP: '按店铺' }

const settlements = reactive({ list: [], total: 0, page: 1, size: 10, status: '', keyword: '' })
const withdrawals = reactive({ list: [], total: 0, page: 1, size: 10, status: '' })
const commissions = reactive({ list: [], total: 0, page: 1, size: 10, status: '', keyword: '' })
const ledger = reactive({ list: [], total: 0, page: 1, size: 10, type: '' })
const reconciliations = reactive({ list: [], total: 0, page: 1, size: 10 })
const reversals = reactive({ list: [], total: 0 })

const rules = ref([])
const categories = ref([])
const shops = ref([])
const ruleVisible = ref(false)
const savingRule = ref(false)
const editingRuleId = ref(null)
const ruleForm = reactive({ name: '', scopeType: 'GLOBAL', scopeId: null, ratePercent: 5, priority: 0, enabled: true, remark: '' })

const reconForm = reactive({ startDate: '', endDate: '' })
const generating = ref(false)
const detailVisible = ref(false)
const reconDetail = ref(null)
const accountVisible = ref(false)
const savingAccount = ref(false)
const accountRow = ref(null)
const accountForm = reactive({ accountName: '', bankName: '', accountNo: '' })

function pad (n) { return String(n).padStart(2, '0') }
function dateStr (d) { return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}` }
function initDates () {
  const end = new Date()
  const start = new Date()
  start.setDate(start.getDate() - 6)
  reconForm.startDate = dateStr(start)
  reconForm.endDate = dateStr(end)
}

const money = (v) => `¥${Number(v || 0).toFixed(2)}`
const percent = (v) => `${(Number(v || 0) * 100).toFixed(2)}%`
const timeText = (v) => (v ? String(v).replace('T', ' ').slice(0, 19) : '-')

async function loadOverview () {
  overview.value = await adminFinanceApi.overview()
}

async function loadSettlements () {
  const res = await adminFinanceApi.settlements({ status: settlements.status || undefined, keyword: settlements.keyword || undefined, page: settlements.page, size: settlements.size })
  settlements.list = res.list || []
  settlements.total = res.total || 0
}

async function settleRow (row) {
  await ElMessageBox.confirm(`确认将结算单 ${row.settlementNo} 的 ${money(row.settleAmount)} 结算至店铺「${row.shopName}」可用余额？`, '确认结算', { type: 'warning' })
  await adminFinanceApi.settle(row.id)
  ElMessage.success('结算完成，金额已入账商家可用余额')
  await Promise.all([loadOverview(), loadSettlements()])
  refreshBadges()
}

async function freezeSettlement (row) {
  const { value } = await ElMessageBox.prompt(
    `冻结后该笔 ${money(row.settleAmount)} 不会入账，商家不可提现该笔，直到解冻。请填写冻结原因：`,
    `冻结结算 ${row.settlementNo}`,
    { type: 'warning', inputValidator: (v) => (v && v.trim().length >= 2) || '至少填写 2 个字' }
  )
  await adminFinanceApi.freezeSettlement(row.id, value.trim())
  ElMessage.success('已冻结该笔结算')
  await Promise.all([loadOverview(), loadSettlements()])
  refreshBadges()
}

async function unfreezeSettlement (row) {
  const { value } = await ElMessageBox.prompt(
    `解冻后无进行中售后时将按原结算规则继续结算。请填写解冻原因：`,
    `解冻结算 ${row.settlementNo}`,
    { type: 'warning', inputValidator: (v) => (v && v.trim().length >= 2) || '至少填写 2 个字' }
  )
  const res = await adminFinanceApi.unfreezeSettlement(row.id, value.trim())
  ElMessage.success(res?.status === 'SETTLED' ? '已解冻并完成结算' : '已解冻，结算将继续走完')
  await Promise.all([loadOverview(), loadSettlements()])
  refreshBadges()
}
async function loadReversals () {
  const res = await adminFinanceApi.settlements({ status: 'SETTLED', page: 1, size: 100 })
  const list = (res.list || []).filter((r) => Number(r.refundedAmount || 0) > 0)
  reversals.list = list
  reversals.total = list.length
}

async function reviewReversal (row) {
  const { value } = await ElMessageBox.prompt(
    `结算单 ${row.settlementNo} 已结算后退款 ${money(row.refundedAmount)}，系统已自动冲减佣金与商家余额。请核对后填写复核结论：`,
    '佣金 / 结算冲正复核',
    { type: 'warning', inputValue: '退款金额与佣金冲减一致', inputValidator: (v) => (v && v.trim().length >= 2) || '至少填写 2 个字' }
  )
  await adminFinanceApi.reviewSettlementReversal(row.id, value.trim())
  ElMessage.success('冲正复核已记录')
  await Promise.all([loadOverview(), loadReversals(), loadSettlements()])
  refreshBadges()
}

async function loadWithdrawals () {
  const res = await adminFinanceApi.withdrawals({ status: withdrawals.status || undefined, page: withdrawals.page, size: withdrawals.size })
  withdrawals.list = res.list || []
  withdrawals.total = res.total || 0
}

async function approveWithdrawal (row) {
  await ElMessageBox.confirm(`确认审核通过提现单 ${row.withdrawalNo || row.id}，金额 ${money(row.amount)}？通过后进入「待打款」，还需线下打款并登记凭证。`, '审核通过', { type: 'warning' })
  const res = await adminFinanceApi.approveWithdrawal(row.id)
  if (res && typeof res === 'object') Object.assign(row, res)
  ElMessage.success('已审核通过，进入待打款；请完成转账后登记打款凭证')
  notifyDataChanged('withdrawals', { withdrawalId: row.id })
  await Promise.all([loadOverview(), loadWithdrawals()])
}

async function payWithdrawal (row) {
  const { value } = await ElMessageBox.prompt(
    `请填写已向「${row.accountName || '-'} / ${row.bankName || '-'}」转账 ${money(row.amount)} 的打款凭证号或流水号（4~120 字）。`,
    '确认打款并登记凭证',
    { inputPattern: /^\S[\s\S]{3,119}$/, inputErrorMessage: '请输入 4~120 个字符的打款凭证' }
  )
  await adminFinanceApi.payWithdrawal(row.id, value.trim())
  ElMessage.success('已登记打款凭证，提现单完成，商家端余额与状态已同步')
  notifyDataChanged('withdrawals', { withdrawalId: row.id, paid: true })
  await Promise.all([loadOverview(), loadWithdrawals()])
}

async function rejectWithdrawal (row) {
  const { value } = await ElMessageBox.prompt('请输入驳回原因（将退回商家可用余额）', '驳回提现', {
    inputPattern: /\S{2,200}/,
    inputErrorMessage: '请输入 2~200 个字符的驳回原因'
  })
  await adminFinanceApi.rejectWithdrawal(row.id, value)
  ElMessage.success('已驳回，冻结金额已退回可用余额')
  notifyDataChanged('withdrawals', { withdrawalId: row.id, rejected: true })
  await Promise.all([loadOverview(), loadWithdrawals()])
}

function refreshBadges () {
  window.dispatchEvent(new Event('mm:admin-badges-refresh'))
}

function openAccountDialog (row) {
  accountRow.value = row
  accountForm.accountName = row.accountName || ''
  accountForm.bankName = row.bankName || ''
  accountForm.accountNo = row.accountNo || ''
  accountVisible.value = true
}

async function saveWithdrawalAccount () {
  if (!accountRow.value) return
  if (!accountForm.accountName.trim() || !accountForm.bankName.trim() || !accountForm.accountNo.trim()) {
    return ElMessage.warning('请完整填写收款户名、开户行和账号')
  }
  savingAccount.value = true
  try {
    const res = await adminFinanceApi.updateWithdrawalAccount(accountRow.value.id, {
      accountName: accountForm.accountName.trim(),
      bankName: accountForm.bankName.trim(),
      accountNo: accountForm.accountNo.trim()
    })
    if (res && typeof res === 'object') Object.assign(accountRow.value, res)
    ElMessage.success('收款账户已核对并同步为店铺默认账户')
    accountVisible.value = false
    await Promise.all([loadOverview(), loadWithdrawals()])
  } catch (e) {
    ElMessage.error(e?.message || '账户核对失败')
  } finally {
    savingAccount.value = false
  }
}
async function loadRules () {
  rules.value = await adminFinanceApi.rules()
}

async function loadCommissions () {
  const res = await adminFinanceApi.commissions({ status: commissions.status || undefined, keyword: commissions.keyword || undefined, page: commissions.page, size: commissions.size })
  commissions.list = res.list || []
  commissions.total = res.total || 0
}

async function loadLedger () {
  const res = await adminFinanceApi.ledger({ type: ledger.type || undefined, page: ledger.page, size: ledger.size })
  ledger.list = res.list || []
  ledger.total = res.total || 0
}

async function loadReconciliations () {
  const res = await adminFinanceApi.reconciliations({ page: reconciliations.page, size: reconciliations.size })
  reconciliations.list = res.list || []
  reconciliations.total = res.total || 0
}

async function openRuleDialog (row) {
  if (!categories.value.length) categories.value = await adminCatalogApi.categories().catch(() => [])
  if (!shops.value.length) {
    const res = await adminApi.shops({ page: 1, size: 100 }).catch(() => ({ list: [] }))
    shops.value = res.list || []
  }
  if (row) {
    editingRuleId.value = row.id
    Object.assign(ruleForm, {
      name: row.name,
      scopeType: row.scopeType,
      scopeId: row.scopeId ? Number(row.scopeId) : null,
      ratePercent: Number((Number(row.rate) * 100).toFixed(4)),
      priority: row.priority || 0,
      enabled: !!row.enabled,
      remark: row.remark || ''
    })
  } else {
    editingRuleId.value = null
    Object.assign(ruleForm, { name: '', scopeType: 'GLOBAL', scopeId: null, ratePercent: 5, priority: 0, enabled: true, remark: '' })
  }
  ruleVisible.value = true
}

async function submitRule () {
  if (!ruleForm.name.trim()) {
    ElMessage.warning('请填写规则名称')
    return
  }
  const ratePercent = Number(ruleForm.ratePercent)
  if (Number.isNaN(ratePercent) || ratePercent < 0 || ratePercent > 100) {
    ElMessage.warning('佣金比例需在 0% ~ 100% 之间')
    return
  }
  if (ruleForm.scopeType !== 'GLOBAL' && !ruleForm.scopeId) {
    ElMessage.warning('请选择适用类目或店铺')
    return
  }
  const payload = {
    name: ruleForm.name.trim(),
    scopeType: ruleForm.scopeType,
    scopeId: ruleForm.scopeType === 'GLOBAL' ? null : ruleForm.scopeId,
    rate: Number((ratePercent / 100).toFixed(4)),
    priority: Number(ruleForm.priority || 0),
    enabled: ruleForm.enabled,
    remark: ruleForm.remark
  }
  savingRule.value = true
  try {
    if (editingRuleId.value) {
      await adminFinanceApi.updateRule(editingRuleId.value, payload)
      ElMessage.success('佣金规则已更新')
    } else {
      await adminFinanceApi.createRule(payload)
      ElMessage.success('佣金规则已新增')
    }
    ruleVisible.value = false
    await loadRules()
  } finally {
    savingRule.value = false
  }
}

async function generateRecon () {
  if (!reconForm.startDate || !reconForm.endDate) {
    ElMessage.warning('请选择对账起止日期')
    return
  }
  generating.value = true
  try {
    const res = await adminFinanceApi.generateReconciliation({ ...reconForm })
    ElMessage.success(res.status === 'BALANCED' ? '对账完成：账平' : '对账完成：发现差异，请查看详情')
    reconciliations.page = 1
    await loadReconciliations()
    await openReconDetail(res)
  } finally {
    generating.value = false
  }
}

async function openReconDetail (row) {
  reconDetail.value = row.detail ? row : await adminFinanceApi.reconciliationDetail(row.id)
  detailVisible.value = true
}


async function exportFinance (type, params) {
  exporting.value = type
  try {
    const blob = await adminFinanceApi.exportCsv(type, params)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `miaomiao-finance-${type}.csv`
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
    ElMessage.success('导出成功')
  } catch (e) {
    ElMessage.error(e?.message || '导出失败')
  } finally {
    exporting.value = ''
  }
}

function exportReconDetail () {
  if (!reconDetail.value) return
  const rows = [['店铺', '子订单数', '订单净额', '净佣金', '已生成结算', '未结算', '差异']]
  for (const r of (reconDetail.value.detail || [])) {
    rows.push([r.shopName, r.subCount, Number(r.orderAmount || 0).toFixed(2), Number(r.commissionAmount || 0).toFixed(2), Number(r.settlementAmount || 0).toFixed(2), Number(r.unsettledAmount || 0).toFixed(2), Number(r.diff || 0).toFixed(2)])
  }
  const csv = '\uFEFF' + rows.map(r => r.map(v => `"${String(v ?? '').replace(/"/g, '""')}"`).join(',')).join('\r\n')
  const blob = new Blob([csv], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `miaomiao-recon-${reconDetail.value.reconNo || reconDetail.value.id}.csv`
  document.body.appendChild(a); a.click(); a.remove(); URL.revokeObjectURL(url)
}
async function loadAll () {
  loading.value = true
  try {
    initDates()
    await Promise.all([loadOverview(), loadSettlements(), loadReversals(), loadWithdrawals(), loadRules(), loadCommissions(), loadLedger(), loadReconciliations()])
  } finally {
    loading.value = false
  }
}

onMounted(loadAll)
</script>

<template>
  <div v-loading="loading">
    <div v-if="loading" class="mm-card" style="min-height: 420px"></div>
    <div v-else>
    <div class="mm-card">
      <div class="page-head">
        <div>
          <h2 class="mm-title">平台财务中心</h2>
          <div class="mm-muted">财务口径：结算金额=货款+运费-退款；数据看板 GMV 按商品成交额（不含运费）展示。佣金按商品实付金额（商品金额 - 优惠券）的 5% 计算，运费与平台券不重复计提。支付即生成待结算；确认收货/虚拟交付后系统自动结算，无需人工逐单审批；售后纠纷自动冻结，管理员只处理冻结异常单。</div>
        </div>
        <el-button @click="loadAll">刷新数据</el-button>
      </div>
      <div class="stat-grid">
        <div class="stat-box primary">
          <div class="stat-label">待结算金额</div>
          <div class="stat-value">{{ money(overview.pendingSettlementAmount) }}</div>
          <div class="stat-sub">{{ overview.pendingSettlementCount || 0 }} 笔待处理，含冻结 {{ money(overview.frozenSettlementAmount) }}</div>
        </div>
        <div class="stat-box warn">
          <div class="stat-label">待审核提现</div>
          <div class="stat-value">{{ money(overview.pendingWithdrawalAmount) }}</div>
          <div class="stat-sub">{{ overview.pendingWithdrawalCount || 0 }} 笔申请待审核</div>
        </div>
        <div class="stat-box">
          <div class="stat-label">累计平台佣金</div>
          <div class="stat-value">{{ money(overview.totalCommission) }}</div>
          <div class="stat-sub">已扣除退款佣金</div>
        </div>
        <div class="stat-box">
          <div class="stat-label">累计已结算</div>
          <div class="stat-value">{{ money(overview.totalSettled) }}</div>
          <div class="stat-sub">已入账商家</div>
        </div>
        <div class="stat-box">
          <div class="stat-label">累计已提现</div>
          <div class="stat-value">{{ money(overview.totalWithdrawn) }}</div>
          <div class="stat-sub">商家已打款</div>
        </div>
        <div class="stat-box">
          <div class="stat-label">商家账户余额</div>
          <div class="stat-value">{{ money(Number(overview.totalAvailableBalance || 0) + Number(overview.totalFrozenBalance || 0)) }}</div>
          <div class="stat-sub">可用 {{ money(overview.totalAvailableBalance) }} · 冻结 {{ money(overview.totalFrozenBalance) }}</div>
        </div>
      </div>
    </div>

    <div class="mm-card">
      <el-tabs v-model="activeTab">
        <el-tab-pane label="商家结算" name="settlements">
          <div class="toolbar">
            <el-select v-model="settlements.status" clearable placeholder="全部状态" style="width: 140px" @change="settlements.page = 1; loadSettlements()">
              <el-option label="待结算" value="PENDING" />
              <el-option label="已结算" value="SETTLED" />
              <el-option label="已取消" value="CANCELLED" />
              <el-option label="冻结中" value="FROZEN" />
            </el-select>
            <el-input v-model="settlements.keyword" clearable placeholder="订单号 / 子订单号 / 店铺名" style="width: 240px" @keyup.enter="settlements.page = 1; loadSettlements()" @clear="settlements.page = 1; loadSettlements()" />
            <el-button type="primary" @click="settlements.page = 1; loadSettlements()">查询</el-button>
            <el-button :loading="exporting === 'settlements'" @click="exportFinance('settlements', { status: settlements.status || undefined, keyword: settlements.keyword || undefined })">导出 CSV</el-button>
          </div>
          <el-table class="settlement-table" :data="settlements.list" size="small" scrollbar-always-on>
            <el-table-column label="结算单号" min-width="132">
              <template #default="{ row }"><MmCopyId :value="row.settlementNo" tip="点击复制结算单号" :width="'118px'" /></template>
            </el-table-column>
            <el-table-column prop="shopName" label="店铺" min-width="96" show-overflow-tooltip />
            <el-table-column label="订单 / 子订单" min-width="168">
              <template #default="{ row }">
                <div class="cell-break">{{ row.orderNo }}</div>
                <div class="mm-muted cell-break">{{ row.subOrderNo }}</div>
              </template>
            </el-table-column>
            <el-table-column label="金额明细" min-width="158">
              <template #default="{ row }">
                <div class="money-lines">
                  <span>货款+运费 {{ money(Number(row.goodsAmount) + Number(row.freightAmount)) }}</span>
                  <span v-if="Number(row.refundedAmount) > 0" class="refund-line">退款 -{{ money(row.refundedAmount) }}</span>
                  <span class="mm-muted">佣金 {{ money(row.commissionAmount) }}</span>
                  <strong>应结 {{ money(row.settleAmount) }}</strong>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="82">
              <template #default="{ row }">
                <el-tag :type="settlementStatus[row.status]?.type" size="small">{{ settlementStatus[row.status]?.label || row.status }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="86">
              <template #default="{ row }">
                <el-button v-if="row.status === 'PENDING'" link type="warning" @click="freezeSettlement(row)">冻结</el-button>
                <el-button v-else-if="row.status === 'FROZEN'" link type="primary" @click="unfreezeSettlement(row)">解冻</el-button>
                <span v-else class="mm-muted">-</span>
              </template>
            </el-table-column>
          </el-table>
          <div class="settlement-cards">
            <div v-for="row in settlements.list" :key="row.id" class="settle-card">
              <div class="settle-card-head">
                <div class="settle-no">{{ row.settlementNo }}</div>
                <el-tag :type="settlementStatus[row.status]?.type" size="small">{{ settlementStatus[row.status]?.label || row.status }}</el-tag>
              </div>
              <div class="settle-shop">{{ row.shopName }}</div>
              <div class="settle-order">
                <span>{{ row.orderNo }}</span>
                <span class="mm-muted">{{ row.subOrderNo }}</span>
              </div>
              <div class="settle-money">
                <div><span>货款+运费</span><b>{{ money(Number(row.goodsAmount) + Number(row.freightAmount)) }}</b></div>
                <div v-if="Number(row.refundedAmount) > 0"><span>退款</span><b class="refund-line">-{{ money(row.refundedAmount) }}</b></div>
                <div><span>佣金</span><b>{{ money(row.commissionAmount) }}</b></div>
                <div><span>应结</span><b class="settle-amount">{{ money(row.settleAmount) }}</b></div>
              </div>
              <div class="settle-actions">
                <el-button v-if="row.status === 'PENDING'" link type="warning" @click="freezeSettlement(row)">冻结结算</el-button>
                <el-button v-else-if="row.status === 'FROZEN'" link type="primary" @click="unfreezeSettlement(row)">解冻结算</el-button>
              </div>
            </div>
          </div>
          <el-pagination v-model:current-page="settlements.page" :page-size="settlements.size" :total="settlements.total" layout="total, prev, pager, next" class="pager" @current-change="loadSettlements" />
        </el-tab-pane>

        <el-tab-pane label="退款冲正复核" name="reversals">
          <el-alert type="info" :closable="false" show-icon style="margin-bottom:12px"
            title="已结算订单发生退款时，系统会自动冲减佣金并回冲商家余额；这里列出所有已结算退款记录，供财务核对留痕。" />
          <el-table :data="reversals.list" size="small" scrollbar-always-on>
            <el-table-column label="结算单号" min-width="150">
              <template #default="{ row }"><MmCopyId :value="row.settlementNo" tip="点击复制结算单号" :width="132" /></template>
            </el-table-column>
            <el-table-column prop="shopName" label="店铺" min-width="110" show-overflow-tooltip />
            <el-table-column label="订单 / 子订单" min-width="170">
              <template #default="{ row }">
                <div class="cell-break">{{ row.orderNo }}</div>
                <div class="mm-muted cell-break">{{ row.subOrderNo }}</div>
              </template>
            </el-table-column>
            <el-table-column label="退款冲减" width="110">
              <template #default="{ row }"><b class="refund-line">-{{ money(row.refundedAmount) }}</b></template>
            </el-table-column>
            <el-table-column label="当前佣金 / 应结" width="150">
              <template #default="{ row }">
                <div>佣金 {{ money(row.commissionAmount) }}</div>
                <div class="mm-muted">应结 {{ money(row.settleAmount) }}</div>
              </template>
            </el-table-column>
            <el-table-column prop="remark" label="复核留痕" min-width="220" show-overflow-tooltip />
            <el-table-column label="操作" width="100">
              <template #default="{ row }">
                <el-button link type="primary" @click="reviewReversal(row)">复核确认</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-empty v-if="!reversals.list.length" description="暂无已结算退款冲正记录" :image-size="60" />
        </el-tab-pane>

        <el-tab-pane label="提现审核" name="withdrawals">
          <div class="toolbar">
            <el-select v-model="withdrawals.status" clearable placeholder="全部状态" style="width: 140px" @change="withdrawals.page = 1; loadWithdrawals()">
              <el-option label="待审核" value="PENDING" />
              <el-option label="待打款" value="PAYABLE" />
              <el-option label="已打款" value="PAID" />
              <el-option label="已驳回" value="REJECTED" />
            </el-select>
            <el-button :loading="exporting === 'withdrawals'" @click="exportFinance('withdrawals', { status: withdrawals.status || undefined })">导出 CSV</el-button>
          </div>
          <el-table :data="withdrawals.list" size="small" scrollbar-always-on>
            <el-table-column label="提现单号" min-width="180"><template #default="{ row }"><MmCopyId :value="row.withdrawalNo" tip="点击复制提现单号" :width="160" /></template></el-table-column>
            <el-table-column prop="shopName" label="店铺" min-width="130" />
            <el-table-column label="金额" width="110">
              <template #default="{ row }"><strong>{{ money(row.amount) }}</strong></template>
            </el-table-column>
            <el-table-column label="收款信息" min-width="210">
              <template #default="{ row }">
                <div>{{ row.accountName }} · {{ row.bankName }}</div>
                <div class="mm-muted">
                  {{ row.accountNo }}
                  <el-button v-if="row.status === 'PENDING' || row.status === 'PAYABLE'" link type="primary" @click="openAccountDialog(row)">核对</el-button>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag :type="withdrawalStatus[row.status]?.type" size="small">{{ withdrawalStatus[row.status]?.label || row.status }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="申请时间" width="160">
              <template #default="{ row }">{{ timeText(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="150">
              <template #default="{ row }">
                <template v-if="row.status === 'PENDING' || row.status === 'PAYABLE'">
                  <el-button v-if="row.status === 'PENDING'" link type="primary" @click="approveWithdrawal(row)">审核通过</el-button>
                  <el-button v-if="row.status === 'PENDING' || row.status === 'PAYABLE'" link type="success" @click="payWithdrawal(row)">确认打款</el-button>
                  <el-button link type="danger" @click="rejectWithdrawal(row)">驳回</el-button>
                </template>
                <span v-else class="mm-muted">{{ row.rejectReason || '-' }}</span>
              </template>
            </el-table-column>
          </el-table>
          <el-pagination v-model:current-page="withdrawals.page" :page-size="withdrawals.size" :total="withdrawals.total" layout="total, prev, pager, next" class="pager" @current-change="loadWithdrawals" />
        </el-tab-pane>

        <el-tab-pane label="佣金规则" name="rules">
          <div class="toolbar">
            <el-button type="primary" @click="openRuleDialog(null)">新增规则</el-button>
            <span class="mm-muted tip">匹配优先级：店铺规则 &gt; 类目规则 &gt; 全平台规则；同一范围按优先级数值降序</span>
          </div>
          <el-table :data="rules" size="small" scrollbar-always-on>
            <el-table-column prop="name" label="规则名称" min-width="150" />
            <el-table-column label="范围" width="100">
              <template #default="{ row }">{{ scopeLabels[row.scopeType] || row.scopeType }}</template>
            </el-table-column>
            <el-table-column prop="scopeName" label="适用对象" min-width="140" />
            <el-table-column label="佣金比例" width="100">
              <template #default="{ row }">{{ percent(row.rate) }}</template>
            </el-table-column>
            <el-table-column prop="priority" label="优先级" width="80" />
            <el-table-column label="状态" width="80">
              <template #default="{ row }">
                <el-tag :type="row.enabled ? 'success' : 'info'" size="small">{{ row.enabled ? '启用' : '停用' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="remark" label="备注" min-width="160" show-overflow-tooltip />
            <el-table-column label="操作" width="80">
              <template #default="{ row }">
                <el-button link type="primary" @click="openRuleDialog(row)">编辑</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="佣金明细" name="commissions">
          <div class="toolbar">
            <el-select v-model="commissions.status" clearable placeholder="全部状态" style="width: 140px" @change="commissions.page = 1; loadCommissions()">
              <el-option label="待结算" value="PENDING" />
              <el-option label="已结算" value="SETTLED" />
              <el-option label="已冲销" value="WAIVED" />
            </el-select>
            <el-input v-model="commissions.keyword" clearable placeholder="订单号 / 商品 / 店铺" style="width: 230px" @keyup.enter="commissions.page = 1; loadCommissions()" @clear="commissions.page = 1; loadCommissions()" />
            <el-button type="primary" @click="commissions.page = 1; loadCommissions()">查询</el-button>
            <el-button :loading="exporting === 'commissions'" @click="exportFinance('commissions', { status: commissions.status || undefined, keyword: commissions.keyword || undefined })">导出 CSV</el-button>
          </div>
          <el-table :data="commissions.list" size="small" scrollbar-always-on>
            <el-table-column label="订单号" min-width="170"><template #default="{ row }"><MmCopyId :value="row.orderNo" tip="点击复制订单号" :width="150" /></template></el-table-column>
            <el-table-column prop="shopName" label="店铺" min-width="120" />
            <el-table-column prop="spuName" label="商品" min-width="150" show-overflow-tooltip />
            <el-table-column prop="ruleName" label="规则快照" min-width="130" />
            <el-table-column label="费率" width="80">
              <template #default="{ row }">{{ percent(row.rate) }}</template>
            </el-table-column>
            <el-table-column label="基数" width="100">
              <template #default="{ row }">{{ money(row.baseAmount) }}</template>
            </el-table-column>
            <el-table-column label="佣金 / 退款" min-width="140">
              <template #default="{ row }">{{ money(row.commissionAmount) }} / {{ money(row.refundedCommissionAmount) }}</template>
            </el-table-column>
            <el-table-column label="净佣金" width="100">
              <template #default="{ row }">{{ money(row.netCommission) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="85">
              <template #default="{ row }">
                <el-tag :type="commissionStatus[row.status]?.type" size="small">{{ commissionStatus[row.status]?.label || row.status }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="时间" width="155">
              <template #default="{ row }">{{ timeText(row.createdAt) }}</template>
            </el-table-column>
          </el-table>
          <el-pagination v-model:current-page="commissions.page" :page-size="commissions.size" :total="commissions.total" layout="total, prev, pager, next" class="pager" @current-change="loadCommissions" />
        </el-tab-pane>

        <el-tab-pane label="资金流水" name="ledger">
          <div class="toolbar">
            <el-select v-model="ledger.type" clearable placeholder="全部类型" style="width: 160px" @change="ledger.page = 1; loadLedger()">
              <el-option v-for="(label, key) in ledgerTypes" :key="key" :label="label" :value="key" />
            </el-select>
            <el-button :loading="exporting === 'ledger'" @click="exportFinance('ledger', { ledgerType: ledger.type || undefined })">导出 CSV</el-button>
          </div>
          <el-table :data="ledger.list" size="small" scrollbar-always-on>
            <el-table-column label="流水号" min-width="180"><template #default="{ row }"><MmCopyId :value="row.ledgerNo" tip="点击复制流水号" :width="160" /></template></el-table-column>
            <el-table-column prop="shopName" label="店铺" min-width="120" />
            <el-table-column label="类型" width="115">
              <template #default="{ row }">{{ ledgerTypes[row.type] || row.type }}</template>
            </el-table-column>
            <el-table-column label="金额" width="105">
              <template #default="{ row }">{{ money(row.amount) }}</template>
            </el-table-column>
            <el-table-column label="可用变动" width="100">
              <template #default="{ row }">
                <span :class="Number(row.availableChange) >= 0 ? 'plus' : 'minus'">{{ Number(row.availableChange) >= 0 ? '+' : '' }}{{ Number(row.availableChange || 0).toFixed(2) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="冻结变动" width="100">
              <template #default="{ row }">
                <span :class="Number(row.frozenChange) >= 0 ? 'plus' : 'minus'">{{ Number(row.frozenChange) >= 0 ? '+' : '' }}{{ Number(row.frozenChange || 0).toFixed(2) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="变动后可用" width="110">
              <template #default="{ row }">{{ money(row.availableAfter) }}</template>
            </el-table-column>
            <el-table-column prop="remark" label="备注" min-width="180" show-overflow-tooltip />
            <el-table-column label="时间" width="155">
              <template #default="{ row }">{{ timeText(row.createdAt) }}</template>
            </el-table-column>
          </el-table>
          <el-pagination v-model:current-page="ledger.page" :page-size="ledger.size" :total="ledger.total" layout="total, prev, pager, next" class="pager" @current-change="loadLedger" />
        </el-tab-pane>

        <el-tab-pane label="平台对账" name="reconciliation">
          <div class="toolbar">
            <el-date-picker v-model="reconForm.startDate" type="date" value-format="YYYY-MM-DD" placeholder="开始日期" style="width: 150px" />
            <span>至</span>
            <el-date-picker v-model="reconForm.endDate" type="date" value-format="YYYY-MM-DD" placeholder="结束日期" style="width: 150px" />
            <el-button type="primary" :loading="generating" @click="generateRecon">生成对账</el-button>
            <el-button :loading="exporting === 'reconciliations'" @click="exportFinance('reconciliations')">导出对账列表</el-button>
            <span class="mm-muted tip">核对所选区间支付、退款、佣金、结算与未结算资金；状态为「账平」表示差异为 0</span>
          </div>
          <el-table :data="reconciliations.list" size="small" scrollbar-always-on>
            <el-table-column label="对账单号" min-width="180"><template #default="{ row }"><MmCopyId :value="row.reconNo" tip="点击复制对账单号" :width="160" /></template></el-table-column>
            <el-table-column label="对账区间" width="180">
              <template #default="{ row }">{{ row.periodStart }} ~ {{ row.periodEnd }}</template>
            </el-table-column>
            <el-table-column label="收款" width="105"><template #default="{ row }">{{ money(row.paidAmount) }}</template></el-table-column>
            <el-table-column label="退款" width="105"><template #default="{ row }">{{ money(row.refundedAmount) }}</template></el-table-column>
            <el-table-column label="净收款" width="105"><template #default="{ row }">{{ money(row.netCollected) }}</template></el-table-column>
            <el-table-column label="佣金" width="100"><template #default="{ row }">{{ money(row.commissionAmount) }}</template></el-table-column>
            <el-table-column label="结算总额" width="105"><template #default="{ row }">{{ money(row.settlementTotal) }}</template></el-table-column>
            <el-table-column label="未结算" width="100"><template #default="{ row }">{{ money(row.unsettledAmount) }}</template></el-table-column>
            <el-table-column label="差异" width="95">
              <template #default="{ row }">
                <span :class="Number(row.checkDiff) === 0 ? 'plus' : 'minus'">{{ money(row.checkDiff) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="85">
              <template #default="{ row }">
                <el-tag :type="row.status === 'BALANCED' ? 'success' : 'danger'" size="small">{{ row.status === 'BALANCED' ? '账平' : '有差异' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="生成时间" width="155">
              <template #default="{ row }">{{ timeText(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="75">
              <template #default="{ row }">
                <el-button link type="primary" @click="openReconDetail(row)">详情</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-pagination v-model:current-page="reconciliations.page" :page-size="reconciliations.size" :total="reconciliations.total" layout="total, prev, pager, next" class="pager" @current-change="loadReconciliations" />
        </el-tab-pane>
      </el-tabs>
    </div>

    <el-dialog v-model="accountVisible" title="人工核对提现收款账户" width="520px">
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        title="核对后立即生效"
        description="保存会同时修正本提现单与店铺默认收款账户，避免审核后打款仍走旧账号；已打款或已驳回的提现单不能修改。"
        style="margin-bottom: 14px"
      />
      <el-form :model="accountForm" label-width="90px">
        <el-form-item label="收款户名">
          <el-input v-model="accountForm.accountName" maxlength="60" placeholder="与银行卡一致的姓名" />
        </el-form-item>
        <el-form-item label="开户行">
          <el-input v-model="accountForm.bankName" maxlength="100" placeholder="如：建设银行惠州分行" />
        </el-form-item>
        <el-form-item label="收款账号">
          <el-input v-model="accountForm.accountNo" maxlength="60" placeholder="银行卡号" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="accountVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingAccount" @click="saveWithdrawalAccount">确认核对并保存</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="ruleVisible" :title="editingRuleId ? '编辑佣金规则' : '新增佣金规则'" width="500px">
      <el-form :model="ruleForm" label-width="100px">
        <el-form-item label="规则名称">
          <el-input v-model="ruleForm.name" maxlength="100" placeholder="如：数码类目佣金 / 默认平台服务费" />
        </el-form-item>
        <el-form-item label="适用范围">
          <el-radio-group v-model="ruleForm.scopeType" @change="ruleForm.scopeId = null">
            <el-radio-button label="GLOBAL">全平台</el-radio-button>
            <el-radio-button label="CATEGORY">按类目</el-radio-button>
            <el-radio-button label="SHOP">按店铺</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="ruleForm.scopeType === 'CATEGORY'" label="选择类目">
          <el-select v-model="ruleForm.scopeId" filterable placeholder="请选择类目" style="width: 100%">
            <el-option v-for="c in categories" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="ruleForm.scopeType === 'SHOP'" label="选择店铺">
          <el-select v-model="ruleForm.scopeId" filterable placeholder="请选择店铺" style="width: 100%">
            <el-option v-for="s in shops" :key="s.id" :label="s.shopName" :value="s.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="佣金比例">
          <el-input v-model="ruleForm.ratePercent" type="number" min="0" max="100" step="0.01" placeholder="如 5 表示 5%">
            <template #append>%</template>
          </el-input>
        </el-form-item>
        <el-form-item label="优先级">
          <el-input-number v-model="ruleForm.priority" :min="0" :max="999" />
          <span class="mm-muted form-tip">同一范围内数值越大越优先</span>
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="ruleForm.enabled" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="ruleForm.remark" type="textarea" :rows="2" maxlength="255" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="ruleVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingRule" @click="submitRule">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="detailVisible" title="对账详情" width="760px">
      <template v-if="reconDetail">
        <div class="recon-summary">
          <div><span class="mm-muted">对账单号：</span>{{ reconDetail.reconNo }}</div>
          <div><span class="mm-muted">对账区间：</span>{{ reconDetail.periodStart }} ~ {{ reconDetail.periodEnd }}</div>
          <div><span class="mm-muted">收款 / 退款 / 净收款：</span>{{ money(reconDetail.paidAmount) }} / {{ money(reconDetail.refundedAmount) }} / {{ money(reconDetail.netCollected) }}</div>
          <div><span class="mm-muted">佣金 / 结算总额 / 未结算：</span>{{ money(reconDetail.commissionAmount) }} / {{ money(reconDetail.settlementTotal) }} / {{ money(reconDetail.unsettledAmount) }}</div>
          <div><span class="mm-muted">区间结算入账 / 待结算 / 提现打款：</span>{{ money(reconDetail.settledAmount) }} / {{ money(reconDetail.pendingSettlementAmount) }} / {{ money(reconDetail.withdrawalAmount) }}</div>
          <el-alert :type="reconDetail.status === 'BALANCED' ? 'success' : 'error'" :closable="false" show-icon>
            <template #title>{{ reconDetail.status === 'BALANCED' ? '账平：资金核对无差异' : `存在差异：${money(reconDetail.checkDiff)}` }}</template>
          </el-alert>
        </div>
        <div style="text-align: right; margin: 8px 0"><el-button size="small" @click="exportReconDetail">导出本对账单</el-button></div>
        <el-table :data="reconDetail.detail || []" size="small" scrollbar-always-on>
          <el-table-column prop="shopName" label="店铺" min-width="130" />
          <el-table-column prop="subCount" label="子订单数" width="90" />
          <el-table-column label="订单净额" width="110"><template #default="{ row }">{{ money(row.orderAmount) }}</template></el-table-column>
          <el-table-column label="净佣金" width="105"><template #default="{ row }">{{ money(row.commissionAmount) }}</template></el-table-column>
          <el-table-column label="已生成结算" width="110"><template #default="{ row }">{{ money(row.settlementAmount) }}</template></el-table-column>
          <el-table-column label="未结算" width="105"><template #default="{ row }">{{ money(row.unsettledAmount) }}</template></el-table-column>
          <el-table-column label="差异" width="95"><template #default="{ row }"><span :class="Number(row.diff) === 0 ? 'plus' : 'minus'">{{ money(row.diff) }}</span></template></el-table-column>
        </el-table>
      </template>
    </el-dialog>
    </div>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 18px;
}
.stat-grid {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 10px;
}
.stat-box {
  border: 1px solid transparent;
  border-radius: var(--mm-radius-lg);
  padding: 13px 14px;
  background: var(--mm-bg-card);
  box-shadow: var(--mm-shadow-1);
  transition: box-shadow var(--mm-transition), transform var(--mm-transition);
}
.stat-box:hover {
  box-shadow: var(--mm-shadow-hover);
  transform: translateY(-2px);
}
.stat-box.primary {
  background: var(--mm-primary-soft);
  border-color: transparent;
}
.stat-box.warn {
  background: var(--mm-color-warning-soft);
  border-color: transparent;
}
.stat-label {
  font-size: 13px;
  color: var(--mm-text-secondary);
}
.stat-value {
  font-size: 20px;
  font-weight: 700;
  margin: 6px 0 3px;
}
.stat-box.primary .stat-value {
  color: var(--mm-primary);
}
.stat-box.warn .stat-value {
  color: #d97706;
}
.stat-sub {
  font-size: 12px;
  color: var(--mm-text-secondary);
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}
.tip {
  font-size: 12px;
}
.pager {
  margin-top: 14px;
  justify-content: flex-end;
}
.plus {
  color: #2f9e44;
}
.minus {
  color: #e03131;
}
.form-tip {
  margin-left: 10px;
  font-size: 12px;
}
.recon-summary {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-bottom: 14px;
  font-size: 14px;
}
@media (max-width: 1100px) {
  .stat-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}
@media (max-width: 700px) {
  .stat-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
.cell-break {
  word-break: break-all;
  line-height: 1.35;
}
.money-lines {
  display: flex;
  flex-direction: column;
  gap: 1px;
  line-height: 1.35;
  font-size: 12px;
}
.money-lines strong {
  color: var(--mm-text-1);
}
.refund-line {
  color: #e03131;
}
.settlement-cards { display: none; }
@media (max-width: 1100px) {
  .settlement-table { display: none; }
  .settlement-cards {
    display: grid;
    gap: 10px;
  }
  .settle-card {
    border: 1px solid var(--mm-border);
    border-radius: 12px;
    padding: 12px;
    background: var(--mm-bg-card);
  }
  .settle-card-head {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 8px;
  }
  .settle-no {
    font-family: ui-monospace, Menlo, Consolas, monospace;
    font-size: 12px;
    word-break: break-all;
  }
  .settle-shop {
    margin-top: 6px;
    font-weight: 600;
  }
  .settle-order {
    display: flex;
    flex-direction: column;
    gap: 2px;
    margin-top: 4px;
    font-size: 12px;
    word-break: break-all;
  }
  .settle-money {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 4px 10px;
    margin-top: 8px;
    font-size: 12px;
  }
  .settle-money div {
    display: flex;
    justify-content: space-between;
    gap: 6px;
  }
  .settle-amount { color: var(--mm-brand); }
}
</style>
