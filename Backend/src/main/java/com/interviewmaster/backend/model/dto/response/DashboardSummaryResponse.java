package com.interviewmaster.backend.model.dto.response;

import lombok.Data;

@Data
public class DashboardSummaryResponse {

    private Integer doneQuestionCount;

    /** 累计有效作答次数（13-A）：为 0 时前端显示「暂无」，不显示 0%。 */
    private Integer totalPracticeCount;

    private Double correctRate;

    private Integer interviewCount;

    private Integer totalPracticeTimeMinutes;

    private Integer continuousCheckinDays;

    private Integer remainingDailyInterviews;

    private Integer maxDailyInterviews;

    /** 本周作答（13-A）：与累计值同源，时间范围为 Asia/Shanghai 本周。 */
    private DashboardWeekStatsResponse week;
}
