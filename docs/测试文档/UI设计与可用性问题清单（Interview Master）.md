# UI 设计与可用性问题清单（Interview Master）

> 审查范围：`Front/src` 全部 19 个页面、13 个通用/领域组件、3 套布局（App / Auth / Admin）
> 审查方式：**代码级静态审查**（读取模板结构、类名体系、交互绑定、样式定义）
> 未做：浏览器多分辨率实测、真机验证、屏幕阅读器实跑 —— 标注「需实测」的条目建议在改动前补一次验证
> 约束：**不修改现有配色方案**，仅在「语义分配」层面提出建议
> 生成时间：2026-12-03

## 一、结论摘要

| 级别 | 数量 | 含义 |
|---|---|---|
| P0 | 7 | 任务无法完成、数据失真或可访问性阻断，建议本轮修复 |
| P1 | 9 | 显著影响效率与理解，建议下一迭代集中处理 |
| P2 | 7 | 一致性与精致度问题，随迭代顺手收敛 |
| 合计 | 23 | — |

三个根因：

1. **缺 design token 层** —— 颜色、圆角、阴影、间距全部由页面手写 Tailwind 字符串，同一个「卡片」存在 4 种写法。P1/P2 的多数问题源自此处。
2. **组件化只做了一半** —— 状态组件、弹窗、下拉、上传各有 2–3 套实现并存，新页面持续复制旧代码。
3. **以「系统」而非「用户」组织界面** —— 题目 ID、模块 ID、SessionID、「分母与分页无关」等内部信息反复出现在用户界面。

## 二、问题总览

| 编号 | 级别 | 位置 | 问题 | 状态 |
|---|---|---|---|---|
| UI-01 | P0 | 题库练习页 | 错题本入口被 `@click.prevent` 永久阻断 | 待处理 |
| UI-02 | P0 | 首页 · 热力图 | 打卡热力图色阶由日期取模生成，属伪数据可视化 | 待处理 |
| UI-03 | P0 | 面试对话页 | 辅助卡片挤占首屏 + 内外双层滚动 | 待处理 |
| UI-04 | P0 | 全站 | 无障碍基线缺失（焦点 / ARIA / reduced-motion） | 待处理 |
| UI-05 | P0 | 面试配置页、简历优化页 | 简历上传对键盘完全不可用 | 待处理 |
| UI-06 | P0 | 面试记录页、评估弹窗 | 分数等级阈值两套口径 | 待处理 |
| UI-07 | P0 | 对话页、错题本 | 破坏性操作无二次确认 | 待处理 |
| UI-08 | P1 | 主站顶栏 | 中等屏（768–1024px）导航溢出被裁切 | 待处理 |
| UI-09 | P1 | 通用状态组件 | 旧设计语言 + 三种加载态并存 | 待处理 |
| UI-10 | P1 | 错题本 | 卡片信息噪音、误导动效、分页爆炸 | 待处理 |
| UI-11 | P1 | 面试记录页 | 统计文案用内部术语，趋势图读不出数 | 待处理 |
| UI-12 | P1 | 首页 | 三卡指标无标签，主行动在第四屏 | 待处理 |
| UI-13 | P1 | 答题页、错题本 | 反馈离操作点过远 | 待处理 |
| UI-14 | P1 | 简历优化页 | 卡片视觉语言与全站割裂 | 待处理 |
| UI-15 | P1 | 管理后台 | 移动端无导航；`h-screen` 固定视口；宽表无降级 | 待处理 |
| UI-16 | P1 | 答题页 | 标签与胶囊暗示可点但无行为（假交互） | 待处理 |
| UI-17 | P2 | 全站 | 圆角 / 阴影 / 间距缺标度 | 待处理 |
| UI-18 | P2 | 全站 | rose 同时承担品牌色与错误色，语义色多达 9 个 | 待处理 |
| UI-19 | P2 | AppSelect | 选中态用 `zinc-700`，且无键盘导航 | 待处理 |
| UI-20 | P2 | 全站 | 排版细节：10/11px、中文 uppercase、全角空格、内部标识 | 待处理 |
| UI-21 | P2 | 全站 | 动效依赖 `opacity:0` 兜底，hover 位移泛滥 | 待处理 |
| UI-22 | P2 | 全站 | 弹窗三套实现，缺 ESC / 焦点陷阱 / 滚动锁 | 待处理 |
| UI-23 | P2 | 全站 | 死代码、样式全局泄漏、硬编码状态类 | 待处理 |

