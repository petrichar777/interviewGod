package com.interviewmaster.backend.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.AiChannelMapper;
import com.interviewmaster.backend.mapper.AiModelBindingMapper;
import com.interviewmaster.backend.mapper.AiModelMapper;
import com.interviewmaster.backend.model.entity.AiChannel;
import com.interviewmaster.backend.model.entity.AiModel;
import com.interviewmaster.backend.model.entity.AiModelBinding;
import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** 运行时配置解析：未绑定即 legacy；已绑定必须读到可用配置，否则安全失败 */
@ExtendWith(MockitoExtension.class)
class AiModelConfigResolverTest {

    @Mock
    private AiModelBindingMapper bindingMapper;

    @Mock
    private AiModelMapper modelMapper;

    @Mock
    private AiChannelMapper channelMapper;

    private AiConfigProperties properties;

    private AiSecretCipher cipher;

    private AiModelConfigResolver resolver;

    private final LegacyAiEndpoint legacy = new LegacyAiEndpoint("DeepSeek", "https://api.deepseek.com",
            "env-key", "deepseek-v4-flash", 120000L, 0, Boolean.TRUE, Boolean.FALSE, 8192);

    @BeforeEach
    void setUp() {
        byte[] key = new byte[32];
        properties = new AiConfigProperties();
        properties.setMasterKey(Base64.getEncoder().encodeToString(key));
        properties.setEnabled(true);
        cipher = new AiSecretCipher(properties);
        resolver = new AiModelConfigResolver(bindingMapper, modelMapper, channelMapper, cipher, properties);
    }

    @Test
    void switch_off_equals_legacy() {
        properties.setEnabled(false);
        AiModelSnapshot snapshot = resolver.resolve(AiPurpose.INTERVIEW, legacy);
        assertEquals(AiModelSnapshot.SOURCE_LEGACY, snapshot.getSource());
        assertEquals("deepseek-v4-flash", snapshot.getModelId());
        verify(bindingMapper, never()).selectByPurpose("INTERVIEW");
    }

    @Test
    void missing_binding_and_explicit_legacy_both_fall_back() {
        when(bindingMapper.selectByPurpose("INTERVIEW")).thenReturn(null);
        assertEquals(AiModelSnapshot.SOURCE_LEGACY, resolver.resolve(AiPurpose.INTERVIEW, legacy).getSource());

        AiModelBinding legacyBinding = new AiModelBinding();
        legacyBinding.setPurpose("INTERVIEW");
        legacyBinding.setModelRecordId(null);
        legacyBinding.setRevision(3);
        when(bindingMapper.selectByPurpose("INTERVIEW_REPORT")).thenReturn(legacyBinding);
        assertEquals(AiModelSnapshot.SOURCE_LEGACY,
                resolver.resolve(AiPurpose.INTERVIEW_REPORT, legacy).getSource());
    }

    @Test
    void managed_binding_uses_channel_url_key_and_model_but_keeps_business_timeout() {
        AiModelBinding binding = new AiModelBinding();
        binding.setPurpose("RESUME");
        binding.setModelRecordId(9L);
        when(bindingMapper.selectByPurpose("RESUME")).thenReturn(binding);

        AiModel model = new AiModel();
        model.setId(9L);
        model.setChannelId(3L);
        model.setModelId("vendor-model-x");
        model.setEnabled(1);
        model.setMaxOutputTokens(32768);
        when(modelMapper.selectModelById(9L)).thenReturn(model);

        AiChannel channel = new AiChannel();
        channel.setId(3L);
        channel.setName("自定义主渠道");
        channel.setProviderCode("custom");
        channel.setBaseUrl("https://gateway.example.com/v1");
        channel.setEnabled(1);
        channel.setRevision(5);
        channel.setKeyVersion(1);
        channel.setProtocol("OPENAI_CHAT");
        channel.setUsagePolicy(AiUsagePolicies.ALLOWED);
        AiSecretCipher.EncryptedSecret secret = cipher.encrypt("managed-key", "custom",
                "https://gateway.example.com/v1", 1);
        channel.setCredentialCiphertext(secret.getCiphertext());
        channel.setNonce(secret.getNonce());
        when(channelMapper.selectChannelById(3L)).thenReturn(channel);

        AiModelSnapshot snapshot = resolver.resolve(AiPurpose.RESUME, legacy);
        assertEquals(AiModelSnapshot.SOURCE_MANAGED, snapshot.getSource());
        assertEquals("https://gateway.example.com/v1", snapshot.getBaseUrl());
        assertEquals("managed-key", snapshot.getApiKey());
        assertEquals("vendor-model-x", snapshot.getModelId());
        assertEquals(5, snapshot.getConfigRevision());
        assertEquals("自定义主渠道", snapshot.getProviderLabel());
        // 业务超时与重试沿用用途约束，不随渠道放大
        assertEquals(120000L, snapshot.getTimeoutMs());
        assertEquals(0, snapshot.getRetry());
    }

    @Test
    void bound_but_restricted_channel_fails_closed() {
        AiModelBinding binding = new AiModelBinding();
        binding.setPurpose("INTERVIEW");
        binding.setModelRecordId(9L);
        when(bindingMapper.selectByPurpose("INTERVIEW")).thenReturn(binding);

        AiModel model = new AiModel();
        model.setId(9L);
        model.setChannelId(3L);
        model.setModelId("vendor-model-x");
        model.setEnabled(1);
        when(modelMapper.selectModelById(9L)).thenReturn(model);

        AiChannel channel = new AiChannel();
        channel.setId(3L);
        channel.setEnabled(1);
        channel.setUsagePolicy(AiUsagePolicies.RESTRICTED);
        channel.setProtocol("OPENAI_CHAT");
        when(channelMapper.selectChannelById(3L)).thenReturn(channel);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> resolver.resolve(AiPurpose.INTERVIEW, legacy));
        assertEquals(403, ex.getCode());
    }

    @Test
    void bound_but_disabled_channel_fails_closed() {
        AiModelBinding binding = new AiModelBinding();
        binding.setPurpose("INTERVIEW");
        binding.setModelRecordId(9L);
        when(bindingMapper.selectByPurpose("INTERVIEW")).thenReturn(binding);

        AiModel model = new AiModel();
        model.setId(9L);
        model.setChannelId(3L);
        model.setModelId("vendor-model-x");
        model.setEnabled(1);
        when(modelMapper.selectModelById(9L)).thenReturn(model);

        AiChannel channel = new AiChannel();
        channel.setId(3L);
        channel.setEnabled(0);
        when(channelMapper.selectChannelById(3L)).thenReturn(channel);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> resolver.resolve(AiPurpose.INTERVIEW, legacy));
        assertTrue(ex.getMessage().contains("已停用"));
    }

    @Test
    void database_failure_does_not_silently_use_legacy() {
        when(bindingMapper.selectByPurpose("INTERVIEW")).thenThrow(new IllegalStateException("db down"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> resolver.resolve(AiPurpose.INTERVIEW, legacy));
        assertTrue(ex.getMessage().contains("读取失败"));
    }
}
