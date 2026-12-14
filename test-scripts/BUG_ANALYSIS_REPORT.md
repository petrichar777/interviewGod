# 面试准备网站 — Bug / 并发 / 性能分析报告

> 分析日期：2026-05-30  
> 分析范围：后端 (Spring Boot + MyBatis-Plus + Redis) + 前端 (Vue 3 + Pinia)

---

## 一、严重并发安全问题 (Critical)

### 1.1 `InterviewService.streamAnswer()` — 异常时锁未释放导致死锁

**文件**: `Backend/.../service/InterviewService.java:378-527`  
**严重程度**: 🔴 Critical

**问题**: `streamAnswer()` 在 410 行获取 turn-lock，但锁的释放依赖 `finishStreamedMessage()` / `handleStreamError()` / `handleStreamTimeout()` 中调用 `deleteTurnLock()`。如果在获取锁之后、SSE 订阅建立之前（413-526 行）发生异常，**锁永远不会被释放**，导致该轮次 30 秒内无法提交。

`submitAnswer()` 没有此问题（使用 try-finally 在 373 行释放锁），但 `streamAnswer()` 没有 finally 块。

**修复建议**:
```java
// streamAnswer() 方法签名后使用 try-catch
try {
    // ... lock acquisition and SSE setup
    return emitter;
} catch (Exception ex) {
    stringRedisTemplate.delete(turnLockKey);
    throw ex;
}
```

### 1.2 `InterviewService.finishSession()` — finish-lock 竞态条件

**文件**: `InterviewService.java:529-587`  
**严重程度**: 🔴 Critical

**问题**: 方法先检查 `status == "FINISHED"` (532-533行)，如果非 FINISHED 才进入 else 分支获取 `finish_lock`。**两个并发请求可能同时通过 status 检查**，然后都尝试获取锁，只有一个能成功。成功的那个正常处理，失败的返回已有的 `finishedAt`。

但实际上状态检查应该在锁内进行（double-check pattern），否则失败的请求可能返回旧的 `finishedAt`（此时 Redis 中可能还没写入 `finishedAt`），导致返回 null。

**修复建议**: 先获取锁，再在锁内 double-check status。

### 1.3 `AuthService.sendResetCode()` — 邮箱频率限制非原子操作

**文件**: `AuthService.java:128-171`  
**严重程度**: 🟡 Medium

**问题**: 第 141 行用 `hasKey` 检查邮件限制，第 154 行用 `set` 设置限制。这两个操作之间存在竞态窗口。两个并发请求可能同时通过 `hasKey` 检查。

**修复建议**: 使用 `setIfAbsent` 原子化操作：
```java
Boolean acquired = stringRedisTemplate.opsForValue()
    .setIfAbsent(emailLimitKey, "1", Duration.ofSeconds(60));
if (Boolean.FALSE.equals(acquired)) {
    throw new BusinessException("验证码已发送，请60秒后再试");
}
```

### 1.4 `PracticeService.submitAnswer()` — Redis/MySQL 双写不一致

**文件**: `PracticeService.java:98-204`  
**严重程度**: 🟡 Medium

**问题**: 答对时：先从 Redis SET 中 remove (168行)，然后从 MySQL delete (171行)。如果 MySQL delete 失败，Redis 和 MySQL 数据不一致。  
答错时：先 SADD 到 Redis (178行)，然后 upsert MySQL (182行)。如果 MySQL upsert 失败，Redis 中有错题但 MySQL 中没有。

**修复建议**: 考虑使用事务性消息或至少记录失败日志后用定时任务修复。

### 1.5 两个使用 Lua 脚本的方法代码重复

**文件**: `InterviewService.java:1630-1644` 和 `AuthService.java:268-281`  
**严重程度**: 🟢 Low

**问题**: `incrementWithExpiry()` 在两个 Service 中完全重复。应提取到公共工具类。

---

## 二、逻辑 Bug (Logic Bugs)

### 2.1 `InterviewService.syncFinishedSessionToDatabase()` — status 字段硬编码错误

**文件**: `InterviewService.java:2008-2028`  
**严重程度**: 🔴 Critical

