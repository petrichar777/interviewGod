package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 渠道改名/启停：不接受 URL 与 Key 修改，连接配置不可变 */
@Data
public class AiChannelPatchRequest {

    @Size(max = 100, message = "渠道名称过长")
    private String name;

    private Boolean enabled;

    @NotNull(message = "revision 不能为空")
    private Integer revision;
}
