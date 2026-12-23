/**
 * UIX-02 公共布局定向返修 · 浏览器验证脚本（只读布局验证，不连接真实后端/模型）
 *
 * 用途：在真实 Chrome 中打开本地 Vite 开发页，用 CDP Fetch 拦截 `/api/*` 返回脱敏合成数据，
 * 量测侧栏背景贯通/粘滞、页脚占位与移动端可见性、弹窗遮罩/滚动锁/交互限制，并留存改前/改后截图。
 *
 * 用法：
 *   PHASE=before BASE_URL=http://localhost:5174 node verify-layout.mjs
 *   PHASE=after  BASE_URL=http://localhost:5173 node verify-layout.mjs
 */
import { spawn } from 'node:child_process'
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const __dirname = dirname(fileURLToPath(import.meta.url))
const ROOT = join(__dirname, '..')
const PHASE = process.env.PHASE || 'after'
const BASE = process.env.BASE_URL || 'http://localhost:5173'
const BASE_ORIGIN = new URL(BASE).origin
const OUT = join(ROOT, 'screenshots', PHASE)
const EVIDENCE_DIR = join(ROOT, 'evidence')
mkdirSync(OUT, { recursive: true })
mkdirSync(EVIDENCE_DIR, { recursive: true })

const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
const CHROME = process.env.UX_CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const CDP_PORT = Number(process.env.UX_CDP_PORT || (PHASE === 'before' ? 9364 : 9365))
const MAX_CLIP_HEIGHT = 6000

/* ───────────────────────── 合成脱敏数据 ───────────────────────── */
const ok = (data) => ({ code: 0, message: 'OK', data })
const page = (list, total, pageNo = 1, size = 10) => ({ list, page: pageNo, size, total })

const USER = {
  id: 243, username: '演示同学', email: 'demo.user@example.com', role: 'USER', status: 0,
  continuousCheckinDays: 4, doneQuestionCount: 36,
}
const ADMIN = {
  id: 245, username: '演示管理员', email: 'demo.admin@example.com', role: 'ADMIN', status: 0,
  continuousCheckinDays: 9, doneQuestionCount: 52,
}

const weekStats = {
  startDate: '2026-12-21', endDate: '2026-12-27', practiceCount: 18, doneQuestionCount: 12,
  correctRate: 81.25, practiceTimeMinutes: 46, activeDays: 2,
}
const summary = {
  doneQuestionCount: 36, totalPracticeCount: 52, correctRate: 78.5, interviewCount: 5,
  totalPracticeTimeMinutes: 214, continuousCheckinDays: 4, remainingDailyInterviews: 4,
  interviewQuotaAvailable: true, maxDailyInterviews: 6, week: weekStats,
}
const weakPoints = [
  { pointId: 1, pointName: '集合与并发容器', sampleCount: 8, wrongCount: 3, correctRate: 62.5, availableCount: 9, reason: '最近 30 天错误率偏高' },
  { pointId: 2, pointName: 'MySQL 联合索引', sampleCount: 6, wrongCount: 2, correctRate: 66.7, availableCount: 7, reason: '索引最左前缀理解不牢' },
  { pointId: 3, pointName: 'JVM 垃圾回收', sampleCount: 5, wrongCount: 2, correctRate: 60, availableCount: 6, reason: '分代回收参数易混' },
]
const tasks = [
  { type: 'MISTAKE', title: '复习本周错题', reason: '3 道错题待回顾', availableCount: 3, ctaText: '去复习', actionType: 'MISTAKES' },
  { type: 'WEAK_POINT', title: '强化薄弱知识点', reason: '集合与并发容器', availableCount: 6, ctaText: '专项练习', actionType: 'PRACTICE_POINT', pointId: 1 },
  { type: 'MODULE', title: '继续 Java 基础', reason: '已完成 12 / 20 题', availableCount: 8, ctaText: '继续练习', actionType: 'PRACTICE_MODULE', moduleId: 1 },
]
const moduleProgress = [
  { moduleId: 1, moduleName: 'Java 基础', availableCount: 20, doneCount: 12, progressPercent: 60, ctaType: 'CONTINUE' },
  { moduleId: 2, moduleName: '并发编程', availableCount: 16, doneCount: 8, progressPercent: 50, ctaType: 'CONTINUE' },
  { moduleId: 3, moduleName: 'MySQL 索引', availableCount: 18, doneCount: 6, progressPercent: 33, ctaType: 'START' },
  { moduleId: 4, moduleName: 'JVM 基础', availableCount: 15, doneCount: 5, progressPercent: 33, ctaType: 'CONTINUE' },
  { moduleId: 5, moduleName: 'Redis 缓存', availableCount: 14, doneCount: 3, progressPercent: 21, ctaType: 'START' },
  { moduleId: 6, moduleName: '计算机网络', availableCount: 12, doneCount: 2, progressPercent: 17, ctaType: 'START' },
]
const today = {
  week: weekStats,
  goal: { weeklyQuestionGoal: 30, doneQuestionCount: 12, progressPercent: 40, achieved: false, updatedAt: '2026-12-20T10:00:00' },
  weakPoints, tasks, moduleProgress,
  recentLearning: { moduleId: 1, moduleName: 'Java 基础', questionId: 101, answeredAt: '2026-12-21T10:20:00', doneCount: 12, availableCount: 20 },
  recentReport: { sessionId: 500111, title: 'Java 后端模拟面试', finishedAt: '2026-12-20T21:10:00', totalScore: 64 },
  reminder: null,
}

