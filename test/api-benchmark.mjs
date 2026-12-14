/**
 * API 响应速度基准测试
 *
 * 用法:
 *   node test/api-benchmark.mjs
 *   node test/api-benchmark.mjs --rounds 5        # 多轮测试取平均
 *   node test/api-benchmark.mjs --endpoint /api/dashboard/summary  # 单接口测试
 *
 * 输出:
 *   - 每个接口的响应时间 (ms)
 *   - 慢查询标记: 黄色 >500ms, 橙色 >1s, 红色 >3s
 *   - 汇总统计
 */

const BASE = process.env.BASE_URL || 'http://localhost:8084'

const TEST_USER = {
  account: process.env.TEST_ACCOUNT || 'loadtest',
  password: process.env.TEST_PASSWORD || 'test123456',
}

// ═══════════════════ helpers ═══════════════════

let token = null
let createdSessionId = null

const RED = '\x1b[31m'
const GREEN = '\x1b[32m'
const YELLOW = '\x1b[33m'
const CYAN = '\x1b[36m'
const BOLD = '\x1b[1m'
const DIM = '\x1b[2m'
const RST = '\x1b[0m'

function speedColor(ms) {
  if (ms > 3000) return RED
  if (ms > 1000) return YELLOW
  if (ms > 500) return CYAN
  return GREEN
}

function speedLabel(ms) {
  if (ms > 3000) return '🔴 VERY SLOW'
  if (ms > 1000) return '🟡 SLOW'
  if (ms > 500) return '🔵 MODERATE'
  return '🟢 FAST'
}

function pad(s, len) {
  return (s + ' '.repeat(len)).slice(0, len)
}

async function api(method, path, { body, params, headers, raw } = {}) {
  const url = new URL(BASE + path)
  if (params) {
    Object.entries(params).forEach(([k, v]) => {
      if (v !== undefined && v !== null) url.searchParams.set(k, v)
    })
  }
  const opts = {
    method,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...headers,
    },
  }
  if (body && method !== 'GET') {
    opts.body = JSON.stringify(body)
  }
  const start = performance.now()
  let res, data
  try {
    res = await fetch(url.toString(), opts)
    const text = await res.text()
    const elapsed = +(performance.now() - start).toFixed(1)

    if (raw) return { status: res.status, text, elapsed, ok: res.ok }

    try {
      data = JSON.parse(text)
    } catch {
      return { status: res.status, text, elapsed, ok: res.ok, data: null }
    }

    return { status: res.status, data, elapsed, ok: res.ok && data?.code === 0 }
  } catch (err) {
    return { status: 0, elapsed: +(performance.now() - start).toFixed(1), ok: false, error: err.message }
  }
}

async function login() {
  console.log(`${DIM}登录中...${RST}`)
  const res = await api('POST', '/api/auth/login', {
    body: { account: TEST_USER.account, password: TEST_USER.password },
  })
  if (!res.ok) {
    console.error(`${RED}登录失败: ${JSON.stringify(res)}${RST}`)
    process.exit(1)
  }
  token = res.data?.data?.token
  if (!token) {
    console.error(`${RED}无法获取 token: ${JSON.stringify(res.data)}${RST}`)
    process.exit(1)
  }
  console.log(`${GREEN}登录成功, token: ${token.slice(0, 20)}...${RST}`)
}

async function setupTestData() {
  // 创建一个面试会话供后续测试使用
  console.log(`${DIM}创建测试面试会话...${RST}`)
  const res = await api('POST', '/api/interviews/sessions', {
    body: {
      mode: 'COMPREHENSIVE',
      style: 'GUIDED',
      jobTitle: 'Java Backend Engineer',
      jdText: 'Looking for a senior Java developer with Spring Boot experience',
      extractedResumeText: '5 years Java experience, Spring Boot, MySQL, Redis, microservices',
    },
  })
  if (res.ok && res.data?.data?.sessionId) {
    createdSessionId = res.data.data.sessionId
    console.log(`${GREEN}测试会话已创建: sessionId=${createdSessionId}${RST}`)
  } else {
    console.log(`${YELLOW}警告: 无法创建测试会话, 部分接口将跳过${RST}`)
  }
}

// ═══════════════════ endpoint definitions ═══════════════════

