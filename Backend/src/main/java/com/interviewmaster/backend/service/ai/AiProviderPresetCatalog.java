package com.interviewmaster.backend.service.ai;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 预设厂商目录（只存品牌、协议、可信域名、官方文档与目录策略，不硬编码任何模型 ID）。
 *
 * <p>厂商是品牌，渠道才是访问凭据/计费入口；模型目录按渠道/账号/地区/套餐隔离，
 * 因此本类刻意不提供「某厂商有哪些模型」的静态列表。</p>
 *
 * <p>discoveryMode 含义：</p>
 * <ul>
 *   <li>ACCOUNT_API：已实现且官方文档确认存在账号级 GET {baseUrl}/models；</li>
 *   <li>OFFICIAL_CATALOG：官方有机器可读目录但需要管控面高权限密钥，本期不接入（显示官方链接 + 手工）；</li>
 *   <li>MANUAL：未确认机器可读目录，只提供官方链接与手工 ID。</li>
 * </ul>
 */
public final class AiProviderPresetCatalog {

    public static final String CUSTOM_PROVIDER_CODE = "custom";

    @Data
    @AllArgsConstructor
    public static class ProviderPreset {
        private String code;
        private String name;
        private String channelType;
        private String billingType;
        private String baseUrlTemplate;
        private String discoveryMode;
        private String docsUrl;
        private String usagePolicy;
        private String policyNote;
        private List<String> trustedHosts;
    }

    private static final List<ProviderPreset> PRESETS = buildPresets();

    private AiProviderPresetCatalog() {
    }

    public static List<ProviderPreset> all() {
        return PRESETS;
    }

