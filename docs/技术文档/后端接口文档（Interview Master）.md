# 后端接口文档（Interview Master）

> 依据：[面试升职加薪宝（Interview Master）.md](../产品与需求/面试升职加薪宝（Interview%20Master）.md)、[后端技术栈与开发路线（Interview Master）.md](./后端技术栈与开发路线（Interview%20Master）.md)、[数据库表结构设计（Interview Master）.md](./数据库表结构设计（Interview%20Master）.md)、[UI 原型](../UI/)  
> 说明：接口按“用户端 / 管理员端”划分，参数与返回结构固定，便于前端对接与统一错误处理。

## 0. 通用约定

### 0.1 BaseURL
- 开发：`http://localhost:8080`
- API 前缀：`/api`

### 0.2 鉴权（Sa-Token）
- Header：`Bearer <token>`
- 无需登录的接口：注册、登录
- 需要管理员权限的接口：`/api/admin/**`

### 0.3 统一响应格式

成功：

```json
{
  "code": 0,
  "message": "OK",
  "data": {}
}
```

失败：

```json
{
  "code": 400,
  "message": "参数错误：xxx",
  "data": null
}
```

### 0.4 分页参数规范
- 请求：`page`（从 1 开始）、`size`
- 响应：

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

### 0.5 错误码（建议）
- `0`：成功
- `400`：参数错误/业务异常
- `401`：未登录/登录过期
- `403`：无权限
- `404`：资源不存在
- `500`：服务端异常

---

## 1. 用户端接口

### 1.1 认证与用户

#### 1.1.1 注册
- Method：`POST`
- Path：`/api/auth/register`
- Auth：否

请求参数（JSON Body）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| username | string | 是 | 用户名（唯一） |
| email | string | 是 | 邮箱（唯一） |
| password | string | 是 | 明文密码（后端会做哈希存储） |

请求示例：

```json
{
  "username": "jack",
  "email": "jack@example.com",
  "password": "12345678"
}
```

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| userId | number | 用户ID |

响应示例：

```json
{
  "code": 0,
  "message": "OK",
  "data": {
    "userId": 1
  }
}
```

#### 1.1.2 登录
- Method：`POST`
- Path：`/api/auth/login`
- Auth：否

请求参数（JSON Body）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| account | string | 是 | 用户名或邮箱 |
| password | string | 是 | 密码 |

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| token | string | Sa-Token token |
| userId | number | 用户ID |
| role | string | `USER`/`ADMIN` |

响应示例：

```json
{
  "code": 0,
  "message": "OK",
  "data": {
    "token": "xxxxxx",
    "userId": 1,
    "role": "USER"
  }
}
```

#### 1.1.3 发送重置密码验证码
- Method：`POST`
- Path：`/api/auth/password/reset-code`
- Auth：否

请求参数（JSON Body）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| email | string | 是 | 注册邮箱 |

说明：
- 不新建数据库表，验证码放 Redis（示例 Key：`auth:reset:code:{email}`，TTL 建议 10 分钟）
- 返回成功时不暴露验证码，邮件发送失败返回业务错误

响应示例：

```json
{
  "code": 0,
  "message": "OK",
  "data": null
}
```

#### 1.1.4 重置密码
- Method：`POST`
- Path：`/api/auth/password/reset`
- Auth：否

请求参数（JSON Body）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| email | string | 是 | 注册邮箱 |
| verifyCode | string | 是 | 邮箱验证码 |
| newPassword | string | 是 | 新密码（最少 8 位） |

说明：
- 后端校验 Redis 验证码成功后，更新 `im_user.password_hash`
- 成功后立即删除验证码（防重放）

响应示例：

```json
{
  "code": 0,
  "message": "OK",
  "data": null
}
```

#### 1.1.5 退出登录
- Method：`POST`
- Path：`/api/auth/logout`
- Auth：是

请求参数：无

响应示例：

```json
{
  "code": 0,
  "message": "OK",
  "data": null
}
```

#### 1.1.6 获取当前用户信息
- Method：`GET`
- Path：`/api/users/me`
- Auth：是

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | number | 用户ID |
| username | string | 用户名 |
| email | string | 邮箱 |
| role | string | `USER`/`ADMIN` |
| status | number | 0正常/1禁用 |
| continuousCheckinDays | number | 连续学习天数（连续打卡天数） |
| doneQuestionCount | number | 已刷题目数（按 `question_id` 去重） |

---

### 1.2 仪表盘

#### 1.2.1 概览统计
- Method：`GET`
- Path：`/api/dashboard/summary`
- Auth：是

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| doneQuestionCount | number | 已刷题目数（去重题目ID） |
| correctRate | number | 正确率（0~1） |
| interviewCount | number | 面试场次 |
| totalPracticeTimeMinutes | number | 累计刷题时长（分钟，来自 `im_practice_record.time_cost_ms` 汇总，含普通练习与错题重练） |
| continuousCheckinDays | number | 连续打卡天数 |

响应示例：

```json
{
  "code": 0,
  "message": "OK",
  "data": {
    "doneQuestionCount": 248,
    "correctRate": 0.85,
    "interviewCount": 3,
    "totalPracticeTimeMinutes": 750,
    "continuousCheckinDays": 12
  }
}
```

#### 1.2.2 首页推荐练习
- Method：`GET`
- Path：`/api/dashboard/recommended-practices`
- Auth：是

