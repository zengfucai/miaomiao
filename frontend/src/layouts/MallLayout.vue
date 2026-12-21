<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessageBox, ElNotification } from 'element-plus'
import { ShoppingCart } from '@element-plus/icons-vue'
import { useUserStore } from '../stores/user'
import { useCartStore } from '../stores/cart'
import { operationApi, chatApi } from '../api'
import { onSocketMessage, socketState } from '../utils/chatSocket'
import MmSearchBar from '../components/ui/MmSearchBar.vue'
import { useBreakpoint } from '../composables/useBreakpoint'

const store = useUserStore()
const cartStore = useCartStore()
const router = useRouter()
const route = useRoute()
const { isMobile } = useBreakpoint()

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

const showTabbar = computed(() => !['/chat', '/checkout'].includes(route.path))

const tabPaths = computed(() => ['/', '/products', '/cart', store.isLogin ? '/account' : '/login'])

const tabIndex = computed(() => {
  const p = route.path
  if (p === '/') return 0
  if (p === '/products' || p.startsWith('/products/')) return 1
  if (p === '/cart') return 2
  return 3
})

function onTabChange (index) {
  router.push(tabPaths.value[index] || '/')
}

const badgeCount = computed(() => {
  const n = Number(cartStore.count || 0)
  return n > 99 ? 99 : n
})

const avatarText = computed(() => (store.user?.nickname || store.user?.username || '喵').slice(0, 1))

function isActive (item) {
  if (item.path === '/') return route.path === '/'
  return route.path === item.path || route.path.startsWith(item.path + '/')
}

function handleSearch (kw) {
  keyword.value = kw
  router.push({ path: '/products', query: kw ? { keyword: kw } : {} })
}

