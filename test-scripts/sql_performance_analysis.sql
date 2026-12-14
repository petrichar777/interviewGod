-- ============================================================
-- 面试准备网站 — SQL 性能分析与索引优化建议
-- 适用数据库: MySQL 8.0
-- 分析日期: 2026-05-30
-- ============================================================

-- ============================================================
-- 一、检查现有索引
-- ============================================================

-- 查看所有表的索引情况
SELECT
    t.TABLE_NAME,
    t.TABLE_ROWS,
    t.DATA_LENGTH,
    t.INDEX_LENGTH,
    s.INDEX_NAME,
    s.COLUMN_NAME,
    s.SEQ_IN_INDEX,
    s.NON_UNIQUE
FROM information_schema.TABLES t
LEFT JOIN information_schema.STATISTICS s
    ON t.TABLE_NAME = s.TABLE_NAME AND t.TABLE_SCHEMA = s.TABLE_SCHEMA
WHERE t.TABLE_SCHEMA = 'interviewmaster'
  AND t.TABLE_NAME LIKE 'im_%'
ORDER BY t.TABLE_NAME, s.INDEX_NAME, s.SEQ_IN_INDEX;


-- ============================================================
-- 二、检查慢查询（需要 slow_query_log 开启）
-- ============================================================

-- 查看慢查询配置
SHOW VARIABLES LIKE 'slow_query%';
SHOW VARIABLES LIKE 'long_query_time';


-- ============================================================
-- 三、分析关键查询的执行计划
-- ============================================================

-- 3.1 面试完成记录列表（最常用的列表查询）
-- 对应: InterviewSessionMapper.countCompletedSessions / listCompletedSessions
EXPLAIN SELECT id, title, difficulty, focus, style, evaluation, finished_at
FROM im_interview_session
WHERE user_id = 1 AND status = 1
ORDER BY finished_at DESC
LIMIT 0, 10;

-- 3.2 错题分页查询（最复杂的查询）
-- 对应: PracticeMapper.listMistakeQuestionIdsPaged
EXPLAIN SELECT q.id
FROM im_question q
INNER JOIN (
    SELECT question_id, MAX(answered_at) AS last_wrong_at
    FROM im_practice_record
    WHERE user_id = 1 AND is_correct = 0
    AND question_id IN (1, 2, 3)  -- 示例 ID
    GROUP BY question_id
) p ON q.id = p.question_id
WHERE q.status = 0
ORDER BY p.last_wrong_at DESC, q.id DESC
LIMIT 0, 20;

-- 3.3 错题计数查询
-- 对应: PracticeMapper.countMistakeQuestions
EXPLAIN SELECT COUNT(*)
FROM im_question q
INNER JOIN (
    SELECT question_id
    FROM im_practice_record
    WHERE user_id = 1 AND is_correct = 0
    AND question_id IN (1, 2, 3)
    GROUP BY question_id
) p ON q.id = p.question_id
WHERE q.status = 0;

-- 3.4 最后答错时间批量查询
-- 对应: PracticeMapper.listLastWrongAtByQuestionIds
EXPLAIN SELECT question_id AS questionId, MAX(answered_at) AS lastWrongAt
FROM im_practice_record
WHERE user_id = 1 AND is_correct = 0
AND question_id IN (1, 2, 3)
GROUP BY question_id;

-- 3.5 已完成题目查询
-- 对应: PracticeMapper.listDoneQuestionIdsByUserAndModule
EXPLAIN SELECT DISTINCT question_id
FROM im_practice_record
WHERE user_id = 1 AND module_id = 1;

-- 3.6 模块题目统计
-- 对应: PracticeMapper.countAvailableQuestionByModuleIds + countDoneQuestionByUserAndModuleIds
EXPLAIN SELECT module_id AS moduleId, COUNT(*) AS total
FROM im_question
WHERE status = 0 AND module_id IN (1, 2, 3)
GROUP BY module_id;

EXPLAIN SELECT module_id AS moduleId, COUNT(DISTINCT question_id) AS total
FROM im_practice_record
WHERE user_id = 1 AND module_id IN (1, 2, 3)
GROUP BY module_id;

-- 3.7 签到记录查询
EXPLAIN SELECT * FROM im_checkin_day
WHERE user_id = 1
ORDER BY checkin_date DESC;

-- 3.8 用户登录查询
EXPLAIN SELECT * FROM im_user
WHERE username = 'test' OR email = 'test@test.com';


-- ============================================================
-- 四、建议新增的索引
-- ============================================================

