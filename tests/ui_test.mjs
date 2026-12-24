/**
 * 发布前 UI 走查：用无头 Edge 逐页截图并捕获 JS 异常/console error。
 * 用法：node ui_test.mjs http://127.0.0.1:18080/ <输出前缀>
 */
import { spawn } from 'node:child_process'
import { writeFileSync, mkdtempSync, mkdirSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

const BASE = process.env.BASE || process.argv[2] || 'http://127.0.0.1:18080/'
// 默认写到当前目录的 _qa/ 下：脚本不再绑定某台机器的绝对路径，换电脑可直接复现
const PREFIX = process.argv[3] || new URL('./_qa/ui', import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, '$1')
mkdirSync(PREFIX.replace(/[^\\/]+$/, ''), { recursive: true })
const EDGE = 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe'
const PORT = 9366
const sleep = (ms) => new Promise(r => setTimeout(r, ms))

const proc = spawn(EDGE, [
  '--headless=new', `--remote-debugging-port=${PORT}`,
  `--user-data-dir=${mkdtempSync(join(tmpdir(), 'mlrelease-'))}`,
  '--no-first-run', '--disable-gpu', '--hide-scrollbars', 'about:blank'
], { stdio: 'ignore' })

async function version() {
  for (let i = 0; i < 40; i++) {
    try { const r = await fetch(`http://127.0.0.1:${PORT}/json/version`); if (r.ok) return r.json() } catch {}
    await sleep(250)
  }
  throw new Error('无法连接 Edge 调试端口')
}

let seq = 0
const waiting = new Map()
const errors = []
let ws

function send(method, params = {}, sessionId) {
  const id = ++seq
  return new Promise((res, rej) => {
    waiting.set(id, { res, rej })
    ws.send(JSON.stringify({ id, method, params, sessionId }))
  })
}

try {
  const v = await version()
  ws = new WebSocket(v.webSocketDebuggerUrl)
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej })
  ws.onmessage = (e) => {
    const msg = JSON.parse(e.data)
    if (msg.id && waiting.has(msg.id)) {
      const { res, rej } = waiting.get(msg.id); waiting.delete(msg.id)
      msg.error ? rej(new Error(JSON.stringify(msg.error))) : res(msg.result)
      return
    }
    if (msg.method === 'Runtime.exceptionThrown') {
      const d = msg.params.exceptionDetails
      errors.push(`[异常] ${d.exception?.description || d.text}`)
    }
    if (msg.method === 'Runtime.consoleAPICalled' && msg.params.type === 'error') {
      errors.push(`[console] ${msg.params.args.map(a => a.value ?? a.description).join(' ')}`)
    }
    if (msg.method === 'Log.entryAdded' && msg.params.entry.level === 'error') {
      errors.push(`[log] ${msg.params.entry.text}`)
    }
  }
  const { targetId } = await send('Target.createTarget', { url: 'about:blank' })
  const { sessionId } = await send('Target.attachToTarget', { targetId, flatten: true })
  await send('Page.enable', {}, sessionId)
  await send('Runtime.enable', {}, sessionId)
  await send('Log.enable', {}, sessionId)
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 1000, deviceScaleFactor: 1, mobile: false }, sessionId)

  const ev = async (expr) => {
    const r = await send('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true }, sessionId)
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description || 'JS 执行失败')
    return r.result.value
  }
  const fill = (sel, val) => ev(`(() => {
    const el = document.querySelector(${JSON.stringify(sel)}); if (!el) return 0;
    const proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    Object.getOwnPropertyDescriptor(proto,'value').set.call(el, ${JSON.stringify(val)});
    el.dispatchEvent(new Event('input',{bubbles:true})); return 1
  })()`)
  const shot = async (name) => {
    const { data } = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false }, sessionId)
    writeFileSync(`${PREFIX}_${name}.png`, Buffer.from(data, 'base64'))
    return name
  }
  const goto = async (hash, name, wait = 1000) => {
    await ev(`location.hash = ${JSON.stringify(hash)}; 1`)
    await sleep(wait)
    const title = await ev('document.title')
    const bodyLen = await ev('document.body.innerText.length')
    await shot(name)
    return { name, hash, title, bodyLen }
  }

  const results = []
  await send('Page.navigate', { url: BASE }, sessionId)
  await sleep(2500)
  // 登录页（首次必定跳转）
  results.push({ name: '01_login', title: await ev('document.title'), bodyLen: await ev('document.body.innerText.length') })
  await shot('01_login')

  // 自动填入演示账号并登录
  const filled = await ev(`(() => {
    const u = document.querySelector('.auth input[autocomplete="username"], .auth input[type="text"]');
    const p = document.querySelector('.auth input[type="password"]');
    if (!u || !p) return false;
    const set = (el,v) => Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(el,v);
    set(u,'demo'); set(p,'123456');
    u.dispatchEvent(new Event('input',{bubbles:true})); p.dispatchEvent(new Event('input',{bubbles:true}));
    return true
  })()`)
  if (filled) {
    await ev(`document.querySelector('.auth form button[type="submit"]')?.click(); 1`)
    await sleep(2500)
  }
  results.push({ name: '02_home', title: await ev('document.title'), bodyLen: await ev('document.body.innerText.length') })
  await shot('02_home')

  for (const [hash, name] of [
    ['#/setup', '03_setup'],
    ['#/bank', '04_bank'],
    ['#/history', '05_history'],
    ['#/about', '06_about'],
    ['#/review', '07_review']
  ]) results.push(await goto(hash, name))

  // 评审页交互：点击五维观察项，验证分数会变化
  let scoreChanged = 'N/A'
  try {
    await ev(`location.hash='#/review'; 1`); await sleep(900)
    const before = await ev(`document.querySelector('.sp-total b')?.textContent`)
    await ev(`(() => { const b=document.querySelector('.observe-bar button'); b?.click(); return 1 })()`)
    await sleep(400)
    const after = await ev(`document.querySelector('.sp-total b')?.textContent`)
    scoreChanged = `${before} -> ${after}`
    await shot('08_review_interact')
  } catch (e) { scoreChanged = 'ERROR: ' + e.message }

  // 移动端布局检查
  await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 1, mobile: true }, sessionId)
  await ev(`location.hash='#/review'; 1`); await sleep(900)
  await shot('09_review_mobile')

  const lines = []
  lines.push('# 发布前 UI 走查报告')
  lines.push('')
  lines.push(`- 测试时间：${new Date().toLocaleString('zh-CN')}`)
  lines.push(`- 测试目标：${BASE}`)
  lines.push(`- 工具：无头 Edge + CDP 真实渲染截图`)
  lines.push('')
  lines.push('| 页面 | 路由 | 标题 | 正文字符数 | 截图 |')
  lines.push('|---|---|---|---|---|')
  for (const r of results) lines.push(`| ${r.name} | ${r.hash || '-'} | ${r.title || ''} | ${r.bodyLen ?? '-'} | ✅ |`)
  lines.push('')
  lines.push(`- 评审页动态评分交互：${scoreChanged}`)
  lines.push(`- JS 异常 / console error 数量：**${errors.length}**`)
  if (errors.length) errors.slice(0, 10).forEach(e => lines.push(`  - ${e}`))
  lines.push('')
  lines.push(`- 结论：${errors.length === 0 ? '✅ 页面无 JS 错误，走查通过' : '❌ 存在前端错误'}`)
  writeFileSync(`${PREFIX}_result.md`, lines.join('\n') + '\n', 'utf-8')
  console.log(lines.join('\n'))
} catch (e) {
  console.error('UI 测试失败:', e)
  process.exitCode = 1
} finally {
  try { ws?.close() } catch {}
  proc.kill()
}
