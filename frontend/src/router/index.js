import { createRouter, createWebHashHistory } from 'vue-router'
import { useAuthStore } from '../stores/auth'

/**
 * 用 hash 路由：构建产物既能被 Spring Boot 托管，
 * 也能直接用 file:// 双击打开，不需要服务端 rewrite。
 */
const routes = [
  { path: '/login', name: 'login', component: () => import('../views/LoginView.vue'), meta: { public: true, bare: true } },
  { path: '/', name: 'home', component: () => import('../views/HomeView.vue') },
  { path: '/setup', name: 'setup', component: () => import('../views/SetupView.vue') },
  { path: '/bank', name: 'bank', component: () => import('../views/BankView.vue') },
  { path: '/room/:id', name: 'room', component: () => import('../views/RoomView.vue'), meta: { dark: true } },
  { path: '/interviewer', name: 'interviewer', component: () => import('../views/InterviewerView.vue') },
  { path: '/mistakes', name: 'mistakes', component: () => import('../views/MistakesView.vue') },
  { path: '/report/:id', name: 'report', component: () => import('../views/ReportView.vue') },
  { path: '/history', name: 'history', component: () => import('../views/HistoryView.vue') },
  { path: '/stats', name: 'stats', component: () => import('../views/StatsView.vue') },
  { path: '/about', name: 'about', component: () => import('../views/AboutView.vue') },
  { path: '/review', name: 'review', component: () => import('../views/ReviewView.vue') },
  { path: '/quality', name: 'quality', component: () => import('../views/QualityView.vue') },
  { path: '/admin', name: 'admin', component: () => import('../views/AdminView.vue'), meta: { requiresAdmin: true } },
  { path: '/:pathMatch(.*)*', redirect: '/' }
]

const router = createRouter({
  history: createWebHashHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 })
})

/** 未登录一律去登录页，登录后回到原来想去的地址。 */
router.beforeEach(async (to) => {
  const auth = useAuthStore()

  if (!auth.ready) await auth.restore()

  if (to.meta.public) {
    if (auth.loggedIn && to.name === 'login') return { path: '/' }
    return true
  }

  if (!auth.loggedIn) {
    return { name: 'login', query: to.fullPath === '/' ? {} : { redirect: to.fullPath } }
  }

  if (to.meta.requiresAdmin && !auth.isAdmin) {
    return { name: 'home' }
  }

  return true
})

export default router
