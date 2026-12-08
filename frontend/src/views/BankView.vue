<template>
  <main class="wrap">
    <div class="page-head">
      <router-link class="back" to="/">← 首页</router-link>
      <div class="ph-row">
        <div>
          <h1>题库中心</h1>
          <p>按岗位、题型、关键词筛题，展开能看评分要点、答题骨架和常见失分。<br />收藏或勾选的题可以攒成一组直接开练，不必每次随机抽题。</p>
        </div>
        <div class="ph-stats">
          <span><b>{{ list.length }}</b> 道题</span>
          <span><b>{{ favCount }}</b> 道收藏</span>
          <span><b>{{ selected.length }}</b> 道已选</span>
        </div>
      </div>
    </div>

    <div class="bank-bar">
      <div class="bb-top">
        <div class="seg pos-seg">
          <button
            v-for="p in positions"
            :key="p.id"
            :class="{ on: pos === p.id }"
            :style="{ '--c': p.color }"
            @click="switchPos(p.id)"
          >
            <i>{{ p.tag }}</i>{{ p.short }}
          </button>
        </div>
        <div class="bb-search">
          <input v-model="kw" type="search" placeholder="搜题干或知识点：索引、复盘、优先级、追问…" />
          <button v-if="kw" class="clear" @click="kw = ''">×</button>
        </div>
      </div>
      <div class="bb-bottom">
        <button class="chip" :class="{ on: !cat }" @click="cat = ''">全部<em>{{ list.length }}</em></button>
        <button
          v-for="c in cats"
          :key="c.key"
          class="chip"
          :class="{ on: cat === c.key }"
          @click="cat = c.key"
        >
          {{ c.name }}<em>{{ countOf(c.key) }}</em>
        </button>
        <label class="fav-toggle">
          <input v-model="onlyFav" type="checkbox" />只看收藏
        </label>
      </div>
    </div>

    <div v-if="loading" class="loading"><span class="spin" />正在读取题库…</div>
    <div v-else-if="error" class="err-box">{{ error }}</div>
    <div v-else-if="!shown.length" class="empty">
      没有匹配的题目。<br />换个关键词，或把「只看收藏」关掉。
    </div>

    <div v-else class="qgrid">
      <article v-for="q in shown" :key="q.id" class="qcard" :class="{ picked: selected.includes(q.id) }">
        <header class="qc-head">
          <span class="qno">{{ q.id.toUpperCase() }}</span>
          <span class="qcat" :style="catStyle(q.cat)">{{ catName(q.cat) }}</span>
          <span class="qlv">L{{ q.level }}</span>
          <button class="fav" :class="{ on: isFav(q.id) }" :title="isFav(q.id) ? '取消收藏' : '收藏'"
                  @click="toggleFav(q.id)">★</button>
        </header>

        <p class="qq">{{ askText(q) }}</p>

        <div v-if="q.asks && q.asks.length > 1" class="qasks">
          <span class="qa-lb">问法</span>
          <button
            v-for="(a, i) in q.asks"
            :key="i"
            :class="{ on: askOf(q.id) === i }"
            @click.stop="setAsk(q.id, i)"
          >{{ i + 1 }}</button>
          <span class="qa-tip">同一考点，换一种问法</span>
        </div>

        <p class="qmeta">
          <span>{{ q.unitTitle || '—' }}</span>
          <i>{{ q.pointCount }} 个评分要点</i>
        </p>

        <div v-if="q.tags && q.tags.length" class="qtags">
          <span v-for="t in q.tags" :key="t" class="tg">{{ t }}</span>
        </div>

        <div class="qacts">
          <button class="lnk" @click="toggleDetail(q)">
            {{ openId === q.id ? '收起要点' : '看要点与骨架' }}
          </button>
          <label class="pick">
            <input type="checkbox" :checked="selected.includes(q.id)" @change="togglePick(q.id)" />
            {{ selected.includes(q.id) ? '已加入本组' : '加入本组' }}
          </label>
        </div>

        <div v-if="openId === q.id" class="qdetail">
          <div v-if="!detail[q.id]" class="loading sm"><span class="spin" />读取中…</div>
          <template v-else>
            <div class="qd-block">
              <h5>评分要点</h5>
              <div class="tags">
                <span v-for="t in detail[q.id].pointTags" :key="t" class="tg on">{{ t }}</span>
              </div>
            </div>
            <div v-if="detail[q.id].unit" class="qd-block">
              <h5>核心考点</h5>
              <ul class="qd-core">
                <li v-for="(c, i) in detail[q.id].unit.core" :key="i">{{ c }}</li>
              </ul>
            </div>
            <div v-if="detail[q.id].unit?.sample" class="qd-block">
              <h5>答题骨架</h5>
              <p class="qd-sample">{{ detail[q.id].unit.sample }}</p>
            </div>
            <div v-if="detail[q.id].unit?.fail?.length" class="qd-block">
              <h5>常见失分</h5>
              <div class="tags">
                <span v-for="(f, i) in detail[q.id].unit.fail" :key="i" class="tg off">{{ f }}</span>
              </div>
            </div>
            <div v-if="hasFollow(q.id)" class="qd-block">
              <h5>可能被追问</h5>
              <p class="qd-fu">“{{ detail[q.id].followUps.hint }}”</p>
              <p class="qd-fu">“{{ detail[q.id].followUps.deep }}”</p>
            </div>
          </template>
        </div>
      </article>
    </div>

    <div v-if="selected.length" class="pick-bar">
      <div class="pb-info">
        <b>{{ selected.length }}</b> 道已选
        <span>{{ selectedPosName }}</span>
      </div>
      <button class="btn btn-ghost btn-sm" @click="selected = []">清空</button>
      <button class="btn btn-primary" :disabled="starting" @click="startSelected">
        {{ starting ? '正在创建…' : '用这组题开练 →' }}
      </button>
    </div>

    <div v-if="startError" class="err-box">{{ startError }}</div>
  </main>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { storeToRefs } from 'pinia'
