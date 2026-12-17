<template>
  <main class="wrap wrap-narrow">
    <div class="page-head">
      <router-link class="back" to="/">← 返回</router-link>
      <h1>设置这场面试</h1>
      <p>岗位决定题库与权重；强度决定追问的密度。全部可随时改。</p>
    </div>

    <div v-if="loading" class="loading"><span class="spin" />正在读取岗位模型…</div>
    <div v-else-if="error" class="err-box">{{ error }}</div>

    <div v-else class="setup-grid">
      <div class="setup-main">
        <section class="panel">
          <h3 class="ph"><span>00</span>从简历开始<i class="ph-opt">可选</i></h3>
          <p class="rsub">
            上传简历或粘贴正文，自动识别关键词，推荐最接近的岗位与对应题目；不传也能手动选。
          </p>

          <div
            class="drop"
            :class="{ over: dragging }"
            @dragover.prevent="dragging = true"
            @dragleave.prevent="dragging = false"
            @drop.prevent="onDrop"
          >
            <input ref="fileEl" type="file" accept=".docx,.txt,.md,.pdf" hidden @change="onFile" />
            <span class="drop-ico">↑</span>
            <div class="drop-txt">
              <b>把简历拖到这里</b>
              <i>或 <button type="button" class="drop-btn" @click="fileEl.click()">选择文件</button> · docx / txt / md，≤5MB</i>
            </div>
          </div>

          <details class="paste">
            <summary>PDF 或没有文件？直接粘贴正文</summary>
            <textarea v-model="paste" rows="4" placeholder="把简历正文粘贴在这里，至少 20 个字…" />
            <button class="btn btn-ghost btn-sm" :disabled="paste.trim().length < 20 || parsing" @click="onPaste">
              分析这段文本
            </button>
          </details>

          <div v-if="parsing" class="loading"><span class="spin" />正在解析简历…</div>
          <div v-else-if="resumeError" class="err-box">{{ resumeError }}</div>

          <div v-else-if="resume" class="rres">
            <div class="rres-head">
              <b>{{ resume.fileName }}</b>
              <i>{{ resume.chars }} 字 · 识别到 {{ resume.skills.length }} 个技能词</i>
            </div>

            <div v-if="resume.skills.length" class="rsk">
              <span v-for="s in resume.skills" :key="s.tag">
                {{ s.tag }}<em v-if="s.count > 1">×{{ s.count }}</em>
              </span>
            </div>

            <div class="rpos">
              <button
                v-for="p in resume.positions"
                :key="p.id"
                class="rpos-i"
                :class="{ on: cfg.pos === p.id }"
                @click="app.setCfg({ pos: p.id })"
              >
                <em>{{ p.name }}</em>
                <b>{{ p.score }}</b>
              </button>
            </div>

            <div v-if="resume.recommend.questions.length" class="rqs">
              <div v-for="q in resume.recommend.questions" :key="q.id" class="rq">
                <span class="rq-c">{{ catText(q.cat) }}</span>
                <span class="rq-q">{{ q.q }}</span>
                <i v-if="q.hit" class="rq-h">命中 {{ q.hit }}</i>
              </div>
            </div>

            <p class="rnote">{{ resume.note }}</p>

            <div class="racts">
              <button
                v-if="resume.recommend.questionIds.length"
                class="btn btn-primary btn-sm"
                :disabled="starting"
                @click="startRecommended"
              >
                用这 {{ resume.recommend.questionIds.length }} 题开练
              </button>
              <button class="btn btn-ghost btn-sm" @click="clearResume">重新选择</button>
            </div>
          </div>
        </section>

        <section class="panel">
          <h3 class="ph"><span>00</span>业务场景<i class="ph-opt">同一引擎 · 多种用途</i></h3>
          <p class="bl-hint">不同场景共用同一套评分引擎，但岗位范围、推荐强度与关注指标不同。切换后岗位列表会自动收敛到该场景可用的岗位。</p>
          <div class="biz-grid">
            <button
              v-for="b in bizLines"
              :key="b.id"
              class="biz-card"
              :class="{ on: cfg.bizLine === b.id }"
              :style="{ '--bc': b.color }"
              @click="pickBiz(b)"
            >
              <span class="biz-tag">{{ b.tag }}</span>
              <b>{{ b.name }}</b>
              <i>{{ b.scene }}</i>
              <em>{{ b.positions.length }} 个岗位 · {{ levelText(b.defaultLevel) }}</em>
            </button>
          </div>
          <p v-if="activeBiz" class="biz-desc">{{ activeBiz.desc }} <span>关注：{{ activeBiz.kpi }}</span></p>
        </section>

        <section class="panel">
          <h3 class="ph"><span>01</span>目标岗位</h3>
          <div class="opt-list opt-grid">
            <button
              v-for="p in visiblePositions"
              :key="p.id"
              class="opt"
              :class="{ on: cfg.pos === p.id }"
              :style="{ '--c': p.color }"
              @click="app.setCfg({ pos: p.id })"
            >
              <span class="opt-tag">{{ p.tag }}</span>
              <span class="opt-body"><b>{{ p.name }}</b><i>{{ p.intro }}</i></span>
              <span class="opt-ck" />
            </button>
          </div>
        </section>

        <section class="panel">
          <h3 class="ph"><span>02</span>面试强度</h3>
          <div class="seg">
            <button
              v-for="o in LEVELS"
              :key="o.v"
              :class="{ on: cfg.level === o.v }"
              @click="app.setCfg({ level: o.v })"
            >
              {{ o.t }}<b>{{ o.d }}</b>
            </button>
          </div>
        </section>

        <section class="panel">
          <h3 class="ph"><span>03</span>题量与作答方式</h3>
          <div class="two-col">
            <div class="seg">
              <button
                v-for="n in [4, 6, 8]"
                :key="n"
                :class="{ on: cfg.count === n }"
                @click="app.setCfg({ count: n })"
              >
                {{ n }} 题<b>约 {{ n * 3 }} 分钟</b>
              </button>
            </div>
            <div class="seg">
              <button :class="{ on: cfg.mode === 'text' }" @click="app.setCfg({ mode: 'text' })">
                键盘<b>文字作答</b>
              </button>
              <button :class="{ on: cfg.mode === 'voice' }" @click="app.setCfg({ mode: 'voice' })">
                语音<b>边说边识别</b>
              </button>
            </div>
          </div>
          <p v-if="voiceHint" class="hint">{{ voiceHint }}</p>
        </section>
      </div>

      <aside class="setup-side">
        <div v-if="pos" class="card model-card">
          <div class="mc-head">
            <span class="mc-tag" :style="{ background: pos.color }">{{ pos.tag }}</span>
            <div><b>{{ pos.name }}</b><i>能力权重 · 该岗位的评分口径</i></div>
          </div>
          <div class="mc-bars">
            <div v-for="d in dims" :key="d.key" class="mb">
              <span>{{ d.name }}</span>
              <i><u :style="barStyle(d.key)" /></i>
              <em>{{ Math.round((pos.weight[d.key] || 0) * 100) }}%</em>
            </div>
          </div>
          <div class="mc-cal">
            <span>本岗位权重最高的一维</span>
            <p>{{ topCaliber }}</p>
          </div>
        </div>
        <button class="btn btn-primary btn-lg btn-block" :disabled="starting" @click="go">
          {{ starting ? '正在创建面试…' : '进入面试间 →' }}
        </button>
        <p class="tiny">{{ OFFLINE ? '开始时会在当前浏览器建立本场会话，中途刷新可以接着答；主动结束则丢弃剩余题目。' : '开始时会在服务端建立本场会话，中途刷新可以接着答；主动结束则丢弃剩余题目。' }}</p>
      </aside>
    </div>

    <div v-if="startError" class="err-box">{{ startError }}</div>
  </main>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { storeToRefs } from 'pinia'
