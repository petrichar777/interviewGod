-- ============================================================
-- T-08（PRD v1.1 FR-08）：AI 消息的点评内容独立存储
--
-- 背景：当前「回答点评 + 下一问」拼在同一条 content 里（`### 回答点评` / `### 下一问`），
--       前端只能靠标题切分。新增 review_content 后前端优先读结构化字段，
--       缺失时仍回退标题切分，历史消息不受影响。
--
-- 执行：mysql -h<host> -u<user> -p <db> < 2026-12-06_add_review_content_to_im_interview_message.sql
-- 回滚：同目录 ..._rollback.sql
-- 幂等：先查 information_schema 再动态执行 DDL。
-- 影响：仅新增可空列，存量消息保持 NULL，不改动既有列。
-- ============================================================

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_message'
                  AND COLUMN_NAME = 'review_content');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_interview_message ADD COLUMN review_content TEXT NULL COMMENT ''逐轮点评原文（与 content 的问题部分分离；NULL 表示历史消息需按标题切分）'' AFTER content',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 校验：应返回 1 行
-- SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE FROM information_schema.COLUMNS
-- WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_interview_message'
--   AND COLUMN_NAME = 'review_content';
