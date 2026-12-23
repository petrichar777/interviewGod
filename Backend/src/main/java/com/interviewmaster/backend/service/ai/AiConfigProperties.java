package com.interviewmaster.backend.service.ai;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AI 模型管理配置（M07-AI-01）。
 *
 * <p>主密钥 {@code ai.config.master-key} 只允许来自服务器环境变量
 * {@code AI_CONFIG_MASTER_KEY}，不得写进仓库、代码或日志。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "ai.config")
public class AiConfigProperties {

    /**
     * 后台配置总开关。关闭等同 legacy：所有用途忽略数据库绑定，
     * 同时是数据库不可用时的应急回退手段。
     */
    private boolean enabled = true;

    /** Base64 编码的 32 字节主密钥，来自环境变量 AI_CONFIG_MASTER_KEY */
    private String masterKey = "";

    /** 除官方内置域名外，允许出站的自定义渠道域名（由运维授权后配置） */
    private List<String> customDomainAllowlist = new ArrayList<>();

    /** 目录缓存有效期（秒）：命中缓存时明确展示 fetchedAt，不重复打上游 */
    private int catalogCacheSeconds = 300;

    /** 单渠道手动刷新最小间隔（秒），防止连点打爆上游 */
    private int catalogRefreshIntervalSeconds = 30;

    /** 探测结果有效期（分钟）：绑定必须持有未过期的成功探测 */
    private int probeTtlMinutes = 30;

    /** 目录/探测请求超时（毫秒） */
    private long requestTimeoutMs = 30000;

    /** 目录/探测用的短输出预算，避免探测消耗过多额度 */
    private int probeMaxTokens = 64;
}
