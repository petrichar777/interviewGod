package com.interviewmaster.backend.service;

import com.interviewmaster.backend.util.DashboardCacheSupport;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 首页摘要缓存（13-A）。
 *
 * <p>负责读写与 TTL；失效规则与键名统一由 {@link DashboardCacheSupport} 提供，
 * 供作答、打卡、结束面试、学习档案等写路径直接调用。缓存不可用时降级为直接读库。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DashboardCacheService {

    private static final Duration SUMMARY_CACHE_TTL = Duration.ofSeconds(120);

    private final StringRedisTemplate stringRedisTemplate;

    public String readSummary(Long userId) {
        if (userId == null) {
            return null;
        }
        try {
            return stringRedisTemplate.opsForValue().get(DashboardCacheSupport.summaryKey(userId));
        } catch (Exception ex) {
            log.warn("Failed to read dashboard summary cache. userId={}, reason={}", userId, ex.getMessage());
            return null;
        }
    }

    public void writeSummary(Long userId, String payload) {
        if (userId == null || payload == null) {
            return;
        }
        try {
            stringRedisTemplate.opsForValue().set(DashboardCacheSupport.summaryKey(userId), payload, SUMMARY_CACHE_TTL);
        } catch (Exception ex) {
            log.warn("Failed to write dashboard summary cache. userId={}, reason={}", userId, ex.getMessage());
        }
    }

    public void invalidate(Long userId) {
        DashboardCacheSupport.invalidate(stringRedisTemplate, userId);
    }
}
