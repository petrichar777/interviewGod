package com.interviewmaster.backend.model.dto.response;

import lombok.Data;

/**
 * 本周作答统计（13-A）：统一 Asia/Shanghai 周一零点至下周一零点。
 *
 * <p>完成题数按去重题目计，重做同题不虚增；正确率分母为有效作答次数。
 * 无作答时各数值为 0，前端据此显示暂无，不显示 0%。</p>
 */
@Data
public class DashboardWeekStatsResponse {

    /** 本周起始日（含），格式 yyyy-MM-dd。 */
    private String startDate;

    /** 本周结束日（不含），格式 yyyy-MM-dd。 */
    private String endDate;

    /** 有效作答次数。 */
    private Integer practiceCount;

    /** 本周完成题目数（去重）。 */
    private Integer doneQuestionCount;

    private Double correctRate;

    private Integer practiceTimeMinutes;

    /** 本周有作答的天数。 */
    private Integer activeDays;
}
