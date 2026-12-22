<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { useUserStore } from '../stores/user'
import { adminApi } from '../api'

const store = useUserStore()
const router = useRouter()
const route = useRoute()
const pending = ref({})

async function loadPending () {
  try {
    pending.value = await adminApi.pendingCounts() || {}
  } catch (e) {
    pending.value = {}
  }
}

const badgeMap = {
  '/admin/merchants': 'merchantApplications',
  '/admin/shops': 'shops',
  '/admin/products': 'products',
  '/admin/wallet-recharges': 'recharges',
  '/admin/aftersales': 'aftersales',
  '/admin/orders': 'refunds'
}

onMounted(loadPending)
watch(() => route.path, loadPending)

const menus = computed(() => {
  const items = [
    { label: '运营中心', path: '/admin/operation', permission: 'admin:overview:view' },
    { label: '数据总览', path: '/admin', permission: 'admin:overview:view' },
    { label: '用户管理', path: '/admin/users', permission: 'admin:user:manage' },
    { label: '商家审核', path: '/admin/merchants', permission: 'admin:merchant:review' },
    { label: '店铺管理', path: '/admin/shops', permission: 'admin:shop:manage' },
    { label: '商品审核', path: '/admin/products', permission: 'admin:product:review' },
    { label: '喵币充值审核', path: '/admin/wallet-recharges', permission: 'admin:finance:manage' },
    { label: '喵币账户管理', path: '/admin/wallet-users', permission: 'admin:wallet:adjust' },
    { label: '财务结算对账', path: '/admin/finance', permission: 'admin:finance:manage' },
    { label: '订单管理', path: '/admin/orders', permission: 'admin:overview:view' },
    { label: '售后介入处理', path: '/admin/aftersales', permission: 'admin:aftersale:manage' },
    { label: '分类管理', path: '/admin/categories', permission: 'admin:category:manage' },
    { label: '品牌管理', path: '/admin/brands', permission: 'admin:brand:manage' },
    { label: '角色权限', path: '/admin/roles', permission: 'admin:role:manage' },
    { label: '风控与运维', path: '/admin/risk', permission: 'admin:overview:view' },
    { label: '操作日志', path: '/admin/audit-logs', permission: 'admin:audit:view' }
  ]
  return items.filter((i) => store.hasPermission(i.permission))
})

async function handleLogout () {
  await ElMessageBox.confirm('确定要退出登录吗？', '提示', { type: 'warning' })
  await store.logout()
  router.push('/admin/login')
}
</script>

<template>
  <div class="console">
    <header class="console-header">
      <div class="brand" @click="router.push('/')">
        <span>🐱</span>
        <span class="mm-tag-brand">喵喵购物</span>
        <span class="badge">平台管理后台</span>
      </div>
      <div class="right">
        <el-button text @click="router.push('/')">返回商城</el-button>
        <span class="user">{{ store.user?.nickname || store.user?.username }}</span>
        <el-button text @click="handleLogout">退出</el-button>
      </div>
    </header>

    <div class="console-body">
      <aside class="sidebar">
        <router-link
          v-for="m in menus"
          :key="m.path"
          :to="m.path"
          class="side-item"
          :class="{ active: route.path === m.path }"
        >
          <span>{{ m.label }}</span>
          <span v-if="badgeMap[m.path] && pending[badgeMap[m.path]] > 0" class="pending-badge">{{ pending[badgeMap[m.path]] }}</span>
        </router-link>
      </aside>
      <main class="content">
        <router-view />
      </main>
    </div>
  </div>
</template>

<style scoped>
.console {
  min-height: 100vh;
  background: var(--mm-bg);
}

