import { createRouter, createWebHistory } from 'vue-router'
import { ElMessage } from 'element-plus/es/components/message/index'
import { useUserStore } from '../stores/user'
import { authApi } from '../api'

let adminElevated = false

const adminLanding = [
  ['/admin', 'admin:overview:view'],
  ['/admin/operation', 'admin:operation:manage'],
  ['/admin/orders', 'admin:order:manage'],
  ['/admin/aftersales', 'admin:aftersale:manage'],
  ['/admin/finance', 'admin:finance:manage'],
  ['/admin/wallet-recharges', 'admin:finance:manage'],
  ['/admin/wallet-users', 'admin:wallet:adjust'],
  ['/admin/users', 'admin:user:manage'],
  ['/admin/merchants', 'admin:merchant:review'],
  ['/admin/exceptions', 'admin:exception:manage'],
  ['/admin/sensitive-words', 'admin:sensitive-word:manage'],
  ['/admin/shops', 'admin:shop:manage'],
  ['/admin/products', 'admin:product:review'],
  ['/admin/categories', 'admin:category:manage'],
  ['/admin/brands', 'admin:brand:manage'],
  ['/admin/roles', 'admin:role:manage'],
  ['/admin/audit-logs', 'admin:audit:view'],
  ['/admin/risk', 'admin:system:manage'],
  ['/admin/system-config', 'admin:system:manage']
]

function firstAdminPath (store) {
  const hit = adminLanding.find(([, permission]) => store.hasPermission(permission))
  return hit ? hit[0] : ''
}