---

## 三、P0 详细清单

### UI-01 错题本入口被永久阻断

- [ ] 已修复

| 项 | 内容 |
|---|---|
| 位置 | `Front/src/pages/app/PracticeListPage.vue:276-284` |
| 现象 | `<RouterLink to="/app/mistakes" @click.prevent="!practiceStore.mistakeEntry.enabled">`。`.prevent` 无条件阻止默认跳转，绑定表达式 `!enabled` 只是求值，不产生副作用 |
| 影响 | 「错题本（N）」按钮**在任何状态下点击都无效**，且禁用态与可用态表现一致，用户无法判断是故障还是限制 |
| 建议 | 改为 `@click="mistakeEntry.enabled && router.push('/app/mistakes')"`；不可用时用 `cursor-not-allowed` + `title` 说明原因，不要只靠 `aria-disabled` |
| 验收 | 可用态点击进入错题本；不可用态点击无跳转且出现原因提示 |

### UI-02 打卡热力图色阶为伪数据

- [ ] 已修复

| 项 | 内容 |
|---|---|
| 位置 | `Front/src/pages/app/DashboardPage.vue:121-132`（`getCheckedTone`）、`389-396`（图例） |
| 现象 | 色阶由 `day % 13 === 0 \|\| day % 5 === 1`、`day % 7`、`day % 11`、`day % 3` 等日期取模决定，与当日题量/时长无关；图例只画 4 档，实际渲染 5 档（漏了 orange 的 `accent`） |
| 影响 | 图表传达「哪几天学得多」的结论，但该结论是编造的。用户据此判断学习节奏会得到错误反馈 |
| 建议 | 优先让后端下发每日题量或时长做真实分档；拿不到数据就退化为二值打卡（已打卡 / 未打卡），图例与色阶必须一一对应 |
| 验收 | 任一格子的深浅可被数据解释；图例档位数 = 实际色阶数 |

### UI-03 面试对话页信息架构与双层滚动

- [ ] 已修复

| 项 | 内容 |
|---|---|
| 位置 | `Front/src/pages/app/InterviewChatPage.vue:461`（`h-screen`）、`532`（主滚动区）、`828`（footer `max-w-4xl`）；`Front/src/layouts/AppLayout.vue:297`（无条件渲染 `AppFooter`） |
| 现象 | 主滚动区在消息列表之前渲染「阶段进度条」「能力覆盖清单」两张卡；页面根节点 `h-screen` 又与布局底部 `AppFooter` 叠加；消息区 `max-w-3xl` 而外层 `max-w-5xl` |
| 影响 | ① 首屏几乎看不到问题正文，主任务被辅助信息下压；② 出现内层滚动 + 外层滚动条，移动端滚动体验混乱；③ 消息左对齐、右侧固定留白 200px，视觉重心偏移 |
| 建议 | 辅助卡片收进可折叠顶部抽屉或侧栏（默认折叠）；对话容器用 `h-[calc(100dvh-64px)]` 并在对话页不渲染 footer；统一一档内容宽度 |
| 验收 | 首屏可见最近一问；全页只有一层滚动条；1440px 与 375px 下内容均居中 |

### UI-04 无障碍基线缺失

- [ ] 已修复

| 项 | 内容 |
|---|---|
| 位置 | 全站（统计：`focus-visible` 2 处、`aria-*` 1 处、`role` 0 处、`prefers-reduced-motion` 0 处） |
| 现象 | 仅 `AppSelect.vue` 有 focus 样式；答题选项 `<input class="absolute opacity-0">` 无 `focus-within` 处理；流式回答、Toast 无 `aria-live`；折叠区无 `aria-expanded` |
| 影响 | 键盘用户看不到焦点位置，无法完成答题；读屏用户听不到 AI 流式输出与操作结果；动效无法按系统偏好关闭 |
| 建议 | ① 全局 `:focus-visible { outline: 2px solid; outline-offset: 2px }`；② 选项 label 加 `focus-within:ring-2`；③ 消息容器 `aria-live="polite"`、Toast `role="status"`；④ 折叠按钮补 `aria-expanded`；⑤ 加 `@media (prefers-reduced-motion: reduce)` 关闭动画 |
| 验收 | 仅用 Tab + Enter 可完成一次答题与提交；`prefers-reduced-motion` 开启后无位移动画 |

