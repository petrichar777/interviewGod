package com.interviewmaster.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.service.ai.AiConfigProperties;
import com.interviewmaster.backend.service.ai.AiModelTransport;
import com.interviewmaster.backend.service.ai.AiOutboundUrlGuard;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ResumeJsonRetryTest {
    private DeepSeekService service(ExchangeFunction exchange, AiUsageService usage) {
        AiOutboundUrlGuard guard = new AiOutboundUrlGuard(new AiConfigProperties());
        AiModelTransport transport = new AiModelTransport(
                WebClient.builder().exchangeFunction(exchange).build(), new ObjectMapper(), guard);
        DeepSeekService service = new DeepSeekService(transport, null, new ObjectMapper(), usage);
        ReflectionTestUtils.setField(service, "deepSeekApiKey", "test-only");
        ReflectionTestUtils.setField(service, "deepSeekBaseUrl", "http://localhost");
        ReflectionTestUtils.setField(service, "deepSeekModel", "test-model");
        ReflectionTestUtils.setField(service, "deepSeekRequestTimeoutMs", 1000L);
        ReflectionTestUtils.setField(service, "deepSeekRequestRetry", 0);
        return service;
    }

    @Test
    void retries_malformed_json_once_and_records_resume_usage() {
        AtomicInteger count = new AtomicInteger();
        AiUsageService usage = mock(AiUsageService.class);
        ExchangeFunction exchange = request -> {
            String content = count.incrementAndGet() == 1 ? "not json" : resumeContent();
            try {
                String body = new ObjectMapper().writeValueAsString(java.util.Map.of(
                        "choices", List.of(java.util.Map.of("message", java.util.Map.of("content", content))),
                        "usage", java.util.Map.of("prompt_tokens", 10, "completion_tokens", 20)));
                return Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", MediaType.APPLICATION_JSON_VALUE).body(body).build());
            } catch (Exception ex) { return Mono.error(ex); }
        };
        assertEquals(85, service(exchange, usage).optimizeResume("synthetic resume", "synthetic JD", List.of()).getOverallScore());
        assertEquals(2, count.get());
        verify(usage, times(2)).record(AiUsageService.SCOPE_RESUME, 10L, 20L);
    }

    @Test
    void malformed_json_twice_fails_without_unbounded_retry() {
        AtomicInteger count = new AtomicInteger();
        ExchangeFunction exchange = request -> {
            count.incrementAndGet();
            return Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .body("{\"choices\":[{\"message\":{\"content\":\"bad\"}}]}").build());
        };
        DeepSeekService service = service(exchange, mock(AiUsageService.class));
        assertThrows(BusinessException.class, () -> service.optimizeResume("synthetic resume", "JD", List.of()));
        assertEquals(2, count.get());
    }

    @Test
    void null_and_empty_objects_are_rejected() {
        AtomicInteger count = new AtomicInteger();
        ExchangeFunction exchange = request -> {
            String content = count.incrementAndGet() == 1 ? "null" : "{}";
            try {
                String body = new ObjectMapper().writeValueAsString(java.util.Map.of(
                        "choices", List.of(java.util.Map.of("message", java.util.Map.of("content", content)))));
                return Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", MediaType.APPLICATION_JSON_VALUE).body(body).build());
            } catch (Exception ex) { return Mono.error(ex); }
        };
        DeepSeekService service = service(exchange, mock(AiUsageService.class));
        assertThrows(BusinessException.class, () -> service.optimizeResume("synthetic resume", "JD", List.of()));
        assertEquals(2, count.get());
    }

    @Test
    void truncated_result_is_not_accepted_or_retried() {
        AtomicInteger count = new AtomicInteger();
        ExchangeFunction exchange = request -> {
            count.incrementAndGet();
            return Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .body("{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"{}\"}}]}").build());
        };
        DeepSeekService service = service(exchange, mock(AiUsageService.class));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.optimizeResume("synthetic resume", "JD", List.of()));
        assertTrue(ex.getMessage().contains("截断"));
        assertEquals(1, count.get());
    }

    private String resumeContent() {
        return "{\"overallScore\":85,\"summary\":\"整体评价\",\"dimensions\":"
                + "[{\"name\":\"完整性\",\"score\":18,\"maxScore\":25,\"comment\":\"点评\"}],"
                + "\"sectionAdvice\":[{\"sectionName\":\"项目经历\",\"originalSummary\":\"概括\","
                + "\"originalText\":\"原文段落\",\"rewrittenText\":\"改写后段落\",\"suggestion\":\"建议\"}]}";
    }
}
