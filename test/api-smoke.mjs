/**
 * API 冒烟测试
 *
 * 快速验证核心功能是否正常，每次部署前运行。
 *
 * 用法:
 *   node test/api-smoke.mjs
 *   node test/api-smoke.mjs --verbose    # 显示详细请求/响应
 */

const BASE = process.env.BASE_URL || 'http://localhost:8084'

const TEST_USER = {
  account: process.env.TEST_ACCOUNT || 'loadtest',
  password: process.env.TEST_PASSWORD || 'test123456',
  email: process.env.TEST_EMAIL || 'loadtest@example.com',
}

// ════════════ helpers ════════════

const RED = '\x1b[31m', GREEN = '\x1b[32m', YELLOW = '\x1b[33m'
const CYAN = '\x1b[36m', BOLD = '\x1b[1m', DIM = '\x1b[2m', RST = '\x1b[0m'

let token = null
let passed = 0
let failed = 0
let skipped = 0
const verbose = process.argv.includes('--verbose')

async function login() {
  const res = await fetch(`${BASE}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ account: TEST_USER.account, password: TEST_USER.password }),
  })
  const data = await res.json()
  if (data?.code !== 0) throw new Error(`登录失败: ${data?.message}`)
  token = data?.data?.token
  return data
}

function authHeaders() {
  return { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` }
}

async function test(name, fn) {
  try {
    const result = await fn()
    if (result === false) throw new Error('断言失败')
    passed++
    console.log(`  ${GREEN}✓${RST} ${name}`)
    if (verbose && result && typeof result === 'object') {
      console.log(`    ${DIM}${JSON.stringify(result).slice(0, 200)}${RST}`)
    }
  } catch (err) {
    if (err.message === 'SKIP' || err.message.startsWith('SKIP:')) {
      skipped++
      console.log(`  ${YELLOW}⊘${RST} ${name} ${DIM}(${err.message.slice(6) || '跳过'})${RST}`)
    } else {
      failed++
      console.log(`  ${RED}✗${RST} ${name} ${RED}— ${err.message}${RST}`)
    }
  }
}

function skip(name) {
  skipped++
  console.log(`  ${YELLOW}⊘${RST} ${name} ${DIM}(跳过)${RST}`)
}

async function api(method, path, { body, params } = {}) {
  const url = new URL(BASE + path)
  if (params) Object.entries(params).forEach(([k, v]) => url.searchParams.set(k, v))
  const res = await fetch(url.toString(), {
    method,
    headers: authHeaders(),
    ...(body ? { body: JSON.stringify(body) } : {}),
  })
  const data = await res.json()
  return { status: res.status, ...data }
}

// ════════════ test suites ════════════

async function authTests() {
  console.log(`\n${BOLD}── 认证模块 ──${RST}`)

  await test('POST /api/auth/login — 正确凭据登录', async () => {
    const res = await fetch(`${BASE}/api/auth/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ account: TEST_USER.account, password: TEST_USER.password }),
    })
    const data = await res.json()
    if (data?.code !== 0) return false
    if (!data?.data?.token) return false
    return { token: data.data.token.slice(0, 16) + '...' }
  })

  await test('POST /api/auth/login — 错误密码', async () => {
    const res = await fetch(`${BASE}/api/auth/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ account: TEST_USER.account, password: 'wrongpassword' }),
    })
    const data = await res.json()
    return data?.code !== 0 // 应该返回错误
  })

  await test('POST /api/auth/password/reset-code — 发送验证码', async () => {
    const res = await fetch(`${BASE}/api/auth/password/reset-code`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ email: TEST_USER.email }),
    })
    const data = await res.json()
    // 成功/限流/邮件发送失败(外部SMTP不可用)均算正常
    return data?.code === 0 || data?.message?.includes('稍后') || data?.message?.includes('频繁') || data?.message?.includes('邮件发送失败')
  })
}

async function dashboardTests() {
  console.log(`\n${BOLD}── Dashboard 模块 ──${RST}`)

  await test('GET /api/dashboard/summary — 返回统计数据', async () => {
    const { code, data } = await api('GET', '/api/dashboard/summary')
    if (code !== 0) return false
    return typeof data === 'object' ? { keys: Object.keys(data).join(', ') } : false
  })

  await test('GET /api/dashboard/recommended-practices — 返回推荐列表', async () => {
    const { code, data } = await api('GET', '/api/dashboard/recommended-practices', { params: { limit: 3 } })
    if (code !== 0) return false
    return { count: Array.isArray(data) ? data.length : 'N/A' }
  })
}

