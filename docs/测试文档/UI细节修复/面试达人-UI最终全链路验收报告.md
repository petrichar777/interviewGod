# 面试达人 · UI 最终全链路验收报告

- 验收日期：2026-12-23
- 验收角色：最终独立验收 Agent（只读审查 + 隔离环境真实链路验证，未修改任何业务代码）
- 验收依据：《面试达人 UI 细节修复任务书》《面试达人-UI细节修复交付报告》《面试达人-UI细节修复独立审查报告》及本轮用户确认事项
- 证据目录：`docs/测试文档/UI细节修复/最终全链路验收证据/`（截图、脚本 JSON、后端日志、后端测试输出、模型桩源码）

---

## 0. 验收结论（先看这里）

**不具备发布条件。** 阻断项 1 个（P0）：

> **BE-START-01（P0，阻断）**：用**当前最终源码**重新打包的后端 JAR 无法启动。`AiModelTransport` 有两个构造函数，`@Autowired` 标注在参数而非构造函数上，Spring 6.1 尝试调用默认构造函数失败，应用上下文初始化中断，整个后端不可用。
> 日志：`org.springframework.beans.BeanInstantiationException: Failed to instantiate [com.interviewmaster.backend.service.ai.AiModelTransport]: No default constructor found`，级联 `deepSeekService → adminService → adminController`。
> 位置：`Backend/src/main/java/com/interviewmaster/backend/service/ai/AiModelTransport.java:42`、`:55`。

该问题来自 2026-12-22 上午新增的 M07 AI 模型管理模块（`service/ai/` 等未提交改动），**不是 UI 细节修复改动引入**，但它让当前最终代码无法启动，因此当前基线不可发布。

除该 P0 外，**UI 细节修复（UI-01～UI-05）本身未发现新增缺陷或回归**。为完成其余链路与 UI 验收，本轮使用仓库原有备份 JAR（2026-12-21 14:20 构建，早于 AI 模块改动）启动真实后端，连接隔离 MySQL 数据库与真实前端完成验证；外部大模型用本地 OpenAI 兼容桩替代（无 API Key/预算授权）。以下通过项均注明该边界：

- 真实后端 + 真实隔离数据库 + 真实前端：登录、题库、答题、错题、面试创建、SSE 多轮对话、失败重试幂等、结束面试、评估落库、历史报告、简历优化异步/逐段采纳、个人数据、管理员题目管理、权限校验。
- 模型输出（开场、点评、追问、评估、简历建议）来自本地兼容桩，**不折算为真实模型验证**。
- 管理员 AI 模型管理页的“真实后端联调”被 BE-START-01 阻塞；本轮只完成该页面的前端 UI 与层级验证（仅 mock `/api/admin/ai/*` 接口，明确不计入真实后端联调）。

---

## 1. 测试环境及代码基线

