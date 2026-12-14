// Run against a local Vite frontend. Requires Node.js, playwright and Chrome.
const assert = require('node:assert/strict')
const { chromium } = require('playwright')

const base = new URL(process.argv[2] || 'http://127.0.0.1:5173')
assert(['localhost', '127.0.0.1', '[::1]'].includes(base.hostname), 'Use a loopback frontend')

const scenarios = [
  { name: 'empty', attempts: 0, rate: '暂无' },
  { name: 'zero', attempts: 1, rate: '0%' },
  { name: 'today failed', attempts: 1, fail: ['today'], rate: '0%' },
  { name: 'summary failed', attempts: 1, fail: ['summary'], rate: '0%' },
  { name: 'legacy summary and failed today', attempts: 1, legacy: true, fail: ['today'] },
  { name: 'both failed and retried', attempts: 1, fail: ['today', 'summary'] },
]

async function check(browser, viewport, scenario) {
  const context = await browser.newContext({ viewport, isMobile: viewport.width < 500, serviceWorkers: 'block' })
  try {
    await context.addInitScript(() => {
      localStorage.setItem('im_token', 'local-fixture')
      localStorage.setItem('im_role', 'USER')
      localStorage.setItem('im:onboarding_completed', 'true')
    })
    const page = await context.newPage()
    const pageErrors = []
    page.on('pageerror', error => pageErrors.push(error.message))
    const requests = { today: 0, summary: 0 }
    const failures = new Set(scenario.fail)
    const week = {
      startDate: '2026-12-14', endDate: '2026-12-21', practiceCount: scenario.attempts,
      correctRate: 0, doneQuestionCount: scenario.attempts, practiceTimeMinutes: 0, activeDays: scenario.attempts,
    }
    await context.route('**/*', async route => {
      const url = new URL(route.request().url())
      if (!url.pathname.startsWith('/api/')) {
        return url.origin === base.origin ? route.continue() : route.abort()
      }
      const endpoint = url.pathname.split('/').pop()
      let data = {}
      let failed = false
      if (url.pathname === '/api/dashboard/today' || url.pathname === '/api/dashboard/summary') {
        requests[endpoint]++
        failed = failures.has(endpoint)
        data = endpoint === 'summary' ? (scenario.legacy && failures.size ? {} : { week }) : {
          week, goal: { weeklyQuestionGoal: 20, doneQuestionCount: scenario.attempts, progressPercent: 0 },
          weakPoints: [], tasks: [], moduleProgress: [],
        }
      } else if (endpoint === 'heatmap') {
        data = { checkedDays: [] }
      } else if (endpoint === 'me') {
        data = { username: 'QA', role: 'USER' }
      }
      return route.fulfill({
        status: failed ? 500 : 200,
        json: { code: failed ? 500 : 0, message: failed ? 'fixture unavailable' : 'ok', data: failed ? null : data },
      })
    })
    await page.goto(new URL('/app/dashboard', base).href)
    const card = page.locator('section').filter({ has: page.getByRole('heading', { name: '本周学习', exact: true }) })
    const rate = card.locator('dt').filter({ hasText: '本周正确率' }).locator('+ dd')
    if (scenario.rate) {
      await rate.filter({ hasText: scenario.rate }).waitFor()
      assert.equal((await rate.innerText()).trim(), scenario.rate)
    } else {
      const alert = card.getByRole('alert').filter({ hasText: '本周数据加载失败' })
      await alert.waitFor()
      assert.equal(await rate.count(), 0, 'Read failure must not render an empty or numeric rate')
      failures.clear()
      // Two activations within one update cycle exercise duplicate request protection.
      await alert.getByRole('button', { name: '重试' }).evaluate(button => {
        button.click()
        button.click()
      })
      await rate.filter({ hasText: '0%' }).waitFor()
      assert.deepEqual(requests, { today: 2, summary: 2 }, 'Retry should reload each source exactly once')
    }
    assert.deepEqual(pageErrors, [])
    console.log(`${viewport.width}×${viewport.height} | ${scenario.name} | ${await rate.innerText()} | ${JSON.stringify(requests)}`)
  } finally {
    await context.close()
  }
}

async function main() {
  const browser = await chromium.launch({ channel: 'chrome', args: ['--no-proxy-server'] })
  try {
    let failed = 0
    for (const viewport of [{ width: 1366, height: 900 }, { width: 390, height: 844 }]) {
      for (const scenario of scenarios) {
        try {
          await check(browser, viewport, scenario)
        } catch (error) {
          failed++
          console.error(`${viewport.width} | ${scenario.name} | ${error.message}`)
        }
      }
    }
    if (failed) process.exitCode = 1
  } finally {
    await browser.close()
  }
}

main().catch(error => { console.error(error); process.exitCode = 1 })
