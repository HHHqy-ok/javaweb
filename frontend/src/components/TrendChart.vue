<template>
  <canvas ref="cv" class="chart-el" />
</template>

<script setup>
import { onMounted, onBeforeUnmount, ref, watch, nextTick } from 'vue'

const props = defineProps({
  points: { type: Array, default: () => [] },
  color: { type: String, default: '#0E9F6E' },
  height: { type: Number, default: 220 }
})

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
  const w = Math.max(320, el.parentElement.clientWidth || 640)
  const h = props.height
  const dpr = Math.min(window.devicePixelRatio || 1, 2)
  el.width = w * dpr
  el.height = h * dpr
  el.style.width = `${w}px`
  el.style.height = `${h}px`
  const c = el.getContext('2d')
  c.setTransform(dpr, 0, 0, dpr, 0, 0)
  c.clearRect(0, 0, w, h)

  const color = props.color
  const pts = props.points
  const padL = 44
  const padR = 38
  const padT = 26
  const padB = 34
  const iw = w - padL - padR
  const ih = h - padT - padB

  ;[0, 25, 50, 75, 100].forEach((v) => {
    const y = padT + ih * (1 - v / 100)
    c.beginPath()
    c.moveTo(padL, y)
    c.lineTo(w - padR, y)
    c.strokeStyle = v === 0 ? 'rgba(20,35,60,.18)' : 'rgba(20,35,60,.07)'
    c.lineWidth = 1
    c.stroke()
    c.fillStyle = '#9AA6B6'
    c.font = '10px "Microsoft YaHei",sans-serif'
    c.textAlign = 'right'
    c.textBaseline = 'middle'
    c.fillText(String(v), padL - 8, y)
  })

  if (!pts.length) {
    c.fillStyle = '#9AA6B6'
    c.textAlign = 'center'
    c.font = '13px "Microsoft YaHei",sans-serif'
    c.fillText('完成两次以上模拟面试后，这里会出现成长曲线', w / 2, h / 2)
    return
  }

  const n = pts.length
  const X = (i) => (n === 1 ? padL + iw / 2 : padL + (iw * i) / (n - 1))
  const Y = (v) => padT + ih * (1 - v / 100)

  c.beginPath()
  pts.forEach((p, i) => (i === 0 ? c.moveTo(X(i), Y(p.v)) : c.lineTo(X(i), Y(p.v))))
  c.lineTo(X(n - 1), padT + ih)
  c.lineTo(X(0), padT + ih)
  c.closePath()
  const g = c.createLinearGradient(0, padT, 0, padT + ih)
  g.addColorStop(0, hexA(color, 0.22))
  g.addColorStop(1, hexA(color, 0.02))
  c.fillStyle = g
  c.fill()

  c.beginPath()
  pts.forEach((p, i) => (i === 0 ? c.moveTo(X(i), Y(p.v)) : c.lineTo(X(i), Y(p.v))))
  c.strokeStyle = color
  c.lineWidth = 2.4
  c.lineJoin = 'round'
  c.stroke()

  pts.forEach((p, i) => {
    c.beginPath()
    c.arc(X(i), Y(p.v), i === n - 1 ? 5 : 3.6, 0, 7)
    c.fillStyle = '#fff'
    c.fill()
    c.strokeStyle = color
    c.lineWidth = 2
    c.stroke()
    if (i === n - 1) {
      c.fillStyle = color
      c.font = '600 12px "Microsoft YaHei",sans-serif'
      c.textAlign = 'right'
      c.textBaseline = 'alphabetic'
      c.fillText(String(p.v), X(i) + 16, Y(p.v) - 12)
    }
    c.fillStyle = '#9AA6B6'
    c.font = '10px "Microsoft YaHei",sans-serif'
    c.textAlign = 'center'
    c.textBaseline = 'top'
    c.fillText(p.label, X(i), padT + ih + 12)
  })
}

onMounted(async () => {
  await nextTick()
  draw()
  if (window.ResizeObserver && cv.value?.parentElement) {
    ro = new ResizeObserver(() => draw())
    ro.observe(cv.value.parentElement)
  }
})

watch(() => props.points, () => nextTick(draw), { deep: true })

onBeforeUnmount(() => ro && ro.disconnect())
</script>
