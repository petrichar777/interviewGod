# 后端技术栈与开发路线（Interview Master）

> 依据：[面试升职加薪宝（Interview Master）.md](../产品与需求/面试升职加薪宝（Interview%20Master）.md) 与 [UI 原型](../UI/)

## 1. 目标与范围（MVP）

### 1.1 产品目标
- 面向校招/实习/初中级求职者，提供「闯关式题库练习」与「逐问式 AI 模拟面试」两条核心路径，形成从知识点到实战的闭环。

### 1.2 MVP 功能范围（与 UI 对齐）
- 用户注册/登录/退出、当前用户信息获取
- 仪表盘：学习热力图（打卡）、刷题统计、正确率、面试场次等概览
- 题库练习：模块列表、练习详情（拉题/提交/解析/上一题下一题）、记录进度与正确率
- 错题本：列表筛选、随机重练（10 题）、移除/重做入口
- AI 模拟面试：设置（JD/简历/偏好）、对话（问一题→答一题→点评→追问）、结束面试

### 1.3 非 MVP（预留接口/表结构即可）
- 管理端题库录入与管理（管理员权限）
- 面试复盘报表、刷题排行榜等运营能力

---

## 2. 后端技术栈（落地清单）

你指定的核心技术栈（必须使用）：
- JDK 17
- MySQL 8.0
- Redis
- Sa-Token
- MyBatis-Plus
- DeepSeek API

- Spring Boot 3.x（Web + Validation）
- Spring Data Redis（Lettuce 客户端）
- Spring WebClient（用于调用 DeepSeek，支持流式输出更容易）
- Maven（依赖管理与构建）
- 日志：SLF4J + Logback（Spring Boot 默认）

---

## 3. 模块划分（按页面/业务域拆分）

### 3.1 用户与权限中心（Sa-Token）
对应 UI：`login_1.html`、`register_1.html`、侧边栏退出登录
- 用户注册：用户名/邮箱/密码（建议密码加盐哈希存储）
- 用户登录：账号（邮箱或用户名）+ 密码
- Token 管理：登录态、续期、退出
- 权限：普通用户、管理员（预留）

### 3.2 仪表盘（概览 + 打卡热力图）
对应 UI：`dashboard_1.html`
- 统计：已刷题目、正确率、累计学习时长、AI 面试场次
- 打卡：连续天数、热力图数据

### 3.3 题库练习（闯关式）
对应 UI：`practice_list_1.html`、`practice_detail_1.html`
- 模块/分类：Java 后端/前端等（可配置）
- 拉题：按模块 + 当前进度返回下一题
- 判题：单选/多选/判断，提交后返回正确答案与解析
- 进度：每个用户每个模块的当前题号、已做数、正确数、正确率

### 3.4 错题本（Redis Set）
对应 UI：`mistake_book_1.html`
- 记录错题：提交答案判错时写入 Redis Set（按用户维度）
- 列表：分页、按模块筛选（需要 MySQL 可检索字段配合）
- 随机重练：从 Set 随机取 N 道题

### 3.5 逐问式 AI 模拟面试（Session 状态机 + Redis）
对应 UI：`interview_setup_1.html`、`interview_chat_1.html`
- 创建面试 Session：输入 JD/简历/偏好，生成第一问（AI 自我介绍 + 第一题）
- 对话驱动：每次用户回答只推进一步，AI 输出「点评 + 下一问/追问」
- 会话状态：Redis 维护进度（SessionID、轮次、最后问题、是否结束等）
- 输出体验：建议 SSE（EventSource）实现“打字机式输出”（文档中建议项）

---

## 4. 数据设计（MySQL + Redis）

### 4.1 MySQL 表（建议最小集合）
- `user`：用户基础信息、角色、密码摘要、创建时间
- `question`：题干、类型（单选/多选/判断）、模块/标签、解析、难度、状态
- `question_option`：题目选项（A/B/C/D）、是否正确（多选支持多条正确）
- `practice_record`：用户刷题记录（用户、模块、题目、作答、是否正确、耗时、时间）
- `practice_progress`：用户在模块下的进度汇总（当前题序、已做、正确数等）
- `mock_session`：面试会话元数据（用户、JD 摘要、简历摘要、偏好、开始/结束时间、状态）
- `mock_message`：面试消息流水（可选；若只保留 Redis 会话也可，建议至少落地“结束后复盘”所需）

说明：
- 错题本要求使用 Redis Set 做实时集合，但建议保留 `practice_record`，便于统计与筛选。
- 题库模块（Java/前端/Redis/MySQL 等）可做成 `module` 表，也可以先固化为枚举/字典，后续再表驱动。

### 4.2 Redis Key 设计（建议约定）
- 打卡（Bitmap）
  - `user:sign:{yyyyMM}`，offset = dayOfMonth(1..31) - 1
- 错题本（Set）
  - `user:mistakes:{userId}`，成员为 `questionId`
- 刷题进度（Hash，或落 MySQL + 缓存）
  - `user:practice:progress:{userId}`，field=`{moduleId}`，value=`{currentIndex}/{correct}/{totalDone}`
- 面试 Session（Hash/JSON String）
  - `interview:session:{sessionId}`：`status`、`turn`、`last_question`、`is_finished`、`jd`、`resume`、`preference`
- 面试消息（List）
  - `interview:messages:{sessionId}`：按时间追加消息（用于快速回放/恢复）

---

## 5. 接口规划（REST + SSE）

统一约定（建议）：
- API 前缀：`/api`
- 鉴权：Sa-Token（除注册/登录外均需登录）
- 返回结构：`code`、`message`、`data`（便于前端统一处理）

### 5.1 认证与用户
- `POST /api/auth/register`：注册
- `POST /api/auth/login`：登录
- `POST /api/auth/logout`：退出
- `GET /api/users/me`：当前用户信息

