package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

/**
 * 核心链路指标汇总（COM-01 + T-19）。
 *
 * <p>前四项是既有核心指标；后半段是体验升级新增的漏斗、轮次与成本指标。
 * 口径统一「分母为 0 返回 null」，前端显示「—」而不是假装 0%。</p>
 */
@Data
public class AnalyticsSummaryResponse {
    private Long interviewAnswered;
    private Long interviewFinishedAnswered;
    private List<java.util.Map<String, Object>> simulationModeStats;

    /** 统计窗口天数 */
    private Integer rangeDays;

    private Integer interviewCreated;

    private Integer interviewFinished;

    /** 面试完成率（%），无创建记录时为 null */
    private Integer interviewCompletionRate;

    private Integer evalAttempts;

    private Integer evalSuccess;

    /** 报告成功率（%） */
    private Integer reportSuccessRate;

    private Integer resumeSubmitted;

    private Integer resumeCompleted;

    /** 简历分析成功率（%） */
    private Integer resumeSuccessRate;

    /** 展示过的建议段落总数 */
    private Integer adviceShownSections;

    /** 被采纳的建议段落总数 */
    private Integer adviceAdoptedSections;

    /** 建议采纳率（%） */
    private Integer adviceAdoptionRate;

    // ── T-19：体验升级新增指标 ──

    /** 打开过报告的场次（弹窗与报告页都算，按会话去重） */
    private Integer reportOpenedSessions;

    /** 报告打开率（%）= 打开过报告的场次 / 已完成场次 */
    private Integer reportOpenRate;

    /** 点过续练或题库的场次（两个入口合并去重） */
    private Integer retrainClickedSessions;

    /** 弱项续练转化率（%）= 点过续练或题库的场次 / 打开过报告的场次 */
    private Integer retrainConversionRate;

    /** 进过预检页的场次 */
    private Integer precheckShownSessions;

    /** 预检后真正进入问答（phase → OPENING）的场次 */
    private Integer precheckEnteredSessions;

    /** 预检流失率（%）= (进预检 − 进问答) / 进预检 */
    private Integer precheckDropRate;

    /** 降级触发次数（未进入考纲驱动的已完成场次） */
    private Integer degradationCount;

    /** 窗口内完成场次（轮次分布的分母） */
    private Integer turnSampleSize;

    /** 轮次分布：bucket 为 3~8，8 表示 8 轮及以上 */
    private List<TurnBucket> turnDistribution;

    /** 窗口内面试链路的 prompt token 累计 */
    private Long aiPromptTokens;

    /** 窗口内面试链路的 completion token 累计 */
    private Long aiCompletionTokens;

    /** 窗口内面试链路的模型调用次数 */
    private Long aiCalls;

    /** 单场 token 估算 = (prompt + completion) / 创建场次；无数据时为 null */
    private Integer tokenPerSessionEstimate;

    @Data
    public static class TurnBucket {

        /** 轮次档位：3 ~ 8（8 = 8 轮及以上） */
        private Integer bucket;

        private Integer count;
    }
}
