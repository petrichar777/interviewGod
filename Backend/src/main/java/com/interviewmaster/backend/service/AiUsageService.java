package com.interviewmaster.backend.service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * AI token 用量采集（T-19 / NFR-02b）。
 *
 * <p>只做「估算」用途：看板需要按窗口看单场消耗，用来判断体验升级后 token 增幅是否超过 20%。
 * 因此按「用途 + 日期」累加在 Redis Hash 里，不逐次落库——埋点表是用户行为事件，
 * 混入每次模型调用的用量会让表体积失控。</p>
 *
 * <p>统计属于旁路：写入失败只记日志，绝不影响面试主流程。</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AiUsageService {

    /** interview：面试链路（含预检/点评/反问/答法）；resume：简历优化；admin：题库生成 */
    public static final String SCOPE_INTERVIEW = "interview";
    public static final String SCOPE_RESUME = "resume";
    public static final String SCOPE_ADMIN = "admin";

    /** 90 天看板窗口 + 余量，够用且不会无限增长 */
    private static final Duration TTL = Duration.ofDays(120);
    private static final String KEY_PREFIX = "ai:usage:";
    private static final DateTimeFormatter DAY_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");

    private static final String FIELD_PROMPT = "promptTokens";
    private static final String FIELD_COMPLETION = "completionTokens";
    private static final String FIELD_CALLS = "calls";

    private final StringRedisTemplate stringRedisTemplate;

    /** 模型返回的真实 usage（非流式调用可直接拿到） */
    public void record(String scope, long promptTokens, long completionTokens) {
        if (promptTokens <= 0 && completionTokens <= 0) {
            return;
        }
        accumulate(scope, promptTokens, completionTokens);
    }

    /**
     * 流式调用拿不到 usage 时的兜底估算。
     *
     * <p>中文场景按 1.5 字符 ≈ 1 token 折算，只用于窗口间对比，不追求绝对值精确。</p>
     */
    public void recordEstimated(String scope, long promptChars, long completionChars) {
        if (promptChars <= 0 && completionChars <= 0) {
            return;
        }
        accumulate(scope,
                Math.round(Math.max(0, promptChars) / 1.5),
                Math.round(Math.max(0, completionChars) / 1.5));
    }

    private void accumulate(String scope, long promptTokens, long completionTokens) {
        try {
            String key = KEY_PREFIX + normalizeScope(scope) + ":" + LocalDate.now().format(DAY_FORMAT);
            stringRedisTemplate.opsForHash().increment(key, FIELD_PROMPT, promptTokens);
            stringRedisTemplate.opsForHash().increment(key, FIELD_COMPLETION, completionTokens);
            stringRedisTemplate.opsForHash().increment(key, FIELD_CALLS, 1);
            stringRedisTemplate.expire(key, TTL);
        } catch (Exception ex) {
            log.debug("Failed to record AI token usage. scope={}, reason={}", scope, ex.getMessage());
        }
    }

    /**
     * 窗口内某用途的累计用量。
     *
     * @return [promptTokens, completionTokens, calls]
     */
    public long[] sum(String scope, int days) {
        long[] total = new long[3];
        int rangeDays = Math.max(1, Math.min(days, 90));
        LocalDate today = LocalDate.now();
        String normalized = normalizeScope(scope);
        for (int offset = 0; offset < rangeDays; offset++) {
            String key = KEY_PREFIX + normalized + ":" + today.minusDays(offset).format(DAY_FORMAT);
            try {
                Map<Object, Object> values = stringRedisTemplate.opsForHash().entries(key);
                if (values == null || values.isEmpty()) {
                    continue;
                }
                total[0] += parseLong(values.get(FIELD_PROMPT));
                total[1] += parseLong(values.get(FIELD_COMPLETION));
                total[2] += parseLong(values.get(FIELD_CALLS));
            } catch (Exception ex) {
                log.debug("Failed to read AI token usage. key={}, reason={}", key, ex.getMessage());
            }
        }
        return total;
    }

    private String normalizeScope(String scope) {
        if (SCOPE_RESUME.equals(scope) || SCOPE_ADMIN.equals(scope)) {
            return scope;
        }
        return SCOPE_INTERVIEW;
    }

    private long parseLong(Object value) {
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(value.toString().trim());
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }
}
