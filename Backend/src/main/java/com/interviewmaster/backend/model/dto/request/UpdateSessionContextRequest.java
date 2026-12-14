package com.interviewmaster.backend.model.dto.request;

import lombok.Data;

/**
 * 补充会话上下文（IM-03）：当 Redis 过期且历史会话未持久化简历/JD 时，
 * 用户可补录资料后继续作答，避免只能重建面试。
 */
@Data
public class UpdateSessionContextRequest {

    /** 简历文本（可从文件解析后传入） */
    private String resumeText;

    /** 岗位 JD */
    private String jdText;
}
