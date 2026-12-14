/**
 * API 并发压力测试
 *
 * 用法:
 *   node test/api-concurrency.mjs                          # 默认: 所有级别
 *   node test/api-concurrency.mjs --level 50               # 仅 50 并发
 *   node test/api-concurrency.mjs --level 10,50,100        # 指定并发级别
 *   node test/api-concurrency.mjs --quick                  # 快速模式 (仅 5, 20)
 *   node test/api-concurrency.mjs --endpoint /api/dashboard/summary  # 单接口
 *
 * 测试场景:
 *   1. 读接口并发 (Dashboard, 用户信息, 题库模块, 错题本)
 *   2. 写接口并发 (签到, 提交答案 - 含锁竞争)
 *   3. 混合场景 (模拟真实用户行为)
 */

const BASE = process.env.BASE_URL || 'http://localhost:8084'

const TEST_USER = {
  account: process.env.TEST_ACCOUNT || 'loadtest',
  password: process.env.TEST_PASSWORD || 'test123456',
}

// ════════════ helpers ════════════

const RED = '\x1b[31m', GREEN = '\x1b[32m', YELLOW = '\x1b[33m'
const CYAN = '\x1b[36m', BOLD = '\x1b[1m', DIM = '\x1b[2m', RST = '\x1b[0m'

let token = null

