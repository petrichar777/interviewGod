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
import com.interviewmaster.backend.model.dto.request.AiModelPatchRequest;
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
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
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
 *   <li>用途授权未知或受限的渠道禁止测试与激活；渠道类型/计费/用途许可由预设决定，
 *       官方模板域名与路径不可被改为其他域或套餐路径；</li>
 *   <li>使用中的渠道/模型禁止停用，避免把线上业务直接打断；</li>
 *   <li>后台总开关关闭时后台绑定不生效，禁止变更并明确返回预配置状态；</li>
 *   <li>绑定激活/恢复与渠道、模型启停按固定锁顺序（绑定→渠道→模型）串行校验，
 *       避免并发产生「已绑定但已停用」的不一致状态。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiModelAdminService {

    private static final DateTimeFormatter ROTATE_SUFFIX = DateTimeFormatter.ofPattern("yyyyMMddHHmm");

    private static final String RESERVED_PLAN_PATH = "/api/plan/";

    private final AiChannelMapper channelMapper;

    private final AiModelMapper modelMapper;

    private final AiModelBindingMapper bindingMapper;

    private final AiModelAuditMapper auditMapper;

    private final AiCatalogService catalogService;

    private final AiProbeService probeService;

    private final AiSecretCipher secretCipher;

    private final AiOutboundUrlGuard urlGuard;

    private final LegacyAiConfig legacyAiConfig;

    private final AiConfigProperties properties;

    private final ObjectMapper objectMapper;

    /** 失败审计独立事务写入器（REQUIRES_NEW），避免外层回滚吞掉失败记录 */
    private final AiModelAuditWriter auditWriter;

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
        validateClassificationNotOverridden(preset, request.getChannelType(), request.getBillingType());
        String channelType = preset.getChannelType();
        String billingType = preset.getBillingType();
        String usagePolicy = resolveUsagePolicy(preset, request.getPolicyEvidence(),
                AiChannelTypes.CUSTOM.equals(preset.getChannelType()));
        String baseUrl = validateBaseUrlForPreset(preset, request.getBaseUrl());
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
        AiChannel channel = channelMapper.selectChannelByIdForUpdate(channelId);
        if (channel == null) {
            throw new BusinessException(404, "渠道不存在");
        }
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
     * 新版本必须按预设重新校验域名/模板与用途许可，并重新探测通过后才能切换绑定。
     */
    @Transactional
    public AiChannelResponse rotateChannel(Long channelId, AiChannelRotateRequest request, Long actorId) {
        AiChannel old = requireChannel(channelId);
        if (!old.getRevision().equals(request.getRevision())) {
            throw new BusinessException(409, "渠道配置已被其他管理员修改，请刷新后重试");
        }
        AiProviderPresetCatalog.ProviderPreset preset = AiProviderPresetCatalog
                .findByCode(old.getProviderCode())
                .orElseThrow(() -> new BusinessException(400, "渠道厂商预设不存在：" + old.getProviderCode()));
        String name = request.getName() == null || request.getName().isBlank()
                ? old.getName() + " 轮换 " + LocalDateTime.now().format(ROTATE_SUFFIX)
                : request.getName().trim();
        if (channelMapper.selectByName(name) != null) {
            throw new BusinessException(409, "渠道名称已存在，请换一个名称");
        }
        String baseUrl = validateBaseUrlForPreset(preset, request.getBaseUrl());
        boolean custom = AiChannelTypes.CUSTOM.equals(preset.getChannelType());
        String evidence = trimToNull(request.getPolicyEvidence());
        if (custom && evidence == null && sameHost(old.getBaseUrl(), baseUrl)) {
            // 仅在同一域名下轮换 Key/URL 时可沿用旧依据；换域必须重新确认用途与隐私条款
            evidence = trimToNull(old.getPolicyEvidence());
        }
        String usagePolicy = resolveUsagePolicy(preset, evidence, custom);
        AiSecretCipher.EncryptedSecret secret = secretCipher.encrypt(request.getApiKey().trim(),
                preset.getCode(), baseUrl, 1);
        AiChannel channel = new AiChannel();
        channel.setProviderCode(preset.getCode());
        channel.setName(name);
        channel.setChannelType(preset.getChannelType());
        channel.setBaseUrl(baseUrl);
        channel.setProtocol("OPENAI_CHAT");
        channel.setBillingType(preset.getBillingType());
        channel.setUsagePolicy(usagePolicy);
        channel.setPolicyEvidence(evidence);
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
                request.getDisplayName(), request.getContextTokens(), request.getMaxOutputTokens(),
                request.getMetadataEvidence(), actorId);
        audit(actorId, "MODEL_ADD", null, "model:" + model.getId(),
                null, modelMetaJson(model), "SUCCESS");
        return model;
    }

    /**
     * 模型启停 / 维护带官方依据的预算元数据。
     * streaming/jsonMode 不允许手工填 true，只能来自目录元数据或探测证据。
     */
    @Transactional
    public AiModelResponse patchModel(Long modelId, AiModelPatchRequest request, Long actorId) {
        AiModel model = modelMapper.selectModelByIdForUpdate(modelId);
        if (model == null) {
            throw new BusinessException(404, "模型不存在");
        }
        boolean hasEnabled = request.getEnabled() != null;
        boolean hasMeta = request.getContextTokens() != null || request.getMaxOutputTokens() != null;
        if (!hasEnabled && !hasMeta) {
            throw new BusinessException(400, "至少提供 enabled 或预算元数据之一");
        }
        String before = modelMetaJson(model);
        if (hasEnabled) {
            boolean enabled = request.getEnabled();
            if (!enabled && modelMapper.countBindings(modelId) > 0) {
                throw new BusinessException(409, "该模型正在被业务用途使用，禁止停用；请先切换绑定");
            }
            modelMapper.updateEnabled(modelId, enabled ? 1 : 0);
        }
        if (hasMeta) {
            Integer newContext = request.getContextTokens() != null
                    ? request.getContextTokens() : model.getContextTokens();
            Integer newMaxOutput = request.getMaxOutputTokens() != null
                    ? request.getMaxOutputTokens() : model.getMaxOutputTokens();
            String evidence = trimToNull(request.getMetadataEvidence());
            boolean changed = !Objects.equals(newContext, model.getContextTokens())
                    || !Objects.equals(newMaxOutput, model.getMaxOutputTokens());
            if (evidence == null) {
                if (changed || trimToNull(model.getMetadataEvidence()) == null) {
                    throw new BusinessException(400, "维护输出/上下文预算必须提供官方依据（metadataEvidence）");
                }
                evidence = model.getMetadataEvidence();
            }
            AiCatalogService.validateBudgetMetadata(newContext, newMaxOutput, evidence);
            modelMapper.updateMetadata(modelId, request.getContextTokens(), request.getMaxOutputTokens(),
                    evidence.trim());
        }
        AiModel latest = modelMapper.selectModelById(modelId);
        audit(actorId, "MODEL_PATCH", null, "model:" + modelId, before, modelMetaJson(latest), "SUCCESS");
        return catalogService.toModelResponse(latest);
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
        assertConfigWritable();
        ensureBindingRow(purpose, actorId, bindingMapper.selectByPurpose(purpose.getCode()));
        // 固定锁顺序：绑定行 → 渠道行 → 模型行，再基于最新状态校验
        AiModelBinding lockedBinding = bindingMapper.selectByPurposeForUpdate(purpose.getCode());
        if (lockedBinding == null) {
            throw new BusinessException(409, "用途绑定行创建失败，请重试");
        }
        AiBindingResponse before = toBindingResponse(purpose, lockedBinding);
        AiModel refModel = modelMapper.selectModelById(request.getModelRecordId());
        if (refModel == null) {
            throw new BusinessException(404, "模型不存在");
        }
        AiChannel channel = channelMapper.selectChannelByIdForUpdate(refModel.getChannelId());
        if (channel == null) {
            throw new BusinessException(404, "模型所属渠道不存在");
        }
        AiModel model = modelMapper.selectModelByIdForUpdate(request.getModelRecordId());
        if (model == null || !Objects.equals(model.getChannelId(), channel.getId())) {
            throw new BusinessException(404, "模型不存在或所属渠道已变化");
        }
        assertChannelUsable(channel, model, purpose);
        AiModelProbe probe = probeService.requireValidProbe(request.getProbeId(), model.getId(), model, channel, purpose);

        int updated = bindingMapper.casUpdate(purpose.getCode(), model.getId(), request.getRevision(), actorId);
        if (updated == 0) {
            auditFailure(actorId, "BINDING_ACTIVATE", purpose.getCode(), "model:" + model.getId(),
                    toJson(before), null);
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
        assertConfigWritable();
        ensureBindingRow(purpose, actorId, bindingMapper.selectByPurpose(purpose.getCode()));
        AiModelBinding lockedBinding = bindingMapper.selectByPurposeForUpdate(purpose.getCode());
        if (lockedBinding == null) {
            throw new BusinessException(409, "用途绑定行创建失败，请重试");
        }
        AiBindingResponse before = toBindingResponse(purpose, lockedBinding);
        Long targetModelId = null;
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
            AiModel refModel = modelMapper.selectModelById(targetModelId);
            if (refModel == null) {
                throw new BusinessException(409, "历史配置对应的模型不存在，无法恢复");
            }
            // 与 putBinding 相同的锁顺序：先渠道后模型
            AiChannel channel = channelMapper.selectChannelByIdForUpdate(refModel.getChannelId());
            AiModel model = modelMapper.selectModelByIdForUpdate(targetModelId);
            if (channel == null || model == null) {
                throw new BusinessException(409, "历史配置对应的模型或渠道已不存在，无法恢复");
            }
            assertChannelUsable(channel, model, purpose);
            probeService.requireValidProbe(request.getProbeId(), model.getId(), model, channel, purpose);
        } else {
            if (!legacyAiConfig.hasCredential(purpose)) {
                throw new BusinessException(409, "环境配置缺少该用途的密钥，无法恢复 legacy");
            }
            // RV-04：恢复前真实验证环境配置 Key/模型可用；失败不改变当前绑定
            try {
                probeService.validateLegacyUsable(purpose, legacyAiConfig.endpoint(purpose));
            } catch (BusinessException ex) {
                auditFailure(actorId, "BINDING_RESTORE", purpose.getCode(), "legacy",
                        toJson(before), null);
                throw ex;
            }
        }
        int updated = bindingMapper.casUpdate(purpose.getCode(), targetModelId, request.getRevision(), actorId);
        if (updated == 0) {
            auditFailure(actorId, "BINDING_RESTORE", purpose.getCode(), "legacy", toJson(before), null);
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

    private void assertConfigWritable() {
        if (!properties.isEnabled()) {
            throw new BusinessException(409,
                    "AI 后台配置总开关（ai.config.enabled）已关闭，绑定变更不会生效；"
                            + "请先完成迁移配置并开启开关后再操作");
        }
    }

    private void assertChannelUsable(AiChannel channel, AiModel model, AiPurpose purpose) {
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
        if ("MISSING".equals(model.getCatalogStatus())) {
            throw new BusinessException(409, "该模型不在当前渠道目录快照中，禁止新绑定；请先刷新目录或重新验证");
        }
        if (purpose.requiresStreaming() && !Boolean.TRUE.equals(model.getStreaming())) {
            throw new BusinessException(409, "该用途需要流式能力，请先通过用途探测验证流式支持");
        }
        if (purpose.requiresNativeJsonMode() && !Boolean.TRUE.equals(model.getJsonMode())) {
            throw new BusinessException(409, "该用途需要原生 JSON mode，请先通过用途探测验证");
        }
        if (purpose.requiresOutputBudget()) {
            Integer maxOutput = model.getMaxOutputTokens();
            if (maxOutput == null || maxOutput < AiProbeService.RESUME_MIN_OUTPUT_TOKENS
                    || trimToNull(model.getMetadataEvidence()) == null) {
                throw new BusinessException(409,
                        "该用途要求官方输出上限 ≥32768 且具备官方依据，当前模型预算未知或不足");
            }
            if (model.getContextTokens() != null && maxOutput > model.getContextTokens()) {
                throw new BusinessException(409, "模型输出上限大于上下文上限，元数据不一致");
            }
        }
    }

    /**
     * 校验请求不能自行覆盖预设的渠道类型/计费类型：避免把受限套餐/其他计费入口
     * 伪装成普通官方按量渠道继承许可。
     */
    private void validateClassificationNotOverridden(AiProviderPresetCatalog.ProviderPreset preset,
                                                      String channelType, String billingType) {
        if (trimToNull(channelType) != null
                && !preset.getChannelType().equalsIgnoreCase(channelType.trim())) {
            throw new BusinessException(400,
                    "渠道类型由预设厂商决定（" + preset.getChannelType() + "），不可自行指定");
        }
        if (trimToNull(billingType) != null
                && !preset.getBillingType().equalsIgnoreCase(billingType.trim())) {
            throw new BusinessException(400,
                    "计费类型由预设厂商决定（" + preset.getBillingType() + "），不可自行指定");
        }
    }

    /**
     * 校验并规范 Base URL：
     * - 普通预设：必须位于官方模板域名及路径前缀下，禁止借用其他厂商域名或套餐路径；
     * - 自定义：必须由运维加入 custom-domain-allowlist。
     */
    private String validateBaseUrlForPreset(AiProviderPresetCatalog.ProviderPreset preset, String rawBaseUrl) {
        String trimmed = rawBaseUrl == null ? "" : rawBaseUrl.trim();
        if (AiChannelTypes.CUSTOM.equals(preset.getChannelType())) {
            urlGuard.assertCustomAllowed(trimmed);
            return stripTrailingSlash(trimmed);
        }
        urlGuard.assertAllowed(trimmed);
        String normalized = stripTrailingSlash(trimmed);
        String template = preset.getBaseUrlTemplate();
        if (template == null || template.isBlank()) {
            throw new BusinessException(400, "该预设缺少官方 Base URL 模板，不能创建渠道");
        }
        String normalizedTemplate = stripTrailingSlash(template.trim());
        String lowerUrl = normalized.toLowerCase(Locale.ROOT);
        String lowerTemplate = normalizedTemplate.toLowerCase(Locale.ROOT);
        if (!lowerUrl.equals(lowerTemplate) && !lowerUrl.startsWith(lowerTemplate + "/")) {
            throw new BusinessException(400,
                    "该厂商渠道 Base URL 必须位于官方模板下：" + normalizedTemplate);
        }
        if (!AiChannelTypes.PLAN.equals(preset.getChannelType())
                && lowerUrl.contains(RESERVED_PLAN_PATH)) {
            throw new BusinessException(400, "普通按量渠道不允许使用套餐专用路径");
        }
        return normalized;
    }

    private String resolveUsagePolicy(AiProviderPresetCatalog.ProviderPreset preset, String policyEvidence,
                                      boolean custom) {
        if (AiUsagePolicies.RESTRICTED.equals(preset.getUsagePolicy())) {
            return AiUsagePolicies.RESTRICTED;
        }
        if (AiUsagePolicies.UNKNOWN.equals(preset.getUsagePolicy())) {
            // 自定义/中转：必须提供用途与隐私依据才允许激活；套餐未知授权一律阻断
            return custom && trimToNull(policyEvidence) != null
                    ? AiUsagePolicies.ALLOWED : AiUsagePolicies.UNKNOWN;
        }
        return AiUsagePolicies.ALLOWED;
    }

    private boolean sameHost(String oldBaseUrl, String newBaseUrl) {
        try {
            return urlGuard.normalize(oldBaseUrl).equalsIgnoreCase(urlGuard.normalize(newBaseUrl));
        } catch (BusinessException ex) {
            return false;
        }
    }

    private String stripTrailingSlash(String url) {
        String result = url;
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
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
        boolean configEnabled = properties.isEnabled();
        if (binding == null || binding.getModelRecordId() == null) {
            return AiBindingResponse.builder()
                    .purpose(purpose.getCode())
                    .purposeLabel(purpose.getLabel())
                    .source(AiModelSnapshot.SOURCE_LEGACY)
                    .effectiveSource(AiModelSnapshot.SOURCE_LEGACY)
                    .configEnabled(configEnabled)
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
                .effectiveSource(configEnabled ? AiModelSnapshot.SOURCE_MANAGED : AiModelSnapshot.SOURCE_LEGACY)
                .configEnabled(configEnabled)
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
        meta.put("channelType", channel.getChannelType());
        meta.put("billingType", channel.getBillingType());
        meta.put("usagePolicy", channel.getUsagePolicy());
        return toJson(meta);
    }

    private String modelMetaJson(AiModelResponse model) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("modelRecordId", model.getId());
        meta.put("modelId", model.getModelId());
        meta.put("enabled", model.isEnabled());
        meta.put("contextTokens", model.getContextTokens());
        meta.put("maxOutputTokens", model.getMaxOutputTokens());
        meta.put("metadataEvidence", model.getMetadataEvidence());
        meta.put("streaming", model.getStreaming());
        meta.put("jsonMode", model.getJsonMode());
        return toJson(meta);
    }

    private String modelMetaJson(AiModel model) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("modelRecordId", model.getId());
        meta.put("modelId", model.getModelId());
        meta.put("enabled", model.getEnabled() != null && model.getEnabled() == 1);
        meta.put("contextTokens", model.getContextTokens());
        meta.put("maxOutputTokens", model.getMaxOutputTokens());
        meta.put("metadataEvidence", model.getMetadataEvidence());
        meta.put("streaming", model.getStreaming());
        meta.put("jsonMode", model.getJsonMode());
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

    private void auditFailure(Long actorId, String action, String purpose, String target,
                              String before, String after) {
        auditWriter.writeFailure(actorId, action, purpose, target, before, after);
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

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
