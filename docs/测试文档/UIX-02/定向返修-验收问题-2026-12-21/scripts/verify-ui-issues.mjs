/**
 * UIX-02 验收问题定向返修（UI-01 ~ UI-07）· 浏览器布局与文案验证脚本
 *
 * 仅做前端布局/文案/交互验证：启动本地 Chrome 访问 Vite 开发页，
 * 通过 CDP Fetch 拦截 `/api/*` 返回脱敏合成数据；不连接真实后端、不调用模型、不写数据库。
 *
 * 用法：BASE_URL=http://localhost:5173 node verify-ui-issues.mjs
 */
import { spawn } from 'node:child_process'
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const __dirname = dirname(fileURLToPath(import.meta.url))
const ROOT = join(__dirname, '..')
const BASE = process.env.BASE_URL || 'http://localhost:5173'
const BASE_ORIGIN = new URL(BASE).origin
const OUT = join(ROOT, 'screenshots')
const EVIDENCE_DIR = join(ROOT, 'evidence')
mkdirSync(OUT, { recursive: true })
mkdirSync(EVIDENCE_DIR, { recursive: true })

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
const CHROME = process.env.UX_CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const CDP_PORT = Number(process.env.UX_CDP_PORT || 9371)
const MAX_CLIP_HEIGHT = 6000

/* ───────────────────────── 合成脱敏数据 ───────────────────────── */
const ok = (data) => ({ code: 0, message: 'OK', data })
const pageOf = (list, total, page = 1, size = 10) => ({ list, page, size, total })

const USER = {
  id: 243, username: '演示同学', email: 'demo.user@example.com', role: 'USER', status: 0,
  continuousCheckinDays: 4, doneQuestionCount: 36,
}
const weekStats = {
  startDate: '2026-12-21', endDate: '2026-12-27', practiceCount: 18, doneQuestionCount: 12,
  correctRate: 0.8125, practiceTimeMinutes: 46, activeDays: 2,
}
const summary = {
  doneQuestionCount: 36, totalPracticeCount: 52, correctRate: 0.785, interviewCount: 30,
  totalPracticeTimeMinutes: 214, continuousCheckinDays: 4, remainingDailyInterviews: 4,
  interviewQuotaAvailable: true, maxDailyInterviews: 6, week: weekStats,
}
const weakPoints = [
  { pointId: 1, pointName: '集合与并发容器', sampleCount: 8, wrongCount: 3, correctRate: 0.625, availableCount: 9, reason: '近 30 天 8 道题错 3 道' },
  { pointId: 2, pointName: 'MySQL 联合索引', sampleCount: 6, wrongCount: 2, correctRate: 0.667, availableCount: 7, reason: '近 30 天 6 道题错 2 道' },
]
const tasks = [
  { type: 'MISTAKE', title: '复习本周错题', reason: '3 道错题待回顾', availableCount: 3, ctaText: '去复习', actionType: 'MISTAKES' },
  { type: 'WEAK_POINT', title: '强化薄弱知识点', reason: '集合与并发容器', availableCount: 6, ctaText: '专项练习', actionType: 'PRACTICE_POINT', pointId: 1 },
]
/** 100 个模块：验证默认只展示 6 个，同名模块跨方向/分类可区分（UI-01）。 */
const moduleProgress = Array.from({ length: 100 }, (_, i) => {
  const id = i + 1
  const direction =
    i === 3 ? { code: 'frontend', name: '前端' }
      : i < 49 ? { code: 'backend', name: '后端' }
        : i < 80 ? { code: 'frontend', name: '前端' }
          : { code: 'algorithm', name: '算法' }
  const category =
    i === 3 ? '前端框架'
      : i === 6 ? '并发编程'
      : direction.code === 'backend' ? (i % 2 === 0 ? 'Java 生态' : '并发编程')
        : direction.code === 'frontend' ? (i % 2 === 0 ? '前端框架' : '前端基础')
          : '算法基础'
  const name = id === 3 || id === 4 ? 'Spring 专项' : id === 7 ? '并发容器实战' : `模块 ${id}`
  const done = id <= 10 ? 8 : 0
  return {
    moduleId: id, moduleName: name, categoryName: category,
    directionCode: direction.code, directionName: direction.name,
    availableCount: 20, doneCount: done, progressPercent: done ? 40 : 0,
    ctaType: done ? 'CONTINUE' : 'START',
  }
})
const today = {
  week: weekStats,
  goal: { weeklyQuestionGoal: 30, doneQuestionCount: 12, progressPercent: 40, achieved: false, updatedAt: '2026-12-20T10:00:00' },
  weakPoints, tasks, moduleProgress,
  recentLearning: { moduleId: 7, moduleName: '并发容器实战', questionId: 701, answeredAt: '2026-12-21T10:20:00', doneCount: 8, availableCount: 20 },
  recentReport: { sessionId: 500998, title: 'Java 后端模拟面试', finishedAt: '2026-12-20T21:10:00', totalScore: 64 },
  reminder: null,
}

