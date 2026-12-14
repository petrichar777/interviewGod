-- 先回滚后端程序，再执行；会丢弃本次新增的运行状态快照。
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_interview_session' AND COLUMN_NAME = 'runtime_state_json');
SET @ddl := IF(@exists > 0, 'ALTER TABLE im_interview_session DROP COLUMN runtime_state_json', 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
