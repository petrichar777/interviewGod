package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.InterviewMessageMapper;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.mapper.ResumeOptimizationMapper;
import com.interviewmaster.backend.mapper.UserMapper;
import com.interviewmaster.backend.model.dto.request.GenerateSampleAnswerRequest;
import com.interviewmaster.backend.model.dto.response.EvaluateInterviewResponse;
import com.interviewmaster.backend.model.dto.response.SampleAnswerResponse;
import com.interviewmaster.backend.support.TestFeatureProperties;
import com.interviewmaster.backend.util.RedisUtil;
import java.util.HashMap;
import java.util.List;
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
 * T-15 参考答法异步回填的验收测试。
 */
@ExtendWith(MockitoExtension.class)
class SampleAnswerTest {

    private static final Long SESSION_ID = 6001L;
    private static final Long USER_ID = 19L;
    private static final String SESSION_KEY = "interview:session:6001";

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

    private Map<Object, Object> sessionWithEvaluation() {
        EvaluateInterviewResponse evaluation = new EvaluateInterviewResponse();
        EvaluateInterviewResponse.DimensionScore strong = new EvaluateInterviewResponse.DimensionScore();
        strong.setName("项目经验");
        strong.setScore(18);
        strong.setComment("项目描述完整");
        EvaluateInterviewResponse.DimensionScore weak = new EvaluateInterviewResponse.DimensionScore();
        weak.setName("技术深度");
        weak.setScore(9);
        weak.setComment("原理讲得偏浅");
        EvaluateInterviewResponse.EvidenceItem evidence = new EvaluateInterviewResponse.EvidenceItem();
        evidence.setTurnNo(2);
        evidence.setQuote("我用了分库分表");
        weak.setEvidence(List.of(evidence));
        EvaluateInterviewResponse.DimensionScore middle = new EvaluateInterviewResponse.DimensionScore();
        middle.setName("沟通表达");
        middle.setScore(14);
        middle.setComment("表达清楚");
        evaluation.setDimensions(List.of(strong, weak, middle));

        Map<Object, Object> session = new HashMap<>();
        session.put("id", String.valueOf(SESSION_ID));
        session.put("userId", String.valueOf(USER_ID));
        session.put("title", "Java 后端开发 - 模拟面试");
        session.put("status", "FINISHED");
        session.put("jdText", "熟悉 Java 与 Redis");
        session.put("evaluation", serialize(evaluation));
        return session;
    }

