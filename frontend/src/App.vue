<template>
  <div :class="{ 'room-mode': isRoom }">
    <header v-if="!isBare && !isRoom" class="topbar">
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
        <router-link v-if="auth.isAdmin" to="/admin" :class="{ on: route.name === 'admin' }">管理后台</router-link>
      </nav>
      <span class="status-chip" :class="statusCls" :title="statusTip"><i />{{ statusText }}</span>
      <div class="userbox">
        <span class="avatar">{{ auth.initial }}</span>
        <span class="uname">{{ auth.name }}</span>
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

const route = useRoute()
const router = useRouter()
const app = useAppStore()
const auth = useAuthStore()

const isRoom = computed(() => route.meta.dark === true)
const isBare = computed(() => route.meta.bare === true)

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