### UI-05 简历上传对键盘不可用

- [ ] 已修复

| 项 | 内容 |
|---|---|
| 位置 | `Front/src/pages/app/InterviewSetupPage.vue:387-411`；`Front/src/pages/app/ResumeOptimizerPage.vue:667-703` |
| 现象 | 透明 `<input type="file" class="absolute inset-0 opacity-0">` 盖在 `<button>` 之上；button 本身没有 click 逻辑，只承担视觉 |
| 影响 | 鼠标可用，**Tab 聚焦到按钮后按 Enter 完全无反应**，键盘用户无法上传简历（综合面试的必填项） |
| 建议 | 用 `<label for="resume-file">` 包裹视觉区，或 button 内 `fileInput.click()`；抽成一个共享 `FileDropZone` 组件供两页复用 |
| 验收 | Tab 到上传区后 Enter 能唤起文件选择框；聚焦时有可见焦点环 |

### UI-06 分数等级两套口径

- [ ] 已修复

| 项 | 内容 |
|---|---|
| 位置 | `Front/src/pages/app/InterviewReportPage.vue:114-137`（85/70/60）vs `196-208`（90/75/60）；`Front/src/features/interview/InterviewResultModal.vue:75-87`（90/75/60） |
| 现象 | 同一分数在列表卡片与评估弹窗被判为不同等级，颜色也不同（列表 ≥85 绿、弹窗 ≥90 才绿） |
| 影响 | 用户对比同一场面试的两个视图会看到矛盾结论，直接损伤报告可信度 |
| 建议 | 抽 `Front/src/utils/score.ts`：`getScoreLevel / getScoreLabel / getScoreColor` 单一来源，全部视图引用 |
| 验收 | 任意分数在列表、弹窗、PDF 中等级与颜色一致 |

### UI-07 破坏性操作无二次确认

- [ ] 已修复

| 项 | 内容 |
|---|---|
| 位置 | `Front/src/pages/app/InterviewChatPage.vue:283`（结束面试）、`Front/src/pages/app/MistakeBookPage.vue:112`（移除错题）；`ConfirmModal.vue` 全项目仅 `AdminCategoriesPage.vue:797` 使用 1 次 |
| 现象 | 点击即执行，无确认、无撤销 |
| 影响 | 「结束面试」不可恢复，移动端「结束面试」按钮还紧贴输入框（`InterviewChatPage.vue:915`），误触成本高 |
| 建议 | 统一接 `ConfirmModal`；删除类按钮改为 red 语义色 + 图标，与主操作拉开权重；对话页「结束」移到 header 次级位置 |
| 验收 | 结束面试 / 移除错题均需二次确认；确认框可 ESC 取消 |

---

## 四、P1 详细清单

### UI-08 中等屏导航溢出

- [ ] 已修复

| 项 | 内容 |
|---|---|
| 位置 | `Front/src/layouts/AppLayout.vue:126-188` |
| 现象 | `md`（768px）起一次性展示 6 项主导航 + 管理后台 + 联系开发者，按 `px-4 + text-sm` 估算总宽约 950px，而可用宽度仅约 720px；父级 `overflow-x-hidden` 会直接裁掉超出部分 |
| 影响 | 768–1024px（iPad 竖屏、小笔记本）出现挤压或裁切，导航项点不到 |
| 建议 | `md` 只保留 4 项高频导航，其余进「更多」下拉；或延到 `lg` 才展开，中间态用图标 + tooltip |
| 验收 | 768 / 834 / 1024px 三档下导航完整可点，无横向裁切 |

### UI-09 通用状态组件是旧设计语言

- [ ] 已修复