import { useAppStore } from '../stores/app'
import { api, OFFLINE } from '../api'

const LEVELS = [
  { v: 'basic', t: '温和', d: '基础题为主' },
  { v: 'standard', t: '标准', d: '含场景与追问' },
  { v: 'pressure', t: '压力', d: '高频追问' }
]

// 题型中文名来自知识库 meta.cats，新增题型不用改前端
const CAT_TEXT = computed(() =>
  Object.fromEntries((cats.value || []).map((c) => [c.key, c.name]))
)

const app = useAppStore()
const { cfg, dims, positions, cats, position: pos, bizLines } = storeToRefs(app)
const route = useRoute()
const router = useRouter()

const loading = ref(true)
const error = ref('')
const startError = ref('')
const starting = ref(false)

/* 简历上传 */
const fileEl = ref(null)
const dragging = ref(false)
const parsing = ref(false)
const resume = ref(null)
const resumeError = ref('')
const paste = ref('')

const voiceHint = computed(() => {
  if (cfg.value.mode !== 'voice') return ''
  const ok = window.SpeechRecognition || window.webkitSpeechRecognition
  return ok
    ? '语音模式下会同时记录作答时长，用于估算语速；识别结果可手动修改。'
    : '当前浏览器不支持语音识别（建议 Chrome / Edge），将自动回退为文字输入。'
})

