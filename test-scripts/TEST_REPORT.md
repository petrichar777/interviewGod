# 面试准备网站 — 综合测试报告

> 测试日期：2026-05-30
> 测试范围：后端 API 集成测试 + 并发安全测试 + 代码审查 + SQL 性能分析

---

## 一、测试执行概览

| 测试套件 | 通过 | 失败 | 跳过 | 状态 |
|----------|------|------|------|------|
| API 集成测试 (9 模块) | 76 | 0 | 0 | 全部通过 |
| 并发安全测试 (8 场景) | 6 | 1 | 1 | 1 项失败 |
| 代码静态审查 | — | — | — | 发现 3 P0 + 5 P1 + 4 P2 |
| SQL 性能分析 | — | — | — | 6 个建议索引 |

### API 集成测试详细结果

| 模块 | 测试数 | 结果 |
|------|--------|------|
| 认证流程 (注册/登录/登出) | 12 | 全部通过 |
| 面试流程 (综合模式) | 8 | 全部通过 |
| 面试流程 (算法模式) | 8 | 全部通过 |
| 练习流程 | 10 | 全部通过 |
| 错题本流程 | 8 | 全部通过 |
| 签到流程 | 8 | 全部通过 |
| 看板流程 | 8 | 全部通过 |
| 权限控制 | 8 | 全部通过 |
| 边界条件 | 6 | 全部通过 |

### 并发安全测试详细结果

| 测试场景 | 验证目标 | 结果 |
|----------|----------|------|
| 并发提交同一轮次答案 | turn-lock 分布式锁 | **通过** — 1/5 成功，4/5 被锁拦截 |
| 并发结束面试 | finish-lock 防重复 | **通过** — 5/5 均返回 FINISHED |
| 每日面试次数限制 | Lua INCR+EXPIRE 原子性 | **通过** — 并发 8 请求命中限制 6 |
| 并发提交练习答案 | Redis/MySQL 双写一致性 | **通过** — 10/10 提交成功 |
| 并发签到 | SETBIT 原子性 | **失败** — 后端返回 500 |
| 并发获取评估 | eval-lock 防重复生成 | **通过** — 1 处理中 + 2 返回 202 |
| SSE 流式幂等性 | requestId 重复检测 | **通过** — 重复提交被拒绝 |
| 轻量压力测试 | 50 并发稳定性 | **通过** — 50/50 成功，QPS ~27.6 |

---

## 二、严重问题 (P0 — 必须立即修复)

### P0-1: `streamAnswer()` 异常时 turn-lock 未释放 → 轮次卡死 30s

**文件**: `Backend/.../service/InterviewService.java:378-527`
**严重程度**: Critical

`streamAnswer()` 方法在第 410 行获取 turn-lock (`setIfAbsent` + 30s TTL)，但锁的释放依赖于 `finishStreamedMessage()` / `handleStreamError()` / `handleStreamTimeout()` 三个回调方法中调用 `deleteTurnLock()`。如果在获取锁之后、SSE 订阅回调注册之前（413-526 行之间）抛出任何异常，锁永远不会被释放，用户在该轮次 30 秒内无法重新提交。

对比 `submitAnswer()` 方法（第 240-376 行），它使用 `try-finally` 在 373 行正确释放锁。

**修复**: 在 `streamAnswer()` 中添加 try-catch，异常时删除锁：
```java
try {
    // lock acquisition and SSE setup
    return emitter;
} catch (Exception ex) {
    stringRedisTemplate.delete(turnLockKey);
    throw ex;
}
```

### P0-2: `syncFinishedSessionToDatabase()` difficulty 硬编码为 2

**文件**: `Backend/.../service/InterviewService.java:2023`
**严重程度**: Critical

`upsertFinishedSession()` 调用时第 4 个参数（difficulty）硬编码为 `2`（算法模式），而正确值应为 `"ALGORITHM".equals(mode) ? 2 : 1`。**所有完成并同步到数据库的面试会话，difficulty 都被错误地标记为算法模式**，导致面试记录列表的模式筛选完全失效。

对比 `insertSession()` 中正确使用了三元表达式判断。

**修复**: 将硬编码的 `2` 改为 `"ALGORITHM".equals(mode) ? 2 : 1`

### P0-3: API Key 和密码硬编码在配置文件

**文件**: `Backend/src/main/resources/application.yml`
**严重程度**: Critical

