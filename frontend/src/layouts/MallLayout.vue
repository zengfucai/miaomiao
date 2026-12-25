<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessageBox } from 'element-plus/es/components/message-box/index'
import { ElNotification } from 'element-plus/es/components/notification/index'
import { ShoppingCart } from '@element-plus/icons-vue'
import { useUserStore } from '../stores/user'
import { useCartStore } from '../stores/cart'
import { operationApi, chatApi, mallApi } from '../api'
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
const hotSearch = ref([])
let offSocket = null
let unreadTimer = null
let badgesHandler = null
const couponEnabled = ref(true)
const showBackTop = ref(false)
function onScroll () { showBackTop.value = window.scrollY > 420 }
function backToTop () { window.scrollTo({ top: 0, behavior: 'smooth' }) }

const navItems = computed(() => {
  const items = [
    { label: '首页', path: '/' },
    { label: '全部商品', path: '/products' },
    { label: '热销好物', path: '/products', query: { sort: 'sales' }, matchQuery: ['sales'] },
    { label: '新品尝鲜', path: '/products', query: { sort: 'new' }, matchQuery: ['new'] }
  ]
  if (store.isLogin) {
    items.push({ label: '我的订单', path: '/orders' })
    items.push({ label: `消息${notifyUnread.value ? ' (' + notifyUnread.value + ')' : ''}`, path: '/notifications' })
    items.push({ label: `聊天${chatUnread.value ? ' (' + chatUnread.value + ')' : ''}`, path: '/chat' })
    if (couponEnabled.value) items.push({ label: '优惠券', path: '/coupons' })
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
  if (item.matchQuery) {
    return route.path === '/products' && item.matchQuery.includes(String(route.query.sort || ''))
  }
  if (item.path === '/products') {
    return route.path === '/products' && !route.query.sort
  }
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
    if (store.isLogin) {
      cartStore.refreshCount()
      refreshUnread()
    }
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
  window.addEventListener('scroll', onScroll, { passive: true })
  onScroll()
  mallApi.home().then((h) => { hotSearch.value = h?.hotKeywords || [] }).catch(() => {})
  try {
    const coupons = await operationApi.availableCoupons()
    couponEnabled.value = Array.isArray(coupons) && coupons.length > 0
  } catch (e) { couponEnabled.value = false }
  badgesHandler = () => { if (store.isLogin) { cartStore.refreshCount(); refreshUnread() } }
  window.addEventListener('mm:badges-refresh', badgesHandler)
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
  window.removeEventListener('scroll', onScroll)
  if (badgesHandler) window.removeEventListener('mm:badges-refresh', badgesHandler)
  if (offSocket) offSocket()
  if (unreadTimer) { clearInterval(unreadTimer); unreadTimer = null }
})
</script>

<template>
  <div class="mall-layout">
    <!-- ============ PC 端：顶部工具栏 + 搜索头部 + 导航栏（≥768px） ============ -->
    <template v-if="!isMobile">
      <div class="pc-topbar">
        <div class="topbar-inner">
          <span class="topbar-welcome">🐱 欢迎来到喵喵购物</span>
          <div class="topbar-links">
            <template v-if="store.isLogin">
              <router-link to="/account">我的喵喵</router-link>
              <router-link to="/orders">我的订单</router-link>
              <router-link to="/wallet">喵币钱包</router-link>
              <router-link to="/notifications">
                消息<span v-if="notifyUnread" class="topbar-dot">{{ notifyUnread > 99 ? '99+' : notifyUnread }}</span>
              </router-link>
              <button type="button" class="topbar-logout" @click="handleLogout">退出</button>
            </template>
            <template v-else>
              <router-link to="/login">请登录</router-link>
              <router-link to="/register" class="topbar-register">免费注册</router-link>
            </template>
            <span class="topbar-divider" aria-hidden="true"></span>
            <router-link v-if="!store.isMerchant && !store.isPlatformUser" to="/merchant/apply">商家入驻</router-link>
            <router-link v-if="store.isMerchant" to="/merchant/shops">商家工作台</router-link>
            <a v-if="store.isPlatformUser" href="/admin" class="plain-portal-link">平台后台</a>
          </div>
        </div>
      </div>

      <header class="mall-header">
        <div class="header-inner">
          <router-link to="/" class="brand">
            <span class="brand-logo" aria-hidden="true">🐱</span>
            <span class="brand-text">喵喵购物</span>
          </router-link>

          <div class="search-wrap">
            <div class="search-box">
              <MmSearchBar
                :model-value="keyword"
                placeholder="搜索商品 / 品牌 / 店铺好物"
                to="/products"
                @update:model-value="keyword = $event"
              />
            </div>
            <div class="search-hot">
              <span class="hot-label">热搜：</span>
              <button
                v-for="w in hotSearch"
                :key="w"
                type="button"
                class="hot-word"
                @click="handleSearch(w)"
              >{{ w }}</button>
            </div>
          </div>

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
            </template>
            <template v-else>
              <router-link to="/login" class="login-link">登录</router-link>
              <router-link to="/register" class="register-link">免费注册</router-link>
            </template>
          </div>
        </div>

        <nav class="nav-bar" aria-label="主导航">
          <div class="nav-inner">
            <router-link
              v-for="item in navItems"
              :key="item.label"
              :to="{ path: item.path, query: item.query }"
              class="nav-item"
              :class="{ active: isActive(item) }"
            >
              {{ item.label }}
            </router-link>
          </div>
        </nav>
      </header>
    </template>

    <!-- ============ 手机端头部（<768px）：橙色渐变 + 白色胶囊搜索 ============ -->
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
        <router-link to="/agreement">用户协议</router-link>
        <router-link to="/privacy">隐私政策</router-link>
        <router-link to="/help">帮助中心</router-link>
        <router-link to="/about">关于我们</router-link>
        <router-link v-if="!store.isMerchant && !store.isPlatformUser" to="/merchant/apply">商家入驻</router-link>
        <router-link v-if="store.isMerchant" to="/merchant/shops">进入商家工作台</router-link>
        <a v-if="store.isPlatformUser" href="/admin" class="plain-portal-link">进入平台后台</a>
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

/* ---------------- PC 顶部工具栏 ---------------- */
.pc-topbar {
  background: #f5f5f5;
  border-bottom: 1px solid var(--mm-border);
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
}

.topbar-inner {
  max-width: var(--mm-page-max);
  margin: 0 auto;
  padding: 0 var(--mm-space-4);
  height: 34px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--mm-space-4);
}

