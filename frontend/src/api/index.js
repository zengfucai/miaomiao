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
  me () {
    return http.get('/auth/me', { silent: true })
  }
}

export const userApi = {
  updateProfile (data) {
    return http.put('/user/profile', data)
  },
  changePassword (data) {
    return http.put('/user/password', data)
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
  }
}

export const adminApi = {
  overview () {
    return http.get('/admin/overview')
  },
  users (params) {
    return http.get('/admin/users', { params })
  },
  updateUserStatus (id, status) {
    return http.put(`/admin/users/${id}/status`, { status })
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
  loginLogs () {
    return http.get('/admin/login-logs')
  }
}