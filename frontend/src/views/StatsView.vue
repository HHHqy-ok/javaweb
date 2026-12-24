<template>
  <main class="wrap">
    <div class="page-head">
      <h1>能力成长</h1>
      <p v-if="OFFLINE">在线体验版不保存跨场次数据，请运行可运行系统后登录查看完整的成长画像。</p>
      <p v-else>把每一场面试的六维评分与失分考点聚合起来，看见自己的进步轨迹与下一步该补什么。</p>
    </div>

    <div v-if="loading" class="loading"><span class="spin" />正在汇总成长数据…</div>
    <div v-else-if="error" class="err-box">
      <span>{{ error }}</span>
      <button class="btn btn-sm btn-ghost" @click="load">重试</button>
    </div>

    <template v-else>
      <!-- 1. 能力总览 -->
      <section class="sec">
        <div class="sec-head">
          <h2>能力总览</h2>
          <span class="momentum" :class="momentumCls">{{ ov.momentum }}</span>
        </div>
        <div class="kpi-grid">
          <div class="kpi"><span>累计场次</span><b>{{ ov.count }}</b><i>场完整面试</i></div>
          <div class="kpi"><span>平均分</span><b>{{ ov.avgTotal }}</b><i>全部场次均值</i></div>
          <div class="kpi"><span>最高分</span><b class="hl">{{ ov.bestTotal }}</b><i>个人最佳</i></div>
          <div class="kpi"><span>最近得分</span><b>{{ ov.latestTotal }}</b><i>最新一场</i></div>
          <div class="kpi">
            <span>进步幅度</span>
            <b :class="ov.delta > 0 ? 'up' : ov.delta < 0 ? 'down' : ''">
              {{ ov.delta > 0 ? '+' : '' }}{{ ov.delta }}
            </b>
            <i>较首场提升</i>
          </div>
          <div class="kpi"><span>活跃天数</span><b>{{ ov.activeDays }}</b><i>近 7 天 {{ ov.recent7 }} 场</i></div>
        </div>
        <div class="ov-extra">
          <span>累计作答 <b>{{ ov.totalQuestions }}</b> 题 / <b>{{ ov.totalTurns }}</b> 轮</span>
          <span v-if="topPos">最常练：<b>{{ topPos }}</b></span>
          <span v-if="gradeText">{{ gradeText }}</span>
        </div>
      </section>

      <!-- 2. 六维雷达 + 强弱项 -->
      <section class="sec radar-sec">
        <div class="sec-head"><h2>六维能力画像</h2><span class="sub">{{ radar.ready }}/{{ radar.total }} 维达标（≥{{ radar.target }}）</span></div>
        <div class="radar-grid">
          <div class="card radar-card">
            <RadarChart :items="radarItems" :height="340" />
          </div>
          <div class="dim-list">
            <div v-for="d in radar.dims" :key="d.key" class="dim-row" :title="d.desc">
              <span class="dim-name">{{ d.name }}</span>
              <span class="dim-bar"><i :class="dimColor(d.avg)" :style="{ width: Math.min(100, d.avg) + '%' }" /></span>
              <span class="dim-val">{{ d.avg }}</span>
              <span class="dim-delta" :class="d.delta > 0 ? 'up' : d.delta < 0 ? 'down' : ''">
                {{ d.delta === 0 ? '—' : (d.delta > 0 ? '+' : '') + d.delta }}
              </span>
              <span class="dim-level" :class="levelCls(d.level)">{{ d.level }}</span>
            </div>
          </div>
        </div>
        <p class="advice">{{ radar.advice }}</p>
      </section>

      <!-- 3. 成长曲线 -->
      <section class="sec">
        <div class="sec-head">
          <h2>成长曲线</h2>
          <div class="range-tabs">
            <button v-for="n in [6, 12, 24]" :key="n" class="tab" :class="{ on: range === n }" @click="setRange(n)">近 {{ n }} 场</button>
          </div>
        </div>
        <div class="card chart-card">
          <TrendChart :points="trendPoints" :height="260" />
        </div>
        <p class="chart-note">曲线按完成时间从左到右排列，共 {{ trend.range }} 场（总计 {{ trend.totalCount }} 场）。斜率 {{ trend.slope }}，正值代表整体在进步。</p>
        <div class="forecast">
          <span class="fc-badge">目标预测</span>
          <span class="fc-text">{{ fc.message }}</span>
        </div>
      </section>

      <!-- 4. 考点掌握度 -->
      <section class="sec">
        <div class="sec-head">
          <h2>考点掌握度</h2>
          <span class="sub">{{ mastery.tagKinds }} 个考点 · 均值 {{ mastery.avgMastery }}</span>
        </div>
        <p class="advice">{{ mastery.advice }}</p>
        <div v-if="mastery.tags.length" class="mastery-grid">
          <div v-for="t in mastery.tags" :key="t.tag" class="mtag" :class="mCls(t.mastery)"
            :title="`${t.tag}：${t.hits}/${t.obs} 次作答命中，最近一次练习 ${fmtDate(t.lastSeen)}`">
            <span class="mtag-name">{{ t.tag }}</span>
            <span class="mtag-val">{{ t.mastery }}%</span>
          </div>
        </div>
        <div v-if="mastery.tags.length" class="m-legend">
          掌握度由知识追踪模型按历次作答估算，久未练习的考点会按遗忘曲线回落：
          <i class="lg lg-solid" />扎实 ≥80　<i class="lg lg-good" />掌握 ≥60　<i class="lg lg-mid" />待提升 ≥40　<i class="lg lg-low" />薄弱
        </div>
        <div v-else class="empty-mini">完成面试并正常作答后，这里会按考点生成掌握度矩阵。</div>
      </section>

      <!-- 5. 弱项聚合 -->
      <section class="sec">
        <div class="sec-head"><h2>弱项与复习建议</h2><span class="sub">{{ weakness.tagKinds }} 类高频缺失考点</span></div>
        <p class="advice">{{ weakness.advice }}</p>
        <div v-if="weakness.focusDims.length" class="focus-grid">
          <div v-for="d in weakness.focusDims" :key="d.key" class="focus-card">
            <div class="fc-head"><b>{{ d.name }}</b><span>均值 {{ d.avg }}</span></div>
            <p>{{ d.task }}</p>
          </div>
        </div>
        <div v-if="weakness.hotTags.length" class="tag-table">
          <div class="tt-head"><span>缺失考点</span><span>出现场次</span><span>建议</span></div>
          <div v-for="t in weakness.hotTags" :key="t.tag" class="tt-row">
            <span><b>{{ t.tag }}</b><i v-if="t.q">{{ t.q }}</i></span>
            <span class="tt-count">{{ t.count }}</span>
            <span class="tt-sug">{{ t.suggestion }}</span>
          </div>
        </div>
        <div v-else class="empty-mini">完成两场以上面试后，这里会归纳你反复失分的考点。</div>
      </section>
    </template>
  </main>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { api, OFFLINE } from '../api'
