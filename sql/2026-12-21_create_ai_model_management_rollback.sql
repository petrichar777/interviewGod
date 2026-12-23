-- ============================================================
-- 2026-12-21 AI 模型管理 回退脚本
--
-- 回退顺序（必须按序，先回退应用再动数据）：
--   1) 应用侧关闭后台配置：把 ai.config.enabled 置为 false（或回退应用版本），
--      未绑定时自动回到 application.yml 的 legacy 配置；
--   2) 确认五项业务用途均已回到 legacy：GET /api/admin/ai/bindings 中 source 均为 LEGACY；
--   3) 备份下方清单（渠道元数据、绑定、审计）；
--   4) 仅在确认以上步骤后才允许删表；默认 @allow_drop = 0 只做核对，不执行 DROP。
--
-- 注意：默认保留表与数据，绝不直接 DROP 线上数据；删除后审计与回退依据一并丢失。
-- 执行：mysql -h<host> -u<user> -p <db> < 2026-12-21_create_ai_model_management_rollback.sql
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;

SET @allow_drop := 0; -- 默认保留；仅确认已切回 legacy 并完成备份后改为 1

-- 回退前备份清单（密文列不导出，避免凭据扩散）
SELECT id AS `渠道ID`, provider_code AS `厂商`, name AS `渠道名`, channel_type AS `类型`,
       base_url AS `BaseURL`, billing_type AS `计费`, usage_policy AS `用途许可`,
       enabled AS `启用`, revision AS `版本`, created_at AS `创建时间`
  FROM im_ai_channel
 ORDER BY id;

SELECT b.purpose AS `用途`, b.model_record_id AS `模型记录`, b.revision AS `版本`,
       c.name AS `渠道名`, m.model_id AS `模型ID`
  FROM im_ai_model_binding b
  LEFT JOIN im_ai_model m ON m.id = b.model_record_id
  LEFT JOIN im_ai_channel c ON c.id = m.channel_id
 ORDER BY b.purpose;

SELECT id AS `审计ID`, actor_id AS `操作人`, action AS `动作`, purpose AS `用途`,
       target AS `对象`, result AS `结果`, created_at AS `时间`
  FROM im_ai_model_audit
 ORDER BY id DESC
 LIMIT 200;

-- 删表（默认不执行）
SET @tables := 'im_ai_model_audit,im_ai_model_probe,im_ai_model_binding,im_ai_model,im_ai_channel';
SET @existing := (
  SELECT COUNT(*) FROM information_schema.TABLES
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME IN ('im_ai_channel', 'im_ai_model', 'im_ai_model_binding',
                        'im_ai_model_probe', 'im_ai_model_audit')
);
SET @ddl := IF(@allow_drop = 1 AND @existing > 0,
    CONCAT('DROP TABLE IF EXISTS ', @tables),
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SELECT IF(@existing = 0, '表不存在',
  IF(@allow_drop = 1, '已显式删除五张 AI 模型管理表',
     '已保留五张表与数据（默认）')) AS `回退结果`;
