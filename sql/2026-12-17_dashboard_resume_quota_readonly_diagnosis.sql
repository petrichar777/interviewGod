-- 2026-12-17: dashboard/today 500 + resume/quota 503 read-only diagnosis
-- Run with the SAME schema and credentials as backend, in an authorized environment.
-- This script only reads metadata; it does not access user rows, alter schema, or repair balances.
-- 1. DATABASE() must be interviewmaster (or the explicitly configured test schema).
-- 2. Missing table / column count must be 0. Red columns are not a reason to fake zero quotas.
-- 3. Verify unique-key definitions and Engine; a partial table is not fixed by CREATE TABLE IF NOT EXISTS.
-- 4. SQL checks cannot prove Redis connectivity/old quota reconciliation.
-- Confirmed online incident (reported by user):
--   Table 'interviewmaster.im_resume_daily_quota' doesn't exist.
-- The new application is already deployed. This specifically explains resume/quota 503;
-- it does not establish the source of dashboard/today 500. Diagnose that endpoint separately.
--
-- Migration sequence (execute only after authorized backup / maintenance and confirm actual missing schema):
--   dashboard: missing baseline/older columns -> 2026-12-16_create_knowledge_point_and_learning_tables_compat.sql
--     -> 2026-12-14_create_learning_goal_and_reminder_dismiss.sql (independent of compatibility migration)
--   resume: pause all old AND newly deployed quota traffic (quota GET may retry refunds too),
--     drain/quarantine in-flight operations and reconcile pending historical refunds;
--     backup MySQL + preserve existing Redis daily/hold/refund keys and their TTLs
--     -> 2026-12-16_resume_quota_compensation_fact.sql
--     -> 2026-12-16_resume_daily_quota_ledger.sql
--     -> 2026-12-16_resume_quota_operation.sql -> verify schema and recovered facts before reopening traffic.
--   If current-day persisted DAILY task facts and Redis-only usage coexist, the ledger backfill
--   can create a partial row; current application then treats that row as authoritative and will
--   not re-import the old Redis count. Reconcile the current-day snapshot in the maintenance window
--   before restoring traffic; do not simply sum Redis and DB (same usage may appear in both).
--   If schema cannot be repaired safely, keep quota traffic unavailable or roll back app to a
--   compatible version following the operational rollback procedure. Never fall back to guessed quota.
--   Do not run damaged 2026-12-13_create_knowledge_point_and_learning_tables.sql.
--   Do not rerun ledger backfill on an already-live DB blindly; check historical Redis-only and held quota first.
--   Do not write a zero balance, delete Redis keys, or clear pending refunds as a workaround.
SELECT DATABASE() AS active_schema, VERSION() AS mysql_version,
       @@session.time_zone AS session_time_zone, NOW() AS database_now;

-- Tables and required columns used by both endpoints; compare present/required when not OK.
SELECT e.endpoint, e.table_name,
       CASE WHEN t.TABLE_NAME IS NULL THEN 'MISSING_TABLE'
            WHEN COUNT(c.COLUMN_NAME) <> 1 + LENGTH(e.required_columns) - LENGTH(REPLACE(e.required_columns, ',', ''))
              THEN 'MISSING_COLUMN'
            ELSE 'OK' END AS result,
       t.ENGINE AS engine,
       GROUP_CONCAT(c.COLUMN_NAME ORDER BY FIND_IN_SET(c.COLUMN_NAME,e.required_columns)) AS present_columns,
       e.required_columns, e.migration_hint
