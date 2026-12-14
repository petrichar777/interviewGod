-- 执行前表结构快照 2026-12-01T17:05:36.727893

CREATE TABLE `im_interview_session` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '面试会话ID（sessionId）',
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `title` varchar(128) DEFAULT NULL COMMENT '标题（岗位名）',
  `resume_context` longtext COMMENT '绠�鍘嗕笂涓嬫枃锛堣劚鏁忓悗锛岀敤浜� AI 杩介棶锛�',
  `jd_text` longtext COMMENT '岗位JD文本',
  `brief_json` longtext COMMENT '缁撴瀯鍖栭潰璇曡祫鏂� brief JSON锛圥E-04 浣跨敤锛�',
  `resume_text` longtext COMMENT '简历摘要/文本',
  `difficulty` tinyint NOT NULL DEFAULT '2' COMMENT '难度：1初级 2中级 3高级 4专家',
  `focus` tinyint NOT NULL DEFAULT '1' COMMENT '侧重：1综合 2算法 3系统设计 4项目深挖',
  `style` tinyint NOT NULL DEFAULT '2' COMMENT '风格：1温和 2严肃',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '状态：0进行中 1已结束',
  `evaluation` longtext COMMENT 'AI评分JSON',
  `started_at` datetime NOT NULL COMMENT '开始时间',
  `finished_at` datetime DEFAULT NULL COMMENT '结束时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_session_user_status` (`user_id`,`status`,`started_at`),
  KEY `idx_session_started_at` (`started_at`),
  KEY `idx_session_user_started` (`user_id`,`started_at`),
  KEY `idx_user_status_finished` (`user_id`,`status`,`finished_at` DESC),
  KEY `idx_user_status_difficulty` (`user_id`,`status`,`difficulty`),
  CONSTRAINT `fk_session_user` FOREIGN KEY (`user_id`) REFERENCES `im_user` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=88 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI 模拟面试会话表';

-- 执行前行数: im_interview_session = 65

CREATE TABLE `im_resume_optimization` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `task_id` varchar(100) NOT NULL COMMENT '异步任务ID',
  `resume_text` text NOT NULL COMMENT '简历原文',
  `job_description` text COMMENT '岗位描述（JD）',
  `result_json` mediumtext COMMENT '分析结果JSON（ResumeOptimizeResultResponse序列化）',
  `status` varchar(20) NOT NULL DEFAULT 'PROCESSING' COMMENT '状态：PROCESSING-分析中，DONE-已完成，FAILED-失败',
  `error_message` varchar(500) DEFAULT NULL COMMENT '失败时的错误信息',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_ro_user_id` (`user_id`),
  KEY `idx_ro_task_id` (`task_id`)
) ENGINE=InnoDB AUTO_INCREMENT=23 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='简历优化记录表';

-- 执行前行数: im_resume_optimization = 22
