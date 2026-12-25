<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { mallApi, shopFinanceApi } from '../../api'
import { onDataChanged } from '../../utils/dataSync'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import { useUserStore } from '../../stores/user'

const props = defineProps({ id: { type: String, required: true } })
const router = useRouter()
const userStore = useUserStore()
const shopId = computed(() => Number(props.id))
const canOperate = computed(() => userStore.hasPermission('shop:finance:operate'))

const loading = ref(true)
const ready = ref(false)
const account = ref({})
const activeTab = ref('settlements')

const settlementStatus = { PENDING: { label: '待结算', type: 'warning' }, FROZEN: { label: '结算冻结', type: 'danger' }, SETTLED: { label: '已结算', type: 'success' }, CANCELLED: { label: '已取消', type: 'info' } }
const withdrawalStatus = { PENDING: { label: '待审核', type: 'warning' }, PAYABLE: { label: '待打款（自动通过）', type: 'success' }, PAID: { label: '已打款', type: 'success' }, REJECTED: { label: '已驳回', type: 'danger' } }
const commissionStatus = { PENDING: { label: '待结算', type: 'warning' }, SETTLED: { label: '已结算', type: 'success' }, WAIVED: { label: '已冲销', type: 'info' } }
const ledgerTypes = {
  SETTLEMENT_INCOME: '结算入账',
  REFUND_ADJUSTMENT: '退款扣减',
  WITHDRAW_FREEZE: '提现冻结',
  WITHDRAW_PAID: '提现打款',
  WITHDRAW_REJECT: '提现驳回解冻'
}

const settlements = reactive({ list: [], total: 0, page: 1, size: 10, status: '' })
const commissions = reactive({ list: [], total: 0, page: 1, size: 10, status: '' })
const ledger = reactive({ list: [], total: 0, page: 1, size: 10, type: '' })
const withdrawals = reactive({ list: [], total: 0, page: 1, size: 10, status: '' })

const withdrawVisible = ref(false)
const payout = reactive({ autoWithdrawEnabled: false, autoWithdrawThreshold: 500, payoutAccountName: '', payoutBankName: '', payoutAccountNo: '', availableBalance: 0 })
const savingPayout = ref(false)
const withdrawing = ref(false)
const withdrawForm = reactive({ amount: '', accountName: '', bankName: '', accountNo: '', remark: '' })
const platformConfig = ref({ finance: { autoWithdrawMin: 100 } })
const autoWithdrawMin = computed(() => Number(platformConfig.value.finance?.autoWithdrawMin ?? 100))

const money = (v) => `¥${Number(v || 0).toFixed(2)}`
const percent = (v) => `${(Number(v || 0) * 100).toFixed(2)}%`
const timeText = (v) => (v ? String(v).replace('T', ' ').slice(0, 19) : '-')

async function loadAccount () {
  account.value = await shopFinanceApi.account(shopId.value)
}

async function loadPayout () {
  const data = await shopFinanceApi.payoutSettings(shopId.value)
  Object.assign(payout, data || {})
  payout.autoWithdrawEnabled = !!data?.autoWithdrawEnabled
}

async function savePayout () {
  if (payout.autoWithdrawEnabled && Number(payout.autoWithdrawThreshold) < autoWithdrawMin.value) {
    ElMessage.warning(`自动提现门槛不能低于 ${autoWithdrawMin.value} 元`)
    return
  }
  savingPayout.value = true
  try {
    await shopFinanceApi.savePayoutSettings(shopId.value, {
      autoWithdrawEnabled: payout.autoWithdrawEnabled,
      autoWithdrawThreshold: payout.autoWithdrawThreshold,
      payoutAccountName: payout.payoutAccountName,
      payoutBankName: payout.payoutBankName,
      payoutAccountNo: payout.payoutAccountNo
    })
    ElMessage.success('自动提现设置已保存')
    await loadPayout()
  } finally {
    savingPayout.value = false
  }
}

