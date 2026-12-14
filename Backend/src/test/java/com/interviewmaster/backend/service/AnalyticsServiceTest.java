package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.mapper.AnalyticsEventMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.model.dto.request.AnalyticsEventRequest;
import com.interviewmaster.backend.model.dto.response.AnalyticsSummaryResponse;
import com.interviewmaster.backend.model.entity.AnalyticsEvent;
import java.time.LocalDateTime;
import java.util.ArrayList;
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

/**
 * T-18 / T-19：埋点白名单与看板指标口径。
 *
 * <p>只覆盖能纯逻辑验证的部分：白名单过滤、漏斗除零、轮次分档与 token 估算；
 * 真实 SQL 行为交给集成环境回归。</p>
 */
@ExtendWith(MockitoExtension.class)
class AnalyticsServiceTest {

    @Mock
    private AnalyticsEventMapper analyticsEventMapper;

    @Mock
    private InterviewSessionMapper interviewSessionMapper;

    @Mock
    private AiUsageService aiUsageService;

    private AnalyticsService analyticsService;

    @BeforeEach
    void setUp() {
        analyticsService = new AnalyticsService(analyticsEventMapper, interviewSessionMapper, aiUsageService,
                new ObjectMapper());
    }

    @Test
    @DisplayName("未在白名单登记的事件被丢弃，不落库")
    void dropsEventOutsideWhitelist() {
        AnalyticsEventRequest request = requestOf("some_random_event", "interview_report_opened");

        analyticsService.record(1L, request);

        ArgumentCaptor<List<AnalyticsEvent>> captor = captorOfRows();
        verify(analyticsEventMapper).insertBatch(captor.capture());
        assertEquals(1, captor.getValue().size());
        assertEquals("interview_report_opened", captor.getValue().get(0).getEventName());
    }

    @Test
    @DisplayName("FR-15 的十个新事件全部在白名单内（含预检提交，此前后端漏登记导致数据丢失）")
    void acceptsAllFr15Events() {
        List<String> events = List.of("interview_precheck_shown", "interview_precheck_submitted",
                "interview_precheck_skipped", "interview_phase_changed", "interview_hint_used",
                "interview_question_skipped", "interview_reverse_qa_submitted", "interview_report_opened",
                "interview_report_advice_expanded", "interview_report_retrain_clicked",
                "interview_report_question_bank_clicked");
        List<AnalyticsEventRequest.EventItem> items = new ArrayList<>();
        for (String name : events) {
            AnalyticsEventRequest.EventItem item = new AnalyticsEventRequest.EventItem();
            item.setEventName(name);
            items.add(item);
        }
        AnalyticsEventRequest request = new AnalyticsEventRequest();
        request.setEvents(items);

        analyticsService.record(1L, request);

        ArgumentCaptor<List<AnalyticsEvent>> captor = captorOfRows();
        verify(analyticsEventMapper).insertBatch(captor.capture());
        assertEquals(events.size(), captor.getValue().size());
    }

    @Test
    @DisplayName("窗口内没有任何事件时分母为 0，所有比率返回 null 而不是 0%")
    void returnsNullRatesWithoutDenominator() {
        lenient().when(analyticsEventMapper.countDistinctSessions(anyString(), any())).thenReturn(0);
        lenient().when(analyticsEventMapper.countEvents(anyString(), any())).thenReturn(0);
        lenient().when(analyticsEventMapper.sumPropNumber(anyString(), anyString(), any())).thenReturn(0D);
        lenient().when(analyticsEventMapper.countDistinctSessionsIn(anyList(), any())).thenReturn(0);
        when(analyticsEventMapper.countDistinctSessionsByProp(anyString(), anyString(), anyString(), any()))
                .thenReturn(0);
        lenient().when(interviewSessionMapper.countDegradedSessions(any())).thenReturn(0L);
        lenient().when(interviewSessionMapper.turnDistribution(any())).thenReturn(List.of());
        lenient().when(aiUsageService.sum(anyString(), anyInt())).thenReturn(new long[] {0, 0, 0});

        AnalyticsSummaryResponse summary = analyticsService.summary(7);

        assertNull(summary.getInterviewCompletionRate());
        assertNull(summary.getReportOpenRate());
        assertNull(summary.getRetrainConversionRate());
        assertNull(summary.getPrecheckDropRate());
        assertNull(summary.getTokenPerSessionEstimate());
        assertEquals(0, summary.getTurnSampleSize());
    }

