<template>
  <main class="wrap">
    <!-- ============ 开局：选岗与题量 ============ -->
    <template v-if="phase === 'setup'">
      <div class="page-head">
        <div>
          <h1>面试官模式</h1>
          <p>换个方向练：你当面试官，盘问一位「只准备了一半」的 AI 候选人。</p>
        </div>
      </div>

      <section class="sec">
        <div class="card iv-setup">
          <p class="iv-why">
            常规模拟面试练的是「怎么答」；这一关练的是「怎么问」。候选人每个回答都藏着没说到的考点——
            你的问题能把它们挖出来多少，就是你的提问质量分。这也是面试官视角下最稀缺的能力：
            <b>懂得识别好答案，才知道自己的答案差在哪。</b>
          </p>
          <div class="iv-form">
            <label>
              <span>岗位</span>
              <select v-model="posId" class="iv-select">
                <option value="">跨岗位随机</option>
                <option v-for="p in positions" :key="p.id" :value="p.id">{{ p.name }}</option>
              </select>
            </label>
            <label>
              <span>题量</span>
              <select v-model="qCount" class="iv-select">
                <option :value="2">2 题（快练）</option>
                <option :value="3">3 题（标准）</option>
                <option :value="4">4 题（加压）</option>
              </select>
            </label>
            <button class="btn btn-primary" :disabled="starting" @click="start">
              <span v-if="starting">正在抽题…</span>
              <span v-else>开始盘问</span>
            </button>
          </div>
          <p v-if="error" class="iv-err">{{ error }}</p>
          <p class="iv-hint">玩法提示：别只问「是什么」——多问「为什么这么设计、边界在哪、代价是什么、举个例子」。深层要点要先把表层聊开才会暴露。</p>
        </div>
      </section>

      <!-- 漏洞追踪板：互证真漏洞的生命周期 -->
      <section v-if="board && board.total > 0" class="sec">
        <div class="sec-head">
          <h2>漏洞追踪板</h2>
          <p>{{ board.hint }}</p>
        </div>
        <div class="card iv-board">
          <div class="iv-board-row iv-board-head">
            <span>考点</span><span>状态</span><span>盘问验证</span><span>掌握度</span><span>发现时间</span><span></span>
          </div>
          <div v-for="it in board.items" :key="it.tag" class="iv-board-row">
            <span class="ib-tag" :title="it.quote ? `你的原话：${it.quote}` : it.q">{{ it.tag }}</span>
            <span><i class="ib-status" :class="it.status === '已修复' ? 'ok' : it.status === '盘问验证中' ? 'mid' : 'bad'">{{ it.status }}</i></span>
            <span>问出 {{ it.probedCount }} 次 / 漏掉 {{ it.missedCount }} 次</span>
            <span>{{ it.mastery == null ? '—' : it.mastery }}</span>
            <span>{{ fmtDate(it.foundAt) }}</span>
            <span>
              <button v-if="it.status !== '已修复'" class="btn-ghost ib-drill" type="button"
                      :disabled="starting" @click="start(it.tag)">专项盘问</button>
            </span>
          </div>
        </div>
      </section>
    </template>

    <!-- ============ 盘问中 ============ -->
    <template v-else-if="phase === 'room'">
      <div class="page-head">
        <router-link class="back" to="/interviewer" @click.prevent="abandon">← 退出本场</router-link>
        <div class="rp-title">
          <div>
            <h1>盘问中 · {{ posName }}<i v-if="drillFocus" class="iv-badge">专项盘问 · {{ drillFocus }}</i></h1>
            <p>第 {{ qIndex + 1 }} / {{ questionCount }} 题 · 已追问 {{ rounds.length }} 轮 · 剩余隐藏考点 {{ hiddenLeft }}</p>
          </div>
          <div class="rp-acts">
            <button class="btn btn-ghost" :disabled="busy" @click="nextQ">换下一题</button>
            <button class="btn btn-primary" :disabled="busy" @click="finish">收卷出分</button>
          </div>
        </div>
      </div>

      <section class="sec">
        <div v-if="selfFocus && selfFocus.enough" class="card iv-focus">
          <b>带着你的漏洞去盘问</b>
          <p>{{ selfFocus.hint }}</p>
          <div class="iv-focus-tags">
            <span class="tg off" v-for="w in selfFocus.tags" :key="w.tag" :title="w.quote ? `你的原话：${w.quote}` : w.q">{{ w.tag }}<i v-if="w.count > 1">×{{ w.count }}</i></span>
          </div>
        </div>
        <div class="card conv">
          <div class="cand-row">
            <span class="who">候选人</span>
            <div class="bubble cand">
              <p class="cq">{{ question.q }}</p>
              <p class="ca">{{ question.answer }}</p>
            </div>
          </div>
          <div v-for="(r, i) in rounds" :key="i" class="iv-round">
            <div class="me-row">
              <div class="bubble me">{{ r.ask }}</div>
              <span class="who me-who">你</span>
            </div>
            <div class="cand-row">
              <span class="who">候选人</span>
              <div class="bubble cand">{{ r.reply }}</div>
            </div>
            <div class="judge" :class="{ good: r.hitNew > 0 }">
              <template v-if="r.hitNew > 0">
                <b>问到点上了</b>：挖出「{{ r.hitTags.join('、') }}」<i v-if="r.depth >= 2" class="iv-deep">深层</i> · 本轮提问 {{ r.quality }} 分
              </template>
              <template v-else-if="r.gated">
                <b>被挡回来了</b>：{{ r.tip }}
              </template>
              <template v-else>
                <b>没问出新东西</b>：{{ r.tip }}
              </template>
            </div>
            <div v-if="r.selfCheck" class="judge cross">
              <b>互证</b>：{{ r.selfCheck.note }}
            </div>
          </div>
        </div>

        <div class="askbar">
          <textarea v-model="draft" class="iv-input" rows="2" :disabled="busy"
            placeholder="向候选人提问…（试试：为什么这么设计？边界在哪？代价是什么？）"
            @keydown.enter.exact.prevent="ask" />
          <button class="btn btn-primary" :disabled="busy || !draft.trim()" @click="ask">
            <span v-if="busy">候选人思考中…</span>
            <span v-else>提问</span>
          </button>
        </div>
      </section>
    </template>

    <!-- ============ 提问质量报告 ============ -->
    <template v-else-if="phase === 'report' && report">
      <div class="page-head">
        <div class="rp-title">
          <div>
            <h1>提问质量报告</h1>
            <p>{{ report.posName }} · 共 {{ report.rounds }} 轮提问</p>
          </div>
          <div class="rp-acts">
            <button class="btn btn-ghost" @click="reset">再来一场</button>
            <router-link class="btn btn-primary" to="/setup">回去练答题</router-link>
          </div>
        </div>
      </div>

      <section class="sec">
        <div class="card iv-report-head">
          <div class="grade-box">
            <div class="gb-grade" :style="{ '--gc': gradeColor }">{{ report.grade }}</div>
            <div class="gb-score">{{ report.score }}<small>/100</small></div>
          </div>
          <div class="ivr-stats">
            <div class="ivr-stat"><em>{{ report.digRate }}%</em>考点挖掘率</div>
            <div class="ivr-stat"><em>{{ report.structRate }}%</em>结构化问法占比</div>
            <div class="ivr-stat"><em>{{ report.rounds }}</em>总提问轮数</div>
            <div class="ivr-stat"><em>{{ report.deepDug }}</em>挖到的深层考点</div>
            <div class="ivr-stat"><em>+{{ report.chainBonus }}</em>追问链加成</div>
          </div>
        </div>
      </section>

      <section class="sec">
        <div class="sec-head">
          <h2>逐题复盘：挖到了什么，漏掉了什么</h2>
          <p>「dug」是你问出来的考点，「missed」是直到换题还藏在候选人手里的。</p>
        </div>
        <div class="card ivq" v-for="(q, i) in report.questions" :key="i">
          <p class="ivq-q"><span class="ev-no">{{ String(i + 1).padStart(2, '0') }}</span>{{ q.q }}</p>
          <div class="ivq-line">
            <span class="tg on" v-for="t in q.dugTags" :key="t">{{ t }}</span>
            <span v-if="!q.dugTags.length" class="muted">没挖到任何隐藏考点</span>
          </div>
          <div class="ivq-line">
            <span class="tg off" v-for="t in q.missed" :key="t">{{ t }}</span>
            <span v-if="!q.missed.length" class="muted">全部挖出 ✓</span>
          </div>
          <p class="ivq-meta">追问 {{ q.asked }} 轮 · 挖出 {{ q.dug }} / {{ q.hidden }} 个隐藏考点<span v-if="q.deepDug > 0">（含 {{ q.deepDug }} 个深层）</span><i v-if="q.multiTurn" class="iv-chain">✓ 追问链</i></p>
        </div>
      </section>

      <section class="sec">
        <div class="sec-head"><h2>互证报告：两个角色互相印证</h2></div>
        <div class="card iv-cross">
          <p class="iv-cross-verdict">{{ report.cross.verdict }}</p>
          <div v-if="report.cross.enough && report.cross.covered.length" class="iv-cross-block">
            <b>这次问出来的（你其实知道答案长什么样）</b>
            <div class="iv-cross-list">
              <div v-for="w in report.cross.covered" :key="w.tag" class="iv-cross-item ok">
                <span class="tg on">{{ w.tag }}<i v-if="w.count > 1">×{{ w.count }}</i></span>
                <span v-if="w.quote" class="iv-quote">你的原话：「{{ w.quote }}」</span>
              </div>
            </div>
          </div>
          <div v-if="report.cross.enough && report.cross.uncovered.length" class="iv-cross-block">
            <b>两个角色都漏掉的（真漏洞，优先重练）</b>
            <div class="iv-cross-list">
              <div v-for="w in report.cross.uncovered" :key="w.tag" class="iv-cross-item bad">
                <span class="tg off">{{ w.tag }}<i v-if="w.count > 1">×{{ w.count }}</i></span>
                <span v-if="w.quote" class="iv-quote">你的原话：「{{ w.quote }}」</span>
              </div>
            </div>
          </div>
        </div>
      </section>

      <section v-if="report.nextPlan && report.nextPlan.length" class="sec">
        <div class="sec-head">
          <h2>漏洞重练计划：下一场练什么</h2>
          <p>{{ report.loopholeNote }}</p>
        </div>
        <div class="card iv-plan">
          <div v-for="(p, i) in report.nextPlan" :key="i" class="iv-plan-item">
            <span class="tg off">{{ p.tag }}</span>
            <div class="iv-plan-body">
              <p class="iv-plan-q">{{ p.q }}</p>
              <p class="iv-plan-how">{{ p.how }}</p>
            </div>
          </div>
        </div>
      </section>

      <section class="sec">
        <div class="sec-head"><h2>下一步怎么提升提问质量</h2></div>
        <div class="card ivadvice">
          <p v-for="(a, i) in report.advice" :key="i">{{ a }}</p>
        </div>
      </section>
    </template>
  </main>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { storeToRefs } from 'pinia'
