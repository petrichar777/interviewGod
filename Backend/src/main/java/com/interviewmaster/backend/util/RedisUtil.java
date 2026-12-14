package com.interviewmaster.backend.util;

import java.time.Duration;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/**
 * 原子化 Redis 操作工具，供多个 Service 共用。
 */
@Component
@RequiredArgsConstructor
public class RedisUtil {

    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 原子递增并仅在首次创建时设置过期时间。
     * Lua 脚本保证 INCR + EXPIRE 的原子性，用于频率限制（如每日面试次数、IP 限制等）。
     *
     * @return 递增后的当前计数值
     */
    public Long incrementWithExpiry(String key, Duration expiry) {
        String luaScript =
                "local current = redis.call('INCR', KEYS[1]) " +
                "if current == 1 then " +
                "  redis.call('EXPIRE', KEYS[1], ARGV[1]) " +
                "end " +
                "return current";
        Long ttlSeconds = expiry.getSeconds();
        Object result = stringRedisTemplate.execute(
                new DefaultRedisScript<>(luaScript, Long.class),
                List.of(key),
                String.valueOf(ttlSeconds)
        );
        if (result instanceof Long l) {
            return l;
        }
        if (result instanceof Number n) {
            return n.longValue();
        }
        return null;
    }
}
