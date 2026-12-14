-- 先于本次后端部署执行。仅新增可空字段；不改变历史业务字段。
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_interview_session' AND COLUMN_NAME = 'runtime_state_json');
SET @ddl := IF(@exists = 0,
 'ALTER TABLE im_interview_session ADD COLUMN runtime_state_json LONGTEXT NULL COMMENT ''运行状态快照：轮次、动作、计时、功能位''', 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
