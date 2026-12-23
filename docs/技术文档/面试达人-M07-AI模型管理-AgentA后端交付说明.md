# 面试达人 · M07-AI 模型管理（Agent A 后端交付说明）

日期：2026-12-21｜任务：M07-AI-01｜角色：Agent A（后端与安全）｜范围：`Backend/`、`sql/`
依据：[AI 模型管理设计与接口契约](面试达人-M07-AI模型管理设计与接口契约.md)（下称主契约）、[Agent A 任务清单](面试达人-M07-AI模型管理-AgentA后端任务清单与提示词.md)、根 `AGENTS.md`。

状态：**开发完成，待联调与验收**。未执行生产迁移、未部署、未推送；未使用任何真实厂商凭据做线上调用。

---

## 1. 基线与保护范围

- 基线提交：`7eb4010 chore: 补超时幂等用例，并清除仓库内明文凭据`，分支 `master`。
- 开工时工作区已有大量未提交改动（Front/、Backend/、docs/、AGENTS.md），**全部原样保留**，本次只在 `Backend/`、`sql/` 内新增与必要修改，未提交、未重置、未格式化无关文件。
- 本次新增文件全部为新增（见第 2 节），修改的既有后端文件只有 4 个，且改动点均可对应验收项。

## 2. 改动文件

### 新增：数据库迁移（`sql/`）

| 文件 | 说明 |
|---|---|
| `sql/2026-12-21_create_ai_model_management.sql` | 建 5 张表：`im_ai_channel`、`im_ai_model`、`im_ai_model_binding`、`im_ai_model_probe`、`im_ai_model_audit`；全部 `IF NOT EXISTS`，可重复执行，不改旧表 |
| `sql/2026-12-21_create_ai_model_management_rollback.sql` | 回退脚本：默认只输出备份/核对清单并**保留表与数据**；`@allow_drop=1` 才删表 |

### 新增：实体（`model/entity/`）

`AiChannel`、`AiModel`、`AiModelBinding`、`AiModelProbe`、`AiModelAudit`

### 新增：Mapper（`mapper/`，注解 SQL）

`AiChannelMapper`、`AiModelMapper`、`AiModelBindingMapper`、`AiModelProbeMapper`、`AiModelAuditMapper`

关键语义：
- `AiModelBindingMapper.casUpdate`：`WHERE purpose=? AND revision=?`，返回 0 即 409，并发提交只有一方成功。
- `AiModelMapper.upsertCatalogModel`：`ON DUPLICATE KEY UPDATE`，只刷新目录字段，不覆盖手工能力标记与启停状态。
- `AiModelMapper.markMissing`：只把本次同步未出现的 `ACCOUNT_API` 模型标记 `MISSING`，手工模型不参与自动下架。

### 新增：AI 核心（`service/ai/`）

| 文件 | 职责 |
|---|---|
| `AiPurpose` | 五用途枚举，携带 `requiresStreaming / requiresStructuredJson / requiresNativeJsonMode / requiresOutputBudget` 与用量 scope |
| `AiModelSnapshot` | 一次调用的不可变快照（endpoint/credential/model/timeout/retry/capabilities/configRevision/source） |
| `LegacyAiEndpoint` | 环境配置接入点（未绑定时的正式路径，不是兜底） |
| `AiModelConfigResolver` | 用途 → 快照；未绑定/开关关闭 = legacy；已绑定读不到 = **安全失败**，绝不跨计费渠道回退 |
| `AiModelTransport` | 唯一出站实现：chat / SSE / `GET /models`；禁重定向、异常不带上游正文 |
| `AiOutboundUrlGuard` | SSRF：HTTPS、无 userinfo/query/fragment、禁 IP 字面量、域名白名单、全部 A/AAAA 必须公网 |
| `AiSecretCipher` | AES-256-GCM，12 字节随机 nonce，AAD 绑定 `OPENAI_CHAT|厂商|BaseURL|密钥版本`，主密钥来自 `AI_CONFIG_MASTER_KEY` |
| `AiProviderPresetCatalog` | 13 个预设厂商（只存品牌/域名/目录策略，**不含任何模型 ID**） |
| `AiCatalogService` | 目录同步/搜索/手工添加/限频/失败保留快照 |
| `AiProbeService` | 用途探测：TEXT/STREAM/STRUCTURED_JSON/JSON_MODE/OUTPUT_BUDGET，30 分钟有效 |
| `AiModelAdminService` | 管理端业务：渠道、模型、绑定 CAS、恢复、审计、脱敏 |
| `AiConfigProperties` | `ai.config.*` 配置绑定 |
| `AiTimeFormat`、`AiChannelSnapshotFactory`、`AiUpstreamException`、`AiChannelTypes`、`AiUsagePolicies`、`LegacyAiConfig` | 时间 ISO-UTC、探测快照构造、上游错误分类、枚举常量、legacy 元数据 |

