package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 按用途探测模型：固定短样例，不携带任何用户简历/面试内容 */
@Data
public class AiProbeRequest {

    @NotBlank(message = "用途不能为空")
    private String purpose;
}
