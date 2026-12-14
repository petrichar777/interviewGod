package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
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
 * T-12 考纲驱动轮次的验收测试。
 */
@ExtendWith(MockitoExtension.class)
class CoverageDrivenTurnsTest {

    private static final Long SESSION_ID = 3001L;
    private static final Long USER_ID = 11L;
    private static final String SESSION_KEY = "interview:session:3001";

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

    private Map<Object, Object> sessionWithAbilities(String... abilities) {
        Map<Object, Object> session = new HashMap<>();
        session.put("id", String.valueOf(SESSION_ID));
        session.put("userId", String.valueOf(USER_ID));
        session.put("title", "Java 后端开发 - 模拟面试");
        session.put("mode", "COMPREHENSIVE");
        session.put("status", "IN_PROGRESS");
        session.put("currentTurn", "1");
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < abilities.length; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"ability\":\"").append(abilities[i]).append("\",\"covered\":false}");
        }
        json.append(']');
        session.put("coveragePlan", json.toString());
        return session;
    }

    @Test
    @DisplayName("T-12：轮次数由覆盖清单驱动，夹在 3-8 轮之间")
    void turn_count_follows_coverage_list() {
        assertEquals(3, InterviewTurnPlan.fromAbilities(List.of()).getTotalTurns());
        assertEquals(8, InterviewTurnPlan.fromAbilities(List.of("A")).getTotalTurns());
        assertEquals(8, InterviewTurnPlan.fromAbilities(List.of("A", "B", "C")).getTotalTurns());
        assertEquals(8, InterviewTurnPlan.fromAbilities(List.of("A", "B", "C", "D")).getTotalTurns());
        assertEquals(8, InterviewTurnPlan.fromAbilities(List.of("A", "B", "C", "D", "E")).getTotalTurns());
        // 上限 8 轮
        assertEquals(8, InterviewTurnPlan.fromAbilities(
                List.of("A", "B", "C", "D", "E", "F", "G", "H", "I")).getTotalTurns());

        Map<Object, Object> session = sessionWithAbilities("分库分表", "缓存设计", "数据一致性", "幂等");
        when_hashEntries(session);
        assertEquals(8, interviewService.resolveTurnPolicy(session).getTurnLimit());
        assertEquals(InterviewTurnPolicy.STRATEGY_COVERAGE_DRIVEN,
                interviewService.resolveTurnPolicy(session).getTurnStrategy());
    }

    @Test
    @DisplayName("T-12：专项场次固定 3 轮，角度依次 原理 → 落地 → 取舍")
    void retrain_uses_fixed_three_angles() {
        Map<Object, Object> session = new HashMap<>();
        session.put("id", String.valueOf(SESSION_ID));
        session.put("title", "动态规划专项 - 模拟面试");
        session.put("retrainFromSessionId", "7001");

        InterviewTurnPlan plan = interviewService.resolveTurnPlan(session, true);
        assertEquals(3, plan.getTotalTurns());
        assertEquals(InterviewTurnPlan.ANGLE_PRINCIPLE, plan.goalOf(1).getAngle());
        assertEquals(InterviewTurnPlan.ANGLE_EXECUTION, plan.goalOf(2).getAngle());
        assertEquals(InterviewTurnPlan.ANGLE_TRADEOFF, plan.goalOf(3).getAngle());
        assertEquals("动态规划专项 - 模拟面试", plan.goalOf(1).getAbility());

        InterviewTurnPolicy policy = interviewService.resolveTurnPolicy(session);
        assertEquals(InterviewTurnPolicy.STRATEGY_FIXED_3, policy.getTurnStrategy());
        assertEquals(3, policy.getTurnLimit());
        assertFalse(policy.isCountInStats());
    }

    @Test
    @DisplayName("T-12：结束判定归后端——轮次用尽或能力全部覆盖才结束")
    void finish_decision_belongs_to_backend() {
        InterviewTurnPolicy policy = InterviewTurnPolicy.of(false, 6,
                InterviewTurnPlan.fromAbilities(List.of("A", "B", "C", "D")));

        // 计划 5 轮：第 5 轮答完必然结束
        assertFalse(policy.shouldFinish(4, 0, 4));
        assertFalse(policy.shouldFinish(5, 0, 4));
        assertTrue(policy.shouldFinish(8, 0, 4));
        // 能力全部覆盖且已答满 3 轮 → 提前结束
        assertFalse(policy.shouldFinish(3, 3, 4));
        assertTrue(policy.shouldFinish(3, 4, 4));
        // 覆盖进度不够不结束
        assertFalse(policy.shouldFinish(4, 1, 4));
    }

    @Test
    @DisplayName("T-12：本轮目标绑定能力项与角度，注入追问 prompt")
    void turn_goal_brief_contains_ability_and_angle() {
        Map<Object, Object> session = sessionWithAbilities("分库分表", "缓存设计", "数据一致性");
        when_hashEntries(session);

        InterviewTurnPolicy policy = interviewService.resolveTurnPolicy(session);
        String brief = interviewService.buildTurnGoalBrief(policy, 1);

        assertNotNull(brief);
        assertTrue(brief.contains("分库分表"), brief);
        assertTrue(brief.contains("原理"), brief);

        String second = interviewService.buildTurnGoalBrief(policy, 2);
        assertTrue(second.contains("缓存设计"), second);
        assertTrue(second.contains("落地"), second);

        // 超出计划轮次没有目标
        assertNull(interviewService.buildTurnGoalBrief(policy, 99));
    }

    @Test
    @DisplayName("T-12：作答后回填覆盖（covered/turnNo/performance），并维护已覆盖计数")
    void coverage_progress_filled_after_turn() {
        Map<Object, Object> session = sessionWithAbilities("分库分表", "缓存设计", "数据一致性");
        when_hashEntries(session);
        InterviewTurnPolicy policy = interviewService.resolveTurnPolicy(session);

        interviewService.markCoverageProgress(SESSION_ID, session, 1, policy, "POSITIVE");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(hashOperations).putAll(eq(SESSION_KEY), captor.capture());
        Map<String, String> payload = captor.getValue();
        assertEquals("1", payload.get("coverageCovered"));
        assertTrue(payload.get("coveragePlan").contains("\"covered\":true"));
        assertTrue(payload.get("coveragePlan").contains("\"turnNo\":1"));
        assertTrue(payload.get("coveragePlan").contains("\"performance\":\"good\""));
        verify(interviewSessionMapper).upsertCoveragePlan(eq(SESSION_ID), anyString());
    }

    @Test
    @DisplayName("T-12：已覆盖计数优先读 Redis，不做全表扫描")
    void covered_count_reads_counter() {
        Map<Object, Object> session = sessionWithAbilities("A", "B");
        session.put("coverageCovered", "2");
        assertEquals(2, interviewService.resolveCoveredCount(session));

        Map<Object, Object> withoutCounter = sessionWithAbilities("A", "B");
        assertEquals(0, interviewService.resolveCoveredCount(withoutCounter));
    }

    @Test
    @DisplayName("T-12：轮次计划视图给出每轮目标与覆盖状态")
    void turn_plan_view_exposes_goals() {
        Map<Object, Object> session = sessionWithAbilities("分库分表", "缓存设计", "数据一致性");
        session.put("coverageCovered", "1");
        when_hashEntries(session);

        var view = interviewService.buildTurnPlanResponse(session);

        assertEquals(InterviewTurnPolicy.STRATEGY_COVERAGE_DRIVEN, view.getStrategy());
        assertEquals(8, view.getTotalTurns());
        assertEquals(3, view.getPlannedAbilities());
        assertEquals(1, view.getCoveredAbilities());
        assertEquals(8, view.getGoals().size());
        assertEquals("分库分表", view.getGoals().get(0).getAbility());
        assertEquals(InterviewTurnPlan.ANGLE_PRINCIPLE, view.getGoals().get(0).getAngle());
        assertEquals(InterviewTurnPlan.ANGLE_TRADEOFF, view.getGoals().get(2).getAngle());
        // 最后一轮是自由追问，不绑定能力项
        assertNull(view.getGoals().get(3).getAbility());
    }

    private void when_hashEntries(Map<Object, Object> session) {
        lenient().when(hashOperations.entries(SESSION_KEY)).thenReturn(session);
        lenient().when(deepSeekService.generateBriefAndCoverage(anyString(), anyString(), anyString(),
                anyString(), anyLong())).thenReturn(new com.interviewmaster.backend.model.PrecheckResult());
    }

    @Test
    void algorithm_retrain_ignores_model_finish_and_ends_on_turn_three() {
        Map<Object, Object> session = sessionWithAbilities("动态规划");
        session.put("mode", "ALGORITHM");
        session.put("style", "GUIDED");
        session.put("interviewPhase", "QA");
        session.put("retrainFromSessionId", "7001");
        session.put("algoFlowSteps", "[\"原理\",\"落地\",\"复杂度\",\"边界\",\"变式\"]");
        when_hashEntries(session);
        lenient().when(valueOperations.setIfAbsent(anyString(), anyString(), any())).thenReturn(true);
        lenient().when(valueOperations.increment(anyString())).thenReturn(9001L);
        var ai = new DeepSeekService.ReviewFollowupResult();
        ai.setFinished(true);
        ai.setReviewContent("点评内容");
        ai.setFollowupContent("继续下一问");
        lenient().when(deepSeekService.generateReviewAndFollowup(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(ai);
        var request = new com.interviewmaster.backend.model.dto.request.SubmitInterviewAnswerRequest();
        request.setContent("我使用状态转移方程分析这个问题。");
        request.setTurnNo(1);
        assertFalse(interviewService.submitAnswer(USER_ID, SESSION_ID, request).getIsFinished());
        session.put("currentTurn", "3");
        ai.setFinished(false);
        request.setTurnNo(3);
        assertTrue(interviewService.submitAnswer(USER_ID, SESSION_ID, request).getIsFinished());
    }
    @Test
    void partial_coverage_is_not_counted_as_complete() {
        Map<Object, Object> session = sessionWithAbilities("缓存设计", "数据一致性");
        interviewService.markCoverageProgress(SESSION_ID, session, 1, interviewService.resolveTurnPolicy(session), "IMPROVE");
        assertEquals(0, interviewService.resolveCoveredCount(session));
        assertTrue(session.get("coveragePlan").toString().contains("partial"));
    }

    @Test
    void stream_metadata_is_parsed_without_exposing_it_as_chat_content() {
        var outcome = interviewService.parseTurnOutcome("### 回答点评\n依据不足。\n### 下一问\n如何做幂等？\n"
                + "<!-- IM_META:{\"reviewType\":\"IMPROVE\",\"coverage\":\"PARTIAL\",\"nextAbility\":\"数据一致性\"} -->");
        assertEquals("PARTIAL", outcome.coverage());
        assertEquals("数据一致性", outcome.nextAbility());
        assertFalse(outcome.content().contains("IM_META"));
        assertEquals("NONE", interviewService.parseTurnOutcome("旧格式点评").coverage());
    }

    @Test
    void retrain_never_early_stops_even_with_all_abilities_covered() {
        var policy = InterviewTurnPolicy.of(true, 6, InterviewTurnPlan.forRetrain("动态规划"));
        assertFalse(policy.shouldFinish(1, 1, 1));
        assertFalse(policy.shouldFinish(2, 1, 1));
        assertTrue(policy.shouldFinish(3, 1, 1));
    }

    @Test
    void instructions_bind_next_goal_and_intern_scene() {
        Map<Object, Object> session = sessionWithAbilities("缓存设计", "数据一致性", "幂等");
        session.put("targetLevel", "INTERN");
        String prompt = interviewService.buildNextTurnInstructions(session, 1);
        assertTrue(prompt.contains("数据一致性"));
        assertTrue(prompt.contains("实习"));
        assertFalse(prompt.contains("共6轮"));
    }

}
