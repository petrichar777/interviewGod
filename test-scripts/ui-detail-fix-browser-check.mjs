#!/usr/bin/env node
/**
 * UI 细节修复浏览器验收脚本（Chrome DevTools Protocol + 模拟接口）。
 *
 * 说明：本机未启动真实后端，脚本通过 CDP Fetch 拦截返回脱敏模拟数据，
 * 仅用于验证布局、下拉、输入框、滚动与响应式；不代表真实账号数据或端到端联调。
 *
 * 使用：先启动 Front dev server（默认 5199），再执行
 *   node test-scripts/ui-detail-fix-browser-check.mjs
 */
import { spawn } from 'node:child_process'
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'

const CHROME = process.env.UX_CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const BASE = process.env.UX_BASE || 'http://127.0.0.1:5199'
const OUT = resolve('docs/测试文档/UI细节修复')
const SHOTS = join(OUT, 'screenshots')
const PORT = Number(process.env.UX_CDP_PORT || 9365)
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
mkdirSync(SHOTS, { recursive: true })

/* ───────────── 模拟数据（脱敏） ───────────── */
const WEEK = {
  startDate: '2026-12-14', endDate: '2026-12-21', practiceCount: 22, doneQuestionCount: 18,
  correctRate: 0.72, practiceTimeMinutes: 95, activeDays: 4,
}
const MODULES = Array.from({ length: 6 }, (_, i) => ({
  id: i + 1,
  name: ['Java 基础', 'Java 集合框架', 'Java 并发编程', 'Spring 原理', 'MySQL 数据库', '算法与数据结构'][i],
  categoryCode: i === 5 ? 'algorithm' : 'backend',
  categoryName: i === 5 ? '算法' : '后端',
  description: '示例模块说明',
  questionTypes: ['SINGLE'],
  totalQuestionCount: 40,
  doneQuestionCount: 10,
  progressPercent: 25,
  ctaText: '继续练习',
  ctaType: 'CONTINUE',
}))
const OK = (data) => ({ status: 200, body: { code: 0, message: 'success', data } })

let currentRole = 'USER'
let endedMode = false
let chatSubmitMode = 'success' // success | fail
let streamMessageSeq = 9000

function sessionInfo() {
  return {
    sessionId: 5,
    sessionCode: 'MOCK-5',
    title: 'Java 后端开发工程师（实习）',
    mode: 'COMPREHENSIVE',
    style: 'GUIDED',
    status: 'IN_PROGRESS',
    welcomeText: '面试已开始，本次对话记录将被保存。',
    algoFlow: null,
    stageFlow: null,
    startedAt: '2026-12-22T10:00:00',
    finishedAt: null,
    contextIncomplete: false,
    interviewPhase: 'QA',
    simulationMode: 'FULL_SIM',
    featureFlags: { coverageDriven: true, minTurns: 3, maxTurns: 6, trainingMode: false, prescriptionReport: false },
    hintRemaining: 0,
    rephraseRemaining: 0,
    turnPlan: { strategy: 'COVERAGE_DRIVEN', totalTurns: 6, plannedAbilities: 4, coveredAbilities: 1, currentTurn: 2, goals: [] },
    degraded: false,
    degradedReason: null,
    precheck: null,
  }
}

function chatMessages() {
  const longUrl = 'https://example.com/interview/preparation/very-long-path-without-any-break-' + 'segment-'.repeat(24) + 'end'
  const longToken = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789'.repeat(6)
  return [
    {
      id: 101, role: 'assistant', kind: 'QUESTION', turnNo: 1, contentFormat: 'MARKDOWN', typing: false,
      createdAt: '2026-12-22T10:00:01',
      content: '请先做个简单的自我介绍，重点讲讲与岗位最匹配的一段项目经历。',
    },
    {
      id: 102, role: 'user', kind: 'ANSWER', turnNo: 1, contentFormat: 'TEXT', typing: false,
      createdAt: '2026-12-22T10:01:00',
      content: '我主要负责订单中心查询链路改造，将平均响应时间从 800ms 降到 180ms，并补充了索引与缓存方案。' + '补充说明'.repeat(30),
    },
    {
      id: 103, role: 'assistant', kind: 'QUESTION', turnNo: 2, contentFormat: 'MARKDOWN', typing: false,
      createdAt: '2026-12-22T10:01:30',
      content: `请说明你在项目中如何定位慢查询，下面这段长链接与连续英文是否溢出：${longUrl}\n\n\`\`\`sql\nSELECT id, order_no, ${longToken} FROM orders WHERE user_id = 1234567890 ORDER BY created_at DESC;\n\`\`\`\n\n以及连续英文：${longToken}`,
    },
    {
      id: 104, role: 'user', kind: 'ANSWER', turnNo: 2, contentFormat: 'TEXT', typing: false,
      createdAt: '2026-12-22T10:02:00',
      content: '我通过慢查询日志和 EXPLAIN 分析执行计划，发现联合索引顺序不合理，调整后扫描行数从 12 万降到 300 行。',
    },
    {
      id: 105, role: 'assistant', kind: 'ASSISTANT', turnNo: 3, contentFormat: 'MARKDOWN', typing: false,
      createdAt: '2026-12-22T10:02:30',
      content: '很好，接下来聊聊 MySQL 事务隔离级别与 MVCC 的关系。',
    },
    {
      id: 106, role: 'user', kind: 'ANSWER', turnNo: 3, contentFormat: 'TEXT', typing: false,
      createdAt: '2026-12-22T10:03:00',
      content: '可重复读通过 ReadView 和 undo log 实现一致性读，当前读依赖 next-key lock。',
    },
    {
      id: 107, role: 'assistant', kind: 'ASSISTANT', turnNo: 4, contentFormat: 'MARKDOWN', typing: false,
      createdAt: '2026-12-22T10:03:30',
      content: '请再结合一个实际案例说明你如何避免幻读问题。',
    },
    {
      id: 108, role: 'user', kind: 'ANSWER', turnNo: 4, contentFormat: 'TEXT', typing: false,
      createdAt: '2026-12-22T10:04:00',
      content: '在库存扣减场景中，我们使用 SELECT ... FOR UPDATE 锁定具体记录，并结合唯一索引避免并发插入。',
    },
  ]
}