### 5.2 仪表盘与打卡
- `GET /api/dashboard/summary`：刷题数、正确率、学习时长、面试场次、连续打卡天数
- `POST /api/checkin`：今日打卡（写 bitmap）
- `GET /api/checkin/heatmap?month=yyyy-MM`：当月打卡位图/转天数组

### 5.3 题库练习
- `GET /api/practice/modules`：模块列表（用于 `practice_list_1.html`）
- `GET /api/practice/modules/{moduleId}/next`：下一题（返回题目 + 选项；不返回答案）
- `POST /api/practice/questions/{questionId}/submit`：提交答案（返回是否正确 + 正确答案 + 解析 + 相关知识点标签）
- `GET /api/practice/modules/{moduleId}/prev`：上一题（可选；也可用题号/记录查询）

### 5.4 错题本
- `GET /api/mistakes?moduleId=&page=&size=`：错题列表（分页 + 过滤）
- `POST /api/mistakes/random`：随机抽题（body：`count`，默认 10）
- `DELETE /api/mistakes/questions/{questionId}`：从错题本移除

### 5.5 AI 模拟面试（逐问式）
- `POST /api/interviews/sessions`：创建 Session（输入 JD/简历/偏好，返回 sessionId + 首条 AI 消息）
- `GET /api/interviews/sessions/{sessionId}`：获取会话摘要/状态
- `GET /api/interviews/sessions/{sessionId}/messages`：拉取消息列表（用于恢复页面）
- `POST /api/interviews/sessions/{sessionId}/answer`：提交用户回答（返回 AI 的点评 + 下一问）
- `POST /api/interviews/sessions/{sessionId}/hint`：给提示（对应“我需要提示”）
- `POST /api/interviews/sessions/{sessionId}/change-question`：换一个问题
- `POST /api/interviews/sessions/{sessionId}/finish`：结束面试

流式输出（建议实现，提升体验）：
- `GET /api/interviews/sessions/{sessionId}/stream`：SSE 推送 AI 输出（分片返回文字）

---

## 6. DeepSeek API 接入方案（关键点）

### 6.1 调用模式
- 非流式：适合 MVP 快速联调（一次返回完整文本）
- 流式（推荐）：后端转发为 SSE 给前端，实现“打字机”体验

### 6.2 Prompt 与状态机约束（建议结构）
- System：约束“逐问式面试官”行为：一次只推进一步，不一次性列出所有题
- User：包含
  - 岗位 JD（原文或摘要）
  - 简历摘要
  - 偏好（难度/侧重/风格）
  - 历史对话（最近 N 轮）
  - 当前状态（JSON），例如：
    - `status`：`interviewing`
    - `turn`：轮次
    - `last_question`：上一题
    - `is_finished`：是否结束

### 6.3 容错与限流（建议）
- 超时重试：对 DeepSeek 请求设置合理超时与重试次数
- 幂等：`answer` 接口用 `messageId` 或 `turn` 做幂等保护，避免重复提交
- 限流：按用户维度对“换问题/要提示”进行频控（Redis 计数）

---

## 7. 工程结构建议（Spring Boot + MyBatis-Plus + Sa-Token）

建议按“业务域”组织包结构，减少层级耦合：
- `auth`：登录注册、token、用户会话
- `user`：用户资料
- `practice`：题库、判题、进度
- `mistake`：错题本
- `dashboard`：统计、打卡
- `interview`：面试会话、deepseek 调用、SSE
- `common`：统一返回、异常、配置、工具

关键工程约定（建议）：
- Controller 只做参数校验与协议转换，核心逻辑在 Service
- MyBatis-Plus：通用 CRUD + 自定义 Mapper（复杂查询）
- Redis：作为高频路径的加速层；核心记录（刷题、面试结束摘要）落 MySQL

---

## 8. 开发路线（按周交付）

默认以“4 周完成 MVP + 2 周增强”为节奏（可根据实际缩放）。

| 周次 | 目标 | 交付物（可验收） |
| --- | --- | --- |
| 第 1 周 | 工程骨架 + 认证打通 | Spring Boot 3 工程；Sa-Token 登录/注册/退出；`/users/me`；基础异常与统一返回 |
| 第 2 周 | 题库与练习闭环 | 题目表结构与初始化数据；模块列表；拉题/提交/解析；进度与正确率统计（MySQL + Redis 可选缓存） |
| 第 3 周 | 错题本 + 仪表盘 | 判错写 Redis Set；错题列表/随机重练；Bitmap 打卡 + 连续天数 + 热力图接口；仪表盘 summary |
| 第 4 周 | AI 模拟面试 MVP | 创建 Session；逐问对话（问→答→点评→追问）；Redis 会话状态；结束面试并落地摘要 |
| 第 5 周（增强） | 流式体验与稳定性 | SSE 流式输出；幂等/限流；会话恢复与消息分页；关键性能优化 |
| 第 6 周（增强） | 管理端与运营预留 | 管理员角色与权限；题库管理接口（增删改查/导入）；基础审计与数据看板预留 |

每周验收建议：
- 每个接口都有可直接调用的示例请求（Postman/Apifox）
- UI 页面至少能完成一次完整主流程（登录→刷题→错题→面试）

---

## 9. 风险点与对策（开发时优先关注）

- 题库建模复杂：先支持单选/判断打通闭环，多选后补
- 统计口径不一致：以 `practice_record` 为事实表，仪表盘从事实表聚合
- AI 输出不可控：用“状态机 JSON + 严格逐问规则”约束，并对返回结构做解析校验与兜底
- Redis/DB 一致性：错题本以 Redis 为实时集合，定期/异步回写统计（如需要）

