#!/usr/bin/env node
/**
 * UIX-01 Agent A 真实浏览器冒烟与截图脚本（Chrome DevTools Protocol）。
 *
 * 用途：本机无后端服务时，以「脱敏模拟接口响应」在真实 Chromium 中加载 Vite 开发页面，
 * 验证布局、导航、互斥视图、更多菜单、答题提交、空/错状态与 320–1440px 响应式。
 * 注意：这是带网络拦截的页面级验证，不是端到端联调，也不代表真实账号数据。
 *
 * 使用：先启动 `Front` 的 dev server（默认 http://localhost:5173），再执行
 *   node test-scripts/uix01a-uiux-browser-check.mjs
 */
import { spawn } from 'node:child_process'
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'

const CHROME = process.env.UX_CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const BASE = process.env.UX_BASE || 'http://localhost:5173'
const OUT = resolve('docs/测试文档/UIX-01-A')
const PORT = Number(process.env.UX_CDP_PORT || 9333)
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

mkdirSync(OUT, { recursive: true })

/* ───────────── Mock API 数据（脱敏样例，仅供页面验证） ───────────── */
const WEEK = { startDate: '2026-12-14', endDate: '2026-12-21', practiceCount: 22, doneQuestionCount: 18, correctRate: 0.72, practiceTimeMinutes: 95, activeDays: 4 }
const MODULES = [
  { id: 1, name: 'Java 基础', categoryCode: 'backend', categoryName: '后端', description: '面向对象、异常处理、泛型与基础语法等后端高频考点。', questionTypes: ['SINGLE'], totalQuestionCount: 60, doneQuestionCount: 25, progressPercent: 42, ctaText: '继续练习', ctaType: 'CONTINUE' },
  { id: 2, name: 'Java 集合框架', categoryCode: 'backend', categoryName: '后端', description: 'List / Map / Set 底层结构、扩容机制与并发容器选型。', questionTypes: ['SINGLE', 'MULTI'], totalQuestionCount: 40, doneQuestionCount: 12, progressPercent: 30, ctaText: '继续练习', ctaType: 'CONTINUE' },
  { id: 3, name: 'Java 并发编程', categoryCode: 'backend', categoryName: '后端', description: '线程池、锁、CAS、AQS 与内存可见性核心面试题。', questionTypes: ['SINGLE', 'MULTI'], totalQuestionCount: 32, doneQuestionCount: 0, progressPercent: 0, ctaText: '开始练习', ctaType: 'START' },
  { id: 4, name: 'Spring 原理', categoryCode: 'backend', categoryName: '后端', description: 'IOC、AOP、自动装配与事务传播等进阶知识点。', questionTypes: ['SINGLE'], totalQuestionCount: 45, doneQuestionCount: 8, progressPercent: 18, ctaText: '继续练习', ctaType: 'CONTINUE' },
  { id: 5, name: 'MySQL 数据库', categoryCode: 'backend', categoryName: '后端', description: '索引、事务隔离、锁机制与慢查询优化。', questionTypes: ['SINGLE'], totalQuestionCount: 50, doneQuestionCount: 15, progressPercent: 30, ctaText: '继续练习', ctaType: 'CONTINUE' },
  { id: 6, name: '算法与数据结构', categoryCode: 'algorithm', categoryName: '算法', description: '数组、双指针、树图与动态规划高频题型。', questionTypes: ['SINGLE'], totalQuestionCount: 30, doneQuestionCount: 0, progressPercent: 0, ctaText: '开始算法练习', ctaType: 'START' },
]
const MODULE_PROGRESS = MODULES.map((m, i) => ({ moduleId: m.id, moduleName: m.name, availableCount: m.totalQuestionCount, doneCount: m.doneQuestionCount, progressPercent: m.progressPercent, ctaType: i === 0 ? 'CONTINUE' : m.ctaType }))
const QUESTIONS = [
  { id: 201, moduleId: 2, moduleName: 'Java 集合框架', type: 1, typeText: '单选题', difficulty: 2, difficultyText: '中等', stem: 'ArrayList 与 LinkedList 在随机访问和中间插入场景下的复杂度差异？', tags: ['集合'], points: [{ id: 1, name: '集合框架' }], favorited: true },
  { id: 202, moduleId: 3, moduleName: 'Java 并发编程', type: 2, typeText: '多选题', difficulty: 3, difficultyText: '困难', stem: 'ConcurrentHashMap 在 JDK 1.8 中如何保证线程安全？', tags: [], points: [{ id: 2, name: '并发容器' }], favorited: false },
  { id: 203, moduleId: 4, moduleName: 'Spring 原理', type: 2, typeText: '多选题', difficulty: 2, difficultyText: '中等', stem: 'Spring 事务在什么情况下会失效？', tags: [], points: [{ id: 3, name: '事务' }], favorited: false },
  { id: 204, moduleId: 5, moduleName: 'MySQL 数据库', type: 1, typeText: '单选题', difficulty: 1, difficultyText: '简单', stem: 'MySQL 为什么选择 B+ 树作为索引结构？', tags: ['索引'], points: [], favorited: false },
]
const FAVORITES = [
  { questionId: 201, moduleId: 2, moduleName: 'Java 集合框架', type: 1, typeText: '单选题', difficulty: 2, difficultyText: '中等', stem: 'HashMap 的扩容机制是什么？为什么容量总是 2 的幂？', available: true },
  { questionId: 202, moduleId: 3, moduleName: 'Java 并发编程', type: 2, typeText: '多选题', difficulty: 3, difficultyText: '困难', stem: 'ThreadPoolExecutor 的核心参数与拒绝策略有哪些？', available: true },
  { questionId: 204, moduleId: 5, moduleName: 'MySQL 数据库', type: 1, typeText: '单选题', difficulty: 2, difficultyText: '中等', stem: 'MySQL 为什么选择 B+ 树作为索引结构？', available: false },
]
const MISTAKES = [
  { questionId: 301, moduleId: 2, moduleName: 'Java 集合框架', type: 1, difficulty: 2, stem: '关于 HashMap 的底层结构与扩容机制，下列说法正确的是？', lastWrongAt: '2026-12-16 21:15:00', mastery: 0, starred: true, reasonCode: 'MEMORY', note: '记住负载因子 0.75，扩容后元素重新分布。', points: ['HashMap'] },
  { questionId: 302, moduleId: 3, moduleName: 'Java 并发编程', type: 2, difficulty: 3, stem: '以下关于 ThreadPoolExecutor 拒绝策略的说法，正确的有哪些？', lastWrongAt: '2026-12-16 20:02:00', mastery: 1, starred: true, reasonCode: 'UNDERSTANDING', note: '', points: ['线程池'] },
  { questionId: 303, moduleId: 5, moduleName: 'MySQL 数据库', type: 3, difficulty: 2, stem: '在可重复读隔离级别下，InnoDB 通过 MVCC 完全避免了幻读。', lastWrongAt: '2026-12-15 19:40:00', mastery: 1, starred: false, reasonCode: 'KNOWLEDGE_GAP', note: '当前读场景仍需 next-key lock。', points: ['事务隔离'] },
  { questionId: 304, moduleId: 1, moduleName: 'Java 基础', type: 1, difficulty: 1, stem: '以下代码中，关于字符串拼接与 intern() 的说法正确的是？', lastWrongAt: '2026-12-14 18:10:00', mastery: 0, starred: false, reasonCode: 'CARELESS', note: '', points: ['String'] },
  { questionId: 305, moduleId: 4, moduleName: 'Spring 原理', type: 2, difficulty: 2, stem: 'Spring AOP 中 JDK 动态代理与 CGLIB 代理的区别包括哪些？', lastWrongAt: '2026-12-13 22:05:00', mastery: 2, starred: false, reasonCode: 'UNDERSTANDING', note: '', points: ['AOP'] },
  { questionId: 306, moduleId: 5, moduleName: 'MySQL 数据库', type: 1, difficulty: 2, stem: 'MySQL 持久化方式与索引失效场景，哪项正确？', lastWrongAt: '2026-12-12 20:30:00', mastery: 0, starred: false, reasonCode: 'KNOWLEDGE_GAP', note: '', points: ['持久化'] },
]
function questionPayload(qid) {
  return {
    questionId: qid, moduleId: 2, moduleName: 'Java 集合框架', mode: 'normal', type: 1, typeText: '单选题', difficulty: 2, difficultyText: '中等',
    stem: '关于 ArrayList 与 LinkedList 的说法，以下哪一项是正确的？',
    options: [
      { key: 'A', text: 'ArrayList 在中间位置插入元素的平均时间复杂度为 O(1)' },
      { key: 'B', text: 'LinkedList 基于双向链表实现，头尾插入和删除的时间复杂度为 O(1)' },
      { key: 'C', text: '两者都实现了 RandomAccess 接口，支持 O(1) 随机访问' },
      { key: 'D', text: 'LinkedList 在内存中连续存储，因此遍历速度一定快于 ArrayList' },
    ],
    progressCurrent: 3, progressTotal: 10, progressPercent: 30, hasPrev: true, hasNext: true, favorited: false, points: [],
  }
}
const REMINDER = { sessionId: 88, title: 'Java 后端模拟面试', finishedAt: '2026-12-17 22:10:00', totalScore: 82 }
const OK = (data) => ({ status: 200, body: { code: 0, message: 'success', data } })
const FAIL = (message = '服务暂时不可用', code = 500) => ({ status: 500, body: { code, message, data: null } })