.topbar-welcome {
  color: var(--mm-text-3);
  white-space: nowrap;
}

.topbar-links {
  display: flex;
  align-items: center;
  gap: var(--mm-space-4);
  white-space: nowrap;
}

.topbar-links a,
.topbar-logout {
  color: var(--mm-text-2);
  border: none;
  background: transparent;
  padding: 0;
  font-size: var(--mm-font-xs);
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 3px;
  transition: color var(--mm-transition);
}

.topbar-links a:hover,
.topbar-logout:hover {
  color: var(--mm-color-primary);
}

.topbar-register {
  color: var(--mm-color-primary) !important;
  font-weight: 600;
}

.topbar-divider {
  width: 1px;
  height: 12px;
  background: var(--mm-border-strong);
}

.topbar-dot {
  min-width: 15px;
  height: 15px;
  padding: 0 4px;
  border-radius: var(--mm-radius-pill);
  background: var(--mm-color-accent);
  color: var(--mm-text-inverse);
  font-size: 10px;
  line-height: 15px;
  text-align: center;
  font-weight: 600;
}

/* ---------------- PC 头部 ---------------- */
.mall-header {
  position: sticky;
  top: 0;
  z-index: var(--mm-z-header);
  background: var(--mm-bg-card);
  border-bottom: 1px solid var(--mm-border);
  box-shadow: 0 2px 10px rgba(31, 31, 31, 0.04);
}

