# 二、真正值得学习的是：多个 AI Agent 如何协作？

这部分我想重点展开。

很多人使用 AI 开发项目，实际上还是：

一个人 + 一个 AI。

即使同时打开三个 AI 对话窗口，也不代表真正实现了协同开发。

真正的多 Agent 协作，需要解决几个问题：

1. Agent 如何知道项目整体情况？
2. 不同 Agent 如何知道自己负责什么？
3. 如何避免多个 Agent 修改相同代码？
4. Agent 之间如何传递开发结果？
5. 如何判断其他 Agent 的工作是否合格？

我总结了几种值得采用的协作模式。

## 1. 主 Agent + 专业 Agent

这是我最推荐你采用的模式。

可以理解为一个小型研发团队：

角色划分：

| Agent                 | 职责                                   | 是否直接修改代码 |
| --------------------- | -------------------------------------- | ---------------- |
| 主 Agent（Tech Lead） | 统筹任务、分配工作、协调依赖、验收结果 | 视任务需要       |
| 产品 Agent            | 需求分析、功能设计、用户体验分析       | 否               |
| 架构 Agent            | 技术方案、架构审查、接口设计           | 原则上否         |
| 后端 Agent            | 后端业务、接口、数据库                 | 是               |
| 前端 Agent            | 页面、交互、接口对接                   | 是               |
| 测试 Agent            | 测试用例、功能测试、回归测试           | 原则上否         |
| Review Agent          | 代码审查、规范检查、风险排查           | 原则上否         |

注意，这些并不是说必须同时运行七个 AI。

而是将工作职责明确区分。

例如，你要开发一个简历优化功能。

主 Agent 首先分析需求，然后：

1. 产品 Agent 分析功能需求和交互。
2. 架构 Agent 分析现有系统，确定技术方案。
3. 主 Agent 整理开发任务。
4. 后端 Agent 和前端 Agent 分别开发。
5. 测试 Agent 编写测试用例并验证。
6. Review Agent 检查代码质量。
7. 主 Agent 汇总结果，进行最终验收。

这样可以避免一个 Agent 同时承担产品设计、架构设计、开发、测试和验收，导致职责混乱。

------

## 2. 不同 Agent 必须有明确的任务边界

这是多 Agent 协作中非常重要的一点。

假设你让两个 Agent 同时修改简历优化模块。

Agent A：

- 修改简历解析接口。
- 修改简历分析 Service。
- 修改相关 DTO。

Agent B：

- 修改简历优化页面。
- 修改前端 API。
- 修改页面交互。

这两个任务相对独立。

但是如果你让两个 Agent 同时修改同一个 Service，可能出现：

- 一个 Agent 修改了方法签名。
- 另一个 Agent 仍然按照旧方法调用。
- 一个 Agent 删除了某个字段。
- 另一个 Agent 又把这个字段加回来。

最后就会出现大量代码冲突。

所以，企业级协作需要有明确的任务边界。

我建议每一个开发任务都明确以下信息：

| 项目       | 内容                       |
| ---------- | -------------------------- |
| 任务编号   | TASK-001                   |
| 任务名称   | 简历优化接口开发           |
| 负责 Agent | Backend Agent              |
| 修改范围   | backend/src/...            |
| 禁止修改   | frontend、数据库公共配置   |
| 前置依赖   | 接口设计文档               |
| 交付内容   | 接口代码、单元测试         |
| 验收标准   | 接口符合设计文档，测试通过 |

尤其是**修改范围和禁止修改范围**。

这两个内容可以大幅降低多 Agent 协作的混乱程度。

------

## 3. 使用 Git Worktree 实现真正的并行开发

这是一个我特别建议你学习的技术。

很多人虽然会使用多个 Agent，但都是让它们在同一个项目目录下工作。

这其实存在很大的风险。

例如：

```
项目目录/
    backend/
    frontend/
    docs/
```

Agent A 和 Agent B 同时修改这个目录。

它们虽然在不同对话窗口，但是操作的是同一份文件。

如果修改范围发生重叠，就可能互相覆盖代码。

比较规范的做法是使用 Git Worktree。

例如：

```
项目主仓库
│
├── main 分支
│
├── Worktree A
│   └── backend 开发
│
├── Worktree B
│   └── frontend 开发
│
└── Worktree C
    └── 测试与修复
```