.console-header {
  position: sticky;
  top: 0;
  z-index: 30;
  height: 64px;
  background: linear-gradient(90deg, #2a1a12 0%, #342014 55%, #45210f 100%);
  backdrop-filter: blur(10px);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 24px;
  box-shadow: 0 4px 20px rgba(16, 24, 40, 0.16);
}

.console-header::before {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  height: 2px;
  background: var(--mm-gradient-hot);
}

.brand {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
}

.brand > span:first-child {
  width: 36px;
  height: 36px;
  border-radius: var(--mm-radius-md);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 21px;
  background: var(--mm-gradient-primary);
  box-shadow: 0 4px 10px rgba(var(--mm-color-primary-rgb), 0.35);
}

.brand .mm-tag-brand {
  background: linear-gradient(90deg, #ffb066 0%, #ff6a2b 100%);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.badge {
  font-size: 12px;
  font-weight: 600;
  background: rgba(255, 255, 255, 0.14);
  color: #ffd9c2;
  padding: 3px 10px;
  border-radius: var(--mm-radius-pill);
  border: 1px solid rgba(255, 170, 120, 0.3);
}

.right {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 14px;
}

.right :deep(.el-button) {
  color: #fff;
}

.console-body {
  display: flex;
  max-width: 1320px;
  margin: 0 auto;
  min-height: calc(100vh - 64px);
}

.sidebar {
  width: 200px;
  flex-shrink: 0;
  margin: 20px 0 20px 16px;
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  align-self: flex-start;
  position: sticky;
  top: 84px;
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
}

.side-item {
  position: relative;
  padding: 10px 14px;
  border-radius: var(--mm-radius-md);
  color: var(--mm-text-secondary);
  font-size: var(--mm-font-sm);
  font-weight: 500;
  transition: background-color var(--mm-transition), color var(--mm-transition);
}

.side-item:hover {
  background: var(--mm-color-primary-softer);
  color: var(--mm-primary);
}

.side-item.active {
  background: var(--mm-gradient-soft);
  color: var(--mm-primary);
  font-weight: 700;
}

.pending-badge {
  margin-left: 6px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 999px;
  background: #ef4444;
  color: #fff;
  font-size: 11px;
  font-weight: 700;
  line-height: 1;
}

.side-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.side-item.active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 50%;
  transform: translateY(-50%);
  width: 3px;
  height: 18px;
  border-radius: var(--mm-radius-pill);
  background: var(--mm-gradient-primary);
}

.content {
  flex: 1;
  padding: 24px 20px;
  min-width: 0;
}

@media (max-width: 768px) {
  .console-header {
    height: 58px;
    padding: 0 14px;
  }

  .brand .mm-tag-brand {
    font-size: 17px;
  }

  .badge {
    font-size: 11px;
    padding: 2px 6px;
  }

  .right {
    gap: 2px;
    font-size: 13px;
  }

  .right .user {
    display: none;
  }

  .console-body {
    flex-direction: column;
  }

  .sidebar {
    position: sticky;
    top: 58px;
    z-index: 20;
    width: 100%;
    margin: 0;
    flex-direction: row;
    flex-wrap: nowrap;
    gap: 6px;
    padding: 10px 12px;
    overflow-x: auto;
    border-radius: 0;
    box-shadow: none;
    border-bottom: 1px solid var(--mm-border);
    scrollbar-width: none;
    -webkit-overflow-scrolling: touch;
  }

  .sidebar::-webkit-scrollbar {
    display: none;
  }

  .side-item {
    flex-shrink: 0;
    padding: 8px 14px;
    border-radius: 999px;
    background: var(--mm-bg-subtle);
    font-size: 13px;
    white-space: nowrap;
  }

  .side-item.active {
    background: var(--mm-gradient-primary);
    color: var(--mm-text-inverse);
  }

  .pending-badge {
  margin-left: 6px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 999px;
  background: #ef4444;
  color: #fff;
  font-size: 11px;
  font-weight: 700;
  line-height: 1;
}

.side-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.side-item.active::before {
    display: none;
  }

  .content {
    padding: 12px 12px calc(24px + env(safe-area-inset-bottom));
  }
}
</style>
