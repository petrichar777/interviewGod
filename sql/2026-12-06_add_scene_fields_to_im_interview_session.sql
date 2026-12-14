-- ============================================================
-- T-05（PRD v1.1 FR-01）：面试场景字段 —— 目标职级 / 面试轮次 / 目标公司
--
-- 目的：让开场说明与追问 prompt 能体现「高级 / 三面 / 某公司」这类场景，
--       并在 Redis（2 天 TTL）过期后仍可恢复。
--
-- 执行：mysql -h<host> -u<user> -p <db> < 2026-12-06_add_scene_fields_to_im_interview_session.sql
-- 回滚：同目录 2026-12-06_add_scene_fields_to_im_interview_session_rollback.sql
--
-- 幂等性：先查 information_schema 再动态执行 DDL，可重复执行；已存在列跳过。
-- 影响面：仅新增可空列，历史行保持 NULL（前端按默认「中级 / 一面 / 空公司」渲染）。
-- ============================================================

-- 1) target_level：目标职级（JUNIOR/MID/SENIOR/EXPERT）
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'target_level');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_interview_session ADD COLUMN target_level VARCHAR(16) NULL COMMENT ''目标职级：JUNIOR/MID/SENIOR/EXPERT；历史行为 NULL'' AFTER jd_text',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2) interview_round：面试轮次（FIRST/SECOND/THIRD/FINAL/HR）
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'interview_round');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_interview_session ADD COLUMN interview_round VARCHAR(16) NULL COMMENT ''面试轮次：FIRST/SECOND/THIRD/FINAL/HR；历史行为 NULL'' AFTER target_level',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3) target_company：目标公司，可空（界面禁止表述为「该公司真题」）
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'target_company');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_interview_session ADD COLUMN target_company VARCHAR(64) NULL COMMENT ''目标公司，可空；仅用于场景描述，不作为真题来源'' AFTER interview_round',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 校验：应返回 3 行
-- SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
-- FROM information_schema.COLUMNS
-- WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_interview_session'
--   AND COLUMN_NAME IN ('target_level','interview_round','target_company')
-- ORDER BY ORDINAL_POSITION;
