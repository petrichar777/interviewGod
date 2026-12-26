package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 轮换渠道：生成一条新的渠道版本，旧版本与现有绑定保持不变。
 *
 * <p>Key 必填，防止把旧 Key 转发到新域名；新版本测试通过后才切换绑定。</p>
 */
@Data
public class AiChannelRotateRequest {

    @Size(max = 100, message = "渠道名称过长")
    private String name;

    @NotBlank(message = "Base URL 不能为空")
    @Size(max = 255, message = "Base URL 过长")
    private String baseUrl;

    @NotBlank(message = "新 API Key 不能为空")
    @Size(max = 512, message = "API Key 过长")
    private String apiKey;

    /** 自定义渠道更换域名时需重新提供用途/隐私条款依据，否则授权保持 UNKNOWN */
    @Size(max = 500, message = "用途依据过长")
    private String policyEvidence;

    @NotNull(message = "revision 不能为空")
    private Integer revision;
}
