-- ============================================================
-- 2026-12-13 im_practice_record 增加请求标识 attempt_id（11-B 提交幂等）
--
-- 背景：
--   同一用户同一次提交必须唯一；网络重试要返回原判题结果，
--   复练生成新的 attempt_id。旧记录允许为空，不受唯一约束影响
--   （MySQL 唯一索引允许多个 NULL）。
--
-- 执行：
--   mysql -h<host> -P3306 -uInterviewMaster -p interviewmaster < 本文件
--   建议先执行「0) 前置校验」查看是否存在历史重复值，再执行建列与索引。
--
-- 幂等：列/索引已存在即跳过，可重复执行
-- 回退：2026-12-13_add_attempt_id_to_im_practice_record_rollback.sql
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 0) 前置校验：必须已选中 interviewmaster 库
-- ------------------------------------------------------------
SELECT DATABASE() AS `当前库`;  -- 若为 NULL，说明未 USE，请先 USE interviewmaster;

-- 0.1 历史重复值检查：结果为空才可直接加唯一索引
SELECT user_id AS `用户ID`, attempt_id AS `提交标识`, COUNT(*) AS `重复条数`
  FROM im_practice_record
 WHERE attempt_id IS NOT NULL
   AND attempt_id <> ''
 GROUP BY user_id, attempt_id
HAVING COUNT(*) > 1;

-- ------------------------------------------------------------
-- 1) 列：attempt_id
-- ------------------------------------------------------------
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_practice_record'
                  AND COLUMN_NAME = 'attempt_id');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_practice_record ADD COLUMN attempt_id VARCHAR(64) NULL COMMENT ''提交标识：同一用户同一次提交唯一，用于重试幂等'' AFTER question_id',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 空字符串统一视为未提供（避免唯一索引把多个空串判为冲突）
UPDATE im_practice_record SET attempt_id = NULL WHERE attempt_id = '';

-- ------------------------------------------------------------
-- 2) 唯一索引：(user_id, attempt_id)
-- ------------------------------------------------------------
SET @exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_practice_record'
                  AND INDEX_NAME = 'uk_user_attempt');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_practice_record ADD UNIQUE KEY uk_user_attempt (user_id, attempt_id)',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 3) 结果校验
-- ------------------------------------------------------------
SELECT COLUMN_NAME AS `字段`, COLUMN_TYPE AS `类型`, IS_NULLABLE AS `可空`, COLUMN_COMMENT AS `注释`
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 'im_practice_record'
   AND COLUMN_NAME = 'attempt_id';

SELECT INDEX_NAME AS `索引`, COLUMN_NAME AS `字段`, SEQ_IN_INDEX AS `序号`, NON_UNIQUE AS `非唯一`
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 'im_practice_record'
   AND INDEX_NAME = 'uk_user_attempt'
 ORDER BY SEQ_IN_INDEX;
