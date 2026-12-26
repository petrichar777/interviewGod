package com.interviewmaster.backend.model.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 模型目录条目：目录能力与探测证据严格区分 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiModelResponse {

    private Long id;

    private Long channelId;

    private String modelId;

    private String displayName;

    private String source;

    private String catalogStatus;

    private Integer contextTokens;

    private Integer maxOutputTokens;

    private Boolean streaming;

    private Boolean jsonMode;

    /** 输出/上下文预算依据；null 表示尚无依据，简历用途不可激活 */
    private String metadataEvidence;

    private boolean enabled;

    private String lastSeenAt;
}
