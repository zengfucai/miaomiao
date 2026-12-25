import http from './http'

export const authApi = {
  register (data) {
    return http.post('/auth/register', data)
  },
  login (data) {
    return http.post('/auth/login', data)
  },
  logout () {
    return http.post('/auth/logout')
  },
  adminElevate () {
    return http.post('/auth/admin-elevate')
  },
  me () {
    return http.get('/auth/me', { silent: true })
  },
  captcha () {
    return http.get('/auth/captcha')
  },
  forgotPassword (data) {
    return http.post('/auth/forgot-password', data)
  },
  sessions () {
    return http.get('/auth/sessions')
  },
  kickSession (sid) {
    return http.delete('/auth/sessions/' + encodeURIComponent(sid))
  },
  kickOthers () {
    return http.post('/auth/sessions/kick-others')
  },
  loginRecords () {
    return http.get('/auth/login-records')
  }
}

export const fileApi = {
  uploadImage (file) {
    const fd = new FormData()
    fd.append('file', file)
    return http.post('/files/images', fd, { timeout: 60000 })
  },
  uploadDigitalFile (file, shopId) {
    const fd = new FormData()
    fd.append('file', file)
    return http.post('/files/digital?shopId=' + encodeURIComponent(shopId), fd, { timeout: 120000 })
  }
}

export const userApi = {
  updateProfile (data) {
    return http.put('/user/profile', data)
  },
  changePassword (data) {
    return http.put('/user/password', data)
  },
  cancelAccount (password) {
    return http.post('/user/cancel', { password })
  },
  notificationSettings () {
    return http.get('/user/notification-settings')
  },
  saveNotificationSettings (data) {
    return http.put('/user/notification-settings', data)
  }
}

export const merchantApi = {
  apply (data) {
    return http.post('/merchant/apply', data)
  },
  applications () {
    return http.get('/merchant/applications')
  },
  my () {
    return http.get('/merchant/my')
  },
  workbench () {
    return http.get('/merchant/workbench')
  },
  shops () {
    return http.get('/merchant/shops')
  },
  createShop (data) {
    return http.post('/merchant/shops', data)
  }
}

export const shopApi = {
  detail (shopId) {
    return http.get(`/shops/${shopId}`)
  },
  update (shopId, data) {
    return http.put(`/shops/${shopId}`, data)
  },
  roles (shopId) {
    return http.get(`/shops/${shopId}/roles`)
  },
  staff (shopId) {
    return http.get(`/shops/${shopId}/staff`)
  },
  invite (shopId, data) {
    return http.post(`/shops/${shopId}/staff`, data)
  },
  updateStaff (shopId, staffId, data) {
    return http.put(`/shops/${shopId}/staff/${staffId}`, data)
  },
  removeStaff (shopId, staffId) {
    return http.delete(`/shops/${shopId}/staff/${staffId}`)
  },
  myInvitations () {
    return http.get('/me/shop-invitations')
  },
  acceptInvitation (staffId) {
    return http.post(`/me/shop-invitations/${staffId}/accept`)
  },
  rejectInvitation (staffId) {
    return http.post(`/me/shop-invitations/${staffId}/reject`)
  }
}

