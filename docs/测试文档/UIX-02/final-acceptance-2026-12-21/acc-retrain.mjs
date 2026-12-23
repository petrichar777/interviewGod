/**
 * UIX-02 独立验收 AI-02（部分）：专项续练真实后端会话创建、固定 3 轮、来源场次关联、衍生列表。
 * 说明：环境未配置模型 key，SSE 多轮使用后端本地模板降级；结束后评估无法生成（需真实模型授权）。
 * 使用隔离合成场次 500111（uix02_user 241）作为来源。
 */
import { writeFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
const here = dirname(fileURLToPath(import.meta.url))
const API = 'http://localhost:8084'
const PW = process.env.UX_TEST_PASSWORD || ''
const results = []
const check = (name, ok, detail = '') => { results.push({ name, ok: !!ok, detail: String(detail).slice(0, 600) }); console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${ok ? '' : ` :: ${String(detail).slice(0, 260)}`}`) }
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
async function raw(method, path, { token, body } = {}) {
  const h = { 'Content-Type': 'application/json' }
  if (token) h.Authorization = `Bearer ${token}`
  const res = await fetch(API + path, { method, headers: h, body: body !== undefined ? JSON.stringify(body) : undefined })
  const text = await res.text()
  let json; try { json = JSON.parse(text) } catch { json = null }
  return { status: res.status, json, text, ct: res.headers.get('content-type') || '' }
}
const uuid = () => 'uixacc-rt-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 8)

async function main() {
  const token = (await raw('POST', '/api/auth/login', { body: { account: 'uix02_user', password: PW } })).json?.data?.token || ''
  check('前置：来源场次归属用户 uix02_user 登录成功', !!token)
  const sumBefore = (await raw('GET', '/api/dashboard/summary', { token })).json?.data || {}
  const created = await raw('POST', '/api/interviews/sessions/retrain', { token, body: { sourceSessionId: 500111, ability: '技术深度' } })
  const data = created.json?.data || {}
  const sid = data.sessionId
  const ev = { create: { status: created.status, code: created.json?.code, msg: created.json?.message, sessionId: sid, retrainAbility: data.retrainAbility, retrainSourceSessionId: data.retrainSourceSessionId, phase: data.interviewPhase, mode: data.mode, keys: Object.keys(data) } }
  check('AI-02：从报告维度启动专项续练成功创建会话', created.status === 200 && created.json?.code === 0 && Number.isFinite(sid) && (data.retrainSourceSessionId === 500111 || data.retrainAbility), JSON.stringify(ev.create).slice(0, 350))
  let detail = (await raw('GET', `/api/interviews/sessions/${sid}`, { token })).json?.data || {}
  ev.detail = { mode: detail.mode, retrain: detail.retrain, retrainFromSessionId: detail.retrainFromSessionId, phase: detail.interviewPhase, turnPlan: detail.turnPlan }
  check('AI-02：续练会话关联正确原场次（retrainFromSessionId=500111）且继承模式', detail.retrainFromSessionId === 500111 && detail.mode === 'COMPREHENSIVE', JSON.stringify(ev.detail).slice(0, 350))
  // 若为 PRECHECK 阶段则跳过预检
  if (detail.interviewPhase === 'PRECHECK') {
    const pre = await raw('POST', `/api/interviews/sessions/${sid}/precheck`, { token, body: { skipped: true, answers: [] } })
    check('AI-02：续练跳过预检成功', pre.status === 200 && pre.json?.code === 0, `code=${pre.json?.code} msg=${pre.json?.message}`)
    await sleep(1500)
  }
  // 最多推进 3 轮真实 SSE（后端模板降级），每轮观察状态
  const turnLogs = []
  let finishedBySse = false
  for (let turn = 1; turn <= 3; turn++) {
    const msgs = (await raw('GET', `/api/interviews/sessions/${sid}/messages`, { token })).json?.data || []
    const userCount = msgs.filter((m) => m.role === 'user').length
    if (msgs.some((m) => /已完成|面试已完成/.test(m.content || ''))) { finishedBySse = true; break }
    const resp = await raw('POST', `/api/interviews/sessions/${sid}/stream-answer`, { token, body: { content: `续练第 ${turn} 轮回答（脱敏）：说明缓存击穿处理方案，包括互斥重建、逻辑过期与监控指标。`, turnNo: userCount + 1, requestId: uuid(), durationMs: 2000 } })
    const hasDone = resp.text.includes('event:done')
    const isFinished = /"isFinished":true/.test(resp.text)
    turnLogs.push({ turn, userCountBefore: userCount, status: resp.status, ct: resp.ct, hasDone, isFinished, code: resp.json?.code, msg: resp.json?.message })
    if (isFinished) finishedBySse = true
    await sleep(600)
  }
  ev.turns = turnLogs
  const msgsFinal = (await raw('GET', `/api/interviews/sessions/${sid}/messages`, { token })).json?.data || []
  const userTurns = msgsFinal.filter((m) => m.role === 'user').length
  ev.afterTurns = { userTurns, totalMsgs: msgsFinal.length, lastKinds: msgsFinal.slice(-3).map((m) => `${m.role}:${m.turnNo}:${m.kind}`) }
  check('AI-02：专项续练固定 3 轮（3 轮作答后进入结束/反问收尾，不早停）', userTurns === 3 && (finishedBySse || turnLogs.some((t) => t.isFinished) || msgsFinal.some((m) => m.role === 'system')), JSON.stringify(ev.afterTurns).slice(0, 300))
  // 结束并尝试评估（无 key 预期明确失败）
  const fin = await raw('POST', `/api/interviews/sessions/${sid}/finish`, { token, body: {} })
  const evalResp = await raw('POST', `/api/interviews/sessions/${sid}/evaluate`, { token })
  ev.finish = { status: fin.status, code: fin.json?.code }
  ev.evaluate = { status: evalResp.status, code: evalResp.json?.code, msg: evalResp.json?.message }
  check('AI-02：无模型 key 时续练评估明确失败（报告生成需真实模型授权）', evalResp.json?.code !== 0, JSON.stringify(ev.evaluate).slice(0, 200))
  // 来源场次的衍生列表
  const derived = await raw('GET', `/api/interviews/sessions/500111/derived-sessions`, { token })
  const dList = derived.json?.data?.list || derived.json?.data || []
  check('AI-02：来源场次派生列表包含本次续练会话', derived.status === 200 && JSON.stringify(dList).includes(String(sid)), `status=${derived.status} data=${JSON.stringify(derived.json?.data).slice(0, 240)}`)
  // 统计/N02：普通报告列表不混入续练（按源码 SQL 排除；接口侧验证列表结构与续练不串场）
  const reports = await raw('GET', '/api/interviews/reports?page=1&size=20', { token })
  const rList = reports.json?.data?.list || []
  ev.reportsList = { count: rList.length, containsRetrain: rList.some((r) => r.sessionId === sid), sampleIds: rList.map((r) => r.sessionId) }
  check('AI-02：普通面试记录列表不包含专项续练场次（统计入口隔离）', reports.status === 200 && !rList.some((r) => r.sessionId === sid), JSON.stringify(ev.reportsList).slice(0, 280))
  const sumAfter = (await raw('GET', '/api/dashboard/summary', { token })).json?.data || {}
  ev.quota = { before: sumBefore.remainingDailyInterviews, after: sumAfter.remainingDailyInterviews, interviewCountBefore: sumBefore.interviewCount, interviewCountAfter: sumAfter.interviewCount }
  writeFileSync(join(here, 'evidence', 'retrain-partial.json'), JSON.stringify({ generatedAt: new Date().toISOString(), mode: '真实后端 8084 + 后端本地模板降级（无模型 key）', retrainSessionId: sid, results, detail: ev }, null, 2))
  console.log(`\nSUMMARY ${results.filter((r) => r.ok).length}/${results.length} passed; retrainSessionId=${sid}`)
}
main().catch((e) => { console.error('FATAL', e); process.exitCode = 1 })
