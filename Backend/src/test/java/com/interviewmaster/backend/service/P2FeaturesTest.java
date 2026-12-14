package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.mapper.AnalyticsEventMapper;
import com.interviewmaster.backend.mapper.InterviewMessageMapper;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.mapper.ResumeOptimizationMapper;
import com.interviewmaster.backend.mapper.UserMapper;
import com.interviewmaster.backend.model.dto.request.AnalyticsEventRequest;
import com.interviewmaster.backend.model.dto.response.AnalyticsSummaryResponse;
import com.interviewmaster.backend.model.dto.response.CoveragePlanItem;
import com.interviewmaster.backend.model.dto.response.CoveragePlanResponse;
import com.interviewmaster.backend.model.dto.response.EvaluateInterviewResponse;
import com.interviewmaster.backend.model.dto.response.ResumeHistoryItemResponse;
import com.interviewmaster.backend.model.dto.response.ResumeOptimizeResponse;
import com.interviewmaster.backend.model.dto.response.SessionStageFlow;
import com.interviewmaster.backend.support.TestFeatureProperties;
import com.interviewmaster.backend.model.entity.AnalyticsEvent;
import com.interviewmaster.backend.model.entity.ResumeOptimization;
import com.interviewmaster.backend.util.RedisUtil;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
import org.springframework.web.reactive.function.client.WebClient;

/**
 * P2 能力增强的验收测试（IM-07/IM-08/IM-09、RS-05/RS-06/RS-07、COM-01）。
 */
@ExtendWith(MockitoExtension.class)
class P2FeaturesTest {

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
    @Mock
    private AnalyticsEventMapper analyticsEventMapper;

