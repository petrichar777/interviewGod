package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 模型启停或维护带官方依据的元数据。
 *
 * <p>streaming/jsonMode 只能来自目录元数据或探测证据，不允许手工填 true 绕过；
 * 修改输出/上下文预算时必须同时提供官方依据（metadataEvidence）。</p>
 */
@Data
public class AiModelPatchRequest {

    private Boolean enabled;

    @Min(value = 1, message = "contextTokens 必须为正整数")
    @Max(value = 100000000, message = "contextTokens 超出合理范围")
    private Integer contextTokens;

    /** 输出上限；简历用途要求 >= 32768，未知或不足不可激活 */
    @Min(value = 1, message = "maxOutputTokens 必须为正整数")
    @Max(value = 100000000, message = "maxOutputTokens 超出合理范围")
    private Integer maxOutputTokens;

    /** 官方依据（官方文档链接或说明），修改预算时必填 */
    @Size(max = 500, message = "依据说明过长")
    private String metadataEvidence;
}
