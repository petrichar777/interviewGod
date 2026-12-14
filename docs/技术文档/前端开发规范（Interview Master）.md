# 前端开发规范（Interview Master）

> 依据：
> - [前端技术栈与开发路线（Interview Master）.md](前端技术栈与开发路线（Interview%20Master）.md)
> - [后端接口文档（Interview Master）.md](后端接口文档（Interview%20Master）.md)
> - [UI 原型](../UI/)
>
> 目标：保证 UI 1:1 复刻可持续、接口联调可控、多人协作可维护、上线发布可回滚。

---

## 1. 适用范围与目标

适用范围：
- 本规范适用于 Interview Master 前端项目（Vue 3 + Vite + TypeScript + Tailwind CSS）。
- 覆盖用户端与管理端：登录、注册、仪表盘、题库练习、错题本、AI 面试、后台管理（用户/题库/导入/编辑）。

核心目标：
- UI 1:1：严格沿用原型结构与 Tailwind class，优先像素一致，再做交互与数据绑定。
- 可维护：组件复用清晰、状态管理边界明确、API 层统一封装、权限路由稳定。
- 可联调：接口契约固定（统一响应/分页/错误码/鉴权），前端对接成本可控。
- 可交付：开发/测试/构建/发布链路清晰，能在出现问题时快速定位与回滚。

---

## 2. 技术栈与版本约束

必须使用：
- Vue 3（Composition API）
- Vite
- TypeScript
- Vue Router
- Pinia
- Tailwind CSS（工程内落地，禁止长期依赖 CDN）

可选使用（按需）：
- Axios（也可使用原生 fetch，要求统一封装）
- Element Plus（仅建议用于管理端“效率型组件”：表格/表单/分页；样式需按原型调优）

约束：
- 页面不得直接拼 URL / 直接处理响应结构，必须走统一 API Client 与业务域 API。
- 所有跨页面共享状态不得以 window 全局变量实现，必须进入 Pinia Store 或可复用的 composable。

---

## 3. 页面范围与路由规范

### 3.1 页面与原型对齐

用户端页面：
- 登录：[login_1.html](../UI/login_1.html)
- 注册：[register_1.html](../UI/register_1.html)
- 仪表盘：[dashboard_1.html](../UI/dashboard_1.html)
- 题库列表：[practice_list_1.html](../UI/practice_list_1.html)
- 练习详情：[practice_detail_1.html](../UI/practice_detail_1.html)
- 错题本：[mistake_book_1.html](../UI/mistake_book_1.html)
- 面试设置：[interview_setup_1.html](../UI/interview_setup_1.html)
- 面试对话：[interview_chat_1.html](../UI/interview_chat_1.html)

管理端页面：
- 用户管理：[admin_users_1.html](../UI/admin_users_1.html)
- 题库管理：[admin_questions_1.html](../UI/admin_questions_1.html)
- 题目编辑：[admin_question_edit_1.html](../UI/admin_question_edit_1.html)
- 题目导入：[admin_questions_import_1.html](../UI/admin_questions_import_1.html)

### 3.2 路由规划（建议）

公共路由（无需登录）：
- `/login`：登录
- `/register`：注册

用户端（需要登录）：
- `/app/dashboard`
- `/app/practice`
- `/app/practice/:moduleId`
- `/app/mistakes`
- `/app/interview/setup`
- `/app/interview/:sessionId`

管理端（需要登录 + 管理员权限）：
- `/admin/users`
- `/admin/questions`
- `/admin/questions/import`
- `/admin/questions/:id`

### 3.3 路由命名与代码组织

约定：
- route path 使用 kebab-case（本项目路径以业务域为主，尽量避免过多嵌套）。
- 页面组件文件名为 PascalCase，以 Page 结尾：`LoginPage.vue`、`PracticeListPage.vue`。
- 路由配置按域拆分：`router/routes/auth.ts`、`router/routes/app.ts`、`router/routes/admin.ts`，入口统一汇总。
- 必须做路由级懒加载（按页面/域拆包），避免首屏过大。

### 3.4 路由守卫（必须）

规则：
- 未登录访问 `/app/*`、`/admin/*`：重定向到 `/login`。
- 非管理员访问 `/admin/*`：提示无权限并跳转到用户端首页或上一页。
- 退出登录：清理 token 与 store，重定向到 `/login`。

守卫实现建议：
- “是否登录”由 `authStore.isAuthed` 判断。
- “是否管理员”由 `authStore.role === 'ADMIN'` 判断（禁止页面内各自判断，避免分散与不一致）。

---

## 4. 目录结构规范（Vue 3 项目）

推荐结构：

```text
src/
  api/
    client.ts
    types.ts
    modules/
      auth.ts
      dashboard.ts
      practice.ts
      mistakes.ts
      interview.ts
      admin.ts
  assets/
  components/
    common/
    layout/
  features/
    practice/
    interview/
  layouts/
    AuthLayout.vue
    AppLayout.vue
    AdminLayout.vue
  pages/
    auth/
    app/
    admin/
  router/
    index.ts
    guards.ts
    routes/
  stores/
    auth.ts
    practice.ts
    interview.ts
  styles/
    index.css
  utils/
    date.ts
    format.ts
    guard.ts
  main.ts
  App.vue
```

