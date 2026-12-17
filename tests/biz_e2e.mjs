// 业务线 + 角色 + 岗位化追问 的端到端验收：真实服务 + 真实 H2 数据库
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

const GOOD = '我先不看代码，先看监控里线程池的活跃线程数、队列长度和排队等待时间，'
  + '同时拉一下下游接口的响应时间和 RT 耗时，先区分是池子不够还是下游变慢。'
  + '如果要扩池，我先确认下游容量和数据库连接数的上限，别扩完把下游打满导致雪崩。'
  + '线程数我按任务类型定量：CPU 密集按核数，IO 密集用利特尔公式算，'
  + '边界情况是队列无界会堆积 OOM，所以我用有界队列加拒绝策略兜底，必要时限流降级。'

async function main() {
  console.log('=== 业务线与角色端到端验收 ' + BASE + ' ===\n')

  // 1. 服务健康 & 业务线元数据（meta 需登录，先拿学员令牌）
  let r = await req('GET', '/api/actuator/health'.replace('/api', ''), undefined)
  ok('服务健康检查', r.status === 200 || r.status === 404, `HTTP ${r.status}`)
  r = await req('POST', '/api/auth/login', { username: 'demo', password: '123456' })
  const metaToken = r.json?.token
  r = await req('GET', '/api/meta', undefined, metaToken)
  ok('meta 返回业务线', r.status === 200 && Array.isArray(r.json?.bizLines) && r.json.bizLines.length > 0,
    `HTTP ${r.status}, 业务线=${r.json?.bizLines?.length}`)
  const biz = r.json?.bizLines || []
  ok('三条业务线齐备', biz.map(b => b.id).sort().join(',') === 'campus,enterprise,personal',
    biz.map(b => b.id).join(','))
  ok('业务线含岗位白名单与默认配置', biz.every(b => Array.isArray(b.positions) && b.defaultLevel && b.kpi), '')

  // 2. 演示账号登录（学员 + 管理员）
  r = await req('POST', '/api/auth/login', { username: 'demo', password: '123456' })
  ok('学员演示账号登录', r.status === 200 && !!r.json?.token, `HTTP ${r.status}`)
  const student = r.json?.token
  ok('学员角色正确', r.json?.user?.role === 'student', `role=${r.json?.user?.role}`)
  r = await req('POST', '/api/auth/login', { username: 'admin', password: 'Admin@123456' })
  ok('管理员演示账号登录', r.status === 200 && !!r.json?.token, `HTTP ${r.status}`)
  const admin = r.json?.token
  ok('管理员角色正确', r.json?.user?.role === 'admin', `role=${r.json?.user?.role}`)

  // 3. 注册角色与邀请码
  const uname = 'e2e' + Date.now().toString().slice(-8)
  r = await req('POST', '/api/auth/register', { username: uname, nickname: '验收学员', password: 'pass123456', role: 'student', bizLine: 'campus' })
  ok('带业务线注册', r.status === 201 && r.json?.user?.bizLine === 'campus', `HTTP ${r.status}, biz=${r.json?.user?.bizLine}`)
  const regToken = r.json?.token
  const uname2 = 'bad' + Date.now().toString().slice(-8)
  r = await req('POST', '/api/auth/register', { username: uname2, password: 'pass123456', role: 'admin' })
  ok('无邀请码提权被拒', r.status === 400, `HTTP ${r.status}`)

  // 4. 越权拦截
  r = await req('GET', '/api/admin/overview', undefined, student)
  ok('学员访问管理员接口被拒 403', r.status === 403, `HTTP ${r.status}`)
  r = await req('GET', '/api/admin/overview', undefined, admin)
  ok('管理员可访问全局汇总', r.status === 200, `HTTP ${r.status}`)
  ok('汇总含跨学员数据', r.json?.userCount >= 2 && r.json?.bizDist && r.json?.avgDims,
    `用户数=${r.json?.userCount}, 场次=${r.json?.finishedCount}`)
  r = await req('GET', '/api/admin/sessions?limit=10', undefined, admin)
  ok('管理员可查看场次明细', r.status === 200 && Array.isArray(r.json?.items), `明细=${r.json?.items?.length}`)

  // 5. 业务线岗位白名单
  r = await req('POST', '/api/sessions', { positionId: 'hr', count: 1, bizLine: 'campus' }, regToken)
  ok('校园实训线拒绝非白名单岗位 hr', r.status === 400, `HTTP ${r.status}`)
  r = await req('POST', '/api/sessions', { positionId: 'be', count: 1, bizLine: 'campus', source: 'manual' }, regToken)
  ok('校园实训线接受白名单岗位 be', r.status === 201, `HTTP ${r.status}`)
  ok('会话记录业务线与来源', r.json?.bizLine === 'campus' && r.json?.source === 'manual',
    `biz=${r.json?.bizLine}, source=${r.json?.source}`)
  const sid = r.json?.sessionId
  r = await req('GET', `/api/sessions/${sid}`, undefined, regToken)
  ok('会话详情返回业务线', r.status === 200 && r.json?.bizLine === 'campus', `biz=${r.json?.bizLine}`)

  // 6. 岗位化追问：完整作答后 reaction 带岗位风格
  const qid = r.json?.questions?.[0]?.id
  r = await req('POST', `/api/sessions/${sid}/answers`, { questionId: qid, text: GOOD, durationMs: 60000 }, regToken)
  ok('作答成功', r.status === 200, `HTTP ${r.status}`)
  const reaction = r.json?.reaction || ''
  const fu = (r.json?.followUp?.text || '') + reaction
  // e2e 随机组卷抽到哪道题不确定，这里只验证「有回应且有追问动作」；
  // 岗位风格差异（后端 vs 测试岗话术不同）由 BizRoleTest.followUpRuleTextDiffersByPosition 精确断言。
  ok('作答产生回应与追问', reaction.length > 0 && !!(r.json?.followUp?.text || !r.json?.finished),
    fu.slice(0, 90))

  // 7. 账号隔离：另一个学员看不到本次会话
  r = await req('GET', `/api/sessions/${sid}`, undefined, student)
  ok('跨账号会话不可见 404', r.status === 404, `HTTP ${r.status}`)

  // 8. 汇总数据随新场次变化
  r = await req('GET', '/api/admin/overview?biz=campus', undefined, admin)
  ok('按业务线筛选汇总', r.status === 200 && r.json?.scope === 'campus', `scope=${r.json?.scope}`)

  const summary = `# 业务线/角色/岗位化追问 端到端验收\n\n` +
    `测试时间：${new Date().toLocaleString('zh-CN')}\n` +
    `服务地址：${BASE}\n\n` +
    `| 项目 | 数值 |\n|---|---|\n| 通过 | ${pass} |\n| 失败 | ${fail} |\n| 通过率 | ${Math.round(pass * 100 / (pass + fail))}% |\n\n` +
    `## 逐项结果\n\n\`\`\`\n${lines.join('\n')}\n\`\`\`\n`
  process.argv[3] && (await import('node:fs')).writeFileSync(process.argv[3], summary, 'utf8')
  console.log(`\n结论：${pass} 通过 / ${fail} 失败`)
  process.exit(fail ? 1 : 0)
}
main().catch(e => { console.error(e); process.exit(2) })