const directions = [
  { id: 1, code: 'backend', name: '后端', active: true },
  { id: 2, code: 'frontend', name: '前端', active: false },
  { id: 3, code: 'algorithm', name: '算法', active: false },
]
const categories = [
  { directionId: null, code: 'all', name: '全部分类', active: false },
  { directionId: 1, code: 'backend_core', name: 'Java 生态', active: true },
  { directionId: 1, code: 'backend_concurrency', name: '并发编程', active: false },
  { directionId: 2, code: 'frontend_core', name: '前端基础', active: false },
  { directionId: 2, code: 'frontend_framework', name: '前端框架', active: false },
  { directionId: 3, code: 'algorithm_core', name: '算法基础', active: false },
]
const practiceList = [
  [1, 'backend_core', 'Java 生态', 'Java 基础', 20, 12],
  [2, 'backend_core', 'Java 生态', 'JVM 基础', 15, 5],
  [3, 'backend_concurrency', '并发编程', '并发编程', 16, 8],
  [7, 'frontend_core', '前端基础', 'JavaScript 核心', 22, 9],
  [8, 'frontend_core', '前端基础', 'CSS 布局', 16, 4],
  [9, 'frontend_framework', '前端框架', 'Vue 原理', 18, 7],
  [10, 'algorithm_core', '算法基础', '数组与双指针', 20, 6],
  [11, 'algorithm_core', '算法基础', '动态规划', 18, 3],
].map(([id, categoryCode, categoryName, name, total, done]) => ({
  id, categoryCode, categoryName, name, description: `${name}模块核心考点`,
  questionTypes: ['SINGLE', 'MULTI'], totalQuestionCount: total, doneQuestionCount: done,
  progressPercent: Math.round((done / total) * 100), ctaText: done ? '继续练习' : '开始练习', ctaType: done ? 'CONTINUE' : 'START',
}))

const longOriginal = Array.from({ length: 14 }, (_, i) =>
  `第 ${i + 1} 段：负责订单中心查询链路改造，参与索引设计与接口拆分，配合上下游完成上线核对与回滚预案。`,
).join('\n')
const longRewrite = Array.from({ length: 44 }, (_, i) =>
  i === 0
    ? '第 1 段改写：主导订单中心查询链路重构，设计联合索引与分页游标方案，推动核心接口平均耗时从 180ms 降至 45ms（已核实）。'
    : `第 ${i + 1} 段改写：主导订单中心查询链路重构，推动核心接口性能优化，补充可核实的职责边界与回滚预案。`,
).join('\n')
const resumeLatest = {
  status: 'DONE', taskId: 'task-ui04-demo',
  resumeText: `${longOriginal}\n\n专业技能：熟悉 Java、MySQL、Redis 与常见并发容器。`,
  jobDescription: '负责后端服务研发，要求熟悉 Java 并发、MySQL 索引与缓存设计。',
  result: {
    overallScore: 82, summary: '整体表达清晰，项目量化结果与岗位关键词可进一步对齐。',
    dimensions: [
      { name: '完整性', score: 22, maxScore: 25, comment: '结构完整，量化结果偏少。' },
      { name: '关键词', score: 20, maxScore: 25, comment: '可补充并发与索引关键词。' },
      { name: '结构', score: 21, maxScore: 25, comment: '层次清楚。' },
      { name: '表达', score: 19, maxScore: 25, comment: '句式可更精炼。' },
    ],
    sectionAdvice: [
      {
        sectionName: '项目经历', originalText: longOriginal, originalSummary: longOriginal.slice(0, 60),
        suggestion: '用动作 + 技术手段 + 可核实结果重写，突出负责边界', rewrittenText: longRewrite,
      },
      {
        sectionName: '专业技能', originalText: '专业技能：熟悉 Java、MySQL、Redis 与常见并发容器。',
        originalSummary: '专业技能：熟悉 Java、MySQL、Redis 与常见并发容器。',
        suggestion: '按岗位关键词分点，保留真实掌握程度', rewrittenText: '专业技能：熟悉 Java 并发与集合框架、MySQL 索引优化与 Redis 常用缓存设计（均可在项目中举例）。',
      },
    ],
    interviewInsights: [],
  },
}

