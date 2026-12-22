<template>
  <main class="wrap wrap-review">
    <div class="page-head">
      <h1>评审与过程</h1>
      <p>上方看板与面试报告的六维能力模型同源同口径；下方按课程评分标准逐项给出可核对的证据。</p>
    </div>

    <section class="panel score-panel" id="board">
      <div class="sp-head">
        <div>
          <h3 class="ph"><span>00</span>六维评分看板</h3>
          <p class="body">分数来自当前账号全部已完成场次的真实评分，权重取自岗位评分模型（{{ posName }}）。</p>
        </div>
        <div class="sp-total">
          <span>加权总分</span>
          <b>{{ total.toFixed(1) }}</b>
          <em>/ 100</em>
        </div>
      </div>
      <div class="score-grid six">
        <div v-for="d in score" :key="d.key" class="score-cell">
          <div class="sc-top">
            <b>{{ d.name }}</b>
            <span>权重 {{ d.weight }}%</span>
          </div>
          <div class="sc-bar"><i :style="{ width: d.value + '%', background: d.color }" /></div>
          <div class="sc-foot">
            <strong :style="{ color: d.color }">{{ d.value.toFixed(1) }}</strong>
            <small>{{ d.note }}</small>
          </div>
        </div>
      </div>
      <div class="observe-bar">
        <span class="src-note" :class="{ warn: !real }">
          {{ real ? `数据源：/api/stats/overview · ${count} 场真实场次` : '暂无真实场次，以下为演示数据' }}
        </span>
        <a class="btn btn-sm btn-focus" href="00_项目优化说明.docx">下载项目优化说明</a>
      </div>
    </section>

    <section class="panel">
      <h3 class="ph"><span>01</span>实用性 · 需求与实现一一对照</h3>
      <p class="body">评分口径：需求与实现占 70%，选题应用价值占 30%。下列四组是本项目最核心的“旧流程痛点 → 新功能 → 可验证证据”。</p>
      <div class="acc" v-for="(g, i) in practical" :key="g.title">
        <button class="acc-h" @click="open = open === 'p' + i ? '' : 'p' + i">
          <b>{{ g.title }}</b><span>{{ open === 'p' + i ? '收起' : '展开证据' }}</span>
        </button>
        <div v-show="open === 'p' + i" class="acc-b">
          <div><em>旧流程痛点</em><p>{{ g.pain }}</p></div>
          <div><em>系统实现</em><p>{{ g.impl }}</p></div>
          <div><em>可核对证据</em><p>{{ g.evidence }}</p></div>
        </div>
      </div>
    </section>

    <section class="panel">
      <h3 class="ph"><span>02</span>创新性 · 具名竞品与已落地改进</h3>
      <p class="body">评分口径：同类对标与落地改进占 70%，选题差异化占 30%；80 分以上需要有具名同类产品对照，并已实现有价值的改进。</p>
      <div class="tbl-wrap">
        <table class="tbl">
          <thead><tr><th>参照对象</th><th>同类做法</th><th>本项目的差异化改进</th><th>落地状态</th></tr></thead>
          <tbody>
            <tr v-for="r in rivals" :key="r.name">
              <td><b>{{ r.name }}</b></td><td>{{ r.same }}</td><td>{{ r.diff }}</td><td><span class="chip">已实现</span></td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <section class="panel">
      <h3 class="ph"><span>03</span>完整度 · 正常入口闭环与分数恢复</h3>
      <p class="body">80 分以上要求用户经正常入口走完整流程，结果可保存、可查询，核心步骤不依赖横幅。下方是主链路与动态扣分/恢复规则。</p>
      <div class="flowline">
        <div v-for="(s, i) in flow" :key="s.t"><span>{{ i + 1 }}</span><b>{{ s.t }}</b><small>{{ s.d }}</small></div>
      </div>
      <div class="acc" v-for="(g, i) in integrity" :key="g.title">
        <button class="acc-h" @click="open = open === 'i' + i ? '' : 'i' + i">
          <b>{{ g.title }}</b><span>{{ open === 'i' + i ? '收起' : '查看规则' }}</span>
        </button>
        <div v-show="open === 'i' + i" class="acc-b"><div><p>{{ g.detail }}</p></div></div>
      </div>
    </section>

    <section class="panel">
      <h3 class="ph"><span>04</span>难度 · 技术难点与验证证据</h3>
      <p class="body">评分口径：看业务规则、数据设计、事务、并发、算法的实际复杂度和验证证据；整体仅有简单增删改低于 40 分，80 分以上需要有明显且可验证的技术难点。</p>
      <div class="acc" v-for="(g, i) in hard" :key="g.title">
        <button class="acc-h" @click="open = open === 'h' + i ? '' : 'h' + i">
          <b>{{ g.title }}</b><span>{{ open === 'h' + i ? '收起' : '查看证据' }}</span>
        </button>
        <div v-show="open === 'h' + i" class="acc-b">
          <div><em>难点</em><p>{{ g.detail }}</p></div>
          <div><em>验证位置</em><p>{{ g.proof }}</p></div>
        </div>
      </div>
    </section>

    <section class="panel">
      <h3 class="ph"><span>05</span>团队合作与项目管理 · 周任务证据</h3>
      <p class="body">评分构成：发布前测试 40 分、成员参与 20 分、周任务内容 20 分、开发集成与分工交付 20 分。按周筛选任务，勾掉未达标项即可看到动态扣分。</p>
      <div class="week-bar">
        <label>查看周次
          <select v-model="week">
            <option v-for="w in weeks" :key="w" :value="w">第 {{ w }} 周</option>
          </select>
        </label>
        <span>本周任务 {{ weekTasks.length }} 项 · 已完成 {{ doneCount }} 项</span>
      </div>
      <div class="task-list">
        <div v-for="t in weekTasks" :key="t.id" class="task" :class="{ bad: t.status === 'blocked' }">
          <label class="tk-check">
            <input type="checkbox" :checked="t.status !== 'blocked'" @change="setTask(t.id, $event.target.checked)" />
          </label>
          <div class="tk-main">
            <div class="tk-top"><b>{{ t.title }}</b><span class="chip">{{ t.owner }}</span></div>
            <p>{{ t.goal }}</p>
            <small>验收条件：{{ t.accept }}</small>
          </div>
          <div class="tk-status">{{ t.status === 'blocked' ? '受阻' : '已完成' }}</div>
        </div>
      </div>
      <p class="tiny">说明：这里的周任务为系统内置的演示数据，用于展示评分口径与动态计算；正式提交时请把真实周报截图、评审记录与分工交付凭证补入证据位置。</p>
    </section>
  </main>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { api, OFFLINE } from '../api'
