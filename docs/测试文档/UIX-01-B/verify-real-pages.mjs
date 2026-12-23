/**
 * UIX-01-B 真实页面浏览器验证（Vite dev + Chrome CDP + 脱敏模拟 API 拦截）。
 *
 * 目的：在 A 交付的公共外壳（AppLayout / UserSidebar / MobileBottomNav）内加载 B 负责的
 * 真实 Vue 页面（InterviewSetup / Precheck / Chat / Report / Resume），验证布局、状态与
 * 关键交互，并保存实际渲染截图与检查结果。
 *
 * 声明：API 响应由 CDP Fetch 拦截返回脱敏模拟数据（无真实后端/账号/数据库），
 * 属于「模拟接口的真实前端渲染验证」，不是端到端业务验收。
 *
 * 用法：node docs/测试文档/UIX-01-B/verify-real-pages.mjs
 */
import { spawn, spawnSync } from 'node:child_process'
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const repo = resolve(here, '../../..')
const frontDir = join(repo, 'Front')
const shotsDir = join(here, 'screenshots')
mkdirSync(shotsDir, { recursive: true })

const PORT = 5179
const CDP_PORT = 9336
const CHROME = process.env.CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

// ───────────────────────── 脱敏模拟数据 ─────────────────────────
const USER = { id: 7, username: '文杰', email: 'demo@example.com', role: 'USER', status: 1, continuousCheckinDays: 8, doneQuestionCount: 186 }
const FLAGS = { coverageDriven: true, minTurns: 5, maxTurns: 8, fallbackTurns: 6, trainingMode: true, prescriptionReport: true }
const SUMMARY = { interviewQuotaAvailable: true, remainingDailyInterviews: 4, maxDailyInterviews: 6, continuousCheckinDays: 8 }

const PRECHECK = {
  status: 'READY',
  degraded: false,
  brief: {
    summary: '计算机相关专业在读，主攻 Java 后端方向；有订单中心查询链路重构的项目经历，关注接口性能与数据库索引优化。',
    requirements: ['熟悉 Java、Spring Boot', '掌握 MySQL 索引优化与慢查询排查', '具备良好的数据结构与算法基础'],
    highlights: ['我负责查询链路改造和慢 SQL 优化', '使用联合索引与统计逻辑缓存降低列表页耗时'],
    gaps: ['项目中的量化成果是否可复述', '高并发场景下的取舍与边界条件'],
  },
  abilities: [{ ability: 'Java 基础与集合' }, { ability: 'MySQL 索引与事务' }, { ability: 'Redis 缓存设计' }, { ability: '项目经历与问题排查' }],
  questions: [
    { question: '订单中心重构里，你个人具体负责了哪一部分？', reason: '简历写的是团队成果，想确认你的实际职责边界。' },
    { question: '算法题你更习惯用哪种语言作答？', reason: '用于调整追问时的术语与代码表达。' },
  ],
}

const SESSION_56 = {
  sessionId: 56,
  sessionCode: 'S-56',
  title: 'Java 后端开发工程师（实习） - 模拟面试',
  mode: 'COMPREHENSIVE',
  style: 'GUIDED',
  status: 'IN_PROGRESS',
  welcomeText: '',
  algoFlow: null,
  startedAt: '2026-12-18T10:00:00',
  finishedAt: null,
  interviewPhase: 'PRECHECK',
  precheck: PRECHECK,
  featureFlags: FLAGS,
  turnPlan: null,
}

const TURN_PLAN = {
  strategy: 'COVERAGE_DRIVEN',
  totalTurns: 6,
  plannedAbilities: 4,
  coveredAbilities: 1,
  currentTurn: 3,
  goals: [
    { turnNo: 1, ability: 'Java 基础与集合', angle: 'PRINCIPLE', angleLabel: '原理理解', covered: true },
    { turnNo: 2, ability: 'MySQL 索引与事务', angle: 'EXECUTION', angleLabel: '落地方案', covered: false },
    { turnNo: 3, ability: 'MySQL 索引与事务', angle: 'TRADEOFF', angleLabel: '深挖取舍', covered: false },
  ],
}
const STAGE_FLOW = { steps: ['基础能力', '项目经历', '技术深挖', '反问与总结'], turnStageMap: [1, 2, 2, 3, 3, 4], expectedTurns: 6, minMinutes: 15, maxMinutes: 30 }
const COVERAGE = [
  { ability: 'Java 基础与集合', expectedEvidence: '熟悉 Java 集合与并发基础', covered: true, turnNo: 1, performance: '能说明集合选型与扩容的影响' },
  { ability: 'MySQL 索引与事务', expectedEvidence: '掌握 MySQL 索引优化与慢查询排查', covered: true, turnNo: 2, performance: '联合索引顺序与最左前缀解释清晰' },
  { ability: 'Redis 缓存设计', expectedEvidence: '使用 Redis 做缓存设计', covered: false, turnNo: null, performance: null },
  { ability: '分布式与高并发', expectedEvidence: '', covered: false, turnNo: null, performance: null },
]

const CHAT_MESSAGES = [
  { id: 1001, role: 'assistant', kind: 'QUESTION', turnNo: 1, content: '先做个简单的自我介绍吧。重点讲讲你和这个岗位最匹配的一段项目经历，以及你在其中具体负责的部分。', createdAt: '2026-12-18T10:02:00', contentFormat: 'MARKDOWN', typing: false },
  { id: 1002, role: 'user', kind: 'ANSWER', turnNo: 1, content: '我是计算机专业应届生，主要做 Java 后端。最近一段项目是订单中心重构，我负责查询链路和慢 SQL 优化。先结论：我主要负责查询链路改造，不包含写入链路。', createdAt: '2026-12-18T10:03:10', typing: false },
  { id: 1003, role: 'assistant', kind: 'ASSISTANT', turnNo: 2, content: '你提到给高频查询补了联合索引。如果一个查询同时涉及 status、created_at 和 user_id，你会怎么设计联合索引的顺序？', reviewType: 'POSITIVE', reviewTitle: '答得不错', reviewContent: '背景交代清楚，能直接落到订单中心项目并说明职责边界。可以再补一个可核实的量化结果。', createdAt: '2026-12-18T10:03:30', contentFormat: 'MARKDOWN', typing: false },
  { id: 1004, role: 'user', kind: 'ANSWER', turnNo: 2, content: '等值列在前、范围列在后，所以我会把 user_id 和 status 按区分度排前面，created_at 放最后；同时尽量让查询走覆盖索引，避免回表。', createdAt: '2026-12-18T10:04:20', typing: false },
  { id: 1005, role: 'assistant', kind: 'QUESTION', turnNo: 3, content: '如果这条查询对应的高频接口 QPS 提升 10 倍，你现在的方案还成立吗？说说你的容量估算与降级顺序。', createdAt: '2026-12-18T10:04:40', contentFormat: 'MARKDOWN', typing: false },
]

