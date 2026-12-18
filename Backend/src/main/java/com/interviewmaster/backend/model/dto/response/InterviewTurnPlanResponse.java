package com.interviewmaster.backend.model.dto.response;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * 轮次计划视图（T-12 / FR-06）：本场考几轮、每轮考什么、已覆盖多少。
 */
@Data
public class InterviewTurnPlanResponse {

    /** COVERAGE_DRIVEN 考纲驱动 / FIXED_3 专项固定三轮 */
    private String strategy;

    /** 计划总轮次 */
    private int totalTurns;

    /** 计划覆盖的能力项数量 */
    private int plannedAbilities;

    /** 已覆盖的能力项数量 */
    private int coveredAbilities;

    /** 当前轮次 */
    private Integer currentTurn;

    /** 每轮目标 */
    private List<Goal> goals = new ArrayList<>();

    @Data
    public static class Goal {

        private Integer turnNo;

        /** 本轮绑定的能力项；自由追问轮为 null */
        private String ability;

        /** PRINCIPLE / EXECUTION / TRADEOFF */
        private String angle;

        /** 角度的中文说明 */
        private String angleLabel;

        /** 该能力项是否已覆盖 */
        private Boolean covered;
    }
}
