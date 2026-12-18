package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

/**
 * 结构化资料 brief（T-11 / FR-04）。
 *
 * <p>由一次 AI 调用同时产出，与岗位能力覆盖清单并列返回；落库到
 * {@code im_interview_session.brief_json}，供开场与后续追问使用。</p>
 */
@Data
public class InterviewBrief {

    /** 候选人画像摘要（1-2 句） */
    private String summary;

    /** JD 提炼出的核心要求 */
    private List<String> requirements;

    /** 简历里的可验证亮点 */
    private List<String> highlights;

    /** 信息缺口：预检问题的来源 */
    private List<String> gaps;

    /** 用户在资料预检中确认的事实，随 brief_json 持久化。 */
    private List<com.interviewmaster.backend.model.dto.request.InterviewPrecheckRequest.Answer> answers;

    public static InterviewBrief empty() {
        InterviewBrief brief = new InterviewBrief();
        brief.setSummary("");
        brief.setRequirements(List.of());
        brief.setHighlights(List.of());
        brief.setGaps(List.of());
        return brief;
    }
}