.header-inner {
  max-width: var(--mm-page-max);
  margin: 0 auto;
  padding: var(--mm-space-3) var(--mm-space-4) var(--mm-space-2);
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
  width: 40px;
  height: 40px;
  border-radius: var(--mm-radius-md);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 23px;
  background: var(--mm-gradient-primary);
  box-shadow: 0 4px 10px rgba(var(--mm-color-primary-rgb), 0.25);
}

.brand-text {
  font-size: 22px;
  font-weight: 800;
  background: var(--mm-gradient-primary);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
  letter-spacing: 0.5px;
  white-space: nowrap;
}

.search-wrap {
  flex: 1 1 auto;
  max-width: 560px;
  min-width: 260px;
  position: relative;
  z-index: 90;
}

.search-box {
  width: 100%;
}

.search-hot {
  display: flex;
  align-items: center;
  gap: var(--mm-space-3);
  margin-top: 5px;
  padding-left: var(--mm-space-4);
  font-size: var(--mm-font-xs);
  color: var(--mm-text-3);
  overflow: hidden;
  white-space: nowrap;
}

.hot-label {
  flex-shrink: 0;
}

.hot-word {
  border: none;
  background: transparent;
  padding: 0;
  font-size: var(--mm-font-xs);
  color: var(--mm-text-2);
  cursor: pointer;
  transition: color var(--mm-transition);
}

.hot-word:hover {
  color: var(--mm-color-primary);
}

.header-right {
  display: flex;
  align-items: center;
  gap: var(--mm-space-3);
  flex-shrink: 0;
  margin-left: auto;
}

.cart-link {
  display: inline-flex;
  align-items: center;
  gap: var(--mm-space-2);
  height: 38px;
  padding: 0 var(--mm-space-4);
  border-radius: var(--mm-radius-pill);
  border: 1px solid var(--mm-primary-7);
  background: var(--mm-color-primary-softer);
  color: var(--mm-color-primary);
  font-weight: 600;
  transition: background-color var(--mm-transition), border-color var(--mm-transition), color var(--mm-transition);
}

.cart-link:hover,
.cart-link.active {
  color: var(--mm-text-inverse);
  background: var(--mm-gradient-primary);
  border-color: transparent;
}

.cart-text {
  font-size: var(--mm-font-sm);
}

.user-chip {
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  padding: var(--mm-space-1) var(--mm-space-2) var(--mm-space-1) var(--mm-space-1);
  border-radius: var(--mm-radius-pill);
  transition: background-color var(--mm-transition);
}

.user-chip:hover {
  background: var(--mm-color-primary-softer);
}

.avatar {
  width: 32px;
  height: 32px;
  border-radius: var(--mm-radius-circle);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: var(--mm-gradient-primary);
  color: var(--mm-text-inverse);
  font-size: var(--mm-font-sm);
  font-weight: 600;
}

.username { max-width: none !important; overflow: visible !important; text-overflow: clip !important; white-space: nowrap;
  font-size: var(--mm-font-sm);
  color: var(--mm-text-1);
  max-width: 96px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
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
  background: var(--mm-gradient-primary);
  padding: var(--mm-space-2) var(--mm-space-4);
  border-radius: var(--mm-radius-pill);
  transition: opacity var(--mm-transition), box-shadow var(--mm-transition);
  box-shadow: 0 4px 12px rgba(var(--mm-color-primary-rgb), 0.24);
}

.register-link:hover {
  opacity: 0.92;
  box-shadow: 0 6px 16px rgba(var(--mm-color-primary-rgb), 0.32);
}

/* ---------------- PC 导航条 ---------------- */
.nav-bar {
  position: relative;
  z-index: 1;
  border-top: 1px solid var(--mm-border);
  background: var(--mm-bg-card);
}

.nav-inner {
  max-width: var(--mm-page-max);
  margin: 0 auto;
  padding: 0 var(--mm-space-4);
  display: flex;
  align-items: center;
  gap: var(--mm-space-2);
  height: 44px;
}

