package com.interviewmaster.backend.service.ai;

import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.AiChannelMapper;
import com.interviewmaster.backend.mapper.AiModelMapper;
import com.interviewmaster.backend.model.dto.response.AiCatalogResponse;
import com.interviewmaster.backend.model.dto.response.AiModelResponse;
import com.interviewmaster.backend.model.entity.AiChannel;
import com.interviewmaster.backend.model.entity.AiModel;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 模型目录：账号级实时同步 + 本地快照搜索。
 *
 * <p>原则：</p>
 * <ul>
 *   <li>不维护写死的模型 ID 列表；没有机器可读目录的渠道只提供官方链接与手工 ID；</li>
 *   <li>远程搜索 = 先刷新真实目录再本地搜索，不对每次输入发上游请求；</li>
 *   <li>上游失败保留最后一次成功快照并标记 stale，空列表只在真实成功且为空时展示；</li>
 *   <li>目录失败不影响既有绑定与业务调用。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiCatalogService {

    public static final String SOURCE_ACCOUNT_API = "ACCOUNT_API";

    public static final String STATUS_SUCCESS = "SUCCESS";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_NOT_SUPPORTED = "NOT_SUPPORTED";
    public static final String STATUS_NOT_RUN = "NOT_RUN";

    private final AiChannelMapper channelMapper;

    private final AiModelMapper modelMapper;

    private final AiModelTransport transport;

    private final AiSecretCipher secretCipher;

    private final AiConfigProperties properties;

    /** 本地快照分页搜索（不访问上游） */
    public AiCatalogResponse list(Long channelId, String q, int page, int size) {
        AiChannel channel = requireChannel(channelId);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        long total = modelMapper.countPageByChannel(channelId, blankToNull(q));
        List<AiModel> rows = modelMapper.selectPageByChannel(channelId, blankToNull(q),
                (safePage - 1) * safeSize, safeSize);
        List<AiModelResponse> items = rows.stream().map(this::toModelResponse).toList();
        return AiCatalogResponse.builder()
                .items(items)
                .total(total)
                .page(safePage)
                .size(safeSize)
                .fetchedAt(AiTimeFormat.iso(channel.getCatalogLastSuccessAt()))
                .lastAttemptAt(AiTimeFormat.iso(channel.getCatalogLastAttemptAt()))
                .source(channel.getCatalogSource())
                .stale(isStale(channel))
                .refreshStatus(resolveRefreshStatus(channel))
                .errorCode(channel.getCatalogLastError())
                .build();
    }

    /**
     * 手动刷新真实目录。失败不抛错：返回 FAILED/NOT_SUPPORTED 让前端保留快照并提示。
     */
    @Transactional
    public AiCatalogResponse refresh(Long channelId, Long actorId) {
        AiChannel channel = requireChannel(channelId);
        if (channel.getEnabled() == null || channel.getEnabled() != 1) {
            throw new BusinessException(409, "渠道已停用，不能刷新模型目录");
        }
        LocalDateTime now = LocalDateTime.now();
        if (channel.getCatalogLastAttemptAt() != null
                && channel.getCatalogLastAttemptAt().plusSeconds(properties.getCatalogRefreshIntervalSeconds())
                .isAfter(now)) {
            throw new BusinessException(429,
                    "刷新过于频繁，请 " + properties.getCatalogRefreshIntervalSeconds() + " 秒后再试");
        }
        String discoveryMode = AiProviderPresetCatalog.findByCode(channel.getProviderCode())
                .map(AiProviderPresetCatalog.ProviderPreset::getDiscoveryMode)
                .orElse("MANUAL");
        if (!SOURCE_ACCOUNT_API.equals(discoveryMode)) {
            channelMapper.markCatalogFailure(channelId, now, STATUS_NOT_SUPPORTED);
            log.info("渠道不支持账号级目录。channelId={}, provider={}", channelId, channel.getProviderCode());
            return list(channelId, null, 1, 20);
        }
        String apiKey = secretCipher.decrypt(channel.getCredentialCiphertext(), channel.getNonce(),
                channel.getProviderCode(), channel.getBaseUrl(),
                channel.getKeyVersion() == null ? 1 : channel.getKeyVersion());
        AiModelSnapshot snapshot = AiChannelSnapshotFactory.forChannel(channel, null, apiKey, null,
                properties.getRequestTimeoutMs(), 0);
        LocalDateTime seenAt = LocalDateTime.now();
        try {
            List<Map<String, Object>> remote = transport.listModels(snapshot, properties.getRequestTimeoutMs());
            int imported = 0;
            for (Map<String, Object> item : remote) {
                String modelId = trimToNull(AiModelTransport.asText(item.get("id")));
                if (modelId == null) {
                    continue;
                }
                if (modelId.length() > 200) {
                    continue;
                }
                String displayName = trimToNull(AiModelTransport.asText(item.get("name")));
                modelMapper.upsertCatalogModel(channelId, modelId,
                        displayName == null ? modelId : truncate(displayName, 200), SOURCE_ACCOUNT_API);
                imported++;
            }
            modelMapper.markMissing(channelId, seenAt);
            channelMapper.markCatalogSuccess(channelId, seenAt, now, SOURCE_ACCOUNT_API);
            log.info("模型目录同步完成。channelId={}, imported={}", channelId, imported);
        } catch (AiUpstreamException ex) {
            String errorCode = AiUpstreamException.NOT_FOUND.equals(ex.getErrorCode())
                    ? STATUS_NOT_SUPPORTED : ex.getErrorCode();
            channelMapper.markCatalogFailure(channelId, now, errorCode);
            log.warn("模型目录同步失败，保留最后一次快照。channelId={}, errorCode={}", channelId, errorCode);
        } catch (Exception ex) {
            channelMapper.markCatalogFailure(channelId, now, AiUpstreamException.BAD_RESPONSE);
            log.warn("模型目录同步异常，保留最后一次快照。channelId={}, errorClass={}",
                    channelId, ex.getClass().getName());
        }
        return list(channelId, null, 1, 20);
    }

    /** 手工添加模型 ID：来源 MANUAL、未验证，不覆盖自动目录 */
    @Transactional
    public AiModelResponse addManual(Long channelId, String modelId, String displayName, Long actorId) {
        requireChannel(channelId);
        String normalized = trimToNull(modelId);
        if (normalized == null || normalized.length() > 200) {
            throw new BusinessException(400, "模型 ID 不合法");
        }
        int inserted = modelMapper.insertManualModel(channelId, normalized,
                displayName == null || displayName.isBlank() ? normalized : truncate(displayName.trim(), 200));
        if (inserted == 0) {
            AiModel existing = modelMapper.selectByChannelAndModelId(channelId, normalized);
            if (existing != null) {
                return toModelResponse(existing);
            }
            throw new BusinessException(409, "模型已存在，请直接使用目录中的记录");
        }
        return toModelResponse(modelMapper.selectByChannelAndModelId(channelId, normalized));
    }

    public AiModelResponse toModelResponse(AiModel model) {
        return AiModelResponse.builder()
                .id(model.getId())
                .channelId(model.getChannelId())
                .modelId(model.getModelId())
                .displayName(model.getDisplayName() == null ? model.getModelId() : model.getDisplayName())
                .source(model.getSource())
                .catalogStatus(model.getCatalogStatus())
                .contextTokens(model.getContextTokens())
                .maxOutputTokens(model.getMaxOutputTokens())
                .streaming(model.getStreaming())
                .jsonMode(model.getJsonMode())
                .enabled(model.getEnabled() != null && model.getEnabled() == 1)
                .lastSeenAt(AiTimeFormat.iso(model.getLastSeenAt()))
                .build();
    }

    private AiChannel requireChannel(Long channelId) {
        AiChannel channel = channelId == null ? null : channelMapper.selectChannelById(channelId);
        if (channel == null) {
            throw new BusinessException(404, "渠道不存在");
        }
        return channel;
    }

    private boolean isStale(AiChannel channel) {
        if (channel.getCatalogLastSuccessAt() == null) {
            return true;
        }
        return channel.getCatalogLastSuccessAt()
                .plusSeconds(Math.max(1, properties.getCatalogCacheSeconds()))
                .isBefore(LocalDateTime.now());
    }

    private String resolveRefreshStatus(AiChannel channel) {
        String error = channel.getCatalogLastError();
        if (STATUS_NOT_SUPPORTED.equals(error)) {
            return STATUS_NOT_SUPPORTED;
        }
        LocalDateTime success = channel.getCatalogLastSuccessAt();
        LocalDateTime attempt = channel.getCatalogLastAttemptAt();
        if (attempt == null) {
            return STATUS_NOT_RUN;
        }
        if (success != null && !attempt.isAfter(success) && error == null) {
            return STATUS_SUCCESS;
        }
        return error == null ? STATUS_SUCCESS : STATUS_FAILED;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private String blankToNull(String value) {
        return trimToNull(value);
    }
}
