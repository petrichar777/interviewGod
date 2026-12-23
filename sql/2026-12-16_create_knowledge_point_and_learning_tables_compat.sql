-- ============================================================
-- 2026-12-16 知识点字典 / 题目知识点 / 收藏 / 错题学习档案（兼容补缺迁移）
--
-- 历史说明（BE-01）：
--   原脚本 sql/2026-12-13_create_knowledge_point_and_learning_tables.sql 已损坏，
--   文件内容为 AxiosHeaders 前端压缩代码（仅两行），不是可执行 SQL。
--   本文件不是对原脚本原文的还原，而是依据以下现存实现重新编写的兼容补缺迁移：
--     - model/entity/KnowledgePoint.java、QuestionFavorite.java、MistakeStudy.java
--     - mapper/KnowledgePointMapper.java、QuestionFavoriteMapper.java、MistakeStudyMapper.java
--     - service/KnowledgePointSyncService.java
--     - docs/技术文档/面试达人-全站V1.x小版本开发排期与验收清单.md（12-A/12-C/12-D）
--   禁止执行 2026-12-13 的损坏文件（已从 sql/README.md 执行清单排除）。
--
-- 目标表：
--   1) im_knowledge_point          知识点字典，按 (scope_id, normalized_name) 唯一
--   2) im_question_point           题目-知识点多对多，按 (question_id, point_id) 唯一，含反向索引
--   3) im_question_favorite        题目收藏，按 (user_id, question_id) 唯一
--   4) im_mistake_study            错题学习档案，按 (user_id, question_id) 唯一
--
-- 执行：
--   mysql -h<host> -P3306 -uInterviewMaster -p interviewmaster < 本文件
--   执行前请确认 DATABASE() 为目标库并完成备份。
--
-- 幂等：
--   - 建表使用 CREATE TABLE IF NOT EXISTS；
--   - 已有表缺少列/索引时按 information_schema 条件补齐；
--   - 旧 tags 回填使用 INSERT IGNORE + NOT EXISTS，重复执行不新增重复关系；
--   - 不删除、不覆盖任何已有收藏、学习笔记与已有知识点关系。
--
-- 回退：
--   2026-12-13_create_knowledge_point_and_learning_tables_rollback.sql
--   （默认仅回滚应用读、自动备份并保留四张表与数据；仅显式 @allow_drop=1 才删表）
-- ============================================================

SET NAMES utf8mb4;

SELECT DATABASE() AS `当前库`;  -- 若为 NULL，说明未 USE，请先 USE interviewmaster;

