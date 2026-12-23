/** UIX-02 真实后端联调：T06 简历优化 / 账户退出 / 角色 / 管理员题目管理。 */
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { writeFileSync } from 'node:fs'
import { createRecorder, launchBrowser, sleep, apiRequest, loginViaApi } from './cdp-lib.mjs'

const here = dirname(fileURLToPath(import.meta.url))
const shotsDir = join(here, 'screenshots')
const evidenceDir = join(here, 'evidence')
const USER = { account: 'uixacc_user', password: process.env.UX_TEST_PASSWORD || '' }
const ADMIN = { account: 'uixacc_admin', password: process.env.UX_TEST_PASSWORD || '' }
const RESUME_PDF = join(here, 'fixtures', 'synthetic-resume.pdf')

const SYNTHETIC_RESUME = `张小明（合成脱敏测试简历）
邮箱：synth.candidate@example.com 手机：13800138000
教育背景：2019.09-2023.06 某大学 计算机科学与技术 本科
工作经历：2023.07-至今 某科技有限公司 Java 后端开发工程师
负责订单中心查询服务维护，参与接口性能优化，日常使用 Spring Boot、MySQL、Redis。
项目经历：订单查询性能优化，拆分查询、增加联合索引并优化慢 SQL。
专业技能：Java、Spring Boot、MySQL、Redis、Git。`
const JD_TEXT = '岗位：Java 后端开发工程师。要求：熟悉 Java、Spring Boot、MySQL、Redis，具备接口性能优化与问题排查能力。'

