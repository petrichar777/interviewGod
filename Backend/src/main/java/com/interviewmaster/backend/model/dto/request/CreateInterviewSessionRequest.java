package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class CreateInterviewSessionRequest {

    @Size(max = 128, message = "长度不能超过128")
    private String jobTitle;

    @Size(max = 10000, message = "长度不能超过10000")
    private String jdText;

    @Size(max = 64, message = "长度不能超过64")
    private String resumeFileId;

    @Size(max = 20000, message = "长度不能超过20000")
    private String extractedResumeText;

    @Size(max = 20000, message = "长度不能超过20000")
    private String resumeText;

    @jakarta.validation.constraints.NotBlank(message = "不能为空")
    @Size(max = 32, message = "长度不能超过32")
    private String mode;

    @jakarta.validation.constraints.NotBlank(message = "不能为空")
    @Size(max = 32, message = "长度不能超过32")
    private String style;

    @Size(max = 256, message = "长度不能超过256")
    private String algorithmDirection;

    /**
     * 训练双模（FR-03）：FULL_SIM 全真（默认）/ TRAINING 训练。
     * 开关未对当前用户放开时服务端强制回落 FULL_SIM。
     */
    @Size(max = 16, message = "长度不能超过16")
    private String simulationMode;

    /** 目标职级（FR-01）：JUNIOR/MID/SENIOR/EXPERT，默认 MID */
    @Size(max = 16, message = "长度不能超过16")
    private String targetLevel;

    /** 面试轮次（FR-01）：FIRST/SECOND/THIRD/FINAL/HR，默认 FIRST */
    @Size(max = 16, message = "长度不能超过16")
    private String interviewRound;

    /** 目标公司（FR-01），可空；仅用于调整提问视角，不作为真题来源 */
    @Size(max = 64, message = "长度不能超过64")
    private String targetCompany;
}
