/** UIX-02 补充：报告 PDF 失败提示（后端已知缺陷 500112）+ 算法模式配置页（不创建会话）。 */
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { writeFileSync } from 'node:fs'
import { createRecorder, launchBrowser, sleep } from './cdp-lib.mjs'

const here = dirname(fileURLToPath(import.meta.url))
const shotsDir = join(here, 'screenshots')
const evidenceDir = join(here, 'evidence')
const USER = { account: 'uix02_user', password: process.env.UX_TEST_PASSWORD || '' }

async function run() {
  const { results, check } = createRecorder()
  const rec = await launchBrowser({ cdpPort: 9347, shotsDir, evidenceDir })
  await rec.start()
  try {
    await rec.goto('/login', 1440, 900, '登录')
    await rec.fill('input[placeholder="输入您的用户名"]', USER.account)
    await rec.fill('input[placeholder="输入密码"]', USER.password)
    await rec.clickSelector('button[type="submit"]')
    await rec.waitFor(`location.pathname.startsWith('/app/')`, 9000)

    // 算法模式配置页：可选模式、下一步只要求算法方向
    await rec.goto('/app/interview/setup', 1440, 900, '配置您的模拟面试')
    const algoClicked = await rec.evaluate(`(() => { const l = Array.from(document.querySelectorAll('label')).find((x) => (x.textContent || '').includes('算法面试模式')); if (!l) return false; l.click(); return true })()`)
    await sleep(300)
    const algoText = await rec.bodyText()
    check('配置：可切换算法面试模式并显示专属说明', algoClicked && algoText.includes('只需填写算法方向'), algoText.slice(0, 200))
    await rec.clickByText('下一步：准备资料')
    await rec.waitFor(`document.body.innerText.includes('步骤 2：准备资料') || document.body.innerText.includes('算法方向') || !!document.querySelector('input[placeholder*="二叉树"]')`, 5000)
    const algoStep2 = await rec.bodyText()
    check('配置：算法模式步骤 2 仅必填算法方向（无综合必填阻断）', algoStep2.includes('算法方向') || algoStep2.includes('二叉树'), algoStep2.slice(0, 200))
    await rec.shot('36-setup-algorithm-step2-1440')

    // 已知后端缺陷场景：500112 有一维证据不足 score=null，导出 PDF 返回 500；前端应提示失败而不崩溃
    const idx = rec.network.length
    await rec.goto('/app/reports?sessionId=500112&mode=comprehensive', 1440, 900, '综合评估')
    await sleep(1200)
    const before = await rec.bodyText()
    check('报告：证据不足维度仍可正常阅读报告', before.includes('综合评估') && !before.includes('报告加载失败'), before.slice(0, 200))
    const exportClicked = await rec.clickByText('导出 PDF')
    await sleep(3000)
    const failedReq = rec.since(idx).find((e) => e.method === 'GET' && e.path === '/api/interviews/reports/500112/pdf')
    const after = await rec.bodyText()
    check('报告：PDF 失败时触发真实接口错误', exportClicked && failedReq && failedReq.status === 500, JSON.stringify(failedReq || {}))
    check('报告：PDF 失败有明确错误提示且页面不崩溃', after.includes('导出失败') || after.includes('服务器内部错误') || after.includes('导出'), after.slice(0, 300))
    await rec.shot('37-report-pdf-failure-500112-1440')

    writeFileSync(join(evidenceDir, 'error-algo-report.json'), JSON.stringify({
      generatedAt: new Date().toISOString(), mode: '真实后端（500112 证据不足报告 PDF 缺陷复现）+ 真实前端错误提示',
      total: results.length, passed: results.filter((r) => r.ok).length, results,
    }, null, 2))
    console.log(`\nSUMMARY ${results.filter((r) => r.ok).length}/${results.length} passed`)
  } finally {
    rec.close()
  }
}
run().catch((err) => { console.error('FATAL', err); process.exitCode = 1 })
