# UIX-01-B · 面试训练 / 报告 / 简历优化 只读原型

日期：2026-12-17 ｜ 任务：UIX-01（M09 UI 专项）· Agent B ｜ 阶段：**原型与设计说明（未修改任何业务源码）**
依据：[全站 UI/UX 设计改造与演进方案](../面试达人%20·%20全站%20UIUX%20设计改造与演进方案.md)、[UIX 双 Agent 任务清单与提示词](../../技术文档/面试达人-UIUX双Agent任务清单与提示词.md)、[AGENTS.md](../../../AGENTS.md)、[A 设计契约](../UIX-01-A/设计契约.md)

---

## 1. 查看方式

| 方式 | 位置 | 说明 |
| --- | --- | --- |
| 原型总览（推荐） | `docs/UI/UIX-01-B/index.html` | 左栏选页面与状态；顶部切换 320 / 390 / 768 / 1024 / 1440 / 适应窗口；可勾选隐藏「原型状态栏」；“新标签页打开”得到直达链接 |
| 单页直达 | `pages/<page>.html?state=<状态>&demo=0` | `setup` / `precheck` / `chat` / `reports` / `report-detail` / `resume`；页面左下角原型状态条可切换全部状态（`demo=0` 隐藏） |
| 脱敏截图 | `docs/UI/UIX-01-B/screenshots/`（47 张 PNG + `auto-check-report.json`） | headless Chrome 实际渲染；390/320 通过 `screens/device.html` iframe 还原真实 CSS 视口（Chrome 无头在 Windows 最小窗口约 500px） |
| 复现截图 | `node docs/UI/UIX-01-B/capture.mjs [编号前缀]` | 读取本机 Chrome；可用 `CHROME` 环境变量指定路径 |
| 自动检查 | `node docs/UI/UIX-01-B/check-prototype.mjs` | CDP：31 组「页面×状态」×5 视口 = 155 项溢出/越界/布局契约检查 + 5 项交互检查；结果写入 `screenshots/auto-check-report.json` |

> 全部为**脱敏模拟数据**、纯静态本地预览，非生产页面、非端到端，不依赖后端或外网，不进入 `Front` 构建。

---

## 2. 与 Agent A 设计契约的对齐（2026-12-17 版）

A 在 `docs/UI/UIX-01-A/设计契约.md` 发布后已逐条核对并以该契约修正本原型（此前预检/报告/简历曾按“无外壳”草拟，已改为契约规定的布局模式）：

| 页面 | 路由（不变） | A 契约布局模式 | 原型中的外壳 |
| --- | --- | --- | --- |
| 面试配置 | `/app/interview/setup` | `workspace` | 桌面侧栏 224px + 交互卡片；移动顶栏 + 底部 5 项导航；内容收窄为 820px 表单列（位于 1120px workspace 内） |
| 资料预检 | `/app/interview/:sessionId/precheck` | `workspace` | 同 workspace；内容 860px 居中 |
| 面试对话 | `/app/interview/:sessionId` | `focus` | 无侧栏/底栏；顶部 56px 精简栏（返回 + 标题/模式 + 面试信息 + 结束面试）；`h-dvh` 单层滚动，仅消息区滚动 |
| 面试记录列表 | `/app/reports` | `studio` | 保留侧栏 / 移动底栏；内容页内限宽 |
| 单场报告阅读 | `/app/reports?sessionId=...` | `studio` | 保留侧栏 / 移动底栏；页内标题行（返回 + 标题 + 打印/导出）与 900px 阅读列；**不新增独立路由** |
| 简历优化 | `/app/resume-optimizer` | `studio` | 保留侧栏 / 移动底栏；页内标题行（图标/标题/额度/历史）与 1040px 内限宽分栏 |