import { useAppStore } from '../stores/app'
import { api } from '../api'

const FAV_KEY = 'mocklens.favs'

const app = useAppStore()
const { positions, cats } = storeToRefs(app)
const router = useRouter()

const pos = ref(app.cfg.pos || 'be')
const cat = ref('')
const kw = ref('')
const onlyFav = ref(false)
const loading = ref(true)
const error = ref('')
const list = ref([])
const openId = ref('')
const detail = reactive({})
const selected = ref([])
const starting = ref(false)
const startError = ref('')
const favs = ref(readFavs())
// 每道题当前展示第几种问法（题库里可以手动切换，同一考点换角度）
const askIdx = reactive({})

function askOf(id) {
  return askIdx[id] || 0
}

function setAsk(id, i) {
  askIdx[id] = i
}

function askText(q) {
  const arr = q.asks && q.asks.length ? q.asks : [q.q]
  const i = Math.min(askIdx[q.id] || 0, arr.length - 1)
  return arr[i]
}

function readFavs() {
  try {
    const raw = localStorage.getItem(FAV_KEY)
    return raw ? JSON.parse(raw) : []
  } catch {
    return []
  }
}

function saveFavs() {
  try {
    localStorage.setItem(FAV_KEY, JSON.stringify(favs.value))
  } catch { /* 隐私模式忽略 */ }
}

const favCount = computed(() => favs.value.length)

const filtered = computed(() => {
  const key = kw.value.trim().toLowerCase()
  return list.value.filter((q) => {
    if (cat.value && q.cat !== cat.value) return false
    if (onlyFav.value && !favs.value.includes(q.id)) return false
    if (!key) return true
    const hay = [q.q, ...(q.asks || []), q.unitTitle, ...(q.tags || [])].join(' ').toLowerCase()
    return hay.includes(key)
  })
})

const shown = computed(() => filtered.value)

const selectedPosName = computed(() => positions.value.find((p) => p.id === pos.value)?.name || '')

function countOf(key) {
  return list.value.filter((q) => q.cat === key).length
}

function catName(key) {
  return cats.value.find((c) => c.key === key)?.name || key
}

function catStyle(key) {
  const c = cats.value.find((x) => x.key === key)
  return c ? { color: c.color, background: `${c.color}14` } : {}
}

function isFav(id) {
  return favs.value.includes(id)
}

