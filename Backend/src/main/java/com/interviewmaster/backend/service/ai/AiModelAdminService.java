package com.interviewmaster.backend.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.AiChannelMapper;
import com.interviewmaster.backend.mapper.AiModelAuditMapper;
import com.interviewmaster.backend.mapper.AiModelBindingMapper;
import com.interviewmaster.backend.mapper.AiModelMapper;
import com.interviewmaster.backend.model.dto.request.AiBindingRequest;
import com.interviewmaster.backend.model.dto.request.AiBindingRestoreRequest;
import com.interviewmaster.backend.model.dto.request.AiChannelCreateRequest;
import com.interviewmaster.backend.model.dto.request.AiChannelPatchRequest;
import com.interviewmaster.backend.model.dto.request.AiChannelRotateRequest;
import com.interviewmaster.backend.model.dto.request.AiManualModelRequest;
import com.interviewmaster.backend.model.dto.response.AiAuditItemResponse;
import com.interviewmaster.backend.model.dto.response.AiBindingResponse;
import com.interviewmaster.backend.model.dto.response.AiCatalogResponse;
import com.interviewmaster.backend.model.dto.response.AiChannelResponse;
import com.interviewmaster.backend.model.dto.response.AiModelResponse;
import com.interviewmaster.backend.model.dto.response.AiPageResponse;
import com.interviewmaster.backend.model.dto.response.AiProbeResponse;
import com.interviewmaster.backend.model.dto.response.AiProviderPresetResponse;
import com.interviewmaster.backend.model.entity.AiChannel;
import com.interviewmaster.backend.model.entity.AiModel;
import com.interviewmaster.backend.model.entity.AiModelAudit;
import com.interviewmaster.backend.model.entity.AiModelBinding;
import com.interviewmaster.backend.model.entity.AiModelProbe;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 管理端 AI 模型管理（/api/admin/ai）的业务实现。
 *
 * <p>安全底线：</p>
 * <ul>
 *   <li>密钥只写入：任何响应都不返回明文/密文，只给 hasKey + 末四位提示；</li>
 *   <li>已绑定的 URL/Key 不可原地覆盖，轮换必须新增渠道并重新测试；</li>
 *   <li>用途授权未知或受限的渠道禁止测试与激活；</li>
 *   <li>使用中的渠道/模型禁止停用，避免把线上业务直接打断。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiModelAdminService {

    private static final DateTimeFormatter ROTATE_SUFFIX = DateTimeFormatter.ofPattern("yyyyMMddHHmm");

    private final AiChannelMapper channelMapper;

    private final AiModelMapper modelMapper;

    private final AiModelBindingMapper bindingMapper;

    private final AiModelAuditMapper auditMapper;

    private final AiCatalogService catalogService;

    private final AiProbeService probeService;

    private final AiSecretCipher secretCipher;

    private final AiOutboundUrlGuard urlGuard;

    private final LegacyAiConfig legacyAiConfig;

    private final ObjectMapper objectMapper;

    // ── 预设厂商 ──

    public List<AiProviderPresetResponse> providers() {
        List<AiProviderPresetResponse> list = new ArrayList<>();
        for (AiProviderPresetCatalog.ProviderPreset preset : AiProviderPresetCatalog.all()) {
            list.add(AiProviderPresetResponse.builder()
                    .code(preset.getCode())
                    .name(preset.getName())
                    .channelType(preset.getChannelType())
                    .billingType(preset.getBillingType())
                    .baseUrlTemplate(preset.getBaseUrlTemplate())
                    .discoveryMode(preset.getDiscoveryMode())
                    .docsUrl(preset.getDocsUrl())
                    .usagePolicy(preset.getUsagePolicy())
                    .policyNote(preset.getPolicyNote())
                    .build());
        }
        return list;
    }

    // ── 渠道 ──

    public AiPageResponse<AiChannelResponse> listChannels(String q, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        long total = channelMapper.countPage(trimToNull(q));
        List<AiChannel> rows = channelMapper.selectPage(trimToNull(q), (safePage - 1) * safeSize, safeSize);
        List<AiChannelResponse> items = rows.stream().map(this::toChannelResponse).toList();
        return AiPageResponse.<AiChannelResponse>builder()
                .items(items)
                .total(total)
                .page(safePage)
                .size(safeSize)
                .build();
    }

    @Transactional
    public AiChannelResponse createChannel(AiChannelCreateRequest request, Long actorId) {
        AiProviderPresetCatalog.ProviderPreset preset = AiProviderPresetCatalog
                .findByCode(request.getProviderCode())
                .orElseThrow(() -> new BusinessException(400, "未知厂商编码：" + request.getProviderCode()));
        String name = request.getName().trim();
        if (channelMapper.selectByName(name) != null) {
            throw new BusinessException(409, "渠道名称已存在，请换一个名称");
        }
        String channelType = firstNonBlank(request.getChannelType(), preset.getChannelType());
        String billingType = firstNonBlank(request.getBillingType(), preset.getBillingType());
        String usagePolicy = resolveUsagePolicy(preset, request.getPolicyEvidence());
        String baseUrl = normalizeBaseUrl(request.getBaseUrl());
        AiSecretCipher.EncryptedSecret secret = secretCipher.encrypt(request.getApiKey().trim(),
                preset.getCode(), baseUrl, 1);

        AiChannel channel = new AiChannel();
        channel.setProviderCode(preset.getCode());
        channel.setName(name);
        channel.setChannelType(channelType);
        channel.setBaseUrl(baseUrl);
        channel.setProtocol("OPENAI_CHAT");
        channel.setBillingType(billingType);
        channel.setUsagePolicy(usagePolicy);
        channel.setPolicyEvidence(trimToNull(request.getPolicyEvidence()));
        channel.setCredentialCiphertext(secret.getCiphertext());
        channel.setNonce(secret.getNonce());
        channel.setKeyVersion(1);
        channel.setKeyHint(secret.getKeyHint());
        channel.setEnabled(1);
        channel.setRevision(1);
        channel.setCreatedBy(actorId);
        try {
            channelMapper.insert(channel);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(409, "渠道名称已存在，请换一个名称");
        }
        audit(actorId, "CHANNEL_CREATE", null, "channel:" + channel.getId(),
                null, channelMeta(channel), "SUCCESS");
        return toChannelResponse(channelMapper.selectChannelById(channel.getId()));
    }

    @Transactional
    public AiChannelResponse patchChannel(Long channelId, AiChannelPatchRequest request, Long actorId) {
        AiChannel channel = requireChannel(channelId);
        if (!channel.getRevision().equals(request.getRevision())) {
            throw new BusinessException(409, "渠道配置已被其他管理员修改，请刷新后重试");
        }
        String name = request.getName() == null || request.getName().isBlank()
                ? channel.getName() : request.getName().trim();
        if (!name.equals(channel.getName())) {
            AiChannel sameName = channelMapper.selectByName(name);
            if (sameName != null && !sameName.getId().equals(channelId)) {
                throw new BusinessException(409, "渠道名称已存在，请换一个名称");
            }
        }
        int enabled = request.getEnabled() == null
                ? channel.getEnabled()
                : (request.getEnabled() ? 1 : 0);
        if (enabled == 0 && modelMapper.countBindingsByChannel(channelId) > 0) {
            throw new BusinessException(409, "该渠道下有模型正在被业务用途使用，禁止停用；请先切换绑定");
        }
        String before = channelMeta(channel);
        int updated;
        try {
            updated = channelMapper.updateNameAndEnabled(channelId, name, enabled, request.getRevision());
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(409, "渠道名称已存在，请换一个名称");
        }
        if (updated == 0) {
            throw new BusinessException(409, "渠道配置已被其他管理员修改，请刷新后重试");
        }
        AiChannel latest = channelMapper.selectChannelById(channelId);
        audit(actorId, "CHANNEL_UPDATE", null, "channel:" + channelId, before, channelMeta(latest), "SUCCESS");
        return toChannelResponse(latest);
    }

    /**
     * 轮换渠道：新增一条渠道版本（新 URL/Key），旧渠道与全部绑定保持不动。
     * 新版本必须重新探测通过后才能切换绑定。
     */
    @Transactional
    public AiChannelResponse rotateChannel(Long channelId, AiChannelRotateRequest request, Long actorId) {
        AiChannel old = requireChannel(channelId);
        if (!old.getRevision().equals(request.getRevision())) {
            throw new BusinessException(409, "渠道配置已被其他管理员修改，请刷新后重试");
        }
        String name = request.getName() == null || request.getName().isBlank()
                ? old.getName() + " 轮换 " + LocalDateTime.now().format(ROTATE_SUFFIX)
                : request.getName().trim();
        if (channelMapper.selectByName(name) != null) {
            throw new BusinessException(409, "渠道名称已存在，请换一个名称");
        }
        String baseUrl = normalizeBaseUrl(request.getBaseUrl());
        AiSecretCipher.EncryptedSecret secret = secretCipher.encrypt(request.getApiKey().trim(),
                old.getProviderCode(), baseUrl, 1);
        AiChannel channel = new AiChannel();
        channel.setProviderCode(old.getProviderCode());
        channel.setName(name);
        channel.setChannelType(old.getChannelType());
        channel.setBaseUrl(baseUrl);
        channel.setProtocol(old.getProtocol());
        channel.setBillingType(old.getBillingType());
        channel.setUsagePolicy(old.getUsagePolicy());
        channel.setPolicyEvidence(old.getPolicyEvidence());
        channel.setCredentialCiphertext(secret.getCiphertext());
        channel.setNonce(secret.getNonce());
        channel.setKeyVersion(1);
        channel.setKeyHint(secret.getKeyHint());
        channel.setEnabled(1);
        channel.setRevision(1);
        channel.setRotatedFromId(old.getId());
        channel.setCreatedBy(actorId);
        try {
            channelMapper.insert(channel);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(409, "渠道名称已存在，请换一个名称");
        }
        audit(actorId, "CHANNEL_ROTATE", null, "channel:" + channel.getId(),
                channelMeta(old), channelMeta(channel), "SUCCESS");
        return toChannelResponse(channelMapper.selectChannelById(channel.getId()));
    }

    // ── 模型目录 ──

    public AiCatalogResponse listModels(Long channelId, String q, int page, int size) {
        return catalogService.list(channelId, q, page, size);
    }

    @Transactional
    public AiCatalogResponse refreshModels(Long channelId, Long actorId) {
        AiCatalogResponse response = catalogService.refresh(channelId, actorId);
        audit(actorId, "CATALOG_REFRESH", null, "channel:" + channelId, null,
                "{\"refreshStatus\":\"" + response.getRefreshStatus() + "\"}", "SUCCESS");
        return response;
    }

    @Transactional
    public AiModelResponse addModel(Long channelId, AiManualModelRequest request, Long actorId) {
        AiModelResponse model = catalogService.addManual(channelId, request.getModelId(),
                request.getDisplayName(), actorId);
        audit(actorId, "MODEL_ADD", null, "model:" + model.getId(),
                null, "{\"modelId\":\"" + model.getModelId() + "\",\"source\":\"MANUAL\"}", "SUCCESS");
        return model;
    }

    @Transactional
    public AiModelResponse patchModel(Long modelId, boolean enabled, Long actorId) {
        AiModel model = modelMapper.selectModelById(modelId);
        if (model == null) {
            throw new BusinessException(404, "模型不存在");
        }
        if (!enabled && modelMapper.countBindings(modelId) > 0) {
            throw new BusinessException(409, "该模型正在被业务用途使用，禁止停用；请先切换绑定");
        }
        modelMapper.updateEnabled(modelId, enabled ? 1 : 0);
        audit(actorId, "MODEL_PATCH", null, "model:" + modelId,
                "{\"enabled\":" + (model.getEnabled() != null && model.getEnabled() == 1) + "}",
                "{\"enabled\":" + enabled + "}", "SUCCESS");
        return catalogService.toModelResponse(modelMapper.selectModelById(modelId));
    }

    public AiProbeResponse probeModel(Long modelId, AiPurpose purpose, Long actorId) {
        AiProbeResponse response = probeService.probe(modelId, purpose, actorId);
        audit(actorId, "PROBE", purpose.getCode(), "model:" + modelId, null,
                "{\"probeId\":" + response.getId() + ",\"status\":\"" + response.getStatus() + "\"}", "SUCCESS");
        return response;
    }

    // ── 用途绑定 ──

    public List<AiBindingResponse> listBindings() {
        List<AiBindingResponse> list = new ArrayList<>();
        for (AiPurpose purpose : AiPurpose.values()) {
            AiModelBinding binding = bindingMapper.selectByPurpose(purpose.getCode());
            list.add(toBindingResponse(purpose, binding));
        }
        return list;
    }

    @Transactional
    public AiBindingResponse putBinding(AiPurpose purpose, AiBindingRequest request, Long actorId) {
        AiModel model = modelMapper.selectModelById(request.getModelRecordId());
        if (model == null) {
            throw new BusinessException(404, "模型不存在");
        }
        AiChannel channel = channelMapper.selectChannelById(model.getChannelId());
        if (channel == null) {
            throw new BusinessException(404, "模型所属渠道不存在");
        }
        assertChannelUsable(channel, model);
        AiModelProbe probe = probeService.requireValidProbe(request.getProbeId(), model.getId(), model, channel, purpose);

        AiModelBinding currentBinding = bindingMapper.selectByPurpose(purpose.getCode());
        AiBindingResponse before = toBindingResponse(purpose, currentBinding);
        ensureBindingRow(purpose, actorId, currentBinding);
        int updated = bindingMapper.casUpdate(purpose.getCode(), model.getId(), request.getRevision(), actorId);
        if (updated == 0) {
            audit(actorId, "BINDING_ACTIVATE", purpose.getCode(), "model:" + model.getId(),
                    toJson(before), null, "FAILED");
            throw new BusinessException(409, "配置已被其他管理员修改，请刷新后重试");
        }
        AiBindingResponse after = toBindingResponse(purpose, bindingMapper.selectByPurpose(purpose.getCode()));
        audit(actorId, "BINDING_ACTIVATE", purpose.getCode(), "model:" + model.getId(),
                toJson(before), toJson(after), "SUCCESS");
        log.info("AI 用途绑定已切换。purpose={}, channel={}, model={}, probeId={}",
                purpose.getCode(), channel.getId(), model.getModelId(), probe.getId());
        return after;
    }

    /**
     * 恢复：auditId 非空 → 回到该用途历史上某次配置并重新校验；为空 → 明确回到 legacy。
     */
    @Transactional
    public AiBindingResponse restoreBinding(AiPurpose purpose, AiBindingRestoreRequest request, Long actorId) {
        AiModelBinding currentBinding = bindingMapper.selectByPurpose(purpose.getCode());
        AiBindingResponse before = toBindingResponse(purpose, currentBinding);
        ensureBindingRow(purpose, actorId, currentBinding);
        Long targetModelId = null;
        AiModel model = null;
        AiChannel channel = null;
        if (request.getAuditId() != null) {
            AiModelAudit audit = auditMapper.selectAuditById(request.getAuditId());
            if (audit == null) {
                throw new BusinessException(404, "历史记录不存在");
            }
            if (!purpose.getCode().equals(audit.getPurpose())) {
                throw new BusinessException(400, "历史记录不属于该业务用途，禁止跨用途恢复");
            }
            targetModelId = extractModelRecordId(audit);
            if (targetModelId == null) {
                throw new BusinessException(409, "该历史记录没有可恢复的模型配置");
            }
            model = modelMapper.selectModelById(targetModelId);
            channel = model == null ? null : channelMapper.selectChannelById(model.getChannelId());
            if (model == null || channel == null) {
                throw new BusinessException(409, "历史配置对应的模型或渠道已不存在，无法恢复");
            }
            assertChannelUsable(channel, model);
            probeService.requireValidProbe(request.getProbeId(), model.getId(), model, channel, purpose);
        } else if (!legacyAiConfig.hasCredential(purpose)) {
            throw new BusinessException(409, "环境配置缺少该用途的密钥，无法恢复 legacy");
        }
        int updated = bindingMapper.casUpdate(purpose.getCode(), targetModelId, request.getRevision(), actorId);
        if (updated == 0) {
            audit(actorId, "BINDING_RESTORE", purpose.getCode(), "legacy", toJson(before), null, "FAILED");
            throw new BusinessException(409, "配置已被其他管理员修改，请刷新后重试");
        }
        AiBindingResponse after = toBindingResponse(purpose, bindingMapper.selectByPurpose(purpose.getCode()));
        audit(actorId, "BINDING_RESTORE", purpose.getCode(),
                targetModelId == null ? "legacy" : "model:" + targetModelId,
                toJson(before), toJson(after), "SUCCESS");
        return after;
    }

    // ── 操作记录 ──

    public AiPageResponse<AiAuditItemResponse> listAudit(String purpose, int page, int size) {
        String normalized = trimToNull(purpose);
        if (normalized != null) {
            AiPurpose.fromCode(normalized);
        }
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        long total = auditMapper.countPage(normalized);
        List<AiModelAudit> rows = auditMapper.selectPage(normalized, (safePage - 1) * safeSize, safeSize);
        List<AiAuditItemResponse> items = rows.stream().map(row -> AiAuditItemResponse.builder()
                .id(row.getId())
                .actorId(row.getActorId())
                .action(row.getAction())
                .purpose(row.getPurpose())
                .target(row.getTarget())
                .before(row.getBeforeJson())
                .after(row.getAfterJson())
                .result(row.getResult())
                .createdAt(AiTimeFormat.iso(row.getCreatedAt()))
                .build()).toList();
        return AiPageResponse.<AiAuditItemResponse>builder()
                .items(items)
                .total(total)
                .page(safePage)
                .size(safeSize)
                .build();
    }

    // ── 内部工具 ──

    private void assertChannelUsable(AiChannel channel, AiModel model) {
        if (!AiUsagePolicies.allowsBusinessUse(channel.getUsagePolicy())) {
            throw new BusinessException(403,
                    "该渠道用途授权为 " + channel.getUsagePolicy() + "，禁止业务激活");
        }
        if (channel.getEnabled() == null || channel.getEnabled() != 1) {
            throw new BusinessException(409, "渠道已停用，不能激活绑定");
        }
        if (model.getEnabled() == null || model.getEnabled() != 1) {
            throw new BusinessException(409, "模型已停用，不能激活绑定");
        }
    }

    private void ensureBindingRow(AiPurpose purpose, Long actorId, AiModelBinding current) {
        if (current != null) {
            return;
        }
        bindingMapper.insertIfAbsent(purpose.getCode(), null, actorId);
    }

    private Long extractModelRecordId(AiModelAudit audit) {
        String json = audit.getAfterJson();
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            Map<?, ?> map = objectMapper.readValue(json, Map.class);
            Object value = map.get("modelRecordId");
            if (value instanceof Number number) {
                return number.longValue();
            }
            if (value != null) {
                return Long.parseLong(value.toString());
            }
            return null;
        } catch (Exception ex) {
            return null;
        }
    }

    private String resolveUsagePolicy(AiProviderPresetCatalog.ProviderPreset preset, String policyEvidence) {
        if (AiUsagePolicies.RESTRICTED.equals(preset.getUsagePolicy())) {
            return AiUsagePolicies.RESTRICTED;
        }
        if (AiUsagePolicies.UNKNOWN.equals(preset.getUsagePolicy())) {
            // 自定义/中转：必须提供用途与隐私依据才允许激活；套餐未知授权一律阻断
            boolean custom = AiChannelTypes.CUSTOM.equals(preset.getChannelType());
            return custom && policyEvidence != null && !policyEvidence.isBlank()
                    ? AiUsagePolicies.ALLOWED : AiUsagePolicies.UNKNOWN;
        }
        return AiUsagePolicies.ALLOWED;
    }

    private String normalizeBaseUrl(String baseUrl) {
        String trimmed = baseUrl == null ? "" : baseUrl.trim();
        urlGuard.assertAllowed(trimmed);
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private AiChannel requireChannel(Long channelId) {
        AiChannel channel = channelId == null ? null : channelMapper.selectChannelById(channelId);
        if (channel == null) {
            throw new BusinessException(404, "渠道不存在");
        }
        return channel;
    }

    private AiChannelResponse toChannelResponse(AiChannel channel) {
        boolean hasKey = channel.getCredentialCiphertext() != null && !channel.getCredentialCiphertext().isBlank();
        return AiChannelResponse.builder()
                .id(channel.getId())
                .providerCode(channel.getProviderCode())
                .name(channel.getName())
                .channelType(channel.getChannelType())
                .baseUrl(channel.getBaseUrl())
                .protocol(channel.getProtocol())
                .billingType(channel.getBillingType())
                .usagePolicy(channel.getUsagePolicy())
                .policyEvidence(channel.getPolicyEvidence())
                .hasKey(hasKey)
                .keyHint(channel.getKeyHint())
                .enabled(channel.getEnabled() != null && channel.getEnabled() == 1)
                .revision(channel.getRevision())
                .lastSuccessAt(AiTimeFormat.iso(channel.getCatalogLastSuccessAt()))
                .lastAttemptAt(AiTimeFormat.iso(channel.getCatalogLastAttemptAt()))
                .createdAt(AiTimeFormat.iso(channel.getCreatedAt()))
                .updatedAt(AiTimeFormat.iso(channel.getUpdatedAt()))
                .build();
    }

    private AiBindingResponse toBindingResponse(AiPurpose purpose, AiModelBinding binding) {
        if (binding == null || binding.getModelRecordId() == null) {
            return AiBindingResponse.builder()
                    .purpose(purpose.getCode())
                    .purposeLabel(purpose.getLabel())
                    .source(AiModelSnapshot.SOURCE_LEGACY)
                    .modelRecordId(null)
                    .channelId(null)
                    .channelName(legacyAiConfig.legacyChannelName(purpose))
                    .modelId(legacyAiConfig.legacyModelName(purpose))
                    .revision(binding == null ? 0 : binding.getRevision())
                    .updatedAt(binding == null ? null : AiTimeFormat.iso(binding.getUpdatedAt()))
                    .build();
        }
        AiModel model = modelMapper.selectModelById(binding.getModelRecordId());
        AiChannel channel = model == null ? null : channelMapper.selectChannelById(model.getChannelId());
        return AiBindingResponse.builder()
                .purpose(purpose.getCode())
                .purposeLabel(purpose.getLabel())
                .source(AiModelSnapshot.SOURCE_MANAGED)
                .modelRecordId(binding.getModelRecordId())
                .channelId(channel == null ? null : channel.getId())
                .channelName(channel == null ? "（渠道缺失）" : channel.getName())
                .modelId(model == null ? "（模型缺失）" : model.getModelId())
                .revision(binding.getRevision())
                .updatedAt(AiTimeFormat.iso(binding.getUpdatedAt()))
                .build();
    }

    private String channelMeta(AiChannel channel) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("channelId", channel.getId());
        meta.put("name", channel.getName());
        meta.put("providerCode", channel.getProviderCode());
        meta.put("baseUrl", channel.getBaseUrl());
        meta.put("revision", channel.getRevision());
        meta.put("enabled", channel.getEnabled());
        meta.put("usagePolicy", channel.getUsagePolicy());
        return toJson(meta);
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            String json = value instanceof String string ? string : objectMapper.writeValueAsString(value);
            return json.length() <= 2000 ? json : json.substring(0, 2000);
        } catch (Exception ex) {
            return null;
        }
    }

    private void audit(Long actorId, String action, String purpose, String target,
                       String before, String after, String result) {
        try {
            AiModelAudit audit = new AiModelAudit();
            audit.setActorId(actorId);
            audit.setAction(action);
            audit.setPurpose(purpose);
            audit.setTarget(target == null ? "" : (target.length() > 200 ? target.substring(0, 200) : target));
            audit.setBeforeJson(before);
            audit.setAfterJson(after);
            audit.setResult(result);
            auditMapper.insert(audit);
        } catch (Exception ex) {
            // 审计失败不回滚业务，但要留痕；不打印正文
            log.error("AI 模型管理审计写入失败。action={}, errorClass={}", action, ex.getClass().getName());
        }
    }

    private String firstNonBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
