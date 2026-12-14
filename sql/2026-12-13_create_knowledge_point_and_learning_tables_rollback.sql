-- ============================================================
-- 回滚：2026-12-13_create_knowledge_point_and_learning_tables.sql
--
-- 影响：im_question_point / im_knowledge_point / im_question_favorite / im_mistake_study。
--
-- 安全策略（复核要求）：
--   直接 DROP 会丢掉用户新写的错题笔记、掌握状态与收藏。本脚本改为：
--   1) 先统计四张表行数并打印；
--   2) 有数据时**自动**建备份表（时间戳后缀），不依赖人工取消注释；
--   3) 只有显式设置 @allow_drop = 1 才真正 DROP，否则只回退「应用读」并保留表与数据。
--
-- 执行：
--   -- 推荐：仅回退应用读、保留数据
--   mysql ... < 本文件
--   -- 确认备份可用、允许丢表时，先设置变量再执行
--   mysql -e "SET @allow_drop = 1" 仅对同一连接生效，因此请在同一个 SQL 文件/会话内执行：
--   SET @allow_drop = 1; 前置再执行本脚本正文（例如合并到临时文件）
--
-- im_question.tags 未被修改，保留表或删表都不影响旧搜索。
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;

SET @allow_drop := COALESCE(@allow_drop, 0);

-- 1) 行数统计
SELECT 'im_question_point' AS `表`, COUNT(*) AS `行数` FROM im_question_point
UNION ALL SELECT 'im_knowledge_point', COUNT(*) FROM im_knowledge_point
UNION ALL SELECT 'im_question_favorite', COUNT(*) FROM im_question_favorite
UNION ALL SELECT 'im_mistake_study', COUNT(*) FROM im_mistake_study;

-- 2) 有数据时自动备份（时间戳后缀，不覆盖已有备份）
SET @suffix := DATE_FORMAT(NOW(), '%Y%m%d%H%i%s');
SET @has_user_data := (SELECT COUNT(*) FROM im_mistake_study) + (SELECT COUNT(*) FROM im_question_favorite);
SET @point_rows := (SELECT COUNT(*) FROM im_question_point) + (SELECT COUNT(*) FROM im_knowledge_point);

SET @ddl := IF(@has_user_data > 0,
    CONCAT('CREATE TABLE IF NOT EXISTS im_mistake_study_bak_', @suffix, ' AS SELECT * FROM im_mistake_study'),
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(@has_user_data > 0,
    CONCAT('CREATE TABLE IF NOT EXISTS im_question_favorite_bak_', @suffix, ' AS SELECT * FROM im_question_favorite'),
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(@point_rows > 0,
    CONCAT('CREATE TABLE IF NOT EXISTS im_question_point_bak_', @suffix, ' AS SELECT * FROM im_question_point'),
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(@point_rows > 0,
    CONCAT('CREATE TABLE IF NOT EXISTS im_knowledge_point_bak_', @suffix, ' AS SELECT * FROM im_knowledge_point'),
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SELECT @has_user_data AS `用户数据行数`, @point_rows AS `知识点关系行数`,
       IF(@has_user_data + @point_rows > 0, CONCAT('已自动备份，后缀 ', @suffix), '无需备份') AS `备份结果`;

-- 3) 仅在显式允许时删表；否则保留数据、只回退应用读
SET @ddl := IF(@allow_drop = 1, 'DROP TABLE IF EXISTS im_question_point', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(@allow_drop = 1, 'DROP TABLE IF EXISTS im_knowledge_point', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(@allow_drop = 1, 'DROP TABLE IF EXISTS im_question_favorite', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(@allow_drop = 1, 'DROP TABLE IF EXISTS im_mistake_study', 'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SELECT IF(@allow_drop = 1, '已删除（请确认备份可用）', '未删除：表与数据保留，仅回退应用读') AS `回滚结论`;

SELECT TABLE_NAME AS `仍存在的表`, TABLE_ROWS AS `估算行数`
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME IN ('im_knowledge_point', 'im_question_point', 'im_question_favorite', 'im_mistake_study');