const SESSION_55 = {
  sessionId: 55,
  sessionCode: 'S-55',
  title: 'Java 后端开发工程师（实习） - 模拟面试',
  mode: 'COMPREHENSIVE',
  style: 'GUIDED',
  status: 'IN_PROGRESS',
  welcomeText: '面试已开始，本次对话记录将被保存。深呼吸，放轻松。',
  algoFlow: null,
  startedAt: '2026-12-18T10:02:00',
  finishedAt: null,
  interviewPhase: 'QA',
  simulationMode: 'TRAINING',
  featureFlags: FLAGS,
  hintRemaining: 2,
  rephraseRemaining: 1,
  turnPlan: TURN_PLAN,
  stageFlow: STAGE_FLOW,
  questionDurations: { 1: 82000, 2: 64000 },
  trainingSummary: { hintCount: 0, skipCount: 0, skippedAbilities: [] },
  degraded: false,
}

const REPORT_ITEMS = [
  { sessionId: 10, title: 'Java 后端开发工程师（实习） - 模拟面试', mode: 'COMPREHENSIVE', style: 'GUIDED', totalScore: 82, finishedAt: '2026-12-16T20:14:00', turnCount: 6, coverageRate: 75, isRetrain: false },
  { sessionId: 9, title: 'Java 后端开发工程师（实习） - 模拟面试', mode: 'COMPREHENSIVE', style: 'GUIDED', totalScore: 74, finishedAt: '2026-12-14T19:30:00', turnCount: 5, coverageRate: 50, isRetrain: false },
  { sessionId: 8, title: '算法工程师实习生 - 算法面试', mode: 'ALGORITHM', style: 'PRESSURE', totalScore: 68, finishedAt: '2026-12-12T15:05:00', turnCount: 3, coverageRate: null, isRetrain: false },
  { sessionId: 7, title: 'Java 后端开发工程师（实习） - 模拟面试', mode: 'COMPREHENSIVE', style: 'GUIDED', totalScore: null, finishedAt: '2026-12-08T11:20:00', turnCount: 4, coverageRate: null, isRetrain: false },
]

const REPORT_DETAIL_10 = {
  totalScore: 82,
  summary: '整体表现稳健：基础概念回答准确，能在追问中回到真实项目和取舍理由；表达结构清晰，先给结论再展开。\n主要短板在于量化结果与系统边界：项目收益有描述但缺少可核实的前后对比，高并发场景下的容量估算和降级方案展开不足。',
  dimensions: [
    {
      name: '专业知识',
      score: 32,
      maxScore: 40,
      comment: '基础概念准确，能区分聚簇索引与二级索引的回表过程；对缓存一致性只提到删除缓存，缺少延迟双删或版本号的取舍说明。',
      evidence: [{ turnNo: 2, quote: '等值列在前、范围列在后，避免索引失效' }],
    },
    {
      name: '项目经历',
      score: 26,
      maxScore: 35,
      comment: '能讲清职责边界与排查路径，但收益缺少前后对比数据；被追问“QPS 提升 10 倍怎么办”时，容量估算和降级顺序没有展开。',
      evidence: [{ turnNo: 1, quote: '我负责查询链路改造和慢 SQL 优化' }, { turnNo: 3, quote: '如果 QPS 涨 10 倍，我会先加机器和 Redis 缓存' }],
    },
    {
      name: '沟通表达',
      score: 24,
      maxScore: 25,
      comment: '回答有结构，先给结论再展开依据，术语使用准确；遇到不确定的问题会明确说明边界。',
      evidence: [{ turnNo: 1, quote: '先结论：我主要负责查询链路改造' }],
    },
    { name: '系统设计', score: null, maxScore: 25, comment: '', evidenceInsufficient: true },
  ],
  highlights: '能结合订单中心重构的真实经历说明索引设计依据，并主动提到慢查询定位过程；表达有结构，能先给结论再展开依据。',
  improvements: '补充可核实的量化结果（优化前后的耗时、QPS 或数据量级）；遇到“QPS 提升 10 倍”这类追问，先给容量估算思路与降级边界，再谈具体组件。',
  suggestion: '先补齐“高并发场景下 Redis 与数据库的一致性取舍”，再练 2 道系统设计口述题；每题限时 2 分钟，强制包含容量估算与降级顺序。',
  resumeAdvice: '订单中心重构这一条把“接口响应变快”替换为可核实的指标对比，并写明你的个人职责；可到「简历优化」逐段改写后导出。',
  coveragePlan: COVERAGE,
  coverageRate: 75,
  sessionDegraded: false,
  sessionDegradedNotice: null,
  retrainSession: false,
  retrainNotice: null,
  retrainAbility: null,
}

const SESSION_10 = {
  sessionId: 10,
  sessionCode: 'S-10',
  title: 'Java 后端开发工程师（实习） - 模拟面试',
  mode: 'COMPREHENSIVE',
  style: 'GUIDED',
  status: 'FINISHED',
  welcomeText: '',
  algoFlow: null,
  startedAt: '2026-12-16T20:14:00',
  finishedAt: '2026-12-16T20:41:00',
  interviewPhase: 'EVALUATING',
  featureFlags: FLAGS,
  turnPlan: { strategy: 'COVERAGE_DRIVEN', totalTurns: 6, plannedAbilities: 4, coveredAbilities: 3, goals: [] },
  questionDurations: { 1: 82000, 2: 64000, 3: 97000, 4: 58000, 5: 73000, 6: 41000 },
  trainingSummary: { hintCount: 1, skipCount: 0, skippedAbilities: [] },
  retrain: false,
  degraded: false,
}

const REPORT_MESSAGES = [
  { id: 2001, role: 'assistant', kind: 'QUESTION', turnNo: 1, content: '先做个简单的自我介绍，重点讲讲你和这个岗位最匹配的一段项目经历。', createdAt: '2026-12-16T20:14:20', contentFormat: 'MARKDOWN' },
  { id: 2002, role: 'user', kind: 'ANSWER', turnNo: 1, content: '我负责查询链路改造和慢 SQL 优化。先结论：我主要负责查询链路改造，不包含写入链路。', createdAt: '2026-12-16T20:15:30' },
  { id: 2003, role: 'assistant', kind: 'ASSISTANT', turnNo: 2, content: '你提到给高频查询补了联合索引。联合索引的顺序你会怎么设计？', reviewType: 'POSITIVE', reviewContent: '顺序判断正确，也提到了避免索引失效。', createdAt: '2026-12-16T20:15:50', contentFormat: 'MARKDOWN' },
  { id: 2004, role: 'user', kind: 'ANSWER', turnNo: 2, content: '等值列在前、范围列在后，把区分度高的列放前面。', createdAt: '2026-12-16T20:16:40' },
  { id: 2005, role: 'assistant', kind: 'ASSISTANT', turnNo: 3, content: '如果这条链路 QPS 提升 10 倍，你现在的方案还成立吗？', reviewType: 'IMPROVE', reviewContent: '回答了会加机器和加缓存，但缺少容量估算与降级顺序。', createdAt: '2026-12-16T20:17:00', contentFormat: 'MARKDOWN' },
  { id: 2006, role: 'user', kind: 'ANSWER', turnNo: 3, content: '如果 QPS 涨 10 倍，我会先加机器和 Redis 缓存，再看数据库能不能扛住。', createdAt: '2026-12-16T20:17:50' },
]

