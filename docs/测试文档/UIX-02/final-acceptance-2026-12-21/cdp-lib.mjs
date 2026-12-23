/** UIX-02 真实后端联调脚本公共 CDP 工具（不做请求拦截，仅观察网络）。 */
import { spawn } from 'node:child_process'
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

export const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
export const FRONT = process.env.UX_FRONT || 'http://localhost:5173'
export const API = 'http://localhost:8084'
const CHROME = process.env.UX_CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe'

export function createRecorder() {
  const results = []
  function check(name, ok, detail = '') {
    results.push({ name, ok: !!ok, detail: String(detail).slice(0, 500) })
    console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${ok ? '' : ` :: ${String(detail).slice(0, 300)}`}`)
  }
  return { results, check }
}

export function apiRequest(path, options = {}) {
  const headers = { 'Content-Type': 'application/json', ...(options.headers || {}) }
  if (options.token) headers.Authorization = `Bearer ${options.token}`
  return fetch(API + path, {
    method: options.method || 'GET',
    headers,
    body: options.body ? JSON.stringify(options.body) : undefined,
  }).then(async (res) => {
    const text = await res.text()
    let json
    try { json = JSON.parse(text) } catch { json = { raw: text } }
    return { status: res.status, json }
  })
}

export async function loginViaApi(account, password) {
  const r = await apiRequest('/api/auth/login', { method: 'POST', body: { account, password } })
  return r.json?.data?.token || ''
}

export async function launchBrowser({ cdpPort, shotsDir, evidenceDir }) {
  mkdirSync(shotsDir, { recursive: true })
  mkdirSync(evidenceDir, { recursive: true })
  let chromeProc
  let ws
  let nextId = 1
  const pending = new Map()
  const events = []
  const network = []
  const consoleErrors = []
  let sessionId
  const reqMap = new Map()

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
    if (res.exceptionDetails) {
      const desc = res.exceptionDetails.exception?.description || res.exceptionDetails.text || 'evaluate failed'
      throw new Error(desc)
    }
    return res.result?.value
  }
  async function waitFor(expression, timeout = 8000) {
    const started = Date.now()
    while (Date.now() - started < timeout) {
      try {
        if (await evaluate(expression)) return true
      } catch { /* navigating */ }
      await sleep(150)
    }
    return false
  }
  async function goto(path, width = 1440, height = 900, readyText, readyTimeout = 9000) {
    await send('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile: width < 768 })
    events.length = 0
    await send('Page.navigate', { url: `${FRONT}${path}` })
    await waitEvent('Page.loadEventFired')
    await sleep(500)
    if (readyText) await waitFor(`document.body && document.body.innerText.includes(${JSON.stringify(readyText)})`, readyTimeout)
    await sleep(200)
  }
  async function shot(name, fullPage = true) {
    let clip
    if (fullPage) {
      const metrics = await send('Page.getLayoutMetrics')
      const size = metrics.cssContentSize || metrics.contentSize
      const h = Math.min(Math.max(size.height, 600), 4200)
      clip = { x: 0, y: 0, width: size.width, height: h, scale: 1 }
    }
    const { data } = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: true, ...(clip ? { clip } : {}) })
    writeFileSync(join(shotsDir, `${name}.png`), Buffer.from(data, 'base64'))
  }
  async function fill(selector, value) {
    return evaluate(`(() => {
      const el = document.querySelector(${JSON.stringify(selector)})
      if (!el) return false
      const proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype
      const setter = Object.getOwnPropertyDescriptor(proto, 'value').set
      setter.call(el, ${JSON.stringify(value)})
      el.dispatchEvent(new Event('input', { bubbles: true }))
      el.dispatchEvent(new Event('change', { bubbles: true }))
      return true
    })()`)
  }
  async function clickByText(text, selector = 'button,a,[role="tab"],label') {
    return evaluate(`(() => {
      const nodes = Array.from(document.querySelectorAll(${JSON.stringify(selector)}))
      const visible = nodes.filter((el) => {
        const r = el.getBoundingClientRect()
        return r.width > 0 && r.height > 0 && getComputedStyle(el).visibility !== 'hidden' && !el.disabled
      })
      const exact = visible.find((el) => (el.textContent || '').trim() === ${JSON.stringify(text)})
      const el = exact || visible.find((el) => (el.textContent || '').includes(${JSON.stringify(text)}))
      if (!el) return false
      el.click()
      return true
    })()`)
  }
  async function clickSelector(selector) {
    return evaluate(`(() => { const el = document.querySelector(${JSON.stringify(selector)}); if (!el) return false; el.click(); return true })()`)
  }
  async function setFileInput(selector, filePath) {
    const res = await send('Runtime.evaluate', { expression: `document.querySelector(${JSON.stringify(selector)})` })
    if (!res.result?.objectId) return false
    await send('DOM.setFileInputFiles', { files: [filePath], objectId: res.result.objectId })
    return true
  }
  const bodyText = () => evaluate('document.body.innerText')
  const since = (index) => network.slice(index)
  const findApi = (index, method, pathPart) =>
    network.slice(index).find((e) => e.method === method && e.path === pathPart) ||
    network.slice(index).find((e) => e.path.includes(pathPart))
  const formatCalls = (index) => JSON.stringify(network.slice(index).map((e) => `${e.method} ${e.path} ${e.status}`))

  async function start() {
    const profile = mkdtempSync(join(tmpdir(), 'uix02-cdp-'))
    chromeProc = spawn(CHROME, ['--headless=new', '--disable-gpu', '--no-sandbox', `--remote-debugging-port=${cdpPort}`, `--user-data-dir=${profile}`, '--no-first-run', '--hide-scrollbars', '--window-size=1440,900', 'about:blank'], { stdio: 'ignore' })
    const browserWs = await (async () => {
      for (let i = 0; i < 80; i++) {
        try {
          const res = await fetch(`http://127.0.0.1:${cdpPort}/json/version`)
          if (res.ok) return (await res.json()).webSocketDebuggerUrl
        } catch { /* retry */ }
        await sleep(250)
      }
      throw new Error('Chrome CDP 未就绪')
    })()
    ws = new WebSocket(browserWs)
    await new Promise((resolvePromise, reject) => { ws.addEventListener('open', resolvePromise); ws.addEventListener('error', reject) })
    ws.addEventListener('message', (ev) => {
      const msg = JSON.parse(ev.data)
      if (msg.id && pending.has(msg.id)) {
        const { resolve: r, reject } = pending.get(msg.id)
        pending.delete(msg.id)
        if (msg.error) reject(new Error(msg.error.message))
        else r(msg.result)
        return
      }
      if (msg.method === 'Network.requestWillBeSent') {
        const url = msg.params.request.url
        if (url.startsWith(API + '/api/') || url.startsWith(FRONT + '/api/')) {
          const path = url.replace(API, '').replace(FRONT, '').split('?')[0]
          reqMap.set(msg.params.requestId, { method: msg.params.request.method, path })
        }
      }
      if (msg.method === 'Network.responseReceived') {
        const req = reqMap.get(msg.params.requestId)
        if (req) {
          network.push({ ...req, status: msg.params.response.status, contentType: msg.params.response.mimeType })
          reqMap.delete(msg.params.requestId)
        }
      }
      if (msg.method === 'Network.loadingFailed') {
        const req = reqMap.get(msg.params.requestId)
        if (req) {
          network.push({ ...req, status: 0, error: msg.params.errorText })
          reqMap.delete(msg.params.requestId)
        }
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
    await send('DOM.enable')
    // 清空 index.html 之外的旧版缓存可能干扰，每次运行从干净 localStorage 开始
    await evaluate('try { localStorage.clear() } catch (e) {}')
  }
  function close() {
    try { ws?.close() } catch { /* ignore */ }
    try { chromeProc?.kill() } catch { /* ignore */ }
  }
  function dumpEvidence(prefix, extra = {}) {
    writeFileSync(join(evidenceDir, `${prefix}-api-log.json`), JSON.stringify(network, null, 2))
    writeFileSync(join(evidenceDir, `${prefix}-console-errors.json`), JSON.stringify(consoleErrors, null, 2))
    return extra
  }
  return {
    start, close, send, evaluate, waitFor, goto, shot, fill, clickByText, clickSelector, setFileInput,
    bodyText, since, findApi, formatCalls, dumpEvidence,
    get network() { return network }, get consoleErrors() { return consoleErrors },
  }
}