### 新增：DTO

请求 8 个：`AiChannelCreateRequest`、`AiChannelPatchRequest`、`AiChannelRotateRequest`、`AiManualModelRequest`、`AiModelPatchRequest`、`AiProbeRequest`、`AiBindingRequest`、`AiBindingRestoreRequest`

响应 9 个：`AiProviderPresetResponse`、`AiChannelResponse`、`AiModelResponse`、`AiBindingResponse`、`AiProbeResponse`、`AiProbeCheckResponse`、`AiCatalogResponse`、`AiAuditItemResponse`、`AiPageResponse<T>`

### 新增：Controller

`controller/AiModelAdminController`：`/api/admin/ai/**`，类级 `@SaCheckRole("ADMIN")` + 每个方法 `@SaCheckLogin`，与 `SaTokenConfigure` 的 `/api/admin/**` 拦截器双重校验。

### 修改：既有后端文件（4 个）

| 文件 | 改动 |
|---|---|
| `service/DeepSeekService.java` | 底层请求改为「按 purpose 取快照 → Transport 发送」；新增 `AiModelTransport`/`AiModelConfigResolver` 两个构造依赖；用途映射：对话类 → `INTERVIEW`，评估/参考答法/点评分类/反问 → `INTERVIEW_REPORT`，`optimizeResume` → `RESUME`，`generateQuestions` → `QUESTION_GENERATE`；删除 `DeepSeek raw SSE line` 正文日志（改为 chunks/outputChars/signal 元数据）；错误提示与模型名动态化；简历 32768 + `response_format` 与 `finish_reason=length` 拒绝截断、usage 统计口径全部保持 |
| `service/ZhipuService.java` | 移除 `@PostConstruct` 固定初始化 `AIClient`；每次 `reviewQuestion` 按 `QUESTION_REVIEW` 重新解析配置并构造 `AIClient`，后台切换后无需重启；`AIClient` 的 JSON 处理保持不变 |
| `service/InterviewService.java` | 日志/错误提示去掉写死的 DeepSeek 与 `deepseek.api-key`；SSE 降级、模板兜底、额度与轮次逻辑未动 |
| `resources/application.yml` | 新增 `ai.config.*`（`enabled`、`master-key: ${AI_CONFIG_MASTER_KEY:}`、`custom-domain-allowlist`、缓存/限频/探测 TTL/超时/探测预算） |

### 新增：测试（42 个用例，`Backend/src/test/.../service/ai/`）

`AiSecretCipherTest`(5)、`AiOutboundUrlGuardTest`(4)、`AiModelConfigResolverTest`(5)、`AiProbeServiceTest`(8)、`AiCatalogServiceTest`(5)、`AiModelAdminServiceTest`(11)、`DeepSeekPurposeRoutingTest`(3)
另修改 `ResumeJsonRetryTest`、`P2FeaturesTest` 的 `DeepSeekService` 构造方式（仅适配新增依赖，断言未改）。