    private String serialize(Object value) {
        try {
            return new ObjectMapper().writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Test
    @DisplayName("T-15：异步预生成只挑分数最低的两项")
    void select_targets_picks_lowest_two_dimensions() {
        EvaluateInterviewResponse evaluation = new EvaluateInterviewResponse();
        EvaluateInterviewResponse.DimensionScore a = new EvaluateInterviewResponse.DimensionScore();
        a.setName("A");
        a.setScore(18);
        var evidencea = new EvaluateInterviewResponse.EvidenceItem();
        evidencea.setQuote("项目中使用过的真实技术");
        a.setEvidence(List.of(evidencea));
        EvaluateInterviewResponse.DimensionScore b = new EvaluateInterviewResponse.DimensionScore();
        b.setName("B");
        b.setScore(9);
        var evidenceb = new EvaluateInterviewResponse.EvidenceItem();
        evidenceb.setQuote("项目中使用过的真实技术");
        b.setEvidence(List.of(evidenceb));
        EvaluateInterviewResponse.DimensionScore c = new EvaluateInterviewResponse.DimensionScore();
        c.setName("C");
        c.setScore(14);
        var evidencec = new EvaluateInterviewResponse.EvidenceItem();
        evidencec.setQuote("项目中使用过的真实技术");
        c.setEvidence(List.of(evidencec));
        EvaluateInterviewResponse.DimensionScore noScore = new EvaluateInterviewResponse.DimensionScore();
        noScore.setName("D");
        noScore.setScore(null);
        evaluation.setDimensions(List.of(a, b, c, noScore));

        List<EvaluateInterviewResponse.DimensionScore> targets =
                interviewService.selectSampleAnswerTargets(evaluation);

        assertEquals(2, targets.size());
        assertEquals("B", targets.get(0).getName());
        assertEquals("C", targets.get(1).getName());
    }

    @Test
    @DisplayName("T-15：查询接口只返回状态，未就绪时是 PENDING 而不是留白")
    void get_sample_answers_returns_status_map() {
        Map<Object, Object> session = sessionWithEvaluation();
        lenient().when(hashOperations.entries(SESSION_KEY)).thenReturn(session);
        lenient().when(valueOperations.get("interview:sample:6001:技术深度")).thenReturn("PENDING");

        SampleAnswerResponse response = interviewService.getSampleAnswers(USER_ID, SESSION_ID);

        assertEquals(3, response.getTotalCount());
        assertEquals(0, response.getReadyCount());
        assertEquals("PENDING", response.getItems().get("技术深度").getStatus());
    }

    @Test
    @DisplayName("T-15：并发只生成一次（SETNX 抢不到就直接读缓存）")
    void concurrent_generation_only_runs_once() {
        Map<Object, Object> session = sessionWithEvaluation();
        lenient().when(hashOperations.entries(SESSION_KEY)).thenReturn(session);
        // 已有 READY 缓存：不应再调模型
        String ready = "{\"status\":\"READY\",\"content\":\"示例\",\"keyPoints\":[\"a\"],\"evidenceQuotes\":[]}";
        lenient().when(valueOperations.get("interview:sample:6001:技术深度")).thenReturn(ready);

        GenerateSampleAnswerRequest request = new GenerateSampleAnswerRequest();
        request.setDimension("技术深度");

        SampleAnswerResponse.Item item = interviewService.generateSampleAnswerOnDemand(
                USER_ID, SESSION_ID, request);

        assertEquals("READY", item.getStatus());
        assertEquals("示例", item.getContent());
        verify(deepSeekService, never()).generateSampleAnswer(anyString(), anyString(), any(), anyString(),
                anyString());
    }

    @Test
    @DisplayName("T-15：维度不在本场评估里直接拒绝，避免被当成通用生成器")
    void reject_unknown_dimension() {
        Map<Object, Object> session = sessionWithEvaluation();
        lenient().when(hashOperations.entries(SESSION_KEY)).thenReturn(session);
        GenerateSampleAnswerRequest request = new GenerateSampleAnswerRequest();
        request.setDimension("不存在的维度");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.generateSampleAnswerOnDemand(USER_ID, SESSION_ID, request));
        assertEquals(404, ex.getCode());
    }

    @Test
    @DisplayName("T-15：缺维度名报参数错误")
    void reject_blank_dimension() {
        Map<Object, Object> session = sessionWithEvaluation();
        lenient().when(hashOperations.entries(SESSION_KEY)).thenReturn(session);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.generateSampleAnswerOnDemand(USER_ID, SESSION_ID,
                        new GenerateSampleAnswerRequest()));
        assertTrue(ex.getMessage().contains("dimension"));
    }

    @Test
    @DisplayName("T-15：生成成功会写入 Redis 缓存与 report_advice_json")
    void generated_answer_is_persisted() {
        Map<Object, Object> session = sessionWithEvaluation();
        lenient().when(hashOperations.entries(SESSION_KEY)).thenReturn(session);
        lenient().when(valueOperations.get("interview:sample:6001:技术深度")).thenReturn("PENDING");
        lenient().when(valueOperations.setIfAbsent(eq("interview:sample:6001:技术深度"), eq("PENDING"), any()))
                .thenReturn(true);
        DeepSeekService.SampleAnswer answer = new DeepSeekService.SampleAnswer();
        answer.setContent("建议先讲原理再讲落地，最后说明适用条件和方案边界。".repeat(3));
        answer.setKeyPoints(List.of("先讲原理", "再讲落地", "给量化结果"));
        when(deepSeekService.generateSampleAnswer(eq("技术深度"), anyString(), any(), anyString(), anyString()))
                .thenReturn(answer);

        GenerateSampleAnswerRequest request = new GenerateSampleAnswerRequest();
        request.setDimension("技术深度");
        SampleAnswerResponse.Item item = interviewService.generateSampleAnswerOnDemand(
                USER_ID, SESSION_ID, request);

        assertEquals("READY", item.getStatus());
        assertEquals(3, item.getKeyPoints().size());
        assertEquals(1, item.getEvidenceQuotes().size());
        verify(valueOperations).set(eq("interview:sample:6001:技术深度"), anyString(), any());
        verify(interviewSessionMapper).putReportAdviceItem(eq(SESSION_ID), anyString(), anyString());
    }

