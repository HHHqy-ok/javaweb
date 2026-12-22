<template>
  <div class="admin-page">
    <section class="hero">
      <div class="hero-in">
        <span class="eyebrow">ADMIN CONSOLE · 多业务运营视角</span>
        <h1>管理控制台</h1>
        <p>管理端只做运营视角的工作：跨账号数据汇总、场次明细查看与账号治理。选岗、答题、评分、错题本等训练功能都在学员端完成，两端互不混杂。这里的数据只读复用各场报告里已固化的评分，不重新算分、不改口径。</p>
        <div class="hero-tags">
          <span>校园实训</span><span>企业招聘</span><span>个人练习</span>
        </div>
      </div>
    </section>

    <div class="wrap">
      <div v-if="denied" class="denied">当前账号不是管理员，无法查看此页。</div>
      <div v-else-if="error" class="denied">{{ error }}</div>
      <template v-else>
        <!-- 标签页导航：数据总览 / 场次明细 / 用户管理 -->
        <div class="tabs">
          <button v-for="t in tabs" :key="t.v" :class="{ on: tab === t.v }" @click="switchTab(t.v)">{{ t.t }}</button>
        </div>

        <template v-if="tab === 'overview'">
        <section class="panel">
          <div class="ph-row">
            <h3 class="ph"><span>01</span>全局概览</h3>
            <div class="filters">
              <button v-for="b in filters" :key="b.v" :class="{ on: biz === b.v }" @click="switchBiz(b.v)">{{ b.t }}</button>
            </div>
          </div>
          <div v-if="loading" class="loading">正在读取汇总数据…</div>
          <div v-else class="kpis">
            <div class="kpi"><b>{{ ov.userCount || 0 }}</b><span>注册账号</span><i>其中管理员 {{ ov.adminCount || 0 }}</i></div>
            <div class="kpi"><b>{{ ov.finishedCount || 0 }}</b><span>已完成场次</span><i>进行中 {{ ov.runningCount || 0 }}</i></div>
            <div class="kpi"><b>{{ ov.avgTotal || 0 }}</b><span>平均总分</span><i>六维均分见下</i></div>
            <div class="kpi"><b>{{ ov.activeDays || 0 }}</b><span>活跃天数</span><i>近 7 天 {{ ov.recent7 || 0 }} 场</i></div>
          </div>
        </section>

        <section class="panel" v-if="!loading">
          <h3 class="ph"><span>02</span>业务线与场次分布</h3>
          <div class="two-col">
            <div>
              <h4>业务线分布</h4>
              <div class="bar-row" v-for="(v, k) in ov.bizDist || {}" :key="k">
                <span class="bar-label">{{ bizName(k) }}</span>
                <div class="bar-track"><div class="bar-fill" :style="{ width: pct(v, ov.finishedCount) + '%' }" /></div>
                <b>{{ v }}</b>
              </div>
            </div>
            <div>
              <h4>岗位热度 TOP</h4>
              <div class="bar-row" v-for="(v, k) in firstEntries(ov.posDist, 5)" :key="k">
                <span class="bar-label">{{ k }}</span>
                <div class="bar-track"><div class="bar-fill alt" :style="{ width: pct(v, ov.finishedCount) + '%' }" /></div>
                <b>{{ v }}</b>
              </div>
            </div>
          </div>
        </section>

        <section class="panel" v-if="!loading">
          <h3 class="ph"><span>03</span>六维平均能力</h3>
          <div class="dims">
            <div class="dim" v-for="d in dimList" :key="d.key">
              <span class="dim-n">{{ d.name }}</span>
              <div class="dim-track"><div class="dim-fill" :style="{ width: (d.v || 0) + '%' }" /></div>
              <b>{{ d.v || 0 }}</b>
            </div>
          </div>
        </section>

        <section class="panel" v-if="!loading">
          <h3 class="ph"><span>04</span>活跃学员</h3>
          <table class="grid">
            <thead><tr><th>学员</th><th>场次</th><th>平均分</th></tr></thead>
            <tbody>
              <tr v-for="r in ov.topLearners || []" :key="r.owner">
                <td>{{ r.nickname }}</td><td>{{ r.count }}</td><td>{{ r.avg }}</td>
              </tr>
              <tr v-if="!(ov.topLearners || []).length"><td colspan="3" class="empty">暂无已完成场次</td></tr>
            </tbody>
          </table>
        </section>
        </template>

        <section class="panel" v-else-if="tab === 'sessions' && !loading">
          <h3 class="ph"><span>05</span>最近场次明细</h3>
          <p class="ph-note">跨账号汇总的最近 30 场训练——只读查看，不参与任何评分与干预。</p>
          <div class="table-scroll">
            <table class="grid">
              <thead><tr><th>学员</th><th>岗位</th><th>业务线</th><th>来源</th><th>强度</th><th>总分</th><th>等级</th></tr></thead>
              <tbody>
                <tr v-for="s in rows" :key="s.id">
                  <td>{{ s.nickname }}</td><td>{{ s.positionName }}</td>
                  <td>{{ bizName(s.bizLine) }}</td><td>{{ sourceName(s.source) }}</td>
                  <td>{{ levelName(s.level) }}</td><td>{{ s.total }}</td><td>{{ s.grade }}</td>
                </tr>
                <tr v-if="!rows.length"><td colspan="7" class="empty">暂无数据</td></tr>
              </tbody>
            </table>
          </div>
        </section>

        <section class="panel" v-else-if="tab === 'users' && !loading">
          <h3 class="ph"><span>06</span>用户管理</h3>
          <p class="ph-note">全部账号及训练概况，按完成场次降序——运营方据此判断平台使用情况与谁需要跟进辅导。</p>
          <div class="table-scroll">
            <table class="grid">
              <thead><tr><th>账号</th><th>昵称</th><th>角色</th><th>业务线</th><th>注册时间</th><th>最近登录</th><th>场次</th><th>最高分</th><th>平均分</th></tr></thead>
              <tbody>
                <tr v-for="u in users" :key="u.id">
                  <td>{{ u.username }}</td><td>{{ u.nickname || '—' }}</td>
                  <td><span class="role" :class="u.role">{{ u.role === 'admin' ? '管理员' : '学员' }}</span></td>
                  <td>{{ bizName(u.bizLine) }}</td>
                  <td>{{ shortTime(u.createdAt) }}</td><td>{{ u.lastLoginAt ? shortTime(u.lastLoginAt) : '从未登录' }}</td>
                  <td>{{ u.sessionCount }}</td><td>{{ u.best || '—' }}</td><td>{{ u.avg || '—' }}</td>
                </tr>
                <tr v-if="!users.length"><td colspan="9" class="empty">暂无账号</td></tr>
              </tbody>
            </table>
          </div>
        </section>
      </template>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, OFFLINE } from '../api'
