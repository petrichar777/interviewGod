# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

本项目共用 [AGENTS.md](AGENTS.md) 与[多 Agent 协作流程](docs/技术文档/多Agent协作流程与任务卡模板.md)。从任务卡领取角色、文件范围和验收项；结果回传给主 Agent，由其维护同一份交付记录。

## 常用命令

### 后端 (Spring Boot + Java 17)

```bash
cd Backend
mvn compile          # 编译
mvn test             # 运行所有单元测试（JUnit 5 + Mockito，不启动 Spring 容器）
# 启动开发服务器 — 由于项目路径含中文，mvn spring-boot:run 有编码兼容性问题，
# 请使用 java -jar 方式启动：
mvn clean package -DskipTests -q && java -jar target/interview-master-backend-0.0.1-SNAPSHOT.jar
# 端口 8084
```

### 前端 (Vue 3 + Vite)

```bash
cd Front
npm run dev          # 启动开发服务器
npm run build        # vue-tsc 类型检查 + vite 构建
npm run typecheck    # 仅 TypeScript 类型检查（vue-tsc -b）
npm run lint         # ESLint 检查（--max-warnings 0）
npm run format       # Prettier 格式化
```

## 架构概览

### 后端架构

**技术栈**: Spring Boot 3.3.5 + MyBatis-Plus 3.5.7 + Sa-Token 1.38（认证鉴权）+ Redis + DeepSeek AI

**核心包结构** (`com.interviewmaster.backend`):
- `controller/` — REST Controller，每个方法都有 `@SaCheckLogin`
- `service/` — 核心业务逻辑。**InterviewService** 是最大的文件（~2030 行），包含会话创建/流式回答/评估的完整流程
- `mapper/` — MyBatis-Plus BaseMapper，**所有 SQL 均使用注解**（`@Select`/`@Insert`/`@Update`/`@Delete`），无 XML mapper
- `model/entity/` — 数据库实体（`User`, `Question`, `QuestionModule`, `QuestionOption`, `CheckinDay`, `Mistake`）
- `model/dto/request/` 和 `response/` — 请求/响应 DTO
- `exception/` — `BusinessException(int code, String message)` + `GlobalExceptionHandler`（`@RestControllerAdvice`）
- `util/` — `ApiResponse`（静态 `ok()`/`fail()` 方法），`ServiceUtils`（安全类型转换）
- `config/` — CORS、`BCryptPasswordEncoder`、`WebClient` bean

**认证**: Sa-Token 使用 `token-name: Authorization`、`token-prefix: Bearer`。所有非 auth 的端点都需要 `@SaCheckLogin`。AdminController 类级别有 `@SaCheckRole("ADMIN")`。通过 `StpUtil.getLoginIdAsLong()` 获取当前用户 ID。

**Redis 作为主存储，MySQL 作为持久化后备**:
- 面试会话和消息主要存储在 Redis（2 天 TTL）。访问时检查 Redis 是否命中，未命中则从 MySQL 重建并重新缓存。
- 错题本使用 Redis Set（30 天 TTL），MySQL 作为后备。
- 签到使用 Redis BITMAP，MySQL 作为次要写入。

**主要 Redis Key 模式**:
| 命名空间 | 格式 | 类型 |
|---|---|---|
| 面试会话 | `interview:session:{id}` | Hash |
| 会话消息列表 | `interview:session:{id}:messages` | List |
| 单条消息 | `interview:session:{id}:message:{msgId}` | Hash |
| 签到位图 | `user:sign:{userId}:{yyyyMM}` | Bitmap |
| 错题本 | `user:mistakes:{userId}` | Set |
| 每日限制 | `interview:daily:{userId}:{date}` | String |
| 轮次锁 | `interview:session:{id}:turn-lock:{turnNo}` | SETNX |
| 评估锁 | `interview:session:{id}:eval_lock` | SETNX |
| 重置验证码 | `auth:reset:code:{email}` | String |

**AI 集成** (`DeepSeekService`):
- 使用 `WebClient` 调用 DeepSeek API（请求超时 120s）
- 两种模式：`COMPREHENSIVE`（综合）和 `ALGORITHM`（算法）
- 两种风格：`GUIDED`（引导式）和 `PRESSURE`（压力式）
- 流式聊天补全：`streamRawCompletion()` 返回 `Flux<String>`（原始 SSE 行）
- 所有 AI 调用都有本地模板降级方案
- 异步评估使用专用线程池（2 核心/4 最大，队列容量 20，拒绝策略 CallerRunsPolicy）

**测试**: 纯单元测试，使用 JUnit 5 + Mockito（`@Mock` + 手动构造 service 实例）。无 `@SpringBootTest` 集成测试。所有测试位于 `Backend/src/test/java/.../service/`。

### 前端架构

**技术栈**: Vue 3.5（Composition API）+ Pinia 3 + Vue Router 4 + Axios + Tailwind CSS 3

