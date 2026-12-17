// 能力成长分析接口的端到端验收：真实服务 + 真实 H2 数据库
import http from 'node:http'

const BASE = process.argv[2] || 'http://127.0.0.1:18090'
const HOST = new URL(BASE)
let pass = 0, fail = 0
const lines = []
function ok(name, cond, detail = '') {
  const line = `${cond ? 'PASS' : 'FAIL'} | ${name}${detail ? ' | ' + detail : ''}`
  lines.push(line)
  console.log(line)
  cond ? pass++ : fail++
}
function req(method, path, body, token) {
  return new Promise((resolve, reject) => {
    const data = body === undefined ? null : JSON.stringify(body)
    const headers = { 'Content-Type': 'application/json' }
    if (data) headers['Content-Length'] = Buffer.byteLength(data)
    if (token) headers['Authorization'] = 'Bearer ' + token
    const r = http.request({ hostname: HOST.hostname, port: HOST.port, path, method, headers }, (res) => {
      let buf = ''
      res.on('data', (c) => (buf += c))
      res.on('end', () => {
        let json = null
        try { json = JSON.parse(buf) } catch {}
        resolve({ status: res.statusCode, json })
      })
    })
    r.on('error', reject)
    if (data) r.write(data)
    r.end()
  })
}

const WEAK = '嗯，就是那个，HashMap 吧，具体我也不太清楚，可能面试会问到。'
const GOOD = '结论先行：HashMap 由数组加链表加红黑树实现。原理是链表长度到 8 且容量不小于 64 时树化，查询复杂度从 O(n) 降到 O(log n)；边界在于容量不足时优先扩容而非树化；代价是红黑树节点占用更多内存。实测十万级数据下冲突集中时能把最坏查询压到微秒级。'

async function finishOne(token, answer) {
  let r = await req('POST', '/api/sessions', { positionId: 'be', level: 'standard', count: 1, mode: 'text' }, token)
  if (r.status !== 201) throw new Error('组卷失败 ' + r.status)
  const sid = r.json.sessionId
  r = await req('GET', `/api/sessions/${sid}`, undefined, token)
  const qid = r.json.questions[0].id
  r = await req('POST', `/api/sessions/${sid}/answers`, { questionId: qid, text: answer, durationMs: 60000 }, token)
  if (r.status !== 200) throw new Error('作答失败 ' + r.status)
  r = await req('POST', `/api/sessions/${sid}/finish`, undefined, token)
  if (r.status !== 200) throw new Error('结算失败 ' + r.status)
}

const uname = 'e2e' + Date.now().toString().slice(-8)
let token
try {
  // 1. 注册
  let r = await req('POST', '/api/auth/register', { username: uname, nickname: '成长验收', password: 'pass123456' })
  ok('注册账号', r.status === 201 && !!r.json.token, `HTTP ${r.status}`)
  token = r.json.token

  // 2. 空数据
  r = await req('GET', '/api/stats/overview', undefined, token)
  ok('空数据总览返回零值', r.status === 200 && r.json.count === 0, `count=${r.json.count}`)
  r = await req('GET', '/api/stats/radar', undefined, token)
  ok('空数据雷达仍返回六维', r.json.dims?.length === 6, `dims=${r.json.dims?.length}`)

  // 3. 跑三场：弱 → 强 → 强
  await finishOne(token, WEAK)
  await finishOne(token, GOOD)
  await finishOne(token, GOOD)
  ok('造出三场面试', true, '弱→强→强')

  // 4. 总览
  r = await req('GET', '/api/stats/overview', undefined, token)
  const ov = r.json
  ok('总览场次=3', ov.count === 3, `count=${ov.count}`)
  ok('总览进步幅度为正', ov.delta > 0, `delta=${ov.delta}, ${ov.firstTotal}→${ov.latestTotal}`)
  ok('总览动量=稳步进步', ov.momentum === '稳步进步', `momentum=${ov.momentum}`)
  ok('等级分布有数据', Object.keys(ov.gradeDist || {}).length > 0, JSON.stringify(ov.gradeDist))
  ok('岗位分布有数据', Object.keys(ov.posDist || {}).length > 0, JSON.stringify(ov.posDist))

  // 5. 雷达
  r = await req('GET', '/api/stats/radar', undefined, token)
  const radar = r.json
  ok('雷达六维完整', radar.dims?.length === 6, `dims=${radar.dims?.length}`)
  ok('雷达含强弱项', Array.isArray(radar.strong) && Array.isArray(radar.weak), `strong=${radar.strong}, weak=${radar.weak}`)
  ok('雷达达标度封顶100', radar.dims.every(d => d.percent <= 100), 'ok')
  ok('雷达有画像建议', !!radar.advice, radar.advice?.slice(0, 40))

  // 6. 趋势
  r = await req('GET', '/api/stats/trend?limit=12', undefined, token)
  const trend = r.json
  ok('趋势返回三场', trend.points?.length === 3, `points=${trend.points?.length}`)
  ok('趋势六维序列', Object.keys(trend.series || {}).length === 6, `series=${Object.keys(trend.series || {}).length}`)
  ok('趋势斜率为正', trend.slope > 0, `slope=${trend.slope}`)
  r = await req('GET', '/api/stats/trend?limit=999', undefined, token)
  ok('limit 夹取生效', r.json.points?.length === 3, `points=${r.json.points?.length}`)

  // 7. 弱项
  r = await req('GET', '/api/stats/weakness', undefined, token)
  const weak = r.json
  ok('弱项接口返回', Array.isArray(weak.hotTags) && Array.isArray(weak.focusDims), `tags=${weak.hotTags?.length}, focus=${weak.focusDims?.length}`)
  ok('弱项有建议', !!weak.advice, weak.advice?.slice(0, 40))

  // 8. 账号隔离
  r = await req('POST', '/api/auth/register', { username: uname + 'b', nickname: '旁观', password: 'pass123456' })
  const tokenB = r.json.token
  r = await req('GET', '/api/stats/overview', undefined, tokenB)
  ok('新账号看不到他人数据', r.json.count === 0, `B.count=${r.json.count}`)

  // 9. 静态资源
  r = await req('GET', '/static/StatsView-DFT3J_e9.js')
  ok('能力成长页 JS 可访问', r.status === 200, `HTTP ${r.status}`)
} catch (e) {
  ok('执行异常', false, e.message)
}

console.log(`\n===== 汇总：${pass} PASS / ${fail} FAIL =====`)
const fs = await import('node:fs')
const out = process.argv[3] || 'stats_e2e_result.md'
fs.writeFileSync(out, '# 能力成长接口端到端验收\n\n```\n' + lines.join('\n') + '\n```\n\n' + `**结果：${pass} PASS / ${fail} FAIL**\n`, 'utf8')
process.exit(fail ? 1 : 0)