| 项 | 实际记录 |
| --- | --- |
| 代码基线 | Git HEAD `7eb4010ebfb9ff5c4ba1eed85d5295d19bab4da6`；工作区 `git status --porcelain` 共 **185** 项未提交变更（含历史未跟踪成果与其他任务改动），未执行 reset/clean/stash，未修改业务源码 |
| 前端源码 | 当前 `Front/src` 最新修改时间为 2026-12-22 16:00（与上一轮 UI 修复验收基线一致，之后未改动）；上一轮确认的 `npm run lint` / `npm run test`（41 文件 364 例）/ `npm run build` 结果对本轮前端仍适用，本轮未重复执行 |
| 后端当前源码构建 | `Backend/`: `mvn -o -q -DskipTests package` 成功（输出 JAR 约 71.9MB，10:07）；**该 JAR 启动失败（BE-START-01）**，见 `backend-current-jar-startup-failure.log` |
| 后端自动化测试 | `Backend/`: `mvn -o test` **BUILD SUCCESS，355 个用例，0 失败/0 错误/0 跳过**（见 `backend-tests.log`；未覆盖 Spring 上下文启动，因此未拦住 P0） |
| 实际链路验证用后端 | 仓库既有备份 JAR（2026-12-21 14:20 构建，`7eb4010` 基线、早于 12-22 AI 模块改动，不含 `service/ai/`）。12-22 后端改动均集中在该 AI 模块及其路由接线，非 AI 链路代码与旧 JAR 一致；旧 JAR 已包含 `SaTokenConfigure` 权限修复（12-21 10:56） |
| 隔离数据库 | 复制本机 phpstudy MySQL 5.7.26 数据目录到临时隔离目录，独立实例 `127.0.0.1:3307`（原 3306 未启动/未使用）；新建独立库 `interviewmaster_acceptance`（由 `interviewmaster_dev` 仅导出结构 + 执行 `sql/2026-12-21_create_ai_model_management.sql`，只复制 60 道题、模块/分类/知识点参考数据，无任何原有用户/会话/消息数据） |
| 隔离 Redis | 本机 `127.0.0.1:6379` 的 **db 9**（测试前 FLUSHDB），与开发 db 0 隔离 |
| 隔离前端 | `Front/`: `npx vite --port 5199 --strictPort --host 127.0.0.1`（当前源码，`.env.development` → `http://localhost:8084`） |
| 外部模型 | **无真实 API Key、未获真实模型预算授权**：后端通过启动参数将 `deepseek.base-url` / `zhipu.base-url` 指向本地 OpenAI 兼容模型桩 `stub-llm.mjs`（`127.0.0.1:19090`，`--deepseek.api-key=stub-key`、`--ai.config.enabled=false`），真实后端仍走完整 `DeepSeekService → AiModelTransport → `/chat/completions` → SSE` 链路；桩源码已归档到证据目录 |
| 浏览器 | 本机 Chrome（`C:/Program Files/Google/Chrome/Application/chrome.exe`）headless=new + CDP，保留真实滚动条；主要视口 1440×900、1280×720、390×844、320×568 |
| 测试账号 | 隔离库内新建：普通用户 `uiacc_user`(246)、`uiacc_other`(247)、管理员 `uiacc_admin`(248，隔离库内提升为 ADMIN)；仅隔离库有效 |
| 数据边界 | 未连接生产、未修改任何真实业务数据；所有写入均发生在临时隔离 MySQL 副本与 Redis db 9；测试后已停止隔离 MySQL/后端/前端/模型桩进程 |

---

## 2. 逐项验收结果

> 状态说明：**通过**＝有本轮可复现证据；**失败**＝确认缺陷；**未验证**＝环境/授权受限；**部分验证**＝仅完成非真实后端部分。

### 2.1 环境与工程基线

| 编号 | 验收要求 | 操作与预期 | 实际结果 | 状态 | 证据 |
| --- | --- | --- | --- | --- | --- |
| ENV-01 | 当前最终源码构建的后端可启动 | 用当前源码 `mvn -o -DskipTests package` 后启动 JAR，期望 `/api/health` 200 | 启动即失败：`BeanInstantiationException: Failed to instantiate AiModelTransport: No default constructor found`，上下文刷新取消，无 HTTP 服务 | **失败（P0，BE-START-01）** | `backend-current-jar-startup-failure.log`；`AiModelTransport.java:42,55` |
| ENV-02 | 后端自动化测试通过 | `mvn -o test` | BUILD SUCCESS，355 用例全通过；但无 Spring 上下文加载测试，未发现启动失败 | 通过（不足以替代启动验证） | `backend-tests.log` |
| ENV-03 | 前端工程基线 | 核对 `Front/src` 最新修改时间与上一轮报告 | 最新修改 2026-12-22 16:00，早于上一轮报告；前端 lint/test(364)/build 结论仍适用 | 通过 | 基线命令输出；上一轮独立审查报告 |
| ENV-04 | 隔离环境与数据边界 | 独立 MySQL 3307、独立库、Redis db9、真实前端、旧备份 JAR | 隔离库仅含 60 道参考题与测试账号；未触碰生产/原开发库数据 | 通过 | 环境配置与隔离库查询 |

### 2.2 AGENTS 核心业务全链路回归（真实后端[旧备份 JAR]+真实隔离库+真实前端；模型为本地兼容桩）

