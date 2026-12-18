package com.interviewmaster.backend.model;

/**
 * 轮次策略（T-02，PRD 12 章）。
 *
 * <p>唯一判定源是 {@code retrain_from_session_id IS NOT NULL}：
 * {@code turnStrategy / turnLimit / earlyStop / countInStats} 全部由它派生，
 * 不提供任何独立入参。这样在类型层面就无法构造出
 * 「isRetrain=true 但 earlyStop=true」这类非法组合。</p>
 */
public final class InterviewTurnPolicy {

    public static final String STRATEGY_ADAPTIVE = "ADAPTIVE";
    public static final String STRATEGY_FIXED_3 = "FIXED_3";
    /** 考纲驱动（T-12）：轮次由覆盖清单派生 */
    public static final String STRATEGY_COVERAGE_DRIVEN = "COVERAGE_DRIVEN";
    /** 固定轮次（T-14 降级）：预检未完成或功能位关闭时按固定轮次进行 */
    public static final String STRATEGY_FIXED = "FIXED";

    /** 专项续练固定 3 轮 */
    public static final int FIXED_RETRAIN_TURNS = 3;

    private final boolean retrain;
    private final String turnStrategy;
    private final int turnLimit;
    private final boolean earlyStop;
    private final boolean countInStats;
    private final InterviewTurnPlan turnPlan;

    private InterviewTurnPolicy(boolean retrain, int adaptiveTurnLimit, InterviewTurnPlan turnPlan) {
        this.retrain = retrain;
        this.turnPlan = turnPlan;
        if (retrain) {
            this.turnStrategy = STRATEGY_FIXED_3;
            this.turnLimit = FIXED_RETRAIN_TURNS;
            this.earlyStop = false;
            this.countInStats = false;
        } else {
            // T-14：清单可用才考纲驱动；否则固定轮次（预检未完成 / 功能位关闭）
            this.turnStrategy = (turnPlan != null && turnPlan.isCoverageDriven())
                    ? STRATEGY_COVERAGE_DRIVEN : STRATEGY_FIXED;
            this.turnLimit = turnPlan == null ? Math.max(1, adaptiveTurnLimit) : turnPlan.getTotalTurns();
            // 考纲驱动：提前结束由覆盖进度决定，不由模型说了算
            this.earlyStop = this.turnStrategy.equals(STRATEGY_COVERAGE_DRIVEN);
            this.countInStats = true;
        }
    }

    /**
     * @param retrain            来源会话非空即为专项场次
     * @param adaptiveTurnLimit  非专项场次的兜底轮次上限
     * @param turnPlan           轮次计划（T-12）；为 null 时按兜底上限走
     */
    public static InterviewTurnPolicy of(boolean retrain, int adaptiveTurnLimit, InterviewTurnPlan turnPlan) {
        return new InterviewTurnPolicy(retrain, adaptiveTurnLimit, turnPlan);
    }

    public static InterviewTurnPolicy of(boolean retrain, int adaptiveTurnLimit) {
        return new InterviewTurnPolicy(retrain, adaptiveTurnLimit, null);
    }

    public boolean isTurnLimitReached(int answeredTurnNo) {
        return answeredTurnNo >= turnLimit;
    }

    /**
     * 结束判定（T-12）：只由后端决定，不采信模型返回的 finished。
     *
     * <p>两个出口：计划轮次用尽；或计划能力项全部覆盖且已答满最少轮次。</p>
     *
     * @param answeredTurnNo  已经完成的轮次数
     * @param coveredCount   已覆盖的能力项数量
     * @param plannedAbilities 计划覆盖的能力项数量
     */
    public boolean shouldFinish(int answeredTurnNo, int coveredCount, int plannedAbilities) {
        if (answeredTurnNo >= turnLimit) {
            return true;
        }
        if (earlyStop && plannedAbilities > 0 && coveredCount >= plannedAbilities
                && answeredTurnNo >= InterviewTurnPlan.MIN_TURNS) {
            return true;
        }
        return false;
    }

    public InterviewTurnPlan getTurnPlan() {
        return turnPlan;
    }

    public boolean isRetrain() {
        return retrain;
    }

    public String getTurnStrategy() {
        return turnStrategy;
    }

    public int getTurnLimit() {
        return turnLimit;
    }

    public boolean isEarlyStop() {
        return earlyStop;
    }

    public boolean isCountInStats() {
        return countInStats;
    }
}
