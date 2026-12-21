<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessageBox, ElNotification } from 'element-plus'
import { Grid, House, Search, ShoppingCart, User } from '@element-plus/icons-vue'
import { useUserStore } from '../stores/user'
import { useCartStore } from '../stores/cart'
import { operationApi, chatApi } from '../api'
import { onSocketMessage, socketState } from '../utils/chatSocket'

const store = useUserStore()
const cartStore = useCartStore()
const router = useRouter()
const route = useRoute()

const keyword = ref('')
const notifyUnread = ref(0)
const chatUnread = ref(0)
let offSocket = null
let unreadTimer = null

const navItems = computed(() => {
  const items = [
    { label: '首页', path: '/' },
    { label: '全部商品', path: '/products' }
  ]
  if (store.isLogin) {
    items.push({ label: '我的订单', path: '/orders' })
    items.push({ label: `消息${notifyUnread.value ? ' (' + notifyUnread.value + ')' : ''}`, path: '/notifications' })
    items.push({ label: `聊天${chatUnread.value ? ' (' + chatUnread.value + ')' : ''}`, path: '/chat' })
    items.push({ label: '优惠券', path: '/coupons' })
  }
  return items
})

const mobileTabs = computed(() => [
  { label: '首页', path: '/', icon: House },
  { label: '商品', path: '/products', icon: Grid },
  { label: '购物车', path: '/cart', icon: ShoppingCart },
  { label: '我的', path: store.isLogin ? '/account' : '/login', icon: User }
])

const showTabbar = computed(() => !['/chat', '/checkout'].includes(route.path))

function isMobileActive (tab) {
  if (tab.label === '首页') return route.path === '/'
  if (tab.label === '商品') return route.path === '/products' || route.path.startsWith('/products/')
  if (tab.label === '购物车') return route.path === '/cart'
  if (!store.isLogin) return route.path === '/login' || route.path === '/register'
  return ['/account', '/orders', '/notifications', '/chat', '/coupons', '/addresses', '/aftersales', '/merchant']
    .some((p) => route.path === p || route.path.startsWith(p + '/'))
}

const badgeCount = computed(() => {
  const n = Number(cartStore.count || 0)
  return n > 99 ? '99+' : n
})

function isActive (item) {
  if (item.path === '/') return route.path === '/'
  return route.path === item.path || route.path.startsWith(item.path + '/')
}

function handleSearch () {
  const kw = keyword.value.trim()
  router.push({ path: '/products', query: kw ? { keyword: kw } : {} })
}

async function handleLogout () {
  await ElMessageBox.confirm('确定要退出登录吗？', '提示', { type: 'warning' })
  await store.logout()
  cartStore.clearLocal()
  router.push('/login')
}

watch(
  () => route.query.keyword,
  (val) => {
    if (route.path === '/products') keyword.value = typeof val === 'string' ? val : ''
  },
  { immediate: true }
)

watch(
  () => store.isLogin,
  (val) => {
    if (val) {
      cartStore.refreshCount()
      refreshUnread()
    } else {
      cartStore.clearLocal()
      notifyUnread.value = 0
      chatUnread.value = 0
    }
  }
)

async function refreshUnread () {
  if (!store.isLogin) return
  try {
    const [n, c] = await Promise.all([operationApi.unreadCount(), chatApi.unreadCount()])
    notifyUnread.value = Number(n?.count || 0)
    chatUnread.value = Number(c?.count || 0)
  } catch (e) { /* 忽略未读数刷新失败 */ }
}

function handleSocketMessage (payload) {
  if (!payload) return
  if (payload.type === 'NOTIFICATION') {
    refreshUnread()
    const d = payload.data || {}
    ElNotification({
      title: d.title || '新消息',
      message: d.content || '',
      type: 'info',
      duration: 4500,
      onClick: () => router.push('/notifications')
    })
  } else if (payload.type === 'CHAT' || payload.type === 'ACK' || payload.type === 'CONNECTED') {
    refreshUnread()
  }
}

onMounted(async () => {
  await store.fetchMe()
  if (store.isLogin) {
    cartStore.refreshCount()
    refreshUnread()
  }
  offSocket = onSocketMessage(handleSocketMessage)
  // WebSocket 断开时通过轮询兜底刷新未读角标
  unreadTimer = setInterval(() => {
    if (store.isLogin && socketState.value !== 'connected') refreshUnread()
  }, 10000)
})

onUnmounted(() => {
  if (offSocket) offSocket()
  if (unreadTimer) { clearInterval(unreadTimer); unreadTimer = null }
})
</script>