| 编号 | 核心回归项 | 操作步骤 | 预期 | 实际结果 | 状态 | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| CORE-01 | 用户登录 | 登录页真实输入 `uiacc_user` 并提交 | 进入 `/app/dashboard`，签发 token，无读取失败 | 登录成功、token 已签发；首次引导弹窗按“以后再说”关闭后首页正常 | 通过 | `01-dashboard-1440.png`、`accept-user-report.json` |
| CORE-02 | 进入题库 | 点击侧栏「题库练习」 | 真实加载 6 个模块，无读取失败 | 显示 Java 基础等真实模块与「开始练习」 | 通过 | `03-practice-list.png` |
| CORE-03 | 完成答题 | 进入模块 1 第 1 题，选错误项 B 提交 | 判定错误并展示解析；落库练习记录 | 提交成功返回错误判定与解析；`im_practice_record` 新增记录 | 通过 | `04-practice-question.png`、`05-practice-result.png` |
| CORE-04 | 错题自动收录 | 核对答错后的错题表与页面 | 自动写入 `im_user_mistake` 且错题本可见 | `im_user_mistake` 新增 1 条，错题本可见 | 通过 | `06-mistakes.png`、独立报告 JSON |
| CORE-05 | 查看错题 | 打开 `/app/mistakes` | 展示错题卡片与统计，无读取失败 | 展示刚收录错题与统计 | 通过 | `06-mistakes.png` |
| CORE-06 | 进入模拟面试 | 配置页 3 步：选职级/轮次（真实下拉）→ 填写岗位/JD → 上传 DOCX 简历解析 → 开始面试 → 预检页跳过 | 真实创建会话、简历解析成功、额度仅扣 1 | 三步配置成功；`/resume/parse` 成功（简历上传成功提示）；创建会话进入 `/precheck`；跳过预检进入对话；额度 6→5 | 通过 | `07-setup-step2.png`、`08-setup-dropdown.png`、`09-precheck.png`、`10-chat-opening.png` |
| CORE-07 | 完整多轮 AI 对话（真实 SSE） | 在对话页真实键入回答并按 Enter 发送 2 轮（模型为本地桩） | 真后端 `text/event-stream` 返回 `delta` + `done`，点评与追问渲染，消息按轮次落库 | 第 1 轮：响应 200 `text/event-stream`，展开「本轮点评」可见【点评结论】等正文，徽标「答得不错」，追问渲染；`im_interview_message` 用户 1/助手 2（开场+第1轮）；第 2 轮后轮次 `1,2,3` 递增 | 通过（模型为桩） | `11-chat-round1.png`、`12-chat-round2.png`、`accept-user-report.json` |
| CORE-08 | 生成面试报告 | 第 3 轮后点击「结束面试」→ 二次确认「结束并评估」→ 等待评估 → 打开报告详情与「能力分析」 | 真实 `/finish` 成功，评估异步落库，报告展示总分/维度/证据 | 二次确认弹窗出现；结束后状态「面试已结束/本场作答 3 轮」；`im_interview_session.evaluation` 已写入；报告详情显示 71/100、作答 3 轮；「能力分析」显示岗位匹配度 15/20、项目经验 14/20、技术深度 13/20 等与证据锚点 | 通过（模型为桩） | `15-chat-ended.png`、`15a-end-confirm.png`、`23-report-detail.png`、`24-report-ability.png` |
| CORE-09 | 查看历史报告 | 打开 `/app/reports`，点击记录打开详情，切换「能力分析」「改进计划」 | 列表含本场记录，详情与 tab 正常 | 列表显示共 1 条、平均 71 分；打开详情成功；「能力分析」「改进计划」tab 正常切换并渲染 | 通过 | `22-reports-list.png`、`23-report-detail.png`、`24-report-ability.png`、`25-report-plan.png` |
| CORE-10 | 使用简历优化 | `/app/resume-optimizer` 粘贴简历与 JD → 点击「开始分析」→ 异步轮询 → 进入逐段优化 → 点击「采纳」 | 异步任务成功，显示评分/维度/逐段原文改写对照，采纳生效 | 显示综合评分 76/100 与四维得分；进入逐段优化显示原文/改写稿对照（含【待补充】提示，不虚构数字）；点击「采纳」后状态变为已采纳 1 | 通过（模型为桩） | `19-resume-optimizer-result.png`、`26-resume-sections.png`、`27-resume-adopted.png` |
| CORE-11 | 查看个人数据 | 查看首页统计、接口 `/users/me`、`/dashboard/summary` 与页面文案 | 统计口径一致，无读取失败 | 页面无“读取失败”；接口与页面额度/刷题数一致（额度随会话扣减同步变化） | 通过 | `20-dashboard-after.png`、`accept-user-report.json` |
| CORE-12 | 管理员管理题目 | 管理员真实登录 → `/admin/questions` → API 新建测试题 → UI 搜索 → UI 点击删除并二次确认 | 列表真实加载 60 题；新建题可检索；删除二次确认并清理 | 列表展示 60 题与模块/题型/难度筛选；新建测试题 id=61 后可搜索到；UI 删除弹确认，确认后 DB 与列表均消失 | 通过 | `30-admin-questions.png`、`31-admin-questions-created.png`、`32-admin-questions-deleted.png`、`accept-admin-report.json` |
| SEC-01 | 权限回归（上一轮 P0 复核） | 普通用户 token 请求 `/api/admin/questions`、`POST /api/admin/auth/register`、`/api/admin/analytics/summary` | 均 403 | 三项均返回 403「无权限」 | 通过 | `accept-admin-report.json` |

