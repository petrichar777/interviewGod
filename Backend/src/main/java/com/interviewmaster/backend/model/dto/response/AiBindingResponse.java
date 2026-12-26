package com.interviewmaster.backend.model.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 用途绑定视图：source=LEGACY 表示继续使用环境配置 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiBindingResponse {

    private String purpose;

    private String purposeLabel;

    /** 后台配置的绑定来源（LEGACY/MANAGED），不代表当前一定生效 */
    private String source;

    /** 运行时实际生效来源：总开关关闭时恒为 LEGACY */
    private String effectiveSource;

    /** 后台配置总开关是否开启（ai.config.enabled） */
    private boolean configEnabled;

    private Long modelRecordId;

    private Long channelId;

    private String channelName;

    private String modelId;

    private Integer revision;

    private String updatedAt;
}