async function handleLogout () {
  try {
    await ElMessageBox.confirm('确定要退出登录吗？', '提示', { type: 'warning' })
  } catch (e) {
    return
  }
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
  () => route.path,
  () => {
    if (route.path !== '/products') keyword.value = ''
  }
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
    <!-- ============ PC 端头部（≥768px）：顶部导航 + 搜索 ============ -->
    <header v-if="!isMobile" class="mall-header">
      <div class="header-inner">
        <router-link to="/" class="brand">
          <span class="brand-logo" aria-hidden="true">🐱</span>
          <span class="brand-text">喵喵购物</span>
        </router-link>

        <div class="search-box">
          <MmSearchBar
            :model-value="keyword"
            placeholder="搜索商品 / 品牌 / 店铺好物"
            to="/products"
            @update:model-value="keyword = $event"
          />
        </div>

        <nav class="nav" aria-label="主导航">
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
              <el-icon :size="20"><ShoppingCart /></el-icon>
            </el-badge>
            <span class="cart-text">购物车</span>
          </router-link>

          <template v-if="store.isLogin">
            <router-link to="/account" class="user-chip">
              <span class="avatar">{{ avatarText }}</span>
              <span class="username">{{ store.user?.nickname || store.user?.username }}</span>
            </router-link>
            <button type="button" class="logout-btn" @click="handleLogout">退出</button>
          </template>
          <template v-else>
            <router-link to="/login" class="login-link">登录</router-link>
            <router-link to="/register" class="register-link">免费注册</router-link>
          </template>
        </div>
      </div>
    </header>

    <!-- ============ 手机端头部（<768px）：简版 + Vant 搜索栏 ============ -->
    <header v-else class="mobile-header">
      <div class="mh-row">
        <router-link to="/" class="brand">
          <span class="brand-logo" aria-hidden="true">🐱</span>
          <span class="brand-text">喵喵购物</span>
        </router-link>
        <div class="mh-right">
          <router-link
            v-if="store.isLogin"
            to="/notifications"
            class="mh-icon-btn"
            aria-label="消息通知"
          >
            <van-icon name="bell" size="22" />
            <span v-if="notifyUnread" class="mh-dot"></span>
          </router-link>
          <router-link v-if="store.isLogin" to="/account" class="mh-avatar" aria-label="我的">
            {{ avatarText }}
          </router-link>
          <router-link v-else to="/login" class="mh-login">登录</router-link>
        </div>
      </div>
      <MmSearchBar
        :model-value="keyword"
        placeholder="搜索你想要的好物"
        to="/products"
        @update:model-value="keyword = $event"
      />
    </header>

    <main class="mall-main">
      <router-view />
    </main>

    <!-- PC 端页脚 -->
    <footer v-if="!isMobile" class="mall-footer">
      <div class="footer-brand">🐱 喵喵购物 MiaoMiao Shopping · 多商家综合电商平台</div>
      <div class="footer-sub">平台自营 + 第三方商家 · 实体商品与虚拟商品统一购物车</div>
      <div class="footer-links">
        <router-link v-if="!store.isMerchant && !store.isPlatformUser" to="/merchant/apply">商家入驻</router-link>
        <router-link v-if="store.isMerchant" to="/merchant/shops">进入商家工作台</router-link>
        <router-link v-if="store.isPlatformUser" to="/admin">进入平台后台</router-link>
      </div>
    </footer>

    <!-- 手机端底部 Tab 栏（Vant） -->
    <van-tabbar
      v-if="isMobile && showTabbar"
      :active="tabIndex"
      class="mobile-tabbar"
      safe-area-inset-bottom
      @change="onTabChange"
    >
      <van-tabbar-item icon="wap-home-o">首页</van-tabbar-item>
      <van-tabbar-item icon="apps-o">商品</van-tabbar-item>
      <van-tabbar-item icon="shopping-cart-o" :badge="cartStore.count ? badgeCount : ''">购物车</van-tabbar-item>
      <van-tabbar-item icon="user-o">我的</van-tabbar-item>
    </van-tabbar>
  </div>
</template>

<style scoped>
.mall-layout {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background: var(--mm-bg-page);
}

/* ---------------- PC 头部 ---------------- */
.mall-header {
  position: sticky;
  top: 0;
  z-index: var(--mm-z-header);
  background: var(--mm-bg-card);
  border-bottom: 1px solid var(--mm-border);
}

.header-inner {
  max-width: var(--mm-page-max);
  margin: 0 auto;
  padding: 0 var(--mm-space-4);
  height: var(--mm-header-h);
  display: flex;
  align-items: center;
  gap: var(--mm-space-5);
}

.brand {
  display: inline-flex;
  align-items: center;
  gap: var(--mm-space-2);
  flex-shrink: 0;
}

.brand-logo {
  width: 36px;
  height: 36px;
  border-radius: var(--mm-radius-md);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 22px;
  background: var(--mm-color-primary-soft);
}

.brand-text {
  font-size: var(--mm-font-lg);
  font-weight: 800;
  color: var(--mm-color-primary);
  letter-spacing: 0.2px;
  white-space: nowrap;
}

.search-box {
  flex: 0 1 420px;
  min-width: 240px;
}

.nav {
  display: flex;
  align-items: center;
  gap: var(--mm-space-1);
  margin-left: auto;
}

.nav-item {
  padding: var(--mm-space-2) var(--mm-space-3);
  border-radius: var(--mm-radius-sm);
  color: var(--mm-text-2);
  font-size: var(--mm-font-sm);
  white-space: nowrap;
  transition: color var(--mm-transition), background-color var(--mm-transition);
}

.nav-item:hover {
  color: var(--mm-color-primary);
  background: var(--mm-color-primary-soft);
}

.nav-item.active {
  color: var(--mm-color-primary);
  font-weight: 600;
  background: var(--mm-color-primary-soft);
}

.header-right {
  display: flex;
  align-items: center;
  gap: var(--mm-space-3);
  flex-shrink: 0;
}

.cart-link {
  display: inline-flex;
  align-items: center;
  gap: var(--mm-space-1);
  padding: var(--mm-space-2) var(--mm-space-3);
  border-radius: var(--mm-radius-sm);
  color: var(--mm-text-1);
  transition: color var(--mm-transition), background-color var(--mm-transition);
}

.cart-link:hover,
.cart-link.active {
  color: var(--mm-color-primary);
  background: var(--mm-color-primary-soft);
}

.cart-text {
  font-size: var(--mm-font-sm);
}

.user-chip {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
}

.avatar {
  width: 32px;
  height: 32px;
  border-radius: var(--mm-radius-circle);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: var(--mm-color-primary);
  color: var(--mm-text-inverse);
  font-size: var(--mm-font-sm);
  font-weight: 600;
}

.username {
  font-size: var(--mm-font-sm);
  color: var(--mm-text-1);
  max-width: 96px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.logout-btn {
  border: none;
  background: transparent;
  color: var(--mm-text-3);
  font-size: var(--mm-font-sm);
  cursor: pointer;
  padding: var(--mm-space-1) var(--mm-space-2);
  border-radius: var(--mm-radius-sm);
}

.logout-btn:hover {
  color: var(--mm-color-primary);
  background: var(--mm-color-primary-soft);
}

.login-link {
  font-size: var(--mm-font-sm);
  color: var(--mm-text-1);
  padding: var(--mm-space-2) var(--mm-space-2);
}

.login-link:hover {
  color: var(--mm-color-primary);
}

.register-link {
  font-size: var(--mm-font-sm);
  font-weight: 600;
  color: var(--mm-text-inverse);
  background: var(--mm-color-primary);
  padding: var(--mm-space-2) var(--mm-space-4);
  border-radius: var(--mm-radius-pill);
  transition: background-color var(--mm-transition);
}

.register-link:hover {
  background: var(--mm-color-primary-hover);
}

.mall-main {
  flex: 1;
}

/* ---------------- PC 页脚 ---------------- */
.mall-footer {
  text-align: center;
  padding: var(--mm-space-5) var(--mm-space-4);
  border-top: 1px solid var(--mm-border);
  background: var(--mm-bg-card);
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
}

.footer-brand {
  font-weight: 600;
  font-size: var(--mm-font-sm);
  color: var(--mm-text-2);
  margin-bottom: var(--mm-space-1);
}

.footer-links {
  display: flex;
  justify-content: center;
  gap: var(--mm-space-4);
  margin-top: var(--mm-space-2);
}

.footer-links a:hover {
  color: var(--mm-color-primary);
}

/* ---------------- 手机端头部 ---------------- */
.mobile-header {
  position: sticky;
  top: 0;
  z-index: var(--mm-z-header);
  background: var(--mm-bg-card);
  border-bottom: 1px solid var(--mm-border);
}

.mh-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--mm-space-2) var(--mm-space-3) 0;
  height: 44px;
}

