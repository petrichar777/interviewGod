# 数据库表结构设计（Interview Master）—精简可维护版（少 JSON）

> 目标：表别太多，但也尽量不要用 JSON（JSON 不好读、不好改、也不利于条件查询）。  
> 取舍：保留“选项表”，把必须的 JSON（如面试消息）拆成独立表；不重要的标签用字符串保存。

## 1. 精简原则

- 角色不建表：`im_user.role`（只有 `USER/ADMIN`）
- 题目选项保留：`im_question_option`（便于管理端编辑、也避免 JSON）
- 题目正确答案不单独存：通过 `im_question_option.is_correct` 表达（多选也天然支持）
- 作答答案不使用 JSON：用 `answers` 字符串（例如 `A,C` 或 `T`）
- 面试消息不使用 JSON：拆表 `im_interview_message`（便于回放、分页、检索）
- 标签不建表：用 `tags` 字符串（例如 `JMM,Volatile,并发编程`）
- 忘记密码不建表：验证码走 Redis（短 TTL + 用后即删）

## 2. 最终表清单（10 张，够用且好维护）

| 表名 | 作用 |
| --- | --- |
| `im_user` | 用户、角色、登录信息 |
| `im_question_module` | 题库模块（含一级分类名） |
| `im_question` | 题目（题干、解析、难度、状态、标签） |
| `im_question_option` | 题目选项（含是否正确） |
| `im_practice_record` | 作答记录（事实表：统计/错题依据） |
| `im_checkin_day` | 打卡日表（配合 Redis Bitmap） |
| `im_interview_session` | 面试会话（JD/简历/偏好/状态） |
| `im_interview_message` | 面试消息流水（user/assistant/system） |
| `im_resume_optimization` | 简历优化任务与结果（含版本名、目标岗位） |
| `im_analytics_event` | 核心链路埋点事件（COM-01） |

## 3. 表结构（字段尽量少，但能完成功能）

### 3.1 用户表：`im_user`

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | PK | 用户ID |
| username | VARCHAR(32) | UNIQUE | 用户名 |
| email | VARCHAR(128) | UNIQUE | 邮箱 |
| password_hash | VARCHAR(255) | NOT NULL | 密码哈希 |
| role | VARCHAR(16) | NOT NULL | `USER` / `ADMIN` |
| status | TINYINT | NOT NULL | 0正常/1禁用 |
| last_login_at | DATETIME |  | 最近登录 |
| created_at | DATETIME | NOT NULL | 创建时间 |
| updated_at | DATETIME | NOT NULL | 更新时间 |

### 3.2 模块表：`im_question_module`

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | PK | 模块ID |
| category_name | VARCHAR(64) | NOT NULL | 分类名（如 Java 后端开发/前端开发） |
| name | VARCHAR(64) | NOT NULL | 模块名（如 Java 基础 & JVM） |
| description | VARCHAR(255) |  | 描述 |
| sort | INT | NOT NULL | 排序 |
| status | TINYINT | NOT NULL | 0启用/1停用 |
| created_at | DATETIME | NOT NULL | 创建时间 |
| updated_at | DATETIME | NOT NULL | 更新时间 |

### 3.3 题目表：`im_question`

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | PK | 题目ID |
| module_id | BIGINT | NOT NULL, IDX | 所属模块 |
| type | TINYINT | NOT NULL | 1单选/2多选/3判断 |
| difficulty | TINYINT | NOT NULL | 1简单/2中等/3困难 |
| stem | TEXT | NOT NULL | 题干 |
| analysis | TEXT |  | 解析 |
| tags | VARCHAR(255) |  | 逗号分隔标签（可选） |
| status | TINYINT | NOT NULL | 0上架/1下架 |
| created_by | BIGINT |  | 创建人（管理员） |
| created_at | DATETIME | NOT NULL | 创建时间 |
| updated_at | DATETIME | NOT NULL | 更新时间 |

