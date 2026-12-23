# 面试达人 · UI 细节修复独立审查报告

- 审查日期：2026-12-22
- 审查角色：独立前端审查与验收 Agent（只读审查 + 本地隔离浏览器复现，未修改任何业务代码）
- 审查对象：《面试达人 UI 细节修复任务书》UI-01～UI-06 与《面试达人-UI细节修复交付报告》
- 证据目录：`docs/测试文档/UI细节修复/独立审查证据/`（独立脚本输出 `review-report.json`、`extra-report.json` 与截图）

---

## 1. 审查结论

**有条件通过。**

UI-01～UI-05 的核心修复经独立浏览器复现成立：滚动锁根因修复有效、下拉菜单改为 Teleport + fixed 后定位/翻转/滚动跟随/键盘/弹窗内使用均正常、对话区放宽到 1080px 且无横向溢出、输入框伸缩与中文输入法防误发有效、动效与减少动态效果符合要求。未发现阻断性缺陷，也未发现由本次改动引入的可见层级回归或业务逻辑破坏。

“有条件”指以下 3 项需主 Agent/产品确认或补验，均不要求立即返工代码：

1. **发送失败语义与验收表字面不一致**：真实 SSE 500 时输入框被清空，用户内容仅以对话气泡 +「点击重试」保留。需产品确认是否接受该语义（当前实现保留内容且可重试，但未“恢复输入内容”）。
2. **移动端真实软键盘未验证**（任务书允许列为未验证）：iOS/Android `visualViewport` 与 `h-dvh` 下的输入框/发送按钮/最新消息可见性无真机证据。
3. **真实后端 / 真实 SSE 联调未做**：本次开发与独立审查的浏览器验证均基于 CDP 模拟接口（脱敏 mock），不能替代隔离环境真实链路验证。

---

## 2. 审查环境

| 项目 | 内容 |
| --- | --- |
| 代码版本 | 仓库 HEAD `7eb4010`，工作区存在大量未提交改动（含本任务与其他任务混合改动的后端、SQL、前端页面、文档）。本任务无法通过 git 精确切分，按文件核对：`scrollLock.ts`、`AppSelect.vue`、`AppSelect.test.ts`、`AppModal.vue`、`AppModal.test.ts`、`InterviewChatPage.vue`、`InterviewChatPage.test.ts`、`styles/index.css`、`UserSidebar.vue`、`PracticeListPage*.test.ts`、`test-scripts/ui-detail-fix-browser-check.mjs` |
| 前端环境 | `Front/` Vite dev server（`http://127.0.0.1:5199`），Node 本地环境；`npm run lint` / `npm run test` / `npm run build` 均在本地实跑 |
| 后端环境 | 未启动后端；未连接测试库/生产库；所有 API 由 CDP `Fetch` 拦截返回脱敏模拟数据 |
| 浏览器与视口 | 本机 Chrome（`C:/Program Files/Google/Chrome/Application/chrome.exe`）headless=new + CDP；独立脚本**未关闭滚动条**（保留经典滚动条，`--window-size=1440,900`），与开发脚本的 `--hide-scrollbars` 不同；视口覆盖 1920×1080、1440×900、1280×720、1280×700、1280×600、1280×480、1024×640、390×844、320×568；`prefers-reduced-motion: reduce` 通过 CDP 媒体模拟 |
| 数据来源 | 全部为脚本内构造的模拟数据（用户 `文杰`、角色 USER/ADMIN 可切换、模拟会话 5、模拟 SSE 流与受控 500 失败）；未发送真实作答、未结束真实面试、未创建真实数据 |

独立审查脚本（位于系统临时目录，未写入业务代码）：`C:\Users\wang\AppData\Local\Temp\ui-review\review.mjs`、`extra.mjs`。主脚本 45 项检查，其中 1 项因审查脚本自身期望文案写错（实际选中「知识盲区」而非「概念不清」）被记为 FAIL，核对 DOM 后行为正确；补测脚本 6 项中 2 项因 mock 返回 8 个模块选项而断言写 7 项被记为 FAIL，核对后行为正确。即**有效断言 45/45、补测 6/6 全部通过**。

