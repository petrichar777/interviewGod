package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.mapper.InterviewMessageMapper;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.mapper.ResumeOptimizationMapper;
import com.interviewmaster.backend.mapper.UserMapper;
import com.interviewmaster.backend.model.InterviewTurnPlan;
import com.interviewmaster.backend.model.InterviewTurnPolicy;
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
 * T-14 降级策略的验收测试。
 */
@ExtendWith(MockitoExtension.class)
class DegradedStrategyTest {

    private static final Long SESSION_ID = 5001L;
    private static final Long USER_ID = 17L;
    private static final String SESSION_KEY = "interview:session:5001";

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
        interviewService = new InterviewService(stringRedisTemplate, interviewSessionMapper, interviewMessageMapper, questionMapper,
                deepSeekService, new ObjectMapper(), redisUtil, checkinService, userMapper,
                resumeOptimizationMapper, applicationContext, TestFeatureProperties.allEnabled());
    }

    private Map<Object, Object> baseSession() {
        Map<Object, Object> session = new HashMap<>();
        session.put("id", String.valueOf(SESSION_ID));
        session.put("userId", String.valueOf(USER_ID));
        session.put("title", "Java 后端开发 - 模拟面试");
        session.put("mode", "COMPREHENSIVE");
        session.put("status", "IN_PROGRESS");
        session.put("currentTurn", "1");
        session.put("ffCoverageDriven", "true");
        session.put("ffTrainingMode", "true");
        session.put("ffPrescriptionReport", "true");
        return session;
    }

    @Test
    @DisplayName("T-14：预检降级（清单为空）时按固定 6 轮，不考纲驱动")
    void degraded_session_uses_fixed_turns() {
        Map<Object, Object> session = baseSession();
        session.put("coverageDriven", "false");
        session.put("precheckStatus", "EMPTY");
        session.put("coverageStatus", "EMPTY");

        InterviewTurnPolicy policy = interviewService.resolveTurnPolicy(session);

        assertEquals(InterviewTurnPolicy.STRATEGY_FIXED, policy.getTurnStrategy());
        assertEquals(6, policy.getTurnLimit());
        assertEquals(0, policy.getTurnPlan().getPlannedAbilityCount());
        assertFalse(policy.getTurnPlan().isCoverageDriven());
        assertTrue(interviewService.isSessionDegraded(session));
    }

    @Test
    @DisplayName("T-14：降级场次结束判定只看轮次上限，不因覆盖进度提前结束")
    void degraded_session_finishes_by_turn_limit_only() {
        InterviewTurnPolicy policy = InterviewTurnPolicy.of(false, 6, InterviewTurnPlan.fixed(6));

        assertFalse(policy.shouldFinish(3, 0, 0));
        assertFalse(policy.shouldFinish(5, 0, 0));
        assertTrue(policy.shouldFinish(6, 0, 0));
    }

    @Test
    @DisplayName("T-14：清单可用时仍然是考纲驱动（3-8 轮）")
    void normal_session_stays_coverage_driven() {
        Map<Object, Object> session = baseSession();
        session.put("coverageDriven", "true");
        session.put("coverageStatus", "READY");
        session.put("coveragePlan",
                "[{\"ability\":\"分库分表\",\"covered\":false},{\"ability\":\"缓存设计\",\"covered\":false},"
                        + "{\"ability\":\"数据一致性\",\"covered\":false}]");

        InterviewTurnPolicy policy = interviewService.resolveTurnPolicy(session);

        assertEquals(InterviewTurnPolicy.STRATEGY_COVERAGE_DRIVEN, policy.getTurnStrategy());
        assertEquals(8, policy.getTurnLimit());
        assertFalse(interviewService.isSessionDegraded(session));
    }

    @Test
    @DisplayName("T-14：功能位关闭时即使有清单也走固定轮次")
    void feature_flag_off_forces_fixed_turns() {
        Map<Object, Object> session = baseSession();
        session.put("ffCoverageDriven", "false");
        session.put("coverageDriven", "true");
        session.put("coverageStatus", "READY");
        session.put("coveragePlan", "[{\"ability\":\"分库分表\",\"covered\":false}]");

        InterviewTurnPolicy policy = interviewService.resolveTurnPolicy(session);

        assertEquals(InterviewTurnPolicy.STRATEGY_FIXED, policy.getTurnStrategy());
        assertEquals(6, policy.getTurnLimit());
        assertTrue(interviewService.isSessionDegraded(session));
    }

    @Test
    @DisplayName("T-14：预检完成前按固定轮次（标记为 pending）")
    void pending_precheck_uses_fixed_turns() {
        Map<Object, Object> session = baseSession();
        session.put("coverageDriven", "pending");
        session.put("precheckStatus", "PENDING");

        assertEquals(InterviewTurnPolicy.STRATEGY_FIXED, interviewService.resolveTurnPolicy(session).getTurnStrategy());
        assertTrue(interviewService.isSessionDegraded(session));
    }

    @Test
    @DisplayName("T-14：阶段流程的预期轮次跟随计划，阶段映射单调不减")
    void stage_flow_follows_planned_turns() {
        var flow = interviewService.buildStageFlow("COMPREHENSIVE", List.of(), 4);
        assertEquals(4, flow.getExpectedTurns());
        assertEquals(List.of(1, 2, 3, 4), flow.getTurnStageMap());

        var sixTurns = interviewService.buildStageFlow("COMPREHENSIVE", List.of(), 6);
        assertEquals(6, sixTurns.getExpectedTurns());
        assertEquals(List.of(1, 1, 2, 2, 3, 4), sixTurns.getTurnStageMap());

        var fiveTurns = interviewService.buildStageFlow("COMPREHENSIVE", List.of(), 5);
        assertEquals(5, fiveTurns.getExpectedTurns());
        List<Integer> map = fiveTurns.getTurnStageMap();
        assertEquals(5, map.size());
        for (int i = 1; i < map.size(); i++) {
            assertTrue(map.get(i) >= map.get(i - 1), "阶段必须单调不减");
        }
    }

    @Test
    @DisplayName("T-14：预检产物写入 coverageDriven 标记")
    void precheck_artifacts_write_coverage_driven_marker() {
        Map<Object, Object> session = baseSession();
        lenient().when(hashOperations.entries(SESSION_KEY)).thenReturn(session);
        com.interviewmaster.backend.model.PrecheckResult result = new com.interviewmaster.backend.model.PrecheckResult();
        result.setBrief(com.interviewmaster.backend.model.dto.response.InterviewBrief.empty());
        result.setAbilities(List.of());

        interviewService.persistPrecheckArtifacts(SESSION_ID, result);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(hashOperations).putAll(eq(SESSION_KEY), captor.capture());
        assertEquals("false", captor.getValue().get("coverageDriven"));
        assertEquals("EMPTY", captor.getValue().get("precheckStatus"));
    }

    @Test
    @DisplayName("T-14：降级说明会写进评估结果")
    void degraded_notice_goes_into_evaluation() {
        Map<Object, Object> session = baseSession();
        session.put("coverageDriven", "false");
        session.put("coverageStatus", "EMPTY");
        session.put("status", "FINISHED");
        lenient().when(hashOperations.entries(SESSION_KEY)).thenReturn(session);
        lenient().when(hashOperations.get(SESSION_KEY, "evaluation")).thenReturn(null);
        lenient().when(interviewMessageMapper.selectMessagesBySessionId(SESSION_ID)).thenReturn(List.of());
        lenient().when(valueOperations.setIfAbsent(anyString(), anyString(),
                org.mockito.ArgumentMatchers.any())).thenReturn(true);
        lenient().when(deepSeekService.evaluateInterview(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(new com.interviewmaster.backend.model.dto.response.EvaluateInterviewResponse());

        var evaluation = interviewService.evaluate(USER_ID, SESSION_ID);

        assertNotNull(evaluation);
        assertTrue(evaluation.getSessionDegraded());
        assertNotNull(evaluation.getSessionDegradedNotice());
        // 降级场次不把覆盖清单送进评估
        org.mockito.ArgumentCaptor<java.util.List<com.interviewmaster.backend.model.dto.response.CoveragePlanItem>> captor =
                org.mockito.ArgumentCaptor.forClass(java.util.List.class);
        verify(deepSeekService).evaluateInterview(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), captor.capture(),
                org.mockito.ArgumentMatchers.any());
        assertTrue(captor.getValue() == null || captor.getValue().isEmpty());
    }
}
