# 面试达人 · AI 模型管理设计与接口契约

日期：2026-12-21｜任务：M07-AI-01（建议作为后台管理独立专项，不占用未确认的全站版本号）｜状态：方案待确认、未开发
优先级 P1；安全与兼容性为发布阻断项。个人串行估算 6–8 工作日（含联调、测试），双 Agent 可并行部分工作；不承诺固定上线日期。

## 1. 目标与现状

管理员添加渠道、替换 Key、查询当前可用模型、测试、绑定业务和恢复旧配置，后续不用修改代码或重启服务。通过标准：隔离环境中改变一项业务配置后，新请求确实使用新渠道/模型/Key，另一项保持原配置；失败时旧配置持续工作，且现有核心业务回归通过。

已只读核对：
- Backend/src/main/java/com/interviewmaster/backend/service/DeepSeekService.java 通过 @Value 固定 base-url/api-key/model/timeout/retry；内部同时有 chat、chatJson、streamRawCompletion。InterviewService 调用其预检、开场、追问、流式、提示、报告、反问、参考答法、简历优化；AdminService 调用 generateQuestions。
- DeepSeekService 当前简历要求 JSON response_format、max_tokens=32768，常规非流式 8192；已有 finish_reason=length 拒绝截断、重试、AiUsageService scope 统计、不返回 reasoning_content 等行为必须保留。流式 30 秒超时及实际估算逻辑要回归；现有 raw SSE 正文日志需要在本次接入范围内删除/改为元数据日志。InterviewService 中厂商特定日志/错误提示需动态化。
- ZhipuService 在 @PostConstruct 固定初始化 util/AIClient，负责题目审核。只更新数据库不会改变已初始化客户端，需替换其取配置方式。不得仅实现 CRUD。
- AdminController 和 SaTokenConfigure 已保护 /api/admin/**，ADMIN 角色校验；前端 routes/admin.ts、components/layout/adminNav.ts、api/client、api/modules/admin.ts 可复用。现有工作区有其他未提交改动，禁止重置或覆盖。
- 此次不改用户端、评分/额度、业务提示词、模型自动选优、渠道轮询、多租户、计费购买、向量/图像/语音能力。V1 仅 OpenAI-compatible Chat Completions 文本，其他协议显示不支持。

## 2. 产品信息架构

后台新增「AI 模型管理」(/admin/ai-models)，沿用现有浅色、玫瑰红、卡片和管理布局。四个页签：
1. 业务配置（默认）：表格展示功能、实际生效渠道/模型、来源(环境/后台)、验证状态、最近变更及「更换」「恢复」；顶部只展示实用的当前配置数/异常项。默认可一键给四个非审核功能选择同一个模型，但提交仍须明确列出影响及原子操作；本期可先逐项绑定，不实现批量。
2. 服务渠道：厂商/渠道名、官方/中转/套餐、Base URL、Key 已配置/未配置(末四位可选)、可用状态、更新时间、启停及编辑。预设厂商入口+自定义渠道，可同厂商多账号。新增/编辑抽屉：名称、模板、URL、Key（仅写入、可显示本次尚未提交的输入）、套餐版本/用途许可、目录方式、保存；先保存候选，测试后绑定。已绑定配置的 URL/Key 不允许直接覆盖；通过复制渠道版本保存、测试、切换完成轮换，旧版本保留供回退。编辑普通名称不改变鉴权。
3. 模型目录：选择渠道后首次进入发起实时同步（短缓存有效则明确显示）；支持名称/ID 搜索、刷新、能力过滤、添加手工 ID、测试。表格显示实际 modelId、显示名、来源、最后获取时间、上下文/输出上限（未知显示未知）、流式/JSON能力及验证结果。模型 ID 不能从显示名猜测。列表发现不表示账号能调用；测试才校验。上游失败时保留最后成功快照并醒目标记过期，空列表仅在真实成功且为空时展示。缺失模型标记「不在当前目录」并保留历史引用，不自动替换/下线业务。
4. 操作记录：时间、管理员、动作、影响功能、前后渠道/模型及版本、结果；恢复需确认，失败不改变当前配置，不展示 Key 或请求正文。

流程：添加渠道→查询/手填模型→按目标用途测试→查看影响→确认切换→显示新生效配置；回退亦先验证可用。移动端表格可变卡片；处理等待、403、429、超时、空数据、上游失败、已绑定不能停用等；长 ID 可复制且不溢出。测试可能消费上游额度，使用固定脱敏短样例，禁止上传用户真实简历/面试内容；测试不扣站内用户次数。

## 3. 预设厂商与实时目录策略

厂商是品牌，渠道才是访问凭据/计费入口，模型目录按渠道/账号/地区/套餐隔离。不要维护一份写死的模型 ID 列表。预设仅保存品牌、官方文档、协议、可信域名、可选 URL 模板、目录策略，最终以实现时核实的官方文档为准。

| 预设名称 | 渠道分类 | 模型发现策略 |
|---|---|---|
| DeepSeek 深度求索 | 官方 | 官方 GET /models（已核实） |
| 阿里云百炼 / 通义千问 Qwen | 官方 | 区域/工作空间 URL；核实官方目录 API，若无则官方目录/手工 |
| 火山引擎方舟 / 豆包 | 官方 | 按地域及模型或推理接入点 ID，核实管控面目录；账号无权限时手工 |
| 智谱 AI / GLM | 官方 | 核实实际目录接口；不支持时官方目录/手工 |
| 月之暗面 / Kimi | 官方 | 按中国大陆 endpoint 核实 /models 及账号可用性 |
| 腾讯云 TokenHub / 混元 | 官方 | 当前平台优先 TokenHub，旧混元已有账号兼容；核实官方目录 |
| 百度智能云千帆 / 文心 | 官方 | 核实地区及 OpenAI-compatible 目录 |
| MiniMax | 官方 | 核实实际文本兼容 API 与账号目录 |
| 讯飞星火 | 官方 | 仅支持其 OpenAI-compatible 文本渠道，核实目录 |
| 硅基流动 SiliconFlow | 聚合 | 核实 /models 与文本类型过滤 |
| 火山方舟 Agent Plan | 套餐 | 专属 URL/Key；官方 ListArkAgentPlanModel 管控 API 要 Access Key，按 personal/enterprise 查询；不混用推理 Key |
| 阿里云百炼 Token Plan | 套餐 | 专属 URL/Key；核实套餐可用场景及目录 |
| 自定义 API / 中转站 | 自定义 | 标准 GET {baseUrl}/models 或手工 ID，需可信公网 HTTPS 域名与用途确认 |

目录三层优先级：账号实际 API 目录 > 官方公开/管控面机器可读目录（来源标明，非账号授权） > 手工 ID。无官方可验证机器接口时不做脆弱 HTML 爬虫、不抓私有控制台接口、不把人工列表冒充实时；提供官方链接、手工 ID 及按需验证。远程搜索指刷新真实目录再本地搜索，不是每输入一字都发上游请求。TTL 建议 5 分钟，手动刷新绕过缓存但限频（每渠道 30 秒一次），并发合并；标注 fetchedAt、lastAttemptAt、stale、source、错误分类。模型目录独立于业务调用，失败不能影响现有绑定。只有真实文档确认的能力才标为已知；探测成功只标本次能力，不宣称全面适配。

**套餐限制（必须执行）**：官方 Agent Plan 个人版套餐概览明确限制文本生成/向量模型用于 API 调用，非 AI 工具使用可能违规。面试达人属于业务服务端，个人版渠道仅作配置资料/合规目录管理，禁止业务绑定和文本测试；可使用厂商另行授权适用于业务应用的套餐/企业渠道，须核实相应条款且留存授权依据，不允许仅勾选确认绕过明确禁止。默认 unknown/restricted 不可测试或激活；按量官方渠道正常接入。对于自定义中转和其他套餐亦确认对外业务用途、隐私及数据处理；不得为付费套餐失败静默切换按量计费。Agent Plan 的管控面目录 AK/SK 本期不新增云账户高权限密钥管理：仅当具备独立最小权限且单独授权才后续扩展；本期无该授权就显示官方目录链接+手填/标注快照，不冒充实时。

官方资料核实（2026-12-21，开发者再核对，未使用真实凭据请求）：
- DeepSeek 列表：https://api-docs.deepseek.com/api/list-models/
- 百炼兼容：https://help.aliyun.com/zh/model-studio/compatibility-of-openai-with-dashscope
- 百炼 Token Plan：https://help.aliyun.com/zh/model-studio/use-chat-client-or-development-tool/
- 方舟 Agent Plan 接入：https://docs.volcengine.com/docs/ark/agent-plan-personal-other-tools?lang=zh （OpenAI Base URL https://ark.cn-beijing.volces.com/api/plan/v3）
- 方舟套餐目录：https://docs.volcengine.com/docs/ark/list-ark-agent-plan-model-api?lang=en
- 方舟个人版限制：https://console.volcengine.com/ark/region%3Acn-beijing/docs/agent-plan-personal-plan-overview
- 腾讯混元兼容及迁移提示：https://cloud.tencent.com/document/product/1729/111007
- 智谱：https://docs.bigmodel.cn/cn/guide/start/introduction
- Kimi：https://www.kimi.com/resources/model-api
- 硅基流动：https://docs.siliconflow.cn/docs/userguide/quickstart
其余厂商目录接口与具体权限未实测，不承诺全部支持实时发现；后端交付逐厂商能力矩阵标记 verified/mock/manual/blocked 并附官方依据。

## 4. 业务用途与运行时架构（保持业务逻辑）

| purpose | 业务场景 | 要求 | 初始配置 |
|---|---|---|---|
| INTERVIEW | 预检/开场/追问/SSE/提示/换问/反问/专项 | 文本、流式、结构化 JSON 解析 | 现有 deepseek |
| INTERVIEW_REPORT | 结束评估、参考答法、点评分类 | 文本+结构化 JSON | 现有 deepseek |
| RESUME | 同步及异步简历优化 | 原生 JSON mode、足够上下文及 32768 输出预算，截断明确失败 | 现有 deepseek |
| QUESTION_GENERATE | 题库生成 | 文本/结构化 JSON | 现有 deepseek |
| QUESTION_REVIEW | AI 审核 | 文本/结构化 JSON | 现有 zhipu |

后端增加 ModelConfigResolver、ModelCatalogService、ModelProbeService、ModelTransport/兼容适配器；保留现有 DeepSeekService/ZhipuService 公共业务方法与提示词，重构其底层同步、流式请求取配置，显式传 purpose（不能简单按现有 usage scope 因为报告也属于面试统计）。保留 AIClient 的 JSON 处理及现有 AiUsageService scope 含义，避免重复计数；旧类名可留，不扩大重构。请求在逻辑调用开始获取不可变快照，将 endpoint、credential、modelId、timeout、retry、capabilities、configRevision 一起使用，JSON 重试/SSE/同一异步执行链路固定该快照；任务开始前取最新配置，已执行任务不中途换，已完成历史不会重算；面试下一轮新调用可以用新配置（明确非整场冻结），如需整场固定后续另议。日志引用真实快照，不再打印正文/原始 SSE/密钥。按业务保留现有超时和预算约束；能力不匹配禁止绑定，不能为通过测试静默降低简历 max_tokens 或把 reasoning_content 当正文。
    
默认迁移：未绑定 purpose 读取当前环境 legacy 配置（deepseek 或 zhipu），页面只返回脱敏元数据。配置开关关闭等同 legacy；后台绑定激活后优先使用数据库配置。数据库不可用且已有显式绑定时安全失败，不能当成未配置偷偷走另一计费渠道。单实例可按调用读 DB 获取快照，不加复杂 Redis 缓存；若基于本地缓存优化，需要提交后失效、重启恢复、多实例一致验证。试用模型测试不走业务额度/指标。自动跨渠道故障转移、费用路由本期不做，切换失败旧绑定不变；运行时错误沿用已有业务恢复，不静默回退到付费渠道。

## 5. 数据结构建议（MySQL / MyBatis-Plus）

新日期迁移 sql/2026-12-21_create_ai_model_management.sql，独立 rollback/验证查询，旧脚本不改；无新依赖时复用 Jackson/JCA。
- im_ai_channel：id、provider_code、name、channel_type(OFFICIAL/AGGREGATOR/CUSTOM/PLAN)、base_url、protocol(OPENAI_CHAT)、billing_type(PAYG/SUBSCRIPTION/UNKNOWN)、usage_policy(ALLOWED/RESTRICTED/UNKNOWN)、policy_evidence（限定长度文字/官方 URL，无凭据）、credential_ciphertext、nonce、key_version、key_hint、enabled、revision、created_by、created_at、updated_at。渠道连接配置创建后不可变；更换 Key/URL 通过新渠道记录，保留旧引用。使用同一厂商可多渠道，避免凭据跨环境/账号覆盖。
- im_ai_model：id、channel_id、model_id（大小写敏感唯一组合，长度允许带 / 的 ID）、display_name、source(ACCOUNT_API/OFFICIAL_CATALOG/MANUAL)、catalog_status(PRESENT/MISSING/UNKNOWN)、context_tokens/max_output_tokens（可空）、streaming/json_mode（nullable boolean）、last_seen_at、enabled、created_at、updated_at。只更新该渠道目录，不删历史引用；目录能力与测试证据区分。
- im_ai_model_binding：purpose 唯一、model_id FK（指本地模型记录，nullable 表示显式 legacy）、revision（并发 CAS）、updated_by/at；激活事务写变更历史。旧值缺失时 legacy revision=0。禁止停用或归档正在使用的渠道/模型。
- im_ai_model_probe：id、channel_id/revision、model_id、purpose、status、checks JSON（不含正文）、latency_ms、error_code、created_by/at；绑定必须持有匹配当前候选与用途的短期有效成功 probe（建议 30 分钟）。
- im_ai_model_audit：id、actor_id、action、purpose/target、before/after 脱敏 JSON、result、request_id、created_at；切换前后精确记录引用及 revision。历史记录只读。
- 目录缓存元信息按渠道记录 last_success_at、last_attempt_at、source、last_error（可附在渠道表）。日期使用 ISO-8601 UTC 返回，UI 本地化。
- Key 必须使用 AES-256-GCM 随机 nonce，主密钥从服务器环境变量 AI_CONFIG_MASTER_KEY 注入（不可入库、代码或日志）；鉴别数据绑定渠道标识/版本；密钥版本与备份恢复说明。无主密钥/解密失败时拒绝后台配置调用，不影响未迁移 legacy。GET 不返回明文/密文，不支持复制旧 Key；密码字段不进 DTO toString、HTTP 日志、浏览器存储、埋点/报错。旧 Key 保留受控回退期，授权后才清除。启用后建议轮换此前可能暴露的旧 Key。
- 自定义 URL 安全：必须 HTTPS 公网、固定允许端口/路径，无 userinfo、query、fragment；服务器部署允许外连域名白名单（自定义由运维授权添加），解析 A/AAAA 全部地址并拒绝回环/内网/链路本地/保留/云元数据等，避免 DNS rebinding（连接前验证并绑定解析地址/可信出站代理），禁重定向、不允许独立任意 URL 探测、禁止任意 headers、超时/大小/并发限制；所有请求共用该出站校验。禁止向非本渠道域发送 Key。隔离测试可在测试专用注入 mock transport，不放开生产 SSRF 规则。
- 并发：绑定变化、停用、模型归档/探测有效性在事务中锁定相关行+CAS；旧 revision 409；渠道改名不影响连接版本。请求快照不受中途停用影响，正在使用/回退引用的凭据不物理删除。本期无删除，仅停用与历史记录。审计不保存秘密、原始错误正文或用户内容。

## 6. 双端固定接口契约（开发前冻结）

所有路径前缀 /api/admin/ai；沿用 ApiResponse 与前端 unwrap<T>()；ADMIN 鉴权；id/revision 统一数字（不可超过 JS 安全范围，若现有 BIGINT 策略需同步统一）；时间 ISO8601，nullable 不用空字符串。错误使用现有统一异常体 code/message；HTTP/业务码按项目既有实现，语义 400 参数、401 未登录、403 无权限/用途受限、404 对象不存在、409 版本冲突/正在使用/测试过期、429 限频、502 上游异常、504 超时。测试和目录返回结构化状态，不透传上游 body。

DTO：
ProviderPreset {code,name,channelType,billingType,baseUrlTemplate:null|string,discoveryMode:ACCOUNT_API|OFFICIAL_CATALOG|MANUAL,docsUrl,usagePolicy,policyNote}
Channel {id,providerCode,name,channelType,baseUrl,protocol,billingType,usagePolicy,policyEvidence,hasKey,keyHint:null|string,enabled,revision,lastSuccessAt:null|string,lastAttemptAt:null|string,createdAt,updatedAt}
Model {id,channelId,modelId,displayName,source,catalogStatus,contextTokens:null|number,maxOutputTokens:null|number,streaming:null|boolean,jsonMode:null|boolean,enabled,lastSeenAt:null|string}
Binding {purpose,source:LEGACY|MANAGED,modelRecordId:null|number,channelId:null|number,channelName,modelId,revision,updatedAt:null|string}
Probe {id,modelRecordId,purpose,status:PASS|FAIL,checks:[{name,passed,detail}],latencyMs,errorCode:null|string,createdAt,expiresAt}
Catalog {items:Model[],total,page,size,fetchedAt:null|string,lastAttemptAt:null|string,source:null|ACCOUNT_API|OFFICIAL_CATALOG|MANUAL,stale:boolean,refreshStatus:SUCCESS|FAILED|NOT_SUPPORTED|NOT_RUN,errorCode:null|string}

| 方法/路径 | 入参 | 成功 data/行为 |
|---|---|---|
| GET /providers | 无 | ProviderPreset[]，无模型硬编码 |
| GET /channels | q?,page=1,size=20 | {items:Channel[],total,page,size} |
| POST /channels | {providerCode,name,baseUrl,apiKey,channelType,billingType,policyEvidence?} | Channel；usagePolicy 后端判定 |
| PATCH /channels/{id} | {name?,enabled?,revision} | Channel；不接受 URL/Key 修改 |
| POST /channels/{id}/rotate | {name?,baseUrl,apiKey,revision} | 新 Channel；原渠道/绑定不动；新 Key 必填（防止旧 Key 转发至不同域） |
| GET /channels/{id}/models | q?,page=1,size=20 | Catalog；搜索已有快照/手工 ID，不远程 |
| POST /channels/{id}/models/refresh | 无 | Catalog（第一页，刷新失败保留快照并返回 FAILED；不支持返回 NOT_SUPPORTED）；随后 GET 查询 |
| POST /channels/{id}/models | {modelId,displayName?} | Model（MANUAL，未验证）；不覆盖自动目录 |
| PATCH /models/{id} | {enabled} | Model；使用中禁止停用 |
| POST /models/{id}/probe | {purpose} | Probe；受限渠道拒绝；允许的用途按固定短例探测同步/SSE/JSON，允许消费少量上游额度 |
| GET /bindings | 无 | 五项 Binding[]，包括 legacy |
| PUT /bindings/{purpose} | {modelRecordId,probeId,revision} | Binding，测试成功且未过期、匹配用途/渠道版本才事务激活 |
| POST /bindings/{purpose}/restore | {auditId:null|number,probeId:null|number,revision} | Binding；非空 auditId 选该用途历史旧配置并重新测试，null 明确恢复 legacy（确认提示，验证遗留配置可用）；不跨用途 |
| GET /audit | purpose?,page=1,size=20 | {items:[{id,actorId,action,purpose:null|string,target,before,after,result,createdAt}],total,page,size} |

术语：modelRecordId 是本地数字主键，modelId 是上游字符串 ID。page 从 1 开始，size 1–100，搜索 q 限长；排序更新时间倒序；后端不返回凭据或可识别业务输入。超时单位 ms；probe checks 固定枚举名称 TEXT/STREAM/JSON_MODE/STRUCTURED_JSON/OUTPUT_BUDGET 等，测试不能证明实际 32768 token 输出，只能校验官方上限等证据与请求兼容性，未知预算对于简历应拒绝启用，长样例列为额外回归。非原生 JSON mode 可在本身只要求可解析 JSON 的用途用现有校验/重试，不改变简历原生 JSON mode 规则。接口字段如有调整由主 Agent 统一更新此契约后再通知双方。

## 7. 验收与交付

- A01 预设厂商完整，自定义渠道可创建，普通用户/匿名/改路径仍遭服务端拒绝。
- A02 实时目录：模拟上游 v1→v2，刷新后可搜到 v2；失败/429/空结果/无接口/手工 ID、下架模型和区分账号验证。
- A03 Key 加密、掩码、仅写、无日志泄漏；更换 Key 创建候选，错误 Key 测试不影响旧配置；新 URL 禁用旧密钥复用；重启恢复。
- A04 SSRF：拒绝私网 IPv4/IPv6、localhost、元数据、重定向、DNS 变更、非法 URL；跨域不发送凭据。
- A05 五个用途单独切换，新请求发送正确 URL/key/model；未切换用途不变；旧 SSE/JSON 重试/异步执行快照不变；并发提交只有一方成功，历史与 CAS 一致；绑定中停用阻止。
- A06 失败回退：401/403/429/5xx/超时/畸形 JSON/截断/仅 reasoning/流断；保留现有额度、评估、用户恢复及统计逻辑，不秘密跨计费渠道；成功手动恢复。
- A07 套餐与普通不同渠道，个人 Plan 不可绑定或文本测试，未知授权阻断；独立目录查询不能获得业务许可。自定义渠道提示隐私与用途。
- A08 前端实际浏览器桌面、320/390/768/1024/1440px：输入 Key 不回显老值，搜索防抖/取消旧请求，失败保留可恢复字段、清除 Key，保留当前绑定视图，加载/重试/权限/确认操作。
- A09 后端 mvn test，前端 npm run lint/test/build，隔离迁移/回退、12 项发布核心回归；未获真实厂商密钥的部分标未验证，mock 不代表实连。记录配置前后请求证据（脱敏 mock/受授权开发账号）。禁止生产调用、DDL 和发布。
- A10 旧配置兼容：新表存在但无绑定与关闭开关时等同原运行逻辑；先建表、设置密钥再发布，首次只读验证→候选配置→逐用途切换。回退优先恢复 legacy/指定可用历史；部署回退先关闭开关/恢复旧程序，保留迁移表及新数据，绝不直接 DROP 线上数据。

## 8. 双 Agent 协作

主 Agent 维护本文件及唯一任务卡、确认共同基线（当前工作区有未提交文件，先保护，不自动 commit/reset）；手工分派 Agent A/B，各自只写 Backend+sql 或 Front，独立 worktree 若权限与基线允许；否则文件负责人隔离并串行合入。先冻结第 6 节接口，A 实现及提供脱敏 fixture，B 用 fixture 并行开发，A 自测后 B 联调，主 Agent 独立审查/验收最终基线并确认版本回归。不跨文件写入，不推送或部署。任务状态：待确认/待开发。

