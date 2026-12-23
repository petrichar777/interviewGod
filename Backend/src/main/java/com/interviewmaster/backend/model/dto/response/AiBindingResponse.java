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

    private String source;

    private Long modelRecordId;

    private Long channelId;

    private String channelName;

    private String modelId;

    private Integer revision;

    private String updatedAt;
}
