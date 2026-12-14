-- ============================================================
-- T-08 回滚：删除 im_interview_message.review_content
-- 幂等：列不存在时跳过。
-- ============================================================

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_message'
                  AND COLUMN_NAME = 'review_content');
SET @ddl := IF(@exists > 0,
    'ALTER TABLE im_interview_message DROP COLUMN review_content',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
