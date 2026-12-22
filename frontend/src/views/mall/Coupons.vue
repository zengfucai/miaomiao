<script setup>
import { onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus/es/components/message/index'
import { operationApi } from '../../api'
import { useBreakpoint } from '../../composables/useBreakpoint'
import MmSkeleton from '../../components/ui/MmSkeleton.vue'
import MmEmpty from '../../components/ui/MmEmpty.vue'
import MmError from '../../components/ui/MmError.vue'
import MmButton from '../../components/ui/MmButton.vue'

const { isMobile } = useBreakpoint()

const tab = ref('center')
const loading = ref(false)
const error = ref(false)
const claiming = ref(null)
const available = ref([])
const mine = ref([])
const statusFilter = ref('')

function fmt (v) { return v ? String(v).replace('T', ' ').slice(0, 16) : '-' }

async function loadAvailable () {
  loading.value = true
  error.value = false
  try {
    available.value = (await operationApi.availableCoupons()) || []
  } catch (e) {
    error.value = true
  } finally {
    loading.value = false
  }
}

async function loadMine () {
  loading.value = true
  error.value = false
  try {
    mine.value = (await operationApi.myCoupons(statusFilter.value)) || []
  } catch (e) {
    error.value = true
  } finally {
    loading.value = false
  }
}

function retry () {
  if (tab.value === 'center') loadAvailable()
  else loadMine()
}

async function claim (c) {
  if (claiming.value) return
  claiming.value = c.id
  try {
    await operationApi.claimCoupon(c.id)
    ElMessage.success('领取成功，已放入「我的优惠券」')
    await loadAvailable()
  } catch (e) {
    ElMessage.error(e?.message || '领取失败，请稍后再试')
  } finally {
    claiming.value = null
  }
}

watch(tab, (val) => {
  error.value = false
  if (val === 'center') loadAvailable()
  else loadMine()
})

onMounted(async () => {
  await Promise.all([loadAvailable(), loadMine()])
})
</script>

<template>
  <div class="coupon-page">
    <div class="page-head">
      <h1 class="page-title">优惠券中心</h1>
      <el-radio-group v-model="tab">
        <el-radio-button value="center">领券中心</el-radio-button>
        <el-radio-button value="mine">我的优惠券</el-radio-button>
      </el-radio-group>
    </div>

    <!-- 领券中心 -->
    <template v-if="tab === 'center'">
      <MmSkeleton v-if="loading && !available.length" type="list" :count="4" />
      <div v-else-if="error" class="state-card">
        <MmError title="优惠券加载失败了" description="网络好像开小差了，点一下再试试" :loading="loading" @retry="retry" />
      </div>
      <div v-else-if="!available.length" class="state-card">
        <MmEmpty icon="ticket" title="暂无可领取的优惠券" description="新券上架时会第一时间出现在这里" />
      </div>
      <div v-else class="grid" :class="{ 'is-refreshing': loading }">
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
            <MmButton
              type="primary"
              size="sm"
              round
              :disabled="Number(c.remaining) <= 0"
              :loading="claiming === c.id"
              @click="claim(c)"
            >
              {{ Number(c.remaining) <= 0 ? '已抢光' : (claiming === c.id ? '领取中' : '立即领取') }}
            </MmButton>
          </div>
        </div>
      </div>
    </template>

    <!-- 我的优惠券 -->
    <template v-else>
      <div class="filter">
        <el-radio-group v-model="statusFilter" size="small" @change="loadMine">
          <el-radio-button value="">全部</el-radio-button>
          <el-radio-button value="UNUSED">未使用</el-radio-button>
          <el-radio-button value="USED">已使用</el-radio-button>
          <el-radio-button value="EXPIRED">已过期</el-radio-button>
        </el-radio-group>
      </div>

      <MmSkeleton v-if="loading && !mine.length" type="list" :count="4" />
      <div v-else-if="error" class="state-card">
        <MmError title="优惠券加载失败了" description="网络好像开小差了，点一下再试试" :loading="loading" @retry="retry" />
      </div>
      <div v-else-if="!mine.length" class="state-card">
        <MmEmpty icon="ticket" title="暂无优惠券" description="去领券中心看看有什么好券吧" />
      </div>
      <div v-else class="grid" :class="{ 'is-refreshing': loading }">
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
    </template>
  </div>
</template>

<style scoped>
.coupon-page {
  max-width: 1040px;
  margin: 0 auto;
  padding: var(--mm-space-4) var(--mm-space-4) var(--mm-space-5);
}

.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--mm-space-4);
  flex-wrap: wrap;
  gap: var(--mm-space-3);
}

.page-head .page-title {
  margin: 0;
}

.filter {
  margin-bottom: var(--mm-space-3);
}

.state-card {
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
  min-height: 240px;
}

.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(420px, 1fr));
  gap: var(--mm-space-3);
}

.is-refreshing {
  opacity: 0.6;
  pointer-events: none;
  transition: opacity var(--mm-transition);
}

.coupon-card {
  display: flex;
  align-items: stretch;
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  overflow: hidden;
  box-shadow: var(--mm-shadow-1);
  border: 1px solid transparent;
  transition: box-shadow var(--mm-transition), transform var(--mm-transition);
}

.coupon-card:not(.disabled):hover {
  box-shadow: var(--mm-shadow-hover);
  transform: translateY(-2px);
}

.coupon-card.disabled {
  opacity: 0.62;
}

.left {
  width: 116px;
  flex: none;
  background: linear-gradient(135deg, var(--mm-color-primary), var(--mm-color-accent));
  color: var(--mm-text-inverse);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: var(--mm-space-3) var(--mm-space-2);
}

.disabled .left {
  background: linear-gradient(135deg, var(--mm-text-3), var(--mm-text-2));
}

.amount {
  font-size: var(--mm-font-xl);
  font-weight: 700;
  line-height: 1.1;
}

.amount span {
  font-size: var(--mm-font-sm);
  margin-right: 2px;
}

.cond {
  font-size: var(--mm-font-xs);
  margin-top: var(--mm-space-2);
  opacity: 0.95;
}

.mid {
  flex: 1;
  padding: var(--mm-space-3) var(--mm-space-4);
  min-width: 0;
}

.name {
  font-size: var(--mm-font-md);
  font-weight: 600;
  color: var(--mm-text-1);
  margin-bottom: var(--mm-space-1);
}

.meta {
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
  line-height: 1.7;
  word-break: break-all;
}

.right {
  width: 112px;
  flex: none;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--mm-space-2);
}

@media (max-width: 767px) {
  .coupon-page {
    padding: var(--mm-space-3) var(--mm-space-3) calc(var(--mm-space-5) + var(--mm-tabbar-h));
  }

  .page-head {
    align-items: stretch;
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

  .filter :deep(.el-radio-group) {
    display: flex;
    flex-wrap: wrap;
  }

  .grid {
    grid-template-columns: 1fr;
    gap: var(--mm-space-2);
  }

  .left {
    width: 88px;
    padding: var(--mm-space-2) var(--mm-space-1);
  }

  .mid {
    padding: var(--mm-space-2) var(--mm-space-3);
  }

  .name {
    font-size: var(--mm-font-sm);
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .right {
    width: 92px;
    padding: var(--mm-space-2);
  }
}
</style>