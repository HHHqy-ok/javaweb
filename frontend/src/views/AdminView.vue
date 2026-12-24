<template>
  <div class="admin-page">
    <section class="admin-hero">
      <div class="hero-in">
        <span class="eyebrow">ADMIN CONSOLE · 多业务运营视角</span>
        <h1>管理控制台</h1>
        <div class="hero-tags">
          <span>校园实训</span><span>企业招聘</span><span>个人练习</span>
        </div>
      </div>
    </section>

    <div class="wrap">
      <div v-if="denied" class="denied">当前账号不是管理员，无法查看此页。</div>
      <div v-else-if="error" class="denied">{{ error }}</div>
      <template v-else>
        <!-- 标签页导航：数据总览 / 场次明细 / 用户管理 / 目标督办 / 反馈处理 / 审计日志 -->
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
          <div class="ph-row">
            <h3 class="ph"><span>05</span>最近场次明细</h3>
            <button class="detail-btn" @click="exportCsv('sessions')">导出 CSV</button>
          </div>
          <div class="table-scroll">
            <table class="grid">
              <thead><tr><th>学员</th><th>岗位</th><th>业务线</th><th>来源</th><th>强度</th><th>总分</th><th>等级</th><th>操作</th></tr></thead>
              <tbody>
                <tr v-for="s in rows" :key="s.id">
                  <td>{{ s.nickname }}</td><td>{{ s.positionName }}</td>
                  <td>{{ bizName(s.bizLine) }}</td><td>{{ sourceName(s.source) }}</td>
                  <td>{{ levelName(s.level) }}</td><td>{{ s.total }}</td><td>{{ s.grade }}</td>
                  <td><button class="detail-btn" @click="openDetail(s.id)">{{ detail?.id === s.id ? '收起' : '详情' }}</button></td>
                </tr>
                <tr v-if="!rows.length"><td colspan="8" class="empty">暂无数据</td></tr>
              </tbody>
            </table>
          </div>

          <!-- 只读下钻：单场固化报告 -->
          <div v-if="detail" class="detail">
            <div v-if="detailLoading" class="loading-inline">正在读取报告…</div>
            <template v-else>
              <div class="d-head">
                <b>{{ detail.nickname }}</b>
                <span>{{ detail.positionName }}</span>
                <span>{{ bizName(detail.bizLine) }} · {{ sourceName(detail.source) }} · {{ levelName(detail.level) }}</span>
                <span class="d-total">{{ detail.total }} 分 / {{ detail.grade }} 等级</span>
              </div>
              <div v-if="!detail.report" class="d-none">该场次暂无固化报告（可能未结算完成）。</div>
              <template v-else>
                <div class="d-dims">
                  <div class="dim" v-for="d in detail.report.dimRank || []" :key="d.key">
                    <span class="dim-n">{{ d.name }}</span>
                    <div class="dim-track"><div class="dim-fill" :style="{ width: (d.v || 0) + '%' }" /></div>
                    <b>{{ d.v }}</b>
                  </div>
                </div>
                <div class="d-sec" v-if="(detail.report.highlights || []).length">
                  <h4>回答亮点（学员原话摘录）</h4>
                  <div class="d-item" v-for="(h, i) in detail.report.highlights" :key="'h' + i">
                    <b>{{ h.q }}</b>
                    <p>“{{ h.quote }}”</p>
                    <small>覆盖 {{ h.cov }}% · 命中：{{ (h.hits || []).join('、') || '—' }}</small>
                  </div>
                </div>
                <div class="d-sec" v-if="(detail.report.weak || []).length">
                  <h4>薄弱环节</h4>
                  <div class="d-item" v-for="(w, i) in detail.report.weak" :key="'w' + i">
                    <b>{{ w.q }}</b>
                    <small>覆盖 {{ w.cov }}% · 缺失：{{ (w.missing || []).join('、') || '—' }}</small>
                  </div>
                </div>
                <div class="d-sec" v-if="(detail.report.evidence || []).length">
                  <h4>逐题证据</h4>
                  <div class="d-item" v-for="(e, i) in detail.report.evidence" :key="'e' + i">
                    <b>{{ e.q }}</b>
                    <small>{{ e.rounds }} 轮作答 · 覆盖 {{ e.cov }}%（{{ e.hitN }}/{{ e.allN }} 个要点）· 命中：{{ (e.hits || []).join('、') || '—' }} · 缺失：{{ (e.missing || []).join('、') || '—' }}</small>
                  </div>
                </div>
              </template>
            </template>
          </div>
        </section>

        <section class="panel" v-else-if="tab === 'users' && !loading">
          <div class="ph-row">
            <h3 class="ph"><span>06</span>用户管理</h3>
            <button class="detail-btn" @click="exportCsv('users')">导出 CSV</button>
          </div>
          <div class="table-scroll">
            <table class="grid">
              <thead><tr><th>账号</th><th>昵称</th><th>角色</th><th>业务线</th><th>状态</th><th>注册时间</th><th>最近登录</th><th>场次</th><th>最高分</th><th>平均分</th><th>操作</th></tr></thead>
              <tbody>
                <template v-for="u in users" :key="u.id">
                <tr>
                  <td>{{ u.username }}</td><td>{{ u.nickname || '—' }}</td>
                  <td><span class="role" :class="u.role">{{ u.role === 'admin' ? '管理员' : '学员' }}</span></td>
                  <td>{{ bizName(u.bizLine) }}</td>
                  <td><span class="role" :class="u.enabled === false ? 'off' : 'on'">{{ u.enabled === false ? '已停用' : '正常' }}</span></td>
                  <td>{{ shortTime(u.createdAt) }}</td><td>{{ u.lastLoginAt ? shortTime(u.lastLoginAt) : '从未登录' }}</td>
                  <td>{{ u.sessionCount }}</td><td>{{ u.best || '—' }}</td><td>{{ u.avg || '—' }}</td>
                  <td class="ops">
                    <template v-if="u.role !== 'admin'">
                      <button class="detail-btn" @click="toggleUser(u)">{{ u.enabled === false ? '启用' : '停用' }}</button>
                      <button class="detail-btn" @click="resetPwd(u)">重置密码</button>
                      <button class="detail-btn" @click="showLoopholes(u)">漏洞</button>
                      <button class="detail-btn danger" @click="removeUser(u)">删除</button>
                    </template>
                    <span v-else class="op-none">—</span>
                  </td>
                </tr>
                <tr v-if="lhFor === u.id" class="inline-editor">
                  <td colspan="11">
                    <div v-if="lhLoading" class="ed-note">加载中…</div>
                    <template v-else>
                      <small class="ed-note">漏洞档案（{{ lhData.total }} 条，未修复 {{ lhData.open }} 条）——发现 → 盘问验证 → 已修复</small>
                      <div v-if="!lhData.total" class="ed-note">该学员暂无漏洞记录（完成面试官模式互证后产生）。</div>
                      <div v-for="it in lhData.items" :key="it.tag" class="lh-row">
                        <span class="role" :class="it.status === '已修复' ? 'on' : it.status === '盘问验证中' ? 'mid' : 'off'">{{ it.status }}</span>
                        <b>{{ it.tag }}</b>
                        <span class="lh-meta">问出 {{ it.probedCount }} / 漏掉 {{ it.missedCount }} · 掌握度 {{ it.mastery == null ? '—' : it.mastery }} · {{ shortTime(it.foundAt) }}</span>
                      </div>
                    </template>
                  </td>
                </tr>
                </template>
                <tr v-if="!users.length"><td colspan="11" class="empty">暂无账号</td></tr>
              </tbody>
            </table>
          </div>
        </section>

        <!-- 目标督办 -->
        <section class="panel" v-else-if="tab === 'goals' && !loading">
          <h3 class="ph"><span>07</span>目标督办</h3>
          <div class="table-scroll">
            <table class="grid">
              <thead><tr><th>学员</th><th>目标岗位</th><th>目标分</th><th>目标场次</th><th>当前场次</th><th>最高分</th><th>场次进度</th><th>状态</th><th>操作</th></tr></thead>
              <tbody>
                <template v-for="g in goals" :key="g.id">
                  <tr>
                    <td>{{ g.ownerNickname }}</td>
                    <td>{{ g.positionName }}</td>
                    <td>{{ g.targetScore }}</td><td>{{ g.targetSessions }}</td>
                    <td>{{ g.sessions }}</td><td>{{ g.best || '—' }}</td>
                    <td>{{ g.sessionsPct }}%</td>
                    <td><span class="role" :class="g.behind ? 'off' : 'on'">{{ g.achieved ? '已达成' : g.behind ? '进度落后' : '推进中' }}</span></td>
                    <td class="ops"><button class="detail-btn" @click="remindFor = remindFor === g.id ? null : g.id">
                      {{ remindFor === g.id ? '取消' : '督办提醒' }}</button></td>
                  </tr>
                  <tr v-if="remindFor === g.id" class="inline-editor">
                    <td colspan="9">
                      <div class="ed-row">
                        <input v-model="remindMsg" class="ed-input" maxlength="200"
                               placeholder="给这位学员写一句督办提醒（如：本周至少完成 2 场，进度落后了）" />
                        <button class="detail-btn ed-ok" @click="sendRemind(g)">下发提醒</button>
                      </div>
                      <small v-if="g.remindMsg" class="ed-note">上次提醒（{{ shortTime(g.remindAt) }}）：{{ g.remindMsg }}</small>
                    </td>
                  </tr>
                </template>
                <tr v-if="!goals.length"><td colspan="9" class="empty">暂无学员目标</td></tr>
              </tbody>
            </table>
          </div>
        </section>

        <!-- 反馈处理 -->
        <section class="panel" v-else-if="tab === 'feedback' && !loading">
          <h3 class="ph"><span>08</span>反馈处理</h3>
          <div v-if="!feedback.length" class="empty">暂无学员反馈</div>
          <div v-for="f in feedback" :key="f.id" class="fb-item">
            <div class="fb-head">
              <b>{{ f.ownerNickname }}</b>
              <span class="fb-contact" v-if="f.contact">联系方式：{{ f.contact }}</span>
              <span class="fb-time">{{ shortTime(f.createdAt) }}</span>
              <span class="role" :class="f.status === 'WAITING' ? 'warn' : 'on'">
                {{ f.status === 'DONE' ? '已处理' : f.status === 'IGNORED' ? '已忽略' : '待处理' }}</span>
            </div>
            <p class="fb-content">{{ f.content }}</p>
            <p v-if="f.reply" class="fb-reply">处理意见：{{ f.reply }}</p>
            <div v-else class="ed-row">
              <input v-model="replyMsg" class="ed-input" maxlength="300"
                     placeholder="填写处理意见，学员将在其反馈记录中看到" />
              <button class="detail-btn ed-ok" @click="handleFeedback(f, 'DONE')">标记已处理</button>
              <button class="detail-btn" @click="handleFeedback(f, 'IGNORED')">忽略</button>
            </div>
          </div>
        </section>

        <!-- 审计日志 -->
        <section class="panel" v-else-if="tab === 'audit' && !loading">
          <h3 class="ph"><span>09</span>审计日志</h3>
          <div class="table-scroll">
            <table class="grid">
              <thead><tr><th>时间</th><th>管理员</th><th>动作</th><th>对象</th><th>详情</th></tr></thead>
              <tbody>
                <tr v-for="a in audit" :key="a.id">
                  <td>{{ shortTime(a.createdAt) }}</td>
                  <td>{{ a.adminName }}</td>
                  <td><span class="role admin act">{{ actionName(a.action) }}</span></td>
                  <td>{{ a.target }}</td>
                  <td class="audit-detail">{{ a.detail }}</td>
                </tr>
                <tr v-if="!audit.length"><td colspan="5" class="empty">暂无审计记录</td></tr>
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
const goals = ref([])
const feedback = ref([])
const audit = ref([])
const loading = ref(true)
const denied = ref(false)
const error = ref('')