| 项 | 内容 |
|---|---|
| 位置 | `components/common/AppLoading.vue`、`AppEmptyState.vue`、`AppErrorState.vue`；手写替代：`MistakeBookPage.vue:380-385`、`InterviewReportPage.vue:473-475`、`ResumeOptimizerPage.vue:866-883` |
| 现象 | 三个组件仍是 `rounded-lg + slate-200 + text-slate-500 + red-600 按钮`，与全站 `rounded-2xl/3xl + 白透明卡 + rose` 完全不同；且只有 3 个页面在用，其余页面各写一条「正在加载…」 |
| 影响 | 同一产品内并存 3 种加载观感；错误态的「重试」按钮样式与全站按钮不一致 |
| 建议 | 按现有配色重写三件套（含骨架屏变体与 `size` 变体），全站收口；加载态统一走骨架屏，禁止再写文字条 |
| 验收 | 全站加载/空/错三态外观一致；grep 不到手写「正在加载」文案 |

### UI-10 错题本卡片信息噪音与误导动效

- [ ] 已修复

| 项 | 内容 |
|---|---|
| 位置 | `Front/src/pages/app/MistakeBookPage.vue:412-448`（卡片内容）、`578-586`（hover）、`476-488`（分页） |
| 现象 | ① 每题展示「题目ID」「模块ID」「支持查看解析、正确答案与最近错答记录」；② hover 时整卡 `translateX(8px)`，但卡片本身不可点，只有内部 3 个按钮可点；③ 「移除」是同权重里最弱的灰按钮；④ `pageSize = 4` 且页码 `v-for="n in totalPages"` 全量渲染 |
| 影响 | ① 内部实现细节占两行，把题干挤成配角；② 动效指向错误对象，产生「整卡可点」的错误预期，桌面端还会带动列表抖动；③ 破坏性操作权重最低，最容易被顺手点到；④ 40 道错题 = 10 个页码按钮 |
| 建议 | 删掉两个 ID 与那句说明；hover 位移改到「错题跟练」按钮或去掉；「移除」改图标按钮 + 确认；页码做省略号折叠（首页/末页/当前 ±1） |
| 验收 | 卡片只保留题型、模块、题干、时间、难度；页码数量 ≤ 7 |

### UI-11 面试记录页内部术语与不可读图表

- [ ] 已修复

| 项 | 内容 |
|---|---|
| 位置 | `Front/src/pages/app/InterviewReportPage.vue:322-335`（统计副标题）、`357-447`（趋势图 SVG） |
| 现象 | 副标题写「分母为 {{ scoredCount }} 场，与分页无关」「{{ modeScopeLabel }}口径」；趋势图无数据点数值、无 hover 提示、Y 轴无单位、X 轴 15 个标签在高密度时互相挤压 |
| 影响 | 用户读不懂「分母」是什么意思；图表只能看出「涨了还是跌了」，读不出具体分数，等于装饰 |
| 建议 | 文案改为「基于 12 场已评估面试」；数据点加 `<title>` + 自定义 hover 浮层（「3/14 · 78 分」）；X 轴标签按宽度抽稀（每 2–3 个取 1） |
| 验收 | 不点进详情也能读到最近 3 场的具体分数 |

### UI-12 首页指标无标签，主行动在第四屏

- [ ] 已修复

| 项 | 内容 |
|---|---|
| 位置 | `Front/src/pages/app/DashboardPage.vue:239-325`（三卡）、`469-510`（实战模拟卡） |
| 现象 | 第一张卡主数字是「已刷题目」，下方 `{{ correctRate }}%` 只配一个绿色上箭头，没有文字说明该百分比是什么；三张统计卡同权重并列，「创建新面试」被推到最后 |
| 影响 | 用户不知道 82% 指正确率还是完成率；首页看完了仍不清楚下一步做什么 |
| 建议 | 百分比补「正确率」标签（或改成 `正确率 82%`）；把主 CTA 提到首屏右列（与三卡同排）或直接嵌进「AI 模拟面试」卡 |
| 验收 | 首屏（1440×900 不滚动）可见主 CTA |

### UI-13 反馈离操作点过远

- [ ] 已修复

