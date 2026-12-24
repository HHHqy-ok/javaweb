<template>
  <div class="room" :style="{ '--c': color }">
    <header class="room-top">
      <div class="rt-left">
        <span class="rt-dot" />
        <div>
          <b>{{ posName }}</b>
          <i>
            {{ posTag }} · {{ levelText }} · 第 <em>{{ Math.min(qIndex + 1, total) }}</em>/{{ total }} 题
          </i>
          <span v-if="focusText" class="rt-focus" :title="focusReason">弱项专练 · {{ focusText }}</span>
          <span v-if="aiOn" class="rt-ai" title="面试官的话由大模型结合你的回答实时生成">AI 面试官</span>
        </div>
      </div>
      <div class="rt-mid">
        <div class="bar"><i :style="{ width: `${(qIndex / total) * 100}%` }" /></div>
      </div>
      <div class="rt-right">
        <span class="clock">{{ fmtClock(seconds) }}</span>
        <button class="icon-btn" :class="{ on: tts }" :title="tts ? '关闭朗读' : '面试官朗读'" @click="toggleTts">
          {{ tts ? '🔊' : '🔈' }}
        </button>
        <button class="icon-btn" title="结束本场" @click="quit">✕</button>
      </div>
    </header>

    <div ref="dlg" class="dialogue">
      <div v-for="(m, i) in msgs" :key="i" class="msg" :class="[m.role, { fu: m.fu }]">
        <template v-if="m.role === 'hint'">
          <div class="hint-card">
            <div class="hint-head">
              <b>考点反馈</b>
              <span>覆盖 <em>{{ m.cov }}%</em></span>
            </div>
            <p v-if="m.hits.length" class="hint-row hit">
              <i>命中</i><span v-for="h in m.hits" :key="h">{{ h }}</span>
            </p>
            <p v-if="m.miss.length" class="hint-row miss">
              <i>缺失</i><span v-for="h in m.miss" :key="h">{{ h }}</span>
            </p>
            <p v-if="!m.hits.length && !m.miss.length" class="hint-row">
              本题按表达与结构评估，没有关键词匹配项；报告里有逐句证据。
            </p>
          </div>
        </template>
        <template v-else>
          <div v-if="m.role === 'ai'" class="ava" v-html="MARK" />
          <div class="bub">
            <div class="who">{{ m.role === 'ai' ? '面试官' : '我' }}<em v-if="m.fu" class="fu-badge">追问</em></div>
            <div class="txt">
              <span v-if="m.typing" class="cursor" />
              <template v-else>{{ m.text }}</template>
            </div>
          </div>
        </template>
      </div>
      <div v-if="loading" class="msg ai">
        <div class="ava" v-html="MARK" />
        <div class="bub"><div class="who">面试官</div><div class="txt">正在准备这场面试…</div></div>
      </div>
    </div>

    <footer class="composer">
      <div class="cp-head">
        <span>{{ tip }}</span>
        <span class="cp-count"><em>{{ charCount }}</em> 字<span>{{ rateText }}</span></span>
      </div>
      <textarea
        ref="ta"
        v-model="draft"
        :disabled="pending || loading || ended"
        placeholder="在这里作答，回车换行，Ctrl / ⌘ + Enter 提交"
        @input="onInput"
        @keydown="onKey"
      />
      <div class="cp-acts">
        <button v-if="mode === 'voice'" class="btn btn-mic" :class="{ rec }" :disabled="!recogSupported" @click="toggleMic">
          {{ rec ? '■ 正在听…' : '● 按住说话' }}
        </button>
        <button class="btn btn-ghost" :disabled="pending || loading" @click="skip">跳过这题</button>
        <button class="btn btn-primary" :disabled="pending || loading || ended" @click="submit()">提交回答</button>
      </div>
    </footer>

    <div v-if="error" class="room-err">{{ error }}</div>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAppStore } from '../stores/app'
