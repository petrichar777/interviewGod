-- ============================================================
-- COM-01：核心链路埋点事件表
-- 目标：可算出面试完成率、报告成功率、建议采纳率等核心指标。
-- 说明：只记录行为与少量上下文，不记录简历原文、回答正文等个人内容。
-- 执行：mysql -h<host> -u<user> -p <db> < 2026-12-01_create_im_analytics_event.sql
-- 回滚：同目录 2026-12-01_create_im_analytics_event_rollback.sql
-- ============================================================

CREATE TABLE IF NOT EXISTS im_analytics_event (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id     BIGINT       NOT NULL COMMENT '用户ID',
    event_name  VARCHAR(64)  NOT NULL COMMENT '事件名，如 interview_session_created',
    session_key VARCHAR(64)  NULL COMMENT '关联的会话ID或任务ID，用于按场次去重统计',
    props_json  VARCHAR(1024) NULL COMMENT '事件附加属性（JSON），不得包含正文内容',
    client_ts   BIGINT       NULL COMMENT '客户端时间戳（毫秒）',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '服务端接收时间',
    PRIMARY KEY (id),
    KEY idx_event_created (event_name, created_at),
    KEY idx_user_created (user_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '核心链路埋点事件';
