-- ============================================================
-- T-01 回滚：删除模拟面试体验升级新增的 5 个字段
--
-- 执行：mysql -h<host> -u<user> -p <db> < 2026-12-05_add_experience_upgrade_fields_rollback.sql
--
-- 幂等性：列不存在时跳过，可重复执行。
--
-- 警告：回滚会丢失这些列中的全部数据（阶段、训练模式、反问内容、
--       参考答法、专项来源）。回滚前请确认：
--       1) 已停止服务端新版本进程（旧代码不认这些列，但新代码会读）
--       2) 若需保留数据，先 SELECT 导出到备份表
-- ============================================================

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'retrain_from_session_id');
SET @ddl := IF(@exists > 0, 'ALTER TABLE im_interview_session DROP COLUMN retrain_from_session_id', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'report_advice_json');
SET @ddl := IF(@exists > 0, 'ALTER TABLE im_interview_session DROP COLUMN report_advice_json', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'reverse_qa_json');
SET @ddl := IF(@exists > 0, 'ALTER TABLE im_interview_session DROP COLUMN reverse_qa_json', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'simulation_mode');
SET @ddl := IF(@exists > 0, 'ALTER TABLE im_interview_session DROP COLUMN simulation_mode', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'interview_phase');
SET @ddl := IF(@exists > 0, 'ALTER TABLE im_interview_session DROP COLUMN interview_phase', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
