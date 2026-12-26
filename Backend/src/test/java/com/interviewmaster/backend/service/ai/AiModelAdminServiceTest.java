package com.interviewmaster.backend.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import com.interviewmaster.backend.model.dto.request.AiModelPatchRequest;
import com.interviewmaster.backend.model.dto.response.AiBindingResponse;
import com.interviewmaster.backend.model.dto.response.AiChannelResponse;
import com.interviewmaster.backend.model.entity.AiChannel;
import com.interviewmaster.backend.model.entity.AiModel;
import com.interviewmaster.backend.model.entity.AiModelBinding;
import com.interviewmaster.backend.model.entity.AiModelProbe;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** 管理端行为：脱敏、usagePolicy 判定、模板约束、使用中禁停、锁顺序、CAS、开关生效状态 */
@ExtendWith(MockitoExtension.class)
class AiModelAdminServiceTest {

    @Mock
    private AiChannelMapper channelMapper;

    @Mock
    private AiModelMapper modelMapper;

    @Mock
    private AiModelBindingMapper bindingMapper;

    @Mock
    private AiModelAuditMapper auditMapper;

    @Mock
    private AiCatalogService catalogService;

    @Mock
    private AiProbeService probeService;

    @Mock
    private LegacyAiConfig legacyAiConfig;

    private AiConfigProperties properties;

    private AiSecretCipher cipher;

    private AiModelAdminService adminService;

    @BeforeEach
    void setUp() {
        properties = new AiConfigProperties();
        properties.setMasterKey(Base64.getEncoder().encodeToString(new byte[32]));
        properties.setEnabled(true);
        cipher = new AiSecretCipher(properties);
        AiOutboundUrlGuard guard = new AiOutboundUrlGuard(properties) {
            @Override
            public String assertAllowed(String baseUrl) {
                return "api.deepseek.com";
            }

            @Override
            public String assertCustomAllowed(String baseUrl) {
                return "gateway.example.com";
            }
        };
        adminService = newAdminService(guard);
    }

    private AiModelAdminService newAdminService(AiOutboundUrlGuard guard) {
        return new AiModelAdminService(channelMapper, modelMapper, bindingMapper, auditMapper,
                catalogService, probeService, cipher, guard, legacyAiConfig, properties, new ObjectMapper(),
                new AiModelAuditWriter(auditMapper));
    }

    private String defaultBaseUrl(String providerCode) {
        if (AiProviderPresetCatalog.CUSTOM_PROVIDER_CODE.equals(providerCode)) {
            return "https://gateway.example.com/v1";
        }
        return AiProviderPresetCatalog.findByCode(providerCode)
                .map(AiProviderPresetCatalog.ProviderPreset::getBaseUrlTemplate)
                .orElse("https://api.deepseek.com");
    }

    private AiChannelCreateRequest createRequest(String providerCode, String key, String evidence) {
        AiChannelCreateRequest request = new AiChannelCreateRequest();
        request.setProviderCode(providerCode);
        request.setName("主渠道");
        request.setBaseUrl(defaultBaseUrl(providerCode));
        request.setApiKey(key);
        request.setPolicyEvidence(evidence);
        return request;
    }

    private void stubInsertAndRead() {
        AtomicReference<AiChannel> stored = new AtomicReference<>();
        doAnswer(invocation -> {
            AiChannel channel = invocation.getArgument(0);
            channel.setId(7L);
            stored.set(channel);
            return 1;
        }).when(channelMapper).insert(any(AiChannel.class));
        lenient().when(channelMapper.selectChannelById(7L)).thenAnswer(invocation -> stored.get());
    }

    private AiModel modelWithCapabilities(Long id, Long channelId) {
        AiModel model = new AiModel();
        model.setId(id);
        model.setChannelId(channelId);
        model.setModelId("vendor-model-x");
        model.setEnabled(1);
        model.setCatalogStatus("PRESENT");
        model.setStreaming(Boolean.TRUE);
        model.setJsonMode(Boolean.TRUE);
        model.setContextTokens(65536);
        model.setMaxOutputTokens(32768);
        model.setMetadataEvidence("官方文档：输出上限 32768");
        return model;
    }

