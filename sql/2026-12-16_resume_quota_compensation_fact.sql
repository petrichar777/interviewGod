-- ============================================================
-- 2026-12-16 简历优化额度补偿持久化事实（BE-03 / 11-D）
--
-- 背景：
--   原实现把额度占用来源（EXTRA / DAILY|yyyy-MM-dd）和退款幂等标记只放在 Redis
--   TTL 键中。Redis 丢失键或进程在「拿到退款锁后、真正释放前」崩溃时，会永久少退
--   或重复退。本迁移在任务行上持久化占用来源与退款状态，作为补偿事实：
--     quota_hold      占用的额度来源：EXTRA / DAILY|yyyy-MM-dd
--     quota_refunded  是否已完成退款：0 否 / 1 是（仅实际退成功后置 1）
--   判断/重试顺序：数据库事实 → 释放额度 → 更新退款状态 → 失效缓存。
--
-- 执行：
--   mysql -h<host> -P3306 -uInterviewMaster -p interviewmaster < 本文件
--
-- 幂等：列已存在即跳过，可重复执行
-- 回退：2026-12-16_resume_quota_compensation_fact_rollback.sql
--   回退前必须先回退应用版本；历史任务在旧版本上仍按 Redis hold 键兼容处理。
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;  -- 若为 NULL，说明未 USE，请先 USE interviewmaster;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_resume_optimization'
                  AND COLUMN_NAME = 'quota_hold');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_resume_optimization ADD COLUMN quota_hold VARCHAR(64) NULL COMMENT ''额度占用来源：EXTRA / DAILY|yyyy-MM-dd'' AFTER error_message',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_resume_optimization'
                  AND COLUMN_NAME = 'quota_refunded');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_resume_optimization ADD COLUMN quota_refunded TINYINT NOT NULL DEFAULT 0 COMMENT ''额度是否已退款：0否 / 1是'' AFTER quota_hold',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 结果校验
SELECT COLUMN_NAME AS `字段`, COLUMN_TYPE AS `类型`, IS_NULLABLE AS `可空`, COLUMN_DEFAULT AS `默认值`, COLUMN_COMMENT AS `注释`
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 'im_resume_optimization'
   AND COLUMN_NAME IN ('quota_hold', 'quota_refunded')
 ORDER BY ORDINAL_POSITION;
