<template>
  <main class="wrap wrap-report">
    <div v-if="loading" class="loading"><span class="spin" />正在生成报告…</div>
    <div v-else-if="error" class="err-box">{{ error }}</div>

    <template v-else-if="rep">
      <div class="page-head">
        <router-link class="back" to="/history">← 训练档案</router-link>
        <div class="rp-title">
          <div>
            <h1>能力报告</h1>
            <p>{{ subline }}</p>
          </div>
          <div class="rp-acts">
            <button class="btn btn-ghost" @click="print">导出 PDF</button>
            <button class="btn btn-ghost btn-focus" :disabled="retraining" @click="retrain">
              <span v-if="retraining">正在组卷…</span>
              <span v-else>弱项专练 · {{ focusText || '按最低两维' }}</span>
            </button>
            <router-link class="btn btn-primary" to="/setup">再练一场</router-link>
          </div>
        </div>
      </div>

      <div v-if="retrainError" class="err-box">{{ retrainError }}</div>

      <section class="rp-hero">
        <div class="grade-box">
          <div class="gb-grade" :style="{ '--gc': gradeColor }">{{ rep.grade }}</div>
          <div class="gb-score">{{ rep.total }}<small>/100</small></div>
          <div class="gb-note">{{ gradeNote }}</div>
        </div>
        <div class="rp-vertxt">
          <p class="rp-claim">{{ claim }}</p>
          <div class="rp-mini">
            <span v-for="(d, i) in dimList" :key="d.key" :class="{ 'mini-on': activeDim === i }"
              title="点这一项，下钻到它的判定口径与原话证据" @click="pickDim(i)">
              <em :style="{ color: dimColor(d.v) }">{{ d.v }}</em>{{ d.name }}
            </span>
          </div>
        </div>
        <div class="rp-radar">
          <RadarChart :items="dimList" :color="posColor" :height="330" :active="activeDim" @select="pickDim" />
        </div>
      </section>

      <section class="sec">
        <div class="sec-head">
          <h2>六维明细：分数从哪来</h2>
          <p>每一项都给出判定口径与对应的原话证据{{ activeDim >= 0 ? '——已定位到选中的维度' : '，点雷达图任意维度可直接定位' }}。</p>
        </div>
        <div class="dim-detail">
          <div v-for="(d, i) in dimRows" :id="`dd-${d.key}`" :key="d.key" class="dd-row" :class="{ 'dd-on': activeDim === i }">
            <div class="dd-name" @click="pickDim(i)" style="cursor:pointer">
              <span>{{ pad(i + 1) }}</span><b>{{ d.name }}</b><i>{{ d.en }}</i>
            </div>
            <div class="dd-bar"><i :style="{ width: `${d.v}%` }" /><em>{{ d.v }}</em></div>
            <div class="dd-why">
              <p class="dd-cal">{{ caliber(d.key) }}</p>
              <template v-if="d.ev && d.ev.quote">
                <p class="dd-ev"><span>原话</span>“{{ d.ev.quote }}”</p>
                <p class="dd-note">取自第 {{ pad(d.idx + 1) }} 题 · {{ evReason(d.key, d.ev, d.v) }}</p>
              </template>
            </div>
          </div>
        </div>
      </section>

      <section class="sec">
        <div class="sec-head">
          <div>
            <h2>评分审计卡</h2>
            <p>一份可独立核验的评分摘要：分数、判定口径、证据摘句一并带走，欢迎对照报告里的原话逐条复核。</p>
          </div>
          <button class="btn btn-ghost btn-sm" @click="copyAudit">{{ auditCopied ? '已复制 ✓' : '复制审计卡' }}</button>
        </div>
        <div class="card audit-card">
          <div class="ac-head">
            <span class="ac-brand">面鉴 MockLens · 评分审计卡</span>
            <span class="ac-meta">{{ rep.posName }} · {{ fmtDate(rep.startedAt) }} · {{ rep.qCount }} 题 / {{ rep.turnCount }} 轮</span>
          </div>
          <div class="ac-score">
            <b :style="{ color: gradeColor }">{{ rep.total }}</b>
            <span class="ac-grade" :style="{ borderColor: gradeColor, color: gradeColor }">{{ rep.grade }} 级</span>
            <p>{{ claim }}</p>
          </div>
          <div class="ac-dims">
            <div v-for="d in dimRows" :key="d.key" class="ac-dim">
              <div class="ac-dim-top">
                <b>{{ d.name }}</b>
                <em :style="{ color: dimColor(d.v) }">{{ d.v }}</em>
              </div>
              <p class="ac-cal">{{ caliber(d.key) }}</p>
              <p v-if="d.ev?.quote" class="ac-quote">“{{ acClip(d.ev.quote) }}”</p>
            </div>
          </div>
          <div class="ac-evline">
            逐题核验：
            <span v-for="(e, i) in rep.evidence" :key="e.qid" class="ac-ev">
              <i>{{ pad(i + 1) }}</i>{{ e.cov }}%<u>命中 {{ e.hits.length }} / 缺失 {{ e.missing.length }}</u>
            </span>
          </div>
          <p class="ac-foot">本卡每一条分数都对应报告中的可下钻证据：命中词、缺失考点与用户原话，评分不是黑盒。</p>
        </div>
      </section>

      <section class="sec two-panels">
        <div class="card pane">
          <h3 class="pane-h"><span class="dot g" />答得住的</h3>
          <div v-for="(h, i) in rep.highlights" :key="i" class="hl">
            <div class="hl-top"><b>{{ h.q }}</b><em>{{ h.cov }}</em></div>
            <p v-if="h.quote" class="hl-quote">“{{ h.quote }}”</p>
            <div class="tags">
              <span v-for="t in h.hits" :key="t" class="tg on">{{ t }}</span>
            </div>
          </div>
          <p v-if="!rep.highlights.length" class="muted">这一场没有达到 50% 覆盖的题目，先看右边。</p>
        </div>
        <div class="card pane">
          <h3 class="pane-h"><span class="dot r" />没接住的</h3>
          <div v-for="(w, i) in rep.weak" :key="i" class="hl">
            <div class="hl-top"><b>{{ w.q }}</b><em class="bad">{{ w.cov }}</em></div>
            <div class="tags">
              <span v-for="t in w.missing" :key="t" class="tg off">{{ t }}</span>
            </div>
            <p class="hl-tr">这些要点在回答里没有出现。去知识库看「{{ refTitle(w.ref) }}」。</p>
          </div>
          <p v-if="!rep.weak.length" class="muted">所有题目的核心要点都覆盖到了，可以升难度了。</p>
        </div>
      </section>

      <section class="sec">
        <div class="sec-head">
          <h2>逐题证据链</h2>
          <p>点开看每道题命中与缺失的要点——这是报告里最该被复习的部分。</p>
        </div>
        <div class="ev-list">
          <details v-for="(e, i) in rep.evidence" :key="e.qid" class="ev">
            <summary>
              <span class="ev-no">{{ pad(i + 1) }}</span>
              <span class="ev-q">{{ e.q }}</span>
              <span class="ev-cat" :style="catStyle(e.cat)">{{ catName(e.cat) }}</span>
              <span class="ev-round">{{ e.rounds }} 轮</span>
              <span class="ev-pct">{{ e.cov }}<small>%</small></span>
            </summary>
            <div class="ev-body">
              <p v-if="e.quote" class="dd-ev"><span>你的原话</span>“{{ e.quote }}”</p>
              <p v-else class="muted">本题未作答。</p>
              <div class="ev-grid">
                <div>
                  <h5>命中要点</h5>
                  <div class="tags">
                    <span v-for="t in e.hits" :key="t" class="tg on">{{ t }}</span>
                    <span v-if="!e.hits.length" class="muted">—</span>
                  </div>
                </div>
                <div>
                  <h5>缺失要点</h5>
                  <div class="tags">
                    <span v-for="t in e.missing" :key="t" class="tg off">{{ t }}</span>
                    <span v-if="!e.missing.length" class="muted">全覆盖</span>
                  </div>
                </div>
              </div>
              <p class="ev-next">下一步：{{ nextStep(e) }}</p>
            </div>
          </details>
        </div>
      </section>

      <section class="sec">
        <div class="sec-head">
          <div>
            <h2>逐轮对话复盘</h2>
            <p>当时的原话按题目分组保留，追问的每一轮都在——复盘时直接对着自己的话改。</p>
          </div>
          <button class="btn btn-ghost btn-sm" :disabled="transLoading || !!transcript" @click="loadTranscript">
            {{ transLoading ? '正在读取…' : transcript ? '已加载' : '展开逐轮对话' }}
          </button>
        </div>
        <p v-if="transError" class="muted">{{ transError }}</p>
        <div v-if="transcript" class="card tr-card">
          <details v-for="q in transcript.questions" :key="q.qid" class="tr-q">
            <summary><b>{{ q.q }}</b><em>{{ q.rounds.length }} 轮</em></summary>
            <div v-for="r in q.rounds" :key="r.round" class="tr-round">
              <span class="tr-r">{{ r.round === 0 ? '首答' : `追问 ${r.round}` }}</span>
              <div>
                <p class="tr-a">“{{ r.answer }}”</p>
                <p class="tr-m">覆盖 {{ r.cov ?? '—' }}%<template v-if="r.missing?.length"> · 缺失：{{ r.missing.join('、') }}</template></p>
              </div>
            </div>
          </details>
        </div>
      </section>

      <section class="sec">
        <div class="sec-head">
          <h2>七天提升计划</h2>
          <p>按本场最弱的两个维度生成：<b>{{ rep.plan.focus.join(' / ') }}</b>。</p>
        </div>
        <div class="plan">
          <div v-for="d in rep.plan.days" :key="d.d" class="plan-row">
            <span class="pr-d">{{ d.d }}</span>
            <div><b>{{ d.t }}</b><p>{{ d.s }}</p></div>
          </div>
        </div>
        <div v-if="rep.plan.refs?.length" class="refs">
          <h4>本场对应的知识库条目</h4>
          <span v-for="r in rep.plan.refs" :key="r.id" class="ref">
            {{ r.title }}<i>{{ posShort(r.pos) }}</i>
          </span>
        </div>
        <div v-if="rep.plan.drill" class="refs drill-hint">
          <h4>面试官线漏洞提醒</h4>
          <p>{{ rep.plan.drill.note }}</p>
          <button class="btn-ghost" type="button" @click="goDrill">去专项盘问</button>
        </div>
      </section>

      <section class="sec">
        <div class="sec-head"><h2>再练一次，看这条线怎么走</h2></div>
        <div class="card chart-card"><TrendChart :points="trend" :color="posColor" :height="240" /></div>
        <p class="tiny">把每次分数连起来才有意义——单场 78 分不说明什么，五场从 62 走到 84 才是证据。</p>
      </section>
    </template>
  </main>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { storeToRefs } from 'pinia'