### 2.3 本轮重点 UI / 交互验收

| 编号 | 验收要求 | 操作与预期 | 实际结果 | 状态 | 证据 |
| --- | --- | --- | --- | --- | --- |
| UI-01a | 帮助弹窗打开/关闭侧栏稳定（真实数据） | 1440×900 首页滚动 62px，点击侧栏「帮助与反馈」→ ESC | 打开前后 `aside.top=0`、账户区 top 相同、`scrollY` 保持；仅 `body.overflow=hidden`、`html.overflow` 为空；ESC 后恢复、焦点回按钮、`#app inert` 解除 | 通过 | `02-help-open.png`、`accept-user-report.json` |
| UI-01b | 短屏滚动后帮助弹窗 | 1280×720 简历优化长页滚动后打开/关闭帮助 | 页面可滚（docH>720），滚动后 `aside.top=0`、账户区位置一致、`scrollY` 保持、仅锁 body | 通过 | `36-short-screen-help-open.png`、`accept-misc-report.json` |
| UI-02 | 真实配置页下拉（目标职级/面试轮次） | 1440×900 第三步展开「场景与轮次」，真实鼠标打开两个下拉并点击选项 | 菜单挂在 `BODY`、`position:fixed`、5 项全部在视口内、末项「专家」可命中；轮次下拉同样可开可选 | 通过 | `08-setup-dropdown.png`、`accept-user-report.json` |
| UI-03a | 桌面对话区宽度与对齐 | 1440×900 真实对话页测量 | 顶栏/消息区/输入区内层均 1080px，无横向溢出 | 通过 | `10-chat-opening.png` |
| UI-03b | 移动端 390×844 真实会话 | 新建会话，发送含超长 URL 与连续英文的作答，观察流式回复 | `scrollWidth=390`、主区不横向溢出、气泡全在视口内、长串自动换行、输入框/发送按钮/顶栏按钮可见 | 通过 | `28-mobile-chat.png`、`accept-followup-report.json` |
| UI-03c | 移动端 320×568 | 同会话缩至 320×568 | 无横向溢出，输入框、发送按钮、顶栏按钮均在视口内 | 通过 | `29-mobile-320.png` |
| UI-04a | 输入框空闲/聚焦伸缩 | 1440 对话页：空闲测量 → 鼠标点击聚焦 | 空闲 56px；聚焦 112px | 通过 | `accept-user-report.json`、`accept-followup-report.json` |
| UI-04b | 中文输入法组合输入不误发 | CDP `Input.imeSetComposition` 输入「候选词」期间按 Enter，再 `Input.insertText` 提交 | 组合期间用户消息数不变、未发送；提交后内容正常进入输入框 | 通过 | `accept-user-report.json` |
| UI-04c | Shift+Enter 换行 | 真实键盘事件 Shift+Enter | 不发送且输入值新增换行 | 通过 | `accept-user-report.json` |
| UI-04d | 清空失焦恢复紧凑 | 清空并失焦 | 回到 56px | 通过 | `accept-user-report.json` |
| UI-04e | 历史消息滚动不被强制拉回 | 对话区滚到中段，真实点击输入框展开 | `scrollTop` 保持不变（35→35），高度展开到 112px | 通过 | `accept-user-report.json` |
| UI-04f | 发送失败语义（方案 A） | 对 `stream-answer` 注入持续约 2 秒网络失败（覆盖首次与 store 自动重试 1 次） | 用户回答气泡保留、AI 占位显示「网络连接中断，本轮点评未生成」+「点击重试」、输入框清空；数据库未新增消息 | 通过 | `13-chat-send-failed.png`、`accept-user-report.json` |
| RETRY-01 | 点击重试幂等（客户端+真实后端） | 点击「点击重试」，真实后端处理同一 requestId | 重试成功进入点评/反问流程；UI 用户气泡 3 条且该回答仅 1 条；DB 用户消息仅 +1（该内容仅 1 条）、助手 +1、轮次 1,2,3；额度与会话数不变；失败占位消失 | 通过 | `14-chat-after-retry.png`、`accept-user-report.json` |
| IDEM-01 | 服务端幂等复核 | 同一 `requestId` 重复 POST `stream-answer`；同 `turnNo` 换 `requestId` 再提交 | 首次 200 SSE 成功；两次重复提交均非 200（被拒绝）；用户/助手消息数与轮次不变，额度仅扣 1 次 | 通过 | `accept-misc-report.json` |
| UI-LAYER-1 | 管理员 AI 模型管理页 UI 与层级（**仅前端 UI，AI 接口为 mock**） | `/admin/ai-models` 业务配置渲染 5 个用途；切「服务渠道」→「新增渠道」抽屉 → 打开厂商预设下拉 → ESC | 页面渲染 5 个用途卡片；抽屉 z-index=300；下拉挂 `BODY`、`fixed`、z-index=10050、4 个选项完整可命中；ESC 先关下拉（抽屉仍在）再关抽屉，`inert`/`body overflow` 恢复 | 通过（仅 UI 层） | `33-ai-models-bindings.png`、`34-ai-channel-drawer.png`、`35-ai-drawer-dropdown.png`、`accept-admin-report.json` |
| UI-LAYER-2 | 层级数值核对：下拉 / 抽屉 / Toast | 读取计算样式 | 下拉 10050 > 抽屉 300；下拉 10050 > Toast 容器 9998。若 Toast 与展开下拉空间重叠，下拉会盖住 Toast（既有低优先级限制，见 §4 R-01；本轮未观察到遮挡关键操作） | 通过（记录风险） | `accept-admin-report.json` |
| UI-05 | 轻量过渡与减少动态效果 | 真实对话页检查输入框过渡；CDP 模拟 `prefers-reduced-motion: reduce` | 输入框过渡 0.2s；reduce 下时长压至近 0，页面可正常输入/展开 | 通过 | `accept-followup-report.json`；上一轮独立审查补充下拉/侧栏/弹窗过渡证据 |

