package com.interviewmaster.backend.model;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * 会话细粒度阶段（T-02）。
 *
 * <p>数据库 {@code status} 枚举保持不变：status 只表达「进行中/已结束」，
 * 三段式流程的推进由 {@code interview_phase} 表达。历史会话该列为 NULL，
 * 代码统一按「旧版报告/只读回放」语义处理，不回填、不报错（NFR-05）。</p>
 */
public enum InterviewPhase {

    /** 会话刚创建，尚未进入任何交互环节 */
    INIT,
    /** 资料预检：确认岗位/简历信息（T-11 接入） */
    PRECHECK,
    /** 开场说明 + 第一问已下发，等待候选人首次作答 */
    OPENING,
    /** 问答主体 */
    QA,
    /** 反问收尾（T-13 接入） */
    REVERSE_QA,
    /** 已结束并进入评估 */
    EVALUATING;

    /**
     * 允许的下一阶段。终态 EVALUATING 不再迁出；
     * 允许 INIT/PRECHECK 直接跳到 OPENING，用于预检被跳过或开关关闭的场景。
     */
    public Set<InterviewPhase> allowedNext() {
        switch (this) {
            case INIT:
                return EnumSet.of(PRECHECK, OPENING, EVALUATING);
            case PRECHECK:
                return EnumSet.of(OPENING, EVALUATING);
            case OPENING:
                return EnumSet.of(QA, EVALUATING);
            case QA:
                return EnumSet.of(REVERSE_QA, EVALUATING);
            case REVERSE_QA:
                return EnumSet.of(EVALUATING);
            case EVALUATING:
            default:
                return EnumSet.noneOf(InterviewPhase.class);
        }
    }

    public boolean canAdvanceTo(InterviewPhase target) {
        return target != null && allowedNext().contains(target);
    }

    /**
     * 解析存储值。历史会话为空、或被写入过非法值时返回 null，
     * 由调用方按旧版语义放行，避免一次脏数据把整场面试卡死。
     */
    public static InterviewPhase from(Object raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.toString().trim();
        if (value.isEmpty()) {
            return null;
        }
        try {
            return InterviewPhase.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
