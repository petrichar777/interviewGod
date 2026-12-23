package com.interviewmaster.backend.model.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 预设厂商：只描述品牌与目录策略，不含任何模型 ID */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiProviderPresetResponse {

    private String code;

    private String name;

    private String channelType;

    private String billingType;

    private String baseUrlTemplate;

    /** ACCOUNT_API / OFFICIAL_CATALOG / MANUAL */
    private String discoveryMode;

    private String docsUrl;

    private String usagePolicy;

    private String policyNote;
}