async function userTests() {
  console.log(`\n${BOLD}── 用户模块 ──${RST}`)

  await test('GET /api/users/me — 返回当前用户信息', async () => {
    const { code, data } = await api('GET', '/api/users/me')
    if (code !== 0) return false
    return { email: data?.email, nickname: data?.nickname }
  })
}

async function practiceTests() {
  console.log(`\n${BOLD}── 题库练习模块 ──${RST}`)

  let testModuleId = null

  await test('GET /api/practice/modules — 返回模块列表', async () => {
    const { code, data } = await api('GET', '/api/practice/modules')
    if (code !== 0) return false
    const list = data?.list
    if (!Array.isArray(list) || list.length === 0) throw new Error('SKIP: 无可用模块')
    testModuleId = list[0].id
    return { modules: list.length, firstModule: list[0].name }
  })

  await test('GET /api/practice/modules?category=backend — 按分类筛选', async () => {
    const { code, data } = await api('GET', '/api/practice/modules', { params: { category: 'backend' } })
    if (code !== 0) return false
    const list = data?.list
    return { filtered: Array.isArray(list) ? list.length : 'N/A' }
  })

  if (testModuleId) {
    await test('GET /api/practice/modules/{id}/next — 获取下一题', async () => {
      const { code, data } = await api('GET', `/api/practice/modules/${testModuleId}/next`)
      if (code !== 0) return false
      return { questionId: data?.question?.id, title: data?.question?.title?.slice(0, 30) }
    })
  } else {
    skip('GET /api/practice/modules/{id}/next — 无可用模块')
  }
}

async function interviewTests() {
  console.log(`\n${BOLD}── 面试模块 ──${RST}`)

  let sessionId = null

  await test('POST /api/interviews/sessions — 创建面试会话', async () => {
    const { code, data: sessionData, message: resMsg } = await api('POST', '/api/interviews/sessions', {
      body: { mode: 'COMPREHENSIVE', style: 'GUIDED', jobTitle: 'Java Backend', jdText: 'Looking for a senior Java developer with Spring Boot experience', extractedResumeText: '5 years Java experience, Spring Boot, MySQL, Redis, microservices architecture'},
    })
    if (code !== 0) {
      if (resMsg?.includes('今日面试次数已用完') || resMsg?.includes('每天最多')) throw new Error('SKIP: 今日面试次数已用完')
      return false
    }
    sessionId = sessionData?.sessionId
    return { sessionId, title: sessionData?.title }
  })

  if (sessionId) {
    await test('GET /api/interviews/sessions/{id} — 获取会话详情', async () => {
      const { code, data } = await api('GET', `/api/interviews/sessions/${sessionId}`)
      if (code !== 0) return false
      return { status: data?.status, mode: data?.mode }
    })

    await test('GET /api/interviews/sessions/{id}/messages — 获取消息列表', async () => {
      const { code, data } = await api('GET', `/api/interviews/sessions/${sessionId}/messages`)
      if (code !== 0) return false
      return { messageCount: Array.isArray(data) ? data.length : 'N/A' }
    })

    await test('POST /api/interviews/sessions/{id}/finish — 结束会话', async () => {
      const { code, data } = await api('POST', `/api/interviews/sessions/${sessionId}/finish`)
      if (code !== 0) return false
      return { status: data?.status }
    })

    await test('POST /api/interviews/sessions/{id}/evaluate — 获取评估', async () => {
      const { code, data } = await api('POST', `/api/interviews/sessions/${sessionId}/evaluate`)
      // 可能返回 202 (正在评估) 或 200 (已有评估)
      if (code !== 0 && code !== 202) return false
      return { totalScore: data?.totalScore, status: code === 202 ? 'processing' : 'done' }
    })
  } else {
    skip('POST /api/interviews/sessions — 创建失败, 跳过后续面试测试')
  }
}

