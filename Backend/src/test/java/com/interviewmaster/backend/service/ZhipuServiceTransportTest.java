package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.service.ai.AiModelConfigResolver;
import com.interviewmaster.backend.service.ai.AiModelSnapshot;
import com.interviewmaster.backend.service.ai.AiModelTransport;
import com.interviewmaster.backend.service.ai.AiPurpose;
import com.interviewmaster.backend.service.ai.AiUpstreamException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** 题目审核统一走 AiModelTransport：使用快照配置，出站阻断与上游错误脱敏 */
class ZhipuServiceTransportTest {

    private ZhipuService service(AiModelConfigResolver resolver, AiModelTransport transport) {
        ZhipuService service = new ZhipuService(new ObjectMapper(), resolver, transport);
        ReflectionTestUtils.setField(service, "zhipuBaseUrl", "https://open.bigmodel.cn/api/paas/v4");
        ReflectionTestUtils.setField(service, "zhipuApiKey", "env-key");
        ReflectionTestUtils.setField(service, "zhipuModel", "glm-4.7-flashx");
        ReflectionTestUtils.setField(service, "zhipuRequestTimeoutMs", 120000L);
        ReflectionTestUtils.setField(service, "zhipuRequestRetry", 1);
        return service;
    }

    @Test
    void review_question_uses_transport_with_resolved_snapshot() {
        AiModelConfigResolver resolver = mock(AiModelConfigResolver.class);
        AiModelTransport transport = mock(AiModelTransport.class);
        AiModelSnapshot snapshot = AiModelSnapshot.builder()
                .purpose(AiPurpose.QUESTION_REVIEW)
                .source(AiModelSnapshot.SOURCE_MANAGED)
                .channelId(5L)
                .modelRecordId(8L)
                .configRevision(2)
                .providerLabel("审核渠道")
                .baseUrl("https://review.example.com/v1")
                .apiKey("review-key")
                .modelId("review-model")
                .timeoutMs(8000)
                .retry(0)
                .build();
        when(resolver.resolve(eq(AiPurpose.QUESTION_REVIEW), any())).thenReturn(snapshot);
        when(transport.chatCompletion(eq(snapshot), any(), anyLong())).thenReturn(Map.of(
                "choices", List.of(Map.of("message", Map.of(
                        "content", "{\"correct\":true,\"confidence\":9,\"issues\":[]}")))));

        ZhipuService.ReviewResult result = service(resolver, transport).reviewQuestion("题目内容");

        assertTrue(result.isCorrect());
        assertEquals(9, result.getConfidence());
        verify(transport).chatCompletion(eq(snapshot), any(), anyLong());
    }

    @Test
    void blocked_or_upstream_error_returns_sanitized_message_without_body() {
        AiModelConfigResolver resolver = mock(AiModelConfigResolver.class);
        AiModelTransport transport = mock(AiModelTransport.class);
        AiModelSnapshot snapshot = AiModelSnapshot.builder()
                .purpose(AiPurpose.QUESTION_REVIEW)
                .source(AiModelSnapshot.SOURCE_MANAGED)
                .providerLabel("审核渠道")
                .baseUrl("https://review.example.com/v1")
                .apiKey("review-key")
                .modelId("review-model")
                .timeoutMs(8000)
                .retry(0)
                .build();
        when(resolver.resolve(eq(AiPurpose.QUESTION_REVIEW), any())).thenReturn(snapshot);
        when(transport.chatCompletion(eq(snapshot), any(), anyLong()))
                .thenThrow(new AiUpstreamException(AiUpstreamException.BLOCKED, 400,
                        "渠道域名不在出站白名单"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service(resolver, transport).reviewQuestion("题目内容"));
        assertEquals(500, ex.getCode());
        assertTrue(ex.getMessage().contains("请求失败"));
        assertTrue(ex.getMessage().contains("出站白名单"));
    }
}
