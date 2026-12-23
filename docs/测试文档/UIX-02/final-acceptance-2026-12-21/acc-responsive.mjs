/** UIX-02 真实后端响应式回归：320/390/768/1024/1440 像素，真实数据，无接口拦截。 */
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { writeFileSync } from 'node:fs'
import { createRecorder, launchBrowser, sleep, apiRequest, loginViaApi } from './cdp-lib.mjs'

const here = dirname(fileURLToPath(import.meta.url))
const shotsDir = join(here, 'screenshots')
const evidenceDir = join(here, 'evidence')
const USER = { account: 'uixacc_user', password: process.env.UX_TEST_PASSWORD || '' }

async function run() {
  const { results, check } = createRecorder()
  const rec = await launchBrowser({ cdpPort: 9344, shotsDir, evidenceDir })
  await rec.start()
  try {
    const token = await loginViaApi(USER.account, USER.password)
    const reports = await apiRequest('/api/interviews/reports?page=1&size=5', { token })
    const reportId = reports.json?.data?.list?.[0]?.sessionId || 500111
    const openReport = reports.json?.data?.list?.find((r) => r.status === 'FINISHED' || r.totalScore != null)?.sessionId || reportId
    await rec.goto('/login', 1440, 900, '登录')
    await rec.fill('input[placeholder="输入您的用户名"]', USER.account)
    await rec.fill('input[placeholder="输入密码"]', USER.password)
    await rec.clickSelector('button[type="submit"]')
    await rec.waitFor(`location.pathname.startsWith('/app/')`, 9000)

    const pages = [
      { name: '首页', path: '/app/dashboard', ready: '继续学习', important: true },
      { name: '学习概览', path: '/app/dashboard?view=overview', ready: '学习概览' },
      { name: '题库', path: '/app/practice', ready: '全部题库', important: true },
      { name: '题库搜索', path: '/app/practice?view=search&keyword=Java', ready: '搜索' },
      { name: '答题专注页', path: '/app/practice/1?questionId=1', ready: '【Java 基础】第 1 题', important: true },
      { name: '错题本', path: '/app/mistakes', ready: '错题本' },
      { name: '面试配置', path: '/app/interview/setup', ready: '配置您的模拟面试', important: true },
      { name: '面试记录列表', path: '/app/reports', ready: '面试记录', important: true },
      { name: '面试报告详情', path: `/app/reports?sessionId=${openReport}&mode=comprehensive`, ready: '综合评估', important: true },
      { name: '简历优化', path: '/app/resume-optimizer', ready: '简历优化', important: true },
      { name: '面试对话(已结束)', path: `/app/interview/${openReport}`, ready: '面试', important: false },
    ]
    const widths = [320, 390, 768, 1024, 1440]
    const height = (w) => (w <= 390 ? 844 : 900)
    for (const page of pages) {
      for (const w of widths) {
        await rec.goto(page.path, w, height(w), page.ready, 10000).catch(() => {})
        await sleep(700)
        const metrics = await rec.evaluate(`(() => {
          const de = document.documentElement
          const scrollW = Math.max(de.scrollWidth, document.body ? document.body.scrollWidth : 0)
          const vw = window.innerWidth
          return { scrollW, vw, overflow: scrollW <= vw + 1 }
        })()`)
        check(`${page.name} @${w}px 无横向溢出`, metrics.overflow, `scrollW=${metrics.scrollW} vw=${metrics.vw}`)
        if ([320, 390, 1024].includes(w) && page.important && (page.name === '首页' || page.name === '题库' || page.name === '答题专注页' || page.name === '面试配置' || page.name === '面试记录列表' || page.name === '面试报告详情' || page.name === '简历优化')) {
          await rec.shot(`resp-${page.name.replace(/[^\u4e00-\u9fa5A-Za-z0-9]/g, '')}-${w}`)
        }
      }
    }

    // F02：题库视图 query 同步（视图切换使用 replace，不产生多余历史项；答题返回保留 query 见 regression 脚本）
    await rec.goto('/app/practice', 1440, 900, '全部题库')
    await rec.clickByText('我的收藏')
    await rec.waitFor(`location.search.includes('view=favorites')`, 3000)
    const favOk = await rec.evaluate(`location.search.includes('view=favorites')`)
    await rec.clickByText('搜索题目')
    await rec.waitFor(`location.search.includes('view=search')`, 3000)
    const searchOk = await rec.evaluate(`location.search.includes('view=search') && !!document.querySelector('input[aria-label="题库关键词"]')`)
    check('回归 F02：题库视图切换同步 URL 与视图', favOk && searchOk, `fav=${favOk} search=${searchOk}`)

    // 移动端底栏/账户菜单可用
    await rec.goto('/app/dashboard', 390, 844, '继续学习')
    const mobileNav = await rec.evaluate(`(() => { const n = document.querySelector('nav[aria-label="底部导航"], nav[aria-label="移动端底部导航"]'); return !!(n && n.getBoundingClientRect().height > 40) })()`)
    const menuClicked = await rec.clickSelector('button[aria-label="账户菜单"]')
    await sleep(500)
    const menuOpen = await rec.waitFor(`document.body.innerText.includes('退出登录')`, 3000)
    check('移动端：底部导航与账户菜单可用', mobileNav && menuClicked && menuOpen)

    writeFileSync(join(evidenceDir, 'responsive-report.json'), JSON.stringify({
      generatedAt: new Date().toISOString(), mode: '真实后端 + 真实 Chrome 视口模拟（非真机）', openReport,
      total: results.length, passed: results.filter((r) => r.ok).length, results,
    }, null, 2))
    console.log(`\nSUMMARY ${results.filter((r) => r.ok).length}/${results.length} passed; consoleErrors=${rec.consoleErrors.length}`)
  } finally {
    rec.close()
  }
}
run().catch((err) => { console.error('FATAL', err); process.exitCode = 1 })
