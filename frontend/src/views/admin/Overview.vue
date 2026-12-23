<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { adminApi } from '../../api'
import { User, CircleCheck, Document, Shop, House, DataLine, Grid } from '@element-plus/icons-vue'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import { useUserStore } from '../../stores/user'

const store = useUserStore()
const roleNames = { SUPER_ADMIN: '超级管理员', PLATFORM_OPERATOR: '平台运营', PLATFORM_FINANCE: '平台财务', BUYER: '买家', MERCHANT: '商家' }
const loading = ref(true)
const data = ref({})
const dash = ref(null)
const pending = ref({})
const pendingItems = computed(() => [
  { key: 'merchantApplications', label: '商家入驻待审核', to: '/admin/merchants', perm: 'admin:merchant:review' },
  { key: 'shops', label: '店铺待审核', to: '/admin/shops', perm: 'admin:shop:manage' },
  { key: 'products', label: '商品待审核', to: '/admin/products', perm: 'admin:product:review' },
  { key: 'recharges', label: '充值单待审核', to: '/admin/wallet-recharges', perm: 'admin:finance:manage' },
  { key: 'aftersales', label: '售后待处理', to: '/admin/aftersales', perm: 'admin:aftersale:manage' }
].filter(i => Number(pending.value[i.key] || 0) > 0 && store.hasPermission(i.perm)))
const pendingTotal = computed(() => pendingItems.value.reduce((s, i) => s + Number(pending.value[i.key] || 0), 0))
const exporting = ref(false)

const cards = computed(() => [
  { label: '平台用户总数', value: data.value.totalUsers ?? 0, icon: User, color: '#ff6b35', perm: 'admin:user:manage', to: '/admin/users' },
  { label: '正常用户', value: data.value.normalUsers ?? 0, icon: CircleCheck, color: '#22c55e', perm: 'admin:user:manage', to: '/admin/users' },
  { label: '待审核商家申请', value: data.value.pendingMerchantApplications ?? 0, icon: Document, color: '#f59e0b', perm: 'admin:merchant:review', to: '/admin/merchants' },
  { label: '已合作商家主体', value: data.value.totalMerchants ?? 0, icon: Shop, color: '#3b82f6', perm: 'admin:merchant:review', to: '/admin/merchants' },
  { label: '待审核店铺', value: data.value.pendingShops ?? 0, icon: House, color: '#f59e0b', perm: 'admin:shop:manage', to: '/admin/shops' },
  { label: '营业中店铺（含无在售商品）', value: data.value.openShops ?? 0, icon: DataLine, color: '#22c55e', perm: 'admin:shop:manage', to: '/admin/shops' },
  { label: '店铺总数（含已关闭/待审核）', value: data.value.totalShops ?? 0, icon: Grid, color: '#8b5cf6', perm: 'admin:shop:manage', to: '/admin/shops' }
])
const visibleCards = computed(() => cards.value.filter((c) => store.hasPermission(c.perm)))

const ov = computed(() => dash.value?.overview || {})
const trend = computed(() => dash.value?.trend || [])
const maxTrend = computed(() => Math.max(1, ...trend.value.map((t) => Number(t.sales || 0))))
const maxShop = computed(() => Math.max(1, ...(dash.value?.shopRanking || []).map((s) => Number(s.sales || 0))))
const maxProduct = computed(() => Math.max(1, ...(dash.value?.productRanking || []).map((p) => Number(p.sales || 0))))

function money (v) {
  return '¥' + Number(v || 0).toFixed(2)
}