.mobile-header .brand-logo {
  width: 30px;
  height: 30px;
  font-size: 18px;
  border-radius: var(--mm-radius-sm);
}

.mobile-header .brand-text {
  font-size: var(--mm-font-md);
}

.mh-right {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
}

.mh-icon-btn {
  position: relative;
  width: 40px;
  height: 40px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--mm-text-1);
  border-radius: var(--mm-radius-circle);
}

.mh-dot {
  position: absolute;
  top: 8px;
  right: 8px;
  width: 8px;
  height: 8px;
  border-radius: var(--mm-radius-circle);
  background: var(--mm-color-accent);
  border: 1px solid var(--mm-bg-card);
}

.mh-avatar {
  width: 32px;
  height: 32px;
  border-radius: var(--mm-radius-circle);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: var(--mm-color-primary);
  color: var(--mm-text-inverse);
  font-size: var(--mm-font-sm);
  font-weight: 600;
}

.mh-login {
  font-size: var(--mm-font-sm);
  font-weight: 600;
  color: var(--mm-color-primary);
  padding: var(--mm-space-2);
  min-height: 44px;
  display: inline-flex;
  align-items: center;
}

/* ---------------- 手机端底部 Tab ---------------- */
.mobile-tabbar {
  z-index: var(--mm-z-tabbar);
}
</style>