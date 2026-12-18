package com.interviewmaster.backend.model.dto.response;

import lombok.Data;

/**
 * 该场会话生效的功能位（T-03）。由服务端在创建时按灰度分桶算好并落库，
 * 前端只读取、不参与计算，避免前后端对同一用户判断不一致。
 */
@Data
public class InterviewFeatureFlags {
    private int minTurns = com.interviewmaster.backend.model.InterviewTurnPlan.MIN_TURNS;
    private int maxTurns = com.interviewmaster.backend.model.InterviewTurnPlan.MAX_TURNS;
    private int fallbackTurns = 6;

    /** 覆盖清单驱动出题 */
    private Boolean coverageDriven;

    /** 训练模式（提示/换角度问） */
    private Boolean trainingMode;

    /** 处方式报告与异步参考答法 */
    private Boolean prescriptionReport;

    public static InterviewFeatureFlags allDisabled() {
        InterviewFeatureFlags flags = new InterviewFeatureFlags();
        flags.setCoverageDriven(false);
        flags.setTrainingMode(false);
        flags.setPrescriptionReport(false);
        return flags;
    }
}