let scenario = 'normal'
let currentRole = 'USER'

function handleApi(method, url, postBody) {
  const u = new URL(url)
  const p = u.pathname

  if (p === '/version.json') return { status: 200, body: { version: 'uix-mock-v1' } }
  if (p === '/api/users/me') {
    return OK({ id: 1, username: '文杰', email: 'demo@example.com', role: currentRole, status: 1, continuousCheckinDays: 8, doneQuestionCount: 186 })
  }
  if (p === '/api/dashboard/summary') {
    if (scenario === 'dashboard-error') return FAIL('摘要请求失败')
    const quotaError = scenario === 'quota-error'
    return OK({
      doneQuestionCount: 186, totalPracticeCount: 412, correctRate: 0.72, interviewCount: 3, totalPracticeTimeMinutes: 1240,
      continuousCheckinDays: 8, remainingDailyInterviews: quotaError ? null : 2, interviewQuotaAvailable: !quotaError, maxDailyInterviews: 6, week: WEEK,
    })
  }
  if (p === '/api/dashboard/today') {
    if (scenario === 'dashboard-error') return FAIL('今日看板请求失败')
    return OK({
      week: WEEK,
      goal: { weeklyQuestionGoal: 30, doneQuestionCount: 18, progressPercent: 60, achieved: false, updatedAt: null },
      weakPoints: [
        { pointId: 101, pointName: '集合框架', sampleCount: 7, wrongCount: 4, correctRate: 0.42, availableCount: 6, reason: '近 30 天 7 道题中错 4 道' },
        { pointId: 102, pointName: 'JVM 内存模型', sampleCount: 5, wrongCount: 2, correctRate: 0.6, availableCount: 8, reason: '近 30 天 5 道题中错 2 道' },
        { pointId: 103, pointName: 'SQL 索引优化', sampleCount: 4, wrongCount: 2, correctRate: 0.5, availableCount: 5, reason: '近 30 天 4 道题中错 2 道' },
      ],
      tasks: [
        { type: 'MISTAKE', title: '重点错题回顾', reason: '3 道重点错题超过 7 天未复习', availableCount: 3, ctaText: '去复习', actionType: 'MISTAKES' },
        { type: 'WEAK_POINT', title: '集合框架', reason: '近 30 天正确率 42%，6 道同类题出错', availableCount: 6, ctaText: '练 6 道', actionType: 'PRACTICE_POINT', pointId: 101 },
        { type: 'MODULE', title: 'Java 并发编程', reason: '已练 0/32 道，尚未开始', availableCount: 32, ctaText: '开始练习', actionType: 'PRACTICE_MODULE', moduleId: 3 },
      ],
      moduleProgress: MODULE_PROGRESS,
      recentLearning: { moduleId: 2, moduleName: 'Java 集合框架', questionId: 201, answeredAt: '2026-12-17 21:40:00', doneCount: 25, availableCount: 60 },
      recentReport: { ...REMINDER },
      reminder: scenario === 'no-reminder' ? null : { ...REMINDER },
    })
  }
  if (p.startsWith('/api/checkin/heatmap')) {
    return OK({ month: u.searchParams.get('month') || '2026-12', checkedDays: [1, 2, 4, 5, 6, 8, 9, 10, 11, 12, 13, 15, 16, 17], continuousDays: 8 })
  }
  if (p === '/api/checkin') return OK({ checkedIn: true, continuousDays: 9 })
  if (p === '/api/users/me/learning-goal') {
    const goal = postBody && typeof postBody.weeklyQuestionGoal === 'number' ? postBody.weeklyQuestionGoal : 20
    return OK({ weeklyQuestionGoal: goal, doneQuestionCount: 18, progressPercent: Math.min(100, Math.round((18 / goal) * 100)), achieved: goal <= 18, updatedAt: '2026-12-18T10:00:00' })
  }
  if (p.startsWith('/api/dashboard/reminders/')) return OK({ sessionId: 88, dismissed: true })
  if (p === '/api/interviews/resume/quota') return OK({ remainingResumeOptimizations: 1, maxResumeOptimizations: 1, totalRemaining: 1 })
  if (p === '/api/practice/modules') {
    return OK({
      directions: [
        { id: 1, code: 'backend', name: '后端', active: true },
        { id: 2, code: 'frontend', name: '前端', active: false },
        { id: 3, code: 'algorithm', name: '算法', active: false },
      ],
      categories: [
        { directionId: 1, code: 'java', name: 'Java', active: true },
        { directionId: 1, code: 'spring', name: 'Spring', active: false },
        { directionId: 1, code: 'database', name: 'MySQL', active: false },
        { directionId: 2, code: 'frontend', name: '前端', active: false },
        { directionId: 3, code: 'algorithm', name: '算法', active: false },
      ],
      list: MODULES,
      mistakeEntry: { enabled: true, mistakeCount: 6, buttonText: '错题本' },
    })
  }
  if (p === '/api/practice/knowledge-points') return OK([{ id: 1, name: '集合框架' }, { id: 2, name: '并发容器' }, { id: 3, name: '事务' }])
  if (p === '/api/practice/questions') {
    const keyword = u.searchParams.get('keyword') || ''
    const list = keyword || u.searchParams.get('difficulty') ? QUESTIONS.slice(0, keyword ? 4 : 2) : []
    return OK({ list, page: Number(u.searchParams.get('page') || 1), size: 10, total: list.length ? 12 : 0 })
  }
  if (p === '/api/practice/favorites') return OK({ list: FAVORITES, page: 1, size: 10, total: FAVORITES.length })
  if (/^\/api\/practice\/modules\/\d+\/(next|prev)$/.test(p)) return OK(questionPayload(201))
  if (/^\/api\/practice\/modules\/\d+\/questions\/\d+$/.test(p)) {
    const qid = Number(p.split('/').pop())
    return OK(questionPayload(qid))
  }
  if (/^\/api\/practice\/questions\/\d+\/submit$/.test(p)) {
    const answers = Array.isArray(postBody?.answers) ? postBody.answers : []
    const correct = answers.length === 1 && answers[0] === 'B'
    return OK({
      correct, correctAnswers: ['B'], analysis: '',
      explanations: [
        'ArrayList 底层是动态数组，随机访问 O(1)；但在中间位置插入或删除需要移动后续元素，平均时间复杂度为 O(n)。',
        'LinkedList 底层是双向链表，已知节点时头尾增删为 O(1)；但不支持随机访问，get(i) 需要 O(n) 遍历。',
        '遍历场景下 ArrayList 的 CPU 缓存局部性通常更好，实际性能往往优于 LinkedList。',
      ],
      tags: ['集合框架', 'ArrayList', 'LinkedList'], autoAddedToMistakes: !correct, autoRemovedFromMistakes: false, hasNext: true, finished: false, attemptId: postBody?.attemptId,
    })
  }
  if (/^\/api\/practice\/questions\/\d+\/history$/.test(p)) {
    return OK({ questionId: 201, list: [{ recordId: null, answers: ['A'], correct: false, timeCostMs: null, answeredAt: '2026-12-01T08:00:00' }], page: 1, size: 5, total: 1 })
  }
  if (/^\/api\/practice\/favorites\/\d+$/.test(p)) {
    const fav = method !== 'DELETE'
    return OK({ questionId: 201, favorited: fav, favoriteCount: fav ? 4 : 3 })
  }
  if (/^\/api\/practice\/questions\/\d+\/mistake$/.test(p)) return OK({ questionId: 201, added: true })
  if (p === '/api/mistakes') {
    return OK({ list: MISTAKES, page: 1, size: 6, total: MISTAKES.length })
  }
  if (p === '/api/mistakes/stats') {
    if (scenario === 'stats-error') return FAIL('错题统计服务不可用')
    return OK({ todayResolved: 2, consecutiveReviewDays: 4, weeklyResolved: 3, totalMistakes: 6 })
  }
  if (/^\/api\/mistakes\/questions\/\d+\/study$/.test(p)) {
    if (method === 'PUT' || method === 'PATCH') return OK({ questionId: 301, reasonCode: 'MEMORY', note: '新笔记', starred: false, mastery: 1 })
    return OK({ questionId: 301, reasonCode: 'MEMORY', note: '记住负载因子 0.75', starred: true, mastery: 0 })
  }
  if (/^\/api\/mistakes\/questions\/\d+$/.test(p)) {
    if (method === 'DELETE') return OK({ removed: true, mistakeCount: 5 })
    return OK({
      questionId: 301, moduleId: 2, moduleName: 'Java 集合框架', type: 1, difficulty: 2,
      stem: '关于 HashMap 的底层结构与扩容机制，下列说法正确的是？',
      options: [{ key: 'A', text: '默认容量 16，负载因子 0.75' }, { key: 'B', text: '扩容为原来的 3 倍' }],
      correctAnswers: ['A'], lastWrongAnswers: ['B'], lastWrongAt: '2026-12-16 21:15:00',
      explanations: ['HashMap 默认容量 16，负载因子 0.75；当元素数量超过阈值时扩容为原来的 2 倍。'],
      points: ['HashMap'], tags: ['集合'], mastery: 0, starred: true, reasonCode: 'MEMORY', note: '记住负载因子 0.75',
    })
  }
  if (p.startsWith('/api/admin/users')) return OK({ list: [], page: 1, size: 10, total: 0 })
  if (p.startsWith('/api/admin/questions')) return OK({ list: [], page: 1, size: 10, total: 0 })
  if (p.startsWith('/api/admin/directions')) return OK([])
  if (p.startsWith('/api/admin/categories')) return OK([])
  if (p.startsWith('/api/admin/modules')) return OK({ list: [], page: 1, size: 20, total: 0 })
  if (p === '/api/interviews/feature-flags') return OK({})
  if (p === '/api/auth/logout') return OK(null)
  return OK(null)
}

