import { defineStore } from 'pinia'
import { api, ping } from '../api'

const CFG_KEY = 'mocklens.cfg'

function readCfg() {
  try {
    const raw = localStorage.getItem(CFG_KEY)
    if (raw) return { pos: 'be', level: 'standard', count: 6, mode: 'text', bizLine: 'personal', ...JSON.parse(raw) }
  } catch { /* 忽略脏数据 */ }
  return { pos: 'be', level: 'standard', count: 6, mode: 'text', bizLine: 'personal' }
}

export const useAppStore = defineStore('app', {
  state: () => ({
    meta: null,
    metaLoading: false,
    metaError: '',
    online: null,
    lastReport: null,
    lastLoading: false,
    cfg: readCfg()
  }),

  getters: {
    dims: (s) => s.meta?.dims || [],
    /** 后端把题型按 key 存成对象，前端统一成数组，避免各处再判断类型。 */
    cats: (s) => {
      const c = s.meta?.cats
      if (!c) return []
      if (Array.isArray(c)) return c
      return Object.keys(c).map((k) => ({ key: k, ...c[k] }))
    },
    positions: (s) => s.meta?.positions || [],
    bizLines: (s) => s.meta?.bizLines || [],
    stats: (s) => s.meta?.stats || { positions: 0, questions: 0, units: 0 },
    position: (s) => s.positions.find((p) => p.id === s.cfg.pos) || s.positions[0] || null
  },

  actions: {
    /** 首屏一次拉全岗位模型与维度定义，之后各页复用，不再重复请求。 */
    async loadMeta(force = false) {
      if (this.meta && !force) return this.meta
      this.metaLoading = true
      this.metaError = ''
      try {
        this.meta = await api.meta()
        return this.meta
      } catch (e) {
        this.metaError = e.message
        throw e
      } finally {
        this.metaLoading = false
      }
    },

    async checkOnline() {
      this.online = await ping()
      return this.online
    },

    async loadLast() {
      this.lastLoading = true
      try {
        const list = await api.history(1)
        this.lastReport = list[0] || null
      } catch {
        this.lastReport = null
      } finally {
        this.lastLoading = false
      }
    },

    setCfg(patch) {
      this.cfg = { ...this.cfg, ...patch }
      try {
        localStorage.setItem(CFG_KEY, JSON.stringify(this.cfg))
      } catch { /* 隐私模式下写入失败不影响使用 */ }
    }
  }
})
