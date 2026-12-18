package com.interviewmaster.backend.model.dto.response;

import lombok.Data;

/**
 * 个人周目标与本周达成情况（13-C）。
 *
 * <p>未保存过目标时返回默认目标，{@code updatedAt} 为空，前端据此提示「可自定义」。</p>
 */
@Data
public class LearningGoalResponse {

    private Integer weeklyQuestionGoal;

    /** 本周已完成的去重题目数。 */
    private Integer doneQuestionCount;

    /** 目标完成度，0–100，超出目标按 100 返回。 */
    private Integer progressPercent;

    private Boolean achieved;

    private String updatedAt;
}
