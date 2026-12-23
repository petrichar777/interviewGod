/** UIX-02 真实后端联调：T05 面试配置 / 预检 / 多轮 SSE / 结束评估 / 报告 / 历史。 */
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { writeFileSync } from 'node:fs'
import { createRecorder, launchBrowser, sleep, apiRequest, loginViaApi, FRONT, API } from './cdp-lib.mjs'

const here = dirname(fileURLToPath(import.meta.url))
const shotsDir = join(here, 'screenshots')
const evidenceDir = join(here, 'evidence')
const USER = { account: 'uixacc_user', password: process.env.UX_TEST_PASSWORD || '' }
const RESUME_PDF = join(here, 'fixtures', 'synthetic-resume.pdf')

async function run() {
  const { results, check } = createRecorder()
  const rec = await launchBrowser({ cdpPort: 9341, shotsDir, evidenceDir })
  await rec.start()
  const waitNetwork = async (predicate, timeout = 15000) => {
    const start = Date.now()
    while (Date.now() - start < timeout) {
      if (rec.network.some(predicate)) return true
      await sleep(150)
    }
    return false
  }
  const loginViaUi = async () => {
    await rec.goto('/login', 1440, 900, '登录')
    await rec.fill('input[placeholder="输入您的用户名"]', USER.account)
    await rec.fill('input[placeholder="输入密码"]', USER.password)
    await rec.clickSelector('button[type="submit"]')
    return rec.waitFor(`location.pathname.startsWith('/app/')`, 9000)
  }

  try {
    const loggedIn = await loginViaUi()
    check('前置：真实账号登录', loggedIn)
    const token = await rec.evaluate(`localStorage.getItem('im_token') || ''`)
    const apiToken = await loginViaApi(USER.account, USER.password)

    // ───────────── 配置：选择模式 → 准备资料（上传合成简历）→ 确认设置 ─────────────
    let idx = rec.network.length
    await rec.goto('/app/interview/setup', 1440, 900, '配置您的模拟面试')
    check('配置：页头次级入口「查看面试记录」始终可见（F01）', await rec.evaluate(`!!document.querySelector('[data-testid="setup-reports-entry"]')`))
    await rec.clickByText('下一步：准备资料')
    const step2Ready = await rec.waitFor(`document.body.innerText.includes('上传简历') && !!document.querySelector('input[type="file"]')`, 5000)
    check('配置：进入步骤 2 准备资料', step2Ready)
    await rec.fill('input[placeholder="请输入你面试的目标岗位"]', 'Java 后端工程师')
    await rec.fill('textarea[placeholder="粘贴岗位描述中的核心技能要求，以便 AI 针对性提问。"]', '熟悉 Java、Spring Boot、MySQL、Redis，具备良好的工程能力和问题排查能力。')
    const fileSet = await rec.setFileInput('input[type="file"]', RESUME_PDF)
    const parseOk = fileSet && (await waitNetwork((e) => e.path === '/api/interviews/resume/parse' && e.status === 200, 12000))
    await rec.waitFor(`document.body.innerText.includes('已上传') || document.body.innerText.includes('简历已上传')`, 6000)
    const uploadText = await rec.bodyText()
    check('配置：合成脱敏简历上传并解析成功', parseOk && (uploadText.includes('已上传') || uploadText.includes('简历已上传')), uploadText.slice(0, 300))
    await rec.shot('13-setup-step2-1440')
    await rec.clickByText('下一步：确认设置')
    const step3Ready = await rec.waitFor(`document.body.innerText.includes('确认设置') && !!Array.from(document.querySelectorAll('button')).find((b) => (b.textContent || '').includes('开始面试'))`, 6000)
    check('配置：进入步骤 3 确认设置且保留输入', step3Ready && (await rec.evaluate(`document.body.innerText.includes('Java 后端工程师')`)))
    await rec.shot('14-setup-step3-1440')

    // ───────────── 创建会话 → 预检 ─────────────
    idx = rec.network.length
    await rec.clickByText('开始面试')
    const created = await waitNetwork((e) => e.method === 'POST' && e.path === '/api/interviews/sessions' && e.status === 200, 15000)
    await rec.waitFor(`location.pathname.includes('/precheck') || document.body.innerText.includes('确认一下我的情况')`, 10000)
    const precheckUrl = await rec.evaluate('location.pathname')
    const sessionId = Number((precheckUrl.match(/\/app\/interview\/(\d+)/) || [])[1])
    check('面试：真实创建会话并进入预检', created && Number.isFinite(sessionId) && sessionId > 0, `path=${precheckUrl} calls=${rec.formatCalls(idx)}`)
    await rec.shot('15-precheck-1440')

    // 跳过预检（真实提交 skipped=true）
    idx = rec.network.length
    const skipClicked = await rec.clickByText('跳过等待，直接开始') || await rec.clickByText('跳过预检，直接开始') || await rec.clickByText('直接开始')
    const precheckSubmitted = skipClicked && (await waitNetwork((e) => e.method === 'POST' && e.path.includes(`/api/interviews/sessions/${sessionId}/precheck`) && e.status === 200, 60000))
    const chatReady = await rec.waitFor(`location.pathname === '/app/interview/${sessionId}' && !!document.querySelector('textarea[aria-label="输入您的回答"]')`, 30000)
    check('预检：跳过预检提交成功并进入对话', precheckSubmitted && chatReady, `path=${await rec.evaluate('location.pathname')} calls=${rec.formatCalls(idx)}`)
    await rec.waitFor(`document.querySelectorAll('[role="log"] > *').length >= 1`, 20000)
    await sleep(1200)
    const chatStartText = await rec.bodyText()
    check('对话：首问由真实后端生成并展示', chatStartText.includes('面试进行中') || chatStartText.includes('第 1'), chatStartText.slice(0, 300))
    check('对话：focus 模式无侧栏/底栏且输入区可见', await rec.evaluate(`!document.querySelector('aside') && !!document.querySelector('textarea[aria-label="输入您的回答"]')`))
    await rec.shot('16-interview-chat-start-1440', false)

    // ───────────── 多轮真实 SSE 回答 ─────────────
    const answers = [
      '我叫小周，有 3 年 Java 后端开发经验，主要在订单中心负责查询链路重构，熟悉 Spring Boot、MySQL 索引优化和 Redis 缓存设计。',
      '订单查询接口原来平均 800ms，我负责拆分查询、增加联合索引并引入统计缓存，把 P95 降到 220ms 左右；同时处理了缓存击穿和一致性问题。',
    ]
    const answerKeywords = [['小周', '订单中心'], ['P95', '220ms']]
    for (let i = 0; i < answers.length; i++) {
      const turnNo = i + 1
      idx = rec.network.length
      const filled = await rec.fill('textarea[aria-label="输入您的回答"]', answers[i])
      // 流式进行中发送按钮会被禁用；等待可发送后再点击
      const sendEnabled = await rec.waitFor(`(() => { const b = document.querySelector('button[aria-label="发送回答"]'); return !!(b && !b.disabled && document.querySelector('textarea[aria-label="输入您的回答"]')?.value?.trim()) })()`, 90000)
      const sent = sendEnabled && (await rec.clickSelector('button[aria-label="发送回答"]'))
      const answerDone = sent && (await waitNetwork((e) => e.method === 'POST' && e.path === `/api/interviews/sessions/${sessionId}/stream-answer` && e.status >= 200 && e.status < 300, 90000))
      // 等待流式正文与元数据全部结束（typing 光标消失）
      const streamEnded = await rec.waitFor(`!document.querySelector('.typing-cursor')`, 90000)
      await sleep(1000)
      const text = await rec.bodyText()
      const userShown = answerKeywords[i].some((k) => text.includes(k))
      const roundLabel = await rec.evaluate(`document.querySelector('[data-testid="chat-round"]')?.textContent?.trim() || ''`)
      check(`对话第 ${turnNo} 轮：真实 SSE 回答完成并出现下一问`, filled && sent && answerDone && streamEnded && userShown, `round=${roundLabel} calls=${rec.formatCalls(idx)}`)
      await rec.shot(`17-interview-chat-turn${turnNo}-1440`, false)
    }
    const sseCall = rec.network.find((e) => e.method === 'POST' && e.path.endsWith('/stream-answer'))
    check('对话：/stream-answer 为真实 SSE 响应（text/event-stream）', sseCall && (sseCall.contentType || '').includes('text/event-stream'), JSON.stringify(sseCall || {}))
    const roundAfter = await rec.evaluate(`document.querySelector('[data-testid="chat-round"]')?.textContent?.trim() || ''`)
    check('对话：轮次进度已推进', /2|3/.test(roundAfter), roundAfter)

    // ───────────── 结束面试 → 评估 ─────────────
    idx = rec.network.length
    await rec.clickByText('结束面试')
    await rec.waitFor(`document.body.innerText.includes('结束并评估')`, 4000)
    await rec.clickByText('结束并评估')
    const finished = await waitNetwork((e) => e.method === 'POST' && e.path === `/api/interviews/sessions/${sessionId}/finish` && e.status === 200, 20000)
    const evalDone = await waitNetwork((e) => e.method === 'POST' && e.path === `/api/interviews/sessions/${sessionId}/evaluate` && (e.status === 200 || e.status === 202), 60000)
    await rec.waitFor(`document.body.innerText.includes('面试评估报告') || document.body.innerText.includes('查看完整报告')`, 90000)
    const endText = await rec.bodyText()
    check('面试：结束面试成功并触发评估', finished && evalDone, rec.formatCalls(idx))
    check('面试：评估结果可在页面查看（或明确待生成）', endText.includes('面试评估报告') || endText.includes('评估仍在生成') || endText.includes('查看完整报告'), endText.slice(0, 300))
    await rec.shot('18-interview-eval-modal-1440', false)

    // 通过真实接口确认持久化
    const infoResp = await apiRequest(`/api/interviews/sessions/${sessionId}`, { token: apiToken })
    const msgsResp = await apiRequest(`/api/interviews/sessions/${sessionId}/messages`, { token: apiToken })
    check('持久化：会话已结束且消息已落库', infoResp.json?.data?.status === 'FINISHED' && Array.isArray(msgsResp.json?.data) && msgsResp.json.data.length >= 4, `status=${infoResp.json?.data?.status} msgs=${msgsResp.json?.data?.length}`)

    // ───────────── 报告详情四标签 + PDF ─────────────
    idx = rec.network.length
    await rec.goto(`/app/reports?sessionId=${sessionId}&mode=comprehensive`, 1440, 900, '综合评估')
    const reportReady = await rec.waitFor(`document.body.innerText.includes('综合评估') && document.body.innerText.includes('能力分析') && document.body.innerText.includes('面试回放') && document.body.innerText.includes('改进计划')`, 12000)
    const reportText = await rec.bodyText()
    check('报告：真实详情加载出四标签', reportReady && rec.findApi(idx, 'GET', `/api/interviews/reports/${sessionId}`)?.status === 200 && !reportText.includes('报告加载失败'), reportText.slice(0, 400))
    check('报告：综合评估展示真实评分/结论而非加载失败', !reportText.includes('报告加载失败') && (/\d+\s*分/.test(reportText) || reportText.includes('总评') || reportText.includes('亮点')), reportText.slice(0, 500))
    await rec.shot('19-report-overview-1440')
    for (const [tab, panel] of [['能力分析', '能力分析'], ['面试回放', '面试回放'], ['改进计划', '改进计划']]) {
      const clicked = await rec.clickByText(tab)
      await sleep(900)
      const panelVisible = await rec.evaluate(`!!document.querySelector('[role="tabpanel"][aria-label=${JSON.stringify(panel)}]')`)
      check(`报告：${tab} 标签内容可切换显示`, clicked && panelVisible)
      if (tab === '面试回放') await rec.shot('20-report-replay-1440')
      if (tab === '改进计划') await rec.shot('21-report-plan-1440')
    }
    // UI 导出 PDF 触发真实请求
    idx = rec.network.length
    const exportClicked = await rec.clickByText('导出 PDF')
    const pdfUi = exportClicked && (await waitNetwork((e) => e.method === 'GET' && e.path === `/api/interviews/reports/${sessionId}/pdf` && e.status === 200, 15000))
    check('报告：点击导出 PDF 触发真实 PDF 接口 200', pdfUi, rec.formatCalls(idx))
    // 直接校验 PDF 内容（同一真实接口）
    const pdfResp = await fetch(`${API}/api/interviews/reports/${sessionId}/pdf`, { headers: { Authorization: `Bearer ${apiToken}` } })
    const pdfBuf = Buffer.from(await pdfResp.arrayBuffer())
    check('报告：本场 PDF 导出接口返回正确 PDF', pdfResp.status === 200 && (pdfResp.headers.get('content-type') || '').includes('pdf') && pdfBuf.slice(0, 5).toString() === '%PDF-', `status=${pdfResp.status} type=${pdfResp.headers.get('content-type')} bytes=${pdfBuf.length}`)
    if (pdfResp.status === 200) writeFileSync(join(evidenceDir, 'report-sample-current.pdf'), pdfBuf)
    // 正常完整评分的既有会话（500111）PDF 回归：确认 PDF 功能本身可用
    const pdfKnown = await fetch(`${API}/api/interviews/reports/500111/pdf`, { headers: { Authorization: `Bearer ${apiToken}` } })
    const pdfKnownBuf = Buffer.from(await pdfKnown.arrayBuffer())
    check('报告：完整评分场次 PDF 可导出（500111 回归）', pdfKnown.status === 200 && pdfKnownBuf.slice(0, 5).toString() === '%PDF-', `status=${pdfKnown.status} bytes=${pdfKnownBuf.length}`)
    if (pdfKnown.status === 200) writeFileSync(join(evidenceDir, 'report-sample-500111.pdf'), pdfKnownBuf)

    // 报告列表与历史记录
    idx = rec.network.length
    await rec.goto('/app/reports', 1440, 900, '面试记录')
    await sleep(1200)
    const listText = await rec.bodyText()
    check('报告：历史记录列表来自真实接口且包含刚完成场次', rec.findApi(idx, 'GET', '/api/interviews/reports')?.status === 200 && listText.includes('Java 后端工程师'), listText.slice(0, 400))
    await rec.shot('22-reports-list-1440')

    // 跨场次隔离（N02）：切换到此前仅开场未评估的旧场次 500110，不应串用上一场评估数据
    await rec.goto('/app/reports?sessionId=500110', 1440, 900)
    await sleep(1500)
    const oldText = await rec.bodyText()
    check('报告：跨场次切换不串数据（N02）', oldText.includes('本场面试尚未生成评估报告') || oldText.includes('尚未生成评估报告') || oldText.includes('未评估'), oldText.slice(0, 400))

    // 响应式
    await rec.goto(`/app/reports?sessionId=${sessionId}&mode=comprehensive`, 390, 844, '综合评估')
    await sleep(900)
    check('报告 390px：无横向溢出', await rec.evaluate(`document.documentElement.scrollWidth <= window.innerWidth + 1`))
    await rec.shot('23-report-390')
    await rec.goto(`/app/interview/${sessionId}`, 390, 844)
    await sleep(1200)
    check('对话 390px：无横向溢出且输入区不溢出', await rec.evaluate(`document.documentElement.scrollWidth <= window.innerWidth + 1`))
    await rec.shot('24-interview-chat-390', false)

    const apiLog = rec.network.map((e) => `${e.method} ${e.path} -> ${e.status}${e.contentType ? ' ' + e.contentType : ''}${e.error ? ' ' + e.error : ''}`)
    rec.dumpEvidence('interview')
    writeFileSync(join(evidenceDir, 'interview-report.json'), JSON.stringify({
      generatedAt: new Date().toISOString(),
      mode: 'Vite dev + 真实后端 8084 + 真实 Chrome CDP（无接口拦截，无外部模型 key，使用后端模板降级）',
      sessionId, tokenPresent: !!token, total: results.length, passed: results.filter((r) => r.ok).length, results, apiCalls: apiLog.length,
    }, null, 2))
    console.log(`\nSUMMARY ${results.filter((r) => r.ok).length}/${results.length} passed; apiCalls=${apiLog.length}; consoleErrors=${rec.consoleErrors.length}`)
    if (rec.consoleErrors.length) console.log('consoleErrors:', rec.consoleErrors.slice(0, 5).join('\n'))
  } finally {
    rec.close()
  }
}

run().catch((err) => { console.error('FATAL', err); process.exitCode = 1 })
