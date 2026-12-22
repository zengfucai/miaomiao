<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { walletApi } from '../../api'
import { formatTime } from '../../utils/format'
import { useUserStore } from '../../stores/user'
import { useBreakpoint } from '../../composables/useBreakpoint'
import MmButton from '../../components/ui/MmButton.vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmEmpty from '../../components/ui/MmEmpty.vue'
import MmError from '../../components/ui/MmError.vue'

const router = useRouter()
const store = useUserStore()
const { isMobile } = useBreakpoint()

const loading = ref(true)
const listLoading = ref(false)
const error = ref(false)
const overview = ref(null)
const records = ref([])
const total = ref(0)
const page = ref(1)
const size = 10
const type = ref('')

const typeTabs = [
  { label: '全部', value: '' },
  { label: '充值', value: 'RECHARGE' },
  { label: '消费', value: 'CONSUME' },
  { label: '退款', value: 'REFUND' }
]

const typeMeta = {
  RECHARGE: { text: '充值', icon: '＋', cls: 'recharge' },
  CONSUME: { text: '消费', icon: '－', cls: 'consume' },
  REFUND: { text: '退款', icon: '↩', cls: 'refund' },
  ADJUST_ADD: { text: '人工增加', icon: '＋', cls: 'recharge' },
  ADJUST_DEDUCT: { text: '人工扣减', icon: '－', cls: 'consume' }
}

const balance = computed(() => Number(overview.value?.balance || 0))

function fmt (v) {
  const n = Number(v || 0)
  return n.toFixed(2)
}

function fmtTime (v) {
  return formatTime(v)
}

async function loadAll () {
  loading.value = true
  error.value = false
  try {
    const [ov, rec] = await Promise.all([
      walletApi.overview(),
      walletApi.records({ type: type.value || undefined, page: page.value, size })
    ])
    overview.value = ov
    records.value = rec.list || []
    total.value = rec.total || 0
  } catch (e) {
    error.value = true
  } finally {
    loading.value = false
  }
}

async function loadRecords () {
  listLoading.value = true
  try {
    const rec = await walletApi.records({ type: type.value || undefined, page: page.value, size })
    records.value = rec.list || []
    total.value = rec.total || 0
  } catch (e) {
    // 拦截器已提示
  } finally {
    listLoading.value = false
  }
}

function changeType (val) {
  if (type.value === val) return
  type.value = val
  page.value = 1
  loadRecords()
}

function changePage (p) {
  page.value = p
  loadRecords()
}

onMounted(loadAll)
</script>

