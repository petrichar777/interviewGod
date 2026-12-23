package com.interviewmaster.backend.service.ai;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 环境变量/application.yml 提供的 legacy 接入点（迁移前的唯一来源）。
 *
 * <p>它不是配置 CRUD 的兜底，而是「未绑定即 legacy」的正式路径：
 * 没有后台绑定或开关关闭时，行为与迁移前完全一致。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LegacyAiEndpoint {

    private String label;

    private String baseUrl;

    private String apiKey;

    private String model;

    private long timeoutMs;

    private int retry;

    /** legacy 厂商的既知能力，仅用于展示与探测参考 */
    private Boolean streaming;

    private Boolean jsonMode;

    private Integer maxOutputTokens;

    public boolean hasCredential() {
        return apiKey != null && !apiKey.isBlank();
    }
}