    @Test
    @DisplayName("漏斗与成本指标按会话去重口径计算，轮次分布聚成各档")
    void computesUpgradeMetrics() {
        lenient().when(analyticsEventMapper.countDistinctSessions(eq("interview_session_created"), any())).thenReturn(10);
        lenient().when(interviewSessionMapper.countFinishedSessions(any())).thenReturn(8L);
        lenient().when(analyticsEventMapper.countDistinctSessions(eq("interview_eval_attempt"), any())).thenReturn(8);
        lenient().when(analyticsEventMapper.countDistinctSessions(eq("interview_eval_success"), any())).thenReturn(8);
        lenient().when(analyticsEventMapper.countDistinctSessions(eq("resume_submitted"), any())).thenReturn(0);
        lenient().when(analyticsEventMapper.countDistinctSessions(eq("resume_completed"), any())).thenReturn(0);
        lenient().when(analyticsEventMapper.countDistinctCompletedSessions(eq("interview_report_opened"), any())).thenReturn(6);
        lenient().when(analyticsEventMapper.countDistinctSessions(eq("interview_precheck_shown"), any())).thenReturn(10);
        lenient().when(analyticsEventMapper.countDistinctSessionsIn(anyList(), any())).thenReturn(3);
        when(analyticsEventMapper.countDistinctSessionsByProp(anyString(), anyString(), eq("OPENING"), any()))
                .thenReturn(7);
        lenient().when(analyticsEventMapper.sumPropNumber(anyString(), anyString(), any())).thenReturn(0D);
        lenient().when(interviewSessionMapper.countDegradedSessions(any())).thenReturn(2L);
        lenient().when(interviewSessionMapper.turnDistribution(any())).thenReturn(turnRows());
        lenient().when(aiUsageService.sum(anyString(), anyInt())).thenReturn(new long[] {40000, 20000, 20});

        AnalyticsSummaryResponse summary = analyticsService.summary(7);

        assertEquals(6, summary.getReportOpenedSessions());
        assertEquals(75, summary.getReportOpenRate());
        assertEquals(3, summary.getRetrainClickedSessions());
        assertEquals(50, summary.getRetrainConversionRate());
        assertEquals(30, summary.getPrecheckDropRate());
        assertEquals(2, summary.getDegradationCount());
        assertEquals(5, summary.getTurnSampleSize());
        assertEquals(3, summary.getTurnDistribution().size());
        assertEquals(6000, summary.getTokenPerSessionEstimate());
        assertEquals(20L, summary.getAiCalls());
    }

    @Test
    @DisplayName("预检进入量超过展示量时流失率不为负")
    void clampsDropRate() {
        stubEmptyEvents();
        lenient().when(analyticsEventMapper.countDistinctSessions(eq("interview_precheck_shown"), any())).thenReturn(4);
        when(analyticsEventMapper.countDistinctSessionsByProp(anyString(), anyString(), eq("OPENING"), any()))
                .thenReturn(9);

        AnalyticsSummaryResponse summary = analyticsService.summary(7);

        assertEquals(0, summary.getPrecheckDropRate());
    }

    @Test
    @DisplayName("埋点落库失败不影响接口返回")
    void swallowsPersistenceFailure() {
        AnalyticsEventRequest request = requestOf("interview_report_opened");
        when(analyticsEventMapper.insertBatch(anyList())).thenThrow(new RuntimeException("db down"));

        analyticsService.record(1L, request);

        verify(analyticsEventMapper).insertBatch(anyList());
    }

    private void stubEmptyEvents() {
        lenient().when(analyticsEventMapper.countDistinctSessions(anyString(), any())).thenReturn(0);
        lenient().when(analyticsEventMapper.countEvents(anyString(), any())).thenReturn(0);
        lenient().when(analyticsEventMapper.sumPropNumber(anyString(), anyString(), any())).thenReturn(0D);
        lenient().when(analyticsEventMapper.countDistinctSessionsIn(anyList(), any())).thenReturn(0);
        lenient().when(interviewSessionMapper.countDegradedSessions(any())).thenReturn(0L);
        lenient().when(interviewSessionMapper.turnDistribution(any())).thenReturn(List.of());
        lenient().when(aiUsageService.sum(anyString(), anyInt())).thenReturn(new long[] {0, 0, 0});
    }

    private List<Map<String, Object>> turnRows() {
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row(3, 2));
        rows.add(row(5, 2));
        rows.add(row(8, 1));
        return rows;
    }

    private Map<String, Object> row(int bucket, int count) {
        Map<String, Object> map = new HashMap<>();
        map.put("bucket", bucket);
        map.put("cnt", count);
        return map;
    }

    private AnalyticsEventRequest requestOf(String... names) {
        List<AnalyticsEventRequest.EventItem> items = new ArrayList<>();
        for (String name : names) {
            AnalyticsEventRequest.EventItem item = new AnalyticsEventRequest.EventItem();
            item.setEventName(name);
            items.add(item);
        }
        AnalyticsEventRequest request = new AnalyticsEventRequest();
        request.setEvents(items);
        return request;
    }

    @SuppressWarnings("unchecked")
    private ArgumentCaptor<List<AnalyticsEvent>> captorOfRows() {
        return ArgumentCaptor.forClass(List.class);
    }

    @Test
    @DisplayName("空请求与空事件名直接忽略，不触发数据库写入")
    void skipsEmptyRequest() {
        AnalyticsEventRequest request = new AnalyticsEventRequest();
        request.setEvents(List.of());

        analyticsService.record(1L, request);

        verify(analyticsEventMapper, never()).insertBatch(anyList());
    }

    @Test
    @DisplayName("统计窗口按 1~90 天夹取，传 0 或超大值都回落")
    void clampsRangeDays() {
        stubEmptyEvents();
        when(analyticsEventMapper.countDistinctSessionsByProp(anyString(), anyString(), anyString(), any()))
                .thenReturn(0);

        assertEquals(7, analyticsService.summary(0).getRangeDays());
        assertEquals(90, analyticsService.summary(365).getRangeDays());
        assertEquals(7, analyticsService.summary(null).getRangeDays());
    }

    @Test
    @DisplayName("令牌分钟级时间参数不受窗口影响：since 会被传给 mapper")
    void passesSinceToMapper() {
        stubEmptyEvents();
        when(analyticsEventMapper.countDistinctSessionsByProp(anyString(), anyString(), anyString(), any()))
                .thenReturn(0);

        analyticsService.summary(7);

        verify(interviewSessionMapper).countDegradedSessions(any(LocalDateTime.class));
    }
}