---

## 3. 逐项验收表

### UI-01 侧栏与弹窗

| 编号 | 验收要求 | 操作与预期 | 实际结果 | 结论 | 证据 |
| --- | --- | --- | --- | --- | --- |
| 1.1 | 页面顶部打开/关闭帮助弹窗侧栏不跳动 | 1440×900 顶部真实点击「帮助与反馈」 | `aside.top=0`，账户/帮助/折叠按钮位置前后一致，`scrollY=0` | 通过 | 开发 `browser-report.json`；独立 `review-report.json` |
| 1.2 | 页面滚动中部打开/关闭帮助弹窗侧栏不跳动、滚动位置保持 | 滚动到中部真实点击帮助 → ESC | 打开后 `aside.top=0`、`acctTop` 等与滚动后一致、`scrollY` 保持；ESC 后 `html/body overflow` 恢复、焦点回到帮助按钮 | 通过 | 独立 A2/A5、`A-help-open-scrolled.png` |
| 1.3 | 根因修复不是绝对定位掩盖 | 代码核对 + 现象复现 | `scrollLock.ts` 仅锁 `body`，不再写 `document.documentElement.style.overflow`；侧栏仍为 `sticky top-0 h-dvh`，未引入绝对定位 | 通过 | `Front/src/utils/scrollLock.ts`、`UserSidebar.vue:37-44` |
| 1.4 | 导航可滚动、底部操作区可访问 | 1280×600 短屏检查 `overflow-y:auto`、按钮命中 | 导航区 `overflow-y:auto`，帮助/账户/折叠按钮均在视口内且 `elementFromPoint` 命中 | 通过 | 独立 A6、`A-short-600.png` |
| 1.5 | 侧栏折叠（收起）状态 | 滚动后收起侧栏再打开帮助 | 宽度 63px（64-1px 边框），位置不跳动；外层 `transition-property: width`、200ms | 通过 | 独立 A7；`UserSidebar.vue:36-43` |
| 1.6 | 管理员侧栏 + 短屏 | ADMIN 角色 1280×700 滚动后打开帮助 | 含「管理后台」入口，`aside.top=0`，底部按钮 `bottom≤700` | 通过 | 独立 A8、`A-admin-700.png` |
| 1.7 | 移动端账户菜单 → 帮助 | 390×844 滚动后账户菜单打开帮助 | 底部导航位置不变、无横向溢出、弹窗出现 | 通过 | 独立 A10、`A-mobile-help.png` |
| 1.8 | 焦点管理、ESC、背景滚动锁 | 打开弹窗焦点入内；滚轮尝试滚动背景；ESC 关闭 | 焦点进入 dialog；背景滚轮不改变 `scrollY`；ESC 关闭；`#app` 加 `inert`，关闭后移除 | 通过 | 独立 A3/A4/A5/A9 |
| 1.9 | 多层弹窗 ESC 只关最上层、内层关闭不误解锁 | 代码核对 + 单测 | `modalStack` 栈顶判断 + 引用计数 `lockCount` 单测通过；浏览器未单独复现真实多层页面 | 部分通过（单测+代码，浏览器未复现） | `AppModal.test.ts:28-38`、`AppModal.vue:110-185` |
| 1.10 | 旧版 iOS 背景滚动锁 | `body{overflow:hidden}` 在旧 iOS Safari 可能仍可滚动 | 未真机验证，开发报告已披露 | 未验证 | 开发报告第六节 |
| 1.11 | 真实滚动条宽度补偿 | 默认浏览器滚动条下打开弹窗 | 独立脚本保留经典滚动条：未锁定前 `window.innerWidth > clientWidth` 时打开弹窗，`body` 设置 `overflow:hidden` 且 `paddingRight` 补偿，侧栏位置稳定 | 通过 | 独立 A3（开发脚本因 `--hide-scrollbars` 未覆盖该路径） |

### UI-02 下拉菜单