- 视觉 token 与 A 原型一致：rose 品牌色 + orange/emerald/violet/teal/sky 柔和辅助色、`rounded-card 24px` / `rounded-panel 28px`、`shadow-card` / `shadow-raised`、浅渐变卡片、轻量动效、44px 以上触控区；未引入任何组件库。
- 实施阶段（待确认后）B 只写自己的页面与 `features/interview/**`，复用 A 提供的 `.ui-page` / `.ui-page-head` / `.ui-card-*` 语义类与公共状态组件，不编辑 `styles/index.css`、`tailwind.config.ts`、`layouts/AppLayout.vue`、`router/routes/app.ts`、公共组件。
- **未做假设的部分**：A 尚未发出 `UIX-01-A READY`（业务源码未实施），最终外壳细节（例如移动端 `studio` 是否与 `workspace` 共用同一顶栏高度、底部安全距）以 A 交付为准。

### 需要 A / 主 Agent 确认的协调项

| 编号 | 事项 | 当前原型处理 | 需要谁确认 |
| --- | --- | --- | --- |
| B-C1 | 报告阅读改用页内完整阅读视图（`/app/reports?sessionId=...` 同路由，不再用 AppModal），四视图：综合评估 / 能力分析 / 面试回放 / 改进计划 | 原型已按此设计；列表 `sessionId` 直达、返回保留列表筛选 | 主 Agent 验收原型时确认 |
| B-C2 | 报告页头部新增「打印」按钮（仅 `window.print()` + 打印样式，不改数据/接口/PDF 导出）；现有「导出 PDF」保留 | 原型含 `打印` 与 `导出 PDF`；打印样式见 `shared.css` `@media print` | 主 Agent 确认是否属 UI 改造范围；如不需要可只保留导出 PDF |
| B-C3 | 预检 / 配置 / 简历页在移动端 `studio`/`workspace` 布局下的底部安全距与滚动容器由 A 外壳提供；原型用 `padding-bottom: 96px` + `env(safe-area-inset-bottom)` 近似 | 原型 CSS 近似 | A 实施时提供最终类名/间距 |
| B-C4 | 报告与简历在 `studio` 下保留侧栏/底栏（本原型已改），若主 Agent 希望报告改为 `focus`，需要 A 改 `meta.layout` | 按 A 现行契约 | A / 主 Agent |

---

## 3. 页面设计与任务覆盖（B01–B05）

### B01 面试配置（`pages/setup.html`）

- **问题**：原页面把模式、风格、方式、岗位、JD、简历、亮点、职级、轮次、公司、轮次预期、额度全部堆在一张长表单，移动端 2000px+，只靠红色 toast 报错。
- **方案**：三步 `选择类型 → 填写资料 → 确认开始`；步骤间可回退且保留输入；选填项（场景设置、版本信息）默认折叠并显示摘要（如「中级 · 一面 · 未填公司」）。
- **保留的业务规则**：综合/算法模式必填差异、算法方向必填、简历仅综合必填、目标职级/轮次默认值（中级/一面）、目标公司选填与 64 字上限、面试官风格、训练双模（仅功能位放开时显示，默认全真）、`预计轮次/时长/节奏` 信息条、额度显示（正常 / ≤3 / ≤1 / 0 / 不可用 / 加载中 / 签到奖励 +1）、上传识别中/成功/部分/失败、提交中防重、创建后进入预检分支。
- **状态（13）**：`step1`、`step1-notraining`（实验开关关闭时整块隐藏）、`step2-comp`、`step2-uploading`、`step2-upload-fail`、`step2-errors`（字段级错误保留输入）、`step2-algo`、`step3`、`step3-creating`、`quota-empty`、`quota-unknown`、`quota-loading`、`quota-reward`。
- **实现落点（确认后）**：`pages/app/InterviewSetupPage.vue`；不新增接口/字段；`initSession` 入参与跳转完全不变。

### B02 资料预检 + 面试对话（`pages/precheck.html`、`pages/chat.html`）

**资料预检**

