package com.interviewmaster.backend.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.AiChannelMapper;
import com.interviewmaster.backend.mapper.AiModelMapper;
import com.interviewmaster.backend.mapper.AiModelProbeMapper;
import com.interviewmaster.backend.model.dto.response.AiProbeResponse;
import com.interviewmaster.backend.model.entity.AiChannel;
import com.interviewmaster.backend.model.entity.AiModel;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;

/** 用途探测：TEXT/STREAM/JSON/预算检查，以及受限渠道拒绝测试 */
@ExtendWith(MockitoExtension.class)
class AiProbeServiceTest {

    @Mock
    private AiModelMapper modelMapper;

    @Mock
    private AiChannelMapper channelMapper;

    @Mock
    private AiModelProbeMapper probeMapper;

    @Mock
    private AiModelTransport transport;

    private AiProbeService probeService;

    private AiConfigProperties properties;

    private AiSecretCipher cipher;

    @BeforeEach
    void setUp() {
        byte[] key = new byte[32];
        properties = new AiConfigProperties();
        properties.setMasterKey(Base64.getEncoder().encodeToString(key));
        cipher = new AiSecretCipher(properties);
        probeService = new AiProbeService(modelMapper, channelMapper, probeMapper, transport, cipher,
                properties, new ObjectMapper());
    }

    private AiModel model(Integer maxOutputTokens) {
        AiModel model = new AiModel();
        model.setId(9L);
        model.setChannelId(3L);
        model.setModelId("vendor-model-x");
        model.setEnabled(1);
        model.setMaxOutputTokens(maxOutputTokens);
        return model;
    }

    private AiChannel channel(String usagePolicy) {
        AiChannel channel = new AiChannel();
        channel.setId(3L);
        channel.setName("测试渠道");
        channel.setProviderCode("custom");
        channel.setBaseUrl("https://gateway.example.com/v1");
        channel.setEnabled(1);
        channel.setRevision(2);
        channel.setKeyVersion(1);
        channel.setUsagePolicy(usagePolicy);
        AiSecretCipher.EncryptedSecret secret = cipher.encrypt("probe-key", "custom",
                "https://gateway.example.com/v1", 1);
        channel.setCredentialCiphertext(secret.getCiphertext());
        channel.setNonce(secret.getNonce());
        return channel;
    }

    private Map<String, Object> contentResponse(String content) {
        return Map.of("choices", List.of(Map.of("message", Map.of("content", content))));
    }

    @Test
    void interview_probe_passes_text_stream_and_structured_json() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(null));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponse("通过"), contentResponse("{\"ok\":true}"));
        when(transport.streamCompletion(any(), any(), any()))
                .thenReturn(Flux.just("data: {\"choices\":[{\"delta\":{\"content\":\"通\"}}]}", "data: [DONE]"));

        AiProbeResponse response = probeService.probe(9L, AiPurpose.INTERVIEW, 1L);
        assertEquals("PASS", response.getStatus());
        assertTrue(response.getChecks().stream().anyMatch(c -> "STREAM".equals(c.getName()) && c.isPassed()));
        assertTrue(response.getChecks().stream().anyMatch(c -> "STRUCTURED_JSON".equals(c.getName()) && c.isPassed()));
        verify(probeMapper).insert(any(com.interviewmaster.backend.model.entity.AiModelProbe.class));
    }

    @Test
    void resume_probe_requires_output_budget_evidence() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(null));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponse("通过"), contentResponse("{\"ok\":true}"),
                        contentResponse("{\"ok\":true}"));

        AiProbeResponse response = probeService.probe(9L, AiPurpose.RESUME, 1L);
        assertEquals("FAIL", response.getStatus());
        assertFalse(response.getChecks().stream()
                .filter(c -> "OUTPUT_BUDGET".equals(c.getName()))
                .findFirst().orElseThrow().isPassed());
    }

    @Test
    void restricted_channel_cannot_be_tested() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(null));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.RESTRICTED));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> probeService.probe(9L, AiPurpose.INTERVIEW, 1L));
        assertEquals(403, ex.getCode());
        verify(transport, never()).chatCompletion(any(), any(), anyLong());
        verify(probeMapper, never()).insert(any(com.interviewmaster.backend.model.entity.AiModelProbe.class));
    }

    @Test
    void unknown_policy_cannot_be_tested() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(null));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.UNKNOWN));
        assertThrows(BusinessException.class, () -> probeService.probe(9L, AiPurpose.INTERVIEW, 1L));
    }

    @Test
    void upstream_failure_is_recorded_as_failed_probe_with_code() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(null));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenThrow(new AiUpstreamException(AiUpstreamException.UNAUTHORIZED, 401, "鉴权失败"));

        AiProbeResponse response = probeService.probe(9L, AiPurpose.INTERVIEW, 1L);
        assertEquals("FAIL", response.getStatus());
        assertEquals(AiUpstreamException.UNAUTHORIZED, response.getErrorCode());
        verify(probeMapper).insert(any(com.interviewmaster.backend.model.entity.AiModelProbe.class));
    }

    @Test
    void valid_probe_requires_matching_purpose_and_channel_revision() {
        AiModel model = model(32768);
        AiChannel channel = channel(AiUsagePolicies.ALLOWED);
        var probe = new com.interviewmaster.backend.model.entity.AiModelProbe();
        probe.setId(11L);
        probe.setStatus("PASS");
        probe.setPurpose("RESUME");
        probe.setModelRecordId(9L);
        probe.setChannelRevision(2);
        probe.setExpiresAt(java.time.LocalDateTime.now().plusMinutes(10));
        when(probeMapper.selectProbeById(11L)).thenReturn(probe);

        assertEquals(11L, probeService.requireValidProbe(11L, 9L, model, channel, AiPurpose.RESUME).getId());
        BusinessException ex = assertThrows(BusinessException.class,
                () -> probeService.requireValidProbe(11L, 9L, model, channel, AiPurpose.INTERVIEW));
        assertTrue(ex.getMessage().contains("用途"));
    }

    @Test
    void expired_probe_is_rejected() {
        AiModel model = model(32768);
        AiChannel channel = channel(AiUsagePolicies.ALLOWED);
        var probe = new com.interviewmaster.backend.model.entity.AiModelProbe();
        probe.setId(11L);
        probe.setStatus("PASS");
        probe.setPurpose("RESUME");
        probe.setModelRecordId(9L);
        probe.setChannelRevision(2);
        probe.setExpiresAt(java.time.LocalDateTime.now().minusMinutes(1));
        when(probeMapper.selectProbeById(11L)).thenReturn(probe);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> probeService.requireValidProbe(11L, 9L, model, channel, AiPurpose.RESUME));
        assertTrue(ex.getMessage().contains("过期"));
    }

    @Test
    void probe_for_missing_model_returns_404_semantics() {
        when(modelMapper.selectModelById(anyLong())).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> probeService.probe(404L, AiPurpose.INTERVIEW, 1L));
        assertEquals(404, ex.getCode());
        verify(transport, never()).chatCompletion(any(), any(), anyLong());
        verify(probeMapper, never()).insert(any(com.interviewmaster.backend.model.entity.AiModelProbe.class));
    }
}
