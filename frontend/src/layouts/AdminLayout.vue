<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import {
  DataAnalysis, Operation, User, Shop, Goods, Ticket, Coin, Wallet, Money,
  List, Warning, Grid, PriceTag, Key, Monitor, Document, Setting
} from '@element-plus/icons-vue'
import { useUserStore } from '../stores/user'
import { adminApi } from '../api'

const store = useUserStore()
const router = useRouter()
const route = useRoute()
const pending = ref({})

const canViewPending = computed(() => [
  'admin:merchant:review', 'admin:shop:manage', 'admin:product:review',
  'admin:finance:manage', 'admin:aftersale:manage', 'admin:order:manage'
].some((p) => store.hasPermission(p)))

async function loadPending () {
  // 没有任何待办入口权限的岗位（如纯日志查看）不请求角标，避免无谓接口与 403
  if (!canViewPending.value) {
    pending.value = {}
    return
  }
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

let adminBadgesHandler = null
onMounted(() => {
  loadPending()
  adminBadgesHandler = () => loadPending()
  window.addEventListener('mm:admin-badges-refresh', adminBadgesHandler)
})
onUnmounted(() => {
  if (adminBadgesHandler) window.removeEventListener('mm:admin-badges-refresh', adminBadgesHandler)
})
watch(() => route.path, loadPending)

const allGroups = [
  {
    title: '总览',
    items: [
      { label: '数据总览', path: '/admin', permission: 'admin:overview:view', icon: DataAnalysis },
      { label: '运营中心', path: '/admin/operation', permission: 'admin:operation:manage', icon: Operation }
    ]
  },
  {
    title: '用户与商品',
    items: [
      { label: '用户管理', path: '/admin/users', permission: 'admin:user:manage', icon: User },
      { label: '商家审核', path: '/admin/merchants', permission: 'admin:merchant:review', icon: Shop },
      { label: '异常清单', path: '/admin/exceptions', permission: 'admin:exception:manage', icon: Warning },
      { label: '敏感词管理', path: '/admin/sensitive-words', permission: 'admin:sensitive-word:manage', icon: Warning },
      { label: '店铺管理', path: '/admin/shops', permission: 'admin:shop:manage', icon: Shop },
      { label: '商品审核', path: '/admin/products', permission: 'admin:product:review', icon: Goods },
      { label: '分类管理', path: '/admin/categories', permission: 'admin:category:manage', icon: Grid },
      { label: '品牌管理', path: '/admin/brands', permission: 'admin:brand:manage', icon: PriceTag }
    ]
  },
  {
    title: '交易与资金',
    items: [
      { label: '订单管理', path: '/admin/orders', permission: 'admin:order:manage', icon: List },
      { label: '售后介入处理', path: '/admin/aftersales', permission: 'admin:aftersale:manage', icon: Warning },
      { label: '平台客服会话', path: '/admin/chat', permission: 'admin:aftersale:manage', icon: Setting },
      { label: '喵币充值审核', path: '/admin/wallet-recharges', permission: 'admin:finance:manage', icon: Ticket },
      { label: '喵币账户管理', path: '/admin/wallet-users', permission: 'admin:wallet:adjust', icon: Coin },
      { label: '财务结算对账', path: '/admin/finance', permission: 'admin:finance:manage', icon: Money }
    ]
  },
  {
    title: '系统',
    items: [
      { label: '角色权限', path: '/admin/roles', permission: 'admin:role:manage', icon: Key },
      { label: '风控与运维', path: '/admin/risk', permission: 'admin:system:manage', icon: Monitor },
      { label: '系统参数', path: '/admin/system-config', permission: 'admin:system:manage', icon: Setting },
      { label: '操作日志', path: '/admin/audit-logs', permission: 'admin:audit:view', icon: Document }
    ]
  }
]

const menuGroups = computed(() => allGroups
  .map((g) => ({ ...g, items: g.items.filter((i) => store.hasPermission(i.permission)) }))
  .filter((g) => g.items.length))

function goMall () { window.location.assign('/') }

async function handleLogout () {
  await ElMessageBox.confirm('确定要退出登录吗？', '提示', { type: 'warning' })
  await store.logout()
  router.push('/admin/login')
}
</script>

<template>
  <div class="console">
    <header class="console-header">
      <div class="brand" @click="goMall">
        <span>🐱</span>
        <span class="mm-tag-brand">喵喵购物</span>
        <span class="badge">平台管理后台</span>
      </div>
      <div class="right">
        <el-button text @click="goMall">返回商城</el-button>
        <span class="user">{{ store.user?.nickname || store.user?.username }}</span>
        <el-button text @click="handleLogout">退出</el-button>
      </div>
    </header>

    <div class="console-body">
      <aside class="sidebar">
        <template v-for="group in menuGroups" :key="group.title">
          <div class="side-group-title">{{ group.title }}</div>
          <router-link
            v-for="m in group.items"
            :key="m.path"
            :to="m.path"
            class="side-item"
            :class="{ active: route.path === m.path }"
          >
            <el-icon class="side-icon"><component :is="m.icon" /></el-icon>
            <span class="side-label">{{ m.label }}</span>
            <span v-if="badgeMap[m.path] && pending[badgeMap[m.path]] > 0" class="pending-badge">{{ pending[badgeMap[m.path]] }}</span>
          </router-link>
        </template>
      </aside>
      <main class="content">
        <router-view />
      </main>
    </div>
  </div>
</template>

<style scoped>
.console { min-height: 100vh; background: var(--mm-bg); }
.console-header {
  position: sticky; top: 0; z-index: 30; height: 64px;
  background: linear-gradient(90deg, #2a1a12 0%, #342014 55%, #45210f 100%);
  backdrop-filter: blur(10px); color: #fff; display: flex; align-items: center;
  justify-content: space-between; padding: 0 24px; box-shadow: 0 4px 20px rgba(16, 24, 40, 0.16);
}
.console-header::before {
  content: ''; position: absolute; left: 0; right: 0; bottom: 0; height: 2px;
  background: var(--mm-gradient-hot);
}
.brand { display: flex; align-items: center; gap: 8px; cursor: pointer; }
.brand > span:first-child {
  width: 36px; height: 36px; border-radius: var(--mm-radius-md); display: inline-flex;
  align-items: center; justify-content: center; font-size: 21px;
  background: var(--mm-gradient-primary); box-shadow: 0 4px 10px rgba(var(--mm-color-primary-rgb), 0.35);
}
.brand .mm-tag-brand {
  background: linear-gradient(90deg, #ffb066 0%, #ff6a2b 100%);
  -webkit-background-clip: text; background-clip: text; color: transparent; font-weight: 700;
}
.badge {
  font-size: 12px; font-weight: 600; background: rgba(255, 255, 255, 0.14);
  color: #ffd9c2; padding: 3px 10px; border-radius: var(--mm-radius-pill);
  border: 1px solid rgba(255, 170, 120, 0.3);
}
.right { display: flex; align-items: center; gap: 10px; font-size: 14px; }
.right :deep(.el-button) { color: #fff; }

.console-body { display: flex; max-width: 1680px; margin: 0 auto; min-height: calc(100vh - 64px); }
.sidebar {
  width: 220px; flex-shrink: 0; margin: 20px 0 20px 16px; padding: 12px 10px;
  display: flex; flex-direction: column; gap: 2px; align-self: flex-start;
  position: sticky; top: 84px; max-height: calc(100vh - 104px); overflow-y: auto;
  background: var(--mm-bg-card); border-radius: var(--mm-radius-lg); box-shadow: var(--mm-shadow-1);
  scrollbar-width: thin;
}
.side-group-title {
  padding: 10px 14px 5px; font-size: 11px; font-weight: 700; color: var(--mm-text-3);
  letter-spacing: 0.06em;
}
.side-group-title:first-child { padding-top: 4px; }
.side-item {
  position: relative; display: flex; align-items: center; gap: 9px;
  padding: 9px 12px; border-radius: var(--mm-radius-md); color: var(--mm-text-secondary);
  font-size: 13px; font-weight: 500; transition: background-color var(--mm-transition), color var(--mm-transition);
}
.side-icon { font-size: 15px; flex-shrink: 0; }
.side-label { flex: 1; min-width: 0; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.side-item:hover { background: var(--mm-color-primary-softer); color: var(--mm-primary); }
.side-item.active { background: var(--mm-gradient-soft); color: var(--mm-primary); font-weight: 700; }
.side-item.active::before {
  content: ''; position: absolute; left: 0; top: 50%; transform: translateY(-50%);
  width: 3px; height: 18px; border-radius: var(--mm-radius-pill); background: var(--mm-gradient-primary);
}
.pending-badge {
  display: inline-flex; align-items: center; justify-content: center; min-width: 18px; height: 18px;
  padding: 0 5px; border-radius: 999px; background: #d93025; color: #fff;
  font-size: 11px; font-weight: 700; line-height: 1;
}
.content { flex: 1; padding: 24px 20px; min-width: 0; }

@media (max-width: 768px) {
  .console-header { height: 58px; padding: 0 14px; }
  .brand .mm-tag-brand { font-size: 17px; }
  .badge { display: none; }
  .right { gap: 2px; font-size: 13px; }
  .right .user { display: none; }
  .console-body { flex-direction: column; }
  .sidebar {
    position: sticky; top: 58px; z-index: 20; width: 100%; margin: 0;
    flex-direction: row; flex-wrap: nowrap; gap: 6px; padding: 8px 12px;
    overflow-x: auto; border-radius: 0; box-shadow: none;
    border-bottom: 1px solid var(--mm-border); scrollbar-width: none;
  }
  .sidebar::-webkit-scrollbar { display: none; }
  .side-group-title { display: none; }
  .side-item { flex-shrink: 0; padding: 8px 12px; border-radius: 999px; background: var(--mm-bg-subtle); font-size: 13px; white-space: nowrap; }
  .side-item.active { background: var(--mm-gradient-primary); color: var(--mm-text-inverse); }
  .side-item.active::before { display: none; }
  .pending-badge { position: static; margin-left: 2px; }
  .content { padding: 12px 12px 24px; }
}
</style>
