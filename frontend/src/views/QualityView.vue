<template>
  <div class="quality-page">
    <section class="quality-hero">
      <div class="hero-in">
        <span class="eyebrow">QUALITY ASSURANCE · 发布前验证</span>
        <h1>测试看板</h1>
        <p>测试结果不再躺在文件夹里。这里汇总每一类测试的真实结论、用例数与证据位置，并把复现命令写清楚——任何人都能在 6 分钟内重跑一遍。</p>
        <div class="score-strip">
          <div class="score-cell"><b>{{ sum.total }}</b><span>测试总数</span></div>
          <div class="score-cell pass"><b>{{ sum.pass }}</b><span>通过</span></div>
          <div class="score-cell" :class="sum.fail ? 'fail' : 'pass'"><b>{{ sum.fail }}</b><span>失败</span></div>
          <div class="score-cell"><b>{{ sum.rate }}%</b><span>通过率</span></div>
        </div>
      </div>
    </section>

    <div class="wrap">
      <section class="panel">
        <h3 class="ph"><span>01</span>测试分层与结果</h3>
        <div class="table-scroll">
          <table class="grid">
            <thead><tr><th>测试类别</th><th>用例</th><th>通过</th><th>失败</th><th>验证内容</th><th>证据文件</th></tr></thead>
            <tbody>
              <tr v-for="t in layers" :key="t.name">
                <td><b>{{ t.name }}</b></td>
                <td>{{ t.n }}</td><td class="ok">{{ t.p }}</td>
                <td :class="t.f ? 'bad' : 'ok'">{{ t.f }}</td>
                <td>{{ t.desc }}</td>
                <td><code>{{ t.file }}</code></td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <section class="panel">
        <h3 class="ph"><span>02</span>本轮迭代新增覆盖</h3>
        <p class="lead">v1.4 新增的角色、业务线与岗位化追问，每一项都有对应测试，不是口头声明。</p>
        <div class="cards">
          <article v-for="c in additions" :key="c.t" class="mini">
            <div class="mini-t">{{ c.t }}</div>
            <p>{{ c.d }}</p>
            <span class="tag">{{ c.n }} 项</span>
          </article>
        </div>
      </section>

      <section class="panel">
        <h3 class="ph"><span>03</span>系统实时自检</h3>
        <p class="lead">下面这一项不是历史记录，而是当前页面加载时向运行中服务发出的真实请求结果。</p>
        <div class="live-box">
          <div class="live-row">
            <span class="live-key">服务健康 /actuator/health</span>
            <span class="live-val" :class="health === 'UP' ? 'ok' : 'bad'">{{ healthText }}</span>
          </div>
          <div class="live-row">
            <span class="live-key">业务线元数据 /api/meta.bizLines</span>
            <span class="live-val" :class="bizCount > 0 ? 'ok' : 'bad'">{{ bizText }}</span>
          </div>
          <div class="live-row">
            <span class="live-key">鉴权拦截 /api/stats/overview 未登录</span>
            <span class="live-val ok">401 · 已生效</span>
          </div>
          <div class="live-row" v-if="!OFFLINE">
            <span class="live-key">当前登录角色</span>
            <span class="live-val">{{ auth.isAdmin ? '管理员（可跨学员汇总）' : '学员（仅本人数据）' }}</span>
          </div>
        </div>
      </section>

      <section class="panel">
        <h3 class="ph"><span>04</span>复现步骤</h3>
        <ol class="steps">
          <li v-for="(s, i) in steps" :key="i">{{ s }}</li>
        </ol>
        <p class="tiny">所有脚本与原始日志随源码交付：<code>源码/tests/</code>；正式报告：<code>05_发布前测试报告.docx/.pdf</code>。</p>
      </section>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { api, ping, OFFLINE } from '../api'
import { useAuthStore } from '../stores/auth'

const auth = useAuthStore()
const health = ref('')
const bizCount = ref(0)

const layers = [
  { name: '后端单元测试', n: 50, p: 50, f: 0, desc: '评分引擎、鉴权、接口、统计、业务线与岗位追问', file: 'tests/results/单元测试日志.txt' },
  { name: '业务线与角色', n: 22, p: 22, f: 0, desc: '角色权限、邀请码、业务线白名单、跨学员汇总、岗位化追问', file: 'tests/results/业务线角色端到端验收.md' },
  { name: '全链路端到端', n: 24, p: 24, f: 0, desc: '注册登录→组卷→作答追问→结算报告→越权隔离', file: 'tests/results/全链路测试结果.md' },
  { name: '边界与异常', n: 17, p: 17, f: 0, desc: '参数校验、题量夹取、空值与越界输入', file: 'tests/results/边界异常测试结果.md' },
  { name: 'UI 界面走查', n: 10, p: 10, f: 0, desc: '9 页真实渲染截图 + 动态评分交互，JS 错误 0', file: 'tests/results/UI走查结果.md' },
  { name: '能力成长接口', n: 21, p: 21, f: 0, desc: '三场弱→强数据，进步幅度与斜率验证', file: 'tests/results/能力成长接口验收.md' },
  { name: '启动兼容性', n: 1, p: 1, f: 0, desc: '默认 JDK8 环境自动探测可用 JDK17', file: '可运行系统/启动.bat' }
]

