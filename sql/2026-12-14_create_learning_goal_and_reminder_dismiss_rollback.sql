-- ============================================================
-- 回滚：2026-12-14_create_learning_goal_and_reminder_dismiss.sql
--
-- 目标：把 V1.3 首页切回旧看板时「保留目标数据」。
--       本脚本只做只读核对，不删除任何表或数据。
--
-- 为什么不再 DROP：
--   im_user_learning_goal 存的是用户自己设的周目标，属于用户数据，
--   排期 §09 明确要求「异常切回旧看板，保留目标」。
--   删表不可恢复，不能作为默认回滚动作。
--
-- 正确顺序：
--   1) 关闭首页新入口（前端回退到不含 /dashboard/today 的版本）；
--   2) 执行本脚本核对表与数据仍在；
--   3) 后端保留新表与 Mapper，不调用即为停用，无需删表。
--
-- 如确需清理（仅限确认无用的测试库）：
--   先备份两张表，再手动执行文件末尾的清理语句，且不要在生产库执行。
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;

-- 1) 表仍在
SELECT TABLE_NAME AS `保留表`, TABLE_COMMENT AS `说明`
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME IN ('im_user_learning_goal', 'im_dashboard_reminder_dismiss')
 ORDER BY TABLE_NAME;

-- 2) 数据仍在（数量用于确认回滚前后一致）
SELECT COUNT(*) AS `周目标条数` FROM im_user_learning_goal;
SELECT COUNT(*) AS `提醒忽略条数` FROM im_dashboard_reminder_dismiss;

-- 3) 抽查最近修改的目标，确认没有被清空
SELECT user_id AS `用户ID`, weekly_question_goal AS `周目标题量`, updated_at AS `更新时间`
  FROM im_user_learning_goal
 ORDER BY updated_at DESC
 LIMIT 10;

-- ------------------------------------------------------------
-- 可选清理（默认注释，生产库禁止执行；执行前必须先备份）
-- ------------------------------------------------------------
-- CREATE TABLE im_user_learning_goal_bak_20261214 AS SELECT * FROM im_user_learning_goal;
-- CREATE TABLE im_dashboard_reminder_dismiss_bak_20261214 AS SELECT * FROM im_dashboard_reminder_dismiss;
-- DROP TABLE IF EXISTS im_dashboard_reminder_dismiss;
-- DROP TABLE IF EXISTS im_user_learning_goal;
