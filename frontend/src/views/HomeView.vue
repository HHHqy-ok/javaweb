<template>
  <main class="wrap">
    <section class="hero">
      <div class="hero-copy">
        <h1>每一次开口，<br />都有据可依。</h1>
        <p class="lede">
          不是"给你打个分"，而是把每条结论都指回你的原话—— 哪一句答对了、哪一层没讲到、下一题该往哪补。选题、追问、评分、复盘，
          全部在本地完成。
        </p>
        <div class="hero-acts">
          <router-link class="btn btn-primary btn-lg" to="/setup">选择岗位，开始一场</router-link>
          <router-link v-if="last" class="btn btn-ghost btn-lg" :to="`/report/${last.id}`">看上次的报告</router-link>
        </div>
        <div class="hero-meta">
          <span><b>{{ stats.questions }}</b> 道真题</span>
          <span><b>{{ stats.positions }}</b> 个岗位模型</span>
          <span><b>{{ stats.units }}</b> 条知识库</span>
          <span><b>6</b> 维评分</span>
        </div>
      </div>

      <div class="hero-side">
        <div v-if="loading" class="card card-empty">
          <div class="ce-ico" v-html="MARK" />
          <p>正在读取训练记录…</p>
        </div>
        <div v-else-if="last" class="card card-last">
          <div class="cl-top"><span>最近一场</span><em>{{ fmtDate(last.endedAt) }}</em></div>
          <div class="cl-main">
            <div class="cl-grade" :class="`g-${last.grade}`">{{ last.grade }}</div>
            <div>
              <div class="cl-score">{{ last.total }}<small>/100</small></div>
              <div class="cl-pos">{{ last.posName }}</div>
            </div>
          </div>
          <div class="cl-dims">
            <i v-for="d in dims.slice(0, 4)" :key="d.key" :style="{ '--v': `${last.dims[d.key] || 0}%` }">
              <span>{{ d.name.slice(0, 2) }}</span>
            </i>
          </div>
          <router-link class="cl-link" :to="`/report/${last.id}`">打开报告 →</router-link>
        </div>
        <div v-else class="card card-empty">
          <div class="ce-ico" v-html="MARK" />
          <p>还没有训练记录。<br />跑完一场，这里会出现你的能力雷达。</p>
          <router-link class="btn btn-primary btn-sm" to="/setup">开始第一场</router-link>
        </div>
      </div>
    </section>

    <section class="sec study-sec">
      <div class="study-grid">
        <div class="card study-card">
          <div class="sc-head">
            <b>每日打卡</b>
            <em v-if="checkin">连续 {{ checkin.streak }} 天 · 累计 {{ checkin.total }} 天</em>
          </div>
          <button v-if="checkin && !checkin.checkedToday" class="btn btn-primary btn-sm" :disabled="checking" @click="doCheckin">
            {{ checking ? '打卡中…' : '今日打卡' }}
          </button>
          <p v-else class="sc-done">今天已打卡 ✓ 保持节奏最重要。</p>
        </div>
        <div class="card study-card">
          <div class="sc-head">
            <b>训练目标</b>
            <button class="tiny-btn" @click="goalShow = !goalShow">{{ goalShow ? '收起' : '设个目标' }}</button>
          </div>
          <div v-if="goals.length" class="g-list">
            <template v-for="g in goals" :key="g.id">
              <div class="g-row">
                <div>
                  <b>{{ g.positionName }}</b>
                  <span>目标 {{ g.targetScore }} 分 / {{ g.targetSessions }} 场</span>
                </div>
                <div class="g-bar"><i :style="{ width: `${g.sessionsPct}%` }" /></div>
                <em>{{ g.sessions }}/{{ g.targetSessions }} 场{{ g.achieved ? ' · 已达成 ✓' : '' }}</em>
                <button class="tiny-btn del" @click="delGoal(g.id)">删</button>
              </div>
              <div v-if="g.remindMsg" class="g-remind">📣 管理员提醒：{{ g.remindMsg }}</div>
            </template>
          </div>
          <p v-else class="sc-hint">还没定目标——定一个，进度条会推着你练。</p>
          <div v-if="goalShow" class="g-form">
            <select v-model="gPos" class="g-select">
              <option value="">选岗位</option>
              <option v-for="p in positions" :key="p.id" :value="p.id">{{ p.name }}</option>
            </select>
            <input v-model.number="gScore" type="number" min="1" max="100" class="g-input" title="目标总分" />
            <input v-model.number="gCount" type="number" min="1" max="50" class="g-input" title="目标场次" />
            <button class="btn btn-primary btn-sm" :disabled="!gPos || gSaving" @click="saveGoal">保存</button>
          </div>
          <p v-if="gErr" class="sc-err">{{ gErr }}</p>
        </div>
        <div class="card study-card">
          <div class="sc-head"><b>意见反馈</b><em>管理员会在这里回复你</em></div>
          <textarea v-model="fbText" class="fb-input" rows="2" maxlength="1000"
                    placeholder="用着哪里不顺、想要什么功能？写给我们"></textarea>
          <div class="fb-actions">
            <input v-model="fbContact" class="fb-contact" maxlength="60" placeholder="联系方式（选填）" />
            <button class="btn btn-primary btn-sm" :disabled="!fbText.trim() || fbSaving" @click="submitFeedback">
              {{ fbSaving ? '提交中…' : '提交反馈' }}
            </button>
          </div>
          <p v-if="fbMsg" class="fb-ok">{{ fbMsg }}</p>
          <div v-if="myFb.length" class="fb-list">
            <div v-for="f in myFb" :key="f.id" class="fb-row">
              <span class="fb-txt">{{ f.content }}</span>
              <em :class="f.status === 'WAITING' ? 'wait' : 'done'">
                {{ f.status === 'DONE' ? '已处理' : f.status === 'IGNORED' ? '已忽略' : '处理中' }}</em>
              <p v-if="f.reply" class="fb-reply">↳ {{ f.reply }}</p>
            </div>
          </div>
        </div>
      </div>
    </section>

    <section class="sec">
      <div class="sec-head">
        <h2>选一个岗位，题目和权重都会跟着换</h2>
        <p>同一道「介绍你的项目」，在 {{ positions.length }} 个岗位下的评分口径并不相同。</p>
      </div>
      <div v-for="g in groups" :key="g.name" class="job-group">
        <div class="jg-head">
          <span>{{ g.name }}</span>
          <em>{{ g.items.length }} 个岗位</em>
        </div>
        <div class="job-grid">
          <router-link
            v-for="p in g.items"
            :key="p.id"
            class="job-card"
            :to="`/setup?pos=${p.id}`"
            :style="{ '--c': p.color }"
          >
            <div class="jc-top">
              <span class="jc-tag">{{ p.tag }}</span>
              <i class="jc-bat" :style="{ '--w': `${(p.weight.tech || 0) * 100}%` }" />
            </div>
            <h3>{{ p.name }}</h3>
            <p>{{ p.intro }}</p>
            <div class="jc-jd">
              <em v-for="j in (p.jd || []).slice(0, 4)" :key="j">{{ j }}</em>
            </div>
            <div class="jc-foot"><span>{{ p.salary }}</span><b>进入 →</b></div>
          </router-link>
        </div>
      </div>
    </section>

    <section class="sec">
      <div class="sec-head">
        <h2>选岗追问</h2>
        <p>拿不准选哪个岗？直接问选岗顾问：这个岗看重什么、我现在差在哪、下一步练什么。</p>
      </div>
      <div class="card ask-card">
        <div class="ask-row">
          <select v-model="askPos" class="ask-pos">
            <option value="">全部岗位（横向比较）</option>
            <option v-for="p in positions" :key="p.id" :value="p.id">{{ p.name }}</option>
          </select>
          <input
            v-model="askQ"
            class="ask-input"
            placeholder="例如：这个岗位看重什么？我现在该怎么准备？"
            @keyup.enter="ask"
          />
          <button class="btn btn-primary" :disabled="asking || !askQ.trim()" @click="ask">
            {{ asking ? '顾问思考中…' : '提问' }}
          </button>
        </div>
        <p v-if="askErr" class="ask-err">{{ askErr }}</p>
        <div v-else-if="askA" class="ask-a">
          <span class="ask-src">{{ askA.source === 'ai' ? 'AI 顾问' : '规则顾问' }}</span>
          <p class="ask-answer">{{ askA.answer }}</p>
          <em v-if="askA.positionName">围绕岗位：{{ askA.positionName }}</em>
          <em v-else-if="askA.candidates?.length">
            参考岗位：{{ askA.candidates.map((c) => c.name).join('、') }}
          </em>
        </div>
        <p v-else class="ask-hint">回答基于你的真实成绩与岗位评估口径，不空谈；提问越具体，建议越可执行。</p>
      </div>
    </section>

    <section class="sec">
      <div class="bank-cta">
        <div class="bc-main">
          <span class="bc-eyebrow">题库 · BANK</span>
          <h3>{{ stats.questions }} 道题，按题型归档，按弱项组卷</h3>
          <p>每道题都能展开看评分要点、答题骨架与常见失分；收藏或勾选几道，直接攒成一场，不必每次随机抽。</p>
        </div>
        <div class="bc-side">
          <span class="bc-num">{{ Math.round(stats.questions / Math.max(1, stats.positions)) }}<small> 道 / 岗位</small></span>
          <router-link class="btn btn-primary" to="/bank">进题库挑题 →</router-link>
        </div>
      </div>
    </section>

    <section class="sec">
      <div class="sec-head">
        <h2>一场面试被拆成六个可测的量</h2>
        <p>分数不是模型拍脑袋给的——每个维度都有明确的判定口径。</p>
      </div>
      <div class="dim-grid">
        <div v-for="(d, i) in dims" :key="d.key" class="dim-cell">
          <span class="dc-no">{{ String(i + 1).padStart(2, '0') }}</span>
          <h4>{{ d.name }}<i>{{ d.en }}</i></h4>
          <p>{{ d.desc }}</p>
        </div>
      </div>
    </section>

    <section v-if="recs.length" class="sec">
      <div class="sec-head">
        <h2>你的成长曲线</h2>
        <p>共 {{ recs.length }} 场，最高 {{ best }} 分。</p>
      </div>
      <div class="card chart-card"><TrendChart :points="points" :height="230" /></div>
    </section>

    <div v-if="error" class="err-box">
      {{ error }}
      <button class="btn btn-sm btn-ghost" style="margin-left: 12px" @click="load">重试</button>
    </div>
  </main>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { storeToRefs } from 'pinia'