// 分组定义: { method, path, label, category, setup (fn to get dynamic path), body }
function defineEndpoints() {
  return [
    // ── 认证 (公开) ──
    {
      method: 'POST', path: '/api/auth/login', label: '登录',
      category: 'auth', body: { account: TEST_USER.account, password: TEST_USER.password }, noAuth: true,
    },
    {
      method: 'POST', path: '/api/auth/password/reset-code', label: '发送重置验证码',
      category: 'auth', body: { email: 'test@example.com' }, noAuth: true,
    },

    // ── Dashboard ──
    {
      method: 'GET', path: '/api/dashboard/summary', label: 'Dashboard 概览',
      category: 'dashboard',
    },
    {
      method: 'GET', path: '/api/dashboard/recommended-practices', label: '推荐练习',
      category: 'dashboard', params: { limit: 5 },
    },

    // ── 用户 ──
    {
      method: 'GET', path: '/api/users/me', label: '当前用户信息',
      category: 'user',
    },

    // ── 题库练习 ──
    {
      method: 'GET', path: '/api/practice/modules', label: '练习模块列表',
      category: 'practice',
    },
    {
      method: 'GET', path: '/api/practice/modules', label: '练习模块列表(按分类)',
      category: 'practice', params: { category: 'backend' },
    },

    // ── 面试 ──
    {
      method: 'GET', path: '/api/interviews/sessions/{id}', label: '面试会话详情',
      category: 'interview', dynamicPath: () => createdSessionId ? `/api/interviews/sessions/${createdSessionId}` : null,
    },
    {
      method: 'GET', path: '/api/interviews/sessions/{id}/messages', label: '面试消息列表',
      category: 'interview', dynamicPath: () => createdSessionId ? `/api/interviews/sessions/${createdSessionId}/messages` : null, params: { limit: 20 },
    },
    {
      method: 'GET', path: '/api/interviews/reports', label: '面试报告列表',
      category: 'interview', params: { page: 1, size: 10 },
    },
    {
      method: 'GET', path: '/api/interviews/reports/trend', label: '面试趋势',
      category: 'interview', params: { limit: 10 },
    },

    // ── 错题本 ──
    {
      method: 'GET', path: '/api/mistakes', label: '错题列表',
      category: 'mistake', params: { page: 1, size: 10 },
    },
    {
      method: 'GET', path: '/api/mistakes/stats', label: '错题统计',
      category: 'mistake',
    },
    {
      method: 'GET', path: '/api/mistakes/module-stats', label: '错题模块统计',
      category: 'mistake',
    },

    // ── 签到 ──
    {
      method: 'POST', path: '/api/checkin', label: '签到',
      category: 'checkin',
    },
    {
      method: 'GET', path: '/api/checkin/heatmap', label: '签到热力图',
      category: 'checkin', params: { month: '2026-06' },
    },
  ]
}

// ═══════════════════ main ═══════════════════

