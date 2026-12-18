package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

@Data
public class CreateInterviewSessionResponse {

    private Long sessionId;

    private String sessionCode;

    private String title;

    private String mode;

    private String status;

    private Boolean quotaExhausted;

    private String welcomeText;

    private AlgoFlow algoFlow;

    /** 阶段进度与时长预期（IM-07），综合与算法模式均返回 */
    private SessionStageFlow stageFlow;

    private FirstMessage firstMessage;

    /** 当前阶段（T-02）：新会话为 OPENING */
    private String interviewPhase;

    /** 训练双模（T-06）：FULL_SIM / TRAINING */
    private String simulationMode;

    /** 本场生效的功能位（T-03） */
    private InterviewFeatureFlags featureFlags;

    /** 面试场景（T-05） */
    private String targetLevel;

    private String interviewRound;

    private String targetCompany;

    /** 训练动作剩余次数（T-10），全真模式为 0 */
    private Integer hintRemaining;

    private Integer rephraseRemaining;

    /** 资料预检载荷（T-11）：brief + 覆盖清单 + 澄清问题 */
    private InterviewPrecheck precheck;

    /** 专项绑定的能力项（T-16）：普通会话为 null */
    private String retrainAbility;

    /** 专项来源会话 ID（T-16）：普通会话为 null */
    private Long retrainSourceSessionId;

    @Data
    public static class AlgoFlow {

        private Boolean enabled;

        private List<String> steps;

        private Integer currentStep;
    }

    @Data
    public static class FirstMessage {

        private Long messageId;

        private String role;

        private String kind;

        private Integer turnNo;

        private String content;

        private String createdAt;
    }
}