### 3.4 选项表：`im_question_option`

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | PK | 选项ID |
| question_id | BIGINT | NOT NULL, IDX | 题目ID |
| option_key | VARCHAR(8) | NOT NULL | A/B/C/D；判断题可用 `T`/`F` |
| option_text | VARCHAR(512) |  | 选项内容（判断题可为空） |
| is_correct | TINYINT | NOT NULL | 0否/1是 |
| sort | INT | NOT NULL | 排序 |

约束建议：
- `UNIQUE(question_id, option_key)`

### 3.5 作答记录：`im_practice_record`

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | PK | 记录ID |
| user_id | BIGINT | NOT NULL, IDX | 用户ID |
| module_id | BIGINT | NOT NULL, IDX | 模块ID |
| question_id | BIGINT | NOT NULL, IDX | 题目ID |
| answers | VARCHAR(64) |  | 用户答案（如 `A`、`A,C`、`T`） |
| is_correct | TINYINT | NOT NULL | 0否/1是 |
| answered_at | DATETIME | NOT NULL | 作答时间 |

统计口径（足够用）：
- 已刷题目：`COUNT(DISTINCT question_id)`（按用户）
- 正确率：`SUM(is_correct)/COUNT(*)`
- 错题本：以 Redis Set 为主；必要时可用 `is_correct=0` 回溯

### 3.6 打卡日表：`im_checkin_day`

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | PK | 主键 |
| user_id | BIGINT | NOT NULL, IDX | 用户ID |
| checkin_date | DATE | NOT NULL | 打卡日期 |
| created_at | DATETIME | NOT NULL | 创建时间 |

约束建议：
- `UNIQUE(user_id, checkin_date)`

### 3.7 面试会话：`im_interview_session`

把“偏好 JSON”改成字段（更好查询和管理）。

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | PK | sessionId |
| user_id | BIGINT | NOT NULL, IDX | 用户ID |
| title | VARCHAR(128) |  | 标题（岗位名） |
| resume_context | LONGTEXT |  | 简历上下文（脱敏后，用于 Redis 过期后重建会话，2026-12-01 新增） |
| jd_text | LONGTEXT |  | 岗位 JD 原文 |
| brief_json | LONGTEXT |  | 结构化面试资料 brief（预留给 PE-04，2026-12-01 新增） |
| coverage_plan | LONGTEXT |  | 岗位能力覆盖计划 JSON（IM-08，2026-12-01 新增） |
| retrain_from_session_id | BIGINT |  | 专项续练来源会话ID（2026-12-05 新增）。**非空即为专项会话**，据此派生 `earlyStop=false`、固定 3 轮、不计入统计，不另设布尔列 |
| interview_phase | VARCHAR(20) |  | 细粒度阶段 `INIT`/`PRECHECK`/`OPENING`/`QA`/`REVERSE_QA`/`EVALUATING`（2026-12-05 新增）；历史行为 NULL，按旧版报告语义处理 |
| simulation_mode | VARCHAR(16) | NOT NULL DEFAULT 'FULL_SIM' | 训练双模 `FULL_SIM`/`TRAINING`（2026-12-05 新增） |
| reverse_qa_json | TEXT |  | 反问环节内容与质量点评 JSON，不计入总分（2026-12-05 新增） |
| report_advice_json | TEXT |  | 各维度参考答法与生成状态 JSON，按维度幂等（2026-12-05 新增） |
| resume_text | LONGTEXT |  | 历史字段，当前代码未使用 |
| difficulty | TINYINT | NOT NULL | 1初级/2中级/3高级/4专家 |
| focus | TINYINT | NOT NULL | 1综合/2算法/3系统设计/4项目深挖 |
| style | TINYINT | NOT NULL | 1温和/2严肃 |
| status | TINYINT | NOT NULL | 0进行中/1已结束 |
| started_at | DATETIME | NOT NULL | 开始时间 |
| finished_at | DATETIME |  | 结束时间 |
| created_at | DATETIME | NOT NULL | 创建时间 |
| updated_at | DATETIME | NOT NULL | 更新时间 |

