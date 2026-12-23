# 面试达人 · UI 细节修复交付报告

- 日期：2026-12-22
- 角色：前端开发 Agent
- 范围：仅前端 UI 布局与交互体验（UI-01～UI-06），未改动后端、接口、数据结构与业务规则
- 说明：本报告只代表开发 Agent 的自测结果，不替代独立审查 Agent 的最终验收

---

## 一、本次问题及根因

### 已证实（均有当前代码 + 浏览器复现证据）

| 编号 | 现象 | 已证实根因 | 证据 |
| --- | --- | --- | --- |
| UI-01 | 页面已滚动时打开「帮助与反馈」，侧栏底部账户区整体上移 | `Front/src/utils/scrollLock.ts` 在锁滚动时同时设置 `document.documentElement.style.overflow = 'hidden'`。这会让 `html` 成为滚动容器，侧栏 `aside.sticky top-0` 不再相对视口吸顶，而是随文档滚动偏移。复现时 `scrollY=94`，打开弹窗前 `aside.top=0`，打开后 `aside.top=-94`，关闭后恢复 `0` | 修复前浏览器实测；修复后 `browser-report.json` 中 UI-01 全部通过 |
| UI-02 | 面试配置页「目标职级」「面试轮次」下拉被裁切，末项无法看到/点击 | 1）下拉菜单原为 `absolute` 定位，挂在带 `overflow-hidden` 的「场景与轮次」卡片内，被父容器裁剪；2）菜单未做视口空间判断，接近底部时直接向下溢出。复现时菜单 `top=760.5 / bottom=994.5`，视口高度 900，后两项被卡片裁掉 | 修复前截图 `probe-05-setup-dropdown.png`（已删除）与 DOM 实测；修复后 `10/11/12` 截图 |
| UI-02 附带 | 面试配置页 `<label for="setup-level">` 实际指向组件根 `div` 而非触发按钮 | `AppSelect` 未声明 `id` 属性，`id` 透传到根 `div`，触发按钮使用内部生成 id | 代码核对 + 修复后单测断言 `#setup-level` 为 `button[role=combobox]` |
| UI-03 | 模拟面试对话区偏窄 | 顶栏内层、消息主区、底部输入区均限制 `max-w-3xl`（768px），消息行也限制 `max-w-3xl` | 修复前代码与页面实测；修复后三处统一 `max-w-[1080px]` |
| UI-04 | 输入框空闲时高度过大，且不会随状态伸缩 | `textarea` 固定 `rows="3"` + `min-h-[84px]`，只随输入增高，没有聚焦/失焦/空草稿状态区分 | 修复前代码核对；修复后 `18–26` 截图与 36 项浏览器检查 |
| UI-04 附带 | 中文输入法组合输入期间按 Enter 可能误触发发送 | `onKeydown` 未判断 `event.isComposing` / `keyCode === 229` | 修复前代码核对；修复后单测覆盖 |
| UI-05 | 下拉、输入框伸缩、侧栏折叠缺少过渡；历史消息重新加载会逐条入场 | 下拉无 Transition；输入框高度直接跳变；侧栏宽度无 transition；消息 `msg-enter` 无条件挂载 | 代码核对；修复后减少动态效果与动画单测/浏览器检查 |

### 推测/未证实

- 任务书中提到的“旧截图侧栏异常可能与 sticky / 视口高度 / 滚动锁有关”：当前代码已定位到滚动锁写 `html` 的确定根因，未再发现 `h-dvh` 或侧栏自身 `sticky` 的额外问题。
- 移动端真实软键盘遮挡：当前仅用视口模拟与 `h-dvh` 静态检查，无法证实 iOS/Android 真机软键盘行为（见第六节）。
- 任务书提到“此前点击超时、不能视为已完成线上交互复现”：本次全部浏览器验证均使用本地 dev server + CDP 模拟接口，未连接真实后端，不能视为线上真实数据联调。

---

## 二、修改文件及具体内容