import { useAppStore } from '../stores/app'
import { api } from '../api'
import { GRADE_COLOR, fmtDate, fmtAxis } from '../utils/format'
import RadarChart from '../components/RadarChart.vue'
import TrendChart from '../components/TrendChart.vue'

const route = useRoute()
const router = useRouter()
const app = useAppStore()
const { dims, positions, cats } = storeToRefs(app)

const rep = ref(null)
const trend = ref([])
const loading = ref(true)
const error = ref('')
const retraining = ref(false)
const retrainError = ref('')
/** 当前下钻选中的维度下标；-1 表示未选中。 */
const activeDim = ref(-1)
const auditCopied = ref(false)

/** 雷达图 / 维度条点击下钻：定位到六维明细对应行。再点一次取消。 */
function pickDim(i) {
  activeDim.value = activeDim.value === i ? -1 : i
  if (activeDim.value < 0) return
  const d = dimList.value[i]
  document.getElementById(`dd-${d.key}`)?.scrollIntoView({ behavior: 'smooth', block: 'center' })
}

/** 审计卡里证据摘句截断，保证卡片排版整齐。 */
const acClip = (s) => (s.length > 42 ? `${s.slice(0, 42)}…` : s)

/** 审计卡纯文本版：可直接粘贴进群聊 / 简历附录 / 答辩材料。 */
function auditText() {
  const r = rep.value
  const min = Math.max(1, Math.round((r.endedAt - r.startedAt) / 60000))
  const lv = { basic: '温和面', standard: '标准面', pressure: '压力面' }[r.level] || '标准面'
  const lines = []
  lines.push(`【面鉴 MockLens · 评分审计卡】`)
  lines.push(`${r.posName} · ${lv} · ${fmtDate(r.startedAt)} · 用时 ${min} 分钟 · ${r.qCount} 题 / ${r.turnCount} 轮`)
  lines.push(`总分 ${r.total}/100 · ${r.grade} 级`)
  lines.push('')
  lines.push(`— 六维评分与判定口径 —`)
  dimRows.value.forEach((d) => {
    lines.push(`${d.name} ${d.v} 分｜口径：${caliber(d.key)}`)
    if (d.ev?.quote) lines.push(`  证据（第 ${pad(d.idx + 1)} 题）："${acClip(d.ev.quote)}"`)
  })
  lines.push('')
  lines.push(`— 逐题核验 —`)
  r.evidence.forEach((e, i) => {
    lines.push(`第 ${pad(i + 1)} 题 覆盖率 ${e.cov}%｜命中 ${e.hits.length}：${e.hits.join('、') || '无'}｜缺失 ${e.missing.length}：${e.missing.join('、') || '无'}`)
  })
  lines.push('')
  lines.push(`本卡每条分数都对应报告中的可下钻证据：命中词、缺失考点与用户原话，评分不是黑盒。`)
  return lines.join('\n')
}

