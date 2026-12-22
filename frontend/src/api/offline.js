/**
 * 在线体验版的接口层。
 *
 * 与 Spring Boot 的 REST 接口保持同一套方法签名与返回结构，只是把实现搬到了浏览器里：
 * 选题、评分、追问、报告、七天计划全部按后端 ScoringEngine / InterviewService 的口径复刻，
 * 会话与逐轮作答写入 localStorage，刷新不丢，换设备不同步。
 *
 * 这样构建出来的产物是纯静态文件，放到任何静态托管上，别人点开链接就能完整跑一场，
 * 不需要装 JDK、也不需要后端进程。
 */
import KB from '../mock/knowledge-base.json'

const KEY = 'mocklens.online.v1'
// 题型顺序跟着知识库走，新增题型只改 JSON
const CAT_ORDER = Object.keys(KB.cats || { tech: 1 })
const LEVELS = ['basic', 'standard', 'pressure']

const QS = KB.questions || []
const US = KB.units || []
const POS = KB.positions || []
const qById = new Map(QS.map((q) => [q.id, q]))
const uById = new Map(US.map((u) => [u.id, u]))
const pById = new Map(POS.map((p) => [p.id, p]))

/* ============================================================
   存储
   ============================================================ */
let db = null

function load() {
  if (db) return db
  try {
    db = JSON.parse(localStorage.getItem(KEY) || '{}')
  } catch {
    db = {}
  }
  if (!db || typeof db !== 'object') db = {}
  if (!db.sessions) db.sessions = {}
  if (!db.users) db.users = {}
  if (!db.tokens) db.tokens = {}
  if (!db.current) db.current = ''

  // 首次打开预置一个演示账号，与完整版的 demo/123456 对齐
  if (!db.seeded) {
    const hasDemo = Object.values(db.users).some((u) => u && u.username === 'demo')
    if (!hasDemo) {
      const salt = 'demo-seed'
      db.users['udemoseed'] = {
        id: 'udemoseed',
        username: 'demo',
        nickname: '演示账号',
        salt,
        hash: hashPwd('123456', salt),
        createdAt: Date.now(),
        lastLoginAt: null
      }
    }
    db.seeded = true
    try {
      localStorage.setItem(KEY, JSON.stringify(db))
    } catch {
      /* 忽略 */
    }
  }

  return db
}

function save() {
  try {
    localStorage.setItem(KEY, JSON.stringify(load()))
  } catch {
    /* 隐私模式写不进去也不影响本场体验 */
  }
}

function fail(message, status = 400) {
  return Object.assign(new Error(message), { status })
}

/* ============================================================
   账号（在线体验版本地实现）
   ------------------------------------------------------------
   账号表与令牌都存在 localStorage 里，只用于区分本机上的不同使用者，
   密码只存一个加盐散列值。它不是安全边界——真正的校验在完整版后端。
   ============================================================ */
const USERNAME_RE = /^[A-Za-z0-9_]{3,20}$/
const TTL_MS = 7 * 24 * 60 * 60 * 1000

function hashPwd(pwd, salt) {
  let h1 = 2166136261
  let h2 = 5381
  const s = salt + '|' + pwd + '|' + salt
  for (let i = 0; i < s.length; i++) {
    const c = s.charCodeAt(i)
    h1 = Math.imul(h1 ^ c, 16777619)
    h2 = Math.imul(h2, 33) ^ c
  }
  return (h1 >>> 0).toString(36) + (h2 >>> 0).toString(36)
}

const userView = (u) => ({
  id: u.id,
  username: u.username,
  nickname: u.nickname,
  createdAt: u.createdAt,
  lastLoginAt: u.lastLoginAt
})

function currentUser() {
  const d = load()
  const uid = d.tokens[d.current]
  return uid && d.users[uid] ? d.users[uid] : null
}

function requireUser() {
  const u = currentUser()
  if (!u) throw fail('登录状态已失效，请重新登录', 401)
  return u
}

function issue(u) {
  const d = load()
  const token = 'o' + Date.now().toString(36) + Math.random().toString(36).slice(2, 12)
  d.tokens[token] = u.id
  d.current = token
  save()
  return { token, expiresAt: Date.now() + TTL_MS, user: userView(u) }
}

function register(payload = {}) {
  const d = load()
  const username = (payload.username || '').trim()
  const nickname = (payload.nickname || '').trim()
  const password = payload.password || ''

  if (!USERNAME_RE.test(username)) throw fail('账号需为 3–20 位字母、数字或下划线')
  if (password.length < 6 || password.length > 32) throw fail('密码长度需为 6–32 位')
  if (nickname.length > 16) throw fail('昵称最多 16 个字')

  const exists = Object.values(d.users).some((u) => u.username === username)
  if (exists) throw fail('该账号已被注册', 409)

  const u = {
    id: 'u' + Date.now().toString(36) + Math.floor(Math.random() * 1296).toString(36),
    username,
    nickname: nickname || username,
    salt: Math.random().toString(36).slice(2, 10),
    createdAt: Date.now(),
    lastLoginAt: Date.now()
  }
  u.hash = hashPwd(password, u.salt)
  d.users[u.id] = u
  save()
  return issue(u)
}

function login(payload = {}) {
  const d = load()
  const username = (payload.username || '').trim()
  const password = payload.password || ''
  if (!username || !password) throw fail('请输入账号与密码')

  const u = Object.values(d.users).find((x) => x.username === username)
  if (!u || u.hash !== hashPwd(password, u.salt)) throw fail('账号或密码不正确', 401)

  u.lastLoginAt = Date.now()
  save()
  return issue(u)
}

function me() {
  return { user: userView(requireUser()) }
}

function logout() {
  const d = load()
  if (d.current) delete d.tokens[d.current]
  d.current = ''
  save()
  return null
}

/* ============================================================
   评分引擎（对齐 ScoringEngine.java）
   ============================================================ */
const CN = /[\u4e00-\u9fa5]/
const STRUCT = [
  /(^|[，,。；;])(第[一二三四五]|首先|其次|然后|接着|最后|一是|二是|三是|另外|还有)/g,
  /[①②③④⑤]/g,
  /(^|[，,。；;\s])([1-5])[、.．)）]/g
]
const CAUSE = /(因为|所以|因此|导致|原因在|由于|从而|也就是说|这意味着)/g
const CONTRAST = /(但是|不过|相比|区别在于|而(?!且)|取舍|代价|反过来|另一方面|缺点是)/g
const CONCLUSION = /(我的理解|核心是|简单说|结论是|一句话|本质上是|本质上|我认为)/
const MECH = /(原理|底层|源码|机制|内部|实现上|结构是|流程是|本质|数据结构|算法)/g
const BOUND = /(边界|极端|如果|万一|缺点是|代价|权衡|取舍|不适用|限制|风险|回退|兜底)/g
const FILLER = /(嗯|呃|啊|那个|就是说|然后就是|反正|怎么说呢|这个这个)/g
const NUM = /\d+(\.\d+)?\s*(%|ms|秒|倍|万|台|个|次|层|行|QPS|TPS)/gi
const SENT = /[。！？；\n]/
const JD_SPLIT = /[\s/·]+/
const PUNCT = '。！？；'

const norm = (s) => (s == null ? '' : String(s).replace(/\s+/g, '').toLowerCase())

function hasKw(text, kw) {
  if (kw == null) return false
  const k = norm(kw)
  if (!k) return false
  if (/^[0-9]+$/.test(k)) return new RegExp(`(^|[^0-9])${k}($|[^0-9])`).test(text)
  if (k.length === 1 && CN.test(k)) return false // 单字太容易误命中
  return text.includes(k)
}

