/** UIX-02 补充验证：简历历史版本抽屉 + 刷新后任务恢复（不触发新模型调用）。 */
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { writeFileSync } from 'node:fs'
import { createRecorder, launchBrowser, sleep, apiRequest, loginViaApi } from './cdp-lib.mjs'

const here = dirname(fileURLToPath(import.meta.url))
const shotsDir = join(here, 'screenshots')
const evidenceDir = join(here, 'evidence')
const USER = { account: 'uix02_user', password: process.env.UX_TEST_PASSWORD || '' }

async function run() {
  const { results, check } = createRecorder()
  const rec = await launchBrowser({ cdpPort: 9343, shotsDir, evidenceDir })
  await rec.start()
  const waitNetwork = async (predicate, timeout = 10000) => {
    const start = Date.now()
    while (Date.now() - start < timeout) {
      if (rec.network.some(predicate)) return true
      await sleep(150)
    }
    return false
  }
  try {
    const token = await loginViaApi(USER.account, USER.password)
    const historyResp = await apiRequest('/api/interviews/resume/optimize-history', { token })
    const list = historyResp.json?.data || []
    check('历史：真实接口返回历史记录', historyResp.status === 200 && list.length >= 1, `count=${list.length}`)
    await rec.goto('/login', 1440, 900, '登录')
    await rec.fill('input[placeholder="输入您的用户名"]', USER.account)
    await rec.fill('input[placeholder="输入密码"]', USER.password)
    await rec.clickSelector('button[type="submit"]')
    await rec.waitFor(`location.pathname.startsWith('/app/')`, 9000)
    await rec.goto('/app/resume-optimizer', 1440, 900, '简历优化')
    const restored = await rec.waitFor(`!!document.querySelector('section[aria-label="结果总览"]')`, 12000)
    check('恢复：刷新后自动接回已完成结果', restored)
    const idx = rec.network.length
    const clicked = await rec.evaluate(`(() => {
      const btn = Array.from(document.querySelectorAll('button')).find((b) => (b.textContent || '').includes('历史版本'))
      if (!btn) return false
      btn.click(); return true
    })()`)
    const modalReady = await rec.waitFor(`document.body.innerText.includes('最近 20 次分析记录')`, 6000)
    const text = await rec.bodyText()
    check('历史：点击历史版本 opens 抽屉并展示真实条目', clicked && modalReady && (await waitNetwork((e) => e.path === '/api/interviews/resume/optimize-history' && e.status === 200, 3000)), `clicked=${clicked} modalReady=${modalReady} calls=${rec.formatCalls(idx)}`)
    check('历史：包含本次合成版本与评分', text.includes('UIX02隔离合成版本') || text.includes('Java 后端工程师'), text.slice(0, 400))
    await rec.shot('30-resume-history-1440')
    const closeClicked = await rec.clickSelector('button[aria-label="关闭历史版本"]')
    await sleep(400)
    check('历史：可关闭抽屉返回结果页', closeClicked)
    writeFileSync(join(evidenceDir, 'resume-history-report.json'), JSON.stringify({
      generatedAt: new Date().toISOString(), total: results.length, passed: results.filter((r) => r.ok).length, results,
    }, null, 2))
    console.log(`\nSUMMARY ${results.filter((r) => r.ok).length}/${results.length} passed`)
  } finally {
    rec.close()
  }
}
run().catch((err) => { console.error('FATAL', err); process.exitCode = 1 })