const directions = [
  { id: 1, code: 'backend', name: '后端', active: true },
  { id: 2, code: 'frontend', name: '前端', active: true },
  { id: 3, code: 'algorithm', name: '算法', active: true },
]
const categories = [
  { directionId: 1, code: 'backend', name: '后端', active: true },
  { directionId: 2, code: 'frontend', name: '前端', active: true },
  { directionId: 3, code: 'algorithm', name: '算法', active: true },
]
const moduleDefs = [
  [1, 'backend', '后端', 'Java 基础', '集合、异常、IO 与语言特性', 20, 12],
  [2, 'backend', '后端', '并发编程', '线程池、锁与并发容器', 16, 8],
  [3, 'backend', '后端', 'MySQL 索引', 'B+ 树、联合索引与执行计划', 18, 6],
  [4, 'backend', '后端', 'JVM 基础', '内存区域、GC 与类加载', 15, 5],
  [5, 'backend', '后端', 'Redis 缓存', '数据结构、持久化与缓存问题', 14, 3],
  [6, 'backend', '后端', '计算机网络', 'TCP、HTTP 与网络分层', 12, 2],
  [7, 'frontend', '前端', 'JavaScript 核心', '原型、闭包与事件循环', 22, 9],
  [8, 'frontend', '前端', 'Vue 原理', '响应式、虚拟 DOM 与编译', 18, 7],
  [9, 'frontend', '前端', 'CSS 布局', '盒模型、Flex 与 Grid', 16, 4],
  [10, 'algorithm', '算法', '数组与双指针', '滑动窗口、前缀和', 20, 6],
  [11, 'algorithm', '算法', '动态规划', '背包、子序列与状态转移', 18, 3],
  [12, 'algorithm', '算法', '图论基础', '最短路、拓扑排序与并查集', 14, 1],
]
const practiceModules = {
  directions, categories,
  mistakeEntry: { enabled: true, mistakeCount: 18, buttonText: '进入错题本' },
  list: moduleDefs.map(([id, categoryCode, categoryName, name, description, total, done]) => ({
    id, categoryCode, categoryName, name, description,
    questionTypes: ['SINGLE', 'MULTI'],
    totalQuestionCount: total, doneQuestionCount: done,
    progressPercent: Math.round((done / total) * 100),
    ctaText: done > 0 ? '继续练习' : '开始练习',
    ctaType: done > 0 ? 'CONTINUE' : 'START',
  })),
}
const searchQuestions = Array.from({ length: 8 }, (_, i) => ({
  id: 1000 + i, moduleId: (i % 3) + 1,
  moduleName: ['Java 基础', '并发编程', 'MySQL 索引'][i % 3],
  type: (i % 3) + 1,
  typeText: ['单选题', '多选题', '判断题'][i % 3],
  difficulty: (i % 3) + 1,
  difficultyText: ['简单', '中等', '困难'][i % 3],
  stem: `【Java 基础·第 ${i + 1} 题】下列关于 Java 集合框架的说法，哪一项是正确的？`,
  tags: ['Java', '集合'], points: [{ id: 1, name: '集合框架' }, { id: 2, name: '并发容器' }],
  favorited: i % 3 === 0,
}))
const knowledgePoints = [
  { id: 1, name: '集合框架' }, { id: 2, name: '并发容器' }, { id: 3, name: '索引优化' },
  { id: 4, name: 'JVM 内存' }, { id: 5, name: 'HTTP 协议' },
]
const mistakeItems = Array.from({ length: 18 }, (_, i) => {
  const mod = [['Java 基础', 1], ['并发编程', 2], ['MySQL 索引', 3]][i % 3]
  return {
    questionId: 2000 + i, moduleId: mod[1], moduleName: mod[0],
    type: (i % 3) + 1, difficulty: (i % 3) + 1,
    stem: `【${mod[0]}】第 ${i + 1} 题：在高并发场景下，下列关于线程安全集合与锁的说法，哪一项是正确的？`,
    lastWrongAt: `2026-12-${String(20 - (i % 4)).padStart(2, '0')}T15:${String(10 + i).padStart(2, '0')}:00`,
    points: ['集合框架', '并发容器'],
    reasonCode: ['KNOWLEDGE_GAP', 'UNDERSTANDING', 'CARELESS'][i % 3],
    note: i === 0 ? 'ConcurrentHashMap 只保证单个操作原子性，复合操作仍需原子化或加锁。' : i % 4 === 1 ? '联合索引遵循最左前缀原则，范围查询后的列无法继续用于索引排序。' : null,
    starred: i % 4 === 0,
    mastery: i % 3,
  }
})
const mistakeDetail = {
  favorited: true, questionId: 2000, moduleId: 1, moduleName: 'Java 基础', type: 1, difficulty: 2,
  stem: '【Java 基础】第 1 题：在高并发场景下，下列关于线程安全集合与锁的说法，哪一项是正确的？',
  options: [
    { key: 'A', text: 'ConcurrentHashMap 的单个方法具有原子性，但「先检查再写入」的复合操作仍需额外同步或使用原子方法。' },
    { key: 'B', text: 'Collections.synchronizedMap 返回的 Map 在迭代时不需要在外部对 Map 加锁。' },
    { key: 'C', text: 'CopyOnWriteArrayList 的每次写操作都在原数组上原地修改，因此读操作必须加锁。' },
    { key: 'D', text: 'Vector 的所有方法都使用 CAS 实现，因此性能优于 ConcurrentHashMap。' },
    { key: 'E', text: 'ReentrantLock 一旦加锁就必须在 finally 中释放，否则 JVM 会自动释放该锁。' },
    { key: 'F', text: '读写锁允许在持有读锁时升级为写锁，且不会产生死锁。' },
  ],
  correctAnswers: ['A'],
  explanations: [
    'A 正确：ConcurrentHashMap 通过 CAS/synchronized 保证单个 put/get 等操作原子性，但复合操作（检查后写入、先读后改）不是原子的，需要使用 putIfAbsent、computeIfAbsent 或外部加锁。',
    'B 错误：Collections.synchronizedMap 的迭代器不是线程安全的，遍历时需要在外部 synchronized(map) 同步。',
    'C 错误：CopyOnWriteArrayList 写时复制，在原数组副本上修改并替换引用，读操作无需加锁。',
    'D 错误：Vector 主要使用 synchronized 方法实现，不是 CAS。',
    'E 错误：ReentrantLock 必须在 finally 中 unlock，JVM 不会自动释放。',
    'F 错误：ReentrantReadWriteLock 不支持读锁升级为写锁，容易造成死锁。',
  ],
  tags: ['Java', '并发', '集合'],
  lastWrongAt: '2026-12-20T15:10:00',
  lastWrongAnswers: ['B'],
  points: ['集合框架', '并发容器'],
  reasonCode: 'KNOWLEDGE_GAP',
  note: 'ConcurrentHashMap 复合操作要使用原子方法。',
  starred: true, mastery: 1,
}
const adminUsers = Array.from({ length: 10 }, (_, i) => ({
  id: 240 + i, username: i === 0 ? '演示管理员' : `演示用户${i}`,
  email: `demo${i}@example.com`, role: i === 0 ? 'ADMIN' : 'USER', status: i % 5 === 0 ? 0 : 0,
  createdAt: `2026-12-${String(10 + (i % 9)).padStart(2, '0')} 09:30`, extraInterviewQuota: i % 3, extraResumeQuota: i % 2,
}))

