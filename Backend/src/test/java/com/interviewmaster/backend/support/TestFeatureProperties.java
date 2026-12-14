package com.interviewmaster.backend.support;

import com.interviewmaster.backend.config.InterviewFeatureProperties;

/**
 * 单测用的开关实例。Spring 容器外构造 service 时直接注入，避免依赖 @SpringBootTest。
 */
public final class TestFeatureProperties {

    private TestFeatureProperties() {
    }

    /** 新流程全量放开（灰度 100%） */
    public static InterviewFeatureProperties allEnabled() {
        InterviewFeatureProperties properties = new InterviewFeatureProperties();
        properties.setCoverageDriven(rollout(100));
        properties.setTrainingMode(rollout(100));
        properties.setPrescriptionReport(rollout(100));
        return properties;
    }

    /** 全关（灰度 0%）：用于验证行为回落基线 */
    public static InterviewFeatureProperties allDisabled() {
        InterviewFeatureProperties properties = new InterviewFeatureProperties();
        properties.setCoverageDriven(rollout(0));
        properties.setTrainingMode(rollout(0));
        properties.setPrescriptionReport(rollout(0));
        return properties;
    }

    public static InterviewFeatureProperties.Rollout rollout(int percent) {
        InterviewFeatureProperties.Rollout rollout = new InterviewFeatureProperties.Rollout();
        rollout.setEnabled(true);
        rollout.setRolloutPercent(percent);
        return rollout;
    }
}
