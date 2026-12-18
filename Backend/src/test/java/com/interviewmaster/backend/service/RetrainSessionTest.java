package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.InterviewMessageMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.mapper.ResumeOptimizationMapper;
import com.interviewmaster.backend.mapper.UserMapper;
import com.interviewmaster.backend.model.dto.request.RetrainSessionRequest;
import com.interviewmaster.backend.model.dto.response.CreateInterviewSessionResponse;
import com.interviewmaster.backend.model.dto.response.RelatedQuestionsResponse;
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
 * T-16 弱项续练与题库跳转的验收测试。
 */
@ExtendWith(MockitoExtension.class)
class RetrainSessionTest {

    private static final Long SOURCE_ID = 7001L;
    private static final Long USER_ID = 23L;
    private static final String SOURCE_KEY = "interview:session:7001";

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
        lenient().when(valueOperations.increment(anyString())).thenReturn(7101L);
        interviewService = new InterviewService(stringRedisTemplate, interviewSessionMapper, interviewMessageMapper,
                questionMapper, deepSeekService, new ObjectMapper(), redisUtil, checkinService, userMapper,
                resumeOptimizationMapper, applicationContext, TestFeatureProperties.allEnabled());
    }

    private Map<Object, Object> sourceSession() {
        Map<Object, Object> session = new HashMap<>();
        session.put("id", String.valueOf(SOURCE_ID));
        session.put("userId", String.valueOf(USER_ID));
        session.put("title", "Java 后端开发 - 模拟面试");
        session.put("mode", "COMPREHENSIVE");
        session.put("style", "GUIDED");
        session.put("status", "FINISHED");
        session.put("simulationMode", "FULL_SIM");
        session.put("jdText", "熟悉 Java 与 Redis");
        session.put("resumeContext", "两年 Java 后端");
        session.put("coveragePlan",
                "[{\"ability\":\"数据一致性治理\",\"covered\":false},{\"ability\":\"缓存设计\",\"covered\":true}]");
        session.put("coverageDriven", "true");
        return session;
    }

    @Test
    @DisplayName("T-16：专项能力项默认取覆盖清单里未覆盖的一项")
    void resolve_ability_prefers_uncovered_item() {
        String ability = interviewService.resolveRetrainAbility(null, sourceSession());
        assertEquals("数据一致性治理", ability);
    }

    @Test
    @DisplayName("T-16：显式指定的能力项优先")
    void explicit_ability_wins() {
        assertEquals("缓存设计", interviewService.resolveRetrainAbility("缓存设计", sourceSession()));
    }

    @Test
    @DisplayName("T-16：来源会话不可访问时直接拒绝")
    void reject_inaccessible_source_session() {
        RetrainSessionRequest request = new RetrainSessionRequest();
        request.setSourceSessionId(SOURCE_ID);
        when(hashOperations.entries(SOURCE_KEY)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.createRetrainSession(USER_ID, request));
        assertEquals(404, ex.getCode());
    }

    @Test
    @DisplayName("T-16：额度用尽时阻断并给出引导，不创建会话")
    void block_when_quota_exhausted() {
        RetrainSessionRequest request = new RetrainSessionRequest();
        request.setSourceSessionId(SOURCE_ID);
        lenient().when(hashOperations.entries(SOURCE_KEY)).thenReturn(sourceSession());
        // 每日基础额度已超限（连续签到未满 7 天 → 上限 6）
        lenient().when(redisUtil.incrementWithExpiry(anyString(), any())).thenReturn(9L);
        lenient().when(userMapper.decrementExtraInterviewQuota(USER_ID)).thenReturn(0);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.createRetrainSession(USER_ID, request));
        assertTrue(ex.getMessage().contains("次数"));
        verify(interviewSessionMapper, org.mockito.Mockito.never()).insertSession(any(), any(), anyString(),
                any(), anyString(), any(), any(), any(), any(), any(), any(), anyString(), anyString(), any(), any());
    }

    @Test
    @DisplayName("T-16：专项会话固定 3 轮、首题围绕绑定能力、来源会话写入")
    void retrain_session_binds_ability_and_fixed_turns() {
        RetrainSessionRequest request = new RetrainSessionRequest();
        request.setSourceSessionId(SOURCE_ID);
        lenient().when(hashOperations.entries(SOURCE_KEY)).thenReturn(sourceSession());
        lenient().when(redisUtil.incrementWithExpiry(anyString(), any())).thenReturn(1L);
        lenient().when(userMapper.decrementExtraInterviewQuota(USER_ID)).thenReturn(1);
        lenient().when(deepSeekService.generateOpeningQuestion(anyString(), anyString(), anyString(), anyString(),
                anyString(), anyString(), anyString()))
                .thenReturn("本场是数据一致性治理专项，第一问：你怎么保证跨分片写入的一致性？");

        CreateInterviewSessionResponse response = interviewService.createRetrainSession(USER_ID, request);

        assertNotNull(response.getFirstMessage());
        assertTrue(response.getFirstMessage().getContent().contains("数据一致性治理"));
        assertEquals("数据一致性治理", response.getRetrainAbility());
        assertEquals(SOURCE_ID, response.getRetrainSourceSessionId());
        assertEquals("OPENING", response.getInterviewPhase());
        assertEquals(3, response.getStageFlow().getExpectedTurns());

        // 来源会话写进 Redis hash（轮次策略由它单点派生）
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(hashOperations, org.mockito.Mockito.atLeastOnce())
                .putAll(eq("interview:session:7101"), captor.capture());
        Map<String, String> payload = captor.getAllValues().stream()
                .filter(map -> map.containsKey("retrainFromSessionId"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("未找到专项来源写入"));
        assertEquals(String.valueOf(SOURCE_ID), payload.get("retrainFromSessionId"));
        assertEquals("数据一致性治理", payload.get("retrainAbility"));
    }

    @Test
    @DisplayName("T-16：专项会话的轮次策略是 FIXED_3 且不早停")
    void retrain_session_uses_fixed_three_turns() {
        Map<Object, Object> session = sourceSession();
        session.put("retrainFromSessionId", String.valueOf(SOURCE_ID));

        var policy = interviewService.resolveTurnPolicy(session);

        assertEquals("FIXED_3", policy.getTurnStrategy());
        assertEquals(3, policy.getTurnLimit());
        assertTrue(!policy.isEarlyStop());
        assertTrue(!policy.isCountInStats());
        // 第 1 轮覆盖后不提前结束
        assertTrue(!policy.shouldFinish(1, 1, 1));
        assertTrue(policy.shouldFinish(3, 1, 1));
    }

    @Test
    @DisplayName("T-16：能力关键词能映射到题目；没有命中时 count=0")
    void related_questions_mapping() {
        Map<Object, Object> session = sourceSession();
        lenient().when(hashOperations.entries(SOURCE_KEY)).thenReturn(session);
        Map<String, Object> row = new HashMap<>();
        row.put("id", 42L);
        row.put("moduleId", 7L);
        row.put("stem", "如何保证分布式事务的一致性？");
        row.put("difficulty", 2);
        lenient().when(questionMapper.searchByKeyword(anyString(), anyInt())).thenReturn(List.of(row));

        RelatedQuestionsResponse response = interviewService.getRelatedQuestions(USER_ID, SOURCE_ID, "一致性治理");

        assertEquals(1, response.getCount());
        assertEquals(42L, response.getQuestions().get(0).getId());
        assertNotNull(response.getQuestions().get(0).getMatchedKeyword());
        assertEquals("/app/practice", response.getPracticePath());
    }

    @Test
    @DisplayName("T-16：题库没有匹配题目时 count=0（前端据此置灰）")
    void related_questions_empty_when_no_match() {
        Map<Object, Object> session = sourceSession();
        lenient().when(hashOperations.entries(SOURCE_KEY)).thenReturn(session);
        lenient().when(questionMapper.searchByKeyword(anyString(), anyInt())).thenReturn(List.of());

        RelatedQuestionsResponse response = interviewService.getRelatedQuestions(USER_ID, SOURCE_ID, "数据一致性治理");

        assertEquals(0, response.getCount());
        assertTrue(response.getQuestions().isEmpty());
    }
}