function mockResponse(url, method, headers) {
  const u = new URL(url)
  const path = u.pathname
  const authHeader = Object.entries(headers || {}).find(([k]) => k.toLowerCase() === 'authorization')?.[1] || ''
  const isAdminToken = authHeader.includes('mock-admin-token')

  if (path === '/api/users/me') return ok(isAdminToken ? ADMIN : USER)
  if (path === '/api/dashboard/summary') return ok(summary)
  if (path === '/api/dashboard/today') return ok(today)
  if (path === '/api/checkin/heatmap') return ok({ month: u.searchParams.get('month') || '2026-12', checkedDays: [1, 2, 5, 8, 12, 15, 18, 20, 21], continuousDays: 4 })
  if (path === '/api/interviews/resume/quota') return ok({ remainingResumeOptimizations: 3, maxResumeOptimizations: 5, totalRemaining: 3 })
  if (path === '/api/practice/modules') return ok(practiceModules)
  if (path === '/api/practice/knowledge-points') return ok(knowledgePoints)
  if (path === '/api/practice/questions') return ok(page(searchQuestions, 24, Number(u.searchParams.get('page') || 1), Number(u.searchParams.get('size') || 8)))
  if (path === '/api/practice/questions/search') return ok(searchQuestions.map((q) => ({ id: q.id, moduleId: q.moduleId, stem: q.stem, difficulty: q.difficulty, matchedKeyword: 'Java' })))
  if (path === '/api/practice/favorites') return ok({ list: [], page: 1, size: 8, total: 0 })
  if (path === '/api/mistakes') {
    const p = Number(u.searchParams.get('page') || 1)
    const size = Number(u.searchParams.get('size') || 6)
    return ok(page(mistakeItems.slice((p - 1) * size, p * size), mistakeItems.length, p, size))
  }
  if (path === '/api/mistakes/stats') return ok({ todayResolved: 3, consecutiveReviewDays: 4, weeklyResolved: 9, totalMistakes: 18 })
  if (/^\/api\/mistakes\/questions\/\d+$/.test(path)) return ok(mistakeDetail)
  if (path === '/api/admin/users') {
    return ok(page(adminUsers, 23, Number(u.searchParams.get('page') || 1), Number(u.searchParams.get('size') || 10)))
  }
  if (path === '/api/admin/analytics/summary') {
    return ok({ rangeDays: 7, interviewCreated: 12, interviewFinished: 8, interviewCompletionRate: 66.7, evalAttempts: 10, evalSuccess: 8, reportSuccessRate: 80, resumeSubmitted: 6, resumeCompleted: 4, resumeSuccessRate: 66.7, adviceShownSections: 24, adviceAdoptedSections: 15, adviceAdoptionRate: 62.5 })
  }
  return null
}

/* ───────────────────────── CDP 客户端 ───────────────────────── */
let cdpProc
let ws
let sessionId
let nextId = 1
const pending = new Map()
const events = []
const networkLog = []
const consoleErrors = []
const unmatched = new Set()
const reqMap = new Map()

function send(method, params = {}, sid = sessionId) {
  const id = nextId++
  return new Promise((resolve, reject) => {
    pending.set(id, { resolve, reject })
    ws.send(JSON.stringify({ id, method, params, sessionId: sid }))
  })
}