import { useAppStore } from '../stores/app'
import { api } from '../api'
import { GRADE_COLOR } from '../utils/format'

const app = useAppStore()
const route = useRoute()
const { positions } = storeToRefs(app)

const phase = ref('setup')
const posId = ref('')
const qCount = ref(3)
const starting = ref(false)
const busy = ref(false)
const error = ref('')

const sid = ref('')
const posName = ref('')
const questionCount = ref(0)
const qIndex = ref(0)
const question = ref(null)
const rounds = ref([])
const hiddenLeft = ref(0)
const draft = ref('')
const report = ref(null)
const selfFocus = ref(null)
const board = ref(null)
const drillFocus = ref('')

const gradeColor = computed(() => GRADE_COLOR[report.value?.grade] || '#2B5CE6')

function fmtDate(ts) {
  if (!ts) return '—'
  const d = new Date(ts)
  return `${d.getMonth() + 1}月${d.getDate()}日`
}

async function loadBoard() {
  try {
    board.value = await api.interviewerLoopholes()
  } catch {
    board.value = null
  }
}

async function start(focusTag = null) {
  if (starting.value) return
  starting.value = true
  error.value = ''
  try {
    // 专项盘问：考点锁定（v2.4），岗位交给服务端按考点挑题
    const res = await api.interviewerStart(focusTag ? '' : posId.value, qCount.value, focusTag)
    drillFocus.value = focusTag || ''
    sid.value = res.sessionId
    posName.value = res.position
    questionCount.value = res.questionCount
    selfFocus.value = res.selfFocus || null
    qIndex.value = 0
    question.value = res.question
    rounds.value = []
    hiddenLeft.value = -1
    phase.value = 'room'
  } catch (e) {
    error.value = e.message
  } finally {
    starting.value = false
  }
}

