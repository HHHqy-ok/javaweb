<template>
  <canvas ref="cv" class="chart-el" style="cursor:pointer" @click="onClick" />
</template>

<script setup>
import { onMounted, onBeforeUnmount, ref, watch, nextTick } from 'vue'

const props = defineProps({
  items: { type: Array, default: () => [] },
  color: { type: String, default: '#2B5CE6' },
  height: { type: Number, default: 320 },
  /** 当前选中维度下标（证据链下钻联动），-1 表示无选中。 */
  active: { type: Number, default: -1 }
})

const emit = defineEmits(['select'])

const cv = ref(null)
let ro = null

const hexA = (hex, a) => {
  const v = hex.replace('#', '')
  const r = parseInt(v.slice(0, 2), 16)
  const g = parseInt(v.slice(2, 4), 16)
  const b = parseInt(v.slice(4, 6), 16)
  return `rgba(${r},${g},${b},${a})`
}

function draw() {
  const el = cv.value
  if (!el) return
  const w = Math.max(280, el.parentElement.clientWidth || 380)
  const h = props.height
  const dpr = Math.min(window.devicePixelRatio || 1, 2)
  el.width = w * dpr
  el.height = h * dpr
  el.style.width = `${w}px`
  el.style.height = `${h}px`
  const c = el.getContext('2d')
  c.setTransform(dpr, 0, 0, dpr, 0, 0)
  c.clearRect(0, 0, w, h)

  const items = props.items
  if (!items.length) return
  const color = props.color
  const cx = w / 2
  const cy = h / 2 + 4
  // 给四/五个字的中文维度名留出宽度，否则标签会被 canvas 右边界切掉
  const R = Math.min(h * 0.33, w * 0.31)
  const n = items.length
  const ang = (i) => -Math.PI / 2 + (i * 2 * Math.PI) / n

  for (let ring = 1; ring <= 4; ring++) {
    c.beginPath()
    for (let i = 0; i <= n; i++) {
      const a = ang(i % n)
      const r = (R * ring) / 4
      const x = cx + Math.cos(a) * r
      const y = cy + Math.sin(a) * r
      i === 0 ? c.moveTo(x, y) : c.lineTo(x, y)
    }
    c.strokeStyle = ring === 4 ? 'rgba(20,35,60,.22)' : 'rgba(20,35,60,.09)'
    c.lineWidth = 1
    c.stroke()
  }

  for (let i = 0; i < n; i++) {
    const a = ang(i)
    c.beginPath()
    c.moveTo(cx, cy)
    c.lineTo(cx + Math.cos(a) * R, cy + Math.sin(a) * R)
    c.strokeStyle = 'rgba(20,35,60,.10)'
    c.stroke()
  }

  c.beginPath()
  items.forEach((it, i) => {
    const a = ang(i)
    const r = R * Math.max(0.04, Math.min(1, it.v / 100))
    const x = cx + Math.cos(a) * r
    const y = cy + Math.sin(a) * r
    i === 0 ? c.moveTo(x, y) : c.lineTo(x, y)
  })
  c.closePath()
  const g = c.createLinearGradient(cx, cy - R, cx, cy + R)
  g.addColorStop(0, hexA(color, 0.3))
  g.addColorStop(1, hexA(color, 0.1))
  c.fillStyle = g
  c.fill()
  c.strokeStyle = color
  c.lineWidth = 2
  c.stroke()

  items.forEach((it, i) => {
    const a = ang(i)
    const r = R * Math.max(0.04, Math.min(1, it.v / 100))
    const x = cx + Math.cos(a) * r
    const y = cy + Math.sin(a) * r
    // 选中维度：外圈光环提示「点我就下钻到证据」
    if (i === props.active) {
      c.beginPath()
      c.arc(x, y, 9, 0, 7)
      c.fillStyle = hexA(color, 0.18)
      c.fill()
    }
    c.beginPath()
    c.arc(x, y, 3.4, 0, 7)
    c.fillStyle = color
    c.fill()
    c.strokeStyle = '#fff'
    c.lineWidth = 1.6
    c.stroke()
  })

  c.textBaseline = 'middle'
  items.forEach((it, i) => {
    const a = ang(i)
    let x = cx + Math.cos(a) * (R + 16)
    const y = cy + Math.sin(a) * (R + 16)
    const center = Math.abs(Math.cos(a)) < 0.2
    c.textAlign = center ? 'center' : Math.cos(a) > 0 ? 'left' : 'right'
    c.font = '500 12px "Microsoft YaHei",sans-serif'
    const nameW = c.measureText(it.name).width
    c.font = '600 13px "Microsoft YaHei",sans-serif'
    const valW = c.measureText(String(it.v)).width
    const tw = Math.max(nameW, valW)
    // 兜底：贴边时把标签拉回画布内，宁可靠近轴线也不让字被切
    if (center) x = Math.min(Math.max(x, tw / 2 + 2), w - tw / 2 - 2)
    else if (c.textAlign === 'left') x = Math.min(x, w - tw - 4)
    else x = Math.max(x, tw + 4)
    c.font = '500 12px "Microsoft YaHei",sans-serif'
    c.fillStyle = i === props.active ? color : '#3B4A5E'
    if (i === props.active) c.font = '600 12px "Microsoft YaHei",sans-serif'
    c.fillText(it.name, x, y - 8)
    c.font = '600 13px "Microsoft YaHei",sans-serif'
    c.fillStyle = color
    c.fillText(String(it.v), x, y + 9)
  })
}

/** 点击命中检测：找最近的维度顶点/标签，命中即 emit select，实现证据链下钻。 */
function onClick(e) {
  const el = cv.value
  if (!el || !props.items.length) return
  const rect = el.getBoundingClientRect()
  const px = e.clientX - rect.left
  const py = e.clientY - rect.top
  const w = el.clientWidth
  const h = props.height
  const R = Math.min(h * 0.33, w * 0.31)
  const n = props.items.length
  const cx = w / 2
  const cy = h / 2 + 4
  const ang = (i) => -Math.PI / 2 + (i * 2 * Math.PI) / n
  let best = -1
  let bestD = Infinity
  props.items.forEach((it, i) => {
    const a = ang(i)
    const r = R * Math.max(0.04, Math.min(1, it.v / 100))
    const vx = cx + Math.cos(a) * r
    const vy = cy + Math.sin(a) * r
    // 顶点和标签位置都算作可点区域
    const lx = cx + Math.cos(a) * (R + 16)
    const ly = cy + Math.sin(a) * (R + 16)
    const dv = (px - vx) ** 2 + (py - vy) ** 2
    const dl = (px - lx) ** 2 + (py - ly) ** 2
    const d = Math.min(dv, dl)
    if (d < bestD) { bestD = d; best = i }
  })
  if (best >= 0 && bestD < 60 * 60) emit('select', best === props.active ? -1 : best)
}

onMounted(async () => {
  await nextTick()
  draw()
  if (window.ResizeObserver && cv.value?.parentElement) {
    ro = new ResizeObserver(() => draw())
    ro.observe(cv.value.parentElement)
  }
})

watch(() => [props.items, props.color, props.active], () => nextTick(draw), { deep: true })

onBeforeUnmount(() => ro && ro.disconnect())
</script>