-- 4.1 面试会话表 — 用户面试记录列表查询
-- 查询模式: WHERE user_id = ? AND status = ? ORDER BY finished_at DESC
ALTER TABLE im_interview_session
    ADD INDEX idx_user_status_finished (user_id, status, finished_at DESC);

-- 4.2 面试会话表 — 按模式的统计查询
-- 查询模式: WHERE user_id = ? AND status = ? AND difficulty = ?
ALTER TABLE im_interview_session
    ADD INDEX idx_user_status_difficulty (user_id, status, difficulty);

-- 4.3 练习记录表 — 错题查询的核心索引
-- 查询模式: WHERE user_id = ? AND is_correct = 0 AND question_id IN (...) GROUP BY question_id
-- 这个索引对 listMistakeQuestionIdsPaged 和 listLastWrongAtByQuestionIds 至关重要
ALTER TABLE im_practice_record
    ADD INDEX idx_user_correct_question_time (user_id, is_correct, question_id, answered_at DESC);

-- 4.4 练习记录表 — 模块维度查询
-- 查询模式: WHERE user_id = ? AND module_id = ? -> SELECT DISTINCT question_id
-- 查询模式: WHERE user_id = ? AND module_id IN (...) GROUP BY module_id
ALTER TABLE im_practice_record
    ADD INDEX idx_user_module_question (user_id, module_id, question_id);

-- 4.5 签到表 — 签到日期范围查询
-- 查询模式: WHERE user_id = ? AND checkin_date BETWEEN ? AND ?
ALTER TABLE im_checkin_day
    ADD INDEX idx_user_checkin_date (user_id, checkin_date);

-- 4.6 用户表 — 用户名/邮箱唯一索引（如果没有的话）
-- 确保 username 和 email 有唯一索引，防止重复注册
ALTER TABLE im_user
    ADD UNIQUE INDEX idx_username (username);
ALTER TABLE im_user
    ADD UNIQUE INDEX idx_email (email);


-- ============================================================
-- 五、检查冗余索引
-- ============================================================

-- 通过 pt-duplicate-key-checker (Percona Toolkit) 或手动检查：
-- 如果 (user_id, status, finished_at) 已经存在，则 (user_id, status) 是冗余的
-- 因为有最左前缀原则

-- 查看特定表的索引
SHOW INDEX FROM im_practice_record;
SHOW INDEX FROM im_interview_session;
SHOW INDEX FROM im_question;
SHOW INDEX FROM im_checkin_day;
SHOW INDEX FROM im_user;


-- ============================================================
-- 六、查询优化建议（不依赖新增索引）
-- ============================================================

-- 6.1 PracticeMapper.listMistakeQuestionIdsPaged
-- 当前查询使用了子查询 + JOIN，可考虑改写为窗口函数（MySQL 8.0 支持）：

/*
SELECT q.id
FROM im_question q
INNER JOIN (
    SELECT question_id,
           MAX(answered_at) AS last_wrong_at,
           ROW_NUMBER() OVER (ORDER BY MAX(answered_at) DESC) AS rn
    FROM im_practice_record
    WHERE user_id = ? AND is_correct = 0
      AND question_id IN (...)
    GROUP BY question_id
) p ON q.id = p.question_id
WHERE q.status = 0
  AND p.rn BETWEEN ? AND ?
ORDER BY p.last_wrong_at DESC;
*/

-- 6.2 对于 InterviewService.getSessionMessages() Redis miss rebuild
-- 当前逐个 hPutAll，建议改为 pipeline 批量操作（见 Java 代码修复建议）

-- 6.3 对于大量 questionIds 的 IN 子句
-- 如果用户错题数超过 1000，IN (?) 可能效率降低
-- 考虑使用临时表或分批查询


-- ============================================================
-- 七、表数据量监控查询
-- ============================================================

-- 各表行数和大小
SELECT
    TABLE_NAME,
    TABLE_ROWS,
    ROUND(DATA_LENGTH / 1024 / 1024, 2) AS data_mb,
    ROUND(INDEX_LENGTH / 1024 / 1024, 2) AS index_mb,
    ROUND((DATA_LENGTH + INDEX_LENGTH) / 1024 / 1024, 2) AS total_mb
FROM information_schema.TABLES
WHERE TABLE_SCHEMA = 'interviewmaster'
  AND TABLE_NAME LIKE 'im_%'
ORDER BY (DATA_LENGTH + INDEX_LENGTH) DESC;

-- im_practice_record 表增长最快，需要重点关注：
-- 每个用户每次答题插入一条记录
-- 预估：1000 用户 × 每天 50 题 × 365 天 = 18,250,000 条/年
-- 建议：定期归档超过 1 年的记录
