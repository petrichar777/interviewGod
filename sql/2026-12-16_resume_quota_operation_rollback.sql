-- ============================================================
-- 2026-12-16 同步简历优化额度占用事实 回退脚本
--
-- 默认只输出备份与核对清单，保留表和数据，不执行 DROP。
-- 发布回退应先回退应用版本并确认待退款操作已处理；仅在确认已备份且
-- 业务不再需要本表对账依据时，才手动将下方 @allow_drop 改为 1 后执行。
--
-- 执行：mysql -h<host> -u<user> -p <db> < 2026-12-16_resume_quota_operation_rollback.sql
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;

SET @allow_drop := 0; -- 默认保留；仅确认备份与核对完成后改为 1

-- 回退前核对：待退款/占用中操作清单，请先导出备份
SELECT op_id AS `操作ID`, user_id AS `用户ID`, quota_hold AS `占用来源`,
       refund_state AS `状态`, created_at AS `创建时间`, updated_at AS `更新时间`
  FROM im_resume_quota_operation
 ORDER BY id;

SELECT COUNT(*) AS `待处理操作数（应为0）`
  FROM im_resume_quota_operation
 WHERE refund_state IN (0, 3);

SET @table_exists := (
  SELECT COUNT(*) FROM information_schema.TABLES
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'im_resume_quota_operation'
);
SET @ddl := IF(@allow_drop = 1 AND @table_exists > 0,
    'DROP TABLE im_resume_quota_operation',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SELECT IF(@table_exists = 0, '表不存在',
  IF(@allow_drop = 1, '已显式删除', '已保留 im_resume_quota_operation 与数据（默认）')) AS `回退结果`;
