package com.interviewmaster.backend.model.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 渠道脱敏视图：只返回 hasKey/keyHint，永不返回明文或密文 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiChannelResponse {

    private Long id;

    private String providerCode;

    private String name;

    private String channelType;

    private String baseUrl;

    private String protocol;

    private String billingType;

    private String usagePolicy;

    private String policyEvidence;

    private boolean hasKey;

    private String keyHint;

    private boolean enabled;

    private Integer revision;

    private String lastSuccessAt;

    private String lastAttemptAt;

    private String createdAt;

    private String updatedAt;
}
