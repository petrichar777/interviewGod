package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 激活用途绑定：必须携带匹配当前候选与用途、且未过期的成功探测 */
@Data
public class AiBindingRequest {

    @NotNull(message = "modelRecordId 不能为空")
    private Long modelRecordId;

    @NotNull(message = "probeId 不能为空")
    private Long probeId;

    @NotNull(message = "revision 不能为空")
    private Integer revision;
}