const count = (re, s) => (s.match(re) || []).length
const clamp = (v, lo, hi) => Math.max(lo, Math.min(hi, v))
const r2 = (v) => Math.round(v * 1000) / 1000

function splitQuote(text) {
  const out = []
  let cur = ''
  for (const ch of text) {
    cur += ch
    if (PUNCT.includes(ch) || ch === '\n') {
      if (cur.trim()) out.push(cur.trim())
      cur = ''
    }
  }
  if (cur.trim()) out.push(cur.trim())
  return out
}

function pickQuote(text, kws) {
  if (!text || !text.trim()) return ''
  const parts = splitQuote(text)
  for (const kw of kws) {
    const k = norm(kw)
    for (const seg of parts) {
      if (norm(seg).includes(k)) return seg.length > 48 ? `${seg.slice(0, 48)}…` : seg
    }
  }
  const first = parts.length ? parts[0] : text.trim()
  return first.length > 40 ? `${first.slice(0, 40)}…` : first
}

function analyze(text, q, pos, rate) {
  const raw = text == null ? '' : String(text).trim()
  const n = norm(raw)
  const len = n.length

  const hits = []
  const misses = []
  const points = q.points || []
  let totW = 0
  let hitW = 0
  for (const p of points) {
    const matched = (p.kw || []).filter((k) => hasKw(n, k))
    totW += p.w
    if (matched.length) {
      hits.push({ tag: p.tag, w: p.w, kws: matched })
      hitW += p.w
    } else {
      misses.push({ tag: p.tag, w: p.w })
    }
  }
  if (totW <= 0) totW = 1

  const bonusTags = []
  let bonusW = 0
  for (const b of q.bonus || []) {
    if ((b.kw || []).some((k) => hasKw(n, k))) {
      bonusTags.push(b.tag)
      bonusW += b.w
    }
  }

  let cov = hitW / totW
  if (len < 25) cov *= 0.55
  else if (len < 45) cov *= 0.8
  cov = Math.min(1, cov + bonusW * 0.02)

  /* 逻辑：结构词 / 因果 / 对比 / 结论先行 */
  let st = 0
  for (const re of STRUCT) st += count(re, raw)
  const cause = count(CAUSE, raw)
  const con = count(CONTRAST, raw)
  const lead = CONCLUSION.test(raw.length > 40 ? raw.slice(0, 40) : raw) ? 1 : 0
  let logic = 34 + Math.min(st, 4) * 9 + Math.min(cause, 3) * 6 + Math.min(con, 3) * 7 + lead * 13 + cov * 9
  if (len < 40) logic -= 18
  logic = clamp(logic, 12, 100)

  /* 深度：机制 + 边界 + 数字 + 取舍 */
  const mech = count(MECH, raw)
  const bound = count(BOUND, raw)
  const nums = count(NUM, raw)
  let depth = 30 + Math.min(mech, 3) * 10 + Math.min(bound, 3) * 9 + Math.min(nums, 3) * 6 + Math.min(con, 2) * 6
  depth += cov * 20
  if (len > 220) depth += 5
  if (len < 50) depth -= 16
  depth = clamp(depth, 10, 100)

  /* 表达：句长 / 填充词 / 语速（有录音时） */
  let sents = 0
  for (const s of raw.split(SENT)) if (s.trim().length > 1) sents++
  const avgSent = sents > 0 ? Math.round(len / sents) : len
  const fill = count(FILLER, raw)
  let expr = 68
  if (len < 30) expr -= 26
  else if (len < 70) expr -= 10
  if (avgSent > 60) expr -= 12
  if (avgSent < 8 && sents > 3) expr -= 8
  expr -= Math.min(fill * 6, 24)
  if (st >= 2) expr += 8
  if (rate != null && rate > 0) {
    if (rate >= 170 && rate <= 270) expr += 12
    else if (rate > 330 || rate < 110) expr -= 16
    else if (rate > 290) expr -= 6
  }
  expr = clamp(expr, 12, 100)

  /* 岗位匹配：JD 术语覆盖 */
  let jdHit = 0
  for (const j of pos.jd || []) {
    if (String(j).split(JD_SPLIT).some((part) => part && hasKw(n, part))) jdHit++
  }
  const jdTot = Math.max(1, (pos.jd || []).length)
  let match = 42 + (jdHit / jdTot) * 58
  match = Math.min(100, match * (0.6 + cov * 0.5))

  const firstKws = hits.length ? hits[0].kws : []
  return {
    len,
    cov: r2(cov),
    jdHit,
    mech,
    bound,
    contrast: con,
    nums,
    avgSent,
    hits,
    misses,
    bonus: bonusTags,
    hitTags: hits.map((h) => h.tag),
    missTags: misses.map((m) => m.tag),
    logic: Math.round(logic),
    depth: Math.round(depth),
    expr: Math.round(expr),
    match: Math.round(match),
    tech: Math.round(Math.min(100, cov * 100)),
    filler: fill,
    struct: st,
    quote: pickQuote(raw, firstKws),
    rate: rate == null ? null : rate
  }
}

function decide(a, round, lastType) {
  if (round >= 2) return null
  if (round === 0 && a.cov < 0.12 && a.len < 30) return null
  // 第二轮必须换档：之前两轮都可能是 hint，同一句追问会连问两遍
  if (round === 1) {
    if (lastType === 'deep') return 'edge'
    if (lastType === 'edge') return a.cov < 0.32 ? 'hint' : 'deep'
    return 'deep'
  }
  if (a.cov < 0.32) return 'hint'
  if (a.cov >= 0.58 && a.len >= 60) return 'deep'
  return 'edge'
}

const R_GOOD = ['行，这个说法我认。', '可以，你讲到了点子上。', '嗯，这个角度是对的。']
const R_MID = ['嗯，我听到了。', '好，接着往下。', '嗯，先记下。']
const R_LOW = ['嗯。', '好，先放一放。', '行，我们往下走。']

function react(a, seed) {
  const good = a.cov >= 0.55 && a.len >= 80
  const mid = a.cov >= 0.22 || a.len >= 45
  const arr = good ? R_GOOD : mid ? R_MID : R_LOW
  return arr[Math.abs(seed) % arr.length]
}

/** hint 档常以「你说要扩池——」预设用户立场，用户未必这么说过。 */
const SAY_LEAD = /^你说([^—]{1,40})——\s*/

function worstMiss(a) {
  const arr = (a && a.misses) || []
  let best = ''
  let w = -1
  for (const m of arr) {
    if (!m || !m.tag) continue
    if ((m.w || 0) > w) {
      w = m.w || 0
      best = m.tag
    }
  }
  return best
}

function clip(s, n) {
  const t = (s || '').trim()
  return t.length <= n ? t : t.slice(0, n) + '…'
}

const STOP_CHARS = '的了我你他她在就也都要会不这那些个是有和与或把被让给对从到而为以之其么呢吧啊'

/** claim 里六成以上的实词出现在用户答案中，才认为这个前提是他真说过的。 */
function claimStated(claim, answer) {
  const n = String(answer || '').replace(/\s+/g, '')
  let total = 0
  let hit = 0
  for (const c of claim) {
    if (!/[\u4e00-\u9fa5]/.test(c) || STOP_CHARS.includes(c)) continue
    total++
    if (n.includes(c)) hit++
  }
  return total > 0 && hit * 5 >= total * 3
}

/** 「你说要扩池——」这个前提只在用户真说过时保留，否则整段剥掉，不能替人说话。 */
function trimClaim(body, answer) {
  const m = SAY_LEAD.exec(body)
  if (!m) return body
  if (claimStated(m[1] || '', answer)) return body
  return body.slice(m[0].length)
}

