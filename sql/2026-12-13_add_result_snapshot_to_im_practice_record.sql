-- ============================================================
-- 2026-12-13 im_practice_record 增加判题结果快照（B03 幂等回放）
--
-- 背景：
--   同一 attempt_id 重试必须返回与首次一致的结果。原实现只用 is_correct 回放，
--   但正确答案由当前题目选项推导，题目被判题后若被编辑，回放会给出不同答案。
--   同时保存「自动收录/移除错题」标记，避免重复请求一律返回 false。
--
-- 兼容：
--   三列均可空；旧记录保持 NULL，回放时回落到当前配置，行为与改动前一致。
--
-- 执行：
--   mysql -h<host> -P3306 -uInterviewMaster -p interviewmaster < 本文件
-- 依赖：2026-12-13_add_attempt_id_to_im_practice_record.sql 先执行
-- 幂等：列已存在即跳过，可重复执行
-- 回退：2026-12-13_add_result_snapshot_to_im_practice_record_rollback.sql
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;

-- 1) 判题正确选项快照
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_practice_record'
                  AND COLUMN_NAME = 'correct_answers');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_practice_record ADD COLUMN correct_answers VARCHAR(64) NULL COMMENT ''判题时的正确选项快照，用于幂等回放'' AFTER answered_at',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2) 自动加入错题快照
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_practice_record'
                  AND COLUMN_NAME = 'auto_added_mistake');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_practice_record ADD COLUMN auto_added_mistake TINYINT NULL COMMENT ''本次是否自动加入错题：0否/1是；NULL为未记录'' AFTER correct_answers',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3) 自动移除错题快照
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_practice_record'
                  AND COLUMN_NAME = 'auto_removed_mistake');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_practice_record ADD COLUMN auto_removed_mistake TINYINT NULL COMMENT ''本次是否自动移出错题：0否/1是；NULL为未记录'' AFTER auto_added_mistake',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4) 结果校验
SELECT COLUMN_NAME AS `字段`, COLUMN_TYPE AS `类型`, IS_NULLABLE AS `可空`, COLUMN_COMMENT AS `注释`
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 'im_practice_record'
   AND COLUMN_NAME IN ('correct_answers', 'auto_added_mistake', 'auto_removed_mistake')
 ORDER BY ORDINAL_POSITION;