| 项 | 内容 |
|---|---|
| 位置 | `Front/src/pages/app/PracticeDetailPage.vue:661`（对错提示在底部按钮下方）；`Front/src/pages/app/MistakeBookPage.vue:458-460`（操作反馈在列表末尾） |
| 现象 | 用户点击「提交答案」后，视线在选项区，但结果文字出现在页面最底部 `text-sm`；错题本移除后反馈跑到列表尾部 |
| 影响 | 关键反馈在视线之外，用户容易以为没生效而重复点击；`min-h-[20px]` 在小屏折行时还会跳动 |
| 建议 | 对错结果内联到选项区上方（或答案卡片顶部），用短暂 banner + 图标；错题本改 Toast 或行内状态，不要独立文字行 |
| 验收 | 提交后无需滚动即可看到结果 |

### UI-14 简历优化页视觉语言割裂

- [ ] 已修复

| 项 | 内容 |
|---|---|
| 位置 | `Front/src/pages/app/ResumeOptimizerPage.vue:590`（根节点 `div` + `space-y-8`）、`606/1030/1217`（`bg-white + border-gray-100 + shadow-lg shadow-gray-100/50`）、`1257-1274`（原生 `<select>`） |
| 现象 | 卡片为实心白 + 灰边 + 灰调阴影，全站其它页面为 `bg-white/80 + border-white + 0 8px 30px rgb(0,0,0,0.04) + backdrop-blur`；对比选择器是浏览器原生下拉，而错题本/配置页用自研 AppSelect |
| 影响 | 从其它页进入会产生「换了个产品」的错觉；原生 select 在移动端与自研下拉外观完全不同 |
| 建议 | 卡片 token 对齐全站；原生 `select` 换 `AppSelect`；根节点统一为 `<main>` |
| 验收 | 与首页/错题本并排对比，卡片圆角、边框、阴影一致 |

### UI-15 管理后台移动端与视口处理

- [ ] 已修复

| 项 | 内容 |
|---|---|
| 位置 | `components/layout/AdminSidebar.vue:57`（`hidden md:flex`）、`layouts/AdminLayout.vue:80`（`h-screen overflow-hidden`）、`pages/admin/AdminUsersPage.vue:238`、`AdminQuestionsPage.vue:338`（仅 `overflow-x-auto`） |
| 现象 | 后台侧边栏在 <768px 完全隐藏，且 header 没有汉堡按钮；整页用 `h-screen`；宽表在手机上只能横向拖 |
| 影响 | 手机端进入后台后**没有任何模块导航**，只能靠浏览器返回或手改 URL；iOS Safari 地址栏会遮挡底部内容 |
| 建议 | 补后台移动顶栏 + 抽屉导航（可复用 AppLayout 的 Teleport 抽屉模式）；`h-screen → h-dvh`；宽表在 `sm` 以下改卡片行 |
| 验收 | 375px 下可切换全部后台模块；无横向滚动条 |

### UI-16 假交互（暗示可点但无行为）

- [ ] 已修复

| 项 | 内容 |
|---|---|
| 位置 | `Front/src/pages/app/PracticeDetailPage.vue:624-630`（知识点标签 `cursor-pointer` + `hover:bg-orange-50`，但无点击处理） |
| 现象 | 标签带指针手型与 hover 变色，点击无任何反馈 |
| 影响 | 用户会反复尝试点击，形成「功能坏了」的判断 |
| 建议 | 二选一：要么去掉 `cursor-pointer` / hover 变色，改为纯展示；要么接「按该标签筛题」的真实行为 |
| 验收 | 所有带手型的元素都有对应行为 |

---

## 五、P2 详细清单

### UI-17 圆角 / 阴影 / 间距缺标度

- [ ] 已处理

| 项 | 内容 |
|---|---|
| 位置 | 全站 |
| 现象 | 圆角并存 `rounded-lg / xl / 2xl / 3xl`；阴影至少 5 种写法（`0 4px 20px -2px`、`0 8px 30px`、`0 4px 20px`、`shadow-lg`、`shadow-2xl`）；间距 `mb-6 / mb-8 / mb-10` 与 `space-y-6 / 8` 混用 |
| 影响 | 视觉节奏不稳，页面之间「手感」不一致；改一处样式需全局搜索 |
| 建议 | 定义三档 elevation（card / raised / overlay）与 4px 基数间距（推荐 4/8/12/16/24/32/48），写入 `tailwind.config.ts` extend 后用语义类名引用 |
| 验收 | 全站卡片只需 1 个类名即可获得统一外观 |

