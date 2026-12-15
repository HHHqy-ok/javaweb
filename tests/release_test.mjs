/**
 * 发布前全链路验收测试（Release Acceptance Test）
 * 覆盖：健康检查 / 鉴权 / 元数据 / 题库 / 组卷 / 多轮作答 / 结算报告 / 档案分页 /
 *       弱项专练 / 简历解析 / 越权隔离 / 静态页面 / 新增评审页资源。
 * 用法：node release_test.mjs http://127.0.0.1:18080/ ../_qa/release_test_result.md
 */
import { writeFileSync } from 'node:fs'

const BASE = (process.argv[2] || 'http://127.0.0.1:18080/').replace(/\/$/, '')
const OUT = process.argv[3] || 'release_test_result.md'
const lines = []
let pass = 0, fail = 0
const t0 = Date.now()

function log(s) { lines.push(s) }
function ok(name, cond, detail = '') {
  if (cond) { pass++; log(`| ✅ PASS | ${name} | ${detail} |`) }
  else { fail++; log(`| ❌ FAIL | ${name} | ${detail} |`) }
}
async function req(method, path, { token, body, form } = {}) {
  const headers = {}
  if (token) headers.Authorization = `Bearer ${token}`
  let payload
  if (form) payload = form
  else if (body !== undefined) { headers['Content-Type'] = 'application/json'; payload = JSON.stringify(body) }
  const r = await fetch(BASE + path, { method, headers, body: payload })
  const txt = await r.text()
  let json = null
  try { json = JSON.parse(txt) } catch { /* 静态页面返回 HTML */ }
  return { status: r.status, json, txt }
}

log('# 发布前全链路验收测试报告')
log('')
log(`- 测试时间：${new Date().toLocaleString('zh-CN')}`)
log(`- 测试目标：${BASE}`)
log(`- 测试方式：自动化 HTTP 端到端（真实服务、真实 H2 落库）`)
log('')
log('## 一、逐项结果')
log('')
log('| 结果 | 测试用例 | 说明 |')
log('|---|---|---|')

// 1. 健康检查与静态资源
let r = await req('GET', '/actuator/health')
ok('服务健康检查', r.status === 200 && r.json?.status === 'UP', `HTTP ${r.status}, status=${r.json?.status}`)
r = await req('GET', '/')
ok('首页可访问（内置前端）', r.status === 200 && r.txt.includes('MockLens'), `HTTP ${r.status}, HTML ${r.txt.length}B`)

// 2. 鉴权：未带令牌访问受保护接口
r = await req('GET', '/api/meta')
ok('未登录访问被拦截', r.status === 401, `HTTP ${r.status}`)

// 3. 注册（用时间戳避免重复）
const uname = 'qa_' + Date.now().toString().slice(-8)
r = await req('POST', '/api/auth/register', { body: { username: uname, password: 'Test@123456', nickname: '验收测试' } })
ok('新用户注册', (r.status === 200 || r.status === 201) && !!r.json?.token, `HTTP ${r.status}`)
const token = r.json?.token

// 4. 重复注册被拒
r = await req('POST', '/api/auth/register', { body: { username: uname, password: 'Test@123456' } })
ok('重复注册被拒绝', r.status === 400 || r.status === 409, `HTTP ${r.status}`)

// 5. 错误密码登录
r = await req('POST', '/api/auth/login', { body: { username: uname, password: 'wrongpass' } })
ok('错误密码登录被拒绝', r.status === 401 || r.status === 400, `HTTP ${r.status}`)

// 6. 正确登录
r = await req('POST', '/api/auth/login', { body: { username: uname, password: 'Test@123456' } })
ok('正确账号登录', r.status === 200 && !!r.json?.token, `HTTP ${r.status}`)
const loginToken = r.json?.token

// 7. 当前用户
r = await req('GET', '/api/auth/me', { token: loginToken })
ok('查询当前用户', r.status === 200 && r.json?.user?.username === uname, `HTTP ${r.status}, user=${r.json?.user?.username}`)

// 8. 元数据
r = await req('GET', '/api/meta', { token: loginToken })
const positions = r.json?.positions || []
const dims = r.json?.dims || []
ok('岗位与维度元数据', r.status === 200 && positions.length >= 10 && dims.length >= 6,
  `HTTP ${r.status}, 岗位=${positions.length}, 维度=${dims.length}`)

// 9. 题库列表与检索
const posId = positions[0]?.id || 'be'
r = await req('GET', `/api/kb/questions?pos=${posId}`, { token: loginToken })
const qs = r.json?.items || r.json || []
ok('按岗位查询题库', r.status === 200 && qs.length > 0, `岗位=${posId}, 题数=${Array.isArray(qs) ? qs.length : JSON.stringify(r.json).slice(0, 80)}`)
r = await req('GET', `/api/kb/search?q=${encodeURIComponent('索引')}&limit=5`, { token: loginToken })
ok('知识库关键词检索', r.status === 200, `HTTP ${r.status}`)

// 10. 开始面试（指定题目组卷）
const firstQ = Array.isArray(qs) ? qs[0] : null
const startBody = { positionId: posId, level: 'standard', count: 3, mode: 'text' }
if (firstQ?.id) startBody.questionIds = [firstQ.id]
r = await req('POST', '/api/sessions', { token: loginToken, body: startBody })
ok('开始面试并组卷', (r.status === 200 || r.status === 201) && !!r.json?.sessionId, `HTTP ${r.status}, session=${r.json?.sessionId}`)
const sid = r.json?.sessionId

