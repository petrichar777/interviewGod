package com.interviewmaster.backend.model.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 操作记录：before/after 为脱敏 JSON，不含密钥与请求正文 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiAuditItemResponse {

    private Long id;

    private Long actorId;

    private String action;

    private String purpose;

    private String target;

    private String before;

    private String after;

    private String result;

    private String createdAt;
}