function followUpText(q, type, a, answer) {
  const fq = q.fq || {}
  let body =
    type === 'hint' ? fq.hint : type === 'deep' ? fq.deep : type === 'edge' ? fq.edge : null
  body = trimClaim(body || '能再具体一点吗？', answer)
  const miss = worstMiss(a)
  const solid = a && a.cov >= 0.55 && a.len >= 80
  if (solid && !miss) return '这些你都讲到了，我再往下压一层：' + body
  if (solid) {
    const quote = clip(a.quote, 24)
    const lead = quote ? `「${quote}」我记下了。不过` : '有一点想跟你确认：'
    return lead + miss + '这块还没碰到。' + body
  }
  if (!miss) return body
  if (a.len < 40) return '先别急，没听到「' + miss + '」。' + body
  return '没听到「' + miss + '」。' + body
}

/* ============================================================
   组卷
   ============================================================ */
function shuffle(arr) {
  const a = arr.slice()
  for (let i = a.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1))
    ;[a[i], a[j]] = [a[j], a[i]]
  }
  return a
}

const catIndex = (c) => {
  const i = CAT_ORDER.indexOf(c)
  return i < 0 ? CAT_ORDER.length : i
}

function pick(posId, n, level) {
  const all = QS.filter((q) => q.pos === posId)
  const pool = all.filter((q) =>
    level === 'pressure' ? q.level >= 2 : level === 'basic' ? q.level <= 2 : true
  )

  const buckets = new Map()
  for (const c of CAT_ORDER) {
    const base = shuffle(all.filter((q) => q.cat === c))
    const pref = shuffle(pool.filter((q) => q.cat === c))
    const merged = pref.slice()
    for (const q of base) if (!merged.includes(q)) merged.push(q)
    buckets.set(c, merged)
  }

  const out = []
  let i = 0
  while (out.length < n && i < 80) {
    const c = CAT_ORDER[i % CAT_ORDER.length]
    const b = buckets.get(c)
    if (b && b.length) out.push(b.shift())
    i++
  }
  out.sort((a, b) => catIndex(a.cat) - catIndex(b.cat))
  return out.slice(0, n)
}

function pickByIds(posId, ids) {
  const out = []
  const seen = new Set()
  for (const id of ids || []) {
    if (!id || seen.has(id)) continue
    seen.add(id)
    const q = qById.get(id)
    if (!q || q.pos !== posId) continue
    out.push(q)
    if (out.length >= 10) break
  }
  return out
}

// 同一考点的全部问法：第 0 条是原题干，其余是换角度问法
const asksOf = (q) => {
  const out = [q.q]
  for (const v of q.variants || []) {
    if (v && String(v).trim()) out.push(v)
  }
  return out
}

// 与后端 String.hashCode() + floorMod 完全一致，保证在线/离线选到同一条问法
function javaHash(s) {
  let h = 0
  for (let i = 0; i < s.length; i++) h = (Math.imul(31, h) + s.charCodeAt(i)) | 0
  return h
}

const askFor = (q, seed) => {
  const all = asksOf(q)
  if (all.length === 1 || !seed) return q.q
  const h = javaHash(seed + '|' + q.id)
  const i = ((h % all.length) + all.length) % all.length
  return all[i]
}

const brief = (q, seed) => ({
  id: q.id,
  cat: q.cat,
  level: q.level,
  ref: q.ref,
  q: askFor(q, seed),
  asks: asksOf(q),
  pointCount: (q.points || []).length
})

const positionView = (p) => ({
  id: p.id,
  name: p.name,
  short: p.short,
  tag: p.tag,
  color: p.color,
  salary: p.salary,
  intro: p.intro,
  weight: p.weight,
  jd: p.jd,
  caliber: p.caliber
})

function greeting(pos, n, level) {
  const base = `你好，我是${pos.name}这个岗位的面试官。今天大概 ${n} 道题，会有追问，你可以想清楚再答。`
  return (
    base +
    (level === 'pressure'
      ? '我说话会直一些，重点是帮你在真面试前被问住一次。'
      : '不用紧张，答不上来也没关系，我们可以换个角度。')
  )
}

/* ============================================================
   报告
   ============================================================ */
const DIM_TASK = {
  tech: ['补考点', '把本场失分题的「核心考点」逐条抄成卡片，合上答案口述一遍，再对照缺项。'],
  depth: ['加一层', '每个回答强制加一句「边界/代价」：什么情况下不成立、代价是什么。'],
  logic: ['改结构', '全部回答改用「结论 → 三点 → 收口」，先写 3 个关键词再开口。'],
  expr: ['控节奏', '录音三遍，控制在 200 字/分，砍掉「那个/就是说」，每句不超过 40 字。'],
  comm: ['接追问', '找同伴扮演追问者，每题被追问两次，训练「补充新信息」而不是重复原话。'],
  match: ['换语言', '把口语化表述替换为岗位术语：后端说池化/幂等/JVM，前端说 LCP/合成层/分包。']
}

const DIM_CATS = {
  tech: ['tech', 'review'],
  depth: ['tradeoff', 'tech'],
  logic: ['scene', 'tradeoff'],
  expr: ['behavior', 'project'],
  comm: ['trouble', 'scene'],
  match: ['project', 'discuss']
}

const day = (d, t, s) => ({ d, t, s })

function buildPlan(dimRank, weak) {
  const d1 = dimRank[0]
  const d2 = dimRank.length > 1 ? dimRank[1] : d1
  const t1 = DIM_TASK[d1.key] || DIM_TASK.tech
  const t2 = DIM_TASK[d2.key] || DIM_TASK.tech

  const refs = []
  const titles = []
  for (const w of weak) {
    const u = uById.get(w.ref)
    if (u) {
      refs.push({ id: u.id, title: u.title, pos: u.pos })
      titles.push(u.title)
    }
  }

  const days = [
    day('D1', `复盘：${d1.name}专项（${t1[0]}）`, t1[1]),
    day('D2', titles.length ? `重做「${titles[0]}」类题` : '重做本场最低分题',
      '先看知识库的优秀回答骨架，合上后自己讲一遍并录音。'),
    day('D3', `复盘：${d2.name}专项（${t2[0]}）`, t2[1]),
    day('D4', titles.length > 1 ? `重做「${titles[1]}」类题` : '换岗位视角重做两题',
      '用同一题对比岗位评估口径的差异，理解「岗位化」在哪里体现。'),
    day('D5', '交叉练习：同一题的三种问法', '原题 → 追问一 → 追问二，连做三遍，练接追问不断线。'),
    day('D6', '全真模考', '同一岗位、同一难度，完整跑一场，对比本场报告的分差。'),
    day('D7', '输出：把答案写成稿', '选 5 道高频题写成 150 字提纲，形成自己的「答案资产库」。')
  ]

  return { focus: [d1.name, d2.name], days, refs }
}