### UI-18 强调色语义过载

- [ ] 已处理

| 项 | 内容 |
|---|---|
| 位置 | 全站 |
| 现象 | rose 既是品牌主色（导航、主按钮、选中态），也是「错误 / 不及格」色（`text-rose-500` 报错、分数 <60）；分类色另占 orange / emerald / violet / cyan / sky / teal / indigo / amber |
| 影响 | 红色警示被品牌色稀释——用户对「哪里出错了」的敏感度下降；9 个色相在灰度或色弱环境下几乎不可区分 |
| 建议 | **不改配色**，只固定语义：错误固定 `red-500/600`，品牌固定 rose，分类色收敛到 3 个以内；状态色不要再承担分类职责 |
| 验收 | 全站「错误」只用 red，「品牌/主操作」只用 rose，二者无交叉 |

### UI-19 AppSelect 选中态与键盘

- [ ] 已处理

| 项 | 内容 |
|---|---|
| 位置 | `Front/src/components/common/AppSelect.vue:116`、`74-78` |
| 现象 | 选中项用 `bg-zinc-700 text-white`（全站唯一的近黑色块）；仅处理 Escape，无 ↑↓ / Enter / Home / End，无 `role="listbox"` / `aria-expanded` / `aria-activedescendant`；选项 `text-base` 而触发器 `text-sm` |
| 影响 | 下拉与全站色系脱节；键盘无法选择；字号跳变 |
| 建议 | 选中态改 `bg-rose-50 text-rose-600`；补方向键与 Enter；加 listbox 语义；选项字号与触发器一致 |
| 验收 | 纯键盘可完成一次选择；选中态与其它筛选器视觉一致 |

### UI-20 排版细节

- [ ] 已处理

| 项 | 内容 |
|---|---|
| 位置 | 全站（`text-[10px]/[11px]` 共 30 处，集中在对话页 13、简历优化 9、面试记录 7） |
| 现象 | ① 10–11px 小字承载关键信息（覆盖率、证据片段、面试方式说明）；② `uppercase tracking-wider` 用在中文标签「相关知识点标签」；③ 登录按钮写「登 录」用全角空格凑字距；④ `SessionID` 直接暴露在对话页标题与配置页说明中；⑤ 用 `×` 字符当关闭按钮 |
| 影响 | 小字在 1x 屏与移动端不可读；中文 uppercase 无效但会撑开间距；内部标识与特殊排版降低专业感 |
| 建议 | 设最小 12px 与三档字号（12/14/16）；中文标签去掉 uppercase；按钮文案统一不加空格；SessionID 移入「更多信息」或直接不显示；关闭按钮换成标准 × 图标并补 `aria-label` |
| 验收 | 全站无 <12px 文本；grep 不到 `SessionID` 出现在用户可见标题中 |

### UI-21 动效策略

- [ ] 已处理

| 项 | 内容 |
|---|---|
| 位置 | 全站（每个页面重复定义 `fade-in-up` + `opacity: 0` + `forwards`） |
| 现象 | 元素默认 `opacity: 0`，完全依赖动画 `forwards` 恢复可见；hover 位移散落在卡片（`translateY(-4px)`、`translateX(8px)`）、按钮（`-translate-y-0.5`）、返回键（`-translate-x-1`）、图标（`scale(1.1)`）；无 `prefers-reduced-motion` |
| 影响 | 动画一旦被浏览器策略、性能或未来的 reduced-motion 规则关闭，页面局部变空白；「到处在动」削弱重点，也让页面显得廉价 |
| 建议 | 入场只做一次（首屏容器整体淡入），元素本身不设 `opacity:0`；交互位移只保留 1 处（主 CTA）；补齐 reduced-motion 分支 |
| 验收 | 禁用动画后页面内容完整；同一屏内最多 1 处 hover 位移 |

### UI-22 弹窗三套实现

- [ ] 已处理

