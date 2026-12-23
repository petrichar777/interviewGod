# 面试达人 · 答题快照字段迁移与部署验证说明（UIX02-DEP-01）

日期：2026-12-21；对应问题：`UIX02-DEP-01`（P1 / 发布准备）；关联脚本：`sql/2026-12-13_repair_attempt_and_tags.sql`（已发布脚本，**不在原文件上修改**）。本说明只补索引、依赖、验证、备份与回退，不新增业务迁移；**未经授权不得对生产或共享开发库执行 DDL**。

## 1. 目标表与列

`im_practice_record` 需要以下三列，供 `PracticeMapper` 的答题提交与幂等回放读写：

| 列名 | 类型 | 可空 | 默认值 | 用途 | 源码引用 |
| --- | --- | --- | --- | --- | --- |
| `analysis_snapshot` | `LONGTEXT` | YES | NULL | 提交时的解析快照（`explanation` 拆分前的原文） | `PracticeMapper.java:114,137,156`；`PracticeService.java:465,493` |
| `tags_snapshot` | `LONGTEXT` | YES | NULL | 提交时的标签快照 | `PracticeMapper.java:114,138,157`；`PracticeService.java:466,496` |
| `mode_snapshot` | `VARCHAR(16)` | YES | NULL | 提交时的练习模式（`PracticeService` 用于同一 `attemptId` 跨模式冲突校验） | `PracticeMapper.java:114,138,157`；`PracticeService.java:456` |

同一脚本后半段还会按需修复 `im_question.tags` 第 65 项及以后的长尾标签，写入 `im_knowledge_point` / `im_question_point`（依赖第 3 节的知识点表迁移）。

### 索引评估

- 三列为快照内容列，**不新增数据库索引**。
- 回放查询按 `WHERE user_id = ? AND attempt_id = ?` 命中 `uk_user_attempt(user_id, attempt_id)`（由 `2026-12-13_add_attempt_id_to_im_practice_record.sql` 创建）。
- 上线后可用 `EXPLAIN SELECT question_id, analysis_snapshot, tags_snapshot, mode_snapshot FROM im_practice_record WHERE user_id = ? AND attempt_id = ?;` 复核 `key = uk_user_attempt`。如后续出现按快照列过滤的查询，再另行评估索引方案。

## 2. 执行顺序与依赖

按单文件逐个执行，**禁止批量执行整个 `sql/` 目录**：

1. `sql/2026-03-23_add_time_cost_ms_to_im_practice_record.sql`（`time_cost_ms` 基础列，新库必需）
2. `sql/2026-12-13_add_attempt_id_to_im_practice_record.sql`（`attempt_id` + `uk_user_attempt`）
3. `sql/2026-12-13_add_result_snapshot_to_im_practice_record.sql`（`correct_answers` / `auto_added_mistake` / `auto_removed_mistake`）
4. `sql/2026-12-16_create_knowledge_point_and_learning_tables_compat.sql`（`im_knowledge_point` / `im_question_point` 等知识点与学习表）
5. `sql/2026-12-13_repair_attempt_and_tags.sql`（本说明对应的三列补列 + 长尾标签修复）

说明：

- 第 5 步脚本头部要求先执行 `attempt_id`、判题快照、知识点和学习表迁移；其存储过程会写入 `im_knowledge_point` / `im_question_point`，因此必须排在 `2026-12-16` 兼容建表脚本之后。
- **禁止执行** `sql/2026-12-13_create_knowledge_point_and_learning_tables.sql`：文件内容已损坏（为 AxiosHeaders 前端压缩 JS，不是 SQL）；知识点与学习表统一使用 `2026-12-16_create_knowledge_point_and_learning_tables_compat.sql`。
- 漏执行第 5 步时，答题提交会因 `Unknown column 'analysis_snapshot' in 'field list'` 返回 500（UIX-02 联调已在隔离库复现并确认补列后恢复）。

## 3. 迁移前检查（只读）