每个 Worktree 都有独立的工作目录和 Git 分支。

它们可以同时工作，不会直接覆盖其他 Worktree 的文件。

开发完成后：

```
Agent A → backend-feature 分支
Agent B → frontend-feature 分支
Agent C → test-feature 分支

          ↓

       Pull Request

          ↓

       Code Review

          ↓

       合并到主分支
```

当然，前后端并行开发还需要提前约定接口契约，否则即使代码没有冲突，最终也可能无法正常对接。

Anthropic 和 OpenAI 都在公开的开发实践中介绍了通过 Worktree 隔离并行任务的方式。

参考：[Claude Code：How Claude Code works](https://code.claude.com/docs/en/how-claude-code-works?_rsc=1tg4o&utm_source=chatgpt.com)

**我的建议：你以后只要开始同时使用两个以上 Agent 修改代码，就应该考虑 Worktree。**

------

# 三、企业项目的目录结构和文档体系是什么样的？

现在回到你最开始提出的问题。

你现在的结构大致是：

```
项目根目录/
│
├── agent.md
│
├── code/
│   ├── backend/
│   └── front/
│
└── docs/
    ├── 产品文档/
    ├── 开发文档/
    ├── 测试文档/
    └── 其他文档/
```

我先说结论：

**你的目录结构没有明显问题，甚至已经具备了不错的基础。**

但是，如果按照更加成熟的 AI 协同开发模式，我认为还可以进一步优化。

## 1. 推荐的项目根目录

我建议你采用下面这种结构：

```
项目根目录/
│
├── README.md
├── AGENTS.md
│
├── .github/
│   ├── workflows/
│   │   ├── backend-ci.yml
│   │   └── frontend-ci.yml
│   │
│   ├── instructions/
│   │   ├── backend.instructions.md
│   │   └── frontend.instructions.md
│   │
│   ├── PULL_REQUEST_TEMPLATE.md
│   └── CODEOWNERS
│
├── code/
│   ├── backend/
│   │   └── AGENTS.md
│   │
│   └── frontend/
│       └── AGENTS.md
│
├── docs/
│   │
│   ├── 00-project/
│   │   ├── project-overview.md
│   │   └── project-roadmap.md
│   │
│   ├── 01-product/
│   │   ├── requirements/
│   │   └── product-design/
│   │
│   ├── 02-architecture/
│   │   ├── system-architecture.md
│   │   ├── database-design.md
│   │   ├── api-design.md
│   │   └── decisions/
│   │
│   ├── 03-development/
│   │   ├── development-workflow.md
│   │   ├── coding-standards.md
│   │   └── agent-collaboration.md
│   │
│   ├── 04-planning/
│   │   ├── roadmap/
│   │   └── versions/
│   │
│   ├── 05-testing/
│   │   ├── test-strategy.md
│   │   ├── test-cases/
│   │   └── test-reports/
│   │
│   ├── 06-release/
│   │   ├── changelog.md
│   │   └── deployment-guide.md
│   │
│   └── INDEX.md
│
└── scripts/
    ├── build/
    ├── test/
    └── deployment/
```

这只是推荐结构，不是要求你立即照搬。

你现在的 `code/backend`、`code/front` 完全可以保留，不需要为了追求所谓的大厂规范而移动现有代码。

真正需要调整的是文档职责和开发流程。

## 2. 最重要的是 AGENTS.md

我建议你重点研究一下这个文件。

目前不同 AI 编程工具有各自的项目规则文件：

| 工具           | 常见规则文件                    |
| -------------- | ------------------------------- |
| OpenAI Codex   | AGENTS.md                       |
| Claude Code    | CLAUDE.md                       |
| GitHub Copilot | .github/copilot-instructions.md |

其中，Codex 官方明确支持通过 `AGENTS.md` 提供项目级开发规范，还支持在子目录中设置不同的规则。

Claude Code 也支持读取项目中的 `AGENTS.md`。

参考：

- [Codex：AGENTS.md 配置指南](https://learn.chatgpt.com/docs/agent-configuration/agents-md?trk=article-ssr-frontend-pulse_little-text-block&utm_source=chatgpt.com)
- [Claude Code：项目配置与工作机制](https://code.claude.com/docs/en/how-claude-code-works?_rsc=1tg4o&utm_source=chatgpt.com)
- [GitHub Copilot：代码审查自定义规则](https://docs.github.com/en/enterprise-cloud@latest/copilot/how-tos/use-copilot-agents/use-code-review?utm_source=chatgpt.com)

我建议你将原来的 `agent.md` 统一为 `AGENTS.md`，尤其要注意大小写。

它应该只承担一项核心职责：

**告诉 AI 如何在这个项目中工作。**

例如：

```
# AGENTS.md

## 1. 项目基本信息

- 项目名称
- 项目目标
- 技术栈
- 项目目录结构

## 2. 核心开发规范

- 禁止擅自修改系统架构
- 禁止擅自引入新依赖
- 禁止修改无关模块
- 修改前必须理解现有实现
- 优先复用现有业务逻辑

## 3. 开发流程

1. 阅读相关文档
2. 分析现有代码
3. 制定实施计划
4. 等待必要的审批
5. 开始开发
6. 执行测试
7. 更新文档
8. 提交开发报告

## 4. 测试要求

- 单元测试
- 集成测试
- 接口测试
- 前端构建
- 回归测试

## 5. 文档管理

- 文档必须放在指定目录
- 修改功能必须同步更新相关文档
- 禁止随意创建重复文档

## 6. 安全规范

- 禁止泄露密钥
- 禁止未经授权操作生产环境
- 禁止未经授权执行数据库变更
```

这里有个很重要的设计原则：

**AGENTS.md 不应该变成一本几百页的开发手册。**

它应该是一个入口和规则索引。

具体的开发规范、架构设计、测试流程，放在 `docs/` 中，需要时再让 Agent 阅读。

Anthropic 也特别强调，长期加载的项目指令应保持精简，避免无关上下文影响 Agent 的工作效率。[Anthropic](https://www.anthropic.com/research/claude-code-best-practices)

------

# 四、比目录结构更重要的是：建立标准化开发流程

这一部分是我认为你最应该学习的。

一个项目可以有非常漂亮的目录结构，但如果开发过程没有规范，最终还是会混乱。

我建议你建立下面这套流程。

## 阶段一：需求分析（Requirement）

由产品负责人或者产品 Agent 负责。

每一个功能必须先明确：

- 为什么要开发？
- 解决什么问题？
- 涉及哪些模块？
- 有哪些功能需求？
- 有哪些非功能需求？
- 哪些内容暂时不开发？
- 最终如何验收？

输出：

```
需求文档
功能清单
验收标准
```

不允许 Agent 看完一句话就直接开始修改代码。

## 阶段二：技术设计（Technical Design）

由架构 Agent 负责。

它需要阅读现有代码，然后分析：

1. 当前系统架构。
2. 相关模块的实现方式。
3. 数据库是否需要调整。
4. API 是否需要调整。
5. 前后端分别需要修改什么。
6. 是否存在兼容性问题。
7. 是否存在技术风险。

输出：

```
技术设计文档
数据库变更方案
API 接口设计
前后端修改清单
```

这里必须有人工审核。

因为 AI 可能提出看起来合理，但与现有系统架构不兼容的方案。

## 阶段三：任务拆分（Task Breakdown）

主 Agent 根据技术设计文档拆分任务。

例如：

```
V1.3 简历优化模块

TASK-001：优化简历解析逻辑
TASK-002：新增简历评分规则
TASK-003：新增优化建议接口
TASK-004：实现前端优化页面
TASK-005：实现优化历史记录
TASK-006：编写单元测试
TASK-007：执行全站回归测试
```

每个任务都需要明确：

- 任务负责人。
- 任务目标。
- 修改范围。
- 前置依赖。
- 验收标准。
- 交付物。

然后才开始分配给不同 Agent。

## 阶段四：并行开发（Implementation）

不同 Agent 在独立分支或 Worktree 中工作。

例如：

| Agent          | 任务               | 分支                    |
| -------------- | ------------------ | ----------------------- |
| Backend Agent  | TASK-001、002、003 | feature/backend-resume  |
| Frontend Agent | TASK-004、005      | feature/frontend-resume |
| Test Agent     | TASK-006           | feature/resume-tests    |

这里有个前提：

前后端必须先明确 API 契约，避免各自按照不同的理解开发。

开发过程中，每个 Agent 都必须：

- 阅读项目规范。
- 阅读相关技术文档。
- 遵守任务修改范围。
- 不随意修改其他模块。
- 完成后执行测试。
- 提交开发结果。

## 阶段五：代码审查（Code Review）

这一阶段不能省略。

我建议至少进行两轮审查。

**第一轮：AI Review**

检查：

- 是否符合需求。
- 是否违反架构规范。
- 是否存在逻辑错误。
- 是否存在重复代码。
- 是否存在安全问题。
- 是否影响其他模块。
- 是否存在数据库兼容性问题。

**第二轮：人工 Review**

由你或者主 Agent 负责。

重点检查：

- 设计是否合理。
- 业务逻辑是否正确。
- 是否存在过度设计。
- 是否符合长期维护要求。

AI 审查通过，不代表代码可以直接合并。

OpenAI 的公开工程指南也明确强调，AI 可以承担初步审查，但工程师仍然负责最终审核和合并。[OpenAI](https://cdn.openai.com/business-guides-and-resources/building-an-ai-native-engineering-team.pdf#page=17)

## 阶段六：测试验收（QA）

测试 Agent 不应该只是简单地执行一下测试命令。

它需要根据需求文档和验收标准，验证：

| 测试类型 | 主要内容                     |
| -------- | ---------------------------- |
| 单元测试 | 方法、组件、业务逻辑         |
| 集成测试 | 前后端、数据库、第三方服务   |
| 接口测试 | 请求参数、响应数据、异常处理 |
| E2E 测试 | 完整用户操作流程             |
| 回归测试 | 原有功能是否受到影响         |
| UI 测试  | 页面布局、交互、响应式表现   |
| 安全测试 | 权限、参数校验、敏感数据     |

最终输出测试报告。

如果发现问题：

```
测试发现问题
    ↓
生成 Bug 清单
    ↓
分配给对应 Agent
    ↓
修复问题
    ↓
重新测试
    ↓
回归验证
    ↓
最终验收
```

## 阶段七：版本交付（Release）

最后需要形成完整的版本交付记录：

```
V1.3
├── 需求文档
├── 技术设计文档
├── 开发任务清单
├── 开发记录
├── Code Review 报告
├── 测试报告
├── Bug 修复记录
└── 版本更新日志
```

这就形成了一个可以追溯的研发过程。

------

# 五、还有一个很重要的问题：如何保证 AI 开发质量？

这里我想特别提到 Google 的 DORA 研究。

DORA 在 2025 年发布了《State of AI-assisted Software Development》。

这项研究收集了全球近 5000 名技术从业者的数据。

其中有一个非常重要的结论：

**AI 是放大器，它会放大一个组织原本的优势，也会放大原本存在的问题。**

也就是说：

- 规范的团队使用 AI，可能获得更高的研发效率。
- 混乱的团队使用 AI，也可能更快地产生混乱。
- 没有测试体系，AI 生成的代码越多，潜在问题可能越多。
- 没有明确的架构约束，多个 Agent 可能不断引入不一致的设计。

资料：[DORA 2025 State of AI-assisted Software Development](https://dora.dev/research/2025/dora-report/?trk=article-ssr-frontend-pulse_publishing-image-block&utm_source=chatgpt.com)

所以，我建议你建立几个质量保障机制。

| 机制           | 作用                      | 优先级 |
| -------------- | ------------------------- | ------ |
| 代码规范       | 保证代码风格统一          | P0     |
| 架构约束       | 防止 AI 随意修改架构      | P0     |
| 自动化测试     | 验证功能正确性            | P0     |
| Git 分支管理   | 隔离不同 Agent 的开发     | P0     |
| PR 审查        | 控制代码合并质量          | P0     |
| CI/CD          | 自动执行构建和测试        | P1     |
| 代码覆盖率     | 了解测试覆盖情况          | P1     |
| 自动化安全扫描 | 检查依赖和代码风险        | P1     |
| Agent 评估机制 | 评估不同 Agent 的交付质量 | P2     |

这里我特别建议你研究 GitHub Actions。


---

> **恢复说明（2026-12-14）**。本文件在 F 盘文件系统损坏中尾部丢失（约 4.3 KB 含 NUL 与非法字节，
> 原件已备份至 `logs/agent架构设计文档.md.corrupted-20261214.bin`）。以上为可正常读取的完整部分，
> 其后内容不可恢复；如需补齐，请从事先的备份或聊天记录重新整理，不要照抄旧摘要。