    private AiChannel usableChannel() {
        AiChannel channel = new AiChannel();
        channel.setId(3L);
        channel.setName("主渠道");
        channel.setProviderCode("deepseek");
        channel.setProtocol("OPENAI_CHAT");
        channel.setEnabled(1);
        channel.setRevision(4);
        channel.setUsagePolicy(AiUsagePolicies.ALLOWED);
        return channel;
    }

    @Test
    void create_channel_encrypts_key_and_returns_masked_metadata_only() {
        when(channelMapper.selectByName("主渠道")).thenReturn(null);
        stubInsertAndRead();

        AiChannelResponse response = adminService.createChannel(
                createRequest("deepseek", "sk-real-key-1234", null), 1L);

        assertTrue(response.isHasKey());
        assertEquals("****1234", response.getKeyHint());
        assertFalse(response.getBaseUrl().endsWith("/"));
        assertEquals(AiUsagePolicies.ALLOWED, response.getUsagePolicy());
        verify(auditMapper).insert(any(com.interviewmaster.backend.model.entity.AiModelAudit.class));
    }

    @Test
    void custom_channel_without_policy_evidence_stays_unknown() {
        when(channelMapper.selectByName("主渠道")).thenReturn(null);
        stubInsertAndRead();

        AiChannelResponse response = adminService.createChannel(
                createRequest("custom", "sk-real-key-1234", null), 1L);

        assertEquals(AiUsagePolicies.UNKNOWN, response.getUsagePolicy());
    }

    @Test
    void custom_channel_with_evidence_is_allowed() {
        when(channelMapper.selectByName("主渠道")).thenReturn(null);
        stubInsertAndRead();

        AiChannelResponse response = adminService.createChannel(
                createRequest("custom", "sk-real-key-1234", "已确认对外业务用途与隐私条款"), 1L);

        assertEquals(AiUsagePolicies.ALLOWED, response.getUsagePolicy());
    }

    @Test
    void plan_channel_is_restricted_and_cannot_be_activated() {
        when(channelMapper.selectByName("主渠道")).thenReturn(null);
        stubInsertAndRead();

        AiChannelResponse response = adminService.createChannel(
                createRequest("ark_agent_plan", "sk-plan-key-9999", "个人版"), 1L);

        assertEquals(AiUsagePolicies.RESTRICTED, response.getUsagePolicy());
        assertEquals("SUBSCRIPTION", response.getBillingType());
        assertEquals(AiChannelTypes.PLAN, response.getChannelType());
    }

    @Test
    void create_rejects_request_overriding_channel_type_or_billing_type() {
        AiChannelCreateRequest typeOverride = createRequest("deepseek", "sk-key", null);
        typeOverride.setChannelType(AiChannelTypes.PLAN);
        BusinessException typeEx = assertThrows(BusinessException.class,
                () -> adminService.createChannel(typeOverride, 1L));
        assertEquals(400, typeEx.getCode());

        AiChannelCreateRequest billingOverride = createRequest("ark_agent_plan", "sk-key", null);
        billingOverride.setBillingType("PAYG");
        BusinessException billingEx = assertThrows(BusinessException.class,
                () -> adminService.createChannel(billingOverride, 1L));
        assertEquals(400, billingEx.getCode());
        verify(channelMapper, never()).insert(any(AiChannel.class));
    }

