package com.interviewmaster.backend.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** 管理端行为：脱敏、usagePolicy 判定、使用中禁停、CAS、恢复 */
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

    private AiSecretCipher cipher;

    private AiModelAdminService adminService;

    @BeforeEach
    void setUp() {
        AiConfigProperties properties = new AiConfigProperties();
        properties.setMasterKey(Base64.getEncoder().encodeToString(new byte[32]));
        cipher = new AiSecretCipher(properties);
        AiOutboundUrlGuard guard = new AiOutboundUrlGuard(properties) {
            @Override
            public String assertAllowed(String baseUrl) {
                return "api.deepseek.com";
            }
        };
        adminService = new AiModelAdminService(channelMapper, modelMapper, bindingMapper, auditMapper,
                catalogService, probeService, cipher, guard, legacyAiConfig, new ObjectMapper());
    }

    private AiChannelCreateRequest createRequest(String providerCode, String key, String evidence) {
        AiChannelCreateRequest request = new AiChannelCreateRequest();
        request.setProviderCode(providerCode);
        request.setName("主渠道");
        request.setBaseUrl("https://api.deepseek.com/");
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
    }

    @Test
    void cannot_disable_channel_in_use() {
        AiChannel channel = new AiChannel();
        channel.setId(3L);
        channel.setName("主渠道");
        channel.setEnabled(1);
        channel.setRevision(2);
        when(channelMapper.selectChannelById(3L)).thenReturn(channel);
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
        when(modelMapper.selectModelById(4L)).thenReturn(model);
        when(modelMapper.countBindings(4L)).thenReturn(1L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.patchModel(4L, false, 1L));
        assertEquals(409, ex.getCode());
        verify(modelMapper, never()).updateEnabled(any(), anyInt());
    }

    @Test
    void binding_activation_requires_matching_probe_and_cas() {
        AiModel model = new AiModel();
        model.setId(9L);
        model.setChannelId(3L);
        model.setModelId("vendor-model-x");
        model.setEnabled(1);
        when(modelMapper.selectModelById(9L)).thenReturn(model);

        AiChannel channel = new AiChannel();
        channel.setId(3L);
        channel.setName("主渠道");
        channel.setEnabled(1);
        channel.setRevision(4);
        channel.setUsagePolicy(AiUsagePolicies.ALLOWED);
        when(channelMapper.selectChannelById(3L)).thenReturn(channel);

        AiModelProbe probe = new AiModelProbe();
        probe.setId(11L);
        when(probeService.requireValidProbe(11L, 9L, model, channel, AiPurpose.RESUME)).thenReturn(probe);

        AiModelBinding legacyBinding = new AiModelBinding();
        legacyBinding.setPurpose("RESUME");
        legacyBinding.setRevision(2);
        AiModelBinding activated = managedBinding(9L, 3L);
        when(bindingMapper.casUpdate("RESUME", 9L, Integer.valueOf(2), 1L)).thenReturn(1);
        when(bindingMapper.selectByPurpose("RESUME")).thenReturn(legacyBinding, activated);

        AiBindingRequest request = new AiBindingRequest();
        request.setModelRecordId(9L);
        request.setProbeId(11L);
        request.setRevision(2);

        AiBindingResponse response = adminService.putBinding(AiPurpose.RESUME, request, 1L);
        assertEquals(AiModelSnapshot.SOURCE_MANAGED, response.getSource());
        assertEquals("vendor-model-x", response.getModelId());
        verify(auditMapper).insert(any(com.interviewmaster.backend.model.entity.AiModelAudit.class));
    }

    @Test
    void concurrent_binding_update_returns_conflict() {
        AiModel model = new AiModel();
        model.setId(9L);
        model.setChannelId(3L);
        model.setModelId("vendor-model-x");
        model.setEnabled(1);
        when(modelMapper.selectModelById(9L)).thenReturn(model);

        AiChannel channel = new AiChannel();
        channel.setId(3L);
        channel.setName("主渠道");
        channel.setEnabled(1);
        channel.setRevision(4);
        channel.setUsagePolicy(AiUsagePolicies.ALLOWED);
        when(channelMapper.selectChannelById(3L)).thenReturn(channel);

        AiModelProbe probe = new AiModelProbe();
        probe.setId(11L);
        lenient().when(probeService.requireValidProbe(any(), any(), any(), any(), any())).thenReturn(probe);

        AiModelBinding current = new AiModelBinding();
        current.setPurpose("RESUME");
        current.setRevision(5);
        when(bindingMapper.selectByPurpose("RESUME")).thenReturn(current);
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

        AiChannel channel = new AiChannel();
        channel.setId(3L);
        channel.setEnabled(1);
        channel.setUsagePolicy(AiUsagePolicies.RESTRICTED);
        when(channelMapper.selectChannelById(3L)).thenReturn(channel);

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
        when(bindingMapper.selectByPurpose("INTERVIEW")).thenReturn(current);
        when(legacyAiConfig.hasCredential(AiPurpose.INTERVIEW)).thenReturn(false);

        AiBindingRestoreRequest request = new AiBindingRestoreRequest();
        request.setRevision(3);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.restoreBinding(AiPurpose.INTERVIEW, request, 1L));
        assertEquals(409, ex.getCode());
        verify(bindingMapper, never()).casUpdate(anyString(), any(), anyInt(), any());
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

        var request = new com.interviewmaster.backend.model.dto.request.AiChannelRotateRequest();
        request.setBaseUrl("https://api.deepseek.com");
        request.setApiKey("sk-new-key-5678");
        request.setRevision(3);

        AiChannelResponse response = adminService.rotateChannel(3L, request, 1L);
        assertEquals("****5678", response.getKeyHint());
        verify(bindingMapper, never()).casUpdate(anyString(), any(), anyInt(), any());
    }

    private AiModelBinding managedBinding(Long modelRecordId, Long channelId) {
        AiModelBinding binding = new AiModelBinding();
        binding.setPurpose("RESUME");
        binding.setModelRecordId(modelRecordId);
        binding.setRevision(3);
        // 仅用于构造返回值，不在此处打桩，避免覆盖各用例自己声明的渠道能力
        return binding;
    }
}