import { useAuthStore } from '../stores/auth'

const auth = useAuthStore()

const open = ref('')
const week = ref(2)
const weeks = [1, 2, 3, 4]

/* ---------- 六维评分看板：与面试报告同源的真实数据 ---------- */
const real = ref(false)
const count = ref(0)
const posName = ref('Java 后端开发工程师')
const avgDims = ref(null)
const levels = ref({})

const DIMS = [
  { key: 'tech', name: '专业准确度', color: '#2B5CE6' },
  { key: 'depth', name: '思考深度', color: '#7A5AF8' },
  { key: 'logic', name: '逻辑严谨性', color: '#0E9F6E' },
  { key: 'expr', name: '表达清晰度', color: '#E08A00' },
  { key: 'comm', name: '沟通应变', color: '#D9483B' },
  { key: 'match', name: '岗位匹配度', color: '#118AD5' }
]
/** 与 knowledge-base.json positions[0].weight 一致的兜底权重 */
const FALLBACK_WEIGHTS = { tech: 30, depth: 20, logic: 18, expr: 10, comm: 12, match: 10 }
const DEMO_DIMS = { tech: 82, depth: 76, logic: 74, expr: 84, comm: 88, match: 70 }
const weights = ref(FALLBACK_WEIGHTS)

const score = computed(() => DIMS.map((d) => {
  const v = real.value ? (avgDims.value?.[d.key] ?? 0) : DEMO_DIMS[d.key]
  const w = weights.value[d.key] ?? 0
  const lv = real.value ? levels.value[d.key] : ''
  const note = lv ? `目标 75 · 当前${lv}` : (real.value ? '最近场次计入均值' : '演示数据')
  return { key: d.key, name: d.name, color: d.color, value: v, weight: w, note }
}))

const total = computed(() => score.value.reduce((s, d) => s + d.value * d.weight / 100, 0))

onMounted(async () => {
  if (OFFLINE) return
  try {
    const [ov, radar, meta] = await Promise.all([
      api.statsOverview(),
      api.statsRadar().catch(() => null),
      api.meta().catch(() => null)
    ])
    count.value = ov.count || 0
    if (count.value > 0) {
      real.value = true
      avgDims.value = ov.avgDims || {}
      const pos = Object.keys(ov.posDist || {})[0]
      if (pos) posName.value = pos
      if (radar?.dims) {
        levels.value = Object.fromEntries(radar.dims.map(d => [d.key, d.level]))
      }
    }
    const ps = meta?.positions || []
    const hit = ps.find(p => p.name === posName.value)
    if (hit?.weight) {
      weights.value = Object.fromEntries(
        Object.entries(hit.weight).map(([k, v]) => [k, Math.round(v * 100)])
      )
    }
  } catch { /* 保持演示数据 */ }
})