    @Test
    void official_preset_rejects_other_allowed_host_or_reserved_plan_path() {
        AiChannelCreateRequest request = createRequest("deepseek", "sk-key", null);
        request.setBaseUrl("https://ark.cn-beijing.volces.com/api/plan/v3");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.createChannel(request, 1L));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("官方模板"));
        verify(channelMapper, never()).insert(any(AiChannel.class));
    }

    @Test
    void custom_channel_must_be_in_custom_domain_allowlist() {
        AiOutboundUrlGuard strictGuard = new AiOutboundUrlGuard(properties) {
            @Override
            public String assertAllowed(String baseUrl) {
                return "api.deepseek.com";
            }

            @Override
            public String assertCustomAllowed(String baseUrl) {
                throw new BusinessException(400, "自定义渠道域名未在 custom-domain-allowlist 中授权");
            }
        };
        AiModelAdminService strictService = newAdminService(strictGuard);
        when(channelMapper.selectByName("主渠道")).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> strictService.createChannel(createRequest("custom", "sk-key", "已确认用途"), 1L));
        assertEquals(400, ex.getCode());
        verify(channelMapper, never()).insert(any(AiChannel.class));
    }

    @Test
    void cannot_disable_channel_in_use() {
        AiChannel channel = new AiChannel();
        channel.setId(3L);
        channel.setName("主渠道");
        channel.setEnabled(1);
        channel.setRevision(2);
        when(channelMapper.selectChannelByIdForUpdate(3L)).thenReturn(channel);
        when(modelMapper.countBindingsByChannel(3L)).thenReturn(1L);

        AiChannelPatchRequest request = new AiChannelPatchRequest();
        request.setEnabled(false);
        request.setRevision(2);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.patchChannel(3L, request, 1L));
        assertEquals(409, ex.getCode());
        verify(channelMapper, never()).updateNameAndEnabled(any(), anyString(), anyInt(), anyInt());
    }

    @Test
    void cannot_disable_model_in_use() {
        AiModel model = new AiModel();
        model.setId(4L);
        model.setEnabled(1);
        when(modelMapper.selectModelByIdForUpdate(4L)).thenReturn(model);
        when(modelMapper.countBindings(4L)).thenReturn(1L);
        AiModelPatchRequest request = new AiModelPatchRequest();
        request.setEnabled(false);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.patchModel(4L, request, 1L));
        assertEquals(409, ex.getCode());
        verify(modelMapper, never()).updateEnabled(any(), anyInt());
    }

    @Test
    void binding_activation_requires_matching_probe_and_cas() {
        AiModel model = modelWithCapabilities(9L, 3L);
        when(modelMapper.selectModelById(9L)).thenReturn(model);
        when(modelMapper.selectModelByIdForUpdate(9L)).thenReturn(model);

        AiChannel channel = usableChannel();
        when(channelMapper.selectChannelByIdForUpdate(3L)).thenReturn(channel);
        lenient().when(channelMapper.selectChannelById(3L)).thenReturn(channel);

        AiModelProbe probe = new AiModelProbe();
        probe.setId(11L);
        when(probeService.requireValidProbe(11L, 9L, model, channel, AiPurpose.RESUME)).thenReturn(probe);

        AiModelBinding legacyBinding = new AiModelBinding();
        legacyBinding.setPurpose("RESUME");
        legacyBinding.setRevision(2);
        AiModelBinding activated = managedBinding(9L, 3L);
        when(bindingMapper.selectByPurpose("RESUME")).thenReturn(legacyBinding, activated);
        when(bindingMapper.selectByPurposeForUpdate("RESUME")).thenReturn(legacyBinding);
        when(bindingMapper.casUpdate("RESUME", 9L, Integer.valueOf(2), 1L)).thenReturn(1);

        AiBindingRequest request = new AiBindingRequest();
        request.setModelRecordId(9L);
        request.setProbeId(11L);
        request.setRevision(2);

        AiBindingResponse response = adminService.putBinding(AiPurpose.RESUME, request, 1L);
        assertEquals(AiModelSnapshot.SOURCE_MANAGED, response.getSource());
        assertEquals(AiModelSnapshot.SOURCE_MANAGED, response.getEffectiveSource());
        assertTrue(response.isConfigEnabled());
        assertEquals("vendor-model-x", response.getModelId());
        verify(auditMapper).insert(any(com.interviewmaster.backend.model.entity.AiModelAudit.class));

        // 固定锁顺序：绑定行 → 渠道行 → 模型行
        InOrder order = inOrder(bindingMapper, channelMapper, modelMapper);
        order.verify(bindingMapper).selectByPurposeForUpdate("RESUME");
        order.verify(channelMapper).selectChannelByIdForUpdate(3L);
        order.verify(modelMapper).selectModelByIdForUpdate(9L);
    }

    @Test
    void binding_rejects_model_without_verified_streaming_capability() {
        AiModel model = modelWithCapabilities(9L, 3L);
        model.setStreaming(null);
        when(modelMapper.selectModelById(9L)).thenReturn(model);
        when(modelMapper.selectModelByIdForUpdate(9L)).thenReturn(model);
        when(channelMapper.selectChannelByIdForUpdate(3L)).thenReturn(usableChannel());
        AiModelBinding current = new AiModelBinding();
        current.setPurpose("INTERVIEW");
        current.setRevision(1);
        when(bindingMapper.selectByPurpose("INTERVIEW")).thenReturn(current);
        when(bindingMapper.selectByPurposeForUpdate("INTERVIEW")).thenReturn(current);

        AiBindingRequest request = new AiBindingRequest();
        request.setModelRecordId(9L);
        request.setProbeId(11L);
        request.setRevision(1);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.putBinding(AiPurpose.INTERVIEW, request, 1L));
        assertEquals(409, ex.getCode());
        assertTrue(ex.getMessage().contains("流式"));
        verify(probeService, never()).requireValidProbe(any(), any(), any(), any(), any());
    }

    @Test
    void concurrent_binding_update_returns_conflict() {
        AiModel model = modelWithCapabilities(9L, 3L);
        when(modelMapper.selectModelById(9L)).thenReturn(model);
        when(modelMapper.selectModelByIdForUpdate(9L)).thenReturn(model);
        when(channelMapper.selectChannelByIdForUpdate(3L)).thenReturn(usableChannel());

        AiModelProbe probe = new AiModelProbe();
        probe.setId(11L);
        lenient().when(probeService.requireValidProbe(any(), any(), any(), any(), any())).thenReturn(probe);

        AiModelBinding current = new AiModelBinding();
        current.setPurpose("RESUME");
        current.setRevision(5);
        when(bindingMapper.selectByPurpose("RESUME")).thenReturn(current);
        when(bindingMapper.selectByPurposeForUpdate("RESUME")).thenReturn(current);
        when(bindingMapper.casUpdate("RESUME", 9L, Integer.valueOf(4), 1L)).thenReturn(0);

        AiBindingRequest request = new AiBindingRequest();
        request.setModelRecordId(9L);
        request.setProbeId(11L);
        request.setRevision(4);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.putBinding(AiPurpose.RESUME, request, 1L));
        assertEquals(409, ex.getCode());
    }

    @Test
    void binding_rejects_restricted_channel() {
        AiModel model = new AiModel();
        model.setId(9L);
        model.setChannelId(3L);
        model.setEnabled(1);
        when(modelMapper.selectModelById(9L)).thenReturn(model);

        when(modelMapper.selectModelByIdForUpdate(9L)).thenReturn(model);

        AiChannel channel = new AiChannel();
        channel.setId(3L);
        channel.setEnabled(1);
        channel.setUsagePolicy(AiUsagePolicies.RESTRICTED);
        when(channelMapper.selectChannelByIdForUpdate(3L)).thenReturn(channel);
        AiModelBinding current = new AiModelBinding();
        current.setPurpose("INTERVIEW");
        current.setRevision(1);
        when(bindingMapper.selectByPurpose("INTERVIEW")).thenReturn(current);
        when(bindingMapper.selectByPurposeForUpdate("INTERVIEW")).thenReturn(current);

        AiBindingRequest request = new AiBindingRequest();
        request.setModelRecordId(9L);
        request.setProbeId(11L);
        request.setRevision(1);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.putBinding(AiPurpose.INTERVIEW, request, 1L));
        assertEquals(403, ex.getCode());
    }

    @Test
    void restore_legacy_requires_env_credential() {
        AiModelBinding current = managedBinding(9L, 3L);
        current.setPurpose("INTERVIEW");
        when(bindingMapper.selectByPurpose("INTERVIEW")).thenReturn(current);
        when(bindingMapper.selectByPurposeForUpdate("INTERVIEW")).thenReturn(current);
        when(legacyAiConfig.hasCredential(AiPurpose.INTERVIEW)).thenReturn(false);

        AiBindingRestoreRequest request = new AiBindingRestoreRequest();
        request.setRevision(3);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.restoreBinding(AiPurpose.INTERVIEW, request, 1L));
        assertEquals(409, ex.getCode());
        verify(bindingMapper, never()).casUpdate(anyString(), any(), anyInt(), any());
    }

    @Test
    void config_switch_off_reports_preconfigured_not_effective_and_blocks_changes() {
        properties.setEnabled(false);
        AiModel model = modelWithCapabilities(9L, 3L);
        when(modelMapper.selectModelById(9L)).thenReturn(model);
        AiChannel channel = usableChannel();
        when(channelMapper.selectChannelById(3L)).thenReturn(channel);
        AiModelBinding managed = managedBinding(9L, 3L);
        managed.setPurpose("INTERVIEW");
        when(bindingMapper.selectByPurpose("INTERVIEW")).thenReturn(managed);

        var bindings = adminService.listBindings();
        AiBindingResponse interview = bindings.stream()
                .filter(b -> "INTERVIEW".equals(b.getPurpose())).findFirst().orElseThrow();
        assertEquals(AiModelSnapshot.SOURCE_MANAGED, interview.getSource());
        assertEquals(AiModelSnapshot.SOURCE_LEGACY, interview.getEffectiveSource());
        assertFalse(interview.isConfigEnabled());

        AiBindingRequest request = new AiBindingRequest();
        request.setModelRecordId(9L);
        request.setProbeId(11L);
        request.setRevision(3);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.putBinding(AiPurpose.RESUME, request, 1L));
        assertEquals(409, ex.getCode());
        assertTrue(ex.getMessage().contains("总开关"));
        verify(bindingMapper, never()).casUpdate(anyString(), any(), anyInt(), any());
    }

    @Test
    void patch_model_budget_requires_official_evidence() {
        AiModel model = new AiModel();
        model.setId(4L);
        model.setEnabled(1);
        model.setMaxOutputTokens(null);
        when(modelMapper.selectModelByIdForUpdate(4L)).thenReturn(model);
        when(modelMapper.selectModelById(4L)).thenReturn(model);

        AiModelPatchRequest missingEvidence = new AiModelPatchRequest();
        missingEvidence.setMaxOutputTokens(32768);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.patchModel(4L, missingEvidence, 1L));
        assertEquals(400, ex.getCode());
        verify(modelMapper, never()).updateMetadata(any(), any(), any(), anyString());

        AiModelPatchRequest withEvidence = new AiModelPatchRequest();
        withEvidence.setMaxOutputTokens(32768);
        withEvidence.setContextTokens(65536);
        withEvidence.setMetadataEvidence("官方文档：https://api-docs.deepseek.com/ 输出上限 32768");
        adminService.patchModel(4L, withEvidence, 1L);
        verify(modelMapper).updateMetadata(4L, 65536, 32768,
                "官方文档：https://api-docs.deepseek.com/ 输出上限 32768");
    }

    @Test
    void rotate_creates_new_channel_version_without_touching_bindings() {
        AiChannel old = new AiChannel();
        old.setId(3L);
        old.setName("主渠道");
        old.setProviderCode("deepseek");
        old.setChannelType(AiChannelTypes.OFFICIAL);
        old.setProtocol("OPENAI_CHAT");
        old.setBillingType("PAYG");
        old.setUsagePolicy(AiUsagePolicies.ALLOWED);
        old.setBaseUrl("https://api.deepseek.com");
        old.setEnabled(1);
        old.setRevision(3);
        when(channelMapper.selectChannelById(3L)).thenReturn(old);
        when(channelMapper.selectByName(anyString())).thenReturn(null);
        stubInsertAndRead();

        AiChannelRotateRequest request = new AiChannelRotateRequest();
        request.setBaseUrl("https://api.deepseek.com");
        request.setApiKey("sk-new-key-5678");
        request.setRevision(3);

        AiChannelResponse response = adminService.rotateChannel(3L, request, 1L);
        assertEquals("****5678", response.getKeyHint());
        verify(bindingMapper, never()).casUpdate(anyString(), any(), anyInt(), any());
    }

    @Test
    void rotate_custom_channel_to_new_domain_requires_new_policy_evidence() {
        AiChannel old = new AiChannel();
        old.setId(3L);
        old.setName("中转 A");
        old.setProviderCode("custom");
        old.setChannelType(AiChannelTypes.CUSTOM);
        old.setProtocol("OPENAI_CHAT");
        old.setBillingType("UNKNOWN");
        old.setUsagePolicy(AiUsagePolicies.ALLOWED);
        old.setPolicyEvidence("A 域名已确认用途与隐私条款");
        old.setBaseUrl("https://gateway-a.example.com/v1");
        old.setEnabled(1);
        old.setRevision(1);
        when(channelMapper.selectChannelById(3L)).thenReturn(old);
        when(channelMapper.selectByName(anyString())).thenReturn(null);
        stubInsertAndRead();

        AiChannelRotateRequest request = new AiChannelRotateRequest();
        request.setBaseUrl("https://gateway-b.example.com/v1");
        request.setApiKey("sk-new-key-9999");
        request.setRevision(1);

        AiChannelResponse response = adminService.rotateChannel(3L, request, 1L);
        // 换域不能继承旧许可：未提供新依据时保持 UNKNOWN，禁止激活
        assertEquals(AiUsagePolicies.UNKNOWN, response.getUsagePolicy());

        AiChannelRotateRequest withEvidence = new AiChannelRotateRequest();
        withEvidence.setBaseUrl("https://gateway-b.example.com/v1");
        withEvidence.setApiKey("sk-new-key-8888");
        withEvidence.setRevision(1);
        withEvidence.setPolicyEvidence("B 域名已确认用途与隐私条款");
        AiChannelResponse allowed = adminService.rotateChannel(3L, withEvidence, 1L);
        assertEquals(AiUsagePolicies.ALLOWED, allowed.getUsagePolicy());
    }

    private AiModelBinding managedBinding(Long modelRecordId, Long channelId) {
        AiModelBinding binding = new AiModelBinding();
        binding.setPurpose("RESUME");
        binding.setModelRecordId(modelRecordId);
        binding.setRevision(3);
        return binding;
    }

    @Test
    void restore_legacy_runs_real_validation_and_keeps_binding_on_failure() {
        AiModelBinding current = managedBinding(9L, 3L);
        current.setPurpose("INTERVIEW");
        when(bindingMapper.selectByPurpose("INTERVIEW")).thenReturn(current);
        when(bindingMapper.selectByPurposeForUpdate("INTERVIEW")).thenReturn(current);
        when(legacyAiConfig.hasCredential(AiPurpose.INTERVIEW)).thenReturn(true);
        LegacyAiEndpoint endpoint = new LegacyAiEndpoint("DeepSeek", "https://api.deepseek.com",
                "legacy-key", "deepseek-v4-flash", 5000, 0, Boolean.TRUE, Boolean.FALSE, 8192);
        when(legacyAiConfig.endpoint(AiPurpose.INTERVIEW)).thenReturn(endpoint);
        org.mockito.Mockito.doThrow(new BusinessException(502, "环境配置验证失败：DeepSeek 鉴权失败（401）"))
                .when(probeService).validateLegacyUsable(AiPurpose.INTERVIEW, endpoint);

        AiBindingRestoreRequest request = new AiBindingRestoreRequest();
        request.setRevision(3);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.restoreBinding(AiPurpose.INTERVIEW, request, 1L));
        assertEquals(502, ex.getCode());
        verify(bindingMapper, never()).casUpdate(anyString(), any(), anyInt(), any());
        ArgumentCaptor<com.interviewmaster.backend.model.entity.AiModelAudit> captor =
                ArgumentCaptor.forClass(com.interviewmaster.backend.model.entity.AiModelAudit.class);
        verify(auditMapper).insert(captor.capture());
        assertEquals("FAILED", captor.getValue().getResult());
    }

    @Test
    void restore_legacy_validated_success_switches_to_legacy() {
        AiModelBinding current = managedBinding(9L, 3L);
        current.setPurpose("INTERVIEW");
        AiModelBinding legacyBinding = new AiModelBinding();
        legacyBinding.setPurpose("INTERVIEW");
        legacyBinding.setModelRecordId(null);
        legacyBinding.setRevision(4);
        when(bindingMapper.selectByPurpose("INTERVIEW")).thenReturn(current, legacyBinding);
        when(bindingMapper.selectByPurposeForUpdate("INTERVIEW")).thenReturn(current);
        when(legacyAiConfig.hasCredential(AiPurpose.INTERVIEW)).thenReturn(true);
        LegacyAiEndpoint endpoint = new LegacyAiEndpoint("DeepSeek", "https://api.deepseek.com",
                "legacy-key", "deepseek-v4-flash", 5000, 0, Boolean.TRUE, Boolean.FALSE, 8192);
        when(legacyAiConfig.endpoint(AiPurpose.INTERVIEW)).thenReturn(endpoint);
        when(bindingMapper.casUpdate("INTERVIEW", null, 3, 1L)).thenReturn(1);

        AiBindingRestoreRequest request = new AiBindingRestoreRequest();
        request.setRevision(3);

        AiBindingResponse response = adminService.restoreBinding(AiPurpose.INTERVIEW, request, 1L);

        verify(probeService).validateLegacyUsable(AiPurpose.INTERVIEW, endpoint);
        assertEquals(AiModelSnapshot.SOURCE_LEGACY, response.getSource());
        assertEquals(AiModelSnapshot.SOURCE_LEGACY, response.getEffectiveSource());
    }
}