function buildReport(s, pos) {
  const parsed = s.turns.map((t) => ({ turn: t, a: t.a }))

  const byQ = new Map()
  for (const qid of s.qids) byQ.set(qid, [])
  for (const p of parsed) {
    if (!byQ.has(p.turn.qid)) byQ.set(p.turn.qid, [])
    byQ.get(p.turn.qid).push(p)
  }

  const groups = []
  for (const [qid, g] of byQ) {
    if (!g.length) continue
    let best = g[0]
    for (const p of g) if (p.a.cov > best.a.cov) best = p
    const hitSet = []
    for (const p of g) for (const t of p.a.hitTags) if (!hitSet.includes(t)) hitSet.push(t)
    const q = qById.get(qid) || null
    groups.push({ qid, q, turns: g, best: best.a, hits: hitSet, missing: best.a.missTags || [] })
  }

  let techQs = 0
  let techSum = 0
  let depthSum = 0
  let logicSum = 0
  let exprSum = 0
  let matchSum = 0
  for (const g of groups) {
    // 行为面与开放讨论没有标准考点，不参与「专业准确度」统计
    if (g.q && g.q.cat !== 'behavior' && g.q.cat !== 'discuss') {
      techQs++
      techSum += g.best.cov * 100
    }
    depthSum += g.best.depth
    logicSum += g.best.logic
    exprSum += g.best.expr
    matchSum += g.best.match
  }
  const n = Math.max(1, groups.length)

  let fu = 0
  let fuGood = 0
  for (const g of groups) {
    if (g.turns.length < 2) continue
    fu++
    const first = g.turns[0].a.cov
    const last = g.turns[g.turns.length - 1].a.cov
    const added = g.turns.slice(1).every((p) => p.a.len > 35)
    if (last > first + 0.08 || (added && last >= first)) fuGood++
  }
  const comm = fu === 0 ? 62 : Math.round(Math.min(100, 55 + (fuGood / fu) * 45))

  const dims = {
    tech: Math.round(Math.min(100, techQs === 0 ? 0 : techSum / techQs)),
    depth: Math.round(depthSum / n),
    logic: Math.round(logicSum / n),
    expr: Math.round(exprSum / n),
    comm,
    match: Math.round(matchSum / n)
  }

  let totalRaw = 0
  for (const k of Object.keys(dims)) totalRaw += dims[k] * (pos.weight?.[k] || 0)
  const total = Math.round(totalRaw)
  const grade = total >= 85 ? 'S' : total >= 76 ? 'A' : total >= 66 ? 'B' : total >= 55 ? 'C' : 'D'

  const byCov = groups.slice().sort((a, b) => b.best.cov - a.best.cov)

  const highlights = []
  for (const g of byCov) {
    if (g.best.cov < 0.5 || highlights.length >= 3) continue
    highlights.push({
      qid: g.qid,
      q: g.q ? g.q.q : '',
      quote: g.best.quote,
      cov: Math.round(g.best.cov * 100),
      hits: g.hits
    })
  }

  const weak = []
  for (const g of byCov.slice().reverse()) {
    if (g.best.cov >= 0.7 || weak.length >= 3) continue
    weak.push({
      qid: g.qid,
      q: g.q ? g.q.q : '',
      cov: Math.round(g.best.cov * 100),
      missing: g.missing,
      ref: g.q ? g.q.ref : '',
      cat: g.q ? g.q.cat : ''
    })
  }

  const dimRank = (KB.dims || []).map((d) => ({
    key: d.key,
    name: d.name,
    en: d.en,
    desc: d.desc,
    v: dims[d.key] || 0
  }))
  dimRank.sort((a, b) => a.v - b.v)

  const evidence = groups.map((g) => ({
    qid: g.qid,
    q: g.q ? g.q.q : '',
    cat: g.q ? g.q.cat : 'tech',
    rounds: g.turns.length,
    cov: Math.round(g.best.cov * 100),
    hits: g.hits,
    missing: g.missing,
    hitN: g.hits.length,
    allN: g.q && g.q.points ? g.q.points.length : 0,
    m: {
      tech: g.best.tech,
      depth: g.best.depth,
      logic: g.best.logic,
      expr: g.best.expr,
      match: g.best.match
    },
    k: {
      mech: g.best.mech,
      bound: g.best.bound,
      con: g.best.contrast,
      nums: g.best.nums,
      struct: g.best.struct,
      filler: g.best.filler,
      avgSent: g.best.avgSent,
      jdHit: g.best.jdHit
    },
    quote: g.best.quote,
    len: g.best.len
  }))

  const rep = {
    pos: s.pos,
    posName: pos.name,
    level: s.level,
    mode: s.mode,
    startedAt: s.startedAt,
    endedAt: Date.now(),
    qCount: groups.length,
    turnCount: parsed.length,
    dims,
    total,
    grade,
    highlights,
    weak,
    dimRank,
    evidence,
    plan: buildPlan(dimRank, weak)
  }

  s.status = 'FINISHED'
  s.endedAt = rep.endedAt
  s.total = total
  s.grade = grade
  s.dims = dims
  s.report = rep
  save()
  return rep
}

/* ============================================================
   会话
   ============================================================ */
const sessionId = () =>
  `s${Date.now().toString(36)}${Math.floor(Math.random() * 1296).toString(36)}`

function get(id) {
  const s = load().sessions[id]
  const u = currentUser()
  // 别人的场次一律当作不存在；升级前没有 uid 的旧记录仍然可见
  if (!s || (s.uid && (!u || s.uid !== u.id))) throw fail(`面试记录不存在：${id}`, 404)
  return s
}

function start(payload = {}) {
  const pos = pById.get(payload.positionId)
  if (!pos) throw fail(`未知岗位：${payload.positionId}`)
  const level = payload.level || 'standard'
  if (!LEVELS.includes(level)) throw fail(`未知强度：${level}`)
  const mode = payload.mode || 'text'
  const count = payload.count || 6

  const picked =
    payload.questionIds && payload.questionIds.length
      ? pickByIds(pos.id, payload.questionIds)
      : pick(pos.id, count, level)
  if (!picked.length) throw fail('该岗位暂无可用题目')

  const s = {
    id: sessionId(),
    uid: currentUser() ? currentUser().id : null,
    pos: pos.id,
    level,
    mode,
    qids: picked.map((q) => q.id),
    cursor: 0,
    round: 0,
    followUp: null,
    startedAt: Date.now(),
    endedAt: null,
    status: 'RUNNING',
    turns: [],
    report: null,
    total: null,
    grade: null,
    dims: null
  }
  load().sessions[s.id] = s
  save()

  return {
    sessionId: s.id,
    position: positionView(pos),
    level,
    mode,
    questionCount: picked.length,
    startedAt: s.startedAt,
    questions: picked.map((q) => brief(q, s.id)),
    greeting: greeting(pos, picked.length, level)
  }
}

function answer(id, req = {}) {
  const s = get(id)
  if (s.status !== 'RUNNING') throw fail('本场面试已结束', 409)
  if (s.cursor >= s.qids.length) throw fail('本场题目已全部作答', 409)

  const currentQid = s.qids[s.cursor]
  if (req.questionId && req.questionId !== currentQid) throw fail('题目进度不一致，请刷新后重试', 409)

  const q = qById.get(currentQid)
  if (!q) throw fail(`题目不存在：${currentQid}`, 404)
  const pos = pById.get(s.pos)
  if (!pos) throw fail('岗位不存在', 404)

  const skip = !!req.skipped
  const text = skip ? '' : String(req.text || '').trim()
  if (!skip && !text) throw fail('回答不能为空')

  const round = s.round
  const a = analyze(text, q, pos, skip ? null : req.rate)

  // 追问轮的题干就是上一轮发出的追问，存下来刷新才能原样回放
  const asked = round > 0 && s.followUp ? s.followUp : askFor(q, s.id)
  s.turns.push({
    qid: q.id,
    round,
    q: asked,
    answer: text,
    ms: req.durationMs || 0,
    at: Date.now(),
    a
  })
  save()

  const reaction = skip ? '没关系，这题先跳过。' : react(a, s.turns.length)

  let type = skip ? null : decide(a, round, s.followType)
  if (!skip && s.level === 'pressure' && round < 2 && a.cov >= 0.25 && !type) type = 'deep'

  const out = {
    analysis: {
      cov: Math.round(a.cov * 100),
      tech: a.tech,
      depth: a.depth,
      logic: a.logic,
      expr: a.expr,
      match: a.match,
      hits: a.hitTags,
      missing: a.missTags,
      quote: a.quote,
      len: a.len
    },
    reaction
  }

  if (type) {
    s.round = round + 1
    const fuText = followUpText(q, type, a, text)
    s.followUp = fuText
    s.followType = type
    save()
    out.finished = false
    out.followUp = { type, round: round + 1, text: fuText }
    out.questionIndex = s.cursor
    return out
  }

  s.cursor += 1
  s.round = 0
  s.followUp = null
  s.followType = null

  if (s.cursor >= s.qids.length) {
    out.finished = true
    out.reportId = s.id
    out.report = buildReport(s, pos)
    return out
  }

  save()
  const next = qById.get(s.qids[s.cursor])
  if (!next) throw fail('题目不存在', 404)
  out.finished = false
  out.followUp = null
  out.questionIndex = s.cursor
  out.nextQuestion = brief(next, s.id)
  return out
}