async function main() {
  const args = process.argv.slice(2)
  const rounds = args.includes('--rounds') ? parseInt(args[args.indexOf('--rounds') + 1]) || 1 : 1
  const singleEndpoint = args.includes('--endpoint') ? args[args.indexOf('--endpoint') + 1] : null

  console.log(`${BOLD}╔══════════════════════════════════════╗${RST}`)
  console.log(`${BOLD}║   API 响应速度基准测试              ║${RST}`)
  console.log(`${BOLD}╚══════════════════════════════════════╝${RST}`)
  console.log(`  服务器: ${CYAN}${BASE}${RST}`)
  console.log(`  测试轮数: ${CYAN}${rounds}${RST}`)
  console.log()

  // 登录
  if (!singleEndpoint || !endpointsRequireNoAuth(singleEndpoint)) {
    await login()
  }

  // 准备测试数据
  await setupTestData()

  // 获取待测端点
  let endpoints = defineEndpoints()
  if (singleEndpoint) {
    endpoints = endpoints.filter(e => e.path === singleEndpoint || e.label === singleEndpoint)
    if (endpoints.length === 0) {
      console.error(`${RED}未找到端点: ${singleEndpoint}${RST}`)
      process.exit(1)
    }
  }

  // 展开多轮
  const allRounds = []
  for (let r = 0; r < rounds; r++) {
    for (const ep of endpoints) {
      allRounds.push({ ...ep, round: r + 1 })
    }
  }

  // 按分类分组
  const categories = {}
  for (const ep of endpoints) {
    if (!categories[ep.category]) categories[ep.category] = []
    categories[ep.category].push(ep)
  }

  console.log(`${BOLD}测试接口数: ${endpoints.length} (${Object.keys(categories).length} 个分类)${RST}`)
  if (rounds > 1) console.log(`${DIM}每接口测试 ${rounds} 轮, 共 ${allRounds.length} 次请求${RST}`)
  console.log()

  // ── 执行测试 ──
  const results = []
  let warmupDone = false

  for (let i = 0; i < allRounds.length; i++) {
    const ep = allRounds[i]

    // 预热: 每个分类第一个接口前做一次隐性预热请求
    if (!warmupDone && ep.category === Object.keys(categories)[0]) {
      await api('GET', '/api/dashboard/summary')
      warmupDone = true
    }

    // 解析动态路径
    let path = ep.path
    if (ep.dynamicPath) {
      const dp = ep.dynamicPath()
      if (!dp) continue // 跳过没有测试数据的接口
      path = dp
    }

    const result = await api(ep.method, path, {
      body: ep.body,
      params: ep.params,
      headers: ep.noAuth ? {} : undefined,
    })

    result.label = ep.label
    result.category = ep.category
    result.path = path
    result.round = ep.round

    results.push(result)

    const sc = speedColor(result.elapsed)
    const sl = speedLabel(result.elapsed)
    const icon = result.ok ? '✓' : '✗'
    const errMsg = !result.ok ? ` ${RED}ERR${RST}` : ''

    process.stdout.write(
      `  ${icon} [${pad(ep.category, 12)}] ${pad(ep.label, 28)} ${sc}${pad(String(result.elapsed), 8)}ms${RST} ${sl}${errMsg}\n`
    )
  }

  // ── 汇总 ──
  console.log()
  console.log(`${BOLD}═══════════ 汇总统计 ═══════════${RST}`)

  // 按分类统计
  for (const [cat, eps] of Object.entries(categories)) {
    const catResults = results.filter(r => r.category === cat && r.ok)
    if (catResults.length === 0) continue
    const times = catResults.map(r => r.elapsed).sort((a, b) => a - b)
    const avg = (times.reduce((s, t) => s + t, 0) / times.length).toFixed(1)
    const min = times[0]
    const max = times[times.length - 1]
    const p95 = times[Math.floor(times.length * 0.95)] || max
    const fails = results.filter(r => r.category === cat && !r.ok).length

    const sc = speedColor(parseFloat(avg))
    const failStr = fails > 0 ? ` ${RED}${fails} 失败${RST}` : ''
    console.log(`  ${pad(cat, 16)} avg: ${sc}${pad(String(avg), 8)}ms${RST}  min: ${pad(String(min), 6)}ms  max: ${pad(String(max), 6)}ms  p95: ${pad(String(p95), 6)}ms${failStr}`)
  }

  // 全局统计
  const okResults = results.filter(r => r.ok)
  const failResults = results.filter(r => !r.ok)
  const allTimes = okResults.map(r => r.elapsed).sort((a, b) => a - b)
  const avgAll = allTimes.length > 0 ? (allTimes.reduce((s, t) => s + t, 0) / allTimes.length).toFixed(1) : 0
  const p50All = allTimes.length > 0 ? allTimes[Math.floor(allTimes.length * 0.5)] : 0
  const p95All = allTimes.length > 0 ? allTimes[Math.floor(allTimes.length * 0.95)] : 0

  console.log()
  console.log(`${BOLD}全局:${RST}`)
  console.log(`  总请求: ${results.length}  |  成功: ${GREEN}${okResults.length}${RST}  |  失败: ${failResults.length > 0 ? RED : ''}${failResults.length}${RST}`)
  console.log(`  平均响应: ${speedColor(+avgAll)}${avgAll} ms${RST}`)
  console.log(`  P50: ${p50All} ms  |  P95: ${p95All} ms`)

  // ── 慢查询报告 ──
  const slowQueries = okResults.filter(r => r.elapsed > 500).sort((a, b) => b.elapsed - a.elapsed)
  if (slowQueries.length > 0) {
    console.log()
    console.log(`${BOLD}${YELLOW}⚠ 慢查询接口 (>500ms):${RST}`)
    for (const sq of slowQueries) {
      const sc = speedColor(sq.elapsed)
      console.log(`  ${sc}${pad(String(sq.elapsed), 8)}ms${RST}  ${sq.label}  (${sq.category})`)
    }
  }

  const verySlow = okResults.filter(r => r.elapsed > 1000)
  if (verySlow.length > 0) {
    console.log()
    console.log(`${BOLD}${RED}🔴 极慢接口 (>1s)，建议优化:${RST}`)
    for (const vs of verySlow) {
      console.log(`  ${RED}${pad(String(vs.elapsed), 8)}ms${RST}  ${vs.label}`)
    }
  }

  // 失败详情
  if (failResults.length > 0) {
    console.log()
    console.log(`${BOLD}${RED}失败请求详情:${RST}`)
    for (const fr of failResults) {
      console.log(`  ${RED}✗${RST} ${fr.label}: HTTP ${fr.status} ${fr.error || fr.data?.message || ''}`)
    }
  }

  console.log()
  console.log(`${DIM}测试完成.${RST}`)
}

function endpointsRequireNoAuth(path) {
  return ['/api/auth/login', '/api/auth/register', '/api/auth/password/reset-code', '/api/auth/password/reset'].includes(path)
}

main().catch(err => {
  console.error(`${RED}测试异常:${RST}`, err)
  process.exit(1)
})