const practical = [
  { title: '没有真实压力：背题能答，被追问就卡', pain: '看着题目想答案，三秒内开口会暴露层层追问下的空白。', impl: '覆盖率驱动的三类追问：浅答引导、深答下压、偏题拉回；每题至多两轮，答得到位可提前换题。', evidence: 'RoomView.vue 作答区 + ScoringEngine.decide；报告中逐轮保留追问与原话。' },
  { title: '反馈滞后主观：只说“讲得不好”', pain: '练完拿到一个分数，不知道哪句没讲到位。', impl: '六维评分与证据链：每个维度展开到题目、要点标签、命中词与用户原话。', evidence: 'ReportView.vue 证据链；ScoringEngine.analyze；ApiIntegrationTest 完整作答用例。' },
  { title: '岗位针对性弱：所有岗位一套标准', pain: '用 Java 后端的口径去评产品、运营，结论失真。', impl: '10 套岗位权重 + 10 套 caliber 判定口径 + 同岗位 172 道题按题型配比组卷。', evidence: 'knowledge-base.json positions[].weight / caliber；MetaController /kb/questions。' },
  { title: '综合能力评估不足：软实力凭感觉', pain: '表达与应变被写成“自信度”这类不可复核标签。', impl: '句长、填充词、结构词、语速四项可计算指标，落到表达与沟通维度。', evidence: 'ScoringEngine.analyze 四指标；AboutView 方法与边界页。' }
]

const rivals = [
  { name: 'LeetCode / 牛客', same: '题库与刷题榜', diff: '不是刷固定答案，而是把回答拆到要点标签；按岗位权重动态组卷，答后给出逐条证据。' },
  { name: '智联 AI 面试 / 猎聘 AI 面试', same: '大模型模拟对话', diff: '评分不交给模型自由发挥：要点加权 + 规则追问可复现；配置 Key 时模型只改写措辞。' },
  { name: '通用大模型问答', same: '让模型点评回答', diff: '本地知识库 172 个知识单元可逐条核对；无 Key、超时、格式异常三重降级，功能不中断。' }
]

const flow = [
  { t: '登录', d: '注册 / 演示账号' },
  { t: '设置', d: '岗位、题量、输入方式' },
  { t: '面试', d: '逐题作答与追问' },
  { t: '结算', d: '六维分数与等级' },
  { t: '报告', d: '证据链与七天计划' },
  { t: '档案', d: '分页保存与成长曲线' }
]
const integrity = [
  { title: '周报增量：局部受阻但有替代路径，扣 3 分', detail: '示例观察：语音识别失败时仍可切换到文本输入，主流程不中断，按局部受阻处理；闭环恢复后返还扣分。' },
  { title: '周报增量：关键步骤中断，扣 12 分', detail: '示例观察：报告或档案无法保存、查询，属于业务闭环关键步骤中断；扣分会体现在对应周报的完整度分数里。' },
  { title: '分数恢复：闭环恢复后返还', detail: '同一流程持续受阻时维持扣分；障碍解除并验证通过后，点击“业务闭环已恢复”，完整度分数回到基准。' },
  { title: '结果可保存、可查询', detail: '会话与逐轮作答写入 H2，刷新可断点续答；训练档案按账号隔离、按时间倒序分页，支持删除与对比。' }
]
const hard = [
  { title: '要点加权的六维评分引擎', detail: '题目要点带权重与同义词，命中后按维度聚合；不是简单关键词计数，空泛回答与完整回答有稳定分差。', proof: 'ScoringEngine.java；ScoringEngineTest.java（5 例口径回归）' },
  { title: '覆盖率驱动的多轮追问', detail: '覆盖率低于 32% 引导、高于 58% 下压、中间换角度；每题最多两轮，覆盖率达标且几乎无漏点时提前换题，追问方向可复现。', proof: 'ScoringEngine.decide；ApiIntegrationTest 作答到结算链路' },
  { title: '十岗差异化权重与判定口径', detail: '岗位模型不仅换题，还换六维权重、JD 术语表与 caliber 文案；同一回答在不同岗位得分不同。', proof: 'knowledge-base.json positions；MetaController /api/meta' },
  { title: '大模型双链路降级', detail: '规则定追问方向、模型只改措辞；未配置 Key、超时、返回格式异常均退回模板，评分不变。', proof: 'LlmInterviewer.java；LlmInterviewerTest / OpenAiCompatClientTest（16 例）' },
  { title: '账号隔离与本地持久化', detail: 'PBKDF2 加盐派生密码、随机令牌 7 天有效；会话表 ownerId 隔离，越权返回 404；H2 文件库可切 MySQL。', proof: 'AuthInterceptor.java；AuthService.java；ApiIntegrationTest 鉴权与越权用例' }
]

