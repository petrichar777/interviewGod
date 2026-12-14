# 前端技术栈与开发路线（Interview Master）

> 依据：[面试升职加薪宝（Interview Master）.md](../产品与需求/面试升职加薪宝（Interview%20Master）.md) 与 [UI 原型](../UI/)

## 1. 目标与范围（前端视角）

### 1.1 目标
- 基于 Vue 3 将 UI 原型图 1:1 组件化复刻，并与后端接口联调，打通「刷题闭环」与「逐问式 AI 面试」主流程。
- 做到可维护：页面拆分合理、通用组件复用、API/状态管理清晰、权限路由稳定。

### 1.2 页面范围（与原型对齐）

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

---

## 2. 前端技术栈（建议落地清单）

核心框架（必须）：
- Vue 3（Composition API）

工程化（建议）：
- Vite（开发/构建）
- TypeScript（类型约束与可维护性）
- Vue Router（路由与权限守卫）
- Pinia（全局状态：登录态、用户信息、练习/面试会话）

请求与实时能力（与后端对齐）：
- Axios（或原生 fetch；建议封装统一拦截器）
- EventSource（SSE，用于 AI 面试“打字机式输出”）

UI 复刻（关键）：
- Tailwind CSS（原型页即采用 Tailwind CDN；工程内落地 Tailwind 更易 1:1 复刻）
- 字体：Inter（与原型一致）
- 图标：保持原型 SVG（建议内联 SVG 组件化，确保像素一致）

可选增强（按需引入）：
- Element Plus（PRD 提到；建议仅用于“后台表格/表单/分页”等效率型组件，样式需按原型调优）
- ESLint + Prettier（统一代码风格）

---

## 3. 1:1 复刻策略（从原型到 Vue 组件）

### 3.1 复刻原则
- 先保证布局结构与间距一致，再做交互与数据绑定（避免边写逻辑边改样式导致返工）。
- 以“复用布局 + 页面差异插槽”组织组件：侧边栏、顶部栏、卡片、表格、分页等都抽成通用组件。
- 严格沿用原型的 Tailwind class 与层级结构：复刻时尽量不改 class，仅把静态 HTML 拆到 Vue 模板。

### 3.2 建议的组件拆分
布局（layouts）：
- `AuthLayout`：登录/注册
- `AppLayout`：用户端（含 Sidebar + MobileHeader）
- `AdminLayout`：管理端（含 Admin Sidebar + MobileHeader）

通用组件（components）：
- `AppSidebar` / `AdminSidebar`
- `MobileHeader`
- `PageHeader`（标题+操作区）
- `StatCard`、`Card`、`Tag`
- `Table`、`Pagination`
- `FormField`（label + input/select/textarea 统一间距）

业务组件（features）：
- practice：`QuestionCard`、`OptionsList`、`AnswerExplanation`
- interview：`ChatMessage`、`TypingIndicator`、`ChatInput`

---

## 4. 路由与权限（前端路由规划）

### 4.1 路由表（建议）

公共路由（无需登录）：
- `/login` → 登录页（login_1）
- `/register` → 注册页（register_1）

用户端（需要登录）：
- `/app/dashboard` → 仪表盘（dashboard_1）
- `/app/practice` → 题库列表（practice_list_1）
- `/app/practice/:moduleId` → 练习详情（practice_detail_1）
- `/app/mistakes` → 错题本（mistake_book_1）
- `/app/interview/setup` → 面试设置（interview_setup_1）
- `/app/interview/:sessionId` → 面试对话（interview_chat_1）

管理端（需要登录 + 管理员权限）：
- `/admin/users` → 用户管理（admin_users_1）
- `/admin/questions` → 题库管理（admin_questions_1）
- `/admin/questions/import` → 题目导入（admin_questions_import_1）
- `/admin/questions/:id` → 题目新增/编辑（admin_question_edit_1）

### 4.2 权限守卫
- 未登录：访问 `/app/*`、`/admin/*` 自动跳转 `/login`
- 非管理员：访问 `/admin/*` 跳转到用户端首页或提示无权限
- 退出登录：清理 Token 与 Pinia 状态，重定向到 `/login`

---

## 5. API 对接与数据流（与后端联调约定）

### 5.1 API 封装建议
- `api/client.ts`：创建请求实例，统一 baseURL、超时、错误处理
- `api/modules/*.ts`：按业务域拆分（auth/practice/mistakes/dashboard/interview/admin）
- 统一返回结构适配：在响应拦截器把 `code/message/data`（或后端约定结构）转换成前端可用格式