import { useAuthStore } from '../stores/auth'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const biz = ref('all')
const ov = ref({})
const rows = ref([])
const users = ref([])
const loading = ref(true)
const denied = ref(false)
const error = ref('')

/** 三个管理端标签页：数据总览 / 场次明细 / 用户管理 */
const tabs = [
  { v: 'overview', t: '数据总览' },
  { v: 'sessions', t: '场次明细' },
  { v: 'users', t: '用户管理' }
]
const tab = ref('overview')

/** 顶栏"用户管理"通过 /admin?tab=users 进入，这里跟随路由同步 */
function syncTabFromRoute() {
  const q = route.query.tab
  if (q === 'sessions' || q === 'users') tab.value = q
}
function switchTab(v) {
  tab.value = v
  if (route.query.tab !== v) router.replace({ query: v === 'overview' ? {} : { tab: v } })
}

const filters = [
  { v: 'all', t: '全部' },
  { v: 'campus', t: '校园实训' },
  { v: 'enterprise', t: '企业招聘' },
  { v: 'personal', t: '个人练习' }
]

const dimNames = { tech: '专业准确度', depth: '思考深度', logic: '逻辑严谨性', expr: '表达清晰度', comm: '沟通应变', match: '岗位匹配度' }
const dimList = computed(() => Object.entries(dimNames).map(([key, name]) => ({ key, name, v: ov.value.avgDims?.[key] })))