const routes = [
  { path: '/login', name: 'login', component: () => import('../views/mall/Login.vue'), meta: { public: true, portal: 'mall' } },
  { path: '/register', name: 'register', component: () => import('../views/mall/Register.vue'), meta: { public: true, portal: 'mall' } },
  { path: '/merchant/login', name: 'merchantLogin', component: () => import('../views/mall/MerchantLogin.vue'), meta: { public: true, portal: 'merchant' } },
  { path: '/admin/login', name: 'adminLogin', component: () => import('../views/mall/Login.vue'), meta: { public: true, portal: 'admin' } },
  { path: '/forgot-password', name: 'forgotPassword', component: () => import('../views/mall/ForgotPassword.vue'), meta: { public: true } },
  { path: '/403', name: 'forbidden', component: () => import('../views/mall/Forbidden.vue'), meta: { public: true } },
  {
    path: '/',
    component: () => import('../layouts/MallLayout.vue'),
    children: [
      { path: '', name: 'home', component: () => import('../views/mall/Home.vue'), meta: { public: true } },
      { path: 'products', name: 'productList', component: () => import('../views/mall/ProductList.vue'), meta: { public: true } },
      { path: 'products/:id', name: 'productDetail', component: () => import('../views/mall/ProductDetail.vue'), meta: { public: true } },
      { path: 'shops', name: 'shopList', component: () => import('../views/mall/Shops.vue'), meta: { public: true } },
      { path: 'shops/:id', name: 'shopPage', component: () => import('../views/mall/ShopPage.vue'), meta: { public: true } },
      { path: 'cart', name: 'cart', component: () => import('../views/mall/CartPage.vue') },
      { path: 'checkout', name: 'checkout', component: () => import('../views/mall/Checkout.vue') },
      { path: 'orders', name: 'orders', component: () => import('../views/mall/Orders.vue') },
      { path: 'orders/:id', name: 'orderDetail', component: () => import('../views/mall/OrderDetail.vue') },
      { path: 'aftersales', name: 'aftersales', component: () => import('../views/mall/Aftersales.vue') },
      { path: 'addresses', name: 'addresses', component: () => import('../views/mall/Addresses.vue') },
      { path: 'merchant/apply', name: 'merchantApply', component: () => import('../views/mall/MerchantApply.vue') },
      { path: 'account', name: 'account', component: () => import('../views/mall/Account.vue') },
      { path: 'coupons', name: 'coupons', component: () => import('../views/mall/Coupons.vue') },
      { path: 'notifications', name: 'notifications', component: () => import('../views/mall/Notifications.vue') },
      { path: 'favorites', name: 'favorites', component: () => import('../views/mall/Favorites.vue') },
      { path: 'chat', name: 'chat', component: () => import('../views/mall/Chat.vue') },
      { path: 'agreement', name: 'agreement', component: () => import('../views/mall/Legal.vue'), meta: { public: true } },
      { path: 'privacy', name: 'privacy', component: () => import('../views/mall/Legal.vue'), meta: { public: true } },
      { path: 'help', name: 'help', component: () => import('../views/mall/Legal.vue'), meta: { public: true } },
      { path: 'about', name: 'about', component: () => import('../views/mall/Legal.vue'), meta: { public: true } },
      { path: 'merchant-agreement', name: 'merchantAgreement', component: () => import('../views/mall/Legal.vue'), meta: { public: true } },
      { path: 'wallet', name: 'wallet', component: () => import('../views/mall/Wallet.vue') },
      { path: 'wallet/recharge', name: 'walletRecharge', component: () => import('../views/mall/Recharge.vue') }
    ]
  },
  {
    path: '/merchant',
    component: () => import('../layouts/MerchantLayout.vue'),
    meta: { requiresMerchant: true },
    children: [
      { path: '', redirect: '/merchant/shops' },
      { path: 'shops', name: 'merchantShops', component: () => import('../views/merchant/Workbench.vue') },
      { path: 'shops/:id', name: 'merchantShopDetail', component: () => import('../views/merchant/ShopManage.vue'), props: true },
      { path: 'shops/:id/products', name: 'merchantProducts', component: () => import('../views/merchant/Products.vue'), props: true },
      { path: 'shops/:id/freight', name: 'merchantFreight', component: () => import('../views/merchant/FreightTemplates.vue'), props: true },
      { path: 'shops/:id/orders', name: 'merchantOrders', component: () => import('../views/merchant/Orders.vue'), props: true },
      { path: 'shops/:id/aftersales', name: 'merchantAftersales', component: () => import('../views/merchant/Aftersales.vue'), props: true },
      { path: 'shops/:id/finance', name: 'merchantFinance', component: () => import('../views/merchant/Finance.vue'), props: true },
      { path: 'shops/:id/reviews', name: 'merchantReviews', component: () => import('../views/merchant/Reviews.vue'), props: true },
      { path: 'shops/:id/qa', name: 'merchantQa', component: () => import('../views/merchant/Qa.vue'), props: true },
      { path: 'shops/:id/invoices', name: 'merchantInvoices', component: () => import('../views/merchant/Invoices.vue'), props: true },
      { path: 'shops/:id/coupons', name: 'merchantCoupons', component: () => import('../views/merchant/Coupons.vue'), props: true },
      { path: 'chat', name: 'merchantChat', component: () => import('../views/mall/Chat.vue') }
    ]
  },
  {
    path: '/admin',
    component: () => import('../layouts/AdminLayout.vue'),
    meta: {},
    children: [
      { path: '', name: 'adminOverview', component: () => import('../views/admin/Overview.vue'), meta: { permission: 'admin:overview:view' } },
      { path: 'users', name: 'adminUsers', component: () => import('../views/admin/Users.vue'), meta: { permission: 'admin:user:manage' } },
      { path: 'merchants', name: 'adminMerchants', component: () => import('../views/admin/Merchants.vue'), meta: { permission: 'admin:merchant:review' } },
      { path: 'exceptions', name: 'adminExceptions', component: () => import('../views/admin/Exceptions.vue'), meta: { permission: 'admin:exception:manage' } },
      { path: 'sensitive-words', name: 'adminSensitiveWords', component: () => import('../views/admin/SensitiveWords.vue'), meta: { permission: 'admin:sensitive-word:manage' } },
      { path: 'shops', name: 'adminShops', component: () => import('../views/admin/Shops.vue'), meta: { permission: 'admin:shop:manage' } },
      { path: 'roles', name: 'adminRoles', component: () => import('../views/admin/Roles.vue'), meta: { permission: 'admin:role:manage' } },
      { path: 'categories', name: 'adminCategories', component: () => import('../views/admin/Categories.vue'), meta: { permission: 'admin:category:manage' } },
      { path: 'brands', name: 'adminBrands', component: () => import('../views/admin/Brands.vue'), meta: { permission: 'admin:brand:manage' } },
      { path: 'products', name: 'adminProducts', component: () => import('../views/admin/ProductReview.vue'), meta: { permission: 'admin:product:review' } },
      { path: 'wallet-recharges', name: 'adminWalletRecharges', component: () => import('../views/admin/WalletRecharge.vue'), meta: { permission: 'admin:finance:manage' } },
      { path: 'wallet-users', name: 'adminWalletUsers', component: () => import('../views/admin/WalletUsers.vue'), meta: { permission: 'admin:wallet:adjust' } },
      
      { path: 'finance', name: 'adminFinance', component: () => import('../views/admin/Finance.vue'), meta: { permission: 'admin:finance:manage' } },
      { path: 'operation', name: 'adminOperation', component: () => import('../views/admin/Operation.vue'), meta: { permission: 'admin:operation:manage' } },
      { path: 'risk', name: 'adminRisk', component: () => import('../views/admin/Risk.vue'), meta: { permission: 'admin:system:manage' } },
      { path: 'system-config', name: 'adminSystemConfig', component: () => import('../views/admin/SystemConfig.vue'), meta: { permission: 'admin:system:manage' } },

      { path: 'orders', name: 'adminOrders', component: () => import('../views/admin/Orders.vue'), meta: { permission: 'admin:order:manage' } },
      { path: 'aftersales', name: 'adminAftersales', component: () => import('../views/admin/Aftersales.vue'), meta: { permission: 'admin:aftersale:manage' } },
      { path: 'audit-logs', name: 'adminAuditLogs', component: () => import('../views/admin/AuditLogs.vue'), meta: { permission: 'admin:audit:view' } },
      { path: 'chat', name: 'adminChat', component: () => import('../views/mall/Chat.vue'), meta: { permission: 'admin:chat:manage' } }
    ]
  },
  { path: '/:pathMatch(.*)*', name: 'notFound', component: () => import('../views/mall/NotFound.vue'), meta: { public: true } }
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 })
})

