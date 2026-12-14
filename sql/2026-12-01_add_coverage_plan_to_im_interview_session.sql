-- ============================================================
-- IM-08：岗位能力覆盖计划持久化
-- 目标：Redis（2天 TTL）过期后仍能恢复覆盖清单，报告页覆盖率不丢失。
-- 影响：仅新增可空列，不改动既有列与索引。
-- 执行：mysql -h<host> -u<user> -p <db> < 2026-12-01_add_coverage_plan_to_im_interview_session.sql
-- 回滚：同目录 2026-12-01_add_coverage_plan_to_im_interview_session_rollback.sql
-- 注意：MySQL 8.0 的 ADD COLUMN 不支持 IF NOT EXISTS，重复执行前请先检查 information_schema。
-- ============================================================

ALTER TABLE im_interview_session
    ADD COLUMN coverage_plan LONGTEXT NULL COMMENT '岗位能力覆盖计划 JSON（IM-08，含每项覆盖结果）' AFTER brief_json;

-- 校验：应返回 1 行
-- SELECT COLUMN_NAME, COLUMN_TYPE
-- FROM information_schema.COLUMNS
-- WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_interview_session'
--   AND COLUMN_NAME = 'coverage_plan';
