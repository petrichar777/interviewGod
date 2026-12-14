package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 训练模式动作（T-10 / FR-07）。
 *
 * <p>只有训练模式可用，且每场「提示」「换个角度问」各限 2 次；
 * 模式校验与次数校验都在服务端做，不依赖前端隐藏按钮（NFR-08）。</p>
 */
@Data
public class InterviewActionRequest {

    /** HINT（给点提示）/ REPHRASE（换个角度问） */
    @NotBlank(message = "不能为空")
    @Size(max = 16, message = "长度不能超过16")
    private String type;
}