async function copyAudit() {
  const text = auditText()
  try {
    await navigator.clipboard.writeText(text)
  } catch {
    // 非安全上下文兜底：临时 textarea + execCommand
    const ta = document.createElement('textarea')
    ta.value = text
    ta.style.position = 'fixed'
    ta.style.opacity = '0'
    document.body.appendChild(ta)
    ta.select()
    document.execCommand('copy')
    document.body.removeChild(ta)
  }
  auditCopied.value = true
  setTimeout(() => (auditCopied.value = false), 2000)
}

const pad = (n) => String(n).padStart(2, '0')

const posColor = computed(() => positions.value.find((p) => p.id === rep.value?.pos)?.color || '#2B5CE6')
const gradeColor = computed(() => GRADE_COLOR[rep.value?.grade] || '#2B5CE6')

const gradeNote = computed(() => {
  return {
    S: '可以进真实面试了，重点是把这套表达稳住',
    A: '基础扎实，差在追问的第二层',
    B: '能答，但机制层讲不透',
    C: '知识点零散，先补结构',
    D: '建议先按计划补两周再回来'
  }[rep.value?.grade] || ''
})

const dimList = computed(() => dims.value.map((d) => ({ ...d, v: rep.value?.dims?.[d.key] ?? 0 })))

const dimColor = (v) => (v >= 70 ? '#0E9F6E' : v >= 55 ? '#2B5CE6' : '#D9483B')

