<template>
  <div class="coupon-page">
    <div class="page-head">
      <h2>优惠券中心</h2>
      <el-radio-group v-model="tab">
        <el-radio-button value="center">领券中心</el-radio-button>
        <el-radio-button value="mine">我的优惠券</el-radio-button>
      </el-radio-group>
    </div>

    <div v-if="tab === 'center'" v-loading="loading">
      <el-empty v-if="!available.length" description="暂无可领取的优惠券" />
      <div class="grid">
        <div v-for="c in available" :key="c.id" class="coupon-card">
          <div class="left">
            <div class="amount"><span>¥</span>{{ Number(c.amount).toFixed(0) }}</div>
            <div class="cond">满 {{ Number(c.minAmount).toFixed(0) }} 可用</div>
          </div>
          <div class="mid">
            <div class="name">{{ c.name }}</div>
            <div class="meta">{{ c.type === 'SHOP' ? '店铺券 · ' + c.shopName : '平台通用券' }}</div>
            <div class="meta">{{ fmt(c.startAt) }} ~ {{ fmt(c.endAt) }}</div>
            <div class="meta">剩余 {{ c.remaining }} / {{ c.totalCount }} 张 · 每人限领 {{ c.perUserLimit }} 张</div>
          </div>
          <div class="right">
            <el-button type="primary" round :loading="claiming === c.id" @click="claim(c)">立即领取</el-button>
          </div>
        </div>
      </div>
    </div>

    <div v-else v-loading="loading">
      <el-radio-group v-model="statusFilter" size="small" class="filter" @change="loadMine">
        <el-radio-button value="">全部</el-radio-button>
        <el-radio-button value="UNUSED">未使用</el-radio-button>
        <el-radio-button value="USED">已使用</el-radio-button>
        <el-radio-button value="EXPIRED">已过期</el-radio-button>
      </el-radio-group>
      <el-empty v-if="!mine.length" description="暂无优惠券" />
      <div class="grid">
        <div v-for="c in mine" :key="c.id" class="coupon-card" :class="{ disabled: c.displayStatus !== 'UNUSED' }">
          <div class="left">
            <div class="amount"><span>¥</span>{{ Number(c.amount).toFixed(0) }}</div>
            <div class="cond">满 {{ Number(c.minAmount).toFixed(0) }} 可用</div>
          </div>
          <div class="mid">
            <div class="name">{{ c.name }}</div>
            <div class="meta">{{ c.type === 'SHOP' ? '店铺券 · ' + c.shopName : '平台通用券' }}</div>
            <div class="meta">有效期至 {{ fmt(c.endAt) }}</div>
            <div class="meta">券码：{{ c.couponNo }}</div>
          </div>
          <div class="right">
            <el-tag :type="c.displayStatus === 'UNUSED' ? 'success' : c.displayStatus === 'USED' ? 'info' : 'warning'">
              {{ c.displayStatus === 'UNUSED' ? '未使用' : c.displayStatus === 'USED' ? '已使用' : '已过期' }}
            </el-tag>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { operationApi } from '../../api'

const tab = ref('center')
const loading = ref(false)
const claiming = ref(null)
const available = ref([])
const mine = ref([])
const statusFilter = ref('')

function fmt (v) { return v ? String(v).replace('T', ' ').slice(0, 16) : '-' }

async function loadAvailable () {
  loading.value = true
  try { available.value = (await operationApi.availableCoupons()) || [] }
  finally { loading.value = false }
}
async function loadMine () {
  loading.value = true
  try { mine.value = (await operationApi.myCoupons(statusFilter.value)) || [] }
  finally { loading.value = false }
}
async function claim (c) {
  claiming.value = c.id
  try {
    await operationApi.claimCoupon(c.id)
    ElMessage.success('领取成功，已放入「我的优惠券」')
    await loadAvailable()
  } catch (e) { ElMessage.error(e.message || '领取失败') }
  finally { claiming.value = null }
}
onMounted(async () => { await Promise.all([loadAvailable(), loadMine()]) })
</script>

<style scoped>
.coupon-page { max-width: 1040px; margin: 0 auto; padding: 20px 16px 48px; }
.page-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 18px; flex-wrap: wrap; gap: 12px; }
.page-head h2 { margin: 0; font-size: 22px; color: #1f2937; }
.filter { margin-bottom: 14px; }
.grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(420px, 1fr)); gap: 14px; }
.coupon-card { display: flex; align-items: stretch; background: #fff; border-radius: 12px; overflow: hidden; box-shadow: 0 2px 12px rgba(15, 23, 42, .06); border: 1px solid #f1f5f9; }
.coupon-card.disabled { opacity: .62; }
.left { width: 118px; flex: none; background: linear-gradient(135deg, #ff7a45, #ff4d4f); color: #fff; display: flex; flex-direction: column; align-items: center; justify-content: center; padding: 14px 8px; }
.disabled .left { background: linear-gradient(135deg, #94a3b8, #64748b); }
.amount { font-size: 34px; font-weight: 700; line-height: 1; }
.amount span { font-size: 16px; margin-right: 2px; }
.cond { font-size: 12px; margin-top: 8px; opacity: .95; }
.mid { flex: 1; padding: 14px 16px; min-width: 0; }
.name { font-size: 16px; font-weight: 600; color: #1f2937; margin-bottom: 6px; }
.meta { font-size: 12px; color: #64748b; line-height: 1.7; word-break: break-all; }
.right { width: 108px; flex: none; display: flex; align-items: center; justify-content: center; padding: 8px; }
@media (max-width: 640px) {
  .coupon-page {
    padding: 14px 12px calc(28px + env(safe-area-inset-bottom));
  }

  .page-head {
    align-items: stretch;
    margin-bottom: 14px;
  }

  .page-head h2 {
    font-size: 20px;
  }

  .page-head :deep(.el-radio-group) {
    display: flex;
    width: 100%;
  }

  .page-head :deep(.el-radio-button) {
    flex: 1;
  }

  .page-head :deep(.el-radio-button__inner) {
    width: 100%;
  }

  .filter {
    display: flex;
    flex-wrap: wrap;
  }

  .grid {
    grid-template-columns: 1fr;
    gap: 10px;
  }

  .left {
    width: 92px;
    padding: 12px 4px;
  }

  .amount {
    font-size: 28px;
  }

  .mid {
    padding: 12px 10px;
  }

  .name {
    font-size: 14px;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .right {
    width: 82px;
    padding: 6px;
  }

  .right :deep(.el-button) {
    padding: 0 10px;
    min-height: 32px;
    font-size: 12px;
  }
}
</style>