export const adminApi = {
  orders (params) {
    return http.get('/admin/orders', { params })
  },
  orderDetail (id) {
    return http.get('/admin/orders/' + id)
  },
  updateOrderStatus (id, status, reason) {
    return http.post(`/admin/orders/${id}/status`, { status, reason })
  },
  forceRefundOrder (id, reason) {
    return http.post(`/admin/orders/${id}/force-refund`, { reason })
  },
  pendingCounts () {
    return http.get('/admin/pending-counts')
  },
  riskOverview () {
    return http.get('/admin/risk/overview')
  },
  sensitiveWords (params) {
    return http.get('/admin/sensitive-words', { params })
  },
  createSensitiveWord (data) {
    return http.post('/admin/sensitive-words', data)
  },
  updateSensitiveWord (id, data) {
    return http.put(`/admin/sensitive-words/${id}`, data)
  },
  deleteSensitiveWord (id) {
    return http.delete(`/admin/sensitive-words/${id}`)
  },
  importSensitiveWords (data) {
    return http.post('/admin/sensitive-words/import', data)
  },
  testSensitiveWords (text) {
    return http.post('/admin/sensitive-words/test', { text })
  },
  opsStatus () {
    return http.get('/admin/ops/status')
  },
  runBackup () {
    return http.post('/admin/ops/backup')
  },
  systemConfig () {
    return http.get('/admin/system-config')
  },
  updateSystemConfig (data) {
    return http.put('/admin/system-config', data)
  },  dashboard () {
    return http.get('/admin/dashboard')
  },
  financeExport (params) {
    return http.get('/admin/dashboard/finance-export', { params, responseType: 'blob' })
  },
  overview () {
    return http.get('/admin/overview')
  },
  users (params) {
    return http.get('/admin/users', { params })
  },
  updateUserStatus (id, status) {
    return http.put(`/admin/users/${id}/status`, { status })
  },
  resetUserPassword (id, newPassword) {
    return http.put(`/admin/users/${id}/reset-password`, { newPassword })
  },
  assignRoles (id, roleCodes) {
    return http.put(`/admin/users/${id}/platform-roles`, { roleCodes })
  },
  roles () {
    return http.get('/admin/roles')
  },
  permissions () {
    return http.get('/admin/permissions')
  },
  updateRolePermissions (id, permissionIds) {
    return http.put(`/admin/roles/${id}/permissions`, { permissionIds })
  },
  merchantApplications (params) {
    return http.get('/admin/merchant-applications', { params })
  },
  approveMerchant (id) {
    return http.post(`/admin/merchant-applications/${id}/approve`)
  },
  rejectMerchant (id, reason) {
    return http.post(`/admin/merchant-applications/${id}/reject`, { reason })
  },
  shops (params) {
    return http.get('/admin/shops', { params })
  },
  createShop (data) {
    return http.post('/admin/shops', data)
  },
  approveShop (id) {
    return http.post(`/admin/shops/${id}/approve`)
  },
  rejectShop (id, reason) {
    return http.post(`/admin/shops/${id}/reject`, { reason })
  },
  updateShopStatus (id, status, reason) {
    return http.put(`/admin/shops/${id}/status`, { status, reason })
  },
  auditLogs (params) {
    return http.get('/admin/audit-logs', { params })
  },
  auditAlerts () {
    return http.get('/admin/audit-logs/alerts')
  },
  exportAuditLogs (params) {
    return http.get('/admin/audit-logs/export', { params, responseType: 'blob' })
  },
  loginLogs () {
    return http.get('/admin/login-logs')
  }
}

export const catalogApi = {
  publicCategories () {
    return http.get('/catalog/categories/tree')
  },
  publicBrands () {
    return http.get('/catalog/brands')
  }
}

export const sellerProductApi = {
  list (shopId, params) {
    return http.get(`/shops/${shopId}/products`, { params })
  },
  detail (shopId, spuId) {
    return http.get(`/shops/${shopId}/products/${spuId}`)
  },
  create (shopId, data) {
    return http.post(`/shops/${shopId}/products`, data)
  },
  update (shopId, spuId, data) {
    return http.put(`/shops/${shopId}/products/${spuId}`, data)
  },
  submit (shopId, spuId) {
    return http.post(`/shops/${shopId}/products/${spuId}/submit`)
  },
  publish (shopId, spuId) {
    return http.post(`/shops/${shopId}/products/${spuId}/publish`)
  },
  offSale (shopId, spuId) {
    return http.post(`/shops/${shopId}/products/${spuId}/off-sale`)
  },
  ensureBrand (shopId, name) {
    return http.post(`/shops/${shopId}/products/brands`, { name })
  }
}

