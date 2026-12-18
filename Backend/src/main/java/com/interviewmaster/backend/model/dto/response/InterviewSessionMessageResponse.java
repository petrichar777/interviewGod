package com.interviewmaster.backend.model.dto.response;

import lombok.Data;

@Data
public class InterviewSessionMessageResponse {

    private Long id;

    private String role;

    private String kind;

    private Integer turnNo;

    private String content;

    private String contentFormat;

    private String reviewTitle;

    private String reviewType;

    /**
     * 逐轮点评原文（T-08），与 content 中的问题部分分离。
     * 历史消息为 null，前端回退按 `### 回答点评` / `### 下一问` 切分。
     */
    private String reviewContent;

    private Boolean typing;

    /** AI 点评不可用的降级回合（模板兜底），评估时应排除 */
    private Boolean degraded;

    private String createdAt;
}