async function ask() {
  const q = draft.value.trim()
  if (!q || busy.value || !sid.value) return
  busy.value = true
  try {
    const res = await api.interviewerAsk(sid.value, q)
    rounds.value.push(res)
    hiddenLeft.value = res.hiddenLeft
    draft.value = ''
    if (res.nextQuestion) {
      question.value = res.nextQuestion
      qIndex.value = res.qIndex + 1
      rounds.value = []
    }
  } catch (e) {
    error.value = e.message
  } finally {
    busy.value = false
  }
}

async function nextQ() {
  if (busy.value || !sid.value) return
  busy.value = true
  try {
    const res = await api.interviewerNext(sid.value)
    if (res.finished) {
      report.value = res.report
      phase.value = 'report'
    } else {
      question.value = res.question
      qIndex.value = res.qIndex
      rounds.value = []
      hiddenLeft.value = -1
    }
  } catch (e) {
    error.value = e.message
  } finally {
    busy.value = false
  }
}

async function finish() {
  if (busy.value || !sid.value) return
  busy.value = true
  try {
    report.value = await api.interviewerFinish(sid.value)
    phase.value = 'report'
  } catch (e) {
    error.value = e.message
  } finally {
    busy.value = false
  }
}

/** 退出未完成的本场：直接回开局页，会话留在服务端过期即可。 */
function abandon() {
  reset()
}

