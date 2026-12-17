<template>
  <main class="wrap">
    <div class="page-head">
      <h1>训练档案</h1>
      <p v-if="OFFLINE">记录保存在当前浏览器的 localStorage 中，不上传任何服务器；换设备或清理缓存后不会同步。</p>
      <p v-else>所有记录保存在服务端本地数据库中（H2 文件库），不接入任何第三方服务。</p>
    </div>

    <div v-if="loading" class="loading"><span class="spin" />正在读取记录…</div>
    <div v-else-if="error" class="err-box">{{ error }}</div>

    <template v-else-if="total > 0">
      <section class="hist-top">
        <div class="stat"><span>累计场次</span><b>{{ total }}</b></div>
        <div class="stat"><span>最高分</span><b>{{ agg.best }}</b></div>
        <div v-for="d in dims.slice(0, 4)" :key="d.key" class="stat">
          <span>{{ d.name }}均值</span><b>{{ agg.avgDims?.[d.key] ?? 0 }}</b>
        </div>
      </section>

      <section class="sec">
        <div class="card chart-card"><TrendChart :points="points" :height="240" /></div>
        <p class="growth-tip">
          想看六维雷达、进步幅度与跨场次弱项归纳？
          <router-link to="/stats">打开能力成长页 →</router-link>
        </p>
      </section>

      <section class="sec">
        <div class="sec-head">
          <h2>历史记录</h2>
          <button class="btn btn-ghost btn-sm" @click="clearAll">清空全部</button>
        </div>

        <div class="hist-list">
          <router-link v-for="r in items" :key="r.id" class="hist-row" :to="`/report/${r.id}`">
            <span class="hr-grade" :class="`g-${r.grade}`">{{ r.grade }}</span>
            <span class="hr-main">
              <b>{{ r.posName }}</b>
              <i>{{ fmtDate(r.endedAt) }} · {{ r.qCount }} 题 · {{ levelText(r.level) }}</i>
            </span>
            <span class="hr-dims">
              <em v-for="d in dims" :key="d.key" :title="d.name" :style="{ '--v': `${r.dims[d.key] || 0}%` }" />
            </span>
            <span class="hr-score">{{ r.total }}</span>
            <span class="hr-go">→</span>
          </router-link>
        </div>

        <div v-if="pages > 1" class="pager">
          <button class="pg-btn" :disabled="page <= 0 || paging" @click="go(page - 1)">← 上一页</button>
          <span class="pg-info">
            第 <b>{{ page + 1 }}</b> / {{ pages }} 页 · 共 {{ total }} 场
          </span>
          <button class="pg-btn" :disabled="page >= pages - 1 || paging" @click="go(page + 1)">下一页 →</button>
        </div>
      </section>
    </template>

    <div v-else class="empty-big">
      <div class="eb-ico" v-html="MARK" />
      <h2>还没有记录</h2>
      <p>跑完第一场模拟面试，这里会出现你的能力雷达与成长曲线。</p>
      <router-link class="btn btn-primary" to="/setup">开始第一场</router-link>
    </div>
  </main>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { storeToRefs } from 'pinia'
import { useAppStore } from '../stores/app'
import { api, OFFLINE } from '../api'
import { fmtDate, fmtAxis } from '../utils/format'
import TrendChart from '../components/TrendChart.vue'

const MARK = `<svg viewBox="0 0 32 32" fill="none" aria-hidden="true">
  <rect x="2.5" y="4" width="27" height="24" rx="6" stroke="currentColor" stroke-width="2"/>
  <path d="M9 11.5v9M14 11.5v9M19 11.5v9" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>
  <circle cx="24" cy="16" r="2.2" fill="currentColor"/>
</svg>`

const PAGE_SIZE = 8

const app = useAppStore()
const { dims } = storeToRefs(app)

const items = ref([])
const total = ref(0)
const page = ref(0)
const pages = ref(0)
const trend = ref([])
const agg = ref({ count: 0, best: 0, avgTotal: 0, avgDims: {} })

const loading = ref(true)
const paging = ref(false)
const error = ref('')

const points = computed(() => {
  const rows = trend.value.slice(-12)
  return rows.map((r, i) => ({ v: r.total, label: fmtAxis(r.endedAt, rows[i - 1]?.endedAt) }))
})

function levelText(l) {
  return { basic: '温和面', standard: '标准面', pressure: '压力面' }[l] || '标准面'
}

async function load(p = 0) {
  loading.value = true
  error.value = ''
  try {
    await app.loadMeta()
    const res = await api.history(p, PAGE_SIZE)
    items.value = res.items || []
    total.value = res.total || 0
    page.value = res.page || 0
    pages.value = res.pages || 0
    trend.value = res.trend || []
    agg.value = res.agg || { count: 0, best: 0, avgTotal: 0, avgDims: {} }
  } catch (e) {
    error.value = e.message
  } finally {
    loading.value = false
  }
}

async function go(p) {
  if (paging.value || p < 0 || p >= pages.value) return
  paging.value = true
  try {
    const res = await api.history(p, PAGE_SIZE)
    items.value = res.items || []
    page.value = res.page || 0
    pages.value = res.pages || 0
    window.scrollTo({ top: 0, behavior: 'smooth' })
  } catch (e) {
    error.value = e.message
  } finally {
    paging.value = false
  }
}

async function clearAll() {
  if (!window.confirm('清空全部训练记录？此操作不可恢复。')) return
  try {
    // 记录可能是多页，循环取最早一页删完，避免只删掉当前页
    for (let guard = 0; guard < 100; guard++) {
      const res = await api.history(0, 50)
      if (!res.items?.length) break
      await Promise.all(res.items.map((r) => api.remove(r.id)))
      if (res.total <= res.items.length) break
    }
    await load(0)
  } catch (e) {
    error.value = e.message
  }
}

onMounted(() => load(0))
</script>

<style scoped>
.growth-tip {
  margin: 10px 2px 0; font-size: 12.5px; color: var(--muted);
}
.growth-tip a { color: var(--primary); font-weight: 600; text-decoration: none; }
.growth-tip a:hover { text-decoration: underline; }
.pager {
  display: flex; align-items: center; justify-content: center; gap: 16px;
  margin-top: 18px;
}
.pg-btn {
  padding: 7px 14px; border: 1px solid var(--line); border-radius: 9px;
  background: #fff; color: var(--ink-2); font-size: 12.5px; cursor: pointer;
  transition: .14s;
}
.pg-btn:hover:not(:disabled) { border-color: var(--primary); color: var(--primary); }
.pg-btn:disabled { opacity: .4; cursor: not-allowed; }
.pg-info { font-size: 12.5px; color: var(--muted); }
.pg-info b { color: var(--ink); font-variant-numeric: tabular-nums; }
</style>
