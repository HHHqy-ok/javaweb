import { defineStore } from 'pinia'
import { api, tokenStore } from '../api'

/**
 * 登录态：令牌放 localStorage，用户信息每次刷新向服务端换一次。
 * 完整版校验令牌真伪，在线体验版在校验本地账号表。
 */
export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: tokenStore.get(),
    user: null,
    ready: false
  }),

  getters: {
    loggedIn: (s) => !!s.token && !!s.user,
    name: (s) => s.user?.nickname || s.user?.username || '',
    initial: (s) => (s.user?.nickname || s.user?.username || '?').slice(0, 1).toUpperCase(),
    isAdmin: (s) => s.user?.role === 'admin',
    bizLine: (s) => s.user?.bizLine || 'personal'
  },

  actions: {
    /** 路由守卫在首次进入时调用：有令牌就换用户信息，失效则清掉。 */
    async restore() {
      if (!this.token) {
        this.ready = true
        return null
      }
      try {
        const r = await api.me()
        this.user = r.user
      } catch {
        this.clear()
      } finally {
        this.ready = true
      }
      return this.user
    },

    async login(username, password) {
      const r = await api.login({ username, password })
      this.apply(r)
      return r.user
    },

    async register(username, nickname, password, extra = {}) {
      const r = await api.register({ username, nickname, password, ...extra })
      this.apply(r)
      return r.user
    },

    async logout() {
      try {
        if (this.token) await api.logout()
      } catch {
        /* 服务端已失效也照常清本地 */
      }
      this.clear()
    },

    apply(r) {
      this.token = r.token
      this.user = r.user
      tokenStore.set(r.token)
    },

    clear() {
      this.token = ''
      this.user = null
      tokenStore.set('')
    }
  }
})