export const freightApi = {
  list (shopId) {
    return http.get(`/shops/${shopId}/freight-templates`)
  },
  create (shopId, data) {
    return http.post(`/shops/${shopId}/freight-templates`, data)
  },
  update (shopId, id, data) {
    return http.put(`/shops/${shopId}/freight-templates/${id}`, data)
  },
  disable (shopId, id) {
    return http.delete(`/shops/${shopId}/freight-templates/${id}`)
  },
  calculate (data) {
    return http.post('/freight/calculate', data)
  }
}

export const inventoryApi = {
  detail (shopId, skuId) {
    return http.get(`/shops/${shopId}/skus/${skuId}/inventory`)
  },
  adjust (shopId, skuId, data) {
    return http.post(`/shops/${shopId}/skus/${skuId}/inventory/adjust`, data)
  },
  flows (shopId, skuId, params) {
    return http.get(`/shops/${shopId}/skus/${skuId}/inventory/flows`, { params })
  }
}

export const cardApi = {
  list (shopId, spuId, skuId, params) {
    // 库存管理页需要核对/复制卡密内容，显式请求明文；其他接口默认脱敏
    return http.get(`/shops/${shopId}/products/${spuId}/skus/${skuId}/cards`, { params: { ...(params || {}), reveal: true } })
  },
  importCards (shopId, spuId, skuId, cards) {
    return http.post(`/shops/${shopId}/products/${spuId}/skus/${skuId}/cards/import`, { cards })
  },
  voidCard (shopId, spuId, skuId, cardId) {
    return http.post(`/shops/${shopId}/products/${spuId}/skus/${skuId}/cards/${cardId}/void`)
  }
}

export const adminCatalogApi = {
  categories () {
    return http.get('/admin/categories')
  },
  createCategory (data) {
    return http.post('/admin/categories', data)
  },
  updateCategory (id, data) {
    return http.put(`/admin/categories/${id}`, data)
  },
  brands () {
    return http.get('/admin/brands')
  },
  createBrand (data) {
    return http.post('/admin/brands', data)
  },
  updateBrand (id, data) {
    return http.put(`/admin/brands/${id}`, data)
  }
}

const HOME_CACHE_TTL = 15000
let homeCache = null
let homeCachedAt = 0
let homePending = null

export const mallApi = {
  platformConfig () {
    return http.get('/mall/platform-config', { silent: true })
  },
  home (force = false) {
    const now = Date.now()
    if (!force && homeCache && now - homeCachedAt < HOME_CACHE_TTL) {
      return Promise.resolve(homeCache)
    }
    if (!force && homePending) return homePending
    if (force) {
      homeCache = null
      homeCachedAt = 0
    }
    homePending = http.get('/mall/home')
      .then((data) => {
        homeCache = data
        homeCachedAt = Date.now()
        return data
      })
      .finally(() => { homePending = null })
    return homePending
  },
  searchSuggest (params) {
    return http.get('/mall/search/suggest', { params })
  },
  shops () {
    return http.get('/mall/shops')
  },
  shop (shopId) {
    return http.get(`/mall/shops/${shopId}`)
  },
  products (params) {
    return http.get('/mall/products', { params })
  },
  product (spuId) {
    return http.get(`/mall/products/${spuId}`)
  }
}

export const personalApi = {
  shopFollowState (shopId) {
    return http.get(`/shops/${shopId}/follow`, { silent: true })
  },
  followShop (shopId) {
    return http.post(`/shops/${shopId}/follow`)
  },
  unfollowShop (shopId) {
    return http.delete(`/shops/${shopId}/follow`)
  },
  favorites (params) {
    return http.get('/favorites', { params })
  },
  favoriteCheck (spuId) {
    return http.get(`/favorites/check/${spuId}`, { silent: true })
  },
  favorite (spuId) {
    return http.post(`/favorites/${spuId}`)
  },
  unfavorite (spuId) {
    return http.delete(`/favorites/${spuId}`)
  },
  recordHistory (spuId) {
    return http.post(`/history/${spuId}`, null, { silent: true })
  },
  history (params) {
    return http.get('/history', { params })
  },
  clearHistory () {
    return http.delete('/history')
  },
  logSearch (keyword) {
    return http.post('/search/log', { keyword }, { silent: true })
  },
  hotKeywords (limit = 8) {
    return http.get('/search/hot', { params: { limit }, silent: true })
  },
  searchHistory () {
    return http.get('/search/history', { silent: true })
  },
  clearSearchHistory () {
    return http.delete('/search/history')
  }
}