```sql
-- 确认当前库正确，禁止在未 USE 或连到非目标库时执行
SELECT DATABASE() AS current_db, VERSION() AS mysql_version;

-- 目标表与知识点表是否齐全
SELECT table_name
  FROM information_schema.tables
 WHERE table_schema = DATABASE()
   AND table_name IN ('im_practice_record', 'im_question', 'im_knowledge_point', 'im_question_point')
 ORDER BY table_name;

-- 三列当前状态（预期：新库 0 行；已补列库 3 行）
SELECT column_name, column_type, is_nullable, character_maximum_length
  FROM information_schema.columns
 WHERE table_schema = DATABASE()
   AND table_name = 'im_practice_record'
   AND column_name IN ('analysis_snapshot', 'tags_snapshot', 'mode_snapshot')
 ORDER BY ordinal_position;

-- 数据规模与历史空值基线（按三列实际存在情况动态生成，列尚未创建时不会报 Unknown column）
-- 输出说明：analysis_null_rows / tags_null_rows / mode_null_rows 为 NULL 表示该列当前不存在
-- （新库迁移前属预期）；列存在时显示 NULL 行数，空表为 NULL 也属正常。
SET @has_analysis := (SELECT COUNT(*) FROM information_schema.columns
                       WHERE table_schema = DATABASE()
                         AND table_name = 'im_practice_record'
                         AND column_name = 'analysis_snapshot');
SET @has_tags := (SELECT COUNT(*) FROM information_schema.columns
                   WHERE table_schema = DATABASE()
                     AND table_name = 'im_practice_record'
                     AND column_name = 'tags_snapshot');
SET @has_mode := (SELECT COUNT(*) FROM information_schema.columns
                   WHERE table_schema = DATABASE()
                     AND table_name = 'im_practice_record'
                     AND column_name = 'mode_snapshot');

SET @baseline_sql := CONCAT(
  'SELECT COUNT(*) AS total_rows',
  IF(@has_analysis > 0, ', SUM(analysis_snapshot IS NULL) AS analysis_null_rows', ', NULL AS analysis_null_rows'),
  IF(@has_tags > 0, ', SUM(tags_snapshot IS NULL) AS tags_null_rows', ', NULL AS tags_null_rows'),
  IF(@has_mode > 0, ', SUM(mode_snapshot IS NULL) AS mode_null_rows', ', NULL AS mode_null_rows'),
  ' FROM im_practice_record'
);
PREPARE baseline_stmt FROM @baseline_sql;
EXECUTE baseline_stmt;
DEALLOCATE PREPARE baseline_stmt;
```

执行窗口：按脚本注释在暂停题目编辑/答题写入的维护窗口执行，并先完成第 5 节备份。应用代码发布与数据库迁移顺序：先完成迁移并验证列存在，再启动/放量依赖三列的新版后端；旧版后端不读写这三列，可兼容共存。

## 4. 执行与重复执行策略

执行方式（凭据通过环境变量或交互输入，不写入脚本/日志/证据）：

```bash
mysql -h<host> -P<port> -u<user> -p <database> < sql/2026-12-13_repair_attempt_and_tags.sql
```

脚本重复执行策略：

- 三列均先查 `information_schema.columns`，已存在则执行 `SELECT 1` 跳过，不会重复 `ADD COLUMN`。
- 长尾标签存储过程先 `DROP PROCEDURE IF EXISTS` 再创建，结束时删除；临时表 `DROP TEMPORARY TABLE IF EXISTS`。
- 知识点与题目-知识点关系使用 `INSERT IGNORE` + 唯一键，重复执行不新增重复记录；超过 64 字符或空白标签会被跳过并输出 `skipped_length` 供人工核对。
- 重复执行不会覆盖或清空已写入的 `analysis_snapshot` / `tags_snapshot` / `mode_snapshot` 值，也不会修改旧作答的 `NULL`。

## 5. 历史数据处理

- 存量 `im_practice_record` 的三列保持 `NULL`，**不做推测性回填**（历史作答当时的解析/标签/模式无法从当前题目可靠还原）。
- 旧记录回放由 `PracticeService.replayStoredAttempt` 兜底：
  - `modeSnapshot == null`：跳过同一 `attemptId` 跨模式冲突校验；
  - `analysisSnapshot` / `tagsSnapshot` 为空：保留当前题目解析/标签；
  - 判题快照以 `correct_answers` 等已有列判断，旧记录仍按既有降级逻辑返回。
- 新提交由 `PracticeMapper.insertPracticeRecord` 写入三列快照；同一 `attemptId` 重试返回首次结果，不重复记账。

## 6. 迁移后验证

```sql
-- 1) 三列存在且类型与 Mapper 匹配（预期 longtext/YES、longtext/YES、varchar(16)/YES）
SELECT column_name, column_type, is_nullable, character_maximum_length
  FROM information_schema.columns
 WHERE table_schema = DATABASE()
   AND table_name = 'im_practice_record'
   AND column_name IN ('analysis_snapshot', 'tags_snapshot', 'mode_snapshot')
 ORDER BY ordinal_position;

SHOW COLUMNS FROM im_practice_record LIKE '%_snapshot';

-- 2) 知识点表存在（标签修复目标）
SELECT table_name
  FROM information_schema.tables
 WHERE table_schema = DATABASE()
   AND table_name IN ('im_knowledge_point', 'im_question_point');

-- 3) 回放查询命中唯一索引
EXPLAIN SELECT question_id, analysis_snapshot, tags_snapshot, mode_snapshot
  FROM im_practice_record
 WHERE user_id = 1 AND attempt_id = 'sample-attempt-id';
```

