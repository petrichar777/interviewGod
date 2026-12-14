CREATE TABLE im_resume_optimization (
    id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键ID',
    user_id BIGINT NOT NULL COMMENT '用户ID',
    task_id VARCHAR(100) NOT NULL COMMENT '异步任务ID',
    resume_text TEXT NOT NULL COMMENT '简历原文',
    job_description TEXT COMMENT '岗位描述（JD）',
    result_json MEDIUMTEXT COMMENT '分析结果JSON（ResumeOptimizeResultResponse序列化）',
    status VARCHAR(20) NOT NULL DEFAULT 'PROCESSING' COMMENT '状态：PROCESSING-分析中，DONE-已完成，FAILED-失败',
    error_message VARCHAR(500) COMMENT '失败时的错误信息',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    INDEX idx_ro_user_id (user_id),
    INDEX idx_ro_task_id (task_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='简历优化记录表';
