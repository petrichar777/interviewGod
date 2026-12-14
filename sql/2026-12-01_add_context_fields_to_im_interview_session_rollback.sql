-- ============================================================
-- 回滚脚本：撤销 IM-03 / PE-04 引入的会话上下文字段
-- 对应迁移：2026-12-01_add_context_fields_to_im_interview_session.sql
--
-- ⚠️ 数据丢失警告：执行后 resume_context / jd_text / brief_json
--    三列中的全部内容将被永久删除，且不可恢复。
--    执行前请先备份：
--      CREATE TABLE im_interview_session_bak_20261201 AS SELECT * FROM im_interview_session;
--    或导出：
--      mysqldump -h<host> -u<user> -p <db> im_interview_session > im_interview_session_20261201.sql
--
-- 使用条件：仅当新版后端已回退、旧版代码不再读取这三列时执行，
--          否则正在运行的实例会因 "Unknown column" 报错。
-- ============================================================

ALTER TABLE im_interview_session
    DROP COLUMN brief_json,
    DROP COLUMN jd_text,
    DROP COLUMN resume_context;

-- 校验：应返回 0 行
-- SELECT COLUMN_NAME FROM information_schema.COLUMNS
-- WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_interview_session'
--   AND COLUMN_NAME IN ('resume_context', 'jd_text', 'brief_json');