export const cartApi = {
  get (params) {
    return http.get('/cart', { params })
  },
  count () {
    return http.get('/cart/count', { silent: true })
  },
  add (skuId, quantity = 1) {
    return http.post('/cart/items', { skuId, quantity })
  },
  update (itemId, data) {
    return http.put(`/cart/items/${itemId}`, data)
  },
  remove (itemId) {
    return http.delete(`/cart/items/${itemId}`)
  },
  checkAll (checked) {
    return http.post('/cart/check-all', { checked })
  },
  removeChecked () {
    return http.delete('/cart/checked')
  },
  removeBatch (ids) {
    return http.post('/cart/remove-batch', { ids })
  }
}

export const adminProductApi = {
  list (params) {
    return http.get('/admin/products', { params })
  },
  detail (spuId) {
    return http.get(`/admin/products/${spuId}`)
  },
  review (spuId, approve, reason) {
    return http.post(`/admin/products/${spuId}/review`, { approve, reason })
  },
  freeze (spuId, reason) {
    return http.post(`/admin/products/${spuId}/freeze`, { reason })
  },
  unfreeze (spuId) {
    return http.post(`/admin/products/${spuId}/unfreeze`, {})
  },
  revision (spuId) {
    return http.get(`/admin/products/${spuId}/revision`)
  },
  reviewRevision (spuId, data) {
    return http.post(`/admin/products/${spuId}/revision/review`, data)
  }
}
export const addressApi = {
  list () {
    return http.get('/addresses')
  },
  create (data) {
    return http.post('/addresses', data)
  },
  update (id, data) {
    return http.put(`/addresses/${id}`, data)
  },
  remove (id) {
    return http.delete(`/addresses/${id}`)
  },
  setDefault (id) {
    return http.post(`/addresses/${id}/default`)
  }
}

export const orderApi = {
  preview (data) {
    return http.post('/orders/preview', data || {})
  },
  create (data) {
    return http.post('/orders', data)
  },
  list (params) {
    return http.get('/orders', { params })
  },
  detail (id) {
    return http.get(`/orders/${id}`)
  },
  digitalFile (id, itemId) {
    return http.get(`/orders/${id}/items/${itemId}/digital-file`)
  },
  invoiceFile (id, invoiceId, download = 0) {
    return http.get(`/orders/${id}/invoice/${invoiceId}/view`, { params: { download }, responseType: 'blob' })
  },
  logisticsTrack (orderId, deliveryId) {
    return http.get(`/orders/${orderId}/deliveries/${deliveryId}/track`)
  },
  cancel (id, reason) {
    return http.post(`/orders/${id}/cancel`, { reason })
  },
  updateAddress (id, data) {
    return http.post(`/orders/${id}/address`, data)
  },
  
  /** 统一支付：method = WALLET / WECHAT / ALIPAY */
  pay (id, method) {
    return http.post(`/orders/${id}/pay`, { method })
  },
  
  confirmReceipt (id, data) {
    return http.post(`/orders/${id}/confirm-receipt`, data || {})
  },
  urgeShipment (id, subOrderId) {
    return http.post(`/orders/${id}/urge-shipment`, {}, { params: subOrderId ? { subOrderId } : {} })
  },
  applyAftersale (id, data) {
    return http.post(`/orders/${id}/aftersales`, data)
  },
  previewAftersale (data) {
    return http.post('/aftersales/preview', data)
  },
  applyInvoice (id, data) {
    return http.post(`/orders/${id}/invoice`, data)
  }
}

