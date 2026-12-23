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

    private boolean isConfigured(String value) {
        return value != null && !value.isBlank();
    }
}