    public static Optional<ProviderPreset> findByCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        String normalized = code.trim().toLowerCase(Locale.ROOT);
        return PRESETS.stream().filter(p -> p.getCode().equals(normalized)).findFirst();
    }

    /** 官方内置可信域名：用于出站白名单，避免把 Key 发到任意域 */
    public static Set<String> officialTrustedHosts() {
        Set<String> hosts = new LinkedHashSet<>();
        for (ProviderPreset preset : PRESETS) {
            hosts.addAll(preset.getTrustedHosts());
        }
        return hosts;
    }

    private static List<ProviderPreset> buildPresets() {
        List<ProviderPreset> presets = new ArrayList<>();
        presets.add(new ProviderPreset(
                "deepseek", "DeepSeek 深度求索", AiChannelTypes.OFFICIAL, "PAYG",
                "https://api.deepseek.com", "ACCOUNT_API",
                "https://api-docs.deepseek.com/api/list-models/",
                AiUsagePolicies.ALLOWED,
                "官方按量渠道：账号级 GET /models 已核实，可实时同步目录",
                List.of("api.deepseek.com")));
        presets.add(new ProviderPreset(
                "bailian", "阿里云百炼 / 通义千问", AiChannelTypes.OFFICIAL, "PAYG",
                "https://dashscope.aliyuncs.com/compatible-mode/v1", "MANUAL",
                "https://help.aliyun.com/zh/model-studio/compatibility-of-openai-with-dashscope",
                AiUsagePolicies.ALLOWED,
                "OpenAI 兼容模式；目录接口未在本期核实，使用官方目录链接 + 手工模型 ID",
                List.of("dashscope.aliyuncs.com")));
        presets.add(new ProviderPreset(
                "ark", "火山引擎方舟 / 豆包", AiChannelTypes.OFFICIAL, "PAYG",
                "https://ark.cn-beijing.volces.com/api/v3", "MANUAL",
                "https://www.volcengine.com/docs/82379/1298454",
                AiUsagePolicies.ALLOWED,
                "按地域与推理接入点配置，目录走管控面，本期手工填写 endpoint ID",
                List.of("ark.cn-beijing.volces.com")));
        presets.add(new ProviderPreset(
                "zhipu", "智谱 AI / GLM", AiChannelTypes.OFFICIAL, "PAYG",
                "https://open.bigmodel.cn/api/paas/v4", "MANUAL",
                "https://docs.bigmodel.cn/cn/guide/start/introduction",
                AiUsagePolicies.ALLOWED,
                "目录接口未在本期核实，使用官方目录链接 + 手工模型 ID",
                List.of("open.bigmodel.cn")));
        presets.add(new ProviderPreset(
                "moonshot", "月之暗面 / Kimi", AiChannelTypes.OFFICIAL, "PAYG",
                "https://api.moonshot.cn/v1", "ACCOUNT_API",
                "https://www.kimi.com/resources/model-api",
                AiUsagePolicies.ALLOWED,
                "中国大陆 endpoint；/models 可用性以实测为准，失败时保留快照并标记过期",
                List.of("api.moonshot.cn")));
        presets.add(new ProviderPreset(
                "tencent", "腾讯云 TokenHub / 混元", AiChannelTypes.OFFICIAL, "PAYG",
                "https://api.hunyuan.cloud.tencent.com/v1", "MANUAL",
                "https://cloud.tencent.com/document/product/1729/111007",
                AiUsagePolicies.ALLOWED,
                "优先 TokenHub 新入口；旧混元账号兼容，目录以手工为主",
                List.of("api.hunyuan.cloud.tencent.com")));
        presets.add(new ProviderPreset(
                "qianfan", "百度智能云千帆 / 文心", AiChannelTypes.OFFICIAL, "PAYG",
                "https://qianfan.baidubce.com/v2", "MANUAL",
                "https://cloud.baidu.com/doc/qianfan-api/index.html",
                AiUsagePolicies.ALLOWED,
                "OpenAI 兼容目录未在本期核实，手工填写模型 ID",
                List.of("qianfan.baidubce.com")));
        presets.add(new ProviderPreset(
                "minimax", "MiniMax", AiChannelTypes.OFFICIAL, "PAYG",
                "https://api.minimax.chat/v1", "MANUAL",
                "https://platform.minimaxi.com/document",
                AiUsagePolicies.ALLOWED,
                "文本兼容 API 与账号目录未在本期核实，手工填写",
                List.of("api.minimax.chat")));
        presets.add(new ProviderPreset(
                "spark", "讯飞星火", AiChannelTypes.OFFICIAL, "PAYG",
                "https://spark-api-open.xf-yun.com/v1", "MANUAL",
                "https://www.xfyun.cn/doc/spark/HTTP%E8%B0%83%E7%94%A8%E6%96%87%E6%A1%A3.html",
                AiUsagePolicies.ALLOWED,
                "仅支持其 OpenAI 兼容文本渠道，手工填写",
                List.of("spark-api-open.xf-yun.com")));
        presets.add(new ProviderPreset(
                "siliconflow", "硅基流动 SiliconFlow", AiChannelTypes.AGGREGATOR, "PAYG",
                "https://api.siliconflow.cn/v1", "ACCOUNT_API",
                "https://docs.siliconflow.cn/docs/userguide/quickstart",
                AiUsagePolicies.ALLOWED,
                "聚合平台，按 /models 返回的文本模型过滤；账号可用性仍需探测确认",
                List.of("api.siliconflow.cn")));
        presets.add(new ProviderPreset(
                "ark_agent_plan", "火山方舟 Agent Plan", AiChannelTypes.PLAN, "SUBSCRIPTION",
                "https://ark.cn-beijing.volces.com/api/plan/v3", "OFFICIAL_CATALOG",
                "https://docs.volcengine.com/docs/ark/agent-plan-personal-other-tools",
                AiUsagePolicies.RESTRICTED,
                "个人版套餐概览明确限制文本生成/向量模型用于 API 调用，"
                        + "面试达人为业务服务端，禁止绑定与文本测试；企业/另行授权套餐须留存授权依据",
                List.of("ark.cn-beijing.volces.com")));
        presets.add(new ProviderPreset(
                "bailian_token_plan", "阿里云百炼 Token Plan", AiChannelTypes.PLAN, "SUBSCRIPTION",
                "https://dashscope.aliyuncs.com/compatible-mode/v1", "MANUAL",
                "https://help.aliyun.com/zh/model-studio/use-chat-client-or-development-tool/",
                AiUsagePolicies.UNKNOWN,
                "专属 URL/Key；套餐可用场景未核实，用途授权未知时禁止探测与激活",
                List.of("dashscope.aliyuncs.com")));
        presets.add(new ProviderPreset(
                CUSTOM_PROVIDER_CODE, "自定义 API / 中转站", AiChannelTypes.CUSTOM, "UNKNOWN",
                null, "ACCOUNT_API",
                "",
                AiUsagePolicies.UNKNOWN,
                "必须提供可信 HTTPS 公网域名（加入服务器 custom-domain-allowlist）；"
                        + "目录按标准 GET {baseUrl}/models 尝试，404/405 才降级手工并标明来源；"
                        + "用途与隐私条款需确认后才允许激活",
                List.of()));
        return List.copyOf(presets);
    }
}