const SAMPLE_ANSWERS = {
  totalCount: 3,
  readyCount: 3,
  items: {
    沟通表达: { status: 'READY', message: '', content: '“我主要负责订单中心查询链路的改造。先给结论：列表页高峰期变慢，定位到两条慢 SQL 后，通过联合索引和统计逻辑缓存把接口耗时从约 180ms 降到 45ms（示例数据）。”', keyPoints: ['先给结论再展开依据', '用第 1 轮的原话说明排查过程', '遇到不确定的问题明确边界'], evidenceQuotes: ['先结论：我主要负责查询链路改造'] },
    项目经历: { status: 'READY', message: '', content: '“我负责查询链路改造。定位方式是用慢查询日志和执行计划，发现两条高频列表 SQL 没有走联合索引；调整后高频接口平均耗时从约 180ms 降到 45ms（示例数据）。”', keyPoints: ['补充可核实的量化结果', '说明定位方法与个人职责', '边界：没有真实数据时给出估算口径'], evidenceQuotes: ['我负责查询链路改造和慢 SQL 优化'] },
    专业知识: { status: 'READY', message: '', content: '“更新数据库后删除缓存，并补充延迟双删或版本号方案的适用场景。”', keyPoints: ['概念准确', '补充缓存一致性的取舍', '结合项目说明实际采用哪种方案'], evidenceQuotes: ['等值列在前、范围列在后'] },
  },
}

const DERIVED = [{ sessionId: 57, title: '专项练习 · MySQL 索引与事务', turnCount: 3, totalScore: 71 }]

const RESUME_TEXT = '教育背景\nXX大学 计算机科学与技术 本科 2019.09-2023.06\n主修课程：数据结构、操作系统、计算机网络、数据库原理\n\n专业技能\n熟悉 Java、Spring Boot、MyBatis；掌握 MySQL 索引优化与慢查询排查；使用 Redis 做缓存设计；了解 Docker、Git。\n\n项目经历\n订单中心重构（核心交易链路）：负责查询链路和慢 SQL 优化，梳理慢查询日志为高频查询补联合索引，接口响应变快了一些。\n\n校园经历\n担任技术社团负责人，组织过 3 场后端技术分享。'
const RESUME_JD = '岗位职责：负责后端服务设计与开发，参与订单相关系统的性能优化。\n任职要求：熟悉 Java、Spring Boot；掌握 MySQL 索引优化与慢查询排查；熟悉 Redis 缓存设计；有分布式或高并发项目经验优先。'

const RESUME_LATEST = {
  status: 'DONE',
  taskId: 'task-demo-1',
  resumeText: RESUME_TEXT,
  jobDescription: RESUME_JD,
  result: {
    overallScore: 78,
    summary: '整体结构完整、技术栈与目标岗位匹配度较高，能看出真实项目经历；主要提升空间在项目成果的量化表达和部分模块的关键词覆盖。',
    dimensions: [
      { name: '完整性', score: 18, maxScore: 25, comment: '缺少可核实的项目成果数据；教育背景未写主修课程或排名。' },
      { name: '关键词', score: 20, maxScore: 25, comment: 'Java、Spring Boot、MySQL、Redis 均已出现；JD 中的“高并发”“分布式”无对应表述。' },
      { name: '结构', score: 19, maxScore: 25, comment: '分段清晰；项目经历中“职责”与“成果”混写在同一段，建议拆分。' },
      { name: '表达', score: 21, maxScore: 25, comment: '用词准确、动作明确；部分句子偏口语化，可改为“负责 / 主导 / 优化”的书面表达。' },
    ],
    jdMatch: '你的技术栈与岗位要求整体匹配：Java、Spring Boot、MySQL 索引优化都有直接证据；Redis 只写到“使用”，缺少缓存设计细节；“分布式 / 高并发”在简历中没有对应经历。',
    jdRequirements: [
      { requirement: '熟悉 Java、Spring Boot', evidence: '使用 Java + Spring Boot 完成订单中心查询链路开发与接口重构。', status: '已具备', action: '保留；可补充项目规模增强可信度。' },
      { requirement: '掌握 MySQL 索引优化与慢查询排查', evidence: '通过慢查询日志与执行计划定位瓶颈，为高频查询设计联合索引。', status: '已具备', action: '把“优化了查询”补成优化前后的耗时对比。' },
      { requirement: '熟悉 Redis 缓存设计', evidence: '熟悉 Redis 缓存设计（仅一句话，无具体场景与取舍）。', status: '表达不足', action: '补充缓存穿透/过期策略/一致性取舍中的任一真实做法，不要虚构。' },
      { requirement: '有分布式或高并发项目经验', evidence: '', status: '缺失', action: '如有相关经历请补充具体场景；没有则不要编造。' },
    ],
    sectionAdvice: [
      { sectionName: '教育背景', originalText: 'XX大学 计算机科学与技术 本科 2019.09-2023.06\n主修课程：数据结构、操作系统、计算机网络、数据库原理', originalSummary: 'XX大学 计算机科学与技术 本科 2019.09-2023.06', rewrittenText: 'XX大学 计算机科学与技术 本科（2019.09–2023.06）\n主修课程：数据结构、操作系统、计算机网络、数据库原理；GPA 3.6/4.0（排名前 20%）', suggestion: '统一时间格式，并补充可核实的 GPA 或排名，增强可信度。' },
      { sectionName: '专业技能', originalText: '熟悉 Java、Spring Boot、MyBatis；掌握 MySQL 索引优化与慢查询排查；使用 Redis 做缓存设计；了解 Docker、Git。', originalSummary: '熟悉 Java、Spring Boot、MyBatis', rewrittenText: '熟悉 Java、Spring Boot、MyBatis；掌握 MySQL 索引优化与慢查询排查，能结合执行计划进行 SQL 调优；了解 Redis 缓存设计；熟悉 Docker、Git 协作流程。', suggestion: '把“熟练/掌握”对应到具体能力动作，弱化无法证明的表述。' },
      { sectionName: '项目经历 · 订单中心', originalText: '订单中心重构（核心交易链路）：负责查询链路和慢 SQL 优化，梳理慢查询日志为高频查询补联合索引，接口响应变快了一些。', originalSummary: '订单中心重构（核心交易链路）', rewrittenText: '订单中心重构（核心交易链路）：主导查询链路改造与慢 SQL 优化，梳理慢查询日志并基于执行计划为高频查询设计联合索引，高频列表接口平均响应耗时由 180ms 降至 45ms（示例数据，请核对）。', suggestion: '把“响应变快”改成可核实的指标对比，并写明个人职责与定位方式。', needsSupplement: false },
      { sectionName: '校园经历', originalText: '担任技术社团负责人，组织过 3 场后端技术分享。', originalSummary: '担任技术社团负责人', rewrittenText: '', suggestion: '如与岗位相关性弱，保持精简即可；不必强行扩写。', needsSupplement: true, supplementHint: '缺少可核实的参与人数或分享效果' },
    ],
    interviewInsights: [
      '最近一场模拟面试中，项目量化结果被追问两次；简历里把“响应变快”补成可核实的前后对比，能同时改善简历和面试表达。',
      '“Redis 缓存设计”在面试中只答到删除缓存；如确有相关实践，建议在项目中补充缓存一致性或过期策略的处理。',
    ],
  },
}