const legacySessionId = 500999
const reportItems = [
  { sessionId: legacySessionId, title: '历史场次：Java 后端开发模拟面试', mode: 'COMPREHENSIVE', style: 'GUIDED', totalScore: 64, finishedAt: '2026-11-18T20:10:00', turnCount: 0, coverageRate: 50, isRetrain: false, retrainFromSessionId: null },
  { sessionId: 500998, title: 'Java 后端开发模拟面试', mode: 'COMPREHENSIVE', style: 'GUIDED', totalScore: 82, finishedAt: '2026-12-16T20:14:00', turnCount: 6, coverageRate: 67, isRetrain: false, retrainFromSessionId: null },
  { sessionId: 500997, title: '算法工程师算法面试', mode: 'ALGORITHM', style: 'PRESSURE', totalScore: 71, finishedAt: '2026-12-15T19:00:00', turnCount: 6, coverageRate: 75, isRetrain: false, retrainFromSessionId: null },
  { sessionId: 500996, title: '前端开发模拟面试', mode: 'COMPREHENSIVE', style: 'GUIDED', totalScore: 68, finishedAt: '2026-12-14T18:30:00', turnCount: 5, coverageRate: 60, isRetrain: false, retrainFromSessionId: null },
  { sessionId: 500995, title: 'Java 后端开发模拟面试（复习）', mode: 'COMPREHENSIVE', style: 'GUIDED', totalScore: 76, finishedAt: '2026-12-12T21:00:00', turnCount: 5, coverageRate: 70, isRetrain: false, retrainFromSessionId: null },
  { sessionId: 500994, title: '数据库专项模拟面试', mode: 'COMPREHENSIVE', style: 'GUIDED', totalScore: 59, finishedAt: '2026-12-10T20:30:00', turnCount: 4, coverageRate: 50, isRetrain: false, retrainFromSessionId: null },
  { sessionId: 500993, title: '算法工程师算法面试（第二次）', mode: 'ALGORITHM', style: 'PRESSURE', totalScore: 79, finishedAt: '2026-12-08T19:40:00', turnCount: 3, coverageRate: 80, isRetrain: false, retrainFromSessionId: null },
  { sessionId: 500992, title: 'Java 后端开发模拟面试（早期）', mode: 'COMPREHENSIVE', style: 'GUIDED', totalScore: 55, finishedAt: '2026-12-05T20:00:00', turnCount: 4, coverageRate: 40, isRetrain: false, retrainFromSessionId: null },
]
const trendItems = [...reportItems].filter((item) => item.totalScore != null).reverse().map((item) => ({
  ...item, turnCount: item.turnCount === 0 ? 0 : item.turnCount,
}))
const legacyEvaluation = {
  totalScore: 64, summary: '基础概念较扎实，项目细节与量化结果不足。',
  dimensions: [
    { name: '专业知识', score: 24, maxScore: 35, comment: '集合与索引基础概念清楚。', evidence: [{ turnNo: 1, quote: '联合索引遵循最左前缀原则' }] },
    { name: '项目经历', score: 20, maxScore: 35, comment: '职责边界清楚，量化结果不足。', evidence: [{ turnNo: 2, quote: '接口耗时下降' }] },
    { name: '系统设计', score: 20, maxScore: 30, comment: '能说明缓存一致性取舍。', evidence: [{ turnNo: 3, quote: '先更新数据库再删除缓存' }] },
  ],
  highlights: '能够结合订单中心经历说明索引设计依据。',
  improvements: '补充可核实的量化结果，并说清异常场景的降级顺序。',
  suggestion: '先整理 2 个项目的真实指标，再练习高并发场景表达。',
  resumeAdvice: '将项目条目改写为动作 + 技术 + 可核实结果。',
  coveragePlan: [
    { ability: 'Java 基础与集合', covered: true, turnNo: 1, performance: '回答完整' },
    { ability: 'MySQL 索引与事务', covered: true, turnNo: 2, performance: '能说明最左前缀' },
    { ability: '分布式与高并发', covered: false, turnNo: null, performance: null },
    { ability: '系统设计', covered: false, turnNo: null, performance: null },
  ],
  coverageRate: 50, sessionDegraded: false, retrainNotice: null,
}
const legacySessionInfo = {
  sessionId: legacySessionId, sessionCode: 'S-500999', title: '历史场次：Java 后端开发模拟面试',
  mode: 'COMPREHENSIVE', style: 'GUIDED', status: 'FINISHED', welcomeText: '',
  algoFlow: null, stageFlow: null, startedAt: '2026-11-18T19:40:00', finishedAt: '2026-11-18T20:10:00',
  interviewPhase: 'EVALUATING', featureFlags: { coverageDriven: true, trainingMode: false, prescriptionReport: false },
  turnPlan: { strategy: 'COVERAGE_DRIVEN', totalTurns: 6, plannedAbilities: 4, coveredAbilities: 2, goals: [] },
  questionDurations: {}, trainingSummary: { hintCount: 0, skipCount: 0, skippedAbilities: [] },
  degraded: false, retrain: false, retrainFromSessionId: null,
}