**问题**: 第 2023 行 `upsertFinishedSession()` 第三个参数传了硬编码的 `2`，但根据 `InterviewSessionMapper.upsertFinishedSession` 的定义，该位置是 `difficulty` 参数，不是 `status`。查看调用：
```java
interviewSessionMapper.upsertFinishedSession(
    sessionId,
    userId,
    title,
    2,                    // ← 这个 2 是什么？应该是 difficulty？
    "ALGORITHM".equals(mode) ? 2 : 1,  // difficulty
    "PRESSURE".equals(style) ? 2 : 1,  // focus  
    dbStartedAt,
    dbFinishedAt
);
```
`upsertFinishedSession` 的参数签名是: `(sessionId, userId, title, difficulty, focus, style, startedAt, finishedAt)`。这里传了 2 给第4个参数 (difficulty)，然后用三元运算符又传了一个 difficulty 给第5个参数 (focus)。**这是一个参数错位 bug**：多传了一个参数 `2` 给 difficulty，导致三元运算符的值错位到了 focus，style 的值错位到了 startedAt。

实际上仔细数：
- param1: sessionId ✓
- param2: userId ✓
- param3: title ✓
- param4: 2 ← 这是什么？
- param5: "ALGORITHM".equals(mode) ? 2 : 1 ← 这是 difficulty
- param6: "PRESSURE".equals(style) ? 2 : 1 ← 这应该是 focus/status
- param7: dbStartedAt ← 这应该是 style/startedAt
- param8: dbFinishedAt ← 这应该是 startedAt/finishedAt

对比 `insertSession`:
```java
interviewSessionMapper.insertSession(
    sessionId, userId, title,
    "ALGORITHM".equals(mode) ? 2 : 1,  // difficulty
    "ALGORITHM".equals(mode) ? 2 : 1,  // focus
    "PRESSURE".equals(style) ? 2 : 1,  // style
    dbStartedAt
);
```

所以 `upsertFinishedSession` 应该传：`(sessionId, userId, title, difficulty, focus, style, startedAt, finishedAt)`

但是代码传了 8 个参数，而 `upsertFinishedSession` 定义了 8 个参数。让我重新数：

`upsertFinishedSession`:
1. @Param("sessionId") Long sessionId
2. @Param("userId") Long userId
3. @Param("title") String title
4. @Param("difficulty") Integer difficulty
5. @Param("focus") Integer focus
6. @Param("style") Integer style
7. @Param("startedAt") String startedAt
8. @Param("finishedAt") String finishedAt

调用处传了8个参数：
1. sessionId → sessionId ✓
2. userId → userId ✓
3. title → title ✓
4. 2 → difficulty (硬编码2?)
5. "ALGORITHM".equals(mode) ? 2 : 1 → focus
6. "PRESSURE".equals(style) ? 2 : 1 → style
7. dbStartedAt → startedAt ✓
8. dbFinishedAt → finishedAt ✓

所以问题在于 param4 硬编码了 `2` 作为 difficulty！这意味着**所有完成同步到数据库的面试会话，difficulty 都被设为 2（算法模式）**，无论实际是什么模式。这会导致面试记录列表的模式筛选出错。

对比 `insertSession`:
- difficulty: `"ALGORITHM".equals(mode) ? 2 : 1` ← 正确
- focus: `"ALGORITHM".equals(mode) ? 2 : 1` ← 正确（但逻辑上 focus 跟 mode 不应该相同）

`upsertFinishedSession` 调用处：
- difficulty: `2` ← **BUG！应该是 `"ALGORITHM".equals(mode) ? 2 : 1`**
- focus: `"ALGORITHM".equals(mode) ? 2 : 1` ← 这应该是 focus，但用了 mode 判断
- style: `"PRESSURE".equals(style) ? 2 : 1` ← 正确

**结论**: `syncFinishedSessionToDatabase()` 中 `upsertFinishedSession` 的调用有两个 bug：
1. difficulty 硬编码为 2（应使用 mode 判断）
2. focus 用了 mode 判断（应该用其他字段判断，但当前没有对应的 focus 字段，可能 focus 的设计已废弃或者 focus 就应该等于 difficulty）

### 2.2 `InterviewService.finishSession()` — 变量 used before assignment

**文件**: `InterviewService.java:529-587`  
**严重程度**: 🟡 Medium

**问题**: `finishedAt` 变量在 if 分支中可能不被赋值。当 `status == "FINISHED"` 且 `existedFinishedAt != null` 时，`finishedAt = existedFinishedAt`。但如果进入 else 分支并且获取到锁，`finishedAt` 被赋值。但如果进入 else 分支且**没**获取到锁（539-547行）也返回了。

Java 编译器可能报 "variable might not have been initialized" 错误...实际上不会，因为 if-else 的两个分支要么给 `finishedAt` 赋值，要么 return。所以这个不是 bug。

等等，让我重新看：
- Line 533-535: if status == FINISHED AND existedFinishedAt != null → finishedAt = existedFinishedAt
- Line 536-565: else → if lock acquired → finishedAt = now; if lock not acquired → return
- Line 567: syncFinishedSessionToDatabase(sessionId, sessionData, finishedAt)