/* ───────────── CDP 基础 ───────────── */
const profileDir = mkdtempSync(join(tmpdir(), 'uix-a-chrome-'))
const chrome = spawn(CHROME, [
  '--headless=new', '--disable-gpu', '--no-first-run', '--no-default-browser-check', '--hide-scrollbars',
  `--remote-debugging-port=${PORT}`, `--user-data-dir=${profileDir}`, 'about:blank',
], { stdio: 'ignore' })

async function getTarget() {
  for (let i = 0; i < 40; i += 1) {
    try {
      const res = await fetch(`http://127.0.0.1:${PORT}/json/list`)
      const list = await res.json()
      const page = list.find((t) => t.type === 'page')
      if (page) return page
    } catch {
      /* retry */
    }
    await sleep(250)
  }
  throw new Error('Chrome DevTools endpoint not ready')
}

const target = await getTarget()
const ws = new WebSocket(target.webSocketDebuggerUrl)
await new Promise((resolveReady, rejectReady) => {
  ws.onopen = resolveReady
  ws.onerror = rejectReady
})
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
  const handlers = listeners.get(msg.method) || []
  for (const fn of handlers) void fn(msg.params)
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
function record(name, info) {
  results.push({ name, ...info })
  console.log(`[${name}]`, JSON.stringify(info))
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
    // N01 场景：检索请求延迟返回，用于复现跨视图竞态
    if (scenario === 'slow-search' && new URL(request.url).pathname === '/api/practice/questions') {
      await sleep(2500)
    }
    const mocked = handleApi(request.method, request.url, postBody)
    const body = JSON.stringify(mocked.body)
    await send('Fetch.fulfillRequest', {
      requestId,
      responseCode: mocked.status,
      responseHeaders: headers,
      body: Buffer.from(body, 'utf8').toString('base64'),
    })
  } catch (err) {
    console.error('mock handler error', err)
  }
})