约定：
- `pages/` 只放“路由页面”。
- `layouts/` 只放“页面骨架”（侧边栏/顶部栏/内容区布局），不写具体业务。
- `features/` 存放可复用的业务模块组件与逻辑（例如练习与面试）。
- `components/common/` 只放通用组件（按钮、弹窗、分页、空状态、loading 等）。
- `api/modules/` 按业务域拆分，禁止出现一个无限增长的 `api.ts`。

---

## 5. 命名与编码风格

### 5.1 文件/目录命名

- 目录：kebab-case，例如 `practice/`、`question-card/`。
- Vue 组件：PascalCase，例如 `QuestionCard.vue`。
- 页面组件：`XxxPage.vue`，布局：`XxxLayout.vue`。
- composable：`useXxx.ts`，例如 `useDebounce.ts`、`useIntersectionObserver.ts`。
- store：`useXxxStore`，文件名 `xxx.ts`，例如 `auth.ts`。

### 5.2 TypeScript 约束

- 必须开启严格模式（strict），不得大量使用 `any`。
- 后端返回数据必须有类型：统一从 `api/types.ts` 或各业务域模块导出。
- “请求 DTO/响应 DTO/页面 ViewModel”可分层：
  - DTO：与后端字段保持一致（便于联调）。
  - ViewModel：为页面展示服务（字段可重命名/组合），禁止反向污染 DTO。

### 5.3 Vue 组件规范

必须约定：
- 优先使用 `<script setup lang="ts">`。
- props 必须显式定义类型，复杂对象必须抽出 type/interface。
- 组件对外暴露的事件使用 `defineEmits`，命名使用 `update:modelValue` 或 `xxx-change` 风格。
- 禁止在组件内直接读写 `localStorage`（登录态与持久化由 authStore 统一管理）。

组件职责边界：
- Page：只做“页面编排与路由参数处理”，不承载复杂业务。
- Feature：承载业务流程与状态整合（例如练习流程、面试流程）。
- Common Component：不直接依赖业务 API，不直接读取 store（通过 props/event 交互）。

---

## 6. UI 复刻与样式规范（Tailwind）

### 6.1 复刻原则（必须遵守）

- 先还原结构与间距，再接数据与交互。
- 复刻时尽量不改原型的 Tailwind class 与 DOM 层级。
- 禁止为了“写得更优雅”而重排 DOM，导致后期和原型对比困难。

### 6.2 Tailwind 使用规范

- 允许在组件模板中直接使用 Tailwind class。
- 对重复出现的样式组合，优先使用组件抽象；仅当抽组件不合适时，才使用 `@apply`。
- 全局样式只放：
  - 字体与基础 reset
  - 主题色/间距变量（如有）
  - 少量全局通用类（必须可控）

### 6.3 图标与字体

- 字体：统一使用 Inter（与原型一致）。
- 图标：优先使用原型 SVG，推荐内联为 Vue 组件或以 `Icon` 组件统一管理。

---

## 7. 状态管理（Pinia）规范

### 7.1 Store 划分

必须具备：
- `auth`：token、用户信息、角色、登录/退出、初始化恢复登录态。
- `practice`：当前模块、当前题目、提交状态、进度。
- `interview`：sessionId、消息列表、面试状态、计时器、SSE 连接生命周期。

### 7.2 Store 设计规则

- Store 只负责业务状态与 action，不直接操作 DOM。
- 异步流程（请求、重试、并发控制）写在 action 内，Page/Component 只触发 action 并渲染状态。
- “加载中/空/错误”必须是状态的一部分，不允许页面自己散落多个 boolean。
- 对需要持久化的字段（token、用户信息、最后一次选择等）统一由 store 提供持久化策略。

---

## 8. API 对接规范（必须统一）

### 8.1 统一响应结构

必须与后端接口文档一致：

```json
{
  "code": 0,
  "message": "OK",
  "data": {}
}
```

处理规则：
- `code === 0` 视为成功，其它视为业务失败。
- HTTP `401`：视为未登录/过期，清理登录态并跳转登录。
- HTTP `403`：视为无权限，提示并回退。

### 8.2 分页约定

请求：
- `page` 从 1 开始
- `size` 为每页条数

响应：

```json
{
  "code": 0,
  "message": "OK",
  "data": {
    "list": [],
    "page": 1,
    "size": 10,
    "total": 0
  }
}
```

前端约束：
- 任何列表页面必须抽出分页组件或统一分页逻辑，避免各页面自行实现导致交互不一致。

### 8.3 鉴权（Sa-Token）

后端文档约定：
- Header：`Authorization: Bearer <token>`

前端实现规则：
- token 由 `authStore` 管理，API Client 统一注入 header。
- token 不得通过 query 参数传递（除非 SSE 的浏览器限制导致无法注入 header，见 9.2）。

### 8.4 API Client 规范

必须封装统一 client，职责包括：
- baseURL 与超时
- token 注入
- 统一解包（unwrap）
- 统一错误处理（401/403/网络异常/超时）