import { api } from '../api'
import { clock as fmtClock, LEVEL_LABEL, catLabel } from '../utils/format'

const MARK = `<svg viewBox="0 0 32 32" fill="none" aria-hidden="true">
  <rect x="2.5" y="4" width="27" height="24" rx="6" stroke="currentColor" stroke-width="2"/>
  <path d="M9 11.5v9M14 11.5v9M19 11.5v9" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>
  <circle cx="24" cy="16" r="2.2" fill="currentColor"/>
</svg>`

const route = useRoute()
const router = useRouter()
const app = useAppStore()

const id = route.params.id
const dlg = ref(null)
const ta = ref(null)

const msgs = ref([])
const loading = ref(true)
const pending = ref(false)
const ended = ref(false)
const error = ref('')
const draft = ref('')
const charCount = ref(0)
const rateText = ref('')
const seconds = ref(0)
const tts = ref(false)
const rec = ref(false)

const sess = ref(null)
const qIndex = ref(0)
const round = ref(0)
/** 后端接了模型才显示「AI 面试官」，否则不给出误导性的标记。 */
const aiOn = computed(() => !!app.meta?.ai)
const color = ref('#2B5CE6')
const posName = ref('')
const posTag = ref('')
const levelText = ref('标准面')
const mode = ref('text')
const tip = ref('想清楚再说：结论 → 分点 → 收口')
/** 弱项专练场次：显示本场重点维度，提示这不是随机组卷。 */
const focusText = ref('')
const focusReason = ref('')

let qStart = Date.now()
let clockTimer = null
let recog = null
let recogBase = ''

const total = computed(() => sess.value?.questions?.length || 0)
const recogSupported = computed(() => !!(window.SpeechRecognition || window.webkitSpeechRecognition))

function scrollDown() {
  nextTick(() => {
    if (dlg.value) dlg.value.scrollTop = dlg.value.scrollHeight
  })
}

function sleep(ms) {
  return new Promise((r) => setTimeout(r, ms))
}

function speak(text) {
  if (!tts.value || !window.speechSynthesis) return
  const u = new SpeechSynthesisUtterance(text)
  u.lang = 'zh-CN'
  u.rate = 1.02
  window.speechSynthesis.speak(u)
}

/** 逐字显示，模拟面试官正在说话；返回 Promise 便于串联下一步。
 *  opts.fu     → 追问条：带「追问」徽标的高亮样式
 *  opts.silent → 静默入列：这句话已在整段 reaction 里念过，只补一条高亮，不再口播/逐字
 */
async function say(text, opts = {}) {
  if (opts.silent) {
    msgs.value.push({ role: 'ai', text, typing: false, fu: !!opts.fu })
    scrollDown()
    return
  }
  pending.value = true
  const msg = { role: 'ai', text: '', typing: true, fu: !!opts.fu }
  msgs.value.push(msg)
  scrollDown()
  speak(text)
  const step = Math.max(1, Math.round(text.length / 90))
  for (let i = 0; i <= text.length; i += step) {
    msg.text = text.slice(0, i)
    scrollDown()
    await sleep(16)
  }
  msg.text = text
  msg.typing = false
  pending.value = false
  scrollDown()
  await sleep(180)
}

function addMe(text) {
  msgs.value.push({ role: 'me', text, typing: false })
  scrollDown()
}

/** 回放已答轮次：刷新后不再从问候语重来，直接铺开记录，停在当前待答题。 */
function replay(turns) {
  const briefs = (sess.value.questions || []).map((q) => [q.id, q])
  const indexOf = new Map(briefs.map(([id], i) => [id, i]))
  const byId = new Map(briefs)
  for (const t of turns) {
    const no = (indexOf.has(t.qid) ? indexOf.get(t.qid) : 0) + 1
    const b = byId.get(t.qid)
    const tag = b ? catLabel(app.cats, b.cat) : '题目'
    const head = t.round === 0 ? `〔${tag} · 第 ${no} 题〕` : '〔追问〕'
    msgs.value.push({ role: 'ai', text: `${head}${t.q || b?.q || ''}` })
    msgs.value.push({
      role: 'me',
      text: t.answer ? t.answer : '（跳过本题）'
    })
  }
  scrollDown()
}