    @Test
    @DisplayName("T-15：输入构造只含维度/点评/证据/岗位/JD 摘要，不含对话正文")
    void input_context_has_no_conversation() {
        String context = DeepSeekService.buildSampleAnswerContext(
                "技术深度",
                "原理讲得偏浅",
                List.of("候选人原话一", "候选人原话二", "第三条不该出现"),
                "Java 后端开发",
                "熟悉 Java 与 Redis");

        assertTrue(context.contains("技术深度"));
        assertTrue(context.contains("原理讲得偏浅"));
        assertTrue(context.contains("候选人原话一"));
        assertTrue(context.contains("候选人原话二"));
        assertTrue(!context.contains("第三条不该出现"), "证据最多保留 2 条");
        assertTrue(!context.toLowerCase().contains("候选人回答"), "不得包含对话正文");
    }
    @Test
    void expired_individual_cache_reads_the_persisted_summary() {
        Map<Object, Object> session = sessionWithEvaluation();
        session.put("sampleAnswers", "{\"技术深度\":{\"status\":\"READY\",\"content\":\"已保存的表达\"}}");
        lenient().when(hashOperations.entries(SESSION_KEY)).thenReturn(session);
        var request = new GenerateSampleAnswerRequest();
        request.setDimension("技术深度");
        var result = interviewService.generateSampleAnswerOnDemand(USER_ID, SESSION_ID, request);
        assertEquals("READY", result.getStatus());
        assertEquals("已保存的表达", result.getContent());
        verify(deepSeekService, never()).generateSampleAnswer(anyString(), anyString(), any(), anyString(), anyString());
    }

    @Test
    void missing_evidence_is_not_sent_to_the_model() {
        Map<Object, Object> session = sessionWithEvaluation();
        lenient().when(hashOperations.entries(SESSION_KEY)).thenReturn(session);
        var request = new GenerateSampleAnswerRequest();
        request.setDimension("项目经验");
        var result = interviewService.generateSampleAnswerOnDemand(USER_ID, SESSION_ID, request);
        assertEquals("INSUFFICIENT", result.getStatus());
        verify(deepSeekService, never()).generateSampleAnswer(anyString(), anyString(), any(), anyString(), anyString());
    }


    @Test
    void legacy_hash_without_evaluation_uses_report_and_distinguishes_missing_evidence() {
        var session = sessionWithEvaluation();
        session.remove("evaluation");
        when(hashOperations.entries(SESSION_KEY)).thenReturn(session);
        when(interviewSessionMapper.selectSampleReport(SESSION_ID)).thenReturn(Map.of(
                "user_id", USER_ID, "evaluation", """
                {"dimensions":[{"name":"技术深度","score":9,"comment":"原理讲得偏浅"}]}
                """));
        var response = interviewService.getSampleAnswers(USER_ID, SESSION_ID);
        assertEquals("INSUFFICIENT", response.getItems().get("技术深度").getStatus());
        var request = new GenerateSampleAnswerRequest();
        request.setDimension("技术深度");
        assertEquals("INSUFFICIENT", interviewService.generateSampleAnswerOnDemand(USER_ID, SESSION_ID, request).getStatus());
        verify(deepSeekService, never()).generateSampleAnswer(anyString(), anyString(), any(), anyString(), anyString());
    }

    @Test
    void stale_dimensions_are_replaced_by_saved_report_and_no_task_is_invented() {
        var session = sessionWithEvaluation();
        var saved = session.put("evaluation", "{\"dimensions\":[{\"name\":\"旧维度\"}]}");
        when(hashOperations.entries(SESSION_KEY)).thenReturn(session);
        when(interviewSessionMapper.selectSampleReport(SESSION_ID)).thenReturn(Map.of(
                "user_id", USER_ID, "evaluation", saved));
        var response = interviewService.getSampleAnswers(USER_ID, SESSION_ID);
        assertEquals("AVAILABLE", response.getItems().get("技术深度").getStatus());
        assertNull(response.getItems().get("旧维度"));
        verify(interviewSessionMapper, times(1)).selectSampleReport(SESSION_ID);
        when(valueOperations.get("interview:sample:6001:技术深度")).thenReturn("{\"status\":\"READY\"}");
        var request = new GenerateSampleAnswerRequest();
        request.setDimension("技术深度");
        assertEquals("READY", interviewService.generateSampleAnswerOnDemand(USER_ID, SESSION_ID, request).getStatus());
    }

    @Test
    void unevaluated_session_returns_409() {
        Map<Object, Object> session = sessionWithEvaluation();
        session.remove("evaluation");
        when(hashOperations.entries(SESSION_KEY)).thenReturn(session);
        when(interviewSessionMapper.selectSampleReport(SESSION_ID)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.getSampleAnswers(USER_ID, SESSION_ID));

        assertEquals(409, ex.getCode());
    }

    @Test
    void persisted_report_must_belong_to_current_user() {
        when(hashOperations.entries(SESSION_KEY)).thenReturn(sessionWithEvaluation());
        when(interviewSessionMapper.selectSampleReport(SESSION_ID)).thenReturn(Map.of("user_id", USER_ID + 1));
        assertEquals(403, assertThrows(BusinessException.class,
                () -> interviewService.getSampleAnswers(USER_ID, SESSION_ID)).getCode());
    }
}