export const fulfillmentApi = {
  subOrders (shopId, params) {
    return http.get(`/shops/${shopId}/sub-orders`, { params })
  },
  subOrder (shopId, subId) {
    return http.get(`/shops/${shopId}/sub-orders/${subId}`)
  },
  ship (shopId, subId, data) {
    return http.post(`/shops/${shopId}/sub-orders/${subId}/deliveries`, data)
  }
}

export const shopAftersaleApi = {
  list (shopId, params) {
    return http.get(`/shops/${shopId}/aftersales`, { params })
  },
  detail (shopId, id) {
    return http.get(`/shops/${shopId}/aftersales/${id}`)
  },
  approve (shopId, id, data) {
    return http.post(`/shops/${shopId}/aftersales/${id}/approve`, data || {})
  },
  reject (shopId, id, data) {
    return http.post(`/shops/${shopId}/aftersales/${id}/reject`, data)
  },
  confirmReturn (shopId, id, data) {
    return http.post(`/shops/${shopId}/aftersales/${id}/confirm-return`, data || {})
  }
}

export const aftersaleApi = {
  list (params) {
    return http.get('/aftersales', { params })
  },
  detail (id) {
    return http.get(`/aftersales/${id}`)
  },
  cancel (id) {
    return http.post(`/aftersales/${id}/cancel`)
  },
  returnShipment (id, data) {
    return http.post(`/aftersales/${id}/return-shipment`, data)
  },
  platformIntervene (id, data) {
    return http.post(`/aftersales/${id}/platform-intervene`, data)
  }
}

export const adminAftersaleApi = {
  list (params) {
    return http.get('/admin/aftersales', { params })
  },
  detail (id) {
    return http.get(`/admin/aftersales/${id}`)
  },
  resolve (id, data) {
    return http.post(`/admin/aftersales/${id}/resolve`, data)
  }
}



// ================= 喵币钱包 =================
export const walletApi = {
  overview () {
    return http.get('/wallet')
  },
  records (params) {
    return http.get('/wallet/records', { params })
  },
  createRecharge (amount) {
    return http.post('/wallet/recharge-orders', { amount })
  },
  rechargeOrders (params) {
    return http.get('/wallet/recharge-orders', { params })
  },
  confirmTransfer (id, data) {
    return http.post(`/wallet/recharge-orders/${id}/confirm-transfer`, data)
  },
  cancelRecharge (id) {
    return http.post(`/wallet/recharge-orders/${id}/cancel`)
  }
}

export const adminWalletApi = {
  rechargeOrders (params) {
    return http.get('/admin/wallet/recharge-orders', { params })
  },
  approve (id, data) {
    return http.post(`/admin/wallet/recharge-orders/${id}/approve`, data || {})
  },
  batchApprove (data) {
    return http.post('/admin/wallet/recharge-orders/batch-approve', data)
  },
  reject (id, reason) {
    return http.post(`/admin/wallet/recharge-orders/${id}/reject`, { reason })
  },
  users (params) {
    return http.get('/admin/wallet/users', { params })
  },
  userRecords (userId, params) {
    return http.get(`/admin/wallet/users/${userId}/records`, { params })
  },
  adjust (userId, data) {
    return http.post(`/admin/wallet/users/${userId}/adjust`, data)
  }
}



export const shopFinanceApi = {
  account (shopId) {
    return http.get(`/shops/${shopId}/finance/account`)
  },
  commissions (shopId, params) {
    return http.get(`/shops/${shopId}/finance/commissions`, { params })
  },
  settlements (shopId, params) {
    return http.get(`/shops/${shopId}/finance/settlements`, { params })
  },
  withdrawals (shopId, params) {
    return http.get(`/shops/${shopId}/finance/withdrawals`, { params })
  },
  applyWithdrawal (shopId, data) {
    return http.post(`/shops/${shopId}/finance/withdrawals`, data)
  },
  ledger (shopId, params) {
    return http.get(`/shops/${shopId}/finance/ledger`, { params })
  },
  payoutSettings (shopId) {
    return http.get(`/shops/${shopId}/finance/payout-settings`)
  },
  savePayoutSettings (shopId, data) {
    return http.put(`/shops/${shopId}/finance/payout-settings`, data)
  }
}

