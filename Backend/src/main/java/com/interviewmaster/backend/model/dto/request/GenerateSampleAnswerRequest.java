package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 按需生成某个维度的参考答法（T-15）。
 *
 * <p>维度名必须来自本场评估结果的维度列表，服务端会校验，
 * 防止被当成任意文本生成接口滥用（成本风险 RK-05）。</p>
 */
@Data
public class GenerateSampleAnswerRequest {

    /** 维度名，必须与评估结果里的维度名一致 */
    @NotBlank(message = "不能为空")
    @Size(max = 40, message = "长度不能超过40")
    private String dimension;

    /** 客户端幂等键（同一次点击重试时复用） */
    @Size(max = 64, message = "长度不能超过64")
    private String requestId;
}
