-- ============================================================
-- 2026-12-16 简历每日额度持久化占用账本 回退脚本
--
-- 默认只输出备份与核对清单，保留表和数据，不执行 DROP。
-- 发布回退应先回退应用版本、确认已切回旧额度口径并完成账本备份；
-- 仅在确认以上步骤后，才手动将下方 @allow_drop 改为 1 后执行删表。
--
-- 执行：mysql -h<host> -u<user> -p <db> < 2026-12-16_resume_daily_quota_ledger_rollback.sql
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;

SET @allow_drop := 0; -- 默认保留；仅确认备份与切回旧口径后改为 1

-- 回退前备份（请先导出下表结果）
SELECT user_id AS `用户ID`, quota_date AS `额度日期`, used_count AS `已占用次数`,
       updated_at AS `更新时间`
  FROM im_resume_daily_quota
 ORDER BY quota_date, user_id;

SET @table_exists := (
  SELECT COUNT(*) FROM information_schema.TABLES
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'im_resume_daily_quota'
);
SET @ddl := IF(@allow_drop = 1 AND @table_exists > 0,
    'DROP TABLE im_resume_daily_quota',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SELECT IF(@table_exists = 0, '表不存在',
  IF(@allow_drop = 1, '已显式删除', '已保留 im_resume_daily_quota 与数据（默认）')) AS `回退结果`;
