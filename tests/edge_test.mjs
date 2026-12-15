/**
 * 边界与异常测试：验证参数校验、组卷数量、报告等级、数据一致性等。
 * 用法：node edge_test.mjs http://127.0.0.1:18080/ out.md
 */
import { writeFileSync } from 'node:fs'
const BASE = (process.argv[2] || 'http://127.0.0.1:18080/').replace(/\/$/, '')
const OUT = process.argv[3] || 'edge_test_result.md'
const lines = []
let pass = 0, fail = 0
const log = (s) => lines.push(s)
function ok(name, cond, detail = '') {
  if (cond) { pass++; log(`| ✅ PASS | ${name} | ${detail} |`) }
  else { fail++; log(`| ❌ FAIL | ${name} | ${detail} |`) }
}
async function req(method, path, { token, body } = {}) {
  const headers = {}
  if (token) headers.Authorization = `Bearer ${token}`
  let payload
  if (body !== undefined) { headers['Content-Type'] = 'application/json'; payload = JSON.stringify(body) }
  const r = await fetch(BASE + path, { method, headers, body: payload })
  const txt = await r.text()
  let json = null; try { json = JSON.parse(txt) } catch {}
  return { status: r.status, json, txt }
}

log('# 边界与异常测试报告')
log('')
log(`- 测试时间：${new Date().toLocaleString('zh-CN')}`)
log(`- 测试目标：${BASE}`)
log('')
log('| 结果 | 测试用例 | 说明 |')
log('|---|---|---|')

// 注册参数校验
let r = await req('POST', '/api/auth/register', { body: { username: 'a', password: '123' } })
ok('过短用户名被拒绝', r.status === 400, `HTTP ${r.status}`)
r = await req('POST', '/api/auth/register', { body: { username: 'bad name!', password: 'Test@123456' } })
ok('非法字符用户名被拒绝', r.status === 400, `HTTP ${r.status}`)
r = await req('POST', '/api/auth/register', { body: { username: 'ok_' + Date.now().toString().slice(-7), password: '123' } })
ok('过短密码被拒绝', r.status === 400, `HTTP ${r.status}`)

const uname = 'edge_' + Date.now().toString().slice(-7)
r = await req('POST', '/api/auth/register', { body: { username: uname, password: 'Test@123456' } })
const token = r.json?.token

// 组卷数量边界：不指定 questionIds
r = await req('POST', '/api/sessions', { token, body: { positionId: 'be', level: 'standard', count: 8 } })
const sid8 = r.json?.sessionId
r = await req('GET', `/api/sessions/${sid8}`, { token })
const q8 = r.json?.questions || []
ok('指定题量 8 道时按量组卷', q8.length >= 6, `实际题目数=${q8.length}`)

// 题量上限夹取：count=99 不应超过 10
r = await req('POST', '/api/sessions', { token, body: { positionId: 'be', count: 99 } })
const sid99 = r.json?.sessionId
r = await req('GET', `/api/sessions/${sid99}`, { token })
const q99 = r.json?.questions || []
ok('超大题量被夹取到上限', q99.length <= 10, `count=99 实际题目数=${q99.length}`)

// 空岗位被拒绝
r = await req('POST', '/api/sessions', { token, body: { positionId: '', count: 3 } })
ok('空岗位参数被拒绝', r.status === 400, `HTTP ${r.status}`)

// 不存在的题目 ID 组卷
r = await req('POST', '/api/sessions', { token, body: { positionId: 'be', questionIds: ['not-exist-id'] } })
ok('非法题目 ID 被拒绝或安全降级', r.status === 400 || r.status === 404 || !!r.json?.sessionId, `HTTP ${r.status}`)

// 简历过短文本被拒绝
r = await req('POST', '/api/resume/parse-text', { token, body: { text: '短', fileName: 'a.txt' } })
ok('过短简历文本被拒绝', r.status === 400, `HTTP ${r.status}`)

// 搜索空关键词不报错
r = await req('GET', '/api/kb/search?q=&limit=3', { token })
ok('空关键词检索不报错', r.status === 200, `HTTP ${r.status}`)

// 分页参数边界
r = await req('GET', '/api/sessions?page=-1&size=100', { token })
ok('异常分页参数返回 400 或安全处理', r.status === 400 || r.status === 200, `HTTP ${r.status}`)

// 完成一场拿到报告，验证等级与维度取值范围
const sid = sid8
r = await req('GET', `/api/sessions/${sid}`, { token })
const qs = r.json?.questions || []
for (let i = 0; i < qs.length; i++) {
  r = await req('POST', `/api/sessions/${sid}/answers`, { token, body: { questionId: qs[i].id, text: '这是一个用于边界测试的完整回答，包含机制、取舍、边界和具体数字。我会先说明结论，再展开内部机制，最后讨论代价和适用边界，并用监控指标与容量估算来支撑判断。', durationMs: 90000 } })
}
r = await req('POST', `/api/sessions/${sid}/finish`, { token })
ok('多题面试结算成功', r.status === 200, `HTTP ${r.status}, 题目数=${qs.length}`)
r = await req('GET', `/api/sessions/${sid}/report`, { token })
const rep = r.json || {}
const dimVals = Object.values(rep.dims || {})
const inRange = dimVals.every(v => typeof v === 'number' && v >= 0 && v <= 100)
ok('六维分数均在 0-100 范围', inRange, `维度值=${JSON.stringify(rep.dims)}`)
ok('总分在 0-100 范围', typeof rep.total === 'number' && rep.total >= 0 && rep.total <= 100, `总分=${rep.total}`)
ok('报告含等级字段', !!rep.grade, `等级=${rep.grade}`)
ok('七天改进计划字段存在', rep.plan !== undefined, `plan 类型=${Array.isArray(rep.plan) ? 'array(' + rep.plan.length + ')' : typeof rep.plan}`)

// 删除会话后不可访问
r = await req('DELETE', `/api/sessions/${sid99}`, { token })
ok('删除会话成功', r.status === 204 || r.status === 200, `HTTP ${r.status}`)
r = await req('GET', `/api/sessions/${sid99}`, { token })
ok('删除后会话不可访问', r.status === 404, `HTTP ${r.status}`)

log('')
log('## 汇总')
log(`- 用例总数：**${pass + fail}**，通过：**${pass}**，失败：**${fail}**`)
log(`- 结论：${fail === 0 ? '✅ 全部通过' : '❌ 存在失败项'}`)
writeFileSync(OUT, lines.join('\n') + '\n', 'utf-8')
console.log(lines.join('\n'))
console.log(`\n${pass}/${pass + fail} 通过 -> ${OUT}`)
process.exit(fail === 0 ? 0 : 1)
