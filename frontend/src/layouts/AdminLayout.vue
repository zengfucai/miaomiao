<script setup>
import { computed } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { useUserStore } from '../stores/user'

const store = useUserStore()
const router = useRouter()
const route = useRoute()

const menus = computed(() => {
  const items = [
    { label: '运营中心', path: '/admin/operation', permission: 'admin:overview:view' },
    { label: '数据总览', path: '/admin', permission: 'admin:overview:view' },
    { label: '用户管理', path: '/admin/users', permission: 'admin:user:manage' },
    { label: '商家审核', path: '/admin/merchants', permission: 'admin:merchant:review' },
    { label: '店铺管理', path: '/admin/shops', permission: 'admin:shop:manage' },
    { label: '商品审核', path: '/admin/products', permission: 'admin:product:review' },
    { label: '喵币充值审核', path: '/admin/wallet-recharges', permission: 'admin:finance:manage' },
    { label: '线下转账审核', path: '/admin/payments', permission: 'admin:finance:manage' },
    { label: '财务结算对账', path: '/admin/finance', permission: 'admin:finance:manage' },
    { label: '售后介入处理', path: '/admin/aftersales', permission: 'admin:aftersale:manage' },
    { label: '分类管理', path: '/admin/categories', permission: 'admin:category:manage' },
    { label: '品牌管理', path: '/admin/brands', permission: 'admin:brand:manage' },
    { label: '角色权限', path: '/admin/roles', permission: 'admin:role:manage' },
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
          {{ m.label }}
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
  height: 60px;
  background: rgba(31, 35, 41, 0.97);
  backdrop-filter: blur(10px);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 20px;
  box-shadow: 0 4px 20px rgba(16, 24, 40, 0.12);
}

.brand {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
}

.brand .mm-tag-brand {
  color: #ff8f66;
}

.badge {
  font-size: 12px;
  background: rgba(255, 255, 255, 0.12);
  color: #fff;
  padding: 2px 8px;
  border-radius: 10px;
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
  min-height: calc(100vh - 60px);
}

.sidebar {
  width: 190px;
  flex-shrink: 0;
  padding: 20px 12px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.side-item {
  padding: 10px 14px;
  border-radius: 8px;
  color: var(--mm-text-secondary);
}

.side-item:hover {
  background: #fff;
  color: var(--mm-primary);
}

.side-item.active {
  background: var(--mm-primary-soft);
  color: var(--mm-primary);
  font-weight: 600;
}

.content {
  flex: 1;
  padding: 24px 20px;
  min-width: 0;
}

@media (max-width: 768px) {
  .console-header {
    height: 56px;
    padding: 0 12px;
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
    top: 56px;
    z-index: 20;
    width: 100%;
    flex-direction: row;
    flex-wrap: nowrap;
    gap: 6px;
    padding: 10px 12px;
    overflow-x: auto;
    background: #fff;
    border-bottom: 1px solid var(--mm-border);
    scrollbar-width: none;
    -webkit-overflow-scrolling: touch;
  }

  .sidebar::-webkit-scrollbar {
    display: none;
  }

  .side-item {
    flex-shrink: 0;
    padding: 8px 12px;
    border-radius: 999px;
    background: #f6f7f9;
    font-size: 13px;
    white-space: nowrap;
  }

  .content {
    padding: 12px 12px calc(24px + env(safe-area-inset-bottom));
  }
}
</style>