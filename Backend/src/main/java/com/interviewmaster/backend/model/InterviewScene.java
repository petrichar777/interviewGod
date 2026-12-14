package com.interviewmaster.backend.model;

import java.util.Locale;

/**
 * 面试场景（FR-01/T-05）：目标职级 + 面试轮次 + 目标公司。
 *
 * <p>只承载「场景描述」，不承载任何「某公司真题」语义——公司与职级仅用于
 * 调整提问的深度与视角（如三面更关注设计与权衡），不得对外表述为真题来源。</p>
 */
public final class InterviewScene {

    public static final String LEVEL_INTERN = "INTERN";
    public static final String LEVEL_JUNIOR = "JUNIOR";
    public static final String LEVEL_MID = "MID";
    public static final String LEVEL_SENIOR = "SENIOR";
    public static final String LEVEL_EXPERT = "EXPERT";

    public static final String ROUND_FIRST = "FIRST";
    public static final String ROUND_SECOND = "SECOND";
    public static final String ROUND_THIRD = "THIRD";
    public static final String ROUND_FINAL = "FINAL";
    public static final String ROUND_HR = "HR";

    private static final String DEFAULT_LEVEL = LEVEL_MID;
    private static final String DEFAULT_ROUND = ROUND_FIRST;
    private static final int MAX_COMPANY_LENGTH = 64;

    private final String level;
    private final String round;
    private final String company;

    private InterviewScene(String level, String round, String company) {
        this.level = level;
        this.round = round;
        this.company = company;
    }

    /**
     * @param rawLevel   职级代码，非法或空时回落「中级」
     * @param rawRound   轮次代码，非法或空时回落「一面」
     * @param rawCompany 公司名，可空
     */
    public static InterviewScene of(String rawLevel, String rawRound, String rawCompany) {
        return new InterviewScene(
                normalizeLevel(rawLevel),
                normalizeRound(rawRound),
                normalizeCompany(rawCompany));
    }

    public static InterviewScene defaults() {
        return of(null, null, null);
    }

    private static String normalizeLevel(String raw) {
        String value = normalizeCode(raw);
        if (value == null) {
            return DEFAULT_LEVEL;
        }
        return switch (value) {
            case LEVEL_INTERN, LEVEL_JUNIOR, LEVEL_MID, LEVEL_SENIOR, LEVEL_EXPERT -> value;
            default -> DEFAULT_LEVEL;
        };
    }

    private static String normalizeRound(String raw) {
        String value = normalizeCode(raw);
        if (value == null) {
            return DEFAULT_ROUND;
        }
        return switch (value) {
            case ROUND_FIRST, ROUND_SECOND, ROUND_THIRD, ROUND_FINAL, ROUND_HR -> value;
            default -> DEFAULT_ROUND;
        };
    }

    private static String normalizeCode(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        return value.isEmpty() ? null : value;
    }

    private static String normalizeCompany(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim().replaceAll("\\s+", " ");
        if (value.isEmpty()) {
            return null;
        }
        return value.length() > MAX_COMPANY_LENGTH ? value.substring(0, MAX_COMPANY_LENGTH) : value;
    }

    public String getLevel() {
        return level;
    }

    public String getRound() {
        return round;
    }

    public String getCompany() {
        return company;
    }

    public String levelLabel() {
        return switch (level) {
            case LEVEL_INTERN -> "实习";
            case LEVEL_JUNIOR -> "初级";
            case LEVEL_SENIOR -> "高级";
            case LEVEL_EXPERT -> "专家";
            default -> "中级";
        };
    }

    public String roundLabel() {
        return switch (round) {
            case ROUND_SECOND -> "二面";
            case ROUND_THIRD -> "三面";
            case ROUND_FINAL -> "终面";
            case ROUND_HR -> "HR 面";
            default -> "一面";
        };
    }

    /** 场景描述，用于注入 prompt（不出现「真题」字样） */
    public String describe() {
        String base = "目标职级：" + levelLabel() + "；面试轮次：" + roundLabel();
        if (company == null) {
            return base + "；目标公司：未指定";
        }
        return base + "；目标公司：" + company + "（仅用于调整提问视角与深度）";
    }

    /** 配置页之外的回显用短标签，如「高级 · 三面 · 字节跳动」 */
    public String summary() {
        String base = levelLabel() + " · " + roundLabel();
        return company == null ? base : base + " · " + company;
    }
}
