-- ============================================================
-- 回滚：2026-12-13_add_attempt_id_to_im_practice_record.sql
--
-- 影响：删除唯一索引与 attempt_id 列。
-- 注意：回滚后提交幂等能力失效，需同时回退后端到不含 attemptId 的版本；
--       旧记录中的 attempt_id 值会一并丢失，不做备份无法恢复。
-- 顺序：先停新写（关闭带 attemptId 的提交入口）→ 再执行本脚本。
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;

-- 1) 删除唯一索引
SET @exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_practice_record'
                  AND INDEX_NAME = 'uk_user_attempt');
SET @ddl := IF(@exists > 0,
    'ALTER TABLE im_practice_record DROP INDEX uk_user_attempt',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2) 删除列
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_practice_record'
                  AND COLUMN_NAME = 'attempt_id');
SET @ddl := IF(@exists > 0,
    'ALTER TABLE im_practice_record DROP COLUMN attempt_id',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SELECT COLUMN_NAME AS `剩余字段`
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 'im_practice_record'
 ORDER BY ORDINAL_POSITION;