<template>
  <div class="mall-layout">
    <header class="mall-header">
      <div class="header-inner">
        <router-link to="/" class="brand mm-tag-brand">
          <span class="cat-logo">🐱</span>
          <span class="brand-text">喵喵购物</span>
        </router-link>

        <div class="search-box">
          <el-input
            v-model="keyword"
            placeholder="搜索商品 / 品牌 / 店铺好物"
            clearable
            @keyup.enter="handleSearch"
          >
            <template #prefix>
              <el-icon><Search /></el-icon>
            </template>
            <template #append>
              <el-button @click="handleSearch">搜索</el-button>
            </template>
          </el-input>
        </div>

        <nav class="nav">
          <router-link
            v-for="item in navItems"
            :key="item.path"
            :to="item.path"
            class="nav-item"
            :class="{ active: isActive(item) }"
          >
            {{ item.label }}
          </router-link>
        </nav>

        <div class="header-right">
          <router-link to="/cart" class="cart-link" :class="{ active: route.path === '/cart' }" title="购物车">
            <el-badge :value="badgeCount" :hidden="!cartStore.count" :max="99">
              <el-icon :size="22"><ShoppingCart /></el-icon>
            </el-badge>
            <span class="cart-text">购物车</span>
          </router-link>
          <template v-if="store.isLogin">
            <router-link to="/account" class="user-chip">
              <el-avatar :size="28" class="avatar">{{ (store.user?.nickname || store.user?.username || '喵').slice(0, 1) }}</el-avatar>
              <span class="username">{{ store.user?.nickname || store.user?.username }}</span>
            </router-link>
            <el-button text class="logout-btn" @click="handleLogout">退出</el-button>
          </template>
          <template v-else>
            <el-button text @click="router.push('/login')">登录</el-button>
            <el-button type="primary" round class="register-btn" @click="router.push('/register')">免费注册</el-button>
          </template>
        </div>
      </div>
    </header>

    <main class="mall-main">
      <router-view />
    </main>

    <footer class="mall-footer">
      <div class="footer-brand">🐱 喵喵购物 MiaoMiao Shopping · 多商家综合电商平台</div>
      <div class="footer-sub">平台自营 + 第三方商家 · 实体商品与虚拟商品统一购物车</div>
      <div class="footer-links">
        <router-link v-if="!store.isMerchant && !store.isPlatformUser" to="/merchant/apply">商家入驻</router-link>
        <router-link v-if="store.isMerchant" to="/merchant/shops">进入商家工作台</router-link>
        <router-link v-if="store.isPlatformUser" to="/admin">进入平台后台</router-link>
      </div>
    </footer>

    <nav v-if="showTabbar" class="mobile-tabbar" aria-label="移动端主导航">
      <router-link
        v-for="tab in mobileTabs"
        :key="tab.label"
        :to="tab.path"
        class="mt-item"
        :class="{ active: isMobileActive(tab) }"
      >
        <el-icon><component :is="tab.icon" /></el-icon>
        <span>{{ tab.label }}</span>
        <span v-if="tab.path === '/cart' && cartStore.count" class="mt-badge">{{ badgeCount }}</span>
      </router-link>
    </nav>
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
  background: rgba(255, 255, 255, 0.94);
  backdrop-filter: blur(12px);
  border-bottom: 1px solid rgba(233, 236, 241, 0.9);
  box-shadow: 0 2px 12px rgba(16, 24, 40, 0.03);
}

.header-inner {
  max-width: 1240px;
  margin: 0 auto;
  padding: 0 16px;
  height: 68px;
  display: flex;
  align-items: center;
  gap: 18px;
}

.brand {
  flex-shrink: 0;
}

.cat-logo {
  width: 36px;
  height: 36px;
  border-radius: 12px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 22px;
  background: linear-gradient(135deg, #fff4ed, #ffe2d3);
  box-shadow: inset 0 0 0 1px rgba(255, 107, 53, 0.08);
}

.search-box {
  flex: 1;
  max-width: 340px;
}

.search-box :deep(.el-input__wrapper) {
  border-radius: 999px 0 0 999px;
  padding-left: 14px;
}

.search-box :deep(.el-input-group__append) {
  border-radius: 0 999px 999px 0;
  overflow: hidden;
  background: var(--mm-primary);
  color: #fff;
  box-shadow: -1px 0 0 0 var(--mm-primary);
}

.search-box :deep(.el-input-group__append .el-button) {
  color: #fff;
  font-weight: 600;
}

.nav {
  display: flex;
  gap: 2px;
  margin-left: auto;
}

.nav-item {
  padding: 8px 12px;
  border-radius: 8px;
  color: var(--mm-text-secondary);
  font-size: 14px;
  white-space: nowrap;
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
  flex-shrink: 0;
}

.cart-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 10px;
  border-radius: 999px;
  color: var(--mm-text);
  transition: all 0.2s;
}