export const adminFinanceApi = {
  overview () {
    return http.get('/admin/finance/overview')
  },
  exportCsv (type, params) {
    return http.get('/admin/finance/export', { params: { type, ...(params || {}) }, responseType: 'blob' })
  },
  rules () {
    return http.get('/admin/finance/commission-rules')
  },
  createRule (data) {
    return http.post('/admin/finance/commission-rules', data)
  },
  updateRule (id, data) {
    return http.put(`/admin/finance/commission-rules/${id}`, data)
  },
  commissions (params) {
    return http.get('/admin/finance/commissions', { params })
  },
  settlements (params) {
    return http.get('/admin/finance/settlements', { params })
  },
  settle (id) {
    return http.post(`/admin/finance/settlements/${id}/settle`)
  },
  reviewSettlementReversal (id, note) {
    return http.post(`/admin/finance/settlements/${id}/reversal-review`, { note })
  },
  freezeSettlement (id, reason) {
    return http.post(`/admin/finance/settlements/${id}/freeze`, { reason })
  },
  unfreezeSettlement (id, reason) {
    return http.post(`/admin/finance/settlements/${id}/unfreeze`, { reason })
  },
  withdrawals (params) {
    return http.get('/admin/finance/withdrawals', { params })
  },
  approveWithdrawal (id) {
    return http.post(`/admin/finance/withdrawals/${id}/approve`)
  },
  payWithdrawal (id, voucher) {
    return http.post(`/admin/finance/withdrawals/${id}/pay`, { voucher })
  },
  updateWithdrawalAccount (id, data) {
    return http.put(`/admin/finance/withdrawals/${id}/account`, data)
  },  rejectWithdrawal (id, reason) {
    return http.post(`/admin/finance/withdrawals/${id}/reject`, { reason })
  },
  ledger (params) {
    return http.get('/admin/finance/ledger', { params })
  },
  reconciliations (params) {
    return http.get('/admin/finance/reconciliations', { params })
  },
  generateReconciliation (data) {
    return http.post('/admin/finance/reconciliations/generate', data)
  },
  reconciliationDetail (id) {
    return http.get(`/admin/finance/reconciliations/${id}`)
  }
}

// ================= 阶段 7：运营一期 =================
export const operationApi = {
  availableCoupons (shopId) {
    return http.get('/mall/coupons', { params: shopId ? { shopId } : {} })
  },
  claimCoupon (id) {
    return http.post(`/coupons/${id}/claim`)
  },
  myCoupons (status) {
    return http.get('/coupons/mine', { params: status ? { status } : {} })
  },
  productReviews (spuId, params) {
    return http.get(`/mall/products/${spuId}/reviews`, { params })
  },
  createReviews (orderId, items) {
    return http.post(`/orders/${orderId}/reviews`, { items })
  },
  myReviews (params) {
    return http.get('/reviews/mine', { params })
  },
  appendReview (reviewId, content, images = []) {
    return http.post(`/reviews/${reviewId}/append`, { content, images })
  },
  notifications (params) {
    return http.get('/notifications', { params })
  },
  unreadCount () {
    return http.get('/notifications/unread-count')
  },
  markRead (id) {
    return http.post(`/notifications/${id}/read`)
  },
  markAllRead () {
    return http.post('/notifications/read-all')
  },
  homeContent () {
    return http.get('/mall/home-content')
  },
  activities () {
    return http.get('/mall/activities')
  }
}

