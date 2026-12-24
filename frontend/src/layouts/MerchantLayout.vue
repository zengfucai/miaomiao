<script setup>
import { computed, onMounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { useUserStore } from '../stores/user'

const store = useUserStore()
const router = useRouter()
const route = useRoute()

const canService = computed(() => store.isPlatformUser || store.roles.includes('MERCHANT') || (store.shops || []).some((shop) => {
  const perms = shop.permissions || []
  return perms.includes('shop:service:manage') || shop.role === 'SHOP_OWNER' || shop.isOwner
}))
onMounted(async () => {
  if (store.user && !(store.shops || []).length) await store.fetchShops()
})

async function handleLogout () {
  await ElMessageBox.confirm('确定要退出登录吗？', '提示', { type: 'warning' })
  await store.logout()
  router.push('/merchant/login')
}
</script>

<template>
  <div class="console">
    <header class="console-header">
      <div class="brand" @click="router.push('/')">
        <span>🐱</span>
        <span class="mm-tag-brand">喵喵购物</span>
        <span class="badge">商家工作台</span>
      </div>
      <div class="right">
        <el-button text @click="router.push('/')">返回商城</el-button>
        <span class="user">{{ store.user?.nickname || store.user?.username }}</span>
        <el-button text @click="handleLogout">退出</el-button>
      </div>
    </header>

    <div class="console-body">
      <aside class="sidebar">
        <router-link to="/merchant/shops" class="side-item" :class="{ active: route.path.startsWith('/merchant/shops') }">
          我的店铺
        </router-link>
        <router-link
          v-if="canService"
          to="/merchant/chat"
          class="side-item"
          :class="{ active: route.path.startsWith('/merchant/chat') }"
        >客服消息</router-link>
        <router-link to="/merchant/apply" class="side-item">入驻资料</router-link>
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
  background: rgba(255, 255, 255, 0.96);
  backdrop-filter: blur(10px);
  border-bottom: 1px solid var(--mm-border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 24px;
  box-shadow: 0 2px 12px rgba(31, 31, 31, 0.05);
}

.console-header::before {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  top: 0;
  height: 3px;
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
  box-shadow: 0 4px 10px rgba(var(--mm-color-primary-rgb), 0.25);
}

.brand .mm-tag-brand {
  background: var(--mm-gradient-primary);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.badge {
  font-size: 12px;
  font-weight: 600;
  background: var(--mm-gradient-primary);
  color: var(--mm-text-inverse);
  padding: 3px 10px;
  border-radius: var(--mm-radius-pill);
  box-shadow: 0 3px 8px rgba(var(--mm-color-primary-rgb), 0.2);
}

.right {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 14px;
}

.console-body {
  display: flex;
  max-width: 1280px;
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
  gap: 6px;
  align-self: flex-start;
  position: sticky;
  top: 84px;
  background: var(--mm-bg-card);
  border-radius: var(--mm-radius-lg);
  box-shadow: var(--mm-shadow-1);
}

.side-item {
  position: relative;
  padding: 11px 14px;
  border-radius: var(--mm-radius-md);
  color: var(--mm-text-secondary);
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

  .side-item.active::before {
    display: none;
  }

  .content {
    padding: 12px 12px calc(24px + env(safe-area-inset-bottom));
  }
}
</style>