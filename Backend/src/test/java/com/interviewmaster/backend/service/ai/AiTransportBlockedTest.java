package com.interviewmaster.backend.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

/** 出站统一校验：被 guard 拒绝的目标不会发起真实网络请求，并映射为 BLOCKED 错误分类 */
class AiTransportBlockedTest {

    @Test
    void blocked_outbound_is_rejected_before_any_request_is_sent() {
        AtomicBoolean exchangeCalled = new AtomicBoolean(false);
        AiOutboundUrlGuard guard = mock(AiOutboundUrlGuard.class);
        when(guard.assertAllowed(anyString()))
                .thenThrow(new BusinessException(400, "渠道域名不在出站白名单：internal.example.com"));
        AiModelTransport transport = new AiModelTransport(
                WebClient.builder().exchangeFunction(request -> {
                    exchangeCalled.set(true);
                    return Mono.just(ClientResponse.create(HttpStatus.OK)
                            .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                            .body("{}").build());
                }).build(),
                new ObjectMapper(), guard);
        AiModelSnapshot snapshot = AiModelSnapshot.builder()
                .purpose(AiPurpose.QUESTION_REVIEW)
                .source(AiModelSnapshot.SOURCE_MANAGED)
                .channelId(3L)
                .modelRecordId(9L)
                .configRevision(1)
                .providerLabel("后台渠道")
                .baseUrl("https://internal.example.com/v1")
                .apiKey("should-not-leak")
                .modelId("review-model")
                .timeoutMs(1000)
                .retry(0)
                .build();

        AiUpstreamException ex = assertThrows(AiUpstreamException.class,
                () -> transport.chatCompletion(snapshot, Map.of("model", "review-model"), 1000));

        assertEquals(AiUpstreamException.BLOCKED, ex.getErrorCode());
        assertFalse(exchangeCalled.get());
        assertFalse(ex.getMessage().contains("should-not-leak"));
    }
}
