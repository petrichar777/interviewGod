/**
 * UIX-02 独立验收：报告详情（CORE-08/09）、N02 跨场次竞态、F03 部分失败注入、PDF 导出（PDF-01~05 UI 下载）。
 * 使用 uix02_user（隔离合成场次 500110/500111/500112/500113 的归属用户），真实后端 + 真实前端。
 * 故障注入仅通过 Chrome CDP Fetch 拦截本地测试请求，不修改共享服务。
 */
import { spawn } from 'node:child_process'
import { mkdirSync, mkdtempSync, writeFileSync, readdirSync, existsSync, rmSync, statSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const PORT = 5173
const API = 'http://localhost:8084'
const CDP_PORT = Number(process.env.UX_CDP_PORT || 9351)
const CHROME = process.env.UX_CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const shotsDir = join(here, 'screenshots')
const evidenceDir = join(here, 'evidence')
const downloadsDir = join(here, 'downloads', 'ui')
mkdirSync(shotsDir, { recursive: true })
mkdirSync(evidenceDir, { recursive: true })
rmSync(downloadsDir, { recursive: true, force: true })
mkdirSync(downloadsDir, { recursive: true })
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
const USER = { account: 'uix02_user', password: process.env.UX_TEST_PASSWORD || '' }

const results = []
const check = (name, ok, detail = '') => {
  results.push({ name, ok: !!ok, detail: String(detail).slice(0, 600) })
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${ok ? '' : ` :: ${String(detail).slice(0, 300)}`}`)
}

let chromeProc, ws, sessionId
let nextId = 1
const pending = new Map()
const events = []
const network = []
const consoleErrors = []
const reqMap = new Map()
// Fetch 拦截状态
let fetchRule = null // { pattern, mode, paused: [] }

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
      if (hit >= 0) {
        const [ev] = events.splice(hit, 1)
        return resolvePromise(ev.params)
      }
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
async function goto(path, readyText, timeout = 9000) {
  events.length = 0
  await send('Page.navigate', { url: `http://localhost:${PORT}${path}` })
  await waitEvent('Page.loadEventFired')
  await sleep(400)
  if (readyText) await waitFor(`document.body && document.body.innerText.includes(${JSON.stringify(readyText)})`, timeout)
  await sleep(200)
}
async function shot(name, fullPage = true) {
  let clip
  if (fullPage) {
    const metrics = await send('Page.getLayoutMetrics')
    const size = metrics.cssContentSize || metrics.contentSize
    clip = { x: 0, y: 0, width: size.width, height: Math.min(Math.max(size.height, 600), 4200), scale: 1 }
  }
  const { data } = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: true, ...(clip ? { clip } : {}) })
  writeFileSync(join(shotsDir, `${name}.png`), Buffer.from(data, 'base64'))
}
const bodyText = () => evaluate('document.body.innerText')
async function clickByText(text, selector = 'button,a,[role="tab"],label') {
  return evaluate(`(() => {
    const nodes = Array.from(document.querySelectorAll(${JSON.stringify(selector)}))
    const visible = nodes.filter((el) => { const r = el.getBoundingClientRect(); return r.width > 0 && r.height > 0 && !el.disabled && getComputedStyle(el).visibility !== 'hidden' })
    const exact = visible.find((el) => (el.textContent || '').trim() === ${JSON.stringify(text)})
    const el = exact || visible.find((el) => (el.textContent || '').includes(${JSON.stringify(text)}))
    if (!el) return false
    el.click(); return true
  })()`)
}
async function fill(selector, value) {
  return evaluate(`(() => {
    const el = document.querySelector(${JSON.stringify(selector)})
    if (!el) return false
    const proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype
    Object.getOwnPropertyDescriptor(proto, 'value').set.call(el, ${JSON.stringify(value)})
    el.dispatchEvent(new Event('input', { bubbles: true }))
    el.dispatchEvent(new Event('change', { bubbles: true }))
    return true
  })()`)
}
async function loginUi(account, password) {
  await goto('/login', '登录')
  await fill('input[placeholder="输入您的用户名"]', account)
  await fill('input[placeholder="输入密码"]', password)
  await evaluate(`document.querySelector('button[type="submit"]').click()`)
  return waitFor(`location.pathname.startsWith('/app/')`, 9000)
}

