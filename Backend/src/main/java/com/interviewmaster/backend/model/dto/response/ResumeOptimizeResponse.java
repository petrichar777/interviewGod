package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

@Data
public class ResumeOptimizeResponse {

    private Integer overallScore;

    private String summary;

    private List<ResumeDimension> dimensions;

    private String jdMatch;

    /** JD 匹配的结构化要求清单（RS-06）；未提供 JD 时为空数组 */
    private List<JdRequirement> jdRequirements;

    private List<SectionAdvice> sectionAdvice;

    private List<String> interviewInsights;

    @Data
    public static class ResumeDimension {

        private String name;

        private Integer score;

        private Integer maxScore;

        private String comment;
    }

    @Data
    public static class SectionAdvice {

        private String sectionName;

        private String originalSummary;

        private String suggestion;

        /** 该模块在简历中的原文（逐段采纳时作为「不采纳」的回退内容） */
        private String originalText;

        /** 改写稿：可直接替换原文的完整段落文本（RS-04） */
        private String rewrittenText;

        /**
         * 原文缺少量化结果（RS-07）：为 true 时前端提示「待补充」，
         * 而不是让模型编造一个百分比。
         */
        private Boolean needsSupplement;

        /** 待补充的具体指标建议 */
        private String supplementHint;
    }

    /**
     * JD 结构化要求（RS-06）：一条要求对应一条简历证据与一个匹配状态。
     */
    @Data
    public static class JdRequirement {

        /** JD 中的原始要求 */
        private String requirement;

        /** 简历中支撑该要求的原文片段，无支撑时为空 */
        private String evidence;

        /** 匹配状态：已具备 / 表达不足 / 缺失 */
        private String status;

        /** 下一步具体动作 */
        private String action;
    }
}