export const adminOperationApi = {
  coupons () {
    return http.get('/admin/operation/coupons')
  },
  createCoupon (data) {
    return http.post('/admin/operation/coupons', data)
  },
  couponStatus (id, status) {
    return http.post(`/admin/operation/coupons/${id}/status`, { status })
  },
  activities () {
    return http.get('/admin/operation/activities')
  },
  createActivity (data) {
    return http.post('/admin/operation/activities', data)
  },
  activityStatus (id, status) {
    return http.post(`/admin/operation/activities/${id}/status`, { status })
  },
  homeConfig () {
    return http.get('/admin/operation/home-config')
  },
  updateHomeConfig (data) {
    return http.put('/admin/operation/home-config', data)
  },
  homeVersions () {
    return http.get('/admin/operation/home-config/versions')
  },
  rollbackHomeVersion (id) {
    return http.post(`/admin/operation/home-config/versions/${id}/rollback`)
  },
  stats () {
    return http.get('/admin/operation/stats')
  }
}

export const shopOperationApi = {
  coupons (shopId) {
    return http.get(`/shops/${shopId}/coupons`)
  },
  createCoupon (shopId, data) {
    return http.post(`/shops/${shopId}/coupons`, data)
  },
  couponStatus (shopId, id, status) {
    return http.post(`/shops/${shopId}/coupons/${id}/status`, { status })
  },
  reviews (shopId, params) {
    return http.get(`/shops/${shopId}/reviews`, { params })
  },
  replyReview (shopId, reviewId, reply) {
    return http.post(`/shops/${shopId}/reviews/${reviewId}/reply`, { reply })
  }
}

// ================= 审核模式改造：异常清单 / 举报 / 申诉 =================
export const riskApi = {
  exceptions (params) {
    return http.get('/admin/exceptions', { params })
  },
  resolveException (id, data) {
    return http.post(`/admin/exceptions/${id}/resolve`, data)
  },
  reports (params) {
    return http.get('/admin/reports', { params })
  },
  resolveReport (id, data) {
    return http.post(`/admin/reports/${id}/resolve`, data)
  },
  appeals (params) {
    return http.get('/admin/appeals', { params })
  },
  resolveAppeal (id, data) {
    return http.post(`/admin/appeals/${id}/resolve`, data)
  },
  shopGovernance (shopId) {
    return http.get(`/admin/shops/${shopId}/governance`)
  },
  clearListingLimit (shopId, data) {
    return http.post(`/admin/shops/${shopId}/listing-limit/clear`, data)
  },
  summary () {
    return http.get('/admin/governance/summary')
  }
}

export const reportApi = {
  create (data) {
    return http.post('/reports', data)
  }
}

export const appealApi = {
  list (shopId) {
    return http.get(`/shops/${shopId}/appeals`)
  },
  submit (shopId, data) {
    return http.post(`/shops/${shopId}/appeals`, data)
  }
}

export const qaApi = {
  list (spuId, params) {
    return http.get(`/mall/products/${spuId}/qa`, { params })
  },
  ask (spuId, data) {
    return http.post(`/products/${spuId}/qa`, data)
  },
  shopList (shopId, params) {
    return http.get(`/shops/${shopId}/qa`, { params })
  },
  answer (shopId, id, data) {
    return http.post(`/shops/${shopId}/qa/${id}/answer`, data)
  }
}

export const invoiceApi = {
  list (shopId, params) {
    return http.get(`/shops/${shopId}/invoices`, { params })
  },
  issue (shopId, id, data) {
    return http.post(`/shops/${shopId}/invoices/${id}/issue`, data)
  }
}

// ================= 阶段 7 二期：实时聊天 =================
export const chatApi = {
  conversations () {
    return http.get('/chat/conversations')
  },
  messages (peerId, params = {}) {
    return http.get('/chat/messages', { params: { peerId, ...params } })
  },
  sendMessage (data) {
    return http.post('/chat/messages', data)
  },
  ensureContext (data) {
    return http.post('/chat/context', data)
  },
  markRead (payload) {
    return http.post('/chat/read', typeof payload === 'object' ? payload : { peerId: payload })
  },
  unreadCount () {
    return http.get('/chat/unread-count')
  },
  contacts () {
    return http.get('/chat/contacts')
  },
  shopContact (shopId) {
    return http.get('/chat/shop-contact', { params: { shopId } })
  },
  platformContact () {
    return http.get('/chat/platform-contact')
  }
}