async function handleApi(method, url, postBody) {
  const u = new URL(url)
  const p = u.pathname
  if (p === '/version.json') return { status: 200, body: { version: 'ui-detail-fix-mock-v1' } }
  if (p === '/api/users/me') {
    return OK({ id: 1, username: '文杰', email: 'demo@example.com', role: currentRole, status: 1, continuousCheckinDays: 8, doneQuestionCount: 186 })
  }
  if (p === '/api/dashboard/summary') {
    return OK({
      doneQuestionCount: 186, totalPracticeCount: 412, correctRate: 0.72, interviewCount: 3, totalPracticeTimeMinutes: 1240,
      continuousCheckinDays: 8, remainingDailyInterviews: 2, interviewQuotaAvailable: true, maxDailyInterviews: 6, week: WEEK,
    })
  }
  if (p === '/api/dashboard/today') {
    return OK({
      week: WEEK,
      goal: { weeklyQuestionGoal: 30, doneQuestionCount: 18, progressPercent: 60, achieved: false, updatedAt: null },
      weakPoints: [],
      tasks: [
        { type: 'MISTAKE', title: '重点错题回顾', reason: '3 道重点错题超过 7 天未复习', availableCount: 3, ctaText: '去复习', actionType: 'MISTAKES' },
      ],
      moduleProgress: MODULES.map((m) => ({ moduleId: m.id, moduleName: m.name, availableCount: m.totalQuestionCount, doneCount: m.doneQuestionCount, progressPercent: m.progressPercent, ctaType: m.ctaType })),
      recentLearning: { moduleId: 2, moduleName: 'Java 集合框架', questionId: 201, answeredAt: '2026-12-17 21:40:00', doneCount: 25, availableCount: 60 },
      recentReport: null, reminder: null,
    })
  }
  if (p === '/api/interviews/feature-flags') {
    return OK({ coverageDriven: true, minTurns: 3, maxTurns: 6, fallbackTurns: 5, trainingMode: false })
  }
  if (p === '/api/interviews/resume/quota') return OK({ remainingResumeOptimizations: 1, maxResumeOptimizations: 1, totalRemaining: 1 })
  if (p === '/api/practice/modules') {
    return OK({ directions: [{ id: 1, code: 'backend', name: '后端', active: true }], categories: [], list: MODULES, mistakeEntry: { enabled: true, mistakeCount: 3, buttonText: '错题本' } })
  }
  if (p === '/api/practice/questions') return OK({ list: [], page: 1, size: 10, total: 0 })
  if (p === '/api/interviews/sessions/5' && method === 'GET') {
    const info = sessionInfo()
    if (endedMode) {
      info.status = 'FINISHED'
      info.interviewPhase = 'COMPLETED'
      info.welcomeText = '本场面试已结束。'
    }
    return OK(info)
  }
  if (p === '/api/interviews/sessions/5/messages' && method === 'GET') return OK(chatMessages())
  if (p === '/api/interviews/sessions/5/coverage' && method === 'GET') return OK({ status: 'READY', items: [] })
  if (p === '/api/auth/logout') return OK(null)
  if (p === '/api/interviews/sessions/5/stream-answer' && method === 'POST') {
    if (chatSubmitMode === 'fail') {
      return { status: 500, body: { code: 500, message: '模拟网络异常，请稍后重试', data: null } }
    }
    await sleep(650)
    streamMessageSeq += 1
    const messageId = streamMessageSeq
    const turnNo = (postBody?.turnNo ?? 1) + 1
    const content = `收到你的回答，下面继续追问第 ${turnNo} 轮的问题。`
    const sse = [
      'event: delta',
      `data: ${JSON.stringify({ content })}`,
      '',
      'event: done',
      `data: ${JSON.stringify({ messageId, turnNo, content, isFinished: false, reviewType: 'POSITIVE' })}`,
      '',
      '',
    ].join('\n')
    return { status: 200, body: sse, contentType: 'text/event-stream', raw: true }
  }
  return OK(null)
}

/* ───────────── CDP 基础 ───────────── */
const profileDir = mkdtempSync(join(tmpdir(), 'ui-detail-fix-chrome-'))
const chrome = spawn(CHROME, [
  '--headless=new', '--disable-gpu', '--no-first-run', '--no-default-browser-check', '--hide-scrollbars',
  `--remote-debugging-port=${PORT}`, `--user-data-dir=${profileDir}`, '--window-size=1440,900', 'about:blank',
], { stdio: 'ignore' })

async function getTarget() {
  for (let i = 0; i < 60; i += 1) {
    try {
      const res = await fetch(`http://127.0.0.1:${PORT}/json/list`)
      const list = await res.json()
      const page = list.find((t) => t.type === 'page')
      if (page) return page
    } catch { /* retry */ }
    await sleep(250)
  }
  throw new Error('Chrome DevTools endpoint not ready')
}

const target = await getTarget()
const ws = new WebSocket(target.webSocketDebuggerUrl)
await new Promise((resolveReady, rejectReady) => { ws.onopen = resolveReady; ws.onerror = rejectReady })
let msgId = 0
const pending = new Map()
const listeners = new Map()
ws.onmessage = (event) => {
  const msg = JSON.parse(event.data)
  if (msg.id) {
    const item = pending.get(msg.id)
    if (!item) return
    pending.delete(msg.id)
    if (msg.error) item.reject(new Error(msg.error.message))
    else item.resolve(msg.result)
    return
  }
  for (const fn of listeners.get(msg.method) || []) void fn(msg.params)
}
function send(method, params = {}) {
  return new Promise((resolveSend, rejectSend) => {
    const id = (msgId += 1)
    pending.set(id, { resolve: resolveSend, reject: rejectSend })
    ws.send(JSON.stringify({ id, method, params }))
  })
}
function on(method, fn) {
  if (!listeners.has(method)) listeners.set(method, [])
  listeners.get(method).push(fn)
}