如果 `status == "FINISHED"` 但 `existedFinishedAt == null`（或 blank），会进入 else 分支。如果锁没获取到，return。如果锁获取到，finishedAt = now。OK 没问题。

但如果 `status != "FINISHED"`，进入 else 分支，获取锁，finishedAt = now。OK。

所以变量初始化没有问题。

### 2.3 `CheckinService.checkin()` — BITMAP 读取路径彻底失效

**文件**: `CheckinService.java:131-139, 194-199`
**严重程度**: 🔴 Critical (实测确认 500 错误)

**问题 A — BITMAP 读取永远返回空**:
第 134 行和第 196 行使用 `Boolean.TRUE.equals(obj)` 判断 Redis pipeline 中 `getBit()` 的返回结果。但 Spring Data Redis pipeline 将 Redis 整数响应返回为 `Long` 对象（0 或 1），而非 `Boolean`。`Boolean.TRUE.equals(1L)` 恒为 `false`，导致：
- 热力图永远回退到 MySQL 查询，忽略 Redis BITMAP 数据
- 连续签到天数计算永远无视当天 Redis 签到状态
- Redis BITMAP 成为"只写不读"的存储

**问题 B — INSERT 异常处理不完整**:
第 66-70 行只捕获 `DataIntegrityViolationException`，其他异常（如 SQL 语法错误、列类型不匹配）直接传播到 `GlobalExceptionHandler` → 500 "服务器内部错误"。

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

### 2.5 前端 Interview Store — 重试创建重复消息

**文件**: `Front/src/stores/interview.ts:172-258`  
**严重程度**: 🟡 Medium

**问题**: `submitUserMessage()` 在 catch 块中调用 `recoverStream()` 后，如果没有内容且 retryCount < 1，会递归调用自身（251行）。但递归调用 `submitUserMessage` 会**再次执行** 183-201 行的代码，向 messages 数组中**再次推入** USER 消息和 AI 占位消息。这导致 UI 中出现重复消息。

**修复建议**: 重试前从 messages 数组中移除原来的 USER 消息和占位消息，或者将重试逻辑提取为不重复添加消息的内部方法。

### 2.6 前端 — 重试时未复用 requestId

**文件**: `Front/src/stores/interview.ts:250-251`  
**严重程度**: 🟡 Medium

**问题**: 第 250 行注释说"使用相同的 requestId 进行幂等重试"，但实际递归调用 `submitUserMessage(normalizedContent, retryCount + 1)` 会在方法内部（181行）生成**新的** requestId。这使得幂等性保护失效。

**修复建议**: 将 requestId 作为参数传递给重试调用。

### 2.7 前端 API Client — 401 拦截器过于激进

**文件**: `Front/src/api/client.ts:29-33`  
**严重程度**: 🟡 Medium

**问题**: 拦截器对所有 401 响应都执行 `clearAuthStorage()` + 跳转 `/login`。但 401 可能来自多种场景（token 过期、未登录、refresh token 场景），在某些边缘情况下（如网络恢复后），会不当清除用户的登录状态。

### 2.8 前端 API Client — 错误拦截器丢失 ApiError 类型

**文件**: `Front/src/api/client.ts:40-43`  
**严重程度**: 🟢 Low

**问题**: 响应错误拦截器 `return Promise.reject(new Error(message))` 创建的是普通 Error，丢失了 `ApiError` 的 `code` 属性。虽然 `unwrap()` 中创建的 `ApiError` 是正确的，但从拦截器直接抛出的错误没有 `code`。

---

## 三、并发环境下的缓存一致性问题

### 3.1 Redis 过期后 MySQL 回写期间的数据不一致

**影响服务**: `InterviewService`, `MistakeService`

当 Redis key 过期后，多个并发请求同时触发 MySQL 回写（Cache-Aside 模式的缓存击穿）。虽然当前代码在重建时没有加互斥锁，可能导致：
- 短时间内多次查询 MySQL
- rebuild 过程中读取到不完整的数据

`getSessionDataWithPermissionCheck()` 和 `listMistakeQuestionIds()` 都存在此问题。

### 3.2 Pipeline 操作缺乏事务性

`persistMessage()` (InterviewService:1301-1347) 使用 pipeline 批量执行 HMSet + Expire + RPush + Expire，但 pipeline 不保证事务性。如果 pipeline 中间某条命令执行失败（如 key 类型错误），已执行的命令不会回滚。

---

## 四、性能问题 (Performance)

### 4.1 Redis 消息序列 ID 无 TTL

**文件**: `InterviewService.java:50-51`  
**严重程度**: 🟡 Medium

