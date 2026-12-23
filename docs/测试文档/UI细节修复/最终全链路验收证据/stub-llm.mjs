// 本地 OpenAI 兼容模型桩（仅用于隔离验收：替代外部 DeepSeek API，不影响真实后端/数据库/前端）
import http from 'node:http'

const PORT = Number(process.env.STUB_PORT || 19090)
let state = { failNext: 0, delayMs: 0 }
const log = []

function json(res, status, obj) {
  const body = JSON.stringify(obj)
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Content-Length': Buffer.byteLength(body) })
  res.end(body)
}
function sleep(ms) { return new Promise((r) => setTimeout(r, ms)) }

function userTurnQuote(userText) {
  const m = userText.match(/\[候选人 第(\d+)轮\]\s*([^\n]+)/)
  if (!m) return { turnNo: 1, quote: '我会先说明结论再展开细节。' }
  const text = m[2].trim()
  return { turnNo: Number(m[1]), quote: text.slice(0, Math.min(20, text.length)) }
}

function buildReply(system, user) {
  // 1) 回放逐字输出通道
  if (system.includes('你是输出通道')) {
    const idx = user.indexOf('请逐字输出以下文本：\n')
    return { text: idx >= 0 ? user.slice(idx + '请逐字输出以下文本：\n'.length) : '回放内容' }
  }
  // 2) 开场说明与第一问
  if (system.includes('你正在主持一场模拟面试')) {
    return {
      text: '你好，我是本场模拟面试官，今天按综合能力引导式流程和你交流，共约 5 轮。我们将围绕项目经历、技术深度与系统设计逐步展开。第一问：请先介绍一段你最有代表性的项目经历，并说明你承担的核心职责。',
    }
  }
  // 3) 面试作答流式：点评 + 下一问 + 隐藏元数据
  if (system.includes('你是主持模拟面试的技术面试官')) {
    const body = [
      '### 回答点评',
      '【点评结论】回答主线清晰，能结合项目场景说明技术取舍，结论先行的意识较好。',
      '【参考思路】建议先给结论，再补充可验证的量化指标、边界条件与验证方式。',
      '【改进建议】补充具体压测数据与失败回放，并说明方案对比依据。',
      '',
      '### 下一问',
      '请结合你的项目，说明该方案在高并发场景下的瓶颈与优化取舍。',
      '',
      '<!-- IM_META:{"reviewType":"POSITIVE","coverage":"COMPLETE","nextAbility":""} -->',
    ].join('\n')
    return { text: body }
  }
  // 4) 资料预检
  if (system.includes('正在为一场模拟面试做资料预检')) {
    return {
      json: {
        brief: { summary: '候选人具备订单系统后端开发经验，负责查询链路优化。', requirements: ['熟悉 Java 并发与 JVM', '熟悉 MySQL 索引与事务'], highlights: ['负责订单查询链路改造'], gaps: [] },
        abilities: [
          { ability: 'Java 并发与线程池调优', expectedEvidence: '' },
          { ability: 'MySQL 索引与事务', expectedEvidence: '' },
          { ability: '分布式缓存一致性', expectedEvidence: '' },
        ],
        questions: [],
      },
    }
  }
  // 5) 覆盖清单
  if (system.includes('列出这场面试必须覆盖的')) {
    return {
      json: {
        abilities: [
          { ability: 'Java 并发与线程池调优', expectedEvidence: '' },
          { ability: 'MySQL 索引与事务', expectedEvidence: '' },
          { ability: '分布式缓存一致性', expectedEvidence: '' },
        ],
      },
    }
  }
  // 6) 面试评估报告
  if (system.includes('刚刚完成了一场') && system.includes('综合评分')) {
    const q = userTurnQuote(user)
    const isAlgo = system.includes('算法面试官')
    const dims = isAlgo
      ? ['算法正确性', '复杂度分析', '边界处理', '代码思维', '综合印象']
      : ['岗位匹配度', '项目经验', '技术深度', '沟通表达', '综合印象']
    const scores = [15, 14, 13, 15, 14]
    const payload = {
      totalScore: 71,
      summary: '你的项目主线表达清楚，能结合实际场景说明技术取舍。若补充可验证的量化数据与边界分析，整体说服力会更强。',
      dimensions: dims.map((name, i) => ({
        name,
        score: scores[i],
        maxScore: 20,
        comment: `在「${name}」维度有基本表现，建议补充更具体的证据与量化结果。`,
        evidence: [{ turnNo: q.turnNo, quote: q.quote }],
        evidenceInsufficient: false,
      })),
      highlights: '能够结合真实项目说明问题背景与处理方式，表达有条理。',
      improvements: '建议在回答中补充量化指标（如响应时间、吞吐量）与失败案例复盘。',
      suggestion: '下次作答按「结论—依据—量化结果—边界」四段式组织，并提前准备 2 个可验证的数据点。',
      resumeAdvice: '',
    }
    if (user.includes('候选人最后的反问')) {
      payload.reverseQuality = 'GOOD'
      payload.reverseComment = '反问聚焦团队技术挑战，体现出对岗位的关注。'
    }
    if (user.includes('本场面试应覆盖的能力清单')) {
      payload.coverageRate = 100
      payload.coverage = [
        { ability: 'Java 并发与线程池调优', covered: true, turnNo: 1, performance: '能说明线程池参数与队列取舍' },
        { ability: 'MySQL 索引与事务', covered: true, turnNo: 2, performance: '能结合执行计划说明索引优化' },
        { ability: '分布式缓存一致性', covered: false, turnNo: null, performance: '' },
      ]
    }
    return { json: payload }
  }
  // 7) 简历优化
  if (system.includes('简历优化顾问')) {
    const resume = (user.split('简历内容：\n')[1] || '').split('\n\n岗位描述（JD）：')[0].split('\n\n请严格按照')[0]
    const original = resume.slice(0, 160)
    const hasJd = user.includes('岗位描述（JD）：')
    return {
      json: {
        overallScore: 76,
        summary: '简历主线清晰，项目描述具体；建议补充量化结果并强化岗位关键词。',
        dimensions: [
          { name: '完整性', score: 19, maxScore: 25, comment: '关键模块齐全，教育背景与技能可再提炼。' },
          { name: '关键词匹配', score: 18, maxScore: 25, comment: '核心技术关键词覆盖较好，可补充岗位要求术语。' },
          { name: '结构清晰度', score: 20, maxScore: 25, comment: '层次分明，建议项目部分按 STAR 组织。' },
          { name: '表达量化度', score: 19, maxScore: 25, comment: '有优化方向，但缺少可验证数据。' },
        ],
        jdMatch: hasJd ? '与岗位 JD 的核心后端要求匹配良好，并发与数据库经验可再突出。' : '',
        jdRequirements: hasJd
          ? [
              { requirement: '熟悉 Java 并发与线程池', evidence: original.slice(0, 20), status: '已具备', action: '补充线程池参数与压测结果' },
              { requirement: '熟悉 MySQL 索引优化', evidence: '', status: '表达不足', action: '在项目经历中补充索引优化前后对比' },
            ]
          : [],
        sectionAdvice: [
          {
            sectionName: '项目经历',
            originalSummary: '描述了订单查询链路改造项目。',
            originalText: original,
            rewrittenText: original + '\n【待补充：建议填写 响应时间与吞吐量 指标】',
            suggestion: '按「背景—行动—结果」重组，并补充可验证指标。',
          },
        ],
        interviewInsights: [],
      },
    }
  }
  // 8) 反问建议
  if (system.includes('正在为刚结束面试的候选人准备反问建议')) {
    return { json: { questions: ['团队目前最看重哪类技术挑战？', '这个岗位半年后最希望看到什么结果？', '团队如何评估技术方案的取舍？'] } }
  }
  // 9) 反问回答
  if (system.includes('回答候选人的反问')) {
    return { text: '我们团队重视在真实业务约束下做技术取舍，也会用可验证的指标衡量方案效果。' }
  }
  // 10) 点评质量分类
  if (system.includes('严格的技术面试评审助手')) {
    return { json: { reviewType: 'POSITIVE' } }
  }
  // 11) 题目审核（Zhipu 兼容）
  if (system.includes('出题审核专家') || system.includes('审查以下面试题目')) {
    return { json: { correct: true, confidence: 9, issues: [] } }
  }
  // 12) 算法流程
  if (system.includes('算法面试流程设计器')) {
    return { json: { steps: ['朴素解法与复杂度', '优化思路与数据结构', '边界条件与异常输入', '变式迁移与总结'] } }
  }
  // 13) 参考答法
  if (system.includes('keyPoints') && system.includes('参考表达')) {
    return { json: { keyPoints: ['结论', '依据', '边界'], content: '建议先给结论，再用项目证据与量化结果支撑，最后补充边界与取舍。' } }
  }
  // 14) 提示 / 换问 / 其他文本
  if (system.includes('方向性提示')) {
    return { text: '可以从数据一致性与失败回放两个角度先展开思考。' }
  }
  if (system.includes('换个角度') || system.includes('重述')) {
    return { text: '换一个角度问：如果系统流量增长十倍，你会优先排查哪一环？' }
  }
  return { text: '收到。请结合你的项目经历，给出更具体的结论、依据与量化结果。' }
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, 'http://127.0.0.1')
  if (req.method === 'GET' && url.pathname === '/v1/models') {
    return json(res, 200, { object: 'list', data: [{ id: 'stub-model', object: 'model' }] })
  }
  if (req.method === 'POST' && url.pathname === '/__control') {
    let body = ''
    for await (const c of req) body += c
    const data = JSON.parse(body || '{}')
    state = { ...state, ...data }
    return json(res, 200, { state })
  }
  if (req.method === 'GET' && url.pathname === '/__log') {
    return json(res, 200, { log: log.slice(-100), state })
  }
  if (req.method === 'POST' && url.pathname.endsWith('/chat/completions')) {
    let raw = ''
    for await (const c of req) raw += c
    let body
    try { body = JSON.parse(raw) } catch { return json(res, 400, { error: { message: 'bad json' } }) }
    const messages = body.messages || []
    const system = messages.filter((m) => m.role === 'system').map((m) => m.content).join('\n')
    const user = messages.filter((m) => m.role === 'user').map((m) => m.content).join('\n')
    const kind = system.slice(0, 24)
    log.push({ at: new Date().toISOString(), stream: !!body.stream, kind, userHead: user.slice(0, 60) })
    if (state.failNext > 0) {
      state.failNext -= 1
      return json(res, 503, { error: { message: 'stub upstream failure' } })
    }
    if (state.delayMs > 0) await sleep(state.delayMs)
    const reply = buildReply(system, user)
    const content = reply.json ? JSON.stringify(reply.json) : reply.text
    if (body.stream) {
      res.writeHead(200, { 'Content-Type': 'text/event-stream; charset=utf-8', 'Cache-Control': 'no-cache', Connection: 'keep-alive' })
      const pieces = content.match(/[\s\S]{1,18}/g) || [content]
      for (const piece of pieces) {
        res.write(`data: ${JSON.stringify({ id: 'stub', object: 'chat.completion.chunk', model: body.model || 'stub-model', choices: [{ index: 0, delta: { content: piece }, finish_reason: null }] })}\n\n`)
        await sleep(15)
      }
      res.write(`data: ${JSON.stringify({ id: 'stub', object: 'chat.completion.chunk', model: body.model || 'stub-model', choices: [{ index: 0, delta: {}, finish_reason: 'stop' }] })}\n\n`)
      res.write('data: [DONE]\n\n')
      res.end()
      return
    }
    return json(res, 200, {
      id: 'stub-' + Date.now(),
      object: 'chat.completion',
      model: body.model || 'stub-model',
      choices: [{ index: 0, message: { role: 'assistant', content }, finish_reason: 'stop' }],
      usage: { prompt_tokens: Math.ceil((system.length + user.length) / 2), completion_tokens: Math.ceil(content.length / 2), total_tokens: 100 },
    })
  }
  json(res, 404, { error: { message: 'not found' } })
})
server.listen(PORT, '127.0.0.1', () => console.log(`stub-llm listening on ${PORT}`))