### 3.8 面试消息：`im_interview_message`

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | PK | 消息ID |
| session_id | BIGINT | NOT NULL, IDX | 会话ID |
| role | VARCHAR(16) | NOT NULL | `user` / `assistant` / `system` |
| turn_no | INT | NOT NULL | 轮次 |
| content | LONGTEXT | NOT NULL | 内容 |
| created_at | DATETIME | NOT NULL | 创建时间 |

### 3.9 简历优化：`im_resume_optimization`

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | PK, AUTO | 主键 |
| user_id | BIGINT | NOT NULL, IDX | 用户ID |
| task_id | VARCHAR(64) | NOT NULL, UNIQUE | 任务ID，轮询与幂等依据 |
| resume_name | VARCHAR(64) |  | 版本名称（RS-05），为空时后端按目标岗位 + 时间生成 |
| target_job | VARCHAR(128) |  | 目标岗位（RS-05） |
| resume_text | LONGTEXT |  | 简历原文（个人信息，需按留存策略清理） |
| job_description | LONGTEXT |  | 岗位 JD |
| result_json | LONGTEXT |  | 优化结果 JSON |
| status | VARCHAR(16) | NOT NULL | `PROCESSING` / `DONE` / `FAILED` |
| error_message | VARCHAR(512) |  | 失败原因 |
| created_at | DATETIME | NOT NULL | 创建时间 |
| updated_at | DATETIME | NOT NULL | 更新时间 |

索引：`idx_user_id_id (user_id, id)` 支撑历史版本按用户倒序查询。

### 3.10 埋点事件：`im_analytics_event`

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | PK, AUTO | 主键 |
| user_id | BIGINT | NOT NULL, IDX | 用户ID |
| event_name | VARCHAR(64) | NOT NULL, IDX | 事件名（服务端白名单校验） |
| session_key | VARCHAR(64) |  | 会话ID或任务ID，按场次去重 |
| props_json | VARCHAR(1024) |  | 事件属性 JSON，不得含正文内容 |
| client_ts | BIGINT |  | 客户端时间戳（毫秒） |
| created_at | DATETIME | NOT NULL | 服务端接收时间 |

索引：`idx_event_created (event_name, created_at)`、`idx_user_created (user_id, created_at)`。

> 该表只做行为统计，不参与业务判断；写入失败不得影响业务接口。

### 3.11 外键与索引策略（推荐）

- 外键目标：保证数据完整性，避免脏数据
- 删除策略：
  - 题目删除时级联删除选项：`im_question_option.question_id -> im_question.id (ON DELETE CASCADE)`
  - 面试会话删除时级联删除消息：`im_interview_message.session_id -> im_interview_session.id (ON DELETE CASCADE)`
  - 用户删除时级联删除学习行为数据：`im_practice_record` / `im_checkin_day` / `im_interview_session`
- 约束策略：
  - 题目必须属于已存在模块
  - 作答记录必须关联已存在用户、模块、题目
  - 题目创建人可为空，管理员删除后设置为 NULL
- 索引补强：
  - `im_question(status, updated_at)` 支撑管理端按状态 + 更新时间查询
  - `im_practice_record(user_id, is_correct, answered_at)` 支撑正确率与错题统计
  - `im_interview_message(session_id, id)` 支撑 `sinceId` 增量拉取

## 4. 推荐 DDL（MySQL 8.0）