await send('Page.enable')
await send('Runtime.enable')
await send('Fetch.enable', {
  patterns: [
    { urlPattern: 'http://localhost:8084/api/*', requestStage: 'Request' },
    { urlPattern: 'https://api.augensternchat.cn/api/*', requestStage: 'Request' },
    { urlPattern: '*version.json*', requestStage: 'Request' },
  ],
})
const { identifier: injectedScriptId } = await send('Page.addScriptToEvaluateOnNewDocument', {
  source: "try { localStorage.setItem('im_token','uix-mock-token'); localStorage.setItem('im_role','USER'); localStorage.setItem('im:onboarding_completed','true'); } catch (e) {}",
})

async function evaluate(expression, awaitPromise = true) {
  const res = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise })
  if (res.exceptionDetails) throw new Error(res.exceptionDetails.text || 'evaluate failed')
  return res.result?.value
}
async function setViewport(width, height) {
  await send('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile: width < 768 })
  await send('Emulation.setTouchEmulationEnabled', { enabled: width < 768 })
}
async function goto(path, width, height, waitMs = 1300) {
  await setViewport(width, height)
  await send('Page.navigate', { url: `${BASE}${path}` })
  await sleep(waitMs)
}
async function shot(name) {
  const res = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false })
  const file = join(OUT, `${name}.png`)
  writeFileSync(file, Buffer.from(res.data, 'base64'))
  return file
}
async function layoutInfo() {
  return evaluate(`(() => {
    const aside = document.querySelector('aside[aria-label="主导航"]');
    const bottom = document.querySelector('nav[aria-label="底部导航"]');
    const hero = document.querySelector('.ui-card-hero');
    const heroCta = hero ? hero.querySelector('a') : null;
    const tasks = [...document.querySelectorAll('h2')].find((h) => h.textContent.includes('今日任务'));
    const text = document.body.innerText;
    return {
      path: location.pathname + location.search,
      innerWidth: window.innerWidth,
      scrollWidth: document.documentElement.scrollWidth,
      bodyScrollWidth: document.body.scrollWidth,
      sidebarDisplay: aside ? getComputedStyle(aside).display : 'missing',
      sidebarWidth: aside ? Math.round(aside.getBoundingClientRect().width) : 0,
      bottomNavDisplay: bottom ? getComputedStyle(bottom).display : 'missing',
      heroCtaBottom: heroCta ? Math.round(heroCta.getBoundingClientRect().bottom) : null,
      tasksTop: tasks ? Math.round(tasks.getBoundingClientRect().top) : null,
      textSample: text.slice(0, 1200),
    };
  })()`)
}