---

## 3. 迁移与回退

### 执行顺序

1. 备份数据库（至少本次 5 张表所在库）。
2. 服务器设置 `AI_CONFIG_MASTER_KEY`（Base64 的 32 字节随机值），**不入仓库、不入日志**；未设置时后台渠道密钥操作会被拒绝，legacy 调用不受影响。
3. 执行 `sql/2026-12-21_create_ai_model_management.sql`（只建新表，幂等）。
4. 发布新版本。**此时无任何绑定，线上行为与迁移前完全一致**（走 `application.yml` 的 deepseek/zhipu）。
5. 后台建渠道 → 同步/手填模型 → 按用途探测 → 逐用途切换绑定。

### 验证查询

```sql
SELECT COUNT(*) FROM im_ai_model_binding;           -- 首次升级应为 0
SELECT purpose, model_record_id, revision FROM im_ai_model_binding;
SELECT id, name, usage_policy, enabled, revision FROM im_ai_channel;
SELECT id, action, purpose, result, created_at FROM im_ai_model_audit ORDER BY id DESC LIMIT 20;
```

### 回退

- 首选：把 `ai.config.enabled` 置为 `false`，所有用途立即回到 legacy（不依赖数据库绑定，也可作为数据库不可用时的应急开关）。
- 其次：在后台对五个用途逐个「恢复 legacy」（需环境配置中存在对应密钥）。
- 程序回退：回退应用版本，**保留迁移表与新数据**，不要 DROP。
- `sql/2026-12-21_create_ai_model_management_rollback.sql` 默认 `@allow_drop=0`，只在核对与备份后由人工改为 1。

---

## 4. 接口清单与脱敏样例

前缀 `/api/admin/ai`，`ApiResponse` 包装（`code/message/data`），分页 `page` 从 1 开始、`size` 1–100，时间 ISO-8601 UTC。

| 方法/路径 | 说明 |
|---|---|
| GET `/providers` | 预设厂商（无模型 ID） |
| GET `/channels?q&page&size` | 渠道分页（排序 `updated_at` 倒序） |
| POST `/channels` | 新增渠道候选，`usagePolicy` 由后端判定 |
| PATCH `/channels/{id}` | 改名/启停（`revision` CAS，不接受 URL/Key） |
| POST `/channels/{id}/rotate` | 复制渠道版本（新 URL/Key，旧版本与绑定不动） |
| GET `/channels/{id}/models?q&page&size` | 已有快照搜索，不访问上游 |
| POST `/channels/{id}/models/refresh` | 实时同步（30 秒限频；失败保留快照） |
| POST `/channels/{id}/models` | 手工添加模型 ID |
| PATCH `/models/{id}` | 启停（使用中 409） |
| POST `/models/{id}/probe` | 按用途探测 |
| GET `/bindings` | 五个用途（含 legacy） |
| PUT `/bindings/{purpose}` | 激活绑定（probe + revision） |
| POST `/bindings/{purpose}/restore` | 恢复历史或 legacy |
| GET `/audit?purpose&page&size` | 操作记录（只读） |

### 样例（全部脱敏，非真实凭据）

`GET /api/admin/ai/providers` → `data[]` 片段：

```json
{
  "code": "deepseek",
  "name": "DeepSeek 深度求索",
  "channelType": "OFFICIAL",
  "billingType": "PAYG",
  "baseUrlTemplate": "https://api.deepseek.com",
  "discoveryMode": "ACCOUNT_API",
  "docsUrl": "https://api-docs.deepseek.com/api/list-models/",
  "usagePolicy": "ALLOWED",
  "policyNote": "官方按量渠道：账号级 GET /models 已核实，可实时同步目录"
}
```

`POST /api/admin/ai/channels` 请求/响应：