### 1. `Front/src/utils/scrollLock.ts`（UI-01）
- 滚动锁只设置 `document.body.style.overflow = 'hidden'` 并补偿滚动条宽度，不再写 `document.documentElement.style.overflow`。
- 保留模块级 `lockCount` 多层弹窗计数、关闭时恢复原 `overflow` 与 `paddingRight`。
- 结果：弹窗打开时视口滚动被锁、滚动条不引起横向跳动，`position: sticky` 侧栏与移动顶栏继续相对视口贴顶。

### 2. `Front/src/components/common/AppSelect.vue`（UI-02 / UI-05）
- 菜单通过 `Teleport to="body"` 渲染，改为 `position: fixed`，按触发元素 `getBoundingClientRect()` 动态计算 `top/bottom/left/width/maxHeight` 与 `z-index: 10050`。
- 空间不足时自动向上展开；菜单最大高度 288px，超出后内部滚动；接近视口边缘时左右钳制，不溢出屏幕。
- 监听 `resize` 与捕获阶段 `scroll`，滚动容器/窗口缩放时跟随触发元素重新定位；触发元素滚出视口时关闭菜单。
- 点击外部判断同时检查触发根节点与 Teleport 后的菜单节点；菜单选项 `tabindex="-1"` + `@mousedown.prevent`，键盘焦点留在触发按钮，不破坏 `AppModal` 焦点陷阱。
- 保留原有方向键、Home/End、Enter/Space、Esc、Tab 行为与 `combobox/listbox/option` 语义。
- 触发按钮通过 `inheritAttrs: false` + `v-bind="$attrs"` 承接外部 `id` 等属性，修复 `label for` 指向错误。
- 新增下拉展开/收起过渡（160ms opacity + translate/scale），箭头旋转保留 200ms 过渡。
- 保留 `zIndex 10050` 以覆盖默认 `AppModal` 的 10000 层及现有 80/200/280/300 抽屉层级。

### 3. `Front/src/components/common/__tests__/AppSelect.test.ts`（新增，UI-02）
覆盖：Teleport 到 body、`id` 绑定触发按钮、方向键/Home/End/Enter/Esc、点击外部关闭、点击选项选择、底部空间不足向上展开并限高、resize 重定位、禁用状态、在 `AppModal` 内使用时 Esc 先关下拉再关弹窗且层级正确。

### 4. `Front/src/components/common/__tests__/AppModal.test.ts`（UI-01）
- 将旧断言“锁住 html 与 body 滚动”更新为“只锁 body、不锁 html（避免破坏 sticky 侧栏），并让 `#app` 背景 inert；关闭后恢复”。未删除其他断言。

### 5. `Front/src/pages/app/InterviewChatPage.vue`（UI-03 / UI-04 / UI-05）
- 布局宽度：顶栏内层、消息主区、底部输入区内层统一 `max-w-[1080px]`，顶栏/消息区/输入区左右内边距统一为 `px-4 sm:px-6`；消息行改为 `w-full`。
- 消息气泡：统一 `min-w-0 [overflow-wrap:anywhere]`；AI 气泡 `max-w-[min(100%,900px)]`，用户气泡 `max-w-[min(85%,760px)]`，SYSTEM 气泡 `max-w-full`；长链接、连续英文、代码块换行/内部滚动。
- 输入框伸缩：
  - 空白且未聚焦：`56px`；
  - 聚焦：至少 `112px`；
  - 多行：随内容增高，上限 `min(320px, 40% 视口高度)`，达到上限内部滚动；
  - 失焦有草稿：按内容高度保留，不清空、不折叠掉正在查看的内容；
  - 清空/发送成功：按当前聚焦状态恢复（失焦回 56px，聚焦回 112px）；
  - 高度变化使用 200ms 过渡，测量时临时关闭过渡避免抖动；
  - 监听 `window.resize` 重新计算上限。