function reset() {
  phase.value = 'setup'
  sid.value = ''
  rounds.value = []
  report.value = null
  selfFocus.value = null
  draft.value = ''
  error.value = ''
  loadBoard() // 收卷后再回开局页时刷新追踪板
}

onMounted(() => {
  app.loadMeta()
  loadBoard()
  // 从报告页「去专项盘问」跳转进来：带上要盘的考点直接开局
  const ft = route.query.focus
  if (ft && typeof ft === 'string') start(ft)
})
</script>

<style scoped>
.iv-setup{padding:26px 30px}
.iv-why{font-size:14.5px;color:var(--ink-2);line-height:1.8;max-width:760px}
.iv-why b{color:var(--ink)}
.iv-form{display:flex;gap:18px;align-items:flex-end;flex-wrap:wrap;margin-top:20px}
.iv-form label{display:flex;flex-direction:column;gap:7px}
.iv-form label span{font-size:13px;color:var(--muted)}
.iv-select{height:42px;padding:0 12px;border:1px solid var(--line);border-radius:10px;background:#fff;font:inherit;min-width:190px;color:var(--ink)}
.iv-err{margin-top:14px;color:var(--red);font-size:13.5px}
.iv-hint{margin-top:16px;font-size:12.5px;color:var(--muted)}

.conv{padding:22px 24px;display:flex;flex-direction:column;gap:18px}
.cand-row,.me-row{display:flex;gap:12px;align-items:flex-start}
.me-row{flex-direction:row-reverse}
.who{flex-shrink:0;width:52px;text-align:center;font-size:12px;color:var(--muted);padding-top:10px}
.me-who{color:var(--primary);font-weight:600}
.bubble{border-radius:12px;padding:12px 16px;font-size:14px;line-height:1.7;max-width:calc(100% - 80px)}
.bubble.cand{background:var(--line-2);color:var(--ink-2)}
.bubble.me{background:var(--primary-l);color:var(--ink);border:1px solid #C9D8FB}
.bubble .cq{font-weight:650;color:var(--ink);margin-bottom:6px}
.judge{font-size:13px;color:var(--muted);padding:2px 4px 0 64px;line-height:1.6}
.judge b{color:var(--red)}
.judge.good b{color:var(--green)}
.judge.cross{color:var(--ink-2)}
.judge.cross b{color:#7c3aed}

.iv-focus{padding:16px 22px;margin-bottom:14px;background:#faf7ff;border-color:#e0d0ff}
.iv-focus b{color:#7c3aed;font-size:13.5px}
.iv-focus p{font-size:12.5px;color:var(--muted);margin:6px 0}
.iv-focus-tags{display:flex;gap:8px;flex-wrap:wrap}
.iv-focus-tags i{font-style:normal;font-size:10px;opacity:.75;margin-left:2px}
.iv-cross{padding:20px 26px}
.iv-cross-verdict{font-size:14px;color:var(--ink-2);line-height:1.8;background:#f7f9fc;border-left:3px solid #7c3aed;border-radius:6px;padding:11px 14px}
.iv-cross-block{margin-top:14px}
.iv-cross-block>b{font-size:13px;color:var(--ink)}
.iv-cross-list{display:flex;flex-direction:column;gap:8px;margin-top:8px}
.iv-cross-item{display:flex;flex-direction:column;gap:4px;font-size:12.5px}
.iv-cross-item.ok .tg{background:#e7f7ef;color:#0e9f6e}
.iv-cross-item.bad .tg{background:#fdecec;color:#dc2626}
.iv-quote{color:var(--muted);font-size:12px;line-height:1.6}
.tg i{font-style:normal;font-size:10px;opacity:.75;margin-left:2px}

.askbar{display:flex;gap:12px;align-items:flex-end;margin-top:14px}
.iv-input{flex:1;border:1px solid var(--line);border-radius:12px;padding:12px 14px;font:inherit;resize:vertical;background:#fff;color:var(--ink)}
.iv-input:focus{outline:2px solid var(--primary-l);border-color:var(--primary)}

.iv-report-head{padding:24px 28px;display:flex;gap:34px;align-items:center;flex-wrap:wrap}
.ivr-stats{display:flex;gap:26px;flex-wrap:wrap}
.ivr-stat{display:flex;flex-direction:column;gap:2px;font-size:12.5px;color:var(--muted)}
.ivr-stat em{font-style:normal;font-size:22px;font-weight:750;color:var(--ink)}
.ivq{padding:16px 22px;margin-bottom:12px}
.ivq-q{font-size:14.5px;font-weight:600;line-height:1.7;margin-bottom:10px}
.ivq-line{display:flex;gap:8px;flex-wrap:wrap;margin:6px 0;align-items:center}
.ivq-meta{font-size:12.5px;color:var(--muted);margin-top:8px}
.iv-deep{font-style:normal;font-size:10.5px;color:#7c3aed;background:#f1e9ff;border-radius:4px;padding:1px 5px;margin:0 2px;vertical-align:1px}
.iv-chain{font-style:normal;font-size:10.5px;color:#0e9f6e;background:#e7f7ef;border-radius:4px;padding:1px 5px;margin-left:6px}
.iv-board{padding:8px 18px}
.iv-board-row{display:grid;grid-template-columns:1.5fr .9fr 1.2fr .6fr .7fr auto;gap:10px;align-items:center;padding:10px 0;border-bottom:1px solid var(--line-2);font-size:12.5px;color:var(--ink-2)}
.ib-drill{font-size:11.5px;padding:3px 10px;border-radius:6px;cursor:pointer}
.iv-badge{font-style:normal;font-size:11.5px;font-weight:500;color:#b7791f;background:#fff7e0;border-radius:6px;padding:2px 8px;margin-left:10px;vertical-align:2px}
.iv-board-row:last-child{border-bottom:none}
.iv-board-head{font-size:11.5px;color:var(--muted);border-bottom:1px solid var(--line)}
.ib-tag{font-weight:600;color:var(--ink);cursor:help}
.ib-status{font-style:normal;font-size:11px;border-radius:5px;padding:2px 8px}
.ib-status.ok{background:#e7f7ef;color:#0e9f6e}
.ib-status.mid{background:#fff7e0;color:#b7791f}
.ib-status.bad{background:#fdecec;color:#dc2626}
.iv-plan{padding:16px 22px}
.iv-plan-item{display:flex;gap:12px;align-items:flex-start;padding:10px 0;border-bottom:1px solid var(--line-2)}
.iv-plan-item:last-child{border-bottom:none}
.iv-plan-body{flex:1}
.iv-plan-q{font-size:13.5px;font-weight:600;color:var(--ink);line-height:1.6}
.iv-plan-how{font-size:12.5px;color:var(--muted);margin-top:4px;line-height:1.7}
.ivadvice{padding:20px 26px}
.ivadvice p{font-size:14px;color:var(--ink-2);line-height:1.8;margin:8px 0}
</style>
