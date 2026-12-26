package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.service.ai.AiModelTransport;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** RR-02：实际简历解析结果必须通过最小业务契约校验，否则进入失败分支 */
class ResumeContractValidationTest {

    private DeepSeekService serviceReturning(String content) {
        AiModelTransport transport = mock(AiModelTransport.class);
        when(transport.chatCompletion(any(), any(), anyLong())).thenReturn(Map.of(
                "choices", List.of(Map.of("finish_reason", "stop",
                        "message", Map.of("content", content)))));
        DeepSeekService service = new DeepSeekService(transport, null, new ObjectMapper(),
                mock(AiUsageService.class));
        ReflectionTestUtils.setField(service, "deepSeekBaseUrl", "https://api.deepseek.com");
        ReflectionTestUtils.setField(service, "deepSeekApiKey", "env-key");
        ReflectionTestUtils.setField(service, "deepSeekModel", "deepseek-v4-flash");
        ReflectionTestUtils.setField(service, "deepSeekRequestTimeoutMs", 30000L);
        ReflectionTestUtils.setField(service, "deepSeekRequestRetry", 0);
        return service;
    }

    @Test
    void resume_without_max_score_or_without_advice_is_rejected() {
        String missingMax = "{\"overallScore\":80,\"summary\":\"总结\",\"dimensions\":["
                + "{\"name\":\"完整性\",\"score\":18,\"comment\":\"点评\"}],"
                + "\"sectionAdvice\":[{\"sectionName\":\"项目经历\",\"originalSummary\":\"概括\","
                + "\"originalText\":\"原文\",\"rewrittenText\":\"改写\",\"suggestion\":\"建议\"}]}";
        BusinessException e1 = assertThrows(BusinessException.class,
                () -> serviceReturning(missingMax).optimizeResume("原文", null, List.of()));
        assertTrue(e1.getMessage().contains("maxScore"));

        String noAdvice = "{\"overallScore\":80,\"summary\":\"总结\",\"dimensions\":["
                + "{\"name\":\"完整性\",\"score\":18,\"maxScore\":25,\"comment\":\"点评\"}],"
                + "\"sectionAdvice\":[]}";
        BusinessException e2 = assertThrows(BusinessException.class,
                () -> serviceReturning(noAdvice).optimizeResume("原文", null, List.of()));
        assertTrue(e2.getMessage().contains("sectionAdvice"));
    }

    @Test
    void wrong_types_or_score_out_of_range_are_rejected_without_infinite_retry() {
        AiModelTransport transport = mock(AiModelTransport.class);
        String badType = "{\"overallScore\":\"abc\",\"summary\":\"总结\"}";
        when(transport.chatCompletion(any(), any(), anyLong())).thenReturn(Map.of(
                "choices", List.of(Map.of("finish_reason", "stop",
                        "message", Map.of("content", badType)))));
        DeepSeekService service = new DeepSeekService(transport, null, new ObjectMapper(),
                mock(AiUsageService.class));
        ReflectionTestUtils.setField(service, "deepSeekBaseUrl", "https://api.deepseek.com");
        ReflectionTestUtils.setField(service, "deepSeekApiKey", "env-key");
        ReflectionTestUtils.setField(service, "deepSeekModel", "deepseek-v4-flash");
        ReflectionTestUtils.setField(service, "deepSeekRequestTimeoutMs", 30000L);
        ReflectionTestUtils.setField(service, "deepSeekRequestRetry", 0);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.optimizeResume("原文", null, List.of()));
        assertTrue(ex.getMessage().contains("overallScore") || ex.getMessage().contains("JSON"));
        verify(transport, times(1)).chatCompletion(any(), any(), anyLong());
    }
}