---

## 3. 新增缺陷及严重程度

### BE-START-01（P0，阻断发布）当前源码后端 JAR 无法启动

- **复现条件**：隔离环境，使用当前工作区源码重新打包后端。
- **操作步骤**：
  1. `cd Backend && mvn -o -DskipTests package`
  2. `java -jar Backend/target/interview-master-backend-0.0.1-SNAPSHOT.jar --server.port=8084 --spring.datasource.url=... --spring.data.redis.database=9`
- **实际结果**：进程启动即退出，日志：
  `Error creating bean with name 'aiModelTransport' ... Failed to instantiate [com.interviewmaster.backend.service.ai.AiModelTransport]: No default constructor found`，级联 `deepSeekService → adminService → adminController`；`/api/health` 不可达。
- **预期结果**：应用启动成功，`GET /api/health` 返回 200，全部接口可用。
- **影响范围**：整个后端不可启动，前端所有业务接口不可用；管理员 AI 模型管理页无法真实联调。
- **相关文件与位置**：`Backend/src/main/java/com/interviewmaster/backend/service/ai/AiModelTransport.java:42`（`public AiModelTransport(@Autowired WebClient.Builder …`，注解在参数上）、`:55`（第二个测试构造器 `public AiModelTransport(WebClient …)`）。
- **是否本次修改引入**：**否**。文件修改时间 2026-12-22 09:32，属于 M07 AI 模型管理模块改动；UI 细节修复（截至 2026-12-22 16:00）未改后端。但以“当前最终代码”为准，属发布阻断。
- **根因**：Spring 6 在类存在多个构造函数时，必须至少有一个构造函数标注 `@Autowired`（参数级注解不参与构造器选择）或使用单一构造函数；当前两个构造函数都未在构造函数上标注，Spring 回退尝试无参构造，抛出 `NoSuchMethodException`。
- **自动化测试未拦住原因**：`mvn -o test` 355 用例全部直接 `new AiModelTransport(mockWebClient, …)`，缺少 Spring 上下文启动测试或 `java -jar` 冒烟步骤。
- **修复建议**（供开发 Agent 执行，本报告不直接改代码）：
  1. 在面向 Spring 的构造函数上标注 `@Autowired`（或把测试用构造函数改为包级可见 + 提供 `@TestConfiguration`/工厂，保留单一 public 构造函数）；如不依赖测试构造器，优先只保留一个构造函数并用 `WebClient.Builder` 注入。
  2. 增加启动级回归：一个 `@SpringBootTest(webEnvironment = NONE)` 上下文加载测试（对数据源/Redis 使用 mock 或测试配置），或发布前固定执行 `java -jar` + `GET /api/health` 冒烟。
  3. 修复后重新打包当前源码 JAR，实际启动并完成登录、进入面试、SSE 链路、管理员 `/api/admin/ai/*` 接口冒烟，再复核本报告。

