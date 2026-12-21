<script setup>
import { computed, onMounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { useUserStore } from '../stores/user'

const store = useUserStore()
const router = useRouter()
const route = useRoute()

const navItems = computed(() => {
  const items = [{ label: '首页', path: '/' }]
  if (store.isLogin) {
    items.push({ label: '商家入驻', path: '/merchant/apply' })
    items.push({ label: '商家工作台', path: '/merchant/shops' })
  }
  if (store.isPlatformUser) {
    items.push({ label: '平台后台', path: '/admin' })
  }
  return items
})

async function handleLogout () {
  await ElMessageBox.confirm('确定要退出登录吗？', '提示', { type: 'warning' })
  await store.logout()
  router.push('/login')
}

onMounted(() => {
  store.fetchMe()
})
</script>

<template>
  <div class="mall-layout">
    <header class="mall-header">
      <div class="header-inner">
        <router-link to="/" class="mm-tag-brand">
          <span class="cat-logo">🐱</span>
          <span>喵喵购物</span>
        </router-link>

        <nav class="nav">
          <router-link
            v-for="item in navItems"
            :key="item.path"
            :to="item.path"
            class="nav-item"
            :class="{ active: route.path === item.path }"
          >
            {{ item.label }}
          </router-link>
        </nav>

        <div class="header-right">
          <template v-if="store.isLogin">
            <router-link to="/account" class="user-chip">
              <el-avatar :size="28" class="avatar">{{ (store.user?.nickname || store.user?.username || '喵').slice(0, 1) }}</el-avatar>
              <span class="username">{{ store.user?.nickname || store.user?.username }}</span>
            </router-link>
            <el-button text @click="handleLogout">退出</el-button>
          </template>
          <template v-else>
            <el-button text @click="router.push('/login')">登录</el-button>
            <el-button type="primary" round @click="router.push('/register')">免费注册</el-button>
          </template>
        </div>
      </div>
    </header>

    <main class="mall-main">
      <router-view />
    </main>

    <footer class="mall-footer">
      <div>🐱 喵喵购物 MiaoMiao Shopping · 多商家综合电商平台</div>
      <div class="mm-muted">当前阶段：账号与权限体系已上线，商品、交易、支付模块建设中</div>
    </footer>
  </div>
</template>

<style scoped>
.mall-layout {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
}

.mall-header {
  position: sticky;
  top: 0;
  z-index: 20;
  background: rgba(255, 255, 255, 0.96);
  backdrop-filter: blur(8px);
  border-bottom: 1px solid var(--mm-border);
}

.header-inner {
  max-width: 1200px;
  margin: 0 auto;
  padding: 0 16px;
  height: 64px;
  display: flex;
  align-items: center;
  gap: 28px;
}

.cat-logo {
  font-size: 24px;
}

.nav {
  display: flex;
  gap: 6px;
  flex: 1;
}

.nav-item {
  padding: 8px 14px;
  border-radius: 8px;
  color: var(--mm-text-secondary);
  font-size: 15px;
  transition: all 0.2s;
}

.nav-item:hover {
  color: var(--mm-primary);
  background: var(--mm-primary-soft);
}

.nav-item.active {
  color: var(--mm-primary);
  font-weight: 600;
  background: var(--mm-primary-soft);
}

.header-right {
  display: flex;
  align-items: center;
  gap: 10px;
}

.user-chip {
  display: flex;
  align-items: center;
  gap: 8px;
}

.avatar {
  background: var(--mm-primary);
  color: #fff;
  font-weight: 600;
}

.username {
  font-size: 14px;
}

.mall-main {
  flex: 1;
}

.mall-footer {
  text-align: center;
  padding: 28px 16px;
  border-top: 1px solid var(--mm-border);
  background: #fff;
  font-size: 13px;
  color: var(--mm-text-secondary);
}

@media (max-width: 768px) {
  .header-inner {
    gap: 10px;
  }

  .nav {
    overflow-x: auto;
    white-space: nowrap;
  }

  .nav-item {
    padding: 6px 10px;
    font-size: 14px;
  }

  .username {
    display: none;
  }
}
</style>