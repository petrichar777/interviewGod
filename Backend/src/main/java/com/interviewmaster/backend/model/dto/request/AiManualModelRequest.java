package com.interviewmaster.backend.model.dto.request;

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
}