const tasks = reactive([
  { id: 1, week: 1, title: '需求边界与四类痛点确认', owner: '产品', goal: '明确主用户、四个痛点与不做的事', accept: '概要介绍 v1.1 第 1 节、方案 §2.1', status: 'done' },
  { id: 2, week: 1, title: '具名竞品对标与差异化定义', owner: '产品', goal: '对比 LeetCode/牛客/AI 面试产品，确定规则打分与证据链方向', accept: '方案 §1.3 与创新性对照表', status: 'done' },
  { id: 3, week: 1, title: 'H2 表结构与知识库 JSON 设计', owner: '后端', goal: '设计 User/Token/Session/Turn 与岗位/题目/知识单元结构', accept: '课程设计报告 ER 图与四张表结构', status: 'done' },
  { id: 4, week: 2, title: '十岗知识库与题库扩充', owner: '内容', goal: '172 题 506 种问法、8 类题型按岗位配比', accept: 'knowledge-base.json 加载校验通过', status: 'done' },
  { id: 5, week: 2, title: '六维评分与追问引擎', owner: '算法', goal: '要点加权、覆盖率驱动的追问与边界处理', accept: 'ScoringEngineTest 5 例通过', status: 'done' },
  { id: 6, week: 2, title: '简历解析与岗位匹配', owner: '后端', goal: 'docx/txt/md/csv 解析，按 JD 词表推荐岗位与题目', accept: 'ApiIntegrationTest 上传与文本解析用例', status: 'done' },
  { id: 7, week: 3, title: '面试间与多轮对话前端', owner: '前端', goal: '逐题作答、语音/文字输入、追问气泡、断点续答', accept: 'RoomView.vue 演示录像 01:30–03:10', status: 'done' },
  { id: 8, week: 3, title: '证据链报告与七天计划', owner: '前端+算法', goal: '六维雷达、原话摘录、缺项、弱项专练入口', accept: 'ReportView.vue 演示录像 03:10–04:20', status: 'done' },
  { id: 9, week: 3, title: '大模型面试官三重降级', owner: '后端', goal: '规则定方向、模型改措辞，异常自动退回模板', accept: 'LlmInterviewerTest 13 例通过', status: 'done' },
  { id: 10, week: 4, title: '发布前接口与页面回归', owner: '测试', goal: '38 个自动化测试 + 7 页截图走查 + 接口冒烟', accept: 'mvn test 全绿；_qa 截图目录', status: 'done' },
  { id: 11, week: 4, title: '演示视频与答辩材料同步', owner: '全体', goal: 'PPT 22 页、视频 4:56、文档与系统口径一致', accept: '参赛材料目录五个交付件', status: 'done' },
  { id: 12, week: 4, title: '启动脚本多环境兼容', owner: '后端', goal: 'JDK 8 默认环境自动探测可用 JDK17，失败给出明确指引', accept: '启动.bat 在当前机器验证可启动', status: 'blocked' }
])
const weekTasks = computed(() => tasks.filter(t => t.week === week.value))
const doneCount = computed(() => weekTasks.value.filter(t => t.status === 'done').length)
function setTask(id, checked) {
  const t = tasks.find(x => x.id === id)
  if (t) t.status = checked ? 'done' : 'blocked'
}
</script>

