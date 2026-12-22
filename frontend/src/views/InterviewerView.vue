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
          <p class="iv-hint">玩法提示：别只问「是什么」——多问「为什么这么设计、边界在哪、代价是什么、举个例子」。</p>
        </div>
      </section>
    </template>

    <!-- ============ 盘问中 ============ -->
    <template v-else-if="phase === 'room'">
      <div class="page-head">
        <router-link class="back" to="/interviewer" @click.prevent="abandon">← 退出本场</router-link>
        <div class="rp-title">
          <div>
            <h1>盘问中 · {{ posName }}</h1>
            <p>第 {{ qIndex + 1 }} / {{ questionCount }} 题 · 已追问 {{ rounds.length }} 轮 · 剩余隐藏考点 {{ hiddenLeft }}</p>
          </div>
          <div class="rp-acts">
            <button class="btn btn-ghost" :disabled="busy" @click="nextQ">换下一题</button>
            <button class="btn btn-primary" :disabled="busy" @click="finish">收卷出分</button>
          </div>
        </div>
      </div>

      <section class="sec">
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
                <b>问到点上了</b>：挖出「{{ r.hitTags.join('、') }}」· 本轮提问 {{ r.quality }} 分
              </template>
              <template v-else>
                <b>没问出新东西</b>：{{ r.tip }}
              </template>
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
            <div class="ivr-stat"><em>{{ report.repeated }}</em>重复提问</div>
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
          <p class="ivq-meta">追问 {{ q.asked }} 轮 · 挖出 {{ q.dug }} / {{ q.hidden }} 个隐藏考点</p>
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
import { storeToRefs } from 'pinia'
import { useAppStore } from '../stores/app'
import { api } from '../api'
import { GRADE_COLOR } from '../utils/format'

const app = useAppStore()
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

const gradeColor = computed(() => GRADE_COLOR[report.value?.grade] || '#2B5CE6')

async function start() {
  if (starting.value) return
  starting.value = true
  error.value = ''
  try {
    const res = await api.interviewerStart(posId.value, qCount.value)
    sid.value = res.sessionId
    posName.value = res.position
    questionCount.value = res.questionCount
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
  draft.value = ''
  error.value = ''
}

onMounted(() => app.loadMeta())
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
.ivadvice{padding:20px 26px}
.ivadvice p{font-size:14px;color:var(--ink-2);line-height:1.8;margin:8px 0}
</style>
