-- ============================================================
-- COM-01 回滚：删除埋点事件表
-- 执行：mysql -h<host> -u<user> -p <db> < 2026-12-01_create_im_analytics_event_rollback.sql
-- ============================================================

DROP TABLE IF EXISTS im_analytics_event;