代码组织要求：
- `api/client.ts`：只放 client 与通用方法（unwrap、错误标准化）。
- `api/modules/*.ts`：每个文件只关心自己的业务接口函数与类型导出。
- 页面不得直接调用 `fetch('/api/...')` 或 `axios.get('/api/...')`。

### 8.5 错误提示与用户体验

必须遵守：
- 业务失败（code != 0）：提示后端 message。
- 网络失败：提示统一兜底文案（例如“网络异常，请稍后重试”）。
- 页面级请求必须提供 loading 状态与空状态。

---

## 9. AI 面试 SSE / 流式输出规范

### 9.1 EventSource 使用规范

目标：实现“打字机式输出”。

规则：
- SSE 连接的创建/销毁必须由 `interviewStore` 统一管理。
- 页面卸载必须关闭连接，避免后台持续占用资源。
- 刷新/重进页面：先拉取历史消息，再恢复 SSE（如后端支持）。

### 9.2 SSE 鉴权策略

浏览器对 `EventSource` 设置自定义 header 支持有限，推荐策略如下（二选一，最终以实际后端实现为准）：
- 方案 A（优先）：后端允许使用 Cookie 鉴权或同源 cookie，前端不额外传 token。
- 方案 B：在 SSE URL query 中传 token（仅限 SSE，且必须满足 HTTPS + 后端短期 token/校验策略），例如：`/stream?token=xxx`。

约束：
- 若采用方案 B，前端不得把 SSE URL 记录到日志、错误上报明文中，避免泄露 token。

---

## 10. 表单、交互与状态展示规范

### 10.1 表单提交

统一要求：
- 提交期间按钮禁用并显示 loading。
- 防重复提交：提交中再次点击应被拦截。
- 校验失败提示与 UI 风格一致（错误文案优先使用后端 message，其次使用前端校验文案）。

### 10.2 空/错/加载状态

所有页面必须具备：
- Loading：首屏数据请求中
- Empty：返回 list 为空或内容为空
- Error：网络异常/业务异常（必须可重试）

建议：
- 抽象通用组件：`AppEmptyState`、`AppErrorState`、`AppLoading`。

---

## 11. 权限与安全规范

### 11.1 权限控制

必须双层控制：
- 路由层：未登录/非管理员直接拦截跳转。
- 页面层：页面内危险操作（删除/导入/编辑）也必须根据 role 控制按钮可见性与可用性。

### 11.2 安全约束

- 禁止使用 `v-html` 渲染不可信内容（例如 AI 输出、题目解析等），如必须使用则需做严格的白名单净化。
- 不在控制台打印 token、完整请求参数、完整响应（尤其包含用户隐私与鉴权信息）。
- 本地存储 token 的前提是“XSS 风险可控”：必须避免引入不可信脚本、避免字符串拼接注入、严格依赖管理。

---

## 12. 质量与工程化规范

### 12.1 代码规范工具（建议落地）

必须具备：
- ESLint（含 Vue + TypeScript 规则）
- Prettier（格式化统一）
- TypeScript 类型检查脚本（如 `typecheck`）

建议具备：
- lint-staged + Husky（提交前自动检查）
- 自动化测试（见 12.2）

### 12.2 测试策略（建议）

建议分层：
- 单元测试：工具函数、纯逻辑（例如格式化、解析、状态机纯函数）。
- 组件测试：关键交互组件（分页、表单校验、消息渲染）。
- E2E：主流程冒烟（登录→刷题→错题→面试；管理员→题库管理→导入/编辑）。

---

## 13. 环境变量与部署规范

### 13.1 环境变量（Vite）

统一使用 `VITE_` 前缀，建议最小集合：

```text
VITE_API_BASE_URL=http://localhost:8080
VITE_AUTH_HEADER=Authorization
VITE_AUTH_SCHEME=Bearer
```

约定：
- `VITE_API_BASE_URL` 必须为完整 origin（包含协议、域名与端口）。
- 鉴权 header 与 scheme 必须可配置，避免后端切换策略时需要全局改代码。

### 13.2 构建产物与缓存策略

目标：
- 资源带 hash，保证发布可灰度与可回滚。

建议：
- 静态资源由 Nginx 托管，开启 gzip/brotli（按服务器能力）。
- `index.html` 禁止长缓存，静态资源可长缓存（通过文件名 hash 失效）。

---

## 14. 提交规范（建议）

分支建议：
- `main`：稳定可发布
- `dev`：日常集成
- `feat/*`：功能分支
- `fix/*`：修复分支

提交信息建议：
- `feat: ...`
- `fix: ...`
- `refactor: ...`
- `chore: ...`
- `docs: ...`

---

## 15. 交付验收清单（前端自检）

UI 复刻：
- 页面布局、字体、颜色、间距与原型一致，误差可解释且可复现
- 移动端/窄屏下关键布局不崩

联调与体验：
- 登录/退出与 token 续期策略可用
- 所有列表有 loading/empty/error 状态
- 401/403/500 等异常路径可用且体验一致

工程化：
- 构建产物可部署，刷新与路由跳转正常
- 路由懒加载与基础性能策略生效

