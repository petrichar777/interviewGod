package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.config.InterviewFeatureProperties;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.InterviewMessageMapper;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.mapper.ResumeOptimizationMapper;
import com.interviewmaster.backend.mapper.UserMapper;
import com.interviewmaster.backend.model.InterviewPhase;
import com.interviewmaster.backend.model.InterviewTurnPlan;
import com.interviewmaster.backend.model.InterviewTurnPolicy;
import com.interviewmaster.backend.model.dto.request.CreateInterviewSessionRequest;
import com.interviewmaster.backend.model.dto.request.SubmitInterviewAnswerRequest;
import com.interviewmaster.backend.model.dto.response.CreateInterviewSessionResponse;
import com.interviewmaster.backend.support.TestFeatureProperties;
import com.interviewmaster.backend.util.RedisUtil;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/**
 * T-02 会话状态机、T-03 开关灰度的验收测试（排期 Sprint 0）。
 */
@ExtendWith(MockitoExtension.class)
class ExperienceUpgradeFoundationTest {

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
        lenient().when(checkinService.getContinuousDays(anyLong())).thenReturn(0);
        interviewService = newService(TestFeatureProperties.allEnabled());
    }

    private InterviewService newService(InterviewFeatureProperties properties) {
        return new InterviewService(stringRedisTemplate, interviewSessionMapper, interviewMessageMapper, questionMapper,
                deepSeekService, new ObjectMapper(), redisUtil, checkinService, userMapper,
                resumeOptimizationMapper, applicationContext, properties);
    }

    // ── 阶段状态机 ──

    @Test
    @DisplayName("T-02：阶段迁移只允许声明的路径，终态不可回退")
    void phase_transitions_are_declared() {
        assertTrue(InterviewPhase.INIT.canAdvanceTo(InterviewPhase.OPENING));
        assertTrue(InterviewPhase.OPENING.canAdvanceTo(InterviewPhase.QA));
        assertTrue(InterviewPhase.QA.canAdvanceTo(InterviewPhase.REVERSE_QA));
        assertTrue(InterviewPhase.REVERSE_QA.canAdvanceTo(InterviewPhase.EVALUATING));

        assertFalse(InterviewPhase.QA.canAdvanceTo(InterviewPhase.OPENING));
        assertFalse(InterviewPhase.EVALUATING.canAdvanceTo(InterviewPhase.QA));
        assertFalse(InterviewPhase.INIT.canAdvanceTo(InterviewPhase.REVERSE_QA));
    }

    @Test
    @DisplayName("T-02：历史会话 phase 为空时按旧版语义返回 null，不抛异常")
    void legacy_session_without_phase_is_null() {
        Map<Object, Object> sessionData = new HashMap<>();
        sessionData.put("status", "FINISHED");

        assertNull(interviewService.resolvePhase(sessionData));
        assertNull(InterviewPhase.from(""));
        assertNull(InterviewPhase.from("NOT_A_PHASE"));
    }

    @Test
    @DisplayName("T-02：非法迁移被拒绝且不落库")
    void illegal_transition_is_rejected() {
        when(hashOperations.get("interview:session:900", "interviewPhase")).thenReturn("EVALUATING");

        boolean advanced = interviewService.advancePhase(900L, InterviewPhase.QA);

        assertFalse(advanced);
        verify(hashOperations, never()).putAll(eq("interview:session:900"), anyMap());
        verify(interviewSessionMapper, never()).updateInterviewPhase(anyLong(), anyString());
    }

    @Test
    @DisplayName("T-02：合法迁移同时写 Redis 与数据库")
    void legal_transition_persists_both_sides() {
        when(hashOperations.get("interview:session:901", "interviewPhase")).thenReturn("QA");

        boolean advanced = interviewService.advancePhase(901L, InterviewPhase.REVERSE_QA);

        assertTrue(advanced);
        verify(hashOperations).putAll(eq("interview:session:901"), anyMap());
        verify(interviewSessionMapper).updateInterviewPhase(901L, "REVERSE_QA");
    }

    // ── 轮次策略派生 ──

    @Test
    @DisplayName("T-02：专项会话由来源字段派生固定 3 轮且不早停，无法构造早停组合")
    void retrain_policy_derives_fixed_three_turns() {
        InterviewTurnPolicy retrain = InterviewTurnPolicy.of(true, 6);
        assertEquals(InterviewTurnPolicy.STRATEGY_FIXED_3, retrain.getTurnStrategy());
        assertEquals(3, retrain.getTurnLimit());
        assertFalse(retrain.isEarlyStop());
        assertFalse(retrain.isCountInStats());
        // 第 1 轮就覆盖也不能提前结束
        assertFalse(retrain.isTurnLimitReached(1));
        assertTrue(retrain.isTurnLimitReached(3));

        // T-12/T-14：非专项场次默认考纲驱动；没有轮次计划时（T-14 降级）退化为固定轮次
        InterviewTurnPolicy normal = InterviewTurnPolicy.of(false, 6,
                com.interviewmaster.backend.model.InterviewTurnPlan.fromAbilities(java.util.List.of("A", "B", "C")));
        assertEquals(InterviewTurnPolicy.STRATEGY_COVERAGE_DRIVEN, normal.getTurnStrategy());
        assertEquals(8, normal.getTurnLimit());

        InterviewTurnPolicy fallback = InterviewTurnPolicy.of(false, 6);
        assertEquals(InterviewTurnPolicy.STRATEGY_FIXED, fallback.getTurnStrategy());
        assertEquals(6, fallback.getTurnLimit());
        assertTrue(normal.isEarlyStop());
        assertTrue(normal.isCountInStats());
    }

    @Test
    @DisplayName("T-02：retrain_from_session_id 非空即专项，resolveTurnPolicy 端口径一致")
    void retrain_flag_derives_from_source_session() {
        Map<Object, Object> retrainSession = new HashMap<>();
        retrainSession.put("retrainFromSessionId", "7001");
        assertTrue(interviewService.isRetrainSession(retrainSession));
        assertEquals(3, interviewService.resolveTurnPolicy(retrainSession).getTurnLimit());

        Map<Object, Object> normalSession = new HashMap<>();
        normalSession.put("retrainFromSessionId", "");
        assertFalse(interviewService.isRetrainSession(normalSession));
        // T-14：普通场次按覆盖清单派生轮次；清单为空（预检未完成）时降级为固定 6 轮
        assertEquals(6, interviewService.resolveTurnPolicy(normalSession).getTurnLimit());
        assertEquals(InterviewTurnPolicy.STRATEGY_FIXED,
                interviewService.resolveTurnPolicy(normalSession).getTurnStrategy());
    }

    // ── 作答阶段的入口校验 ──

    @Test
    @DisplayName("T-02：评估阶段与反问阶段的作答请求被拒绝，不依赖前端隐藏")
    void submit_answer_rejected_after_evaluating() {
        Map<Object, Object> sessionData = baseSession("IN_PROGRESS");
        sessionData.put("interviewPhase", "EVALUATING");
        when(hashOperations.entries("interview:session:902")).thenReturn(sessionData);

        SubmitInterviewAnswerRequest request = new SubmitInterviewAnswerRequest();
        request.setContent("再补充一点");
        request.setTurnNo(2);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.submitAnswer(1L, 902L, request));
        assertEquals(409, ex.getCode());
    }

    @Test
    @DisplayName("T-02：反问阶段的作答请求被拒绝")
    void submit_answer_rejected_in_reverse_qa() {
        Map<Object, Object> sessionData = baseSession("IN_PROGRESS");
        sessionData.put("interviewPhase", "REVERSE_QA");
        when(hashOperations.entries("interview:session:903")).thenReturn(sessionData);

        SubmitInterviewAnswerRequest request = new SubmitInterviewAnswerRequest();
        request.setContent("再补充一点");
        request.setTurnNo(2);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.submitAnswer(1L, 903L, request));
        assertEquals(409, ex.getCode());
    }

    // ── 开关与灰度 ──

    @Test
    @DisplayName("T-03：percent=0 时所有功能位关闭；percent=100 时全开")
    void rollout_percent_boundaries() {
        InterviewFeatureProperties disabled = TestFeatureProperties.allDisabled();
        assertFalse(disabled.inRollout(disabled.getTrainingMode(), 1L));

        InterviewFeatureProperties enabled = TestFeatureProperties.allEnabled();
        assertTrue(enabled.inRollout(enabled.getTrainingMode(), 1L));
        assertFalse(enabled.inRollout(null, 1L));
        assertFalse(enabled.inRollout(enabled.getTrainingMode(), null));
    }

    @Test
    @DisplayName("T-03：按 userId % 100 稳定分桶，10% 放量约 1/10 且同一用户结果固定")
    void rollout_is_stable_bucketing() {
        InterviewFeatureProperties properties = TestFeatureProperties.allEnabled();
        properties.setTrainingMode(TestFeatureProperties.rollout(10));

        int hits = 0;
        for (long userId = 1; userId <= 100; userId++) {
            boolean first = properties.inRollout(properties.getTrainingMode(), userId);
            boolean second = properties.inRollout(properties.getTrainingMode(), userId);
            assertEquals(first, second, "同一用户多次计算必须一致");
            if (first) {
                hits++;
            }
        }
        assertEquals(10, hits);
    }

    @Test
    @DisplayName("T-03：开关未放开时 TRAINING 入参强制回落 FULL_SIM")
    void training_mode_falls_back_when_flag_off() {
        InterviewService disabledService = newService(TestFeatureProperties.allDisabled());
        when(valueOperations.increment("interview:seq:session")).thenReturn(801L);
        when(valueOperations.increment("interview:seq:message")).thenReturn(1801L);

        CreateInterviewSessionRequest request = comprehensiveRequest();
        request.setSimulationMode("TRAINING");

        CreateInterviewSessionResponse response = disabledService.createSession(5L, request);

        assertEquals("FULL_SIM", response.getSimulationMode());
        assertEquals(Boolean.FALSE, response.getFeatureFlags().getTrainingMode());
        // T-11：创建后先进入预检阶段，开场首问在预检提交后下发
        assertEquals("PRECHECK", response.getInterviewPhase());
    }

    @Test
    @DisplayName("T-03：开关放开时训练模式被保留并进入会话")
    void training_mode_persisted_when_flag_on() {
        when(valueOperations.increment("interview:seq:session")).thenReturn(802L);
        when(valueOperations.increment("interview:seq:message")).thenReturn(1802L);

        CreateInterviewSessionRequest request = comprehensiveRequest();
        request.setSimulationMode("TRAINING");

        CreateInterviewSessionResponse response = interviewService.createSession(5L, request);

        assertEquals("TRAINING", response.getSimulationMode());
        assertEquals(Boolean.TRUE, response.getFeatureFlags().getTrainingMode());
    }

    @Test
    @DisplayName("T-03：非法 simulationMode 直接报参数错误")
    void invalid_simulation_mode_rejected() {
        CreateInterviewSessionRequest request = comprehensiveRequest();
        request.setSimulationMode("HALF_SIM");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.createSession(5L, request));
        assertTrue(ex.getMessage().contains("simulationMode"));
    }

    private CreateInterviewSessionRequest comprehensiveRequest() {
        CreateInterviewSessionRequest request = new CreateInterviewSessionRequest();
        request.setJobTitle("Java 后端开发");
        request.setJdText("熟悉 Java 与 Spring");
        request.setExtractedResumeText("两年后端项目经验");
        request.setMode("COMPREHENSIVE");
        request.setStyle("GUIDED");
        return request;
    }

    private Map<Object, Object> baseSession(String status) {
        Map<Object, Object> sessionData = new HashMap<>();
        sessionData.put("id", "902");
        sessionData.put("userId", "1");
        sessionData.put("title", "Java 后端开发 - 模拟面试");
        sessionData.put("mode", "COMPREHENSIVE");
        sessionData.put("style", "GUIDED");
        sessionData.put("status", status);
        sessionData.put("currentTurn", "2");
        sessionData.put("startedAt", "2026-12-02T10:00:00");
        return sessionData;
    }
}