const subline = computed(() => {
  if (!rep.value) return ''
  const lv = { basic: '温和面', standard: '标准面', pressure: '压力面' }[rep.value.level] || '标准面'
  const min = Math.max(1, Math.round((rep.value.endedAt - rep.value.startedAt) / 60000))
  return `${rep.value.posName} · ${lv} · ${fmtDate(rep.value.startedAt)} · 用时 ${min} 分钟 · ${rep.value.qCount} 题 / ${rep.value.turnCount} 轮`
})

const claim = computed(() => {
  const rank = rep.value?.dimRank || []
  if (!rank.length) return ''
  const best = rank[rank.length - 1]
  const worst = rank[0]
  const tail = {
    tech: '不是没听过，而是考点没答全，先按要点清单逐条对齐。',
    depth: '每个回答都缺一句「边界在哪、代价是什么」。',
    logic: '内容够，但结构散，改成一开口就给三条。',
    expr: '句子太长、填充词偏多，先练短句。',
    comm: '追问时容易重复原话，要学会补新信息。',
    match: '术语体系还偏口语，把关键词换成岗位语言。'
  }[worst.key] || ''
  return `你的${best.name}在本场最稳（${best.v} 分），${worst.name}是当前最大的漏点（${worst.v} 分）——${tail}`
})