function mockResponse(url, method) {
  const u = new URL(url)
  const path = u.pathname
  if (path === '/api/users/me') return ok(USER)
  if (path === '/api/dashboard/summary') return ok(summary)
  if (path === '/api/dashboard/today') return ok(today)
  if (path === '/api/checkin/heatmap') return ok({ month: u.searchParams.get('month') || '2026-12', checkedDays: [1, 2, 5, 8, 12, 15, 18, 20, 21], continuousDays: 4 })
  if (path === '/api/interviews/resume/quota') return ok({ remainingResumeOptimizations: 3, maxResumeOptimizations: 5, totalRemaining: 3 })
  if (path === '/api/interviews/feature-flags') return ok({ coverageDriven: true, minTurns: 5, maxTurns: 8, trainingMode: true, prescriptionReport: true, fallbackTurns: 5 })
  if (path === '/api/practice/modules') {
    const category = u.searchParams.get('category') || 'all'
    const list = category === 'all' ? practiceList : practiceList.filter((item) => item.categoryCode === category)
    return ok({ directions, categories, list, mistakeEntry: { enabled: true, mistakeCount: 12, buttonText: '进入错题本' } })
  }
  if (path === '/api/practice/knowledge-points') return ok([{ id: 1, name: '集合框架' }, { id: 2, name: '索引优化' }])
  if (path === '/api/practice/favorites') return ok({ list: [], page: 1, size: 10, total: 0 })
  if (path === '/api/practice/questions') return ok({ list: [], page: 1, size: 10, total: 0 })
  if (path === '/api/interviews/resume/optimize-latest') return ok(resumeLatest)
  if (path === '/api/interviews/resume/optimize-history') return ok([])
  if (path === '/api/interviews/reports') {
    const p = Number(u.searchParams.get('page') || 1)
    const size = Number(u.searchParams.get('size') || 8)
    const mode = u.searchParams.get('mode')
    const list = mode ? reportItems.filter((item) => item.mode === mode) : reportItems
    const scored = list.filter((item) => item.totalScore != null)
    const scores = scored.map((item) => item.totalScore)
    return ok({
      ...pageOf(list.slice((p - 1) * size, p * size), list.length, p, size),
      scoredCount: scored.length,
      avgScore: scores.length ? Math.round(scores.reduce((a, b) => a + b, 0) / scores.length) : 0,
      maxScore: scores.length ? Math.max(...scores) : 0,
    })
  }
  if (path === '/api/interviews/reports/trend') return ok(trendItems)
  if (path === `/api/interviews/reports/${legacySessionId}`) return ok(legacyEvaluation)
  if (path === `/api/interviews/sessions/${legacySessionId}/messages`) return ok([])
  if (path === `/api/interviews/sessions/${legacySessionId}/derived-sessions`) return ok({ items: [] })
  if (path === `/api/interviews/sessions/${legacySessionId}/reverse-qa`) return ok({ status: 'READY', suggestions: [] })
  if (path === `/api/interviews/sessions/${legacySessionId}/sample-answers`) return ok({ items: {}, readyCount: 0, totalCount: 0 })
  if (path === `/api/interviews/sessions/${legacySessionId}/related-questions`) return ok({ count: 0, questions: [], practicePath: '' })
  if (path === `/api/interviews/sessions/${legacySessionId}`) return ok(legacySessionInfo)
  if (/^\/api\/interviews\/reports\/\d+$/.test(path)) {
    const score = Number(path.split('/').pop()) === 500998 ? 82 : 71
    return ok({ ...legacyEvaluation, totalScore: score, coverageRate: 67, coveragePlan: legacyEvaluation.coveragePlan })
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
const consoleErrors = []
const unmatched = new Set()
const networkLog = []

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
      const index = events.findIndex((event) => event.method === method)
      if (index >= 0) {
        const [event] = events.splice(index, 1)
        return resolve(event.params)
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
  await sleep(140)
}

async function goto(path, options = {}) {
  const { width = 1440, height = 900, waitText, timeout = 20000 } = options
  await setViewport(width, height)
  await send('Page.navigate', { url: `${BASE}${path}` })
  await sleep(450)
  await waitFor("document.readyState === 'complete'", timeout)
  if (waitText) {
    const found = await waitFor(`document.body && document.body.innerText.includes(${JSON.stringify(waitText)})`, timeout)
    if (!found) throw new Error(`waitText not found: ${waitText} @ ${path}`)
  }
  await sleep(800)
}

async function setSession() {
  const sameOrigin = await evaluate(`location.origin === ${JSON.stringify(BASE_ORIGIN)}`).catch(() => false)
  if (sameOrigin) {
    await evaluate('localStorage.clear()')
  }
  await goto('/login', { waitText: '登录', timeout: 20000 })
  await evaluate(`(() => {
    localStorage.clear()
    localStorage.setItem('im_token', 'mock-user-token')
    localStorage.setItem('im_role', 'USER')
    localStorage.setItem('im:onboarding_completed', 'true')
    localStorage.setItem('onboarding_completed', 'true')
    localStorage.removeItem('uix.sidebar.collapsed')
  })()`)
}

async function shotFull(name) {
  const metrics = await send('Page.getLayoutMetrics')
  const size = metrics.cssContentSize || metrics.contentSize
  const clip = { x: 0, y: 0, width: size.width, height: Math.min(size.height, MAX_CLIP_HEIGHT), scale: 1 }
  const { data } = await send('Page.captureScreenshot', { format: 'png', fromSurface: true, captureBeyondViewport: true, clip })
  writeFileSync(join(OUT, `${name}.png`), Buffer.from(data, 'base64'))
  return { width: size.width, height: size.height }
}

async function shotViewport(name) {
  const { data } = await send('Page.captureScreenshot', { format: 'png', fromSurface: true })
  writeFileSync(join(OUT, `${name}.png`), Buffer.from(data, 'base64'))
}

async function scrollTo(y) {
  await evaluate(`window.scrollTo(0, ${y})`)
  await sleep(220)
}

async function clickByText(text, selector = 'button,a') {
  return evaluate(`(() => {
    const el = Array.from(document.querySelectorAll(${JSON.stringify(selector)}))
      .find((node) => (node.textContent || '').trim().includes(${JSON.stringify(text)}) && node.getBoundingClientRect().width > 0)
    if (!el) return false
    el.click()
    return true
  })()`)
}

async function startChrome() {
  const profile = mkdtempSync(join(tmpdir(), 'uix03-ui-issues-'))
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
  ]
  try {
    if (method === 'OPTIONS') {
      await send('Fetch.fulfillRequest', { requestId, responseCode: 204, responseHeaders: cors, body: '' })
      return
    }
    const payload = mockResponse(request.url, method)
    if (payload === null) {
      const path = new URL(request.url).pathname
      unmatched.add(`${method} ${path}`)
      networkLog.push(`${method} ${path} UNMATCHED`)
      await send('Fetch.fulfillRequest', {
        requestId, responseCode: 200,
        responseHeaders: [...cors, { name: 'Content-Type', value: 'application/json; charset=utf-8' }],
        body: Buffer.from(JSON.stringify(ok(null))).toString('base64'),
      })
      return
    }
    networkLog.push(`${method} ${new URL(request.url).pathname} mocked`)
    await send('Fetch.fulfillRequest', {
      requestId, responseCode: 200,
      responseHeaders: [...cors, { name: 'Content-Type', value: 'application/json; charset=utf-8' }],
      body: Buffer.from(JSON.stringify(payload)).toString('base64'),
    })
  } catch (error) {
    consoleErrors.push(`mock error: ${error.message}`)
  }
}

/* ───────────────────────── 场景 ───────────────────────── */
const report = { generatedAt: new Date().toISOString(), base: BASE, issues: {}, checks: [], consoleErrors: [], unmatched: [] }
function check(name, pass, detail = '') {
  report.checks.push({ name, pass: !!pass, detail })
  console.log(`${pass ? 'PASS' : 'FAIL'} ${name}${pass ? '' : ' :: ' + JSON.stringify(detail).slice(0, 300)}`)
}

async function verifyUi01() {
  await setSession()
  await goto('/app/dashboard?view=overview', { width: 1440, height: 900, waitText: '模块进度' })
  await sleep(900)
  const measure = () => evaluate(`(() => {
    const sections = Array.from(document.querySelectorAll('section'))
    const progressSection = sections.find((s) => (s.querySelector('h2')?.textContent || '').includes('模块进度'))
    const cards = progressSection ? Array.from(progressSection.querySelectorAll('a[href^="/app/practice/"]')) : []
    const calSection = sections.find((s) => (s.querySelector('h2')?.textContent || '').includes('打卡日历'))
    const weakSection = sections.find((s) => (s.querySelector('h2')?.textContent || '').includes('薄弱知识点'))
    const dirButtons = Array.from(document.querySelectorAll('[aria-label="按学习方向筛选模块"] button'))
    const toggle = progressSection ? Array.from(progressSection.querySelectorAll('button')).find((b) => (b.textContent || '').includes('查看全部模块') || (b.textContent || '').includes('收起')) : null
    return {
      docHeight: document.documentElement.scrollHeight,
      cards: cards.length,
      cardTexts: cards.slice(0, 6).map((c) => (c.innerText || '').replace(/\\s+/g, ' ').trim()),
      cardSlugs: cards.slice(0, 6).map((c) => c.getAttribute('href')),
      directionButtons: dirButtons.map((b) => ({ text: b.textContent.trim(), pressed: b.getAttribute('aria-pressed'), code: b.getAttribute('data-direction') })),
      categoryLabels: cards.slice(0, 6).map((c) => c.querySelector('p')?.textContent?.trim() || ''),
      toggleText: toggle ? toggle.textContent.trim() : null,
      calendarTop: calSection ? +(calSection.getBoundingClientRect().top + window.scrollY).toFixed(1) : null,
      weakTop: weakSection ? +(weakSection.getBoundingClientRect().top + window.scrollY).toFixed(1) : null,
      scrollWidth: document.documentElement.scrollWidth,
      innerWidth: window.innerWidth,
    }
  })()`)

  const desktopDefault = await measure()
  await shotFull('ui01-overview-1440-default')
  check('UI-01 默认仅展示 6 个模块（100 个模块数据）', desktopDefault.cards === 6 && desktopDefault.cardSlugs[0] === '/app/practice/7', desktopDefault)
  check('UI-01 默认首卡为最近学习模块并展示所属分类', desktopDefault.cardTexts[0]?.includes('并发容器实战') && desktopDefault.cardTexts[0]?.includes('后端 · 并发编程'), desktopDefault.cardTexts[0])
  check('UI-01 同名模块跨方向/分类可区分', desktopDefault.cardTexts.some((t) => t.includes('Spring 专项') && t.includes('后端 · Java 生态')) && desktopDefault.cardTexts.some((t) => t.includes('Spring 专项') && t.includes('前端 · 前端框架')), desktopDefault.cardTexts)
  check('UI-01 提供展开入口且打卡/薄弱区未被 100 模块推到页底', desktopDefault.toggleText === '查看全部模块（100）' && desktopDefault.calendarTop < desktopDefault.docHeight * 0.75, { toggle: desktopDefault.toggleText, calendarTop: desktopDefault.calendarTop, docHeight: desktopDefault.docHeight })

  await clickByText('查看全部模块', 'button')
  await sleep(350)
  const expanded = await measure()
  await shotFull('ui01-overview-1440-expanded')
  check('UI-01 点击查看全部模块展开全部 100 个且可收起', expanded.cards === 100 && expanded.toggleText?.includes('收起'), { cards: expanded.cards, toggle: expanded.toggleText, docHeight: expanded.docHeight })

  await evaluate(`document.querySelector('[data-direction="frontend"]')?.click()`)
  await sleep(350)
  const directionFiltered = await measure()
  check('UI-01 按方向筛选且默认回到 6 个（前端）', directionFiltered.cards === 6 && directionFiltered.directionButtons.find((b) => b.code === 'frontend')?.pressed === 'true' && directionFiltered.toggleText?.includes('查看全部模块'), directionFiltered)
  await shotFull('ui01-overview-1440-direction-frontend')

  // 移动端 390
  await goto('/app/dashboard?view=overview', { width: 390, height: 844, waitText: '模块进度' })
  await sleep(700)
  const mobile = await measure()
  await shotFull('ui01-overview-390-default')
  check('UI-01 移动端默认 6 个模块、无横向溢出', mobile.cards === 6 && mobile.scrollWidth <= mobile.innerWidth + 1, mobile)
  report.issues.ui01 = { desktopDefault, expanded, directionFiltered, mobile }
}

async function verifyUi02() {
  await setSession()
  const measureSteps = () => evaluate(`(() => {
    const buttons = Array.from(document.querySelectorAll('[data-step]'))
    return buttons.map((btn) => {
      const spans = Array.from(btn.querySelectorAll('span')).filter((s) => s.getBoundingClientRect().width > 0 && s.children.length === 0 && s.textContent.trim())
      return {
        step: btn.getAttribute('data-step'),
        ariaLabel: btn.getAttribute('aria-label'),
        visibleTexts: spans.map((s) => ({ text: s.textContent.trim(), scrollWidth: s.scrollWidth, clientWidth: s.clientWidth, truncated: s.scrollWidth > s.clientWidth + 1 })),
        buttonText: (btn.innerText || '').replace(/\\s+/g, ' ').trim(),
        rect: (() => { const r = btn.getBoundingClientRect(); return { width: +r.width.toFixed(1), height: +r.height.toFixed(1) } })(),
      }
    })
  })()`)
  await goto('/app/interview/setup', { width: 390, height: 844, waitText: '配置您的模拟面试' })
  await sleep(600)
  const mobile = await measureSteps()
  await shotViewport('ui02-setup-390-viewport')
  await shotFull('ui02-setup-390-full')
  const mobileTitles = mobile.map((item) => item.visibleTexts.find((v) => !v.truncated && ['选模式', '填资料', '确认', '准备资料', '确认设置', '选择模式'].includes(v.text))?.text)
  check('UI-02 移动端步骤标题完整显示为 选模式/填资料/确认', mobileTitles[0] === '选模式' && mobileTitles[1] === '填资料' && mobileTitles[2] === '确认', mobile.map((m) => m.visibleTexts))
  check('UI-02 移动端步骤标题未被省略号截断', mobile.every((m) => m.visibleTexts.every((v) => !v.truncated)), mobile.map((m) => m.visibleTexts))

  await goto('/app/interview/setup', { width: 1440, height: 900, waitText: '配置您的模拟面试' })
  await sleep(500)
  const desktop = await measureSteps()
  await shotViewport('ui02-setup-1440-viewport')
  const desktopTitles = desktop.map((item) => item.visibleTexts.find((v) => ['选择模式', '准备资料', '确认设置'].includes(v.text))?.text)
  check('UI-02 桌面端保留完整步骤标题', JSON.stringify(desktopTitles) === JSON.stringify(['选择模式', '准备资料', '确认设置']) && desktop.every((m) => m.ariaLabel && m.ariaLabel.includes('步骤')), { desktopTitles, aria: desktop.map((m) => m.ariaLabel) })
  report.issues.ui02 = { mobile, desktop }
}

async function verifyUi03() {
  await setSession()
  await goto('/app/dashboard', { width: 1440, height: 900, waitText: '继续学习' })
  await sleep(700)
  const dashboardText = await evaluate('document.body.innerText')
  const quotaRow = await evaluate(`(() => {
    const box = Array.from(document.querySelectorAll('div')).find((el) => (el.innerText || '').includes('今日剩余 4 / 6 次') && el.querySelector('a[href="/app/interview/setup"]'))
    return box ? box.innerText.replace(/\\s+/g, ' ').trim() : ''
  })()`)
  await shotFull('ui03-dashboard-1440')
  check('UI-03 首页区分今日剩余与累计完成', quotaRow.includes('今日剩余 4 / 6 次') && quotaRow.includes('累计完成 30 场') && !dashboardText.includes('今日面试额度') && !dashboardText.includes('已完成 30 场'), { quotaRow })

  await goto('/app/dashboard?view=overview', { width: 1440, height: 900, waitText: '学习概览' })
  await sleep(700)
  const overviewText = await evaluate('document.body.innerText')
  const quotaCard = await evaluate(`(() => {
    const card = Array.from(document.querySelectorAll('.ui-card-stat')).find((el) => (el.innerText || '').includes('今日面试剩余'))
    return card ? card.innerText.replace(/\\s+/g, ' ').trim() : ''
  })()`)
  await shotFull('ui03-overview-1440')
  check('UI-03 学习概览区分今日面试剩余与累计完成', quotaCard.includes('今日面试剩余') && quotaCard.includes('4 / 6 次') && quotaCard.includes('累计完成 30 场') && !overviewText.includes('今日面试额度') && !overviewText.includes('已完成 30 场'), { quotaCard })
  report.issues.ui03 = { quotaRow, quotaCard }
}

async function verifyUi04() {
  await setSession()
  await goto('/app/resume-optimizer', { width: 1440, height: 900, waitText: '简历优化' })
  await sleep(700)
  await clickByText('开始逐段优化', 'button')
  const hasOptimize = await waitFor(`document.body.innerText.includes('逐段优化') && !!document.querySelector('textarea[aria-label$="改写稿"]')`, 8000)
  check('UI-04 进入逐段优化', hasOptimize)
  await sleep(900)
  const measure = () => evaluate(`(() => {
    const ta = document.querySelector('textarea[aria-label$="改写稿"]')
    if (!ta) return { error: 'no textarea' }
    const cards = ta.closest('.grid') ? Array.from(ta.closest('.grid').children) : []
    const leftCard = cards[0], rightCard = cards[1]
    const cs = getComputedStyle(ta)
    const r = (el) => { const b = el.getBoundingClientRect(); return { top: +b.top.toFixed(1), height: +b.height.toFixed(1) } }
    return {
      textareaHeight: +ta.getBoundingClientRect().height.toFixed(1),
      inlineHeight: ta.style.height,
      scrollHeight: ta.scrollHeight,
      clientHeight: ta.clientHeight,
      maxHeight: cs.maxHeight,
      overflowY: cs.overflowY,
      leftCard: r(leftCard), rightCard: r(rightCard),
      heightDelta: +(Math.abs(leftCard.getBoundingClientRect().height - rightCard.getBoundingClientRect().height)).toFixed(1),
      buttons: Array.from(document.querySelectorAll('button')).map((b) => b.textContent.trim()).filter((t) => ['采纳', '忽略', '撤回'].includes(t)),
      valueLength: ta.value.length,
    }
  })()`)
  const longSection = await measure()
  await shotFull('ui04-resume-optimize-1440-long')
  check('UI-04 改写框自适应封顶 480px 且长内容内部滚动', longSection.maxHeight === '480px' && longSection.textareaHeight <= 481 && longSection.textareaHeight >= 300 && longSection.scrollHeight > longSection.clientHeight, longSection)
  check('UI-04 左右卡片等高且保留采纳/忽略/撤回', longSection.heightDelta <= 2 && longSection.buttons.length === 3, longSection)

  await evaluate(`document.querySelector('[data-section-index="1"]')?.click()`)
  await sleep(700)
  const shortSection = await measure()
  await shotFull('ui04-resume-optimize-1440-short')
  check('UI-04 切换短段落时改写框随内容收缩且左右保持对应高度', shortSection.textareaHeight < 320 && shortSection.textareaHeight >= 144 && shortSection.heightDelta <= 2, shortSection)

  // 编辑：追加长文本应长高并封顶；缩短后回落
  await evaluate(`(() => {
    const ta = document.querySelector('textarea[aria-label$="改写稿"]')
    if (!ta) return false
    const setter = Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set
    setter.call(ta, Array.from({ length: 40 }, (_, i) => '编辑新增第 ' + (i + 1) + ' 行：补充可核实的真实指标与个人职责边界。').join('\\n'))
    ta.dispatchEvent(new Event('input', { bubbles: true }))
    return true
  })()`)
  await sleep(500)
  const editedLong = await measure()
  check('UI-04 手动编辑长文本后自动长高并封顶 480px', editedLong.textareaHeight <= 481 && editedLong.inlineHeight === '480px' && editedLong.scrollHeight > editedLong.clientHeight, editedLong)
  await evaluate(`(() => {
    const ta = document.querySelector('textarea[aria-label$="改写稿"]')
    if (!ta) return false
    const setter = Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set
    setter.call(ta, '短改写稿')
    ta.dispatchEvent(new Event('input', { bubbles: true }))
    return true
  })()`)
  await sleep(500)
  const editedShort = await measure()
  check('UI-04 手动改短后高度回落（不低于 144px）', editedShort.textareaHeight < 200 && editedShort.textareaHeight >= 144, editedShort)
  report.issues.ui04 = { longSection, shortSection, editedLong, editedShort }
}

async function verifyUi05() {
  await setSession()
  const measure = () => evaluate(`(() => {
    const dirButtons = Array.from(document.querySelectorAll('[data-direction]')).map((b) => ({ code: b.getAttribute('data-direction'), text: b.textContent.trim(), pressed: b.getAttribute('aria-pressed') }))
    const catButtons = Array.from(document.querySelectorAll('[data-category]')).map((b) => ({ code: b.getAttribute('data-category'), text: b.textContent.trim(), pressed: b.getAttribute('aria-pressed') }))
    const groupLabel = document.querySelector('[data-category]')?.closest('[role="group"]')?.innerText?.replace(/\\s+/g, ' ').trim() || ''
    const cards = Array.from(document.querySelectorAll('article')).map((a) => a.innerText.replace(/\\s+/g, ' ').trim().slice(0, 60))
    return { dirButtons, catButtons, groupLabel, cardCount: document.querySelectorAll('article').length, cards: cards.slice(0, 4), scrollWidth: document.documentElement.scrollWidth, innerWidth: window.innerWidth }
  })()`)
  await goto('/app/practice', { width: 1440, height: 900, waitText: '题库练习' })
  await sleep(700)
  const backend = await measure()
  check('UI-05 默认后端方向只显示后端分类（Java 生态/并发编程）', JSON.stringify(backend.catButtons.map((c) => c.text)) === JSON.stringify(['Java 生态', '并发编程']) && backend.groupLabel.includes('后端分类'), backend)
  await shotFull('ui05-practice-1440-backend')

  await evaluate(`document.querySelector('[data-direction="frontend"]')?.click()`)
  await sleep(700)
  const frontend = await measure()
  await shotFull('ui05-practice-1440-frontend')
  check('UI-05 切换前端方向后只显示前端分类', JSON.stringify(frontend.catButtons.map((c) => c.text)) === JSON.stringify(['前端基础', '前端框架']) && frontend.groupLabel.includes('前端分类') && frontend.cards.every((c) => c.includes('前端') || c.includes('JavaScript') || c.includes('CSS') || c.includes('Vue')), frontend)

  await goto('/app/practice', { width: 390, height: 844, waitText: '题库练习' })
  await sleep(600)
  const mobile = await measure()
  await shotFull('ui05-practice-390')
  check('UI-05 移动端分类仅当前方向且无横向溢出', mobile.catButtons.length === 2 && mobile.catButtons.every((c) => c.code.startsWith('backend')) && mobile.scrollWidth <= mobile.innerWidth + 1, mobile)
  report.issues.ui05 = { backend, frontend, mobile }
}

async function verifyUi06and07() {
  await setSession()

  // 列表页：390 移动端趋势默认折叠、首条记录位置
  await goto('/app/reports', { width: 390, height: 844, waitText: '面试记录' })
  await sleep(900)
  const mobileList = await evaluate(`(() => {
    const first = document.querySelector('article[data-session-id]')
    const svg = document.querySelector('svg[role="img"][aria-label="历次已评估面试分数趋势图"]')
    const toggle = Array.from(document.querySelectorAll('button')).find((b) => (b.textContent || '').includes('趋势图'))
    const cards = Array.from(document.querySelectorAll('article[data-session-id]'))
    const legacyBadge = cards[0]?.innerText.replace(/\\s+/g, ' ')
    return {
      firstTop: first ? +first.getBoundingClientRect().top.toFixed(1) : null,
      svgExists: !!svg,
      toggleText: toggle ? toggle.textContent.trim() : '',
      toggleExpanded: toggle ? toggle.getAttribute('aria-expanded') : null,
      legacyCardText: legacyBadge, scrollHeight: document.documentElement.scrollHeight,
      scrollWidth: document.documentElement.scrollWidth, innerWidth: window.innerWidth,
      statCards: Array.from(document.querySelectorAll('main .grid.grid-cols-3 > div')).map((d) => +d.getBoundingClientRect().height.toFixed(1)),
    }
  })()`)
  await shotViewport('ui06-reports-390-collapsed-viewport')
  await shotFull('ui06-reports-390-collapsed-full')
  check('UI-06 移动端趋势图默认收起且首条历史记录位于首屏', !mobileList.svgExists && mobileList.toggleExpanded === 'false' && mobileList.firstTop !== null && mobileList.firstTop < 560, mobileList)
  check('UI-07 历史列表 0 轮记录显示轮次暂无，不显示 0 轮', mobileList.legacyCardText.includes('轮次暂无') && mobileList.legacyCardText.includes('覆盖 50%') && !mobileList.legacyCardText.includes('0 轮'), mobileList.legacyCardText)

  await clickByText('展开趋势图', 'button')
  await sleep(500)
  const expanded = await evaluate(`(() => {
    const svg = document.querySelector('svg[role="img"][aria-label="历次已评估面试分数趋势图"]')
    const r = svg ? svg.getBoundingClientRect() : null
    const toggle = document.querySelector('[aria-controls="report-trend-chart"]')
    return { svgExists: !!svg, svgHeight: r ? +r.height.toFixed(1) : null, svgWidth: r ? +r.width.toFixed(1) : null, toggleText: toggle ? toggle.textContent.trim() : '', expanded: toggle ? toggle.getAttribute('aria-expanded') : null }
  })()`)
  await shotViewport('ui06-reports-390-expanded-viewport')
  check('UI-06 移动端可手动展开趋势图且高度已压缩', expanded.svgExists && expanded.toggleText === '收起趋势图' && expanded.svgHeight != null && expanded.svgHeight < 120, expanded)

  // 桌面默认展开 + 压缩
  await goto('/app/reports', { width: 1440, height: 900, waitText: '面试记录' })
  await sleep(800)
  const desktopList = await evaluate(`(() => {
    const svg = document.querySelector('svg[role="img"][aria-label="历次已评估面试分数趋势图"]')
    const r = svg ? svg.getBoundingClientRect() : null
    const toggle = document.querySelector('[aria-controls="report-trend-chart"]')
    const first = document.querySelector('article[data-session-id]')
    return { svgExists: !!svg, svgHeight: r ? +r.height.toFixed(1) : null, toggleText: toggle ? toggle.textContent.trim() : '', firstTop: first ? +first.getBoundingClientRect().top.toFixed(1) : null }
  })()`)
  await shotFull('ui06-reports-1440')
  check('UI-06 桌面端默认展开趋势图，高度由 200 压到 150 比例', desktopList.svgExists && desktopList.toggleText === '收起趋势图' && desktopList.svgHeight != null && desktopList.svgHeight <= 260, desktopList)

  // 历史报告详情（旧场次：作答轮次 0 / 无消息明细 / 有评分）
  await goto(`/app/reports?sessionId=${legacySessionId}`, { width: 1440, height: 900, waitText: '综合评估' })
  await sleep(1000)
  const detail = await evaluate(`(() => {
    const text = document.body.innerText
    const banner = Array.from(document.querySelectorAll('[role="status"]')).map((el) => el.innerText.replace(/\\s+/g, ' ').trim()).find((t) => t.includes('缺少可统计的对话明细')) || ''
    return {
      hasZeroTurn: text.includes('作答 0 轮'), hasZeroCompletion: text.includes('完成度 0%'),
      hasTurnUnknown: text.includes('作答轮次未知'), hasCompletionUnknown: text.includes('完成度未知'),
      hasMissingNote: banner.length > 0, banner, hasScore64: text.includes('64'), hasSummary: text.includes('基础概念较扎实'),
      scrollWidth: document.documentElement.scrollWidth, innerWidth: window.innerWidth,
    }
  })()`)
  await shotViewport('ui07-legacy-report-1440-viewport')
  await shotFull('ui07-legacy-report-1440-full')
  check('UI-07 旧报告不再显示作答 0 轮/完成度 0%，改为未知并说明缺明细，保留 64 分评估', !detail.hasZeroTurn && !detail.hasZeroCompletion && detail.hasTurnUnknown && detail.hasCompletionUnknown && detail.hasMissingNote && detail.hasScore64 && detail.hasSummary, detail)

  await goto(`/app/reports?sessionId=${legacySessionId}`, { width: 390, height: 844, waitText: '综合评估' })
  await sleep(900)
  const detailMobile = await evaluate(`(() => {
    const text = document.body.innerText
    return { hasZeroTurn: text.includes('作答 0 轮'), hasZeroCompletion: text.includes('完成度 0%'), hasTurnUnknown: text.includes('作答轮次未知'), hasMissingNote: text.includes('缺少可统计的对话明细'), scrollWidth: document.documentElement.scrollWidth, innerWidth: window.innerWidth }
  })()`)
  await shotFull('ui07-legacy-report-390-full')
  check('UI-07 移动端旧报告口径说明完整且无横向溢出', !detailMobile.hasZeroTurn && !detailMobile.hasZeroCompletion && detailMobile.hasTurnUnknown && detailMobile.hasMissingNote && detailMobile.scrollWidth <= detailMobile.innerWidth + 1, detailMobile)
  report.issues.ui06 = { mobileList, expanded, desktopList }
  report.issues.ui07 = { detail, detailMobile }
}

async function main() {
  await startChrome()
  try {
    await verifyUi01()
    await verifyUi02()
    await verifyUi03()
    await verifyUi04()
    await verifyUi05()
    await verifyUi06and07()
  } finally {
    report.consoleErrors = consoleErrors
    report.unmatched = Array.from(unmatched)
    report.network = networkLog
    writeFileSync(join(EVIDENCE_DIR, 'ui-issues-verify.json'), JSON.stringify(report, null, 2))
    console.log(`\nchecks: ${report.checks.filter((c) => c.pass).length}/${report.checks.length} passed`)
    console.log('unmatched:', report.unmatched.join(', ') || '(none)')
    console.log('consoleErrors:', consoleErrors.length, consoleErrors.slice(0, 3))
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