### 5.2 状态管理建议（Pinia）
- `useAuthStore`：token、用户信息、角色、登录/退出方法
- `usePracticeStore`：当前模块进度、当前题目、提交状态
- `useInterviewStore`：sessionId、消息列表、面试状态、计时器、SSE 连接管理

### 5.3 AI 面试（SSE）对接建议
- 建议前端用 `EventSource` 订阅后端 SSE：按 token/会话参数鉴权（由后端决定）
- 消息展示采用“增量追加”：收到片段即 push 到最后一条 AI 消息内容，做到打字机效果
- 断线重连：在 store 维护连接状态；页面刷新后先拉取历史消息再恢复 SSE

### 5.4 与后端的接口契约规范（必须统一）

基础约定：
- API 前缀：`/api`
- Content-Type：`application/json; charset=utf-8`
- 时间字段：统一 ISO8601 字符串或毫秒时间戳（二选一并固定）
- 列表分页：统一 `page`（从 1 开始）与 `size`，响应给出 `total` 与 `list`

鉴权约定（Sa-Token）：
- 建议 Token 放在请求 Header 中，默认用 `satoken: <token>`
- 如果后端配置了不同的 Token Header 名（或使用 `Authorization: Bearer <token>`），前端以环境变量配置化

统一响应结构（建议，与后端开发路线文档一致）：
- 成功：
  - `code: number`
  - `message: string`
  - `data: any`
- 失败：
  - `code: number`
  - `message: string`
  - `data?: any`

分页响应结构（建议）：
- `data: { list: T[]; page: number; size: number; total: number }`

错误处理约定（建议码表）：
- `401`：未登录/登录过期（前端清理登录态并跳转登录）
- `403`：无权限（前端提示并回退到用户端首页）
- `400/422`：参数错误（前端展示后端 message）
- `500`：服务端错误（前端展示兜底提示）

文件上传（题目导入）：
- 采用 `multipart/form-data` 上传 `.md`
- 后端解析成功后返回预览数据，前端展示“解析预览”，确认后再调用“确认导入”

### 5.5 对接流程（前端怎么接后端，按这个节奏做）

- 第一步：定义接口类型与 DTO
  - 先在 `api/types.ts` 定义 Request/Response 的 TypeScript 类型
  - 页面只依赖类型与业务函数，不直接拼 URL 与处理响应结构
- 第二步：实现 `api/client.ts`（统一鉴权、错误处理、返回解包）
  - 所有请求走一个 client，拦截器自动注入 token、统一 toast/弹窗、统一跳转
- 第三步：按业务域拆 API 模块文件
  - auth/practice/mistakes/dashboard/interview/admin 分开，避免“一个 api.ts 无限增长”
- 第四步：页面通过 store 与 composable 调用
  - 页面只做：收集表单、触发 action、渲染状态（loading/empty/error）
  - 状态与副作用（计时器、SSE 连接、重试）放到 store 或 composable

### 5.6 代码结构与示例（可直接按此落地）

环境变量（Vite）建议：

```text
VITE_API_BASE_URL=http://localhost:8080
VITE_TOKEN_HEADER=satoken
```

API 类型定义（示例）：

```ts
export type ApiResponse<T> = {
  code: number
  message: string
  data: T
}

export type PageData<T> = {
  list: T[]
  page: number
  size: number
  total: number
}
```

统一 Client（示例，Axios 版本）：

```ts
import axios, { AxiosError } from 'axios'

export const apiBaseUrl = import.meta.env.VITE_API_BASE_URL as string
export const tokenHeaderName = (import.meta.env.VITE_TOKEN_HEADER as string) || 'satoken'

export const apiClient = axios.create({
  baseURL: apiBaseUrl,
  timeout: 15000,
})

export function getToken(): string | null {
  return localStorage.getItem('token')
}

apiClient.interceptors.request.use((config) => {
  const token = getToken()
  if (token) {
    config.headers = config.headers ?? {}
    config.headers[tokenHeaderName] = token
  }
  return config
})

apiClient.interceptors.response.use(
  (resp) => resp,
  (err: AxiosError<any>) => {
    const status = err.response?.status
    if (status === 401) {
      localStorage.removeItem('token')
      location.href = '/login'
    }
    return Promise.reject(err)
  },
)

export async function unwrap<T>(promise: Promise<{ data: { code: number; message: string; data: T } }>): Promise<T> {
  const resp = await promise
  const body = resp.data
  if (body.code !== 0 && body.code !== 200) {
    throw new Error(body.message || '请求失败')
  }
  return body.data
}
```

