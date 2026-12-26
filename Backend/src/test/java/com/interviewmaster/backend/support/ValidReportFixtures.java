package com.interviewmaster.backend.support;

import com.interviewmaster.backend.model.dto.response.EvaluateInterviewResponse;
import java.util.List;

/** 符合 AiBusinessResultValidator 的最小报告测试夹具（仅测试使用） */
public final class ValidReportFixtures {

    private ValidReportFixtures() {
    }

    public static EvaluateInterviewResponse report() {
        EvaluateInterviewResponse report = new EvaluateInterviewResponse();
        report.setTotalScore(80);
        report.setSummary("候选人表现基本达标");
        report.setHighlights("思路清晰");
        report.setImprovements("补充边界细节");
        report.setSuggestion("加强针对性练习");
        report.setResumeAdvice("");
        EvaluateInterviewResponse.DimensionScore dim = new EvaluateInterviewResponse.DimensionScore();
        dim.setName("岗位匹配度");
        dim.setScore(16);
        dim.setMaxScore(20);
        dim.setComment("匹配良好");
        EvaluateInterviewResponse.EvidenceItem evidence = new EvaluateInterviewResponse.EvidenceItem();
        evidence.setTurnNo(1);
        evidence.setQuote("候选人原话片段");
        dim.setEvidence(List.of(evidence));
        dim.setEvidenceInsufficient(false);
        report.setDimensions(List.of(dim));
        return report;
    }

    public static String reportJson() {
        return "{\"totalScore\":80,\"summary\":\"候选人表现基本达标\",\"highlights\":\"思路清晰\","
                + "\"improvements\":\"补充边界细节\",\"suggestion\":\"加强针对性练习\",\"resumeAdvice\":\"\","
                + "\"dimensions\":[{\"name\":\"岗位匹配度\",\"score\":16,\"maxScore\":20,"
                + "\"comment\":\"匹配良好\",\"evidence\":[{\"turnNo\":1,\"quote\":\"候选人原话片段\"}],"
                + "\"evidenceInsufficient\":false}]}";
    }

    public static String insufficientReportJson() {
        return "{\"totalScore\":75,\"summary\":\"部分维度证据不足\",\"highlights\":\"基础扎实\","
                + "\"improvements\":\"补充项目细节\",\"suggestion\":\"准备具体案例\",\"resumeAdvice\":\"\","
                + "\"dimensions\":[{\"name\":\"岗位匹配度\",\"score\":null,\"maxScore\":20,"
                + "\"comment\":\"证据不足\",\"evidence\":[],\"evidenceInsufficient\":true}]}";
    }
}
