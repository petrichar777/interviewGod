package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 恢复历史配置：auditId 非空表示回到该用途某次历史配置（需重新测试），
 * auditId 为空表示明确恢复 legacy（继续使用环境配置）。
 */
@Data
public class AiBindingRestoreRequest {

    private Long auditId;

    private Long probeId;

    @NotNull(message = "revision 不能为空")
    private Integer revision;
}
