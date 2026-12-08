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
  } catch (e) {
    error.value = e.message
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>