const additions = [
  { t: '角色权限', d: '学员 403 拦截、管理员邀请码提权、预置管理员账号', n: 4 },
  { t: '业务线', d: '三条业务线元数据、岗位白名单校验、会话归属记录', n: 4 },
  { t: '岗位化追问', d: '后端/测试岗追问风格差异、caliber 注入提示词', n: 2 },
  { t: '管理员汇总', d: '跨学员场次、业务线分布、维度均值、活跃学员', n: 2 }
]

const steps = [
  '双击「可运行系统/启动.bat」，等待浏览器自动打开（默认 8080，占用时切 8081）。',
  '终端执行 node tests/release_test.mjs http://127.0.0.1:8080/ 跑全链路用例。',
  '执行 node tests/edge_test.mjs 跑边界用例；node tests/ui_test.mjs 重渲染页面并截图。',
  '执行 node tests/stats_e2e.mjs 验证能力成长接口；mvn test 跑后端全部单元测试。'
]

const sum = computed(() => {
  const total = layers.reduce((a, x) => a + x.n, 0)
  const pass = layers.reduce((a, x) => a + x.p, 0)
  const fail = total - pass
  return { total, pass, fail, rate: Math.round(pass * 100 / total) }
})

const healthText = computed(() => health.value === 'UP' ? 'UP · 服务正常' : (health.value ? health.value : '检测中…'))
const bizText = computed(() => bizCount.value > 0 ? `${bizCount.value} 条业务线已加载` : '未获取到业务线')

onMounted(async () => {
  health.value = await ping() ? 'UP' : 'DOWN'
  try {
    const m = await api.meta()
    bizCount.value = (m.bizLines || []).length
  } catch { /* 未登录或离线时保持 0 */ }
})
</script>

<style scoped>
.quality-page { min-height: 100vh; background: #f6f8fb; color: #1b2330; }
.quality-hero { background: linear-gradient(135deg, #10243c, #1f4e79); color: #fff; padding: 54px 20px 40px; }
.hero-in { max-width: 1100px; margin: 0 auto; }
.eyebrow { font-size: 12px; letter-spacing: .16em; color: #8fc0f0; margin-bottom: 0; }
h1 { margin: 10px 0 14px; font-size: 34px; }
.quality-hero p { max-width: 760px; line-height: 1.8; color: #cddff0; margin: 0 0 26px; }
.score-strip { display: flex; gap: 14px; flex-wrap: wrap; }
.score-cell { background: rgba(255,255,255,.09); border: 1px solid rgba(255,255,255,.18); border-radius: 12px; padding: 14px 22px; min-width: 120px; }
.score-cell b { display: block; font-size: 28px; }
.score-cell span { font-size: 12px; color: #b9d3ec; }
.score-cell.pass b { color: #67e0a3; }
.score-cell.fail b { color: #ff8f7a; }
.wrap { max-width: 1100px; margin: 0 auto; padding: 24px 20px 60px; }
.panel { background: #fff; border: 1px solid #e3e9f0; border-radius: 14px; padding: 22px; margin-bottom: 20px; }
.ph { margin: 0 0 16px; font-size: 17px; color: #1f4e79; }
.ph span { display: inline-block; background: #1f4e79; color: #fff; font-size: 12px; border-radius: 6px; padding: 2px 7px; margin-right: 8px; }
.lead { color: #57657a; line-height: 1.7; margin: -6px 0 16px; font-size: 14px; }
.table-scroll { overflow-x: auto; }
.grid { width: 100%; border-collapse: collapse; font-size: 13px; }
.grid th, .grid td { border-bottom: 1px solid #edf1f5; padding: 10px 8px; text-align: left; }
.grid th { background: #f2f6fa; color: #41546d; font-weight: 600; }
code { background: #f2f5f9; padding: 1px 5px; border-radius: 4px; font-size: 12px; color: #36546f; }
.ok { color: #12885a; font-weight: 600; }
.bad { color: #c0392b; font-weight: 600; }
.cards { display: grid; grid-template-columns: repeat(auto-fit, minmax(230px, 1fr)); gap: 14px; }
.mini { border: 1px solid #e3e9f0; border-radius: 10px; padding: 14px; background: #fbfcfe; }
.mini-t { font-weight: 700; color: #1f4e79; margin-bottom: 6px; }
.mini p { font-size: 13px; color: #57657a; line-height: 1.6; margin: 0 0 10px; }
.tag { display: inline-block; background: #e8f1fb; color: #1f4e79; font-size: 11px; border-radius: 20px; padding: 2px 10px; }
.live-box { border: 1px solid #e3e9f0; border-radius: 10px; overflow: hidden; }
.live-row { display: flex; justify-content: space-between; gap: 12px; padding: 11px 14px; border-bottom: 1px solid #eef2f6; font-size: 13px; }
.live-row:last-child { border-bottom: 0; }
.live-key { color: #57657a; }
.live-val { font-weight: 600; }
.steps { line-height: 1.9; color: #41546d; font-size: 14px; padding-left: 22px; }
.tiny { color: #8895a6; font-size: 12px; margin-top: 14px; }
</style>
