<script setup>
import { computed, onMounted, ref } from 'vue'
import { adminApi } from '../../api'
import { useUserStore } from '../../stores/user'

const store = useUserStore()
const loading = ref(true)
const data = ref({})

const cards = computed(() => [
  { label: '平台用户总数', value: data.value.totalUsers ?? 0, icon: '👤', color: '#ff6b35', perm: 'admin:user:manage', to: '/admin/users' },
  { label: '正常用户', value: data.value.normalUsers ?? 0, icon: '✅', color: '#22c55e', perm: 'admin:user:manage', to: '/admin/users' },
  { label: '待审核商家申请', value: data.value.pendingMerchantApplications ?? 0, icon: '📝', color: '#f59e0b', perm: 'admin:merchant:review', to: '/admin/merchants' },
  { label: '已合作商家主体', value: data.value.totalMerchants ?? 0, icon: '🏪', color: '#3b82f6', perm: 'admin:merchant:review', to: '/admin/merchants' },
  { label: '待审核店铺', value: data.value.pendingShops ?? 0, icon: '🏬', color: '#f59e0b', perm: 'admin:shop:manage', to: '/admin/shops' },
  { label: '正常营业店铺', value: data.value.openShops ?? 0, icon: '🟢', color: '#22c55e', perm: 'admin:shop:manage', to: '/admin/shops' },
  { label: '店铺总数', value: data.value.totalShops ?? 0, icon: '📊', color: '#8b5cf6', perm: 'admin:shop:manage', to: '/admin/shops' }
])

const visibleCards = computed(() => cards.value.filter((c) => store.hasPermission(c.perm)))

onMounted(async () => {
  try {
    data.value = await adminApi.overview()
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <div v-loading="loading">
    <h2 class="mm-title">数据总览</h2>
    <div class="stat-grid">
      <div
        v-for="c in visibleCards"
        :key="c.label"
        class="stat-card"
        @click="$router.push(c.to)"
      >
        <div class="stat-icon" :style="{ background: c.color + '1a', color: c.color }">{{ c.icon }}</div>
        <div>
          <div class="stat-value">{{ c.value }}</div>
          <div class="mm-muted">{{ c.label }}</div>
        </div>
      </div>
    </div>

    <div class="mm-card">
      <h3 class="sub-title">当前登录身份</h3>
      <div class="identity">
        <el-tag v-for="r in store.roles" :key="r" type="primary" effect="light">{{ r }}</el-tag>
      </div>
      <div class="mm-muted perms">
        已授予权限：{{ store.permissions.join('、') || '无' }}
      </div>
      <el-alert
        class="mt16"
        type="info"
        :closable="false"
        title="统计口径说明：当前为阶段 1，仅统计用户、商家、店铺维度；交易额、佣金、结算等交易指标将在交易/财务阶段接入。"
      />
    </div>
  </div>
</template>

<style scoped>
.stat-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 16px;
  margin-bottom: 20px;
}

.stat-card {
  background: #fff;
  border-radius: var(--mm-radius);
  padding: 20px;
  display: flex;
  align-items: center;
  gap: 14px;
  box-shadow: 0 1px 4px rgba(31, 35, 41, 0.06);
  cursor: pointer;
  transition: all 0.2s;
}

.stat-card:hover {
  transform: translateY(-2px);
  box-shadow: 0 10px 24px rgba(31, 35, 41, 0.08);
}

.stat-icon {
  width: 46px;
  height: 46px;
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 22px;
  flex-shrink: 0;
}

.stat-value {
  font-size: 26px;
  font-weight: 700;
  line-height: 1.2;
}

.sub-title {
  margin: 0 0 12px;
  font-size: 16px;
}

.identity {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.perms {
  margin-top: 10px;
  line-height: 1.7;
}

.mt16 {
  margin-top: 16px;
}

@media (max-width: 768px) {
  .stat-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 10px;
    margin-bottom: 14px;
  }

  .stat-card {
    padding: 12px;
    gap: 10px;
  }

  .stat-icon {
    width: 36px;
    height: 36px;
    border-radius: 10px;
    font-size: 18px;
  }

  .stat-value {
    font-size: 20px;
  }

  .stat-card .mm-muted {
    font-size: 12px;
    line-height: 1.4;
  }
}
</style>