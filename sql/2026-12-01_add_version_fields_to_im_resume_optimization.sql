-- ============================================================
-- RS-05：简历多版本（名称 / 目标岗位）
-- 目标：同一用户可按岗位保存多份优化记录，并支持两次优化的维度对比。
-- 影响：仅新增可空列，不改动既有列与索引，存量数据允许为空
--       （为空时后端按「简历 + 创建时间」生成展示名，不需要回填）。
-- 执行：mysql -h<host> -u<user> -p <db> < 2026-12-01_add_version_fields_to_im_resume_optimization.sql
-- 回滚：同目录 2026-12-01_add_version_fields_to_im_resume_optimization_rollback.sql
-- 注意：MySQL 8.0 的 ADD COLUMN 不支持 IF NOT EXISTS，重复执行前请先检查 information_schema。
-- ============================================================

ALTER TABLE im_resume_optimization
    ADD COLUMN resume_name VARCHAR(64) NULL COMMENT '简历版本名称（用户可命名，为空时后端生成）' AFTER task_id,
    ADD COLUMN target_job VARCHAR(128) NULL COMMENT '目标岗位，用于多岗位版本区分与对比' AFTER resume_name;

-- 历史列表按用户 + 时间倒序查询
ALTER TABLE im_resume_optimization
    ADD INDEX idx_user_id_id (user_id, id);

-- 校验：应返回 2 行
-- SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE
-- FROM information_schema.COLUMNS
-- WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_resume_optimization'
--   AND COLUMN_NAME IN ('resume_name', 'target_job');
