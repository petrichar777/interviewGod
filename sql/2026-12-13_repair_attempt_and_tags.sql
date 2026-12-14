-- 先执行 attempt_id、判题快照、知识点和学习表迁移。备份后在暂停题目编辑的维护窗口执行。
-- 重跑保留旧作答的 NULL。回退应用时保留列和关系，需撤销回填时按备份差集恢复。
SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
 AND table_name='im_practice_record' AND column_name='analysis_snapshot'),
 'SELECT 1', 'ALTER TABLE im_practice_record ADD COLUMN analysis_snapshot LONGTEXT NULL');
PREPARE repair_stmt FROM @ddl;
EXECUTE repair_stmt;
DEALLOCATE PREPARE repair_stmt;
SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
 AND table_name='im_practice_record' AND column_name='tags_snapshot'),
 'SELECT 1', 'ALTER TABLE im_practice_record ADD COLUMN tags_snapshot LONGTEXT NULL');
PREPARE repair_stmt FROM @ddl;
EXECUTE repair_stmt;
DEALLOCATE PREPARE repair_stmt;
SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
 AND table_name='im_practice_record' AND column_name='mode_snapshot'),
 'SELECT 1', 'ALTER TABLE im_practice_record ADD COLUMN mode_snapshot VARCHAR(16) NULL');
PREPARE repair_stmt FROM @ddl;
EXECUTE repair_stmt;
DEALLOCATE PREPARE repair_stmt;
SHOW COLUMNS FROM im_practice_record LIKE '%_snapshot';

-- 补第 65 项及以后。逐轮拆分，不截断原始标签。
DROP PROCEDURE IF EXISTS im_repair_tag_tail_20261213;
DELIMITER //
CREATE PROCEDURE im_repair_tag_tail_20261213()
BEGIN
 DECLARE pos INT DEFAULT 65;
 DECLARE n INT;
 SELECT MAX(1+CHAR_LENGTH(tags)-CHAR_LENGTH(REPLACE(REPLACE(tags,'，',','),',',''))) INTO n FROM im_question;
 DROP TEMPORARY TABLE IF EXISTS repair_tail;
 CREATE TEMPORARY TABLE repair_tail(question_id BIGINT, tag LONGTEXT);
 WHILE pos <= n DO
  INSERT INTO repair_tail SELECT id, TRIM(SUBSTRING_INDEX(SUBSTRING_INDEX(REPLACE(tags,'，',','),',',pos),',',-1))
  FROM im_question WHERE tags NOT LIKE '%;%' AND tags NOT LIKE '%|%'
  AND CHAR_LENGTH(tags)-CHAR_LENGTH(REPLACE(REPLACE(tags,'，',','),',','')) >= pos-1;
  SET pos=pos+1;
 END WHILE;
 SELECT question_id, CHAR_LENGTH(tag) AS skipped_length FROM repair_tail WHERE CHAR_LENGTH(tag)>64;
 DELETE FROM repair_tail WHERE CHAR_LENGTH(tag)>64 OR REPLACE(tag,'　','')='';
 INSERT IGNORE INTO im_knowledge_point(scope_id,name,normalized_name,status,sort)
 SELECT 0,tag,LOWER(REPLACE(REPLACE(tag,' ',''),'　','')),0,0 FROM repair_tail;
 INSERT IGNORE INTO im_question_point(question_id,point_id)
 SELECT t.question_id,k.id FROM repair_tail t JOIN im_knowledge_point k
 ON k.scope_id=0 AND k.normalized_name=LOWER(REPLACE(REPLACE(t.tag,' ',''),'　',''));
 SELECT COUNT(*) AS missing_relations FROM repair_tail t LEFT JOIN im_knowledge_point k
 ON k.scope_id=0 AND k.normalized_name=LOWER(REPLACE(REPLACE(t.tag,' ',''),'　',''))
 LEFT JOIN im_question_point p ON p.question_id=t.question_id AND p.point_id=k.id WHERE p.point_id IS NULL;
 DROP TEMPORARY TABLE repair_tail;
END//
DELIMITER ;
CALL im_repair_tag_tail_20261213();
DROP PROCEDURE im_repair_tag_tail_20261213;