function toggleFav(id) {
  const i = favs.value.indexOf(id)
  if (i >= 0) favs.value.splice(i, 1)
  else favs.value.push(id)
  saveFavs()
}

function togglePick(id) {
  const i = selected.value.indexOf(id)
  if (i >= 0) selected.value.splice(i, 1)
  else if (selected.value.length < 10) selected.value.push(id)
}

async function toggleDetail(q) {
  if (openId.value === q.id) {
    openId.value = ''
    return
  }
  openId.value = q.id
  if (!detail[q.id]) {
    try {
      detail[q.id] = await api.question(q.id)
    } catch (e) {
      detail[q.id] = { pointTags: [], unit: null, followUps: {} }
      error.value = ''
      console.warn('读取题目详情失败', e.message)
    }
  }
}

function hasFollow(id) {
  const f = detail[id]?.followUps
  return !!(f && (f.hint || f.deep))
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    list.value = await api.questions(pos.value)
  } catch (e) {
    error.value = e.message
    list.value = []
  } finally {
    loading.value = false
  }
}

function switchPos(id) {
  if (pos.value === id) return
  pos.value = id
  app.setCfg({ pos: id })
  selected.value = []
  openId.value = ''
}

async function startSelected() {
  if (starting.value || !selected.value.length) return
  starting.value = true
  startError.value = ''
  try {
    const res = await api.start({
      positionId: pos.value,
      level: 'standard',
      count: selected.value.length,
      mode: 'text',
      questionIds: [...selected.value]
    })
    sessionStorage.setItem(
      `mocklens.intro.${res.sessionId}`,
      JSON.stringify({ greeting: res.greeting, position: res.position, questionCount: res.questionCount })
    )
    router.push(`/room/${res.sessionId}`)
  } catch (e) {
    startError.value = e.message
  } finally {
    starting.value = false
  }
}

watch(pos, load)

onMounted(async () => {
  try {
    await app.loadMeta()
  } catch { /* 首页已有提示，这里不阻断 */ }
  await load()
})
</script>

<style scoped>
.ph-row{display:flex;justify-content:space-between;align-items:flex-start;gap:28px;flex-wrap:wrap}
.ph-stats{display:flex;gap:22px;font-size:12.5px;color:var(--muted);padding-top:8px}
.ph-stats b{font-size:20px;color:var(--ink);margin-right:4px}

