package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 手工添加模型 ID（不覆盖自动目录，未验证） */
@Data
public class AiManualModelRequest {

    @NotBlank(message = "模型 ID 不能为空")
    @Size(max = 200, message = "模型 ID 过长")
    private String modelId;

    @Size(max = 200, message = "显示名过长")
    private String displayName;

    /** 可选：带官方依据的输出上限，供简历等有输出预算要求的用途使用 */
    @Min(value = 1, message = "maxOutputTokens 必须为正整数")
    @Max(value = 100000000, message = "maxOutputTokens 超出合理范围")
    private Integer maxOutputTokens;

    @Min(value = 1, message = "contextTokens 必须为正整数")
    @Max(value = 100000000, message = "contextTokens 超出合理范围")
    private Integer contextTokens;

    @Size(max = 500, message = "依据说明过长")
    private String metadataEvidence;
}
