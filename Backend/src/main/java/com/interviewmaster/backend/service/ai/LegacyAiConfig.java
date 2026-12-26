package com.interviewmaster.backend.service.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 环境配置（legacy）的只读元数据：用于「恢复 legacy」前的可用性校验与后台展示。
 *
 * <p>真正的 legacy 调用仍由 DeepSeekService / ZhipuService 自己持有的配置发起，
 * 这里不做请求，避免出现第二套 legacy 判定。</p>
 */
@Component
public class LegacyAiConfig {

    @Value("${deepseek.model:deepseek-chat}")
    private String deepseekModel;

    @Value("${deepseek.api-key:}")
    private String deepseekApiKey;

    @Value("${zhipu.model:glm-4.7-flashx}")
    private String zhipuModel;

    @Value("${zhipu.api-key:}")
    private String zhipuApiKey;

    @Value("${deepseek.base-url:https://api.deepseek.com}")
    private String deepseekBaseUrl;

    @Value("${deepseek.request-timeout-ms:120000}")
    private long deepseekTimeoutMs;

    @Value("${deepseek.request-retry:0}")
    private int deepseekRetry;

    @Value("${zhipu.base-url:}")
    private String zhipuBaseUrl;

    @Value("${zhipu.request-timeout-ms:120000}")
    private long zhipuTimeoutMs;

    @Value("${zhipu.request-retry:1}")
    private int zhipuRetry;

    /** 该用途在环境配置下是否有可用密钥 */
    public boolean hasCredential(AiPurpose purpose) {
        return isConfigured(AiPurpose.QUESTION_REVIEW == purpose ? zhipuApiKey : deepseekApiKey);
    }

    /** 该用途在环境配置下实际生效的模型名（用于后台展示「来源：环境」） */
    public String legacyModelName(AiPurpose purpose) {
        return AiPurpose.QUESTION_REVIEW == purpose ? zhipuModel : deepseekModel;
    }

    /** 该用途在环境配置下的渠道显示名 */
    public String legacyChannelName(AiPurpose purpose) {
        return AiPurpose.QUESTION_REVIEW == purpose ? "智谱（环境配置）" : "DeepSeek（环境配置）";
    }

    /**
     * 构造该用途的环境配置接入点，供恢复 legacy 前的真实可用性验证使用。
     * 参数与 DeepSeekService / ZhipuService 的 legacy 快照保持一致。
     */
    public LegacyAiEndpoint endpoint(AiPurpose purpose) {
        if (AiPurpose.QUESTION_REVIEW == purpose) {
            return new LegacyAiEndpoint("智谱", zhipuBaseUrl, zhipuApiKey, zhipuModel,
                    Math.max(1000L, zhipuTimeoutMs), Math.max(0, zhipuRetry),
                    Boolean.FALSE, Boolean.FALSE, null);
        }
        return new LegacyAiEndpoint("DeepSeek", deepseekBaseUrl, deepseekApiKey, deepseekModel,
                Math.max(1000L, deepseekTimeoutMs), Math.max(0, deepseekRetry),
                Boolean.TRUE, Boolean.FALSE, 8192);
    }

    private boolean isConfigured(String value) {
        return value != null && !value.isBlank();
    }
}