function waitEvent(method, timeout = 20000) {
  return new Promise((resolve, reject) => {
    const started = Date.now()
    const tick = () => {
      const idx = events.findIndex((e) => e.method === method)
      if (idx >= 0) {
        const [ev] = events.splice(idx, 1)
        return resolve(ev.params)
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
    throw new Error(res.exceptionDetails.exception?.description || res.exceptionDetails.text || 'evaluate failed')
  }
  return res.result?.value
}

async function waitFor(expression, timeout = 15000) {
  const started = Date.now()
  while (Date.now() - started < timeout) {
    try {
      if (await evaluate(expression)) return true
    } catch { /* navigating */ }
    await sleep(150)
  }
  return false
}

async function setViewport(width, height, mobile = width < 768) {
  await send('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile })
  await sleep(120)
}

async function goto(path, options = {}) {
  const { width = 1440, height = 900, waitText, timeout = 20000 } = options
  await setViewport(width, height)
  await send('Page.navigate', { url: `${BASE}${path}` })
  await sleep(400)
  await waitFor("document.readyState === 'complete'", timeout)
  if (waitText) {
    const found = await waitFor(`document.body && document.body.innerText.includes(${JSON.stringify(waitText)})`, timeout)
    if (!found) throw new Error(`waitText not found: ${waitText} @ ${path}`)
  }
  await sleep(700)
}

async function setSession(role = 'USER', onboardingDone = true) {
  // 先到同源页面以便写 localStorage
  if (!(await evaluate(`location.origin === ${JSON.stringify(BASE_ORIGIN)}`).catch(() => false))) {
    await goto('/login', { waitText: '登录' })
  }
  await evaluate(`(() => {
    localStorage.clear()
    localStorage.setItem('im_token', ${JSON.stringify(role === 'ADMIN' ? 'mock-admin-token' : 'mock-user-token')})
    localStorage.setItem('im_role', ${JSON.stringify(role)})
    if (${onboardingDone}) {
      localStorage.setItem('im:onboarding_completed', 'true')
      localStorage.setItem('onboarding_completed', 'true')
    }
    localStorage.removeItem('uix.sidebar.collapsed')
  })()`)
}

async function shotFull(name) {
  const metrics = await send('Page.getLayoutMetrics')
  const size = metrics.cssContentSize || metrics.contentSize
  const clip = { x: 0, y: 0, width: size.width, height: Math.min(size.height, MAX_CLIP_HEIGHT), scale: 1 }
  const { data } = await send('Page.captureScreenshot', { format: 'png', fromSurface: true, captureBeyondViewport: true, clip })
  writeFileSync(join(OUT, `${name}.png`), Buffer.from(data, 'base64'))
  return { width: size.width, height: size.height, clippedHeight: clip.height }
}

async function shotViewport(name) {
  const { data } = await send('Page.captureScreenshot', { format: 'png', fromSurface: true })
  writeFileSync(join(OUT, `${name}.png`), Buffer.from(data, 'base64'))
}

async function clickBySelector(selector) {
  return evaluate(`(() => { const el = document.querySelector(${JSON.stringify(selector)}); if (!el) return false; el.click(); return true })()`)
}

async function clickByText(text, selector = 'button,a,[role="menuitem"]') {
  return evaluate(`(() => {
    const nodes = Array.from(document.querySelectorAll(${JSON.stringify(selector)}))
    const el = nodes.find((n) => (n.textContent || '').trim().includes(${JSON.stringify(text)}) && n.getBoundingClientRect().width > 0)
    if (!el) return false
    el.click()
    return true
  })()`)
}

async function pressKey(key, code, vk) {
  await send('Input.dispatchKeyEvent', { type: 'keyDown', key, code, windowsVirtualKeyCode: vk, nativeVirtualKeyCode: vk })
  await send('Input.dispatchKeyEvent', { type: 'keyUp', key, code, windowsVirtualKeyCode: vk, nativeVirtualKeyCode: vk })
  await sleep(200)
}

async function startChrome() {
  const profile = mkdtempSync(join(tmpdir(), 'uix02-layout-'))
  cdpProc = spawn(CHROME, [
    '--headless=new', '--disable-gpu', '--no-sandbox', '--no-first-run', '--disable-extensions',
    `--remote-debugging-port=${CDP_PORT}`, `--user-data-dir=${profile}`, '--window-size=1440,900', 'about:blank',
  ], { stdio: 'ignore' })
  let browserWs = ''
  for (let i = 0; i < 120; i++) {
    try {
      const res = await fetch(`http://127.0.0.1:${CDP_PORT}/json/version`)
      if (res.ok) { browserWs = (await res.json()).webSocketDebuggerUrl; break }
    } catch { /* retry */ }
    await sleep(250)
  }
  if (!browserWs) throw new Error('Chrome CDP 未就绪')
  ws = new WebSocket(browserWs)
  await new Promise((resolve, reject) => { ws.addEventListener('open', resolve); ws.addEventListener('error', reject) })
  ws.addEventListener('message', (ev) => {
    const msg = JSON.parse(ev.data)
    if (msg.id && pending.has(msg.id)) {
      const { resolve, reject } = pending.get(msg.id)
      pending.delete(msg.id)
      if (msg.error) reject(new Error(msg.error.message))
      else resolve(msg.result)
      return
    }
    if (msg.method === 'Fetch.requestPaused') {
      void handlePaused(msg.params)
      return
    }
    if (msg.method === 'Network.requestWillBeSent') {
      const url = msg.params.request.url
      if (url.includes('/api/')) {
        reqMap.set(msg.params.requestId, { method: msg.params.request.method, url })
      }
    }
    if (msg.method === 'Network.responseReceived') {
      const req = reqMap.get(msg.params.requestId)
      if (req) networkLog.push({ ...req, status: msg.params.response.status })
    }
    if (msg.method === 'Network.loadingFailed') {
      const req = reqMap.get(msg.params.requestId)
      if (req) networkLog.push({ ...req, status: 0, error: msg.params.errorText })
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
  await send('Fetch.enable', { patterns: [{ urlPattern: '*localhost:8084/api/*', requestStage: 'Request' }] })
}

async function handlePaused(params) {
  const { requestId, request } = params
  const method = request.method
  const cors = [
    { name: 'Access-Control-Allow-Origin', value: BASE_ORIGIN },
    { name: 'Access-Control-Allow-Headers', value: 'Authorization, Content-Type' },
    { name: 'Access-Control-Allow-Methods', value: 'GET,POST,PUT,PATCH,DELETE,OPTIONS' },
    { name: 'Access-Control-Max-Age', value: '600' },
  ]
  try {
    if (method === 'OPTIONS') {
      await send('Fetch.fulfillRequest', { requestId, responseCode: 204, responseHeaders: cors, body: '' })
      return
    }
    const payload = mockResponse(request.url, method, request.headers)
    if (payload === null) {
      const path = new URL(request.url).pathname
      unmatched.add(`${method} ${path}`)
      await send('Fetch.fulfillRequest', {
        requestId, responseCode: 200,
        responseHeaders: [...cors, { name: 'Content-Type', value: 'application/json; charset=utf-8' }],
        body: Buffer.from(JSON.stringify(ok(null))).toString('base64'),
      })
      return
    }
    await send('Fetch.fulfillRequest', {
      requestId, responseCode: 200,
      responseHeaders: [...cors, { name: 'Content-Type', value: 'application/json; charset=utf-8' }],
      body: Buffer.from(JSON.stringify(payload)).toString('base64'),
    })
  } catch (error) {
    consoleErrors.push(`mock fulfill error: ${error.message}`)
  }
}

/* ───────────────────────── 页面内量测脚本 ───────────────────────── */
const SIDEBAR_MEASURE = `(() => {
  const aside = document.querySelector('aside[aria-label="主导航"]')
  if (!aside) return { error: 'no sidebar' }
  const csAside = getComputedStyle(aside)
  const rail = csAside.borderRightWidth !== '0px' ? aside : aside.parentElement
  const r = (el) => { const b = el.getBoundingClientRect(); return { top: +b.top.toFixed(2), left: +b.left.toFixed(2), right: +b.right.toFixed(2), bottom: +b.bottom.toFixed(2), width: +b.width.toFixed(2), height: +b.height.toFixed(2) } }
  const doc = document.documentElement
  const navLinks = Array.from(aside.querySelectorAll('nav a'))
  const firstLink = navLinks[0]
  const lastControl = aside.querySelector('button[aria-label="收起侧边栏"], button[aria-label="展开侧边栏"]')
  const hit = (el) => {
    if (!el) return null
    const b = el.getBoundingClientRect()
    const target = document.elementFromPoint(Math.min(window.innerWidth - 2, Math.max(2, b.left + b.width / 2)), Math.min(window.innerHeight - 2, Math.max(2, b.top + b.height / 2)))
    return { rect: r(el), hitInside: !!(target && el.contains(target)), hitTag: target ? target.tagName : null }
  }
  const railStyle = getComputedStyle(rail)
  return {
    scrollY: window.scrollY,
    innerHeight: window.innerHeight,
    innerWidth: window.innerWidth,
    scrollHeight: doc.scrollHeight,
    scrollWidth: doc.scrollWidth,
    aside: r(aside),
    asidePosition: csAside.position,
    asideOverflowY: csAside.overflowY,
    rail: r(rail),
    railIsAside: rail === aside,
    railBackground: railStyle.backgroundColor,
    railBackdrop: railStyle.backdropFilter,
    railHeightRatio: +(r(rail).height / doc.scrollHeight).toFixed(4),
    railCoversVisible: r(rail).top <= 0.5 && r(rail).bottom >= Math.min(window.innerHeight, doc.scrollHeight - window.scrollY) - 0.5,
    firstNav: hit(firstLink),
    collapseControl: hit(lastControl),
    navScrollHeight: (() => { const n = aside.querySelector('.overflow-y-auto'); return n ? { clientHeight: n.clientHeight, scrollHeight: n.scrollHeight } : null })(),
  }
})()`

const FOOTER_MEASURE = `(() => {
  const footer = document.querySelector('footer')
  if (!footer) return { error: 'no footer' }
  const inner = footer.firstElementChild
  const link = footer.querySelector('a')
  const main = document.querySelector('main')
  const nav = document.querySelector('nav[aria-label="底部导航"]')
  const rect = (el) => { if (!el) return null; const b = el.getBoundingClientRect(); return { top: +b.top.toFixed(2), left: +b.left.toFixed(2), right: +b.right.toFixed(2), bottom: +b.bottom.toFixed(2), width: +b.width.toFixed(2), height: +b.height.toFixed(2) } }
  const cs = getComputedStyle(footer)
  const linkCs = link ? getComputedStyle(link) : null
  const innerCs = inner ? getComputedStyle(inner) : null
  const mainRect = main ? main.getBoundingClientRect() : null
  const innerRect = inner ? inner.getBoundingClientRect() : null
  const fr = rect(footer), nr = rect(nav), lr = rect(link)
  return {
    footerRect: fr,
    linkRect: lr,
    innerRect: rect(inner),
    mainRect: main ? rect(main) : null,
    footerPaddingTop: cs.paddingTop,
    footerPaddingBottom: cs.paddingBottom,
    footerBackground: cs.backgroundColor,
    footerHeight: +footer.getBoundingClientRect().height.toFixed(2),
    linkFontSize: linkCs?.fontSize,
    linkFontWeight: linkCs?.fontWeight,
    linkColor: linkCs?.color,
    linkLineHeight: linkCs?.lineHeight,
    innerMaxWidth: innerCs?.maxWidth,
    innerPaddingLeft: innerCs?.paddingLeft,
    alignDeltaLeft: mainRect && innerRect ? +(innerRect.left - mainRect.left).toFixed(2) : null,
    alignDeltaRight: mainRect && innerRect ? +(innerRect.right - mainRect.right).toFixed(2) : null,
    bottomNav: nr,
    visibleInViewport: !!lr && lr.top >= 0 && lr.bottom <= window.innerHeight + 0.5 && lr.width > 0 && lr.height > 0,
    coveredByBottomNav: !!(fr && nr && fr.bottom > nr.top + 0.5),
    gapToBottomNav: fr && nr ? +(nr.top - fr.bottom).toFixed(2) : null,
    scrollY: window.scrollY,
    scrollHeight: document.documentElement.scrollHeight,
    innerHeight: window.innerHeight,
  }
})()`

/* ───────────────────────── 场景执行 ───────────────────────── */
const report = { phase: PHASE, base: BASE, generatedAt: new Date().toISOString(), pages: {}, sidebar: {}, footer: {}, modal: {}, unmatched: [], consoleErrors: [] }
const checks = []
function check(name, pass, detail = '') {
  checks.push({ name, pass: !!pass, detail })
  console.log(`${pass ? 'PASS' : 'FAIL'} [${PHASE}] ${name}${pass ? '' : ' :: ' + String(detail).slice(0, 240)}`)
}
report.checks = checks

async function scrollTo(y) {
  await evaluate(`window.scrollTo(0, ${y})`)
  await sleep(250)
}

async function measureSidebarAtScroll(label, positions) {
  const out = []
  for (const pos of positions) {
    await scrollTo(pos)
    const m = await evaluate(SIDEBAR_MEASURE)
    out.push({ label, requestedScrollY: pos, ...m })
  }
  return out
}

/* ── 1. 页面截图与回归 ── */
async function capturePageMatrix() {
  const pages = [
    { name: 'dashboard', path: '/app/dashboard', role: 'USER', wait: '继续学习', widths: [[1440, 900], [390, 844]] },
    { name: 'overview', path: '/app/dashboard?view=overview', role: 'USER', wait: '学习概览', widths: [[1440, 900], [390, 844]] },
    { name: 'practice', path: '/app/practice', role: 'USER', wait: '题库练习', widths: [[1440, 900], [390, 844]] },
    { name: 'practice-search', path: '/app/practice?view=search&keyword=Java', role: 'USER', wait: '搜索题目', widths: [[1440, 900]] },
    { name: 'mistakes', path: '/app/mistakes', role: 'USER', wait: '错题本', widths: [[1440, 900], [390, 844]] },
    { name: 'admin-users', path: '/admin/users', role: 'ADMIN', wait: '用户管理', widths: [[1440, 900], [390, 844]] },
  ]
  for (const p of pages) {
    report.pages[p.name] = {}
    for (const [w, h] of p.widths) {
      await setSession(p.role, true)
      const beforeErrCount = consoleErrors.length
      await goto(p.path, { width: w, height: h, waitText: p.wait })
      await sleep(500)
      const info = await evaluate(`(() => {
        const doc = document.documentElement
        const footer = document.querySelector('footer')
        const main = document.querySelector('main')
        return {
          scrollWidth: doc.scrollWidth, innerWidth: window.innerWidth,
          scrollHeight: doc.scrollHeight, innerHeight: window.innerHeight,
          horizontalOverflow: doc.scrollWidth > window.innerWidth + 1,
          title: document.title,
          hasFooter: !!footer,
          footerText: footer ? footer.innerText.trim() : '',
          mainScrollHeight: main ? main.scrollHeight : null,
          mainClientHeight: main ? main.clientHeight : null,
        }
      })()`)
      const shot = await shotFull(`${p.name}-${w}-full`)
      const errors = consoleErrors.slice(beforeErrCount)
      report.pages[p.name][`${w}x${h}`] = { ...info, shot, errors }
      check(`${p.name} ${w}px 无横向溢出`, !info.horizontalOverflow, JSON.stringify({ scrollWidth: info.scrollWidth, innerWidth: info.innerWidth }))
      check(`${p.name} ${w}px 无 console error`, errors.length === 0, errors.join(' | '))
    }
  }

  // 登录页（未登录）
  report.pages.login = {}
  for (const [w, h] of [[1440, 900], [390, 844]]) {
    await evaluate(`localStorage.clear()`)
    await goto('/login', { width: w, height: h, waitText: '登录' })
    const info = await evaluate(`(() => {
      const doc = document.documentElement
      const footer = document.querySelector('footer')
      const link = footer?.querySelector('a')
      const r = footer?.getBoundingClientRect()
      const lr = link?.getBoundingClientRect()
      return {
        scrollWidth: doc.scrollWidth, innerWidth: window.innerWidth,
        horizontalOverflow: doc.scrollWidth > window.innerWidth + 1,
        hasFooter: !!footer, footerText: footer ? footer.innerText.trim() : '',
        footerRect: r ? { top: +r.top.toFixed(2), bottom: +r.bottom.toFixed(2), height: +r.height.toFixed(2) } : null,
        linkVisible: !!lr && lr.top >= 0 && lr.bottom <= window.innerHeight && lr.width > 0,
        footerHeight: r ? +r.height.toFixed(2) : null,
      }
    })()`)
    const shot = await shotFull(`login-${w}-full`)
    report.pages.login[`${w}x${h}`] = { ...info, shot }
    check(`login ${w}px 无横向溢出`, !info.horizontalOverflow, JSON.stringify(info))
    check(`login ${w}px 页脚可见`, info.hasFooter && info.linkVisible, JSON.stringify(info))
  }
}

/* ── 2. 侧栏：长页面滚动 / 收起 / 短页面 ── */
async function verifySidebar() {
  await setSession('USER', true)
  await goto('/app/mistakes', { width: 1440, height: 900, waitText: '错题本' })
  await sleep(700)
  const docInfo = await evaluate(`({ scrollHeight: document.documentElement.scrollHeight, innerHeight: window.innerHeight })`)
  const maxY = Math.max(0, docInfo.scrollHeight - docInfo.innerHeight)
  const positions = [0, Math.round(maxY / 2), maxY]
  const expanded = await measureSidebarAtScroll('expanded', positions)
  // 截图：首屏、滚动中段视口（证明粘滞）、整页（证明背景贯通）
  await scrollTo(0)
  await shotFull('sidebar-expanded-1440-full')
  await scrollTo(Math.round(maxY / 2))
  await shotViewport('sidebar-expanded-1440-scrolled-mid')
  report.sidebar.longPageExpanded = { docInfo, maxY, samples: expanded }
  for (const s of expanded) {
    check(`侧栏展开 @scrollY=${s.requestedScrollY} 粘滞在视口顶部`, Math.abs(s.aside.top) <= 1, JSON.stringify({ asideTop: s.aside.top, scrollY: s.scrollY }))
    check(`侧栏展开 @scrollY=${s.requestedScrollY} 背景轨覆盖整页`, s.railHeightRatio >= 0.999 && s.railCoversVisible, JSON.stringify({ ratio: s.railHeightRatio, rail: s.rail, doc: s.scrollHeight }))
    check(`侧栏展开 @scrollY=${s.requestedScrollY} 导航可命中`, s.firstNav?.hitInside === true && s.collapseControl?.hitInside === true, JSON.stringify({ firstNav: s.firstNav, collapseControl: s.collapseControl }))
  }

  // 收起状态
  await scrollTo(0)
  await clickBySelector('button[aria-label="收起侧边栏"]')
  await sleep(400)
  const collapsedM = []
  for (const pos of positions) {
    await scrollTo(pos)
    collapsedM.push(await evaluate(SIDEBAR_MEASURE))
  }
  await scrollTo(Math.round(maxY / 2))
  await shotViewport('sidebar-collapsed-1440-scrolled-mid')
  await scrollTo(0)
  await shotFull('sidebar-collapsed-1440-full')
  report.sidebar.longPageCollapsed = { samples: collapsedM }
  for (const s of collapsedM) {
    check(`侧栏收起 @scrollY=${s.scrollY} 宽 64px 且粘滞`, Math.abs(s.rail.width - 64) <= 1 && Math.abs(s.aside.top) <= 1, JSON.stringify({ railWidth: s.rail.width, asideTop: s.aside.top }))
    check(`侧栏收起 @scrollY=${s.scrollY} 背景轨覆盖整页且图标可命中`, s.railHeightRatio >= 0.999 && s.firstNav?.hitInside === true, JSON.stringify({ ratio: s.railHeightRatio, firstNav: s.firstNav }))
  }
  await clickBySelector('button[aria-label="展开侧边栏"]')
  await sleep(300)

  // 短页面：视口高于内容
  await setViewport(1440, 2200)
  await setSession('USER', true)
  await goto('/app/dashboard', { width: 1440, height: 2200, waitText: '继续学习' })
  await sleep(600)
  const shortM = await evaluate(`(() => {
    const aside = document.querySelector('aside[aria-label="主导航"]')
    const cs = getComputedStyle(aside)
    const rail = cs.borderRightWidth !== '0px' ? aside : aside.parentElement
    const doc = document.documentElement
    const rr = rail.getBoundingClientRect(), ar = aside.getBoundingClientRect()
    return { scrollHeight: doc.scrollHeight, innerHeight: window.innerHeight, railHeight: +rr.height.toFixed(2), railTop: +rr.top.toFixed(2), asideHeight: +ar.height.toFixed(2), asideTop: +ar.top.toFixed(2), isShortPage: doc.scrollHeight <= window.innerHeight + 2 }
  })()`)
  await shotViewport('sidebar-short-page-1440x2200')
  report.sidebar.shortPage = shortM
  check('短页面（内容不足视口）侧栏背景仍铺满视口', shortM.isShortPage && shortM.railHeight >= shortM.innerHeight - 1 && shortM.railTop === 0, JSON.stringify(shortM))
  check('短页面侧栏高度贴合视口且位于顶部', Math.abs(shortM.asideHeight - shortM.innerHeight) <= 1 && Math.abs(shortM.asideTop) <= 1, JSON.stringify(shortM))
}

/* ── 3. 页脚：桌面/移动端占位、对齐、可见性 ── */
async function verifyFooter() {
  // 桌面 dashboard
  await setSession('USER', true)
  await goto('/app/dashboard', { width: 1440, height: 900, waitText: '继续学习' })
  await sleep(500)
  await scrollTo(999999)
  await sleep(300)
  const desktop = await evaluate(FOOTER_MEASURE)
  await shotViewport('footer-dashboard-1440-bottom')
  report.footer.dashboardDesktop = desktop
  check('页脚桌面与正文列左右对齐', Math.abs(desktop.alignDeltaLeft) <= 1 && Math.abs(desktop.alignDeltaRight) <= 1, JSON.stringify({ l: desktop.alignDeltaLeft, r: desktop.alignDeltaRight, main: desktop.mainRect, inner: desktop.innerRect }))
  check('页脚桌面在视口内可见', desktop.visibleInViewport, JSON.stringify(desktop.footerRect))

  // 移动端 dashboard
  await goto('/app/dashboard', { width: 390, height: 844, waitText: '继续学习' })
  await sleep(500)
  await scrollTo(999999)
  await sleep(350)
  const mobile = await evaluate(FOOTER_MEASURE)
  await shotViewport('footer-dashboard-390-bottom')
  await shotFull('footer-dashboard-390-full')
  report.footer.dashboardMobile = mobile
  check('页脚移动端可见且不被底部导航遮挡', mobile.visibleInViewport && !mobile.coveredByBottomNav, JSON.stringify({ footer: mobile.footerRect, nav: mobile.bottomNav, covered: mobile.coveredByBottomNav, gap: mobile.gapToBottomNav }))

  // 移动端错题本（长页面）
  await goto('/app/mistakes', { width: 390, height: 844, waitText: '错题本' })
  await sleep(500)
  await scrollTo(999999)
  await sleep(350)
  const mobileLong = await evaluate(FOOTER_MEASURE)
  report.footer.mistakesMobile = mobileLong
  check('长页面移动端页脚可见且不被底栏遮挡', mobileLong.visibleInViewport && !mobileLong.coveredByBottomNav, JSON.stringify({ footer: mobileLong.footerRect, nav: mobileLong.bottomNav, covered: mobileLong.coveredByBottomNav }))

  // 移动端登录页
  await evaluate(`localStorage.clear()`)
  await goto('/login', { width: 390, height: 844, waitText: '登录' })
  await scrollTo(999999)
  const loginMobile = await evaluate(FOOTER_MEASURE)
  report.footer.loginMobile = loginMobile
  check('登录页移动端页脚可见', loginMobile.visibleInViewport === true, JSON.stringify(loginMobile.footerRect))

  // 管理端（内部滚动容器）
  await setSession('ADMIN', true)
  await goto('/admin/users', { width: 1440, height: 900, waitText: '用户管理' })
  await sleep(500)
  await evaluate(`(() => { const m = document.querySelector('main'); if (m) m.scrollTop = m.scrollHeight })()`)
  await sleep(300)
  const admin = await evaluate(`(() => {
    const footer = document.querySelector('footer')
    const r = footer.getBoundingClientRect()
    const link = footer.querySelector('a').getBoundingClientRect()
    return { footerRect: { top: +r.top.toFixed(2), bottom: +r.bottom.toFixed(2), height: +r.height.toFixed(2) }, linkVisible: link.top >= 0 && link.bottom <= window.innerHeight && link.width > 0, linkFontSize: getComputedStyle(footer.querySelector('a')).fontSize }
  })()`)
  await shotViewport('footer-admin-1440-bottom')
  report.footer.adminDesktop = admin
  check('管理端页脚在内部滚动到底部后可见', admin.linkVisible, JSON.stringify(admin))
}

/* ── 4. 弹窗：遮罩、滚动锁、交互限制、超高内容可达 ── */
const MODAL_MEASURE = `(() => {
  const dialog = document.querySelector('[role="dialog"]')
  if (!dialog) return { error: 'no dialog' }
  const wrapper = dialog.parentElement
  const overlay = Array.from(wrapper.children).find((el) => el !== dialog)
  const r = (el) => { if (!el) return null; const b = el.getBoundingClientRect(); return { top: +b.top.toFixed(2), left: +b.left.toFixed(2), right: +b.right.toFixed(2), bottom: +b.bottom.toFixed(2), width: +b.width.toFixed(2), height: +b.height.toFixed(2) } }
  const o = r(overlay)
  const topEl = document.elementFromPoint(8, 8)
  const bottomEl = document.elementFromPoint(20, window.innerHeight - 12)
  const app = document.getElementById('app')
  const focusables = Array.from(dialog.querySelectorAll('a[href], button:not([disabled]), textarea:not([disabled]), input:not([disabled]), select:not([disabled]), [tabindex]:not([tabindex="-1"])')).filter((el) => el.offsetParent !== null)
  return {
    label: dialog.getAttribute('aria-label'),
    overlayRect: o,
    viewport: { width: window.innerWidth, height: window.innerHeight },
    overlayCoversViewport: !!o && o.top <= 0.5 && o.left <= 0.5 && o.right >= window.innerWidth - 0.5 && o.bottom >= window.innerHeight - 0.5,
    hitTopIsOutsideDialog: !!(topEl && !dialog.contains(topEl)),
    hitBottomIsOutsideDialog: !!(bottomEl && !dialog.contains(bottomEl)),
    bodyInlineOverflow: document.body.style.overflow,
    htmlInlineOverflow: document.documentElement.style.overflow,
    bodyComputedOverflow: getComputedStyle(document.body).overflowY,
    htmlComputedOverflow: getComputedStyle(document.documentElement).overflowY,
    appInert: !!(app && app.hasAttribute('inert')),
    appInertAttr: app ? app.hasAttribute('inert') : null,
    dialogRect: r(dialog),
    wrapperScrollTop: wrapper.scrollTop,
    wrapperScrollHeight: wrapper.scrollHeight,
    wrapperClientHeight: wrapper.clientHeight,
    wrapperOverflowY: getComputedStyle(wrapper).overflowY,
    wrapperAlignItems: getComputedStyle(wrapper).alignItems,
    focusableCount: focusables.length,
    firstFocusableText: focusables[0]?.innerText?.trim().slice(0, 30) || '',
    lastFocusableText: focusables[focusables.length - 1]?.innerText?.trim().slice(0, 30) || '',
    activeText: document.activeElement?.innerText?.trim().slice(0, 30) || document.activeElement?.tagName || '',
  }
})()`

async function verifyModals() {
  // 4.1 欢迎引导弹窗（首次进入首页）
  await setSession('USER', false)
  await goto('/app/dashboard', { width: 1440, height: 900, waitText: '继续学习' })
  const hasWelcome = await waitFor(`!!document.querySelector('[role="dialog"][aria-label="新手引导"]')`, 6000)
  check('欢迎引导弹窗出现', hasWelcome)
  if (hasWelcome) {
    await sleep(400)
    const m1 = await evaluate(MODAL_MEASURE)
    // 真实用户输入：滚轮 + PageDown 不应滚动背景（HTML overflow:hidden 仍允许脚本 scrollBy，故不以脚本滚动为判据）
    const scrollBefore = await evaluate('window.scrollY')
    await send('Input.dispatchMouseEvent', { type: 'mouseWheel', x: 30, y: 400, deltaX: 0, deltaY: 600 })
    await sleep(350)
    const scrollAfterWheel = await evaluate('window.scrollY')
    await pressKey('PageDown', 'PageDown', 34)
    const scrollAfterKey = await evaluate('window.scrollY')
    await evaluate('window.scrollTo(0, 0)')
    await sleep(150)
    // Tab 焦点循环
    const tabInfo = await evaluate(`(() => {
      const dialog = document.querySelector('[role="dialog"]')
      const f = Array.from(dialog.querySelectorAll('a[href], button:not([disabled]), [tabindex]:not([tabindex="-1"])')).filter((el) => el.offsetParent !== null)
      f[f.length - 1].focus()
      return { count: f.length, first: f[0].innerText.trim().slice(0, 20), lastActive: document.activeElement.innerText.trim().slice(0, 20) }
    })()`)
    await pressKey('Tab', 'Tab', 9)
    const afterTab = await evaluate(`({ activeText: document.activeElement?.innerText?.trim().slice(0, 20) || '', insideDialog: !!document.activeElement?.closest('[role="dialog"]') })`)
    await shotViewport('modal-welcome-1440-viewport')
    const fullShot = await shotFull('modal-welcome-1440-fullpage-quirk')
    report.modal.welcome = { measure: m1, scrollBefore, scrollAfterWheel, scrollAfterKey, tabInfo, afterTab, fullShot }
    check('欢迎弹窗遮罩覆盖整个视口', m1.overlayCoversViewport, JSON.stringify(m1.overlayRect))
    check('欢迎弹窗下背景不可滚动（滚轮/PageDown）', scrollBefore === scrollAfterWheel && scrollBefore === scrollAfterKey, JSON.stringify({ scrollBefore, scrollAfterWheel, scrollAfterKey }))
    check('欢迎弹窗锁定 html/body 滚动', m1.bodyInlineOverflow === 'hidden' && (m1.htmlInlineOverflow === 'hidden' || m1.htmlComputedOverflow === 'hidden'), JSON.stringify({ body: m1.bodyInlineOverflow, html: m1.htmlInlineOverflow, htmlComputed: m1.htmlComputedOverflow }))
    check('欢迎弹窗背景 #app 不可交互(inert)', m1.appInert === true, JSON.stringify({ appInert: m1.appInert }))
    check('欢迎弹窗 Tab 焦点循环在弹窗内', afterTab.insideDialog === true, JSON.stringify({ tabInfo, afterTab }))
    // ESC 关闭
    await pressKey('Escape', 'Escape', 27)
    await sleep(500)
    const closed = await evaluate(`(() => ({
      dialogExists: !!document.querySelector('[role="dialog"]'),
      appInert: document.getElementById('app')?.hasAttribute('inert'),
      bodyOverflow: document.body.style.overflow,
      htmlOverflow: document.documentElement.style.overflow,
      scrollY: window.scrollY,
    }))()`)
    report.modal.welcome.afterClose = closed
    check('ESC 可关闭欢迎弹窗并恢复滚动与交互', !closed.dialogExists && closed.appInert === false && closed.bodyOverflow === '' && closed.htmlOverflow === '', JSON.stringify(closed))
  }

  // 4.2 错题解析弹窗（sheet，超高内容）
  await setSession('USER', true)
  await goto('/app/mistakes', { width: 1440, height: 900, waitText: '错题本' })
  await sleep(600)
  await clickBySelector('button[aria-label^="更多操作"]')
  await sleep(200)
  await clickByText('查看解析', '[role="menuitem"]')
  const hasParse = await waitFor(`!!document.querySelector('[role="dialog"][aria-label="题目解析"]') && !!document.querySelector('[role="dialog"]').querySelector('button')`, 6000)
  check('错题解析弹窗打开', hasParse)
  if (hasParse) {
    await sleep(500)
    const m2 = await evaluate(MODAL_MEASURE)
    await shotViewport('modal-parse-sheet-1440-viewport')
    // 缩小视口让面板高于视口，验证顶部可达
    await setViewport(390, 480)
    await sleep(300)
    const tallInfo = await evaluate(`(() => {
      const dialog = document.querySelector('[role="dialog"]')
      const wrapper = dialog.parentElement
      wrapper.scrollTop = 0
      const r0 = dialog.getBoundingClientRect()
      const w = { scrollHeight: wrapper.scrollHeight, clientHeight: wrapper.clientHeight, scrollTop: wrapper.scrollTop }
      return {
        panelTopAtZero: +r0.top.toFixed(2), panelHeight: +r0.height.toFixed(2), panelBottomAtZero: +r0.bottom.toFixed(2),
        wrapper: w, scrollable: wrapper.scrollHeight > wrapper.clientHeight + 1,
        alignItems: getComputedStyle(wrapper).alignItems,
      }
    })()`)
    await shotViewport('modal-parse-sheet-390x480-top')
    const afterScroll = await evaluate(`(() => {
      const dialog = document.querySelector('[role="dialog"]')
      const wrapper = dialog.parentElement
      wrapper.scrollTop = wrapper.scrollHeight
      const r = dialog.getBoundingClientRect()
      return { scrollTop: wrapper.scrollTop, maxScroll: wrapper.scrollHeight - wrapper.clientHeight, panelBottom: +r.bottom.toFixed(2), panelTop: +r.top.toFixed(2) }
    })()`)
    await evaluate(`(() => { const d = document.querySelector('[role="dialog"]'); if (d) d.parentElement.scrollTop = 0 })()`)
    await shotViewport('modal-parse-sheet-390x480-scrolled')
    report.modal.parseSheet = { measure: m2, tall: tallInfo, afterScroll }
    check('解析弹窗遮罩覆盖视口且背景锁定/inert', m2.overlayCoversViewport && m2.bodyInlineOverflow === 'hidden' && m2.appInert === true, JSON.stringify({ overlay: m2.overlayCoversViewport, body: m2.bodyInlineOverflow, html: m2.htmlInlineOverflow, inert: m2.appInert }))
    check('弹窗超高时内容从顶部可达（不被裁切）', tallInfo.scrollable && tallInfo.panelTopAtZero >= -0.5 && tallInfo.panelTopAtZero <= 24, JSON.stringify(tallInfo))
    check('弹窗超高时可滚动到底部', afterScroll.panelBottom <= 480 + 1 && afterScroll.scrollTop > 0, JSON.stringify(afterScroll))
    await setViewport(1440, 900)
    await pressKey('Escape', 'Escape', 27)
    await sleep(400)
    const closed2 = await evaluate(`({ dialogExists: !!document.querySelector('[role="dialog"]'), appInert: document.getElementById('app')?.hasAttribute('inert'), bodyOverflow: document.body.style.overflow })`)
    report.modal.parseSheet.afterClose = closed2
    check('解析弹窗关闭后恢复滚动与交互', !closed2.dialogExists && closed2.appInert === false && closed2.bodyOverflow === '', JSON.stringify(closed2))
  }

  // 4.3 管理端移动抽屉（side modal）
  await setSession('ADMIN', true)
  await goto('/admin/users', { width: 390, height: 844, waitText: '用户管理' })
  await sleep(500)
  await clickBySelector('button[aria-label="打开后台导航"]')
  const hasDrawer = await waitFor(`!!document.querySelector('[role="dialog"][aria-label="后台导航"]')`, 5000)
  check('管理端移动抽屉打开', hasDrawer)
  if (hasDrawer) {
    await sleep(400)
    const m3 = await evaluate(MODAL_MEASURE)
    const mainBefore = await evaluate(`document.querySelector('main')?.scrollTop ?? -1`)
    await send('Input.dispatchMouseEvent', { type: 'mouseWheel', x: 360, y: 400, deltaX: 0, deltaY: 400 })
    await sleep(300)
    const mainAfter = await evaluate(`document.querySelector('main')?.scrollTop ?? -1`)
    await shotViewport('modal-admin-drawer-390-viewport')
    report.modal.adminDrawer = { measure: m3, mainScrollBefore: mainBefore, mainScrollAfterWheel: mainAfter }
    check('管理端抽屉遮罩覆盖视口且背景锁定/inert', m3.overlayCoversViewport && m3.bodyInlineOverflow === 'hidden' && m3.appInert === true, JSON.stringify({ overlay: m3.overlayCoversViewport, body: m3.bodyInlineOverflow, html: m3.htmlInlineOverflow, inert: m3.appInert }))
    check('管理端抽屉打开时滚轮不滚动后台内容', mainBefore === mainAfter, JSON.stringify({ mainBefore, mainAfter }))
    // 点击遮罩关闭
    await send('Input.dispatchMouseEvent', { type: 'mousePressed', x: 372, y: 300, button: 'left', clickCount: 1 })
    await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x: 372, y: 300, button: 'left', clickCount: 1 })
    await sleep(500)
    const drawerClosed = await evaluate(`({ dialogExists: !!document.querySelector('[role="dialog"][aria-label="后台导航"]'), appInert: document.getElementById('app')?.hasAttribute('inert'), bodyOverflow: document.body.style.overflow, htmlOverflow: document.documentElement.style.overflow })`)
    report.modal.adminDrawer.afterOverlayClick = drawerClosed
    check('点击遮罩关闭管理端抽屉并恢复背景', !drawerClosed.dialogExists && drawerClosed.appInert === false && drawerClosed.bodyOverflow === '' && drawerClosed.htmlOverflow === '', JSON.stringify(drawerClosed))
  }
}

async function main() {
  await startChrome()
  try {
    await capturePageMatrix()
    await verifySidebar()
    await verifyFooter()
    await verifyModals()
  } finally {
    report.unmatched = Array.from(unmatched)
    report.consoleErrors = consoleErrors
    report.network = networkLog.map((n) => `${n.method} ${new URL(n.url).pathname} ${n.status}`)
    writeFileSync(join(EVIDENCE_DIR, `layout-verify-${PHASE}.json`), JSON.stringify(report, null, 2))
    console.log(`\n[${PHASE}] checks: ${checks.filter((c) => c.pass).length}/${checks.length} passed`)
    console.log(`[${PHASE}] unmatched endpoints:`, report.unmatched.join(', ') || '(none)')
    console.log(`[${PHASE}] console errors:`, consoleErrors.length)
    try { ws?.close() } catch { /* ignore */ }
    try { cdpProc?.kill() } catch { /* ignore */ }
  }
}

main().catch((error) => {
  console.error(error)
  try { ws?.close() } catch { /* ignore */ }
  try { cdpProc?.kill() } catch { /* ignore */ }
  process.exitCode = 1
})
