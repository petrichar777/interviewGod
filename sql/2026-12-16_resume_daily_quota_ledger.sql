-- ============================================================
-- 2026-12-16 简历每日额度持久化占用账本（R03 / BE-03）
--
-- 背景：
--   每日简历优化额度此前只存在 Redis 计数键 resume:daily:{userId}:{date}，
--   Redis 丢键或退款标记丢失时无法判断真实占用，可能误减其他任务的占用或重复退还。
--   本表把「用户 + 日期」的已占用次数持久化为事实来源：
--     - 占额：同事务 INSERT IGNORE + 条件 UPDATE（used_count < 5）原子递增；
--     - 退款：与任务行 quota_refunded 在同一 UPDATE 中原子完成，任务粒度幂等；
--     - Redis 计数仅作缓存，可随时按本表重建。
--
-- 执行顺序（明确升级窗口）：
--   1) 维护窗口内停止旧版本写入（旧版 /resume/optimize 与异步写入口），记录切换时间；
--   2) 备份，执行 2026-12-16_resume_quota_compensation_fact.sql（任务行 quota_hold/quota_refunded）；
--   3) 执行本脚本建账本并回填已有 DAILY 任务占用；输出待重试退款/在途任务清单冻结迁移；
--   4) 执行 2026-12-16_resume_quota_operation.sql（同步接口操作事实）；
--   5) 发布支持账本的新应用版本后再恢复流量。
--
-- 当日旧用量处理（Q01）：
--   本脚本无法读取 Redis。新应用首个请求若发现当日账本无记录，会读取 Redis 当日计数
--   高水位并写入账本（raiseDailyQuotaUsed 只增不减）；旧计数为 5 时首个请求直接拒绝，
--   旧计数为 3 时最多再成功 2 次。若账本无记录且 Redis 不可用，应用返回 503，
--   不会按 0 已用发放额度。
--
-- 执行：
--   mysql -h<host> -P3306 -uInterviewMaster -p interviewmaster < 本文件
--
-- 幂等：建表 IF NOT EXISTS；回填按 (user_id, quota_date) 取较大值，可重复执行。
-- 回退：2026-12-16_resume_daily_quota_ledger_rollback.sql（默认保留表与数据，先回退应用版本）
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;  -- 若为 NULL，说明未 USE，请先 USE interviewmaster;

CREATE TABLE IF NOT EXISTS im_resume_daily_quota (
  user_id     BIGINT    NOT NULL COMMENT '用户ID',
  quota_date  DATE      NOT NULL COMMENT '额度日期（服务器本地日期，与每日重置口径一致）',
  used_count  INT       NOT NULL DEFAULT 0 COMMENT '当日已占用次数（上限 5）',
  created_at  DATETIME  NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at  DATETIME  NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (user_id, quota_date),
  KEY idx_quota_date (quota_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '简历每日额度持久化占用账本';

-- 从已有任务行回填当前占用事实（quota_refunded = 0 的任务仍占用额度，含待重试退款）
-- 说明：旧版本历史任务若 quota_hold 为空，无法从库还原其当日占用，保留 Redis 旧缓存兼容；
--      需要人工核对时可查询下方校验 SQL 的待退款任务清单。
SET @has_quota_hold := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'im_resume_optimization'
     AND COLUMN_NAME = 'quota_hold'
);
SET @has_quota_refunded := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'im_resume_optimization'
     AND COLUMN_NAME = 'quota_refunded'
);

SET @backfill_sql := IF(
  @has_quota_hold > 0 AND @has_quota_refunded > 0,
  'INSERT INTO im_resume_daily_quota (user_id, quota_date, used_count)
   SELECT user_id, STR_TO_DATE(SUBSTRING(quota_hold, 7), ''%Y-%m-%d''), COUNT(*)
     FROM im_resume_optimization
    WHERE quota_hold LIKE ''DAILY|%''
      AND quota_refunded = 0
      AND STR_TO_DATE(SUBSTRING(quota_hold, 7), ''%Y-%m-%d'') IS NOT NULL
    GROUP BY user_id, STR_TO_DATE(SUBSTRING(quota_hold, 7), ''%Y-%m-%d'')
   ON DUPLICATE KEY UPDATE used_count = GREATEST(used_count, VALUES(used_count))',
  'SELECT ''缺少 quota_hold/quota_refunded 列，跳过任务行回填，请先执行 2026-12-16_resume_quota_compensation_fact.sql'' AS `回填提示`'
);
PREPARE stmt FROM @backfill_sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 结果校验
SELECT COLUMN_NAME AS `字段`, COLUMN_TYPE AS `类型`, IS_NULLABLE AS `可空`, COLUMN_DEFAULT AS `默认值`
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 'im_resume_daily_quota'
 ORDER BY ORDINAL_POSITION;

SELECT INDEX_NAME AS `索引`, NON_UNIQUE AS `非唯一`, GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) AS `字段`
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 'im_resume_daily_quota'
 GROUP BY INDEX_NAME, NON_UNIQUE
 ORDER BY INDEX_NAME;

SELECT COUNT(*) AS `账本行数`, COALESCE(SUM(used_count), 0) AS `合计占用次数`
  FROM im_resume_daily_quota;

-- 待重试退款任务（FAILED 且未标记退款），应用重试读取时会按任务行继续补偿
SELECT task_id AS `任务ID`, user_id AS `用户ID`, quota_hold AS `占用来源`, status AS `状态`, quota_refunded AS `已退款`
  FROM im_resume_optimization
 WHERE status = 'FAILED' AND quota_refunded = 0
 ORDER BY id;
