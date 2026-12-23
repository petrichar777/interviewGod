/**
 * UIX-01-B 原型自动化检查（只读原型，不触碰 Front 业务源码）。
 *
 * 通过 Chrome DevTools Protocol 在 320 / 390 / 768 / 1024 / 1440 视口下逐页逐状态检查：
 *  1. 无横向溢出（scrollWidth <= innerWidth）；
 *  2. 无可见元素超出视口右边界（排除装饰性模糊背景）；
 *  3. 布局契约：focus（面试对话）无侧栏/底栏；workspace（配置/预检/记录）与 studio（报告/简历）桌面显示侧栏、窄屏显示底部导航；
 *  5. 对话页 h-dvh 布局：输入区在视口内可见；
 *  6. 关键交互可点：报告四标签切换 + 证据跳转、简历逐段采纳/撤回、配置步骤切换。
 *
 * 用法：node docs/UI/UIX-01-B/check-prototype.mjs
 */
import { spawn } from 'node:child_process'
import { mkdtempSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { dirname, join } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const chrome = process.env.CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const PORT = 9333
const profile = mkdtempSync(join(tmpdir(), 'uix-b-cdp-'))

const WIDTHS = [320, 390, 768, 1024, 1440]
const CASES = [
  { page: 'setup', states: ['step1', 'step2-comp', 'step2-errors', 'step2-algo', 'step3', 'quota-empty'] },
  { page: 'precheck', states: ['ready', 'pending', 'degraded'] },
  { page: 'chat', states: ['qa', 'training', 'reverse-qa', 'ended', 'aux'] },
  { page: 'reports', states: ['list', 'filtered-algo', 'loading', 'empty', 'error'] },
  { page: 'report-detail', states: ['overview', 'ability', 'evidence-jump', 'plan', 'degraded', 'unevaluated'] },
  { page: 'resume', states: ['prepare', 'analyzing', 'overview', 'jd', 'optimize', 'history'] }
]

const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

function pageUrl(page, state) {
  const file = join(here, 'pages', `${page}.html`)
  return `${pathToFileURL(file).href}?state=${encodeURIComponent(state)}&demo=0`
}

async function waitForEndpoint() {
  for (let i = 0; i < 60; i++) {
    try {
      const res = await fetch(`http://127.0.0.1:${PORT}/json/version`)
      if (res.ok) return (await res.json()).webSocketDebuggerUrl
    } catch {
      /* retry */
    }
    await sleep(250)
  }
  throw new Error('Chrome CDP 未就绪')
}

const proc = spawn(
  chrome,
  [
    '--headless=new',
    '--disable-gpu',
    '--no-sandbox',
    `--remote-debugging-port=${PORT}`,
    `--user-data-dir=${profile}`,
    '--no-first-run',
    'about:blank'
  ],
  { stdio: 'ignore' }
)

let ws
let nextId = 1
const pending = new Map()
const events = []

function send(method, params = {}, sessionId) {
  const id = nextId++
  return new Promise((resolve, reject) => {
    pending.set(id, { resolve, reject })
    ws.send(JSON.stringify({ id, method, params, sessionId }))
  })
}

function waitEvent(method, sessionId, timeout = 8000) {
  return new Promise((resolve, reject) => {
    const started = Date.now()
    const tick = () => {
      const hit = events.findIndex((e) => e.method === method && e.sessionId === sessionId)
      if (hit >= 0) {
        const [ev] = events.splice(hit, 1)
        return resolve(ev.params)
      }
      if (Date.now() - started > timeout) return reject(new Error(`timeout waiting ${method}`))
      setTimeout(tick, 30)
    }
    tick()
  })
}

async function evaluate(sessionId, expression) {
  const res = await send(
    'Runtime.evaluate',
    { expression, returnByValue: true, awaitPromise: true },
    sessionId
  )
  if (res.exceptionDetails) throw new Error(res.exceptionDetails.text || 'evaluate failed')
  return res.result.value
}

async function openPage(width, url) {
  const { targetId } = await send('Target.createTarget', { url: 'about:blank' })
  const { sessionId } = await send('Target.attachToTarget', { targetId, flatten: true })
  await send('Page.enable', {}, sessionId)
  await send('Runtime.enable', {}, sessionId)
  await send(
    'Emulation.setDeviceMetricsOverride',
    { width, height: 900, deviceScaleFactor: 1, mobile: width < 768 },
    sessionId
  )
  await send('Page.navigate', { url }, sessionId)
  await waitEvent('Page.loadEventFired', sessionId)
  await sleep(350)
  return { targetId, sessionId }
}

async function closePage(targetId) {
  await send('Target.closeTarget', { targetId })
}

const MEASURE = `(() => {
  const vw = window.innerWidth;
  const doc = document.documentElement;
  const overflowX = doc.scrollWidth - vw;
  const offenders = [];
  const skipSel = '.bg-blobs, .bg-blobs *, .demo-bar, .chart-tip';
  document.querySelectorAll('body *').forEach((el) => {
    if (el.closest(skipSel)) return;
    const cs = getComputedStyle(el);
    if (cs.display === 'none' || cs.visibility === 'hidden' || parseFloat(cs.opacity) === 0) return;
    if (el.closest('.mask:not(.open), .drawer:not(.open), .sheet:not(.open), .drawer-mask:not(.open), .sheet-mask:not(.open)')) return;
    const r = el.getBoundingClientRect();
    if (r.width === 0 || r.height === 0) return;
    if (r.right > vw + 1.5 || r.left < -1.5) {
      offenders.push({ tag: el.tagName.toLowerCase(), cls: (el.className && el.className.toString().slice(0, 60)) || '', left: Math.round(r.left), right: Math.round(r.right), text: (el.textContent || '').trim().slice(0, 24) });
    }
  });
  const sidebarVisible = (() => { const s = document.querySelector('.sidebar'); return !!(s && getComputedStyle(s).display !== 'none'); })();
  const bottomNavVisible = (() => { const n = document.querySelector('.bottom-nav'); return !!(n && getComputedStyle(n).display !== 'none'); })();
  const footer = document.querySelector('.chat-footer');
  const footerInfo = footer ? (() => { const r = footer.getBoundingClientRect(); return { bottom: Math.round(r.bottom), vh: window.innerHeight, inView: r.bottom <= window.innerHeight + 1 && r.top >= 0 }; })() : null;
  return { vw, overflowX, offenders: offenders.slice(0, 6), offenderCount: offenders.length, sidebarVisible, bottomNavVisible, footer: footerInfo };
})()`

const failures = []
const summary = []

async function runCase(page, state, width) {
  const { targetId, sessionId } = await openPage(width, pageUrl(page, state))
  try {
    const m = await evaluate(sessionId, MEASURE)
    const problems = []
    if (m.overflowX > 1) problems.push(`横向溢出 ${m.overflowX}px`)
    if (m.offenderCount > 0) {
      problems.push(
        `越界元素 ${m.offenderCount} 个: ` +
          m.offenders.map((o) => `${o.tag}.${o.cls}[${o.left}→${o.right}]"${o.text}"`).join(' ; ')
      )
    }
    if (width < 1024 && m.sidebarVisible) problems.push('窄屏仍显示侧栏')
    const isFocus = page === 'chat'
    if (isFocus) {
      if (m.sidebarVisible) problems.push('focus 页显示了侧栏')
      if (m.bottomNavVisible) problems.push('focus 页显示了底部导航')
    } else if (width >= 1024) {
      if (!m.sidebarVisible) problems.push('桌面 workspace/studio 应显示侧栏')
      if (m.bottomNavVisible) problems.push('桌面不应显示底部导航')
    } else {
      if (!m.bottomNavVisible) problems.push('窄屏 workspace/studio 应显示底部导航')
    }
    if (page === 'chat' && m.footer && !m.footer.inView) problems.push(`输入区不在视口内 bottom=${m.footer.bottom} vh=${m.footer.vh}`)
    summary.push({ page, state, width, ok: problems.length === 0 })
    if (problems.length) failures.push({ page, state, width, problems })
  } finally {
    await closePage(targetId)
  }
}

async function runInteractions() {
  const results = []

  // 1) 报告：维度证据 -> 回放高亮
  {
    const { targetId, sessionId } = await openPage(1024, pageUrl('report-detail', 'ability'))
    try {
      const r = await evaluate(
        sessionId,
        `(() => {
          const btn = document.querySelector('#tab-ability [data-jump="2"]');
          if (!btn) return { ok: false, why: 'missing evidence chip' };
          btn.click();
          const replay = document.querySelector('#tab-replay');
          const hl = document.querySelectorAll('#replay-list .msg-highlight').length;
          const active = document.querySelector('.view-tabs button.on')?.getAttribute('data-tab');
          return { ok: replay && !replay.classList.contains('hidden') && hl > 0 && active === 'replay', hl, active };
        })()`
      )
      results.push({ name: '报告·证据锚点跳转回放', ok: !!r.ok, detail: JSON.stringify(r) })
    } finally {
      await closePage(targetId)
    }
  }

  // 2) 简历：采纳 -> 计数变化 -> 撤回
  {
    const { targetId, sessionId } = await openPage(1280, pageUrl('resume', 'optimize'))
    try {
      const r = await evaluate(
        sessionId,
        `(() => {
          const before = document.querySelector('#cnt-adopted').textContent;
          const adopt = document.querySelector('#opt-detail [data-act="adopted"]');
          if (!adopt) return { ok: false, why: 'missing adopt button' };
          adopt.click();
          const after = document.querySelector('#cnt-adopted').textContent;
          const badge = document.querySelector('#sec-items .sec-item.on .chip:last-child')?.textContent;
          const undo = document.querySelector('#opt-detail [data-act="pending"]');
          undo.click();
          const back = document.querySelector('#cnt-adopted').textContent;
          return { ok: before === '已采纳 1' && after === '已采纳 2' && badge === '已采纳' && back === '已采纳 1', before, after, badge, back };
        })()`
      )
      results.push({ name: '简历·逐段采纳与撤回', ok: !!r.ok, detail: JSON.stringify(r) })
    } finally {
      await closePage(targetId)
    }
  }

  // 3) 简历：历史抽屉打开与对比默认状态
  {
    const { targetId, sessionId } = await openPage(390, pageUrl('resume', 'prepare'))
    try {
      const r = await evaluate(
        sessionId,
        `(() => {
          document.querySelector('#history-btn').click();
          const open = document.querySelector('#drawer').classList.contains('open');
          const rows = [...document.querySelectorAll('#hist-compare .compare-row')].filter((x) => getComputedStyle(x).display !== 'none').length;
          return { ok: open && rows === 4, open, rows };
        })()`
      )
      results.push({ name: '简历·移动端历史抽屉与维度对比', ok: !!r.ok, detail: JSON.stringify(r) })
    } finally {
      await closePage(targetId)
    }
  }

  // 4) 配置：步骤切换保留输入
  {
    const { targetId, sessionId } = await openPage(1024, pageUrl('setup', 'step1'))
    try {
      const r = await evaluate(
        sessionId,
        `(() => {
          document.querySelector('[data-set="step2-comp"]').click();
          const step2Visible = !document.querySelector('#panel-data').classList.contains('hidden');
          const title = document.querySelector('#job-title').value;
          document.querySelector('#panel-data [data-set="step3"]').click();
          const step3Visible = !document.querySelector('#panel-confirm').classList.contains('hidden');
          const summary = document.querySelector('#panel-confirm .summary-list').textContent.includes('Java 后端开发工程师');
          return { ok: step2Visible && step3Visible && summary && title.length > 0, step2Visible, step3Visible, summary };
        })()`
      )
      results.push({ name: '配置·步骤切换与确认摘要', ok: !!r.ok, detail: JSON.stringify(r) })
    } finally {
      await closePage(targetId)
    }
  }

  // 5) 对话：点评折叠展开
  {
    const { targetId, sessionId } = await openPage(390, pageUrl('chat', 'qa'))
    try {
      const r = await evaluate(
        sessionId,
        `(() => {
          const body = document.querySelector('#review-body-1');
          const beforeHidden = body.classList.contains('hidden');
          document.querySelector('#review-toggle').click();
          const afterHidden = body.classList.contains('hidden');
          const label = document.querySelector('#review-toggle-text').textContent;
          return { ok: beforeHidden && !afterHidden && label === '收起', beforeHidden, afterHidden, label };
        })()`
      )
      results.push({ name: '对话·逐轮点评默认收起可展开', ok: !!r.ok, detail: JSON.stringify(r) })
    } finally {
      await closePage(targetId)
    }
  }

  return results
}

try {
  const browserWs = await waitForEndpoint()
  ws = new WebSocket(browserWs)
  await new Promise((resolve, reject) => {
    ws.addEventListener('open', resolve)
    ws.addEventListener('error', reject)
  })
  ws.addEventListener('message', (ev) => {
    const msg = JSON.parse(ev.data)
    if (msg.id && pending.has(msg.id)) {
      const { resolve, reject } = pending.get(msg.id)
      pending.delete(msg.id)
      if (msg.error) reject(new Error(msg.error.message))
      else resolve(msg.result)
    } else if (msg.method) {
      events.push({ method: msg.method, sessionId: msg.sessionId, params: msg.params })
    }
  })

  for (const c of CASES) {
    for (const st of c.states) {
      for (const w of WIDTHS) {
        await runCase(c.page, st, w)
      }
    }
  }
  const interactions = await runInteractions()

  const total = summary.length
  const passed = summary.filter((s) => s.ok).length
  const report = { total, passed, failed: failures.length, failures, interactions, generatedAt: new Date().toISOString() }
  writeFileSync(join(here, 'screenshots', 'auto-check-report.json'), JSON.stringify(report, null, 2))
  console.log(`检查完成：${passed}/${total} 通过；交互 ${interactions.filter((i) => i.ok).length}/${interactions.length} 通过`)
  failures.slice(0, 20).forEach((f) => console.log('FAIL', f.page, f.state, f.width + 'px', '->', f.problems.join(' | ')))
  interactions.forEach((i) => console.log(i.ok ? 'PASS' : 'FAIL', i.name, i.detail))
  if (failures.length || interactions.some((i) => !i.ok)) process.exitCode = 1
} finally {
  try {
    ws && ws.close()
  } catch {
    /* ignore */
  }
  proc.kill()
}
