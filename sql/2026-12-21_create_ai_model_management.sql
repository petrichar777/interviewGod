-- ============================================================
-- 2026-12-21 AI 模型管理（M07-AI-01）
--
-- 背景：
--   当前 DeepSeekService / ZhipuService 的 base-url、api-key、model 全部来自
--   application.yml 的 @Value，改渠道必须改代码并重启。本迁移建立「渠道 / 模型 /
--   用途绑定 / 探测 / 审计」五张表，让管理员在后台按业务用途切换渠道。
--
-- 设计要点：
--   1) 渠道连接配置不可变：更换 URL/Key 通过新增渠道记录（rotate）完成，旧记录保留供回退；
--      因此已绑定的 URL/Key 永远不会被原地覆盖，错误 Key 不可能覆盖有效配置。
--   2) 密钥只存密文：credential_ciphertext = Base64(AES-256-GCM(明文))，
--      nonce = Base64(12 字节随机数)，附加认证数据绑定 channel id/revision；
--      主密钥来自服务器环境变量 AI_CONFIG_MASTER_KEY，不入库、不入代码、不入日志。
--   3) 绑定表 purpose 唯一，revision 用于 CAS；model_record_id 为 NULL 表示显式 legacy。
--   4) 无绑定 = 继续使用 application.yml 的 legacy 配置，等同迁移前行为。
--
-- 执行顺序：
--   1) 备份数据库（至少这五张表所在库）；
--   2) 设置并保存环境变量 AI_CONFIG_MASTER_KEY（32 字节随机值的 Base64，不入仓库）；
--   3) 执行本脚本（只建新表，不改旧表，可重复执行）；
--   4) 发布支持本表的应用版本；未创建任何绑定前，线上行为与迁移前完全一致（legacy）。
--
-- 幂等：全部 CREATE TABLE IF NOT EXISTS；不写入业务数据。
-- 回退：2026-12-21_create_ai_model_management_rollback.sql（默认保留表与数据）。
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;  -- 若为 NULL，说明未 USE，请先 USE interviewmaster;