<template>
  <div class="mm-page wallet-page">
    <div class="page-head">
      <div>
        <h1 class="page-title">我的钱包</h1>
        <div class="mm-muted">用户账号即喵币账号：<b class="account">{{ store.user?.username || '-' }}</b></div>
      </div>
      <div class="head-actions">
        <MmButton @click="router.push('/account')">返回账户</MmButton>
      </div>
    </div>

    <!-- 加载中 -->
    <template v-if="loading">
      <div class="balance-card skeleton-card">
        <MmSkeleton type="detail" />
      </div>
      <MmSkeleton type="list" :count="4" />
    </template>

    <!-- 加载失败 -->
    <div v-else-if="error" class="state-card">
      <MmError title="钱包加载失败了" description="网络好像开小差了，点一下再试试" :loading="loading" @retry="loadAll" />
    </div>

    <template v-else>
      <!-- 余额卡 -->
      <section class="balance-card">
        <div class="balance-main">
          <div class="balance-label">喵币余额</div>
          <div class="balance-num">
            <span class="balance-value">{{ fmt(balance) }}</span>
            <span class="coin">喵币</span>
          </div>
          <div class="balance-tip">下单结算时可直接使用喵币支付，余额不足可先充值</div>
        </div>
        <div class="balance-actions">
          <MmButton type="primary" size="lg" round @click="router.push('/wallet/recharge')">去充值</MmButton>
        </div>
        <div class="balance-stats">
          <div class="stat">
            <span>累计充值喵币</span>
            <b>{{ fmt(overview?.totalRecharge) }}</b>
          </div>
          <div class="stat">
            <span>累计消费喵币</span>
            <b>{{ fmt(overview?.totalConsume) }}</b>
          </div>
          <div class="stat">
            <span>累计退款喵币</span>
            <b>{{ fmt(overview?.totalRefund) }}</b>
          </div>
        </div>
      </section>

      <!-- 流水明细 -->
      <section class="records-card">
        <div class="records-head">
          <h2>流水明细</h2>
          <div class="type-tabs">
            <button
              v-for="t in typeTabs"
              :key="t.value"
              type="button"
              class="type-tab"
              :class="{ active: type === t.value }"
              @click="changeType(t.value)"
            >{{ t.label }}</button>
          </div>
        </div>

        <div v-if="!records.length && !listLoading" class="state-inner">
          <MmEmpty icon="coin" title="暂无流水记录" description="充值到账或用喵币下单后，这里会显示每一笔变动">
            <MmButton type="primary" @click="router.push('/wallet/recharge')">去充值</MmButton>
          </MmEmpty>
        </div>

        <div v-else class="record-list" :class="{ 'is-refreshing': listLoading }">
          <div v-for="r in records" :key="r.id" class="record-row">
            <div class="rec-icon" :class="typeMeta[r.type]?.cls || 'consume'">{{ typeMeta[r.type]?.icon || '·' }}</div>
            <div class="rec-main">
              <div class="rec-title">
                <b>{{ typeMeta[r.type]?.text || r.type }}</b>
                <span class="rec-remark">{{ r.remark || '-' }}</span>
              </div>
              <div class="rec-sub">
                <span>单号：{{ r.relatedNo }}</span>
                <span>{{ fmtTime(r.createdAt) }}</span>
              </div>
            </div>
            <div class="rec-amount">
              <b :class="['CONSUME','ADJUST_DEDUCT'].includes(r.type) ? 'minus' : 'plus'">
                {{ ['CONSUME','ADJUST_DEDUCT'].includes(r.type) ? '-' : '+' }}{{ fmt(r.amount) }} 喵币
              </b>
              <span>余额 {{ fmt(r.balanceAfter) }} 喵币</span>
            </div>
          </div>
        </div>

        <div class="pager" v-if="total > size">
          <el-pagination
            background
            :small="isMobile"
            layout="prev, pager, next"
            :pager-count="isMobile ? 5 : 7"
            :total="total"
            :page-size="size"
            :current-page="page"
            :disabled="listLoading"
            @current-change="changePage"
          />
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped>
.wallet-page {
  padding-bottom: var(--mm-space-5);
}

.page-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--mm-space-3);
  flex-wrap: wrap;
  margin-bottom: var(--mm-space-4);
}

.page-title {
  margin: 0 0 var(--mm-space-1);
}

.account {
  color: var(--mm-color-primary);
}

.head-actions {
  display: flex;
  gap: var(--mm-space-2);
}

.state-card,
.state-inner {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-md);
  box-shadow: var(--mm-shadow-1);
  min-height: 240px;
}

.state-inner {
  box-shadow: none;
}

/* 余额卡 */
.balance-card {
  position: relative;
  background: var(--mm-gradient-primary);
  overflow: hidden;
  color: var(--mm-text-inverse);
  border-radius: var(--mm-radius-lg);
  box-shadow: 0 10px 28px rgba(var(--mm-color-primary-rgb), 0.24);
  padding: var(--mm-space-5);
  margin-bottom: var(--mm-space-4);
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--mm-space-4);
}

.skeleton-card {
  display: block;
  background: var(--mm-bg-card);
  min-height: 160px;
}

.balance-main {
  flex: 1;
  min-width: 220px;
}

.balance-label {
  font-size: var(--mm-font-sm);
  opacity: 0.92;
}

.balance-num {
  font-size: 40px;
  font-weight: 800;
  line-height: 1.2;
  margin: var(--mm-space-2) 0;
  letter-spacing: -0.5px;
}

.balance-num .unit {
  font-size: var(--mm-font-lg);
  margin-right: var(--mm-space-1);
  font-weight: 600;
}

.balance-num .coin {
  font-size: var(--mm-font-sm);
  font-weight: 500;
  margin-left: var(--mm-space-1);
  opacity: 0.9;
}

.balance-tip {
  font-size: var(--mm-font-xs);
  opacity: 0.9;
}

.balance-actions {
  flex-shrink: 0;
}

.balance-actions :deep(.el-button) {
  background: #fff !important;
  border-color: #fff !important;
  color: #d9480f !important;
  font-weight: 700;
  font-weight: 700;
}

.balance-stats {
  flex-basis: 100%;
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: var(--mm-space-3);
  border-top: 1px solid var(--mm-inverse-25);
  padding-top: var(--mm-space-4);
}