/** 管理端标签页 */
const tabs = [
  { v: 'overview', t: '数据总览' },
  { v: 'sessions', t: '场次明细' },
  { v: 'users', t: '用户管理' },
  { v: 'goals', t: '目标督办' },
  { v: 'feedback', t: '反馈处理' },
  { v: 'audit', t: '审计日志' }
]
const tab = ref('overview')

/** 顶栏入口通过 /admin?tab=xx 进入，这里跟随路由同步 */
function syncTabFromRoute() {
  const q = route.query.tab
  if (tabs.some(t => t.v === q)) tab.value = q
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
    const [o, s, u, gl, fb, au] = await Promise.all([
      api.adminOverview(biz.value),
      api.adminSessions(biz.value, 30),
      api.adminUsers(),
      api.adminGoals(),
      api.adminFeedback(),
      api.adminAudit()
    ])
    ov.value = o
    rows.value = s.items || []
    users.value = u.items || []
    goals.value = (gl || []).map(g => ({ ...g, behind: !g.achieved && g.sessionsPct < 40 }))
    feedback.value = fb || []
    audit.value = au || []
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

/* ---------- 场次明细：只读下钻 ---------- */
const detail = ref(null)
const detailLoading = ref(false)

async function openDetail(id) {
  if (detail.value?.id === id) { detail.value = null; return }
  detailLoading.value = true
  detail.value = { id }
  try {
    detail.value = await api.adminSessionDetail(id)
  } catch (e) {
    error.value = e?.message || '读取报告失败'
    detail.value = null
  } finally {
    detailLoading.value = false
  }
}

/* ---------- v2.0 治理：账号 / 督办 / 反馈 / 审计 / 导出 ---------- */
const remindFor = ref(null)
const remindMsg = ref('')
const replyMsg = ref('')

async function toggleUser(u) {
  if (u.enabled !== false && !confirm(`确定停用账号「${u.username}」？停用后该学员将无法登录。`)) return
  try {
    await api.adminUserStatus(u.id, u.enabled === false)
    u.enabled = u.enabled === false
    loadAudit()
  } catch (e) {
    error.value = e?.message || '操作失败'
  }
}

/* ---------- v2.4：账号删除 / 学员漏洞视图 ---------- */
const lhFor = ref(null)
const lhLoading = ref(false)
const lhData = ref({ items: [], total: 0, open: 0 })

async function showLoopholes(u) {
  if (lhFor.value === u.id) { lhFor.value = null; return }
  lhFor.value = u.id
  lhLoading.value = true
  try {
    lhData.value = await api.adminUserLoopholes(u.id)
  } catch (e) {
    error.value = e?.message || '读取漏洞档案失败'
    lhFor.value = null
  } finally {
    lhLoading.value = false
  }
}

async function removeUser(u) {
  if (!confirm(`确定删除账号「${u.username}」？其全部训练数据（${u.sessionCount} 场次、错题、目标等）将一并清除，不可恢复。`)) return
  try {
    await api.adminDeleteUser(u.id)
    users.value = users.value.filter((x) => x.id !== u.id)
    loadAudit()
  } catch (e) {
    error.value = e?.message || '删除失败'
  }
}

async function resetPwd(u) {
  if (!confirm(`确定重置「${u.username}」的密码？将生成临时密码。`)) return
  try {
    const r = await api.adminResetPassword(u.id)
    prompt(`已重置。临时密码（只显示这一次，请复制转交学员）：`, r.tempPassword)
    loadAudit()
  } catch (e) {
    error.value = e?.message || '重置失败'
  }
}

async function sendRemind(g) {
  if (!remindMsg.value.trim()) { error.value = '提醒内容不能为空'; return }
  try {
    await api.adminRemindGoal(g.id, remindMsg.value.trim())
    remindMsg.value = ''
    remindFor.value = null
    const gl = await api.adminGoals()
    goals.value = (gl || []).map(x => ({ ...x, behind: !x.achieved && x.sessionsPct < 40 }))
    loadAudit()
  } catch (e) {
    error.value = e?.message || '下发失败'
  }
}

async function handleFeedback(f, status) {
  if (!replyMsg.value.trim()) { error.value = '请先填写处理意见'; return }
  try {
    await api.adminFeedbackHandle(f.id, { status, reply: replyMsg.value.trim() })
    replyMsg.value = ''
    const fb = await api.adminFeedback()
    feedback.value = fb || []
    loadAudit()
  } catch (e) {
    error.value = e?.message || '处理失败'
  }
}

async function loadAudit() {
  try { audit.value = await api.adminAudit() } catch { /* 保持旧数据 */ }
}

async function exportCsv(kind) {
  try {
    const blob = kind === 'users' ? await api.adminUsersCsv() : await api.adminSessionsCsv(biz.value)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `mocklens-${kind}.csv`
    a.click()
    URL.revokeObjectURL(url)
  } catch (e) {
    error.value = e?.message || '导出失败'
  }
}

const ACTION_NAMES = {
  SESSION_VIEW: '查看报告',
  USER_DISABLE: '停用账号',
  USER_ENABLE: '启用账号',
  USER_RESET_PWD: '重置密码',
  FEEDBACK_HANDLE: '处理反馈',
  GOAL_REMIND: '目标督办',
  CSV_EXPORT: '导出数据'
}
function actionName(a) { return ACTION_NAMES[a] || a }

syncTabFromRoute()
watch(() => route.query.tab, syncTabFromRoute)
onMounted(load)
</script>

<style scoped>
.admin-page { min-height: 100vh; background: #f6f8fb; color: #1b2330; }
.admin-hero { background: linear-gradient(135deg, #2b1a3d, #6d3b8e); color: #fff; padding: 52px 20px 38px; }
.hero-in { max-width: 1100px; margin: 0 auto; }
.eyebrow { font-size: 12px; letter-spacing: .16em; color: #d6b8ee; margin-bottom: 0; }
h1 { margin: 10px 0 14px; font-size: 34px; }
.admin-hero p { max-width: 780px; line-height: 1.8; color: #eadcf4; margin: 0 0 18px; }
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
.role.on { background: #e8f7ee; color: #0e9f6e; border: 1px solid #bfe8d2; }
.role.off { background: #fdecec; color: #d9483b; border: 1px solid #f5c6c2; }
.role.mid { background: #fff7e0; color: #b7791f; border: 1px solid #f2dfae; }
.lh-row { display: flex; gap: 10px; align-items: center; padding: 6px 0; font-size: 12.5px; border-bottom: 1px dashed var(--line-2); }
.lh-row b { color: var(--ink); }
.lh-meta { color: var(--ink-2); font-size: 12px; }
.detail-btn.danger { color: #d9483b; border-color: #f5c6c2; }
.detail-btn.danger:hover { background: #fdecec; }
.role.warn { background: #fff4e8; color: #b26b00; border: 1px solid #ffd7a8; }
.role.act { display: inline-block; }
.ops { white-space: nowrap; }
.ops .detail-btn { margin-right: 6px; }
.op-none { color: #c2cad4; }
.inline-editor td { background: #faf7fd; }
.ed-row { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }
.ed-input { flex: 1; min-width: 260px; border: 1px solid #d8d0e4; border-radius: 8px; padding: 7px 10px; font-size: 13px; }
.ed-input:focus { outline: none; border-color: #6d3b8e; }
.ed-ok { background: #6d3b8e; color: #fff; border-color: #6d3b8e; }
.ed-note { display: block; margin-top: 6px; color: #8895a6; font-size: 11.5px; }
.fb-item { border: 1px solid #e3e9f0; border-radius: 10px; padding: 14px 16px; margin-bottom: 12px; background: #fdfcfe; }
.fb-head { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.fb-head b { color: #5b2a80; }
.fb-contact, .fb-time { font-size: 12px; color: #8895a6; }
.fb-time { margin-left: auto; }
.fb-content { margin: 8px 0 6px; font-size: 13.5px; color: #1b2330; line-height: 1.6; }
.fb-reply { margin: 6px 0; font-size: 12.5px; color: #0e9f6e; background: #e8f7ee; border-radius: 8px; padding: 8px 10px; }
.audit-detail { color: #57657a; font-size: 12.5px; max-width: 320px; }

.detail-btn { border: 1px solid #d8d0e4; background: #fff; color: #5b2a80; border-radius: 8px; padding: 3px 12px; font-size: 12px; cursor: pointer; }
.detail-btn:hover { background: #f1e7f9; }
.detail { margin-top: 18px; border: 1px solid #e3d5f1; border-radius: 12px; padding: 18px; background: #fdfcfe; }
.loading-inline { color: #8895a6; font-size: 13px; padding: 8px 0; }
.d-head { display: flex; align-items: baseline; gap: 12px; flex-wrap: wrap; margin-bottom: 14px; }
.d-head b { font-size: 16px; color: #5b2a80; }
.d-head span { font-size: 13px; color: #57657a; }
.d-total { margin-left: auto; font-size: 18px; font-weight: 700; color: #5b2a80; }
.d-none { color: #96a3b4; font-size: 13px; padding: 8px 0; }
.d-dims { display: grid; grid-template-columns: 1fr 1fr; gap: 8px 28px; margin-bottom: 16px; }
.d-sec { margin-top: 14px; }
.d-sec h4 { margin: 0 0 8px; font-size: 13.5px; color: #41546d; }
.d-item { border-left: 3px solid #d9c4ec; padding: 6px 12px; margin-bottom: 8px; background: #fff; border-radius: 0 8px 8px 0; }
.d-item b { display: block; font-size: 13px; color: #1b2330; line-height: 1.5; }
.d-item p { margin: 4px 0; font-size: 12.5px; color: #5b2a80; line-height: 1.6; }
.d-item small { display: block; font-size: 11.5px; color: #8895a6; line-height: 1.6; }
@media (max-width: 760px) { .two-col { grid-template-columns: 1fr; } }
</style>