import { useAppStore } from '../stores/app'
import { api } from '../api'
import { fmtDate, fmtDay } from '../utils/format'
import TrendChart from '../components/TrendChart.vue'

const MARK = `<svg viewBox="0 0 32 32" fill="none" aria-hidden="true">
  <rect x="2.5" y="4" width="27" height="24" rx="6" stroke="currentColor" stroke-width="2"/>
  <path d="M9 11.5v9M14 11.5v9M19 11.5v9" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>
  <circle cx="24" cy="16" r="2.2" fill="currentColor"/>
</svg>`

const app = useAppStore()
const { dims, positions, stats } = storeToRefs(app)

const recs = ref([])
const loading = ref(true)
const error = ref('')

/* 训练目标 + 每日打卡 */
const goals = ref([])
const goalProg = ref(null)
const goalShow = ref(false)
const gPos = ref('')
const gScore = ref(80)
const gCount = ref(3)
const gSaving = ref(false)
const gErr = ref('')
const checkin = ref(null)
const checking = ref(false)

/* 意见反馈：提交 + 查看处理结果 */
const fbText = ref('')
const fbContact = ref('')
const fbSaving = ref(false)
const fbMsg = ref('')
const myFb = ref([])

async function submitFeedback() {
  if (!fbText.value.trim() || fbSaving.value) return
  fbSaving.value = true
  fbMsg.value = ''
  try {
    await api.feedbackSubmit({ content: fbText.value.trim(), contact: fbContact.value.trim() })
    fbText.value = ''
    fbContact.value = ''
    fbMsg.value = '已提交，管理员处理后会在下方显示回复'
    await loadFeedback()
  } catch (e) {
    fbMsg.value = e?.message || '提交失败'
  } finally {
    fbSaving.value = false
  }
}

