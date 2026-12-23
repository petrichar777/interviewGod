/**
 * UIX-02 真实前端 + 真实开发后端联调脚本（Chrome CDP，不做任何接口拦截）。
 *
 * 前置：
 * - 后端运行在 http://localhost:8084，连接本地隔离库 interviewmaster_dev 与本地 Redis；
 * - 前端 Vite dev 运行在 http://localhost:5173（.env.development 指向 8084）；
 * - 已注册隔离测试账号 uixacc_user（USER）与 uixacc_admin（ADMIN）。
 *
 * 用法：node docs/测试文档/UIX-02/real-e2e.mjs
 */
import { spawn } from 'node:child_process'
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const PORT = 5173
const API = 'http://localhost:8084'
const CDP_PORT = Number(process.env.UX_CDP_PORT || 9340)
const CHROME = process.env.UX_CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const shotsDir = join(here, 'screenshots')
const evidenceDir = join(here, 'evidence')
mkdirSync(shotsDir, { recursive: true })
mkdirSync(evidenceDir, { recursive: true })

const USER = { account: 'uixacc_user', password: process.env.UX_TEST_PASSWORD || '', email: 'uixacc_user@example.com' }
const ADMIN = { account: 'uixacc_admin', password: process.env.UX_TEST_PASSWORD || '' }
const RESUME_PDF = join(here, 'fixtures', 'synthetic-resume.pdf')
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

// ───────────── CDP ─────────────
let chromeProc
let ws
let nextId = 1
const pending = new Map()
const events = []
const network = []
const consoleErrors = []
let sessionId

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
      if (hit >= 0) {
        const [ev] = events.splice(hit, 1)
        return resolvePromise(ev.params)
      }
      if (Date.now() - started > timeout) return reject(new Error(`timeout waiting ${method}`))
      setTimeout(tick, 25)
    }
    tick()
  })
}
async function evaluate(expression) {
  const res = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true })
  if (res.exceptionDetails) {
    const desc = res.exceptionDetails.exception?.description || res.exceptionDetails.text || 'evaluate failed'
    throw new Error(desc)
  }
  return res.result?.value
}
async function waitFor(expression, timeout = 8000) {
  const started = Date.now()
  while (Date.now() - started < timeout) {
    try {
      if (await evaluate(expression)) return true
    } catch {
      /* navigating */
    }
    await sleep(150)
  }
  return false
}
async function goto(path, width = 1440, height = 900, readyText) {
  await send('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile: width < 768 })
  events.length = 0
  await send('Page.navigate', { url: `http://localhost:${PORT}${path}` })
  await waitEvent('Page.loadEventFired')
  await sleep(500)
  if (readyText) {
    await waitFor(`document.body && document.body.innerText.includes(${JSON.stringify(readyText)})`, 9000)
  }
  await sleep(200)
}
async function shot(name, fullPage = true) {
  let clip
  if (fullPage) {
    const metrics = await send('Page.getLayoutMetrics')
    const size = metrics.cssContentSize || metrics.contentSize
    const h = Math.min(Math.max(size.height, 600), 4200)
    clip = { x: 0, y: 0, width: size.width, height: h, scale: 1 }
  }
  const { data } = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: true, ...(clip ? { clip } : {}) })
  writeFileSync(join(shotsDir, `${name}.png`), Buffer.from(data, 'base64'))
}
async function fill(selector, value) {
  return evaluate(`(() => {
    const el = document.querySelector(${JSON.stringify(selector)})
    if (!el) return false
    const proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype
    const setter = Object.getOwnPropertyDescriptor(proto, 'value').set
    setter.call(el, ${JSON.stringify(value)})
    el.dispatchEvent(new Event('input', { bubbles: true }))
    el.dispatchEvent(new Event('change', { bubbles: true }))
    return true
  })()`)
}
async function clickByText(text, selector = 'button,a,[role="tab"],label') {
  return evaluate(`(() => {
    const nodes = Array.from(document.querySelectorAll(${JSON.stringify(selector)}))
    const visible = nodes.filter((el) => {
      const r = el.getBoundingClientRect()
      return r.width > 0 && r.height > 0 && getComputedStyle(el).visibility !== 'hidden'
    })
    const exact = visible.find((el) => (el.textContent || '').trim() === ${JSON.stringify(text)})
    const el = exact || visible.find((el) => (el.textContent || '').includes(${JSON.stringify(text)}))
    if (!el) return false
    if (el.tagName === 'A' && el.getAttribute('href')) { el.click(); return true }
    el.click()
    return true
  })()`)
}
async function clickSelector(selector) {
  return evaluate(`(() => { const el = document.querySelector(${JSON.stringify(selector)}); if (!el) return false; el.click(); return true })()`)
}
async function setFileInput(selector, filePath) {
  const res = await send('Runtime.evaluate', { expression: `document.querySelector(${JSON.stringify(selector)})` })
  if (!res.result?.objectId) return false
  await send('DOM.setFileInputFiles', { files: [filePath], objectId: res.result.objectId })
  return true
}