Query 参数：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| limit | number | 否 | 返回条数，默认 `2`，最大 `6` |

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| list | array | 推荐练习卡片列表（对应首页“推荐练习”模块） |

list 元素字段：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| moduleId | number | 模块ID（用于跳转练习详情页） |
| moduleName | string | 模块名称 |
| description | string | 模块描述 |
| ctaText | string | 按钮文案（开始练习/继续练习） |
| ctaType | string | 按钮状态（`START`/`CONTINUE`） |
| categoryCode | string | 分类编码（如 `backend/frontend/algorithm`） |

响应示例：

```json
{
  "code": 0,
  "message": "OK",
  "data": {
    "list": [
      {
        "moduleId": 101,
        "moduleName": "Java 后端基础",
        "description": "包含 JVM、集合框架、并发编程",
        "ctaText": "继续练习",
        "ctaType": "CONTINUE",
        "categoryCode": "backend"
      },
      {
        "moduleId": 202,
        "moduleName": "前端 Vue 3 核心原理",
        "description": "响应式原理、组合式 API、组件通信",
        "ctaText": "开始练习",
        "ctaType": "START",
        "categoryCode": "frontend"
      }
    ]
  }
}
```

---

### 1.3 打卡与热力图

#### 1.3.1 今日打卡
- Method：`POST`
- Path：`/api/checkin`
- Auth：是

请求参数：无

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| checkedIn | boolean | 是否打卡成功（重复打卡返回 true） |
| continuousDays | number | 最新连续天数 |

#### 1.3.2 获取热力图（按月）
- Method：`GET`
- Path：`/api/checkin/heatmap`
- Auth：是

Query 参数：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| month | string | 是 | `yyyy-MM`，例如 `2026-03` |

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| month | string | `yyyy-MM` |
| checkedDays | number[] | 本月已打卡的日列表（1~31） |
| continuousDays | number | 已连续学习天数 |

---

### 1.4 题库与练习

#### 1.4.1 获取模块列表（题库列表页）
- Method：`GET`
- Path：`/api/practice/modules`
- Auth：是

Query 参数：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| category | string | 否 | 分类筛选：`all/backend/frontend/algorithm`，默认 `all` |

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| categories | array | 顶部分类 Tab 数据 |
| list | array | 模块卡片列表 |
| mistakeEntry | object | “进入错题重练”入口信息 |

categories 元素字段：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| code | string | 分类编码（`all/backend/frontend/algorithm`） |
| name | string | 分类名称（全部分类/后端/前端/算法） |
| active | boolean | 当前是否选中 |

list 元素字段：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | number | 模块ID |
| categoryCode | string | 分类编码 |
| categoryName | string | 分类名 |
| name | string | 模块名 |
| description | string | 模块描述 |
| questionTypes | string[] | 题型标签（如 `["单选","多选","判断"]`） |
| totalQuestionCount | number | 总题量 |
| doneQuestionCount | number | 已做题数（按用户统计） |
| progressPercent | number | 进度百分比（0~100） |
| ctaText | string | 按钮文案（开始练习/继续练习/重新练习） |
| ctaType | string | 按钮状态（`START`/`CONTINUE`/`RESTART`） |

mistakeEntry 字段：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| enabled | boolean | 是否可进入错题重练 |
| mistakeCount | number | 当前错题数量 |
| buttonText | string | 入口按钮文案 |

#### 1.4.2 获取下一题
- Method：`GET`
- Path：`/api/practice/modules/{moduleId}/next`
- Auth：是

Path 参数：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| moduleId | number | 是 | 模块ID |

Query 参数：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| mode | string | 否 | `normal`（默认）/`mistake`（错题重练） |

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| questionId | number | 题目ID |
| moduleId | number | 模块ID |
| moduleName | string | 模块名（导航标题） |
| mode | string | 当前模式：`normal`/`mistake` |
| type | number | 1单选/2多选/3判断 |
| typeText | string | 题型文案（单选题/多选题/判断题） |
| difficulty | number | 1简单/2中等/3困难 |
| difficultyText | string | 难度文案（简单/中等/困难） |
| stem | string | 题干 |
| options | array | 选项数组（判断题也返回 T/F 两个选项） |
| progressCurrent | number | 当前第几题（从 1 开始） |
| progressTotal | number | 当前题组总题数 |
| progressPercent | number | 进度百分比（0~100） |
| hasPrev | boolean | 是否可切到上一题 |
| hasNext | boolean | 是否有下一题 |

options 字段：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| key | string | `A`/`B`/`C`/`D` 或 `T`/`F` |
| text | string | 选项内容 |

响应示例：

```json
{
  "code": 0,
  "message": "OK",
  "data": {
    "questionId": 1001,
    "moduleId": 10,
    "moduleName": "Java 核心基础",
    "mode": "normal",
    "type": 1,
    "typeText": "单选题",
    "difficulty": 2,
    "difficultyText": "中等",
    "stem": "关于 Java 内存模型（JMM），以下说法错误的是？",
    "options": [
      { "key": "A", "text": "JMM 规定所有变量都存储在主内存中..." },
      { "key": "B", "text": "volatile 关键字能保证变量的可见性和原子性。" },
      { "key": "C", "text": "synchronized 关键字保证了原子性、可见性和有序性。" },
      { "key": "D", "text": "Happens-Before 原则是判断线程安全的重要依据。" }
    ],
    "progressCurrent": 12,
    "progressTotal": 80,
    "progressPercent": 15,
    "hasPrev": true,
    "hasNext": true
  }
}
```

