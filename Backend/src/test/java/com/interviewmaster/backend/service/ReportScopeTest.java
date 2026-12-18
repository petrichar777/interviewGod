package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.mapper.InterviewMessageMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.mapper.ResumeOptimizationMapper;
import com.interviewmaster.backend.mapper.UserMapper;
import com.interviewmaster.backend.model.dto.response.DerivedSessionsResponse;
import com.interviewmaster.backend.model.dto.response.InterviewReportListResponse;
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
 * T-17 报告口径与专项排除统计的验收测试。
 */
@ExtendWith(MockitoExtension.class)
class ReportScopeTest {

    private static final Long USER_ID = 29L;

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
        interviewService = new InterviewService(stringRedisTemplate, interviewSessionMapper, interviewMessageMapper,
                questionMapper, deepSeekService, new ObjectMapper(), redisUtil, checkinService, userMapper,
                resumeOptimizationMapper, applicationContext, TestFeatureProperties.allEnabled());
    }

    private Map<String, Object> reportRow(Long id, String title, Integer turnCount, Integer coverageRate) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", id);
        row.put("title", title);
        row.put("difficulty", 1);
        row.put("focus", 1);
        row.put("finished_at", "2026-12-04T10:00:00");
        row.put("answeredTurns", turnCount);
        row.put("retrainFromSessionId", null);
        String evaluation = "{\"totalScore\":72,\"coverageRate\":" + (coverageRate == null ? "null" : coverageRate) + "}";
        row.put("evaluation", evaluation);
        return row;
    }

    @Test
    @DisplayName("T-17：报告列表带出轮次与覆盖率（专项已在 SQL 层排除）")
    void report_list_exposes_turn_count_and_coverage() {
        when(interviewSessionMapper.listCompletedSessions(eq(USER_ID), any(), any(), anyInt(), anyInt()))
                .thenReturn(List.of(reportRow(11L, "Java 后端 - 模拟面试", 4, 80)));
        when(interviewSessionMapper.aggregateScores(eq(USER_ID), any(), any())).thenReturn(Map.of());

        var response = interviewService.listReports(USER_ID, 1, 8, null);

        assertEquals(1, response.getList().size());
        InterviewReportListResponse.ReportItem item = response.getList().get(0);
        assertEquals(4, item.getTurnCount());
        assertEquals(80, item.getCoverageRate());
        assertFalse(Boolean.TRUE.equals(item.getIsRetrain()));
    }

    @Test
    @DisplayName("T-17：趋势数据同步带出轮次，供前端判断轮次差")
    void trend_items_expose_turn_count() {
        when(interviewSessionMapper.listLatestScoredSessions(eq(USER_ID), anyInt()))
                .thenReturn(new java.util.ArrayList<>(List.of(
                        reportRow(12L, "第一场", 3, 60), reportRow(13L, "第二场", 7, 90))));

        var items = interviewService.getTrendScores(USER_ID, 15);

        assertEquals(2, items.size());
        // 趋势按时间正序：最早在前，最新在后
        assertEquals(7, items.get(0).getTurnCount());
        assertEquals(3, items.get(1).getTurnCount());
        assertEquals(90, items.get(0).getCoverageRate());
    }

    @Test
    @DisplayName("T-17：专项结论只在来源报告的「由本场衍生」区返回")
    void derived_sessions_listed_for_source_only() {
        Map<Object, Object> session = new HashMap<>();
        session.put("id", "500");
        session.put("userId", String.valueOf(USER_ID));
        session.put("status", "FINISHED");
        lenient().when(hashOperations.entries("interview:session:500")).thenReturn(session);
        Map<String, Object> derived = new HashMap<>();
        derived.put("id", 900L);
        derived.put("title", "数据一致性治理专项 - 模拟面试");
        derived.put("finished_at", "2026-12-04T12:00:00");
        derived.put("answeredTurns", 3);
        derived.put("evaluation", "{\"totalScore\":68}");
        when(interviewSessionMapper.listDerivedRetrainSessions(USER_ID, 500L)).thenReturn(List.of(derived));

        DerivedSessionsResponse response = interviewService.getDerivedSessions(USER_ID, 500L);

        assertEquals(1, response.getItems().size());
        assertEquals(900L, response.getItems().get(0).getSessionId());
        assertEquals(3, response.getItems().get(0).getTurnCount());
        assertEquals(68, response.getItems().get(0).getTotalScore());
    }

    @Test
    @DisplayName("T-17：会话详情带出专项标记，供报告标「专项练习」")
    void detail_marks_retrain_session() {
        Map<Object, Object> session = new HashMap<>();
        session.put("id", "900");
        session.put("userId", String.valueOf(USER_ID));
        session.put("status", "FINISHED");
        session.put("interviewPhase", "EVALUATING");
        session.put("retrainFromSessionId", "500");
        session.put("coverageDriven", "false");
        lenient().when(hashOperations.entries("interview:session:900")).thenReturn(session);

        var detail = interviewService.getSessionInfo(USER_ID, 900L);

        assertTrue(detail.getRetrain());
        assertEquals(500L, detail.getRetrainFromSessionId());
    }

    @Test
    @DisplayName("T-17：专项排除必须下推到 SQL，四处聚合查询都要带条件")
    void retrain_exclusion_is_pushed_down_to_sql() throws Exception {
        // 通过反射读取 Mapper 注解，确认四处 SQL 都含专项过滤条件
        var mapperClass = InterviewSessionMapper.class;
        String[] methods = {"countCompletedSessions", "aggregateScores"};
        for (String method : methods) {
            var method1 = mapperClass.getMethod(method, Long.class, String.class, Integer.class);
            var select = method1.getAnnotation(org.apache.ibatis.annotations.Select.class);
            assertNotNull(select, method + " 缺少 @Select");
            String sql = String.join(" ", select.value()).toLowerCase();
            assertTrue(sql.contains("retrain_from_session_id is null"),
                    method + " 必须把专项过滤下推到 SQL： " + sql);
        }
        // listLatestScoredSessions 与 listCompletedSessions 的参数类型不同，单独校验
        var trendMethod = mapperClass.getMethod("listLatestScoredSessions", Long.class, int.class);
        String trendSql = String.join(" ", trendMethod.getAnnotation(
                org.apache.ibatis.annotations.Select.class).value()).toLowerCase();
        assertTrue(trendSql.contains("retrain_from_session_id is null"));

        var listMethod = mapperClass.getMethod("listCompletedSessions", Long.class, String.class,
                Integer.class, int.class, int.class);
        String listSql = String.join(" ", listMethod.getAnnotation(
                org.apache.ibatis.annotations.Select.class).value()).toLowerCase();
        assertTrue(listSql.contains("retrain_from_session_id is null"));
        // 轮次统计也必须在 SQL 里完成，不在 Java 层补
        assertTrue(listSql.contains("answeredturns"));
        assertTrue(trendSql.contains("answeredturns"));
    }
}
