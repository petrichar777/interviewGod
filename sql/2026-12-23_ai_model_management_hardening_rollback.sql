-- ============================================================
-- 2026-12-23 AI 模型管理加固 回退脚本
--
-- 回退顺序（先回退应用，再决定是否删列）：
--   1) 先回退到不依赖 metadata_evidence 的应用版本；
--   2) 默认保留该列与数据（@allow_drop = 0），仅输出核对清单；
--   3) 只有在确认旧版本正常、已完成备份且业务允许后，才可显式改为 @allow_drop = 1 删除列。
--
-- 注意：新版本写入的 metadata_evidence 是预算依据，删列后需重新维护。
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;

SET @allow_drop := 0; -- 默认保留；仅确认已回退应用并完成备份后改为 1

SELECT id AS `模型记录ID`, model_id AS `模型ID`, max_output_tokens AS `输出上限`,
       metadata_evidence AS `预算依据`
  FROM im_ai_model
 WHERE metadata_evidence IS NOT NULL
 ORDER BY id
 LIMIT 200;

SET @has_metadata_evidence := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'im_ai_model'
     AND COLUMN_NAME = 'metadata_evidence'
);

SET @ddl := IF(
  @allow_drop = 1 AND @has_metadata_evidence > 0,
  'ALTER TABLE im_ai_model DROP COLUMN metadata_evidence',
  'DO 0'
);
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SELECT IF(@has_metadata_evidence = 0, '列不存在',
  IF(@allow_drop = 1, '已显式删除 metadata_evidence 列',
     '已保留 metadata_evidence 列与数据（默认）')) AS `回退结果`;