.nav-item {
  position: relative;
  display: inline-flex;
  align-items: center;
  height: 100%;
  padding: 0 var(--mm-space-4);
  color: var(--mm-text-1);
  font-size: var(--mm-font-sm);
  font-weight: 500;
  white-space: nowrap;
  transition: color var(--mm-transition);
}

.nav-item:hover,
.nav-item.active {
  color: var(--mm-color-primary);
}

.nav-item.active {
  font-weight: 700;
}

.nav-item.active::after {
  content: '';
  position: absolute;
  left: 50%;
  bottom: 0;
  transform: translateX(-50%);
  width: 28px;
  height: 3px;
  border-radius: var(--mm-radius-pill);
  background: var(--mm-gradient-primary);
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
  background: var(--mm-gradient-primary);
  padding-bottom: var(--mm-space-2);
  box-shadow: 0 4px 14px rgba(var(--mm-color-primary-rgb), 0.22);
}

.mh-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--mm-space-3) var(--mm-space-3) 0;
  height: 48px;
}

.mobile-header .brand {
  gap: var(--mm-space-2);
}

.mobile-header .brand-logo {
  width: 30px;
  height: 30px;
  font-size: 18px;
  border-radius: var(--mm-radius-sm);
  background: rgba(255, 255, 255, 0.22);
  box-shadow: none;
}

.mobile-header .brand-text {
  font-size: var(--mm-font-lg);
  font-weight: 800;
  color: var(--mm-text-inverse);
  background: none;
  -webkit-text-fill-color: currentColor;
  letter-spacing: 0.5px;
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
  color: var(--mm-text-inverse);
  border-radius: var(--mm-radius-circle);
}

.mh-dot {
  position: absolute;
  top: 8px;
  right: 8px;
  width: 8px;
  height: 8px;
  border-radius: var(--mm-radius-circle);
  background: var(--mm-color-gold);
  border: 1px solid var(--mm-bg-card);
}

.mh-avatar {
  width: 32px;
  height: 32px;
  border-radius: var(--mm-radius-circle);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: var(--mm-bg-card);
  color: var(--mm-color-primary);
  font-size: var(--mm-font-sm);
  font-weight: 700;
}

.mh-login {
  font-size: var(--mm-font-sm);
  font-weight: 600;
  color: var(--mm-text-inverse);
  padding: var(--mm-space-1) var(--mm-space-3);
  min-height: 36px;
  display: inline-flex;
  align-items: center;
  border-radius: var(--mm-radius-pill);
  border: 1px solid rgba(255, 255, 255, 0.55);
}

.mobile-header :deep(.van-search) {
  padding: var(--mm-space-2) var(--mm-space-3) 0 !important;
  background: transparent !important;
}

.mobile-header :deep(.van-search__content) {
  background: var(--mm-bg-card) !important;
  border-radius: var(--mm-radius-pill) !important;
  height: 38px;
  padding-left: var(--mm-space-3);
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.06);
}

.mobile-header :deep(.van-search__content .van-field__control) {
  color: var(--mm-text-1);
}

.mobile-header :deep(.van-search .van-field__left-icon) {
  color: var(--mm-color-primary);
}

.mobile-header :deep(.van-field__right-icon) {
  color: var(--mm-text-3);
}

/* ---------------- 手机端底部 Tab ---------------- */
.mobile-tabbar {
  z-index: var(--mm-z-tabbar);
}

.plain-portal-link { color: inherit; text-decoration: none; }
.plain-portal-link:hover { color: var(--mm-color-primary); }
.topbar-links a.active { color: var(--mm-color-primary); font-weight: 600; }
</style>

<style scoped>
.back-top {
  position: fixed;
  right: 22px;
  bottom: 86px;
  z-index: 950;
  width: 42px;
  height: 42px;
  border: 1px solid var(--mm-border);
  border-radius: 50%;
  background: var(--mm-bg-card);
  color: var(--mm-text-2);
  box-shadow: var(--mm-shadow-hover);
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.back-top:hover { color: var(--mm-color-primary); border-color: var(--mm-color-primary); }
@media (max-width: 767px) { .back-top { right: 14px; bottom: 74px; } }
</style>
