/* Run after building Front. Requires playwright-core and its Chromium browser.
   All browser requests are intercepted. No backend or user credentials are needed. */
const { chromium } = require('playwright-core')
const assert = require('node:assert/strict')
const path = require('node:path')
const root = path.resolve(__dirname, '../Front/dist')
async function run(browser) {
  const page = await browser.newPage({ viewport: { width: 1280, height: 900 } })
  page.setDefaultTimeout(4500)
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  await page.addInitScript(() => {
    if (location.pathname === '/forgot-password') return localStorage.clear()
    localStorage.setItem('im_token', 'test')
    localStorage.setItem('im_role', 'ADMIN')
  })
  let questionCount = 0, resolved = 0
  let submissions = 0, reports = 0, parses = 0
  await page.route('**/*', route => {
    const request = route.request()
    const url = new URL(request.url())
    const p = url.pathname
    if (url.hostname === 'test.invalid' && !p.startsWith('/api/')) {
      const file = p.startsWith('/assets/') || p === '/version.json' ? p : '/index.html'
      return route.fulfill({ path: path.join(root, file) })
    }
    if (!p.startsWith('/api/')) return route.abort()
    const send = (data, code = 0, message = '', status = 200) =>
      route.fulfill({ status, headers: { 'Access-Control-Allow-Origin': '*' }, json: { code, message, data } })
    const empty = { list: [], total: 0, page: 1, size: 10 }
    if (request.method() === 'OPTIONS') return route.fulfill({ headers: {
      'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Methods': 'GET,POST,DELETE',
      'Access-Control-Allow-Headers': 'authorization,content-type',
    } })
    if (p === '/api/admin/questions/2' && request.method() === 'DELETE') {
      questionCount--
      return send(null)
    }
    if (p === '/api/admin/questions' && questionCount) {
      const current = Number(url.searchParams.get('page'))
      return send({ page: current, total: questionCount, size: 1,
        list: [{ id: current, moduleName: 'Java', type: 1, difficulty: 1, stem: '题目' + current, status: 0 }] })
    }
    if (p.endsWith('/mistakes/stats')) return send({ weeklyResolved: resolved, totalMistakes: 0, todayResolved: 0, consecutiveReviewDays: 0 })
    if (p.endsWith('/module-stats')) return send([])
    if (p.endsWith('/me')) return send({ username: 'QA', role: 'ADMIN' })
    if (p.endsWith('/next')) return send({ moduleId: 1, moduleName: 'Java集合', questionId: 1,
      type: 1, stem: '哪种集合允许重复？', options: [{ key: 'A', text: 'Set' }, { key: 'B', text: 'List' }],
      progressCurrent: 1, progressTotal: 2, progressPercent: 50, hasNext: true })
    if (p.endsWith('/submit')) {
      submissions++
      if (submissions === 1) return send(null, 400, '请勿重复提交，稍后再试')
      if (submissions === 2) return send(null, 500, '', 500)
      if (submissions === 3) return new Promise(resolve => setTimeout(resolve, 16000)).then(() => route.abort().catch(() => {}))
      return send({ correctAnswers: ['B'], hasNext: true, analysis: 'List 允许重复' })
    }
    if (p.endsWith('/reports') && !reports++) return send(null, 500, '记录加载失败', 500)
    if (p.endsWith('/messages') || p.endsWith('/trend') || p.endsWith('/optimize-history')) return send([])
    if (p.endsWith('/sessions/1')) return send({ sessionId: 1, title: 'Java开发'.repeat(12),
      mode: 'COMPREHENSIVE', style: 'GUIDED', status: 'IN_PROGRESS', interviewPhase: 'QA' })
    if (p.includes('/resume/parse')) parses++
    return send(empty)
  })
  const go = url => page.goto('https://test.invalid' + url)
  const button = name => page.getByRole('button', { name, exact: true })
  const resize = width => page.setViewportSize({ width, height: 844 })
  const check = async locator => {
    await locator.scrollIntoViewIfNeeded()
    const ok = await locator.evaluate(el => {
      const r = el.getBoundingClientRect()
      return r.left >= 0 && r.right <= innerWidth && el.scrollWidth <= el.clientWidth + 1 &&
        (el.closest('main') || document.documentElement).scrollLeft === 0 && el.contains(document.elementFromPoint(r.x + r.width / 2, r.y + r.height / 2))
    })
    assert(ok, (await locator.innerText()) + ' at ' + page.viewportSize().width)
  }
  try {
    await go('/admin/questions')
    await page.getByText('共 0 条').first().waitFor()
    for (const w of [320, 360, 375, 390, 768, 1280, 1366, 1440, 1536, 1920]) {
      await resize(w)
      for (const label of ['导入题目', '草稿审核', 'AI 生成', '添加题目']) {
        await check(page.getByRole('link', { name: label, exact: true }))
      }
    }
    console.log('Admin toolbar passed all widths')
    questionCount = 2
    await page.reload()
    await button('下一页').click()
    await page.getByRole('cell', { name: '题目2' }).waitFor()
    await button('删除').click()
    await button('确认删除').click()
    await page.getByText(/显示 1 到 1 条，共 1 条/).first().waitFor()
    await page.getByText('删除题目成功', { exact: true }).first().waitFor()
    assert.equal(await page.getByText('删除题目成功', { exact: true }).count(), 1)
    await go('/admin/users')
    await page.getByText('共 0 条').first().waitFor()
    await go('/app/reports')
    await button('重试').click({ trial: true })
    assert.doesNotMatch(await page.innerText('body'), /还没有面试记录|平均得分|累计面试/)
    await button('重试').click()
    await page.getByText(/还没有面试记录/).waitFor()
    await go('/app/interview/1')
    for (const w of [320, 390]) {
      await resize(w)
      await check(button('结束面试'))
      assert.equal(await button('结束面试').locator('span').evaluate(el => {
        const range = document.createRange()
        range.selectNodeContents(el)
        return range.getClientRects().length
      }), 1)
    }
    await go('/app/interview/setup')
    const label = page.locator('label').filter({ hasText: '上传简历（' })
    assert.match(await label.innerText(), /\*.*必填/)
    await page.getByText('算法面试模式', { exact: true }).click()
    assert.equal((await label.innerText()).trim(), '上传简历（选填）')
    await go('/app/mistakes')
    await page.getByText('暂无重练记录').waitFor()
    resolved = 1
    await page.reload()
    await page.getByText('100%', { exact: true }).waitFor()
    await go('/forgot-password')
    await page.getByText(/发送密码重置验证码/).waitFor()
    await go('/app/resume-optimizer')
    for (const [name, size, msg] of [['wrong.txt', 1, /仅支持上传/], ['large.pdf', 5242881, /不能超过5MB/]]) {
      await page.locator('input[type=file]').first().setInputFiles({ name, mimeType: 'application/pdf', buffer: Buffer.alloc(size) })
      await page.getByText(msg).first().waitFor()
    }
    assert.equal(parses, 0)
    const parsed = page.waitForRequest(req => req.method() === 'POST' && req.url().includes('/resume/parse'))
    await page.locator('input[type=file]').first().setInputFiles({
      name: 'resume.PDF', mimeType: 'application/pdf', buffer: Buffer.alloc(5242880),
    })
    await parsed
    console.log('Pagination, reports, chat and invalid files passed')
    await resize(1280)
    await go('/app/practice/1')
    await page.getByText('Java集合', { exact: true }).first().waitFor()
    await page.reload()
    await page.getByText('Java集合', { exact: true }).first().waitFor()
    await page.getByText('List', { exact: true }).click()
    for (const reason of ['请勿重复提交', '服务器异常', '请求超时']) {
      await button('提交答案').click()
      await page.locator('p[role=alert]').filter({ hasText: reason }).waitFor({ timeout: 18000 })
      assert(await page.locator('input:checked').count() === 1)
    }
    await button('提交答案').click()
    await button('下一题').waitFor()
    assert.equal(await page.locator('p[role=alert]').count(), 0)
    assert.equal(submissions, 4)
    assert.deepEqual(errors, [])
    console.log('Practice title, duplicate, HTTP 500, timeout and retry passed')
  } catch (error) {
    console.error(page.url(), (await page.innerText('body')).slice(0, 400), errors)
    throw error
  }
}
chromium.launch({ executablePath: process.env.CHROMIUM_PATH }).then(async browser => {
  try { await run(browser) } finally { await browser.close() }
}).catch(error => { console.error(error); process.exitCode = 1 })