router.beforeEach(async (to) => {
  const store = useUserStore()
  await store.fetchMe()
  if (to.path === '/admin' && store.isPlatformUser && !store.hasPermission('admin:overview:view')) {
    const target = firstAdminPath(store)
    if (target && target !== '/admin') return target
  }

  if (to.meta.public) {
    return true
  }
  if (!store.isLogin) {
    if (to.matched.some((r) => r.meta.requiresMerchant)) {
      return { path: '/merchant/login', query: { redirect: to.fullPath } }
    }
    const adminOnly = to.meta.requiresPermission || to.meta.permission
    if (adminOnly) {
      return { path: '/admin/login', query: { redirect: to.fullPath } }
    }
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.matched.some((r) => r.meta.requiresMerchant)) {
    const merchant = await store.fetchMerchant()
    await store.fetchShops()
    const canManageSelf = store.hasPermission('admin:product:manage')
    const isShopStaff = (store.shops || []).some((s) => s.identity === 'STAFF')
    if (!(merchant?.status === 'NORMAL' || store.isMerchant || canManageSelf || isShopStaff)) {
      ElMessage.warning('请先完成商家入驻并通过审核')
      return { path: '/merchant/apply' }
    }
    // 已入驻但未建店：允许进入工作台创建店铺
  }
  if (to.path.startsWith('/admin') && store.isPlatformUser && !adminElevated) {
    try {
      const data = await authApi.adminElevate()
      store.setSession(data)
      adminElevated = true
    } catch (e) { /* ignore */ }
  }
  const requiredList = to.matched.flatMap((r) => [r.meta.requiresPermission, r.meta.permission]).filter(Boolean)
  const missing = requiredList.find((p) => !store.hasPermission(p))
  if (missing) {
    if (to.path.startsWith('/admin') || requiredList.length) {
      if (store.isPlatformUser) return { path: '/403', query: { from: to.fullPath } }
      return { path: '/admin/login' }
    }
    return { path: '/' }
  }
  return true
})

// 角色直达：运营/财务等没有总览权限的账号进入后台时落到自己第一个有权限的页面
router.beforeEach((to) => {
  const store = useUserStore()
  if (to.path === '/admin/login' && store.isPlatformUser) {
    const target = firstAdminPath(store)
    if (target) return target
  }
  if (to.path === '/admin' && store.isPlatformUser && !store.hasPermission('admin:overview:view')) {
    const target = firstAdminPath(store)
    if (target && target !== '/admin') return target
  }
})

export default router