/** 六维各挑一条不同题目的证据，避免六个维度都引用同一句。 */
const dimRows = computed(() => {
  const evd = rep.value?.evidence || []
  const used = new Set()
  return dimList.value.map((d) => {
    if (!evd.length) return { ...d, ev: null, idx: 0 }
    const score = (e) =>
      d.key === 'comm' ? (e.rounds >= 2 ? e.cov + 25 : e.cov) : e.m?.[d.key] != null ? e.m[d.key] : e.cov
    const sorted = evd.slice().sort((a, b) => score(b) - score(a))
    const pick = sorted.find((e) => !used.has(e.qid)) || sorted[0]
    used.add(pick.qid)
    return { ...d, ev: pick, idx: evd.indexOf(pick) }
  })
})

function caliber(key) {
  return positions.value.find((p) => p.id === rep.value?.pos)?.caliber?.[key] || ''
}

function evReason(key, e, v) {
  const k = e.k || {}
  const body = {
    tech: `命中 ${e.hitN}/${e.allN} 个核心要点，要点加权覆盖 ${e.cov}%`,
    depth: `含 ${k.mech || 0} 处机制描述、${k.bound || 0} 处边界/代价表述、${k.nums || 0} 个量化数字`,
    logic: `含 ${k.struct || 0} 处分点结构、${k.con || 0} 处对比转折`,
    expr: `作答 ${e.len} 字，平均句长 ${k.avgSent || 0} 字，填充词 ${k.filler || 0} 处`,
    comm: e.rounds >= 2 ? `本题被追问 ${e.rounds - 1} 次，末轮覆盖升到 ${e.cov}%` : '本题未触发追问，应变分按基线计',
    match: `命中 ${k.jdHit || 0} 个岗位 JD 术语`
  }[key] || ''
  return (v < 52 ? '本项整体偏弱，这是相对最完整的一条 —— ' : '') + body
}

function nextStep(e) {
  if (!e.hits.length) return '这题几乎是空的，先去知识库看「优秀回答骨架」，照着讲一遍再来。'
  if (e.missing.length >= 2) return `把缺的「${e.missing[0]}」补进去——这是本题最容易加分、也最容易被忽略的一层。`
  if (e.cov >= 85) return '已经够了，试着压缩到 90 秒内讲完，练"短而全"。'
  return '再补一个具体例子或数字，让结论有落点。'
}

const catName = (key) => cats.value.find((c) => c.key === key)?.name || key
const catStyle = (key) => {
  const c = cats.value.find((x) => x.key === key)?.color || '#6A7A8D'
  return { color: c, borderColor: `${c}33`, background: `${c}0f` }
}
const refTitle = (id) => rep.value?.plan?.refs?.find((r) => r.id === id)?.title || '本题'
const posShort = (id) => positions.value.find((p) => p.id === id)?.short || ''
/** 一键跳到面试官线专项盘问（v2.4 计划打通）：带上第一场要盘的考点。 */
const goDrill = () => {
  const tags = rep.value?.plan?.drill?.tags || []
  router.push({ path: '/interviewer', query: { focus: tags[0] || '' } })
}

function print() {
  window.print()
}

/* 逐轮对话：按需加载，复盘时能直接引用当时的原话 */
const transcript = ref(null)
const transLoading = ref(false)
const transError = ref('')

async function loadTranscript() {
  if (transcript.value || transLoading.value) return
  transLoading.value = true
  transError.value = ''
  try {
    transcript.value = await api.transcript(route.params.id)
  } catch (e) {
    transError.value = e.message
  } finally {
    transLoading.value = false
  }
}

/** 本场最低两维，用于按钮文案，和后端组卷口径一致。 */
const focusText = computed(() => {
  const rank = rep.value?.dimRank || []
  if (!rank.length) return ''
  return rank.slice(0, 2).map((d) => d.name).join(' / ')
})