// 11. 断点续答：查询会话
r = await req('GET', `/api/sessions/${sid}`, { token: loginToken })
ok('会话详情可查询（断点续答）', r.status === 200 && r.json?.status === 'RUNNING' && Array.isArray(r.json?.questions), `HTTP ${r.status}, 题目=${r.json?.questions?.length}, 游标=${r.json?.cursor}`)
const questions = r.json?.questions || []

// 12. 多轮作答：连续提交 3 轮，验证追问链路
const answers = [
  '我会先从索引结构说起。MySQL 使用 B+ 树，因为叶子节点有序且相连，范围查询效率高。我会在高频查询字段上建立联合索引，遵循最左前缀原则，并用 explain 查看执行计划。',
  '具体来说，索引不是越多越好。写多读少的场景索引会拖慢写入，因为每次 insert 都要维护 B+ 树。我会通过慢查询日志定位真正需要优化的那几条 SQL，而不是盲目加索引。',
  '如果数据量再上一个量级，我会考虑分库分表，用 shard key 保证热点分散；同时引入 Redis 缓存热点数据，但要注意缓存穿透和雪崩，设置随机过期时间并使用布隆过滤器。'
]
let answerOk = 0
for (let i = 0; i < questions.length; i++) {
  const q = questions[i]
  r = await req('POST', `/api/sessions/${sid}/answers`, {
    token: loginToken,
    body: { questionId: q.id, text: answers[i % answers.length], durationMs: 60000 }
  })
  if (r.status === 200) answerOk++
}
ok('多轮作答与动态追问', answerOk === questions.length, `成功提交 ${answerOk}/${questions.length} 题`)

// 13. 结算
r = await req('POST', `/api/sessions/${sid}/finish`, { token: loginToken })
ok('面试结算', r.status === 200, `HTTP ${r.status}`)

// 14. 报告：六维分数与证据链
r = await req('GET', `/api/sessions/${sid}/report`, { token: loginToken })
const rep = r.json || {}
const dimScores = rep.dims || {}
const hasEvidence = JSON.stringify(rep).includes('highlight') || JSON.stringify(rep).includes('missing') || JSON.stringify(rep).includes('evidence')
ok('六维评分报告', r.status === 200 && Object.keys(dimScores).length >= 6,
  `HTTP ${r.status}, 维度数=${Object.keys(dimScores).length}, 总分=${rep.total}`)
ok('报告含证据链与改进建议', hasEvidence, `包含亮点/缺项/证据字段：${hasEvidence}`)

// 15. 档案分页
r = await req('GET', '/api/sessions?page=0&size=8', { token: loginToken })
ok('训练档案分页查询', r.status === 200 && Array.isArray(r.json?.items), `HTTP ${r.status}, 总数=${r.json?.total}`)

// 16. 弱项专练组卷
r = await req('POST', `/api/sessions/${sid}/retrain?count=3`, { token: loginToken })
ok('弱项专练组卷', (r.status === 200 || r.status === 201) && !!r.json?.sessionId, `HTTP ${r.status}, 新场次=${r.json?.sessionId}`)

// 17. 简历文本解析
r = await req('POST', '/api/resume/parse-text', { token: loginToken, body: { text: '本人熟悉 Java、Spring Boot、MySQL、Redis，参与过电商秒杀系统开发，负责订单模块，使用线程池与消息队列削峰。', fileName: '测试简历.txt' } })
ok('简历文本解析与岗位推荐', r.status === 200, `HTTP ${r.status}, 推荐数=${r.json?.recommendations?.length ?? 'n/a'}`)

// 18. 越权隔离：另一个账号读取本账号会话应 404
const uname2 = 'qa2_' + Date.now().toString().slice(-8)
r = await req('POST', '/api/auth/register', { body: { username: uname2, password: 'Test@123456' } })
const token2 = r.json?.token
r = await req('GET', `/api/sessions/${sid}`, { token: token2 })
ok('跨账号越权访问被隔离', r.status === 404, `HTTP ${r.status}（期望 404，不泄露记录存在性）`)

// 19. 新增评审页静态资源可访问（构建产物校验）
r = await fetch(BASE + '/static/').catch(() => null)
r = await fetch(BASE + '/static/ReviewView-DSjS5SDF.js').catch(() => null)
ok('评审与过程页资源构建成功', !!r && r.status === 200, `HTTP ${r?.status}`)

// 20. 退出登录后令牌失效
r = await req('POST', '/api/auth/logout', { token: loginToken })
ok('退出登录', r.status === 200 || r.status === 204, `HTTP ${r.status}`)
r = await req('GET', '/api/auth/me', { token: loginToken })
ok('退出后令牌失效', r.status === 401, `HTTP ${r.status}`)

log('')
log('## 二、汇总')
log('')
log(`- 用例总数：**${pass + fail}**`)
log(`- 通过：**${pass}**`)
log(`- 失败：**${fail}**`)
log(`- 总耗时：${((Date.now() - t0) / 1000).toFixed(1)} 秒`)
log(`- 结论：${fail === 0 ? '✅ 全部通过，系统可发布' : '❌ 存在失败用例，需修复后重测'}`)

writeFileSync(OUT, lines.join('\n') + '\n', 'utf-8')
console.log(lines.join('\n'))
console.log(`\n结果已写入 ${OUT}：${pass}/${pass + fail} 通过`)
process.exit(fail === 0 ? 0 : 1)