```sql
SET NAMES utf8mb4;

DROP TABLE IF EXISTS im_interview_message;
DROP TABLE IF EXISTS im_interview_session;
DROP TABLE IF EXISTS im_checkin_day;
DROP TABLE IF EXISTS im_practice_record;
DROP TABLE IF EXISTS im_question_option;
DROP TABLE IF EXISTS im_question;
DROP TABLE IF EXISTS im_question_module;
DROP TABLE IF EXISTS im_user;

CREATE TABLE im_user (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  username VARCHAR(32) NOT NULL COMMENT '用户名（唯一）',
  email VARCHAR(128) NOT NULL COMMENT '邮箱（唯一，登录账号之一）',
  password_hash VARCHAR(255) NOT NULL COMMENT '密码哈希（BCrypt/Argon2 等）',
  role VARCHAR(16) NOT NULL DEFAULT 'USER' COMMENT '角色：USER/ADMIN',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '状态：0正常 1禁用',
  last_login_at DATETIME NULL COMMENT '最近登录时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_username (username),
  UNIQUE KEY uk_user_email (email),
  KEY idx_user_role_status (role, status),
  KEY idx_user_created_at (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户表';

CREATE TABLE im_question_module (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '模块ID',
  category_name VARCHAR(64) NOT NULL COMMENT '一级分类名（如 Java 后端开发/前端开发）',
  name VARCHAR(64) NOT NULL COMMENT '模块名（如 Java 基础 & JVM）',
  description VARCHAR(255) NULL COMMENT '模块描述',
  sort INT NOT NULL DEFAULT 0 COMMENT '排序（越小越靠前）',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '状态：0启用 1停用',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_module_category (category_name, status),
  KEY idx_module_sort (sort)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题库模块表';

CREATE TABLE im_question (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '题目ID',
  module_id BIGINT NOT NULL COMMENT '所属模块ID',
  type TINYINT NOT NULL COMMENT '题型：1单选 2多选 3判断',
  difficulty TINYINT NOT NULL COMMENT '难度：1简单 2中等 3困难',
  stem TEXT NOT NULL COMMENT '题干',
  analysis TEXT NULL COMMENT '答案解析',
  tags VARCHAR(255) NULL COMMENT '标签（逗号分隔，可选）',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '状态：0上架 1下架',
  created_by BIGINT NULL COMMENT '创建人（管理员用户ID）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_question_module (module_id, status),
  KEY idx_question_type_diff (type, difficulty),
  KEY idx_question_created_at (created_at),
  KEY idx_question_status_updated (status, updated_at),
  CONSTRAINT fk_question_module FOREIGN KEY (module_id) REFERENCES im_question_module(id) ON UPDATE CASCADE ON DELETE RESTRICT,
  CONSTRAINT fk_question_created_by FOREIGN KEY (created_by) REFERENCES im_user(id) ON UPDATE CASCADE ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题目表';

CREATE TABLE im_question_option (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '选项ID',
  question_id BIGINT NOT NULL COMMENT '题目ID',
  option_key VARCHAR(8) NOT NULL COMMENT '选项标识：A/B/C/D；判断题可用 T/F',
  option_text VARCHAR(512) NULL COMMENT '选项内容（判断题可为空）',
  is_correct TINYINT NOT NULL DEFAULT 0 COMMENT '是否正确：0否 1是',
  sort INT NOT NULL DEFAULT 0 COMMENT '排序（越小越靠前）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_question_option (question_id, option_key),
  KEY idx_option_question (question_id),
  KEY idx_option_correct (question_id, is_correct),
  KEY idx_option_sort (question_id, sort),
  CONSTRAINT fk_option_question FOREIGN KEY (question_id) REFERENCES im_question(id) ON UPDATE CASCADE ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题目选项表';

CREATE TABLE im_practice_record (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '作答记录ID',
  user_id BIGINT NOT NULL COMMENT '用户ID',
  module_id BIGINT NOT NULL COMMENT '模块ID（冗余便于查询）',
  question_id BIGINT NOT NULL COMMENT '题目ID',
  answers VARCHAR(64) NULL COMMENT '用户答案（如 A、A,C、T）',
  is_correct TINYINT NOT NULL DEFAULT 0 COMMENT '是否正确：0否 1是',
  answered_at DATETIME NOT NULL COMMENT '作答时间',
  PRIMARY KEY (id),
  KEY idx_record_user_time (user_id, answered_at),
  KEY idx_record_user_module (user_id, module_id, answered_at),
  KEY idx_record_user_question (user_id, question_id, answered_at),
  KEY idx_record_question_time (question_id, answered_at),
  KEY idx_record_user_correct (user_id, is_correct, answered_at),
  CONSTRAINT fk_record_user FOREIGN KEY (user_id) REFERENCES im_user(id) ON UPDATE CASCADE ON DELETE CASCADE,
  CONSTRAINT fk_record_module FOREIGN KEY (module_id) REFERENCES im_question_module(id) ON UPDATE CASCADE ON DELETE RESTRICT,
  CONSTRAINT fk_record_question FOREIGN KEY (question_id) REFERENCES im_question(id) ON UPDATE CASCADE ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='刷题作答记录表（事实表）';

CREATE TABLE im_checkin_day (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '打卡记录ID',
  user_id BIGINT NOT NULL COMMENT '用户ID',
  checkin_date DATE NOT NULL COMMENT '打卡日期',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_checkin_user_date (user_id, checkin_date),
  KEY idx_checkin_user (user_id, checkin_date),
  CONSTRAINT fk_checkin_user FOREIGN KEY (user_id) REFERENCES im_user(id) ON UPDATE CASCADE ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='打卡日表（用于历史留存/补偿）';

CREATE TABLE im_interview_session (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '面试会话ID（sessionId）',
  user_id BIGINT NOT NULL COMMENT '用户ID',
  title VARCHAR(128) NULL COMMENT '标题（岗位名）',
  jd_text LONGTEXT NULL COMMENT '岗位JD文本',
  resume_text LONGTEXT NULL COMMENT '简历摘要/文本',
  difficulty TINYINT NOT NULL DEFAULT 2 COMMENT '难度：1初级 2中级 3高级 4专家',
  focus TINYINT NOT NULL DEFAULT 1 COMMENT '侧重：1综合 2算法 3系统设计 4项目深挖',
  style TINYINT NOT NULL DEFAULT 2 COMMENT '风格：1温和 2严肃',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '状态：0进行中 1已结束',
  started_at DATETIME NOT NULL COMMENT '开始时间',
  finished_at DATETIME NULL COMMENT '结束时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_session_user_status (user_id, status, started_at),
  KEY idx_session_started_at (started_at),
  KEY idx_session_user_started (user_id, started_at),
  CONSTRAINT fk_session_user FOREIGN KEY (user_id) REFERENCES im_user(id) ON UPDATE CASCADE ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 模拟面试会话表';

CREATE TABLE im_interview_message (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '消息ID',
  session_id BIGINT NOT NULL COMMENT '面试会话ID',
  role VARCHAR(16) NOT NULL COMMENT '消息角色：user/assistant/system',
  turn_no INT NOT NULL DEFAULT 0 COMMENT '轮次编号',
  content LONGTEXT NOT NULL COMMENT '消息内容',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_message_session_turn (session_id, turn_no, id),
  KEY idx_message_session_time (session_id, created_at),
  KEY idx_message_session_since (session_id, id),
  CONSTRAINT fk_message_session FOREIGN KEY (session_id) REFERENCES im_interview_session(id) ON UPDATE CASCADE ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 模拟面试消息表';
```

## 5. 与 Redis 的分工（保持 PRD 选型）

- 错题本（Redis Set）
  - Key：`user:mistakes:{userId}`，成员：`questionId`
  - 写入：提交答案判错时 `SADD`
  - 随机重练：`SRANDMEMBER key count`
- 打卡（Redis Bitmap + DB 日表）
  - Key：`user:sign:{yyyyMM}` offset=day-1
  - DB：`im_checkin_day` 作为历史留存/补偿
- 面试会话（Redis Session 状态机 + DB 会话/消息落地）
  - Redis：运行态（turn、last_question、is_finished）
  - DB：`im_interview_session` + `im_interview_message` 用于回放与复盘

