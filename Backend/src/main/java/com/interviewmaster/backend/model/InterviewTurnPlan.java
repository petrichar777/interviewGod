package com.interviewmaster.backend.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 轮次计划（T-12 / FR-06）：每轮考什么、按什么角度考。
 *
 * <p>综合场次由岗位能力覆盖清单派生——覆盖完成后最少3轮收尾，部分覆盖允许换角度追问，最多8轮，
 * 轮数夹在 3~8 之间；专项场次固定 3 轮三角度：原理 → 落地 → 取舍。</p>
 */
public final class InterviewTurnPlan {

    /** 原理：为什么这样做、背后的机制 */
    public static final String ANGLE_PRINCIPLE = "PRINCIPLE";
    /** 落地：具体怎么做、遇到什么坑、怎么解决的 */
    public static final String ANGLE_EXECUTION = "EXECUTION";
    /** 取舍：当时的方案对比与代价，为什么选它 */
    public static final String ANGLE_TRADEOFF = "TRADEOFF";

    public static final int MIN_TURNS = 3;
    public static final int MAX_TURNS = 8;

    private final int totalTurns;
    private final List<TurnGoal> goals;
    /** true = 考纲驱动（轮次由覆盖清单派生）；false = 固定轮次（降级或专项） */
    private final boolean coverageDriven;

    private InterviewTurnPlan(int totalTurns, List<TurnGoal> goals, boolean coverageDriven) {
        this.totalTurns = totalTurns;
        this.goals = goals;
        this.coverageDriven = coverageDriven;
    }

    /**
     * 综合场次：能力项驱动轮次，最后一轮留作自由追问。
     *
     * @param abilities 覆盖清单里的能力项，可为空（此时按最少轮数推进）
     */
    public static InterviewTurnPlan fromAbilities(List<String> abilities) {
        List<String> items = abilities == null ? new ArrayList<>() : abilities;
        // 8 is a hard ceiling, not a demand to ask 8 questions. Coverage may finish from turn 3.
        int turns = items.isEmpty() ? MIN_TURNS : MAX_TURNS;
        List<TurnGoal> goals = new ArrayList<>();
        for (int i = 0; i < turns; i++) {
            String ability = i < items.size() ? items.get(i) : null;
            goals.add(new TurnGoal(i + 1, ability, angleFor(i)));
        }
        return new InterviewTurnPlan(turns, goals, true);
    }

    /**
     * 固定轮次（T-14 降级）：资料预检未完成或功能位关闭时使用。
     *
     * <p>不绑定能力项，轮次固定，结束判定只看轮次上限。</p>
     */
    public static InterviewTurnPlan fixed(int turns) {
        int total = Math.max(MIN_TURNS, Math.min(MAX_TURNS, turns));
        List<TurnGoal> goals = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            goals.add(new TurnGoal(i + 1, null, angleFor(i)));
        }
        return new InterviewTurnPlan(total, goals, false);
    }

    /**
     * 专项场次：固定 3 轮三角度，考察同一个专项主题。
     *
     * @param topic 专项主题（通常取专项会话标题）
     */
    public static InterviewTurnPlan forRetrain(String topic) {
        String subject = topic == null || topic.isBlank() ? "本次专项" : topic;
        List<TurnGoal> goals = List.of(
                new TurnGoal(1, subject, ANGLE_PRINCIPLE),
                new TurnGoal(2, subject, ANGLE_EXECUTION),
                new TurnGoal(3, subject, ANGLE_TRADEOFF));
        return new InterviewTurnPlan(3, goals, false);
    }

    /** 角度按 原理 → 落地 → 取舍 循环，保证相邻两轮不重复考同一个角度 */
        private static String angleFor(int index) {
        return switch (index % 3) {
            case 1 -> ANGLE_EXECUTION;
            case 2 -> ANGLE_TRADEOFF;
            default -> ANGLE_PRINCIPLE;
        };
    }

    public static String angleLabel(String angle) {
        if (angle == null) {
            return "综合追问";
        }
        return switch (angle) {
            case ANGLE_EXECUTION -> "落地（怎么做、踩过什么坑）";
            case ANGLE_TRADEOFF -> "取舍（当时的方案对比与代价）";
            default -> "原理（为什么这样做、背后的机制）";
        };
    }

    /** 取某一轮的目标；越界返回 null */
    public TurnGoal goalOf(Integer turnNo) {
        if (turnNo == null || turnNo < 1 || turnNo > goals.size()) {
            return null;
        }
        return goals.get(turnNo - 1);
    }

    public int getTotalTurns() {
        return totalTurns;
    }

    /** 训练换问后保留实际绑定；不能用数组下标冒充实际考察能力。 */
    public InterviewTurnPlan withAbility(int turnNo, String ability) {
        if (turnNo < 1 || turnNo > goals.size() || ability == null) return this;
        List<TurnGoal> updated = new ArrayList<>(goals);
        updated.set(turnNo - 1, new TurnGoal(turnNo, ability, angleFor(turnNo - 1)));
        return new InterviewTurnPlan(totalTurns, updated, coverageDriven);
    }

    /** 是否考纲驱动 */
    public boolean isCoverageDriven() {
        return coverageDriven;
    }

    public List<TurnGoal> getGoals() {
        return goals;
    }

    /** 有明确能力绑定的轮次数（最后一轮自由追问不计入） */
    public int getPlannedAbilityCount() {
        java.util.Set<String> abilities = new java.util.HashSet<>();
        for (TurnGoal goal : goals) {
            if (goal.getAbility() != null) {
                abilities.add(goal.getAbility());
            }
        }
        return abilities.size();
    }

    /**
     * 一轮的目标。
     */
    public static final class TurnGoal {

        private final int turnNo;
        private final String ability;
        private final String angle;

        TurnGoal(int turnNo, String ability, String angle) {
            this.turnNo = turnNo;
            this.ability = ability;
            this.angle = angle;
        }

        public int getTurnNo() {
            return turnNo;
        }

        public String getAbility() {
            return ability;
        }

        public String getAngle() {
            return angle;
        }

        public String getAngleLabel() {
            return angleLabel(angle);
        }
    }
}
