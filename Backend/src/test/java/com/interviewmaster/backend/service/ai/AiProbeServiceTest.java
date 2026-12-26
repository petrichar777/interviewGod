package com.interviewmaster.backend.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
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
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;

/** 用途探测：真实业务参数、业务结构 JSON、完整 SSE、总时限、预算依据与能力落库 */
@ExtendWith(MockitoExtension.class)
class AiProbeServiceTest {

    private static final String INTERVIEW_JSON =
            "{\"reviewContent\":\"点评\",\"followupContent\":\"追问\",\"reviewType\":\"POSITIVE\",\"coverage\":\"COMPLETE\"}";
    private static final String RESPONSE_JSON =
            "{\"totalScore\":80,\"dimensions\":[],\"summary\":\"总结\"}";
    private static final String RESUME_JSON =
            "{\"overallScore\":72,\"summary\":\"总结\",\"dimensions\":"
                    + "[{\"name\":\"完整性\",\"score\":18,\"maxScore\":25,\"comment\":\"点评\"}],"
                    + "\"sectionAdvice\":[{\"sectionName\":\"项目经历\",\"originalSummary\":\"概括\","
                    + "\"originalText\":\"原文段落\",\"rewrittenText\":\"改写后段落\",\"suggestion\":\"建议\"}]}";
    private static final String REPORT_JSON =
            "{\"totalScore\":80,\"summary\":\"总结\",\"dimensions\":["
                    + "{\"name\":\"岗位匹配度\",\"score\":16,\"maxScore\":20,\"comment\":\"点评\","
                    + "\"evidence\":[{\"turnNo\":1,\"quote\":\"候选人原话片段\"}],\"evidenceInsufficient\":false}],"
                    + "\"highlights\":\"亮点\",\"improvements\":\"改进\",\"suggestion\":\"建议\",\"resumeAdvice\":\"\"}";
    private static final String REPORT_INSUFFICIENT_JSON =
            "{\"totalScore\":80,\"summary\":\"总结\",\"dimensions\":["
                    + "{\"name\":\"岗位匹配度\",\"score\":null,\"maxScore\":20,\"comment\":\"证据不足\","
                    + "\"evidence\":[],\"evidenceInsufficient\":true}],"
                    + "\"highlights\":\"亮点\",\"improvements\":\"改进\",\"suggestion\":\"建议\",\"resumeAdvice\":\"\"}";
    private static final String QUESTION_GENERATE_JSON =
            "[{\"stem\":\"题目\",\"type\":1,\"difficulty\":1,\"options\":"
                    + "[{\"key\":\"A\",\"text\":\"选项A\",\"correct\":true},"
                    + "{\"key\":\"B\",\"text\":\"选项B\",\"correct\":false}],\"analysis\":\"解析\"}]";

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
        return model(maxOutputTokens, null);
    }

    private AiModel model(Integer maxOutputTokens, String evidence) {
        AiModel model = new AiModel();
        model.setId(9L);
        model.setChannelId(3L);
        model.setModelId("vendor-model-x");
        model.setEnabled(1);
        model.setMaxOutputTokens(maxOutputTokens);
        model.setContextTokens(65536);
        model.setMetadataEvidence(evidence);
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
                .thenReturn(contentResponse("通过"), contentResponse(INTERVIEW_JSON));
        when(transport.streamCompletion(any(), any(), any()))
                .thenReturn(Flux.just("data: {\"choices\":[{\"delta\":{\"content\":\"通\"}}]}", "data: [DONE]"));

        AiProbeResponse response = probeService.probe(9L, AiPurpose.INTERVIEW, 1L);
        assertEquals("PASS", response.getStatus());
        assertTrue(response.getChecks().stream().anyMatch(c -> "TEXT".equals(c.getName()) && c.isPassed()));
        assertTrue(response.getChecks().stream().anyMatch(c -> "STREAM".equals(c.getName()) && c.isPassed()));
        assertTrue(response.getChecks().stream().anyMatch(c -> "STRUCTURED_JSON".equals(c.getName()) && c.isPassed()));
        verify(probeMapper).insert(any(com.interviewmaster.backend.model.entity.AiModelProbe.class));
        // 探测成功只记录本次验证到的能力：流式通过，JSON_MODE 未探测保持未知
        verify(modelMapper).updateVerifiedCapabilities(9L, Boolean.TRUE, null);
    }

    @Test
    void probe_uses_business_payload_parameters_not_short_probe_budget() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(null));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponse("通过"), contentResponse(INTERVIEW_JSON));
        when(transport.streamCompletion(any(), any(), any()))
                .thenReturn(Flux.just("data: {\"choices\":[{\"delta\":{\"content\":\"通\"}}]}",
                        "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}"));

        probeService.probe(9L, AiPurpose.INTERVIEW, 1L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(transport, org.mockito.Mockito.times(2)).chatCompletion(any(), payloadCaptor.capture(), anyLong());
        Map<String, Object> firstPayload = payloadCaptor.getAllValues().get(0);
        assertEquals(8192, firstPayload.get("max_tokens"));
        assertEquals(0.7, firstPayload.get("temperature"));
        assertEquals(Boolean.FALSE, firstPayload.get("stream"));
        assertFalse(firstPayload.containsKey("response_format"));
    }

    @Test
    void resume_probe_uses_32768_budget_and_json_mode() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(32768, "官方文档：输出上限 32768"));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponse("通过"), contentResponse(RESUME_JSON), contentResponse(RESUME_JSON));

        AiProbeResponse response = probeService.probe(9L, AiPurpose.RESUME, 1L);
        assertEquals("PASS", response.getStatus());
        assertTrue(response.getChecks().stream()
                .anyMatch(c -> "OUTPUT_BUDGET".equals(c.getName()) && c.isPassed()));
        assertTrue(response.getChecks().stream()
                .anyMatch(c -> "JSON_MODE".equals(c.getName()) && c.isPassed()));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(transport, org.mockito.Mockito.times(3)).chatCompletion(any(), payloadCaptor.capture(), anyLong());
        Map<String, Object> jsonModePayload = payloadCaptor.getAllValues().get(2);
        assertEquals(32768, jsonModePayload.get("max_tokens"));
        assertEquals(0.4, jsonModePayload.get("temperature"));
        assertEquals(Map.of("type", "json_object"), jsonModePayload.get("response_format"));
        verify(modelMapper).updateVerifiedCapabilities(9L, null, Boolean.TRUE);
    }

    @Test
    void resume_probe_requires_output_budget_evidence() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(null));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponse("通过"), contentResponse(RESUME_JSON), contentResponse(RESUME_JSON));

        AiProbeResponse response = probeService.probe(9L, AiPurpose.RESUME, 1L);
        assertEquals("FAIL", response.getStatus());
        assertFalse(response.getChecks().stream()
                .filter(c -> "OUTPUT_BUDGET".equals(c.getName()))
                .findFirst().orElseThrow().isPassed());
    }

    @Test
    void resume_probe_rejects_budget_without_official_evidence() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(32768, " "));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponse("通过"), contentResponse(RESUME_JSON), contentResponse(RESUME_JSON));

        AiProbeResponse response = probeService.probe(9L, AiPurpose.RESUME, 1L);
        assertEquals("FAIL", response.getStatus());
        assertTrue(response.getChecks().stream()
                .anyMatch(c -> "OUTPUT_BUDGET".equals(c.getName()) && !c.isPassed()));
    }

    @Test
    void stream_without_terminal_event_fails_stream_check() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(null));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponse("通过"), contentResponse(INTERVIEW_JSON));
        when(transport.streamCompletion(any(), any(), any()))
                .thenReturn(Flux.just("data: {\"choices\":[{\"delta\":{\"content\":\"通\"}}]}"));

        AiProbeResponse response = probeService.probe(9L, AiPurpose.INTERVIEW, 1L);
        assertEquals("FAIL", response.getStatus());
        assertTrue(response.getChecks().stream()
                .anyMatch(c -> "STREAM".equals(c.getName()) && !c.isPassed()
                        && c.getDetail().contains("未正常终止")));
    }

    @Test
    void probe_total_deadline_aborts_remaining_checks() {
        properties.setProbeTotalTimeoutMs(1000);
        when(modelMapper.selectModelById(9L)).thenReturn(model(null));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        when(transport.chatCompletion(any(), any(), anyLong())).thenAnswer(invocation -> {
            Thread.sleep(1200);
            return contentResponse("通过");
        });

        AiProbeResponse response = probeService.probe(9L, AiPurpose.INTERVIEW, 1L);
        assertEquals("FAIL", response.getStatus());
        assertEquals(AiUpstreamException.TIMEOUT, response.getErrorCode());
        assertTrue(response.getChecks().stream().anyMatch(c -> "STREAM".equals(c.getName()) && !c.isPassed()));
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
        assertTrue(response.getChecks().stream().anyMatch(c -> "TEXT".equals(c.getName()) && !c.isPassed()));
        verify(probeMapper).insert(any(com.interviewmaster.backend.model.entity.AiModelProbe.class));
    }

    @Test
    void valid_probe_requires_matching_purpose_and_channel_revision() {
        AiModel model = model(32768, "官方文档");
        AiChannel channel = channel(AiUsagePolicies.ALLOWED);
        var probe = new com.interviewmaster.backend.model.entity.AiModelProbe();
        probe.setId(11L);
        probe.setStatus("PASS");
        probe.setPurpose("RESUME");
        probe.setModelRecordId(9L);
        probe.setChannelId(3L);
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
        AiModel model = model(32768, "官方文档");
        AiChannel channel = channel(AiUsagePolicies.ALLOWED);
        var probe = new com.interviewmaster.backend.model.entity.AiModelProbe();
        probe.setId(11L);
        probe.setStatus("PASS");
        probe.setPurpose("RESUME");
        probe.setModelRecordId(9L);
        probe.setChannelId(3L);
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

    private Map<String, Object> contentResponseWithFinish(String content, String finishReason) {
        return Map.of("choices", List.of(Map.of(
                "message", Map.of("content", content),
                "finish_reason", finishReason)));
    }

    @Test
    void stream_length_finish_reason_fails_even_with_content_and_done() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(null));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponseWithFinish("通过", "stop"));
        when(transport.streamCompletion(any(), any(), any()))
                .thenReturn(Flux.just(
                        "data: {\"choices\":[{\"delta\":{\"content\":\"通\"}}]}",
                        "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"length\"}]}",
                        "data: [DONE]"));

        AiProbeResponse response = probeService.probe(9L, AiPurpose.INTERVIEW, 1L);

        assertEquals("FAIL", response.getStatus());
        assertTrue(response.getChecks().stream().anyMatch(c -> "STREAM".equals(c.getName())
                && !c.isPassed() && c.getDetail().contains("finish_reason=length")));
        verify(modelMapper, never()).updateVerifiedCapabilities(eq(9L), eq(Boolean.FALSE), any());
    }

    @Test
    void stream_error_event_and_content_filter_fail() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(null));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        when(transport.chatCompletion(any(), any(), anyLong())).thenReturn(contentResponse("通过"));
        when(transport.streamCompletion(any(), any(), any()))
                .thenReturn(Flux.just("data: {\"error\":{\"message\":\"upstream failed\"}}"));

        AiProbeResponse response = probeService.probe(9L, AiPurpose.INTERVIEW, 1L);
        assertEquals("FAIL", response.getStatus());
        assertTrue(response.getChecks().stream().anyMatch(c -> "STREAM".equals(c.getName())
                && !c.isPassed() && c.getDetail().contains("错误事件")));
    }

    @Test
    void structured_json_rejects_superficial_or_invalid_business_fields() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(null));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        // 键齐全但 reviewType 不在业务枚举内
        String superficial = "{\"reviewContent\":\"\",\"followupContent\":\"追问\","
                + "\"reviewType\":\"BAD\",\"coverage\":\"COMPLETE\"}";
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponseWithFinish("通过", "stop"),
                        contentResponseWithFinish(superficial, "stop"));
        when(transport.streamCompletion(any(), any(), any()))
                .thenReturn(Flux.just("data: {\"choices\":[{\"delta\":{\"content\":\"通\"},\"finish_reason\":\"stop\"}]}",
                        "data: [DONE]"));

        AiProbeResponse response = probeService.probe(9L, AiPurpose.INTERVIEW, 1L);
        assertEquals("FAIL", response.getStatus());
        assertTrue(response.getChecks().stream().anyMatch(c -> "STRUCTURED_JSON".equals(c.getName())
                && !c.isPassed() && c.getDetail().contains("reviewContent")));
    }

    @Test
    void structured_json_rejects_content_filter_finish() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(null));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponseWithFinish("通过", "stop"),
                        contentResponseWithFinish(INTERVIEW_JSON, "content_filter"));
        when(transport.streamCompletion(any(), any(), any()))
                .thenReturn(Flux.just("data: {\"choices\":[{\"delta\":{\"content\":\"通\"},\"finish_reason\":\"stop\"}]}",
                        "data: [DONE]"));

        AiProbeResponse response = probeService.probe(9L, AiPurpose.INTERVIEW, 1L);
        assertEquals("FAIL", response.getStatus());
        assertTrue(response.getChecks().stream().anyMatch(c -> "STRUCTURED_JSON".equals(c.getName())
                && !c.isPassed() && c.getDetail().contains("content_filter")));
    }

    @Test
    void resume_json_mode_rejects_length_finish_and_incomplete_dimensions() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(32768, "官方文档"));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponseWithFinish("通过", "stop"),
                        contentResponseWithFinish(RESUME_JSON, "stop"),
                        contentResponseWithFinish(RESUME_JSON, "length"));

        AiProbeResponse response = probeService.probe(9L, AiPurpose.RESUME, 1L);
        assertEquals("FAIL", response.getStatus());
        assertTrue(response.getChecks().stream().anyMatch(c -> "JSON_MODE".equals(c.getName())
                && !c.isPassed() && c.getDetail().contains("length")));
    }

    @Test
    void question_generate_probe_validates_business_array_structure() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(null));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponseWithFinish("通过", "stop"),
                        contentResponseWithFinish(QUESTION_GENERATE_JSON, "stop"));

        AiProbeResponse response = probeService.probe(9L, AiPurpose.QUESTION_GENERATE, 1L);

        assertEquals("PASS", response.getStatus(), String.valueOf(response.getChecks()));
    }

    @Test
    void transient_protocol_error_keeps_capability_unknown_and_second_probe_recovers() {
        AiModel model = model(null);
        when(modelMapper.selectModelById(9L)).thenReturn(model);
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponse("通过"), contentResponse("通过"), contentResponse(INTERVIEW_JSON));
        when(transport.streamCompletion(any(), any(), any()))
                .thenThrow(new AiUpstreamException(AiUpstreamException.BAD_RESPONSE, 200, "上游响应格式异常"))
                .thenReturn(Flux.just("data: {\"choices\":[{\"delta\":{\"content\":\"通\"},\"finish_reason\":\"stop\"}]}",
                        "data: [DONE]"));

        AiProbeResponse first = probeService.probe(9L, AiPurpose.INTERVIEW, 1L);
        assertEquals("FAIL", first.getStatus());
        verify(modelMapper, never()).updateVerifiedCapabilities(any(), any(), any());

        AiProbeResponse second = probeService.probe(9L, AiPurpose.INTERVIEW, 1L);
        assertEquals("PASS", second.getStatus(), String.valueOf(second.getChecks()));
        verify(modelMapper).updateVerifiedCapabilities(9L, Boolean.TRUE, null);
        verify(modelMapper, never()).updateVerifiedCapabilities(eq(9L), eq(Boolean.FALSE), any());
    }

    @Test
    void legacy_validation_uses_short_probe_and_maps_invalid_key() {
        LegacyAiEndpoint endpoint = new LegacyAiEndpoint("DeepSeek", "https://api.deepseek.com",
                "legacy-key", "deepseek-v4-flash", 5000, 0, Boolean.TRUE, Boolean.FALSE, 8192);
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponseWithFinish("通过", "stop"));
        probeService.validateLegacyUsable(AiPurpose.INTERVIEW, endpoint);

        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenThrow(new AiUpstreamException(AiUpstreamException.UNAUTHORIZED, 401, "鉴权失败"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> probeService.validateLegacyUsable(AiPurpose.INTERVIEW, endpoint));
        assertEquals(502, ex.getCode());
        assertTrue(ex.getMessage().contains("环境配置验证失败"));
    }

    @Test
    void resume_probe_rejects_missing_max_score_and_missing_advice() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(32768, "官方文档"));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        String noMaxScore = RESUME_JSON.replace("\"maxScore\":25,", "");
        String noAdvice = RESUME_JSON.replace("\"sectionAdvice\":[{\"sectionName\":\"项目经历\",\"originalSummary\":\"概括\",\"originalText\":\"原文段落\",\"rewrittenText\":\"改写后段落\",\"suggestion\":\"建议\"}]",
                "\"sectionAdvice\":[]");
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponseWithFinish("通过", "stop"), contentResponseWithFinish(noMaxScore, "stop"),
                        contentResponseWithFinish("通过", "stop"), contentResponseWithFinish(noAdvice, "stop"));

        AiProbeResponse first = probeService.probe(9L, AiPurpose.RESUME, 1L);
        AiProbeResponse second = probeService.probe(9L, AiPurpose.RESUME, 1L);

        assertEquals("FAIL", first.getStatus());
        assertTrue(first.getChecks().stream().anyMatch(c -> c.getDetail().contains("maxScore")));
        assertEquals("FAIL", second.getStatus());
        assertTrue(second.getChecks().stream().anyMatch(c -> c.getDetail().contains("sectionAdvice")));
    }

    @Test
    void resume_probe_rejects_score_above_max_score() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(32768, "官方文档"));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        String badScore = RESUME_JSON.replace("\"score\":18", "\"score\":30");
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponseWithFinish("通过", "stop"), contentResponseWithFinish(badScore, "stop"));

        AiProbeResponse response = probeService.probe(9L, AiPurpose.RESUME, 1L);
        assertEquals("FAIL", response.getStatus());
        assertTrue(response.getChecks().stream().anyMatch(c -> c.getDetail().contains("[0, maxScore]")));
    }

    @Test
    void report_probe_accepts_evidence_backed_and_evidence_insufficient_results() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(null));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponseWithFinish("通过", "stop"), contentResponseWithFinish(REPORT_JSON, "stop"),
                        contentResponseWithFinish("通过", "stop"),
                        contentResponseWithFinish(REPORT_INSUFFICIENT_JSON, "stop"));

        AiProbeResponse scored = probeService.probe(9L, AiPurpose.INTERVIEW_REPORT, 1L);
        AiProbeResponse insufficient = probeService.probe(9L, AiPurpose.INTERVIEW_REPORT, 1L);

        assertEquals("PASS", scored.getStatus(), String.valueOf(scored.getChecks()));
        assertEquals("PASS", insufficient.getStatus(), String.valueOf(insufficient.getChecks()));
        assertTrue(scored.getChecks().stream().anyMatch(c -> "STRUCTURED_JSON".equals(c.getName()) && c.isPassed()));
        assertFalse(scored.getChecks().stream().anyMatch(c -> "JSON_MODE".equals(c.getName())));
        assertFalse(scored.getChecks().stream().anyMatch(c -> "OUTPUT_BUDGET".equals(c.getName())));
    }

    @Test
    void report_probe_rejects_missing_max_score_missing_evidence_and_fabricated_insufficient_score() {
        when(modelMapper.selectModelById(9L)).thenReturn(model(null));
        when(channelMapper.selectChannelById(3L)).thenReturn(channel(AiUsagePolicies.ALLOWED));
        String noMaxScore = REPORT_JSON.replace("\"maxScore\":20,", "");
        String noEvidence = REPORT_JSON.replace(",\"evidence\":[{\"turnNo\":1,\"quote\":\"候选人原话片段\"}]", "")
                .replace("\"evidenceInsufficient\":false", "\"evidenceInsufficient\":false");
        String fabricated = REPORT_INSUFFICIENT_JSON.replace("\"score\":null", "\"score\":16");
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(contentResponseWithFinish("通过", "stop"), contentResponseWithFinish(noMaxScore, "stop"),
                        contentResponseWithFinish("通过", "stop"), contentResponseWithFinish(noEvidence, "stop"),
                        contentResponseWithFinish("通过", "stop"), contentResponseWithFinish(fabricated, "stop"));

        AiProbeResponse r1 = probeService.probe(9L, AiPurpose.INTERVIEW_REPORT, 1L);
        AiProbeResponse r2 = probeService.probe(9L, AiPurpose.INTERVIEW_REPORT, 1L);
        AiProbeResponse r3 = probeService.probe(9L, AiPurpose.INTERVIEW_REPORT, 1L);

        assertEquals("FAIL", r1.getStatus());
        assertTrue(r1.getChecks().stream().anyMatch(c -> c.getDetail().contains("maxScore")));
        assertEquals("FAIL", r2.getStatus());
        assertTrue(r2.getChecks().stream().anyMatch(c -> c.getDetail().contains("evidence")));
        assertEquals("FAIL", r3.getStatus());
        assertTrue(r3.getChecks().stream().anyMatch(c -> c.getDetail().contains("不能补造分数")));
    }
}