async function exportFinance () {
  exporting.value = true
  try {
    const now = new Date()
    const month = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`
    const blob = await adminApi.financeExport({ month })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `miaomiao-reconciliation-${month}.csv`
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
    ElMessage.success('对账文件已导出')
  } catch (e) {
    ElMessage.error(e?.message || '导出失败')
  } finally {
    exporting.value = false
  }
}

onMounted(async () => {
  try {
    const [overview, dashboard, pendingCounts] = await Promise.allSettled([adminApi.overview(), adminApi.dashboard(), adminApi.pendingCounts()])
    if (overview.status === 'fulfilled') data.value = overview.value || {}
    if (dashboard.status === 'fulfilled') dash.value = dashboard.value
    if (pendingCounts.status === 'fulfilled') pending.value = pendingCounts.value || {}
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <div class="overview-page">
    <div class="page-head">
      <div>
        <h2 class="mm-title">平台数据看板</h2>
        <div class="mm-muted">交易、用户与店铺经营概况</div>
      </div>
      <el-button v-if="dash && store.hasPermission('admin:finance:manage')" :loading="exporting" type="primary" plain round @click="exportFinance">导出本月对账 CSV</el-button>
    </div>

    <div v-if="loading" class="mm-card"><MmSkeleton type="list" :count="5" /></div>
    <template v-else>
    <div v-if="pendingTotal > 0" class="mm-card pending-panel">
      <div class="pending-title">待审核 / 待处理提醒（共 {{ pendingTotal }} 项）</div>
      <div class="pending-tags">
        <el-button v-for="i in pendingItems" :key="i.key" type="warning" plain round @click="$router.push(i.to)">
          {{ i.label }} <b class="pending-num">{{ pending[i.key] }}</b>
        </el-button>
      </div>
    </div>

    <!-- 核心交易指标 -->
    <div v-if="dash" class="kpi-grid">
      <div class="kpi-card main">
        <div class="kpi-label">累计净 GMV</div>
        <div class="kpi-value">{{ money(ov.netGmv ?? ov.netSales) }}</div>
        <div class="kpi-sub">累计支付 {{ money(ov.grossGmv ?? ov.paidAmount) }} · 累计退款 {{ money(ov.refundedAmount) }} · 今日净成交 {{ money(ov.todaySales ?? ov.todayGmv ?? 0) }}（商品金额，不含运费）</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-label">有效订单数</div>
        <div class="kpi-value">{{ ov.orderCount ?? 0 }}</div>
        <div class="kpi-sub">今日新增 {{ ov.todayOrders ?? 0 }}</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-label">客单价</div>
        <div class="kpi-value">{{ money(ov.avgOrderValue) }}</div>
        <div class="kpi-sub">按净成交额 / 订单数</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-label">退款率</div>
        <div class="kpi-value">{{ Number(ov.refundRate || 0).toFixed(2) }}%</div>
        <div class="kpi-sub">已退款 {{ money(ov.refundedAmount) }}</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-label">今日新增用户</div>
        <div class="kpi-value">{{ ov.newUsersToday ?? 0 }}</div>
        <div class="kpi-sub">近 7 天 {{ ov.newUsers7d ?? 0 }}</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-label">待处理售后</div>
        <div class="kpi-value">{{ ov.pendingAftersales ?? 0 }}</div>
        <div class="kpi-sub">在售商品 {{ ov.onSaleProducts ?? 0 }}（全部在售，含无库存；前台仅展示有库存）</div>
      </div>
    </div>

    <!-- 趋势图 -->
    <div v-if="dash" class="mm-card chart-card">
      <div class="card-head">
        <h3 class="sub-title">近 14 天成交趋势</h3>
        <span class="mm-muted">柱高 = 当日净成交额 · 悬停查看订单数</span>
      </div>
      <div class="bars">
        <div v-for="t in trend" :key="t.date" class="bar-col" :title="`${t.date} 成交 ${money(t.sales)} / ${t.orders} 单`">
          <div class="bar-val" :class="{ zero: Number(t.sales) <= 0 }">{{ Number(t.sales) > 0 ? Number(t.sales).toFixed(0) : '0' }}</div>
          <div class="bar-track">
            <div class="bar-fill" :class="{ zero: Number(t.sales) <= 0 }" :style="{ height: Number(t.sales) > 0 ? Math.max(4, Number(t.sales || 0) / maxTrend * 100) + '%' : '0%' }"></div>
          </div>
          <div class="bar-date">{{ t.date.slice(5) }}</div>
        </div>
      </div>
    </div>

    <!-- 排行 -->
    <div v-if="dash" class="rank-grid">
      <div class="mm-card">
        <h3 class="sub-title">店铺成交排行</h3>
        <div v-if="!dash.shopRanking?.length" class="empty-tip">暂无成交数据</div>
        <div v-for="(s, i) in dash.shopRanking" :key="s.shopId" class="rank-row">
          <span class="rank-no" :class="'n' + (i + 1)">{{ i + 1 }}</span>
          <div class="rank-main">
            <div class="rank-name">{{ s.shopName || ('店铺 ' + s.shopId) }}</div>
            <div class="rank-bar"><i :style="{ width: (Number(s.sales || 0) / maxShop * 100) + '%' }"></i></div>
          </div>
          <div class="rank-val">{{ money(s.sales) }}</div>
        </div>
      </div>
      <div class="mm-card">
        <h3 class="sub-title">商品成交排行</h3>
        <div v-if="!dash.productRanking?.length" class="empty-tip">暂无成交数据</div>
        <div v-for="(p, i) in dash.productRanking" :key="p.spuId" class="rank-row">
          <span class="rank-no" :class="'n' + (i + 1)">{{ i + 1 }}</span>
          <div class="rank-main">
            <div class="rank-name">{{ p.spuName || ('商品 ' + p.spuId) }} <em>×{{ p.quantity }}</em></div>
            <div class="rank-bar"><i :style="{ width: (Number(p.sales || 0) / maxProduct * 100) + '%' }"></i></div>
          </div>
          <div class="rank-val">{{ money(p.sales) }}</div>
        </div>
      </div>
    </div>

    <!-- 用户/店铺基础数据 -->
    <h3 class="sub-title section-title">用户与店铺</h3>
    <div class="stat-grid">
      <div v-for="c in visibleCards" :key="c.label" class="stat-card" @click="$router.push(c.to)">
        <div class="stat-icon" :style="{ background: c.color + '1a', color: c.color }"><el-icon><component :is="c.icon" /></el-icon></div>
        <div>
          <div class="stat-value">{{ c.value }}</div>
          <div class="mm-muted">{{ c.label }}</div>
        </div>
      </div>
    </div>

    <div class="mm-card">
      <h3 class="sub-title">当前登录身份</h3>
      <div class="identity">
        <el-tag v-for="r in store.roles" :key="r" type="primary" effect="light">{{ roleNames[r] || r }}</el-tag>
      </div>
          </div>
    </template>
  </div>
</template>

<style scoped>
.overview-page { padding-bottom: 28px; }
.pending-panel { padding: 14px 16px; margin-bottom: 16px; border-left: 4px solid #f59e0b; }
.pending-title { font-weight: 700; margin-bottom: 10px; }
.pending-tags { display: flex; flex-wrap: wrap; gap: 8px; }
.pending-num { margin-left: 4px; color: #dc2626; }
.page-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; margin-bottom: 4px; }
.kpi-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: 14px; margin: 16px 0; }
.kpi-card { background: #fff; border-radius: 16px; padding: 18px 20px; box-shadow: var(--mm-shadow-1); border: 1px solid #f1eee9; transition: all .2s; }
.kpi-card:hover { transform: translateY(-2px); box-shadow: var(--mm-shadow-hover); }
.kpi-card.main { background: linear-gradient(135deg, #ff7a45 0%, #ff9a6b 100%); color: #fff; border: none; }
.kpi-card.main .kpi-label, .kpi-card.main .kpi-sub { color: rgba(255,255,255,.86); }
.kpi-label { font-size: 13px; color: var(--mm-text-secondary); margin-bottom: 8px; }
.kpi-value { font-size: 26px; font-weight: 800; letter-spacing: .3px; line-height: 1.2; }
.kpi-sub { font-size: 12px; color: var(--mm-text-tertiary); margin-top: 8px; }
.chart-card { padding: 20px; margin-bottom: 16px; }
.card-head { display: flex; justify-content: space-between; align-items: baseline; gap: 12px; flex-wrap: wrap; }
.bars { display: flex; align-items: flex-end; gap: 8px; height: 190px; padding-top: 18px; }
.bar-col { flex: 1; min-width: 0; display: flex; flex-direction: column; align-items: center; height: 100%; }
.bar-val { font-size: 11px; color: #ff6b35; font-weight: 600; margin-bottom: 4px; min-height: 14px; }
.bar-track { flex: 1; width: 100%; max-width: 28px; display: flex; align-items: flex-end; background: #f7f3ef; border-radius: 6px; overflow: hidden; }
.bar-fill { width: 100%; background: linear-gradient(180deg, #ff8a5c, #ff6b35); border-radius: 6px 6px 0 0; transition: height .4s ease; min-height: 4px; }
.bar-date { font-size: 11px; color: var(--mm-text-tertiary); margin-top: 6px; white-space: nowrap; }
.rank-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(320px, 1fr)); gap: 16px; margin-bottom: 20px; }
.rank-row { display: flex; align-items: center; gap: 10px; padding: 9px 0; border-bottom: 1px dashed #f0ece6; }
.rank-row:last-child { border-bottom: none; }
.rank-no { width: 24px; height: 24px; border-radius: 8px; background: #f5f2ee; color: var(--mm-text-secondary); display: flex; align-items: center; justify-content: center; font-size: 12px; font-weight: 700; flex-shrink: 0; }
.rank-no.n1 { background: #fff1e8; color: #ff6b35; }
.rank-no.n2 { background: #fff7e6; color: #f59e0b; }
.rank-no.n3 { background: #eef5ff; color: #3b82f6; }
.rank-main { flex: 1; min-width: 0; }
.rank-name { font-size: 13px; font-weight: 600; margin-bottom: 5px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.rank-name em { font-style: normal; font-weight: 400; color: var(--mm-text-tertiary); font-size: 12px; margin-left: 4px; }
.rank-bar { height: 5px; background: #f5f2ee; border-radius: 999px; overflow: hidden; }
.rank-bar i { display: block; height: 100%; background: linear-gradient(90deg, #ffb08f, #ff6b35); border-radius: 999px; }
.rank-val { font-size: 13px; font-weight: 700; color: #ff6b35; flex-shrink: 0; }
.empty-tip { color: var(--mm-text-tertiary); font-size: 13px; padding: 18px 0; text-align: center; }
.section-title { margin-top: 6px; }
.stat-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(220px, 1fr)); gap: 16px; margin-bottom: 20px; }
.stat-card { background: #fff; border-radius: var(--mm-radius-lg); padding: 20px; display: flex; align-items: center; gap: 14px; box-shadow: var(--mm-shadow-1); cursor: pointer; transition: all 0.2s; }
.stat-card:hover { transform: translateY(-3px); box-shadow: var(--mm-shadow-hover); }
.stat-icon { width: 46px; height: 46px; border-radius: 12px; display: flex; align-items: center; justify-content: center; font-size: 22px; flex-shrink: 0; }
.stat-value { font-size: 26px; font-weight: 700; line-height: 1.2; }
.sub-title { margin: 0 0 12px; font-size: 16px; }
.identity { display: flex; gap: 8px; flex-wrap: wrap; }
@media (max-width: 768px) {
  .kpi-grid { grid-template-columns: repeat(2, 1fr); gap: 10px; }
  .kpi-card { padding: 14px; border-radius: 14px; }
  .kpi-value { font-size: 20px; }
  .bars { gap: 4px; height: 150px; }
  .bar-val { display: none; }
  .bar-date { font-size: 9px; transform: rotate(-45deg); margin-top: 10px; }
  .rank-grid { grid-template-columns: 1fr; }
  .stat-grid { grid-template-columns: repeat(2, 1fr); gap: 10px; }
  .stat-card { padding: 14px; gap: 10px; }
  .stat-icon { width: 38px; height: 38px; font-size: 18px; }
  .stat-value { font-size: 20px; }
}

.kpi-grid { grid-template-columns: repeat(3, minmax(0, 1fr)) !important; }
.kpi-card.main { background: linear-gradient(135deg, #2a1a12 0%, #3d2416 100%) !important; }
.kpi-value { color: var(--mm-color-amount); font-variant-numeric: tabular-nums; }
.kpi-card.main .kpi-value { color: #fff; }
.bar-fill.zero { min-height: 0 !important; background: transparent !important; }
.bar-val.zero { color: var(--mm-text-3); }
.bar-col.zero .bar-date { color: var(--mm-text-3); }
.stat-icon :deep(.el-icon) { font-size: 22px; }
@media (max-width: 900px) { .kpi-grid { grid-template-columns: repeat(2, minmax(0, 1fr)) !important; } }

</style>