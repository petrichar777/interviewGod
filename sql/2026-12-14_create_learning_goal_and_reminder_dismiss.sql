-- ============================================================
-- 2026-12-14 个人周目标 + 首页复盘提醒忽略记录（V1.3 13-C / 13-D）
--
-- 目标：
--   1) im_user_learning_goal           每人一条周目标，记录周题量与更新时间
--   2) im_dashboard_reminder_dismiss   按「用户 + 报告」去重的忽略记录
--
-- 执行：
--   mysql -h<host> -P3306 -uInterviewMaster -p interviewmaster < 本文件
--
-- 幂等：建表 IF NOT EXISTS；可重复执行
-- 回退：2026-12-14_create_learning_goal_and_reminder_dismiss_rollback.sql
--       （回退只删新表，不影响题库、作答记录与历史报告）
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;  -- 若为 NULL，说明未 USE，请先 USE interviewmaster;

-- ------------------------------------------------------------
-- 1) 个人周目标
--    按用户唯一：一个用户只保留一条有效目标，重复保存即覆盖
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS im_user_learning_goal (
  user_id              BIGINT   NOT NULL COMMENT '用户ID',
  weekly_question_goal INT      NOT NULL DEFAULT 20 COMMENT '周目标题量（按有效作答次数计）',
  created_at           DATETIME NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at           DATETIME NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后保存时间',
  PRIMARY KEY (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '个人学习周目标：按用户唯一';

-- ------------------------------------------------------------
-- 2) 首页复盘提醒忽略记录
--    按「用户 + 报告场次」唯一：同一场报告关闭一次后不再反复弹出；
--    新报告产生新的 session_id，会重新提醒
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS im_dashboard_reminder_dismiss (
  id           BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  user_id      BIGINT   NOT NULL COMMENT '用户ID',
  session_id   BIGINT   NOT NULL COMMENT '面试报告场次ID',
  dismissed_at DATETIME NULL DEFAULT CURRENT_TIMESTAMP COMMENT '忽略时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_session (user_id, session_id),
  KEY idx_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '首页复盘提醒忽略记录：按用户与报告去重';

-- ------------------------------------------------------------
-- 3) 结果校验
-- ------------------------------------------------------------
SELECT TABLE_NAME AS `新表`, TABLE_COMMENT AS `说明`
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME IN ('im_user_learning_goal', 'im_dashboard_reminder_dismiss')
 ORDER BY TABLE_NAME;

-- 执行后可用以下语句核对（无数据时返回空，属正常）：
--   SELECT * FROM im_user_learning_goal ORDER BY updated_at DESC LIMIT 20;
--   SELECT * FROM im_dashboard_reminder_dismiss ORDER BY id DESC LIMIT 20;