async function login() {
  const res = await fetch(`${BASE}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ account: TEST_USER.account, password: TEST_USER.password }),
  })
  const data = await res.json()
  token = data?.data?.token
  if (!token) { console.error(`${RED}登录失败${RST}`); process.exit(1) }
}

function headers(extra) {
  return { 'Content-Type': 'application/json', Authorization: `Bearer ${token}`, ...extra }
}

function stats(times) {
  const sorted = [...times].sort((a, b) => a - b)
  const n = sorted.length
  const sum = sorted.reduce((s, t) => s + t, 0)
  return {
    count: n,
    avg: +(sum / n).toFixed(1),
    min: sorted[0],
    max: sorted[n - 1],
    p50: sorted[Math.floor(n * 0.5)],
    p75: sorted[Math.floor(n * 0.75)],
    p95: sorted[Math.floor(n * 0.95)],
    p99: sorted[Math.floor(n * 0.99)],
  }
}

// ════════════ concurrency runner ════════════

async function runConcurrency(label, concurrency, taskFn) {
  const times = []
  const errors = []
  const startBurst = performance.now()

  const tasks = Array.from({ length: concurrency }, (_, i) =>
    taskFn(i).then(
      (elapsed) => { times.push(elapsed) },
      (err) => { errors.push({ idx: i, msg: err.message }) }
    )
  )

  await Promise.all(tasks)
  const burstElapsed = +(performance.now() - startBurst).toFixed(1)

  const st = stats(times.length > 0 ? times : [0])
  const successRate = concurrency > 0 ? ((concurrency - errors.length) / concurrency * 100).toFixed(1) : '0.0'
  const rateColor = parseFloat(successRate) >= 99 ? GREEN : parseFloat(successRate) >= 90 ? YELLOW : RED

  console.log(`  ${BOLD}${label}${RST}`)
  console.log(`    并发: ${CYAN}${concurrency}${RST}  |  成功率: ${rateColor}${successRate}%${RST}  |  总耗时: ${burstElapsed}ms`)
  console.log(`    avg: ${st.avg}ms  p50: ${st.p50}ms  p75: ${st.p75}ms  p95: ${st.p95}ms  p99: ${st.p99}ms  max: ${st.max}ms`)

  if (errors.length > 0) {
    // 按错误类型分组
    const errGroups = {}
    for (const e of errors) {
      const key = e.msg.slice(0, 60)
      errGroups[key] = (errGroups[key] || 0) + 1
    }
    console.log(`    ${RED}错误分布:${RST}`)
    for (const [msg, count] of Object.entries(errGroups)) {
      console.log(`      ${count}x ${msg}`)
    }
  }

  return { concurrency, successRate: parseFloat(successRate), burstElapsed, stats: st, errors }
}

// ════════════ scenario definitions ════════════

async function scenarioDashboard(concurrency) {
  return runConcurrency('Dashboard 概览 (GET)', concurrency, async () => {
    const start = performance.now()
    const res = await fetch(`${BASE}/api/dashboard/summary`, { headers: headers() })
    if (!res.ok) throw new Error(`HTTP ${res.status}`)
    return +(performance.now() - start).toFixed(1)
  })
}

async function scenarioPracticeModules(concurrency) {
  return runConcurrency('题库模块列表 (GET)', concurrency, async (i) => {
    const category = i % 2 === 0 ? 'backend' : 'frontend'
    const start = performance.now()
    const res = await fetch(`${BASE}/api/practice/modules?category=${category}`, { headers: headers() })
    if (!res.ok) throw new Error(`HTTP ${res.status}`)
    return +(performance.now() - start).toFixed(1)
  })
}

async function scenarioUserInfo(concurrency) {
  return runConcurrency('用户信息 (GET /users/me)', concurrency, async () => {
    const start = performance.now()
    const res = await fetch(`${BASE}/api/users/me`, { headers: headers() })
    if (!res.ok) throw new Error(`HTTP ${res.status}`)
    return +(performance.now() - start).toFixed(1)
  })
}

async function scenarioMistakeList(concurrency) {
  return runConcurrency('错题列表 (GET /mistakes)', concurrency, async () => {
    const start = performance.now()
    const res = await fetch(`${BASE}/api/mistakes?page=1&size=10`, { headers: headers() })
    if (!res.ok) throw new Error(`HTTP ${res.status}`)
    return +(performance.now() - start).toFixed(1)
  })
}

async function scenarioCheckin(concurrency) {
  return runConcurrency('签到并发 (POST /checkin)', concurrency, async () => {
    const start = performance.now()
    const res = await fetch(`${BASE}/api/checkin`, { method: 'POST', headers: headers() })
    const data = await res.json()
    // 签到可能返回重复签到的错误，不算失败
    if (!res.ok && data?.code !== 0 && !data?.message?.includes('已签到')) {
      throw new Error(`HTTP ${res.status}: ${data?.message || ''}`)
    }
    return +(performance.now() - start).toFixed(1)
  })
}

async function scenarioInterviewReports(concurrency) {
  return runConcurrency('面试报告列表 (GET /reports)', concurrency, async (i) => {
    const start = performance.now()
    const res = await fetch(`${BASE}/api/interviews/reports?page=1&size=5`, { headers: headers() })
    if (!res.ok) throw new Error(`HTTP ${res.status}`)
    return +(performance.now() - start).toFixed(1)
  })
}

async function scenarioMixedRead(concurrency) {
  // 模拟真实用户行为: 多个不同读接口并发
  const endpoints = [
    { method: 'GET', path: '/api/dashboard/summary' },
    { method: 'GET', path: '/api/practice/modules' },
    { method: 'GET', path: '/api/users/me' },
    { method: 'GET', path: '/api/mistakes/stats' },
    { method: 'GET', path: '/api/interviews/reports?page=1&size=5' },
    { method: 'GET', path: '/api/mistakes/module-stats' },
    { method: 'GET', path: '/api/dashboard/recommended-practices?limit=5' },
  ]
  return runConcurrency('混合读场景 (7种接口轮询)', concurrency, async (i) => {
    const ep = endpoints[i % endpoints.length]
    const start = performance.now()
    const res = await fetch(`${BASE}${ep.path}`, { method: ep.method, headers: headers() })
    if (!res.ok) throw new Error(`HTTP ${res.status} on ${ep.path}`)
    return +(performance.now() - start).toFixed(1)
  })
}

// ════════════ main ════════════

async function main() {
  const args = process.argv.slice(2)
  const quickMode = args.includes('--quick')
  const singleEndpoint = args.includes('--endpoint') ? args[args.indexOf('--endpoint') + 1] : null

  // 确定并发级别
  let levels = quickMode ? [5, 20] : [5, 10, 20, 50, 100]
  if (args.includes('--level')) {
    levels = args[args.indexOf('--level') + 1].split(',').map(Number)
  }

  console.log(`${BOLD}╔══════════════════════════════════════╗${RST}`)
  console.log(`${BOLD}║   API 并发压力测试                  ║${RST}`)
  console.log(`${BOLD}╚══════════════════════════════════════╝${RST}`)
  console.log(`  服务器: ${CYAN}${BASE}${RST}`)
  console.log(`  并发级别: ${CYAN}${levels.join(', ')}${RST}`)
  console.log()

  await login()
  console.log(`${GREEN}已登录${RST}\n`)

  // 收集所有结果用于汇总
  const allResults = []

  // 定义测试场景
  const scenarios = [
    { name: '读接口', fns: [scenarioDashboard, scenarioPracticeModules, scenarioUserInfo, scenarioMistakeList, scenarioInterviewReports] },
    { name: '写接口', fns: [scenarioCheckin] },
    { name: '混合场景', fns: [scenarioMixedRead] },
  ]

  for (const group of scenarios) {
    console.log(`${BOLD}${CYAN}═══ ${group.name} ═══${RST}`)
    for (const fn of group.fns) {
      for (const level of levels) {
        if (singleEndpoint && !fn.name.includes(singleEndpoint)) continue
        const result = await fn(level)
        allResults.push({ scenario: fn.name.replace('scenario', ''), ...result })
      }
    }
    console.log()
  }

  // ── 汇总 ──
  console.log(`${BOLD}═══════════ 压力测试汇总 ═══════════${RST}\n`)

  // 按并发等级汇总
  for (const level of levels) {
    const levelResults = allResults.filter(r => r.concurrency === level)
    const successRates = levelResults.map(r => r.successRate)
    const avgRate = successRates.length > 0 ? (successRates.reduce((s, r) => s + r, 0) / successRates.length).toFixed(1) : '0'

    const maxP95s = levelResults.map(r => r.stats.p95).sort((a, b) => b - a)
    const worstP95 = maxP95s[0] || 0

    const totalErrors = levelResults.reduce((s, r) => s + r.errors.length, 0)
    const errStr = totalErrors > 0 ? `  ${RED}总错误: ${totalErrors}${RST}` : `  ${GREEN}零错误${RST}`

    const rateColor = parseFloat(avgRate) >= 99.5 ? GREEN : parseFloat(avgRate) >= 95 ? YELLOW : RED
    console.log(`  并发 ${pad(String(level), 4)} | 平均成功率: ${rateColor}${avgRate}%${RST}  |  最差P95: ${pad(String(worstP95), 8)}ms${errStr}`)
  }

  console.log()

  // 危险信号检查
  const hasFailures = allResults.some(r => r.successRate < 100)
  const hasHighLatency = allResults.some(r => r.stats.p95 > 3000)
  const hasDegradation = checkDegradation(allResults, levels)

  if (hasFailures || hasHighLatency || hasDegradation) {
    console.log(`${BOLD}${RED}⚠ 发现潜在问题:${RST}`)
    if (hasFailures) console.log(`  ${RED}• 存在请求失败, 建议检查错误日志和并发锁机制${RST}`)
    if (hasHighLatency) console.log(`  ${YELLOW}• P95 延迟超过 3s, 可能存在慢查询或资源竞争${RST}`)
    if (hasDegradation) console.log(`  ${YELLOW}• 高并发下出现性能退化, 建议检查连接池/线程池配置${RST}`)
    console.log()
    console.log(`${DIM}  建议检查项:${RST}`)
    console.log(`${DIM}  1. HikariCP max-pool-size (默认10) 是否足够${RST}`)
    console.log(`${DIM}  2. Redis Lettuce 连接池配置${RST}`)
    console.log(`${DIM}  3. InterviewService 异步线程池 (core=2 max=4 queue=20) 是否饱和${RST}`)
    console.log(`${DIM}  4. MySQL 慢查询日志${RST}`)
  } else {
    console.log(`${GREEN}${BOLD}✓ 压力测试通过, 未发现明显问题${RST}`)
  }

  console.log()
  console.log(`${DIM}测试完成.${RST}`)
}

function checkDegradation(allResults, levels) {
  if (levels.length < 2) return false
  // 比较最低并发和最高并发的 p95 延迟
  const lowLevel = levels[0]
  const highLevel = levels[levels.length - 1]
  const lowResults = allResults.filter(r => r.concurrency === lowLevel)
  const highResults = allResults.filter(r => r.concurrency === highLevel)
  if (lowResults.length === 0 || highResults.length === 0) return false

  const lowAvgP95 = lowResults.reduce((s, r) => s + r.stats.p95, 0) / lowResults.length
  const highAvgP95 = highResults.reduce((s, r) => s + r.stats.p95, 0) / highResults.length

  // P95 退化超过 3x 视为异常
  return lowAvgP95 > 0 && highAvgP95 / lowAvgP95 > 3
}

function pad(s, len) { return (s + ' '.repeat(len)).slice(0, len) }

main().catch(err => {
  console.error(`${RED}测试异常:${RST}`, err)
  process.exit(1)
})