/** 弱项专练：请后端按最低两维重新组卷，直接进面试间。 */
async function retrain() {
  if (retraining.value) return
  retraining.value = true
  retrainError.value = ''
  try {
    const res = await api.retrain(route.params.id, 4)
    sessionStorage.setItem(
      `mocklens.intro.${res.sessionId}`,
      JSON.stringify({ greeting: res.greeting, position: res.position, questionCount: res.questionCount })
    )
    sessionStorage.setItem(
      `mocklens.focus.${res.sessionId}`,
      JSON.stringify({ focus: res.focus || [], reason: res.reason || '', from: route.params.id })
    )
    router.push(`/room/${res.sessionId}`)
  } catch (e) {
    retrainError.value = e.message
  } finally {
    retraining.value = false
  }
}

onMounted(async () => {
  try {
    await app.loadMeta()
    rep.value = await api.report(route.params.id)
    // 曲线只画最近 12 场：history 的 trend 已按时间正序，直接用
    const res = await api.history(0, 12)
    const rows = res.trend || []
    trend.value = rows.map((r, i) => ({
      v: r.total,
      label: fmtAxis(r.endedAt, rows[i - 1]?.endedAt)
    }))
  } catch (e) {
    error.value = e.message
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
/* 证据链下钻：选中的六维行 */
.mini-on{outline:2px solid var(--primary);outline-offset:3px;border-radius:6px;cursor:pointer}
.rp-mini span{cursor:pointer}
.dd-on{background:var(--primary-l);box-shadow:inset 3px 0 0 var(--primary)}
.dd-row{transition:background .25s}

/* 评分审计卡 */
.audit-card{padding:22px 26px}
.ac-head{display:flex;justify-content:space-between;gap:16px;flex-wrap:wrap;align-items:baseline;border-bottom:1px solid var(--line-2);padding-bottom:12px}
.ac-brand{font-weight:750;font-size:15px;letter-spacing:.02em}
.ac-meta{font-size:12.5px;color:var(--muted)}
.ac-score{display:flex;align-items:center;gap:14px;padding:16px 0 6px}
.ac-score b{font-size:44px;font-weight:800;line-height:1}
.ac-grade{font-size:13px;font-weight:700;border:1.5px solid;border-radius:999px;padding:3px 12px}
.ac-score p{font-size:13.5px;color:var(--ink-2);flex:1 1 260px;line-height:1.7}
.ac-dims{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;padding:10px 0 4px}
.ac-dim{border:1px solid var(--line-2);border-radius:10px;padding:10px 12px;background:var(--bg)}
.ac-dim-top{display:flex;justify-content:space-between;align-items:baseline}
.ac-dim-top b{font-size:13.5px}
.ac-dim-top em{font-style:normal;font-weight:750;font-size:16px}
.ac-cal{font-size:11.5px;color:var(--muted);margin-top:4px;line-height:1.55}
.ac-quote{font-size:12px;color:var(--ink-2);margin-top:5px;line-height:1.6}
.ac-evline{border-top:1px dashed var(--line);margin-top:12px;padding-top:12px;font-size:12.5px;color:var(--muted);line-height:2}
.ac-ev{margin-right:12px;white-space:nowrap}
.ac-ev i{font-style:normal;font-weight:650;color:var(--ink-2)}
.ac-ev u{text-decoration:none;color:var(--muted);margin-left:3px}
.ac-foot{margin-top:10px;font-size:12.5px;color:var(--muted)}
@media (max-width:760px){.ac-dims{grid-template-columns:1fr 1fr}}
@media print{.audit-card{box-shadow:none}}

/* 逐轮对话复盘 */
.tr-card { padding: 8px 20px; }
.tr-q { border-bottom: 1px solid var(--line-2); padding: 12px 0; }
.tr-q:last-child { border-bottom: none; }
.tr-q summary { cursor: pointer; display: flex; gap: 12px; align-items: baseline; font-size: 14px; }
.tr-q summary em { font-style: normal; font-size: 12px; color: var(--muted); }
.tr-round { display: grid; grid-template-columns: 64px 1fr; gap: 10px; padding: 10px 0 0 8px; }
.tr-r { font-size: 12px; color: var(--muted); padding-top: 3px; }
.tr-a { font-size: 13.5px; color: var(--ink-2); line-height: 1.7; }
.tr-m { font-size: 12px; color: var(--muted); margin-top: 4px; }
</style>