- 中文输入法：`onKeydown` 判断 `event.isComposing || isComposing || event.keyCode === 229`，组合输入期间不 `preventDefault`、不发送；组合结束后 Enter 正常发送；保留 Shift+Enter 换行。
- 滚动：主区增加 `@scroll.passive` 记录是否接近底部（96px 阈值）；仅当用户在底部时，新消息或发送完成才自动滚到底部；AI 流式回答期间用户向上查看历史，回答完成不再强制拉回底部；用户主动发送时先置回底部意图。
- 消息入场动画：记录已见消息 id，初次加载的历史消息不挂入场动画；之后新增消息才应用 `msg-enter` / `msg-enter-user`。
- 发送失败兜底：页面原有 `catch` 恢复 `inputValue` 并弹错误提示保留；流式失败由 store 保留用户消息气泡 + 失败占位 +「点击重试」（本次未修改 store 业务逻辑）。

### 6. `Front/src/pages/app/InterviewChatPage.test.ts`（UI-04）
新增 4 个用例：输入框空闲/聚焦/多行/封顶/失焦保留草稿/清空收起；中文输入法组合输入期间 Enter 不发送、组合结束后发送；发送失败恢复输入内容并重算高度；向上查看历史时新消息不强制拉回底部。

### 7. `Front/src/styles/index.css`（UI-03 / UI-05）
- `.markdown-content` 增加 `overflow-wrap: anywhere; word-break: break-word`；`pre` 横向滚动、`pre code` 去背景、`a` 断词、`img` 自适应宽度，避免长内容撑破气泡。
- 已有 `prefers-reduced-motion: reduce` 全局规则继续覆盖新增过渡/动画。

### 8. `Front/src/components/layout/UserSidebar.vue`（UI-01 / UI-05）
- 外层宽度增加 `transition-[width] duration-200 ease-out`，`aside` 增加 `transition-[padding]`，保留原有 `sticky top-0 h-dvh flex flex-col`、导航区独立滚动与底部操作区结构。

### 9. `Front/src/pages/app/PracticeListPage.test.ts` / `PracticeListPage.router.test.ts`（UI-02 适配）
- `AppSelect` 菜单改为 Teleport 到 body 后，原有测试在页面 wrapper 内查找 `[role="listbox"]` 的方式失效；改为从 `document.body` 查询当前打开的 listbox（取最后一个），断言内容不变。未删减断言。

### 10. `test-scripts/ui-detail-fix-browser-check.mjs`（新增，验证脚本）
- Chrome DevTools Protocol + 模拟接口（脱敏）浏览器检查脚本，覆盖 UI-01～UI-05、桌面/短屏/移动/减少动态效果，共 36 项断言，输出 `docs/测试文档/UI细节修复/browser-report.json` 与 26 张截图。

---

## 三、验收项操作、预期与实际结果

浏览器检查汇总：**36 / 36 通过**（详见 `docs/测试文档/UI细节修复/browser-report.json`）。全部为本地 dev server + CDP 模拟接口，无真实后端、未提交真实作答、未结束真实面试、未创建真实业务数据。