`interview:seq:session` 和 `interview:seq:message` 两个 key 用于生成自增 ID。它们**永不过期**，会一直占用 Redis 内存。虽然单个 key 很小，但这是不必要的。

### 4.2 `DeepSeekService.chat()` — WebClient 同步阻塞

**文件**: `DeepSeekService.java:324`  
**严重程度**: 🟡 Medium

`executeChatRequest()` 方法使用 `request.block()` 同步阻塞等待结果。在 Spring WebFlux 环境中，这可能阻塞 Netty 事件循环线程，影响其他非阻塞操作。

### 4.3 错题列表查询 — SQL 可优化

**文件**: `PracticeMapper.java:141-167` (`listMistakeQuestionIdsPaged`)

该查询使用子查询 + JOIN，且 `questionIds` IN 列表可能很大（用户有几百道错题时）。`im_practice_record` 表如果数据量大，建议添加复合索引：
```sql
CREATE INDEX idx_practice_user_correct_qid 
ON im_practice_record(user_id, is_correct, question_id, answered_at DESC);
```

### 4.4 `MistakeService.calcConsecutiveReviewDays()` — 365 个 key 的 multiGet

**文件**: `MistakeService.java:185-207`  
**严重程度**: 🟢 Low

用 `multiGet` 一次获取最多 365 个 key。虽然已经 batch 化，但 365 个 key 仍有一定开销。大多数用户连续签到天数不会超过 30 天，可以考虑先查最近的 30 天，如果全满再继续向后查。

### 4.5 缺少数据库索引分析

根据 Mapper 中的查询模式，以下索引可能是缺失的：

| 表 | 建议索引 | 对应查询 |
|---|---|---|
| `im_practice_record` | `(user_id, question_id, is_correct, answered_at DESC)` | getLastWrongAt, listLastWrongAtByQuestionIds |
| `im_practice_record` | `(user_id, is_correct, question_id, module_id)` | countMistakeQuestions, listMistakeQuestionIdsPaged |
| `im_interview_session` | `(user_id, status, finished_at DESC)` | countCompletedSessions, listCompletedSessions |
| `im_interview_session` | `(user_id, status, difficulty)` | 按模式筛选已完成会话 |
| `im_question` | `(module_id, status, id)` | listCandidatesByMode (已可能有) |
| `im_checkin_day` | `(user_id, checkin_date)` | 签到查询 (已可能有唯一约束) |

---

## 五、安全性问题

### 5.1 API Key 硬编码在 application.yml

**文件**: `Backend/src/main/resources/application.yml`  
**严重程度**: 🔴 Critical

DeepSeek API Key `${DEEPSEEK_API_KEY}` 和 Redis 密码 `wang123456` 硬编码在配置文件中。如果代码被提交到公共仓库，密钥会泄露。

### 5.2 密码重置 — 暴力破解有防护但不完整

`AuthService.resetPassword()` 有验证码尝试次数限制（5次），且验证码用 `getAndDelete` 原子消耗。但如果攻击者用不同邮箱分别尝试，IP 限制仅在 `sendResetCode` 端点（3次/10分钟），而不在 `resetPassword` 端点。

---

## 六、改进建议汇总

| 优先级 | 类别 | 问题 | 影响 |
|--------|------|------|------|
| P0 | 并发 | streamAnswer 锁未释放 | 用户提交后轮次卡死30s |
| P0 | 逻辑 | syncFinishedSessionToDatabase difficulty 硬编码 | 面试记录模式筛选错误 |
| P0 | 安全 | API Key / 密码硬编码 | 密钥泄露风险 |
| P1 | 签到 | CheckinService BITMAP 读取失效 + 异常未处理 | 签到返回 500 |
| P1 | 并发 | finishSession 缺少 double-check | 并发结束面试返回 null |
| P1 | 并发 | sendResetCode 频率限制非原子 | 可绕过邮件频率限制 |
| P1 | 后端 | GlobalExceptionHandler 缺少异常处理器 | 参数缺失返回 500 而非 400 |
| P1 | 前端 | 重试创建重复消息 | UI 消息重复 |
| P1 | 前端 | 重试未复用 requestId | 幂等性保护失效 |
| P2 | 性能 | 序列 ID 无 TTL | Redis 内存泄漏 |
| P2 | 性能 | 缺少数据库索引 (6个) | 大数据量下查询变慢 |
| P2 | 数据 | Redis/MySQL 双写不一致 | 缓存与数据库不一致 |
| P3 | 代码 | incrementWithExpiry 重复 | 代码维护性 |
| P3 | 性能 | WebClient 同步阻塞 | 事件循环线程阻塞 |
