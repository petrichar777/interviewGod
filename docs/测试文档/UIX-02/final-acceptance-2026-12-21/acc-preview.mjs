/** UIX-02 独立构建产物预览验证（vite preview 4173，dev 模式产物，真实后端 8084）。 */
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { writeFileSync } from 'node:fs'
import { createRecorder, launchBrowser, sleep } from './cdp-lib.mjs'

const here = dirname(fileURLToPath(import.meta.url))
const shotsDir = join(here, 'screenshots')
const evidenceDir = join(here, 'evidence')

async function run() {
  const { results, check } = createRecorder()
  const rec = await launchBrowser({ cdpPort: 9357, shotsDir, evidenceDir })
  await rec.start()
  try {
    await rec.goto('/login', 1440, 900, '登录')
    check('预览：独立 dev 构建产物可访问登录页', (await rec.bodyText()).includes('登录'))
    await rec.fill('input[placeholder="输入您的用户名"]', 'uixacc_user')
    await rec.fill('input[placeholder="输入密码"]', process.env.UX_TEST_PASSWORD || '')
    await rec.clickSelector('button[type="submit"]')
    const ok = await rec.waitFor(`location.pathname.startsWith('/app/')`, 9000)
    await sleep(1500)
    const text = await rec.bodyText()
    check('预览：构建产物可连接真实后端并进入工作台', ok && text.includes('继续学习') && !text.includes('读取失败'), text.slice(0, 200))
    await rec.goto('/app/practice', 1440, 900, '全部题库')
    await sleep(900)
    check('预览：构建产物题库页读取真实数据', (await rec.bodyText()).includes('Java 基础'))
    await rec.shot('35-preview-dev-dashboard-1440')
    writeFileSync(join(evidenceDir, 'preview-report.json'), JSON.stringify({
      generatedAt: new Date().toISOString(), mode: 'vite preview 4173 + 真实后端 8084',
      total: results.length, passed: results.filter((r) => r.ok).length, results,
    }, null, 2))
    console.log(`\nSUMMARY ${results.filter((r) => r.ok).length}/${results.length} passed`)
  } finally {
    rec.close()
  }
}
run().catch((err) => { console.error('FATAL', err); process.exitCode = 1 })
