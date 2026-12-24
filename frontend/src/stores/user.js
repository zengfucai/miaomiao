import { defineStore } from 'pinia'
import { authApi, merchantApi } from '../api'
import { connectChatSocket, disconnectChatSocket } from '../utils/chatSocket'

function currentPortal () {
  return typeof window !== 'undefined' && window.location.pathname.startsWith('/admin') ? 'admin' : 'mall'
}

function sessionKey (portal) {
  return `mm.session.${portal}`
}

function readSessionHint (portal = currentPortal()) {
  try {
    return typeof localStorage !== 'undefined' && localStorage.getItem(sessionKey(portal)) === '1'
  } catch (e) {
    return false
  }
}

export const useUserStore = defineStore('user', {
  state: () => ({
    loaded: false,
    portal: null,
    sessionHint: readSessionHint(),
    user: null,
    roles: [],
    permissions: [],
    shops: [],
    merchant: null
  }),
  getters: {
    isLogin: (state) => !!state.user,
    // 商家负责人或店铺员工都应有商家工作台入口（店员可能只有 SHOP 角色权限、没有 MERCHANT 角色）
    isMerchant: (state) => state.roles.includes('MERCHANT') || state.permissions.some((p) => p.startsWith('shop:')),
    isPlatformUser: (state) => state.permissions.some((p) => p.startsWith('admin:'))
  },
  actions: {
    setSession (data) {
      const portal = data.portal || currentPortal()
      this.portal = portal
      this.user = {
        userId: data.userId,
        username: data.username,
        nickname: data.nickname,
        phone: data.phone,
        phoneMasked: data.phoneMasked,
        email: data.email,
        createdAt: data.createdAt
      }
      this.roles = data.roles || []
      this.permissions = data.permissions || []
      this.loaded = true
      this.sessionHint = true
      try { localStorage.setItem(sessionKey(portal), '1') } catch (e) { /* ignore */ }
      // 管理后台不接入买家聊天长连接，避免两个入口互相影响
      if (portal === 'mall') connectChatSocket(this.user.userId)
      else disconnectChatSocket()
    },
    async fetchMe (force = false) {
      const portal = currentPortal()
      if (this.loaded && !force && this.portal === portal) {
        return this.user
      }
      const hint = readSessionHint(portal)
      this.sessionHint = hint
      // 游客首次进入不请求 /auth/me，避免每个页面都打一条 401 并在控制台刷错
      if (!hint && !force) {
        this.clear()
        return null
      }
      try {
        const data = await authApi.me()
        this.setSession({ ...data, portal })
        return this.user
      } catch (e) {
        this.clear()
        return null
      }
    },
    async login (form) {
      const data = await authApi.login(form)
      this.setSession(data)
      return data
    },
    async fetchShops () {
      if (!this.user) {
        this.shops = []
        return []
      }
      try {
        this.shops = await merchantApi.shops()
      } catch (e) {
        this.shops = []
      }
      return this.shops
    },
    async fetchMerchant () {
      if (!this.user) {
        this.merchant = null
        return null
      }
      try {
        this.merchant = await merchantApi.my()
      } catch (e) {
        this.merchant = null
      }
      return this.merchant
    },
    hasPermission (code) {
      return this.permissions.includes(code)
    },
    clear () {
      const portal = currentPortal()
      disconnectChatSocket()
      this.portal = portal
      this.user = null
      this.roles = []
      this.permissions = []
      this.shops = []
      this.merchant = null
      this.loaded = true
      this.sessionHint = false
      try { localStorage.removeItem(sessionKey(portal)) } catch (e) { /* ignore */ }
    },
    async logout () {
      try {
        await authApi.logout()
      } catch (e) {
        // 忽略登出接口异常
      }
      this.clear()
    }
  }
})
