-- ============================================================
-- 2026-12-23 AI 模型管理加固（M07-AI-01 审查返修）
--
-- 背景：
--   独立审查报告 AI-R01 要求：输出/上下文预算元数据必须能追溯官方依据，
--   未知预算不可激活简历用途；目录同步与手工维护都需要记录依据来源。
--   本迁移为 im_ai_model 增加 metadata_evidence 列，与 2026-12-21 建表脚本配套。
--
-- 执行顺序：
--   1) 先执行 2026-12-21_create_ai_model_management.sql（五张表已存在）；
--   2) 在维护窗口执行本脚本（仅新增可空列，不锁业务旧表，可重复执行）；
--   3) 部署包含审查返修的后端版本；
--   4) 确认无误后再由运维显式设置 AI_CONFIG_ENABLED=true 启用后台绑定
--      （application.yml 默认 false，未完成迁移/主密钥前全部用途走 legacy）。
--
-- 幂等：按 information_schema 判断列是否存在，可重复执行。
-- 回退：2026-12-23_ai_model_management_hardening_rollback.sql（默认保留列与数据）。
-- 历史值处理：旧行 metadata_evidence 为 NULL（旧版本从未采集预算证据），
--   对应模型在简历用途探测会明确失败，需刷新目录或由管理员补充官方依据后才能激活。
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;  -- 若为 NULL，说明未 USE，请先 USE interviewmaster;

SET @has_metadata_evidence := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'im_ai_model'
     AND COLUMN_NAME = 'metadata_evidence'
);

SET @ddl := IF(
  @has_metadata_evidence = 0,
  'ALTER TABLE im_ai_model ADD COLUMN metadata_evidence VARCHAR(500) NULL COMMENT ''输出/上下文预算依据（官方链接或说明，不含凭据）'' AFTER json_mode',
  'DO 0'
);
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 结果校验：列应存在且为 NULL 允许
SELECT COLUMN_NAME AS `字段`, COLUMN_TYPE AS `类型`, IS_NULLABLE AS `可空`, COLUMN_COMMENT AS `说明`
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 'im_ai_model'
   AND COLUMN_NAME IN ('context_tokens', 'max_output_tokens', 'streaming', 'json_mode', 'metadata_evidence')
 ORDER BY ORDINAL_POSITION;

-- 数据核对：已有模型预算/能力与依据缺失情况（用于决定是否刷新目录或补充依据）
SELECT id AS `模型记录ID`, model_id AS `模型ID`,
       context_tokens AS `上下文`, max_output_tokens AS `输出上限`,
       streaming AS `流式`, json_mode AS `JSON模式`,
       metadata_evidence AS `预算依据`
  FROM im_ai_model
 ORDER BY id
 LIMIT 100;

SELECT COUNT(*) AS `缺少输出上限依据的模型数`
  FROM im_ai_model
 WHERE max_output_tokens IS NOT NULL
   AND (metadata_evidence IS NULL OR TRIM(metadata_evidence) = '');