#### 1.4.3 提交答案
- Method：`POST`
- Path：`/api/practice/questions/{questionId}/submit`
- Auth：是

Path 参数：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| questionId | number | 是 | 题目ID |

请求参数（JSON Body）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| answers | string[] | 是 | 选择的答案 key 数组（如 `["A"]` / `["A","C"]` / `["T"]`） |
| mode | string | 否 | `normal`（默认）/`mistake`，用于记录来源 |
| timeCostMs | number | 否 | 前端统计耗时（毫秒），服务端会入库用于累计刷题时长统计 |

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| correct | boolean | 是否正确 |
| correctAnswers | string[] | 正确答案数组 |
| explanations | string[] | 逐条解析内容（用于“解析与知识点”区域） |
| tags | string[] | 相关知识点标签（由题目 tags 拆分得到） |
| autoAddedToMistakes | boolean | 本次是否自动加入错题本（答错时为 true） |
| hasNext | boolean | 是否存在下一题 |
| finished | boolean | 当前题组是否已完成 |

#### 1.4.4 获取上一题
- Method：`GET`
- Path：`/api/practice/modules/{moduleId}/prev`
- Auth：是

Path 参数：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| moduleId | number | 是 | 模块ID |

Query 参数：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| mode | string | 否 | `normal`（默认）/`mistake` |

响应参数：同 `1.4.2 获取下一题`

#### 1.4.5 手动加入错题本（详情页心形按钮）
- Method：`POST`
- Path：`/api/practice/questions/{questionId}/mistake`
- Auth：是

Path 参数：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| questionId | number | 是 | 题目ID |

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| added | boolean | 是否新增成功（重复加入返回 true） |
| mistakeCount | number | 当前错题本总数 |

---

### 1.5 错题本（Redis Set）

#### 1.5.1 获取错题列表（分页）
- Method：`GET`
- Path：`/api/mistakes`
- Auth：是

Query 参数：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| moduleId | number | 否 | 按模块筛选 |
| page | number | 是 | 页码（从 1 开始） |
| size | number | 是 | 每页条数 |

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| list | array | 错题列表 |
| page | number | 页码 |
| size | number | 每页条数 |
| total | number | 总数（按 Redis Set 计数） |

list 元素字段：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| questionId | number | 题目ID |
| moduleId | number | 模块ID |
| moduleName | string | 模块名 |
| type | number | 题型 |
| difficulty | number | 难度 |
| stem | string | 题干 |
| lastWrongAt | string | 最近错误时间（可选：从 practice_record 取） |

#### 1.5.2 随机重练（抽题）
- Method：`POST`
- Path：`/api/mistakes/random`
- Auth：是

请求参数（JSON Body）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| count | number | 否 | 默认 10 |
| moduleId | number | 否 | 可选：只在某模块错题中抽 |

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| questionIds | number[] | 抽到的题目ID |

#### 1.5.3 从错题本移除
- Method：`DELETE`
- Path：`/api/mistakes/questions/{questionId}`
- Auth：是

#### 1.5.4 获取错题详情（查看解析）
- Method：`GET`
- Path：`/api/mistakes/questions/{questionId}`
- Auth：是

Path 参数：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| questionId | number | 是 | 题目ID（需存在于当前用户错题本） |

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| questionId | number | 题目ID |
| moduleId | number | 模块ID |
| moduleName | string | 模块名 |
| type | number | 题型：1单选/2多选/3判断 |
| difficulty | number | 难度：1简单/2中等/3困难 |
| stem | string | 题干 |
| options | array | 选项数组（判断题也返回 T/F 两个选项） |
| correctAnswers | string[] | 正确答案 |
| explanations | string[] | 解析内容（用于“查看解析”弹窗） |
| tags | string[] | 相关知识点标签 |
| lastWrongAt | string | 最近错误时间 |
| lastWrongAnswers | string[] | 最近一次错误提交答案（可能为空） |

options 元素字段：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| key | string | 选项键（A/B/C/D/T/F） |
| text | string | 选项内容 |

错误码说明：
- `40401`：题目不在当前用户错题本中或题目不存在

---

### 1.6 AI 模拟面试（逐问式）

#### 1.6.1 上传简历文件并识别文本
- Method：`POST`
- Path：`/api/interviews/resume/parse`
- Auth：是
- Content-Type：`multipart/form-data`

表单字段：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| file | file | 是 | 简历文件，支持 `pdf/doc/docx` |

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| resumeFileId | string | 已上传文件ID（用于后续创建 session 传参） |
| fileName | string | 原始文件名 |
| fileSize | number | 文件大小（字节） |
| parseStatus | string | `SUCCESS`/`PARTIAL`/`FAILED` |
| extractedText | string | 识别出的简历文本（失败时可为空） |
| warnings | string[] | 识别告警（如“未识别到可用文本”） |

说明：
- 前端可将 `extractedText` 回填到“个人简历亮点”输入框供用户确认。
- 创建面试 Session 时建议优先传 `resumeFileId`，避免大段文本重复上传。

#### 1.6.2 创建面试 Session（开始面试）
- Method：`POST`
- Path：`/api/interviews/sessions`
- Auth：是