.bank-bar{background:#fff;border:1px solid var(--line);border-radius:var(--r-lg);padding:16px 18px;box-shadow:var(--sh)}
.bb-top{display:flex;gap:14px;align-items:center;flex-wrap:wrap}
.pos-seg{flex:1 1 auto;overflow-x:auto;scrollbar-width:none;padding-bottom:2px}
.pos-seg::-webkit-scrollbar{display:none}
.pos-seg button{flex:0 0 auto;min-width:92px;flex-direction:row;gap:0;padding:9px 12px;font-size:13px;border-radius:10px}
.pos-seg button i{font-style:normal;font-size:10.5px;letter-spacing:.1em;opacity:.65;margin-right:6px}
.bb-search{position:relative;flex:1;min-width:240px}
.bb-search input{width:100%;height:40px;border:1px solid var(--line);border-radius:10px;padding:0 34px 0 14px;font-size:13.5px;color:var(--ink);background:#FBFCFE}
.bb-search input:focus{outline:none;border-color:var(--primary);background:#fff;box-shadow:0 0 0 3px rgba(43,92,230,.10)}
.bb-search .clear{position:absolute;right:8px;top:7px;width:26px;height:26px;border:none;background:transparent;color:var(--muted);font-size:18px;cursor:pointer}

.bb-bottom{display:flex;gap:8px;align-items:center;flex-wrap:wrap;margin-top:14px;padding-top:14px;border-top:1px solid var(--line-2)}
.chip{height:30px;padding:0 12px;border:1px solid var(--line);background:#fff;border-radius:999px;font-size:12.5px;color:var(--ink-2);cursor:pointer}
.chip em{font-style:normal;color:var(--muted);margin-left:6px;font-size:11.5px}
.chip.on{background:var(--primary-l);border-color:#C9D8FB;color:var(--primary);font-weight:600}
.fav-toggle{margin-left:auto;font-size:12.5px;color:var(--muted);display:flex;align-items:center;gap:6px;cursor:pointer}

.qgrid{display:grid;grid-template-columns:repeat(2,1fr);gap:16px;margin-top:20px}
.qcard{background:#fff;border:1px solid var(--line);border-radius:var(--r-lg);padding:18px 20px;box-shadow:var(--sh);display:flex;flex-direction:column;transition:border-color .15s,box-shadow .15s}
.qcard.picked{border-color:#B9CBF7;box-shadow:0 6px 22px rgba(43,92,230,.10)}
.qc-head{display:flex;align-items:center;gap:8px}
.qno{font-size:11.5px;letter-spacing:.06em;color:var(--muted);font-variant-numeric:tabular-nums}
.qcat{font-size:11.5px;padding:2px 8px;border-radius:6px;font-weight:600}
.qlv{font-size:11px;color:var(--muted);border:1px solid var(--line);border-radius:5px;padding:1px 5px}
.fav{margin-left:auto;border:none;background:transparent;font-size:16px;color:#D6DEE9;cursor:pointer;line-height:1}
.fav.on{color:#F2B01E}
.qq{font-size:14.5px;line-height:1.75;color:var(--ink);margin-top:10px;font-weight:600}
.qasks{display:flex;align-items:center;gap:6px;margin-top:10px;flex-wrap:wrap}
.qasks .qa-lb{font-size:11.5px;color:#8A97A8;letter-spacing:.04em}
.qasks button{width:22px;height:22px;padding:0;border-radius:7px;border:1px solid #DDE3EC;background:#fff;
  color:#6B7A8F;font-size:11.5px;cursor:pointer;transition:.15s}
.qasks button:hover{border-color:#B9C6DA;color:#33455C}
.qasks button.on{background:var(--c,#2B5CE6);border-color:var(--c,#2B5CE6);color:#fff}
.qasks .qa-tip{font-size:11.5px;color:#A6B0BF}
.qmeta{display:flex;gap:10px;font-size:12px;color:var(--muted);margin-top:8px}
.qmeta i{font-style:normal;color:#8A97A8}
.qtags{display:flex;gap:6px;flex-wrap:wrap;margin-top:10px}
.qtags .tg{background:#F3F6FA;color:#5A6A7E}
.qacts{display:flex;align-items:center;justify-content:space-between;margin-top:14px;padding-top:12px;border-top:1px solid var(--line-2)}
.lnk{border:none;background:transparent;color:var(--primary);font-size:12.5px;font-weight:600;cursor:pointer;padding:0}
.pick{display:flex;align-items:center;gap:6px;font-size:12.5px;color:var(--muted);cursor:pointer}
.pick input{accent-color:var(--primary)}

.qdetail{margin-top:12px;padding-top:14px;border-top:1px dashed var(--line);display:flex;flex-direction:column;gap:12px}
.qd-block h5{font-size:11.5px;letter-spacing:.08em;color:var(--muted);margin-bottom:6px;font-weight:700}
.qd-core{margin:0;padding-left:16px;font-size:13px;line-height:1.85;color:var(--ink-2)}
.qd-sample{font-size:13px;line-height:1.85;color:var(--ink-2);background:#FAFBFD;border:1px solid var(--line-2);border-radius:10px;padding:10px 12px}
.qd-fu{font-size:12.5px;line-height:1.8;color:#5A6A7E;margin:2px 0}
.tags{display:flex;gap:6px;flex-wrap:wrap}
.loading.sm{padding:8px 0;font-size:12.5px}

.pick-bar{position:sticky;bottom:18px;margin-top:22px;display:flex;align-items:center;gap:12px;
  background:#fff;border:1px solid var(--line);border-radius:16px;padding:12px 16px;box-shadow:0 12px 36px rgba(20,35,60,.14)}
.pb-info{font-size:13px;color:var(--ink-2)}
.pb-info b{font-size:18px;color:var(--primary);margin-right:4px}
.pb-info span{color:var(--muted);margin-left:8px;font-size:12px}
.pick-bar .btn-ghost{margin-left:auto}

@media (max-width:900px){
  .qgrid{grid-template-columns:1fr}
  .ph-stats{display:none}
}
</style>