业务域 API（示例：auth）：

```ts
import { apiClient, unwrap } from '../client'

export type LoginRequest = { account: string; password: string }
export type LoginResponse = { token: string; userId: number; role: 'USER' | 'ADMIN' }

export function login(body: LoginRequest) {
  return unwrap<LoginResponse>(apiClient.post('/api/auth/login', body))
}

export function logout() {
  return unwrap<void>(apiClient.post('/api/auth/logout'))
}
```

业务域 API（示例：practice）：

```ts
import { apiClient, unwrap } from '../client'

export type PracticeModule = { id: string; name: string; total: number; done: number }
export type QuestionOption = { key: string; text: string }
export type QuestionDetail = {
  id: number
  moduleId: string
  type: 'SINGLE' | 'MULTI' | 'JUDGE'
  stem: string
  options: QuestionOption[]
}
export type SubmitAnswerRequest = { answers: string[] }
export type SubmitAnswerResponse = {
  correct: boolean
  correctAnswers: string[]
  analysis: string
  tags: string[]
}

export function listModules() {
  return unwrap<PracticeModule[]>(apiClient.get('/api/practice/modules'))
}

export function getNextQuestion(moduleId: string) {
  return unwrap<QuestionDetail>(apiClient.get(`/api/practice/modules/${moduleId}/next`))
}

export function submitAnswer(questionId: number, body: SubmitAnswerRequest) {
  return unwrap<SubmitAnswerResponse>(apiClient.post(`/api/practice/questions/${questionId}/submit`, body))
}
```

面试 SSE（示例：以 query token 方式；若后端支持 header 鉴权可改造）：

```ts
import { apiBaseUrl, getToken } from '../api/client'

export function openInterviewStream(sessionId: string) {
  const token = getToken()
  const url = new URL(`/api/interviews/sessions/${sessionId}/stream`, apiBaseUrl)
  if (token) url.searchParams.set('token', token)
  return new EventSource(url.toString())
}
```

页面调用姿势（示例：登录页提交）：

```ts
import { defineStore } from 'pinia'
import { login } from '@/api/modules/auth'

export const useAuthStore = defineStore('auth', {
  state: () => ({ token: localStorage.getItem('token') || '' }),
  actions: {
    async doLogin(account: string, password: string) {
      const data = await login({ account, password })
      this.token = data.token
      localStorage.setItem('token', data.token)
    },
    doLogout() {
      this.token = ''
      localStorage.removeItem('token')
    },
  },
})
```

---

## 6. 工程目录结构建议（Vue 3 项目）

```text
src/
  api/
  assets/
  components/
  features/
    practice/
    interview/
  layouts/
  pages/
    auth/
    app/
    admin/
  router/
  stores/
  styles/
  utils/
```

---

## 7. 开发路线（按周交付）

默认按 4 周完成前端 MVP + 2 周增强（可与后端并行推进）。

| 周次 | 目标 | 交付物（可验收） |
| --- | --- | --- |
| 第 1 周 | 工程初始化 + 1:1 复刻基础框架 | Vite+Vue3 项目；Tailwind 与 Inter 字体；三套 Layout（Auth/App/Admin）；路由与守卫；登录/注册页面像素级复刻 |
| 第 2 周 | 用户端主流程（刷题闭环） | 仪表盘/题库列表/练习详情页面复刻；API 层与 Pinia；拉题/提交/解析/进度展示跑通 |
| 第 3 周 | 错题本 + 打卡热力图 | 错题本页面复刻与联调；筛选/分页/随机重练；仪表盘热力图数据渲染与连续打卡展示 |
| 第 4 周 | AI 面试 MVP（逐问式对话） | 面试设置/对话页复刻；创建 session + 消息列表 + 回答提交；结束面试；基本异常与 loading/empty 状态 |
| 第 5 周（增强） | 管理端（题库/用户） | 用户管理表格/查询/分页；题库管理列表/编辑/删除；题目导入页面与导入联调 |
| 第 6 周（增强） | 体验与质量 | SSE 打字机式输出；路由级代码分包；性能优化（列表虚拟滚动可选）；E2E/关键页面回归用例沉淀 |

验收标准建议：
- 任意页面与原型视觉对比差异可控（组件间距/字体/色值/圆角/阴影一致）
- 主流程可完整走通：登录→刷题→错题→面试→退出；管理员：登录→管理列表→编辑/导入