- 保留：30 秒说明、AI 画像（summary / 岗位要求 / 简历亮点 / 还想确认）、本场考察能力 chips、最多 2 条澄清问题（500 字上限、可跳过，`预检结果不计入评分`）、生成中轮询提示与 8 秒慢提示、预检降级提示、底部双操作、提交失败保留输入。
- 优化：状态条合并、问题卡片带原因与字数、加载失败给出明确出口说明（原实现静默回退配置页）。
- **状态（7）**：`ready`、`pending`、`slow`、`submitting`、`degraded`、`submit-error`、`load-error`。

**面试对话（focus，`h-dvh` 单层滚动）**

- 保留：多轮消息/点评徽标/逐轮点评默认收起、SSE 失败消息的重试（`errorRetryable`）、训练模式辅助（`给点提示/换个角度问` 剩余次数，仅 `featureFlags.trainingMode && TRAINING`）、反问环节（建议、1000 字、跳过、提交）、建议作答时长与超时轻提示（用时不参与评分）、结束确认弹窗、上下文不完整补录弹窗、结束后的评估生成中/失败提示与评估弹窗（查看评估 / 重新生成评估）、完整报告提示条进入面试记录。
- 优化：阶段进度 / 轮次计划 / 能力覆盖清单从消息流中移入「面试信息」侧边抽屉（桌面右侧 400px / 移动底部面板），降级提示保留在消息流顶部常显不折叠；头部固定为 返回 + 标题/模式 + 轮次 chip + 面试信息 + 结束/查看评估。
- **状态（18）**：`qa`、`expanded`、`typing`、`sending`、`training`、`overtime`、`reverse-qa`、`degraded`、`stream-error`、`ended`、`ended-pending`、`ended-eval-error`、`aux`、`end-confirm`、`context-modal`、`result`、`result-pending`、`result-error`。
- **实现落点**：`pages/app/InterviewPrecheckPage.vue`、`pages/app/InterviewChatPage.vue`、`features/interview/InterviewResultModal.vue`（仅布局/视觉；`stores/interview.ts` 的 SSE、去重、重试、状态机与 all API 契约不动）。

### B03 面试记录 + 单场报告阅读（`pages/reports.html`、`pages/report-detail.html`）

**记录列表**

- 保留：模式筛选（全部/综合/算法）与后端全量统计口径、统计卡（累计/平均/最高 + 已评估场次）、轮次差 ≥3 提示、分数趋势图（≥2 场已评估、60 分线、hover 提示）、分页、空/加载/错误分离、未评估场次显示 `-- / 未评估`、`sessionId` 直达。
- **状态（5）**：`list`、`filtered-algo`、`loading`、`empty`（含去模拟面试 CTA）、`error`。
- 移动端：趋势图保留，静态 tooltip 在窄屏隐藏避免裁切；记录卡压缩为 标题 + chips + 分数列。

**单场报告阅读（studio，`/app/reports?sessionId=...`）**

- 四视图：
  1. **综合评估**：总分环 + 等级（沿用 `utils/score.ts` 阈值与颜色 85/70/60）、等级/模式/轮次/覆盖/完成度事实条、降级提示、总体评价、亮点、改进方向、岗位能力覆盖（降级或专项场次不展示，符合原逻辑）、反问环节（不计入总分）、本场事实（轮次、节奏「不计入总分」、训练辅助中性标注）、由本场衍生（专项入口）。
  2. **能力分析**：评分口径提示；维度卡（分数/满分、进度条、点评、证据 chips 点击跳转回放并高亮该轮）；证据不足维度灰色虚线卡「证据不足，未给分」且不生成参考答法。
  3. **面试回放**：页内完整回放（非弹窗），AI/USER/SYSTEM 气泡、逐轮评级、训练辅助中性标注；空回放提示旧场次可能未保存逐条消息。
  4. **改进计划**：优先改进、学习建议、简历优化建议，以及参考表达与专项练习（按维度得分升序；`结论/依据/边界`、你的原话、建议表达；状态覆盖 READY / 生成中骨架 / 证据不足 / 未评估；每个维度下有 `针对这个能力再练 3 轮`（含今日剩余次数与用完禁用逻辑）与 `去题库练相关题`（无匹配时禁用并说明）；**不出现未立项的「加入学习计划」**）；末尾下一步：返回记录 / 再进行一场模拟面试。