-- ── 渠道：一个品牌可有多条渠道（多账号 / 多计费入口 / 多版本）──
CREATE TABLE IF NOT EXISTS im_ai_channel (
  id                    BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  provider_code         VARCHAR(64)  NOT NULL COMMENT '预设厂商编码，自定义渠道为 custom',
  name                  VARCHAR(100) NOT NULL COMMENT '渠道名称（管理员可读，唯一）',
  channel_type          VARCHAR(20)  NOT NULL COMMENT 'OFFICIAL/AGGREGATOR/CUSTOM/PLAN',
  base_url              VARCHAR(255) NOT NULL COMMENT 'OpenAI 兼容 Base URL（不含 /chat/completions）',
  protocol              VARCHAR(32)  NOT NULL DEFAULT 'OPENAI_CHAT' COMMENT '协议，本期仅 OPENAI_CHAT',
  billing_type          VARCHAR(20)  NOT NULL DEFAULT 'UNKNOWN' COMMENT 'PAYG/SUBSCRIPTION/UNKNOWN',
  usage_policy          VARCHAR(20)  NOT NULL DEFAULT 'UNKNOWN' COMMENT 'ALLOWED/RESTRICTED/UNKNOWN，未知即禁止激活',
  policy_evidence       VARCHAR(500) NULL     COMMENT '用途/条款依据（官方链接或说明），禁止写入凭据',
  credential_ciphertext VARCHAR(2048) NULL    COMMENT 'Base64(AES-256-GCM 密文)，不存明文',
  nonce                 VARCHAR(64)  NULL     COMMENT 'Base64(12 字节 GCM nonce)',
  key_version           INT          NOT NULL DEFAULT 1 COMMENT '密钥版本，参与 GCM 附加认证数据',
  key_hint              VARCHAR(16)  NULL     COMMENT '末四位提示，仅用于人工核对',
  enabled               TINYINT      NOT NULL DEFAULT 1 COMMENT '1 启用 / 0 停用',
  revision              INT          NOT NULL DEFAULT 1 COMMENT '连接配置版本，变更即自增，供 CAS 与审计',
  catalog_last_success_at DATETIME   NULL     COMMENT '目录最后一次成功同步时间',
  catalog_last_attempt_at DATETIME   NULL     COMMENT '目录最后一次尝试时间',
  catalog_source        VARCHAR(20)  NULL     COMMENT 'ACCOUNT_API/OFFICIAL_CATALOG/MANUAL',
  catalog_last_error    VARCHAR(64)  NULL     COMMENT '目录同步错误分类（不含上游正文）',
  rotated_from_id       BIGINT       NULL     COMMENT '由哪条渠道轮换而来，NULL 表示首次创建',
  created_by            BIGINT       NOT NULL COMMENT '创建管理员 ID',
  created_at            DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at            DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_channel_name (name),
  KEY idx_channel_provider (provider_code),
  KEY idx_channel_enabled (enabled)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI 渠道（连接配置不可变，轮换新增记录）';

-- ── 模型目录：按渠道隔离，只做快照与标记，下架不删除历史引用 ──
CREATE TABLE IF NOT EXISTS im_ai_model (
  id                 BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键（接口中的 modelRecordId）',
  channel_id         BIGINT       NOT NULL COMMENT '所属渠道',
  model_id           VARCHAR(200) NOT NULL COLLATE utf8mb4_bin COMMENT '上游模型 ID，大小写敏感，可含 /',
  display_name       VARCHAR(200) NULL     COMMENT '显示名，可为空',
  source             VARCHAR(20)  NOT NULL COMMENT 'ACCOUNT_API/OFFICIAL_CATALOG/MANUAL',
  catalog_status     VARCHAR(20)  NOT NULL DEFAULT 'UNKNOWN' COMMENT 'PRESENT/MISSING/UNKNOWN',
  context_tokens     INT          NULL     COMMENT '上下文上限，未知为 NULL',
  max_output_tokens  INT          NULL     COMMENT '最大输出，未知为 NULL',
  streaming          TINYINT      NULL     COMMENT '流式能力：1 支持 / 0 不支持 / NULL 未知',
  json_mode          TINYINT      NULL     COMMENT '原生 JSON mode：1 支持 / 0 不支持 / NULL 未知',
  enabled            TINYINT      NOT NULL DEFAULT 1 COMMENT '1 启用 / 0 停用（使用中禁止停用）',
  last_seen_at       DATETIME     NULL     COMMENT '最近一次在目录中出现的时间',
  created_at         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_channel_model (channel_id, model_id),
  KEY idx_model_channel (channel_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI 模型目录快照';

-- ── 用途绑定：五个业务用途各一行；model_record_id 为 NULL 表示显式 legacy ──
CREATE TABLE IF NOT EXISTS im_ai_model_binding (
  id              BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  purpose         VARCHAR(32) NOT NULL COMMENT 'INTERVIEW/INTERVIEW_REPORT/RESUME/QUESTION_GENERATE/QUESTION_REVIEW',
  model_record_id BIGINT      NULL     COMMENT '绑定的本地模型记录；NULL 表示显式 legacy',
  revision        INT         NOT NULL DEFAULT 0 COMMENT 'CAS 版本，切换成功自增',
  updated_by      BIGINT      NULL     COMMENT '最近操作管理员 ID',
  updated_at      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_binding_purpose (purpose)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '业务用途与模型绑定';

-- ── 探测证据：绑定必须持有匹配当前候选与用途的短期成功探测（30 分钟）──
CREATE TABLE IF NOT EXISTS im_ai_model_probe (
  id               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  channel_id       BIGINT       NOT NULL COMMENT '渠道 ID',
  channel_revision INT          NOT NULL COMMENT '探测时的渠道版本，渠道变更后旧探测失效',
  model_record_id  BIGINT       NOT NULL COMMENT '本地模型记录 ID',
  model_id         VARCHAR(200) NOT NULL COMMENT '上游模型 ID 快照',
  purpose          VARCHAR(32)  NOT NULL COMMENT '探测目标用途',
  status           VARCHAR(10)  NOT NULL COMMENT 'PASS/FAIL',
  checks_json      VARCHAR(2048) NOT NULL COMMENT '各检查项结果 JSON，不含 prompt/正文',
  latency_ms       INT          NULL     COMMENT '总耗时',
  error_code       VARCHAR(64)  NULL     COMMENT '错误分类（不含上游正文）',
  created_by       BIGINT       NULL     COMMENT '操作管理员 ID',
  created_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  expires_at       DATETIME     NOT NULL COMMENT '过期时间（创建后 30 分钟）',
  PRIMARY KEY (id),
  KEY idx_probe_lookup (model_record_id, purpose, created_at),
  KEY idx_probe_channel (channel_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI 模型用途探测证据';

-- ── 审计：只读历史，不保存密钥、请求正文或用户内容 ──
CREATE TABLE IF NOT EXISTS im_ai_model_audit (
  id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  actor_id     BIGINT       NOT NULL COMMENT '操作管理员 ID',
  action       VARCHAR(40)  NOT NULL COMMENT 'CHANNEL_CREATE/CHANNEL_ROTATE/CHANNEL_UPDATE/MODEL_ADD/MODEL_PATCH/PROBE/BINDING_ACTIVATE/BINDING_RESTORE',
  purpose      VARCHAR(32)  NULL     COMMENT '涉及的业务用途',
  target       VARCHAR(200) NOT NULL COMMENT '操作对象描述（渠道/模型名称或 ID）',
  before_json  VARCHAR(2048) NULL    COMMENT '变更前脱敏快照',
  after_json   VARCHAR(2048) NULL    COMMENT '变更后脱敏快照',
  result       VARCHAR(20)  NOT NULL COMMENT 'SUCCESS/FAILED',
  request_id   VARCHAR(64)  NULL     COMMENT '链路追踪 ID',
  created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_audit_purpose (purpose, created_at),
  KEY idx_audit_created (created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI 模型管理操作审计';

-- ── 结果校验 ──
SELECT TABLE_NAME AS `表名`, TABLE_COMMENT AS `说明`
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME IN ('im_ai_channel', 'im_ai_model', 'im_ai_model_binding',
                      'im_ai_model_probe', 'im_ai_model_audit')
 ORDER BY TABLE_NAME;

SELECT COUNT(*) AS `绑定行数（应为 0，未绑定即 legacy）` FROM im_ai_model_binding;