const activeBiz = computed(() => bizLines.value.find((b) => b.id === cfg.value.bizLine) || null)

/** 业务线白名单收敛岗位：切换场景后若当前岗位不在列表内，自动切到第一个可用岗位。 */
const visiblePositions = computed(() => {
  const b = activeBiz.value
  if (!b || !b.positions?.length) return positions.value
  return positions.value.filter((p) => b.positions.includes(p.id))
})

function levelText(v) {
  return { basic: '基础面', standard: '标准面', pressure: '压力面' }[v] || v || '标准面'
}

function pickBiz(b) {
  app.setCfg({ bizLine: b.id })
  if (b.defaultLevel) app.setCfg({ level: b.defaultLevel })
  if (b.defaultCount) app.setCfg({ count: b.defaultCount })
  const allowed = b.positions || []
  if (allowed.length && !allowed.includes(cfg.value.pos)) {
    app.setCfg({ pos: allowed[0] })
  }
}

const topCaliber = computed(() => {
  if (!pos.value) return ''
  const keys = Object.keys(pos.value.weight || {})
  const top = keys.sort((a, b) => pos.value.weight[b] - pos.value.weight[a])[0]
  return pos.value.caliber?.[top] || ''
})

function barStyle(key) {
  const w = pos.value?.weight?.[key] || 0
  return { width: `${(w / 0.3) * 100}%`, background: pos.value?.color || '#2B5CE6' }
}

function catText(c) {
  return CAT_TEXT.value[c] || c
}

async function analyze(loader) {
  parsing.value = true
  resumeError.value = ''
  try {
    resume.value = await loader()
    const id = resume.value?.recommend?.positionId
    if (id && positions.value.some((p) => p.id === id)) app.setCfg({ pos: id })
  } catch (e) {
    resumeError.value = e.message
    resume.value = null
  } finally {
    parsing.value = false
  }
}

function onFile(e) {
  const f = e.target.files?.[0]
  if (f) analyze(() => api.resumeParse(f))
  e.target.value = ''
}

function onDrop(e) {
  dragging.value = false
  const f = e.dataTransfer?.files?.[0]
  if (f) analyze(() => api.resumeParse(f))
}

function onPaste() {
  analyze(() => api.resumeText(paste.value))
}

function clearResume() {
  resume.value = null
  resumeError.value = ''
  paste.value = ''
  if (fileEl.value) fileEl.value.value = ''
}

function remember(res) {
  // 开场白由服务端生成，带到面试间避免二次请求
  sessionStorage.setItem(
    `mocklens.intro.${res.sessionId}`,
    JSON.stringify({ greeting: res.greeting, position: res.position, questionCount: res.questionCount })
  )
}

async function enter(payload) {
  if (starting.value) return
  starting.value = true
  startError.value = ''
  try {
    const res = await api.start(payload)
    remember(res)
    router.push(`/room/${res.sessionId}`)
  } catch (e) {
    startError.value = e.message
  } finally {
    starting.value = false
  }
}

function go() {
  enter({
    positionId: cfg.value.pos,
    level: cfg.value.level,
    count: cfg.value.count,
    mode: cfg.value.mode,
    bizLine: cfg.value.bizLine,
    source: 'manual'
  })
}

function startRecommended() {
  const r = resume.value?.recommend
  if (!r || !r.questionIds.length) return
  enter({
    positionId: r.positionId || cfg.value.pos,
    level: cfg.value.level,
    count: r.questionIds.length,
    mode: cfg.value.mode,
    questionIds: r.questionIds,
    bizLine: cfg.value.bizLine,
    source: 'resume'
  })
}

