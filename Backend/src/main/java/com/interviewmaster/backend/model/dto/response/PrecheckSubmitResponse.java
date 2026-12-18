package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

/**
 * 预检提交结果（T-11）：开场消息 + 落库的 brief 与覆盖清单。
 */
@Data
public class PrecheckSubmitResponse {

    private Long sessionId;

    /** 预检完成后生成的开场消息（含第一问） */
    private CreateInterviewSessionResponse.FirstMessage firstMessage;

    /** 落库的 brief */
    private InterviewBrief brief;

    /** 落库的岗位能力覆盖清单 */
    private List<CoveragePlanItem> coveragePlan;

    /** true 表示本次为跳过预检 */
    private Boolean skipped;

    /** 会话阶段，预检完成后为 OPENING */
    private String interviewPhase;
}