async function loadFeedback() {
  try { myFb.value = await api.myFeedback() } catch { /* 离线版无反馈 */ }
}

async function loadStudy() {
  try {
    const [g, p, c] = await Promise.all([api.goalsList(), api.goalsProgress(), api.checkinStatus()])
    goals.value = g || []
    goalProg.value = p
    checkin.value = c
  } catch { /* 未登录或离线版：静默隐藏卡片 */ }
  loadFeedback()
}

async function saveGoal() {
  if (!gPos.value || gSaving.value) return
  gSaving.value = true
  gErr.value = ''
  try {
    await api.goalsSave({ positionId: gPos.value, targetScore: gScore.value, targetSessions: gCount.value })
    goalShow.value = false
    await loadStudy()
  } catch (e) {
    gErr.value = e.message
  } finally {
    gSaving.value = false
  }
}

async function delGoal(id) {
  try {
    await api.goalsDelete(id)
    await loadStudy()
  } catch (e) {
    gErr.value = e.message
  }
}

async function doCheckin() {
  if (checking.value) return
  checking.value = true
  try {
    checkin.value = await api.checkin()
  } finally {
    checking.value = false
  }
}

/* 选岗追问 */
const askPos = ref('')
const askQ = ref('')
const asking = ref(false)
const askA = ref(null)
const askErr = ref('')