迁移脚本结果验收（必须满足）：

- 执行 `sql/2026-12-13_repair_attempt_and_tags.sql` 时，脚本会输出长尾标签修复结果集，其中 `missing_relations` 为验收指标；**验收标准：`missing_relations = 0`**，表示所有进入修复集（`im_question.tags` 第 65 项及以后、去空白后非空且长度不超过 64 字符）的标签均已具备 `scope_id = 0` 的 `im_knowledge_point` 记录，并已建立对应的 `im_question_point(question_id, point_id)` 关系。
- `missing_relations > 0` 视为迁移未通过：不得放量或切换新版后端，需排查唯一键/字符集/规范化冲突并修复后重跑脚本（脚本幂等），直至输出 `missing_relations = 0`；复验时以重跑脚本的结果集为准并留存记录。
- 脚本同时输出的 `skipped_length` 行表示因超过 64 字符或为空白被跳过的标签（不参与 `missing_relations` 计算）；需登记人工确认处理，但不得以存在 `skipped_length` 行为由忽略 `missing_relations = 0` 的硬性验收条件。

业务冒烟（隔离环境）：

1. 登录测试账号，调用 `POST /api/practice/questions/{questionId}/submit`（携带 `attemptId`），预期 HTTP 200 且返回判题结果、解析、标签。
2. 核对最新记录：`SELECT attempt_id, mode_snapshot, analysis_snapshot IS NOT NULL AS has_analysis, tags_snapshot IS NOT NULL AS has_tags FROM im_practice_record ORDER BY id DESC LIMIT 1;`
3. 用相同 `attemptId` 重试同一请求，预期返回一致结果且不新增记录；换练习模式复用同一 `attemptId` 预期 409。

## 7. 备份与回退

### 备份（迁移前）

```bash
# 逻辑备份相关表（不改表结构；文件名按日期命名，不覆盖旧备份）
mysqldump --single-transaction --routines --triggers --default-character-set=utf8mb4 \
  -h<host> -P<port> -u<user> -p <database> \
  im_practice_record im_question im_knowledge_point im_question_point \
  > backup_before_20261213_repair_$(date +%Y%m%d%H%M%S).sql
```

- 备份后检查文件非空、包含 `CREATE TABLE` 与 `INSERT INTO`；记录备份路径与校验值。
- 本地/隔离库为 MySQL 5.7.26，生产为 MySQL 8.0：备份/恢复应在同大版本目标库验证，不跨版本直接覆盖。

### 回退

- **应用回退（默认）**：回退到不读写三列的后端版本即可。三列可空且为纯增量，保留列与已写入的快照数据；无需执行删列 DDL。标签修复只做幂等新增，如需回退知识点表变更，按 `sql/2026-12-13_create_knowledge_point_and_learning_tables_rollback.sql`（默认保留表与数据，仅显式 `@allow_drop=1` 才删表）。
- **撤销三列（仅在明确授权后的维护窗口）**：停止答题写入 → 完成备份 → 执行下方语句；删除后历史幂等回放将失去解析/标签/模式快照，退化为按当前题目配置返回。脚本无独立回滚文件，以下语句仅作回退依据，**不得擅自执行**：

```sql
ALTER TABLE im_practice_record
  DROP COLUMN mode_snapshot,
  DROP COLUMN tags_snapshot,
  DROP COLUMN analysis_snapshot;
```

## 8. 只读核对记录

- 已核对 `sql/2026-12-13_repair_attempt_and_tags.sql`：目标列为 `analysis_snapshot LONGTEXT NULL`、`tags_snapshot LONGTEXT NULL`、`mode_snapshot VARCHAR(16) NULL`，与 `PracticeMapper.java:114,137-138,156-157` 的读写字段一一对应；脚本未创建索引，回放查询依赖 `uk_user_attempt`。
- 已核对 `sql/README.md` 补齐本脚本索引；损坏的 `2026-12-13_create_knowledge_point_and_learning_tables.sql` 仍标注禁止执行并指向 `2026-12-16` 兼容脚本。
- 未修改任何已发布 SQL 脚本，未执行 DDL；隔离库只读核对结果见交付记录（若本地隔离 MySQL 未运行，则记录为未验证项，待主 Agent 在授权隔离库复核）。