### 非本轮新增、但仍存在的既有低优先级限制

- **R-01（P3，低风险，上一轮已记录，本轮复核仍存在）**：`AppSelect` 菜单 `z-index:10050` 高于 `AppToast` 容器 `9998`（`Front/src/components/common/AppSelect.vue:131`、`AppToast.vue:36`）。若 Toast 与展开的下拉在空间上重叠，下拉会盖住 Toast；本轮在管理员 AI 模型页实测下拉/抽屉/Toast 的层级数值，抽屉 300 < 下拉 10050、Toast 9998 < 下拉 10050，常规操作未观察到关键提示被遮挡。建议建立统一浮层 z-index 规范（例如 Toast 高于普通下拉或保留专门通知层）。
- **R-02（未验证/环境受限，非缺陷）**：真实移动端软键盘（iOS/Android）、真实外部大模型、真实 iOS 旧版 Safari 背景滚动锁未验证，见 §5。

---

## 4. 截图、日志和测试证据

证据根目录：`docs/测试文档/UI细节修复/最终全链路验收证据/`

| 类型 | 文件 | 说明 |
| --- | --- | --- |
| 后端启动失败日志 | `backend-current-jar-startup-failure.log` | 当前源码 JAR 启动失败完整日志（`No default constructor found`） |
| 后端测试日志 | `backend-tests.log` | `mvn -o test` 355 用例全部通过（BUILD SUCCESS） |
| 模型桩源码 | `stub-llm.mjs` | 本地 OpenAI 兼容模型桩（仅替代外部模型；未伪装为真实模型） |
| 自动化结果 JSON | `accept-user-report.json` | 用户端全链路（登录/题库/答题/错题/配置/SSE 多轮/失败重试/结束面试/报告/简历/个人数据/帮助弹窗），原始 25/27 中 2 项为脚本断言上下文写错，已由后续补验通过 |
| 自动化结果 JSON | `accept-followup-report.json` | 报告详情/能力分析/简历逐段采纳/移动端 390 与 320/动效；原始 5/7 中 2 项为断言写错，已分别由 `24-report-ability.png` 与 `accept-misc-report.json` 的 UI-01b 复核 |
| 自动化结果 JSON | `accept-admin-report.json` | 管理员题目真实管理、普通用户 403、AI 管理页 UI 层级（AI 接口 mock） |
| 自动化结果 JSON | `accept-misc-report.json` | 1280×720 滚动后帮助弹窗、服务端幂等复核 |
| 关键截图 | `01-dashboard-1440.png`、`02-help-open.png`、`08-setup-dropdown.png`、`10-chat-opening.png`、`11-chat-round1.png`、`13-chat-send-failed.png`、`14-chat-after-retry.png`、`15a-end-confirm.png`、`23-report-detail.png`、`24-report-ability.png`、`26-resume-sections.png`、`27-resume-adopted.png`、`28-mobile-chat.png`、`29-mobile-320.png`、`31/32-admin-questions-*.png`、`33/34/35-ai-*.png`、`36-short-screen-help-open.png` | 共 36 张截图，覆盖全链路与 UI 重点项 |

关键量化证据摘要：

- 额度：模拟面试创建前 `remainingDailyInterviews=6` → 创建后 `5`；失败重试前后额度保持 `5`；会话数保持 `1`。
- 失败重试落库：失败期间消息数不变；重试成功后 `user=3 / assistant=4`，第 3 轮回答仅 1 条用户消息，轮次 `1,2,3`。
- 服务端幂等：同 `requestId` 重放、同 `turnNo` 换 `requestId` 均非 200；消息数保持 `user=1 / assistant=2`，额度仅扣 1。
- 对话布局（1440）：header/main/footer 内层宽度均 `1080px`，`docScrollWidth=1440`；移动端 390/320 `scrollWidth` 等于视口宽度。
- 输入框：空闲 56px → 聚焦 112px；历史中段聚焦后 `scrollTop` 不变（35→35）。