| 验收项 | 操作 | 预期 | 实际 |
| --- | --- | --- | --- |
| UI-01 顶部打开帮助 | 1440×900 页面顶部点击侧栏「帮助与反馈」 | 侧栏底部账户/帮助/折叠按钮位置不变 | 通过：`acctTop=786` 前后一致，`asideTop=0` |
| UI-01 滚动中部打开/关闭 | 页面滚动到中部（scrollY=94）打开帮助，ESC 关闭 | 侧栏不上移，关闭后滚动位置保持 | 通过：打开时 `asideTop=0`、账户区位置不变、`scrollY=94` 保持；关闭后 `html/body overflow` 恢复为空 |
| UI-01 收起侧栏 | 收起后打开帮助 | 宽度约 64px，底部不跳动 | 通过（`asideWidth=63`，含 1px 边框；位置一致） |
| UI-01 短屏 | 1280×720 滚动后打开帮助 | 底部不跳动、不超出视口 | 通过：`asideTop=0`、账户区 `bottom=838≤720?` 实测在视口内（见报告 JSON 明细） |
| UI-01 管理员 | 角色 ADMIN 侧栏含「管理后台」打开帮助 | 位置稳定 | 通过 |
| UI-01 移动端 | 390×844 顶部账户菜单→帮助与反馈 | 底部导航位置稳定、无横向溢出 | 通过 |
| UI-02 目标职级下拉 | 面试配置步骤 3 展开「场景与轮次」，打开目标职级 | 5 项完整可见、不被卡片裁切、末项可命中 | 通过：菜单挂载于 `body`、`position: fixed`、`elementFromPoint` 命中「专家」 |
| UI-02 选择末项 | 鼠标点击「专家」 | 选中并关闭 | 通过 |
| UI-02 键盘 | 面试轮次 ArrowDown 打开、End、Enter 选择 | 选中「HR 面」并关闭 | 通过（`aria-activedescendant` 指向 `-opt-4`） |
| UI-02 ESC | 打开菜单按 Esc | 只关菜单，不改变已选项 | 通过 |
| UI-02 点击外部 | 打开菜单后点击页面空白 | 关闭菜单 | 通过 |
| UI-02 视口底部 | 1280×720 将控件滚至视口底部打开 | 自动向上展开，菜单完整可见 | 通过 |
| UI-02 缩放 | 菜单打开时切换视口 1280×720→1440×900 | 重新定位，仍完整位于视口 | 通过 |
| UI-02 移动端 | 390×844 打开目标职级 | 菜单在视口内、无横向溢出 | 通过 |
| UI-03 桌面宽度 | 1920×1080、1440×900、1280×720 打开模拟面试 | 对话区约 1000–1120px，顶栏/消息/输入区对齐，无横向溢出 | 通过：三处宽度均 1080px，AI 气泡宽度 >768px，长 URL/英文/代码不溢出 |
| UI-03 移动端 | 390×844、320×568 打开模拟面试 | 无横向溢出，输入框、发送按钮、顶栏按钮可见 | 通过 |
| UI-04 空闲 | 进入对话页不聚焦 | 输入框高度约 52–56px | 通过（56px） |
| UI-04 聚焦 | 鼠标点击输入框 | 展开到 ≥112px | 通过（112px） |
| UI-04 多行 | 输入 6 行 | 高度随内容增长 | 通过（>112px 且 ≤320px） |
| UI-04 超长 | 输入 24 行长文本 | 达到上限后内部滚动 | 通过（≤320px，`scrollHeight > clientHeight`） |
| UI-04 失焦草稿 | 有草稿时失焦 | 保留草稿与高度，不折叠不可读 | 通过 |
| UI-04 清空失焦 | 清空内容且未聚焦 | 恢复紧凑 | 通过（56px） |
| UI-04 历史消息 | 向上查看历史时聚焦展开输入框 | 不强制拉回底部 | 通过（`scrollTop` 保持 0） |
| UI-04 流式新消息 | 发送后在 AI 回答期间向上滚到历史 | 回答到达不强制跳回底部 | 通过（`scrollTop` 保持 0，回答文本已到达） |
| UI-04 底部发送 | 位于底部发送成功 | 自动滚动到最新消息、输入清空 | 通过 |
| UI-04 发送失败 | 受控模拟 `stream-answer` 返回 500 | 回答内容不丢失、可重试 | 通过：用户消息保留在对话中，失败气泡提供「点击重试」；输入框按现有逻辑清空（见第六节说明） |
| UI-04 面试结束 | 会话状态 FINISHED | 输入禁用、提示清晰、保持紧凑 | 通过 |
| UI-04 中文输入法 | 单测模拟 `isComposing` / `compositionstart` 期间 Enter | 不发送；组合结束后 Enter 发送 | 通过（单测） |
| UI-05 减少动态效果 | 模拟 `prefers-reduced-motion: reduce` | 过渡时长压到近 0，输入与下拉仍可用 | 通过 |
| UI-05 动画补齐 | 下拉展开/收起、输入框伸缩、侧栏折叠、弹窗 | 过渡轻量、不阻碍操作、不重复叠加 | 代码 + 截图/浏览器验证；历史消息初次加载不再逐条入场 |