const results = []
function check(name, ok, detail = '') {
  results.push({ name, ok: !!ok, detail: String(detail).slice(0, 600) })
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${ok ? '' : ` :: ${String(detail).slice(0, 300)}`}`)
}

on('Fetch.requestPaused', async (params) => {
  try {
    const { requestId, request } = params
    const headers = [
      { name: 'Access-Control-Allow-Origin', value: '*' },
      { name: 'Access-Control-Allow-Headers', value: '*' },
      { name: 'Access-Control-Allow-Methods', value: 'GET,POST,PUT,PATCH,DELETE,OPTIONS' },
      { name: 'Content-Type', value: 'application/json; charset=utf-8' },
    ]
    if (request.method === 'OPTIONS') {
      await send('Fetch.fulfillRequest', { requestId, responseCode: 204, responseHeaders: headers, body: '' })
      return
    }
    let postBody = null
    if (request.postData) {
      try { postBody = JSON.parse(request.postData) } catch { postBody = null }
    }
    const mocked = await handleApi(request.method, request.url, postBody)
    let body
    if (mocked.raw) {
      body = Buffer.from(mocked.body, 'utf8').toString('base64')
      headers[headers.length - 1] = { name: 'Content-Type', value: mocked.contentType }
    } else {
      body = Buffer.from(JSON.stringify(mocked.body), 'utf8').toString('base64')
    }
    await send('Fetch.fulfillRequest', { requestId, responseCode: mocked.status, responseHeaders: headers, body })
  } catch (err) {
    console.error('mock handler error', err)
  }
})

await send('Page.enable')
await send('Runtime.enable')
await send('Fetch.enable', {
  patterns: [
    { urlPattern: 'http://localhost:8084/api/*', requestStage: 'Request' },
    { urlPattern: 'http://127.0.0.1:8084/api/*', requestStage: 'Request' },
    { urlPattern: '*version.json*', requestStage: 'Request' },
  ],
})
const { identifier: injectedScriptId } = await send('Page.addScriptToEvaluateOnNewDocument', {
  source: "try { localStorage.setItem('im_token','mock-token'); localStorage.setItem('im_role','USER'); localStorage.setItem('im:onboarding_completed','true'); } catch(e){}",
})

async function evaluate(expression) {
  const res = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true })
  if (res.exceptionDetails) throw new Error(res.exceptionDetails.exception?.description || res.exceptionDetails.text || 'evaluate failed')
  return res.result?.value
}
async function waitFor(expression, timeout = 9000) {
  const started = Date.now()
  while (Date.now() - started < timeout) {
    try { if (await evaluate(expression)) return true } catch { /* navigating */ }
    await sleep(150)
  }
  return false
}
async function setViewport(width, height) {
  await send('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile: width < 768 })
  await send('Emulation.setTouchEmulationEnabled', { enabled: width < 768 })
}
async function goto(path, width = 1440, height = 900, waitText = '') {
  await setViewport(width, height)
  await send('Page.navigate', { url: `${BASE}${path}` })
  await sleep(1200)
  if (waitText) await waitFor(`document.body && document.body.innerText.includes(${JSON.stringify(waitText)})`)
  await sleep(400)
}
async function shot(name, fullPage = false) {
  let params = { format: 'png', captureBeyondViewport: false }
  if (fullPage) {
    const metrics = await send('Page.getLayoutMetrics')
    const size = metrics.cssContentSize || metrics.contentSize
    params = { format: 'png', captureBeyondViewport: true, clip: { x: 0, y: 0, width: size.width, height: Math.min(size.height, 3000), scale: 1 } }
  }
  const res = await send('Page.captureScreenshot', params)
  writeFileSync(join(SHOTS, `${name}.png`), Buffer.from(res.data, 'base64'))
}
async function mouseClick(x, y) {
  await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y })
  await send('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button: 'left', clickCount: 1 })
  await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x, y, button: 'left', clickCount: 1 })
}
async function pressKey(key, code, vk, modifiers = 0) {
  await send('Input.dispatchKeyEvent', { type: 'keyDown', key, code, windowsVirtualKeyCode: vk, nativeVirtualKeyCode: vk, modifiers })
  await send('Input.dispatchKeyEvent', { type: 'keyUp', key, code, windowsVirtualKeyCode: vk, nativeVirtualKeyCode: vk, modifiers })
}
async function clickElementByText(selector, text) {
  return evaluate(`(() => {
    const el = Array.from(document.querySelectorAll(${JSON.stringify(selector)})).find((n) => (n.textContent || '').includes(${JSON.stringify(text)}));
    if (!el) return false; el.click(); return true;
  })()`)
}

async function sidebarSnapshot() {
  return evaluate(`(() => {
    const aside = document.querySelector('aside[aria-label="主导航"]');
    if (!aside) return null;
    const r = aside.getBoundingClientRect();
    const acct = aside.querySelector('button[aria-haspopup="menu"]');
    const help = aside.querySelector('button[aria-label="帮助与反馈"]');
    const collapse = aside.querySelector('button[aria-label="收起侧边栏"], button[aria-label="展开侧边栏"]');
    const ar = acct ? acct.getBoundingClientRect() : null;
    const hr = help ? help.getBoundingClientRect() : null;
    const cr = collapse ? collapse.getBoundingClientRect() : null;
    return {
      asideTop: Math.round(r.top), asideBottom: Math.round(r.bottom), asideWidth: Math.round(r.width),
      acctTop: ar && Math.round(ar.top), acctBottom: ar && Math.round(ar.bottom),
      helpTop: hr && Math.round(hr.top), collapseTop: cr && Math.round(cr.top),
      scrollY: Math.round(window.scrollY), docH: document.documentElement.scrollHeight,
      htmlOverflow: document.documentElement.style.overflow, bodyOverflow: document.body.style.overflow,
      hasAdminLink: !!aside.querySelector('a[aria-label="管理后台"]'),
    };
  })()`)
}

function closeEnough(a, b, tolerance = 2) {
  return typeof a === 'number' && typeof b === 'number' && Math.abs(a - b) <= tolerance
}

/* ───────────── 场景 1：侧栏 + 帮助弹窗 ───────────── */
async function checkSidebarModal() {
  await goto('/app/dashboard', 1440, 900, '继续学习')
  await sleep(600)
  const before = await sidebarSnapshot()
  check('UI-01 桌面 1440 侧栏初始 sticky 贴顶', before && before.asideTop === 0 && before.asideBottom === 900, JSON.stringify(before))
  await shot('01-dashboard-1440-before-help')

  // 页面滚动到中部再打开帮助
  await evaluate(`window.scrollTo(0, Math.floor((document.documentElement.scrollHeight - window.innerHeight) / 2))`)
  await sleep(400)
  const scrolled = await sidebarSnapshot()
  check('UI-01 滚动后侧栏仍贴顶', scrolled && scrolled.asideTop === 0 && scrolled.scrollY > 0, JSON.stringify(scrolled))
  await evaluate(`document.querySelector('aside[aria-label="主导航"] button[aria-label="帮助与反馈"]').click()`)
  await sleep(500)
  const opened = await sidebarSnapshot()
  const modalOpen = await waitFor(`!!document.querySelector('[role="dialog"][aria-label="联系开发者"]')`, 3000)
  check('UI-01 滚动中部打开帮助弹窗：侧栏底部不跳动', modalOpen && opened && opened.asideTop === 0 && opened.asideBottom === 900 &&
    closeEnough(opened.acctTop, scrolled.acctTop) && closeEnough(opened.acctBottom, scrolled.acctBottom) &&
    closeEnough(opened.helpTop, scrolled.helpTop) && closeEnough(opened.collapseTop, scrolled.collapseTop) &&
    opened.scrollY === scrolled.scrollY, JSON.stringify({ scrolled, opened }))
  await shot('02-dashboard-1440-help-open-scrolled')

  await pressKey('Escape', 'Escape', 27)
  await sleep(500)
  const closed = await sidebarSnapshot()
  const modalClosed = await evaluate(`!document.querySelector('[role="dialog"][aria-label="联系开发者"]')`)
  check('UI-01 ESC 关闭帮助弹窗：侧栏与滚动位置恢复', modalClosed && closed && closed.asideTop === 0 &&
    closeEnough(closed.acctTop, scrolled.acctTop) && closed.scrollY === scrolled.scrollY &&
    closed.htmlOverflow === '' && closed.bodyOverflow === '', JSON.stringify(closed))
  await shot('03-dashboard-1440-help-closed')

  // 页面顶部打开/关闭
  await evaluate(`window.scrollTo(0, 0)`)
  await sleep(300)
  const topBefore = await sidebarSnapshot()
  await evaluate(`document.querySelector('aside[aria-label="主导航"] button[aria-label="帮助与反馈"]').click()`)
  await sleep(500)
  const topOpened = await sidebarSnapshot()
  check('UI-01 页面顶部打开帮助：侧栏底部位置不变', closeEnough(topOpened.acctTop, topBefore.acctTop) && topOpened.asideTop === 0, JSON.stringify({ topBefore, topOpened }))
  await shot('04-dashboard-1440-help-open-top')
  await pressKey('Escape', 'Escape', 27)
  await sleep(400)

  // 收起侧栏
  await evaluate(`document.querySelector('aside[aria-label="主导航"] button[aria-label="收起侧边栏"]').click()`)
  await sleep(400)
  const collapsed = await sidebarSnapshot()
  await evaluate(`document.querySelector('aside[aria-label="主导航"] button[aria-label="帮助与反馈"]').click()`)
  await sleep(500)
  const collapsedOpen = await sidebarSnapshot()
  check('UI-01 侧栏收起状态打开帮助：宽度约 64 且底部不跳动', collapsed && collapsed.asideWidth >= 63 && collapsed.asideWidth <= 64 &&
    closeEnough(collapsedOpen.acctTop, collapsed.acctTop) && collapsedOpen.asideWidth === collapsed.asideWidth, JSON.stringify({ collapsed, collapsedOpen }))
  await shot('05-dashboard-1440-collapsed-help')
  await pressKey('Escape', 'Escape', 27)
  await sleep(400)
  await evaluate(`document.querySelector('aside[aria-label="主导航"] button[aria-label="展开侧边栏"]').click()`)
  await sleep(300)

  // 短屏 1280x720
  await setViewport(1280, 720)
  await sleep(400)
  await evaluate(`window.scrollTo(0, Math.floor((document.documentElement.scrollHeight - window.innerHeight) / 2))`)
  await sleep(300)
  const shortBefore = await sidebarSnapshot()
  await evaluate(`document.querySelector('aside[aria-label="主导航"] button[aria-label="帮助与反馈"]').click()`)
  await sleep(500)
  const shortOpen = await sidebarSnapshot()
  check('UI-01 短屏 1280×720 打开帮助：侧栏底部不跳动且不遮挡', shortOpen && shortOpen.asideTop === 0 &&
    closeEnough(shortOpen.acctTop, shortBefore.acctTop) && shortOpen.acctBottom <= 720, JSON.stringify({ shortBefore, shortOpen }))
  await shot('06-dashboard-1280x720-help-open')
  await pressKey('Escape', 'Escape', 27)
  await sleep(400)

  // 管理员角色
  currentRole = 'ADMIN'
  await goto('/app/dashboard', 1440, 900, '继续学习')
  await sleep(600)
  await evaluate(`window.scrollTo(0, Math.floor((document.documentElement.scrollHeight - window.innerHeight) / 2))`)
  await sleep(300)
  const adminBefore = await sidebarSnapshot()
  await evaluate(`document.querySelector('aside[aria-label="主导航"] button[aria-label="帮助与反馈"]').click()`)
  await sleep(500)
  const adminOpen = await sidebarSnapshot()
  check('UI-01 管理员侧栏（含管理后台入口）打开帮助位置稳定', adminBefore && adminBefore.hasAdminLink &&
    adminOpen && adminOpen.asideTop === 0 && closeEnough(adminOpen.acctTop, adminBefore.acctTop), JSON.stringify({ adminBefore, adminOpen }))
  await shot('07-dashboard-admin-1440-help-open')
  await pressKey('Escape', 'Escape', 27)
  await sleep(300)
  currentRole = 'USER'

  // 移动端 390x844：账户菜单打开帮助
  await goto('/app/dashboard', 390, 844, '继续学习')
  await sleep(500)
  const mobileBefore = await evaluate(`(() => {
    const nav = document.querySelector('nav[aria-label="底部导航"]');
    const r = nav ? nav.getBoundingClientRect() : null;
    return { navTop: r && Math.round(r.top), navBottom: r && Math.round(r.bottom), scrollW: document.documentElement.scrollWidth, vw: window.innerWidth };
  })()`)
  await evaluate(`document.querySelector('button[aria-label="账户菜单"]').click()`)
  await sleep(300)
  await clickElementByText('[role="menu"] button', '帮助与反馈')
  await sleep(500)
  const mobileOpen = await evaluate(`(() => {
    const nav = document.querySelector('nav[aria-label="底部导航"]');
    const r = nav ? nav.getBoundingClientRect() : null;
    const dlg = document.querySelector('[role="dialog"][aria-label="联系开发者"]');
    return { navTop: r && Math.round(r.top), navBottom: r && Math.round(r.bottom), dialog: !!dlg, scrollW: document.documentElement.scrollWidth, vw: window.innerWidth };
  })()`)
  check('UI-01 移动端 390×844 账户菜单打开帮助：底栏位置稳定、无横向溢出', mobileOpen.dialog && mobileOpen.navTop === mobileBefore.navTop &&
    mobileOpen.navBottom === mobileBefore.navBottom && mobileOpen.scrollW <= mobileOpen.vw, JSON.stringify({ mobileBefore, mobileOpen }))
  await shot('08-dashboard-390x844-help-open')
  await pressKey('Escape', 'Escape', 27)
  await sleep(300)
}

/* ───────────── 场景 2：面试配置下拉 ───────────── */
async function reachSetupStep3(width, height) {
  await goto('/app/interview/setup', width, height, '配置您的模拟面试')
  await sleep(500)
  await evaluate(`Array.from(document.querySelectorAll('label')).find((l) => l.textContent.includes('算法面试模式')).click()`)
  await sleep(250)
  await clickElementByText('button', '下一步：准备资料')
  await sleep(500)
  await clickElementByText('button', '下一步：确认设置')
  await sleep(500)
  await clickElementByText('button', '场景与轮次')
  await sleep(500)
}

async function dropdownSnapshot() {
  return evaluate(`(() => {
    const lb = document.querySelector('[role="listbox"]');
    if (!lb) return null;
    const r = lb.getBoundingClientRect();
    const options = Array.from(lb.querySelectorAll('[role="option"]')).map((o) => {
      const rr = o.getBoundingClientRect();
      return { text: (o.textContent || '').trim(), top: Math.round(rr.top), bottom: Math.round(rr.bottom), left: Math.round(rr.left), right: Math.round(rr.right) };
    });
    const last = options[options.length - 1];
    const hit = last ? document.elementFromPoint((last.left + last.right) / 2, (last.top + last.bottom) / 2) : null;
    const lastOptionEl = lb.querySelectorAll('[role="option"]')[lb.querySelectorAll('[role="option"]').length - 1];
    return {
      top: Math.round(r.top), bottom: Math.round(r.bottom), left: Math.round(r.left), right: Math.round(r.right),
      width: Math.round(r.width), height: Math.round(r.height), vh: window.innerHeight, vw: window.innerWidth,
      position: getComputedStyle(lb).position, zIndex: getComputedStyle(lb).zIndex,
      parentTag: lb.parentElement ? lb.parentElement.tagName : null,
      options, lastHit: lastOptionEl ? hit === lastOptionEl || lastOptionEl.contains(hit) : false,
      scrollW: document.documentElement.scrollWidth,
    };
  })()`)
}

async function triggerCenter(selector) {
  return evaluate(`(() => {
    const el = document.querySelector(${JSON.stringify(selector)});
    if (!el) return null;
    el.scrollIntoView({ block: 'center' });
    const r = el.getBoundingClientRect();
    return { x: r.left + r.width / 2, y: r.top + r.height / 2, top: Math.round(r.top), bottom: Math.round(r.bottom) };
  })()`)
}

async function checkSetupDropdown() {
  await reachSetupStep3(1440, 900)
  const t = await triggerCenter('#setup-level')
  await sleep(300)
  await mouseClick(t.x, t.y)
  await sleep(300)
  const snap = await dropdownSnapshot()
  const allVisible = snap && snap.options.length === 5 && snap.options.every((o) => o.top >= 0 && o.bottom <= snap.vh && o.left >= 0 && o.right <= snap.vw)
  check('UI-02 面试配置「目标职级」菜单完整显示、不被卡片裁切且可命中末项',
    snap && allVisible && snap.lastHit && snap.parentTag === 'BODY' && snap.position === 'fixed' && snap.options[4].text === '专家',
    JSON.stringify(snap))
  await shot('10-setup-1440x900-level-dropdown')

  // 点击最后一项
  const lastOpt = snap.options[4]
  await mouseClick((lastOpt.left + lastOpt.right) / 2, (lastOpt.top + lastOpt.bottom) / 2)
  await sleep(300)
  const selectedText = await evaluate(`document.querySelector('#setup-level .truncate')?.textContent?.trim() || document.querySelector('#setup-level')?.textContent?.trim()`)
  const stillOpen = await evaluate(`!!document.querySelector('[role="listbox"]')`)
  check('UI-02 可点击选择最后一项「专家」并关闭菜单', selectedText === '专家' && !stillOpen, JSON.stringify({ selectedText, stillOpen }))

  // 键盘操作：面试轮次 ArrowDown/End/Enter/Esc
  const round = await triggerCenter('#setup-round')
  await sleep(300)
  await mouseClick(round.x, round.y)
  await sleep(250)
  await pressKey('End', 'End', 35)
  await sleep(150)
  const activeBeforeEnter = await evaluate(`document.querySelector('#setup-round').getAttribute('aria-activedescendant')`)
  await pressKey('Enter', 'Enter', 13)
  await sleep(300)
  const roundText = await evaluate(`document.querySelector('#setup-round').textContent.trim()`)
  check('UI-02 键盘 End + Enter 选择「HR 面」', activeBeforeEnter && activeBeforeEnter.endsWith('-opt-4') && roundText.includes('HR 面') && !(await evaluate(`!!document.querySelector('[role="listbox"]')`)),
    JSON.stringify({ activeBeforeEnter, roundText }))

  // ESC 只关菜单
  await mouseClick(round.x, round.y)
  await sleep(250)
  await pressKey('Escape', 'Escape', 27)
  await sleep(250)
  check('UI-02 ESC 关闭菜单且保留当前选择', !(await evaluate(`!!document.querySelector('[role="listbox"]')`)) &&
    (await evaluate(`document.querySelector('#setup-round').textContent.trim()`)).includes('HR 面'))

  // 点击外部关闭
  await mouseClick(round.x, round.y)
  await sleep(250)
  await mouseClick(1250, 120)
  await sleep(250)
  check('UI-02 点击外部关闭菜单', !(await evaluate(`!!document.querySelector('[role="listbox"]')`)))

  // 靠近视口底部时向上展开（1280×720）
  await setViewport(1280, 720)
  await sleep(500)
  await evaluate(`(() => { const el = document.querySelector('#setup-level'); el.scrollIntoView({ block: 'end' }); window.scrollBy(0, -20); })()`)
  await sleep(400)
  const bottomTrigger = await evaluate(`(() => { const r = document.querySelector('#setup-level').getBoundingClientRect(); return { x: r.left + r.width / 2, y: r.top + r.height / 2, top: Math.round(r.top), bottom: Math.round(r.bottom) }; })()`)
  await mouseClick(bottomTrigger.x, bottomTrigger.y)
  await sleep(300)
  const bottomSnap = await dropdownSnapshot()
  const bottomAllVisible = bottomSnap && bottomSnap.options.length === 5 &&
    bottomSnap.top >= 0 && bottomSnap.bottom <= bottomSnap.vh && bottomSnap.lastHit
  check('UI-02 控件接近视口底部时菜单完整可见（自动向上展开）', bottomAllVisible && bottomSnap.top < bottomTrigger.top, JSON.stringify({ bottomTrigger, bottomSnap }))
  await shot('11-setup-1280x720-dropdown-near-bottom')

  // 打开状态窗口缩放后重新定位
  await setViewport(1440, 900)
  await sleep(400)
  const afterResize = await dropdownSnapshot()
  const resizeVisible = afterResize && afterResize.top >= 0 && afterResize.bottom <= afterResize.vh && afterResize.options.every((o) => o.bottom <= afterResize.vh)
  check('UI-02 菜单打开时窗口缩放后仍完整位于视口内', resizeVisible, JSON.stringify(afterResize))
  await pressKey('Escape', 'Escape', 27)
  await sleep(200)

  // 移动端 390×844
  await reachSetupStep3(390, 844)
  const mt = await triggerCenter('#setup-level')
  await sleep(300)
  await mouseClick(mt.x, mt.y)
  await sleep(300)
  const mSnap = await dropdownSnapshot()
  check('UI-02 移动端 390×844 下拉完整显示且无横向溢出', mSnap && mSnap.left >= 0 && mSnap.right <= 390 &&
    mSnap.options.every((o) => o.top >= 0 && o.bottom <= mSnap.vh && o.left >= 0 && o.right <= 390) &&
    mSnap.lastHit && mSnap.scrollW <= mSnap.vw, JSON.stringify(mSnap))
  await shot('12-setup-390x844-dropdown')
  await pressKey('Escape', 'Escape', 27)
  await sleep(200)
}

/* ───────────── 场景 3：面试对话页 ───────────── */
async function chatMetrics() {
  return evaluate(`(() => {
    const headerInner = document.querySelector('header > div');
    const main = document.querySelector('main[aria-label="面试对话"]');
    const footerInner = document.querySelector('footer > div');
    const bubbles = Array.from(document.querySelectorAll('main[aria-label="面试对话"] > div')).map((row) => {
      const bubble = row.querySelector('.min-w-0.px-6') || row.children[1];
      if (!bubble) return null;
      const r = bubble.getBoundingClientRect();
      return { role: row.className.includes('flex-row-reverse') ? 'USER' : 'AI', left: Math.round(r.left), right: Math.round(r.right), width: Math.round(r.width), top: Math.round(r.top), bottom: Math.round(r.bottom) };
    }).filter(Boolean);
    const ta = document.querySelector('textarea[aria-label="输入您的回答"]');
    const send = document.querySelector('button[aria-label="发送回答"]');
    const tr = ta ? ta.getBoundingClientRect() : null;
    const sr = send ? send.getBoundingClientRect() : null;
    return {
      vw: window.innerWidth, vh: window.innerHeight,
      headerInnerW: headerInner ? Math.round(headerInner.getBoundingClientRect().width) : null,
      mainW: main ? Math.round(main.getBoundingClientRect().width) : null,
      footerInnerW: footerInner ? Math.round(footerInner.getBoundingClientRect().width) : null,
      mainScrollW: main ? main.scrollWidth : null, mainClientW: main ? main.clientWidth : null,
      docScrollW: document.documentElement.scrollWidth,
      bubbles,
      inputHeight: ta ? Math.round(tr.height) : null,
      inputTop: tr && Math.round(tr.top), inputBottom: tr && Math.round(tr.bottom),
      sendLeft: sr && Math.round(sr.left), sendRight: sr && Math.round(sr.right), sendTop: sr && Math.round(sr.top), sendBottom: sr && Math.round(sr.bottom),
      headerButtons: Array.from(document.querySelectorAll('header button')).map((b) => { const r = b.getBoundingClientRect(); return { label: b.getAttribute('aria-label') || b.textContent.trim().slice(0, 8), left: Math.round(r.left), right: Math.round(r.right), top: Math.round(r.top), bottom: Math.round(r.bottom) }; }),
    };
  })()`)
}

async function checkChatLayouts() {
  for (const [w, h, name] of [[1920, 1080, '13-chat-1920x1080'], [1440, 900, '14-chat-1440x900'], [1280, 720, '15-chat-1280x720']]) {
    await goto('/app/interview/5?mode=comprehensive', w, h, '面试进行中')
    await sleep(700)
    const m = await chatMetrics()
    const aligned = m.headerInnerW === m.mainW && m.footerInnerW === m.mainW
    const wider = m.mainW >= 1000 && m.mainW <= 1120
    const noOverflow = m.docScrollW <= m.vw && m.mainScrollW <= m.mainClientW + 1 &&
      m.bubbles.every((b) => b.left >= 0 && b.right <= m.vw)
    const aiWide = m.bubbles.filter((b) => b.role === 'AI').some((b) => b.width > 768)
    check(`UI-03 ${w}×${h} 对话区放宽到 1000–1120 且顶栏/消息区/输入区对齐、无横向溢出`,
      aligned && wider && noOverflow && aiWide, JSON.stringify({ aligned, wider, noOverflow, aiWide, mainW: m.mainW, header: m.headerInnerW, footer: m.footerInnerW, bubbles: m.bubbles.slice(0, 4), docScrollW: m.docScrollW, vw: m.vw }))
    await shot(name)
  }

  // 移动端 390×844 与 320×568
  for (const [w, h, name] of [[390, 844, '16-chat-390x844'], [320, 568, '17-chat-320x568']]) {
    await goto('/app/interview/5?mode=comprehensive', w, h, '面试进行中')
    await sleep(700)
    const m = await chatMetrics()
    const noOverflow = m.docScrollW <= m.vw && m.mainScrollW <= m.mainClientW + 1 &&
      m.bubbles.every((b) => b.left >= 0 && b.right <= m.vw)
    const inputVisible = m.inputTop >= 0 && m.inputBottom <= m.vh && m.sendRight <= m.vw && m.sendLeft >= 0 && m.sendTop >= 0 && m.sendBottom <= m.vh
    const headerInView = m.headerButtons.every((b) => b.left >= 0 && b.right <= m.vw && b.top >= 0 && b.bottom <= 130)
    check(`UI-03 ${w}×${h} 移动端无横向溢出、输入区与发送按钮及顶栏按钮可见`,
      noOverflow && inputVisible && headerInView, JSON.stringify({ noOverflow, inputVisible, headerInView, m: { docScrollW: m.docScrollW, vw: m.vw, inputTop: m.inputTop, inputBottom: m.inputBottom, send: { l: m.sendLeft, r: m.sendRight, t: m.sendTop, b: m.sendBottom }, headerButtons: m.headerButtons } }))
    await shot(name)
  }
}

async function inputStateSnapshot() {
  return evaluate(`(() => {
    const ta = document.querySelector('textarea[aria-label="输入您的回答"]');
    const r = ta.getBoundingClientRect();
    return { value: ta.value, height: Math.round(r.height), inlineHeight: ta.style.height, focused: document.activeElement === ta, scrollTop: ta.scrollTop, scrollHeight: ta.scrollHeight, clientHeight: ta.clientHeight };
  })()`)
}

async function setTextareaValue(value) {
  await evaluate(`(() => {
    const ta = document.querySelector('textarea[aria-label="输入您的回答"]');
    const setter = Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set;
    setter.call(ta, ${JSON.stringify(value)});
    ta.dispatchEvent(new Event('input', { bubbles: true }));
  })()`)
}

async function checkChatInputAndScroll() {
  await goto('/app/interview/5?mode=comprehensive', 1440, 900, '面试进行中')
  await sleep(700)
  const idle = await inputStateSnapshot()
  check('UI-04 空白未聚焦输入框紧凑（约 52–56px）', idle.height >= 52 && idle.height <= 56 && idle.value === '', JSON.stringify(idle))
  await shot('18-chat-input-idle')

  // 聚焦展开（真实鼠标点击）
  const taRect = await evaluate(`(() => { const r = document.querySelector('textarea[aria-label="输入您的回答"]').getBoundingClientRect(); return { x: r.left + r.width / 2, y: r.top + r.height / 2 }; })()`)
  await mouseClick(taRect.x, taRect.y)
  await sleep(350)
  const focused = await inputStateSnapshot()
  check('UI-04 聚焦后平滑展开到舒适高度（≥112px）', focused.focused && focused.height >= 112, JSON.stringify(focused))
  await shot('19-chat-input-focused')

  // 输入多行增长
  const multi = Array.from({ length: 6 }, (_, i) => `第 ${i + 1} 行回答内容`).join('\n')
  await setTextareaValue(multi)
  await sleep(320)
  const grown = await inputStateSnapshot()
  check('UI-04 多行输入随内容增长', grown.height > focused.height && grown.height <= 320, JSON.stringify(grown))
  await shot('20-chat-input-multiline')

  // 长文本封顶 + 内部滚动
  const longText = Array.from({ length: 24 }, (_, i) => `第 ${i + 1} 行：${'很长的回答内容'.repeat(8)}`).join('\n')
  await setTextareaValue(longText)
  await sleep(320)
  const capped = await inputStateSnapshot()
  check('UI-04 超长输入达到上限（≤320px）后内部滚动', capped.height <= 320 && capped.height >= 280 && capped.scrollHeight > capped.clientHeight, JSON.stringify(capped))
  await shot('21-chat-input-capped')

  // 失焦保留草稿
  await evaluate(`document.querySelector('textarea[aria-label="输入您的回答"]').blur()`)
  await sleep(320)
  const blurredDraft = await inputStateSnapshot()
  check('UI-04 有草稿失焦：保留草稿与可识别高度', !blurredDraft.focused && blurredDraft.value === longText && blurredDraft.height === capped.height, JSON.stringify(blurredDraft))

  // 清空后失焦回到紧凑
  await setTextareaValue('')
  await sleep(320)
  const cleared = await inputStateSnapshot()
  check('UI-04 空白失焦恢复紧凑高度', cleared.height >= 52 && cleared.height <= 56 && cleared.value === '', JSON.stringify(cleared))

  // 历史消息滚动：向上查看时聚焦/展开输入框不拉回底部，新消息也不拉回底部
  const scrollState = await evaluate(`(() => {
    const main = document.querySelector('main[aria-label="面试对话"]');
    main.scrollTop = 0;
    main.dispatchEvent(new Event('scroll'));
    return { scrollTop: main.scrollTop, scrollHeight: main.scrollHeight, clientHeight: main.clientHeight };
  })()`)
  await evaluate(`document.querySelector('textarea[aria-label="输入您的回答"]').focus()`)
  await sleep(350)
  const afterExpand = await evaluate(`document.querySelector('main[aria-label="面试对话"]').scrollTop`)
  check('UI-04 查看历史消息时输入框展开不强制拉回底部', scrollState.scrollHeight > scrollState.clientHeight && afterExpand === 0,
    JSON.stringify({ scrollState, afterExpand }))
  await shot('22-chat-history-scrolled-input-expanded')

  // AI 流式回答期间用户向上查看历史：回答到达后不强制跳回底部
  chatSubmitMode = 'success'
  await setTextareaValue('这是一条用于验证历史滚动的回答')
  await sleep(250)
  await evaluate(`document.querySelector('button[aria-label="发送回答"]').click()`)
  await sleep(180)
  await evaluate(`(() => { const main = document.querySelector('main[aria-label="面试对话"]'); main.scrollTop = 0; main.dispatchEvent(new Event('scroll')); })()`)
  await sleep(1100)
  const afterNewMessage = await evaluate(`(() => {
    const main = document.querySelector('main[aria-label="面试对话"]');
    return { scrollTop: main.scrollTop, scrollHeight: main.scrollHeight, clientHeight: main.clientHeight, text: main.innerText.slice(-120), userMsgCount: Array.from(main.querySelectorAll('.flex-row-reverse')).length };
  })()`)
  check('UI-04 AI 回答到达时用户正在查看历史：不强制跳回底部', afterNewMessage.scrollTop === 0 && afterNewMessage.text.includes('下面继续追问'), JSON.stringify(afterNewMessage))
  await shot('23-chat-history-new-message-no-jump')

  // 回到底部后发送：正常滚动到底部
  await evaluate(`(() => { const main = document.querySelector('main[aria-label="面试对话"]'); main.scrollTop = main.scrollHeight; main.dispatchEvent(new Event('scroll')); })()`)
  await sleep(200)
  await setTextareaValue('这是发送后应自动滚到底部的回答')
  await sleep(200)
  await evaluate(`document.querySelector('button[aria-label="发送回答"]').click()`)
  await sleep(1600)
  const afterBottomSend = await evaluate(`(() => { const main = document.querySelector('main[aria-label="面试对话"]'); return { scrollTop: main.scrollTop, scrollHeight: main.scrollHeight, clientHeight: main.clientHeight, text: main.innerText.slice(-100) }; })()`)
  const atBottom = afterBottomSend.scrollHeight - afterBottomSend.scrollTop - afterBottomSend.clientHeight < 4
  check('UI-04 在底部发送成功后自动滚动到最新消息并清空输入', atBottom && afterBottomSend.text.includes('下面继续追问') &&
    (await evaluate(`document.querySelector('textarea[aria-label="输入您的回答"]').value === ''`)), JSON.stringify(afterBottomSend))
  await shot('24-chat-send-success-bottom')

  // 发送失败（受控模拟 500）：内容保留在对话中并可重试
  chatSubmitMode = 'fail'
  await setTextareaValue('这条回答发送时会遇到模拟网络失败')
  await sleep(200)
  await evaluate(`document.querySelector('button[aria-label="发送回答"]').click()`)
  await sleep(3200)
  const failState = await evaluate(`(() => {
    const main = document.querySelector('main[aria-label="面试对话"]');
    const retry = Array.from(main.querySelectorAll('button')).find((b) => b.textContent.includes('点击重试'));
    return { text: main.innerText.slice(-300), hasUserContent: main.innerText.includes('这条回答发送时会遇到模拟网络失败'), hasRetry: !!retry, textareaValue: document.querySelector('textarea[aria-label="输入您的回答"]').value, connecting: !!document.querySelector('button[aria-label="发送回答"]')?.disabled };
  })()`)
  check('UI-04 发送失败：回答内容保留在对话中且提供「点击重试」', failState.hasUserContent && failState.hasRetry, JSON.stringify(failState))
  await shot('25-chat-send-failure')
  chatSubmitMode = 'success'

  // 面试结束状态禁用规则保持
  // 通过 mock 切换会话状态需要重新加载；此处在独立路由前更新 mock 返回
}

async function checkChatEndedState() {
  // 临时将 sessionInfo 状态改为 FINISHED：通过 chatSubmitMode 之外的独立标志不可行，直接新增全局变量
  endedMode = true
  await goto('/app/interview/5?mode=comprehensive', 1440, 900, '面试已结束')
  await sleep(600)
  const ended = await evaluate(`(() => {
    const ta = document.querySelector('textarea[aria-label="输入您的回答"]');
    const send = document.querySelector('button[aria-label="发送回答"]');
    return { disabled: ta.disabled, placeholder: ta.placeholder, sendDisabled: send.disabled, height: Math.round(ta.getBoundingClientRect().height), text: document.body.innerText.includes('面试已结束') };
  })()`)
  check('UI-04 面试结束：输入禁用、提示清晰、高度紧凑', ended.disabled && ended.sendDisabled && ended.placeholder.includes('面试已结束') && ended.text && ended.height <= 56, JSON.stringify(ended))
  await shot('26-chat-ended-disabled')
  endedMode = false
}

/* ───────────── 场景 4：减少动态效果 ───────────── */
async function checkReducedMotion() {
  await send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-reduced-motion', value: 'reduce' }] })
  await goto('/app/interview/5?mode=comprehensive', 1440, 900, '面试进行中')
  await sleep(500)
  const styles = await evaluate(`(() => {
    const ta = document.querySelector('textarea[aria-label="输入您的回答"]');
    const main = document.querySelector('main[aria-label="面试对话"]');
    return {
      inputTransition: getComputedStyle(ta).transitionDuration,
      msgAnimation: getComputedStyle(main.querySelector('.msg-enter, .msg-enter-user') || main).animationDuration,
      match: matchMedia('(prefers-reduced-motion: reduce)').matches,
    };
  })()`)
  const reduceApplied = parseFloat(styles.inputTransition) <= 0.01 || styles.inputTransition === '0s' || styles.inputTransition === '1e-06s' || styles.inputTransition.startsWith('0.000001')
  check('UI-05 系统减少动态效果时过渡时长压到近 0 且页面仍可用', styles.match && reduceApplied, JSON.stringify(styles))
  // 操作仍可用：输入并聚焦
  await evaluate(`document.querySelector('textarea[aria-label="输入您的回答"]').focus()`)
  await setTextareaValue('减少动态效果下仍可输入')
  await sleep(100)
  const ok = await evaluate(`document.querySelector('textarea[aria-label="输入您的回答"]').value === '减少动态效果下仍可输入'`)
  check('UI-05 减少动态效果下输入交互正常', ok)
  await shot('27-reduced-motion-chat')
  await send('Emulation.setEmulatedMedia', { features: [] })

  // 下拉动画在减少动态效果下仍可操作
  await send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-reduced-motion', value: 'reduce' }] })
  await reachSetupStep3(1440, 900)
  const t = await triggerCenter('#setup-level')
  await sleep(200)
  await mouseClick(t.x, t.y)
  await sleep(150)
  const snap = await dropdownSnapshot()
  const transition = await evaluate(`(() => { const lb = document.querySelector('[role="listbox"]'); return lb ? getComputedStyle(lb).transitionDuration : ''; })()`)
  check('UI-05 减少动态效果下下拉菜单仍可打开并选择', !!snap && snap.options.length === 5 && parseFloat(transition) <= 0.01, JSON.stringify({ transition, count: snap?.options.length }))
  await send('Emulation.setEmulatedMedia', { features: [] })
}

/* ───────────── 执行 ───────────── */
try {
  await checkSidebarModal()
  await checkSetupDropdown()
  await checkChatLayouts()
  await checkChatInputAndScroll()
  await checkChatEndedState()
  await checkReducedMotion()
} catch (err) {
  console.error('FATAL', err)
  check('脚本执行未中断', false, err?.stack || String(err))
} finally {
  writeFileSync(join(OUT, 'browser-report.json'), JSON.stringify({
    generatedAt: new Date().toISOString(),
    environment: { base: BASE, browser: CHROME, mode: 'Chrome DevTools Protocol + 模拟接口（无真实后端，未提交真实业务数据）' },
    total: results.length,
    passed: results.filter((r) => r.ok).length,
    results,
  }, null, 2))
  console.log(`\nSUMMARY ${results.filter((r) => r.ok).length}/${results.length} passed`)
  try { await send('Page.removeScriptToEvaluateOnNewDocument', { identifier: injectedScriptId }) } catch { /* ignore */ }
  ws.close()
  chrome.kill()
}
