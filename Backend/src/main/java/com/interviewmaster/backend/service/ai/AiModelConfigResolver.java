package com.interviewmaster.backend.service.ai;

import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.AiChannelMapper;
import com.interviewmaster.backend.mapper.AiModelBindingMapper;
import com.interviewmaster.backend.mapper.AiModelMapper;
import com.interviewmaster.backend.model.entity.AiChannel;
import com.interviewmaster.backend.model.entity.AiModel;
import com.interviewmaster.backend.model.entity.AiModelBinding;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 运行时配置解析：把「业务用途」解析成不可变调用快照。
 *
 * <p>规则（与契约第 4/5 节一致）：</p>
 * <ul>
 *   <li>开关关闭、无绑定行、或绑定为显式 legacy → 使用环境配置，行为等同迁移前；</li>
 *   <li>有显式绑定 → 必须能读到渠道/模型/密钥，否则安全失败，
 *       <b>绝不允许</b>偷偷回退到另一条计费渠道；</li>
 *   <li>数据库读取异常同样安全失败，不把「读不到」当成「未配置」。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiModelConfigResolver {

    private final AiModelBindingMapper bindingMapper;

    private final AiModelMapper modelMapper;

    private final AiChannelMapper channelMapper;

    private final AiSecretCipher secretCipher;

    private final AiConfigProperties properties;

    /**
     * 解析某用途的调用快照。
     *
     * @param legacy 该用途在 application.yml 中的既有接入点（业务超时/重试也来自这里）
     */
    public AiModelSnapshot resolve(AiPurpose purpose, LegacyAiEndpoint legacy) {
        if (!properties.isEnabled()) {
            return AiModelSnapshot.legacy(purpose, legacy);
        }
        AiModelBinding binding;
        try {
            binding = bindingMapper.selectByPurpose(purpose.getCode());
        } catch (Exception ex) {
            log.error("AI 用途配置读取失败，已阻止本次调用，避免误走其他计费渠道。purpose={}, errorClass={}",
                    purpose.getCode(), ex.getClass().getName());
            throw new BusinessException(500,
                    "AI 配置读取失败，已阻止本次调用；可临时关闭 ai.config.enabled 回到环境配置");
        }
        if (binding == null || binding.getModelRecordId() == null) {
            return AiModelSnapshot.legacy(purpose, legacy);
        }
        return resolveManaged(purpose, legacy, binding);
    }

    private AiModelSnapshot resolveManaged(AiPurpose purpose, LegacyAiEndpoint legacy, AiModelBinding binding) {
        AiModel model;
        AiChannel channel;
        try {
            model = modelMapper.selectModelById(binding.getModelRecordId());
            channel = model == null ? null : channelMapper.selectChannelById(model.getChannelId());
        } catch (Exception ex) {
            log.error("AI 用途已绑定但渠道读取失败，已阻止本次调用。purpose={}, errorClass={}",
                    purpose.getCode(), ex.getClass().getName());
            throw new BusinessException(500, "AI 用途已绑定但配置读取失败，已阻止本次调用");
        }
        if (model == null || channel == null) {
            throw new BusinessException(500,
                    "AI 用途 " + purpose.getCode() + " 绑定的模型或渠道不存在，已阻止回退到其他计费渠道");
        }
        if (model.getEnabled() == null || model.getEnabled() != 1
                || channel.getEnabled() == null || channel.getEnabled() != 1) {
            throw new BusinessException(500,
                    "AI 用途 " + purpose.getCode() + " 绑定的渠道或模型已停用，已阻止本次调用");
        }
        if (!AiUsagePolicies.allowsBusinessUse(channel.getUsagePolicy())) {
            throw new BusinessException(403,
                    "AI 用途 " + purpose.getCode() + " 绑定的渠道用途授权为 " + channel.getUsagePolicy()
                            + "，禁止业务调用");
        }
        if (channel.getProtocol() != null && !"OPENAI_CHAT".equals(channel.getProtocol())) {
            throw new BusinessException(500,
                    "AI 用途 " + purpose.getCode() + " 绑定的渠道协议不受支持，已阻止本次调用");
        }
        String apiKey = secretCipher.decrypt(channel.getCredentialCiphertext(), channel.getNonce(),
                channel.getProviderCode(), channel.getBaseUrl(),
                channel.getKeyVersion() == null ? 1 : channel.getKeyVersion());
        if (apiKey == null || apiKey.isBlank()) {
            throw new BusinessException(500, "AI 用途 " + purpose.getCode() + " 绑定的渠道密钥为空");
        }
        return AiModelSnapshot.builder()
                .purpose(purpose)
                .source(AiModelSnapshot.SOURCE_MANAGED)
                .channelId(channel.getId())
                .modelRecordId(model.getId())
                .configRevision(channel.getRevision() == null ? 1 : channel.getRevision())
                .providerLabel(channel.getName())
                .baseUrl(channel.getBaseUrl())
                .apiKey(apiKey)
                .modelId(model.getModelId())
                // 超时/重试是业务约束（预检 8s、流式 30s 等），不随渠道变化
                .timeoutMs(legacy.getTimeoutMs())
                .retry(legacy.getRetry())
                .streaming(model.getStreaming())
                .jsonMode(model.getJsonMode())
                .maxOutputTokens(model.getMaxOutputTokens())
                .build();
    }
}
