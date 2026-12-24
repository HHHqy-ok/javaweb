import axios from 'axios'
import { offlineApi, offlinePing } from './offline'

/**
 * 构建模式：
 * - 默认（vite build）：前后端同源部署，所有请求走 /api，由 Spring Boot 处理。
 * - offline（vite build --mode offline）：在线体验版，接口在浏览器内实现，纯静态即可运行。
 */
export const OFFLINE =
  typeof __MOCKLENS_OFFLINE__ !== 'undefined' ? __MOCKLENS_OFFLINE__ : import.meta.env.MODE === 'offline'

/**
 * 接口基地址：
 * - 开发期走 vite 代理（/api → 8080）
 * - 打包后与 Spring Boot 同源部署，仍然用 /api
 * - 直接用 file:// 打开 dist/index.html 时回落到本机 8080，方便评审离线演示
 */
const FILE_MODE = typeof location !== 'undefined' && location.protocol === 'file:'
const BASE = import.meta.env.VITE_API_BASE || (FILE_MODE ? 'http://localhost:8080/api' : '/api')

/* ============================================================
   令牌
   ============================================================ */
const TOKEN_KEY = 'mocklens.token'

export const tokenStore = {
  get() {
    try {
      return localStorage.getItem(TOKEN_KEY) || ''
    } catch {
      return ''
    }
  },
  set(token) {
    try {
      if (token) localStorage.setItem(TOKEN_KEY, token)
      else localStorage.removeItem(TOKEN_KEY)
    } catch {
      /* 隐私模式下写不进去，本次会话仍然可用 */
    }
  }
}

const http = axios.create({ baseURL: BASE, timeout: 20000 })

http.interceptors.request.use((cfg) => {
  const token = tokenStore.get()
  if (token) cfg.headers.Authorization = `Bearer ${token}`
  return cfg
})