| 编号 | 验收要求 | 操作与预期 | 实际结果 | 结论 | 证据 |
| --- | --- | --- | --- | --- | --- |
| 2.1 | 目标职级菜单完整显示、不被裁切、末项可点 | 1440×900 步骤 3 打开目标职级 | 菜单挂 `body`、`position:fixed`、`z-index:10050`；5 项全部在视口内；末项「专家」`elementFromPoint` 命中 | 通过 | 独立 B4、开发 `10-setup-1440x900-level-dropdown.png` |
| 2.2 | 点击末项选择并关闭 | 点击「专家」 | 文本变为「专家」，菜单关闭 | 通过 | 独立 B10、开发脚本同名断言 |
| 2.3 | 键盘方向键、Home/End、Enter | 真实键盘事件：ArrowDown 展开/移动、ArrowUp、End、Enter | `aria-activedescendant` 依次变化，End 到 `-opt-4`，Enter 选中「HR 面」并关闭 | 通过 | 独立 B2、开发脚本 |
| 2.4 | Tab 关闭并移动焦点 | 打开菜单后按 Tab | 菜单关闭、焦点移到下一控件 `#setup-company`、选中值不变 | 通过（浏览器） | 独立 B3；单测未覆盖 Tab |
| 2.5 | ESC 只关菜单不改值 | 打开菜单按 ESC | 菜单关闭、已选值保留 | 通过 | 独立 B6 |
| 2.6 | 点击外部关闭 | 点击页面空白 | 菜单关闭、值不变 | 通过 | 独立 B7 |
| 2.7 | 接近视口底部自动向上展开 | 1280×720 触发元素贴近底部 | 菜单向上展开，`top<触发元素 top`，全部选项在 720 内且末项可命中 | 通过 | 独立 B8、开发 `11-setup-1280x720-dropdown-near-bottom.png` |
| 2.8 | 滚动/缩放后不错位 | 菜单打开时滚动 80px；打开时视口 1440→1024×640 | 滚动后菜单跟随触发元素（`menu.top - trigger.bottom ≈ 8`）；缩放后重新定位、5 项仍在视口内 | 通过 | 独立 B5/B9 |
| 2.9 | 长列表内部滚动、末项可达 | 错题本按模块筛选（8 项） | `maxHeight=288px`，`scrollHeight 364 > clientHeight 288`；滚轮在菜单内滚动不关闭、不漏到页面；End 定位末项并滚入可视区，Enter 选中 | 通过 | 独立 E1-E4（断言计数写 7 实际 8，行为正确）、`E-long-list.png` |
| 2.10 | 移动端菜单完整、无横向溢出 | 390×844 打开目标职级 | 菜单在视口内、末项可命中、`scrollWidth=390` | 通过 | 独立 B11、`B-mobile-dropdown.png` |
| 2.11 | `label for` 指向修复 | 点击 `label[for=setup-round]` | `#setup-round` 为 `BUTTON[role=combobox]`，点击 label 后聚焦 | 通过 | 独立 B1、`InterviewSetupPage.vue:947-952` |
| 2.12 | 弹窗内使用：层级、点击外部、ESC 顺序、弹窗滚动容器 | 错题本「学习档案」弹窗（`zIndex=80`）内两个 AppSelect；短视口 480 下滚动弹窗容器 | 菜单浮在弹窗之上可命中；选择后菜单关、弹窗留；ESC 先关菜单再关弹窗，背景 `inert/overflow` 恢复；弹窗容器滚动时菜单跟随重定位 | 通过 | 独立 B12-B14、E5/E6 |
| 2.13 | 抽屉内使用（后台 AI 模型管理） | AiChannelDrawer / AiBindingDrawer / AiCatalogTab 弹窗 | 仅代码核对 + 单测覆盖 AppModal 内使用；未在浏览器打开后台抽屉复现 | 未验证（低风险，同一组件同一路径） | `AppSelect.test.ts:157-185` |
| 2.14 | 是否仅靠提高 z-index 掩盖裁切 | 代码核对 | 改为 Teleport + fixed + 视口空间计算；触发根节点不再需要 `z-[120]`；属于结构性修复 | 通过 | `AppSelect.vue:106-152` |

### UI-03 对话区与长内容