```json
{ "providerCode": "deepseek", "name": "DeepSeek 官方主渠道",
  "baseUrl": "https://api.deepseek.com", "apiKey": "<仅写入，不回显>",
  "channelType": "OFFICIAL", "billingType": "PAYG", "policyEvidence": null }
```

```json
{ "id": 12, "providerCode": "deepseek", "name": "DeepSeek 官方主渠道",
  "channelType": "OFFICIAL", "baseUrl": "https://api.deepseek.com", "protocol": "OPENAI_CHAT",
  "billingType": "PAYG", "usagePolicy": "ALLOWED", "policyEvidence": null,
  "hasKey": true, "keyHint": "****a1b2", "enabled": true, "revision": 1,
  "lastSuccessAt": null, "lastAttemptAt": null,
  "createdAt": "2026-12-21T02:10:00Z", "updatedAt": "2026-12-21T02:10:00Z" }
```

`GET /api/admin/ai/channels/12/models`：

```json
{ "items": [ { "id": 88, "channelId": 12, "modelId": "deepseek-v4-flash", "displayName": "deepseek-v4-flash",
    "source": "ACCOUNT_API", "catalogStatus": "PRESENT", "contextTokens": null, "maxOutputTokens": null,
    "streaming": null, "jsonMode": null, "enabled": true, "lastSeenAt": "2026-12-21T02:12:00Z" } ],
  "total": 1, "page": 1, "size": 20,
  "fetchedAt": "2026-12-21T02:12:00Z", "lastAttemptAt": "2026-12-21T02:12:00Z",
  "source": "ACCOUNT_API", "stale": false, "refreshStatus": "SUCCESS", "errorCode": null }
```

`POST /api/admin/ai/models/88/probe`（`{"purpose":"RESUME"}`）失败样例：

```json
{ "id": 501, "modelRecordId": 88, "purpose": "RESUME", "status": "FAIL",
  "checks": [
    { "name": "TEXT", "passed": true, "detail": "同步文本调用返回正常" },
    { "name": "STRUCTURED_JSON", "passed": true, "detail": "可解析结构化 JSON" },
    { "name": "JSON_MODE", "passed": true, "detail": "原生 JSON mode 可用" },
    { "name": "OUTPUT_BUDGET", "passed": false, "detail": "未取得官方输出上限证据，简历用途要求 ≥32768" } ],
  "latencyMs": 812, "errorCode": null,
  "createdAt": "2026-12-21T02:20:00Z", "expiresAt": "2026-12-21T02:50:00Z" }
```

`GET /api/admin/ai/bindings`：

```json
[ { "purpose": "INTERVIEW", "purposeLabel": "模拟面试对话", "source": "LEGACY",
    "modelRecordId": null, "channelId": null, "channelName": "DeepSeek（环境配置）",
    "modelId": "deepseek-v4-flash", "revision": 0, "updatedAt": null },
  { "purpose": "RESUME", "purposeLabel": "简历优化", "source": "MANAGED",
    "modelRecordId": 88, "channelId": 12, "channelName": "DeepSeek 官方主渠道",
    "modelId": "deepseek-v4-flash", "revision": 1, "updatedAt": "2026-12-21T02:25:00Z" } ]
```

`PUT /api/admin/ai/bindings/RESUME` 请求：`{"modelRecordId":88,"probeId":501,"revision":0}`

`POST /api/admin/ai/bindings/RESUME/restore` 请求：`{"auditId":null,"probeId":null,"revision":1}`（`auditId=null` 即恢复 legacy）

`GET /api/admin/ai/audit`：

```json
{ "items": [ { "id": 900, "actorId": 3, "action": "BINDING_ACTIVATE", "purpose": "RESUME",
    "target": "model:88", "before": "{\"source\":\"LEGACY\"}",
    "after": "{\"modelRecordId\":88,\"channelId\":12,\"revision\":2}",
    "result": "SUCCESS", "createdAt": "2026-12-21T02:25:00Z" } ],
  "total": 1, "page": 1, "size": 20 }
```

