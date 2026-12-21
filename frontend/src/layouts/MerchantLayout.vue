<script setup>
import { useRouter, useRoute } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { useUserStore } from '../stores/user'

const store = useUserStore()
const router = useRouter()
const route = useRoute()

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
  height: 60px;
  background: rgba(255, 255, 255, 0.95);
  backdrop-filter: blur(10px);
  border-bottom: 1px solid var(--mm-border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 20px;
  box-shadow: 0 2px 12px rgba(16, 24, 40, 0.03);
}

.brand {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
}

.badge {
  font-size: 12px;
  background: var(--mm-primary-soft);
  color: var(--mm-primary);
  padding: 2px 8px;
  border-radius: 10px;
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