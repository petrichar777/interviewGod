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

    /** 每日剩余面试次数（含赠送）；读取失败时为 null，不能当作真实 0 或满额 */
    private Integer remainingDailyInterviews;

    /** false 表示每日额度读取异常，前端需提示重试且后端不缓存该结果 */
    private Boolean interviewQuotaAvailable = true;

    private Integer maxDailyInterviews;

    /** 本周作答（13-A）：与累计值同源，时间范围为 Asia/Shanghai 本周。 */
    private DashboardWeekStatsResponse week;
}