FROM (
    SELECT 'dashboard/today' AS endpoint, 'im_practice_record' AS table_name, 'id,user_id,module_id,question_id,is_correct,time_cost_ms,answered_at' AS required_columns, '2026-03-23_add_time_cost_ms_to_im_practice_record.sql (time_cost_ms), remaining: baseline' AS migration_hint
    UNION ALL SELECT 'dashboard/today', 'im_user_learning_goal', 'user_id,weekly_question_goal,created_at,updated_at', '2026-12-14_create_learning_goal_and_reminder_dismiss.sql'
    UNION ALL SELECT 'dashboard/today', 'im_question_module', 'id,category_name,category_id,name,description,sort,status,created_at,updated_at', 'baseline, compare canonical schema'
    UNION ALL SELECT 'dashboard/today', 'im_question', 'id,module_id,status,type', 'baseline / draft_status (compat migration also needs tags)'
    UNION ALL SELECT 'dashboard/today', 'im_question_point', 'question_id,point_id', '2026-12-16_create_knowledge_point_and_learning_tables_compat.sql'
    UNION ALL SELECT 'dashboard/today', 'im_knowledge_point', 'id,name,status,scope_id,normalized_name', '2026-12-16_create_knowledge_point_and_learning_tables_compat.sql'
    UNION ALL SELECT 'dashboard/today', 'im_user_mistake', 'user_id,question_id', 'baseline'
    UNION ALL SELECT 'dashboard/today', 'im_mistake_study', 'user_id,question_id,starred,mastery', '2026-12-16_create_knowledge_point_and_learning_tables_compat.sql'
    UNION ALL SELECT 'dashboard/today', 'im_interview_session', 'id,user_id,title,status,finished_at,evaluation,retrain_from_session_id', '2026-05-24 evaluation / 2026-12-05 experience upgrade fields, remaining: baseline'
    UNION ALL SELECT 'dashboard/today', 'im_dashboard_reminder_dismiss', 'user_id,session_id,dismissed_at', '2026-12-14_create_learning_goal_and_reminder_dismiss.sql'
    UNION ALL SELECT 'resume/quota', 'im_user', 'id,username,email,password_hash,role,status,last_login_at,created_at,updated_at,extra_interview_quota,extra_resume_quota', 'baseline, compare canonical schema'
    UNION ALL SELECT 'resume/quota', 'im_resume_optimization', 'id,user_id,task_id,status,error_message,quota_hold,quota_refunded', '2026-06-02 create / 2026-12-16 resume_quota_compensation_fact'
    UNION ALL SELECT 'resume/quota', 'im_resume_daily_quota', 'user_id,quota_date,used_count,created_at,updated_at', '2026-12-16_resume_daily_quota_ledger.sql'
    UNION ALL SELECT 'resume/quota', 'im_resume_quota_operation', 'id,op_id,user_id,quota_hold,refund_state,created_at,updated_at', '2026-12-16_resume_quota_operation.sql'
) e
LEFT JOIN information_schema.TABLES t ON t.TABLE_SCHEMA=DATABASE() AND t.TABLE_NAME=e.table_name
LEFT JOIN information_schema.COLUMNS c ON c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME=e.table_name
     AND FIND_IN_SET(c.COLUMN_NAME,e.required_columns)>0
GROUP BY e.endpoint,e.table_name,e.required_columns,e.migration_hint,t.TABLE_NAME,t.ENGINE
ORDER BY e.endpoint,e.table_name;

-- Actual quota/goal column definitions. Inspect types, nullability and defaults.
SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA=DATABASE()
  AND (TABLE_NAME IN ('im_user_learning_goal','im_dashboard_reminder_dismiss',
        'im_resume_daily_quota','im_resume_quota_operation')
       OR (TABLE_NAME='im_resume_optimization' AND COLUMN_NAME IN ('quota_hold','quota_refunded'))
       OR (TABLE_NAME='im_user' AND COLUMN_NAME IN ('extra_resume_quota','extra_interview_quota')))
ORDER BY TABLE_NAME, ORDINAL_POSITION;

-- Required exact unique column sets for idempotency; do not assume index name.
SELECT req.table_name, req.unique_columns,
       CASE WHEN EXISTS (
         SELECT 1 FROM information_schema.STATISTICS s
         WHERE s.TABLE_SCHEMA=DATABASE() AND s.TABLE_NAME=req.table_name
           AND s.NON_UNIQUE=0
         GROUP BY s.INDEX_NAME
         HAVING GROUP_CONCAT(s.COLUMN_NAME ORDER BY s.SEQ_IN_INDEX SEPARATOR ',')=req.unique_columns
       ) THEN 'OK' ELSE 'MISSING_EXACT_UNIQUE_KEY' END AS result
FROM (
    SELECT 'im_user_learning_goal' AS table_name, 'user_id' AS unique_columns
    UNION ALL SELECT 'im_dashboard_reminder_dismiss','user_id,session_id'
    UNION ALL SELECT 'im_question_point','question_id,point_id'
    UNION ALL SELECT 'im_knowledge_point','scope_id,normalized_name'
    UNION ALL SELECT 'im_mistake_study','user_id,question_id'
    UNION ALL SELECT 'im_resume_daily_quota','user_id,quota_date'
    UNION ALL SELECT 'im_resume_quota_operation','op_id'
) req
ORDER BY req.table_name;

-- Optional aggregate checks: ONLY after metadata confirms tables/columns are present.
-- SELECT COUNT(*) AS legacy_pending FROM im_resume_optimization
-- WHERE quota_hold IS NULL AND status IN ('PROCESSING','FAILED') AND quota_refunded=0;
-- SELECT COUNT(*) AS daily_rows, SUM(used_count<0 OR used_count>5) AS invalid_counts
-- FROM im_resume_daily_quota WHERE quota_date=CURRENT_DATE();
-- SELECT refund_state, COUNT(*) AS operations FROM im_resume_quota_operation
-- WHERE refund_state IN (0,3) GROUP BY refund_state;
-- For actual Redis diagnosis, use authorized redis-cli PING and GET for the particular test user's
-- resume:daily:{userId}:{date} (match service key); key missing and Redis unavailable are NOT equivalent.
-- No production connection or database update is performed by this file.

