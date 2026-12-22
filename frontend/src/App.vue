<template>
  <div :class="{ 'room-mode': isRoom }">
    <!-- 管理控制台顶栏：只出现于 /admin 区域，只放管理端功能 -->
    <header v-if="!isBare && !isRoom && isAdminArea" class="topbar admin-topbar">
      <router-link class="brand" to="/admin">
        <span class="brand-mark admin-mark" v-html="ADMIN_MARK" />
        <span class="brand-txt"><b>面鉴</b><i>Admin Console</i></span>
      </router-link>
      <nav class="nav">
        <router-link to="/admin" :class="{ on: route.name === 'admin' }">运营数据</router-link>
        <router-link to="/admin?tab=users" :class="{ on: route.query.tab === 'users' }">用户管理</router-link>
      </nav>
      <span class="console-chip">管理端</span>
      <div class="userbox">
        <span class="avatar admin-avatar">{{ auth.initial }}</span>
        <span class="uname">{{ auth.name }}</span>
        <button class="quit" type="button" title="退出登录" @click="signOut">退出</button>
      </div>
      <router-link class="btn btn-sm btn-ghost" to="/">进入学员端</router-link>
    </header>

    <!-- 学员端顶栏：不含任何管理功能；管理员在此区域仅以小入口形式回到管理后台 -->
    <header v-if="!isBare && !isRoom && !isAdminArea" class="topbar">
      <router-link class="brand" to="/">
        <span class="brand-mark" v-html="MARK" />
        <span class="brand-txt"><b>面鉴</b><i>MockLens</i></span>
      </router-link>
      <nav class="nav">
        <router-link to="/" :class="{ on: route.name === 'home' }">首页</router-link>
        <router-link to="/bank" :class="{ on: route.name === 'bank' }">题库</router-link>
        <router-link to="/interviewer" :class="{ on: route.name === 'interviewer' }">面试官模式</router-link>
        <router-link to="/mistakes" :class="{ on: route.name === 'mistakes' }">错题本</router-link>
        <router-link to="/history" :class="{ on: route.name === 'history' }">训练档案</router-link>
        <router-link to="/stats" :class="{ on: route.name === 'stats' }">能力成长</router-link>
        <router-link to="/about" :class="{ on: route.name === 'about' }">方法与边界</router-link>
        <router-link to="/quality" :class="{ on: route.name === 'quality' }">测试看板</router-link>
        <router-link to="/review" :class="{ on: route.name === 'review' }">评审与过程</router-link>
      </nav>
      <span class="status-chip" :class="statusCls" :title="statusTip"><i />{{ statusText }}</span>
      <div class="userbox">
        <span class="avatar">{{ auth.initial }}</span>
        <span class="uname">{{ auth.name }}</span>
        <router-link v-if="auth.isAdmin" class="admin-entry" to="/admin" title="进入管理后台">管理后台</router-link>
        <button class="quit" type="button" title="退出登录" @click="signOut">退出</button>
      </div>
      <router-link class="btn btn-sm btn-primary" to="/setup">开始面试</router-link>
    </header>

    <router-view v-slot="{ Component }">
      <component :is="Component" />
    </router-view>

    <footer v-if="!isBare && !isRoom" class="site-foot">
      <span>面鉴 MockLens · 面试训练与能力诊断</span>
      <span v-if="OFFLINE">Vue 3 · 在线体验版，评分与组卷在浏览器内运行</span>
      <span v-else>Spring Boot 3 + Vue 3 · 数据按账号隔离保存</span>
    </footer>
  </div>
</template>

<script setup>
import { computed, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAppStore } from './stores/app'
import { useAuthStore } from './stores/auth'
import { OFFLINE } from './api'

const MARK = `<svg viewBox="0 0 32 32" fill="none" aria-hidden="true">
  <rect x="2.5" y="4" width="27" height="24" rx="6" stroke="currentColor" stroke-width="2"/>
  <path d="M9 11.5v9M14 11.5v9M19 11.5v9" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>
  <circle cx="24" cy="16" r="2.2" fill="currentColor"/>
</svg>`