function firstEntries(obj, n) {
  return Object.entries(obj || {}).slice(0, n)
}
function pct(v, total) {
  return total ? Math.round(v * 100 / total) : 0
}
function bizName(id) {
  return { campus: '校园实训', enterprise: '企业招聘', personal: '个人练习' }[id] || id || '—'
}
function sourceName(s) {
  return { manual: '选岗', resume: '简历推荐', weak: '弱项专练', bank: '题库指定' }[s] || s || '—'
}
function levelName(l) {
  return { basic: '基础', standard: '标准', pressure: '压力' }[l] || l || '—'
}
function shortTime(ts) {
  if (!ts) return '—'
  const d = new Date(ts)
  return `${d.getMonth() + 1}-${String(d.getDate()).padStart(2, '0')} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
}

async function load() {
  if (OFFLINE) {
    denied.value = true
    loading.value = false
    return
  }
  if (!auth.isAdmin) {
    denied.value = true
    loading.value = false
    return
  }
  loading.value = true
  error.value = ''
  try {
    const [o, s, u] = await Promise.all([
      api.adminOverview(biz.value),
      api.adminSessions(biz.value, 30),
      api.adminUsers()
    ])
    ov.value = o
    rows.value = s.items || []
    users.value = u.items || []
  } catch (e) {
    error.value = e?.message || '读取汇总失败'
  } finally {
    loading.value = false
  }
}
function switchBiz(v) {
  biz.value = v
  load()
}

syncTabFromRoute()
watch(() => route.query.tab, syncTabFromRoute)
onMounted(load)
</script>

<style scoped>
.admin-page { min-height: 100vh; background: #f6f8fb; color: #1b2330; }
.hero { background: linear-gradient(135deg, #2b1a3d, #6d3b8e); color: #fff; padding: 52px 20px 38px; }
.hero-in { max-width: 1100px; margin: 0 auto; }
.eyebrow { font-size: 12px; letter-spacing: .16em; color: #d6b8ee; }
h1 { margin: 10px 0 14px; font-size: 34px; }
.hero p { max-width: 780px; line-height: 1.8; color: #eadcf4; margin: 0 0 18px; }
.hero-tags { display: flex; gap: 8px; flex-wrap: wrap; }
.hero-tags span { border: 1px solid rgba(255,255,255,.35); border-radius: 20px; padding: 4px 14px; font-size: 12px; }
.wrap { max-width: 1100px; margin: 0 auto; padding: 24px 20px 60px; }
.tabs { display: flex; gap: 8px; margin-bottom: 20px; }
.tabs button {
  border: 1px solid #DFCBEF; background: #fff; color: #6B5B7A; border-radius: 10px;
  padding: 9px 22px; font-size: 14px; font-weight: 600; cursor: pointer; transition: .15s;
}
.tabs button:hover { border-color: #6D3B8E; color: #5B2A80; }
.tabs button.on { background: #6D3B8E; color: #fff; border-color: #6D3B8E; box-shadow: 0 4px 14px rgba(109,59,142,.25); }
.denied { background: #fff4e8; border: 1px solid #ffd7a8; color: #9a5b00; padding: 16px; border-radius: 10px; }
.panel { background: #fff; border: 1px solid #e3e9f0; border-radius: 14px; padding: 22px; margin-bottom: 20px; }
.ph-row { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.ph { margin: 0 0 16px; font-size: 17px; color: #5b2a80; }
.ph span { display: inline-block; background: #6d3b8e; color: #fff; font-size: 12px; border-radius: 6px; padding: 2px 7px; margin-right: 8px; }
.filters { display: flex; gap: 6px; flex-wrap: wrap; margin-bottom: 12px; }
.filters button { border: 1px solid #d8d0e4; background: #fff; color: #6b5b7a; border-radius: 18px; padding: 5px 14px; font-size: 13px; cursor: pointer; }
.filters button.on { background: #6d3b8e; color: #fff; border-color: #6d3b8e; }
.loading { color: #8895a6; font-size: 13px; padding: 20px 0; }
.kpis { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: 14px; }
.kpi { background: #faf7fd; border: 1px solid #ede4f5; border-radius: 12px; padding: 16px; }
.kpi b { display: block; font-size: 28px; color: #5b2a80; }
.kpi span { display: block; color: #41546d; font-size: 13px; margin-top: 4px; }
.kpi i { display: block; color: #96a3b4; font-size: 11px; font-style: normal; margin-top: 6px; }
.two-col { display: grid; grid-template-columns: 1fr 1fr; gap: 28px; }
.two-col h4 { margin: 0 0 12px; font-size: 14px; color: #41546d; }
.bar-row { display: grid; grid-template-columns: 90px 1fr 30px; gap: 8px; align-items: center; margin-bottom: 9px; font-size: 12px; }
.bar-label { color: #57657a; }
.bar-track { background: #eef1f5; height: 10px; border-radius: 6px; overflow: hidden; }
.bar-fill { height: 100%; background: #6d3b8e; border-radius: 6px; }
.bar-fill.alt { background: #2b5ce6; }
.dims { display: grid; gap: 10px; }
.dim { display: grid; grid-template-columns: 90px 1fr 34px; gap: 10px; align-items: center; font-size: 13px; }
.dim-n { color: #57657a; }
.dim-track { background: #eef1f5; height: 12px; border-radius: 6px; overflow: hidden; }
.dim-fill { height: 100%; background: linear-gradient(90deg, #6d3b8e, #2b5ce6); border-radius: 6px; }
.table-scroll { overflow-x: auto; }
.grid { width: 100%; border-collapse: collapse; font-size: 13px; }
.grid th, .grid td { border-bottom: 1px solid #edf1f5; padding: 10px 8px; text-align: left; }
.grid th { background: #faf7fd; color: #5b2a80; font-weight: 600; }
.empty { color: #96a3b4; text-align: center; padding: 20px; }
.ph-note { margin: -8px 0 14px; font-size: 12.5px; color: #8895a6; }
.role { border-radius: 999px; padding: 2px 10px; font-size: 12px; }
.role.admin { background: #f3e9fb; color: #6d3b8e; border: 1px solid #d9c4ec; }
.role.student { background: #edf2fe; color: #2b5ce6; border: 1px solid #c9d8fb; }
@media (max-width: 760px) { .two-col { grid-template-columns: 1fr; } }
</style>