function finish(id) {
  const s = get(id)
  if (s.status === 'FINISHED') return report(id)
  if (!s.turns.length) throw fail('本场还没有任何作答，无法生成报告')
  const pos = pById.get(s.pos)
  if (!pos) throw fail('岗位不存在', 404)
  return buildReport(s, pos)
}

function report(id) {
  const s = get(id)
  if (!s.report) {
    if (!s.turns.length) throw fail('本场尚未生成报告', 409)
    const pos = pById.get(s.pos)
    if (!pos) throw fail('岗位不存在', 404)
    return buildReport(s, pos)
  }
  return s.report
}

function session(id) {
  const s = get(id)
  const pos = pById.get(s.pos)
  return {
    sessionId: s.id,
    position: pos ? positionView(pos) : null,
    level: s.level,
    mode: s.mode,
    status: s.status,
    cursor: s.cursor,
    round: s.round,
    followUp: s.followUp,
    startedAt: s.startedAt,
    answered: s.turns.length,
    turns: s.turns.map((t) => ({
      qid: t.qid,
      round: t.round,
      q: t.q,
      answer: t.answer,
      ms: t.ms,
      at: t.at
    })),
    questions: s.qids.map((qid) => {
      const q = qById.get(qid)
      return q ? brief(q, s.id) : null
    }).filter(Boolean)
  }
}

function retrain(id, count = 4) {
  const s = get(id)
  const pos = pById.get(s.pos)
  if (!pos) throw fail('岗位不存在', 404)
  const rep = report(id)

  const ranked = Object.entries(rep.dims || {}).sort((a, b) => a[1] - b[1])
  const k1 = ranked.length ? ranked[0][0] : 'tech'
  const k2 = ranked.length > 1 ? ranked[1][0] : k1

  const names = {}
  for (const d of KB.dims || []) names[d.key] = d.name
  const focus = [names[k1] || k1, names[k2] || k2]

  const done = new Set(s.qids)
  const picked = new Map()
  for (const key of [k1, k2]) {
    for (const cat of DIM_CATS[key] || ['tech']) {
      for (const q of QS.filter((x) => x.pos === pos.id)) {
        if (q.cat !== cat || done.has(q.id) || picked.has(q.id)) continue
        picked.set(q.id, q)
      }
    }
  }
  if (picked.size < count) {
    for (const q of QS.filter((x) => x.pos === pos.id)) {
      if (picked.size >= count) break
      if (q.id && !picked.has(q.id)) picked.set(q.id, q)
    }
  }
  const ids = [...picked.values()].slice(0, Math.max(1, count)).map((q) => q.id)
  if (!ids.length) throw fail('同岗位暂无可练题目')

  const out = start({ positionId: pos.id, level: s.level, count: ids.length, mode: s.mode, questionIds: ids })
  out.focus = focus
  out.fromSession = id
  out.reason = `上一场最低的两维是「${focus[0]}」和「${focus[1]}」，这组题按这两个维度对应的题型抽取，换一批问法再答一次。`
  out.greeting += `这场我按你上一场最弱的两个维度挑了题：${focus[0]}、${focus[1]}，重点看你这次能不能补上第二层。`
  return out
}

const historyOrder = (a, b) => b.startedAt - a.startedAt

function historyRow(s) {
  const pos = pById.get(s.pos)
  return {
    id: s.id,
    pos: s.pos,
    posName: pos ? pos.name : s.pos,
    level: s.level,
    mode: s.mode,
    startedAt: s.startedAt,
    endedAt: s.endedAt == null ? s.startedAt : s.endedAt,
    total: s.total,
    grade: s.grade,
    dims: s.dims || {},
    qCount: s.qids.length
  }
}

/** 与后端一致：返回 { items, total, page, size, pages, trend }，曲线固定取最近 12 场。 */
function history(page = 0, size = 8) {
  const u = currentUser()
  const all = Object.values(load().sessions)
    .filter((s) => s.status === 'FINISHED' && (!s.uid || (u && s.uid === u.id)))
    .sort(historyOrder)

  const p = Math.max(0, page)
  const sz = Math.max(1, Math.min(50, size))
  const items = all.slice(p * sz, p * sz + sz).map(historyRow)
  const trend = all
    .slice(0, 12)
    .reverse()
    .map((s) => ({ endedAt: s.endedAt == null ? s.startedAt : s.endedAt, total: s.total, pos: s.pos }))

  // 统计基于全部记录，翻页不影响
  let best = 0
  let sum = 0
  const dSum = {}
  const dCnt = {}
  for (const s of all) {
    best = Math.max(best, s.total || 0)
    sum += s.total || 0
    for (const [k, v] of Object.entries(s.dims || {})) {
      if (typeof v !== 'number') continue
      dSum[k] = (dSum[k] || 0) + v
      dCnt[k] = (dCnt[k] || 0) + 1
    }
  }
  const avgDims = {}
  for (const k of Object.keys(dSum)) avgDims[k] = Math.round(dSum[k] / (dCnt[k] || 1))
  const agg = {
    count: all.length,
    best,
    avgTotal: all.length ? Math.round(sum / all.length) : 0,
    avgDims
  }

  return {
    items,
    total: all.length,
    page: p,
    size: sz,
    pages: Math.ceil(all.length / sz),
    trend,
    agg
  }
}

function remove(id) {
  const d = load()
  if (d.sessions[id]) {
    delete d.sessions[id]
    save()
  }
  return null
}

/* ============================================================
   能力成长统计（离线版基于 localStorage 记录，口径与后端一致）
   ============================================================ */
const DIMS = [
  { key: 'tech', name: '专业准确度', en: 'Accuracy', desc: '是否命中岗位核心专业要点' },
  { key: 'depth', name: '思考深度', en: 'Depth', desc: '原理、边界与取舍' },
  { key: 'logic', name: '逻辑严谨性', en: 'Logic', desc: '结论先行与分点结构' },
  { key: 'expr', name: '表达清晰度', en: 'Expression', desc: '语速、填充词与句长' },
  { key: 'comm', name: '沟通应变', en: 'Communication', desc: '接住追问并补充新信息' },
  { key: 'match', name: '岗位匹配度', en: 'Fit', desc: '术语体系与关注点' }
]
const STAT_TARGET = 75

function finishedAsc() {
  const u = currentUser()
  return Object.values(load().sessions)
    .filter((s) => s.status === 'FINISHED' && (!s.uid || (u && s.uid === u.id)))
    .sort((a, b) => a.startedAt - b.startedAt)
}