- 头部：返回记录、标题、元信息、打印（见 B-C2）、导出 PDF（沿用 `downloadReportPdf`）。
- **状态（11）**：`overview`、`ability`、`replay`、`evidence-jump`、`replay-empty`、`plan`、`degraded`、`retrain`、`loading`、`error`、`unevaluated`（40401 整场未评估）。
- **实现落点**：`pages/app/InterviewReportPage.vue`、`features/interview/InterviewReplayTab.vue`、`SampleAnswerPanel.vue`、`RetrainActions.vue`、`ReverseQaPanel.vue`、`SessionFacts.vue`（保留组件对外契约与测试语义，必要时仅调整样式/布局）。
- **数据缺口说明**：现有 `EvaluateResult` 不含“改进计划”的结构化步骤字段，本原型基于既有 `improvements` / `suggestion` / `resumeAdvice` / 维度 `comment` 与 `SampleAnswerPanel` 展示，**不新增字段**；若主 Agent 认为「优先改进」需要拆条，则属于接口范围，另行立项。

### B04 简历优化（`pages/resume.html`）

- **问题**：原页面在单屏内同时放额度、上传、14 行正文 textarea、JD、版本名/目标岗位、提交、结果评分、JD 匹配、所有逐段卡片（每段两个文本框）、导出、面试联动、历史与对比，移动端极长且主路径不清。
- **方案**：四阶段 `准备简历 → AI 分析 → 结果总览 → 逐段优化`（步骤条可回看）；桌面双栏（编辑列 + 设置/额度列），移动单列。
- **保留的业务与状态语义**：
  - 准备：PDF/DOC/DOCX ≤5MB、上传解析三态（成功/部分/失败-不支持 OCR 引导粘贴）、文字可编辑、JD 选填（填写后提示结构化清单）、版本名/目标岗位、字数与原文确认、提交校验、额度（正常/用完/未知可重试，不伪装 0 或满额）、失败保留输入与错误显示。
  - 分析中：后台进行可离开、轮询暂停（网络异常/超时）提示保留任务号不重复提交不重复扣次数。
  - 结果总览：综合分环 + 档位（沿用现有 ≥80/60/40 阈值）、四维进度条与点评、面试联动复盘；子标签「评分总览 / 岗位匹配」；JD 匹配：`jdMatch` 摘要、`全部/已具备/表达不足/缺失` 计数筛选、每条要求的状态、简历证据（缺失时明确“未找到支撑原文”）、建议动作、未判定兼容。
  - 逐段优化：桌面左列表 + 右详情 / 移动端上下切换（上一段/下一段/段落列表），原文与改写稿对照（移动端改为上下堆叠），改写稿可编辑；`采纳/忽略/撤回`、重叠冲突提示与自动撤回对方、`需核实数字`、`待补充指标` 与提示文案、`全部采纳`（重叠时只采纳不冲突段）、合并预览（以完整原稿为底、未采纳/不可定位保持原文）、`复制全文`、`下载 .md`、`下载 .txt`、未取得原稿时明确报错；导出核对提醒。
  - 历史：抽屉承载，加载/失败重试/空分开；两次版本维度对比（未选满不同版本时提示）；只在需要时展开，不再挤占主流程。
- **状态（21）**：`prepare`、`prepare-empty`、`prepare-parsing`、`prepare-partial`、`prepare-parse-fail`、`prepare-error`、`prepare-quota-unknown`、`prepare-quota-zero`、`analyzing`、`analyzing-paused`、`overview`、`overview-nojd`、`jd`、`optimize`、`optimize-adopted`、`optimize-merged`、`optimize-merge-error`、`history`、`history-loading`、`history-error`、`history-empty`。
- **实现落点**：`pages/app/ResumeOptimizerPage.vue`、`utils/resumeAdoption.ts`（不改）、`ResumeOptimizerPage.test.ts`（B 负责，按新结构适配并保留全部既有断言语义：程序回填不清报告、用户修改失效、FAILED 恢复、历史失败/空、上传校验、作用域暂存键、切号清空、迟到响应隔离、重叠采纳统计、额度失败重试）。
- **明确未做**：M06 V1.2+ 编辑器/模板/新导出类型/资产库/JD 收藏/岗位管理、双评分模型；不虚构经历、技术、职责或数字。

