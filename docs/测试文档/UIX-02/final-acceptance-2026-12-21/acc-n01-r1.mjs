/**
 * UIX-02 独立验收 REG-03（N01-R1）：收藏页越界页码竞态与取消最后一项收藏后切换视图。
 * 真实隔离后端 + 真实前端；通过 Chrome CDP Fetch 挂起本地测试请求制造可控时序（仅测试环境）。
 */
import { spawn } from 'node:child_process'
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const PORT = 5173
const API = 'http://localhost:8084'
const CDP_PORT = Number(process.env.UX_CDP_PORT || 9353)
const CHROME = process.env.UX_CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const shotsDir = join(here, 'screenshots')
const evidenceDir = join(here, 'evidence')
mkdirSync(shotsDir, { recursive: true })
mkdirSync(evidenceDir, { recursive: true })
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
const USER = { account: 'uixacc_user', password: process.env.UX_TEST_PASSWORD || '' }

const results = []
const check = (name, ok, detail = '') => {
  results.push({ name, ok: !!ok, detail: String(detail).slice(0, 700) })
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${ok ? '' : ` :: ${String(detail).slice(0, 300)}`}`)
}

let chromeProc, ws, sessionId
let nextId = 1
const pending = new Map()
const events = []
const network = []
let fetchRules = []
function send(method, params = {}, sid) {
  const id = nextId++
  return new Promise((resolvePromise, reject) => {
    pending.set(id, { resolve: resolvePromise, reject })
    ws.send(JSON.stringify({ id, method, params, sessionId: sid || sessionId }))
  })
}
function waitEvent(method, predicate = () => true, timeout = 15000) {
  return new Promise((resolvePromise, reject) => {
    const started = Date.now()
    const tick = () => {
      const hit = events.findIndex((e) => e.method === method && predicate(e.params))
      if (hit >= 0) { const [ev] = events.splice(hit, 1); return resolvePromise(ev.params) }
      if (Date.now() - started > timeout) return reject(new Error(`timeout waiting ${method}`))
      setTimeout(tick, 25)
    }
    tick()
  })
}
async function evaluate(expression) {
  const res = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true })
  if (res.exceptionDetails) throw new Error(res.exceptionDetails.exception?.description || res.exceptionDetails.text || 'evaluate failed')
  return res.result?.value
}
async function waitFor(expression, timeout = 8000) {
  const started = Date.now()
  while (Date.now() - started < timeout) {
    try { if (await evaluate(expression)) return true } catch { /* navigating */ }
    await sleep(120)
  }
  return false
}
async function goto(path, readyText, timeout = 9000) {
  events.length = 0
  await send('Page.navigate', { url: `http://localhost:${PORT}${path}` })
  await waitEvent('Page.loadEventFired')
  await sleep(400)
  if (readyText) await waitFor(`document.body && document.body.innerText.includes(${JSON.stringify(readyText)})`, timeout)
  await sleep(200)
}
async function shot(name) {
  const metrics = await send('Page.getLayoutMetrics')
  const size = metrics.cssContentSize || metrics.contentSize
  const clip = { x: 0, y: 0, width: size.width, height: Math.min(Math.max(size.height, 600), 4200), scale: 1 }
  const { data } = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: true, clip })
  writeFileSync(join(shotsDir, `${name}.png`), Buffer.from(data, 'base64'))
}
const bodyText = () => evaluate('document.body.innerText')
async function clickByText(text, selector = 'button,a,[role="tab"],label') {
  return evaluate(`(() => {
    const nodes = Array.from(document.querySelectorAll(${JSON.stringify(selector)}))
    const visible = nodes.filter((el) => { const r = el.getBoundingClientRect(); return r.width > 0 && r.height > 0 && !el.disabled && getComputedStyle(el).visibility !== 'hidden' })
    const exact = visible.find((el) => (el.textContent || '').trim() === ${JSON.stringify(text)})
    const el = exact || visible.find((el) => (el.textContent || '').includes(${JSON.stringify(text)}))
    if (!el) return false
    el.click(); return true
  })()`)
}
async function fill(selector, value) {
  return evaluate(`(() => {
    const el = document.querySelector(${JSON.stringify(selector)})
    if (!el) return false
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(el, ${JSON.stringify(value)})
    el.dispatchEvent(new Event('input', { bubbles: true }))
    return true
  })()`)
}
async function loginUi(account, password) {
  await goto('/login', '登录')
  await fill('input[placeholder="输入您的用户名"]', account)
  await fill('input[placeholder="输入密码"]', password)
  await evaluate(`document.querySelector('button[type="submit"]').click()`)
  return waitFor(`location.pathname.startsWith('/app/')`, 9000)
}
async function apiPut(path, method = 'PUT') {
  const r = await fetch(API + path, { method, headers: { Authorization: `Bearer ${await evaluate("localStorage.getItem('im_token') || ''")}`, 'Content-Type': 'application/json' } })
  return r.status
}