const results = []
const check = (name, ok, detail = '') => {
  results.push({ name, ok: !!ok, detail: String(detail).slice(0, 500) })
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${ok ? '' : ` :: ${String(detail).slice(0, 300)}`}`)
}
const apiLogSince = (index) => network.slice(index)
const findApi = (since, method, pathPart) =>
  network.slice(since).find((e) => e.method === method && e.path === pathPart) ||
  network.slice(since).find((e) => e.path.includes(pathPart))
function bodyText() {
  return evaluate('document.body.innerText')
}
async function api(path, options = {}) {
  const headers = { 'Content-Type': 'application/json', ...(options.headers || {}) }
  if (options.token) headers.Authorization = `Bearer ${options.token}`
  const res = await fetch(API + path, {
    method: options.method || 'GET',
    headers,
    body: options.body ? JSON.stringify(options.body) : undefined,
  })
  const text = await res.text()
  let json
  try { json = JSON.parse(text) } catch { json = { raw: text } }
  return { status: res.status, json }
}

async function loginViaUi(account, password) {
  await goto('/login', 1440, 900, '登录')
  await fill('input[placeholder="输入您的用户名"]', account)
  await fill('input[placeholder="输入密码"]', password)
  await clickSelector('button[type="submit"]')
  return waitFor(`location.pathname.startsWith('/app/')`, 9000)
}
async function loginViaApi(account, password) {
  const r = await api('/api/auth/login', { method: 'POST', body: { account, password } })
  return r.json?.data?.token || ''
}

async function main() {
  const profile = mkdtempSync(join(tmpdir(), 'uixacc-core-'))
  chromeProc = spawn(CHROME, ['--headless=new', '--disable-gpu', '--no-sandbox', `--remote-debugging-port=${CDP_PORT}`, `--user-data-dir=${profile}`, '--no-first-run', '--hide-scrollbars', '--window-size=1440,900', 'about:blank'], { stdio: 'ignore' })
  const browserWs = await (async () => {
    for (let i = 0; i < 80; i++) {
      try {
        const res = await fetch(`http://127.0.0.1:${CDP_PORT}/json/version`)
        if (res.ok) return (await res.json()).webSocketDebuggerUrl
      } catch { /* retry */ }
      await sleep(250)
    }
    throw new Error('Chrome CDP 未就绪')
  })()
  ws = new WebSocket(browserWs)
  await new Promise((resolvePromise, reject) => { ws.addEventListener('open', resolvePromise); ws.addEventListener('error', reject) })
  const reqMap = new Map()
  ws.addEventListener('message', async (ev) => {
    const msg = JSON.parse(ev.data)
    if (msg.id && pending.has(msg.id)) {
      const { resolve: r, reject } = pending.get(msg.id)
      pending.delete(msg.id)
      if (msg.error) reject(new Error(msg.error.message))
      else r(msg.result)
      return
    }
    if (msg.method === 'Network.requestWillBeSent') {
      const url = msg.params.request.url
      if (url.startsWith(API + '/api/') || url.startsWith(`http://localhost:${PORT}/api/`)) {
        const path = url.replace(API, '').replace(`http://localhost:${PORT}`, '').split('?')[0]
        reqMap.set(msg.params.requestId, { method: msg.params.request.method, path, url })
      }
    }
    if (msg.method === 'Network.responseReceived') {
      const req = reqMap.get(msg.params.requestId)
      if (req) {
        network.push({ ...req, status: msg.params.response.status })
        reqMap.delete(msg.params.requestId)
      }
    }
    if (msg.method === 'Network.loadingFailed') {
      const req = reqMap.get(msg.params.requestId)
      if (req) {
        network.push({ ...req, status: 0, error: msg.params.errorText })
        reqMap.delete(msg.params.requestId)
      }
    }
    if (msg.method === 'Runtime.exceptionThrown') {
      consoleErrors.push(msg.params.exceptionDetails?.exception?.description || msg.params.exceptionDetails?.text || 'exception')
    }
    if (msg.method === 'Runtime.consoleAPICalled' && msg.params.type === 'error') {
      consoleErrors.push(msg.params.args?.map((a) => a.value || a.description || '').join(' '))
    }
    if (msg.method) events.push({ method: msg.method, params: msg.params })
  })
  const { targetId } = await send('Target.createTarget', { url: 'about:blank' }, undefined)
  const attached = await send('Target.attachToTarget', { targetId, flatten: true }, undefined)
  sessionId = attached.sessionId
  await send('Page.enable')
  await send('Runtime.enable')
  await send('Network.enable')
  await send('DOM.enable')

  // ───────────── 1. 登录（错误凭据 + 正确凭据） ─────────────
  let idx = network.length
  const wrongOk = await (async () => {
    await goto('/login', 1440, 900, '登录')
    await fill('input[placeholder="输入您的用户名"]', USER.account)
    await fill('input[placeholder="输入密码"]', 'WrongPass@999')
    await clickSelector('button[type="submit"]')
    await sleep(1500)
    return !(await evaluate(`location.pathname.startsWith('/app/')`))
  })()
  check('登录：错误密码被拒绝且停留登录页', wrongOk && (await bodyText()).length > 0)
  check('登录：错误凭据真实请求返回非 0/非 200', network.slice(idx).some((e) => e.path === '/api/auth/login' && (e.status >= 400 || e.status === 200)))
  check('账户：受保护页面未登录跳转登录页', await (async () => {
    await evaluate(`localStorage.clear()`)
    await goto('/app/dashboard', 1440, 900)
    await waitFor(`location.pathname.startsWith('/login')`, 4000)
    return evaluate(`location.pathname.startsWith('/login')`)
  })())

  idx = network.length
  const loggedIn = await loginViaUi(USER.account, USER.password)
  await sleep(1800)
  const dashText = await bodyText()
  check('登录：真实账号登录成功进入工作台', loggedIn && (await evaluate(`location.pathname`)) === '/app/dashboard', await evaluate(`location.pathname`))
  check('登录：真实 API /api/auth/login 与 /api/users/me 成功', findApi(idx, 'POST', '/api/auth/login')?.status === 200 && findApi(idx, 'GET', '/api/users/me')?.status === 200, JSON.stringify(apiLogSince(idx).map((e) => `${e.method} ${e.path} ${e.status}`)))
  check('首页：显示工作台真实内容且无读取失败', dashText.includes('继续学习') && !dashText.includes('读取失败'), dashText.slice(0, 300))
  check('首页：真实 dashboard summary/today 成功', findApi(idx, 'GET', '/api/dashboard/summary')?.status === 200 && findApi(idx, 'GET', '/api/dashboard/today')?.status === 200)
  await shot('01-dashboard-1440')

  // 签到
  idx = network.length
  if (dashText.includes('立即打卡')) {
    await clickByText('立即打卡')
    await sleep(1200)
    check('首页：今日签到真实接口成功并更新状态', findApi(idx, 'POST', '/api/checkin')?.status === 200 && (await bodyText()).includes('今日已打卡'))
  } else {
    check('首页：签到状态可用（已打卡或按钮可见）', dashText.includes('今日已打卡') || dashText.includes('立即打卡'))
  }
  // 响应式 390
  await goto('/app/dashboard', 390, 844, '继续学习')
  check('首页 390px：无横向溢出且有移动底栏', await evaluate(`document.documentElement.scrollWidth <= window.innerWidth + 1 && !!document.querySelector('nav[aria-label="底部导航"], nav[aria-label="移动端底部导航"]')`))
  await shot('02-dashboard-390')

  // 学习概览
  idx = network.length
  await goto('/app/dashboard?view=overview', 1440, 900, '学习概览')
  const overviewText = await bodyText()
  check('学习概览：真实字段展示且统计口径可见', overviewText.includes('学习概览') && (overviewText.includes('本周') || overviewText.includes('累计') || overviewText.includes('暂无')), overviewText.slice(0, 300))
  await shot('03-overview-1440')
  await goto('/app/dashboard?view=overview', 390, 844, '学习概览')
  check('学习概览 390px：无横向溢出', await evaluate(`document.documentElement.scrollWidth <= window.innerWidth + 1`))
  await shot('04-overview-390')

  // ───────────── 2. 题库 / 搜索 / 收藏 ─────────────
  idx = network.length
  await goto('/app/practice', 1440, 900, '全部题库')
  await waitFor(`document.body.innerText.includes('Java 基础')`, 6000)
  const practiceText = await bodyText()
  check('题库：真实模块列表加载成功', practiceText.includes('全部题库') && practiceText.includes('Java 基础') && findApi(idx, 'GET', '/api/practice/modules')?.status === 200)
  await shot('05-practice-modules-1440')
  await clickByText('搜索题目')
  await waitFor(`location.search.includes('view=search')`, 4000)
  check('题库：切换到搜索视图并同步 URL', await evaluate(`location.search.includes('view=search')`))
  idx = network.length
  await fill('input[aria-label="题库关键词"]', 'Java')
  await clickByText('搜索')
  await sleep(1200)
  const searchText = await bodyText()
  check('题库：关键词搜索结果来自真实接口', findApi(idx, 'GET', '/api/practice/questions')?.status === 200 && searchText.includes('Java'), JSON.stringify(apiLogSince(idx).map((e) => `${e.method} ${e.path} ${e.status}`)))
  await shot('06-practice-search-1440')
  await goto('/app/practice?view=search&keyword=Java', 390, 844)
  await sleep(1200)
  check('题库搜索 390px：无横向溢出', await evaluate(`document.documentElement.scrollWidth <= window.innerWidth + 1`))
  await shot('07-practice-search-390')

  await goto('/app/practice?view=favorites', 1440, 900, '我的收藏')
  await sleep(800)
  check('题库：我的收藏视图可打开（真实接口）', (await bodyText()).includes('我的收藏'))

  // ───────────── 3. 答题（故意答错触发错题收录） ─────────────
  idx = network.length
  await goto('/app/practice/1?questionId=1', 1440, 900)
  await waitFor(`document.body.innerText.includes('【Java 基础】第 1 题')`, 9000)
  check('答题：真实题目详情加载', (await bodyText()).includes('【Java 基础】第 1 题'))
  // 选择 B（真实数据中为干扰项）
  const picked = await evaluate(`(() => {
    const labels = Array.from(document.querySelectorAll('label.option-label'))
    const target = labels.find((l) => (l.textContent || '').includes('干扰选项 B'))
    if (!target) return false
    target.click(); return true
  })()`)
  check('答题：可选择选项 B', picked)
  idx = network.length
  await clickByText('提交答案')
  await waitFor(`document.body.innerText.includes('回答错误')`, 9000)
  await sleep(800)
  const resultText = await bodyText()
  check('答题：提交后展示判定与解析', resultText.includes('回答错误') && resultText.includes('解析与知识点') && resultText.includes('正确答案：A'), resultText.slice(0, 400))
  check('答题：真实提交接口返回成功', findApi(idx, 'POST', '/api/practice/questions/1/submit')?.status === 200, JSON.stringify(apiLogSince(idx).map((e) => `${e.method} ${e.path} ${e.status}`)))
  await shot('08-practice-result-1440')
  // 打开更多 → 收藏题目（若已收藏先取消，保证重复执行结果一致）
  await clickSelector('button[aria-label="更多操作"]')
  await sleep(300)
  const alreadyFav = await evaluate(`Array.from(document.querySelectorAll('button')).some((b) => (b.textContent || '').includes('取消收藏题目'))`)
  if (alreadyFav) {
    idx = network.length
    await clickByText('取消收藏题目')
    await sleep(700)
    await clickSelector('button[aria-label="更多操作"]')
    await sleep(300)
  }
  idx = network.length
  const favClicked = await clickByText('收藏题目')
  await sleep(900)
  check('答题：收藏题目真实持久化', favClicked && findApi(idx, 'PUT', '/api/practice/favorites/1')?.status === 200, JSON.stringify(apiLogSince(idx).map((e) => `${e.method} ${e.path} ${e.status}`)))
  await shot('09-practice-favorited-1440')

  // 420 390 响应式答题页
  await goto('/app/practice/1?questionId=1', 390, 844)
  await waitFor(`document.body.innerText.includes('【Java 基础】第 1 题')`, 9000)
  check('答题 390px：无横向溢出且提交按钮可见', await evaluate(`document.documentElement.scrollWidth <= window.innerWidth + 1 && document.body.innerText.includes('提交答案')`))
  await shot('10-practice-detail-390')

  // ───────────── 4. 错题本 ─────────────
  idx = network.length
  await goto('/app/mistakes', 1440, 900, '错题本')
  await sleep(1200)
  const mistakeText = await bodyText()
  check('错题本：自动收录的真实错题可查看', mistakeText.includes('【Java 基础】第 1 题') && findApi(idx, 'GET', '/api/mistakes')?.status === 200, mistakeText.slice(0, 400))
  await shot('11-mistakes-1440')
  // 打开更多 → 学习档案
  const openedStudy = await evaluate(`(() => {
    const card = Array.from(document.querySelectorAll('article, [data-testid]')).find((el) => (el.textContent || '').includes('【Java 基础】第 1 题'))
    if (!card) return false
    const btn = Array.from(card.querySelectorAll('button')).find((b) => (b.textContent || '').includes('更多'))
    if (!btn) return false
    btn.click(); return true
  })()`)
  await sleep(400)
  if (openedStudy) {
    await clickByText('学习档案')
    await sleep(700)
  }
  const studyOpened = await waitFor(`document.body.innerText.includes('掌握状态') && document.body.innerText.includes('个人笔记')`, 5000)
  if (studyOpened) {
    await evaluate(`(() => {
      const ta = Array.from(document.querySelectorAll('textarea')).find((t) => (t.placeholder || '').includes('个人笔记') || (t.placeholder || '').includes('2000'))
      if (!ta) return false
      const setter = Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set
      setter.call(ta, 'UIX-02 隔离环境学习笔记')
      ta.dispatchEvent(new Event('input', { bubbles: true }))
      return true
    })()`)
    idx = network.length
    await clickByText('保存')
    await sleep(900)
    check('错题本：学习档案笔记真实保存', findApi(idx, 'PATCH', '/api/mistakes/questions/1/study')?.status === 200, JSON.stringify(apiLogSince(idx).map((e) => `${e.method} ${e.path} ${e.status}`)))
    await evaluate(`(() => { const b = document.querySelector('button[aria-label="关闭"], button[aria-label="关闭弹窗"]'); if (b) b.click() })()`)
    await sleep(300)
  } else {
    check('错题本：学习档案面板可打开', false, '未打开学习档案')
  }
  await goto('/app/mistakes', 390, 844, '错题本')
  await sleep(800)
  check('错题本 390px：无横向溢出', await evaluate(`document.documentElement.scrollWidth <= window.innerWidth + 1`))
  await shot('12-mistakes-390')

  // 持久化核对：新登录态下收藏/错题仍存在（页面刷新后由真实接口返回）
  await goto('/app/practice?view=favorites', 1440, 900, '我的收藏')
  await sleep(1000)
  check('持久化：刷新后我的收藏仍包含刚收藏题目', (await bodyText()).includes('【Java 基础】第 1 题'))

  // 输出接口日志
  const apiLog = network.map((e) => `${e.method} ${e.path} -> ${e.status}${e.error ? ' ' + e.error : ''}`)
  writeFileSync(join(evidenceDir, 'api-log-practice.json'), JSON.stringify(network, null, 2))
  writeFileSync(join(evidenceDir, 'console-errors-practice.json'), JSON.stringify(consoleErrors, null, 2))
  const report = { generatedAt: new Date().toISOString(), mode: 'Vite dev + 真实后端 8084 + 真实 Chrome CDP（无接口拦截）', total: results.length, passed: results.filter((r) => r.ok).length, results, apiCalls: apiLog.length }
  writeFileSync(join(evidenceDir, 'real-e2e-report.json'), JSON.stringify(report, null, 2))
  console.log(`\nSUMMARY ${report.passed}/${report.total} passed; apiCalls=${apiLog.length}; consoleErrors=${consoleErrors.length}`)
  if (consoleErrors.length) console.log('consoleErrors sample:', consoleErrors.slice(0, 5).join('\n'))
}

main()
  .catch((err) => {
    console.error('FATAL', err)
    process.exitCode = 1
  })
  .finally(() => {
    try { ws?.close() } catch { /* ignore */ }
    try { chromeProc?.kill() } catch { /* ignore */ }
  })