### B05 领域组件与长文本、移动操作区、空错状态、返回路径与测试

- 组件拆分建议（实施阶段放在 `features/interview/`）：`InterviewInfoSheet`、`ReportScoreHero`、`ReportOverviewTab`、`ReportAbilityTab`、`ReportPlanTab`（含参考表达折叠与专项入口）、`ResumeStageStepper`、`ResumeSectionList`、`ResumeSectionDetail`、`ResumeHistoryDrawer`、`ResumeMergedPreview`；本阶段仅在原型内体现布局，尚未创建 Vue 组件。
- 跨页返回路径：配置 ↔ 资料预检（预检失败/加载失败出口）；对话返回配置（现有行为，离开后可再进入）；报告返回记录列表（保留筛选/页码）；简历历史抽屉/合并预览可关闭回到当前段落；资料预检加载失败回配置。
- 测试补强计划（实施阶段执行）：页面级 Vitest 覆盖 B01–B04 新增交互与状态；保留并更新 `ResumeOptimizerPage.test.ts`、`SampleAnswerPanel.test.ts`；报告页新增 `InterviewReportPage.test.ts` 覆盖四视图、证据定位、未评估、降级、导出；配置/对话/预检新增步骤、状态与 SSE 失败重试用例。

---

## 4. 不变量与边界核对

| 约束 | 本阶段结果 |
| --- | --- |
| 不修改业务源码 / 公共组件 / 全局样式 / 导航 / 路由 | 仅新增 `docs/UI/UIX-01-B/**`；`git status` 无新增业务改动 |
| 无新增接口、字段、DDL、权限、额度、评分、AI 调用 | 原型纯静态，不发起任何请求 |
| 不新增路由 / query 契约 | 所有页面沿用现有路由；报告阅读复用 `/app/reports?sessionId=...` |
| 不提前实现 V2/V3/V4、M06 后续、语音面试 | 报告中无“加入学习计划”入口；简历无编辑器/模板/资产；无录音/语音入口/按钮 |
| 不用减少功能换整洁 | 第 3 节逐页列出保留项；未删除任何既有操作 |
| 关键提示/口径/额度不隐藏 | 降级提示常显；用时不参与评分、反问不计分、预检不计分、额度未知不显示 0/满额、证据不足未给分 |
| 不伪造数据 | 全部文案与数字为脱敏示例，已在页面与截图标题标注“脱敏模拟数据 · 原型” |

---

## 5. 验证证据

### 5.1 原型自动检查（实际执行）

- 命令：`node docs/UI/UIX-01-B/check-prototype.mjs`
- 结果：**155 / 155 通过**（31 组页面×状态 × 320/390/768/1024/1440），**5 / 5 交互通过**；明细见 `screenshots/auto-check-report.json`。
- 覆盖：横向溢出、可见元素越界、`focus` 无侧栏/底栏、`workspace/studio` 桌面有侧栏且无底栏 / 窄屏有底栏、对话输入区在视口内；交互：报告证据锚点→回放高亮、简历逐段采纳/撤回计数、移动端历史抽屉与对比行、配置步骤切换与确认摘要、对话点评默认收起与展开。
- 注意：这是**原型 HTML** 的自动化验证，不代表 Vue 实现后的 DOM 已通过。

### 5.2 前端基线命令（只读执行，未改任何业务文件）

原始日志归档在 `docs/UI/UIX-01-B/evidence/`：`baseline-lint.log`、`baseline-test.log`、`baseline-build-npm.log`、`baseline-tsc.log`、`baseline-vite-isolated-outdir.log`。