function statsOverview() {
  const all = finishedAsc()
  const base = {
    count: all.length, avgTotal: 0, bestTotal: 0, firstTotal: 0, latestTotal: 0,
    delta: 0, slope: 0, momentum: all.length ? '基本平稳' : '暂无数据',
    gradeDist: {}, posDist: {}, avgDims: {}, activeDays: 0, recent7: 0,
    totalQuestions: 0, totalTurns: 0, firstAt: null, lastAt: null
  }
  if (!all.length) return base
  const sum = all.reduce((a, s) => a + (s.total || 0), 0)
  const first = all[0].total || 0
  const latest = all[all.length - 1].total || 0
  const grades = {}, pos = {}, dimSum = {}, dimCnt = {}
  const days = new Set()
  let q = 0
  for (const s of all) {
    grades[s.grade || '-'] = (grades[s.grade || '-'] || 0) + 1
    const pn = (pById.get(s.pos) || {}).name || s.pos
    pos[pn] = (pos[pn] || 0) + 1
    q += (s.qids || []).length
    days.add(new Date(s.startedAt).toISOString().slice(0, 10))
    for (const [k, v] of Object.entries(s.dims || {})) {
      if (typeof v !== 'number') continue
      dimSum[k] = (dimSum[k] || 0) + v
      dimCnt[k] = (dimCnt[k] || 0) + 1
    }
  }
  const avgDims = {}
  for (const k of Object.keys(dimSum)) avgDims[k] = Math.round(dimSum[k] / (dimCnt[k] || 1))
  const delta = latest - first
  const recent7 = all.filter((s) => Date.now() - s.startedAt <= 7 * 86400000).length
  return {
    count: all.length,
    avgTotal: Math.round(sum / all.length),
    bestTotal: Math.max(...all.map((s) => s.total || 0)),
    firstTotal: first, latestTotal: latest, delta,
    slope: 0,
    momentum: all.length < 2 ? '样本不足' : delta > 3 ? '稳步进步' : delta < -3 ? '需要加强' : '基本平稳',
    gradeDist: grades, posDist: pos, avgDims,
    activeDays: days.size, recent7,
    totalQuestions: q, totalTurns: q,
    firstAt: all[0].startedAt, lastAt: all[all.length - 1].startedAt
  }
}

function statsRadar() {
  const all = finishedAsc()
  const dimSum = {}, dimCnt = {}, best = {}, latest = {}
  for (const s of all) {
    const isLast = s === all[all.length - 1]
    for (const [k, v] of Object.entries(s.dims || {})) {
      if (typeof v !== 'number') continue
      dimSum[k] = (dimSum[k] || 0) + v
      dimCnt[k] = (dimCnt[k] || 0) + 1
      best[k] = Math.max(best[k] || 0, v)
      if (isLast) latest[k] = v
    }
  }
  const dims = DIMS.map((d) => {
    const avg = dimCnt[d.key] ? Math.round(dimSum[d.key] / dimCnt[d.key]) : 0
    const lv = latest[d.key] || 0
    return {
      ...d, avg, latest: lv, delta: dimCnt[d.key] ? lv - avg : 0,
      peak: best[d.key] || 0, target: STAT_TARGET,
      percent: Math.min(100, Math.round(avg * 100 / STAT_TARGET)),
      level: avg >= 85 ? '优秀' : avg >= 75 ? '达标' : avg >= 60 ? '待提升' : '薄弱'
    }
  })
  const byAvg = [...dims].sort((a, b) => b.avg - a.avg)
  const strong = byAvg.filter((d) => d.avg > 0).slice(0, 2).map((d) => d.key)
  const weak = [...byAvg].reverse().filter((d) => d.avg > 0).slice(0, 2).map((d) => d.key)
  const ready = dims.filter((d) => d.avg >= STAT_TARGET).length
  const nameOf = (k) => (DIMS.find((d) => d.key === k) || {}).name || k
  return {
    count: all.length, dims, strong, weak, ready, total: DIMS.length,
    advice: !all.length ? '完成第一场模拟面试后，这里会生成你的六维能力画像。'
      : ready === DIMS.length ? '六个维度均已达标，建议挑战更高难度或换岗位继续练。'
      : weak.length ? `当前最需要补的是「${weak.map(nameOf).join('、')}」；你的优势在「${strong.map(nameOf).join('、')}」。` : '继续完成几场面试，画像会随数据变得更准确。'
  }
}

function statsTrend(limit = 12) {
  const n = Math.max(1, Math.min(50, limit))
  const all = finishedAsc()
  const window = all.slice(Math.max(0, all.length - n))
  const points = window.map((s) => ({
    id: s.id, at: s.endedAt == null ? s.startedAt : s.endedAt,
    total: s.total || 0, grade: s.grade || '-', pos: s.pos,
    posName: (pById.get(s.pos) || {}).name || s.pos, dims: s.dims || {}
  }))
  const series = {}
  DIMS.forEach((d) => {
    series[d.key] = window.map((s) => (s.dims || {})[d.key] || 0)
  })
  return { range: window.length, totalCount: all.length, points, series, slope: 0 }
}

function statsWeakness() {
  const all = finishedAsc()
  const sum = {}, cnt = {}
  for (const s of all) {
    for (const [k, v] of Object.entries(s.dims || {})) {
      if (typeof v !== 'number') continue
      sum[k] = (sum[k] || 0) + v
      cnt[k] = (cnt[k] || 0) + 1
    }
  }
  const tasks = {
    tech: '把失分题的核心考点抄成卡片，合上答案口述一遍再对照缺项。',
    depth: '每个回答补一句边界与代价：什么情况下不成立、代价是什么。',
    logic: '统一用「结论 → 三点 → 收口」结构，先写关键词再开口。',
    expr: '录音三遍，控制在 200 字/分，砍掉填充词。',
    comm: '找同伴追问两次，练「补充新信息」而不是重复原话。',
    match: '把口语换成岗位术语，用目标岗位的规范表达。'
  }
  const focusDims = DIMS
    .map((d) => ({ key: d.key, name: d.name, avg: cnt[d.key] ? Math.round(sum[d.key] / cnt[d.key]) : 0 }))
    .filter((d) => cnt[d.key] && d.avg < STAT_TARGET)
    .sort((a, b) => a.avg - b.avg)
    .map((d) => ({ ...d, task: tasks[d.key] || '结合报告重做失分题并复述。' }))
  return {
    count: all.length, tagKinds: 0, hotTags: [], focusDims, target: STAT_TARGET,
    advice: all.length < 2 ? '数据不足，完成两场以上模拟面试后即可看到跨场次的弱项归纳。'
      : focusDims.length ? `优先补齐「${focusDims.slice(0, 2).map((d) => d.name).join('、')}」。`
      : '六个维度均已达标，保持节奏即可。'
  }
}

/* ============================================================
   简历解析（与后端 ResumeService 同一套口径）
   ============================================================ */
const JD_SEP = /[\s/、，,与和及或]+/

/** 与后端 ResumeService.STOP 一致：动作词与虚词不算技能 */
const KW_STOP = new Set([
  '提升', '优化', '问题', '方案', '场景', '情况', '时候', '因为', '所以', '但是',
  '如果', '需要', '可以', '进行', '实现', '使用', '通过', '以及', '同时', '之后',
  '之前', '过程', '结果', '原因', '处理', '设计', '开发', '什么', '怎么', '如何',
  '为什么', '区别', '理解', '熟悉', '了解', '熟练', '掌握', '负责', '参与', '做过',
  '一次', '一个', '我们', '他们', '好处', '缺点', '优点', '作用', '意义', '影响',
  '数据', '系统', '接口', '功能', '代码', '业务', '内容', '信息', '流程'
])

function isKw(kw) {
  if (!kw) return false
  const t = String(kw).trim()
  if (t.length < 2) return false
  return !/^[0-9.]+$/.test(t)
}