onMounted(async () => {
  try {
    await app.loadMeta()
    const q = route.query.pos
    if (q && positions.value.some((p) => p.id === q)) app.setCfg({ pos: q })
  } catch (e) {
    error.value = e.message
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
/* 业务线选择 */
.bl-hint { color: var(--muted); font-size: 12.5px; line-height: 1.7; margin: -6px 0 14px; }
.biz-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
.biz-card {
  display: grid; gap: 3px; text-align: left; padding: 14px;
  background: #fff; border: 1.5px solid var(--line); border-radius: 12px;
  cursor: pointer; transition: .15s; position: relative;
}
.biz-card:hover { border-color: var(--bc); transform: translateY(-1px); }
.biz-card.on { border-color: var(--bc); background: color-mix(in srgb, var(--bc) 6%, #fff); box-shadow: 0 4px 14px rgba(20,40,80,.08); }
.biz-tag { font-size: 10px; letter-spacing: .1em; color: var(--bc); font-weight: 700; }
.biz-card b { font-size: 15px; color: var(--ink); }
.biz-card i { font-style: normal; font-size: 12px; color: var(--muted); }
.biz-card em { font-style: normal; font-size: 11px; color: var(--muted); margin-top: 4px; }
.biz-desc { margin: 12px 0 0; font-size: 12.5px; color: var(--muted); line-height: 1.7; }
.biz-desc span { color: var(--bc, var(--primary)); font-weight: 600; }
@media (max-width: 720px) { .biz-grid { grid-template-columns: 1fr; } }

/* 岗位从 3 个扩到 10 个后，竖排太长，改成两列网格 */
.opt-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}
.opt-grid :deep(.opt) {
  align-items: flex-start;
}
@media (max-width: 720px) {
  .opt-grid {
    grid-template-columns: 1fr;
  }
}

.ph-opt {
  font-style: normal;
  font-size: 11px;
  font-weight: 600;
  color: var(--muted);
  background: var(--line-2);
  padding: 3px 7px;
  border-radius: 6px;
  letter-spacing: .04em;
}
.rsub { font-size: 13px; line-height: 1.8; color: var(--muted); margin: -8px 0 16px; }

.drop {
  display: flex; align-items: center; gap: 14px;
  padding: 18px; border: 1.5px dashed var(--line);
  border-radius: 12px; background: #FAFBFD; transition: .16s;
}
.drop.over { border-color: var(--primary); background: var(--primary-l); }
.drop-ico {
  width: 34px; height: 34px; flex: none; border-radius: 10px;
  display: grid; place-items: center; font-size: 17px; font-weight: 700;
  color: var(--primary); background: var(--primary-l);
}
.drop-txt { display: flex; flex-direction: column; gap: 3px; }
.drop-txt b { font-size: 14px; color: var(--ink); }
.drop-txt i { font-size: 12px; font-style: normal; color: var(--muted); }
.drop-btn {
  border: 0; background: none; padding: 0; cursor: pointer;
  color: var(--primary); font-size: 12px; font-weight: 600; text-decoration: underline;
}

.paste { margin-top: 12px; }
.paste summary {
  cursor: pointer; font-size: 12px; color: var(--muted);
  list-style: none; padding: 6px 0;
}
.paste summary::-webkit-details-marker { display: none; }
.paste summary::before { content: '+ '; color: var(--primary); font-weight: 700; }
.paste textarea {
  width: 100%; margin: 8px 0; padding: 12px; resize: vertical;
  border: 1px solid var(--line); border-radius: 10px;
  font: inherit; font-size: 13px; line-height: 1.7; color: var(--ink); background: #fff;
}
.paste textarea:focus { outline: none; border-color: var(--primary); }

.rres { margin-top: 16px; padding-top: 16px; border-top: 1px solid var(--line-2); }
.rres-head { display: flex; align-items: baseline; gap: 10px; flex-wrap: wrap; }
.rres-head b { font-size: 14px; color: var(--ink); }
.rres-head i { font-size: 12px; font-style: normal; color: var(--muted); }

.rsk { display: flex; flex-wrap: wrap; gap: 6px; margin: 12px 0; }
.rsk span {
  font-size: 11.5px; padding: 4px 9px; border-radius: 7px;
  color: var(--primary-d); background: var(--primary-l);
}
.rsk em { font-style: normal; opacity: .6; margin-left: 3px; }

.rpos { display: flex; gap: 8px; flex-wrap: wrap; margin: 4px 0 14px; }
.rpos-i {
  display: flex; align-items: center; gap: 8px; cursor: pointer;
  padding: 7px 11px; border: 1px solid var(--line); border-radius: 9px;
  background: #fff; transition: .14s;
}
.rpos-i em { font-style: normal; font-size: 12.5px; color: var(--ink-2); }
.rpos-i b { font-size: 13px; color: var(--muted); font-variant-numeric: tabular-nums; }
.rpos-i.on { border-color: var(--primary); background: var(--primary-l); }
.rpos-i.on b { color: var(--primary); }

.rqs { display: flex; flex-direction: column; gap: 6px; margin-bottom: 12px; }
.rq { display: flex; align-items: baseline; gap: 9px; font-size: 12.5px; line-height: 1.6; }
.rq-c {
  flex: none; font-size: 10.5px; padding: 2px 6px; border-radius: 5px;
  color: var(--muted); background: var(--line-2);
}
.rq-q { color: var(--ink-2); }
.rq-h { flex: none; font-style: normal; font-size: 11px; color: var(--green); }

.rnote { font-size: 12px; line-height: 1.7; color: var(--muted); margin: 0 0 12px; }
.racts { display: flex; gap: 10px; align-items: center; }
</style>
