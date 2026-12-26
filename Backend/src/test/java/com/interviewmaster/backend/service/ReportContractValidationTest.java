package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.InterviewMessageMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.mapper.ResumeOptimizationMapper;
import com.interviewmaster.backend.mapper.UserMapper;
import com.interviewmaster.backend.model.dto.response.EvaluateInterviewResponse;
import com.interviewmaster.backend.service.ai.AiModelTransport;
import com.interviewmaster.backend.support.TestFeatureProperties;
import com.interviewmaster.backend.support.ValidReportFixtures;
import com.interviewmaster.backend.util.RedisUtil;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.context.ApplicationContext;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

/** RRR-01：真实报告生成与持久化链路必须符合报告最小契约，失败释放锁且不缓存/入库 */
class ReportContractValidationTest {

    private AiModelTransport transport;
    private DeepSeekService deepSeekService;

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private HashOperations<String, Object, Object> hashOps;
    private ListOperations<String, String> listOps;
    private InterviewSessionMapper sessionMapper;
    private InterviewMessageMapper messageMapper;
    private DeepSeekService mockedDeepSeek;
    private InterviewService interviewService;

    private static final Long USER_ID = 17L;
    private static final Long SESSION_ID = 5001L;
    private static final String SESSION_KEY = "interview:session:5001";
    private static final String LOCK_KEY = SESSION_KEY + ":eval_lock";

    @BeforeEach
    void setUp() {
        transport = mock(AiModelTransport.class);
        AiUsageService usageService = mock(AiUsageService.class);
        deepSeekService = new DeepSeekService(transport, null, new ObjectMapper(), usageService);
        ReflectionTestUtils.setField(deepSeekService, "deepSeekBaseUrl", "https://api.deepseek.com");
        ReflectionTestUtils.setField(deepSeekService, "deepSeekApiKey", "env-key");
        ReflectionTestUtils.setField(deepSeekService, "deepSeekModel", "deepseek-v4-flash");
        ReflectionTestUtils.setField(deepSeekService, "deepSeekRequestTimeoutMs", 30000L);
        ReflectionTestUtils.setField(deepSeekService, "deepSeekRequestRetry", 0);

        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        hashOps = mock(HashOperations.class);
        listOps = mock(ListOperations.class);
        sessionMapper = mock(InterviewSessionMapper.class);
        messageMapper = mock(InterviewMessageMapper.class);
        mockedDeepSeek = mock(DeepSeekService.class);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        lenient().when(redisTemplate.opsForHash()).thenReturn(hashOps);
        lenient().when(redisTemplate.opsForList()).thenReturn(listOps);
        lenient().when(valueOps.setIfAbsent(eq(LOCK_KEY), eq("1"), any())).thenReturn(true);
        lenient().when(messageMapper.selectMessagesBySessionId(eq(SESSION_ID)))
                .thenReturn(Collections.emptyList());

        interviewService = new InterviewService(redisTemplate, sessionMapper, messageMapper,
                mock(QuestionMapper.class), mockedDeepSeek, new ObjectMapper(), mock(RedisUtil.class),
                mock(CheckinService.class), mock(UserMapper.class), mock(ResumeOptimizationMapper.class),
                mock(ApplicationContext.class), TestFeatureProperties.allEnabled());
    }

    private void stubRawResponse(String content, String finishReason) {
        Map<String, Object> choice = new HashMap<>();
        choice.put("message", Map.of("content", content));
        if (finishReason != null) {
            choice.put("finish_reason", finishReason);
        }
        when(transport.chatCompletion(any(), any(), anyLong())).thenReturn(Map.of("choices", List.of(choice)));
    }

    private void stubSession(Map<Object, Object> extra) {
        Map<Object, Object> session = new HashMap<>();
        session.put("id", String.valueOf(SESSION_ID));
        session.put("userId", String.valueOf(USER_ID));
        session.put("title", "Java 后端");
        session.put("mode", "COMPREHENSIVE");
        session.put("status", "FINISHED");
        session.put("currentTurn", "3");
        session.putAll(extra);
        lenient().when(hashOps.entries(SESSION_KEY)).thenReturn(session);
    }