function readFileText(file) {
  return new Promise((resolve, reject) => {
    const fr = new FileReader()
    fr.onload = () => resolve(String(fr.result || ''))
    fr.onerror = () => reject(fail('文件读取失败，请换一个文件试试', 400))
    fr.readAsText(file, 'UTF-8')
  })
}

function analyzeResume(raw, fileName, size) {
  const text = String(raw || '')
    .replace(/\r\n?/g, '\n')
    .replace(/\u00A0/g, ' ')
    .replace(/[ \t]+/g, ' ')
    .replace(/\n{3,}/g, '\n\n')
    .trim()
    .slice(0, 20000)
  const lower = text.toLowerCase()

  // 每题命中了哪些关键词
  const freq = new Map()
  const qHits = new Map()
  for (const q of QS) {
    const hit = new Set()
    for (const p of q.points || []) {
      for (const kw of p.kw || []) {
        if (isKw(kw) && lower.includes(String(kw).toLowerCase())) {
          hit.add(kw)
          freq.set(kw, (freq.get(kw) || 0) + 1)
        }
      }
    }
    if (hit.size) qHits.set(q.id, hit.size)
  }

  // 岗位打分：jd 命中 3 分，题目关键词每命中 1 个 1 分
  let best = 0
  const rawScore = new Map()
  const jdFreq = new Map()
  for (const p of POS) {
    let sc = 0
    for (const line of p.jd || []) {
      const whole = String(line).trim()
      if (whole.length < 2) continue
      // 整条命中优先，避免 "Spring Boot" 被拆成 "Spring"+"Boot" 重复计数
      if (lower.includes(whole.toLowerCase())) {
        sc += 3
        jdFreq.set(whole, (jdFreq.get(whole) || 0) + 1)
        continue
      }
      for (const part of whole.split(JD_SEP)) {
        const t = part.trim()
        if (t.length < 2) continue
        if (lower.includes(t.toLowerCase())) {
          sc += 2
          jdFreq.set(t, (jdFreq.get(t) || 0) + 1)
        }
      }
    }
    for (const q of QS) if (q.pos === p.id) sc += qHits.get(q.id) || 0
    rawScore.set(p.id, sc)
    best = Math.max(best, sc)
  }

  const positions = POS.map((p) => ({
    id: p.id,
    name: p.name,
    short: p.short,
    color: p.color,
    raw: rawScore.get(p.id) || 0,
    score: best ? Math.round(((rawScore.get(p.id) || 0) * 100) / best) : 0
  })).sort((a, b) => b.raw - a.raw)

  const bestPos = positions.length ? positions[0].id : null
  const bestRaw = positions.length ? positions[0].raw : 0

  const pool = QS.filter((q) => q.pos === bestPos).sort(
    (a, b) => (qHits.get(b.id) || 0) - (qHits.get(a.id) || 0)
  )
  const recQs = []
  for (const q of pool) {
    if (recQs.length >= 6) break
    const h = qHits.get(q.id) || 0
    if (h === 0 && recQs.length >= 4) continue
    recQs.push({ id: q.id, cat: q.cat, level: q.level, q: q.q, hit: h })
  }

  // 技能标签：jd 里的词优先（那才是技能名），再用题目关键词补足
  const skills = []
  const used = new Set()
  ;[...jdFreq.entries()]
    .sort((a, b) => b[1] - a[1])
    .forEach(([tag]) => {
      if (skills.length >= 8 || tag.length > 14 || used.has(tag)) return
      used.add(tag)
      skills.push({ tag, count: 1, from: 'jd' })
    })
  ;[...freq.entries()]
    .sort((a, b) => b[1] - a[1])
    .forEach(([tag, count]) => {
      if (skills.length >= 12 || KW_STOP.has(tag) || used.has(tag)) return
      // 已被更具体的词覆盖：有"并发编程"就不再单列"并发"
      const low = tag.toLowerCase()
      if ([...used].some((u) => u.toLowerCase().includes(low))) return
      used.add(tag)
      skills.push({ tag, count, from: 'kw' })
    })

  return {
    fileName,
    size,
    chars: text.length,
    preview: text.length > 180 ? text.slice(0, 180) + '…' : text,
    skills,
    positions,
    recommend: {
      positionId: bestPos,
      positionName: positions.length ? positions[0].name : '—',
      questionIds: recQs.map((q) => q.id),
      questions: recQs,
      confident: bestRaw >= 6
    },
    note:
      bestRaw >= 6
        ? '已按简历里出现的技术词匹配到最接近的岗位，推荐题目来自该岗位题库。'
        : '简历里能识别的技术词较少，推荐仅供参考；也可以手动换岗或去题库自己挑题。'
  }
}

/* ============================================================
   知识库
   ============================================================ */
const unitView = (u) => ({
  id: u.id,
  pos: u.pos,
  title: u.title,
  tags: u.tags,
  core: u.core,
  sample: u.sample,
  fail: u.fail,
  next: u.next,
  linkedQuestions: u.linkedQuestions
})

function units(pos) {
  return pos ? US.filter((u) => u.pos === pos).map(unitView) : US.map(unitView)
}

function unit(id) {
  const u = uById.get(id)
  if (!u) throw fail(`知识条目不存在：${id}`, 404)
  return unitView(u)
}

function questions(pos, cat, kw) {
  const key = (kw || '').trim().toLowerCase()
  return QS.filter((q) => {
    if (pos && q.pos !== pos) return false
    if (cat && q.cat !== cat) return false
    if (!key) return true
    const u = uById.get(q.ref)
    const hay = [asksOf(q).join(' '), u ? u.title : '', ...(u ? u.tags || [] : [])].join(' ').toLowerCase()
    return hay.includes(key)
  }).map((q) => {
    const u = uById.get(q.ref)
    return {
      id: q.id,
      pos: q.pos,
      cat: q.cat,
      level: q.level,
      q: q.q,
      asks: asksOf(q),
      ref: q.ref,
      pointCount: (q.points || []).length,
      unitTitle: u ? u.title : '',
      tags: u ? u.tags || [] : []
    }
  })
}

function question(id) {
  const q = qById.get(id)
  if (!q) throw fail(`题目不存在：${id}`, 404)
  const u = uById.get(q.ref)
  return {
    ...questions(q.pos, null, null).find((x) => x.id === id),
    pointTags: (q.points || []).map((p) => p.tag),
    followUps: q.fq ? { hint: q.fq.hint, deep: q.fq.deep, edge: q.fq.edge } : {},
    unit: u
      ? { id: u.id, title: u.title, tags: u.tags, core: u.core, sample: u.sample, fail: u.fail, next: u.next }
      : null
  }
}

function searchKb(q, pos, limit = 5) {
  const key = norm(q)
  if (!key) return []
  const scored = []
  for (const u of US) {
    if (pos && u.pos !== pos) continue
    let score = 0
    if (norm(u.title).includes(key)) score += 10
    for (const t of u.tags || []) if (norm(t).includes(key)) score += 4
    for (const c of u.core || []) if (norm(c).includes(key)) score += 2
    if (score > 0) scored.push({ ...unitView(u), score })
  }
  scored.sort((a, b) => b.score - a.score)
  return scored.slice(0, Math.max(1, limit))
}

function meta() {
  return {
    version: KB.meta.version,
    dims: KB.dims,
    cats: KB.cats,
    positions: POS,
    stats: KB.meta.count
  }
}

/* ============================================================
   对外入口：与 axios 版本的 api 一一对应
   ============================================================ */
