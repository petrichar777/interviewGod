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
     *
     * <p>默认关闭（最小权限/兼容发布）：必须先完成建表迁移并配置主密钥，
     * 再通过环境变量 AI_CONFIG_ENABLED=true 显式启用，避免未迁移库被误判为
     * 「已绑定但读取失败」而阻断原有 legacy AI 功能。</p>
     */
    private boolean enabled = false;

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

    /** 目录/探测单次请求超时（毫秒） */
    private long requestTimeoutMs = 30000;

    /** 整次用途探测的总时限（毫秒）：各检查项共享该截止时间，避免串行多次超时 */
    private long probeTotalTimeoutMs = 45000;

    /** 恢复 legacy 前可用性验证的超时上限（毫秒），避免阻塞后台恢复操作过久 */
    private long legacyRestoreCheckTimeoutMs = 15000;
}
