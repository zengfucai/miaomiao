import { defineStore } from 'pinia'
import { authApi, merchantApi } from '../api'
import { connectChatSocket, disconnectChatSocket } from '../utils/chatSocket'

export const useUserStore = defineStore('user', {
  state: () => ({
    loaded: false,
    sessionHint: typeof localStorage !== 'undefined' && localStorage.getItem('mm.session') === '1',
    user: null,
    roles: [],
    permissions: [],
    shops: [],
    merchant: null
  }),
  getters: {
    isLogin: (state) => !!state.user,
    isMerchant: (state) => state.roles.includes('MERCHANT'),
    isPlatformUser: (state) => state.permissions.some((p) => p.startsWith('admin:'))
  },
  actions: {
    setSession (data) {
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
      try { localStorage.setItem('mm.session', '1') } catch (e) { /* ignore */ }
      connectChatSocket(this.user.userId)
    },
    async fetchMe (force = false) {
      if (this.loaded && !force) {
        return this.user
      }
      // 游客首次进入不请求 /auth/me，避免每个页面都打一条 401 并在控制台刷错
      if (!this.sessionHint && !force) {
        this.loaded = true
        return null
      }
      try {
        const data = await authApi.me()
        this.setSession(data)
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
      disconnectChatSocket()
      this.user = null
      this.roles = []
      this.permissions = []
      this.shops = []
      this.merchant = null
      this.loaded = true
      this.sessionHint = false
      try { localStorage.removeItem('mm.session') } catch (e) { /* ignore */ }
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