---

## 5. 未验证事项

| 未验证项 | 原因 | 补验方法 |
| --- | --- | --- |
| 当前源码后端的真实接口回归与 AI 模型管理真实联调 | 被 BE-START-01 阻塞：当前源码 JAR 无法启动；本轮链路使用 12-21 备份 JAR，AI 管理页仅 UI+mock 验证 | 修复 BE-START-01 并重新打包后，用当前源码 JAR 重跑本报告 §2.2 与 `/api/admin/ai/*` 全流程（渠道创建/目录/测试/绑定/审计） |
| 真实外部大模型（DeepSeek / 智谱）输出质量、延迟与真实调用 | 无 API Key、未获模型预算/授权；本轮使用本地 OpenAI 兼容桩 | 获明确预算授权后，在隔离环境配置真实 Key 复跑开场/多轮点评/评估/简历优化，并与桩结果区分记录 |
| 真实移动端软键盘（iOS Safari / Android Chrome）与 `visualViewport` 行为 | 无真机/模拟器；本轮仅 Chrome 390×844、320×568 视口模拟（布局无横向溢出、输入/发送/顶栏按钮可见） | iOS/Android 真机复测聚焦、软键盘弹出、多行输入时输入框/发送按钮/最新消息可见性 |
| 旧版 iOS Safari 背景滚动锁 | 无设备；桌面 Chrome 实测 `body` 锁定有效且不破坏 sticky | 真机打开帮助弹窗滑动背景验证，必要时按上一轮建议改为 `position:fixed + scrollY` 锁方案并回归侧栏 |
| 真实多层弹窗（报告页→回放等）浏览器复现 | 本轮以单测与代码核对为主；上一轮单测覆盖栈顶 ESC 与引用计数，未在真实环境叠开多层弹窗 | 在报告页叠开回放弹窗验证 ESC、焦点与滚动锁 |
| 逐像素视觉回归 | 仅关键截图目检与几何指标断言 | 如需可补视觉快照对比 |

---

## 6. 是否具备发布条件

**不具备。**

- 阻断项：`BE-START-01`（P0）导致当前最终源码后端无法启动，所有前后端功能不可用。
- UI 细节修复本身（UI-01～UI-05）在可运行后端基线上全部通过，未发现新增回归；上一轮确认的发送失败方案 A（保留回答气泡 + 重试按钮、不回填输入框）已按产品确认口径通过，且重试幂等（客户端+服务端）验证通过。
- 说明：前端 lint/test/build 结果来自上一轮已确认事项且前端源码此后未变；后端 355 自动化用例通过但不能证明应用可启动。

---

## 7. 必须返修的任务清单

| 序号 | 优先级 | 任务 | 完成标准 |
| --- | --- | --- | --- |
| 1 | **P0（阻断）** | 修复 `AiModelTransport` 构造器注入，使当前源码打包的后端 JAR 可正常启动（见 §3 BE-START-01） | `mvn -o -DskipTests package` 后 `java -jar` 启动成功，`GET /api/health` 200；`AdminController`/`AiModelAdminController` 正常创建；补充 Spring 上下文/启动冒烟测试 |
| 2 | P1（P0 修复后的复验） | 用**当前源码 JAR**重跑真实后端链路与管理员 AI 模型管理真实接口（当前该页仅完成 UI+mock 验证） | 登录、面试创建/SSE/评估、简历优化、管理员题目、`/api/admin/ai/providers|channels|bindings|audit` 真实调用全部通过并留证 |
| 3 | P3（非阻断改进） | 明确浮层 z-index 规范（`AppSelect 10050` 与 `AppToast 9998` 顺序），避免未来 Toast 被下拉遮挡 | 统一层级表或提高 Toast 层级，回归下拉/弹窗/抽屉/Toast 组合场景 |

> 完成第 1、2 项并提交证据后，可进入复核；本报告只做审查与测试，未修改任何业务代码。审查/测试期间临时启动的隔离 MySQL、后端、前端、模型桩进程均已停止。
