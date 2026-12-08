export const GRADE_COLOR = {
  S: '#0E9F6E',
  A: '#2B5CE6',
  B: '#E08A00',
  C: '#D9483B',
  D: '#8C97A6'
}

export const GRADE_TEXT = {
  S: '可以直接进面试',
  A: '再补一处短板',
  B: '结构与深度待加固',
  C: '需要成体系地补',
  D: '先补基础考点'
}

export const LEVEL_LABEL = { basic: '基础', standard: '标准', pressure: '压力' }
export const MODE_LABEL = { text: '文字作答', voice: '语音作答' }

export function catLabel(cats, key) {
  return cats?.find((c) => c.key === key)?.name || key
}

export function catColor(cats, key) {
  return cats?.find((c) => c.key === key)?.color || '#6A7A8D'
}

export function fmtTime(ts) {
  if (!ts) return '—'
  const d = new Date(ts)
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

export function fmtDate(ts) {
  if (!ts) return '—'
  const d = new Date(ts)
  const p = (n) => String(n).padStart(2, '0')
  return `${p(d.getMonth() + 1)}/${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

/** 趋势图横轴专用：只保留月/日，避免把时间戳截成残片。 */
export function fmtDay(ts) {
  if (!ts) return '—'
  const d = new Date(ts)
  const p = (n) => String(n).padStart(2, '0')
  return `${p(d.getMonth() + 1)}/${p(d.getDate())}`
}

/**
 * 趋势图横轴：和上一条同一天就只显示时分，换天再显示月/日。
 * 一天里练了三场时，横轴不会出现三个一样的「11/19」。
 */
export function fmtAxis(ts, prevTs) {
  if (!ts) return '—'
  const d = new Date(ts)
  const p = (n) => String(n).padStart(2, '0')
  if (prevTs) {
    const q = new Date(prevTs)
    const sameDay =
      d.getFullYear() === q.getFullYear() &&
      d.getMonth() === q.getMonth() &&
      d.getDate() === q.getDate()
    if (sameDay) return `${p(d.getHours())}:${p(d.getMinutes())}`
  }
  return `${p(d.getMonth() + 1)}/${p(d.getDate())}`
}

export function durMin(ms) {
  if (!ms || ms < 0) return '—'
  const m = Math.floor(ms / 60000)
  const s = Math.round((ms % 60000) / 1000)
  return m > 0 ? `${m} 分 ${s} 秒` : `${s} 秒`
}

export function clock(sec) {
  const m = Math.floor(sec / 60)
  const s = sec % 60
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
}

export function pct(v) {
  return `${Math.round(v)}%`
}