async function loadSettlements () {
  const res = await shopFinanceApi.settlements(shopId.value, { status: settlements.status || undefined, page: settlements.page, size: settlements.size })
  settlements.list = res.list || []
  settlements.total = res.total || 0
}

async function loadCommissions () {
  const res = await shopFinanceApi.commissions(shopId.value, { status: commissions.status || undefined, page: commissions.page, size: commissions.size })
  commissions.list = res.list || []
  commissions.total = res.total || 0
}

async function loadLedger () {
  const res = await shopFinanceApi.ledger(shopId.value, { type: ledger.type || undefined, page: ledger.page, size: ledger.size })
  ledger.list = res.list || []
  ledger.total = res.total || 0
}

async function loadWithdrawals () {
  const res = await shopFinanceApi.withdrawals(shopId.value, { status: withdrawals.status || undefined, page: withdrawals.page, size: withdrawals.size })
  withdrawals.list = res.list || []
  withdrawals.total = res.total || 0
}

async function loadAll () {
  loading.value = true
  ready.value = false
  try {
    await Promise.all([loadAccount(), loadPayout(), loadSettlements(), loadCommissions(), loadLedger(), loadWithdrawals()])
  } finally {
    loading.value = false
    ready.value = true
  }
}

function openWithdraw () {
  Object.assign(withdrawForm, {
    amount: '',
    accountName: payout.payoutAccountName || '',
    bankName: payout.payoutBankName || '',
    accountNo: payout.payoutAccountNo || '',
    remark: ''
  })
  withdrawVisible.value = true
}

async function submitWithdraw () {
  const amount = Number(withdrawForm.amount)
  const available = Number(account.value.availableBalance || 0)
  if (!amount || amount <= 0) {
    ElMessage.warning('请输入正确的提现金额')
    return
  }
  if (amount > available) {
    ElMessage.warning(`可用余额不足，最多可提现 ${money(available)}`)
    return
  }
  if (!withdrawForm.accountName.trim() || !withdrawForm.bankName.trim() || !withdrawForm.accountNo.trim()) {
    ElMessage.warning('请完整填写收款户名、开户行和收款账号')
    return
  }
  withdrawing.value = true
  try {
    await shopFinanceApi.applyWithdrawal(shopId.value, { ...withdrawForm, amount })
    ElMessage.success('提现申请已提交，系统将按规则自动审核或转人工')
    withdrawVisible.value = false
    await Promise.all([loadAccount(), loadWithdrawals(), loadLedger()])
  } finally {
    withdrawing.value = false
  }
}

let refreshTimer = null
let stopDataSync = null
function refreshMoneyState (force = false) {
  if (document.hidden && !force) return
  Promise.all([loadAccount(), loadWithdrawals(), loadLedger()]).catch(() => {})
}
onMounted(async () => {
  mallApi.platformConfig().then((cfg) => { platformConfig.value = cfg }).catch(() => {})
  try {
    await loadAll()
  } catch (e) {
    if (e?.status === 403 || e?.isForbidden) {
      ElMessage.warning('当前岗位无财务权限，已返回店铺首页')
      router.replace(`/merchant/shops/${shopId.value}`)
    }
  }
  window.addEventListener('focus', refreshMoneyState)
  document.addEventListener('visibilitychange', refreshMoneyState)
  stopDataSync = onDataChanged((msg) => {
    if (!msg?.scope || msg.scope === 'all' || msg.scope === 'withdrawals') refreshMoneyState(true)
  })
  refreshTimer = setInterval(refreshMoneyState, 15000)
})
onBeforeUnmount(() => {
  window.removeEventListener('focus', refreshMoneyState)
  document.removeEventListener('visibilitychange', refreshMoneyState)
  stopDataSync?.()
  if (refreshTimer) clearInterval(refreshTimer)
})
</script>

