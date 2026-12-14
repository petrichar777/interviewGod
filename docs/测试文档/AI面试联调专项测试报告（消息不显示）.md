# AI面试联调专项测试报告（消息不显示）

## 1. 测试目标

- 复现并定位“进入面试对话页后，前端不显示 AI 输出文字”的问题
- 覆盖 AI 面试相关核心接口并判定问题归因

## 2. 测试范围

- 后端：`e:\项目\面试准备网站\Backend`
- 前端：`e:\项目\面试准备网站\Front`
- 相关能力：
  - 创建会话 `POST /api/interviews/sessions`
  - 会话信息 `GET /api/interviews/sessions/{sessionId}`
  - 消息列表 `GET /api/interviews/sessions/{sessionId}/messages`
  - 提交回答 `POST /api/interviews/sessions/{sessionId}/answer`
  - 流式输出 `GET /api/interviews/sessions/{sessionId}/stream`
  - 结束面试 `POST /api/interviews/sessions/{sessionId}/finish`

## 3. 测试执行与结果

### 3.1 自动化与工程检查

- 后端：`mvn "-Dtest=InterviewServiceTest" test`，11/11 通过
- 前端：`npm run lint` 通过
- 前端：`npm run typecheck` 通过
- 前端：`npm run build` 通过

结论：静态检查与单测均通过，但不代表前后端契约一致。

### 3.2 真机接口联调（关键复现）

使用真实账号链路（注册→登录→创建会话→提交回答→拉取消息→拉取流）测试：

1. 创建会话成功，返回字段：
   - `sessionId, sessionCode, title, mode, status, welcomeText, algoFlow, firstMessage`
2. 提交回答成功，返回字段：
   - `assistantMessage, algoFlow, isFinished, stream`
3. 消息列表可查到最新 AI 消息，后端 `content` 实际存在，且 `typing=true`
4. 用 `streamId` 调用流式接口，收到事件：
   - `event:message_start`
   - `event:delta`
   - `event:message_done`
   - `event:done`

结论：后端确实有返回，且流式数据也在正常输出。

## 4. 根因分析

### 4.1 主因（P0）：提交回答响应结构不一致

- 前端当前按旧结构消费：
  - 读取 `data.reviewMessage`、`data.followupMessage`
- 后端当前返回新结构：
  - `data.assistantMessage` + `data.stream`

影响：

- 前端在提交回答后无法正确组装 AI 消息对象
- 直接导致对话区看不到新的 AI 文本

### 4.2 次因（P0）：流式协议消费方式不一致

- 前端当前流式逻辑：
  - 用 `messageId` 拼接 stream URL
  - 只监听 `eventSource.onmessage`
  - 按 OpenAI 风格解析 `choices[0].delta.content`
- 后端新流式（`streamId` 模式）：
  - 使用命名事件 `message_start / delta / message_done / done`
  - `delta` 内容在 `data.delta` 字段，不是 `choices[].delta.content`

影响：

- 即使切换到 `streamId`，前端若不改事件监听，也不会正确拼接文本

### 4.3 文档与实现不一致（高风险）

- 当前接口文档 1.6.5 仍描述 `reviewMessage` / `followupMessage`
- 文档 1.6.7 仍描述 messageId + OpenAI 透传流
- 但后端实际提交响应与 stream 事件模型已变更

影响：

- 前端“按文档对接”会天然失败
- 回归时容易反复出现同类联调问题

## 5. 归因结论（前端 vs 后端）

- **根本问题是前后端契约未同步（接口变更未闭环）**
- 具体责任分解：
  - 后端：接口返回结构与流事件协议已变更，但文档未同步
  - 前端：仍按旧契约解析，导致渲染失败
- 因此本问题是“**联调契约问题**”，不是单点代码质量问题。

## 6. 建议修复方案

### 方案 A（推荐）：前后端统一到新协议

1. 前端 `submitAnswer` 适配 `assistantMessage + stream`
2. 前端 stream URL 优先使用 `streamId`
3. 前端增加命名事件监听：
   - `addEventListener('message_start', ...)`
   - `addEventListener('delta', ...)`
   - `addEventListener('message_done', ...)`
   - `addEventListener('done', ...)`
4. 同步更新接口文档 1.6.5、1.6.7

### 方案 B（兼容过渡）：后端双写旧字段

1. `submitAnswer` 同时返回新字段与旧字段（`reviewMessage/followupMessage`）
2. stream 同时支持命名事件与默认 message 事件
3. 前端逐步迁移后再移除兼容层

## 7. 回归测试清单（修复后必须通过）

1. 创建会话后首条 AI 消息可显示
2. 提交回答后，AI 点评与追问能在页面实时显示
3. 刷新页面恢复会话后，历史消息完整可见
4. 算法模式追问链路（algoFlow）步进与消息同步
5. 结束面试后状态切换与系统消息展示正确
6. 文档字段与真实响应字段完全一致

## 8. 本次最终判定

- 你反馈的问题已复现并确认。
- “后端有返回但前端不显示”成立，核心原因是 **AI 面试接口契约升级后前端仍按旧协议消费**。
