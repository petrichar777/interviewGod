package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 新增渠道：先保存候选，测试后再绑定；Key 只写入，永不回显 */
@Data
public class AiChannelCreateRequest {

    @NotBlank(message = "厂商编码不能为空")
    @Size(max = 64, message = "厂商编码过长")
    private String providerCode;

    @NotBlank(message = "渠道名称不能为空")
    @Size(max = 100, message = "渠道名称过长")
    private String name;

    @NotBlank(message = "Base URL 不能为空")
    @Size(max = 255, message = "Base URL 过长")
    private String baseUrl;

    @NotBlank(message = "API Key 不能为空")
    @Size(max = 512, message = "API Key 过长")
    private String apiKey;

    /** 为空时按预设厂商推导；自定义渠道默认 CUSTOM */
    @Size(max = 20, message = "渠道类型过长")
    private String channelType;

    @Size(max = 20, message = "计费类型过长")
    private String billingType;

    /** 用途/条款依据（官方链接或说明），不含凭据 */
    @Size(max = 500, message = "用途依据过长")
    private String policyEvidence;
}
