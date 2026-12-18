package com.interviewmaster.backend.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 首页摘要缓存键与失效规则（13-A）。
 *
 * <p>键名带版本：字段结构变化时提升版本号即可淘汰旧结构，不必等待过期。
 * 失效是无状态的键删除，写作路径（作答、打卡、结束面试、学习档案、周目标）
 * 可直接调用本类，不必为一次删除引入新的服务依赖。</p>
 */
@Slf4j
public final class DashboardCacheSupport {

    /** v2：13-A 起摘要包含本周统计与有效面试口径。 */
    private static final String SUMMARY_KEY_PREFIX = "dashboard:summary:v2:";

    private DashboardCacheSupport() {
    }

    public static String summaryKey(Long userId) {
        return SUMMARY_KEY_PREFIX + userId;
    }

    public static void invalidate(StringRedisTemplate stringRedisTemplate, Long userId) {
        if (stringRedisTemplate == null || userId == null) {
            return;
        }
        try {
            stringRedisTemplate.delete(summaryKey(userId));
        } catch (Exception ex) {
            log.warn("Failed to invalidate dashboard summary cache. userId={}, reason={}", userId, ex.getMessage());
        }
    }

    /** 事务内写入后调用：提交成功再失效，避免回滚时误删仍有效的缓存。 */
    public static void invalidateAfterCommit(StringRedisTemplate stringRedisTemplate, Long userId) {
        if (stringRedisTemplate == null || userId == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    invalidate(stringRedisTemplate, userId);
                }
            });
            return;
        }
        invalidate(stringRedisTemplate, userId);
    }
}