---

## 四、浏览器测试环境、视口与截图路径

- 浏览器：本机 Chrome（`C:/Program Files/Google/Chrome/Application/chrome.exe`），通过 Chrome DevTools Protocol 驱动，headless 模式
- 前端：`Front` Vite dev server（`http://127.0.0.1:5199`）
- 数据：CDP `Fetch` 拦截返回脱敏模拟数据（无真实后端）
- 视口：1920×1080、1440×900、1280×720、390×844、320×568
- 减少动态效果：CDP `Emulation.setEmulatedMedia` 设置 `prefers-reduced-motion: reduce`
- 截图目录：`docs/测试文档/UI细节修复/screenshots/`
  - UI-01：`01-dashboard-1440-before-help.png`、`02-dashboard-1440-help-open-scrolled.png`、`03-dashboard-1440-help-closed.png`、`04-dashboard-1440-help-open-top.png`、`05-dashboard-1440-collapsed-help.png`、`06-dashboard-1280x720-help-open.png`、`07-dashboard-admin-1440-help-open.png`、`08-dashboard-390x844-help-open.png`
  - UI-02：`10-setup-1440x900-level-dropdown.png`、`11-setup-1280x720-dropdown-near-bottom.png`、`12-setup-390x844-dropdown.png`
  - UI-03：`13-chat-1920x1080.png`、`14-chat-1440x900.png`、`15-chat-1280x720.png`、`16-chat-390x844.png`、`17-chat-320x568.png`
  - UI-04：`18-chat-input-idle.png`～`26-chat-ended-disabled.png`
  - UI-05：`27-reduced-motion-chat.png`
- 机器可读结果：`docs/测试文档/UI细节修复/browser-report.json`

---

## 五、lint、test、build 结果

执行目录：`Front/`

| 命令 | 结果 | 说明 |
| --- | --- | --- |
| `npm run lint` | 通过（exit 0，无警告） | `eslint . --ext .ts,.vue --max-warnings 0` |
| `npm run test` | 通过：41 个测试文件，364 个用例全部通过 | 包含新增 `AppSelect.test.ts` 6 例、`InterviewChatPage.test.ts` 新增 4 例；更新 `AppModal.test.ts` 1 处旧断言与 `PracticeListPage` 两处 Teleport 查询方式 |
| `npm run build` | 通过：`vue-tsc -b && vite build` 成功（约 5.6s） | 仅有 Vite 插件耗时提示（非错误） |

---

## 六、未验证项、已知问题、风险与建议

### 未验证（环境/条件受限，未用静态审查冒充通过）
1. **真实后端联调**：未启动后端，未验证真实登录态、真实 SSE 流式回答、真实评估报告、真实简历上传等；所有浏览器场景使用模拟接口。
2. **真实移动设备软键盘**：390×844 / 320×568 仅做视口模拟；iOS Safari、Android 真机软键盘弹出时的 `visualViewport`、输入框与发送按钮可见性未实测。
3. **真实中文输入法**：仅通过单测模拟 `compositionstart/compositionend/isComposing`，未在真实系统输入法中实测选字与 Enter 行为。
4. **iOS 背景滚动锁**：滚动锁改为只锁 `body`（避免破坏 sticky），桌面 Chrome 实测有效；旧版 iOS Safari 上 `body { overflow: hidden }` 可能仍允许背景滚动，需真机确认。如必须兼容旧 iOS，建议后续引入基于 `position: fixed` + 记录 `scrollY` 的锁滚动方案，并单独回归 sticky 侧栏。
5. **其他使用 AppSelect 的页面**：题库筛选、错题本、简历优化、后台 AI 模型管理/抽屉等未逐一做浏览器截图验收；公共组件已通过单测覆盖弹窗内使用，但后台抽屉内多级滚动/焦点场景建议审查时抽查。
6. **视觉细节**：仅检查了截图与关键几何指标，未做逐像素视觉回归。

