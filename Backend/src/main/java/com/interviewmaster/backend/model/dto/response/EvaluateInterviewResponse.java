package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

@Data
public class EvaluateInterviewResponse {

    private Integer totalScore;

    private String summary;

    private List<DimensionScore> dimensions;

    private String highlights;

    private String improvements;

    private String suggestion;

    private String resumeAdvice;

    /** 岗位能力覆盖结果（IM-08）：每项是否被这场面试覆盖到、表现如何 */
    private List<CoveragePlanItem> coveragePlan;

    /**
     * 候选人的反问与评价（T-13）。
     * 反问质量单独展示，<b>不计入维度评分与总分</b>。
     */
    private ReverseQuestion reverseQuestion;

    /**
     * 本场是否降级（T-14）：资料预检未完成或功能位未放开时为 true。
     * 报告页据此说明「本次按固定轮次进行，评分不参考岗位能力覆盖清单」。
     */
    private Boolean sessionDegraded;

    /** 降级说明，可为空 */
    private String sessionDegradedNotice;

    /** 本场是否专项续练（T-16） */
    private Boolean retrainSession;

    /** 专项已完成轮数 */
    private Integer retrainCompletedTurns;

    /** 专项计划总轮数（固定 3） */
    private Integer retrainTotalTurns;

    /** 专项未完成提示（如「未完成专项（2/3 轮）」） */
    private String retrainNotice;

    @Data
    public static class ReverseQuestion {

        /** 候选人提交的反问原文 */
        private String question;

        /** good / fair / weak */
        private String quality;

        /** 一句评价 */
        private String comment;
    }

    /** 覆盖率（已覆盖项 / 清单总项 × 100），清单为空时为 null */
    private Integer coverageRate;

    @Data
    public static class DimensionScore {

        private String name;

        /** 证据不足时为 null（不给印象分） */
        private Integer score;

        private Integer maxScore;

        private String comment;

        /** 证据锚点（IM-09）：该维度分数依据的轮次与回答原文片段 */
        private List<EvidenceItem> evidence;

        /** 对话中找不到支撑证据时为 true，此时 score 为 null */
        private Boolean evidenceInsufficient;
    }

    /**
     * 证据锚点：定位到具体轮次与回答原文，供前端点击跳转。
     */
    @Data
    public static class EvidenceItem {

        /** 第几轮（与消息 turnNo 一致） */
        private Integer turnNo;

        /** 候选人回答中的逐字片段 */
        private String quote;
    }
}