function askQuestion(q) {
  qStart = Date.now()
  round.value = 0
  const tag = catLabel(app.cats, q.cat)
  return say(`〔${tag} · 第 ${qIndex.value + 1} 题〕${q.q}`).then(() => {
    tip.value = '建议 60–180 字：先给结论，再分点，最后收一句'
  })
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const meta = await app.loadMeta()
    sess.value = await api.session(id)

    const p = sess.value.position
    posName.value = p?.name || '模拟面试'
    posTag.value = p?.tag || ''
    color.value = p?.color || '#2B5CE6'
    levelText.value = `${LEVEL_LABEL[sess.value.level] || '标准'}面`
    mode.value = sess.value.mode
    qIndex.value = sess.value.cursor || 0
    round.value = sess.value.round || 0

    if (sess.value.status === 'FINISHED') {
      router.replace(`/report/${id}`)
      return
    }
    if (mode.value === 'voice') tip.value = '点击麦克风开始说话，说完点"提交回答"'

    let intro = null
    try {
      intro = JSON.parse(sessionStorage.getItem(`mocklens.intro.${id}`) || 'null')
    } catch { /* 忽略 */ }

    try {
      const f = JSON.parse(sessionStorage.getItem(`mocklens.focus.${id}`) || 'null')
      if (f?.focus?.length) {
        focusText.value = f.focus.join(' · ')
        focusReason.value = f.reason || ''
      }
    } catch { /* 忽略 */ }

    loading.value = false
    const turns = sess.value.turns || []
    const hasTurns = turns.length > 0
    if (hasTurns) {
      replay(turns)
    } else {
      const greeting =
        intro?.greeting ||
        `你好，我是${posName.value}这个岗位的面试官。今天大概 ${total.value} 道题，会有追问，你可以想清楚再答。`
      await say(greeting)
    }

    // 已发出但还没作答的追问要接着问，否则刷新后会退回原题
    if (sess.value.followUp) {
      await say(sess.value.followUp, { fu: true })
      tip.value = '追问环节：补充新信息，不要重复上一句'
      ta.value?.focus()
      qStart = Date.now()
      return
    }

    const q = sess.value.questions[qIndex.value]
    if (!q) {
      await finish()
      return
    }
    await askQuestion(q)
  } catch (e) {
    loading.value = false
    error.value = e.message
  }
}

async function submit(forceText) {
  if (pending.value || loading.value || ended.value) return
  const text = (forceText ?? draft.value).trim()
  if (!text) {
    ta.value?.focus()
    ta.value?.classList.remove('shake')
    void ta.value?.offsetWidth
    ta.value?.classList.add('shake')
    return
  }
  await send(text, false)
}

async function skip() {
  if (pending.value || loading.value) return
  addMe('（跳过本题）')
  await send('', true)
}

