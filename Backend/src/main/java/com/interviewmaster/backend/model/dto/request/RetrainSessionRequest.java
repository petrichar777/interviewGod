package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 创建专项续练会话（T-16 / FR-12 / D-4）。
 *
 * <p>专项会话继承来源会话的模式与资料，固定 3 轮三角度，不早停。</p>
 */
@Data
public class RetrainSessionRequest {

    /** 来源会话 ID：用于继承资料与绑定弱项能力 */
    @NotNull(message = "不能为空")
    private Long sourceSessionId;

    /** 指定要练的能力项；留空则自动取来源会话里最弱的一项 */
    @Size(max = 60, message = "长度不能超过60")
    private String ability;
}