import { fmtDate } from '../utils/format'
import RadarChart from '../components/RadarChart.vue'
import TrendChart from '../components/TrendChart.vue'

const loading = ref(true)
const error = ref('')
const ov = ref({})
const radar = ref({ dims: [], ready: 0, total: 6, target: 75, advice: '' })
const trend = ref({ points: [], series: {}, range: 0, totalCount: 0, slope: 0 })
const weakness = ref({ hotTags: [], focusDims: [], tagKinds: 0, advice: '' })
const mastery = ref({ tags: [], tagKinds: 0, avgMastery: 0, weakCount: 0, advice: '' })
const fc = ref({ message: '', slope: 0, predictSessions: null, enough: false })
const range = ref(12)

const radarItems = computed(() => (radar.value.dims || []).map(d => ({ name: d.name, v: d.avg })))
const trendPoints = computed(() => (trend.value.points || []).map(p => ({
  v: p.total,
  label: fmtDate(p.at).slice(5) || `第${p.total}场`
})))
const topPos = computed(() => {
  const dist = ov.value.posDist || {}
  const keys = Object.keys(dist)
  if (!keys.length) return ''
  return keys.sort((a, b) => dist[b] - dist[a])[0]
})
const gradeText = computed(() => {
  const d = ov.value.gradeDist || {}
  const parts = ['S', 'A', 'B', 'C', 'D'].filter(g => d[g]).map(g => `${g}级 ${d[g]} 场`)
  return parts.join(' · ')
})
const momentumCls = computed(() => {
  const m = ov.value.momentum || ''
  if (m.includes('进步')) return 'good'
  if (m.includes('加强')) return 'warn'
  return ''
})

