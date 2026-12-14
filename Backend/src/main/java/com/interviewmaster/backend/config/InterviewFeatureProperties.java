package com.interviewmaster.backend.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 服务端开关与灰度框架（T-03）。
 *
 * <p>三个开关各自带独立灰度比例，创建会话时计算该场生效位并写入会话 hash。
 * 灰度按 {@code userId % 100} 稳定分桶——同一用户每次创建都落在同一桶，
 * 禁止按请求重算，否则同一用户会一会儿进新流程一会儿走旧分支。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "interview")
public class InterviewFeatureProperties {

    /** 覆盖清单驱动出题（T-11 / T-12） */
    private Rollout coverageDriven = new Rollout();

    /** 训练/全真双模（T-06 / T-10） */
    private Rollout trainingMode = new Rollout();

    /** 处方式报告与异步参考答法（T-15） */
    private Rollout prescriptionReport = new Rollout();

    @Data
    public static class Rollout {

        private boolean enabled;

        /** 0-100，0 表示全关，100 表示全量 */
        private int rolloutPercent;
    }

    public boolean inRollout(Rollout rollout, Long userId) {
        if (rollout == null || !rollout.isEnabled() || userId == null) {
            return false;
        }
        int percent = normalizePercent(rollout.getRolloutPercent());
        if (percent <= 0) {
            return false;
        }
        if (percent >= 100) {
            return true;
        }
        long bucket = Math.floorMod(userId, 100L);
        return bucket < percent;
    }

    private int normalizePercent(int percent) {
        if (percent < 0) {
            return 0;
        }
        return Math.min(percent, 100);
    }
}
