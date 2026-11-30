import { defineStore } from 'pinia'
import { authApi } from '../api'

export const useUserStore = defineStore('user', {
  state: () => ({ token: localStorage.getItem('fm_token') || '', user: null }),
  getters: {
    isAdmin: (s) => s.user?.role === 'ADMIN',
    displayName: (s) => s.user?.nickname || s.user?.username || ''
  },
  actions: {
    async login(form) {
      const res = await authApi.login(form)
      this.token = res.token
      this.user = res.user
      localStorage.setItem('fm_token', res.token)
    },
    async fetchMe() {
      if (!this.token) return null
      this.user = await authApi.me()
      return this.user
    },
    async logout() {
      try { await authApi.logout() } catch (e) { /* ignore */ }
      this.token = ''
      this.user = null
      localStorage.removeItem('fm_token')
    }
  }
})