.stat {
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-1);
  font-size: var(--mm-font-xs);
}

.stat b {
  font-size: var(--mm-font-md);
}

/* 流水 */
.records-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
  padding: var(--mm-space-4);
}

.records-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--mm-space-3);
  flex-wrap: wrap;
  margin-bottom: var(--mm-space-4);
}

.records-head h2 {
  display: inline-flex;
  align-items: center;
  gap: var(--mm-space-2);
  margin: 0;
  font-size: var(--mm-font-md);
  font-weight: 800;
  color: var(--mm-text-1);
}

.records-head h2::before {
  content: '';
  width: 4px;
  height: 15px;
  border-radius: var(--mm-radius-pill);
  background: var(--mm-gradient-primary);
}

.type-tabs {
  display: flex;
  gap: var(--mm-space-1);
  overflow-x: auto;
}

.type-tab {
  border: none;
  background: transparent;
  padding: var(--mm-space-2) var(--mm-space-3);
  min-height: var(--mm-control-h-pc);
  border-radius: var(--mm-radius-sm);
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
  cursor: pointer;
  white-space: nowrap;
}

.type-tab:hover {
  color: var(--mm-color-primary);
}

.type-tab.active {
  background: var(--mm-color-primary-soft);
  color: var(--mm-color-primary);
  font-weight: 600;
}

.record-list {
  display: flex;
  flex-direction: column;
}

.record-list.is-refreshing {
  opacity: 0.6;
  pointer-events: none;
}

.record-row {
  display: flex;
  align-items: center;
  gap: var(--mm-space-3);
  padding: var(--mm-space-3) 0;
  border-bottom: 1px solid var(--mm-border);
}

.record-row:last-child {
  border-bottom: none;
}

.rec-icon {
  width: 40px;
  height: 40px;
  border-radius: var(--mm-radius-circle);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: var(--mm-font-md);
  font-weight: 700;
  flex-shrink: 0;
}

.rec-icon.recharge {
  background: var(--mm-color-success-soft);
  color: var(--mm-color-success);
}

.rec-icon.consume {
  background: var(--mm-color-primary-soft);
  color: var(--mm-color-primary);
}

.rec-icon.refund {
  background: var(--mm-color-info-soft);
  color: var(--mm-color-info);
}

.rec-main {
  flex: 1;
  min-width: 0;
}

.rec-title {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  font-size: var(--mm-font-sm);
  color: var(--mm-text-1);
  flex-wrap: wrap;
}

.rec-remark {
  color: var(--mm-text-2);
  font-size: var(--mm-font-xs);
}

.rec-sub {
  display: flex;
  gap: var(--mm-space-3);
  flex-wrap: wrap;
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
  margin-top: var(--mm-space-1);
  word-break: break-all;
}

.rec-amount {
  text-align: right;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  gap: var(--mm-space-1);
}

.rec-amount b {
  font-size: var(--mm-font-md);
}

.rec-amount .plus {
  color: var(--mm-color-success);
}

.rec-amount .minus {
  color: var(--mm-color-price);
}

.rec-amount span {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

.pager {
  display: flex;
  justify-content: center;
  margin-top: var(--mm-space-4);
}

@media (max-width: 767px) {
  .wallet-page {
    padding-bottom: calc(var(--mm-space-5) + var(--mm-tabbar-h));
  }

  .head-actions {
    width: 100%;
  }

  .head-actions > :deep(.mm-btn) {
    flex: 1;
  }

  .balance-card {
    padding: var(--mm-space-4);
    gap: var(--mm-space-3);
  }

  .balance-num {
    font-size: 34px;
  }

  .balance-actions {
    width: 100%;
  }

  .balance-actions :deep(.mm-btn) {
    width: 100%;
  }

  .balance-stats {
    gap: var(--mm-space-2);
  }

  .records-card {
    padding: var(--mm-space-3);
  }

  .type-tab {
    min-height: var(--mm-control-h);
  }

  .record-row {
    align-items: flex-start;
  }

  .rec-amount b {
    font-size: var(--mm-font-sm);
  }
}

.balance-card, .records-card { border-radius: var(--mm-radius-lg) !important; }
.balance-value { font-size: 38px; font-weight: 800; letter-spacing: -0.5px; }
.balance-num .coin { font-size: 14px; font-weight: 600; margin-left: 6px; }
.balance-card .el-button, .head-actions .el-button { border-radius: var(--mm-radius-pill); }

</style>