async function interviewReportTests() {
  console.log(`\n${BOLD}── 面试报告模块 ──${RST}`)

  await test('GET /api/interviews/reports — 报告列表', async () => {
    const { code, data } = await api('GET', '/api/interviews/reports', { params: { page: 1, size: 5 } })
    if (code !== 0) return false
    if (data?.list) {
      return { total: data.total, pageItems: data.list.length }
    }
    return false
  })

  await test('GET /api/interviews/reports/trend — 趋势数据', async () => {
    const { code, data } = await api('GET', '/api/interviews/reports/trend', { params: { limit: 5 } })
    if (code !== 0) return false
    return { items: Array.isArray(data) ? data.length : 'N/A' }
  })

  // 如果有已完成面试，测试详情和 PDF
  const { data: reports } = await api('GET', '/api/interviews/reports', { params: { page: 1, size: 1 } })
  const firstReport = reports?.list?.[0]

  if (firstReport) {
    await test('GET /api/interviews/reports/{id} — 报告详情', async () => {
      const { code, data } = await api('GET', `/api/interviews/reports/${firstReport.sessionId}`)
      if (code !== 0) return false
      return { totalScore: data?.totalScore }
    })

    await test('GET /api/interviews/reports/{id}/pdf — PDF导出', async () => {
      const res = await fetch(`${BASE}/api/interviews/reports/${firstReport.sessionId}/pdf`, {
        headers: authHeaders(),
      })
      if (res.status !== 200) return false
      if (!res.headers.get('content-type')?.includes('pdf')) return false
      const contentLength = res.headers.get('content-length')
      return { status: res.status, pdfSize: contentLength ? `${(contentLength / 1024).toFixed(1)}KB` : 'unknown' }
    })
  } else {
    skip('GET /api/interviews/reports/{id} — 无已完成面试可测试')
    skip('GET /api/interviews/reports/{id}/pdf — 无已完成面试可测试')
  }
}

async function mistakeTests() {
  console.log(`\n${BOLD}── 错题本模块 ──${RST}`)

  await test('GET /api/mistakes — 错题列表', async () => {
    const { code, data } = await api('GET', '/api/mistakes', { params: { page: 1, size: 10 } })
    if (code !== 0) return false
    return { total: data?.total, items: data?.records ? data.records.length : (Array.isArray(data) ? data.length : 'N/A') }
  })

  await test('GET /api/mistakes/stats — 错题统计', async () => {
    const { code, data } = await api('GET', '/api/mistakes/stats')
    if (code !== 0) return false
    return { totalMistakes: data?.totalMistakes || data?.totalCount || 'N/A' }
  })

  await test('GET /api/mistakes/module-stats — 模块统计', async () => {
    const { code, data } = await api('GET', '/api/mistakes/module-stats')
    if (code !== 0) return false
    return { modules: Array.isArray(data) ? data.length : 'N/A' }
  })
}

async function checkinTests() {
  console.log(`\n${BOLD}── 签到模块 ──${RST}`)

  await test('POST /api/checkin — 签到', async () => {
    const { code, data } = await api('POST', '/api/checkin')
    // 可能已签到或签到成功
    if (code === 0) return { checkinDays: data?.checkinDays || data }
    if (data?.message?.includes('已签到')) return { alreadyCheckedIn: true }
    return false
  })

  await test('GET /api/checkin/heatmap — 签到热力图', async () => {
    const { code, data } = await api('GET', '/api/checkin/heatmap', { params: { month: '2026-06' } })
    if (code !== 0) return false
    return { month: '2026-06', checkinDays: typeof data === 'object' ? Object.keys(data).length : 'N/A' }
  })
}

// ════════════ main ════════════

async function main() {
  console.log(`${BOLD}╔══════════════════════════════════════╗${RST}`)
  console.log(`${BOLD}║   API 冒烟测试                      ║${RST}`)
  console.log(`${BOLD}╚══════════════════════════════════════╝${RST}`)
  console.log(`  服务器: ${CYAN}${BASE}${RST}`)
  console.log()

  // 登录
  try {
    await login()
    console.log(`${GREEN}登录成功${RST}`)
  } catch (err) {
    console.error(`${RED}登录失败, 所有需认证的测试将被跳过: ${err.message}${RST}`)
    token = null
  }

  // 运行测试套件
  await authTests()
  if (token) {
    await dashboardTests()
    await userTests()
    await practiceTests()
    await interviewTests()
    await interviewReportTests()
    await mistakeTests()
    await checkinTests()
  }

  // 结果
  const total = passed + failed + skipped
  console.log(`\n${BOLD}══════════════════════════════════════${RST}`)
  console.log(`${BOLD}结果: ${GREEN}${passed} 通过${RST}  ${failed > 0 ? RED : ''}${failed} 失败${RST}  ${YELLOW}${skipped} 跳过${RST}  (共 ${total})`)

  if (failed > 0) {
    console.log(`\n${RED}存在失败测试, 请检查服务状态.${RST}`)
    process.exit(1)
  } else {
    console.log(`\n${GREEN}所有测试通过.${RST}`)
  }
}

main().catch(err => {
  console.error(`${RED}测试异常:${RST}`, err)
  process.exit(1)
})