### 错误语义（按项目既有实现）

`GlobalExceptionHandler` 未改造，沿用：401 未登录、403 无权限、409 冲突、`code>=500` 走 HTTP 500。因此 404/429/502/504 作为**业务码**返回（HTTP 400/500 承载），与项目其它接口一致；前端请以 `code` 判断。新增业务码：
- `400` 参数/URL 不合法、用途编码未知、域名不在白名单
- `403` 用途授权非 `ALLOWED`（禁止测试与激活）
- `404` 渠道/模型/历史记录不存在
- `409` revision 冲突、使用中禁止停用、探测失败/过期/不匹配、恢复 legacy 但环境无密钥
- `429` 目录刷新过于频繁（每渠道 30 秒）
- `502/504` 上游异常/超时（探测内部消化为 `status=FAIL` + `errorCode`）

---

## 5. 运行时规则（五个用途）

| purpose | 业务场景 | 必需能力 | 未绑定时的 legacy |
|---|---|---|---|
| INTERVIEW | 预检/开场/追问/SSE/提示/换问/反问/专项 | TEXT + STREAM + STRUCTURED_JSON | deepseek |
| INTERVIEW_REPORT | 结束评估/参考答法/点评分类 | STRUCTURED_JSON | deepseek |
| RESUME | 同步与异步简历优化 | JSON_MODE + OUTPUT_BUDGET≥32768 | deepseek |
| QUESTION_GENERATE | 题库生成 | STRUCTURED_JSON | deepseek |
| QUESTION_REVIEW | 题目 AI 审核 | STRUCTURED_JSON（不计 token） | zhipu |

- 快照在调用开始时取一次，JSON 重试、SSE、同一异步链路固定该快照；下一轮/下一个任务取最新配置（非整场冻结）。
- 业务超时/重试来自用途约束（预检 30s 入参、SSE 30s、简历 32768 预算等），不因换渠道放大或缩小。
- 配置开关关闭、无绑定、显式 legacy → 完全走 `application.yml`，等价迁移前。
- 已绑定的渠道/模型被停用、被删、密钥解密失败、数据库读失败 → 直接失败并提示，**不会**偷偷回退到 legacy 或其他计费渠道。

---

## 6. 各厂商支持矩阵

标记：`verified`=官方文档已核实且本期实现；`implemented-unverified`=本期已实现但未用真实账号实测；`manual`=只提供官方链接 + 手工 ID；`blocked`=明确禁止业务使用。

| 厂商 | 分类 | 目录发现 | 本期状态 | 官方依据 |
|---|---|---|---|---|
| DeepSeek 深度求索 | OFFICIAL | ACCOUNT_API | verified（官方 `/models` 存在）；未实测调用 | https://api-docs.deepseek.com/api/list-models/ |
| 阿里云百炼 / 通义千问 | OFFICIAL | MANUAL | manual | https://help.aliyun.com/zh/model-studio/compatibility-of-openai-with-dashscope |
| 火山引擎方舟 / 豆包 | OFFICIAL | MANUAL | manual（按推理接入点 ID） | https://www.volcengine.com/docs/82379/1298454 |
| 智谱 AI / GLM | OFFICIAL | MANUAL | manual；legacy 审核链路沿用 | https://docs.bigmodel.cn/cn/guide/start/introduction |
| 月之暗面 / Kimi | OFFICIAL | ACCOUNT_API | implemented-unverified（`/models` 待实测） | https://www.kimi.com/resources/model-api |
| 腾讯云 TokenHub / 混元 | OFFICIAL | MANUAL | manual | https://cloud.tencent.com/document/product/1729/111007 |
| 百度智能云千帆 / 文心 | OFFICIAL | MANUAL | manual | https://cloud.baidu.com/doc/qianfan-api/index.html |
| MiniMax | OFFICIAL | MANUAL | manual | https://platform.minimaxi.com/document |
| 讯飞星火 | OFFICIAL | MANUAL | manual（OpenAI 兼容文本通道） | https://www.xfyun.cn/doc/spark/HTTP%E8%B0%83%E7%94%A8%E6%96%87%E6%A1%A3.html |
| 硅基流动 SiliconFlow | AGGREGATOR | ACCOUNT_API | implemented-unverified | https://docs.siliconflow.cn/docs/userguide/quickstart |
| 火山方舟 Agent Plan | PLAN | OFFICIAL_CATALOG | **blocked**：`usagePolicy=RESTRICTED`，禁止探测与激活 | https://docs.volcengine.com/docs/ark/agent-plan-personal-other-tools |
| 阿里云百炼 Token Plan | PLAN | MANUAL | `usagePolicy=UNKNOWN`，禁止探测与激活 | https://help.aliyun.com/zh/model-studio/use-chat-client-or-development-tool/ |
| 自定义 API / 中转站 | CUSTOM | MANUAL | 需填 `policyEvidence` 才置 `ALLOWED`，否则 `UNKNOWN` 阻断；域名必须进白名单 | 无官方目录 |

