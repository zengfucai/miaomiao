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
  router.push('/login')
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
  height: 60px;
  background: #fff;
  border-bottom: 1px solid var(--mm-border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 20px;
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
  .console-body {
    flex-direction: column;
  }

  .sidebar {
    width: 100%;
    flex-direction: row;
    padding: 10px 12px;
  }

  .content {
    padding: 12px;
  }
}
</style>