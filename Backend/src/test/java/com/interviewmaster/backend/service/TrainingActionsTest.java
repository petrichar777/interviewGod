package com.interviewmaster.backend.service;
import static org.mockito.ArgumentMatchers.any;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.InterviewMessageMapper;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.mapper.ResumeOptimizationMapper;
import com.interviewmaster.backend.mapper.UserMapper;
import com.interviewmaster.backend.model.dto.request.InterviewActionRequest;
import com.interviewmaster.backend.model.dto.response.InterviewActionResponse;
import com.interviewmaster.backend.support.TestFeatureProperties;
import com.interviewmaster.backend.util.RedisUtil;
import java.util.HashMap;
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
 * T-09 作答用时、T-10 训练动作的验收测试。
 */
@ExtendWith(MockitoExtension.class)
class TrainingActionsTest {

    private static final Long SESSION_ID = 1001L;
    private static final Long USER_ID = 7L;
    private static final String SESSION_KEY = "interview:session:1001";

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
        lenient().when(valueOperations.increment("interview:seq:message")).thenReturn(9001L);
        lenient().when(valueOperations.setIfAbsent(anyString(), anyString(), any())).thenReturn(true);
        lenient().when(hashOperations.get(SESSION_KEY, "interviewPhase")).thenReturn("QA");
        interviewService = new InterviewService(stringRedisTemplate, interviewSessionMapper, interviewMessageMapper, questionMapper,
                deepSeekService, new ObjectMapper(), redisUtil, checkinService, userMapper,
                resumeOptimizationMapper, applicationContext, TestFeatureProperties.allEnabled());
    }

    private Map<Object, Object> trainingSession() {
        Map<Object, Object> session = new HashMap<>();
        session.put("id", String.valueOf(SESSION_ID));
        session.put("userId", String.valueOf(USER_ID));
        session.put("title", "Java 后端开发 - 模拟面试");
        session.put("mode", "COMPREHENSIVE");
        session.put("style", "GUIDED");
        session.put("status", "IN_PROGRESS");
        session.put("interviewPhase", "QA");
        session.put("simulationMode", "TRAINING");
        session.put("currentTurn", "2");
        session.put("resumeContext", "两年 Java 后端");
        session.put("jdText", "熟悉 Spring 与 Redis");
        return session;
    }

    private InterviewActionRequest request(String type) {
        InterviewActionRequest request = new InterviewActionRequest();
        request.setType(type);
        return request;
    }

    @Test
    @DisplayName("T-10：训练模式给提示返回内容、剩余次数 -1、本轮评级封顶")
    void hint_in_training_mode() {
        when(hashOperations.entries(SESSION_KEY)).thenReturn(trainingSession());
        when(deepSeekService.generateHint(anyString(), anyString(), anyString(), anyString(), eq(2)))
                .thenReturn("先从结论说起，再补一个量化结果。");

        InterviewActionResponse response = interviewService.runAction(USER_ID, SESSION_ID, request("HINT"));

        assertEquals("HINT", response.getType());
        assertEquals(1, response.getRemaining());
        assertTrue(response.getCapped());
        assertFalse(response.getDegraded());
        assertTrue(response.getContent().contains("结论"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(hashOperations).putAll(eq(SESSION_KEY), captor.capture());
        assertEquals("1", captor.getValue().get("actionUsed:hint"));
        assertEquals("IMPROVE", captor.getValue().get("reviewCap:2"));
    }

    @Test
    @DisplayName("T-10：全真模式直调被拒（NFR-08），不靠前端隐藏")
    void reject_in_full_sim_mode() {
        Map<Object, Object> session = trainingSession();
        session.put("simulationMode", "FULL_SIM");
        when(hashOperations.entries(SESSION_KEY)).thenReturn(session);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.runAction(USER_ID, SESSION_ID, request("HINT")));
        assertEquals(403, ex.getCode());
        assertTrue(ex.getMessage().contains("训练模式"));
    }

    @Test
    @DisplayName("T-10：次数用尽后拒绝，第二次提示仍返回剩余 0")
    void limit_per_action() {
        when(hashOperations.entries(SESSION_KEY)).thenReturn(trainingSession());
        when(hashOperations.get(SESSION_KEY, "actionUsed:hint")).thenReturn("1");
        when(deepSeekService.generateHint(anyString(), anyString(), anyString(), anyString(), eq(2)))
                .thenReturn("再补一个对比数据。");

        InterviewActionResponse second = interviewService.runAction(USER_ID, SESSION_ID, request("HINT"));
        assertEquals(0, second.getRemaining());

        when(hashOperations.get(SESSION_KEY, "actionUsed:hint")).thenReturn("2");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.runAction(USER_ID, SESSION_ID, request("HINT")));
        assertEquals(409, ex.getCode());
        assertTrue(ex.getMessage().contains("次数已用完"));
    }

    @Test
    @DisplayName("T-10：模型失败时走模板降级并标记 degraded")
    void fallback_when_model_fails() {
        when(hashOperations.entries(SESSION_KEY)).thenReturn(trainingSession());
        when(deepSeekService.generateRephrase(anyString(), anyString(), eq(2)))
                .thenThrow(new RuntimeException("timeout"));

        InterviewActionResponse response = interviewService.runAction(USER_ID, SESSION_ID, request("REPHRASE"));

        assertTrue(response.getDegraded());
        assertTrue(response.getContent().contains("换个角度"));
        assertEquals(1, response.getRemaining());
    }

    @Test
    @DisplayName("T-10：非法动作类型报参数错误")
    void invalid_action_type() {
        when(hashOperations.entries(SESSION_KEY)).thenReturn(trainingSession());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.runAction(USER_ID, SESSION_ID, request("SKIP")));
        assertTrue(ex.getMessage().contains("HINT/REPHRASE"));
    }

    @Test
    @DisplayName("T-10：反问阶段不允许训练动作")
    void reject_in_reverse_qa_phase() {
        Map<Object, Object> session = trainingSession();
        session.put("interviewPhase", "REVERSE_QA");
        when(hashOperations.entries(SESSION_KEY)).thenReturn(session);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.runAction(USER_ID, SESSION_ID, request("HINT")));
        assertEquals(409, ex.getCode());
    }

    @Test
    @DisplayName("T-10：用过提示的轮次评级被封顶为 IMPROVE")
    void review_type_capped_to_improve() {
        when(hashOperations.get(SESSION_KEY, "reviewCap:3")).thenReturn("IMPROVE");
        when(hashOperations.get(SESSION_KEY, "reviewCap:4")).thenReturn(null);

        assertEquals("IMPROVE", interviewService.applyReviewTypeCap(SESSION_ID, 3, "POSITIVE"));
        assertEquals("NEUTRAL", interviewService.applyReviewTypeCap(SESSION_ID, 3, "NEUTRAL"));
        assertEquals("POSITIVE", interviewService.applyReviewTypeCap(SESSION_ID, 4, "POSITIVE"));
    }

    @Test
    @DisplayName("T-09：会话 hash 中的各轮用时被解析为轮次 -> 毫秒")
    void resolve_question_durations() {
        Map<Object, Object> session = trainingSession();
        session.put("durationMs:1", "95000");
        session.put("durationMs:2", "180000");
        session.put("currentTurn", "3");

        Map<Integer, Long> durations = interviewService.resolveQuestionDurations(session);

        assertEquals(2, durations.size());
        assertEquals(95000L, durations.get(1));
        assertEquals(180000L, durations.get(2));
        assertTrue(interviewService.resolveQuestionDurations(new HashMap<>()).isEmpty());
    }
    @Test
    void concurrent_action_is_rejected_before_generation() {
        when(hashOperations.entries(SESSION_KEY)).thenReturn(trainingSession());
        when(valueOperations.setIfAbsent(anyString(), anyString(), any())).thenReturn(false);
        BusinessException error = assertThrows(BusinessException.class,
                () -> interviewService.runAction(USER_ID, SESSION_ID, request("HINT")));
        assertEquals(409, error.getCode());
        org.mockito.Mockito.verifyNoInteractions(deepSeekService);
    }

    @Test
    void rephrase_consumes_the_current_turn_and_marks_a_skip() {
        when(hashOperations.entries(SESSION_KEY)).thenReturn(trainingSession());
        when(deepSeekService.generateRephrase(anyString(), anyString(), eq(2))).thenReturn("换个角度解释这个场景。");
        var response = interviewService.runAction(USER_ID, SESSION_ID, request("REPHRASE"));
        assertEquals(3, response.getTurnNo());
        verify(interviewMessageMapper).insertMessage(any(), eq(SESSION_ID), eq("user"), eq("SKIP"), eq(2), anyString(), any(), anyString());
    }

}
