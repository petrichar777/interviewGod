-- ============================================================
-- 2026-12-12 会话运行状态快照字段 + 全库字段中文注释补齐
--
-- 目标：
--   1) 确保 im_interview_session.runtime_state_json / report_advice_json 存在
--      （runtime_state_json 由 2026-12-11_add_runtime_state.sql 引入，此处做兜底）
--   2) 扫描当前库所有基表，为「COLUMN_COMMENT 为空」的字段补中文注释；
--      已有注释的字段一律不动，不改类型、不改默认值、不改可空性
--
-- 执行：
--   mysql -h106.53.9.56 -P3306 -uInterviewMaster -p interviewmaster < 本文件
--   或 python scripts/db/fill_column_comments.py --password '***'
--
-- 幂等：列/注释已存在即跳过，可重复执行
-- 代价：补注释等价于 MODIFY COLUMN，会触发表重建，建议低峰执行
-- 跳过的字段：虚拟/存储生成列、表达式默认值列（如 DEFAULT (uuid())），
--             这类列重建定义有语义风险，脚本不动它们，执行后校验段会列出
-- 回滚：2026-12-12_add_runtime_state_and_column_comments_rollback.sql
--       （只回滚新增列；注释本身无副作用，不提供反注释脚本）
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 0) 前置校验：必须已选中 interviewmaster 库
-- ------------------------------------------------------------
SELECT DATABASE() AS `当前库`;  -- 若为 NULL，说明未 USE，请先 USE interviewmaster;

-- ------------------------------------------------------------
-- 1) 会话表：runtime_state_json
--    保存轮次、算法流程、训练动作/评级封顶、用时与功能快照
-- ------------------------------------------------------------
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'runtime_state_json');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_interview_session ADD COLUMN runtime_state_json LONGTEXT NULL COMMENT ''运行状态快照：轮次、动作、计时、功能位'' AFTER report_advice_json',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 2) 会话表：report_advice_json（2026-12-05 引入，此处兜底）
-- ------------------------------------------------------------
SET @exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'im_interview_session'
                  AND COLUMN_NAME = 'report_advice_json');
SET @ddl := IF(@exists = 0,
    'ALTER TABLE im_interview_session ADD COLUMN report_advice_json TEXT NULL COMMENT ''各维度参考答法与生成状态 JSON，按维度幂等'' AFTER reverse_qa_json',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 3) 字段中文注释字典
