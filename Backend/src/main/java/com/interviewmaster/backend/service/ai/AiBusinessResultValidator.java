package com.interviewmaster.backend.service.ai;

import com.interviewmaster.backend.model.dto.response.EvaluateInterviewResponse;
import com.interviewmaster.backend.model.dto.response.ResumeOptimizeResponse;
import java.util.List;

/**
 * 简历与报告的实际业务 DTO 最小有效结果校验。
 *
 * <p>同时用于：用途探测、DeepSeekService 结果解析、InterviewService 同步/异步落库前校验，
 * 避免「最小探测样例通过，但正式结果缺 maxScore / 改写建议 / 证据锚点也被标记成功并扣费」。</p>
 *
 * <p>规则边界：</p>
 * <ul>
 *   <li>简历：整体分、非空总结、至少一个完整维度（含 maxScore 且分数在 [0,maxScore] 内）、
 *       至少一条可执行改写建议（原文、改写稿、模块说明、调整说明非空）；</li>
 *   <li>报告：总分、总结与关键指导字段、至少一个完整维度（含 maxScore）；
 *       证据不足维度允许 score 为 null，但不得补造分数，正常给分必须有证据锚点；</li>
 *   <li>返回 null 表示通过，否则返回字段级原因（不含简历/对话正文）。</li>
 * </ul>
 */
public final class AiBusinessResultValidator {

    private AiBusinessResultValidator() {
    }

    public static String resumeError(ResumeOptimizeResponse result) {
        if (result == null) {
            return "结果为空";
        }
        if (result.getOverallScore() == null || result.getOverallScore() < 0 || result.getOverallScore() > 100) {
            return "overallScore 必须为 0-100 的整数";
        }
        if (!nonBlank(result.getSummary())) {
            return "summary 必须为非空文本";
        }
        List<ResumeOptimizeResponse.ResumeDimension> dimensions = result.getDimensions();
        if (dimensions == null || dimensions.isEmpty()) {
            return "dimensions 必须为非空数组";
        }
        for (ResumeOptimizeResponse.ResumeDimension dimension : dimensions) {
            if (dimension == null) {
                return "dimensions 元素不能为空";
            }
            if (!nonBlank(dimension.getName())) {
                return "dimensions.name 必须为非空文本";
            }
            if (dimension.getMaxScore() == null || dimension.getMaxScore() <= 0) {
                return "dimensions.maxScore 必须为正整数";
            }
            if (dimension.getScore() == null || dimension.getScore() < 0
                    || dimension.getScore() > dimension.getMaxScore()) {
                return "dimensions.score 必须在 [0, maxScore] 范围内";
            }
            if (!nonBlank(dimension.getComment())) {
                return "dimensions.comment 必须为非空文本";
            }
        }
        List<ResumeOptimizeResponse.SectionAdvice> adviceList = result.getSectionAdvice();
        if (adviceList == null || adviceList.isEmpty()) {
            return "sectionAdvice 必须至少包含一条可执行建议";
        }
        for (ResumeOptimizeResponse.SectionAdvice advice : adviceList) {
            if (advice == null) {
                return "sectionAdvice 元素不能为空";
            }
            if (!nonBlank(advice.getSectionName())) {
                return "sectionAdvice.sectionName 必须为非空文本";
            }
            if (!nonBlank(advice.getOriginalSummary())) {
                return "sectionAdvice.originalSummary 必须为非空文本";
            }
            if (!nonBlank(advice.getOriginalText())) {
                return "sectionAdvice.originalText 必须为非空原文";
            }
            if (!nonBlank(advice.getRewrittenText())) {
                return "sectionAdvice.rewrittenText 必须为非空改写稿";
            }
            if (!nonBlank(advice.getSuggestion())) {
                return "sectionAdvice.suggestion 必须为非空说明";
            }
        }
        return null;
    }

    public static String reportError(EvaluateInterviewResponse report) {
        if (report == null) {
            return "结果为空";
        }
        if (report.getTotalScore() == null || report.getTotalScore() < 0 || report.getTotalScore() > 100) {
            return "totalScore 必须为 0-100 的整数";
        }
        if (!nonBlank(report.getSummary())) {
            return "summary 必须为非空文本";
        }
        if (!nonBlank(report.getHighlights())) {
            return "highlights 必须为非空文本";
        }
        if (!nonBlank(report.getImprovements())) {
            return "improvements 必须为非空文本";
        }
        if (!nonBlank(report.getSuggestion())) {
            return "suggestion 必须为非空文本";
        }
        List<EvaluateInterviewResponse.DimensionScore> dimensions = report.getDimensions();
        if (dimensions == null || dimensions.isEmpty()) {
            return "dimensions 必须为非空数组";
        }
        for (EvaluateInterviewResponse.DimensionScore dimension : dimensions) {
            if (dimension == null) {
                return "dimensions 元素不能为空";
            }
            if (!nonBlank(dimension.getName())) {
                return "dimensions.name 必须为非空文本";
            }
            if (dimension.getMaxScore() == null || dimension.getMaxScore() <= 0) {
                return "dimensions.maxScore 必须为正整数";
            }
            if (!nonBlank(dimension.getComment())) {
                return "dimensions.comment 必须为非空文本";
            }
            List<EvaluateInterviewResponse.EvidenceItem> evidence = dimension.getEvidence();
            boolean emptyEvidence = evidence == null || evidence.isEmpty();
            boolean insufficient = Boolean.TRUE.equals(dimension.getEvidenceInsufficient())
                    || (emptyEvidence && dimension.getScore() == null);
            if (insufficient) {
                // 证据不足允许不打分，但禁止补造分数；如已标记证据不足却给分，判为不一致
                if (dimension.getScore() != null) {
                    return "证据不足的维度 score 必须为 null，不能补造分数";
                }
                continue;
            }
            if (dimension.getScore() == null || dimension.getScore() < 0
                    || dimension.getScore() > dimension.getMaxScore()) {
                return "dimensions.score 必须在 [0, maxScore] 范围内";
            }
            if (emptyEvidence) {
                return "非证据不足维度必须提供 evidence 证据锚点";
            }
            for (EvaluateInterviewResponse.EvidenceItem item : evidence) {
                if (item == null || item.getTurnNo() == null || item.getTurnNo() < 1
                        || !nonBlank(item.getQuote())) {
                    return "evidence 每项必须包含有效 turnNo 与非空 quote";
                }
            }
        }
        return null;
    }

    private static boolean nonBlank(String value) {
        return value != null && !value.isBlank();
    }
}
