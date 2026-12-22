<template>
  <div class="auth">
    <!-- 左：品牌面 -->
    <aside class="auth-art">
      <div class="art-grid" />
      <div class="art-top">
        <span class="art-mark" v-html="MARK" />
        <span class="art-name"><b>面鉴</b><i>MockLens</i></span>
      </div>

      <div class="art-body">
        <p class="art-kicker">AI 模拟面试 · 能力诊断</p>
        <h1>把每一次开口，<br />变成可复盘的证据。</h1>
        <p class="art-desc">
          不是给一个笼统的分数，而是把每个结论指回你的原话——
          哪一句答对了、哪一层没讲到、下一题该往哪补。
        </p>
        <ul class="art-list">
          <li><b>六个维度</b>逐题拆解，命中与缺失都落在具体要点上</li>
          <li><b>动态追问</b>按你的回答继续深挖，最多两轮，答得好会提前换题</li>
          <li><b>训练档案</b>保留每场记录，看得见曲线怎么走</li>
        </ul>
      </div>

      <div class="art-foot">
        <span>Spring Boot 3 · Vue 3</span>
        <span>{{ OFFLINE ? '在线体验版' : '本地部署' }}</span>
      </div>
    </aside>

    <!-- 右：表单 -->
    <main class="auth-main">
      <div class="card">
        <div class="tabs">
          <button :class="{ on: mode === 'login' }" @click="switchMode('login')">登录</button>
          <button :class="{ on: mode === 'register' }" @click="switchMode('register')">注册</button>
          <span class="tab-ink" :style="{ transform: mode === 'login' ? 'translateX(0)' : 'translateX(100%)' }" />
        </div>

        <h2>{{ mode === 'login' ? '欢迎回来' : '创建一个账号' }}</h2>
        <p class="sub">
          {{ mode === 'login'
            ? '登录后继续你的训练，历史记录与成长曲线都在这里。'
            : '账号仅用于区分训练记录，不需要手机号或邮箱。' }}
        </p>

        <form @submit.prevent="submit">
          <label class="field">
            <span>账号</span>
            <input
              v-model.trim="form.username"
              autocomplete="username"
              maxlength="20"
              placeholder="3–20 位字母、数字或下划线"
              @input="error = ''"
            />
          </label>

          <label v-if="mode === 'register'" class="field">
            <span>昵称<em>可选</em></span>
            <input v-model.trim="form.nickname" maxlength="16" placeholder="报告里显示的名字，默认同账号" />
          </label>

          <label class="field">
            <span>密码</span>
            <div class="pwd">
              <input
                v-model="form.password"
                :type="show ? 'text' : 'password'"
                :autocomplete="mode === 'login' ? 'current-password' : 'new-password'"
                maxlength="32"
                placeholder="6–32 位"
                @input="error = ''"
              />
              <button type="button" class="eye" :title="show ? '隐藏' : '显示'" @click="show = !show">
                {{ show ? '隐藏' : '显示' }}
              </button>
            </div>
          </label>

          <p v-if="error" class="err">{{ error }}</p>

          <button class="btn btn-primary btn-lg btn-block" type="submit" :disabled="busy">
            {{ busy ? (mode === 'login' ? '登录中…' : '创建中…') : (mode === 'login' ? '登录' : '注册并登录') }}
          </button>
        </form>

        <div v-if="mode === 'login'" class="demo">
          <span>演示账号</span>
          <button type="button" @click="fillDemo">学员 demo / 123456</button>
          <button type="button" @click="fillAdmin">管理员 admin / Admin@123456</button>
          <i>点一下自动填入</i>
        </div>

        <div v-if="mode === 'register'" class="reg-extra">
          <label class="field">
            <span>业务线</span>
            <select v-model="form.bizLine">
              <option value="personal">个人练习</option>
              <option value="campus">校园实训</option>
              <option value="enterprise">企业招聘</option>
            </select>
          </label>
          <label class="field">
            <span>账号类型</span>
            <select v-model="form.role">
              <option value="student">学员（仅本人数据）</option>
              <option value="admin">管理员（需邀请码）</option>
            </select>
          </label>
          <label v-if="form.role === 'admin'" class="field">
            <span>管理员邀请码</span>
            <input v-model.trim="form.adminCode" placeholder="演示码：MOCKLENS-ADMIN-2026" />
          </label>
        </div>

        <p class="foot">
          <template v-if="OFFLINE">在线体验版：账号与记录都保存在本机浏览器，换设备不会同步。</template>
          <template v-else>密码用 PBKDF2 加盐派生后存储，服务端不保存明文。</template>
        </p>
      </div>
    </main>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '../stores/auth'