DeepSeek API Key (`${DEEPSEEK_API_KEY}`) 和 Redis 密码 (`wang123456`) 硬编码在配置文件中。如果代码提交到公共仓库，将导致密钥泄露和 API 滥用。

**修复**: 使用环境变量或 Spring 外部化配置：
```yaml
deepseek:
  api-key: ${DEEPSEEK_API_KEY}
spring:
  data:
    redis:
      password: ${REDIS_PASSWORD}
```

---

## 三、中等问题 (P1)

### P1-1: CheckinService — BITMAP 读取路径彻底失效 + INSERT 异常未处理 → 签到 500

**文件**: `Backend/.../service/CheckinService.java:67, 134, 196`
**严重程度**: High — 实测确认 500 错误

**问题 A — BITMAP 读取永远返回空**:
第 134 行和第 196 行使用 `Boolean.TRUE.equals(obj)` 判断 Redis pipeline 返回的 `getBit()` 结果。但 Spring Data Redis 的 pipeline 将 Redis 整数响应返回为 `Long` 对象（0 或 1），而非 `Boolean`。`Boolean.TRUE.equals(1L)` 恒为 `false`，导致：
- 热力图永远从 MySQL 查询，忽略 Redis BITMAP 数据
- 连续签到天数计算永远无视当天 Redis 签到状态
- Redis BITMAP 成为"只写不读"的存储

**问题 B — INSERT 异常处理不完整**:
第 66-70 行只捕获 `DataIntegrityViolationException`，其他异常（如 `BadSqlGrammarException`）直接传播到 `GlobalExceptionHandler` → 500 "服务器内部错误"。

**修复**:
```java
// 修复 BITMAP 读取 (line 134 & 196)
if (obj instanceof Boolean b && b) { result.add(day); }
else if (obj instanceof Long l && l == 1L) { result.add(day); }

// 修复异常处理 (line 68)
} catch (DataIntegrityViolationException ex) {
    log.warn("Duplicate checkin...");
} catch (Exception ex) {
    log.error("Checkin MySQL insert failed", ex);
    throw new BusinessException(500, "签到记录写入失败");
}
```

### P1-2: `sendResetCode()` 频率限制存在竞态条件

**文件**: `Backend/.../service/AuthService.java:141-154`
**严重程度**: High

第 141 行 `hasKey()` 检查 + 第 154 行 `set()` 设置之间非原子操作。两个并发请求可同时通过检查，绕过 60 秒频率限制。

**修复**: 使用 `setIfAbsent`:
```java
Boolean acquired = stringRedisTemplate.opsForValue()
    .setIfAbsent(emailLimitKey, "1", Duration.ofSeconds(60));
if (Boolean.FALSE.equals(acquired)) {
    throw new BusinessException("验证码已发送，请60秒后再试");
}
```

### P1-3: `finishSession()` 缺少 double-check 模式

**文件**: `Backend/.../service/InterviewService.java:529-587`
**严重程度**: Medium

方法先检查 `status == "FINISHED"`（532-533 行），非 FINISHED 才获取 `finish_lock`。两个并发请求可同时通过 status 检查，虽然后续 `setIfAbsent` 保证只有一个获取锁，但未获取锁的请求可能返回 null 的 `finishedAt`（Redis 尚未写入）。

**修复**: 先获取锁，锁内 double-check status。

### P1-4: `GlobalExceptionHandler` 缺少关键异常处理器

**文件**: `Backend/.../exception/GlobalExceptionHandler.java`
**严重程度**: Medium

缺少以下异常处理器：
- `MissingServletRequestParameterException` → 应返回 400，实际返回 500
- `NoResourceFoundException` → 应返回 404，实际返回 500

由于 Spring 参数绑定发生在 `@SaCheckLogin` AOP 之前，未认证用户访问 `/api/mistakes/`（缺少必填的 page/size 参数）时会触发 500 而非 401。

### P1-5: 前端面试 Store — 重试创建重复消息 + 未复用 requestId

**文件**: `Front/src/stores/interview.ts:172-258`
**严重程度**: Medium

`submitUserMessage()` 重试时递归调用自身（251 行），导致再次推入 USER 消息和 AI 占位消息（183-201 行），UI 中出现重复消息。同时重试时会生成新的 requestId（181 行），使幂等性保护失效。

### P1-6: 前端 `apiClient` 401 拦截器过于激进

**文件**: `Front/src/api/client.ts:29-33`
**严重程度**: Low

对所有 401 响应无条件清除 auth 状态并跳转登录页。在某些边缘情况（网络恢复后 token 仍有效但请求被误判）下会不当清除用户登录状态。