const RESUME_HISTORY = [
  { taskId: 'task-demo-1', resumeName: '后端开发-主版本', targetJob: 'Java 后端工程师', status: 'DONE', overallScore: 78, summary: '整体结构完整、技术栈匹配度较高；项目成果量化不足。', createdAt: '2026-12-16T21:40:00', dimensions: [{ name: '完整性', score: 18, maxScore: 25 }, { name: '关键词', score: 20, maxScore: 25 }, { name: '结构', score: 19, maxScore: 25 }, { name: '表达', score: 21, maxScore: 25 }] },
  { taskId: 'task-demo-0', resumeName: '后端开发-上一版', targetJob: 'Java 后端工程师', status: 'DONE', overallScore: 71, summary: '技能与项目经历较完整，缺少 Redis 与慢查询相关关键词。', createdAt: '2026-12-12T19:05:00', dimensions: [{ name: '完整性', score: 15, maxScore: 25 }, { name: '关键词', score: 17, maxScore: 25 }, { name: '结构', score: 19, maxScore: 25 }, { name: '表达', score: 20, maxScore: 25 }] },
  { taskId: 'task-demo-algo', resumeName: '算法实习投递版', targetJob: '算法实习生', status: 'DONE', overallScore: 66, summary: '算法竞赛经历突出，但工程实践与岗位要求关联较弱。', createdAt: '2026-12-08T15:22:00', dimensions: [{ name: '完整性', score: 15, maxScore: 25 }, { name: '关键词', score: 17, maxScore: 25 }] },
]

const unmatched = new Set()
// 场景开关：仅验证脚本使用（模拟接口失败/空数据），不影响页面代码
const mockFlags = { failSummary: false, emptyReports: false, failMessages: false, failSessionInfo: false, failMessages11: false }
function errorResponse(message) {
  return { code: 500, message, data: null }
}

function jsonResponse(method, url) {
  const { pathname } = new URL(url)
  const p = pathname.replace(/^\/api/, '')
  const ok = (data) => ({ code: 0, message: 'ok', data })
  if (method === 'OPTIONS') return { code: 0, message: 'ok', data: null }
  if (p === '/users/me') return ok(USER)
  if (p === '/interviews/feature-flags') return ok(FLAGS)
  if (p === '/dashboard/summary') return mockFlags.failSummary ? errorResponse('模拟首页接口失败') : ok(SUMMARY)
  if (p === '/interviews/reports') {
    if (mockFlags.emptyReports) return ok({ list: [], page: 1, size: 8, total: 0, scoredCount: 0, avgScore: 0, maxScore: 0 })
    return ok({ list: REPORT_ITEMS, page: 1, size: 8, total: REPORT_ITEMS.length, scoredCount: 3, avgScore: 75, maxScore: 82 })
  }
  if (p === '/interviews/reports/trend') return ok([
    { ...REPORT_ITEMS[3], sessionId: 6, totalScore: 64, turnCount: 4 },
    { ...REPORT_ITEMS[2], sessionId: 8, totalScore: 68, turnCount: 3 },
    { ...REPORT_ITEMS[1], sessionId: 9, totalScore: 74, turnCount: 5 },
    { ...REPORT_ITEMS[0], sessionId: 10, totalScore: 82, turnCount: 6 },
  ])
  if (p === '/interviews/resume/quota') return ok({ remainingResumeOptimizations: 2, maxResumeOptimizations: 5, totalRemaining: 3, baseRemaining: 2, extraRemaining: 1 })
  if (p === '/interviews/resume/optimize-latest') return ok(RESUME_LATEST)
  if (p === '/interviews/resume/optimize-history') return ok(RESUME_HISTORY)
  let m
  if ((m = p.match(/^\/interviews\/reports\/(\d+)$/)) && method === 'GET') {
    if (m[1] === '10') return ok(REPORT_DETAIL_10)
    if (m[1] === '11') return ok({ ...REPORT_DETAIL_10, totalScore: 71, summary: '另一个场次的报告总结（脱敏示例）。' })
    if (m[1] === '57') return ok({ ...REPORT_DETAIL_10, totalScore: 71, summary: '专项练习（Example）：MySQL 索引与事务三角度作答记录。', coveragePlan: [], coverageRate: null, retrainSession: true, retrainNotice: '专项练习完成了 3 轮固定训练，结论仅针对该能力项。' })
    return ok(REPORT_DETAIL_10)
  }
  if ((m = p.match(/^\/interviews\/sessions\/(\d+)$/)) && method === 'GET') {
    if (m[1] === '10' && mockFlags.failSessionInfo) return errorResponse('模拟会话信息失败')
    if (m[1] === '56') return ok(SESSION_56)
    if (m[1] === '55') return ok(SESSION_55)
    if (m[1] === '10') return ok(SESSION_10)
    if (m[1] === '11') return ok({ ...SESSION_10, sessionId: 11, title: '另一个场次', mode: 'ALGORITHM', style: 'PRESSURE', finishedAt: '2026-12-15T09:00:00' })
    if (m[1] === '57') return ok({ ...SESSION_10, sessionId: 57, title: '专项练习 · MySQL 索引与事务' })
    return ok(SESSION_10)
  }
  if ((m = p.match(/^\/interviews\/sessions\/(\d+)\/messages$/))) {
    if (m[1] === '10' && mockFlags.failMessages) return errorResponse('模拟消息接口超时')
    if (m[1] === '11') {
      if (mockFlags.failMessages11) return errorResponse('模拟消息接口超时')
      return ok(REPORT_MESSAGES)
    }
    if (m[1] === '55') return ok(CHAT_MESSAGES)
    if (m[1] === '56') return ok([])
    return ok(REPORT_MESSAGES)
  }
  if ((m = p.match(/^\/interviews\/sessions\/(\d+)\/coverage$/))) return ok({ status: 'READY', items: COVERAGE })
  if ((m = p.match(/^\/interviews\/sessions\/(\d+)\/derived-sessions$/))) return ok({ items: m[1] === '10' ? DERIVED : [] })
  if ((m = p.match(/^\/interviews\/sessions\/(\d+)\/reverse-qa$/))) {
    return ok({ status: 'READY', suggestions: [], submittedQuestion: '团队目前的技术挑战是什么，新人大概多久能独立负责模块？', answer: '目前主要是老系统拆分和监控补齐，新人一般 1–2 个月可以独立负责一个子模块。', feedbackStatus: 'READY', quality: 'good', comment: '问题与岗位成长相关，能体现入职后的预期管理；如果能追问到团队协作或评价标准会更完整。' })
  }
  if ((m = p.match(/^\/interviews\/sessions\/(\d+)\/sample-answers$/))) {
    if (method === 'POST') return ok({ status: 'READY', content: '示例表达', keyPoints: ['结论', '依据', '边界'], evidenceQuotes: ['示例原话'] })
    return ok(SAMPLE_ANSWERS)
  }
  if ((m = p.match(/^\/interviews\/sessions\/(\d+)\/related-questions$/))) return ok({ count: 2, questions: [{ id: 1, stem: 'MySQL 联合索引的最左前缀原则' }], practicePath: '/app/practice' })
  if (method === 'POST') return ok(null)
  unmatched.add(`${method} ${pathname}`)
  return { code: 0, message: 'ok', data: null }
}