    @Test
    void deepseek_evaluate_rejects_total_score_only_and_contract_violations() {
        stubRawResponse("{\"totalScore\":80}", "stop");
        BusinessException onlyScore = assertThrows(BusinessException.class,
                () -> deepSeekService.evaluateInterview("COMPREHENSIVE", "对话记录", "岗位", "简历"));
        assertTrue(onlyScore.getMessage().contains("报告结果不完整"));

        String noMaxScore = ValidReportFixtures.reportJson().replace("\"maxScore\":20,", "");
        stubRawResponse(noMaxScore, "stop");
        BusinessException missingMax = assertThrows(BusinessException.class,
                () -> deepSeekService.evaluateInterview("COMPREHENSIVE", "对话记录", "岗位", "简历"));
        assertTrue(missingMax.getMessage().contains("maxScore"));

        String noEvidence = ValidReportFixtures.reportJson()
                .replace(",\"evidence\":[{\"turnNo\":1,\"quote\":\"候选人原话片段\"}]", "")
                .replace("\"evidenceInsufficient\":false", "\"evidenceInsufficient\":false");
        stubRawResponse(noEvidence, "stop");
        BusinessException missingEvidence = assertThrows(BusinessException.class,
                () -> deepSeekService.evaluateInterview("COMPREHENSIVE", "对话记录", "岗位", "简历"));
        assertTrue(missingEvidence.getMessage().contains("evidence"));

        String fabricated = ValidReportFixtures.insufficientReportJson()
                .replace("\"score\":null", "\"score\":15");
        stubRawResponse(fabricated, "stop");
        BusinessException fabricatedScore = assertThrows(BusinessException.class,
                () -> deepSeekService.evaluateInterview("COMPREHENSIVE", "对话记录", "岗位", "简历"));
        assertTrue(fabricatedScore.getMessage().contains("不能补造分数"));
    }

    @Test
    void report_chat_rejects_length_and_content_filter_without_retry() {
        stubRawResponse(ValidReportFixtures.reportJson(), "length");
        assertThrows(BusinessException.class,
                () -> deepSeekService.evaluateInterview("COMPREHENSIVE", "对话记录", "岗位", "简历"));
        verify(transport, times(1)).chatCompletion(any(), any(), anyLong());

        transport = mock(AiModelTransport.class);
        ReflectionTestUtils.setField(deepSeekService, "aiModelTransport", transport);
        stubRawResponse(ValidReportFixtures.reportJson(), "content_filter");
        BusinessException filtered = assertThrows(BusinessException.class,
                () -> deepSeekService.evaluateInterview("COMPREHENSIVE", "对话记录", "岗位", "简历"));
        assertTrue(filtered.getMessage().contains("content_filter"));
        verify(transport, times(1)).chatCompletion(any(), any(), anyLong());
    }

    @Test
    void report_chat_accepts_valid_scored_and_evidence_insufficient_results() {
        stubRawResponse(ValidReportFixtures.reportJson(), "stop");
        EvaluateInterviewResponse scored = deepSeekService.evaluateInterview(
                "COMPREHENSIVE", "对话记录", "岗位", "简历");
        assertEquals(80, scored.getTotalScore());
        assertEquals(1, scored.getDimensions().size());
        assertNotNull(scored.getDimensions().get(0).getEvidence());

        transport = mock(AiModelTransport.class);
        ReflectionTestUtils.setField(deepSeekService, "aiModelTransport", transport);
        stubRawResponse(ValidReportFixtures.insufficientReportJson(), "stop");
        EvaluateInterviewResponse insufficient = deepSeekService.evaluateInterview(
                "COMPREHENSIVE", "对话记录", "岗位", "简历");
        assertNull(insufficient.getDimensions().get(0).getScore());
        assertEquals(Boolean.TRUE, insufficient.getDimensions().get(0).getEvidenceInsufficient());
    }

    @Test
    void interview_service_does_not_cache_or_persist_invalid_report_and_releases_lock_for_retry() {
        stubSession(Collections.emptyMap());
        EvaluateInterviewResponse invalid = new EvaluateInterviewResponse();
        invalid.setTotalScore(80);
        when(mockedDeepSeek.evaluateInterview(any(), any(), any(), any(), any(), any()))
                .thenReturn(invalid);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.evaluate(USER_ID, SESSION_ID));

        assertTrue(ex.getMessage().contains("报告结果不完整"));
        verify(redisTemplate).delete(LOCK_KEY);
        verify(hashOps, never()).put(eq(SESSION_KEY), eq("evaluation"), any());
        verify(sessionMapper, never()).upsertEvaluation(eq(SESSION_ID), anyString());

        // 用户重试同一入口：拿到合规报告后正常成功并持久化
        when(mockedDeepSeek.evaluateInterview(any(), any(), any(), any(), any(), any()))
                .thenReturn(ValidReportFixtures.report());
        EvaluateInterviewResponse retried = interviewService.evaluate(USER_ID, SESSION_ID);
        assertEquals(80, retried.getTotalScore());
        verify(sessionMapper, times(1)).upsertEvaluation(eq(SESSION_ID), anyString());
    }

    @Test
    void interview_service_keeps_existing_historical_report_readable() {
        Map<Object, Object> extra = new HashMap<>();
        extra.put("evaluation", "{\"totalScore\":80}");
        stubSession(extra);

        EvaluateInterviewResponse cached = interviewService.evaluate(USER_ID, SESSION_ID);

        assertNotNull(cached);
        assertEquals(80, cached.getTotalScore());
        verify(mockedDeepSeek, never()).evaluateInterview(any(), any(), any(), any(), any(), any());
    }
}