请求参数（JSON Body）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| jobTitle | string | 条件必填 | 综合模式必填；算法模式可不传（服务端会自动生成标题） |
| jdText | string | 条件必填 | 综合模式必填；算法模式可不传（服务端会自动补全考察目标） |
| resumeFileId | string | 否 | 简历文件ID（来自 `1.6.1`） |
| extractedResumeText | string | 否 | 识别后的简历文本（前端可编辑后传入） |
| resumeText | string | 否 | 个人简历亮点（可为空） |
| mode | string | 是 | 面试模式：`COMPREHENSIVE`/`ALGORITHM` |
| style | string | 是 | 面试官风格：`GUIDED`（循序渐进）/`PRESSURE`（压力面试） |
| algorithmDirection | string | 条件必填 | 算法模式必填。用户自定义方向（如：`二叉树、动态规划`），服务端据此自动生成流程 |

字段使用建议：
- `resumeFileId` 与 `extractedResumeText` 至少传一个；若都传，以 `extractedResumeText` 为准。
- `resumeText` 作为补充信息拼接进最终简历上下文。
- 算法模式建议传 `algorithmDirection`，可使用中文逗号分隔多个方向。

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| sessionId | number | 会话ID |
| sessionCode | string | 会话编码（用于页面展示，如 `IM-20260320-001`） |
| title | string | 会话标题（顶部标题展示） |
| mode | string | 当前模式：`COMPREHENSIVE`/`ALGORITHM` |
| status | string | `IN_PROGRESS` |
| welcomeText | string | 开场提示文案 |
| algoFlow | object | 算法追问链路配置（综合模式可为 `null`） |
| stageFlow | object | 阶段进度与时长预期（IM-07），综合与算法模式均返回 |
| firstMessage | object | 首条 AI 提问消息 |

stageFlow 字段（IM-07）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| steps | string[] | 阶段名。综合模式固定为「基础能力 / 项目经历 / 技术深挖 / 反问与总结」；算法模式等于追问链路 |
| turnStageMap | number[] | 第 N 轮对应第几个阶段（下标 0 对应第 1 轮），综合模式为 `[1,1,2,2,3,4]` |
| expectedTurns | number | 预计总轮次（综合 6，算法为链路步数） |
| minMinutes | number | 预计最短时长（综合 15，算法 20） |
| maxMinutes | number | 预计最长时长（综合 25，算法 35） |

algoFlow 字段：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| enabled | boolean | 是否启用算法追问链路 |
| steps | string[] | 服务端根据 `algorithmDirection` 动态生成的链路步骤 |
| currentStep | number | 当前步骤（从 1 开始） |

firstMessage 字段：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| messageId | number | 消息ID |
| role | string | `assistant` |
| kind | string | `QUESTION` |
| turnNo | number | 轮次编号（从 1 开始） |
| content | string | 文本内容 |
| createdAt | string | 时间 |

#### 1.6.3 获取会话信息
- Method：`GET`
- Path：`/api/interviews/sessions/{sessionId}`
- Auth：是

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| sessionId | number | 会话ID |
| sessionCode | string | 会话编码 |
| title | string | 标题（如“Java 后端开发实习生 - 模拟面试”） |
| mode | string | `COMPREHENSIVE`/`ALGORITHM` |
| style | string | `GUIDED`/`PRESSURE` |
| status | string | `IN_PROGRESS`/`FINISHED` |
| welcomeText | string | 顶部欢迎文案 |
| algoFlow | object | 算法追问链路状态（综合模式可为 `null`） |
| stageFlow | object | 阶段进度与时长预期（IM-07），字段同 1.6.2 |
| startedAt | string | 开始时间 |
| finishedAt | string | 结束时间（可为空） |
| contextIncomplete | boolean | `true` 表示简历/JD 上下文已丢失，需补录后才能继续作答（IM-03） |

#### 1.6.3.1 补录会话上下文（IM-03）
- Method：`POST`
- Path：`/api/interviews/sessions/{sessionId}/context`
- Auth：是

说明：
- 会话 `contextIncomplete=true` 时，作答接口（`/answer`、`/stream-answer`）返回 `409` 与「会话上下文不完整」，前端须先补录或新建，不得静默放行
- 已结束会话仅支持只读回放，补录会返回业务错误

请求参数（JSON Body）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| resumeText | string | 否 | 简历文本（与 jdText 至少填一项） |
| jdText | string | 否 | 岗位 JD |

响应参数（data）：同 `1.6.3` 会话详情。

#### 1.6.3.2 岗位能力覆盖清单（IM-08）
- Method：`GET`
- Path：`/api/interviews/sessions/{sessionId}/coverage`
- Auth：是

说明：
- 清单由 AI 根据 JD 与简历生成，**首次访问才触发生成**（避免每场面试都白花一次模型调用），因此首次返回 `PENDING`，前端约 3 秒后重取一次
- 简历与 JD 都缺失时直接返回 `EMPTY`，不调用模型
- 面试结束评估后，清单会带上本场的覆盖结果，报告页据此展示覆盖率

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| status | string | `PENDING` 生成中 / `READY` 可用 / `EMPTY` 无可用输入或生成失败 |
| items | object[] | 覆盖项列表，`PENDING` 时为空数组 |

items 字段：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| ability | string | 核心能力，如「高并发下单链路的压测与优化」 |
| expectedEvidence | string | 简历中的支撑证据；为空表示简历无对应内容 |
| covered | boolean \| null | 本场是否覆盖，未评估时为 `null` |
| turnNo | number \| null | 覆盖到该能力的轮次 |
| performance | string | 该能力上的表现小结 |
| fromResume | boolean | 是否有简历证据（false 表示 JD 要求但简历无支撑） |