**目录结构**:
- `src/api/` — `client.ts`（axios 实例 + 拦截器 + `unwrap()` 泛型辅助函数），`modules/`（API 函数）
- `src/stores/` — Pinia stores（`auth`, `practice`, `interview`），全部使用 Composition API（`setup` 函数）风格
- `src/router/` — 路由设置为三段布局：`AuthLayout`（登录/注册）、`AppLayout`（主应用）、`AdminLayout`（管理后台）
- `src/components/` — 按领域分组：`common/`（`AppLoading`, `AppErrorState`, `AppEmptyState`, `AppPopup`, `AppToast`, `AppSelect`）、`layout/`（`AdminSidebar`），以及 `features/`（`interview`, `practice` 领域组件）
- `src/pages/` — 按路由组分层：`auth/`、`app/`、`admin/`
- `src/composables/` — 通用 composable（如 `useDebounceRef`）
- `src/utils/` — 工具函数：`toast.ts`（`reactive` toast 状态，非 Pinia store）、`popup.ts`、`guard.ts`（localStorage token 管理）、`date.ts`、`format.ts`

**路由守卫** (`src/router/guards.ts`):
- `requiresAuth` — 未认证用户重定向到 `/login?redirect=...`
- `requiresAdmin` — 非管理员用户拒绝访问并跳转到 `/app/dashboard`
- `guestOnly` — 已认证用户访问 auth 页面时重定向到 `/app/dashboard`

**API 模式**:
- `apiClient` 请求拦截器注入 `Authorization: Bearer <token>` 头
- 所有 API 函数都使用 `unwrap<T>()` 包装，自动从 `{ code, message, data }` 响应中提取 `.data`，code !== 0 时抛出 `Error`
- 响应拦截器捕获 401 并清除 auth 状态，500 和网络错误自动显示错误 toast
- **SSE 流式传输**直接使用 `fetch()`（非 axios），因为 axios 不支持流式读取

**Store 模式**:
- `auth` store 管理 token、用户信息、角色检测
- `practice` store 管理练习模块、题目导航和答案提交
- `interview` store 管理面试会话生命周期、SSE 消息流、评估获取。`submitUserMessage()` 管理完整的流式交互，包括用于输入中状态的占位消息、AbortController 取消，以及通过获取最新消息实现的网络错误恢复

**状态和错误模式**: 页面处理三种通用组件状态：`AppLoading`、`AppErrorState`（带"重试"按钮，emit `retry`）、`AppEmptyState`。Toast 通知使用 `src/utils/toast.ts` 中的模块级响应式对象（非 Pinia stores）。

### 前端关键实现细节

**移动端汉堡菜单** (`AppLayout.vue`):
- 桌面端（`md:`+）横向导航链接，移动端隐藏（`hidden md:flex`）
- 移动端显示汉堡按钮（`md:hidden`），点击后通过 `<Teleport to="body">` + `<Transition name="modal">` 渲染右侧滑出抽屉（`w-72`）
- 抽屉包含全 5 个导航链接 + 用户信息 + 退出登录按钮
- 半透明遮罩 `bg-black/30 backdrop-blur-sm`，点击可关闭
- `PracticeDetailPage` 和 `InterviewChatPage` 有自己的返回按钮，不显示主导航栏 — 改用精简的顶部返回栏（`isPracticeDetailPage` / `isInterviewChatPage` computed 控制）

**iOS Safari 文件上传** (`InterviewSetupPage.vue` 简历上传):
- 移动端浏览器（尤其 iOS Safari）忽略 `display:none` 的 `<input type="file">` 无法通过 JS `click()` 触发
- 解决方案：将 input 用 `absolute inset-0 opacity-0` 覆盖在按钮上，用户点击实际点的是透明的 input，浏览器允许触发文件选择器

**`docs/` 目录**:
- `产品与需求/` — 产品方案、需求文档、问题清单与迭代计划
- `技术文档/` — 前后端规范、接口文档、数据库结构与开发约定
- `题库资料/` — 题目导入模板和样例
- `测试文档/` — 测试手册与测试报告
- `screenshots/` — 测试截图（测试脚本依赖此路径）
- `产品运营/` — 推广与运营方案
- `示例素材/` — 参考 PDF 等素材
- `README.md` — 文档分类索引
- `技术文档/开发约定.md` — **已过时**，描述的是 JPA + Repository 模式，项目实际使用 MyBatis-Plus + Mapper + 注解 SQL。以本 CLAUDE.md 为准

### 后端关键实现细节

**MyBatis-Plus 分页**: 必须配置 `PaginationInnerInterceptor` bean（`MyBatisPlusConfig`），否则 `Page<T>` 参数会被忽略，退化为全表查询。

**HikariCP keepalive**: `application.yml` 中配置了 `keepalive-time: 60000`、`max-lifetime: 300000`、`connection-test-query: SELECT 1`，因为远程 MySQL 服务器会关闭空闲连接，连接池需要主动保活。

**application.yml 含敏感信息**: 数据库密码、Redis 密码、邮箱密码、DeepSeek API Key 均明文提交在仓库中。这些凭据生产环境需要通过环境变量或密钥管理服务注入。

