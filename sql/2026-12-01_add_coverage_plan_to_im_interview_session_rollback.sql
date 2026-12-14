-- ============================================================
-- IM-08 回滚：删除覆盖计划列
-- 执行：mysql -h<host> -u<user> -p <db> < 2026-12-01_add_coverage_plan_to_im_interview_session_rollback.sql
-- ============================================================

ALTER TABLE im_interview_session DROP COLUMN coverage_plan;