| 项 | 内容 |
|---|---|
| 位置 | `components/common/AppPopup.vue`、`ConfirmModal.vue`、以及 `InterviewReportPage.vue:559-761`、`MistakeBookPage.vue:504-561`、`InterviewResultModal.vue` 各自手写 Teleport 覆盖层 |
| 现象 | 五处覆盖层，遮罩透明度（`black/30`、`gray-900/50`）、圆角、入场动画各不相同；全部没有 ESC 关闭、焦点陷阱、`aria-modal`、body 滚动锁 |
| 影响 | 同一动作在不同页面的观感不一致；键盘用户在弹窗内 Tab 会跑到背景内容上 |
| 建议 | 抽一个 `AppModal` 基础组件（遮罩 + 尺寸 + 关闭 + ESC + focus trap + 滚动锁），上述五处改为组合使用 |
| 验收 | ESC 可关闭所有弹窗；打开时背景不可滚动、Tab 不逃逸 |

### UI-23 死代码与样式泄漏

- [ ] 已处理

| 项 | 内容 |
|---|---|
| 位置 | `components/layout/AppSidebar.vue`、`MobileHeader.vue`（全项目无引用）；`layouts/AuthLayout.vue:25-52`（`<style>` 未加 scoped）；`pages/app/InterviewSetupPage.vue:460`（`class="style-card selected ..."` 硬编码 `selected`） |
| 现象 | 两个组件为早期版本残留；AuthLayout 的 `.fade-in-up/.delay-*` 以非 scoped 方式全局注入，与各页面 scoped 同名类重复定义；算法模式卡的 `selected` 类写死在模板里，导致 `.style-card:hover:not(.selected)` 对它永久失效 |
| 影响 | 死代码增加维护与误改成本；全局类与页面同名类互相覆盖，改样式时难以判断生效来源；算法卡缺 hover 反馈，与综合卡行为不一致 |
| 建议 | 删除未引用组件；AuthLayout 样式改 scoped（或迁移到 `styles/index.css` 统一定义一次）；去掉硬编码 `selected`，仅由状态绑定控制 |
| 验收 | 全站 `fade-in-up` 只有一处定义；两种面试模式卡 hover 表现一致 |

---

## 六、建议推进顺序

| 阶段 | 内容 | 理由 |
|---|---|---|
| 第 1 批（1–2 天） | UI-01、UI-02、UI-06、UI-07 | 都是小改动但直接损伤信任（点不动、假数据、口径矛盾、误删），先止损 |
| 第 2 批（3–5 天） | UI-04、UI-05、UI-17 | 无障碍基线 + token 层，一次投入长期收益，也是后续组件重写的前提 |
| 第 3 批（3–5 天） | UI-09、UI-22、UI-19、UI-23 | 组件收口，减少后续重复劳动 |
| 第 4 批（按迭代） | UI-03、UI-08、UI-11、UI-12、UI-13、UI-14、UI-15、UI-16 | 涉及信息架构与页面重构，需要产品一起定方案 |
| 随迭代顺手 | UI-10、UI-18、UI-20、UI-21 | 不做专项，改到哪页顺手收敛到规范 |

## 七、回归检查清单（后续迭代复用）

- [ ] 纯键盘可完成：登录 → 选题库 → 答题提交 → 查看解析 → 开始面试 → 上传简历 → 发送回答 → 结束面试
- [ ] 焦点环在浅色卡片与 rose 背景上均可见
- [ ] 375 / 768 / 1024 / 1440px 四档无横向滚动、无内容裁切
- [ ] 页面只有一层滚动条（对话页、后台表格页重点看）
- [ ] 所有破坏性操作有二次确认，确认框可 ESC 取消
- [ ] 所有带手型的元素都可点击且有结果反馈
- [ ] 开启系统「减弱动态效果」后无位移/缩放动画
- [ ] 同一分数在列表、弹窗、导出中等级与颜色一致
- [ ] 图表每一档颜色都能被数据或图例解释
- [ ] 用户界面中不出现题目 ID / 模块 ID / SessionID / 「分母」「口径」等内部术语

---

附：本清单为静态代码审查结论。UI-03、UI-08、UI-15 涉及断点与视口行为，建议在修复前用真机（iPhone Safari + iPad 竖屏）复现一次，确认阈值后再动布局。