http.interceptors.response.use(
  (res) => res.data,
  (err) => {
    const status = err.response?.status
    const url = err.config?.url || ''

    // 令牌过期或被吊销：清掉本地登录态，回登录页，登录接口本身不跳
    if (status === 401 && !url.includes('/auth/login')) {
      tokenStore.set('')
      if (typeof location !== 'undefined' && !location.hash.startsWith('#/login')) {
        const back = location.hash.replace(/^#/, '') || '/'
        location.hash = `#/login?redirect=${encodeURIComponent(back)}`
      }
    }

    const msg =
      err.response?.data?.message ||
      (err.code === 'ECONNABORTED' ? '请求超时，请稍后重试' : '') ||
      (err.response ? `请求失败（${status}）` : '无法连接服务端，请确认后端已启动')
    return Promise.reject(Object.assign(new Error(msg), { status }))
  }
)

const httpApi = {
  login: (payload) => http.post('/auth/login', payload),
  register: (payload) => http.post('/auth/register', payload),
  me: () => http.get('/auth/me'),
  logout: () => http.post('/auth/logout'),

  meta: () => http.get('/meta'),
  searchKb: (q, pos, limit = 5) => http.get('/kb/search', { params: { q, pos, limit } }),
  units: (pos) => http.get('/kb/units', { params: { pos } }),
  unit: (id) => http.get(`/kb/units/${id}`),

  /** 题库中心：按岗位筛题；单题详情含评分要点、答题骨架与可能追问。 */
  questions: (pos) => http.get('/kb/questions', { params: { pos } }),
  question: (id) => http.get(`/kb/questions/${id}`),

  start: (payload) => http.post('/sessions', payload),
  session: (id) => http.get(`/sessions/${id}`),
  answer: (id, payload) => http.post(`/sessions/${id}/answers`, payload),
  finish: (id) => http.post(`/sessions/${id}/finish`),
  report: (id) => http.get(`/sessions/${id}/report`),
  retrain: (id, count = 4) => http.post(`/sessions/${id}/retrain`, null, { params: { count } }),
  history: (page = 0, size = 8) => http.get('/sessions', { params: { page, size } }),
  remove: (id) => http.delete(`/sessions/${id}`),

  /** 能力成长分析：总览 / 六维雷达 / 成长曲线 / 弱项聚合。 */
  statsOverview: () => http.get('/stats/overview'),
  statsRadar: () => http.get('/stats/radar'),
  statsTrend: (limit = 12) => http.get('/stats/trend', { params: { limit } }),
  statsWeakness: () => http.get('/stats/weakness'),
  /** 考点掌握度（BKT 简化模型）与目标达成预测（线性回归）。 */
  statsMastery: () => http.get('/stats/mastery'),
  statsForecast: () => http.get('/stats/forecast'),

  /** 管理员：跨学员汇总与明细。非管理员调用返回 403。 */
  adminOverview: (biz = 'all') => http.get('/admin/overview', { params: { biz } }),
  adminSessions: (biz = 'all', limit = 30) => http.get('/admin/sessions', { params: { biz, limit } }),
  adminSessionDetail: (id) => http.get(`/admin/sessions/${id}`),
  /** 用户管理：全部账号及训练概况。 */
  adminUsers: () => http.get('/admin/users'),

  /** 选岗追问：带 positionId 围绕该岗提问，不带则给跨岗位比较建议。 */
  adviceAsk: (payload) => http.post('/advice/ask', payload),
  /** 个人资料：昵称、业务线（多业务切换）。 */
  updateProfile: (payload) => http.post('/auth/profile', payload),

  /** 面试官视角模式：开局 / 提问 / 换题 / 收卷。focusTag 非空进入专项盘问（v2.4）。 */
  interviewerStart: (positionId, qCount = 3, focusTag = null) =>
    http.post('/interviewer/start', { positionId: positionId || null, qCount, focusTag }),
  interviewerAsk: (id, question) => http.post(`/interviewer/${id}/ask`, { question }),
  interviewerNext: (id) => http.post(`/interviewer/${id}/next`),
  interviewerFinish: (id) => http.post(`/interviewer/${id}/finish`),
  interviewerLoopholes: () => http.get('/interviewer/loopholes'),

  /** 管理端 v2.4：删除学员账号（级联清理）/ 学员漏洞生命周期视图。 */
  adminDeleteUser: (id) => http.delete(`/admin/users/${id}`),
  adminUserLoopholes: (id) => http.get(`/admin/users/${id}/loopholes`),

  /** 错题本：同步 / 列表 / 汇总 / 标记掌握。 */
  mistakesSync: () => http.post('/mistakes/sync'),
  mistakesList: (mastered = null, pos = '') =>
    http.get('/mistakes', { params: { mastered: mastered ?? undefined, pos: pos || undefined } }),
  mistakesSummary: () => http.get('/mistakes/summary'),
  mistakesMaster: (id, mastered = true) => http.post(`/mistakes/${id}/master`, { mastered }),

  /** 训练目标：设置 / 列表 / 总进度 / 删除。 */
  goalsSave: (payload) => http.post('/goals', payload),
  goalsList: () => http.get('/goals'),
  goalsProgress: () => http.get('/goals/progress'),
  goalsDelete: (id) => http.delete(`/goals/${id}`),

  /** 学习笔记。 */
  notesAdd: (payload) => http.post('/notes', payload),
  notesList: () => http.get('/notes'),
  notesDelete: (id) => http.delete(`/notes/${id}`),

  /** 每日打卡。 */
  checkin: () => http.post('/checkins'),
  checkinStatus: () => http.get('/checkins'),

  /** 修改密码。 */
  changePassword: (oldPassword, newPassword) => http.post('/auth/password', { oldPassword, newPassword }),

  /** 逐轮对话与审计卡导出。 */
  transcript: (id) => http.get(`/sessions/${id}/transcript`),
  exportCard: (id) => http.get(`/sessions/${id}/export`),

  /** 用户反馈与管理端反馈列表。 */
  feedbackSubmit: (payload) => http.post('/feedback', payload),
  adminFeedback: () => http.get('/admin/feedback'),
  adminFeedbackHandle: (id, payload) => http.put(`/admin/feedback/${id}`, payload),
  adminUserStatus: (id, enabled) => http.put(`/admin/users/${id}/status`, { enabled }),
  adminResetPassword: (id) => http.put(`/admin/users/${id}/password`),
  adminAudit: () => http.get('/admin/audit'),
  adminRemindGoal: (id, message) => http.put(`/admin/goals/${id}/remind`, { message }),
  adminSessionsCsv: (biz = 'all') => http.get('/admin/sessions.csv', { params: { biz }, responseType: 'blob' }),
  adminUsersCsv: () => http.get('/admin/users.csv', { responseType: 'blob' }),
  myFeedback: () => http.get('/feedback/mine'),
  adminDims: () => http.get('/admin/dims'),
  adminGoals: () => http.get('/admin/goals'),

  /** 简历上传：multipart，交给 axios 自动生成 boundary，不要手写 Content-Type。 */
  resumeParse: (file) => {
    const fd = new FormData()
    fd.append('file', file)
    return http.post('/resume/parse', fd)
  },
  /** PDF 或图片简历的兜底：把正文粘贴进来，走同一套分析。 */
  resumeText: (text, fileName = '粘贴的文本') => http.post('/resume/parse-text', { text, fileName })
}

export const api = OFFLINE ? offlineApi : httpApi

/** 健康检查走 actuator，不在 /api 下，所以单独发一次请求。 */
export async function ping() {
  if (OFFLINE) return offlinePing()
  const root = FILE_MODE ? 'http://localhost:8080' : ''
  try {
    const res = await axios.get(`${root}/actuator/health`, { timeout: 4000 })
    return res.data?.status === 'UP'
  } catch {
    return false
  }
}

export default api
