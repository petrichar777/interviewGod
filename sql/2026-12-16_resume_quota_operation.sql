-- ============================================================
-- 2026-12-16 同步简历优化额度占用/补偿持久事实（Q04 / R03）
--
-- 背景：
--   旧同步接口 POST /api/interviews/resume/optimize 在扣减额度后调用模型，
--   失败仅尝试一次内存释放；遇到数据库写失败或进程中断无法重试，可能静默少退。
--   本表记录每次同步调用的额度占用来源与补偿状态：
--     refund_state 0=占用中 / 1=已退款 / 2=已成功消费 / 3=待重试退款
--   失败与中断后可通过任务级条件更新幂等退款，不改变每日 5 次与赠送优先规则。
--
-- 执行顺序：
--   在 2026-12-16_resume_quota_compensation_fact.sql 与
--   2026-12-16_resume_daily_quota_ledger.sql 之后、发布新应用版本之前执行。
--
-- 幂等：CREATE TABLE IF NOT EXISTS，可重复执行。
-- 回退：2026-12-16_resume_quota_operation_rollback.sql（默认保留表与数据）
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;  -- 若为 NULL，说明未 USE，请先 USE interviewmaster;

CREATE TABLE IF NOT EXISTS im_resume_quota_operation (
  id           BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  op_id        VARCHAR(80) NOT NULL COMMENT '同步调用占用事实ID（幂等键）',
  user_id      BIGINT      NOT NULL COMMENT '用户ID',
  quota_hold   VARCHAR(64) NOT NULL COMMENT '占用来源：EXTRA / DAILY|yyyy-MM-dd',
  refund_state TINYINT     NOT NULL DEFAULT 0 COMMENT '0占用中 / 1已退款 / 2已成功消费 / 3待重试退款',
  created_at   DATETIME    NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at   DATETIME    NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_op_id (op_id),
  KEY idx_user_state_created (user_id, refund_state, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '同步简历优化额度占用与退款事实';

-- 结果校验
SELECT COLUMN_NAME AS `字段`, COLUMN_TYPE AS `类型`, IS_NULLABLE AS `可空`, COLUMN_DEFAULT AS `默认值`, COLUMN_COMMENT AS `注释`
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 'im_resume_quota_operation'
 ORDER BY ORDINAL_POSITION;

SELECT INDEX_NAME AS `索引`, NON_UNIQUE AS `非唯一`, GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) AS `字段`
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 'im_resume_quota_operation'
 GROUP BY INDEX_NAME, NON_UNIQUE
 ORDER BY INDEX_NAME;

-- 待恢复的同步额度操作（应用会在后续额度读取/占用时重试）
SELECT op_id AS `操作ID`, user_id AS `用户ID`, quota_hold AS `占用来源`, refund_state AS `状态`, created_at AS `创建时间`
  FROM im_resume_quota_operation
 WHERE refund_state IN (0, 3)
 ORDER BY id;
