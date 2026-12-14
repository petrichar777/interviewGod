package com.interviewmaster.backend.service;
import static org.junit.jupiter.api.Assertions.assertFalse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.InterviewMessageMapper;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.mapper.ResumeOptimizationMapper;
import com.interviewmaster.backend.mapper.UserMapper;
import com.interviewmaster.backend.model.dto.request.InterviewReverseQaRequest;
import com.interviewmaster.backend.model.dto.response.InterviewReverseQaResponse;
import com.interviewmaster.backend.support.TestFeatureProperties;
import com.interviewmaster.backend.util.RedisUtil;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/**
 * T-13 反问环节的验收测试。
 */
@ExtendWith(MockitoExtension.class)
class ReverseQaTest {

    private static final Long SESSION_ID = 4001L;
    private static final Long USER_ID = 13L;
    private static final String SESSION_KEY = "interview:session:4001";

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    @Mock
    private ListOperations<String, String> listOperations;

    @Mock
    private InterviewSessionMapper interviewSessionMapper;

    @Mock
    private InterviewMessageMapper interviewMessageMapper;
    @Mock
    private QuestionMapper questionMapper;

    @Mock
    private DeepSeekService deepSeekService;

    @Mock
    private RedisUtil redisUtil;

    @Mock
    private CheckinService checkinService;

    @Mock
    private UserMapper userMapper;

    @Mock
    private ResumeOptimizationMapper resumeOptimizationMapper;

    @Mock
    private ApplicationContext applicationContext;

    private InterviewService interviewService;

    @BeforeEach
    void setUp() {
        lenient().when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        lenient().when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        lenient().when(stringRedisTemplate.opsForList()).thenReturn(listOperations);
        lenient().when(valueOperations.increment("interview:seq:message")).thenReturn(8101L);
        lenient().when(valueOperations.setIfAbsent(anyString(), anyString(), any()))
                .thenReturn(true);
        lenient().when(valueOperations.setIfAbsent(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);
        interviewService = new InterviewService(stringRedisTemplate, interviewSessionMapper, interviewMessageMapper, questionMapper,
                deepSeekService, new ObjectMapper(), redisUtil, checkinService, userMapper,
                resumeOptimizationMapper, applicationContext, TestFeatureProperties.allEnabled());
    }

    private Map<Object, Object> reverseQaSession() {
        Map<Object, Object> session = new HashMap<>();
        session.put("id", String.valueOf(SESSION_ID));
        session.put("userId", String.valueOf(USER_ID));
        session.put("title", "Java 后端开发 - 模拟面试");
        session.put("mode", "COMPREHENSIVE");
        session.put("style", "GUIDED");
        session.put("status", "IN_PROGRESS");
        session.put("interviewPhase", "REVERSE_QA");
        session.put("simulationMode", "FULL_SIM");
        session.put("currentTurn", "5");
        session.put("reverseQaSuggestions", "[\"这个岗位半年后怎么衡量做得好不好？\"]");
        session.put("reverseQaStatus", "READY");
        return session;
    }

    @Test
    @DisplayName("T-13：查询反问状态返回建议卡片与阶段")
    void get_reverse_qa_returns_suggestions() {
        when_hashEntries(reverseQaSession());

        InterviewReverseQaResponse response = interviewService.getReverseQa(USER_ID, SESSION_ID);

        assertEquals("READY", response.getStatus());
        assertEquals(1, response.getSuggestions().size());
        assertEquals("REVERSE_QA", response.getInterviewPhase());
        assertTrue(response.getSkipped() == null || !response.getSkipped());
    }

    @Test
    @DisplayName("T-13：提交反问后写入记录并结束会话进入评估")
    void submit_reverse_question_finishes_session() {
        when_hashEntries(reverseQaSession());
        InterviewReverseQaRequest request = new InterviewReverseQaRequest();
        request.setQuestion("团队怎么决定技术选型？");

        interviewService.submitReverseQa(USER_ID, SESSION_ID, request);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(hashOperations, atLeastOnce()).putAll(eq(SESSION_KEY), captor.capture());
        Map<String, String> payload = captor.getAllValues().stream()
                .filter(map -> map.containsKey("reverseQaUser"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("未找到反问记录写入"));
        assertEquals("团队怎么决定技术选型？", payload.get("reverseQaUser"));
        assertEquals("false", payload.get("reverseQaSkipped"));
        // 反问记录落库
        verify(interviewSessionMapper, org.mockito.Mockito.atLeastOnce()).patchReverseQa(eq(SESSION_ID), anyString());
    }

    @Test
    @DisplayName("T-13：跳过反问记录 skipped=true")
    void skip_reverse_question() {
        when_hashEntries(reverseQaSession());
        InterviewReverseQaRequest request = new InterviewReverseQaRequest();
        request.setSkipped(true);

        interviewService.submitReverseQa(USER_ID, SESSION_ID, request);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(hashOperations, atLeastOnce()).putAll(eq(SESSION_KEY), captor.capture());
        Map<String, String> payload = captor.getAllValues().stream()
                .filter(map -> map.containsKey("reverseQaSkipped"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("未找到反问记录写入"));
        assertEquals("true", payload.get("reverseQaSkipped"));
    }

    @Test
    @DisplayName("T-13：非反问阶段提交被拒；既没写反问也没跳过报参数错误")
    void reverse_qa_guards() {
        Map<Object, Object> session = reverseQaSession();
        session.put("interviewPhase", "QA");
        when_hashEntries(session);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.submitReverseQa(USER_ID, SESSION_ID, new InterviewReverseQaRequest()));
        assertEquals(409, ex.getCode());

        when_hashEntries(reverseQaSession());
        BusinessException empty = assertThrows(BusinessException.class,
                () -> interviewService.submitReverseQa(USER_ID, SESSION_ID, new InterviewReverseQaRequest()));
        assertEquals(400, empty.getCode());
        assertTrue(empty.getMessage().contains("反问"));
    }

    @Test
    @DisplayName("T-13：反问写入评估输入，且不计入维度评分")
    void reverse_question_goes_into_evaluation() {
        Map<Object, Object> session = reverseQaSession();
        session.put("reverseQaUser", "团队怎么决定技术选型？");
        when_hashEntries(session);
        when(interviewMessageMapper.selectMessagesBySessionId(SESSION_ID)).thenReturn(List.of());
        lenient().when(deepSeekService.evaluateInterview(any(), any(), any(), any(), any(), any()))
                .thenReturn(new com.interviewmaster.backend.model.dto.response.EvaluateInterviewResponse());

        interviewService.evaluate(USER_ID, SESSION_ID);

        ArgumentCaptor<String> conversation = ArgumentCaptor.forClass(String.class);
        verify(deepSeekService).evaluateInterview(any(), conversation.capture(), any(), any(),
                any(), org.mockito.ArgumentMatchers.isNull());
        assertFalse(conversation.getValue().contains("团队怎么决定技术选型？"));
    }

    @Test
    @DisplayName("T-13：反问建议生成失败时用模板兜底，不留空白")
    void reverse_suggestions_fallback() {
        List<String> fallback = interviewService.fallbackReverseQuestions();
        assertNotNull(fallback);
        assertEquals(3, fallback.size());
    }

    private void when_hashEntries(Map<Object, Object> session) {
        lenient().when(hashOperations.entries(SESSION_KEY)).thenReturn(session);
    }
}