#### 1.6.4 获取消息列表（用于恢复页面）
- Method：`GET`
- Path：`/api/interviews/sessions/{sessionId}/messages`
- Auth：是

Query 参数（可选）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| sinceId | number | 否 | 增量拉取：返回大于该 id 的消息 |
| limit | number | 否 | 拉取条数，默认 30 |

响应参数（data：list）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | number | 消息ID |
| role | string | `user`/`assistant`/`system` |
| kind | string | `QUESTION`/`ANSWER`/`ASSISTANT`/`SYSTEM` |
| turnNo | number | 轮次编号 |
| content | string | 主体内容 |
| contentFormat | string | 内容格式（当前固定 `MARKDOWN`） |
| reviewTitle | string | 兼容字段，当前通常为空 |
| reviewType | string \| null | 逐轮评价标签：`POSITIVE`/`NEUTRAL`/`IMPROVE`；`null` 表示**本轮未评定**（分类失败或降级回合），前端不得回退为「回答一般」 |
| degraded | boolean | `true` 表示该轮 AI 点评不可用（模板兜底），最终评估不计入该轮点评 |
| typing | boolean | 是否需要前端打字机效果（通常 AI 追问为 `true`） |
| createdAt | string | 时间 |

#### 1.6.4.1 查询单条消息的逐轮标签（增量刷新）
- Method：`GET`
- Path：`/api/interviews/sessions/{sessionId}/messages/{messageId}/review-type`
- Auth：是

说明：
- 流式接口 `done` 事件返回的 `reviewType` 为 `null` 时，标签由后端异步判定，前端用本接口做增量刷新，建议 1.5 秒间隔最多轮询 6 次
- 轮询结束仍为 `null` 时展示「本轮未评定」，不阻塞后续作答

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| messageId | number | 消息ID |
| reviewType | string \| null | `POSITIVE`/`NEUTRAL`/`IMPROVE`，未评定时为 `null` |
| pending | boolean | `true` 表示分类仍在进行，可继续短暂轮询 |

#### 1.6.5 提交回答（推进下一步）
- Method：`POST`
- Path：`/api/interviews/sessions/{sessionId}/answer`
- Auth：是

说明：
- 服务端会直接返回完整 AI 助手消息 `assistantMessage`（非流式）
- 若模型调用超时/异常，会使用服务端兜底策略返回可用内容，避免接口中断

请求参数（JSON Body）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| content | string | 是 | 用户回答文本 |
| turnNo | number | 是 | 当前回答对应轮次（用于幂等与乱序保护） |

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| assistantMessage | object | AI 助手消息（完整内容） |
| algoFlow | object | 算法追问链路最新进度（综合模式可为 `null`） |
| isFinished | boolean | 是否结束 |

assistantMessage 字段：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | number | 消息ID |
| role | string | `assistant` |
| kind | string | `ASSISTANT` |
| turnNo | number | 轮次编号 |
| content | string | 消息内容（完整文本） |
| contentFormat | string | 内容格式（当前固定 `MARKDOWN`） |
| typing | boolean | 是否使用打字机效果（非流式场景通常为 `false`） |
| createdAt | string | 时间 |

#### 1.6.6 结束面试
- Method：`POST`
- Path：`/api/interviews/sessions/{sessionId}/finish`
- Auth：是

请求参数（JSON Body，可选）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| reason | string | 否 | 结束原因 |

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| sessionId | number | 会话ID |
| status | string | `FINISHED` |
| finishedAt | string | 结束时间 |

#### 1.6.7 SSE 流式输出（可选增强）
- Method：`GET`
- Path：`/api/interviews/sessions/{sessionId}/stream`
- Auth：是（支持 header；前端 EventSource 场景可在 query 传 token）

Query 参数（可选）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| streamId | string | 否 | 推荐。来自 `1.6.5.data.stream.streamId`，按命名事件输出 |
| messageId | number | 否 | 兼容模式。指定消息ID，按原始 data 输出 |

说明：
- 若传 `streamId`：返回命名事件流，事件顺序为 `message_start -> delta* -> message_done -> done`
- 若传 `messageId` 或不传：返回原始 data 事件流（兼容模式）

返回：`text/event-stream`
- `streamId` 模式事件示例：
  - `event:message_start`
    `data:{"kind":"ASSISTANT","turnNo":2,"contentFormat":"MARKDOWN","messageId":90}`
  - `event:delta`
    `data:{"kind":"ASSISTANT","delta":"### 回答点评...","messageId":90}`
  - `event:message_done`
    `data:{"kind":"ASSISTANT","messageId":90}`
  - `event:done`
    `data:{"streamId":"...","finished":false}`
- `messageId` 兼容模式示例：
  - `data:{"id":"...","choices":[{"delta":{"content":"继续"},"index":0,"finish_reason":null}]}`
  - `data:[DONE]`

---

#### 1.6.7.1 生成/获取评估报告（IM-09 / IM-08）
- Method：`POST`
- Path：`/api/interviews/sessions/{sessionId}/evaluate`
- Auth：是

说明：
- 命中缓存直接返回；生成中返回 `202`（前端按 2s→8s 退避轮询，最长 90 秒）
- 降级回合（`degraded=true`）的点评不计入评估

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| totalScore | number | 总分 |
| summary / highlights / improvements / suggestion | string | 文字评价 |
| resumeAdvice | string | 简历优化建议 |
| dimensions | object[] | 维度分 |
| coveragePlan | object[] | 岗位能力覆盖结果（IM-08），无清单时为空数组 |
| coverageRate | number \| null | 覆盖率（已覆盖项 / 总项 × 100）；无清单时为 `null` |