.cart-link:hover,
.cart-link.active {
  color: var(--mm-primary);
  background: var(--mm-primary-soft);
}

.cart-text {
  font-size: 14px;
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
  max-width: 90px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.mall-main {
  flex: 1;
}

.mall-footer {
  text-align: center;
  padding: 26px 16px;
  border-top: 1px solid var(--mm-border);
  background: #fff;
  font-size: 13px;
  color: var(--mm-text-secondary);
}

.footer-brand {
  font-weight: 600;
  color: var(--mm-text);
  margin-bottom: 6px;
}

.footer-links {
  display: flex;
  justify-content: center;
  gap: 16px;
  margin-top: 10px;
  font-size: 12px;
}

.footer-links a {
  color: var(--mm-text-secondary);
  text-decoration: none;
}

.footer-links a:hover {
  color: var(--mm-primary);
}

.mobile-tabbar {
  display: none;
}

@media (max-width: 1024px) {
  .brand-text {
    display: none;
  }

  .search-box {
    max-width: none;
  }

  .cart-text {
    display: none;
  }
}

@media (max-width: 768px) {
  .mall-header {
    position: static;
  }

  .header-inner {
    height: auto;
    padding: 10px 12px;
    flex-wrap: wrap;
    gap: 8px 10px;
  }

  .brand {
    order: 1;
  }

  .brand-text {
    display: inline;
    font-size: 17px;
  }

  .cat-logo {
    width: 32px;
    height: 32px;
    border-radius: 10px;
    font-size: 20px;
  }

  .header-right {
    order: 2;
    margin-left: auto;
    gap: 4px;
  }

  .cart-link {
    padding: 5px 7px;
  }

  .search-box {
    order: 3;
    flex: 0 0 100%;
    max-width: none;
  }

  .search-box :deep(.el-input__wrapper) {
    height: 40px;
  }

  .search-box :deep(.el-input-group__append .el-button) {
    min-height: 38px;
    padding: 0 14px;
    border-radius: 0;
    box-shadow: none;
  }

  .nav {
    order: 4;
    flex: 0 0 100%;
    margin: 0 -12px;
    padding: 0 12px 2px;
    gap: 6px;
    overflow-x: auto;
    white-space: nowrap;
    scrollbar-width: none;
    -webkit-overflow-scrolling: touch;
  }

  .nav::-webkit-scrollbar {
    display: none;
  }

  .nav-item {
    padding: 7px 12px;
    border-radius: 999px;
    background: #f6f7f9;
    font-size: 13px;
  }

  .nav-item.active {
    background: var(--mm-primary-soft);
  }

  .username,
  .logout-btn {
    display: none;
  }

  .register-btn {
    min-height: 32px !important;
    padding: 0 12px !important;
    font-size: 13px;
    box-shadow: none !important;
  }

  .mall-footer {
    padding: 22px 16px calc(84px + env(safe-area-inset-bottom));
    font-size: 12px;
  }

  .mobile-tabbar {
    position: fixed;
    left: 0;
    right: 0;
    bottom: 0;
    z-index: 40;
    display: flex;
    gap: 4px;
    padding: 6px 8px calc(6px + env(safe-area-inset-bottom));
    background: rgba(255, 255, 255, 0.96);
    backdrop-filter: blur(14px);
    border-top: 1px solid var(--mm-border);
    box-shadow: 0 -6px 22px rgba(16, 24, 40, 0.07);
  }

  .mt-item {
    position: relative;
    flex: 1;
    height: 48px;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 2px;
    border-radius: 12px;
    color: #8a9099;
    font-size: 11px;
    font-weight: 500;
    transition: color 0.18s ease, background-color 0.18s ease;
  }

  .mt-item .el-icon {
    font-size: 21px;
  }

  .mt-item.active {
    color: var(--mm-primary);
    background: var(--mm-primary-soft);
    font-weight: 700;
  }

  .mt-badge {
    position: absolute;
    top: 3px;
    left: calc(50% + 6px);
    min-width: 16px;
    height: 16px;
    padding: 0 4px;
    border-radius: 999px;
    background: var(--mm-primary);
    color: #fff;
    font-size: 10px;
    font-weight: 600;
    line-height: 16px;
    text-align: center;
  }
}
</style>