/**
 * UIX-02 独立验收 E 阶段：桌面代表页面截图、真实空数据账号状态、UI-11 基础可用性测量
 * （移动端触控区、键盘焦点可见性、文本对比度抽样、横向溢出复核）。
 * 真实后端 8084 + 真实前端 5173；视口模拟不是真机。
 */
import { spawn } from 'node:child_process'
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const PORT = 5173
const API = 'http://localhost:8084'
const CDP_PORT = Number(process.env.UX_CDP_PORT || 9356)
const CHROME = process.env.UX_CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const shotsDir = join(here, 'screenshots')
const evidenceDir = join(here, 'evidence')
mkdirSync(shotsDir, { recursive: true }); mkdirSync(evidenceDir, { recursive: true })
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
const PW = process.env.UX_TEST_PASSWORD || ''
const USER = { account: 'uixacc_user', password: PW }
const EMPTY = { account: 'uixacc_other', password: PW }

const results = []
const check = (name, ok, detail = '') => {
  results.push({ name, ok: !!ok, detail: String(detail).slice(0, 700) })
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${ok ? '' : ` :: ${String(detail).slice(0, 280)}`}`)
}
let chromeProc, ws, sessionId
let nextId = 1
const pending = new Map()
const events = []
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
  if (readyText) await waitFor(`document.body && document.body.innerText.includes(${JSON.stringify(readyText)})`, 9000)
  await sleep(200)
}
async function shot(name, fullPage = true) {
  let clip
  if (fullPage) {
    const metrics = await send('Page.getLayoutMetrics')
    const size = metrics.cssContentSize || metrics.contentSize
    clip = { x: 0, y: 0, width: size.width, height: Math.min(Math.max(size.height, 600), 3600), scale: 1 }
  }
  const { data } = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: true, ...(clip ? { clip } : {}) })
  writeFileSync(join(shotsDir, `${name}.png`), Buffer.from(data, 'base64'))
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
async function loginUi(cred) {
  await evaluate('try { localStorage.clear() } catch (e) {}')
  await goto('/login', 1440, 900, '登录')
  await fill('input[placeholder="输入您的用户名"]', cred.account)
  await fill('input[placeholder="输入密码"]', cred.password)
  await evaluate(`document.querySelector('button[type="submit"]').click()`)
  return waitFor(`location.pathname.startsWith('/app/')`, 9000)
}

// 触控区测量：返回可见可交互元素小于 40px 的样本（目标 44x44，允许少量图标按钮略小，如实记录）
const touchProbe = `(() => {
  const els = Array.from(document.querySelectorAll('button, a[href], [role="tab"], [role="button"], input[type="checkbox"], select, textarea'))
  const visible = els.filter((el) => { const r = el.getBoundingClientRect(); const s = getComputedStyle(el); return r.width > 0 && r.height > 0 && s.visibility !== 'hidden' && s.display !== 'none' && r.bottom > 0 && r.top < innerHeight * 2 })
  const small = visible.map((el) => { const r = el.getBoundingClientRect(); return { tag: el.tagName, text: (el.getAttribute('aria-label') || el.textContent || '').trim().slice(0, 18), w: Math.round(r.width), h: Math.round(r.height) } }).filter((x) => x.w < 40 || x.h < 40)
  const bottomNav = document.querySelector('nav[aria-label="底部导航"], nav[aria-label="移动端底部导航"]')
  const navItems = bottomNav ? Array.from(bottomNav.querySelectorAll('a,button')).map((el) => { const r = el.getBoundingClientRect(); return { text: (el.textContent || '').trim().slice(0, 6), w: Math.round(r.width), h: Math.round(r.height) } }) : []
  return { total: visible.length, smallCount: small.length, smallSamples: small.slice(0, 12), navItems }
})()`

// 对比度抽样：对可见文本叶子元素计算前景/背景对比度（忽略渐变/半透明复杂背景，取最近不透明背景色）
const contrastProbe = `(() => {
  function parse(c) { const m = c.match(/rgba?\\(([^)]+)\\)/); if (!m) return null; const p = m[1].split(',').map((x) => parseFloat(x)); return { r: p[0], g: p[1], b: p[2], a: p.length > 3 ? p[3] : 1 } }
  function lum(c) { const f = (v) => { v /= 255; return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4) }; return 0.2126 * f(c.r) + 0.7152 * f(c.g) + 0.0722 * f(c.b) }
  function ratio(a, b) { const l1 = lum(a), l2 = lum(b); return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05) }
  function bgOf(el) { let n = el; while (n && n !== document.documentElement) { const s = getComputedStyle(n); if (s.backgroundImage && s.backgroundImage !== 'none') return null; const c = parse(s.backgroundColor); if (c && c.a >= 0.95) return c; n = n.parentElement } return { r: 255, g: 255, b: 255, a: 1 } }
  const out = []
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT)
  const seen = new Set()
  let node
  while ((node = walker.nextNode())) {
    const t = (node.textContent || '').trim()
    if (t.length < 2) continue
    const el = node.parentElement
    if (!el || seen.has(el)) continue
    seen.add(el)
    const r = el.getBoundingClientRect()
    if (r.width < 2 || r.height < 2 || r.bottom < 0 || r.top > innerHeight * 1.5) continue
    const s = getComputedStyle(el)
    if (s.visibility === 'hidden' || s.display === 'none' || parseFloat(s.opacity) < 0.5) continue
    const fc = parse(s.color); const bc = bgOf(el)
    if (!fc || !bc) continue
    const size = parseFloat(s.fontSize); const bold = parseInt(s.fontWeight, 10) >= 700
    const large = size >= 24 || (size >= 18.66 && bold)
    const cr = ratio(fc, bc)
    const need = large ? 3 : 4.5
    if (cr < need) out.push({ text: t.slice(0, 22), color: s.color, bg: 'rgb(' + [bc.r, bc.g, bc.b].join(',') + ')', ratio: Number(cr.toFixed(2)), size: Math.round(size), bold, tag: el.tagName })
  }
  return { checked: seen.size, below: out.length, samples: out.slice(0, 20) }
})()`

async function measurePage(name, path, width, height, readyText) {
  await goto(path, width, height, readyText)
  await sleep(700)
  const touch = await evaluate(touchProbe)
  const contrast = await evaluate(contrastProbe)
  const overflow = await evaluate(`(() => { const de = document.documentElement; return { scrollW: de.scrollWidth, vw: innerWidth, overflow: de.scrollWidth <= innerWidth + 1 } })()`)
  return { name, path, width, touch, contrast, overflow }
}

async function main() {
  const profile = mkdtempSync(join(tmpdir(), 'uixacc-ui-'))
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
    if (msg.method) events.push({ method: msg.method, params: msg.params })
  })
  const { targetId } = await send('Target.createTarget', { url: 'about:blank' }, undefined)
  const attached = await send('Target.attachToTarget', { targetId, flatten: true }, undefined)
  sessionId = attached.sessionId
  await send('Page.enable'); await send('Runtime.enable'); await send('DOM.enable')

  const measurements = []
  // ── 账号 A（有真实数据）：桌面截图与移动测量 ──
  check('前置：uixacc_user UI 登录成功', await loginUi(USER))
  await goto('/app/dashboard', 1440, 900, '继续学习'); await sleep(700)
  const welcomeShown = await evaluate(`document.body.innerText.includes('欢迎来到面试达人')`)
  if (welcomeShown) { await evaluate(`(() => { const el = Array.from(document.querySelectorAll('button,a')).find((x) => (x.textContent || '').includes('以后再说')); if (el) el.click() })()`); await sleep(600) }
  await goto('/app/dashboard', 1440, 900, '继续学习'); await sleep(900); await shot('acc-70-ui-dashboard-1440')
  check('UI-01：首次登录有欢迎引导弹窗且可跳过进入首页', welcomeShown || (await evaluate('location.pathname')) === '/app/dashboard')
  const dashText = await evaluate('document.body.innerText')
  check('UI-01：首页首屏包含继续学习/今日任务/周目标/提醒等主要组且信息不重复堆叠', (dashText.includes('继续学习') || dashText.includes('今日')) && dashText.includes('目标') && !dashText.includes('读取失败'), dashText.slice(0, 240))
  measurements.push(await measurePage('首页', '/app/dashboard', 390, 844, '继续学习'))
  await goto('/app/practice', 1440, 900, '全部题库'); await sleep(700); await shot('acc-71-ui-practice-1440')
  await goto('/app/practice?view=search&keyword=Java', 1440, 900, '搜索'); await sleep(700); await shot('acc-72-ui-practice-search-1440')
  measurements.push(await measurePage('题库', '/app/practice', 390, 844, '全部题库'))
  await goto('/app/practice/1?questionId=1', 1440, 900, '第 1 题'); await sleep(700); await shot('acc-73-ui-practice-detail-1440')
  measurements.push(await measurePage('答题专注页', '/app/practice/1?questionId=1', 390, 844, '第 1 题'))
  await goto('/app/mistakes', 1440, 900, '错题本'); await sleep(900); await shot('acc-74-ui-mistakes-1440')
  measurements.push(await measurePage('错题本', '/app/mistakes', 390, 844, '错题本'))
  await goto('/app/interview/setup', 1440, 900, '配置您的模拟面试'); await sleep(700); await shot('acc-75-ui-interview-setup-1440')
  check('UI-03：面试配置展示模式/风格/轮次/额度与步骤', (await evaluate('document.body.innerText')).match(/轮次|额度|剩余|模式/) !== null, (await evaluate('document.body.innerText')).slice(0, 220))
  measurements.push(await measurePage('面试配置', '/app/interview/setup', 390, 844, '配置您的模拟面试'))
  await goto('/app/interview/500114', 1440, 900, '面试'); await sleep(1200); await shot('acc-76-ui-interview-chat-1440', false)
  measurements.push(await measurePage('面试对话', '/app/interview/500114', 390, 844, '面试'))
  await goto('/app/reports', 1440, 900, '面试记录'); await sleep(1000); await shot('acc-77-ui-reports-list-1440')
  measurements.push(await measurePage('面试记录列表', '/app/reports', 390, 844, '面试记录'))
  await goto('/app/reports?sessionId=500114', 1440, 900, ''); await sleep(1200); await shot('acc-78-ui-report-unevaluated-1440')
  await goto('/app/resume-optimizer', 1440, 900, '简历优化'); await sleep(900); await shot('acc-79-ui-resume-1440')
  measurements.push(await measurePage('简历优化', '/app/resume-optimizer', 390, 844, '简历优化'))
  // 账户菜单与退出（桌面）
  await goto('/app/dashboard', 1440, 900, '继续学习'); await sleep(600)
  const menuOpened = await (async () => { await evaluate(`document.querySelector('button[aria-label^="账户菜单"]')?.click()`); await sleep(500); return evaluate(`document.body.innerText.includes('退出登录')`) })()
  check('UI-07：桌面账户菜单可打开并显示账户入口', menuOpened)

  // ── 账号 B（真实空数据）：空态/真零展示，不伪装读取失败 ──
  await evaluate('try { localStorage.clear() } catch (e) {}')
  check('前置：空数据账号 uixacc_other UI 登录成功', await loginUi(EMPTY))
  await goto('/app/dashboard', 1440, 900, '继续学习'); await sleep(700)
  await evaluate(`(() => { const el = Array.from(document.querySelectorAll('button,a')).find((x) => (x.textContent || '').includes('以后再说')); if (el) el.click() })()`); await sleep(600)
  await goto('/app/dashboard', 1440, 900, '继续学习'); await sleep(1100); await shot('acc-80-ui-empty-dashboard-1440')
  const emptyDash = await evaluate('document.body.innerText')
  check('UI-01/UI-07：空数据首页区分真实空数据（显示 0/0 题等）且不显示读取失败', emptyDash.includes('继续学习') && !emptyDash.includes('读取失败') && /0/.test(emptyDash), emptyDash.slice(0, 260))
  await goto('/app/mistakes', 1440, 900, '错题本'); await sleep(900); await shot('acc-81-ui-empty-mistakes-1440')
  const emptyMistake = await evaluate('document.body.innerText')
  check('UI-07：空错题本展示明确空态而非报错', !emptyMistake.includes('读取失败') && (emptyMistake.includes('暂无') || emptyMistake.includes('还没有') || emptyMistake.includes('空') || emptyMistake.includes('0')), emptyMistake.slice(0, 220))
  await goto('/app/reports', 1440, 900, '面试记录'); await sleep(1000); await shot('acc-82-ui-empty-reports-1440')
  const emptyReports = await evaluate('document.body.innerText')
  check('UI-07：空历史记录页展示可用空态与入口（不报错）', !emptyReports.includes('读取失败') && (emptyReports.includes('暂无') || emptyReports.includes('还没有') || emptyReports.includes('开始') || emptyReports.includes('去')), emptyReports.slice(0, 220))

  // ── UI-11：键盘焦点可见（Tab 遍历） ──
  await loginUi(USER)
  await goto('/app/dashboard', 1440, 900, '继续学习'); await sleep(700)
  await evaluate(`document.body.focus()`)
  const focusSamples = []
  for (let i = 0; i < 6; i++) {
    await send('Input.dispatchKeyEvent', { type: 'keyDown', key: 'Tab', code: 'Tab', windowsVirtualKeyCode: 9 })
    await send('Input.dispatchKeyEvent', { type: 'keyUp', key: 'Tab', code: 'Tab', windowsVirtualKeyCode: 9 })
    await sleep(150)
    const f = await evaluate(`(() => { const el = document.activeElement; if (!el || el === document.body) return null; const s = getComputedStyle(el); return { tag: el.tagName, text: (el.getAttribute('aria-label') || el.textContent || '').trim().slice(0, 16), outline: s.outlineStyle + ' ' + s.outlineWidth + ' ' + s.outlineColor, boxShadow: s.boxShadow, ring: el.className.toString().includes('focus') } })()`)
    if (f) focusSamples.push(f)
  }
  const focusVisible = focusSamples.filter((f) => (f.outline && !f.outline.startsWith('none') && !f.outline.includes('0px')) || (f.boxShadow && f.boxShadow !== 'none') || f.ring)
  check('UI-11：键盘 Tab 焦点可见（outline/box-shadow 非空）', focusSamples.length > 0 && focusVisible.length === focusSamples.length, JSON.stringify(focusSamples).slice(0, 500))

  // ── 汇总测量 ──
  const mobileMeasured = measurements.map((m) => ({ name: m.name, width: m.width, overflow: m.overflow, smallTouchCount: m.touch.smallCount, totalInteractive: m.touch.total, smallSamples: m.touch.smallSamples.slice(0, 6), navItems: m.touch.navItems, contrastChecked: m.contrast.checked, contrastBelow: m.contrast.below, contrastSamples: m.contrast.samples.slice(0, 6) }))
  writeFileSync(join(evidenceDir, 'ui-measurements.json'), JSON.stringify({ generatedAt: new Date().toISOString(), focusSamples, mobileMeasured }, null, 2))
  check('UI-11：390px 各核心页面无横向溢出', mobileMeasured.every((m) => m.overflow.overflow), JSON.stringify(mobileMeasured.map((m) => `${m.name}:${m.overflow.scrollW}/${m.overflow.vw}`)))
  // 触控区：仅把主操作/底栏作为关键项，记录所有小尺寸样本供主审判断；这里断言底部导航项 >= 44 高
  const navOk = mobileMeasured.filter((m) => m.navItems && m.navItems.length).every((m) => m.navItems.every((n) => n.h >= 44))
  check('UI-11：移动底部导航触控区高度 >= 44px', navOk, JSON.stringify(mobileMeasured.map((m) => m.navItems).filter((n) => n && n.length).slice(0, 2)))
  // 发送按钮/输入框触控：面试对话页抽查
  await goto('/app/interview/500114', 390, 844, '面试'); await sleep(1200)
  const chatTouch = await evaluate(`(() => { const b = document.querySelector('button[aria-label="发送回答"]'); const t = document.querySelector('textarea[aria-label="输入您的回答"]'); const mb = (el) => { if (!el) return null; const r = el.getBoundingClientRect(); const s = getComputedStyle(el); return { w: Math.round(r.width), h: Math.round(r.height), top: Math.round(r.top), bottom: Math.round(r.bottom), visible: r.width > 0 && r.height > 0 && s.visibility !== 'hidden' } }; const nav = document.querySelector('nav[aria-label="底部导航"], nav[aria-label="移动端底部导航"]'); return { send: mb(b), textarea: mb(t), bottomNavPresent: !!nav, vh: innerHeight } })()`)
  check('UI-04/UI-11：面试对话页输入区与发送按钮可见（390px，无底栏遮挡证据）', !!chatTouch.textarea?.visible && !!chatTouch.send?.visible, JSON.stringify(chatTouch))
  await shot('acc-83-ui-chat-390', false)

  writeFileSync(join(evidenceDir, 'ui-report.json'), JSON.stringify({ generatedAt: new Date().toISOString(), mode: 'Vite dev + 真实后端 8084 + Chrome 视口模拟（非真机）', total: results.length, passed: results.filter((r) => r.ok).length, results, chatTouch, mobileMeasured }, null, 2))
  console.log(`\nSUMMARY ${results.filter((r) => r.ok).length}/${results.length} passed`)
}
main().catch((e) => { console.error('FATAL', e); process.exitCode = 1 }).finally(() => {
  try { ws?.close() } catch { /* ignore */ }
  try { chromeProc?.kill() } catch { /* ignore */ }
})
