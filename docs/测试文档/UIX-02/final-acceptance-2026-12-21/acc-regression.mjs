/** UIX-02 已修复缺陷回归（真实后端）：F01 入口、F02 题库 query/刷新/答题返回、N01 跨视图迟到响应。 */
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { writeFileSync } from 'node:fs'
import { createRecorder, launchBrowser, sleep } from './cdp-lib.mjs'

const here = dirname(fileURLToPath(import.meta.url))
const shotsDir = join(here, 'screenshots')
const evidenceDir = join(here, 'evidence')
const USER = { account: 'uixacc_user', password: process.env.UX_TEST_PASSWORD || '' }

async function run() {
  const { results, check } = createRecorder()
  const rec = await launchBrowser({ cdpPort: 9345, shotsDir, evidenceDir })
  await rec.start()
  try {
    await rec.goto('/login', 1440, 900, '登录')
    await rec.fill('input[placeholder="输入您的用户名"]', USER.account)
    await rec.fill('input[placeholder="输入密码"]', USER.password)
    await rec.clickSelector('button[type="submit"]')
    await rec.waitFor(`location.pathname.startsWith('/app/')`, 9000)

    // F01：不依赖数据存在的次级入口
    await rec.goto('/app/interview/setup', 1440, 900, '配置您的模拟面试')
    check('F01：面试配置页始终有面试记录入口', await rec.evaluate(`!!document.querySelector('[data-testid="setup-reports-entry"]')`))

    // F02：深链搜索视图、刷新、进入题目后浏览器返回
    await rec.goto('/app/practice?view=search&keyword=Java', 1440, 900)
    await rec.waitFor(`!!document.querySelector('article button')`, 8000)
    await sleep(600)
    const searchState = await rec.evaluate(`({ search: location.search, value: document.querySelector('input[aria-label="题库关键词"]')?.value || '', hasResult: !!document.querySelector('article button'), activeSearch: document.body.innerText.includes('搜索题目') })`)
    check('F02：深链 view=search&keyword 恢复搜索视图与关键词', searchState.search.includes('view=search') && searchState.search.includes('keyword=Java') && searchState.value === 'Java' && searchState.hasResult, JSON.stringify(searchState))
    const firstLink = await rec.evaluate(`(() => { const a = document.querySelector('article button'); if (!a) return ''; const t = (a.textContent || '').trim().slice(0, 30); a.click(); return t })()`)
    const detailReached = await rec.waitFor(`location.pathname.startsWith('/app/practice/') && location.pathname !== '/app/practice'`, 5000)
    await sleep(900)
    if (!detailReached) {
      check('F02：搜索结果可进入答题页', false, `firstLink=${firstLink} path=${await rec.evaluate('location.pathname')}`)
    }
    await rec.evaluate('history.back()')
    await sleep(1200)
    const backState = await rec.evaluate(`({ search: location.search, value: document.querySelector('input[aria-label="题库关键词"]')?.value || '', path: location.pathname })`)
    check('F02：从答题返回保留搜索关键词与视图', backState.path === '/app/practice' && backState.search.includes('view=search') && backState.search.includes('keyword=Java') && backState.value === 'Java', `${firstLink} ${JSON.stringify(backState)}`)

    // 刷新保留
    await rec.goto('/app/practice?view=favorites', 1440, 900)
    await sleep(900)
    const favState1 = await rec.evaluate(`({ search: location.search, text: document.body.innerText.includes('我的收藏') })`)
    await rec.send('Page.reload')
    await sleep(1400)
    const favState2 = await rec.evaluate(`({ search: location.search, text: document.body.innerText.includes('我的收藏') })`)
    check('F02：收藏视图刷新后保持 URL 与视图', favState1.search.includes('view=favorites') && favState2.search.includes('view=favorites') && favState2.text, JSON.stringify({ favState1, favState2 }))

    // N01 跨视图迟到响应：真实后端 + Chrome 网络延迟，不拦截接口
    await rec.goto('/app/practice', 1440, 900, '全部题库')
    await rec.send('Network.emulateNetworkConditions', { offline: false, latency: 2200, downloadThroughput: -1, uploadThroughput: -1 })
    await rec.clickByText('我的收藏')
    await sleep(300)
    await rec.clickByText('搜索题目')
    await sleep(4500)
    const raceState = await rec.evaluate(`({ search: location.search, text: document.body.innerText, input: !!document.querySelector('input[aria-label="题库关键词"]') })`)
    check('N01：慢速收藏响应返回后仍停留在搜索视图', raceState.search.includes('view=search') && raceState.input && !raceState.search.includes('view=favorites'), raceState.search)
    await rec.send('Network.emulateNetworkConditions', { offline: false, latency: 0, downloadThroughput: -1, uploadThroughput: -1 })
    await rec.shot('34-regression-search-view-1440')

    writeFileSync(join(evidenceDir, 'regression-report.json'), JSON.stringify({
      generatedAt: new Date().toISOString(), mode: '真实后端 + Chrome 网络延迟模拟（无接口拦截）',
      total: results.length, passed: results.filter((r) => r.ok).length, results,
    }, null, 2))
    console.log(`\nSUMMARY ${results.filter((r) => r.ok).length}/${results.length} passed; consoleErrors=${rec.consoleErrors.length}`)
  } finally {
    rec.close()
  }
}
run().catch((err) => { console.error('FATAL', err); process.exitCode = 1 })
