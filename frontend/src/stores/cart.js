import { defineStore } from 'pinia'
import { cartApi } from '../api'
import { useUserStore } from './user'

export const useCartStore = defineStore('cart', {
  state: () => ({
    count: 0,
    cart: null,
    loading: false,
    regionCode: ''
  }),
  actions: {
    async refreshCount () {
      const user = useUserStore()
      if (!user.isLogin) {
        this.count = 0
        this.cart = null
        return 0
      }
      try {
        const data = await cartApi.count()
        this.count = data.count || 0
      } catch (e) {
        this.count = 0
      }
      return this.count
    },
    async fetchCart (regionCode) {
      this.loading = true
      try {
        if (regionCode !== undefined) this.regionCode = regionCode
        const data = await cartApi.get({ regionCode: this.regionCode || undefined })
        this.cart = data
        this.count = data.selectedQuantity || data.shops?.reduce((sum, s) => sum + (s.items || []).reduce((a, i) => a + i.quantity, 0), 0) || 0
        return data
      } finally {
        this.loading = false
      }
    },
    clearLocal () {
      this.cart = null
      this.count = 0
    }
  }
})