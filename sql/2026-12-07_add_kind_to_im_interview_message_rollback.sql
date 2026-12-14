-- ============================================================
-- 回滚：删除 im_interview_message.kind（T-10 补齐）
-- 执行：mysql -h<host> -u<user> -p <db> < 2026-12-07_add_kind_to_im_interview_message_rollback.sql
-- 幂等：先判列是否存在再删。
-- ============================================================

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_message'
                  AND COLUMN_NAME = 'kind');
SET @ddl := IF(@exists > 0, 'ALTER TABLE im_interview_message DROP COLUMN kind', 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