| 编号 | 验收要求 | 操作与预期 | 实际结果 | 结论 | 证据 |
| --- | --- | --- | --- | --- | --- |
| 3.1 | 桌面 1920/1440/1280 阅读空间放宽到 1000–1120 | 打开模拟面试页测量 | 顶栏内层/消息区/输入区内层均为 1080px；AI 气泡最大 900px（>768），用户气泡最大 760px；三区对齐 | 通过 | 独立 C1、`C-chat-1440.png` |
| 3.2 | 长 URL、连续英文、长文本不横向溢出 | mock 长 URL + 无断点英文长串 | `docScrollWidth == vw`、`main.scrollWidth <= clientWidth+1`，气泡全部在视口内 | 通过 | 独立 C1 |
| 3.3 | 窄屏 390/320 无溢出、按钮可见 | 390×844、320×568 | 无横向溢出；输入框、发送按钮、返回/面试信息/结束面试按钮均在视口内 | 通过 | 独立 C2、`C-chat-390.png` |
| 3.4 | 代码块换行/内部滚动 | 代码核对 + 截图 | 聊天 Markdown 渲染 `markdown.ts` 不支持围栏代码块，``` 原样作为段落文本（仅按 `overflow-wrap:anywhere` 换行），新增 `.markdown-content pre` 规则对聊天页不生效；属既有渲染能力限制，不是本次回归 | 部分达成（长内容不溢出达成；“代码块内部滚动”未实际产生） | `Front/src/utils/markdown.ts:57-92`、开发截图 `14-chat-1440x900.png` |

### UI-04 输入框与对话交互

| 编号 | 验收要求 | 操作与预期 | 实际结果 | 结论 | 证据 |
| --- | --- | --- | --- | --- | --- |
| 4.1 | 空白未聚焦约 52–56px | 进入页面不聚焦 | 56px，`transition-duration 0.2s` | 通过 | 独立 C3 |
| 4.2 | 聚焦展开 ≥112px | 真实鼠标点击 | 112px | 通过 | 独立 C4 |
| 4.3 | 多行随内容增长、封顶后内部滚动 | 6 行 / 24 行长文本 | 6 行 >112 且 ≤320；24 行封顶 320、`scrollHeight>clientHeight` | 通过 | 独立 C5/C6 |
| 4.4 | 有草稿失焦保留草稿与可识别高度 | 长草稿失焦 | 失焦后值未变、高度与封顶高度一致 | 通过 | 独立 C7 |
| 4.5 | 清空/发送成功恢复合适高度 | 清空失焦；聚焦按 Enter 发送 | 清空失焦回 56px；发送后输入框清空且（仍聚焦时）回 112px | 通过 | 独立 C8/C10 |
| 4.6 | 发送失败保留或恢复输入内容、可重试 | 受控 500：真实 SSE 失败（store 内部重试 1 次后失败） | 用户回答保留为对话气泡、出现「点击重试」；但 `textarea` 已被清空且无错误回填；页面 `catch` 仅在 store 抛出异常时回填，真实 SSE 失败不会走该分支 | 有条件通过（内容未丢且可重试，但未恢复输入框，与验收表“保留或恢复输入内容”字面有偏差） | 独立 C12、开发 `browser-report.json` `textareaValue:""` |
| 4.7 | 面试结束禁用与提示 | mock FINISHED | 输入禁用、发送禁用、占位「面试已结束，无法继续发送」、高度 56px | 通过 | 开发 `browser-report.json`；代码核对 `InterviewChatPage.vue:1153-1174` |
| 4.8 | 中文输入法组合输入不误发 | CDP `Input.imeSetComposition` 组合中按 Enter，再 `Input.insertText` 提交后按 Enter | 组合期间用户消息数不变、未发送；提交后 Enter 正常发送且输入清空 | 通过 | 独立 C13；单测 `InterviewChatPage.test.ts:350-370` |
| 4.9 | Shift+Enter 换行、Enter 发送 | 真实键盘事件 | Shift+Enter 插入换行不发送；Enter 发送 | 通过 | 独立 C14 |
| 4.10 | 查看历史消息不被强制拉回底部 | 消息区滚到中段，真实点击输入框展开；发送后流式期间上滚 | 展开后 `scrollTop` 不变；流式回答到达时 `scrollTop` 保持不变 | 通过 | 独立 C9/C10、`C-chat-history-new-msg.png` |
| 4.11 | 位于底部发送成功自动滚底 | 滚到底部发送 | `scrollHeight-scrollTop-clientHeight < 4` | 通过 | 独立 C11 |
| 4.12 | 箭头键/输入法/失败/历史消息自动化回归 | `npm run test` | `InterviewChatPage.test.ts` 12 例通过（含新增 4 例） | 通过 | 测试输出 |
| 4.13 | 移动端虚拟键盘 | 真机键盘 | 未验证；代码仅监听 `window.resize`，未处理 `visualViewport` | 未验证 | 开发报告第六节 |
| 4.14 | 反问、训练辅助等其他输入语义不被破坏 | 代码核对 | 反问 textarea 仍独立 `rows=3`，未改动训练动作逻辑；相关单测通过 | 通过 | `InterviewChatPage.vue:1096-1147`、`InterviewChatPage.test.ts` |

### UI-05 动画与可访问性

| 编号 | 验收要求 | 操作与预期 | 实际结果 | 结论 | 证据 |
| --- | --- | --- | --- | --- | --- |
| 5.1 | 下拉、输入框、侧栏、弹窗有轻量过渡且不阻碍操作 | 计算样式 + 交互 | 下拉 fade+translate/scale 160ms；输入框 height 200ms（测量时关闭过渡）；侧栏 width 200ms；弹窗 200ms（既有） | 通过 | 独立 D3/D4、A7、C3 |
| 5.2 | 避免重复叠加/持续重播/闪烁 | 代码核对 | 消息入场动画仅新消息挂类（历史消息类数量 0），一次性 `forwards`；下拉箭头 200ms 旋转；无重复动画 | 通过 | 独立 C1（`historyNoAnim=0`）、`InterviewChatPage.vue:650-663` |
| 5.3 | 尊重减少动态效果 | 模拟 `prefers-reduced-motion: reduce` | 输入框/消息/下拉/弹窗过渡时长压到 `0.001ms`；输入仍可展开与输入；下拉仍可打开选择 | 通过 | 独立 D1/D2；`index.css:172-181` |
| 5.4 | 键盘焦点可见与语义 | 键盘操作 | combobox/listbox/option 语义完整（`aria-expanded/controls/activedescendant/selected/labelledby`）；焦点保留在触发按钮；弹窗 Tab 陷阱与关闭后焦点回触发；触发按钮有 focus-visible 边框/环 | 通过 | `AppSelect.vue:259-335`、独立 A4/A5/B2/B3 |
| 5.5 | 浅色/圆角/玫瑰红风格保持 | 截图目检 | 视觉风格与原页面一致 | 通过 | `A-help-open-scrolled.png`、`C-chat-1440.png` |

### 代码与测试核对

| 编号 | 要求 | 实际结果 | 结论 |
| --- | --- | --- | --- |
| 6.1 | 无后端/接口/数据结构/业务规则改动 | 任务相关文件均为前端样式、布局、公共下拉与测试；store、API、SQL 未在本任务范围内改动（工作区中后端/其他前端文件为开工前既有未提交改动，无法从 git 区分来源） | 通过（按文件核对） |
| 6.2 | 无无关重构/重复实现 | `AppSelect` 改为 Teleport 后移除根节点 `z-[120]/z-10`；`index.css` 仅追加 `.markdown-content` 长内容规则；`AppModal.vue` 的 `inert`/`overscroll-contain`/`fixed` 遮罩改动可能来自前序任务，开发报告未列入本次修改，来源无法完全区分 | 基本通过，来源说明见问题 P5 |
| 6.3 | 不通过删断言/跳过检查伪造通过 | `AppModal.test.ts` 将“锁 html 与 body”改为“只锁 body、不锁 html、#app inert”，属根因修复后的断言更新且有理由；`PracticeListPage*.test.ts` 改为从 `document.body` 查询 listbox，断言内容保留 | 通过 |
| 6.4 | 自动化回归覆盖 | 新增 `AppSelect.test.ts` 6 例、`InterviewChatPage.test.ts` 4 例；缺口：未覆盖 `scrollLock` 的 sticky 侧栏场景（仅 AppModal 断言不锁 html）、AppSelect 的 Tab 关闭、滚动跟随定位、长列表内部滚动仅由浏览器脚本覆盖 | 部分通过（建议补测，非阻断） |

---

## 4. 问题清单

未发现 P0/P1 阻断问题。以下为 P2/P3 问题与风险（均不需要按“返修阻断”处理，除 P1 需产品确认外）。

### P1（P2 级，需产品决策）：发送失败未恢复输入框，仅保留对话气泡与重试

- 复现条件：模拟面试进行中，对话页，`POST /api/interviews/sessions/5/stream-answer` 返回 500（受控 mock，不触碰真实环境）。
- 操作步骤：输入回答 → 点击发送（或按 Enter）→ 等待重试结束。
- 实际结果：`store.submitUserMessage` 内部消化异常，用户回答以气泡保留、AI 失败占位显示「点击重试」，`textarea.value === ""`；页面 `onSend` 的 `catch` 不会触发，输入框不会回填。
- 预期结果：按任务书 UI-04 表格“发送失败：保留或恢复输入内容，用户可重试”，应明确“保留在对话中 + 可重试”是否即满足；若要求回填输入框，需要同步评估重复提交/幂等。
- 影响范围：模拟面试对话页发送失败路径；不影响已成功发送的轮次。
- 代码位置：`Front/src/pages/app/InterviewChatPage.vue:223-247`（清空与 catch 回填）、`Front/src/stores/interview.ts:314-449`（SSE 失败内部重试与 recoverStream）。
- 是否本次引入：否（原有 store/页面行为，本次未改），但本次交付将其作为 UI-04 验收通过项。
- 修复建议：先由产品确认语义；若需回填，按 `requestId` 幂等复用让用户修改后重发不重复计轮，或保持现状并在任务书/产品文档写明“失败内容保留在对话中并可点击重试”。

### P2（P2 级，未验证风险）：移动端真实软键盘

- 复现条件：iOS Safari / Android Chrome 真机，在对话页聚焦输入框弹出软键盘。
- 实际结果：未验证。代码使用容器 `h-dvh`，仅监听 `window.resize` 重算最大高度，未监听 `visualViewport`；iOS Safari 键盘弹出不改变布局视口时，输入区可能被键盘遮挡。
- 预期结果：输入框、发送按钮及最新消息可见；输入框最大高度按可见视口计算。
- 影响范围：移动端面试对话页。
- 代码位置：`InterviewChatPage.vue:610-613`（`maxInputHeight` 用 `window.innerHeight`）、`:713`（`h-dvh`）、`:665-671`（仅 `resize` 监听）。
- 是否本次引入：输入框伸缩与最大高度逻辑为本次引入，移动端键盘行为属本次新增验收项，未在真机验证。
- 修复建议：后续如允许调整，可在 input 聚焦/`visualViewport.resize` 时读取 `visualViewport.height` 计算上限，并在 iOS 真机回归；当前先按“未验证”记录。

### P3（P3 级，低风险）：`AppSelect` 固定 `z-index: 10050` 高于 `AppToast`（9998）

- 复现条件：任意页面打开下拉菜单，同时右上角出现轻提示（toast）且两者位置重叠。
- 实际结果：菜单位于 toast 之上（改造前菜单为 130，toast 在上）。
- 影响范围：极端布局下的提示可见性；当前 toast 固定在右上，与大多数下拉不重叠。
- 代码位置：`AppSelect.vue:131`、`AppToast.vue:36`。
- 是否本次引入：是（层级常量由 130 提升为 10050 以满足浮层需求）。
- 修复建议：建立统一浮层层级表（如 toast ≥ 下拉 > 弹窗），或把 toast 提升到 10100；非阻断。

### P4（P3 级，已知限制）：滚动锁仅锁 `body`，旧版 iOS Safari 可能仍可滚动背景

- 复现条件：旧版 iOS Safari 打开弹窗后滑动背景。
- 实际结果：桌面 Chrome（含真实滚动条）实测锁定有效；旧 iOS 未验证。
- 影响范围：旧版 iOS 弹窗背景滚动。
- 代码位置：`Front/src/utils/scrollLock.ts:15-35`。
- 是否本次引入：根因修复的必然取舍（不锁 `html` 才能保住 sticky 侧栏）。
- 修复建议：如必须支持旧 iOS，改为 `position: fixed` + 记录 `scrollY` 的锁方案并单独回归 sticky 侧栏；不强求本次处理。

### P5（P3 级，证据/表述不一致，不影响功能）

见第 7 节，逐条列明。

---

## 5. 验证命令与结果

执行目录：`Front/`（审查时独立实跑，非引用开发报告）

| 命令 | 结果 | 说明 |
| --- | --- | --- |
| `npm run lint` | 通过（exit 0，无告警） | `eslint . --ext .ts,.vue --max-warnings 0` |
| `npm run test` | 通过：41 个测试文件，364 个用例全部通过 | 含 `AppSelect.test.ts` 6 例、`InterviewChatPage.test.ts` 12 例、`AppModal.test.ts` 4 例 |
| `npm run build` | 通过：`vue-tsc -b && vite build` 成功（约 6.5s） | 仅 Vite 插件耗时提示 |

独立浏览器审查（自写 CDP 脚本，本地 dev server + 模拟接口，未关闭滚动条）：

- 主脚本：45 项断言，44 PASS / 1 FAIL（FAIL 为审查脚本期望文案写错，DOM 实际选中「知识盲区」正确）；有效 45/45。
- 补测脚本：6 项断言，4 PASS / 2 FAIL（2 项为 mock 返回 8 项而断言写 7 项，实际限高、内部滚动、末项可达均正确）；有效 6/6。
- 输出：`docs/测试文档/UI细节修复/独立审查证据/review-report.json`、`extra-report.json` 及 6 张截图。

---

## 6. 未验证项与限制

| 未验证项 | 原因 | 补验方法 |
| --- | --- | --- |
| 真实后端 / 真实 SSE 流式回答 / 真实评估与额度 | 未启动后端，全部使用 CDP mock；遵守不创建真实记录、不发送真实作答的约束 | 在隔离测试环境用测试账号跑一次完整模拟面试（开场 → 作答 → 流式追问 → 失败重试 → 结束与报告），只读验证线上页面 |
| iOS / Android 真机软键盘与 `visualViewport` | 无真机/模拟器；仅桌面 Chrome 视口模拟 | iOS Safari + Android Chrome 真机测试聚焦/输入/多行/失焦/软键盘弹出 |
| 真实中文输入法（微软拼音等） | 仅用 CDP `imeSetComposition` + 单测模拟组合输入 | 真实输入法组合选字时按 Enter、Esc 取消、Shift+Enter |
| 后台 AI 模型管理抽屉内 `AppSelect`（AiChannelDrawer、AiBindingDrawer、AiCatalogTab 弹窗） | 需要后台角色与较多接口 mock，未在浏览器逐一打开 | 后台账号 + 隔离环境抽查渠道/绑定抽屉内下拉的定位、层级、ESC、滚动 |
| 真实多层弹窗（报告页 → 回放）ESC/焦点/滚动锁 | 仅单测与代码核对 | 在面试报告页叠开回放弹窗，验证 ESC 只关顶层、关闭后滚动锁与焦点恢复 |
| 真实浏览器缩放（Ctrl+/-、捏合） | 以视口尺寸变化模拟 | 真实浏览器 125%/150% 缩放下检查 fixed 菜单位置与点击 |
| 旧版 iOS Safari 滚动锁 | 无设备 | 真机打开帮助弹窗滑动背景验证 |
| 逐像素视觉回归 | 仅目检关键截图与几何指标 | 如需可补视觉对比 |

---

## 7. 与开发交付报告不一致的地方

| # | 开发报告表述 | 独立审查发现 | 影响 |
| --- | --- | --- | --- |
| 1 | UI-04“发送失败：保留或恢复输入内容”，单测用例“发送失败恢复输入内容并重算高度” | 真实 SSE 500 路径下 store 内部消化异常，`textarea` 为空，仅气泡保留 +「点击重试」；单测 mock 的 `submitUserMessage` reject 分支在真实 SSE 失败时不会触发。报告第六节已披露该行为，但验收表仍将 UI-04 失败恢复列为“通过”，任务书字面“保留或恢复输入内容”未完全达成 | 中：需产品确认失败语义；单测名称易误导 |
| 2 | 报告结论“发送失败…catch 仍会在 submitUserMessage 抛出异常时恢复输入” | 代码属实（`InterviewChatPage.vue:243-246`），但需明确该分支在 `stream-answer` 失败时实际不可达；只在 store 之外（如参数校验抛出）才可能触发 | 低：表述不完整 |
| 3 | UI-03“代码块换行/内部滚动” | 聊天 Markdown 渲染器不支持围栏代码块（无 `<pre>`），长代码只是普通段落按 `overflow-wrap:anywhere` 换行；新增 `.markdown-content pre` 规则在聊天页不生效（可能对报告页等其他使用处生效） | 低：长内容不溢出成立，“代码块内部滚动”未真实产出 |
| 4 | 报告 UI-01 短屏行写“账户区 `bottom=838≤720?` 实测在视口内（见报告 JSON 明细）” | 报告中自身 JSON 短屏数据为 `acctTop=606, acctBottom=658`，独立复测 1280×700/600 也稳定在视口内；实际结论正确，但报告表格文字自相矛盾 | 低：文档笔误 |
| 5 | 开发浏览器脚本 `--hide-scrollbars`，并据此声称验证了滚动条补偿 | 隐藏滚动条后 `window.innerWidth - clientWidth = 0`，补偿路径未被覆盖；独立审查保留滚动条补测通过 | 低：结论仍成立，证据路径不完整 |
| 6 | 报告称 `AppSelect.test.ts` 覆盖键盘/弹窗等，交付表称“键盘方向键、Enter、Tab、ESC” | 单测未覆盖 Tab 关闭、捕获阶段滚动重定位、长列表内部滚动；独立浏览器已验证通过，但自动化回归仍有缺口 | 低：建议补单测 |
| 7 | 修改文件清单未列 `AppModal.vue` 的 `inert`、`overscroll-contain`、遮罩 `fixed`、面板 `my-auto` 等改动 | 工作区 `AppModal.vue` 差异包含这些内容；报告第 8 节称 `AppModal.vue` 开工前已有未提交改动，无法确定这些行是否本次引入 | 低：来源无法区分，行为经单测通过 |
| 8 | 报告称历史记录逐条入场已修复 | 成立（独立验证历史消息 `.msg-enter` 数量 0）；另外报告的“查看历史时输入框展开”浏览器检查仅断言 `scrollTop`，未断言高度，独立审查用真实鼠标点击补测高度 112px 且 `scrollTop` 不变 | 低：结论成立，证据可加强 |

---

## 8. 返修与补验清单（不直接修改代码）

**阻断返修项：无。**

**有条件通过的前置确认/补验项：**

1. 产品确认 UI-04 发送失败语义：接受“气泡保留 + 点击重试”即关闭该项；否则安排返修（回填输入框 + 复用 `requestId` 幂等重发）。
2. 在隔离环境补一次真实后端完整链路（模拟面试作答/流式/失败重试/报告）与后台 AI 模型抽屉内下拉抽查。
3. 真机补验移动端软键盘与真实中文输入法（iOS Safari + Android Chrome）。
4. 非阻断改进建议：统一浮层 `z-index` 策略（`AppToast 9998` 与 `AppSelect 10050` 的先后）、补齐 `scrollLock`/`AppSelect` Tab/滚动跟随/长列表自动化单测。

审查完成，以上仅记录证据与结论，未修改任何业务代码，等待主 Agent 综合判断。