import { OFFLINE } from '../api'

const MARK = `<svg viewBox="0 0 32 32" fill="none" aria-hidden="true">
  <rect x="2.5" y="4" width="27" height="24" rx="6" stroke="currentColor" stroke-width="2"/>
  <path d="M9 11.5v9M14 11.5v9M19 11.5v9" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>
  <circle cx="24" cy="16" r="2.2" fill="currentColor"/>
</svg>`

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()

const mode = ref('login')
const busy = ref(false)
const show = ref(false)
const error = ref('')
const form = reactive({ username: '', nickname: '', password: '', role: 'student', bizLine: 'personal', adminCode: '' })

function switchMode(next) {
  if (busy.value) return
  mode.value = next
  error.value = ''
}

function fillDemo() {
  mode.value = 'login'
  form.username = 'demo'
  form.password = '123456'
  error.value = ''
}

function fillAdmin() {
  mode.value = 'login'
  form.username = 'admin'
  form.password = 'Admin@123456'
  error.value = ''
}

function validate() {
  if (!/^[A-Za-z0-9_]{3,20}$/.test(form.username)) return '账号需为 3–20 位字母、数字或下划线'
  if (form.password.length < 6 || form.password.length > 32) return '密码长度需为 6–32 位'
  if (mode.value === 'register' && form.nickname.length > 16) return '昵称最多 16 个字'
  return ''
}

async function submit() {
  if (busy.value) return
  const bad = validate()
  if (bad) {
    error.value = bad
    return
  }

  busy.value = true
  error.value = ''
  try {
    if (mode.value === 'login') await auth.login(form.username, form.password)
    else await auth.register(form.username, form.nickname, form.password, {
      role: form.role, bizLine: form.bizLine, adminCode: form.adminCode
    })
    // 管理员默认进管理后台，学员进首页；带 redirect 参数时以参数为准
    const back = typeof route.query.redirect === 'string'
      ? route.query.redirect
      : (auth.isAdmin ? '/admin' : '/')
    await router.replace(back.startsWith('/') ? back : '/')
  } catch (e) {
    error.value = e.message || '操作失败，请稍后重试'
  } finally {
    busy.value = false
  }
}
</script>

<style scoped>
.auth {
  min-height: 100vh;
  display: grid;
  grid-template-columns: 1.05fr 1fr;
  background: var(--bg);
}

/* ---------- 左侧 ---------- */
.auth-art {
  position: relative;
  overflow: hidden;
  padding: 44px 56px 36px;
  display: flex;
  flex-direction: column;
  color: #E8EEF8;
  background:
    radial-gradient(720px 420px at 12% 8%, rgba(43, 92, 230, 0.42), transparent 62%),
    radial-gradient(560px 420px at 88% 92%, rgba(14, 159, 110, 0.22), transparent 60%),
    #0C1420;
}
.art-grid {
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(rgba(255, 255, 255, 0.05) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255, 255, 255, 0.05) 1px, transparent 1px);
  background-size: 44px 44px;
  mask-image: radial-gradient(circle at 30% 20%, #000 0%, transparent 78%);
}
.art-top,
.art-body,
.art-foot {
  position: relative;
}
.art-top {
  display: flex;
  align-items: center;
  gap: 10px;
}
.art-mark {
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  color: #9DB8FF;
}
.art-mark :deep(svg) {
  width: 34px;
  height: 34px;
}
.art-name b {
  font-size: 18px;
  letter-spacing: 1px;
}
.art-name i {
  margin-left: 6px;
  font-style: normal;
  font-size: 12.5px;
  letter-spacing: 1.6px;
  text-transform: uppercase;
  color: #7E93B5;
}

.art-body {
  margin-top: auto;
  max-width: 460px;
}
.art-kicker {
  font-size: 12.5px;
  letter-spacing: 3px;
  color: #7E93B5;
  margin-bottom: 18px;
}
.art-body h1 {
  font-size: 38px;
  line-height: 1.42;
  font-weight: 700;
  letter-spacing: 0.5px;
}
.art-desc {
  margin-top: 20px;
  font-size: 14.5px;
  line-height: 2;
  color: #A9BAD3;
}
.art-list {
  margin-top: 28px;
  display: grid;
  gap: 12px;
}
.art-list li {
  position: relative;
  padding-left: 18px;
  font-size: 13.5px;
  color: #C3D2E8;
}
.art-list li::before {
  content: '';
  position: absolute;
  left: 0;
  top: 9px;
  width: 6px;
  height: 6px;
  border-radius: 2px;
  background: #5B84F0;
}
.art-list b {
  color: #EAF1FF;
  margin-right: 4px;
}