---

## 四、性能与优化建议 (P2)

### P2-1: Redis 序列 ID Key 无 TTL → 慢速内存泄漏

**文件**: `Backend/.../service/InterviewService.java:50-51`

`interview:seq:session` 和 `interview:seq:message` 永不过期。虽然单个 key 很小，但随着 Redis 运行时间增长会累积碎片。

**修复**: 无需修复（INCR key 无 TTL 是正常设计），但建议定期监控。

### P2-2: 缺少数据库索引（6 个建议）

| 表 | 建议索引 | 受益查询 |
|---|---|---|
| `im_practice_record` | `(user_id, is_correct, question_id, answered_at DESC)` | 错题列表分页查询 |
| `im_practice_record` | `(user_id, module_id, question_id)` | 模块维度统计 |
| `im_interview_session` | `(user_id, status, finished_at DESC)` | 已完成面试列表 |
| `im_interview_session` | `(user_id, status, difficulty)` | 按模式筛选 |
| `im_checkin_day` | `(user_id, checkin_date)` | 签到日期范围查询 |
| `im_user` | 确保 `username`/`email` 唯一索引 | 防重复注册 + 加速登录 |

详细 EXPLAIN 分析见 `sql_performance_analysis.sql`。

### P2-3: Redis/MySQL 双写不一致风险

**文件**: `Backend/.../service/PracticeService.java:98-204`

答对时先从 Redis SET remove 再从 MySQL delete，答错时先 SADD 再 upsert。如果 Redis 操作成功但 MySQL 操作失败，数据会不一致。当前无补偿机制。

### P2-4: `DeepSeekService.chat()` 同步阻塞

**文件**: `Backend/.../service/DeepSeekService.java:324`

`executeChatRequest()` 使用 `request.block()` 同步阻塞，可能阻塞 WebFlux 事件循环线程。

### P2-5: `incrementWithExpiry()` Lua 脚本重复定义

**文件**: `InterviewService.java:1630-1644` 和 `AuthService.java:268-281`

两个 Service 中完全相同的 Lua 脚本应提取到公共工具类。

---

## 五、确认正常工作的机制

经过并发测试验证，以下机制运行正确：

| 机制 | 实现方式 | 测试结果 |
|------|----------|----------|
| turn-lock | Redis `setIfAbsent` + 30s TTL | 并发 5 请求，仅 1 成功，4 被锁拒绝 |
| finish-lock | Redis `setIfAbsent` | 并发 5 请求均返回 FINISHED，未生成重复评估 |
| eval-lock | Redis `setIfAbsent` | 1 个处理中 + 2 个返回 202 "评估正在生成中" |
| 每日限制 | Lua INCR + EXPIRE 原子脚本 | 并发 8 请求，超过 6 次后被拒绝 |
| SSE 幂等性 | Redis requestId+turnNo key | 相同 requestId 重复提交被拒绝 (400) |
| 登录/认证 | Sa-Token | 76 个 API 测试全部通过 |
| 压力承受 | Spring Boot + Redis | 50 并发，100% 成功率，QPS 27.6 |

---

## 六、测试环境

| 项目 | 信息 |
|------|------|
| 后端 | Spring Boot 3.3.5, Java 17, localhost:8084 |
| 前端 | Vue 3.5, Vite, localhost:5173 |
| Redis | 106.53.9.56:6379 |
| MySQL | 106.53.9.56:3306, database: interviewmaster |
| 测试账号 | testuser / Test@123456 |
| Python | 3.10+, aiohttp, playwright, redis |

---

## 七、修复优先级汇总

| 优先级 | 数量 | 问题概要 |
|--------|------|----------|
| P0 | 3 | streamAnswer 锁泄漏、difficulty 硬编码、密钥硬编码 |
| P1 | 6 | 签到 500 + BITMAP 读取失效、邮件频率竞态、finishSession double-check、异常处理器缺失、前端重试重复消息、前端 requestId 丢失 |
| P2 | 5 | 序列 ID 无 TTL、6 个建议索引、双写不一致、同步阻塞、Lua 重复 |

**结论**: API 集成测试全部通过（76/76），核心并发机制（turn-lock、finish-lock、eval-lock、每日限制）经过实测验证正常。签到功能存在 P1 级别 BITMAP 读取 bug 和异常处理缺失，需尽快修复。3 个 P0 问题涉及锁泄漏、数据错误和密钥安全，建议优先处理。
