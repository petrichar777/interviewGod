package com.interviewmaster.backend.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.service.AiUsageService;
import com.interviewmaster.backend.service.DeepSeekService;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

/**
 * 真实调用链接入验证：绑定后新请求确实使用后台配置的 URL/Key，并按用途取各自快照。
 */
class DeepSeekPurposeRoutingTest {

    private DeepSeekService serviceWith(AiModelConfigResolver resolver, AtomicReference<ClientRequest> captured) {
        ExchangeFunction exchange = request -> {
            if (captured != null) {
                captured.set(request);
            }
            String body;
            try {
                body = new ObjectMapper().writeValueAsString(Map.of(
                        "choices", List.of(Map.of("message", Map.of("content",
                                com.interviewmaster.backend.support.ValidReportFixtures.reportJson())))));
            } catch (Exception ex) {
                return Mono.error(ex);
            }
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .body(body).build());
        };
        AiConfigProperties properties = new AiConfigProperties();
        AiOutboundUrlGuard guard = new AiOutboundUrlGuard(properties) {
            @Override
            public String assertAllowed(String baseUrl) {
                return "managed.example.com";
            }
        };
        AiModelTransport transport = new AiModelTransport(
                WebClient.builder().exchangeFunction(exchange).build(), new ObjectMapper(), guard);
        DeepSeekService service = new DeepSeekService(transport, resolver, new ObjectMapper(),
                new AiUsageService(null));
        // 与生产一致的业务超时，避免未设置 @Value 时退化成 1 秒导致用例抖动
        org.springframework.test.util.ReflectionTestUtils.setField(service, "deepSeekRequestTimeoutMs", 30000L);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "deepSeekRequestRetry", 0);
        return service;
    }

    private AiModelSnapshot managed(AiPurpose purpose, String host, String key, String model) {
        return AiModelSnapshot.builder()
                .purpose(purpose)
                .source(AiModelSnapshot.SOURCE_MANAGED)
                .channelId(3L)
                .modelRecordId(9L)
                .configRevision(2)
                .providerLabel("后台渠道")
                .baseUrl("https://" + host + "/v1")
                .apiKey(key)
                .modelId(model)
                .timeoutMs(30000)
                .retry(0)
                .build();
    }

    @Test
    void managed_binding_url_and_key_are_used_for_interview_calls() {
        AiModelConfigResolver resolver = mock(AiModelConfigResolver.class);
        when(resolver.resolve(eq(AiPurpose.INTERVIEW), any()))
                .thenReturn(managed(AiPurpose.INTERVIEW, "managed.example.com", "managed-key", "managed-model"));
        AtomicReference<ClientRequest> captured = new AtomicReference<>();

        serviceWith(resolver, captured).generateHint("Java 后端", "JD", "简历摘要", "问题", 1);

        ClientRequest request = captured.get();
        assertEquals("https://managed.example.com/v1/chat/completions", request.url().toString());
        assertEquals("Bearer managed-key", request.headers().getFirst("Authorization"));
        verify(resolver).resolve(eq(AiPurpose.INTERVIEW), any());
    }

    @Test
    void report_calls_use_report_binding_not_interview_binding() {
        AiModelConfigResolver resolver = mock(AiModelConfigResolver.class);
        when(resolver.resolve(eq(AiPurpose.INTERVIEW_REPORT), any()))
                .thenReturn(managed(AiPurpose.INTERVIEW_REPORT, "report.example.com", "report-key", "report-model"));
        AtomicReference<ClientRequest> captured = new AtomicReference<>();

        serviceWith(resolver, captured).evaluateInterview("COMPREHENSIVE", "对话记录", "岗位", "简历");

        ClientRequest request = captured.get();
        assertEquals("https://report.example.com/v1/chat/completions", request.url().toString());
        assertEquals("Bearer report-key", request.headers().getFirst("Authorization"));
        verify(resolver).resolve(eq(AiPurpose.INTERVIEW_REPORT), any());
    }

    @Test
    void resume_calls_use_resume_binding_and_keep_native_json_budget() {
        AiModelConfigResolver resolver = mock(AiModelConfigResolver.class);
        AiModelSnapshot snapshot = managed(AiPurpose.RESUME, "resume.example.com", "resume-key", "resume-model");
        when(resolver.resolve(eq(AiPurpose.RESUME), any())).thenReturn(snapshot);

        AiModelTransport transport = mock(AiModelTransport.class);
        when(transport.chatCompletion(any(), any(), anyLong()))
                .thenReturn(Map.of("choices", List.of(Map.of("message", Map.of("content", validResumeJson(88))))));
        DeepSeekService service = new DeepSeekService(transport, resolver, new ObjectMapper(),
                new AiUsageService(null));

        service.optimizeResume("简历正文", "JD", List.of());

        ArgumentCaptor<AiModelSnapshot> snapshotCaptor = ArgumentCaptor.forClass(AiModelSnapshot.class);
        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(transport).chatCompletion(snapshotCaptor.capture(), payloadCaptor.capture(), anyLong());
        assertEquals("resume-model", snapshotCaptor.getValue().getModelId());
        assertEquals("https://resume.example.com/v1", snapshotCaptor.getValue().getBaseUrl());
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = payloadCaptor.getValue();
        assertEquals("resume-model", payload.get("model"));
        assertEquals(32768, payload.get("max_tokens"));
        assertTrue(payload.containsKey("response_format"));
    }

    @Test
    void json_retry_reuses_single_resolved_snapshot_even_if_config_switches() {
        AiModelConfigResolver resolver = mock(AiModelConfigResolver.class);
        AiModelSnapshot first = managed(AiPurpose.RESUME, "first.example.com", "first-key", "model-a");
        AiModelSnapshot second = managed(AiPurpose.RESUME, "second.example.com", "second-key", "model-b");
        AtomicInteger resolveCalls = new AtomicInteger();
        when(resolver.resolve(eq(AiPurpose.RESUME), any())).thenAnswer(invocation ->
                resolveCalls.incrementAndGet() == 1 ? first : second);
        AiModelTransport transport = mock(AiModelTransport.class);
        when(transport.chatCompletion(any(), any(), anyLong())).thenReturn(
                Map.of("choices", List.of(Map.of("message", Map.of("content", "not json")))),
                Map.of("choices", List.of(Map.of("message", Map.of("content", validResumeJson(85))))));
        DeepSeekService service = new DeepSeekService(transport, resolver, new ObjectMapper(),
                new AiUsageService(null));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "deepSeekRequestTimeoutMs", 30000L);

        assertEquals(85, service.optimizeResume("synthetic resume", "synthetic JD", List.of()).getOverallScore());

        assertEquals(1, resolveCalls.get());
        ArgumentCaptor<AiModelSnapshot> snapshotCaptor = ArgumentCaptor.forClass(AiModelSnapshot.class);
        verify(transport, times(2)).chatCompletion(snapshotCaptor.capture(), any(), anyLong());
        assertEquals("model-a", snapshotCaptor.getAllValues().get(0).getModelId());
        assertEquals("model-a", snapshotCaptor.getAllValues().get(1).getModelId());
        assertEquals("first-key", snapshotCaptor.getAllValues().get(1).getApiKey());
    }

    private String validResumeJson(int score) {
        return "{\"overallScore\":" + score + ",\"summary\":\"整体评价\",\"dimensions\":"
                + "[{\"name\":\"完整性\",\"score\":18,\"maxScore\":25,\"comment\":\"点评\"}],"
                + "\"sectionAdvice\":[{\"sectionName\":\"项目经历\",\"originalSummary\":\"概括\","
                + "\"originalText\":\"原文段落\",\"rewrittenText\":\"改写后段落\",\"suggestion\":\"建议\"}]}";
    }
}