<style scoped>
.wrap-review{max-width:1180px}
.page-head{padding-top:42px}
.page-head h1{font-size:34px;line-height:1.2;margin-bottom:10px}
.page-head p{color:var(--muted);font-size:14px}
.panel{background:#fff;border:1px solid var(--line);border-radius:var(--r-lg);box-shadow:var(--sh);padding:28px;margin-bottom:22px}
.ph{display:flex;align-items:center;gap:10px;font-size:17px;margin-bottom:10px}
.ph span{font-size:12px;color:var(--primary);background:var(--primary-l);border-radius:6px;padding:3px 8px;font-weight:800}
.body{color:var(--ink-2);font-size:14px;line-height:1.8;margin-bottom:20px}
.sp-head{display:flex;justify-content:space-between;align-items:flex-start;gap:20px}
.sp-total{text-align:right;white-space:nowrap}
.sp-total span{display:block;font-size:12px;color:var(--muted)}
.sp-total b{font-size:40px;color:var(--primary);font-variant-numeric:tabular-nums;line-height:1.2}
.sp-total em{font-size:13px;color:var(--muted);font-style:normal;margin-left:4px}
.score-grid{display:grid;grid-template-columns:repeat(6,1fr);gap:12px;margin:20px 0}
.score-cell{border:1px solid var(--line-2);border-radius:12px;padding:14px;background:#FBFCFE}
.sc-top{display:flex;justify-content:space-between;align-items:center;font-size:13px;margin-bottom:10px}
.sc-top span{font-size:11px;color:var(--muted)}
.sc-bar{height:6px;border-radius:4px;background:#E8EDF5;overflow:hidden}
.sc-bar i{display:block;height:100%;border-radius:4px;transition:width .3s}
.sc-foot{margin-top:10px;display:flex;flex-direction:column;gap:2px}
.sc-foot strong{font-size:22px;font-variant-numeric:tabular-nums}
.sc-foot small{font-size:11px;color:var(--muted);line-height:1.5}
.observe-bar{display:flex;flex-wrap:wrap;gap:8px;align-items:center;justify-content:space-between;padding-top:16px;border-top:1px dashed var(--line)}
.src-note{font-size:12px;color:var(--muted)}
.src-note.warn{color:#B26A00}
.acc{border:1px solid var(--line);border-radius:10px;margin-top:10px;overflow:hidden}
.acc-h{width:100%;display:flex;justify-content:space-between;align-items:center;padding:13px 16px;background:#F9FBFE;text-align:left;font-size:14px}
.acc-h:hover{background:var(--primary-l)}
.acc-h span{font-size:12px;color:var(--primary)}
.acc-b{display:grid;grid-template-columns:repeat(3,1fr);gap:14px;padding:16px;border-top:1px solid var(--line-2);font-size:13px;color:var(--ink-2)}
.acc-b em{font-style:normal;font-size:11px;color:var(--muted);display:block;margin-bottom:5px;letter-spacing:.08em}
.acc-b p{margin:0;line-height:1.75}
.tbl-wrap{overflow-x:auto}
.tbl{width:100%;border-collapse:collapse;font-size:13px}
.tbl th,.tbl td{border-bottom:1px solid var(--line);padding:12px 10px;text-align:left;vertical-align:top}
.tbl th{font-size:12px;color:var(--muted);background:#F8FAFD}
.chip{display:inline-block;padding:2px 9px;border-radius:20px;background:var(--primary-l);color:var(--primary);font-size:11px;font-weight:600}
.flowline{display:grid;grid-template-columns:repeat(6,1fr);gap:8px;margin-bottom:18px}
.flowline div{position:relative;border:1px solid var(--line);border-radius:10px;padding:12px 10px;text-align:center;background:#FBFCFE}
.flowline span{display:block;width:22px;height:22px;border-radius:50%;background:var(--primary);color:#fff;font-size:11px;line-height:22px;margin:0 auto 6px}
.flowline b{display:block;font-size:13px}
.flowline small{display:block;font-size:10px;color:var(--muted);margin-top:3px}
.week-bar{display:flex;justify-content:space-between;align-items:center;gap:12px;padding:12px 14px;background:#F8FAFD;border-radius:10px;margin-bottom:14px;font-size:13px}
.week-bar label{font-size:12px;color:var(--muted)}
.week-bar select{margin-left:8px;border:1px solid var(--line);border-radius:6px;padding:4px 8px;background:#fff}
.task-list{display:flex;flex-direction:column;gap:8px}
.task{display:flex;align-items:flex-start;gap:12px;border:1px solid var(--line);border-radius:10px;padding:12px 14px}
.task.bad{background:#FFF8F7;border-color:#F4C9C4}
.tk-check{padding-top:3px}
.tk-main{flex:1}
.tk-top{display:flex;align-items:center;gap:10px;font-size:14px}
.tk-main p{font-size:12.5px;color:var(--ink-2);margin:5px 0}
.tk-main small{font-size:11px;color:var(--muted)}
.tk-status{font-size:11px;color:var(--green);white-space:nowrap;padding-top:2px}
.task.bad .tk-status{color:var(--red)}
@media(max-width:900px){
  .score-grid{grid-template-columns:repeat(2,1fr)}
  .flowline{grid-template-columns:repeat(3,1fr)}
  .acc-b{grid-template-columns:1fr}
  .sp-head{flex-direction:column}
  .sp-total{text-align:left}
}
</style>
