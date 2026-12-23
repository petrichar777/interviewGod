package com.interviewmaster.backend.service.ai;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 一次模型调用的不可变配置快照。
 *
 * <p>请求在业务逻辑开始时取一次快照，之后 endpoint / credential / modelId / 超时 / 重试 /
 * 能力 / configRevision 全程固定：JSON 重试、SSE、同一异步执行链路都持有同一个快照，
 * 不会因为管理员中途切换配置而出现「用 A 的 Key 调 B 的模型」。</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiModelSnapshot {

    /** LEGACY：来自 application.yml；MANAGED：来自后台绑定 */
    public static final String SOURCE_LEGACY = "LEGACY";
    public static final String SOURCE_MANAGED = "MANAGED";

    private AiPurpose purpose;

    private String source;

    private Long channelId;

    private Long modelRecordId;

    /** 渠道连接配置版本；legacy 为 0 */
    private Integer configRevision;

    /** 用于日志与错误提示的渠道显示名（不含密钥） */
    private String providerLabel;

    private String baseUrl;

    private String apiKey;

    private String modelId;

    /** 业务超时（沿用现有各用途约束，不因换渠道而变） */
    private long timeoutMs;

    private int retry;

    /** 流式能力：null 表示未知（未知不阻断运行，只阻断后台激活） */
    private Boolean streaming;

    private Boolean jsonMode;

    private Integer maxOutputTokens;

    public boolean isManaged() {
        return SOURCE_MANAGED.equals(source);
    }

    /** 日志/异常里使用的简短描述，绝不包含密钥 */
    public String describe() {
        return providerLabel + "/" + modelId + (isManaged() ? ("@" + baseUrl) : "@环境配置");
    }

    public static AiModelSnapshot legacy(AiPurpose purpose, LegacyAiEndpoint endpoint) {
        return AiModelSnapshot.builder()
                .purpose(purpose)
                .source(SOURCE_LEGACY)
                .channelId(null)
                .modelRecordId(null)
                .configRevision(0)
                .providerLabel(endpoint.getLabel())
                .baseUrl(endpoint.getBaseUrl())
                .apiKey(endpoint.getApiKey())
                .modelId(endpoint.getModel())
                .timeoutMs(endpoint.getTimeoutMs())
                .retry(endpoint.getRetry())
                .streaming(endpoint.getStreaming())
                .jsonMode(endpoint.getJsonMode())
                .maxOutputTokens(endpoint.getMaxOutputTokens())
                .build();
    }
}