export const offlineApi = {
  login: async (payload) => login(payload),
  register: async (payload) => register(payload),
  me: async () => me(),
  logout: async () => logout(),

  meta: async () => meta(),
  searchKb: async (q, pos, limit = 5) => searchKb(q, pos, limit),
  units: async (pos) => units(pos),
  unit: async (id) => unit(id),

  questions: async (pos) => questions(pos),
  question: async (id) => question(id),

  start: async (payload) => start(payload),
  session: async (id) => session(id),
  answer: async (id, payload) => answer(id, payload),
  finish: async (id) => finish(id),
  report: async (id) => report(id),
  retrain: async (id, count = 4) => retrain(id, count),
  history: async (page = 0, size = 8) => history(page, size),
  remove: async (id) => remove(id),

  statsOverview: async () => statsOverview(),
  statsRadar: async () => statsRadar(),
  statsTrend: async (limit = 12) => statsTrend(limit),
  statsWeakness: async () => statsWeakness(),

  // 在线体验版没有多用户与服务端汇总，管理员接口给出明确提示而非静默失败
  adminOverview: async () => {
    throw fail('在线体验版不含多用户汇总，请使用可运行系统的管理员账号登录', 403)
  },
  adminSessions: async () => {
    throw fail('在线体验版不含多用户汇总，请使用可运行系统的管理员账号登录', 403)
  },
  adminSessionDetail: async () => {
    throw fail('在线体验版不含多用户汇总，请使用可运行系统的管理员账号登录', 403)
  },
  adminUsers: async () => {
    throw fail('在线体验版不含多用户管理，请使用可运行系统的管理员账号登录', 403)
  },

  // 面试官模式：离线版暂不提供反向引擎，明确提示而非静默失败
  interviewerStart: async () => {
    throw fail('在线体验版暂不含面试官模式，请使用可运行系统体验', 403)
  },
  interviewerAsk: async () => {
    throw fail('在线体验版暂不含面试官模式，请使用可运行系统体验', 403)
  },
  interviewerNext: async () => {
    throw fail('在线体验版暂不含面试官模式，请使用可运行系统体验', 403)
  },
  interviewerFinish: async () => {
    throw fail('在线体验版暂不含面试官模式，请使用可运行系统体验', 403)
  },

  // v1.9 新增模块：在线体验版给出明确提示而非静默失败
  mistakesSync: async () => {
    throw fail('在线体验版暂不含错题本，请使用可运行系统体验', 403)
  },
  mistakesList: async () => {
    throw fail('在线体验版暂不含错题本，请使用可运行系统体验', 403)
  },
  mistakesSummary: async () => {
    throw fail('在线体验版暂不含错题本，请使用可运行系统体验', 403)
  },
  mistakesMaster: async () => {
    throw fail('在线体验版暂不含错题本，请使用可运行系统体验', 403)
  },
  goalsSave: async () => {
    throw fail('在线体验版暂不含训练目标，请使用可运行系统体验', 403)
  },
  goalsList: async () => [],
  goalsProgress: async () => ({ goals: 0, achieved: 0, avgSessionsPct: 0 }),
  goalsDelete: async () => { throw fail('在线体验版暂不含训练目标', 403) },
  notesAdd: async () => { throw fail('在线体验版暂不含学习笔记', 403) },
  notesList: async () => ({ items: [], total: 0 }),
  notesDelete: async () => { throw fail('在线体验版暂不含学习笔记', 403) },
  checkin: async () => ({ today: '', checkedToday: false, already: true, streak: 0, total: 0, days: [] }),
  checkinStatus: async () => ({ today: '', checkedToday: false, already: true, streak: 0, total: 0, days: [] }),
  changePassword: async () => { throw fail('在线体验版暂不支持改密码', 403) },
  transcript: async () => { throw fail('在线体验版暂不含逐轮对话', 403) },
  exportCard: async () => { throw fail('在线体验版暂不含导出，请使用可运行系统体验', 403) },
  feedbackSubmit: async () => { throw fail('在线体验版暂不含反馈提交', 403) },
  adminFeedback: async () => { throw fail('在线体验版不含反馈管理', 403) },
  adminFeedbackHandle: async () => { throw fail('在线体验版不含反馈管理', 403) },
  adminUserStatus: async () => { throw fail('在线体验版不含账号治理', 403) },
  adminResetPassword: async () => { throw fail('在线体验版不含账号治理', 403) },
  adminAudit: async () => { throw fail('在线体验版不含审计日志', 403) },
  adminRemindGoal: async () => { throw fail('在线体验版不含目标督办', 403) },
  adminSessionsCsv: async () => { throw fail('在线体验版不含数据导出', 403) },
  adminUsersCsv: async () => { throw fail('在线体验版不含数据导出', 403) },
  myFeedback: async () => { throw fail('在线体验版暂不含反馈提交', 403) },
  adminDims: async () => { throw fail('在线体验版不含管理员汇总', 403) },
  adminGoals: async () => { throw fail('在线体验版不含管理员汇总', 403) },

  // 选岗追问：离线版用本地知识库 + 固定规则话术兜底
  adviceAsk: async (payload = {}) => {
    const q = String(payload?.question || '').trim()
    if (!q) throw fail('请输入你想追问的问题', 400)
    const pid = payload?.positionId
    if (!pid) {
      return {
        question: q,
        biz: payload?.biz || 'all',
        candidates: POS.slice(0, 3).map((p) => ({ id: p.id, name: p.name, fit: 60, times: 0, avg: 0 })),
        source: 'kb',
        answer: '在线体验版没有云端成绩：先从上面几个岗位各练一场建立基线，适配度排行会随成绩更新。'
      }
    }
    const p = pById.get(pid)
    if (!p) throw fail('未知岗位：' + pid, 400)
    const jd = (p.jd || []).slice(0, 4).join('、')
    const weight = Object.keys(p.weight || {}).length
    return {
      question: q,
      positionId: p.id,
      positionName: p.name,
      times: 0, avg: 0, best: 0, fit: 60, focusDims: [],
      source: 'kb',
      answer: `${p.name}：${jd ? '核心要求是 ' + jd + '。' : ''}评估覆盖 ${weight} 个能力维度。` +
        (/薪|钱/.test(q) ? `薪资区间 ${p.salary || '以招聘市场为准'}，适配度比薪资更值得先看。` :
          /准备|怎么|练/.test(q) ? '准备路径：先补薄弱维度的知识条目，再按权重最高的维度专项重练，最后全真模考一次对比分差。' :
          /难|好进|卷/.test(q) ? '难度因人而异：先用标准强度完整跑一场，拿真实数据说话。' :
          '建议聚焦三个问题：这个岗看重什么、我现在差在哪、下一步练什么。')
    }
  },

  // 离线版资料只支持改昵称
  updateProfile: async (payload = {}) => {
    const u = requireUser()
    const nick = String(payload?.nickname || '').trim()
    if (nick) {
      if (nick.length > 16) throw fail('昵称最多 16 个字', 400)
      u.nickname = nick
      save()
    }
    return userView(u)
  },

  resumeParse: async (file) => {
    const name = file?.name || 'resume'
    if (/\.docx$/i.test(name)) {
      throw fail('在线体验版不解压 .docx：请把简历正文粘贴到文本框，或改用完整版上传', 400)
    }
    if (/\.pdf$/i.test(name)) {
      throw fail('在线体验版不解析 PDF：请把简历正文粘贴到文本框，或改用完整版上传', 400)
    }
    if (!/\.(txt|md|csv)$/i.test(name)) {
      throw fail('在线体验版支持 .txt / .md，或直接粘贴正文', 400)
    }
    const text = await readFileText(file)
    return analyzeResume(text, name, file.size)
  },
  resumeText: async (text, fileName = '粘贴的文本') => analyzeResume(text, fileName, text.length)
}

/** 在线体验版没有后端进程，健康状态恒为可用。 */
export const offlinePing = async () => true

export default offlineApi