async function enableFetch(pattern, mode) {
  fetchRule = { pattern, mode, paused: [] }
  await send('Fetch.enable', { patterns: [{ urlPattern: pattern, requestStage: 'Request' }] })
}
async function disableFetch() {
  fetchRule = null
  await send('Fetch.disable').catch(() => {})
}
function releasePaused(rule) {
  const items = [...rule.paused]
  rule.paused.length = 0
  return items
}

async function waitFile(dir, prefix, timeout = 15000) {
  const started = Date.now()
  let lastSize = -1
  while (Date.now() - started < timeout) {
    const files = existsSync(dir) ? readdirSync(dir).filter((f) => f.startsWith(prefix) && f.endsWith('.pdf')) : []
    if (files.length) {
      const p = join(dir, files[0])
      const { size } = statSync(p)
      if (size > 0 && size === lastSize) return p
      lastSize = size
    }
    await sleep(300)
  }
  return ''
}

async function main() {
  const profile = mkdtempSync(join(tmpdir(), 'uixacc-report-'))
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
  ws.addEventListener('message', async (ev) => {
    const msg = JSON.parse(ev.data)
    if (msg.id && pending.has(msg.id)) {
      const { resolve: r, reject } = pending.get(msg.id)
      pending.delete(msg.id)
      if (msg.error) reject(new Error(msg.error.message)); else r(msg.result)
      return
    }
    if (msg.method === 'Fetch.requestPaused') {
      const { requestId, request } = msg.params
      const rule = fetchRule
      if (rule && request.url.includes(rule.pattern.replace(/\*/g, '')) && rule.mode === 'hold') {
        rule.paused.push(requestId)
        return
      }
      if (rule && request.url.includes(rule.pattern.replace(/\*/g, '')) && rule.mode === 'fail-once') {
        if (!rule.failedOnce) {
          rule.failedOnce = true
          send('Fetch.fulfillRequest', {
            requestId,
            responseCode: 500,
            responseHeaders: [{ name: 'Content-Type', value: 'application/json;charset=UTF-8' }],
            body: Buffer.from(JSON.stringify({ code: 500, data: null, message: '注入的回放读取失败（仅测试环境）' }), 'utf8').toString('base64'),
          }).catch(() => {})
          return
        }
      }
      send('Fetch.continueRequest', { requestId }).catch(() => {})
      return
    }
    if (msg.method === 'Network.requestWillBeSent') {
      const url = msg.params.request.url
      if (url.startsWith(API + '/api/') || url.startsWith(`http://localhost:${PORT}/api/`)) {
        const path = url.replace(API, '').replace(`http://localhost:${PORT}`, '').split('?')[0]
        reqMap.set(msg.params.requestId, { method: msg.params.request.method, path, url })
      }
    }
    if (msg.method === 'Network.responseReceived') {
      const req = reqMap.get(msg.params.requestId)
      if (req) { network.push({ ...req, status: msg.params.response.status }); reqMap.delete(msg.params.requestId) }
    }
    if (msg.method === 'Network.loadingFailed') {
      const req = reqMap.get(msg.params.requestId)
      if (req) { network.push({ ...req, status: 0, error: msg.params.errorText }); reqMap.delete(msg.params.requestId) }
    }
    if (msg.method === 'Runtime.exceptionThrown') consoleErrors.push(msg.params.exceptionDetails?.exception?.description || msg.params.exceptionDetails?.text || 'exception')
    if (msg.method === 'Runtime.consoleAPICalled' && msg.params.type === 'error') consoleErrors.push(msg.params.args?.map((a) => a.value || a.description || '').join(' '))
    if (msg.method) events.push({ method: msg.method, params: msg.params })
  })
  const { targetId } = await send('Target.createTarget', { url: 'about:blank' }, undefined)
  const attached = await send('Target.attachToTarget', { targetId, flatten: true }, undefined)
  sessionId = attached.sessionId
  await send('Page.enable')
  await send('Runtime.enable')
  await send('Network.enable')
  await send('DOM.enable')
  await send('Page.setDownloadBehavior', { behavior: 'allow', downloadPath: downloadsDir })
  await evaluate('try { localStorage.clear() } catch (e) {}')

  const logged = await loginUi(USER.account, USER.password)
  check('前置：uix02_user UI 登录成功', logged, await evaluate('location.pathname'))

  // ───────── CORE-08 报告详情（完整评分 500111） ─────────
  let idx = network.length
  await goto('/app/reports?sessionId=500111&mode=comprehensive', '综合评估')
  await waitFor(`document.body.innerText.includes('面试回放') && document.body.innerText.includes('改进计划')`, 10000)
  await sleep(800)
  const t111 = await bodyText()
  check('CORE-08：500111 报告详情真实加载且含四标签', network.slice(idx).some((e) => e.method === 'GET' && e.path === '/api/interviews/reports/500111' && e.status === 200) && ['综合评估', '能力分析', '面试回放', '改进计划'].every((k) => t111.includes(k)), t111.slice(0, 200))
  check('CORE-08：报告分数/评价与场次一致（64 分）且无加载失败', /64\s*分|64\s*\/\s*100/.test(t111) && !t111.includes('报告加载失败') && !t111.includes('获取报告详情失败'), t111.slice(0, 300))
  check('CORE-08：展示评分口径/证据/亮点/改进方向', (t111.includes('评分') || t111.includes('维度')) && (t111.includes('亮点') || t111.includes('优势')) && t111.includes('改进'), t111.slice(0, 300))
  await shot('acc-50-report-500111-overview-1440')
  for (const [tab, label] of [['能力分析', '能力分析'], ['面试回放', '面试回放'], ['改进计划', '改进计划']]) {
    const clicked = await clickByText(tab, '[role="tab"],button')
    await sleep(900)
    const panelVisible = await evaluate(`!!document.querySelector('[role="tabpanel"][aria-label=' + JSON.stringify(${JSON.stringify(label)}) + ']')`)
    check(`CORE-08：${tab} 标签可切换并展示对应面板`, clicked && panelVisible)
    if (tab === '面试回放') await shot('acc-51-report-500111-replay-1440')
    if (tab === '改进计划') await shot('acc-52-report-500111-plan-1440')
  }

  // ───────── 500112 空维度报告：UI 显示证据不足，不伪造 0 分 ─────────
  await goto('/app/reports?sessionId=500112&mode=comprehensive', '综合评估')
  await sleep(1200)
  await clickByText('能力分析', '[role="tab"],button')
  await sleep(1000)
  const t112 = await bodyText()
  check('PDF-02(UI)：500112 报告能力分析空维度展示证据不足且不伪造 0 分', t112.includes('证据不足') && !/技术深度\s*0\s*\/\s*20/.test(t112.replace(/\s+/g, ' ')) && !t112.includes('报告加载失败'), t112.slice(600, 1400))
  await shot('acc-53-report-500112-1440')

  // ───────── PDF 导出（浏览器真实下载 + 打开校验） ─────────
  idx = network.length
  const export112 = await clickByText('导出 PDF')
  const pdf112 = await waitFile(downloadsDir, 'interview-report-500112', 20000)
  check('PDF-02：UI 导出 500112 触发真实 PDF 请求 200', export112 && network.slice(idx).some((e) => e.method === 'GET' && e.path === '/api/interviews/reports/500112/pdf' && e.status === 200), JSON.stringify(network.slice(idx).map((e) => `${e.method} ${e.path} ${e.status}`)))
  check('PDF-05：浏览器真实下载 500112 PDF 文件', !!pdf112, pdf112)
  if (pdf112) writeFileSync(join(evidenceDir, 'ui-download-500112.pdf.info.json'), JSON.stringify({ file: 'interview-report-500112.pdf', bytes: statSync(pdf112).size }, null, 2))

  await goto('/app/reports?sessionId=500111&mode=comprehensive', '综合评估')
  await sleep(900)
  idx = network.length
  const export111 = await clickByText('导出 PDF')
  const pdf111 = await waitFile(downloadsDir, 'interview-report-500111', 20000)
  check('PDF-01：UI 导出 500111 触发真实 PDF 请求 200 且浏览器下载成功', export111 && network.slice(idx).some((e) => e.method === 'GET' && e.path === '/api/interviews/reports/500111/pdf' && e.status === 200) && !!pdf111, `file=${pdf111}`)

  // ───────── CORE-09 历史列表→详情→返回；未评估旧场次；跨场次 ─────────
  await goto('/app/reports', '面试记录')
  await sleep(1400)
  const listText = await bodyText()
  check('CORE-09：历史报告列表真实加载且包含合成场次', network.some((e) => e.method === 'GET' && e.path === '/api/interviews/reports' && e.status === 200) && (listText.includes('Java 后端工程师') || listText.includes('模拟面试')), listText.slice(0, 300))
  const opened = await evaluate(`(() => {
    const nodes = Array.from(document.querySelectorAll('button,a,article')).filter((el) => (el.textContent || '').includes('Java 后端工程师'))
    const target = nodes.find((el) => el.tagName === 'BUTTON' || el.tagName === 'A') || nodes[0]
    if (!target) return false
    target.click(); return true
  })()`)
  await sleep(1500)
  const detailUrl = await evaluate('location.pathname + location.search')
  check('CORE-09：列表进入报告详情（URL 带会话参数）', opened && (detailUrl.includes('sessionId=') || /\/app\/reports\/\d+/.test(detailUrl)) && (await bodyText()).includes('综合评估'), detailUrl)
  await evaluate('history.back()')
  await sleep(1200)
  check('CORE-09：详情返回列表保留记录', (await evaluate('location.pathname')) === '/app/reports' && (await bodyText()).includes('面试记录'), await evaluate('location.pathname'))
  await goto('/app/reports?sessionId=500110', '')
  await sleep(1500)
  const oldText = await bodyText()
  check('CORE-09：未评估旧场次 500110 明确无报告且不串用 500111/500112 数据', (oldText.includes('尚未生成评估报告') || oldText.includes('未生成评估报告') || oldText.includes('本场面试尚未生成')) && !/64\s*分|64\s*\/\s*100/.test(oldText), oldText.slice(0, 300))
  await shot('acc-54-report-500110-unevaluated-1440')

  // ───────── N02 跨场次竞态（真实后端 + 拦截延迟旧响应） ─────────
  await goto('/app/reports?sessionId=500110', '')
  await sleep(1000)
  await enableFetch('*api/interviews/reports/500111*', 'hold')
  events.length = 0
  await send('Page.navigate', { url: `http://localhost:${PORT}/app/reports?sessionId=500111&mode=comprehensive` })
  await waitEvent('Page.loadEventFired')
  // 等待旧请求被挂起
  let held = 0
  for (let i = 0; i < 60; i++) { held = fetchRule.paused.length; if (held > 0) break; await sleep(100) }
  const pausedRule = fetchRule
  // 快速切到未评估场次 500110
  await send('Page.navigate', { url: `http://localhost:${PORT}/app/reports?sessionId=500110` })
  await waitEvent('Page.loadEventFired')
  await sleep(1200)
  // 释放迟到旧响应
  for (const requestId of releasePaused(pausedRule)) send('Fetch.continueRequest', { requestId }).catch(() => {})
  await disableFetch()
  await sleep(1800)
  const n02State = await evaluate(`({ url: location.pathname + location.search, text: document.body.innerText })`)
  check('REG-05(N02)：完整场次 500111 迟到响应不覆盖当前 500110 未评估视图', held > 0 && n02State.url.includes('sessionId=500110') && (n02State.text.includes('尚未生成评估报告') || n02State.text.includes('未生成评估报告')) && !/64\s*分|64\s*\/\s*100/.test(n02State.text), `held=${held} url=${n02State.url} text=${n02State.text.slice(0, 200)}`)
  await shot('acc-55-report-n02-stale-response-1440')

  // ───────── F03 部分失败注入：messages 接口首次 500，报告主体可读且可单独重试 ─────────
  await goto('/app/reports?sessionId=500110', '')
  await sleep(700)
  idx = network.length
  await enableFetch('*api/interviews/sessions/500111/messages*', 'fail-once')
  await goto('/app/reports?sessionId=500111&mode=comprehensive', '综合评估')
  await sleep(2000)
  const f03Text1 = await bodyText()
  await shot('acc-56-report-f03-messages-failed-1440')
  const ruleF03 = fetchRule
  await disableFetch()
  const reportCalls1 = network.slice(idx).filter((e) => e.method === 'GET' && e.path === '/api/interviews/reports/500111').length
  const evalPosts = network.slice(idx).filter((e) => e.method === 'POST' && e.path.includes('/evaluate')).length
  check('REG-04(F03)：独立数据源 messages 首次失败(注入 500)时报告主体仍可读且分数真实', !!ruleF03.failedOnce && /64\s*分|64\s*\/\s*100/.test(f03Text1) && !f03Text1.includes('报告加载失败') && !/0\s*分/.test(f03Text1.replace(/0\s*\/\s*20/g, '')), f03Text1.slice(0, 300))
  check('REG-04(F03)：失败区明确提示并可单独重试（重试回放）', f03Text1.includes('重试回放') && f03Text1.includes('对话记录读取失败') && (f03Text1.includes('回放暂不可用') || f03Text1.includes('作答轮次')), f03Text1.slice(0, 500))
  check('REG-04(F03)：失败时轮次口径明确（改用记录列表口径或未知，不伪造 0 轮）', !/作答\s*0\s*轮/.test(f03Text1), f03Text1.slice(0, 500))
  check('REG-04(F03)：未触发整场重复评估且报告详情请求不重复堆叠', evalPosts === 0 && reportCalls1 === 1, `reportCalls=${reportCalls1} evalPosts=${evalPosts} calls=${JSON.stringify(network.slice(idx).map((e) => `${e.method} ${e.path} ${e.status}`))}`)
  // 点击重试回放 → 真实重试成功
  const retried = await clickByText('重试回放')
  await sleep(2000)
  const f03Text2 = await bodyText()
  check('REG-04(F03)：单独重试回放成功恢复，报告主体不受影响', retried && !f03Text2.includes('重试回放') && network.slice(idx).filter((e) => e.method === 'GET' && e.path === '/api/interviews/sessions/500111/messages').length >= 2, `retried=${retried} msgsCalls=${network.slice(idx).filter((e) => e.path === '/api/interviews/sessions/500111/messages').map((e) => e.status)}`)
  await shot('acc-57-report-f03-messages-recovered-1440')

  const apiLog = network.map((e) => `${e.method} ${e.path} -> ${e.status}${e.error ? ' ' + e.error : ''}`)
  writeFileSync(join(evidenceDir, 'report-pdf-api-log.json'), JSON.stringify(network, null, 2))
  writeFileSync(join(evidenceDir, 'report-pdf-report.json'), JSON.stringify({
    generatedAt: new Date().toISOString(),
    mode: 'Vite dev + 真实后端 8084 + 真实 Chrome CDP；F03/N02 使用 CDP Fetch 拦截注入延迟/错误（仅本地测试环境）',
    total: results.length, passed: results.filter((r) => r.ok).length, results, apiCalls: apiLog.length, consoleErrors,
  }, null, 2))
  console.log(`\nSUMMARY ${results.filter((r) => r.ok).length}/${results.length} passed; apiCalls=${apiLog.length}; consoleErrors=${consoleErrors.length}`)
  if (consoleErrors.length) console.log('consoleErrors sample:', consoleErrors.slice(0, 5).join('\n'))
}

main().catch((err) => { console.error('FATAL', err); process.exitCode = 1 }).finally(() => {
  try { ws?.close() } catch { /* ignore */ }
  try { chromeProc?.kill() } catch { /* ignore */ }
})
