#!/usr/bin/env node
/**
 * 面试达人 · 最终发布前全链路回归（真实前端 + 当前源码后端 JAR + 隔离 MySQL/Redis + 本地模型桩）。
 *
 * 不使用任何接口 mock；仅在「发送失败与原 requestId 重试」用例中通过 CDP Fetch 拦截
 * 前两次 stream-answer 返回 500，第三次放行到真实后端，用于验证失败气泡与幂等重试。
 */
import { spawn } from 'node:child_process'
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'

const CHROME = process.env.UX_CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const BASE = process.env.UX_BASE || 'http://localhost:5199'
const OUT = resolve('docs/测试文档/最终发布验收/证据')
const SHOTS = join(OUT, 'screenshots')
const PORT = Number(process.env.UX_CDP_PORT || 9381)
const RESUME_FILE = process.env.RESUME_FILE || 'C:/Users/wang/AppData/Local/Temp/final-resume.docx'
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
mkdirSync(SHOTS, { recursive: true })

const results = []
function check(name, ok, detail = '') {
  results.push({ name, ok: !!ok, detail: String(detail).slice(0, 800) })
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${ok ? '' : ` :: ${String(detail).slice(0, 400)}`}`)
}

const profileDir = mkdtempSync(join(tmpdir(), 'final-release-chrome-'))
const chrome = spawn(CHROME, [
  '--headless=new', '--disable-gpu', '--no-first-run', '--no-default-browser-check', '--hide-scrollbars',
  `--remote-debugging-port=${PORT}`, `--user-data-dir=${profileDir}`, '--window-size=1440,900', 'about:blank',
], { stdio: 'ignore' })

async function getTarget() {
  for (let i = 0; i < 80; i += 1) {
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

const apiLog = []
const exceptions = []
on('Network.responseReceived', (params) => {
  const { response } = params
  if (response.url.includes('/api/')) {
    apiLog.push({ url: response.url, status: response.status, mime: response.mimeType })
  }
})
on('Runtime.exceptionThrown', (params) => {
  exceptions.push(params.exceptionDetails?.exception?.description || params.exceptionDetails?.text || 'unknown')
})

await send('Page.enable')
await send('Runtime.enable')
await send('Network.enable')
await send('DOM.enable')

async function evaluate(expression) {
  const res = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true })
  if (res.exceptionDetails) throw new Error(res.exceptionDetails.exception?.description || res.exceptionDetails.text || 'evaluate failed')
  return res.result?.value
}
async function waitFor(expression, timeout = 12000) {
  const started = Date.now()
  while (Date.now() - started < timeout) {
    try { if (await evaluate(expression)) return true } catch { /* navigating */ }
    await sleep(150)
  }
  return false
}
async function bodyText() {
  return evaluate('document.body ? document.body.innerText : ""')
}
async function hasText(text, timeout = 10000) {
  return waitFor(`document.body && document.body.innerText.includes(${JSON.stringify(text)})`, timeout)
}
async function goto(path, waitText = '') {
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 900, deviceScaleFactor: 1, mobile: false })
  await send('Page.navigate', { url: `${BASE}${path}` })
  await sleep(1000)
  if (waitText) await hasText(waitText, 12000)
  await sleep(300)
}
async function shot(name) {
  const res = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false })
  writeFileSync(join(SHOTS, `${name}.png`), Buffer.from(res.data, 'base64'))
}
async function setValue(selector, value) {
  const ok = await evaluate(`(() => {
    const el = document.querySelector(${JSON.stringify(selector)});
    if (!el) return false;
    const proto = el instanceof HTMLTextAreaElement ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    const setter = Object.getOwnPropertyDescriptor(proto, 'value').set;
    setter.call(el, ${JSON.stringify(value)});
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
    return true;
  })()`)
  if (!ok) throw new Error(`setValue failed: ${selector}`)
}
async function setValueByPlaceholder(placeholderPart, value) {
  const ok = await evaluate(`(() => {
    const el = Array.from(document.querySelectorAll('textarea,input')).find((n) => (n.getAttribute('placeholder') || '').includes(${JSON.stringify(placeholderPart)}));
    if (!el) return false;
    const proto = el instanceof HTMLTextAreaElement ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    const setter = Object.getOwnPropertyDescriptor(proto, 'value').set;
    setter.call(el, ${JSON.stringify(value)});
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
    return true;
  })()`)
  if (!ok) throw new Error(`setValueByPlaceholder failed: ${placeholderPart}`)
}
async function clickByText(text, tag = 'button') {
  return evaluate(`(() => {
    const els = Array.from(document.querySelectorAll(${JSON.stringify(tag)}));
    const el = els.find((n) => (n.innerText || n.textContent || '').replace(/\\s+/g, '').includes(${JSON.stringify(text.replace(/\s+/g, ''))}) && !n.disabled);
    if (!el) return false;
    el.scrollIntoView({ block: 'center' });
    el.click();
    return true;
  })()`)
}
async function clickExactText(text, tag = 'button') {
  return evaluate(`(() => {
    const els = Array.from(document.querySelectorAll(${JSON.stringify(tag)}));
    const el = els.find((n) => (n.innerText || n.textContent || '').trim() === ${JSON.stringify(text)} && !n.disabled);
    if (!el) return false;
    el.scrollIntoView({ block: 'center' });
    el.click();
    return true;
  })()`)
}
async function clickAnyByText(text) {
  return evaluate(`(() => {
    const els = Array.from(document.querySelectorAll('a,button'));
    const el = els.find((n) => (n.innerText || n.textContent || '').replace(/\\s+/g, '').includes(${JSON.stringify(text.replace(/\s+/g, ''))}) && !n.disabled);
    if (!el) return false;
    el.scrollIntoView({ block: 'center' });
    el.click();
    return true;
  })()`)
}
async function pressKey(key, code, vk, modifiers = 0) {
  await send('Input.dispatchKeyEvent', { type: 'keyDown', key, code, windowsVirtualKeyCode: vk, nativeVirtualKeyCode: vk, modifiers })
  await send('Input.dispatchKeyEvent', { type: 'keyUp', key, code, windowsVirtualKeyCode: vk, nativeVirtualKeyCode: vk, modifiers })
}
async function closeOnboarding() {
  const clicked = await clickByText('以后再说')
  if (clicked) await sleep(500)
}
async function uiLogin(account, password, expectPath) {
  await goto('/login', '登录以继续')
  await waitFor(`!!document.querySelector('input[placeholder="输入您的用户名"]')`, 8000)
  await setValue('input[placeholder="输入您的用户名"]', account)
  await setValue('input[placeholder="输入密码"]', password)
  await evaluate(`(() => { const b = Array.from(document.querySelectorAll('button[type="submit"]')).find(n => (n.innerText||'').trim()==='登录'); if (b) b.click(); return !!b; })()`)
  const ok = await waitFor(`location.pathname.startsWith('/app') || location.pathname.startsWith('/admin')`, 12000)
  if (!ok) return false
  await sleep(800)
  await closeOnboarding()
  return true
}
async function uiLogout() {
  await evaluate(`(() => { const b = document.querySelector('button[aria-label="账户菜单"]'); if (b) b.click(); return !!b; })()`)
  await sleep(500)
  const clicked = await clickByText('退出登录')
  if (clicked) await sleep(1200)
  return clicked
}
async function countOccurrences(text) {
  return evaluate(`(() => { const t = document.body ? document.body.innerText : ''; return t.split(${JSON.stringify(text)}).length - 1; })()`)
}

async function run() {
  /* ============ 1. 登录与工作台 ============ */
  const loggedIn = await uiLogin('final_user', 'Final@12345')
  check('CORE-01 普通用户通过登录页登录并进入工作台', loggedIn && await waitFor(`location.pathname === '/app/dashboard'`, 8000), await evaluate('location.pathname'))
  await sleep(1500)
  const dash = await bodyText()
  check('CORE-01b 工作台加载真实数据且无读取失败', dash.includes('今日') || dash.includes('学习') || dash.includes('面试'), dash.slice(0, 120))
  check('CORE-01c 工作台无“读取失败”提示', !dash.includes('读取失败'))
  await shot('01-dashboard')

  /* ============ 2. 题库与答题 ============ */
  await goto('/app/practice', 'Java 基础')
  const practiceLoaded = await hasText('开始练习', 8000) || await hasText('继续练习', 5000)
  check('CORE-02 题库列表加载真实模块', practiceLoaded && (await bodyText()).includes('Java 基础'))
  await shot('02-practice-list')
  const startClicked = await clickAnyByText('开始练习') || await clickAnyByText('继续练习')
  await waitFor(`location.pathname.includes('/app/practice/')`, 8000)
  await sleep(1200)
  const onQuestion = await waitFor(`document.querySelectorAll('input[type="radio"]').length > 0`, 10000)
  check('CORE-03a 进入答题页并加载题目与选项', startClicked && onQuestion, await evaluate('location.pathname'))
  const optionSelected = await evaluate(`(() => {
    const labels = Array.from(document.querySelectorAll('label.option-label'));
    const target = labels.find((l) => (l.innerText || '').trim().startsWith('B')) || labels[1];
    if (!target) return false;
    const input = target.querySelector('input');
    if (input) { input.click(); input.dispatchEvent(new Event('change', { bubbles: true })); }
    target.click();
    return !!input && input.checked;
  })()`)
  await sleep(400)
  const submitClicked = await clickByText('提交答案')
  const submitted = await hasText('回答错误', 10000) || await hasText('回答正确', 10000)
  const resultText = await bodyText()
  check('CORE-03b 提交答案（选 B）返回错误判定并展示解析', optionSelected && submitClicked && submitted && resultText.includes('回答错误') && resultText.includes('解析'), `selected=${optionSelected}, submit=${submitClicked}, text=${resultText.slice(0, 200)}`)
  await shot('03-practice-result')

  /* ============ 3. 错题本 ============ */
  await goto('/app/mistakes', '错题本')
  await sleep(1200)
  const mistakeText = await bodyText()
  const mistakeCards = await evaluate(`document.querySelectorAll('button').length`)
  check('CORE-04/05 错题本展示自动收录的错题', mistakeText.includes('错题本') && (mistakeText.includes('Java 基础') || mistakeText.includes('第 1 题')) && !mistakeText.includes('读取失败'), `buttons=${mistakeCards}`)
  await shot('04-mistakes')

  /* ============ 4. 创建模拟面试 ============ */
  await goto('/app/interview/setup', '面试模式')
  await clickByText('下一步：准备资料')
  await waitFor(`!!document.querySelector('#setup-job-title')`, 8000)
  await setValue('#setup-job-title', 'Java 后端开发工程师')
  await setValue('#setup-job-desc', '熟悉 Java 并发、JVM、MySQL 索引与事务、Redis 缓存一致性，具备订单系统高并发优化经验。')
  // 上传 DOCX 简历
  const doc = await send('DOM.getDocument', { depth: -1 })
  const fileNode = await send('DOM.querySelector', { nodeId: doc.root.nodeId, selector: 'input[type="file"]' })
  if (fileNode.nodeId) {
    await send('DOM.setFileInputFiles', { nodeId: fileNode.nodeId, files: [RESUME_FILE] })
  }
  const resumeUploaded = await hasText('已上传', 15000) || await hasText('final-resume', 15000)
  check('CORE-06a 简历 DOCX 上传并解析成功', !!fileNode.nodeId && resumeUploaded, `fileNode=${fileNode.nodeId}`)
  await shot('05-setup-step2')
  await clickByText('下一步：确认设置')
  await hasText('已填资料', 8000)
  await clickExactText('开始面试')
  const toPrecheck = await waitFor(`location.pathname.includes('/precheck')`, 12000)
  check('CORE-06b 创建会话进入资料预检页', toPrecheck, await evaluate('location.pathname'))
  await sleep(1200)
  await shot('06-precheck')
  const skipped = await clickByText('跳过预检，直接开始') || await clickByText('跳过等待，直接开始') || await clickByText('开始面试')
  const toChat = await waitFor(`/^\\/app\\/interview\\/\\d+$/.test(location.pathname)`, 12000)
  const sessionId = Number((await evaluate('location.pathname')).split('/').pop())
  check('CORE-06c 跳过预检进入面试对话页', skipped && toChat && sessionId > 0, `sessionId=${sessionId}`)
  const openingOk = await waitFor(`document.body.innerText.includes('第一问') || document.body.innerText.includes('面试官')`, 15000)
  await sleep(1000)
  check('CORE-07a 面试开场白加载', openingOk)
  await shot('07-chat-opening')

  /* ============ 5. SSE 多轮对话 ============ */
  const followUp = '高并发场景下的瓶颈'
  async function sendAnswer(text) {
    await waitFor(`(() => { const t = document.querySelector('textarea[aria-label="输入您的回答"]'); return t && !t.disabled; })()`, 20000)
    await evaluate(`(() => { const t = document.querySelector('textarea[aria-label="输入您的回答"]'); if (!t) return false; t.focus(); return true; })()`)
    await send('Input.insertText', { text })
    await sleep(300)
    await pressKey('Enter', 'Enter', 13)
  }
  const beforeCount = await countOccurrences(followUp)
  await sendAnswer('我负责订单中心查询链路改造，将平均响应时间从 800ms 降到 180ms，并补充了索引与缓存方案。')
  const round1Ok = await waitFor(`document.body.innerText.split(${JSON.stringify(followUp)}).length - 1 > ${beforeCount}`, 20000)
  check('CORE-07b 第 1 轮 SSE 流式回答返回点评与追问', round1Ok, `before=${beforeCount}`)
  await shot('08-chat-round1')

  await sleep(1200)
  const afterRound1 = await countOccurrences(followUp)
  await sendAnswer('我通过慢查询日志和 EXPLAIN 分析执行计划，发现联合索引顺序不合理，调整后扫描行数从 12 万降到 300 行。')
  const round2Ok = await waitFor(`document.body.innerText.split(${JSON.stringify(followUp)}).length - 1 > ${afterRound1}`, 20000)
  check('CORE-07c 第 2 轮多轮对话成功', round2Ok, `afterRound1=${afterRound1}`)
  await shot('09-chat-round2')

  const sseResponses = apiLog.filter((x) => x.url.includes('/stream-answer') && x.status === 200 && String(x.mime).includes('text/event-stream'))
  const sseAll = apiLog.filter((x) => x.url.includes('/stream-answer') && x.status === 200)
  check('CORE-07d 流式接口返回 text/event-stream', sseResponses.length >= 2, `sse=${sseResponses.length}, all200=${JSON.stringify(sseAll)}`)

  /* ============ 6. 发送失败气泡与原 requestId 重试 ============ */
  let failCount = 0
  const seenReqIds = []
  const failHandler = async (params) => {
    try {
      const { requestId, request } = params
      let body = null
      try { body = JSON.parse(request.postData || '{}') } catch { body = null }
      if (body && body.requestId) seenReqIds.push(body.requestId)
      if (failCount < 2) {
        failCount += 1
        const payload = Buffer.from(JSON.stringify({ code: 500, message: '模拟网络异常，请稍后重试', data: null }), 'utf8').toString('base64')
        await send('Fetch.fulfillRequest', {
          requestId,
          responseCode: 500,
          responseHeaders: [
            { name: 'Access-Control-Allow-Origin', value: '*' },
            { name: 'Content-Type', value: 'application/json; charset=utf-8' },
          ],
          body: payload,
        })
      } else {
        await send('Fetch.continueRequest', { requestId })
      }
    } catch (err) {
      console.error('failHandler error', err)
    }
  }
  on('Fetch.requestPaused', failHandler)
  await send('Fetch.enable', { patterns: [{ urlPattern: '*stream-answer*', requestStage: 'Request' }] })
  const beforeFailCount = await countOccurrences(followUp)
  await sendAnswer('失败重试用例：可重复提交的同一回答，验证 requestId 幂等。')
  const retryBubble = await hasText('点击重试', 20000)
  const failText = await bodyText()
  check('CORE-08a 发送失败保留用户气泡并显示重试入口', retryBubble && failText.includes('网络连接中断'), `failCount=${failCount}`)
  await shot('10-chat-send-failed')
  await sleep(800)
  await waitFor(`(() => { const b = Array.from(document.querySelectorAll('button')).find(n => (n.innerText||'').includes('点击重试')); const t = document.querySelector('textarea[aria-label="输入您的回答"]'); return b && !b.disabled && t && !t.disabled; })()`, 8000)
  const retryClicked = await clickByText('点击重试')
  const retryOk = await waitFor(`document.body.innerText.split(${JSON.stringify(followUp)}).length - 1 > ${beforeFailCount}`, 25000)
  await send('Fetch.disable')
  check('CORE-08b 点击重试成功恢复同一轮对话', retryClicked && retryOk, `retryClicked=${retryClicked}, failCount=${failCount}, reqIds=${seenReqIds.length}`)
  const sameReqId = seenReqIds.length >= 3 && new Set(seenReqIds).size === 1
  check('CORE-08c 重试复用原 requestId', sameReqId, JSON.stringify(seenReqIds))
  await shot('11-chat-after-retry')

  /* ============ 7. 结束面试与评估报告 ============ */
  await clickByText('结束面试')
  await hasText('结束并评估', 8000)
  await shot('12-end-confirm')
  await clickByText('结束并评估')
  const evaluated = await hasText('查看完整报告与对话回放', 30000)
  check('CORE-09a 结束面试后生成评估结果', evaluated)
  await shot('13-evaluation')
  const openReport = await clickByText('查看完整报告与对话回放')
  const listReached = await waitFor(`location.pathname === '/app/reports'`, 10000)
  await sleep(1500)
  const listText0 = await bodyText()
  check('CORE-09b 从评估弹窗进入面试记录列表并展示本场记录', openReport && listReached && (listText0.includes('模拟面试') || listText0.includes('平均得分')), listText0.slice(0, 160))
  const detailClicked = await evaluate(`(() => { const a = document.querySelector('article[data-session-id]'); if (!a) return false; a.click(); return true; })()`)
  const reportOk = await hasText('能力分析', 15000)
  const reportText = await bodyText()
  check('CORE-09c 报告详情展示评分与维度证据', detailClicked && reportOk && (reportText.includes('能力分析') || reportText.includes('评分')), await evaluate('location.pathname + location.search'))
  await clickByText('能力分析')
  await sleep(600)
  await shot('14-report-ability')
  await clickByText('改进计划')
  await sleep(600)
  await shot('15-report-plan')

  /* ============ 8. 历史面试记录 ============ */
  await goto('/app/reports', '')
  await sleep(1500)
  const listText = await bodyText()
  check('CORE-10 历史报告列表可查看本场记录', listText.includes('模拟面试') && !listText.includes('读取失败'), listText.slice(0, 160))
  await shot('16-reports-list')

  /* ============ 9. 简历优化 ============ */
  await goto('/app/resume-optimizer', '开始分析')
  await sleep(1000)
  await setValueByPlaceholder('上传 PDF/Word', '张三，Java 后端开发工程师，3 年经验。负责订单中心查询链路改造，平均响应时间从 800ms 降到 180ms；主导订单查询索引优化与分库分表迁移，QPS 从 1200 提升到 4500。熟悉 Java 并发、JVM 调优、MySQL 索引与事务、Redis。')
  await setValueByPlaceholder('粘贴目标岗位的 JD', '岗位要求：熟悉 Java 并发与 JVM，熟悉 MySQL 索引与事务，具备高并发系统设计经验，熟悉 Redis 缓存一致性。')
  await clickByText('开始分析')
  const resumeResult = await waitFor(`document.body.innerText.includes('开始逐段优化') || document.body.innerText.includes('综合评分')`, 30000)
  check('CORE-11a 简历优化异步任务返回结果', resumeResult, (await bodyText()).slice(0, 160))
  await shot('17-resume-result')
  if (resumeResult) {
    await clickByText('开始逐段优化')
    const optimizeOk = await waitFor(`document.body.innerText.includes('逐段优化') && document.body.innerText.includes('采纳')`, 12000)
    const adoptClicked = await clickExactText('采纳') || await clickByText('采纳')
    await sleep(1000)
    const afterAdopt = await bodyText()
    check('CORE-11b 逐段优化可采纳改写稿', optimizeOk && adoptClicked && afterAdopt.includes('已采纳'), afterAdopt.slice(0, 200))
    await shot('18-resume-adopted')
  } else {
    check('CORE-11b 逐段优化可采纳改写稿', false, 'resume result not ready')
  }

  /* ============ 10. 个人中心 ============ */
  await goto('/app/dashboard', '')
  await sleep(1200)
  await evaluate(`(() => { const b = document.querySelector('button[aria-label^="账户菜单"]'); if (b) b.click(); return !!b; })()`)
  const accountOpen = await waitFor(`!!document.querySelector('[role="menu"][aria-label="账户菜单"]')`, 6000)
  const accountText = await bodyText()
  check('CORE-12 个人中心账户菜单展示身份/学习数据', accountOpen && accountText.includes('身份') && accountText.includes('已刷题目'), accountText.slice(0, 200))
  await shot('19-account-menu')
  await pressKey('Escape', 'Escape', 27)
  await sleep(500)
  check('CORE-12b 账户菜单 ESC 可关闭', !(await evaluate(`!!document.querySelector('[role="menu"][aria-label="账户菜单"]')`)))

  /* ============ 11. 管理员题库与权限 ============ */
  const loggedOut = await uiLogout()
  check('ADMIN-01 普通用户可退出登录', loggedOut && await waitFor(`location.pathname === '/login'`, 8000), await evaluate('location.pathname'))
  const adminLoggedIn = await uiLogin('final_admin', 'Final@12345')
  check('ADMIN-02 管理员登录成功', adminLoggedIn, await evaluate('location.pathname'))
  await goto('/admin/questions', '')
  const adminQuestionsLoaded = await waitFor(`document.body.innerText.includes('搜索题干') || document.body.innerText.includes('题库')`, 12000)
  await sleep(1200)
  const adminQText = await bodyText()
  check('ADMIN-03 管理员题库页真实加载题目', adminQuestionsLoaded && (adminQText.includes('Java 基础') || adminQText.includes('共')), adminQText.slice(0, 160))
  await shot('20-admin-questions')

  const stamp = Date.now()
  const stem = `【回归测试】final-release-${stamp} 以下关于 Java 并发的说法哪项正确？`
  const created = await evaluate(`(async () => {
    const token = localStorage.getItem('im_token') || '';
    const res = await fetch('http://localhost:8084/api/admin/questions', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + token },
      body: JSON.stringify({
        moduleId: 1, type: 1, difficulty: 1, stem: ${JSON.stringify(stem)},
        analysis: '回归测试解析：线程池核心参数需结合队列与拒绝策略评估。', tags: '回归测试',
        status: 1,
        options: [ { key: 'A', text: '线程池核心参数需结合队列与拒绝策略评估', correct: true, sort: 1 }, { key: 'B', text: '线程数越多性能一定越好', correct: false, sort: 2 } ],
      }),
    });
    const json = await res.json();
    return { status: res.status, body: json };
  })()`)
  const newQuestionId = created?.body?.data?.id ?? created?.body?.data
  check('ADMIN-04 API 新建测试题成功', created?.status === 200 && !!newQuestionId, JSON.stringify(created).slice(0, 300))
  if (newQuestionId) {
    await goto('/admin/questions', '')
    await sleep(800)
    await setValue('input[placeholder="搜索题干..."]', `final-release-${stamp}`)
    await sleep(1500)
    const found = await hasText(`final-release-${stamp}`, 10000)
    await shot('21-admin-question-created')
    const deleteClicked = await evaluate(`(() => {
      const tr = Array.from(document.querySelectorAll('tr')).find((n) => (n.innerText || '').includes('final-release-${stamp}'));
      if (!tr) return false;
      const btn = Array.from(tr.querySelectorAll('button')).find((n) => (n.innerText || '').trim() === '删除');
      if (!btn) return false;
      btn.click(); return true;
    })()`)
    const confirmShown = await hasText('确认删除题目', 6000)
    const confirmed = await clickByText('确认删除')
    await sleep(1500)
    const gone = !(await hasText(`final-release-${stamp}`, 3000))
    check('ADMIN-05 管理员 UI 搜索并二次确认删除测试题', found && deleteClicked && confirmShown && confirmed && gone, `found=${found},confirm=${confirmShown},gone=${gone}`)
    await shot('22-admin-question-deleted')
  } else {
    check('ADMIN-05 管理员 UI 搜索并二次确认删除测试题', false, 'no created id')
  }

  /* ============ 12. AI 模型管理真实后端 + 前端联调 ============ */
  await goto('/admin/ai-models', '')
  const aiLoaded = await waitFor(`document.body.innerText.includes('模拟面试') && document.body.innerText.includes('简历优化') && document.body.innerText.includes('共 5 个用途')`, 15000)
  await sleep(1200)
  const aiText = await bodyText()
  check('AI-01 AI 模型管理页真实读取 5 个用途绑定', aiLoaded && !aiText.includes('读取失败') && !aiText.includes('加载失败'), `loaded=${aiLoaded}, hasReadFail=${aiText.includes('读取失败')}, hasLoadFail=${aiText.includes('加载失败')}, text=${aiText.slice(0, 400)}`)
  await shot('23-ai-bindings')

  await clickByText('服务渠道')
  await sleep(1200)
  await clickByText('新增渠道')
  await waitFor(`!!document.querySelector('#ai-channel-name')`, 8000)
  await setValue('#ai-channel-name', `回归测试渠道-${stamp}`)
  await setValue('#ai-channel-base-url', 'https://api.deepseek.com')
  await setValue('#ai-channel-key', 'sk-test-regression-fake-key')
  await sleep(300)
  await shot('24-ai-channel-drawer')
  await clickByText('保存渠道')
  const channelCreated = await waitFor(`document.body.innerText.includes('回归测试渠道-${stamp}')`, 12000)
  const toastOrList = await bodyText()
  check('AI-02 前端通过真实后端创建渠道成功', channelCreated, toastOrList.slice(0, 220))
  await shot('25-ai-channel-created')

  await clickByText('操作记录')
  await sleep(1500)
  const auditText = await bodyText()
  check('AI-03 操作记录展示真实审计日志', auditText.includes('创建') || auditText.includes('渠道'), auditText.slice(0, 200))
  await shot('26-ai-audit')

  const aiStatus = apiLog.filter((x) => x.url.includes('/api/admin/ai/'))
  const aiBad = aiStatus.filter((x) => x.status >= 400)
  check('AI-04 AI 管理页接口无 4xx/5xx', aiStatus.length >= 5 && aiBad.length === 0, JSON.stringify(aiBad.slice(0, 5)))

  return { sessionId, newQuestionId, seenReqIds }
}

let summary
try {
  summary = await run()
} catch (err) {
  check('RUN-EXCEPTION', false, err?.stack || String(err))
} finally {
  try { await evaluate(`localStorage.clear()`).catch(() => {}) } catch { /* ignore */ }
  const report = {
    base: BASE,
    ranAt: new Date().toISOString(),
    summary: summary || null,
    passed: results.filter((r) => r.ok).length,
    total: results.length,
    results,
    apiErrors: apiLog.filter((x) => x.status >= 400).slice(0, 50),
    pageExceptions: exceptions.slice(0, 20),
  }
  writeFileSync(join(OUT, 'browser-regression-report.json'), JSON.stringify(report, null, 2))
  console.log(`SUMMARY ${report.passed}/${report.total}`)
  try { chrome.kill() } catch { /* ignore */ }
  process.exit(report.passed === report.total ? 0 : 1)
}
