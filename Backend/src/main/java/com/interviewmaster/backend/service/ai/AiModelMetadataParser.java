package com.interviewmaster.backend.service.ai;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 从账号级 {@code GET /models} 响应条目解析真实模型元数据。
 *
 * <p>原则：只采信上游明确返回的字段，缺失即保持 null（未知），不做猜测；
 * 不同厂商字段命名差异通过有限别名兼容，避免把显示名或未知字段当成能力。</p>
 */
public final class AiModelMetadataParser {

    public static final String EVIDENCE_ACCOUNT_API = "ACCOUNT_API:/models";

    private static final List<String> CONTEXT_KEYS = List.of(
            "context_tokens", "context_length", "context_window", "max_context_length",
            "max_model_len", "max_input_tokens", "input_token_limit", "max_context_tokens");

    private static final List<String> OUTPUT_KEYS = List.of(
            "max_output_tokens", "max_completion_tokens", "max_output_length",
            "output_token_limit", "output_token_len", "max_tokens");

    private AiModelMetadataParser() {
    }

    public record ModelMetadata(Integer contextTokens, Integer maxOutputTokens,
                                Boolean streaming, Boolean jsonMode, String evidence) {

        public boolean hasAnyEvidence() {
            return contextTokens != null || maxOutputTokens != null
                    || streaming != null || jsonMode != null;
        }
    }

    public static ModelMetadata parse(Map<String, Object> item) {
        if (item == null) {
            return new ModelMetadata(null, null, null, null, null);
        }
        Integer contextTokens = firstPositiveInt(item, CONTEXT_KEYS);
        if (contextTokens == null) {
            Map<String, Object> topProvider = asMap(item.get("top_provider"));
            if (topProvider != null) {
                contextTokens = firstPositiveInt(topProvider, List.of("context_length", "context_tokens"));
            }
        }
        Integer maxOutputTokens = firstPositiveInt(item, OUTPUT_KEYS);
        if (maxOutputTokens == null) {
            Map<String, Object> topProvider = asMap(item.get("top_provider"));
            if (topProvider != null) {
                maxOutputTokens = firstPositiveInt(topProvider, List.of("max_completion_tokens", "max_output_tokens"));
            }
        }
        if (contextTokens != null && maxOutputTokens != null && maxOutputTokens > contextTokens) {
            // 明显不一致的元数据不采信输出上限，避免简历预算被虚假大值放行
            maxOutputTokens = null;
        }
        Boolean streaming = parseStreaming(item);
        Boolean jsonMode = parseJsonMode(item);
        String evidence = (contextTokens != null || maxOutputTokens != null)
                ? EVIDENCE_ACCOUNT_API : null;
        return new ModelMetadata(contextTokens, maxOutputTokens, streaming, jsonMode, evidence);
    }

    private static Boolean parseStreaming(Map<String, Object> item) {
        Boolean direct = firstBoolean(item, List.of("streaming", "supports_streaming", "support_streaming",
                "supports_stream", "stream_supported"));
        if (direct != null) {
            return direct;
        }
        Object caps = item.get("capabilities");
        Boolean fromCaps = capabilityBoolean(caps, List.of("stream", "streaming", "chat_stream", "sse"));
        if (fromCaps != null) {
            return fromCaps;
        }
        Object params = item.get("supported_parameters");
        if (params instanceof List<?> list) {
            for (Object entry : list) {
                String text = entry == null ? "" : entry.toString().trim().toLowerCase(Locale.ROOT);
                if ("stream".equals(text) || "streaming".equals(text)) {
                    return Boolean.TRUE;
                }
            }
        }
        return null;
    }

    private static Boolean parseJsonMode(Map<String, Object> item) {
        Boolean direct = firstBoolean(item, List.of("json_mode", "supports_json_mode", "json_object",
                "supports_json_object", "structured_outputs"));
        if (direct != null) {
            return direct;
        }
        Object responseFormat = item.get("response_format");
        Boolean fromFormat = parseResponseFormat(responseFormat);
        if (fromFormat != null) {
            return fromFormat;
        }
        Object caps = item.get("capabilities");
        return capabilityBoolean(caps, List.of("json_mode", "json", "json_object", "response_format"));
    }

    private static Boolean parseResponseFormat(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text) {
            String normalized = text.trim().toLowerCase(Locale.ROOT);
            if (normalized.isEmpty()) {
                return null;
            }
            if (normalized.contains("json_object") || normalized.equals("json") || normalized.equals("true")) {
                return Boolean.TRUE;
            }
            if (normalized.equals("false") || normalized.equals("none") || normalized.equals("text")) {
                return Boolean.FALSE;
            }
            return null;
        }
        if (value instanceof List<?> list) {
            for (Object entry : list) {
                if (entry != null && entry.toString().toLowerCase(Locale.ROOT).contains("json_object")) {
                    return Boolean.TRUE;
                }
            }
            return null;
        }
        if (value instanceof Map<?, ?> map) {
            if (map.containsKey("json_object")) {
                return asBoolean(map.get("json_object"));
            }
        }
        return null;
    }

    private static Boolean capabilityBoolean(Object capabilities, List<String> positiveTokens) {
        if (capabilities == null) {
            return null;
        }
        if (capabilities instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = entry.getKey() == null ? "" : entry.getKey().toString().trim().toLowerCase(Locale.ROOT);
                if (positiveTokens.contains(key)) {
                    Boolean value = asBoolean(entry.getValue());
                    if (value != null) {
                        return value;
                    }
                }
            }
            return null;
        }
        if (capabilities instanceof List<?> list) {
            for (Object entry : list) {
                if (entry == null) {
                    continue;
                }
                String text = entry.toString().trim().toLowerCase(Locale.ROOT);
                if (positiveTokens.contains(text)) {
                    return Boolean.TRUE;
                }
            }
            return null;
        }
        if (capabilities instanceof String text) {
            String normalized = text.trim().toLowerCase(Locale.ROOT);
            for (String token : positiveTokens) {
                if (normalized.equals(token)) {
                    return Boolean.TRUE;
                }
            }
        }
        return null;
    }

    private static Integer firstPositiveInt(Map<String, Object> map, List<String> keys) {
        for (String key : keys) {
            Integer value = asPositiveInt(map.get(key));
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private static Boolean firstBoolean(Map<String, Object> map, List<String> keys) {
        for (String key : keys) {
            if (map.containsKey(key)) {
                Boolean value = asBoolean(map.get(key));
                if (value != null) {
                    return value;
                }
            }
        }
        return null;
    }

    private static Integer asPositiveInt(Object value) {
        if (value == null) {
            return null;
        }
        long parsed;
        if (value instanceof Number number) {
            parsed = number.longValue();
        } else {
            try {
                parsed = Long.parseLong(value.toString().trim());
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        if (parsed <= 0 || parsed > 100_000_000L) {
            return null;
        }
        return (int) parsed;
    }

    private static Boolean asBoolean(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean bool) {
            return bool;
        }
        String text = value.toString().trim().toLowerCase(Locale.ROOT);
        if ("true".equals(text) || "1".equals(text) || "yes".equals(text)) {
            return Boolean.TRUE;
        }
        if ("false".equals(text) || "0".equals(text) || "no".equals(text)) {
            return Boolean.FALSE;
        }
        return null;
    }

    private static Map<String, Object> asMap(Object value) {
        if (!(value instanceof Map<?, ?> raw)) {
            return null;
        }
        Map<String, Object> copy = new java.util.LinkedHashMap<>();
        raw.forEach((k, v) -> copy.put(String.valueOf(k), v));
        return copy;
    }
}