| 命令 | 结果 | 说明 |
| --- | --- | --- |
| `cd Front && npm run lint` | 退出码 0 | `eslint . --ext .ts,.vue --max-warnings 0` 通过 |
| `cd Front && npm run test` | 退出码 0 | 24 个测试文件、227 个用例全部通过 |
| `cd Front && npx vue-tsc -b` | 退出码 0 | 类型检查通过 |
| `cd Front && npm run build` | 退出码 1 | `vue-tsc -b` 通过、Vite 完成 228 模块转换，在 `prepare-out-dir` 清空既有 `Front/dist/assets`（55 个文件）时被环境批量删除保护拦截（`SAFE_DELETE_BULK_CONFIRM_REQUIRED {"count":55,"threshold":50}`）；非代码错误 |
| `cd Front && npx vite build --outDir C:/Users/wang/WorkBuddy/uix-b-build-check` | 退出码 0 | 使用隔离输出目录验证完整构建成功（3.28s），未触碰 `Front/dist` |

### 5.3 截图清单（`docs/UI/UIX-01-B/screenshots/`）

| 分组 | 文件 |
| --- | --- |
| 总览 | `00-index.png` |
| B01 配置（1440） | `01` 步骤1、`02` 步骤2 综合、`03` 步骤3 确认、`04` 步骤2 算法、`05` 校验失败、`06` 额度用完 |
| B02 预检（1440） | `07` 就绪、`08` 生成中、`09` 降级 |
| B02 对话（1440） | `10` 作答中、`11` 训练模式、`12` 反问、`13` 已结束待评估、`14` 面试信息抽屉、`15` 结束确认 |
| B03 列表（1440） | `16` 列表、`17` 空状态、`18` 读取失败 |
| B03 报告（1440） | `19` 综合评估、`20` 能力分析、`21` 证据定位回放、`22` 改进计划、`23` 降级、`24` 整场未评估 |
| B04 简历（1440） | `25` 准备、`26` 分析中、`27` 评分总览、`28` 岗位匹配、`29` 逐段优化（冲突）、`30` 合并预览、`31` 历史版本、`32` 识别失败 |
| 移动 390 | `33` 配置步骤1、`34` 配置步骤2、`35` 配置步骤3、`36` 预检、`37` 对话、`38` 对话训练、`39` 面试记录、`40` 报告综合评估、`41` 报告改进计划、`42` 简历准备、`43` 简历逐段优化、`44` 简历历史抽屉 |
| 平板 768 | `45` 配置步骤1、`46` 报告综合评估 |

---

## 6. 未验证项与限制

1. **未修改任何业务源码**，因此 Vue 组件实现后的真实 DOM、Vue 生态交互（`AppModal` 焦点陷阱、`AppSelect` 下拉层级、Pinia/SSE 行为、路由守卫）未在本阶段验证；需在原型确认 + A 发出 `UIX-01-A READY` 后按任务卡实施并回归。
2. **真实后端/真实账号未接入**：原型为静态脱敏数据，接口错误码（40401、409 等）与降级场次仅按现有代码语义模拟，非端到端。
3. **移动端软键盘**：原型用 `h-dvh` 验证了固定视口下输入区在视口内，但 iOS/Android 真实键盘弹出时的 `visualViewport` 行为需在实施后真机或 DevTools 设备模拟中验证。
4. **打印**：仅提供 `@media print` 基础样式与按钮占位，未验证真实打印预览/分页效果。
5. **真实数据长度**：超长简历、超长 JD、超长报告文本（20+ 段）仅以示例文本验证布局，实施时需用边界长度（接口上限内）复测。
6. **A 侧最终外壳**：A 尚未实施 `meta.layout`/公共类，原型使用的是按 A 契约与原型复刻的近似外壳样式。

---

## 7. 回退方式

本阶段无业务源码改动。回退只需移除 `docs/UI/UIX-01-B/` 目录（原型、脚本、截图与说明文档），不影响 `Front`、`Backend`、`sql` 与现有未提交修复。