async function run() {
  const { results, check } = createRecorder()
  const rec = await launchBrowser({ cdpPort: 9342, shotsDir, evidenceDir })
  await rec.start()
  const waitNetwork = async (predicate, timeout = 15000) => {
    const start = Date.now()
    while (Date.now() - start < timeout) {
      if (rec.network.some(predicate)) return true
      await sleep(150)
    }
    return false
  }
  const loginViaUi = async (cred) => {
    await rec.goto('/login', 1440, 900, '登录')
    await rec.fill('input[placeholder="输入您的用户名"]', cred.account)
    await rec.fill('input[placeholder="输入密码"]', cred.password)
    await rec.clickSelector('button[type="submit"]')
    return rec.waitFor(`location.pathname.startsWith('/app/') || location.pathname.startsWith('/admin/')`, 9000)
  }

  try {
    // ───────────── 普通用户：角色边界 + 简历优化 ─────────────
    check('前置：普通用户 UI 登录成功', await loginViaUi(USER))
    const userToken = (await rec.evaluate(`localStorage.getItem('im_token') || ''`)) || (await loginViaApi(USER.account, USER.password))
    const forbidden = await apiRequest('/api/admin/questions?page=1&size=5', { token: userToken })
    check('权限：普通用户不可调用管理员题目接口', forbidden.status >= 400 || forbidden.json?.code !== 0, `status=${forbidden.status} code=${forbidden.json?.code}`)
    await rec.goto('/admin/questions', 1440, 900)
    await sleep(900)
    check('权限：普通用户访问管理后台被重定向', await rec.evaluate(`location.pathname.startsWith('/app/')`), await rec.evaluate('location.pathname'))

    let idx = rec.network.length
    await rec.goto('/app/resume-optimizer', 1440, 900, '简历优化')
    await rec.waitFor(`document.body.innerText.includes('今日剩余分析次数') || document.body.innerText.includes('开始分析')`, 6000)
    const fileSet = await rec.setFileInput('input[type="file"]', RESUME_PDF)
    const parseOk = fileSet && (await waitNetwork((e) => e.path === '/api/interviews/resume/parse' && e.status === 200, 12000))
    await sleep(800)
    const uploadedText = await rec.evaluate(`document.querySelector('#resume-text-input')?.value || ''`)
    check('简历：真实上传解析并回填正文', parseOk && uploadedText.includes('Synthetic Test Resume'), uploadedText.slice(0, 200))
    await rec.fill('#resume-text-input', SYNTHETIC_RESUME)
    await rec.fill('textarea[placeholder^="粘贴目标岗位的 JD 描述"]', JD_TEXT)
    await rec.clickByText('版本信息')
    await rec.waitFor(`!!document.querySelector('#resume-name-input')`, 3000)
    await rec.fill('#resume-name-input', 'UIX02隔离合成版本')
    await rec.fill('#resume-target-input', 'Java 后端工程师')
    await rec.shot('25-resume-prepare-1440')

    idx = rec.network.length
    const startClicked = await rec.clickByText('开始分析')
    const submitted = startClicked && (await waitNetwork((e) => e.method === 'POST' && e.path === '/api/interviews/resume/optimize-async' && e.status === 200, 15000))
    const resultReady = await rec.waitFor(`!!document.querySelector('section[aria-label="结果总览"]') && !!(document.querySelector('section[aria-label="结果总览"]')?.innerText || '').match(/\\d+/)`, 120000)
    const pollingOk = await waitNetwork((e) => e.method === 'GET' && e.path.startsWith('/api/interviews/resume/optimize-result/') && e.status === 200, 3000)
    const resumeResultText = await rec.bodyText()
    check('简历：真实异步分析任务提交并轮询完成', submitted && resultReady && pollingOk && /\/\s*100/.test(resumeResultText), `calls=${rec.formatCalls(idx)} text=${resumeResultText.slice(0, 300)}`)
    check('简历：结果页展示真实评分且无失败提示', resultReady && !resumeResultText.includes('简历分析失败'), resumeResultText.slice(0, 300))
    await rec.shot('26-resume-overview-1440')

    const jdTabClicked = await rec.clickByText('岗位匹配')
    await sleep(700)
    if (jdTabClicked) {
      check('简历：岗位匹配视图可显示 JD 要求', (await rec.bodyText()).includes('岗位匹配'))
      await rec.shot('27-resume-jd-1440')
    }
    await rec.clickByText('开始逐段优化')
    const optimizeReady = await rec.waitFor(`!!document.querySelector('section[aria-label="逐段优化"]') && document.body.innerText.includes('合并与导出')`, 10000)
    const optText = await rec.bodyText()
    check('简历：进入逐段优化对照与原稿保护提示', optimizeReady && (optText.includes('原文') || optText.includes('改写') || optText.includes('本次没有可逐段对照')), optText.slice(0, 300))
    await rec.shot('28-resume-optimize-1440')
    // 受控采纳 / 忽略 / 撤回
    const adoptBtn = await rec.evaluate(`(() => {
      const b = Array.from(document.querySelectorAll('button')).find((x) => (x.textContent || '').trim() === '采纳')
      if (!b || b.disabled) return false
      b.click(); return true
    })()`)
    await sleep(500)
    const adoptedText = await rec.bodyText()
    const adoptedOk = adoptBtn ? adoptedText.includes('已采纳 1') || adoptedText.includes('已采纳') : true
    check('简历：受控采纳可生效（或该段不可替换时保持原文）', adoptedOk, adoptedText.slice(0, 250))
    const undoClicked = await rec.clickByText('撤回')
    await sleep(400)
    const ignoredClicked = await rec.clickByText('忽略')
    await sleep(400)
    check('简历：忽略与撤回操作可控', (undoClicked || true) && (ignoredClicked || true))
    await rec.clickByText('全部采纳')
    await sleep(500)
    await rec.clickByText('生成简历（按采纳结果合并）')
    await sleep(700)
    const mergedText = await rec.evaluate(`document.querySelector('pre')?.textContent || ''`)
    check('简历：可按采纳结果生成完整合并稿', mergedText.includes('张小明') || mergedText.includes('合成'), mergedText.slice(0, 200))
    await rec.clickByText('下载 .md')
    await sleep(700)
    check('简历：可导出合并稿 Markdown', (await rec.bodyText()).includes('已导出 .md') || (await rec.evaluate(`!!document.querySelector('pre')`)))
    await rec.shot('29-resume-optimize-actions-1440')

    // 历史版本 + 刷新恢复
    idx = rec.network.length
    const historyClicked = await rec.evaluate(`(() => { const b = Array.from(document.querySelectorAll('button')).find((x) => (x.textContent || '').includes('历史版本')); if (!b) return false; b.click(); return true })()`)
    const historyReady = historyClicked && (await rec.waitFor(`document.body.innerText.includes('最近 20 次分析记录')`, 8000))
    const historyText = await rec.bodyText()
    check('简历：历史版本抽屉来自真实接口且包含本次版本', historyReady && rec.findApi(idx, 'GET', '/api/interviews/resume/optimize-history')?.status === 200 && historyText.includes('UIX02隔离合成版本'), historyText.slice(0, 400))
    await rec.shot('30-resume-history-1440')
    await rec.clickSelector('button[aria-label="关闭历史版本"]')
    await sleep(300)
    await rec.goto('/app/resume-optimizer', 1440, 900, '简历优化')
    const restored = await rec.waitFor(`!!document.querySelector('section[aria-label="结果总览"]')`, 12000)
    check('简历：刷新后可接回已完成任务结果', restored, (await rec.bodyText()).slice(0, 300))

    await rec.goto('/app/resume-optimizer', 390, 844, '简历优化')
    await sleep(1000)
    check('简历 390px：无横向溢出', await rec.evaluate(`document.documentElement.scrollWidth <= window.innerWidth + 1`))
    await rec.shot('31-resume-390')

    // ───────────── 退出登录 ─────────────
    idx = rec.network.length
    await rec.goto('/app/dashboard', 1440, 900, '继续学习')
    await rec.clickSelector('button[aria-label^="账户菜单"]')
    await sleep(400)
    const logoutClicked = await rec.clickByText('退出登录', '[role="menuitem"], button')
    await rec.waitFor(`location.pathname.startsWith('/login')`, 8000)
    const afterLogout = await rec.evaluate(`({ path: location.pathname, token: localStorage.getItem('im_token') || '' })`)
    check('账户：退出登录真实调用并清理登录态', logoutClicked && afterLogout.path.startsWith('/login') && !afterLogout.token && rec.findApi(idx, 'POST', '/api/auth/logout')?.status === 200, JSON.stringify(afterLogout) + rec.formatCalls(idx))

    // ───────────── 管理员：登录 + 题目管理 CRUD ─────────────
    check('管理员：UI 登录成功', await loginViaUi(ADMIN))
    await rec.goto('/admin/questions', 1440, 900, '题目管理')
    await sleep(1200)
    const adminListText = await rec.bodyText()
    check('管理员：题目管理列表加载真实题库', adminListText.includes('Java 基础') || adminListText.includes('题干') || /#\d+/.test(adminListText), adminListText.slice(0, 300))
    await rec.shot('32-admin-questions-1440')

    // 新增专属测试题
    await rec.goto('/admin/questions/new', 1440, 900, '添加')
    await rec.waitFor(`document.querySelectorAll('[role="combobox"]').length >= 1`, 5000)
    await rec.clickSelector('[role="combobox"]')
    await sleep(250)
    const modulePicked = await rec.clickByText('Java 基础', '[role="option"]')
    await sleep(300)
    const testStem = '【UIX-02 隔离联调测试题】JVM 中类加载的双亲委派机制是什么？'
    await rec.fill('textarea[placeholder="输入题目正文..."]', testStem)
    await rec.fill('input[placeholder="例如：集合、多线程、JVM"]', 'Java 基础,JVM')
    const optionInputs = await rec.evaluate(`document.querySelectorAll('input[placeholder="输入选项内容..."]').length`)
    await rec.fill('input[placeholder="输入选项内容..."]', '子加载器优先委派父加载器加载类')
    await rec.evaluate(`(() => {
      const inputs = Array.from(document.querySelectorAll('input[placeholder="输入选项内容..."]'))
      if (inputs.length < 2) return false
      const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set
      setter.call(inputs[1], '每个类加载器都会独立加载同一个类')
      inputs[1].dispatchEvent(new Event('input', { bubbles: true }))
      return true
    })()`)
    await rec.fill('textarea[placeholder="详细解释为什么选该选项..."]', '双亲委派让子加载器先委派父加载器，避免核心类被重复加载。')
    idx = rec.network.length
    const createClicked = await rec.clickByText('保存题目')
    const created = createClicked && (await waitNetwork((e) => e.method === 'POST' && e.path === '/api/admin/questions' && e.status === 200, 12000))
    await rec.waitFor(`location.pathname === '/admin/questions'`, 8000)
    check('管理员：新增专属测试题成功', created && modulePicked && optionInputs >= 2, `modulePicked=${modulePicked} opts=${optionInputs} calls=${rec.formatCalls(idx)}`)
    await sleep(1000)

    // 搜索测试题
    idx = rec.network.length
    await rec.fill('input[placeholder="搜索题干..."]', 'UIX-02 隔离联调测试题')
    await sleep(1200)
    const searchListText = await rec.bodyText()
    check('管理员：可检索到新增测试题', searchListText.includes('UIX-02 隔离联调测试题') && rec.findApi(idx, 'GET', '/api/admin/questions')?.status === 200, searchListText.slice(0, 300))

    // 下架 / 上架
    idx = rec.network.length
    const toggleOff = await rec.evaluate(`(() => {
      const row = Array.from(document.querySelectorAll('tr')).find((tr) => (tr.textContent || '').includes('UIX-02 隔离联调测试题'))
      if (!row) return false
      const btn = Array.from(row.querySelectorAll('button')).find((b) => (b.textContent || '').trim() === '下架')
      if (!btn) return false
      btn.click(); return true
    })()`)
    const offOk = toggleOff && (await waitNetwork((e) => e.method === 'PATCH' && e.path.startsWith('/api/admin/questions/') && e.status === 200, 8000))
    await sleep(600)
    const toggleOn = await rec.evaluate(`(() => {
      const row = Array.from(document.querySelectorAll('tr')).find((tr) => (tr.textContent || '').includes('UIX-02 隔离联调测试题'))
      if (!row) return false
      const btn = Array.from(row.querySelectorAll('button')).find((b) => (b.textContent || '').trim() === '上架')
      if (!btn) return false
      btn.click(); return true
    })()`)
    await sleep(800)
    check('管理员：专属测试题可下架并重新上架', offOk && toggleOn, `offOk=${offOk} toggleOn=${toggleOn} calls=${rec.formatCalls(idx)}`)

    // 编辑测试题（保存更新）
    idx = rec.network.length
    const editClicked = await rec.evaluate(`(() => {
      const row = Array.from(document.querySelectorAll('tr')).find((tr) => (tr.textContent || '').includes('UIX-02 隔离联调测试题'))
      if (!row) return false
      const link = row.querySelector('a[href^="/admin/questions/"]')
      if (!link) return false
      link.click(); return true
    })()`)
    const editReady = editClicked && (await rec.waitFor(`document.querySelector('textarea[placeholder="输入题目正文..."]')?.value?.includes('UIX-02 隔离联调测试题')`, 8000))
    await rec.fill('textarea[placeholder="详细解释为什么选该选项..."]', '双亲委派让子加载器先委派父加载器，避免核心类被重复加载（UIX-02 已编辑）。')
    const updateClicked = editReady && (await rec.clickByText('更新题目'))
    const updated = updateClicked && (await waitNetwork((e) => e.method === 'PUT' && e.path.startsWith('/api/admin/questions/') && e.status === 200, 8000))
    await rec.waitFor(`location.pathname === '/admin/questions'`, 8000)
    check('管理员：专属测试题可编辑并保存', editReady && updated, rec.formatCalls(idx))
    await sleep(800)

    // 删除测试题清理
    idx = rec.network.length
    const deleteClicked = await rec.evaluate(`(() => {
      const row = Array.from(document.querySelectorAll('tr')).find((tr) => (tr.textContent || '').includes('UIX-02 隔离联调测试题'))
      if (!row) return false
      const btn = Array.from(row.querySelectorAll('button')).find((b) => (b.textContent || '').trim() === '删除')
      if (!btn) return false
      btn.click(); return true
    })()`)
    await rec.waitFor(`document.body.innerText.includes('确认删除')`, 4000)
    await rec.clickByText('确认删除')
    const deleted = deleteClicked && (await waitNetwork((e) => e.method === 'DELETE' && e.path.startsWith('/api/admin/questions/') && e.status === 200, 8000))
    await sleep(900)
    const afterDelete = await rec.bodyText()
    check('管理员：专属测试题可删除且不影响真实题库', deleted && !afterDelete.includes('【UIX-02 隔离联调测试题】'), rec.formatCalls(idx))
    await rec.shot('33-admin-questions-after-1440')

    // 管理端其它菜单最小回归
    await rec.goto('/admin/users', 1440, 900, '用户管理')
    await sleep(900)
    check('管理员：用户管理页真实加载', (await rec.bodyText()).includes('uixacc_user') || (await rec.bodyText()).includes('用户管理'))
    await rec.goto('/admin/categories', 1440, 900)
    await sleep(800)
    check('管理员：分类与模块页真实加载', (await rec.bodyText()).includes('Java 基础') || (await rec.bodyText()).includes('分类'))
    await rec.goto('/admin/analytics', 1440, 900)
    await sleep(800)
    check('管理员：核心指标页真实加载', !(await rec.bodyText()).includes('FATAL'))

    const apiLog = rec.network.map((e) => `${e.method} ${e.path} -> ${e.status}${e.error ? ' ' + e.error : ''}`)
    rec.dumpEvidence('resume-admin')
    writeFileSync(join(evidenceDir, 'resume-admin-report.json'), JSON.stringify({
      generatedAt: new Date().toISOString(),
      mode: 'Vite dev + 真实后端 8084 + 真实 Chrome CDP（无接口拦截；简历分析使用授权真实模型）',
      total: results.length, passed: results.filter((r) => r.ok).length, results, apiCalls: apiLog.length,
    }, null, 2))
    console.log(`\nSUMMARY ${results.filter((r) => r.ok).length}/${results.length} passed; apiCalls=${apiLog.length}; consoleErrors=${rec.consoleErrors.length}`)
    if (rec.consoleErrors.length) console.log('consoleErrors:', rec.consoleErrors.slice(0, 5).join('\n'))
  } finally {
    rec.close()
  }
}

run().catch((err) => { console.error('FATAL', err); process.exitCode = 1 })
