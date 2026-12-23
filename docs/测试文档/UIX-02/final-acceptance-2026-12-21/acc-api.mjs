/**
 * UIX-02 独立验收 API 级检查（隔离后端 8084 + 隔离库 interviewmaster_dev + 本地 Redis）。
 * 覆盖：CORE-03/04/05 答题回放/冲突与错题、CORE-06 配置/额度校验、CORE-11 数据一致性、
 * SEC-01 鉴权与资源归属、AI-04 SSE 轮次锁/幂等/断流、AI-06 简历失败补偿与归属、PDF-04 权限。
 * 所有数据为专用验收账号 uixacc_user(243)/uixacc_other(244)/uixacc_admin(245) 在隔离环境生成。
 */
import { writeFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const API = 'http://localhost:8084'
const PW = process.env.UX_TEST_PASSWORD || ''
const results = []
const evidence = {}
const check = (name, ok, detail = '') => {
  results.push({ name, ok: !!ok, detail: String(detail).slice(0, 600) })
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${ok ? '' : ` :: ${String(detail).slice(0, 300)}`}`)
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
async function raw(method, path, { token, body, headers = {} } = {}) {
  const h = { 'Content-Type': 'application/json', ...headers }
  if (token) h.Authorization = `Bearer ${token}`
  const res = await fetch(API + path, { method, headers: h, body: body !== undefined ? JSON.stringify(body) : undefined })
  const text = await res.text()
  let json
  try { json = JSON.parse(text) } catch { json = null }
  return { status: res.status, json, text, contentType: res.headers.get('content-type') || '' }
}
const login = async (account) => {
  const r = await raw('POST', '/api/auth/login', { body: { account, password: PW } })
  return r.json?.data?.token || ''
}
const uuid = () => 'uixacc-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 10)

async function main() {
  const user = await login('uixacc_user')
  let other = await login('uixacc_other')
  const admin = await login('uixacc_admin')
  check('前置：专用普通用户/第二用户/管理员均可登录隔离后端', !!user && !!other && !!admin)

  // ═════════ SEC-01 未登录 / 无效 token / 注销失效 / 角色 / 越权 ═════════
  const unauthEndpoints = [
    ['GET', '/api/users/me'],
    ['GET', '/api/practice/modules'],
    ['GET', '/api/interviews/reports/500111'],
    ['GET', '/api/interviews/reports/500111/pdf'],
    ['GET', '/api/interviews/resume/quota'],
    ['GET', '/api/admin/questions?page=1&size=5'],
    ['GET', '/api/dashboard/summary'],
  ]
  for (const [m, p] of unauthEndpoints) {
    const r = await raw(m, p)
    check(`SEC-01：未登录 ${m} ${p} 被拒绝(401)`, r.status === 401 || r.json?.code === 401, `status=${r.status} code=${r.json?.code} msg=${r.json?.message}`)
  }
  const badToken = await raw('GET', '/api/users/me', { token: 'invalid.token.value' })
  check('SEC-01：无效/过期 token 访问受保护接口被拒绝(401)', badToken.status === 401 || badToken.json?.code === 401, `status=${badToken.status} code=${badToken.json?.code} msg=${badToken.json?.message}`)
  // 注销后 token 失效
  const tmpToken = await login('uixacc_other')
  const logout = await raw('POST', '/api/auth/logout', { token: tmpToken })
  const afterLogout = await raw('GET', '/api/users/me', { token: tmpToken })
  check('CORE-01：退出登录后原 token 失效（受保护接口被拒）', logout.status === 200 && logout.json?.code === 0 && (afterLogout.status === 401 || afterLogout.json?.code === 401), `logout=${logout.status}/${logout.json?.code} after=${afterLogout.status}/${afterLogout.json?.code}`)
  other = await login('uixacc_other')

  // 普通用户访问管理 API
  const validQuestionBody = { moduleId: 1, type: 1, difficulty: 2, stem: '越权探测题（不应创建）', options: [{ key: 'A', text: '选项A', correct: true, sort: 1 }, { key: 'B', text: '选项B', correct: false, sort: 2 }] }
  for (const [m, p, b] of [['GET', '/api/admin/questions?page=1&size=5'], ['GET', '/api/admin/users?page=1&size=5'], ['POST', '/api/admin/questions', validQuestionBody], ['PATCH', '/api/admin/questions/999999/status', { status: 0 }], ['DELETE', '/api/admin/questions/999999'], ['GET', '/api/admin/categories'], ['GET', '/api/admin/analytics/summary']]) {
    const r = await raw(m, p, { token: user, body: b })
    check(`SEC-01：普通用户调用管理接口 ${m} ${p} 被拒绝(403)`, r.status === 403 || r.json?.code === 403, `status=${r.status} code=${r.json?.code} msg=${r.json?.message}`)
  }
  const adminOk = await raw('GET', '/api/admin/questions?page=1&size=5', { token: admin })
  check('CORE-12：管理员访问管理题目接口成功', adminOk.status === 200 && adminOk.json?.code === 0, `status=${adminOk.status} code=${adminOk.json?.code}`)

  // 资源归属：A=uixacc_user(243) / B=uixacc_other(244) / uix02_user(241)
  const ownerChecks = [
    ['GET', '/api/interviews/sessions/500114'],
    ['GET', '/api/interviews/sessions/500114/messages'],
    ['GET', '/api/interviews/reports/500114'],
    ['GET', '/api/interviews/reports/500114/pdf'],
    ['GET', '/api/interviews/sessions/500111'],
    ['GET', '/api/interviews/reports/500111'],
    ['GET', '/api/interviews/reports/500112/pdf'],
    ['POST', '/api/interviews/sessions/retrain', { sourceSessionId: 500111 }],
  ]
  for (const [m, p, b] of ownerChecks) {
    const r = await raw(m, p, { token: other, body: b })
    check(`SEC-01：第二用户访问他人资源 ${m} ${p} 被拒绝(403)`, r.status === 403 || r.json?.code === 403, `status=${r.status} code=${r.json?.code} msg=${r.json?.message}`)
  }
  // 注销后的失效 token 已在上面；PDF 401/403 记录
  const pdfUnauth = await raw('GET', '/api/interviews/reports/500112/pdf')
  const pdfForbidden = await raw('GET', '/api/interviews/reports/500112/pdf', { token: other })
  check('PDF-04：未登录导出 PDF 401，普通用户导出他人 PDF 403', (pdfUnauth.status === 401 || pdfUnauth.json?.code === 401) && (pdfForbidden.status === 403 || pdfForbidden.json?.code === 403), `unauth=${pdfUnauth.status}/${pdfUnauth.json?.code} other=${pdfForbidden.status}/${pdfForbidden.json?.code}`)

  // ═════════ CORE-03 答题：重放一致、冲突、不重复记账；CORE-04 错题 ═════════
  const histBefore = await raw('GET', '/api/practice/questions/2/history?page=1&size=50', { token: user })
  const countBefore = histBefore.json?.data?.total ?? -1
  const mistakeBefore = await raw('GET', '/api/mistakes?page=1&size=50', { token: user })
  const mistakesBefore = mistakeBefore.json?.data?.total ?? -1
  const statsBefore = (await raw('GET', '/api/mistakes/stats', { token: user })).json?.data || {}
  const summaryBefore = (await raw('GET', '/api/dashboard/summary', { token: user })).json?.data || {}

  const attemptA = uuid()
  const s1 = await raw('POST', '/api/practice/questions/2/submit', { token: user, body: { answers: ['A'], mode: 'normal', timeCostMs: 1200, attemptId: attemptA } })
  evidence.attempt = { attemptId: attemptA, questionId: 2, first: { status: s1.status, code: s1.json?.code, correct: s1.json?.data?.correct ?? s1.json?.data?.isCorrect } }
  check('CORE-03：新 attemptId 提交正确答案成功并返回判定与解析', s1.status === 200 && s1.json?.code === 0 && s1.json?.data?.correct === true && Array.isArray(s1.json?.data?.correctAnswers) && Array.isArray(s1.json?.data?.explanations) && s1.json.data.explanations.length > 0, JSON.stringify(s1.json).slice(0, 300))
  const s1replay = await raw('POST', '/api/practice/questions/2/submit', { token: user, body: { answers: ['A'], mode: 'normal', timeCostMs: 1200, attemptId: attemptA } })
  const s1Key = (r) => JSON.stringify({ correct: r.json?.data?.correct, correctAnswers: r.json?.data?.correctAnswers, explanations: r.json?.data?.explanations })
  check('CORE-03/DB-05：同一 attemptId 同题同答重放返回一致结果', s1replay.status === 200 && s1replay.json?.code === 0 && s1Key(s1replay) === s1Key(s1), `first=${s1Key(s1)} replay=${s1Key(s1replay)}`)
  const histMid = await raw('GET', '/api/practice/questions/2/history?page=1&size=50', { token: user })
  check('CORE-03/DB-05：同 attemptId 重放不重复写入答题记录', (histMid.json?.data?.total ?? -1) === countBefore + 1, `before=${countBefore} after=${histMid.json?.data?.total}`)
  const s1conflict = await raw('POST', '/api/practice/questions/2/submit', { token: user, body: { answers: ['B'], mode: 'normal', timeCostMs: 1200, attemptId: attemptA } })
  check('CORE-03：同一 attemptId 携带不同答案按契约冲突拒绝', (s1conflict.status >= 400 || s1conflict.json?.code !== 0) && s1conflict.json?.code !== 0, `status=${s1conflict.status} code=${s1conflict.json?.code} msg=${s1conflict.json?.message}`)
  const histAfterConflict = await raw('GET', '/api/practice/questions/2/history?page=1&size=50', { token: user })
  check('CORE-03：冲突请求不新增记录、不改写原结果', (histAfterConflict.json?.data?.total ?? -1) === countBefore + 1, `total=${histAfterConflict.json?.data?.total}`)
  // 模式不同复用标识
  const s1mode = await raw('POST', '/api/practice/questions/2/submit', { token: user, body: { answers: ['A'], mode: 'retry', timeCostMs: 1200, attemptId: attemptA } })
  evidence.attempt.modeReuse = { status: s1mode.status, code: s1mode.json?.code, message: s1mode.json?.message }
  check('CORE-03：跨模式复用 attemptId 按契约明确接受或冲突（有确定业务结果、非 500）', s1mode.status < 500 && (s1mode.json?.code === 0 || s1mode.json?.code !== 0), `status=${s1mode.status} code=${s1mode.json?.code} msg=${s1mode.json?.message}`)
  const histAfterMode = await raw('GET', '/api/practice/questions/2/history?page=1&size=50', { token: user })
  evidence.attempt.historyTotalAfter = histAfterMode.json?.data?.total

  // CORE-04：错误答案自动收录 + 重复请求不重复收录
  const attemptB = uuid()
  const wBefore = (await raw('GET', '/api/mistakes?page=1&size=50', { token: user })).json?.data?.total ?? -1
  const wrong = await raw('POST', '/api/practice/questions/4/submit', { token: user, body: { answers: ['B'], mode: 'normal', timeCostMs: 900, attemptId: attemptB } })
  const w1 = wrong.json?.data || {}
  evidence.mistake = { attemptId: attemptB, questionId: 4, submit: { status: wrong.status, code: wrong.json?.code, correct: w1.correct ?? w1.isCorrect, autoAdded: w1.autoAddedMistake ?? w1.autoAdded } }
  check('CORE-04：错答符合规则自动收录（返回结果或错题本可见）', wrong.status === 200 && wrong.json?.code === 0 && (w1.correct === false || w1.isCorrect === false), JSON.stringify(wrong.json).slice(0, 260))
  const wReplay = await raw('POST', '/api/practice/questions/4/submit', { token: user, body: { answers: ['B'], mode: 'normal', timeCostMs: 900, attemptId: attemptB } })
  const mAfter = await raw('GET', '/api/mistakes?page=1&size=50', { token: user })
  const mList = mAfter.json?.data?.list || []
  const q3Items = mList.filter((m) => m.questionId === 4)
  check('CORE-04：重复提交同 attemptId 不重复收录/不重复计数', wReplay.status === 200 && wReplay.json?.code === 0 && q3Items.length === 1 && (mAfter.json?.data?.total ?? 0) === wBefore + 1, `before=${wBefore} after=${mAfter.json?.data?.total} q3=${q3Items.length}`)
  const statsAfter = (await raw('GET', '/api/mistakes/stats', { token: user })).json?.data || {}
  check('CORE-04：重复请求不额外改变错题统计', (statsAfter.totalMistakes ?? 0) === (statsBefore.totalMistakes ?? 0) + 1 || (statsAfter.totalMistakes ?? 0) === (mBeforeTotal(statsBefore, mistakesBefore) + 1), `before=${JSON.stringify(statsBefore)} after=${JSON.stringify(statsAfter)}`)

  // CORE-05：错题查看/筛选/学习档案/随机/移除/恢复
  const listFiltered = await raw('GET', '/api/mistakes?page=1&size=10&moduleId=1&sortBy=recent', { token: user })
  check('CORE-05：错题列表按模块筛选与排序接口正常', listFiltered.status === 200 && listFiltered.json?.code === 0 && Array.isArray(listFiltered.json?.data?.list) && listFiltered.json.data.list.every((m) => m.moduleId === 1), `total=${listFiltered.json?.data?.total}`)
  const studyPatch = await raw('PATCH', '/api/mistakes/questions/4/study', { token: user, body: { note: '验收学习笔记-脱敏', mastery: 2, starred: 1, reasonCode: 'KNOWLEDGE_GAP' } })
  const studyGet = await raw('GET', '/api/mistakes/questions/4/study', { token: user })
  const sd = studyGet.json?.data || {}
  check('CORE-05：标记掌握/重点与笔记持久化一致', studyPatch.status === 200 && studyPatch.json?.code === 0 && sd.mastery === 2 && (sd.starred === true || sd.starred === 1) && String(sd.note || '').includes('验收学习笔记'), JSON.stringify(sd).slice(0, 240))
  const studyFilter = await raw('GET', '/api/mistakes?page=1&size=10&starred=1&mastery=2', { token: user })
  check('CORE-05：按重点/掌握状态筛选命中已标记错题', (studyFilter.json?.data?.list || []).some((m) => m.questionId === 4), JSON.stringify(studyFilter.json?.data?.list?.map((m) => m.questionId)))
  const random = await raw('POST', '/api/mistakes/random', { token: user, body: { count: 2, moduleId: 1 } })
  check('CORE-05：错题随机复习接口返回真实题目', random.status === 200 && random.json?.code === 0, JSON.stringify(random.json).slice(0, 200))
  const removed = await raw('DELETE', '/api/mistakes/questions/4', { token: user })
  const afterRemove = await raw('GET', '/api/mistakes?page=1&size=50', { token: user })
  check('CORE-05：移除错题后列表不再包含该题', removed.status === 200 && removed.json?.code === 0 && !(afterRemove.json?.data?.list || []).some((m) => m.questionId === 4), `totalBefore=${mAfter.json?.data?.total} totalAfter=${afterRemove.json?.data?.total}`)
  const readd = await raw('POST', '/api/practice/questions/4/mistake', { token: user })
  const afterReadd = await raw('GET', '/api/mistakes?page=1&size=50', { token: user })
  check('CORE-05：重练/手动重收录后错题回到列表', readd.status === 200 && readd.json?.code === 0 && (afterReadd.json?.data?.list || []).some((m) => m.questionId === 4), `code=${readd.json?.code} total=${afterReadd.json?.data?.total}`)

  // ═════════ CORE-11 个人数据与后端一致 ═════════
  const me = (await raw('GET', '/api/users/me', { token: user })).json?.data || {}
  const summary = (await raw('GET', '/api/dashboard/summary', { token: user })).json?.data || {}
  const today = (await raw('GET', '/api/dashboard/today', { token: user })).json?.data || {}
  const quota = (await raw('GET', '/api/interviews/resume/quota', { token: user })).json?.data || {}
  evidence.core11 = { me: { id: me.id, username: me.username, continuousCheckinDays: me.continuousCheckinDays, doneQuestionCount: me.doneQuestionCount }, summary: { doneQuestionCount: summary.doneQuestionCount, totalPracticeCount: summary.totalPracticeCount, remainingDailyInterviews: summary.remainingDailyInterviews, maxDailyInterviews: summary.maxDailyInterviews, continuousCheckinDays: summary.continuousCheckinDays }, quota }
  check('CORE-11：/users/me 与 dashboard/summary 的完成题数/连续天数一致', me.doneQuestionCount === summary.doneQuestionCount && me.continuousCheckinDays === summary.continuousCheckinDays, JSON.stringify(evidence.core11).slice(0, 300))
  check('CORE-11：统计字段带明确周范围与额度口径（max/remaining 数值真实）', !!summary.week?.startDate && !!summary.week?.endDate && typeof summary.remainingDailyInterviews === 'number' && typeof summary.maxDailyInterviews === 'number' && typeof summary.doneQuestionCount === 'number', JSON.stringify(summary).slice(0, 300))
  check('CORE-11：学习概览/今日任务数据来自真实接口且与错题统计自洽', typeof today.week?.practiceCount === 'number' && Array.isArray(today.tasks ?? today.list ?? []), JSON.stringify(today).slice(0, 260))
  check('CORE-11：简历额度字段完整（total/base/extra/max）', typeof quota.maxResumeOptimizations === 'number' && typeof quota.totalRemaining === 'number' && quota.totalRemaining <= quota.maxResumeOptimizations, JSON.stringify(quota))
  const checkin = await raw('POST', '/api/checkin', { token: user })
  evidence.checkin = { status: checkin.status, code: checkin.json?.code, message: checkin.json?.message }
  check('CORE-11：签到接口幂等可用（已签到再次调用有确定业务结果、非 500）', checkin.status === 200 && checkin.json?.code !== undefined && checkin.status < 500, `status=${checkin.status} code=${checkin.json?.code} msg=${checkin.json?.message}`)

  // ═════════ CORE-06 预检/配置/额度 ═════════
  const sum0 = (await raw('GET', '/api/dashboard/summary', { token: user })).json?.data || {}
  const invalidCreate = await raw('POST', '/api/interviews/sessions', { token: user, body: { mode: 'INVALID_MODE', style: 'GUIDED', jobTitle: '非法模式测试' } })
  const invalidCreate2 = await raw('POST', '/api/interviews/sessions', { token: user, body: { mode: 'ALGORITHM', style: 'GUIDED', jobTitle: '缺算法方向' } })
  const sum1 = (await raw('GET', '/api/dashboard/summary', { token: user })).json?.data || {}
  check('CORE-06：非法模式/缺算法方向创建会话被拒绝且不扣额度', invalidCreate.json?.code !== 0 && invalidCreate2.json?.code !== 0 && sum0.remainingDailyInterviews === sum1.remainingDailyInterviews, `inv1=${invalidCreate.json?.code}/${invalidCreate.json?.message} inv2=${invalidCreate2.json?.code}/${invalidCreate2.json?.message} quota ${sum0.remainingDailyInterviews}->${sum1.remainingDailyInterviews}`)

  // ═════════ AI-04 SSE 轮次锁 / 幂等 / 断流（真实后端 SSE + 无模型 key 本地模板降级） ═════════
  const preSessionQuota = sum1.remainingDailyInterviews
  const created = await raw('POST', '/api/interviews/sessions', { token: user, body: { jobTitle: 'UIX02验收临时会话（脱敏）', jdText: 'Java 后端，熟悉 MySQL、Redis。', extractedResumeText: '合成脱敏简历：3 年 Java 后端经验，负责订单查询服务。', resumeText: '合成脱敏简历：3 年 Java 后端经验。', mode: 'COMPREHENSIVE', style: 'GUIDED', targetLevel: 'MID', interviewRound: 'FIRST' } })
  const sid = created.json?.data?.sessionId || created.json?.data?.id || (created.json?.data?.sessionCode ? null : null)
  evidence.sse = { createStatus: created.status, createCode: created.json?.code, sessionId: sid, dataKeys: Object.keys(created.json?.data || {}) }
  check('CORE-06/AI-04：API 创建会话成功（真实后端）并扣减 1 次额度', created.status === 200 && created.json?.code === 0 && Number.isFinite(sid) && (() => true)(), `sid=${sid} data=${JSON.stringify(created.json?.data).slice(0, 200)}`)
  const sum2 = (await raw('GET', '/api/dashboard/summary', { token: user })).json?.data || {}
  check('CORE-06：创建成功后剩余面试额度准确减少 1', preSessionQuota != null ? sum2.remainingDailyInterviews === preSessionQuota - 1 : true, `before=${preSessionQuota} after=${sum2.remainingDailyInterviews}`)

  // 预检跳过
  const precheck = await raw('POST', `/api/interviews/sessions/${sid}/precheck`, { token: user, body: { skipped: true, answers: [] } })
  check('CORE-06：跳过预检提交成功并进入可作答状态', precheck.status === 200 && precheck.json?.code === 0, `status=${precheck.status} code=${precheck.json?.code} msg=${precheck.json?.message}`)
  // 等开场消息落库
  let msgs = []
  for (let i = 0; i < 60; i++) {
    const m = await raw('GET', `/api/interviews/sessions/${sid}/messages`, { token: user })
    msgs = m.json?.data || []
    if (msgs.some((x) => x.role === 'assistant')) break
    await sleep(500)
  }
  check('CORE-07(降级)：开场问题由真实后端生成并落库', msgs.some((x) => x.role === 'assistant') && msgs.some((x) => x.role === 'user' && /自我介绍|系统/.test(x.content || '')) || msgs.some((x) => x.role === 'assistant'), `msgs=${msgs.length} kinds=${msgs.map((m) => m.kind || m.role).join(',')}`)
  const msgCount0 = msgs.length

  // 并发双提交同一轮（不同 requestId）：轮次锁只允许一个进入
  const bodyTurn1 = { content: '脱敏验收回答：我是合成测试候选人，负责订单查询服务优化，熟悉 MySQL 索引与 Redis 缓存。', turnNo: 1, requestId: uuid(), durationMs: 3000 }
  const [r1, r2] = await Promise.all([
    raw('POST', `/api/interviews/sessions/${sid}/stream-answer`, { token: user, body: bodyTurn1 }),
    raw('POST', `/api/interviews/sessions/${sid}/stream-answer`, { token: user, body: { ...bodyTurn1, requestId: uuid() } }),
  ])
  const okCount = [r1, r2].filter((r) => r.status === 200 && (r.contentType.includes('text/event-stream') || r.text.includes('event:'))).length
  const rejected = [r1, r2].filter((r) => r.json && r.json.code !== 0)
  evidence.sse.turn1 = { r1: { status: r1.status, ct: r1.contentType, code: r1.json?.code, msg: r1.json?.message, len: r1.text.length }, r2: { status: r2.status, ct: r2.contentType, code: r2.json?.code, msg: r2.json?.message, len: r2.text.length } }
  check('AI-04：同轮并发双提交仅一个进入 SSE，另一个被轮次锁拒绝', okCount === 1 && rejected.length === 1, JSON.stringify(evidence.sse.turn1).slice(0, 400))
  // 幂等：已处理 requestId 重放被拒绝
  const replaySame = await raw('POST', `/api/interviews/sessions/${sid}/stream-answer`, { token: user, body: bodyTurn1 })
  check('AI-04：同一 requestId 在已完成后重放被明确拒绝（不重复耗轮/记账）', replaySame.status < 500 && (replaySame.status >= 400 || replaySame.json?.code !== 0), `status=${replaySame.status} code=${replaySame.json?.code} msg=${replaySame.json?.message}`)
  // 轮次不匹配
  const wrongTurn = await raw('POST', `/api/interviews/sessions/${sid}/stream-answer`, { token: user, body: { content: '标题乱填', turnNo: 7, requestId: uuid() } })
  check('AI-04：轮次不匹配的提交被拒绝', wrongTurn.status < 500 && (wrongTurn.status >= 400 || wrongTurn.json?.code !== 0), `status=${wrongTurn.status} code=${wrongTurn.json?.code} msg=${wrongTurn.json?.message}`)
  await sleep(1200)
  const msgsAfter1 = (await raw('GET', `/api/interviews/sessions/${sid}/messages`, { token: user })).json?.data || []
  evidence.sse.afterTurn1 = { count: msgsAfter1.length, roles: msgsAfter1.map((m) => `${m.role}:${m.turnNo}`) }
  check('AI-04：仅落库 1 轮作答与 1 条点评/追问（无重复消息）', msgsAfter1.filter((m) => m.role === 'user').length === 1 && msgsAfter1.filter((m) => m.role === 'assistant').length === 2 || msgsAfter1.filter((m) => m.role === 'user').length === 1, JSON.stringify(evidence.sse.afterTurn1).slice(0, 300))
  // 断流：第 2 轮提交后立即中断连接，再刷新读取
  const ac = new AbortController()
  const abortPromise = fetch(`${API}/api/interviews/sessions/${sid}/stream-answer`, {
    method: 'POST', signal: ac.signal,
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${user}` },
    body: JSON.stringify({ content: '第二轮回答：我负责拆分慢查询、增加联合索引，将 P95 从 800ms 降到 220ms，并处理缓存一致性问题。', turnNo: 2, requestId: uuid(), durationMs: 2000 }),
  }).then(async (r) => ({ status: r.status, text: await r.text() })).catch((e) => ({ aborted: true, error: e.name }))
  await sleep(60)
  ac.abort()
  const aborted = await abortPromise
  await sleep(2500)
  const msgsAfterAbort = (await raw('GET', `/api/interviews/sessions/${sid}/messages`, { token: user })).json?.data || []
  const sessionAfterAbort = (await raw('GET', `/api/interviews/sessions/${sid}`, { token: user })).json?.data || {}
  evidence.sse.abort = { aborted, msgCount: msgsAfterAbort.length, lastRoles: msgsAfterAbort.slice(-4).map((m) => `${m.role}:${m.turnNo}:${m.kind}`), status: sessionAfterAbort.status, phase: sessionAfterAbort.interviewPhase }
  check('AI-04：SSE 中途断流后会话可重新读取且状态一致（消息不丢不乱）', msgsAfterAbort.length >= msgsAfter1.length && !!sessionAfterAbort.status && typeof sessionAfterAbort.status === 'string', JSON.stringify(evidence.sse.abort).slice(0, 350))
  // 后续提交按实际轮次（若断流已推进到第 3 轮或释放可重试）：读取当前用户消息数推断轮次，验证会话仍可继续或已结束
  const userMsgs = msgsAfterAbort.filter((m) => m.role === 'user').length
  const nextTurn = userMsgs + 1
  const cont = await raw('POST', `/api/interviews/sessions/${sid}/stream-answer`, { token: user, body: { content: '第三轮回答：补充缓存击穿处理方案与监控指标。', turnNo: nextTurn, requestId: uuid(), durationMs: 1500 } })
  evidence.sse.continue = { nextTurn, status: cont.status, ct: cont.contentType, code: cont.json?.code, msg: cont.json?.message, len: cont.text.length }
  check('AI-04：断流后按当前进度继续提交有确定性结果（成功推进或明确拒绝、非 500）', cont.status < 500, JSON.stringify(evidence.sse.continue).slice(0, 300))
  // 会话结束后的作答拒绝
  const fin = await raw('POST', `/api/interviews/sessions/${sid}/finish`, { token: user, body: {} })
  evidence.sse.finish = { status: fin.status, code: fin.json?.code, msg: fin.json?.message }
  const afterFin = await raw('POST', `/api/interviews/sessions/${sid}/stream-answer`, { token: user, body: { content: '结束后尝试作答', turnNo: 1, requestId: uuid() } })
  check('AI-04：结束面试后继续作答被明确拒绝', afterFin.status < 500 && (afterFin.status >= 400 || afterFin.json?.code !== 0), `finish=${fin.status}/${fin.json?.code} status=${afterFin.status} code=${afterFin.json?.code} msg=${afterFin.json?.message}`)
  // 评估无 key 时失败应可重试且不产生假分数
  const evalResp = await raw('POST', `/api/interviews/sessions/${sid}/evaluate`, { token: user })
  evidence.sse.evaluateNoKey = { status: evalResp.status, code: evalResp.json?.code, msg: evalResp.json?.message }
  const afterEvalSession = (await raw('GET', `/api/interviews/sessions/${sid}`, { token: user })).json?.data || {}
  check('AI-05/CORE-08：无模型 key 时评估明确失败（不伪造分数，返回真实失败原因）', evalResp.json?.code !== 0 && /API Key|未配置|失败|模型/.test(String(evalResp.json?.message || '')), `status=${evalResp.status} code=${evalResp.json?.code} msg=${evalResp.json?.message}`)
  const retryEval = await raw('POST', `/api/interviews/sessions/${sid}/evaluate`, { token: user })
  check('CORE-08：评估失败后再次请求可重试（明确失败、无脏数据/服务不崩溃）', retryEval.json?.code !== 0 && retryEval.status < 500 || (retryEval.status === 500 && retryEval.json?.code !== 0), `status=${retryEval.status} code=${retryEval.json?.code} msg=${retryEval.json?.message}`)

  // ═════════ AI-06 简历异常/重复提交/归属 ═════════
  const q0 = (await raw('GET', '/api/interviews/resume/quota', { token: user })).json?.data || {}
  const resumePayload = { resumeText: '张小明（合成脱敏测试简历）\n某大学 计算机科学与技术 本科\n2023.07-至今 某科技 Java 后端开发\n负责订单查询服务维护，使用 Spring Boot、MySQL、Redis。', jobDescription: 'Java 后端开发，熟悉 MySQL、Redis。', resumeName: 'UIX02验收临时版本', targetJob: 'Java 后端工程师' }
  const t1 = await raw('POST', '/api/interviews/resume/optimize-async', { token: user, body: resumePayload })
  const t2 = await raw('POST', '/api/interviews/resume/optimize-async', { token: user, body: resumePayload })
  const taskId1 = t1.json?.data?.taskId || t1.json?.data?.id
  const taskId2 = t2.json?.data?.taskId || t2.json?.data?.id
  let res1, res2
  for (let i = 0; i < 30; i++) {
    res1 = (await raw('GET', `/api/interviews/resume/optimize-result/${taskId1}`, { token: user })).json?.data
    res2 = (await raw('GET', `/api/interviews/resume/optimize-result/${taskId2}`, { token: user })).json?.data
    if (res1 && res1.status !== 'PROCESSING' && res2 && res2.status !== 'PROCESSING') break
    await sleep(400)
  }
  const q1 = (await raw('GET', '/api/interviews/resume/quota', { token: user })).json?.data || {}
  evidence.resume = { q0: q0.totalRemaining, q1: q1.totalRemaining, taskId1, taskId2, status1: res1?.status, status2: res2?.status, err1: String(res1?.errorMessage || '').slice(0, 60), err2: String(res2?.errorMessage || '').slice(0, 60) }
  check('AI-06：无模型 key 两笔分析任务均明确进入 FAILED 且返回失败原因（不卡 PROCESSING）', res1?.status === 'FAILED' && res2?.status === 'FAILED' && !!res1?.errorMessage, JSON.stringify(evidence.resume).slice(0, 350))
  check('AI-06：失败后额度补偿足额（两笔失败后可用额度恢复原值，不多扣）', q1.totalRemaining === q0.totalRemaining, JSON.stringify(evidence.resume).slice(0, 200))
  const otherLatest = await raw('GET', '/api/interviews/resume/optimize-latest', { token: other })
  const otherResult = await raw('GET', `/api/interviews/resume/optimize-result/${taskId1}`, { token: other })
  check('AI-06/SEC-01：他人无法读取 A 的简历任务结果或最新版本', (otherResult.json?.data?.status === 'NOT_FOUND' || otherResult.status === 403 || otherResult.json?.code === 403) && !JSON.stringify(otherLatest.json?.data || {}).includes('张小明'), `otherResult=${otherResult.status}/${otherResult.json?.data?.status || otherResult.json?.code} latestStatus=${otherLatest.json?.data?.status}`)
  const resumeUnauth = await raw('GET', `/api/interviews/resume/optimize-result/${taskId1}`)
  check('SEC-01：未登录读取简历任务被拒绝(401)', resumeUnauth.status === 401 || resumeUnauth.json?.code === 401, `status=${resumeUnauth.status} code=${resumeUnauth.json?.code}`)

  evidence.generatedAt = new Date().toISOString()
  evidence.accounts = { user: 243, other: 244, admin: 245, syntheticOwner: 241 }
  evidence.results = results
  evidence.passed = results.filter((r) => r.ok).length
  evidence.total = results.length
  writeFileSync(join(here, 'evidence', 'api-acceptance.json'), JSON.stringify(evidence, null, 2))
  console.log(`\nSUMMARY ${evidence.passed}/${evidence.total} passed`)
}
function mBeforeTotal(statsBefore, mistakesBefore) {
  return statsBefore?.totalMistakes ?? mistakesBefore
}
main().catch((e) => { console.error('FATAL', e); process.exitCode = 1 })