dimensions 字段：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| name | string | 维度名 |
| score | number \| null | 维度分；**证据不足时为 `null`，不得补 0** |
| maxScore | number | 满分 |
| comment | string | 点评 |
| evidence | object[] | 证据锚点（IM-09），最多 2 条 |
| evidenceInsufficient | boolean | `true` 表示对话中找不到支撑证据，此时 `score` 必为 `null` |

evidence 字段：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| turnNo | number | 轮次，与消息 `turnNo` 一致，前端据此定位回答 |
| quote | string | 候选人回答中的逐字片段 |

> 前端展示约定：`evidenceInsufficient=true` 时展示「证据不足，未给分」，进度条置空，不得按 0 分渲染。

### 1.6.8 简历优化（异步任务）

#### 提交异步分析
- Method：`POST`
- Path：`/api/interviews/resume/optimize-async`
- Auth：是
- 说明：先校验并扣减额度，再落库 `PROCESSING`；**分析失败或超时（30 分钟无终态）会退还额度**，同一 `taskId` 只退还一次

请求参数（JSON Body）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| resumeText | string | 是 | 简历文本，为空时直接返回 400 且不消耗额度 |
| jobDescription | string | 否 | 目标岗位 JD |
| resumeName | string | 否 | 简历版本名称（RS-05），最长 64 字；留空由后端按目标岗位 + 时间生成 |
| targetJob | string | 否 | 目标岗位（RS-05），用于多份简历区分与对比 |

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| taskId | string | 任务 ID，用于轮询结果 |

#### 查询任务结果
- Method：`GET`
- Path：`/api/interviews/resume/optimize-result/{taskId}`
- Auth：是
- 说明：按 `task_id + user_id` 精确查询。`NOT_FOUND` 为终态，前端应立即停止轮询并提示「任务不存在或已过期」

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| status | string | `PROCESSING` / `DONE` / `FAILED` / `NOT_FOUND` |
| result | object | 分析结果（`DONE` 时返回） |
| errorMessage | string | 失败原因 |
| resumeText | string | 简历原文 |
| jobDescription | string | JD |
| taskId | string | 任务 ID |

#### 查询最近一次分析
- Method：`GET`
- Path：`/api/interviews/resume/optimize-latest`
- Auth：是
- 说明：响应字段同上，`taskId` 供前端刷新页面后精确恢复轮询

#### 查询剩余次数
- Method：`GET`
- Path：`/api/interviews/resume/quota`
- Auth：是

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| baseRemaining | number | 每日基础额度剩余（进度点只表达这部分） |
| extraRemaining | number | 管理员赠送额度剩余 |
| totalRemaining | number | 总剩余 = base + extra（主文案展示） |
| remainingResumeOptimizations | number | 兼容字段，等于 `totalRemaining` |
| maxResumeOptimizations | number | 每日基础上限，用于进度点刻度 |

> 口径说明（RS-03）：赠送额度只体现在 `extraRemaining`，不得与 `maxResumeOptimizations` 组成「10/5」这类越界比例。

#### 逐段建议结构（RS-04）
`result.sectionAdvice[]` 字段：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| sectionName | string | 模块名（教育背景 / 项目经历 …） |
| originalSummary | string | 原文一句话概括 |
| originalText | string | 该模块原文（未采纳时的回退内容） |
| rewrittenText | string | 改写后的完整段落（可编辑、可导出） |
| suggestion | string | 本次改写的说明 |

| needsSupplement | boolean | 原文与改写稿都缺少量化结果（RS-07），前端应提示「待补充」 |
| supplementHint | string | 该模块建议补充的具体指标 |

> 约束：`rewrittenText` 只允许重组/精简/强化表达，不得编造原文不存在的数字、公司、技术或时间；原文无量化结果时不得编百分比，应输出「【待补充：建议填写 XX 指标】」。前端对新增数字标记「需核实」，对 `needsSupplement=true` 标记「待补充指标」。

#### JD 结构化要求清单（RS-06）
`result.jdRequirements[]` 字段（未提供 JD 时为空数组）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| requirement | string | JD 中的原始要求 |
| evidence | string | 简历中支撑该要求的原文片段；为空表示无支撑 |
| status | string \| null | `已具备` / `表达不足` / `缺失`；模型给出无法归类的说法时为 `null`，前端不展示状态标签 |
| action | string | 下一步具体动作 |

#### 简历历史版本（RS-05）
- Method：`GET`
- Path：`/api/interviews/resume/optimize-history`
- Auth：是

Query 参数：`limit`（默认 20，上限 50）

响应参数（data：list，按时间倒序，仅返回 `DONE` 的记录）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| taskId | string | 任务 ID |
| resumeName | string | 版本名称；存量数据为空时由后端按「目标岗位 · MM-dd」兜底生成 |
| targetJob | string \| null | 目标岗位 |
| status | string | 固定 `DONE` |
| overallScore | number | 总分 |
| summary | string | 总体评价 |
| dimensions | object[] | 维度分，用于两次优化的维度对比 |
| createdAt | string | 创建时间 |

#### 面试报告列表（统计口径 IM-04）
- Method：`GET`
- Path：`/api/interviews/reports`
- Auth：是

