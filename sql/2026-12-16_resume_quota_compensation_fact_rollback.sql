-- ============================================================
-- 回滚：2026-12-16_resume_quota_compensation_fact.sql
--
-- 仅在应用已回退到不读写 quota_hold / quota_refunded 的版本后执行。
-- 删除列会丢失未完成任务的额度占用来源，回退前请先核对：
--   SELECT task_id, status, quota_hold, quota_refunded
--     FROM im_resume_optimization
--    WHERE status = 'PROCESSING' OR (status = 'FAILED' AND quota_refunded = 0);
-- 对未退款任务先按原流程处理，避免直接删列后无法补偿。
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_resume_optimization'
                  AND COLUMN_NAME = 'quota_refunded');
SET @ddl := IF(@exists > 0, 'ALTER TABLE im_resume_optimization DROP COLUMN quota_refunded', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_resume_optimization'
                  AND COLUMN_NAME = 'quota_hold');
SET @ddl := IF(@exists > 0, 'ALTER TABLE im_resume_optimization DROP COLUMN quota_hold', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SELECT TABLE_NAME AS `表`, COLUMN_NAME AS `仍存在的列`
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 'im_resume_optimization'
   AND COLUMN_NAME IN ('quota_hold', 'quota_refunded');