    private InterviewService interviewService;
    private DeepSeekService realDeepSeekService;
    private AnalyticsService analyticsService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        lenient().when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        lenient().when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        lenient().when(stringRedisTemplate.opsForList()).thenReturn(listOperations);
        interviewService = new InterviewService(stringRedisTemplate, interviewSessionMapper, interviewMessageMapper, questionMapper,
                deepSeekService, objectMapper, redisUtil, checkinService, userMapper, resumeOptimizationMapper,
                applicationContext, TestFeatureProperties.allEnabled());
        // 纯函数测试不需要真实 WebClient 与 Redis（usage 统计不会被触发）
        realDeepSeekService = new DeepSeekService((WebClient) null, objectMapper, new AiUsageService(null));
        analyticsService = new AnalyticsService(analyticsEventMapper, interviewSessionMapper, new AiUsageService(null), objectMapper);
    }

    // ── IM-07 ──

    @Test
    @DisplayName("IM-07：综合面试给出 6 轮预期与四阶段映射")
    void stage_flow_comprehensive() {
        SessionStageFlow flow = interviewService.buildStageFlow("COMPREHENSIVE", List.of());
        assertEquals(4, flow.getSteps().size());
        assertEquals("基础能力", flow.getSteps().get(0));
        assertEquals("反问与总结", flow.getSteps().get(3));
        assertEquals(6, flow.getExpectedTurns());
        assertEquals(List.of(1, 1, 2, 2, 3, 4), flow.getTurnStageMap());
        assertEquals(15, flow.getMinMinutes());
        assertEquals(25, flow.getMaxMinutes());
    }

    @Test
    @DisplayName("IM-07：算法面试按追问链路逐步映射，步数等于轮次")
    void stage_flow_algorithm() {
        SessionStageFlow flow = interviewService.buildStageFlow("ALGORITHM", List.of("a", "b", "c"));
        assertEquals(3, flow.getSteps().size());
        assertEquals(3, flow.getExpectedTurns());
        assertEquals(List.of(1, 2, 3), flow.getTurnStageMap());
    }

    // ── IM-08 ──

    @Test
    @DisplayName("IM-08：模型少给覆盖判定时，清单项不丢失，缺失项按未覆盖处理")
    void merge_coverage_keeps_all_items() {
        List<CoveragePlanItem> plan = new ArrayList<>();
        plan.add(planItem("高并发压测", "做过订单压测"));
        plan.add(planItem("分布式事务", ""));

        Map<String, Object> verdict = new HashMap<>();
        verdict.put("ability", "高并发压测");
        verdict.put("covered", true);
        verdict.put("turnNo", 3);
        verdict.put("performance", "讲清了压测方案");

        List<CoveragePlanItem> merged =
                realDeepSeekService.mergeCoverage(plan, List.of(verdict));

        assertEquals(2, merged.size());
        assertTrue(merged.get(0).getCovered());
        assertEquals(3, merged.get(0).getTurnNo());
        assertFalse(merged.get(1).getCovered());
        assertEquals(50, realDeepSeekService.computeCoverageRate(merged));
    }

    @Test
    @DisplayName("IM-08：简历与 JD 都缺失时不调用模型，直接返回 EMPTY")
    void coverage_plan_empty_without_context() {
        Map<Object, Object> session = new HashMap<>();
        session.put("userId", "1");
        session.put("jdText", "");
        session.put("resumeContext", "");
        when(hashOperations.entries("interview:session:9")).thenReturn(session);

        CoveragePlanResponse response = interviewService.getCoveragePlan(1L, 9L);

        assertEquals("EMPTY", response.getStatus());
        assertTrue(response.getItems().isEmpty());
        verify(deepSeekService, never()).generateCoveragePlan(anyString(), any(), any());
    }

    @Test
    @DisplayName("IM-08：已有清单时直接返回 READY 与条目")
    void coverage_plan_ready() throws Exception {
        List<CoveragePlanItem> plan = List.of(planItem("缓存设计", "做过 Redis 缓存"));
        Map<Object, Object> session = new HashMap<>();
        session.put("userId", "1");
        session.put("coveragePlan", objectMapper.writeValueAsString(plan));
        session.put("coverageStatus", "READY");
        when(hashOperations.entries("interview:session:10")).thenReturn(session);

        CoveragePlanResponse response = interviewService.getCoveragePlan(1L, 10L);

        assertEquals("READY", response.getStatus());
        assertEquals(1, response.getItems().size());
        assertEquals("缓存设计", response.getItems().get(0).getAbility());
    }

    // ── IM-09 ──

    @Test
    @DisplayName("IM-09：轮次非法或引文为空的证据会被丢弃，不伪造引用")
    void parse_evidence_drops_invalid() {
        Map<String, Object> good = new LinkedHashMap<>();
        good.put("turnNo", 2);
        good.put("quote", "我把线程池从 8 调到 32");
        Map<String, Object> badTurn = new LinkedHashMap<>();
        badTurn.put("turnNo", 0);
        badTurn.put("quote", "x");
        Map<String, Object> emptyQuote = new LinkedHashMap<>();
        emptyQuote.put("turnNo", 3);
        emptyQuote.put("quote", "   ");

        List<EvaluateInterviewResponse.EvidenceItem> items =
                realDeepSeekService.parseEvidence(List.of(badTurn, emptyQuote, good));

        assertEquals(1, items.size());
        assertEquals(2, items.get(0).getTurnNo());
        assertTrue(items.get(0).getQuote().contains("线程池"));
    }

    // ── RS-06 / RS-07 ──

    @Test
    @DisplayName("RS-06：JD 匹配状态只接受三档，其他说法不落标签")
    void normalize_jd_status() {
        assertEquals("已具备", realDeepSeekService.normalizeJdStatus("已具备"));
        assertEquals("已具备", realDeepSeekService.normalizeJdStatus("基本符合"));
        assertEquals("表达不足", realDeepSeekService.normalizeJdStatus("部分匹配"));
        assertEquals("缺失", realDeepSeekService.normalizeJdStatus("缺失"));
        assertNull(realDeepSeekService.normalizeJdStatus("看情况"));
    }

    @Test
    @DisplayName("RS-07：原文与改写稿都没有量化数据时标记待补充")
    void supplement_hint_when_no_metrics() {
        ResumeOptimizeResponse.SectionAdvice advice = new ResumeOptimizeResponse.SectionAdvice();
        advice.setSectionName("项目经历");
        advice.setOriginalText("负责订单系统的开发与维护");
        advice.setRewrittenText("主导订单系统的开发与维护，提升了系统稳定性");

        realDeepSeekService.applySupplementHint(advice);

        assertTrue(advice.getNeedsSupplement());
        assertNotNull(advice.getSupplementHint());
        assertTrue(advice.getSupplementHint().contains("项目规模"));
    }

    @Test
    @DisplayName("RS-07：原文已有量化数据时不提示待补充")
    void no_supplement_hint_when_metrics_exist() {
        ResumeOptimizeResponse.SectionAdvice advice = new ResumeOptimizeResponse.SectionAdvice();
        advice.setSectionName("项目经历");
        advice.setOriginalText("订单系统日均处理 10 万单，接口耗时下降 40%");
        advice.setRewrittenText("订单系统日均处理 10 万单，接口耗时下降 40%");

        realDeepSeekService.applySupplementHint(advice);

        assertFalse(advice.getNeedsSupplement());
    }

    // ── RS-05 ──

    @Test
    @DisplayName("RS-05：历史版本缺失名称时用目标岗位与时间兜底，不出现空白标题")
    void resume_history_generates_display_name() {
        ResumeOptimization record = new ResumeOptimization();
        record.setTaskId("ro_1_a");
        record.setTargetJob("Java 后端");
        record.setStatus("DONE");
        record.setCreatedAt(LocalDateTime.of(2026, 12, 1, 10, 30));
        record.setResultJson("{\"status\":\"DONE\",\"result\":{\"overallScore\":78,\"summary\":\"ok\","
                + "\"dimensions\":[{\"name\":\"完整性\",\"score\":18,\"maxScore\":25}]}}");
        when(resumeOptimizationMapper.listDoneByUserId(anyLong(), any(Integer.class))).thenReturn(List.of(record));

        List<ResumeHistoryItemResponse> items = interviewService.listResumeHistory(1L, 20);

        assertEquals(1, items.size());
        assertEquals("Java 后端 · 12-01", items.get(0).getResumeName());
        assertEquals(78, items.get(0).getOverallScore());
        assertEquals(1, items.get(0).getDimensions().size());
    }

    // ── COM-01 ──

    @Test
    @DisplayName("COM-01：未登记的事件名被丢弃，只落白名单事件")
    void analytics_drops_unknown_events() {
        AnalyticsEventRequest.EventItem unknown = new AnalyticsEventRequest.EventItem();
        unknown.setEventName("hack_the_metric");
        AnalyticsEventRequest.EventItem known = new AnalyticsEventRequest.EventItem();
        known.setEventName("interview_session_created");
        known.setSessionKey("101");
        known.setClientTs(1700000000000L);
        AnalyticsEventRequest request = new AnalyticsEventRequest();
        request.setEvents(List.of(unknown, known));

        analyticsService.record(1L, request);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AnalyticsEvent>> captor = ArgumentCaptor.forClass(List.class);
        verify(analyticsEventMapper).insertBatch(captor.capture());
        assertEquals(1, captor.getValue().size());
        assertEquals("interview_session_created", captor.getValue().get(0).getEventName());
    }

    @Test
    @DisplayName("COM-01：分母为 0 时成功率返回 null，不把 0% 当结论")
    void analytics_rate_null_when_no_denominator() {
        when(analyticsEventMapper.countDistinctSessions(anyString(), any())).thenReturn(0);
        when(analyticsEventMapper.countEvents(anyString(), any())).thenReturn(0);
        when(analyticsEventMapper.sumPropNumber(anyString(), anyString(), any())).thenReturn(0d);

        AnalyticsSummaryResponse summary = analyticsService.summary(7);

        assertNull(summary.getInterviewCompletionRate());
        assertNull(summary.getReportSuccessRate());
        assertNull(summary.getAdviceAdoptionRate());
        assertEquals(7, summary.getRangeDays());
    }

    @Test
    @DisplayName("COM-01：有数据时按事件与段落求和算出四项指标")
    void analytics_summary_computes_rates() {
        when(analyticsEventMapper.countDistinctSessions(eq("interview_session_created"), any())).thenReturn(10);
        when(analyticsEventMapper.countDistinctSessions(eq("interview_finished"), any())).thenReturn(6);
        when(analyticsEventMapper.countEvents(eq("interview_eval_attempt"), any())).thenReturn(8);
        when(analyticsEventMapper.countEvents(eq("interview_eval_success"), any())).thenReturn(6);
        when(analyticsEventMapper.countEvents(eq("resume_submitted"), any())).thenReturn(4);
        when(analyticsEventMapper.countEvents(eq("resume_completed"), any())).thenReturn(3);
        when(analyticsEventMapper.sumPropNumber(eq("resume_advice_shown"), eq("$.sections"), any())).thenReturn(20d);
        when(analyticsEventMapper.sumPropNumber(eq("resume_section_adopted"), eq("$.sections"), any())).thenReturn(5d);

        lenient().when(interviewSessionMapper.countAnsweredSessions(any())).thenReturn(10L);
        lenient().when(interviewSessionMapper.countFinishedAnsweredSessions(any())).thenReturn(6L);
        AnalyticsSummaryResponse summary = analyticsService.summary(7);

        assertEquals(60, summary.getInterviewCompletionRate());
        assertEquals(75, summary.getReportSuccessRate());
        assertEquals(75, summary.getResumeSuccessRate());
        assertEquals(25, summary.getAdviceAdoptionRate());
    }

    private CoveragePlanItem planItem(String ability, String evidence) {
        CoveragePlanItem item = new CoveragePlanItem();
        item.setAbility(ability);
        item.setExpectedEvidence(evidence);
        item.setFromResume(!evidence.isEmpty());
        return item;
    }
}