<template>
  <div v-loading="loading">
    <div class="mm-card">
      <div class="finance-head">
        <div>
          <h2 class="mm-title">{{ account.shopName || '店铺' }} · 财务中心</h2>
          <div class="mm-muted">订单完成或虚拟商品交付后生成待结算单，平台结算后进入可用余额，可申请提现</div>
        </div>
        <div class="head-actions">
          <el-button @click="$router.push(`/merchant/shops/${shopId}`)">返回店铺</el-button>
          <el-button v-if="canOperate" type="primary" @click="openWithdraw">申请提现</el-button>
        </div>
      </div>

      <MmSkeleton v-if="!ready" type="list" :count="5" />
      <div v-else class="stat-grid">
        <div class="stat-box primary">
          <div class="stat-label">可用余额</div>
          <div class="stat-value">{{ money(account.availableBalance) }}</div>
          <div class="stat-sub">可申请提现</div>
        </div>
        <div class="stat-box">
          <div class="stat-label">冻结金额</div>
          <div class="stat-value">{{ money(account.frozenBalance) }}</div>
          <div class="stat-sub">提现审核中（提现冻结，区别于结算冻结）</div>
        </div>
        <div class="stat-box">
          <div class="stat-label">待结算金额</div>
          <div class="stat-value">{{ money(account.pendingSettlementAmount) }}</div>
          <div class="stat-sub">含结算冻结 {{ money(account.frozenSettlementAmount) }}，等待平台结算</div>
        </div>
        <div class="stat-box">
          <div class="stat-label">累计收入</div>
          <div class="stat-value">{{ money(account.totalIncome) }}</div>
          <div class="stat-sub">已结算入账</div>
        </div>
        <div class="stat-box">
          <div class="stat-label">累计提现</div>
          <div class="stat-value">{{ money(account.totalWithdrawn) }}</div>
          <div class="stat-sub">已打款金额</div>
        </div>
      </div>
      <div class="commission-note">
        佣金口径：按实付金额（商品金额 − 优惠券）乘以适用佣金比例计算；平台标准比例为 5%，店铺或类目有专属规则时以规则为准。结算金额 = 商品金额 − 退款 + 运费 − 优惠券 − 佣金。
      </div>
    </div>

    <div class="mm-card">
      <div class="finance-head">
        <div>
          <h2 class="mm-title">自动提现设置</h2>
          <div class="mm-muted">开启后余额达到门槛，系统自动用默认账户发起提现并进入打款队列；大额或换账户仍需人工审核。默认关闭。</div>
        </div>
      </div>
      <el-form label-width="120px" class="payout-form">
        <el-form-item label="自动提现">
          <el-switch v-model="payout.autoWithdrawEnabled" active-text="开启" inactive-text="关闭" />
        </el-form-item>
        <el-form-item label="余额满（元）">
          <el-input-number v-model="payout.autoWithdrawThreshold" :min="100" :step="100" :disabled="!payout.autoWithdrawEnabled" />
        </el-form-item>
        <el-form-item label="默认收款户名">
          <el-input v-model="payout.payoutAccountName" maxlength="60" placeholder="与银行卡一致" />
        </el-form-item>
        <el-form-item label="默认开户行">
          <el-input v-model="payout.payoutBankName" maxlength="100" placeholder="如：招商银行惠州分行" />
        </el-form-item>
        <el-form-item label="默认收款账号">
          <el-input v-model="payout.payoutAccountNo" maxlength="60" placeholder="提现时自动带入" />
        </el-form-item>
        <el-form-item>
          <el-button v-if="canOperate" type="primary" :loading="savingPayout" @click="savePayout">保存设置</el-button>
          <span v-else class="mm-muted">只读岗位：可查看财务数据，提现与设置需由有操作权限的账号完成</span>
        </el-form-item>
      </el-form>
    </div>

    <div class="mm-card">
      <el-tabs v-model="activeTab">
        <el-tab-pane label="结算单" name="settlements">
          <div class="toolbar">
            <el-select v-model="settlements.status" clearable placeholder="全部状态" style="width: 140px" @change="settlements.page = 1; loadSettlements()">
              <el-option label="待结算" value="PENDING" />
              <el-option label="已结算" value="SETTLED" />
              <el-option label="已取消" value="CANCELLED" />
            </el-select>
          </div>
          <el-table class="settlement-table" :data="settlements.list" size="small" scrollbar-always-on>
            <el-table-column prop="settlementNo" label="结算单号" min-width="150" show-overflow-tooltip />
            <el-table-column label="订单 / 子订单" min-width="168">
              <template #default="{ row }">
                <div class="cell-break">{{ row.orderNo }}</div>
                <div class="mm-muted cell-break">{{ row.subOrderNo }}</div>
              </template>
            </el-table-column>
            <el-table-column label="金额明细" min-width="160">
              <template #default="{ row }">
                <div class="money-lines">
                  <span>货款 {{ money(row.goodsAmount) }} · 运费 {{ money(row.freightAmount) }}</span>
                  <span v-if="Number(row.refundedAmount) > 0" class="refund-line">退款 -{{ money(row.refundedAmount) }}</span>
                  <span class="mm-muted">佣金 {{ money(row.commissionAmount) }}</span>
                  <strong>应结 {{ money(row.settleAmount) }}</strong>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="86">
              <template #default="{ row }">
                <el-tag :type="settlementStatus[row.status]?.type" size="small">{{ settlementStatus[row.status]?.label || row.status }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="生成 / 结算时间" min-width="132">
              <template #default="{ row }">
                <div>{{ timeText(row.createdAt) }}</div>
                <div v-if="row.settledAt" class="mm-muted">已结：{{ timeText(row.settledAt) }}</div>
              </template>
            </el-table-column>
          </el-table>
          <div class="settlement-cards">
            <div v-for="row in settlements.list" :key="row.id" class="settle-card">
              <div class="settle-card-head">
                <div class="settle-no">{{ row.settlementNo }}</div>
                <el-tag :type="settlementStatus[row.status]?.type" size="small">{{ settlementStatus[row.status]?.label || row.status }}</el-tag>
              </div>
              <div class="settle-order">
                <span>{{ row.orderNo }}</span>
                <span class="mm-muted">{{ row.subOrderNo }}</span>
              </div>
              <div class="settle-money">
                <div><span>货款</span><b>{{ money(row.goodsAmount) }}</b></div>
                <div><span>运费</span><b>{{ money(row.freightAmount) }}</b></div>
                <div v-if="Number(row.refundedAmount) > 0"><span>退款</span><b class="refund-line">-{{ money(row.refundedAmount) }}</b></div>
                <div><span>佣金</span><b>{{ money(row.commissionAmount) }}</b></div>
                <div><span>应结</span><b class="settle-amount">{{ money(row.settleAmount) }}</b></div>
              </div>
              <div class="settle-time">生成 {{ timeText(row.createdAt) }}<template v-if="row.settledAt"> · 已结 {{ timeText(row.settledAt) }}</template></div>
            </div>
          </div>
          <el-pagination
            v-model:current-page="settlements.page"
            :page-size="settlements.size"
            :total="settlements.total"
            layout="total, prev, pager, next"
            class="pager"
            @current-change="loadSettlements"
          />
        </el-tab-pane>

        <el-tab-pane label="佣金明细" name="commissions">
          <div class="toolbar">
            <el-select v-model="commissions.status" clearable placeholder="全部状态" style="width: 140px" @change="commissions.page = 1; loadCommissions()">
              <el-option label="待结算" value="PENDING" />
              <el-option label="已结算" value="SETTLED" />
              <el-option label="已冲销" value="WAIVED" />
            </el-select>
          </div>
          <el-table :data="commissions.list" size="small" scrollbar-always-on>
            <el-table-column prop="orderNo" label="订单号" min-width="170" />
            <el-table-column prop="spuName" label="商品" min-width="160" show-overflow-tooltip />
            <el-table-column prop="ruleName" label="适用规则" min-width="140" />
            <el-table-column label="费率" width="90">
              <template #default="{ row }">{{ percent(row.rate) }}</template>
            </el-table-column>
            <el-table-column label="计佣基数" width="110">
              <template #default="{ row }">{{ money(row.baseAmount) }}</template>
            </el-table-column>
            <el-table-column label="佣金 / 已退佣金" min-width="140">
              <template #default="{ row }">{{ money(row.commissionAmount) }} / {{ money(row.refundedCommissionAmount) }}</template>
            </el-table-column>
            <el-table-column label="净佣金" width="110">
              <template #default="{ row }">{{ money(row.netCommission) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag :type="commissionStatus[row.status]?.type" size="small">{{ commissionStatus[row.status]?.label || row.status }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="时间" width="160">
              <template #default="{ row }">{{ timeText(row.createdAt) }}</template>
            </el-table-column>
          </el-table>
          <el-pagination
            v-model:current-page="commissions.page"
            :page-size="commissions.size"
            :total="commissions.total"
            layout="total, prev, pager, next"
            class="pager"
            @current-change="loadCommissions"
          />
        </el-tab-pane>

        <el-tab-pane label="资金流水" name="ledger">
          <div class="toolbar">
            <el-select v-model="ledger.type" clearable placeholder="全部类型" style="width: 160px" @change="ledger.page = 1; loadLedger()">
              <el-option v-for="(label, key) in ledgerTypes" :key="key" :label="label" :value="key" />
            </el-select>
          </div>
          <el-table :data="ledger.list" size="small" scrollbar-always-on>
            <el-table-column prop="ledgerNo" label="流水号" min-width="180" />
            <el-table-column label="类型" width="120">
              <template #default="{ row }">{{ ledgerTypes[row.type] || row.type }}</template>
            </el-table-column>
            <el-table-column label="金额" width="110">
              <template #default="{ row }">{{ money(row.amount) }}</template>
            </el-table-column>
            <el-table-column label="可用变动" width="110">
              <template #default="{ row }">
                <span :class="Number(row.availableChange) >= 0 ? 'plus' : 'minus'">{{ Number(row.availableChange) >= 0 ? '+' : '' }}{{ Number(row.availableChange || 0).toFixed(2) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="冻结变动" width="110">
              <template #default="{ row }">
                <span :class="Number(row.frozenChange) >= 0 ? 'plus' : 'minus'">{{ Number(row.frozenChange) >= 0 ? '+' : '' }}{{ Number(row.frozenChange || 0).toFixed(2) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="变动后可用" width="115">
              <template #default="{ row }">{{ money(row.availableAfter) }}</template>
            </el-table-column>
            <el-table-column prop="remark" label="备注" min-width="180" show-overflow-tooltip />
            <el-table-column label="时间" width="160">
              <template #default="{ row }">{{ timeText(row.createdAt) }}</template>
            </el-table-column>
          </el-table>
          <el-pagination
            v-model:current-page="ledger.page"
            :page-size="ledger.size"
            :total="ledger.total"
            layout="total, prev, pager, next"
            class="pager"
            @current-change="loadLedger"
          />
        </el-tab-pane>

        <el-tab-pane label="提现记录" name="withdrawals">
          <div class="toolbar">
            <el-select v-model="withdrawals.status" clearable placeholder="全部状态" style="width: 140px" @change="withdrawals.page = 1; loadWithdrawals()">
              <el-option label="待审核" value="PENDING" />
              <el-option label="已打款" value="PAID" />
              <el-option label="已驳回" value="REJECTED" />
            </el-select>
          </div>
          <el-table :data="withdrawals.list" size="small" scrollbar-always-on>
            <el-table-column prop="withdrawalNo" label="提现单号" min-width="180" />
            <el-table-column label="提现金额" width="115">
              <template #default="{ row }"><strong>{{ money(row.amount) }}</strong></template>
            </el-table-column>
            <el-table-column label="收款信息" min-width="200">
              <template #default="{ row }">
                <div>{{ row.accountName }} · {{ row.bankName }}</div>
                <div class="mm-muted">{{ row.accountNo }}</div>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag :type="withdrawalStatus[row.status]?.type" size="small">{{ withdrawalStatus[row.status]?.label || row.status }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="驳回原因" min-width="140">
              <template #default="{ row }">{{ row.rejectReason || '-' }}</template>
            </el-table-column>
            <el-table-column label="申请 / 审核时间" min-width="170">
              <template #default="{ row }">
                <div>{{ timeText(row.createdAt) }}</div>
                <div v-if="row.reviewedAt" class="mm-muted">{{ timeText(row.reviewedAt) }}</div>
              </template>
            </el-table-column>
          </el-table>
          <el-pagination
            v-model:current-page="withdrawals.page"
            :page-size="withdrawals.size"
            :total="withdrawals.total"
            layout="total, prev, pager, next"
            class="pager"
            @current-change="loadWithdrawals"
          />
        </el-tab-pane>
      </el-tabs>
    </div>

    <el-dialog v-model="withdrawVisible" title="申请提现" width="480px">
      <el-alert :title="`当前可用余额：${money(account.availableBalance)}`" type="info" :closable="false" class="mb16" />
      <el-form :model="withdrawForm" label-width="92px">
        <el-form-item label="提现金额">
          <el-input v-model="withdrawForm.amount" type="number" min="0.01" step="0.01" placeholder="请输入提现金额">
            <template #append>元</template>
          </el-input>
        </el-form-item>
        <el-form-item label="收款户名">
          <el-input v-model="withdrawForm.accountName" maxlength="60" placeholder="与银行卡/账户实名一致" />
        </el-form-item>
        <el-form-item label="开户行">
          <el-input v-model="withdrawForm.bankName" maxlength="100" placeholder="如：中国工商银行深圳分行" />
        </el-form-item>
        <el-form-item label="收款账号">
          <el-input v-model="withdrawForm.accountNo" maxlength="60" placeholder="银行卡号或收款账号" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="withdrawForm.remark" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="withdrawVisible = false">取消</el-button>
        <el-button type="primary" :loading="withdrawing" @click="submitWithdraw">提交申请</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.commission-note {
  margin-top: 12px;
  padding: 10px 14px;
  border-radius: 8px;
  background: #f7f8fa;
  color: #606266;
  font-size: 13px;
  line-height: 1.6;
}
</style>

<style scoped>
.finance-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 18px;
}
.head-actions {
  display: flex;
  gap: 8px;
}
.stat-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 12px;
}
.stat-box {
  border: 1px solid transparent;
  border-radius: var(--mm-radius-lg);
  padding: 14px 16px;
  background: var(--mm-bg-card);
  box-shadow: var(--mm-shadow-1);
  transition: box-shadow var(--mm-transition), transform var(--mm-transition);
}
.stat-box:hover {
  box-shadow: var(--mm-shadow-hover);
  transform: translateY(-2px);
}
.stat-box.primary {
  background: linear-gradient(135deg, var(--mm-color-primary-softer), var(--mm-color-primary-soft));
  border-color: transparent;
}
.stat-label {
  font-size: 13px;
  color: var(--mm-text-secondary);
}
.stat-value {
  font-size: 22px;
  font-weight: 700;
  margin: 7px 0 4px;
  color: var(--mm-text);
}
.stat-box.primary .stat-value {
  color: var(--mm-primary);
}
.stat-sub {
  font-size: 12px;
  color: var(--mm-text-secondary);
}
.toolbar {
  display: flex;
  gap: 10px;
  margin-bottom: 10px;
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
@media (max-width: 900px) {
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
@media (max-width: 1000px) {
  .settlement-table { display: none; }
  .settlement-cards { display: grid; gap: 10px; }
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
  .settle-order {
    display: flex;
    flex-direction: column;
    gap: 2px;
    margin-top: 6px;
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
  .settle-time {
    margin-top: 8px;
    font-size: 12px;
    color: var(--mm-text-secondary);
    word-break: break-all;
  }
}
</style>