--    tbl = '*' 表示通用字段（任意表同名同义），表级条目优先级更高
-- ------------------------------------------------------------
DROP TABLE IF EXISTS _tmp_im_col_comment_dict;
CREATE TABLE _tmp_im_col_comment_dict (
  tbl          VARCHAR(64)  NOT NULL,
  col          VARCHAR(64)  NOT NULL,
  comment_text VARCHAR(255) NOT NULL,
  PRIMARY KEY (tbl, col)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 3.1 通用字段
INSERT INTO _tmp_im_col_comment_dict (tbl, col, comment_text) VALUES
('*','id','主键ID'),
('*','user_id','用户ID'),
('*','session_id','面试会话ID'),
('*','question_id','题目ID'),
('*','module_id','题库模块ID'),
('*','created_at','创建时间'),
('*','updated_at','更新时间'),
('*','created_by','创建人ID'),
('*','updated_by','更新人ID'),
('*','is_deleted','删除标记：0未删/1已删'),
('*','deleted_at','删除时间'),
('*','remark','备注'),
('*','description','描述'),
('*','title','标题'),
('*','content','内容'),
('*','tags','标签（逗号分隔）'),
('*','sort','排序值（越小越靠前）'),
('*','task_id','任务ID（轮询与幂等依据）'),
('*','error_message','失败原因'),
('*','is_valid','是否有效：0否/1是'),
('*','version','版本号');

-- 3.2 im_user 用户表
INSERT INTO _tmp_im_col_comment_dict (tbl, col, comment_text) VALUES
('im_user','username','用户名（唯一）'),
('im_user','email','邮箱（唯一，登录与找回密码用）'),
('im_user','password_hash','密码哈希（BCrypt，不存明文）'),
('im_user','role','角色：USER普通用户 / ADMIN管理员'),
('im_user','status','状态：0正常 / 1禁用'),
('im_user','last_login_at','最近登录时间');

-- 3.3 im_question_module 题库模块表
INSERT INTO _tmp_im_col_comment_dict (tbl, col, comment_text) VALUES
('im_question_module','category_name','一级分类名（如 Java 后端开发 / 前端开发）'),
('im_question_module','category_id','所属分类ID（im_category.id）；与冗余字段 category_name 并存'),
('im_question_module','name','模块名称（如 Java 基础 & JVM）'),
('im_question_module','description','模块描述'),
('im_question_module','sort','排序值（越小越靠前）'),
('im_question_module','status','状态：0启用 / 1停用');

-- 3.4 im_question 题目表
INSERT INTO _tmp_im_col_comment_dict (tbl, col, comment_text) VALUES
('im_question','module_id','所属模块ID'),
('im_question','type','题型：1单选 / 2多选 / 3判断'),
('im_question','difficulty','难度：1简单 / 2中等 / 3困难'),
('im_question','stem','题干'),
('im_question','analysis','题目解析'),
('im_question','tags','标签（逗号分隔）'),
('im_question','status','状态：0启用 / 1停用 / 2草稿（AI生成待审核）'),
('im_question','draft_status','草稿状态：AI生成题目的审核状态'),
('im_question','created_by','创建人（管理员）ID');

-- 3.5 im_question_option 选项表
INSERT INTO _tmp_im_col_comment_dict (tbl, col, comment_text) VALUES
('im_question_option','question_id','所属题目ID'),
('im_question_option','option_key','选项标识：A/B/C/D，判断题为 T/F'),
('im_question_option','option_text','选项内容（判断题可为空）'),
('im_question_option','is_correct','是否正确选项：0否 / 1是'),
('im_question_option','sort','选项排序值');

-- 3.6 im_practice_record 作答记录表
INSERT INTO _tmp_im_col_comment_dict (tbl, col, comment_text) VALUES
('im_practice_record','user_id','用户ID'),
('im_practice_record','module_id','模块ID'),
('im_practice_record','question_id','题目ID'),
('im_practice_record','answers','用户作答内容（如 A、A,C、T）'),
('im_practice_record','is_correct','是否答对：0否 / 1是'),
('im_practice_record','answered_at','作答时间'),
('im_practice_record','time_cost_ms','作答耗时（毫秒）');

-- 3.7 im_checkin_day 打卡表
INSERT INTO _tmp_im_col_comment_dict (tbl, col, comment_text) VALUES
('im_checkin_day','user_id','用户ID'),
('im_checkin_day','checkin_date','打卡日期');

-- 3.8 im_interview_session 面试会话表
INSERT INTO _tmp_im_col_comment_dict (tbl, col, comment_text) VALUES
('im_interview_session','title','会话标题（岗位名）'),
('im_interview_session','resume_context','简历上下文（脱敏，用于 Redis 过期后重建会话）'),
('im_interview_session','jd_text','岗位 JD 原文'),
('im_interview_session','brief_json','结构化面试资料 brief JSON（PE-04 预留）'),
('im_interview_session','coverage_plan','岗位能力覆盖计划 JSON'),
('im_interview_session','retrain_from_session_id','专项续练来源会话ID；非空即专项会话（固定3轮、不计入统计）'),
('im_interview_session','interview_phase','细粒度阶段：INIT/PRECHECK/OPENING/QA/REVERSE_QA/EVALUATING；历史行为 NULL'),
('im_interview_session','simulation_mode','训练模式：FULL_SIM全真 / TRAINING训练'),
('im_interview_session','reverse_qa_json','反问环节内容与质量点评 JSON（不计入总分）'),
('im_interview_session','report_advice_json','各维度参考答法与生成状态 JSON，按维度幂等'),
('im_interview_session','runtime_state_json','运行状态快照：轮次、动作、计时、功能位'),
('im_interview_session','resume_text','历史简历字段（当前代码未使用）'),
('im_interview_session','difficulty','难度：1初级 / 2中级 / 3高级 / 4专家'),
('im_interview_session','focus','考察方向：1综合 / 2算法 / 3系统设计 / 4项目深挖'),
('im_interview_session','style','面试风格：1温和 / 2严肃'),
('im_interview_session','status','状态：0进行中 / 1已结束'),
('im_interview_session','started_at','开始时间'),
('im_interview_session','finished_at','结束时间'),
('im_interview_session','evaluation','面试评估结果 JSON（总分与各维度得分）'),
('im_interview_session','target_level','目标职级：JUNIOR/MID/SENIOR/EXPERT；历史行为 NULL'),
('im_interview_session','interview_round','面试轮次：FIRST/SECOND/THIRD/FINAL/HR；历史行为 NULL'),
('im_interview_session','target_company','目标公司（可空，仅用于场景描述）');

-- 3.9 im_interview_message 面试消息表
INSERT INTO _tmp_im_col_comment_dict (tbl, col, comment_text) VALUES
('im_interview_message','session_id','所属会话ID'),
('im_interview_message','role','角色：user用户 / assistant面试官 / system系统'),
('im_interview_message','kind','消息类型：ANSWER/QUESTION/HINT/REPHRASE；NULL 为历史消息'),
('im_interview_message','turn_no','轮次序号'),
('im_interview_message','content','消息内容'),
('im_interview_message','review_content','逐轮点评原文（与 content 的问题部分分离）');

-- 3.10 im_resume_optimization 简历优化表
INSERT INTO _tmp_im_col_comment_dict (tbl, col, comment_text) VALUES
('im_resume_optimization','user_id','用户ID'),
('im_resume_optimization','task_id','任务ID（轮询与幂等依据）'),
('im_resume_optimization','resume_name','版本名称；为空时按目标岗位+时间生成'),
('im_resume_optimization','target_job','目标岗位'),
('im_resume_optimization','resume_text','简历原文（含个人信息，需按留存策略清理）'),
('im_resume_optimization','job_description','岗位 JD'),
('im_resume_optimization','result_json','优化结果 JSON'),
('im_resume_optimization','status','状态：PROCESSING处理中 / DONE完成 / FAILED失败'),
('im_resume_optimization','error_message','失败原因');

-- 3.11 im_analytics_event 埋点事件表
INSERT INTO _tmp_im_col_comment_dict (tbl, col, comment_text) VALUES
('im_analytics_event','user_id','用户ID'),
('im_analytics_event','event_name','事件名（服务端白名单校验）'),
('im_analytics_event','session_key','会话ID或任务ID，按场次去重'),
('im_analytics_event','props_json','事件属性 JSON（不得含正文内容）'),
('im_analytics_event','client_ts','客户端时间戳（毫秒）');

-- 3.12 im_direction 方向表（软件开发 / 人工智能 / 网络安全）
INSERT INTO _tmp_im_col_comment_dict (tbl, col, comment_text) VALUES
('im_direction','id','方向ID'),
('im_direction','code','方向编码（唯一，如 soft / ai / cybersecurity）'),
('im_direction','name','方向名称（如 软件开发 / 人工智能 / 网络安全）'),
('im_direction','sort','排序值（越小越靠前）'),
('im_direction','status','状态：0启用 / 1禁用'),
('im_direction','created_at','创建时间'),
('im_direction','updated_at','更新时间');

-- 3.13 im_category 分类表（方向下的一级分类，如 Java生态 / 前端 / 算法）
INSERT INTO _tmp_im_col_comment_dict (tbl, col, comment_text) VALUES
('im_category','id','分类ID'),
('im_category','direction_id','所属方向ID（关联 im_direction.id）'),
('im_category','code','分类编码（唯一，如 java / frontend / algorithm）'),
('im_category','name','分类名称（如 Java生态 / 前端 / 算法）'),
('im_category','sort','排序值（越小越靠前）'),
('im_category','status','状态：0启用 / 1禁用'),
('im_category','created_at','创建时间'),
('im_category','updated_at','更新时间');

-- 3.14 im_user_mistake 错题表（Redis Set 为主，MySQL 作为后备持久化）
INSERT INTO _tmp_im_col_comment_dict (tbl, col, comment_text) VALUES
('im_user_mistake','id','主键ID'),
('im_user_mistake','user_id','用户ID'),
('im_user_mistake','question_id','题目ID'),
('im_user_mistake','created_at','加入错题本时间');

-- 3.15 im_user 额外额度字段（管理员补偿，使用后递减）
INSERT INTO _tmp_im_col_comment_dict (tbl, col, comment_text) VALUES
('im_user','extra_interview_quota','额外赠送的模拟面试次数（管理员补偿，使用后递减）'),
('im_user','extra_resume_quota','额外赠送的简历优化次数（管理员补偿，使用后递减）');

-- ------------------------------------------------------------
-- 4) 逐表生成 ALTER，按表合并成一条语句（每表只重建一次）
-- ------------------------------------------------------------
DROP PROCEDURE IF EXISTS _tmp_im_fill_column_comments;
DELIMITER $$
CREATE PROCEDURE _tmp_im_fill_column_comments()
BEGIN
  DECLARE done INT DEFAULT 0;
  DECLARE v_table VARCHAR(64);
  DECLARE v_cols  LONGTEXT;

  DECLARE cur CURSOR FOR
    SELECT c.TABLE_NAME
      FROM information_schema.COLUMNS c
      JOIN information_schema.TABLES t
        ON t.TABLE_SCHEMA = c.TABLE_SCHEMA AND t.TABLE_NAME = c.TABLE_NAME
     WHERE c.TABLE_SCHEMA = DATABASE()
       AND t.TABLE_TYPE = 'BASE TABLE'
       AND c.TABLE_NAME NOT LIKE '%tmp%'
       AND (c.COLUMN_COMMENT IS NULL OR c.COLUMN_COMMENT = '')
       AND c.EXTRA NOT LIKE '%VIRTUAL GENERATED%'
       AND c.EXTRA NOT LIKE '%STORED GENERATED%'
       AND NOT (c.EXTRA LIKE '%DEFAULT_GENERATED%'
                AND UPPER(COALESCE(c.COLUMN_DEFAULT, '')) NOT LIKE 'CURRENT_TIMESTAMP%')
     GROUP BY c.TABLE_NAME;
  DECLARE CONTINUE HANDLER FOR NOT FOUND SET done = 1;

  SET SESSION group_concat_max_len = 1024 * 1024;

  OPEN cur;
  read_loop: LOOP
    FETCH cur INTO v_table;
    IF done = 1 THEN LEAVE read_loop; END IF;

    SELECT GROUP_CONCAT(def ORDER BY ordinal_position SEPARATOR ', ')
      INTO v_cols
      FROM (
        SELECT c.ORDINAL_POSITION AS ordinal_position,
               CONCAT('MODIFY COLUMN `', c.COLUMN_NAME, '` ', c.COLUMN_TYPE,
                      -- 顺序必须合法：类型 → 字符集/排序规则 → 可空性 → 默认值 → 其他
                      IF(c.CHARACTER_SET_NAME IS NOT NULL,
                         CONCAT(' CHARACTER SET ', c.CHARACTER_SET_NAME, ' COLLATE ', c.COLLATION_NAME), ''),
                      IF(c.IS_NULLABLE = 'NO', ' NOT NULL', ' NULL'),
                      CASE
                        WHEN c.COLUMN_DEFAULT IS NULL THEN ''
                        WHEN UPPER(c.COLUMN_DEFAULT) LIKE 'CURRENT_TIMESTAMP%'
                          THEN ' DEFAULT CURRENT_TIMESTAMP'
                        WHEN c.COLUMN_TYPE REGEXP '^(tinyint|smallint|mediumint|int|bigint|decimal|numeric|float|double|bit)'
                          THEN CONCAT(' DEFAULT ', c.COLUMN_DEFAULT)
                        ELSE CONCAT(' DEFAULT ''', REPLACE(c.COLUMN_DEFAULT, '''', ''''''), '''')
                      END,
                      IF(LOWER(c.EXTRA) LIKE '%on update current_timestamp%', ' ON UPDATE CURRENT_TIMESTAMP', ''),
                      IF(LOWER(c.EXTRA) LIKE '%auto_increment%', ' AUTO_INCREMENT', ''),
                      ' COMMENT ''',
                      REPLACE(COALESCE(d.comment_text, g.comment_text,
                        CASE
                          WHEN c.COLUMN_NAME LIKE '%_json' THEN '扩展 JSON 数据'
                          WHEN c.COLUMN_NAME LIKE '%_ms'   THEN '耗时（毫秒）'
                          WHEN c.COLUMN_NAME LIKE '%_at'   THEN '时间'
                          WHEN c.COLUMN_NAME LIKE '%_id'   THEN '关联ID'
                          WHEN c.COLUMN_NAME LIKE 'is_%'   THEN '是否标记：0否 / 1是'
                          WHEN c.COLUMN_NAME LIKE '%_no'   THEN '序号/轮次'
                          ELSE CONCAT('待补充说明（', c.COLUMN_NAME, '）')
                        END), '''', ''''''),
                      '''') AS def
          FROM information_schema.COLUMNS c
          LEFT JOIN _tmp_im_col_comment_dict d
                 ON d.tbl = c.TABLE_NAME AND d.col = c.COLUMN_NAME
          LEFT JOIN _tmp_im_col_comment_dict g
                 ON g.tbl = '*' AND g.col = c.COLUMN_NAME
         WHERE c.TABLE_SCHEMA = DATABASE()
           AND c.TABLE_NAME = v_table
           AND (c.COLUMN_COMMENT IS NULL OR c.COLUMN_COMMENT = '')
           AND c.EXTRA NOT LIKE '%VIRTUAL GENERATED%'
           AND c.EXTRA NOT LIKE '%STORED GENERATED%'
           AND NOT (c.EXTRA LIKE '%DEFAULT_GENERATED%'
                    AND UPPER(COALESCE(c.COLUMN_DEFAULT, '')) NOT LIKE 'CURRENT_TIMESTAMP%')
         ORDER BY c.ORDINAL_POSITION
      ) x;

    IF v_cols IS NOT NULL AND LENGTH(v_cols) > 0 THEN
      -- PREPARE 只能接用户变量或字面量，不能用局部变量
      SET @_im_ddl = CONCAT('ALTER TABLE `', v_table, '` ', v_cols);
      PREPARE stmt FROM @_im_ddl;
      EXECUTE stmt;
      DEALLOCATE PREPARE stmt;
      SET @_im_ddl = NULL;
    END IF;
  END LOOP;
  CLOSE cur;
END$$
DELIMITER ;

CALL _tmp_im_fill_column_comments();
DROP PROCEDURE IF EXISTS _tmp_im_fill_column_comments;
DROP TABLE IF EXISTS _tmp_im_col_comment_dict;

-- ------------------------------------------------------------
-- 5) 结果校验
-- ------------------------------------------------------------
SELECT COLUMN_NAME  AS `字段`,
       COLUMN_TYPE  AS `类型`,
       IS_NULLABLE  AS `可空`,
       COLUMN_COMMENT AS `注释`
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 'im_interview_session'
   AND COLUMN_NAME IN ('runtime_state_json', 'report_advice_json');

SELECT TABLE_NAME AS `仍缺注释的表`, COUNT(*) AS `字段数`
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND (COLUMN_COMMENT IS NULL OR COLUMN_COMMENT = '')
   AND TABLE_NAME NOT LIKE '%tmp%'
 GROUP BY TABLE_NAME;