// ───────────────────────── 进程与 CDP ─────────────────────────
let viteProc
let chromeProc
let ws
let nextId = 1
const pending = new Map()
const events = []

function send(method, params = {}, sessionId) {
  const id = nextId++
  return new Promise((resolve, reject) => {
    pending.set(id, { resolve, reject })
    ws.send(JSON.stringify({ id, method, params, sessionId }))
  })
}
function waitEvent(method, predicate = () => true, timeout = 15000) {
  return new Promise((resolve, reject) => {
    const started = Date.now()
    const tick = () => {
      const hit = events.findIndex((e) => e.method === method && predicate(e.params))
      if (hit >= 0) {
        const [ev] = events.splice(hit, 1)
        return resolve(ev.params)
      }
      if (Date.now() - started > timeout) return reject(new Error(`timeout waiting ${method}`))
      setTimeout(tick, 25)
    }
    tick()
  })
}

async function waitForUrl(url, tries = 120) {
  for (let i = 0; i < tries; i++) {
    try {
      const res = await fetch(url)
      if (res.ok) return true
    } catch {
      /* retry */
    }
    await sleep(250)
  }
  return false
}

const results = []
const runtimeIssues = []
let sessionId
let pageReady = false
const check = (name, ok, detail = '') => {
  results.push({ name, ok: !!ok, detail: String(detail).slice(0, 300) })
  if (!ok) runtimeIssues.push(`${name}: ${detail}`)
}

async function evaluate(expression) {
  const res = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true }, sessionId)
  if (res.exceptionDetails) {
    const desc = res.exceptionDetails.exception?.description || res.exceptionDetails.text || 'evaluate failed'
    throw new Error(desc)
  }
  return res.result?.value
}

async function waitFor(expression, timeout = 6000) {
  const started = Date.now()
  while (Date.now() - started < timeout) {
    try {
      if (await evaluate(expression)) return true
    } catch {
      /* page may be navigating */
    }
    await sleep(150)
  }
  return false
}

async function goto(path, width, height, readyText) {
  await send('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile: width < 768 }, sessionId)
  events.length = 0
  await send('Page.navigate', { url: `http://localhost:${PORT}${path}` }, sessionId)
  await waitEvent('Page.loadEventFired')
  await sleep(600)
  if (readyText) {
    await waitFor(`document.body && document.body.innerText.includes(${JSON.stringify(readyText)})`)
  }
  await sleep(250)
}

async function clickByText(text, selector = 'button') {
  return evaluate(`(() => {
    const el = Array.from(document.querySelectorAll(${JSON.stringify(selector)})).find((b) => (b.textContent || '').includes(${JSON.stringify(text)}))
    if (!el) return false
    el.click()
    return true
  })()`)
}

async function shot(name, fullPage = true) {
  let clip
  if (fullPage) {
    const metrics = await send('Page.getLayoutMetrics', {}, sessionId)
    const size = metrics.cssContentSize || metrics.contentSize
    const h = Math.min(Math.max(size.height, 600), 4200)
    clip = { x: 0, y: 0, width: size.width, height: h, scale: 1 }
  }
  const { data } = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: true, ...(clip ? { clip } : {}) }, sessionId)
  const file = join(shotsDir, `${name}.png`)
  writeFileSync(file, Buffer.from(data, 'base64'))
}

