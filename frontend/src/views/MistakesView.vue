<template>
  <main class="wrap">
    <div class="page-head">
      <div class="rp-title">
        <div>
          <h1>错题本</h1>
          <p>从最近的报告里同步「反复缺失的考点」，复习有的放矢。</p>
        </div>
        <div class="rp-acts">
          <button class="btn btn-ghost btn-focus" :disabled="syncing" @click="sync">
            <span v-if="syncing">正在同步…</span>
            <span v-else>从报告同步</span>
          </button>
        </div>
      </div>
    </div>

    <div v-if="syncMsg" class="sync-msg">{{ syncMsg }}</div>
    <div v-if="error" class="err-box">{{ error }}</div>

    <section class="kpis" v-if="sum">
      <div class="kpi"><b>{{ sum.total }}</b><span>累计缺失考点题</span></div>
      <div class="kpi"><b class="ok">{{ sum.mastered }}</b><span>已掌握</span></div>
      <div class="kpi"><b class="bad">{{ sum.unmastered }}</b><span>待攻克</span></div>
    </section>

    <section class="filters">
      <button :class="{ on: filter === null }" @click="switchFilter(null)">全部</button>
      <button :class="{ on: filter === false }" @click="switchFilter(false)">待攻克</button>
      <button :class="{ on: filter === true }" @click="switchFilter(true)">已掌握</button>
    </section>

    <div v-if="loading" class="loading"><span class="spin" />正在读取…</div>
    <div v-else-if="!items.length" class="card-empty">
      <h3>错题本是空的</h3>
      <p>先去练一场，点「从报告同步」把没答到的考点收进来——复习时只看这里就够了。</p>
      <router-link class="btn btn-primary" to="/setup">开始第一场</router-link>
    </div>
    <div v-else class="m-list">
      <div v-for="m in items" :key="m.id" class="card m-item" :class="{ done: m.mastered }">
        <div class="m-top">
          <b>{{ m.q }}</b>
          <span class="tg" :class="m.mastered ? 'on' : 'off'">{{ m.mastered ? '已掌握' : '待攻克' }}</span>
        </div>
        <div class="tags">
          <span v-for="t in m.missing" :key="t" class="tg off">{{ t }}</span>
        </div>
        <div class="m-acts">
          <router-link v-if="m.ref" class="tiny-link" :to="`/bank?q=${encodeURIComponent(m.q.slice(0, 8))}`">
            去题库看这条考点 →
          </router-link>
          <button class="btn btn-sm" :class="m.mastered ? 'btn-ghost' : 'btn-focus'" @click="toggle(m)">
            {{ m.mastered ? '标回待攻克' : '标记已掌握' }}
          </button>
        </div>
      </div>
    </div>
  </main>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { api } from '../api'

const items = ref([])
const sum = ref(null)
const filter = ref(null)
const loading = ref(true)
const syncing = ref(false)
const error = ref('')
const syncMsg = ref('')

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [list, s] = await Promise.all([
      api.mistakesList(filter.value),
      api.mistakesSummary()
    ])
    items.value = list.items || []
    sum.value = s
  } catch (e) {
    error.value = e.message
  } finally {
    loading.value = false
  }
}

function switchFilter(v) {
  filter.value = v
  load()
}

async function sync() {
  if (syncing.value) return
  syncing.value = true
  syncMsg.value = ''
  try {
    const r = await api.mistakesSync()
    syncMsg.value = `已回看 ${r.scanned} 场报告，错题本现有 ${r.total} 条（本次更新 ${r.updated} 条）`
    await load()
  } catch (e) {
    error.value = e.message
  } finally {
    syncing.value = false
  }
}

async function toggle(m) {
  try {
    await api.mistakesMaster(m.id, !m.mastered)
    m.mastered = !m.mastered
    sum.value = await api.mistakesSummary()
  } catch (e) {
    error.value = e.message
  }
}

onMounted(load)
</script>

<style scoped>
.sync-msg { background: var(--primary-l); color: var(--primary-d); border: 1px solid #C9D8FB; border-radius: 10px; padding: 10px 16px; font-size: 13.5px; margin-bottom: 14px; }
.kpis { display: grid; grid-template-columns: repeat(3, 1fr); gap: 14px; margin-bottom: 18px; }
.kpi { background: var(--surface); border: 1px solid var(--line); border-radius: var(--r); padding: 16px 20px; }
.kpi b { font-size: 26px; font-weight: 800; }
.kpi b.ok { color: var(--green); }
.kpi b.bad { color: var(--red); }
.kpi span { display: block; font-size: 12.5px; color: var(--muted); margin-top: 4px; }
.filters { display: flex; gap: 8px; margin-bottom: 16px; }
.filters button { border: 1px solid var(--line); background: #fff; color: var(--ink-2); border-radius: 18px; padding: 6px 16px; font-size: 13px; }
.filters button.on { background: var(--primary); color: #fff; border-color: var(--primary); }
.m-list { display: flex; flex-direction: column; gap: 12px; }
.m-item { padding: 16px 20px; opacity: .92; }
.m-item.done { opacity: .7; }
.m-top { display: flex; justify-content: space-between; gap: 14px; align-items: baseline; margin-bottom: 8px; }
.m-top b { font-size: 14.5px; line-height: 1.6; }
.m-acts { display: flex; justify-content: space-between; align-items: center; margin-top: 10px; }
.tiny-link { font-size: 12.5px; color: var(--primary); }
@media (max-width: 700px) { .kpis { grid-template-columns: 1fr; } }
</style>