async function send(text, skipped) {
  const q = sess.value.questions[qIndex.value]
  if (!q) return
  if (!skipped) addMe(text)

  draft.value = ''
  charCount.value = 0
  rateText.value = ''
  const dur = Date.now() - qStart
  const rate = mode.value === 'voice' && dur > 4000 ? Math.round(text.replace(/\s/g, '').length / (dur / 60000)) : null

  try {
    const res = await api.answer(id, {
      questionId: q.id,
      text: skipped ? '' : text,
      skipped,
      durationMs: dur,
      rate
    })

    if (res.reaction) await say(res.reaction)

    // 考点即时反馈：把引擎命中的/缺失的考点当场亮出来，评分从「事后审判」变成现场指导
    if (res.analysis && !skipped) {
      msgs.value.push({
        role: 'hint',
        cov: res.analysis.cov ?? 0,
        hits: res.analysis.hits || [],
        miss: res.analysis.missing || []
      })
      scrollDown()
    }

    if (res.finished) {
      await say('这一场到这里。报告我整理好了，下面每一条结论都能点回你的原话。')
      await sleep(400)
      await finish()
      return
    }

    if (res.followUp) {
      round.value = res.followUp.round
      // 追问单独成条高亮；模型把追问混在 reaction 里念过了（inSpeech）就静默入列，不重复口播
      await say(res.followUp.text, { fu: true, silent: !!res.followUp.inSpeech })
      tip.value = '追问环节：补充新信息，不要重复上一句'
      ta.value?.focus()
      qStart = Date.now()
      return
    }

    if (res.nextQuestion) {
      qIndex.value = res.questionIndex
      await askQuestion(res.nextQuestion)
      ta.value?.focus()
    }
  } catch (e) {
    error.value = e.message
    if (e.status === 409) {
      await sleep(600)
      router.replace(`/report/${id}`)
    }
  }
}

async function finish() {
  if (ended.value) return
  ended.value = true
  stopTimers()
  try {
    await api.finish(id)
    router.replace(`/report/${id}`)
  } catch (e) {
    error.value = e.message
    ended.value = false
  }
}

async function quit() {
  const answered = msgs.value.filter((m) => m.role === 'me').length
  if (answered >= 2) {
    if (window.confirm('结束本场并生成报告？剩余题目不计入。')) await finish()
  } else if (window.confirm('结束本场？本场作答将全部丢弃。')) {
    try {
      await api.remove(id)
    } catch { /* 删除失败不影响离开 */ }
    stopTimers()
    router.push('/')
  }
}

function onKey(e) {
  if ((e.metaKey || e.ctrlKey) && e.key === 'Enter') {
    e.preventDefault()
    submit()
  }
}

function onInput() {
  const n = draft.value.replace(/\s/g, '').length
  charCount.value = n
  if (mode.value === 'voice') {
    const min = (Date.now() - qStart) / 60000
    if (min > 0.08) rateText.value = ` · 约 ${Math.round(n / min)} 字/分`
  }
}

function toggleTts() {
  tts.value = !tts.value
  if (!tts.value && window.speechSynthesis) window.speechSynthesis.cancel()
}

function toggleMic() {
  const R = window.SpeechRecognition || window.webkitSpeechRecognition
  if (!R) return
  if (!recog) {
    recog = new R()
    recog.lang = 'zh-CN'
    recog.continuous = true
    recog.interimResults = true
    recog.onstart = () => {
      rec.value = true
      recogBase = draft.value
    }
    recog.onend = () => { rec.value = false }
    recog.onerror = () => { rec.value = false }
    recog.onresult = (e) => {
      let fin = ''
      let interim = ''
      for (let i = e.resultIndex; i < e.results.length; i++) {
        const t = e.results[i][0].transcript
        if (e.results[i].isFinal) fin += t
        else interim += t
      }
      draft.value = `${recogBase}${fin}${interim}`.trim()
      onInput()
    }
  }
  if (rec.value) recog.stop()
  else {
    try { recog.start() } catch { /* 已在监听 */ }
  }
}

function stopTimers() {
  if (clockTimer) clearInterval(clockTimer)
  clockTimer = null
  try { recog?.stop() } catch { /* ignore */ }
  if (window.speechSynthesis) window.speechSynthesis.cancel()
}

onMounted(() => {
  load()
  clockTimer = setInterval(() => { seconds.value += 1 }, 1000)
})

onBeforeUnmount(stopTimers)
</script>

<style scoped>
.room-err {
  position: fixed; left: 50%; bottom: 22px; transform: translateX(-50%);
  background: #D9483B; color: #fff; font-size: 12.5px; padding: 9px 16px;
  border-radius: 10px; z-index: 40; box-shadow: 0 10px 26px rgba(217, 72, 59, .35);
}
</style>
