package com.interviewmaster.backend.service.ai;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** 接口时间统一 ISO-8601 UTC，UI 侧本地化 */
public final class AiTimeFormat {

    private AiTimeFormat() {
    }

    public static String iso(LocalDateTime time) {
        if (time == null) {
            return null;
        }
        return DateTimeFormatter.ISO_INSTANT.format(time.atZone(ZoneId.systemDefault()).toInstant());
    }

    public static String iso(Instant instant) {
        return instant == null ? null : DateTimeFormatter.ISO_INSTANT.format(instant);
    }
}