const ADMIN_MARK = `<svg viewBox="0 0 32 32" fill="none" aria-hidden="true">
  <path d="M6 26V12l10-6 10 6v14" stroke="currentColor" stroke-width="2" stroke-linejoin="round"/>
  <path d="M12 26v-7h8v7" stroke="currentColor" stroke-width="2" stroke-linejoin="round"/>
</svg>`

const route = useRoute()
const router = useRouter()
const app = useAppStore()
const auth = useAuthStore()

const isRoom = computed(() => route.meta.dark === true)
const isBare = computed(() => route.meta.bare === true)
/** /admin 区域使用管理控制台顶栏，其余区域使用学员端顶栏 */
const isAdminArea = computed(() => auth.isAdmin && route.path.startsWith('/admin'))

async function signOut() {
  await auth.logout()
  router.replace('/login')
}

const statusCls = computed(() => (app.online === null ? '' : app.online ? 'on' : 'off'))
const statusText = computed(() => {
  if (OFFLINE) return '在线体验'
  return app.online === null ? '连接中' : app.online ? '服务正常' : '未连接'
})
const statusTip = computed(() => {
  if (OFFLINE) return '在线体验版：组卷、评分与报告都在浏览器内完成，记录只保存在你本机'
  return app.online === false ? '无法连接 8080 端口，请先启动后端服务' : 'Spring Boot 服务与知识库已就绪'
})

let timer = null
onMounted(() => {
  app.checkOnline()
  timer = setInterval(() => app.checkOnline(), 30000)
})
onUnmounted(() => timer && clearInterval(timer))
</script>

<style>
.room-mode { background: #0B1119; }

/* ---------- 管理控制台顶栏（与学员端视觉区分：紫色系） ---------- */
.admin-topbar { background: linear-gradient(90deg, #F7F3FB, #FDFCFF); border-bottom: 1px solid #E3D5F1; }
.admin-mark { color: #6D3B8E !important; }
.admin-topbar .nav a.on { color: #5B2A80; background: #F1E7F9; }
.admin-topbar .userbox .avatar { background: linear-gradient(135deg, #6D3B8E, #9B5FC0); }
.console-chip {
  display: inline-flex; align-items: center; font-size: 11px; font-weight: 600;
  letter-spacing: .08em; color: #6D3B8E; background: #F1E7F9;
  border: 1px solid #DFCBEF; border-radius: 20px; padding: 4px 12px; white-space: nowrap;
}

/* 学员端里管理员的小入口：只是回管理后台的跳转，不占主导航 */
.admin-entry {
  font-size: 12px; color: #6D3B8E; background: #F1E7F9;
  border: 1px solid #DFCBEF; border-radius: 14px; padding: 2px 10px; white-space: nowrap;
}
.admin-entry:hover { background: #E7D8F3; }

/* 顶栏右侧的当前账号 */
.userbox{
  display:flex;align-items:center;gap:8px;padding:4px 4px 4px 6px;
  border:1px solid var(--line);border-radius:22px;background:#fff;
}
.userbox .avatar{
  width:26px;height:26px;border-radius:50%;display:grid;place-items:center;
  font-size:12px;font-weight:700;color:#fff;background:linear-gradient(135deg,#2B5CE6,#5B84F0);
}
.userbox .uname{font-size:13px;color:var(--ink-2);max-width:96px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.userbox .quit{
  border:0;background:none;font-size:12.5px;color:var(--muted);cursor:pointer;
  padding:0 8px 0 2px;
}
.userbox .quit:hover{color:var(--red)}

@media (max-width:1180px){
  .topbar{gap:16px;padding:0 20px}
  .status-chip{display:none}
}
@media (max-width:920px){
  .userbox .uname{display:none}
  .nav a{padding:7px 9px}
}
</style>