try {
  /* 1. 工作台：1440 / 1024 / 768 / 390 / 320 */
  scenario = 'normal'
  await goto('/app/dashboard', 1440, 900)
  await shot('dashboard-1440')
  let info = await layoutInfo()
  const reportCount = await evaluate(`document.body.innerText.split('查看报告').length - 1`)
  record('dashboard-1440', {
    overflow: info.scrollWidth > info.innerWidth,
    sidebar: `${info.sidebarDisplay}/${info.sidebarWidth}px`,
    bottomNav: info.bottomNavDisplay,
    reportActionCount: reportCount,
    heroCtaBottom: info.heroCtaBottom,
    tasksTop: info.tasksTop,
    hasKeyTexts: ['继续学习', '今日任务', '最近活动', '需要加强', '本周学习目标'].filter((t) => info.textSample.includes(t)),
    f01ReportsEntry: await evaluate(`!!document.querySelector('a[href="/app/reports"]')`),
    f01NoMisleadingAllRecords: await evaluate(`!document.body.innerText.includes('全部记录')`),
  })

  await goto('/app/dashboard', 1024, 768)
  await shot('dashboard-1024')
  info = await layoutInfo()
  record('dashboard-1024', { overflow: info.scrollWidth > info.innerWidth, sidebar: info.sidebarDisplay, bottomNav: info.bottomNavDisplay })
  await goto('/app/dashboard', 768, 1024)
  await shot('dashboard-768')
  info = await layoutInfo()
  record('dashboard-768', { overflow: info.scrollWidth > info.innerWidth, sidebar: info.sidebarDisplay, bottomNav: info.bottomNavDisplay })
  await goto('/app/dashboard', 390, 844)
  await shot('dashboard-390')
  info = await layoutInfo()
  record('dashboard-390', {
    overflow: info.scrollWidth > info.innerWidth,
    sidebar: info.sidebarDisplay,
    bottomNav: info.bottomNavDisplay,
    heroCtaBottom: info.heroCtaBottom,
    tasksTop: info.tasksTop,
    firstScreenHasHeroCta: info.heroCtaBottom !== null && info.heroCtaBottom <= 844,
    firstScreenHasTasksHeading: info.tasksTop !== null && info.tasksTop <= 844,
    f01ReportsEntry: await evaluate(`!!document.querySelector('a[href="/app/reports"]')`),
  })
  await goto('/app/dashboard', 320, 640)
  await shot('dashboard-320')
  info = await layoutInfo()
  record('dashboard-320', { overflow: info.scrollWidth > info.innerWidth, firstScreenHeroCta: info.heroCtaBottom !== null && info.heroCtaBottom <= 640 })

  /* 2. 学习概览 */
  await goto('/app/dashboard?view=overview', 1440, 900)
  await shot('overview-1440')
  info = await layoutInfo()
  record('overview-1440', { overflow: info.scrollWidth > info.innerWidth, texts: ['学习概览', '打卡日历', '模块进度', '薄弱知识点', '本周学习'].filter((t) => info.textSample.includes(t)) })
  await goto('/app/dashboard?view=overview', 390, 844)
  await shot('overview-390')
  info = await layoutInfo()
  record('overview-390', { overflow: info.scrollWidth > info.innerWidth })

  /* 3. 题库三视图 */
  await goto('/app/practice', 1440, 900)
  await shot('practice-modules-1440')
  info = await layoutInfo()
  record('practice-modules-1440', { overflow: info.scrollWidth > info.innerWidth, hasTablist: await evaluate(`document.querySelectorAll('[role="tab"]').length`), hasPromoCard: info.textSample.includes('智能练习能力') })
  await goto('/app/practice?keyword=HashMap&difficulty=2', 1440, 900)
  await evaluate(`(() => { const btn = [...document.querySelectorAll('button')].find((b) => b.textContent.includes('高级筛选')); if (btn) btn.click(); })()`)
  await sleep(300)
  await shot('practice-search-1440')
  info = await layoutInfo()
  record('practice-search-1440', { overflow: info.scrollWidth > info.innerWidth, comboboxes: await evaluate(`document.querySelectorAll('section:has(form) [role="combobox"]').length`), hasResultStem: info.textSample.includes('ArrayList 与 LinkedList') })
  await goto('/app/practice?favoritePage=1', 390, 844)
  await shot('practice-favorites-390')
  info = await layoutInfo()
  record('practice-favorites-390', { overflow: info.scrollWidth > info.innerWidth, hasFavoritesTitle: info.textSample.includes('我的收藏'), hasUnavailableHint: info.textSample.includes('已下架') })

  /* 3b. F02：真实路由切换（搜索 → 侧栏题库练习 → 浏览器后退/前进） */
  await setViewport(1440, 900)
  await send('Page.navigate', { url: `${BASE}/app/practice?keyword=HashMap&difficulty=2` })
  await sleep(1400)
  const f02Initial = await evaluate(`({ path: location.pathname + location.search, searchVisible: !!document.querySelector('section form'), tab: document.querySelector('[role="tab"][aria-selected="true"]')?.textContent.trim() || '' })`)
  await evaluate(`(() => { const link = [...document.querySelectorAll('a')].find((a) => a.getAttribute('href') === '/app/practice'); if (link) link.click(); })()`)
  await sleep(1000)
  const f02AfterSidebar = await evaluate(`({ path: location.pathname + location.search, searchVisible: !!document.querySelector('section form'), tab: document.querySelector('[role="tab"][aria-selected="true"]')?.textContent.trim() || '', modulesVisible: !!document.querySelector('[aria-label="全部题库"]') })`)
  await evaluate(`history.back()`)
  await sleep(1200)
  const f02AfterBack = await evaluate(`({ path: location.pathname + location.search, searchVisible: !!document.querySelector('section form'), tab: document.querySelector('[role="tab"][aria-selected="true"]')?.textContent.trim() || '' })`)
  await evaluate(`history.forward()`)
  await sleep(1000)
  const f02AfterForward = await evaluate(`({ path: location.pathname + location.search, searchVisible: !!document.querySelector('section form'), tab: document.querySelector('[role="tab"][aria-selected="true"]')?.textContent.trim() || '', modulesVisible: !!document.querySelector('[aria-label="全部题库"]') })`)
  record('practice-f02-route-sync', { f02Initial, f02AfterSidebar, f02AfterBack, f02AfterForward })

  /* 3c. N01 跨视图竞态：搜索请求挂起时切到我的收藏，迟到响应不得改写 URL/视图 */
  scenario = 'slow-search'
  await goto('/app/practice?view=search', 1440, 900, 1200)
  await evaluate(`(() => {
    const input = document.querySelector('input[type="search"]');
    if (!input) return false;
    const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
    setter.call(input, 'Java');
    input.dispatchEvent(new Event('input', { bubbles: true }));
    return true;
  })()`)
  await sleep(300)
  await evaluate(`(() => {
    const form = document.querySelector('section form');
    if (!form) return false;
    if (typeof form.requestSubmit === 'function') form.requestSubmit();
    else form.querySelector('button[type="submit"]').click();
    return true;
  })()`)
  await sleep(500)
  await evaluate(`(() => {
    const tab = [...document.querySelectorAll('[role="tab"]')].find((b) => b.textContent.includes('我的收藏'));
    if (tab) tab.click();
    return !!tab;
  })()`)
  await sleep(3200)
  const n01 = await evaluate(`({
    url: location.pathname + location.search,
    activeTab: document.querySelector('[role="tab"][aria-selected="true"]')?.textContent.trim() || '',
    searchVisible: !!document.querySelector('section form'),
  })`)
  record('practice-n01-cross-view', n01)
  scenario = 'normal'

  /* 4. 答题专注：作答前 / 提交后 */
  await goto('/app/practice/2?questionId=201', 1440, 900)
  await shot('practice-focus-1440')
  info = await layoutInfo()
  record('practice-focus-1440', { overflow: info.scrollWidth > info.innerWidth, sidebar: info.sidebarDisplay, bottomNav: info.bottomNavDisplay, hasBack: (await evaluate(`document.body.innerText.includes('返回题库')`)), moreHidden: await evaluate(`!document.querySelector('[role="menu"]')`) })
  // 选择错误选项 A 并提交
  await evaluate(`(() => { const opt = document.querySelector('label.option-label'); if (opt) opt.click(); })()`)
  await sleep(200)
  await evaluate(`(() => { const btn = [...document.querySelectorAll('button')].find((b) => b.textContent.includes('提交答案')); if (btn) btn.click(); })()`)
  await sleep(900)
  await shot('practice-focus-1440-result')
  info = await layoutInfo()
  record('practice-focus-1440-result', { overflow: info.scrollWidth > info.innerWidth, resultTexts: ['解析与知识点', '正确答案', '回答错误', '填写学习档案'].filter((t) => info.textSample.includes(t)) })
  // 打开更多菜单
  await evaluate(`(() => { const btn = document.querySelector('button[aria-label="更多操作"]'); if (btn) btn.click(); })()`)
  await sleep(300)
  record('practice-focus-more-menu', { menuVisible: await evaluate(`!!document.querySelector('[role="menu"]')`), items: await evaluate(`[...document.querySelectorAll('[role="menuitem"]')].map((b) => b.textContent.trim())`) })
  await send('Input.dispatchKeyEvent', { type: 'keyDown', key: 'Escape', code: 'Escape', windowsVirtualKeyCode: 27 })
  await send('Input.dispatchKeyEvent', { type: 'keyUp', key: 'Escape', code: 'Escape', windowsVirtualKeyCode: 27 })
  await sleep(250)
  record('practice-focus-menu-esc', { menuClosedByEsc: await evaluate(`!document.querySelector('[role="menu"]')`), stillOnQuestion: await evaluate(`document.body.innerText.includes('关于 ArrayList 与 LinkedList')`) })

  await goto('/app/practice/2?questionId=201', 390, 844)
  await shot('practice-focus-390')
  await evaluate(`(() => { const btn = document.querySelector('button[aria-label="更多操作"]'); if (btn) btn.click(); })()`)
  await sleep(300)
  await shot('practice-focus-390-menu')
  info = await layoutInfo()
  record('practice-focus-390-menu', { overflow: info.scrollWidth > innerWidth_or_null(info), sidebar: info.sidebarDisplay, bottomNav: info.bottomNavDisplay })
  await evaluate(`(() => { const opt = document.querySelector('label.option-label'); if (opt) opt.click(); })()`)
  await sleep(200)
  await evaluate(`(() => { const btn = [...document.querySelectorAll('button')].find((b) => b.textContent.includes('提交答案')); if (btn) btn.click(); })()`)
  await sleep(900)
  await shot('practice-focus-390-result')
  info = await layoutInfo()
  record('practice-focus-390-result', { overflow: info.scrollWidth > info.innerWidth, hasResult: info.textSample.includes('解析与知识点') })

  /* 5. 错题本：正常 / 更多菜单 / 统计失败 */
  scenario = 'normal'
  await goto('/app/mistakes', 1440, 900)
  await shot('mistakes-1440')
  info = await layoutInfo()
  record('mistakes-1440', { overflow: info.scrollWidth > info.innerWidth, texts: ['复习这道题', '全部掌握状态', '仅重点', '本周重练完成率'].filter((t) => info.textSample.includes(t)), visibleActionButtonsPerCard: await evaluate(`document.querySelectorAll('article button').length`) })
  await evaluate(`(() => { const btn = [...document.querySelectorAll('button')].find((b) => b.getAttribute('aria-label') && b.getAttribute('aria-label').startsWith('更多操作')); if (btn) btn.click(); })()`)
  await sleep(300)
  await shot('mistakes-1440-menu')
  record('mistakes-1440-menu', { menuItems: await evaluate(`[...document.querySelectorAll('[role="menuitem"]')].map((b) => b.textContent.trim())`) })
  // 移除确认
  await evaluate(`(() => { const btn = [...document.querySelectorAll('[role="menuitem"]')].find((b) => b.textContent.includes('从错题本移除')); if (btn) btn.click(); })()`)
  await sleep(300)
  record('mistakes-remove-confirm', { dialogText: await evaluate(`document.body.innerText.includes('确定把这道题从错题本移除吗')`) })
  await goto('/app/mistakes', 390, 844)
  await shot('mistakes-390')
  info = await layoutInfo()
  record('mistakes-390', { overflow: info.scrollWidth > info.innerWidth })
  scenario = 'stats-error'
  await goto('/app/mistakes', 1440, 900, 1500)
  await shot('mistakes-error-1440')
  info = await layoutInfo()
  record('mistakes-error-1440', { overflow: info.scrollWidth > info.innerWidth, hasErrorTip: info.textSample.includes('错题统计读取失败') })

  /* 6. 工作台错误态 */
  scenario = 'dashboard-error'
  await goto('/app/dashboard', 1440, 900, 1500)
  await shot('dashboard-error-1440')
  info = await layoutInfo()
  record('dashboard-error-1440', { overflow: info.scrollWidth > info.innerWidth, hasSummaryError: info.textSample.includes('累计数据加载失败'), hidesFakeZero: !info.textSample.includes('连续学习 0 天') && info.textSample.includes('连续学习记录读取失败'), f01ReportsEntryInError: await evaluate(`!!document.querySelector('a[href="/app/reports"]')`) })
  await goto('/app/dashboard', 390, 844, 1500)
  await shot('dashboard-error-390')
  info = await layoutInfo()
  record('dashboard-error-390', { overflow: info.scrollWidth > info.innerWidth, f01ReportsEntryInError: await evaluate(`!!document.querySelector('a[href="/app/reports"]')`) })

  /* 7. 登录页与后台兼容（空列表骨架/空态） */
  scenario = 'normal'
  await send('Page.removeScriptToEvaluateOnNewDocument', { identifier: injectedScriptId })
  await evaluate("localStorage.clear()")
  await goto('/login', 1440, 900)
  await shot('login-1440')
  info = await layoutInfo()
  record('login-1440', { overflow: info.scrollWidth > info.innerWidth, hasLoginForm: info.textSample.includes('登录') })
  await goto('/login', 390, 844)
  await shot('login-390')
  info = await layoutInfo()
  record('login-390', { overflow: info.scrollWidth > info.innerWidth })
  currentRole = 'ADMIN'
  await evaluate("localStorage.setItem('im_token','uix-mock-token'); localStorage.setItem('im_role','ADMIN'); localStorage.setItem('im:onboarding_completed','true')")
  await goto('/admin/users', 1440, 900, 1800)
  await shot('admin-users-1440')
  info = await layoutInfo()
  record('admin-users-1440', { overflow: info.scrollWidth > info.innerWidth, path: info.path, hasAdminTitle: info.textSample.includes('用户管理') })
} catch (err) {
  console.error('BROWSER CHECK ERROR', err)
  results.push({ name: 'fatal', error: String(err) })
} finally {
  writeFileSync(join(OUT, 'browser-check-results.json'), JSON.stringify(results, null, 2), 'utf8')
  try { ws.close() } catch { /* ignore */ }
  chrome.kill()
}

function innerWidth_or_null(info) {
  return info.innerWidth
}