Query 参数：`page`、`size`、`mode`（`COMPREHENSIVE`/`ALGORITHM`）

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| list | array | 当前页记录 |
| page / size / total | number | 分页信息 |
| scoredCount | number | 当前筛选条件下**已评估**场次（平均分分母） |
| avgScore | number | 当前筛选条件下**全量**平均分 |
| maxScore | number | 当前筛选条件下**全量**最高分 |

> `avgScore` / `maxScore` 由 SQL 全量聚合，与分页无关；前端不得对当前页自行求平均。

---

### 1.7 埋点上报（COM-01）

- Method：`POST`
- Path：`/api/analytics/events`
- Auth：是

说明：
- 前端批量上报，单批最多 20 条；服务端按白名单过滤，未登记事件直接丢弃且不报错
- 埋点写入失败只记日志，不影响任何业务接口
- **禁止携带简历正文、回答正文等个人内容**，`props` 只放数值或短枚举

请求参数（JSON Body）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| events | object[] | 是 | 事件数组 |
| events[].eventName | string | 是 | 事件名，见下表 |
| events[].sessionKey | string | 否 | 会话ID或任务ID，用于按场次去重 |
| events[].props | object | 否 | 属性，序列化后超过 1024 字符会被截断 |
| events[].clientTs | number | 否 | 客户端毫秒时间戳 |

已登记事件：
| 场景 | 事件名 | 关键 props |
| --- | --- | --- |
| 面试 | `interview_session_created` | `mode` |
| 面试 | `interview_turn_submitted` | `turnNo`、`degraded` |
| 面试 | `interview_finished` | `turnNo`、`manual` |
| 面试 | `interview_eval_attempt` / `interview_eval_success` / `interview_eval_failed` | 失败带 `code` |
| 面试 | `interview_stream_recovered` | `turnNo` |
| 简历 | `resume_parse_success` / `resume_parse_partial` / `resume_parse_failed` | `textLength` |
| 简历 | `resume_submitted` | `hasJd` |
| 简历 | `resume_completed` | `score`、`sections` |
| 简历 | `resume_failed` | — |
| 简历 | `resume_advice_shown` | `sections` |
| 简历 | `resume_section_adopted` | `sections`（单段固定 1） |
| 简历 | `resume_exported` | `type`（`md`/`txt`/`clipboard`）、`adopted` |

---

## 2. 管理员端接口（Admin）

> 规则：所有管理员接口均在 `/api/admin/**`，且要求 `im_user.role=ADMIN`。

### 2.1 用户管理

#### 2.1.0 管理员注册
- Method：`POST`
- Path：`/api/admin/auth/register`
- Auth：否

请求参数（JSON Body）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| username | string | 是 | 用户名（唯一） |
| email | string | 是 | 邮箱（唯一） |
| password | string | 是 | 明文密码（后端会做哈希存储） |

说明：
- 请求参数与 `1.1.1 注册` 一致。
- 服务端创建用户时强制写入 `role=ADMIN`，忽略前端任何角色字段。

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| userId | number | 用户ID |

#### 2.1.1 用户列表（分页/搜索）
- Method：`GET`
- Path：`/api/admin/users`
- Auth：是（ADMIN）

Query 参数：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| keyword | string | 否 | 按用户名/邮箱模糊搜索 |
| role | string | 否 | `USER`/`ADMIN` |
| status | number | 否 | 0正常/1禁用 |
| page | number | 是 | 页码 |
| size | number | 是 | 每页条数 |

响应参数（data.list 元素）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | number | 用户ID |
| username | string | 用户名 |
| email | string | 邮箱 |
| role | string | 角色 |
| status | number | 状态 |
| createdAt | string | 注册时间 |

响应参数（data）补充：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| list | array | 当前页用户列表 |
| page | number | 当前页码 |
| size | number | 每页条数 |
| total | number | 总记录数 |

#### 2.1.2 禁用/启用用户
- Method：`PATCH`
- Path：`/api/admin/users/{userId}/status`
- Auth：是（ADMIN）

请求参数（JSON Body）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| status | number | 是 | 0正常/1禁用 |

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| userId | number | 用户ID |
| status | number | 更新后的状态 |

---

### 2.2 题库管理（模块 + 题目）

#### 2.2.1 模块列表
- Method：`GET`
- Path：`/api/admin/modules`
- Auth：是（ADMIN）

Query 参数：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| categoryName | string | 否 | 分类名筛选 |
| status | number | 否 | 0启用/1停用 |

响应（data.list 元素）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | number | 模块ID |
| categoryName | string | 分类名 |
| name | string | 模块名 |
| status | number | 状态 |
| sort | number | 排序 |

#### 2.2.2 新增/编辑模块
- Method：`POST`（新增） / `PUT`（编辑）
- Path：`/api/admin/modules` / `/api/admin/modules/{moduleId}`
- Auth：是（ADMIN）

请求参数（JSON Body）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| categoryName | string | 是 | 分类名 |
| name | string | 是 | 模块名 |
| description | string | 否 | 描述 |
| sort | number | 否 | 排序 |
| status | number | 否 | 0启用/1停用 |

#### 2.2.3 题目列表（题库管理页）
- Method：`GET`
- Path：`/api/admin/questions`
- Auth：是（ADMIN）

Query 参数：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| keyword | string | 否 | 题干搜索 |
| moduleId | number | 否 | 模块筛选 |
| type | number | 否 | 1单选/2多选/3判断 |
| difficulty | number | 否 | 1简单/2中等/3困难 |
| status | number | 否 | 0上架/1下架 |
| page | number | 是 | 页码 |
| size | number | 是 | 每页条数 |

