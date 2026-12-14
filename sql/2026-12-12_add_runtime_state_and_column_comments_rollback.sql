-- ============================================================
-- 回滚：2026-12-12_add_runtime_state_and_column_comments.sql
--
-- 注意：字段注释无业务副作用，不在回滚范围内；本脚本只回滚新增列。
-- 删除 runtime_state_json 会丢失已写入的运行状态快照（轮次/动作/计时），
-- 仅在确认该版本后端未使用该字段时执行。
-- ============================================================

SET NAMES utf8mb4;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'runtime_state_json');
SET @ddl := IF(@exists = 1,
    'ALTER TABLE im_interview_session DROP COLUMN runtime_state_json',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SELECT COLUMN_NAME, COLUMN_TYPE, COLUMN_COMMENT
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 'im_interview_session'
   AND COLUMN_NAME IN ('runtime_state_json', 'report_advice_json');
