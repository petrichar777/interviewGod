-- ============================================================
-- T-05 回滚：删除面试场景三列
-- 幂等：列不存在时跳过。
-- ============================================================

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'target_company');
SET @ddl := IF(@exists > 0,
    'ALTER TABLE im_interview_session DROP COLUMN target_company',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'interview_round');
SET @ddl := IF(@exists > 0,
    'ALTER TABLE im_interview_session DROP COLUMN interview_round',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'target_level');
SET @ddl := IF(@exists > 0,
    'ALTER TABLE im_interview_session DROP COLUMN target_level',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