响应（data.list 元素）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | number | 题目ID |
| stem | string | 题干（可截断） |
| type | number | 类型 |
| difficulty | number | 难度 |
| moduleId | number | 模块ID |
| moduleName | string | 模块名 |
| status | number | 上下架 |
| updatedAt | string | 更新时间 |

响应参数（data）补充：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| list | array | 当前页题目列表 |
| page | number | 当前页码 |
| size | number | 每页条数 |
| total | number | 总记录数 |

#### 2.2.4 获取题目详情（用于编辑页）
- Method：`GET`
- Path：`/api/admin/questions/{questionId}`
- Auth：是（ADMIN）

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | number | 题目ID |
| moduleId | number | 模块ID |
| type | number | 题型 |
| difficulty | number | 难度 |
| stem | string | 题干 |
| analysis | string | 解析 |
| tags | string | 逗号分隔标签 |
| status | number | 0上架/1下架 |
| options | array | 选项列表（含正确标记） |

options 元素：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| key | string | A/B/C/D 或 T/F |
| text | string | 选项内容 |
| correct | boolean | 是否正确 |
| sort | number | 排序 |

#### 2.2.5 新增题目
- Method：`POST`
- Path：`/api/admin/questions`
- Auth：是（ADMIN）

请求参数（JSON Body）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| moduleId | number | 是 | 模块ID |
| type | number | 是 | 1单选/2多选/3判断 |
| difficulty | number | 是 | 1简单/2中等/3困难 |
| stem | string | 是 | 题干 |
| analysis | string | 否 | 解析 |
| tags | string | 否 | 逗号分隔标签 |
| status | number | 否 | 0上架/1下架 |
| options | array | 是 | 选项列表 |

options 元素：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| key | string | 是 | A/B/C/D 或 T/F |
| text | string | 否 | 判断题可为空 |
| correct | boolean | 是 | 是否正确 |
| sort | number | 否 | 排序 |

#### 2.2.6 编辑题目
- Method：`PUT`
- Path：`/api/admin/questions/{questionId}`
- Auth：是（ADMIN）

请求参数：同 2.2.5（不含 id）

#### 2.2.7 删除题目
- Method：`DELETE`
- Path：`/api/admin/questions/{questionId}`
- Auth：是（ADMIN）

说明：删除建议为软删除；若暂不做软删除，可直接物理删除并级联删除选项。

#### 2.2.8 上下架题目
- Method：`PATCH`
- Path：`/api/admin/questions/{questionId}/status`
- Auth：是（ADMIN）

请求参数（JSON Body）：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| status | number | 是 | 0上架/1下架 |

---

### 2.3 题目导入（统一 Markdown）

#### 2.3.0 导入格式约定
- 导入文件统一为 Markdown（`.md`）
- 编码统一 UTF-8
- 页面按钮“下载导入模板”对应 Markdown 模板，不使用 Excel
- 导入流程固定为：上传后直接解析并落库

#### 2.3.1 上传并直接导入
- Method：`POST`
- Path：`/api/admin/questions/import`
- Auth：是（ADMIN）
- Content-Type：`multipart/form-data`

表单字段：
| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| file | file | 是 | Markdown 文件（.md） |

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| total | number | 文件中解析出的题目总数 |
| successCount | number | 成功导入数量 |
| failedCount | number | 失败数量 |
| failedItems | array | 导入失败明细（可为空） |

failedItems 元素字段：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| index | number | 文件中的题目序号 |
| stem | string | 题干（截断） |
| reason | string | 失败原因 |

幂等策略建议：
- 以 `moduleId + stem + type` 作为业务去重键；命中则更新题目与选项，不重复新增。
- 可选支持请求头 `Idempotency-Key`，相同 key 在短时间内重复提交直接返回上次导入结果。
- 同一文件重复导入时，`successCount` 统计“新增 + 更新”总数，避免前端误判为导入失败。

---

### 2.4 核心指标（COM-01）

#### 2.4.1 指标汇总
- Method：`GET`
- Path：`/api/admin/analytics/summary`
- Auth：是（ADMIN）

Query 参数：`days`（默认 7，上限 90）

响应参数（data）：
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| rangeDays | number | 统计窗口天数 |
| interviewCreated / interviewFinished | number | 按 `sessionKey` 去重的会话数 |
| interviewCompletionRate | number \| null | 完成率（%），分母为 0 时 `null` |
| evalAttempts / evalSuccess | number | 评估请求与成功次数 |
| reportSuccessRate | number \| null | 报告成功率（%） |
| resumeSubmitted / resumeCompleted | number | 简历提交与完成次数 |
| resumeSuccessRate | number \| null | 简历分析成功率（%） |
| adviceShownSections / adviceAdoptedSections | number | 展示与采纳的段落数 |
| adviceAdoptionRate | number \| null | 建议采纳率（%） |

> 口径：分母为 0 时返回 `null`，前端展示「—」，不得显示 0% 以免被读成「全部失败」。采纳数只统计「从未采纳变为采纳」，重复点击不重复计。

---

## 3. 附：数据口径说明（便于前后端一致）

- 错题本集合：以 Redis Set 为准（`user:mistakes:{userId}`）；列表接口需要再查 MySQL 题目详情补齐展示字段
- 连续打卡：以 Redis Bitmap 为准；`im_checkin_day` 用于留存与补偿
- 正确率：以 `im_practice_record` 为准（可按时间范围扩展）