function dimColor(v) {
  if (v >= 85) return 'lv-excellent'
  if (v >= 75) return 'lv-good'
  if (v >= 60) return 'lv-mid'
  return 'lv-low'
}
function mCls(v) {
  if (v >= 80) return 'mtag-solid'
  if (v >= 60) return 'mtag-good'
  if (v >= 40) return 'mtag-mid'
  return 'mtag-low'
}
function levelCls(l) {
  return { 优秀: 'lv-excellent', 达标: 'lv-good', 待提升: 'lv-mid', 薄弱: 'lv-low' }[l] || ''
}
function setRange(n) {
  range.value = n
  // 已有全量趋势数据时本地截取，避免重复请求
  if (trend.value.totalCount > 0) sliceTrend()
  else load()
}
function sliceTrend() {
  // 后端返回的是最近 12 场；需要 24 场时重新拉一次
  if (range.value > 12) load()
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [o, r, t, w, m, f] = await Promise.all([
      api.statsOverview(),
      api.statsRadar(),
      api.statsTrend(range.value),
      api.statsWeakness(),
      api.statsMastery(),
      api.statsForecast()
    ])
    ov.value = o
    radar.value = r
    trend.value = t
    weakness.value = w
    mastery.value = m
    fc.value = f
  } catch (e) {
    error.value = e.message || '加载失败，请确认后端服务已启动'
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.momentum{font-size:12px;padding:3px 10px;border-radius:12px;background:#eef2f7;color:var(--muted)}
.momentum.good{background:#e7f7ef;color:#0e9f6e}
.momentum.warn{background:#fff2e6;color:#d97706}

.kpi-grid{display:grid;grid-template-columns:repeat(6,1fr);gap:12px}
.kpi{background:#fff;border:1px solid var(--line);border-radius:12px;padding:16px 14px;display:flex;flex-direction:column;gap:3px}
.kpi span{font-size:12px;color:var(--muted)}
.kpi b{font-size:26px;line-height:1.2;color:var(--ink)}
.kpi b.hl{color:#2b5ce6}
.kpi b.up{color:var(--red)}
.kpi b.down{color:#0e9f6e}
.kpi i{font-size:11px;color:var(--muted);font-style:normal}
.ov-extra{display:flex;gap:24px;flex-wrap:wrap;margin-top:12px;font-size:12px;color:var(--muted)}
.ov-extra b{color:var(--ink-2)}

.radar-grid{display:grid;grid-template-columns:minmax(300px,420px) 1fr;gap:24px;align-items:center}
.radar-card{display:flex;justify-content:center;padding:10px}
.dim-list{display:flex;flex-direction:column;gap:11px}
.dim-row{display:grid;grid-template-columns:88px 1fr 34px 38px 48px;align-items:center;gap:10px;font-size:12.5px}
.dim-name{color:var(--ink-2)}
.dim-bar{height:8px;border-radius:4px;background:#eef2f7;overflow:hidden}
.dim-bar i{display:block;height:100%;border-radius:4px}
.dim-val{font-weight:700;text-align:right;color:var(--ink)}
.dim-delta{text-align:right;font-size:11px;color:var(--muted)}
.dim-delta.up{color:var(--red)}
.dim-delta.down{color:#0e9f6e}
.dim-level{text-align:center;font-size:11px;padding:2px 0;border-radius:8px}
.lv-excellent{background:#e7f7ef;color:#0e9f6e}
.lv-good{background:#eaf1ff;color:#2b5ce6}
.lv-mid{background:#fff4e5;color:#d97706}
.lv-low{background:#fdecec;color:#dc2626}

.advice{background:#f7f9fc;border-left:3px solid #2b5ce6;border-radius:6px;padding:11px 14px;font-size:13px;color:var(--ink-2);margin:14px 0 0}
.range-tabs{display:flex;gap:6px}
.tab{border:1px solid var(--line);background:#fff;border-radius:16px;padding:4px 12px;font-size:12px;color:var(--muted);cursor:pointer}
.tab.on{background:#2b5ce6;border-color:#2b5ce6;color:#fff}
.chart-note{font-size:11.5px;color:var(--muted);margin-top:8px}

.forecast{display:flex;align-items:flex-start;gap:10px;margin-top:12px;background:#f2f6ff;border:1px solid #d6e0ff;border-radius:10px;padding:11px 14px}
.fc-badge{flex:none;font-size:11px;font-weight:600;color:#2b5ce6;background:#fff;border:1px solid #b9c9ff;border-radius:10px;padding:2px 9px}
.fc-text{font-size:12.5px;color:var(--ink-2);line-height:1.6}

.mastery-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(200px,1fr));gap:9px;margin:12px 0 8px}
.mtag{display:flex;justify-content:space-between;align-items:center;gap:8px;border-radius:9px;padding:9px 12px;border:1px solid transparent}
.mtag-name{font-size:12px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.mtag-val{font-size:12px;font-weight:700;flex:none}
.mtag-solid{background:#e7f7ef;border-color:#bfe9d2}.mtag-solid .mtag-val{color:#0e9f6e}
.mtag-good{background:#eaf1ff;border-color:#c8d7ff}.mtag-good .mtag-val{color:#2b5ce6}
.mtag-mid{background:#fff4e5;border-color:#ffe0b3}.mtag-mid .mtag-val{color:#d97706}
.mtag-low{background:#fdecec;border-color:#f6c8c8}.mtag-low .mtag-val{color:#dc2626}
.m-legend{font-size:11px;color:var(--muted)}
.lg{display:inline-block;width:10px;height:10px;border-radius:3px;vertical-align:-1px;margin-right:3px}
.lg-solid{background:#0e9f6e}.lg-good{background:#2b5ce6}.lg-mid{background:#d97706}.lg-low{background:#dc2626}

.focus-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(260px,1fr));gap:12px;margin:12px 0}
.focus-card{background:#fff;border:1px solid var(--line);border-radius:10px;padding:13px 15px}
.fc-head{display:flex;justify-content:space-between;align-items:center}
.fc-head b{color:var(--ink)}
.fc-head span{font-size:12px;color:var(--red)}
.focus-card p{font-size:12px;color:var(--muted);margin:7px 0 0;line-height:1.6}

.tag-table{border:1px solid var(--line);border-radius:10px;overflow:hidden;background:#fff}
.tt-head,.tt-row{display:grid;grid-template-columns:1fr 90px 1.3fr;gap:12px;padding:10px 14px;align-items:center}
.tt-head{background:#f7f9fc;font-size:12px;color:var(--muted);font-weight:600}
.tt-row{border-top:1px solid var(--line);font-size:12.5px}
.tt-row>span:first-child{display:flex;flex-direction:column;gap:2px;min-width:0}
.tt-row i{font-size:11px;color:var(--muted);font-style:normal;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;max-width:340px}
.tt-count{color:var(--red);font-weight:600}
.tt-sug{color:var(--ink-2)}
.empty-mini{padding:24px;text-align:center;color:var(--muted);font-size:13px;background:#fafbfc;border-radius:10px}
.err-box{display:flex;align-items:center;gap:12px}

@media(max-width:1100px){.kpi-grid{grid-template-columns:repeat(3,1fr)}}
@media(max-width:820px){
  .kpi-grid{grid-template-columns:repeat(2,1fr)}
  .radar-grid{grid-template-columns:1fr}
  .dim-row{grid-template-columns:80px 1fr 30px 34px 42px}
  .tt-head,.tt-row{grid-template-columns:1fr 54px 1fr;font-size:11.5px}
}
</style>
