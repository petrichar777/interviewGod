-- ============================================================
-- T-01（PRD v1.1）：模拟面试体验升级 —— 会话表字段扩展
--
-- 目标：为三段式流程（预检/问答/反问）、训练双模、专项续练、异步参考答法
--       提供持久化字段，支撑 Redis（2 天 TTL）过期后的会话重建。
--
-- 执行：mysql -h<host> -u<user> -p <db> < 2026-12-05_add_experience_upgrade_fields.sql
-- 回滚：同目录 2026-12-05_add_experience_upgrade_fields_rollback.sql
--
-- 幂等性：MySQL 8.0 的 ADD COLUMN 不支持 IF NOT EXISTS，本脚本通过
--         information_schema 判断列是否存在后动态执行 DDL，可重复执行。
--         已存在的列会被跳过，不会报错，也不会改动既有数据。
--
-- 影响面：仅新增可空列（simulation_mode 带非空默认值）。不改动既有列、
--         不新增索引、不触碰任何数据行。存量 65 行 data 不变。
-- ============================================================

-- ------------------------------------------------------------
-- 1) interview_phase：细粒度阶段（INIT/PRECHECK/OPENING/QA/REVERSE_QA/EVALUATING）
--    历史行为 NULL，代码按「旧版报告」语义处理（NFR-05）
-- ------------------------------------------------------------
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'interview_phase');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_interview_session ADD COLUMN interview_phase VARCHAR(20) NULL COMMENT ''细粒度阶段：INIT/PRECHECK/OPENING/QA/REVERSE_QA/EVALUATING；历史行为 NULL'' AFTER status',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 2) simulation_mode：训练双模（FULL_SIM 全真 / TRAINING 训练）
--    NOT NULL + DEFAULT，ADD COLUMN 时存量行自动填充 FULL_SIM
-- ------------------------------------------------------------
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'simulation_mode');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_interview_session ADD COLUMN simulation_mode VARCHAR(16) NOT NULL DEFAULT ''FULL_SIM'' COMMENT ''训练双模：FULL_SIM 全真 / TRAINING 训练'' AFTER style',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 3) reverse_qa_json：反问环节内容与点评（不计入总分）
-- ------------------------------------------------------------
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'reverse_qa_json');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_interview_session ADD COLUMN reverse_qa_json TEXT NULL COMMENT ''反问环节内容与质量点评 JSON（不计入总分）'' AFTER evaluation',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 4) report_advice_json：各维度参考答法与生成状态（异步回填的持久化与幂等依据）
--    必须排在 reverse_qa_json 之后执行，AFTER 依赖上一列已存在
-- ------------------------------------------------------------
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'report_advice_json');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_interview_session ADD COLUMN report_advice_json TEXT NULL COMMENT ''各维度参考答法与生成状态 JSON（异步回填，按维度幂等）'' AFTER reverse_qa_json',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 5) retrain_from_session_id：专项续练来源会话
--    非空即为专项会话，据此派生 turnStrategy / earlyStop / 是否计入统计，
--    不新增其他布尔列（PRD 12 章「零新增列的派生字段」）
--
--    不加索引的理由：过滤条件是 IS NULL，选择性极低；当前表 65 行，
--    全表扫描成本可忽略。待专项场次占比超过 30% 再评估。
-- ------------------------------------------------------------
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'retrain_from_session_id');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_interview_session ADD COLUMN retrain_from_session_id BIGINT NULL COMMENT ''专项续练来源会话ID；非空即专项会话（派生 earlyStop=false、固定3轮、不计入统计）'' AFTER id',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 校验：应返回 5 行
-- ------------------------------------------------------------
-- SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
-- FROM information_schema.COLUMNS
-- WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_interview_session'
--   AND COLUMN_NAME IN ('interview_phase','simulation_mode','reverse_qa_json',
--                       'report_advice_json','retrain_from_session_id')
-- ORDER BY ORDINAL_POSITION;
