package com.interviewmaster.backend.model.dto.response;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * 反问环节（T-13 / FR-07）。
 *
 * <p>主体问答结束后进入反问：给出 2-3 个可直接用的反问建议，
 * 候选人也可以自己写或直接跳过。反问质量会单独出现在报告里，不计入总分维度。</p>
 */
@Data
public class InterviewReverseQaResponse {

    /** PENDING 生成中 / READY 已就绪 */
    private String status;

    /** 反问建议卡片 */
    private List<String> suggestions = new ArrayList<>();

    /** 候选人实际提交的反问 */
    private String submittedQuestion;

    /** 是否跳过反问 */
    private Boolean skipped;

    private String answer;
    /** NONE / PENDING / READY / ERROR / SKIPPED，独立于总分。 */
    private String feedbackStatus;
    private String quality;
    private String comment;

    /** 当前阶段，反问进行中为 REVERSE_QA */
    private String interviewPhase;
}
