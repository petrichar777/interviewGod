-- ============================================================
-- IM-03（并预留 PE-04）：面试会话上下文持久化
-- 目标：Redis（2天 TTL）过期后仍可重建简历 / JD / brief 上下文，
--       避免继续作答时 AI 拿不到岗位与项目信息而追问退化。
-- 影响：仅新增可空列，不改动既有列与索引，存量数据允许为空。
-- 执行：mysql -h<host> -u<user> -p <db> < 2026-12-01_add_context_fields_to_im_interview_session.sql
-- 回滚：同目录 2026-12-01_add_context_fields_to_im_interview_session_rollback.sql
-- 注意：MySQL 8.0 的 ADD COLUMN 不支持 IF NOT EXISTS（8.0.29+ 部分语法），
--       重复执行前请先用 information_schema 检查，或使用配套校验脚本。
-- ============================================================

ALTER TABLE im_interview_session
    ADD COLUMN resume_context LONGTEXT NULL COMMENT '简历上下文（脱敏后，用于 AI 追问）' AFTER title,
    ADD COLUMN jd_text LONGTEXT NULL COMMENT '岗位 JD 原文' AFTER resume_context,
    ADD COLUMN brief_json LONGTEXT NULL COMMENT '结构化面试资料 brief JSON（PE-04 使用）' AFTER jd_text;

-- 校验：应返回 3 行
-- SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE
-- FROM information_schema.COLUMNS
-- WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_interview_session'
--   AND COLUMN_NAME IN ('resume_context', 'jd_text', 'brief_json');