.art-foot {
  margin-top: 48px;
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  letter-spacing: 1px;
  color: #64789A;
  border-top: 1px solid rgba(255, 255, 255, 0.08);
  padding-top: 16px;
}

/* ---------- 右侧 ---------- */
.auth-main {
  display: grid;
  place-items: center;
  padding: 40px 32px;
}
.card {
  width: 100%;
  max-width: 392px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 20px;
  padding: 30px 32px 26px;
  box-shadow: var(--sh-lg);
}

.tabs {
  position: relative;
  display: grid;
  grid-template-columns: 1fr 1fr;
  background: #F1F4F9;
  border-radius: 10px;
  padding: 4px;
  margin-bottom: 26px;
}
.tabs button {
  position: relative;
  z-index: 1;
  height: 34px;
  font-size: 13.5px;
  font-weight: 600;
  color: var(--muted);
  background: none;
  border: 0;
  cursor: pointer;
  transition: color 0.2s;
}
.tabs button.on {
  color: var(--ink);
}
.tab-ink {
  position: absolute;
  z-index: 0;
  top: 4px;
  left: 4px;
  width: calc(50% - 4px);
  height: 34px;
  border-radius: 8px;
  background: #fff;
  box-shadow: 0 1px 3px rgba(20, 35, 60, 0.1);
  transition: transform 0.22s ease;
}

.card h2 {
  font-size: 23px;
  letter-spacing: 0.3px;
}
.sub {
  margin: 10px 0 24px;
  font-size: 13px;
  line-height: 1.8;
  color: var(--muted);
}

.field {
  display: block;
  margin-bottom: 16px;
}
.field > span {
  display: block;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ink-2);
  margin-bottom: 7px;
}
.field em {
  font-style: normal;
  font-weight: 400;
  color: var(--muted);
  margin-left: 6px;
}
.field input {
  width: 100%;
  height: 44px;
  padding: 0 13px;
  font-size: 14px;
  color: var(--ink);
  background: #FBFCFE;
  border: 1px solid var(--line);
  border-radius: 10px;
  outline: none;
  transition: border-color 0.18s, background 0.18s, box-shadow 0.18s;
}
.field input:focus {
  background: #fff;
  border-color: var(--primary);
  box-shadow: 0 0 0 3px rgba(43, 92, 230, 0.12);
}
.field input::placeholder {
  color: #A6B2C2;
}

.pwd {
  position: relative;
}
.pwd input {
  padding-right: 62px;
}
.eye {
  position: absolute;
  right: 6px;
  top: 6px;
  height: 32px;
  padding: 0 10px;
  font-size: 12px;
  color: var(--muted);
  background: none;
  border: 0;
  cursor: pointer;
}
.eye:hover {
  color: var(--primary);
}

.err {
  margin: -4px 0 12px;
  padding: 9px 12px;
  font-size: 12.5px;
  color: #B3261E;
  background: #FDECEA;
  border: 1px solid #F7C9C4;
  border-radius: 8px;
}

.card .btn-block {
  margin-top: 6px;
}

.demo {
  margin-top: 18px;
  padding: 11px 12px;
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
  color: var(--muted);
  background: #F7F9FC;
  border: 1px dashed var(--line);
  border-radius: 10px;
}
.demo button {
  padding: 3px 9px;
  font-size: 12.5px;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  color: var(--primary);
  background: #fff;
  border: 1px solid #C9D8FB;
  border-radius: 6px;
  cursor: pointer;
}
.demo button:hover {
  background: var(--primary-l);
}
.demo i {
  margin-left: auto;
  font-style: normal;
  color: #A6B2C2;
}
.demo { flex-wrap: wrap; }
.reg-extra {
  margin-top: 4px;
  display: grid;
  gap: 12px;
}
.reg-extra select {
  width: 100%;
  padding: 10px 12px;
  font-size: 14px;
  color: var(--ink);
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
  outline: none;
}
.reg-extra select:focus {
  border-color: var(--primary);
}

.foot {
  margin-top: 18px;
  font-size: 11.8px;
  line-height: 1.75;
  color: #98A5B7;
  text-align: center;
}

@media (max-width: 900px) {
  .auth {
    grid-template-columns: 1fr;
  }
  .auth-art {
    display: none;
  }
  .auth-main {
    padding: 28px 18px;
  }
}
</style>
