-- ============================================================
-- 回滚：2026-12-13_add_result_snapshot_to_im_practice_record.sql
--
-- 影响：删除三列判题结果快照。删除后旧 attempt 重试仍可依据 is_correct 回放，
--       但正确答案会按当前题目配置重算，自动收录/移除标记一律回落到当前状态。
-- 顺序：先停新写（关闭带 attemptId 的提交入口）→ 再执行。
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_practice_record'
                  AND COLUMN_NAME = 'auto_removed_mistake');
SET @ddl := IF(@exists > 0,
    'ALTER TABLE im_practice_record DROP COLUMN auto_removed_mistake',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_practice_record'
                  AND COLUMN_NAME = 'auto_added_mistake');
SET @ddl := IF(@exists > 0,
    'ALTER TABLE im_practice_record DROP COLUMN auto_added_mistake',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_practice_record'
                  AND COLUMN_NAME = 'correct_answers');
SET @ddl := IF(@exists > 0,
    'ALTER TABLE im_practice_record DROP COLUMN correct_answers',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SELECT COLUMN_NAME AS `剩余字段`
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 'im_practice_record'
 ORDER BY ORDINAL_POSITION;