说明：
- 「目录」与「可用性」严格分开：目录能列出不代表账号能调用，只有探测 PASS 才算证据。
- Agent Plan 个人版限制为明文条款，不做任何绕过；管控面目录 AK/SK 本期不接入，只显示官方链接 + 手工 ID。
- 未取得真实凭据的厂商，一律标记 implemented-unverified/manual，**不声称已实连**。

---

## 7. 测试与结果

命令：

```bash
cd Backend
mvn test
```

结果（2026-12-21，本机隔离环境，无真实厂商凭据）：

```
Tests run: 355, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

新增覆盖点：
- 加密：往返、nonce 随机、AAD 变更解密失败、主密钥缺失拒绝、短口令派生（`AiSecretCipherTest`）
- SSRF：非 HTTPS/userinfo/query/fragment/IP/`localhost`/路径穿越拒绝；白名单外域名在 DNS 前拒绝；私网/元数据/CGNAT/ULA/链路本地拒绝，公网放行（`AiOutboundUrlGuardTest`）
- 解析：开关关闭=legacy、无绑定/显式 legacy=legacy、绑定生效使用渠道 URL/Key/模型且保留业务超时、渠道停用安全失败、DB 异常不静默回退（`AiModelConfigResolverTest`）
- 探测：INTERVIEW 三检查 PASS、RESUME 缺预算证据 FAIL、受限与未知授权 403、上游 401 记录 FAIL、用途/版本/过期校验（`AiProbeServiceTest`）
- 目录：v1→v2 导入 + 缺失标记、失败保留快照、404→NOT_SUPPORTED、手工渠道不打上游、手工模型不被覆盖（`AiCatalogServiceTest`）
- 管理端：Key 脱敏、`usagePolicy` 判定（官方/自定义有据/自定义无据/套餐受限）、使用中禁停渠道与模型、绑定 CAS 冲突 409、受限渠道绑定 403、恢复 legacy 需环境密钥、轮换不改绑定（`AiModelAdminServiceTest`）
- 真实调用链：绑定后请求打到新 URL 且携带新 Key；报告用途用 `INTERVIEW_REPORT` 快照；简历用途保留 32768 与 `response_format`（`DeepSeekPurposeRoutingTest`）
- 回归：`ResumeJsonRetryTest`（JSON 重试两次上限、`finish_reason=length` 拒绝截断、usage 记 `resume` scope）、`P2FeaturesTest` 及全量 355 用例均通过

---

## 8. 未验证项与已知限制

1. **未使用任何真实厂商账号**验证：目录实时同步、真实探测、真实业务调用均以 mock 上游 + 隔离数据验证；`implemented-unverified` 的厂商需授权后实测。
2. **SSRF 的 DNS rebinding**：已实现「域名白名单 + 每次请求前重新解析并校验全部 A/AAAA」，未做「把连接固定到已校验 IP」的底层绑定；白名单机制已把可用目标收敛到运维授权域名，若需更强隔离需引入可信出站代理。
3. **探测不能证明 32768 输出预算**：简历用途只校验官方上限证据 + 请求兼容性；长样例回归需另行验证。
4. **智谱等厂商目录接口未核实**：仅提供官方链接 + 手工 ID，不冒充实时。
5. **HTTP 状态码**：404/429/502/504 作为业务码返回（沿用项目既有异常映射），未改造全局异常处理以免影响其它模块。
6. **多实例一致性**：本期按调用读 DB、无本地缓存，未做多实例缓存一致性验证（也不需要）。
7. Agent Plan 管控面目录、自动跨渠道故障转移、费用路由、渠道轮询、批量绑定均**未实现**，属主契约明确排除项。

---

## 9. 给前端（Agent B）的联调说明

1. 路由与鉴权：`/api/admin/ai/**` 需要 ADMIN；普通用户/匿名一律 401/403，前端隐藏入口不能替代校验。
2. 字段：与 `Front/src/api/modules/aiModels.ts` 已对齐；额外字段 `purposeLabel`（用途中文名）可直接用于展示，忽略不影响。
3. `hasKey`/`keyHint`：只会拿到 `****1234`；**任何接口都不会返回明文或密文**，编辑页不要尝试回填旧 Key。
4. `revision`：PATCH 渠道、PUT 绑定、POST restore 必须回传列表里拿到的值；返回 409 表示被其他管理员改过，应刷新后重新确认（并发只有一方成功）。
5. 轮换 Key：`POST /channels/{id}/rotate` 返回**新渠道**（新 id），旧渠道与现有绑定不变；后续目录/探测/绑定都要用新 id。
6. `usagePolicy`：`ALLOWED` 才可探测和绑定；`RESTRICTED`（方舟 Agent Plan 个人版）/`UNKNOWN`（如未填依据的自定义渠道、百炼 Token Plan）会 403，前端应禁用「测试」「绑定」并展示 `policyNote`。自定义渠道创建时填 `policyEvidence`（用途与隐私确认）才会变成 `ALLOWED`。
7. 目录：`GET /channels/{id}/models` 只读快照；`POST .../refresh` 才打上游，30 秒限频（429）。返回 `refreshStatus`：`SUCCESS/FAILED/NOT_SUPPORTED/NOT_RUN`，配合 `stale`/`fetchedAt` 展示「已过期」；`NOT_SUPPORTED` 时展示官方文档链接 + 手工添加。
8. 探测：`POST /models/{id}/probe` 返回 HTTP 200 + `status=PASS|FAIL`，失败原因在 `checks[].detail` 与 `errorCode`；探测会消耗少量上游额度，按钮需二次确认；结果 30 分钟内有效，过期或渠道被改（revision 变化）后需重测。
9. 绑定：`PUT /bindings/{purpose}` 必须同时提交 `modelRecordId + probeId + revision`；恢复历史用 `POST .../restore` 带 `auditId`（同用途，跨用途 400）+ 新的 `probeId`；恢复 legacy 传 `auditId=null`，若环境无对应密钥返回 409。
10. 停用：正在被使用的渠道/模型停用会 409，需先切走绑定；已启用绑定在运行时失败会直接报错降级到模板点评，不会偷偷换渠道。
11. 时间：全部 ISO-8601 UTC 字符串，前端本地化展示；可空字段是 `null`，不是空字符串。
12. 默认状态：未做任何绑定时五个用途都是 `source=LEGACY`（渠道显示「DeepSeek/智谱（环境配置）」），这与迁移前行为一致，不建议在前端把它渲染成「未配置/异常」。