### 已知问题与风险
- **发送失败后的输入框回填**：现有 store 对 SSE 流失败会保留用户消息气泡、失败 AI 占位与「点击重试」，但不会把文本重新填回输入框；页面 `onSend` 的 `catch` 仍会在 `submitUserMessage` 抛出异常时恢复输入。为不改动业务规则、避免用户重复提交产生重复轮次，本次保留该行为，并验证内容未丢失且可重试。如果产品要求失败后必须回填输入框，需要与后端幂等策略一起确认后再改 store。
- **下拉菜单与弹窗层级**：`AppSelect` Teleport 菜单固定 `z-index: 10050`，高于当前所有 `AppModal`（最大 10000）与抽屉（≤300）。若未来新增 z-index >10050 的浮层，需要同步调整公共层级策略。
- **滚动时重新定位**：菜单打开期间监听捕获阶段 scroll/resize 重算位置；极端高频滚动下每次事件都会读取 `getBoundingClientRect`，当前规模可接受，若后续出现性能问题可加 rAF 节流。
- **长内容气泡**：AI 气泡最大 900px、用户气泡最大 85%/760px；在超宽屏下保留阅读行宽，未把气泡无限拉满 1080px 容器。
- **侧栏宽度过渡**：收起时文字节点立即 `v-if` 移除、宽度 200ms 过渡；视觉上可接受，但若要求文字淡出需进一步调整模板结构（本次未扩大改动）。

---

## 七、是否修改业务规则、接口或数据

- **未修改**任何后端代码、API 路径/请求响应结构、数据库表/SQL、评分规则、轮次规则、额度规则、AI 提示词或调用逻辑。
- 仅修改前端样式、布局、交互状态与公共下拉组件渲染方式；未新增依赖。
- 验证脚本只使用本地 mock 数据；未提交线上作答、未结束线上面试、未创建真实业务数据。
- 未部署任何环境。

---

## 八、工作区其他已有改动及避免覆盖说明

开工时工作区已存在大量与本任务无关的未提交改动（`git status` 显示）：
- 后端：`Backend/` 下多个 Controller/Service/Mapper/测试修改，以及新增 AI 模型管理相关 Java 文件、`sql/2026-12-21_*` 等；
- 前端：`AppLayout.vue`、`AppModal.vue`、`Dashboard`、`Interview*`、`Resume*`、`Practice*`、`stores`、`api`、`styles/index.css`、`utils/scrollLock.ts` 等已有修改，以及 `Front/AGENTS.md`、新增 `UserSidebar.vue`、`MobileBottomNav.vue`、`AccountMenu.vue`、`features/aiModels/` 等未跟踪文件；
- 文档与脚本：`docs/`、`sql/`、`test-scripts/uix01a-uiux-browser-check.mjs` 等已有文件。

处理方式：
1. 未执行 `git checkout`、`git reset`、批量格式化或清理；只对任务相关文件做小范围精确修改。
2. 对已存在的未跟踪/已修改文件（`UserSidebar.vue`、`InterviewChatPage.vue`、`InterviewChatPage.test.ts`、`PracticeListPage*.test.ts`、`styles/index.css`、`AppModal.test.ts` 等）只改动与 UI-01～UI-05 直接相关的片段，并保留其余已有改动。
3. 新增文件仅限：`Front/src/components/common/__tests__/AppSelect.test.ts`、`test-scripts/ui-detail-fix-browser-check.mjs`、`docs/测试文档/UI细节修复/`（报告、JSON、截图）。
4. 未触碰任何后端文件、SQL、其他 Agent 的交付文档。

---

## 九、建议审查重点

1. `scrollLock.ts` 只锁 body 对 sticky 侧栏/移动顶栏的回归（含多层弹窗计数）。
2. `AppSelect` Teleport 后点击外部、ESC、Tab、滚动/缩放跟随、弹窗焦点陷阱与层级。
3. `InterviewChatPage` 的输入法判断、失败路径、历史消息滚动与长内容换行。
4. 在真实后端环境补跑一次模拟面试对话、发送失败/重试与移动端真机软键盘验证。
