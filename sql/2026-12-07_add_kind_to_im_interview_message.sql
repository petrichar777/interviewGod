-- ============================================================
-- T-10 补齐（PRD v1.1 FR-07）：AI 消息类型独立落库
--
-- 背景：HINT（给点提示）/ REPHRASE（换个角度问）本来只存在于 Redis hash，
--       而 im_interview_message 没有 kind 列，导致 Redis 过期（2 天）后重建会话时
--       训练辅助消息退化成普通助手消息 —— 回放里的「训练辅助 · 不计分」标注消失，
--       报告也无法统计「提示 / 跳过」次数与被跳过的能力项。
--
-- 执行：mysql -h<host> -u<user> -p <db> < 2026-12-07_add_kind_to_im_interview_message.sql
-- 回滚：同目录 ..._rollback.sql
-- 幂等：先查 information_schema 再动态执行 DDL。
-- 影响：仅新增可空列，历史消息保持 NULL（按普通消息渲染），不改动既有列。
-- ============================================================

SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_message'
                  AND COLUMN_NAME = 'kind');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_interview_message ADD COLUMN kind VARCHAR(16) NULL COMMENT ''消息类型：ANSWER/QUESTION/HINT/REPHRASE；NULL 为历史消息'' AFTER role',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 校验：应返回 1 行
-- SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE FROM information_schema.COLUMNS
-- WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_interview_message'
--   AND COLUMN_NAME = 'kind';