async function holdFetch(pattern) {
  const rule = { pattern, paused: [] }
  fetchRules.push(rule)
  await send('Fetch.enable', { patterns: [{ urlPattern: pattern, requestStage: 'Request' }] })
  return rule
}
async function release(rule, continueAll = true) {
  const items = rule.paused.splice(0)
  for (const requestId of items) {
    if (continueAll) await send('Fetch.continueRequest', { requestId }).catch(() => {})
  }
  return items.length
}
async function clearFetch() {
  fetchRules = []
  await send('Fetch.disable').catch(() => {})
}

async function main() {
  const profile = mkdtempSync(join(tmpdir(), 'uixacc-n01-'))
  chromeProc = spawn(CHROME, ['--headless=new', '--disable-gpu', '--no-sandbox', `--remote-debugging-port=${CDP_PORT}`, `--user-data-dir=${profile}`, '--no-first-run', '--hide-scrollbars', '--window-size=1440,900', 'about:blank'], { stdio: 'ignore' })
  const browserWs = await (async () => {
    for (let i = 0; i < 80; i++) {
      try { const r = await fetch(`http://127.0.0.1:${CDP_PORT}/json/version`); if (r.ok) return (await r.json()).webSocketDebuggerUrl } catch { /* retry */ }
      await sleep(250)
    }
    throw new Error('Chrome CDP 未就绪')
  })()
  ws = new WebSocket(browserWs)
  await new Promise((res, rej) => { ws.addEventListener('open', res); ws.addEventListener('error', rej) })
  ws.addEventListener('message', (ev) => {
    const msg = JSON.parse(ev.data)
    if (msg.id && pending.has(msg.id)) {
      const { resolve: r, reject } = pending.get(msg.id)
      pending.delete(msg.id)
      if (msg.error) reject(new Error(msg.error.message)); else r(msg.result)
      return
    }
    if (msg.method === 'Fetch.requestPaused') {
      const { requestId, request } = msg.params
      const rule = fetchRules.find((rr) => request.url.includes(rr.pattern.replace(/\*/g, '')))
      if (rule) { rule.paused.push(requestId); return }
      send('Fetch.continueRequest', { requestId }).catch(() => {})
      return
    }
    if (msg.method === 'Network.requestWillBeSent') {
      const url = msg.params.request.url
      if (url.startsWith(API + '/api/')) {
        const path = url.replace(API, '').split('?')[0]
        network.push({ t: Date.now(), method: msg.params.request.method, path, query: url.includes('?') ? url.split('?')[1] : '' })
      }
    }
    if (msg.method) events.push({ method: msg.method, params: msg.params })
  })
  const { targetId } = await send('Target.createTarget', { url: 'about:blank' }, undefined)
  const attached = await send('Target.attachToTarget', { targetId, flatten: true }, undefined)
  sessionId = attached.sessionId
  await send('Page.enable'); await send('Runtime.enable'); await send('Network.enable'); await send('DOM.enable')
  await evaluate('try { localStorage.clear() } catch (e) {}')

  check('前置：uixacc_user UI 登录成功', await loginUi(USER.account, USER.password))
  // 确保恰好 1 条收藏（q1）
  await apiPut('/api/practice/favorites/1', 'PUT')
  const favCount = await evaluate(`fetch('http://localhost:8084/api/practice/favorites?page=1&size=10', { headers: { Authorization: 'Bearer ' + (localStorage.getItem('im_token') || '') } }).then(r => r.json()).then(j => j.data.total)`)
  check('前置：隔离测试账号收藏数量为 1（越界页 3 必然越界）', favCount === 1, `favCount=${favCount}`)

  // (1) 停留收藏视图：越界页码正常校正
  network.length = 0
  await goto('/app/practice?view=favorites&favoritePage=3', '我的收藏')
  await waitFor(`location.search.includes('favoritePage=1')`, 6000)
  await sleep(900)
  const corrected = await evaluate(`({ search: location.search, text: document.body.innerText })`)
  const favCalls1 = network.filter((e) => e.method === 'GET' && e.path === '/api/practice/favorites')
  check('REG-03(停留收藏)：越界 favoritePage=3 自动校正为 1 并展示收藏题', corrected.search.includes('view=favorites') && corrected.search.includes('favoritePage=1') && corrected.text.includes('第 1 题'), `search=${corrected.search} calls=${JSON.stringify(favCalls1.map((c) => c.query))}`)
  await shot('acc-60-n01r1-corrected')

  // (2) 首次深链越界页请求挂起 → 切搜索视图 → 旧响应返回不得拉回
  network.length = 0
  const rule2 = await holdFetch('*api/practice/favorites*')
  events.length = 0
  await send('Page.navigate', { url: `http://localhost:${PORT}/app/practice?view=favorites&favoritePage=3` })
  await waitEvent('Page.loadEventFired')
  for (let i = 0; i < 60 && rule2.paused.length === 0; i++) await sleep(100)
  const held2 = rule2.paused.length
  // 挂起期间切到搜索题目
  const switched2 = await clickByText('搜索题目', '[role="tab"],button')
  await waitFor(`location.search.includes('view=search') && !!document.querySelector('input[aria-label="题库关键词"]')`, 4000)
  const beforeRelease = await evaluate(`({ search: location.search, input: !!document.querySelector('input[aria-label="题库关键词"]') })`)
  // 释放迟到的收藏响应
  const released2 = await release(rule2)
  await clearFetch()
  await sleep(1500)
  const afterRelease2 = await evaluate(`({ search: location.search, input: !!document.querySelector('input[aria-label="题库关键词"]'), text: document.body.innerText })`)
  const favCalls2 = network.filter((e) => e.method === 'GET' && e.path === '/api/practice/favorites')
  check('REG-03(N01-R1)：越界收藏请求挂起期间切搜索，旧响应返回后 URL 仍为 view=search 不被拉回', held2 > 0 && switched2 && released2 > 0 && beforeRelease.search.includes('view=search') && afterRelease2.search.includes('view=search') && !afterRelease2.search.includes('favoritePage'), `held=${held2} released=${released2} before=${beforeRelease.search} after=${afterRelease2.search}`)
  check('REG-03(N01-R1)：旧响应返回后不补发越界校正请求、搜索视图保持可用', favCalls2.length === 1 && afterRelease2.input === true, `favCalls=${JSON.stringify(favCalls2.map((c) => c.query))} input=${afterRelease2.input}`)
  await shot('acc-61-n01r1-search-after-stale-favorites')

  // (2b) 变体：切全部题库
  network.length = 0
  const rule3 = await holdFetch('*api/practice/favorites*')
  events.length = 0
  await send('Page.navigate', { url: `http://localhost:${PORT}/app/practice?view=favorites&favoritePage=3` })
  await waitEvent('Page.loadEventFired')
  for (let i = 0; i < 60 && rule3.paused.length === 0; i++) await sleep(100)
  const held3 = rule3.paused.length
  const allClicked = await clickByText('全部题库', '[role="tab"],button')
  await waitFor(`location.search === '' || !location.search.includes('view=')`, 4000)
  await release(rule3)
  await clearFetch()
  await sleep(1500)
  const afterAll = await evaluate(`({ search: location.search, path: location.pathname, text: document.body.innerText })`)
  check('REG-03(N01-R1)：越界收藏挂起期间切全部题库，旧响应返回后仍停留全部题库', held3 > 0 && allClicked && !afterAll.search.includes('view=favorites') && afterAll.path === '/app/practice' && afterAll.text.includes('全部题库'), `held=${held3} after=${afterAll.path}${afterAll.search}`)

  // (3) 取消最后一项收藏（DELETE 挂起）→ 切全部题库 → 释放响应 → 不拉回收藏、不重复刷新
  await goto('/app/practice?view=favorites', '我的收藏')
  await waitFor(`document.body.innerText.includes('第 1 题')`, 6000)
  await sleep(600)
  network.length = 0
  const rule4 = await holdFetch('*api/practice/favorites/1*')
  // 标记点击时刻
  const beforeRemove = { t: Date.now(), search: await evaluate('location.search') }
  const removeClicked = await clickByText('取消收藏', 'button')
  for (let i = 0; i < 40 && rule4.paused.length === 0; i++) await sleep(50)
  const held4 = rule4.paused.length
  const tClickAll = Date.now()
  const allClicked4 = await clickByText('全部题库', '[role="tab"],button')
  await waitFor(`!location.search.includes('view=favorites')`, 4000)
  const stateWhilePending = await evaluate(`({ search: location.search, path: location.pathname })`)
  await sleep(400)
  const released4 = await release(rule4)
  const tRelease = Date.now()
  await clearFetch()
  await sleep(1800)
  const final4 = await evaluate(`({ search: location.search, path: location.pathname, text: document.body.innerText })`)
  const seq4 = network.map((e) => `${e.method} ${e.path}${e.query ? '?' + e.query : ''} @${e.t - beforeRemove.t}ms`)
  check('REG-03(取消最后一项收藏)：DELETE 挂起期间切全部题库，待删除完成后仍停留全部题库不回收藏视图', removeClicked && held4 > 0 && released4 > 0 && allClicked4 && stateWhilePending.path === '/app/practice' && final4.path === '/app/practice' && !final4.search.includes('view=favorites') && !final4.search.includes('favoritePage'), `held=${held4} released=${released4} pending=${stateWhilePending.path}${stateWhilePending.search} final=${final4.path}${final4.search} dt=${tRelease - beforeRemove.t}ms`)
  const favGetAfterNav = network.filter((e) => e.method === 'GET' && e.path === '/api/practice/favorites' && e.t > tClickAll)
  check('REG-03(取消最后一项收藏)：切换后不再补发收藏刷新请求覆盖当前视图', favGetAfterNav.length === 0, `seq=${JSON.stringify(seq4)}`)
  check('REG-03(取消最后一项收藏)：删除请求确已发出且列表切回全部题库', network.some((e) => e.method === 'DELETE' && e.path === '/api/practice/favorites/1') && final4.text.includes('Java 基础'), `seq=${JSON.stringify(seq4)}`)
  await shot('acc-62-n01r1-all-after-unfavorite')

  // 清理：恢复 q1 收藏
  const restored = await apiPut('/api/practice/favorites/1', 'PUT')
  writeFileSync(join(evidenceDir, 'n01r1-report.json'), JSON.stringify({
    generatedAt: new Date().toISOString(),
    mode: 'Vite dev + 真实后端 8084 + 真实 Chrome CDP；使用 Fetch 挂起真实请求制造可控时序（仅本地测试环境）',
    restoredFavoriteStatus: restored, total: results.length, passed: results.filter((r) => r.ok).length, results,
  }, null, 2))
  console.log(`\nSUMMARY ${results.filter((r) => r.ok).length}/${results.length} passed`)
}

main().catch((e) => { console.error('FATAL', e); process.exitCode = 1 }).finally(() => {
  try { ws?.close() } catch { /* ignore */ }
  try { chromeProc?.kill() } catch { /* ignore */ }
})