async function ask() {
  if (!askQ.value.trim() || asking.value) return
  asking.value = true
  askErr.value = ''
  askA.value = null
  try {
    askA.value = await api.adviceAsk({
      positionId: askPos.value || null,
      question: askQ.value
    })
  } catch (e) {
    askErr.value = e.message
  } finally {
    asking.value = false
  }
}

const last = computed(() => recs.value[0] || null)

// 岗位按 group 分组展示（技术 / 数据产品设计 / 运营市场职能），顺序按知识库里的先后
const groups = computed(() => {
  const out = []
  const idx = new Map()
  for (const p of positions.value) {
    const name = p.group || '其他岗位'
    if (!idx.has(name)) {
      idx.set(name, out.length)
      out.push({ name, items: [] })
    }
    out[idx.get(name)].items.push(p)
  }
  return out
})
const best = computed(() => (recs.value.length ? Math.max(...recs.value.map((r) => r.total)) : 0))
const points = computed(() =>
  recs.value
    .slice(0, 8)
    .reverse()
    .map((r) => ({ v: r.total, label: fmtDay(r.endedAt) }))
)

async function load() {
  loading.value = true
  error.value = ''
  try {
    await app.loadMeta()
    // history 现在返回分页对象：首页只需要最近几条
    const res = await api.history(0, 6)
    recs.value = res.items || []
    loadStudy()
  } catch (e) {
    error.value = e.message
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.ask-card { padding: 18px 20px; }
.ask-row { display: flex; gap: 10px; flex-wrap: wrap; }
.ask-pos,
.ask-input {
  border: 1px solid var(--line, #d8d4c8);
  border-radius: 8px;
  padding: 9px 12px;
  font-size: 14px;
  background: #fff;
  color: inherit;
}
.ask-pos { max-width: 220px; }
.ask-input { flex: 1 1 240px; min-width: 200px; }
.ask-row .btn { flex-shrink: 0; }
.ask-err { margin-top: 10px; color: #b3452e; font-size: 13px; }
.ask-a { margin-top: 14px; border-top: 1px dashed var(--line, #d8d4c8); padding-top: 12px; }
.ask-src {
  display: inline-block;
  font-size: 12px;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--accent-weak, #eef2ea);
  color: var(--accent, #4a6741);
  margin-bottom: 8px;
}
.ask-answer { margin: 6px 0; font-size: 14px; line-height: 1.7; white-space: pre-wrap; }
.ask-a em { font-size: 12px; color: var(--muted, #8b877b); font-style: normal; }
.ask-hint { margin-top: 10px; font-size: 12px; color: var(--muted, #8b877b); }
/* 训练目标 + 打卡 */
.study-sec { margin-top: 4px; }
.study-grid { display: grid; grid-template-columns: 1fr 1.6fr; gap: 16px; }
.study-card { padding: 18px 20px; }
.sc-head { display: flex; justify-content: space-between; align-items: baseline; margin-bottom: 12px; }
.sc-head b { font-size: 15px; }
.sc-head em { font-style: normal; font-size: 12.5px; color: var(--muted); }
.sc-done { font-size: 13px; color: var(--green); }
.sc-hint { font-size: 12.5px; color: var(--muted); }
.sc-err { margin-top: 8px; font-size: 12.5px; color: var(--red); }
.tiny-btn { font-size: 12.5px; color: var(--primary); background: var(--primary-l); border-radius: 999px; padding: 4px 12px; }
.tiny-btn.del { color: var(--red); background: transparent; }
.g-list { display: flex; flex-direction: column; gap: 10px; }
.g-row { display: grid; grid-template-columns: 1fr 90px auto auto; gap: 10px; align-items: center; font-size: 12.5px; }
.g-remind { grid-column: 1 / -1; margin: 2px 0 6px; background: #fff7e6; border: 1px solid #ffd7a8; color: #9a5b00; border-radius: 8px; padding: 6px 10px; font-size: 12px; }
.fb-input { width: 100%; box-sizing: border-box; border: 1px solid var(--line); border-radius: 8px; padding: 8px 10px; font-size: 12.5px; resize: vertical; font-family: inherit; }
.fb-input:focus { outline: none; border-color: var(--primary); }
.fb-actions { display: flex; gap: 8px; margin-top: 8px; }
.fb-contact { flex: 1; min-width: 0; border: 1px solid var(--line); border-radius: 8px; padding: 6px 10px; font-size: 12.5px; }
.fb-ok { margin: 8px 0 0; font-size: 12px; color: #0e9f6e; }
.fb-list { margin-top: 10px; border-top: 1px dashed var(--line); padding-top: 8px; }
.fb-row { margin-bottom: 8px; font-size: 12px; }
.fb-txt { color: var(--ink-2); display: inline-block; max-width: 78%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: bottom; }
.fb-row em { font-style: normal; margin-left: 8px; white-space: nowrap; }
.fb-row em.wait { color: #b26b00; }
.fb-row em.done { color: #0e9f6e; }
.fb-reply { margin: 4px 0 0; color: #5b2a80; font-size: 12px; }
.g-row b { display: block; font-size: 13px; }
.g-row span { color: var(--muted); }
.g-row em { font-style: normal; color: var(--ink-2); white-space: nowrap; }
.g-bar { background: var(--line-2); border-radius: 6px; height: 8px; overflow: hidden; }
.g-bar i { display: block; height: 100%; background: var(--primary); }
.g-form { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 12px; align-items: center; }
.g-select, .g-input { border: 1px solid var(--line); border-radius: 8px; padding: 7px 10px; font-size: 13px; background: #fff; }
.g-input { width: 76px; }
@media (max-width: 760px) { .study-grid { grid-template-columns: 1fr; } }

</style>
