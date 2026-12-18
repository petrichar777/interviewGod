package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 保存个人周目标（13-C）：按用户唯一，重复保存即覆盖。
 *
 * <p>上限 1000 题，避免误输入导致进度恒为 0；前端另按周展示进度百分比。</p>
 */
@Data
public class LearningGoalRequest {

    @NotNull(message = "周目标题量不能为空")
    @Min(value = 1, message = "周目标题量不能小于 1")
    @Max(value = 1000, message = "周目标题量不能超过 1000")
    private Integer weeklyQuestionGoal;
}
