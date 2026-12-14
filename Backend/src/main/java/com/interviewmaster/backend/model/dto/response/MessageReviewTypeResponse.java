package com.interviewmaster.backend.model.dto.response;

import lombok.Data;

/**
 * 单条面试消息的逐轮评价标签。
 * reviewType 为 null 表示「本轮未评定」，前端不得回退为「回答一般」。
 */
@Data
public class MessageReviewTypeResponse {

    private Long messageId;

    /** POSITIVE / NEUTRAL / IMPROVE，未评定时为 null */
    private String reviewType;

    /** true 表示分类仍在异步进行中，前端可继续短暂轮询 */
    private boolean pending;
}
