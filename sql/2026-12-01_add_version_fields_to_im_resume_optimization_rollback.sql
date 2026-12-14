-- ============================================================
-- RS-05 回滚：删除简历版本字段与索引
-- 执行：mysql -h<host> -u<user> -p <db> < 2026-12-01_add_version_fields_to_im_resume_optimization_rollback.sql
-- ============================================================

ALTER TABLE im_resume_optimization DROP INDEX idx_user_id_id;

ALTER TABLE im_resume_optimization
    DROP COLUMN target_job,
    DROP COLUMN resume_name;