async function main() {
  // 1. 启动 Vite dev（同源 API 基地址，便于拦截且不触发跨域）
  viteProc = spawn(process.env.ComSpec || 'cmd.exe', ['/c', 'npx', 'vite', '--port', String(PORT), '--strictPort'], {
    cwd: frontDir,
    env: { ...process.env, VITE_API_BASE_URL: `http://localhost:${PORT}`, BROWSER: 'none' },
    stdio: 'ignore',
    windowsHide: true,
  })
  if (!(await waitForUrl(`http://localhost:${PORT}/`))) throw new Error('Vite dev server 未就绪')

  // 2. 启动 Chrome
  const profile = mkdtempSync(join(tmpdir(), 'uix-b-real-'))
  chromeProc = spawn(CHROME, ['--headless=new', '--disable-gpu', '--no-sandbox', `--remote-debugging-port=${CDP_PORT}`, `--user-data-dir=${profile}`, '--no-first-run', '--hide-scrollbars', 'about:blank'], { stdio: 'ignore' })
  const browserWs = await (async () => {
    for (let i = 0; i < 80; i++) {
      try {
        const res = await fetch(`http://127.0.0.1:${CDP_PORT}/json/version`)
        if (res.ok) return (await res.json()).webSocketDebuggerUrl
      } catch {
        /* retry */
      }
      await sleep(250)
    }
    throw new Error('Chrome CDP 未就绪')
  })()

  ws = new WebSocket(browserWs)
  await new Promise((resolve, reject) => {
    ws.addEventListener('open', resolve)
    ws.addEventListener('error', reject)
  })
  ws.addEventListener('message', async (ev) => {
    const msg = JSON.parse(ev.data)
    if (msg.id && pending.has(msg.id)) {
      const { resolve, reject } = pending.get(msg.id)
      pending.delete(msg.id)
      if (msg.error) reject(new Error(msg.error.message))
      else resolve(msg.result)
      return
    }
    if (msg.method === 'Page.loadEventFired') pageReady = true
    if (msg.method === 'Fetch.requestPaused') {
      const { requestId, request } = msg.params
      try {
        const body = jsonResponse(request.method, request.url)
        const headers = [
          { name: 'Content-Type', value: 'application/json; charset=utf-8' },
          { name: 'Access-Control-Allow-Origin', value: '*' },
          { name: 'Access-Control-Allow-Headers', value: '*' },
          { name: 'Access-Control-Allow-Methods', value: 'GET,POST,PUT,DELETE,OPTIONS' },
        ]
        await send('Fetch.fulfillRequest', {
          requestId,
          responseCode: 200,
          responseHeaders: headers,
          body: Buffer.from(JSON.stringify(body), 'utf8').toString('base64'),
        }, msg.sessionId)
      } catch {
        await send('Fetch.continueRequest', { requestId }, msg.sessionId).catch(() => {})
      }
      return
    }
    if (msg.method) events.push({ method: msg.method, params: msg.params })
  })

  const { targetId } = await send('Target.createTarget', { url: 'about:blank' })
  const attached = await send('Target.attachToTarget', { targetId, flatten: true })
  sessionId = attached.sessionId
  await send('Page.enable', {}, sessionId)
  await send('Runtime.enable', {}, sessionId)
  await send('Fetch.enable', { patterns: [{ urlPattern: `*://localhost:${PORT}/api/*`, requestStage: 'Request' }] }, sessionId)
  await send('Page.addScriptToEvaluateOnNewDocument', {
    source: `try{ if(location.origin==='http://localhost:${PORT}'){ localStorage.setItem('im_token','uix-verify-token'); localStorage.setItem('im_role','USER'); } }catch(e){}`,
  }, sessionId)

  // ───────────── 场景 1：面试配置（A 外壳 + 三步） ─────────────
  await goto('/app/interview/setup', 1440, 900, '配置您的模拟面试')
  check('setup-1440 侧栏与标题', await evaluate(`!!document.querySelector('aside') && document.body.innerText.includes('配置您的模拟面试') && !document.body.innerText.includes('面试官风格')`))
  await shot('01-setup-step1-1440')
  await goto('/app/interview/setup', 390, 844, '配置您的模拟面试')
  check('setup-390 移动底栏可见', await evaluate(`(() => { const nav = document.querySelector('nav[aria-label="底部导航"]'); if (!nav) return false; const r = nav.getBoundingClientRect(); return r.height > 40 && document.documentElement.scrollWidth <= window.innerWidth + 1 })()`))
  await shot('02-setup-step1-390')

  // ───────────── 场景 2：资料预检 ─────────────
  await goto('/app/interview/56/precheck?mode=comprehensive', 1440, 900, '确认一下我的情况')
  check('precheck-1440 画像与问题', await evaluate(`document.body.innerText.includes('确认一下我的情况') && document.body.innerText.includes('计算机相关专业在读') && document.body.innerText.includes('订单中心重构里，你个人具体负责了哪一部分？')`))
  await shot('03-precheck-1440')
  await goto('/app/interview/56/precheck?mode=comprehensive', 390, 844, '确认一下我的情况')
  check('precheck-390 无横向溢出', await evaluate(`document.documentElement.scrollWidth <= window.innerWidth + 1 && document.body.innerText.includes('开始面试')`))
  await shot('04-precheck-390')

  // ───────────── 场景 3：面试对话（focus + 轮次 + 抽屉） ─────────────
  await goto('/app/interview/55?mode=comprehensive', 1440, 900, '面试进行中')
  const chatText = await evaluate(`document.body.innerText`)
  check('chat-1440 轮次/标题/点评收起', chatText.includes('第 3 / 6 轮') && chatText.includes('Java 后端开发工程师（实习） - 模拟面试') && !chatText.includes('Java 后端开发工程师（实习） - 模拟面试 - 模拟面试') && !chatText.includes('背景交代清楚，能直接落到订单中心项目'))
  check('chat-1440 focus 模式无侧栏/底栏', await evaluate(`!document.querySelector('aside') && !document.querySelector('nav[aria-label="移动端底部导航"]')`))
  check('chat-1440 输入区在视口内', await evaluate(`(() => { const f = document.querySelector('footer textarea'); if (!f) return false; const r = f.getBoundingClientRect(); return r.bottom <= window.innerHeight && r.height >= 60 })()`))
  await shot('05-chat-1440', false)
  const auxClicked = await evaluate(`(() => { const b = document.querySelector('button[aria-label="面试信息"]'); if (!b) return false; b.click(); return true })()`)
  await sleep(500)
  check('chat-1440 面试信息抽屉', auxClicked && await evaluate(`document.body.innerText.includes('面试阶段进度 · 预计 6 轮') && document.body.innerText.includes('考纲驱动 · 计划 6 轮 · 已覆盖 1/4 项能力')`))
  await shot('06-chat-aux-1440', false)
  await goto('/app/interview/55?mode=comprehensive', 390, 844, '面试进行中')
  check('chat-390 无溢出且输入可见', await evaluate(`document.documentElement.scrollWidth <= window.innerWidth + 1 && (() => { const f = document.querySelector('footer textarea'); if (!f) return false; const r = f.getBoundingClientRect(); return r.bottom <= window.innerHeight && r.top > 300 })()`))
  await shot('07-chat-390', false)

  // ───────────── 场景 4：面试记录 + 报告四视图 ─────────────
  await goto('/app/reports', 1440, 900, '共 4 次面试记录')
  check('reports-1440 列表与统计', await evaluate(`document.body.innerText.includes('共 4 次面试记录') && document.body.innerText.includes('75 分') && !!document.querySelector('svg[role="img"]')`))
  await shot('08-reports-1440')
  await goto('/app/reports', 390, 844, '共 4 次面试记录')
  check('reports-390 无横向溢出', await evaluate(`document.documentElement.scrollWidth <= window.innerWidth + 1 && document.body.innerText.includes('面试记录')`))
  await shot('09-reports-390')

  await goto('/app/reports?sessionId=10', 1440, 900, '总体评价')
  check('report-1440 标题唯一/四标签/默认综合评估', await evaluate(`document.querySelectorAll('h1').length === 1 && !!document.querySelector('[data-tab="ability"]') && document.body.innerText.includes('总体评价') && !document.body.innerText.includes('岗位能力覆盖详情')`))
  await shot('10-report-overview-1440')
  await evaluate(`document.querySelector('[data-tab="ability"]').click()`)
  await sleep(300)
  check('report-1440 能力分析', await evaluate(`document.body.innerText.includes('岗位能力覆盖详情') && document.body.innerText.includes('证据不足，未给分')`))
  await shot('11-report-ability-1440')
  await evaluate(`(() => { const b = Array.from(document.querySelectorAll('button')).find((x) => x.textContent.includes('第 2 轮') && x.textContent.includes('等值列在前')); if (b) { b.click(); return true } return false })()`)
  await sleep(500)
  check('report-1440 证据定位回放', await evaluate(`document.querySelector('[data-tab="replay"]').getAttribute('aria-selected') === 'true' && document.querySelectorAll('#report-replay [data-turn-no="2"].ring-2').length > 0 && document.body.innerText.includes('答题节奏')`))
  await shot('12-report-replay-1440')
  await evaluate(`document.querySelector('[data-tab="plan"]').click()`)
  await sleep(800)
  check('report-1440 改进计划', await evaluate(`document.body.innerText.includes('学习建议') && document.body.innerText.includes('参考思路，非唯一答案') && document.body.innerText.includes('由本场衍生') && !document.body.innerText.includes('加入学习计划')`))
  await shot('13-report-plan-1440')
  await goto('/app/reports?sessionId=10', 390, 844, '总体评价')
  check('report-390 无溢出', await evaluate(`document.documentElement.scrollWidth <= window.innerWidth + 1 && document.querySelectorAll('h1').length === 1`))
  await shot('14-report-overview-390')

  // ───────────── 场景 5：简历优化（结果/逐段/历史） ─────────────
  await goto('/app/resume-optimizer', 1440, 900, '简历综合评分')
  check('resume-1440 结果总览', await evaluate(`document.body.innerText.includes('简历综合评分') && document.body.innerText.includes('岗位匹配') && !document.body.innerText.includes('原型说明')`))
  await shot('15-resume-overview-1440')
  await clickByText('开始逐段优化')
  await sleep(500)
  check('resume-1440 逐段优化', await evaluate(`document.body.innerText.includes('分段列表') && document.body.innerText.includes('合并与导出') && !!document.querySelector('textarea[aria-label$="改写稿"]')`))
  await shot('16-resume-optimize-1440')
  await clickByText('历史版本')
  await sleep(500)
  check('resume-1440 历史抽屉', await evaluate(`document.body.innerText.includes('对比两次优化的维度变化') && document.body.innerText.includes('后端开发-上一版')`))
  await shot('17-resume-history-1440', false)
  await goto('/app/resume-optimizer', 390, 844, '简历综合评分')
  await clickByText('开始逐段优化')
  await sleep(500)
  check('resume-390 逐段与无溢出', await evaluate(`document.documentElement.scrollWidth <= window.innerWidth + 1 && document.body.innerText.includes('第 1 / 4 段') && !!document.querySelector('button[aria-label="下一段"]')`))
  await shot('18-resume-optimize-390')

  // 通用：无可见元素越界检查（当前页面为 390 简历）
  const overflow = await evaluate(`(() => { const vw = window.innerWidth; const bad = []; document.querySelectorAll('body *').forEach((el) => { const cs = getComputedStyle(el); if (cs.display === 'none' || cs.visibility === 'hidden' || cs.pointerEvents === 'none') return; const r = el.getBoundingClientRect(); if (r.width > 0 && r.height > 0 && (r.right > vw + 1.5 || r.left < -1.5)) bad.push((el.className || '').toString().slice(0, 40)) }); return bad.slice(0, 5) })()`)
  check('resume-390 元素无越界', Array.isArray(overflow) && overflow.length === 0, JSON.stringify(overflow))


  // ───────────── F01 返修：配置页「面试记录」次级入口（390/320，空记录/首页失败/正常） ─────────────
  const entryProbe = `(() => { const b = document.querySelector('[data-testid="setup-reports-entry"]'); if (!b) return null; const r = b.getBoundingClientRect(); return { left: Math.round(r.left), right: Math.round(r.right), top: Math.round(r.top), h: Math.round(r.height), w: Math.round(r.width), vw: window.innerWidth, vh: window.innerHeight, scrollW: document.documentElement.scrollWidth } })()`

  // 1) 空记录 + 390
  mockFlags.emptyReports = true
  await goto('/app/interview/setup', 390, 844, '配置您的模拟面试')
  const e1 = await evaluate(entryProbe)
  check('F01 setup-390 空记录：入口可见且在视口内', !!e1 && e1.h >= 44 && e1.left >= 0 && e1.right <= e1.vw + 1 && e1.top >= 0 && e1.scrollW <= e1.vw + 1, JSON.stringify(e1))
  await shot('19-f01-setup-390-entry')
  await evaluate(`document.querySelector('[data-testid="setup-reports-entry"]').click()`)
  await waitFor(`document.body.innerText.includes('还没有面试记录')`)
  check('F01 setup-390 → 空记录页直达', await evaluate(`location.pathname === '/app/reports' && document.body.innerText.includes('还没有面试记录') && !!Array.from(document.querySelectorAll('button')).find((b) => b.textContent.includes('去开始一场 AI 模拟面试'))`))
  await shot('20-f01-reports-empty-390')

  // 2) 首页/额度接口失败 + 320
  mockFlags.emptyReports = false
  mockFlags.failSummary = true
  await goto('/app/interview/setup', 320, 720)
  await waitFor(`document.body.innerText.includes('面试额度暂不可用') || document.body.innerText.includes('今日剩余面试次数')`)
  await sleep(200)
  const e2 = await evaluate(entryProbe)
  check('F01 setup-320 首页接口失败：入口可见且无横向溢出', !!e2 && e2.h >= 44 && e2.left >= 0 && e2.right <= e2.vw + 1 && e2.top >= 0 && e2.scrollW <= e2.vw + 1, JSON.stringify(e2))
  await shot('21-f01-setup-320-home-fail')
  await evaluate(`document.querySelector('[data-testid="setup-reports-entry"]').click()`)
  await waitFor(`document.body.innerText.includes('共 4 次面试记录') || document.body.innerText.includes('还没有面试记录')`)
  check('F01 setup-320 → 记录列表直达', await evaluate(`location.pathname === '/app/reports' && document.body.innerText.includes('面试记录') && document.body.innerText.includes('共 4 次面试记录')`))
  mockFlags.failSummary = false

  // 3) 正常有数据 + 390
  await goto('/app/interview/setup', 390, 844, '配置您的模拟面试')
  const e3 = await evaluate(entryProbe)
  check('F01 setup-390 正常数据：入口可见', !!e3 && e3.h >= 44 && e3.left >= 0 && e3.right <= e3.vw + 1, JSON.stringify(e3))
  await evaluate(`document.querySelector('[data-testid="setup-reports-entry"]').click()`)
  await waitFor(`document.body.innerText.includes('共 4 次面试记录')`)
  check('F01 setup-390 正常 → 记录列表', await evaluate(`location.pathname === '/app/reports' && document.body.innerText.includes('共 4 次面试记录')`))
  // 桌面：入口与侧栏并存
  await goto('/app/interview/setup', 1440, 900, '配置您的模拟面试')
  check('F01 setup-1440 次级入口与侧栏并存', await evaluate(`!!document.querySelector('aside') && !!document.querySelector('[data-testid="setup-reports-entry"]')`))

  // ───────────── F03 返修：报告部分数据源失败不伪装真实指标 ─────────────
  // 同时让列表不含该场次（无同场次权威列表口径）→ 轮次必须显示未知
  mockFlags.emptyReports = true
  mockFlags.failMessages = true
  await goto('/app/reports?sessionId=10', 1440, 900, '总体评价')
  await waitFor(`document.body.innerText.includes('对话记录读取失败')`)
  check('F03 消息失败：报告仍可读，轮次/完成度显示未知', await evaluate(`(() => { const t = document.body.innerText; return t.includes('总体评价') && t.includes('作答轮次未知') && t.includes('完成度未知') && !t.includes('作答 0 轮') && !t.includes('完成度 100%') && t.includes('对话记录读取失败') && !!Array.from(document.querySelectorAll('button')).find((b) => b.textContent.trim() === '重试回放') })()`))
  await shot('22-f03-report-messages-fail-1440')
  await evaluate(`Array.from(document.querySelectorAll('[data-tab]')).find((b) => b.getAttribute('data-tab') === 'replay').click()`)
  await sleep(400)
  check('F03 回放失败页可重试（不显示空回放）', await evaluate(`document.body.innerText.includes('对话回放加载失败') && !document.body.innerText.includes('该面试暂无对话记录')`))
  mockFlags.failMessages = false
  await evaluate(`Array.from(document.querySelectorAll('button')).find((b) => b.textContent.trim() === '重试回放').click()`)
  await waitFor(`document.body.innerText.includes('等值列在前、范围列在后') && !document.body.innerText.includes('对话回放加载失败')`)
  check('F03 回放单独重试成功恢复', await evaluate(`document.body.innerText.includes('等值列在前、范围列在后') && !document.body.innerText.includes('对话回放加载失败')`))
  await evaluate(`Array.from(document.querySelectorAll('[data-tab]')).find((b) => b.getAttribute('data-tab') === 'overview').click()`)
  await sleep(300)
  check('F03 重试后轮次/完成度恢复（3 轮 / 50%）', await evaluate(`document.body.innerText.includes('作答 3 轮') && document.body.innerText.includes('完成度 50%')`))

  mockFlags.emptyReports = false
  mockFlags.failSessionInfo = true
  await goto('/app/reports?sessionId=10', 1440, 900, '总体评价')
  await waitFor(`document.body.innerText.includes('会话计划读取失败')`)
  check('F03 会话计划失败：完成度未知且不推导 100%', await evaluate(`(() => { const t = document.body.innerText; return t.includes('总体评价') && t.includes('作答 3 轮') && t.includes('完成度未知') && !t.includes('完成度 100%') && t.includes('会话计划读取失败') && !!Array.from(document.querySelectorAll('button')).find((b) => b.textContent.trim() === '重试会话信息') })()`))
  await shot('23-f03-report-session-fail-1440')
  mockFlags.failSessionInfo = false
  await evaluate(`Array.from(document.querySelectorAll('button')).find((b) => b.textContent.trim() === '重试会话信息').click()`)
  await waitFor(`document.body.innerText.includes('完成度 50%') && !document.body.innerText.includes('会话计划读取失败')`)
  check('F03 会话信息单独重试恢复完成度', await evaluate(`!document.body.innerText.includes('会话计划读取失败') && document.body.innerText.includes('完成度 50%')`))


  // ───────────── N02 返修：同组件跨场次（10 → 11）不继承上一场列表轮数与元信息 ─────────────
  mockFlags.failMessages11 = true
  await goto('/app/reports?sessionId=10', 1440, 900, '总体评价')
  await waitFor(`document.body.innerText.includes('作答 3 轮')`)
  await evaluate(`(() => { history.pushState({}, '', '/app/reports?sessionId=11'); window.dispatchEvent(new PopStateEvent('popstate')) })()`)
  await waitFor(`document.body.innerText.includes('另一个场次') && document.body.innerText.includes('作答轮次未知')`)
  await sleep(300)
  check('N02 场次 10→11：标题/轮次/完成度/元信息不借用上一场', await evaluate(`(() => { const t = document.body.innerText; return t.includes('另一个场次') && t.includes('作答轮次未知') && t.includes('完成度未知') && !t.includes('作答 6 轮（列表口径）') && !t.includes('完成度 100%') && t.includes('压力式') && !t.includes('引导式') && t.includes('对话记录读取失败') })()`))
  await shot('24-n02-report-cross-session-1440')
  mockFlags.failMessages11 = false

  const passed = results.filter((r) => r.ok).length
  const report = { generatedAt: new Date().toISOString(), mode: 'Vite dev 真实页面 + CDP 脱敏模拟 API 拦截（非端到端）', passed, total: results.length, results, unmatched: Array.from(unmatched) }
  writeFileSync(join(here, 'verify-report.json'), JSON.stringify(report, null, 2))
  console.log(`完成：${passed}/${results.length} 项通过；未匹配接口：${Array.from(unmatched).join(', ') || '无'}`)
  results.filter((r) => !r.ok).forEach((r) => console.log('FAIL', r.name, '->', r.detail))
}

try {
  await main()
} catch (error) {
  console.error('VERIFY_ERROR', error)
  try {
    const dbg = await evaluate(`JSON.stringify({ href: location.href, text: document.body.innerText.slice(0, 400) })`)
    console.error('DEBUG_STATE', dbg)
    await shot('_debug-failure', false)
  } catch (e2) {
    console.error('DEBUG_STATE_FAIL', e2)
  }
  console.error('UNMATCHED', Array.from(unmatched).join(', '))
  process.exitCode = 1
} finally {
  try { ws && ws.close() } catch { /* ignore */ }
  try { chromeProc && spawnSync('taskkill', ['/pid', String(chromeProc.pid), '/T', '/F'], { stdio: 'ignore' }) } catch { /* ignore */ }
  try { viteProc && spawnSync('taskkill', ['/pid', String(viteProc.pid), '/T', '/F'], { stdio: 'ignore' }) } catch { /* ignore */ }
}
