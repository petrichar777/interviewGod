package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 模型启停：使用中的模型禁止停用 */
@Data
public class AiModelPatchRequest {

    @NotNull(message = "enabled 不能为空")
    private Boolean enabled;
}