-- ------------------------------------------------------------
-- 1) im_knowledge_point 知识点字典
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS im_knowledge_point (
  id              BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  scope_id        BIGINT      NOT NULL DEFAULT 0 COMMENT '适用范围：0 表示全局',
  name            VARCHAR(64) NOT NULL COMMENT '知识点名称（与 KnowledgePointSyncService 64 字符上限一致）',
  normalized_name VARCHAR(64) NOT NULL COMMENT '规范化名称：去首尾空格、转小写、去内部空格',
  status          TINYINT     NOT NULL DEFAULT 0 COMMENT '状态：0启用 / 1停用',
  sort            INT         NOT NULL DEFAULT 0 COMMENT '排序值（越小越靠前）',
  created_at      DATETIME    NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at      DATETIME    NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_scope_normalized (scope_id, normalized_name),
  KEY idx_status_sort (status, sort)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '知识点字典：题目与错题共用的结构化知识点';

-- ------------------------------------------------------------
-- 2) im_question_point 题目-知识点关系
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS im_question_point (
  question_id BIGINT   NOT NULL COMMENT '题目ID（im_question.id）',
  point_id    BIGINT   NOT NULL COMMENT '知识点ID（im_knowledge_point.id）',
  created_at  DATETIME NULL DEFAULT CURRENT_TIMESTAMP COMMENT '关联时间',
  PRIMARY KEY (question_id, point_id),
  KEY idx_point_question (point_id, question_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '题目与知识点多对多关系';

-- ------------------------------------------------------------
-- 3) im_question_favorite 题目收藏
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS im_question_favorite (
  id          BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  user_id     BIGINT   NOT NULL COMMENT '用户ID',
  question_id BIGINT   NOT NULL COMMENT '题目ID',
  created_at  DATETIME NULL DEFAULT CURRENT_TIMESTAMP COMMENT '收藏时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_question (user_id, question_id),
  KEY idx_user_created (user_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '题目收藏：同一用户同一题目唯一';

-- ------------------------------------------------------------
-- 4) im_mistake_study 错题学习档案（独立于活动错题集合）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS im_mistake_study (
  id          BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  user_id     BIGINT        NOT NULL COMMENT '用户ID',
  question_id BIGINT        NOT NULL COMMENT '题目ID',
  reason_code VARCHAR(32)   NULL COMMENT '错误原因：KNOWLEDGE_GAP/UNDERSTANDING/MEMORY/CARELESS/OTHER',
  note        VARCHAR(2000) NULL COMMENT '个人笔记（最多 2000 字）',
  starred     TINYINT       NOT NULL DEFAULT 0 COMMENT '是否重点：0否 / 1是',
  mastery     TINYINT       NOT NULL DEFAULT 0 COMMENT '掌握状态：0未掌握 / 1复习中 / 2已掌握',
  created_at  DATETIME      NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at  DATETIME      NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_question (user_id, question_id),
  KEY idx_user_updated (user_id, updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '错题学习档案：答对移出错题本后仍保留';

-- ------------------------------------------------------------
-- 5) 已存在表的列补齐（仅补缺失列，不修改已有列定义与数据）
-- ------------------------------------------------------------
SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_knowledge_point' AND COLUMN_NAME = 'scope_id') = 0,
    'ALTER TABLE im_knowledge_point ADD COLUMN scope_id BIGINT NOT NULL DEFAULT 0 COMMENT ''适用范围：0 表示全局''',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_knowledge_point' AND COLUMN_NAME = 'normalized_name') = 0,
    'ALTER TABLE im_knowledge_point ADD COLUMN normalized_name VARCHAR(64) NULL DEFAULT NULL COMMENT ''规范化名称''',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_knowledge_point' AND COLUMN_NAME = 'status') = 0,
    'ALTER TABLE im_knowledge_point ADD COLUMN status TINYINT NOT NULL DEFAULT 0 COMMENT ''状态：0启用 / 1停用''',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_knowledge_point' AND COLUMN_NAME = 'sort') = 0,
    'ALTER TABLE im_knowledge_point ADD COLUMN sort INT NOT NULL DEFAULT 0 COMMENT ''排序值''',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_knowledge_point' AND COLUMN_NAME = 'created_at') = 0,
    'ALTER TABLE im_knowledge_point ADD COLUMN created_at DATETIME NULL DEFAULT CURRENT_TIMESTAMP COMMENT ''创建时间''',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_knowledge_point' AND COLUMN_NAME = 'updated_at') = 0,
    'ALTER TABLE im_knowledge_point ADD COLUMN updated_at DATETIME NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT ''更新时间''',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 5.1 R08：建唯一索引前回填规范化名称，并显式报告异常长度与同 scope 冲突行。
--     只补空值、不覆盖已有值、不删除数据；名称超长未回填与重复分组交由人工处理。
UPDATE im_knowledge_point
   SET normalized_name = LOWER(REPLACE(REPLACE(TRIM(name), ' ', ''), '　', ''))
 WHERE (normalized_name IS NULL OR normalized_name = '')
   AND name IS NOT NULL
   AND CHAR_LENGTH(LOWER(REPLACE(REPLACE(TRIM(name), ' ', ''), '　', ''))) <= 64;

SELECT id AS `未回填知识点ID`, scope_id AS `范围`, name AS `名称`,
       CHAR_LENGTH(name) AS `名称长度`,
       '名称为空或超过64字符，未回填 normalized_name，请人工处理' AS `异常原因`
  FROM im_knowledge_point
 WHERE normalized_name IS NULL OR normalized_name = ''
 ORDER BY id;

SET @normalized_conflict_groups := (
  SELECT COUNT(*) FROM (
    SELECT scope_id, normalized_name
      FROM im_knowledge_point
     WHERE normalized_name IS NOT NULL AND normalized_name <> ''
     GROUP BY scope_id, normalized_name
    HAVING COUNT(*) > 1
  ) t
);

SELECT scope_id AS `冲突范围`, normalized_name AS `冲突规范化名称`, COUNT(*) AS `重复行数`,
       GROUP_CONCAT(id ORDER BY id) AS `知识点ID列表`
  FROM im_knowledge_point
 WHERE normalized_name IS NOT NULL AND normalized_name <> ''
 GROUP BY scope_id, normalized_name
HAVING COUNT(*) > 1
 ORDER BY scope_id, normalized_name;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_knowledge_point' AND INDEX_NAME = 'uk_scope_normalized') = 0
    AND @normalized_conflict_groups = 0,
    'ALTER TABLE im_knowledge_point ADD UNIQUE KEY uk_scope_normalized (scope_id, normalized_name)',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SELECT IF(
  (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_knowledge_point' AND INDEX_NAME = 'uk_scope_normalized') > 0,
  '唯一索引 uk_scope_normalized 已存在',
  CONCAT('唯一索引未创建：存在 ', @normalized_conflict_groups, ' 组同 scope 冲突规范化名称，请人工合并后重跑本脚本')
) AS `索引检查结果`;

-- 5.2 R08：冲突或唯一索引缺失时立即中止脚本，阻断后续旧 tags 回填；
--     不允许在缺少唯一约束时继续 INSERT IGNORE / JOIN，否则重复执行会产生重复字典与关系。
DROP PROCEDURE IF EXISTS im_assert_kp_unique_ready_20261216;
DELIMITER //
CREATE PROCEDURE im_assert_kp_unique_ready_20261216()
BEGIN
  DECLARE idx_cnt INT DEFAULT 0;
  SELECT COUNT(*) INTO idx_cnt
    FROM information_schema.STATISTICS
   WHERE TABLE_SCHEMA = DATABASE()
     AND TABLE_NAME = 'im_knowledge_point'
     AND INDEX_NAME = 'uk_scope_normalized';
  IF @normalized_conflict_groups > 0 THEN
    SIGNAL SQLSTATE '45000'
      SET MESSAGE_TEXT = '存在同scope冲突normalized_name，已阻断旧tags回填，请人工处理后重跑';
  END IF;
  IF idx_cnt = 0 THEN
    SIGNAL SQLSTATE '45000'
      SET MESSAGE_TEXT = '缺少唯一索引uk_scope_normalized，已阻断旧tags回填，请人工处理后重跑';
  END IF;
END //
DELIMITER ;
CALL im_assert_kp_unique_ready_20261216();
DROP PROCEDURE IF EXISTS im_assert_kp_unique_ready_20261216;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_question_point' AND COLUMN_NAME = 'created_at') = 0,
    'ALTER TABLE im_question_point ADD COLUMN created_at DATETIME NULL DEFAULT CURRENT_TIMESTAMP COMMENT ''关联时间''',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM (
        SELECT INDEX_NAME
          FROM information_schema.STATISTICS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = 'im_question_point'
           AND NON_UNIQUE = 0
         GROUP BY INDEX_NAME
        HAVING COUNT(COLUMN_NAME) = 2
           AND SUM(COLUMN_NAME = 'question_id') = 1
           AND SUM(COLUMN_NAME = 'point_id') = 1
     ) t) = 0,
    'ALTER TABLE im_question_point ADD UNIQUE KEY uk_question_point (question_id, point_id)',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_question_point' AND INDEX_NAME = 'idx_point_question') = 0,
    'ALTER TABLE im_question_point ADD KEY idx_point_question (point_id, question_id)',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_question_favorite' AND COLUMN_NAME = 'created_at') = 0,
    'ALTER TABLE im_question_favorite ADD COLUMN created_at DATETIME NULL DEFAULT CURRENT_TIMESTAMP COMMENT ''收藏时间''',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_question_favorite' AND INDEX_NAME = 'uk_user_question') = 0,
    'ALTER TABLE im_question_favorite ADD UNIQUE KEY uk_user_question (user_id, question_id)',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_question_favorite' AND INDEX_NAME = 'idx_user_created') = 0,
    'ALTER TABLE im_question_favorite ADD KEY idx_user_created (user_id, created_at)',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_mistake_study' AND COLUMN_NAME = 'reason_code') = 0,
    'ALTER TABLE im_mistake_study ADD COLUMN reason_code VARCHAR(32) NULL COMMENT ''错误原因''',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_mistake_study' AND COLUMN_NAME = 'note') = 0,
    'ALTER TABLE im_mistake_study ADD COLUMN note VARCHAR(2000) NULL COMMENT ''个人笔记''',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_mistake_study' AND COLUMN_NAME = 'starred') = 0,
    'ALTER TABLE im_mistake_study ADD COLUMN starred TINYINT NOT NULL DEFAULT 0 COMMENT ''是否重点：0否 / 1是''',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_mistake_study' AND COLUMN_NAME = 'mastery') = 0,
    'ALTER TABLE im_mistake_study ADD COLUMN mastery TINYINT NOT NULL DEFAULT 0 COMMENT ''掌握状态：0未掌握 / 1复习中 / 2已掌握''',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_mistake_study' AND COLUMN_NAME = 'created_at') = 0,
    'ALTER TABLE im_mistake_study ADD COLUMN created_at DATETIME NULL DEFAULT CURRENT_TIMESTAMP COMMENT ''创建时间''',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_mistake_study' AND COLUMN_NAME = 'updated_at') = 0,
    'ALTER TABLE im_mistake_study ADD COLUMN updated_at DATETIME NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT ''最后更新时间''',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_mistake_study' AND INDEX_NAME = 'uk_user_question') = 0,
    'ALTER TABLE im_mistake_study ADD UNIQUE KEY uk_user_question (user_id, question_id)',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'im_mistake_study' AND INDEX_NAME = 'idx_user_updated') = 0,
    'ALTER TABLE im_mistake_study ADD KEY idx_user_updated (user_id, updated_at)',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 6) 旧 im_question.tags 回填知识点关系（幂等，保留旧 tags 兼容旧搜索）
--
-- 规则与 KnowledgePointSyncService 一致：
--   - 逗号或中文逗号分隔，去首尾空白；
--   - 含 ';' 或 '|' 的旧格式不自动转换，留给人工处理；
--   - 单个标签超过 64 字符不自动转换，留给人工处理；
--   - 规范化名称 = 去除半角/全角空格后转小写；
--   - 已存在的知识点与关系不删除、不覆盖，重复执行不新增重复行。
-- ------------------------------------------------------------
DROP PROCEDURE IF EXISTS im_backfill_knowledge_points_20261216;
DELIMITER //
CREATE PROCEDURE im_backfill_knowledge_points_20261216()
BEGIN
  DECLARE pos INT DEFAULT 1;
  DECLARE max_pos INT DEFAULT 0;

  SELECT COALESCE(MAX(1 + CHAR_LENGTH(tags) - CHAR_LENGTH(REPLACE(REPLACE(tags, '，', ','), ',', ''))), 0)
    INTO max_pos
    FROM im_question
   WHERE tags IS NOT NULL
     AND tags NOT LIKE '%;%'
     AND tags NOT LIKE '%|%';

  DROP TEMPORARY TABLE IF EXISTS tmp_kp_tags_20261216;
  -- R08：tag/normalized 使用 TEXT，避免超长历史标签在严格模式下 INSERT 直接失败，
  --      保证后续异常清单能完整报告并保留原数据
  CREATE TEMPORARY TABLE tmp_kp_tags_20261216 (
    question_id BIGINT NOT NULL,
    tag         TEXT   NOT NULL,
    normalized  TEXT   NOT NULL
  ) DEFAULT CHARSET = utf8mb4;

  WHILE pos <= max_pos DO
    INSERT INTO tmp_kp_tags_20261216 (question_id, tag, normalized)
    SELECT q.id,
           TRIM(SUBSTRING_INDEX(SUBSTRING_INDEX(REPLACE(q.tags, '，', ','), ',', pos), ',', -1)) AS tag,
           LOWER(REPLACE(REPLACE(
             TRIM(SUBSTRING_INDEX(SUBSTRING_INDEX(REPLACE(q.tags, '，', ','), ',', pos), ',', -1)),
             ' ', ''), '　', '')) AS normalized
      FROM im_question q
     WHERE q.tags IS NOT NULL
       AND q.tags <> ''
       AND q.tags NOT LIKE '%;%'
       AND q.tags NOT LIKE '%|%'
       AND CHAR_LENGTH(q.tags) - CHAR_LENGTH(REPLACE(REPLACE(q.tags, '，', ','), ',', '')) >= pos - 1;
    SET pos = pos + 1;
  END WHILE;

  -- 6.1 先输出不自动迁移的清单：超长标签（含原始题目，便于人工处理）
  SELECT question_id AS `题目ID`, tag AS `超长标签（>64字符，未迁移）`, CHAR_LENGTH(tag) AS `字符数`
    FROM tmp_kp_tags_20261216
   WHERE CHAR_LENGTH(tag) > 64
   ORDER BY question_id, tag;

  -- 6.2 输出含 ; 或 | 的旧格式题目，交由人工确认
  SELECT id AS `题目ID`, tags AS `旧格式标签（含;/|，未迁移）`
    FROM im_question
   WHERE tags LIKE '%;%' OR tags LIKE '%|%'
   ORDER BY id;

  DELETE FROM tmp_kp_tags_20261216
   WHERE CHAR_LENGTH(tag) > 64
      OR normalized = '';

  -- 6.3 建知识点字典（按 scope_id + normalized_name 唯一；重复执行忽略）
  INSERT IGNORE INTO im_knowledge_point (scope_id, name, normalized_name, status, sort)
  SELECT 0, MIN(tag), normalized, 0, 0
    FROM tmp_kp_tags_20261216
   GROUP BY normalized;

  -- 6.4 建题目-知识点关系（联合主键兜底；重复执行不新增）
  INSERT IGNORE INTO im_question_point (question_id, point_id, created_at)
  SELECT DISTINCT t.question_id, k.id, NOW()
    FROM tmp_kp_tags_20261216 t
    INNER JOIN im_knowledge_point k
            ON k.scope_id = 0
           AND k.normalized_name = t.normalized;

  -- 6.5 迁移对账：未能关联的题目标签数应为 0
  SELECT COUNT(*) AS `未关联标签数（应为0）`
    FROM tmp_kp_tags_20261216 t
    LEFT JOIN im_knowledge_point k
           ON k.scope_id = 0
          AND k.normalized_name = t.normalized
    LEFT JOIN im_question_point p
           ON p.question_id = t.question_id
          AND p.point_id = k.id
   WHERE p.point_id IS NULL;

  DROP TEMPORARY TABLE IF EXISTS tmp_kp_tags_20261216;
END //
DELIMITER ;

CALL im_backfill_knowledge_points_20261216();
DROP PROCEDURE IF EXISTS im_backfill_knowledge_points_20261216;

-- ------------------------------------------------------------
-- 7) 结果校验
-- ------------------------------------------------------------
SELECT TABLE_NAME AS `表`, TABLE_ROWS AS `估算行数`, TABLE_COMMENT AS `说明`
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME IN ('im_knowledge_point', 'im_question_point', 'im_question_favorite', 'im_mistake_study')
 ORDER BY TABLE_NAME;

SELECT TABLE_NAME AS `表`, INDEX_NAME AS `索引`, NON_UNIQUE AS `非唯一`,
       GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) AS `字段`
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME IN ('im_knowledge_point', 'im_question_point', 'im_question_favorite', 'im_mistake_study')
 GROUP BY TABLE_NAME, INDEX_NAME, NON_UNIQUE
 ORDER BY TABLE_NAME, INDEX_NAME;

-- 执行后可用以下语句核对（无数据时返回空，属正常）：
--   SELECT COUNT(*) AS points FROM im_knowledge_point;
--   SELECT COUNT(*) AS relations FROM im_question_point;
--   SELECT COUNT(*) AS favorites FROM im_question_favorite;
--   SELECT COUNT(*) AS studies FROM im_mistake_study;
--   SELECT user_id, question_id, COUNT(*) FROM im_mistake_study GROUP BY user_id, question_id HAVING COUNT(*) > 1;
--   SELECT user_id, question_id, COUNT(*) FROM im_question_favorite GROUP BY user_id, question_id HAVING COUNT(*) > 1;
