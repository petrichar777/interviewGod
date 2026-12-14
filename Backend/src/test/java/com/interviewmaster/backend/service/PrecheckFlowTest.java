package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.InterviewMessageMapper;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.mapper.ResumeOptimizationMapper;
import com.interviewmaster.backend.mapper.UserMapper;
import com.interviewmaster.backend.model.PrecheckResult;
import com.interviewmaster.backend.model.dto.request.CreateInterviewSessionRequest;
import com.interviewmaster.backend.model.dto.request.InterviewPrecheckRequest;
import com.interviewmaster.backend.model.dto.request.SubmitInterviewAnswerRequest;
import com.interviewmaster.backend.model.dto.response.CoveragePlanItem;
import com.interviewmaster.backend.model.dto.response.CoveragePlanResponse;
import com.interviewmaster.backend.model.dto.response.CreateInterviewSessionResponse;
import com.interviewmaster.backend.model.dto.response.InterviewBrief;
import com.interviewmaster.backend.model.dto.response.PrecheckQuestion;
import com.interviewmaster.backend.model.dto.response.PrecheckSubmitResponse;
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
 * T-11 资料预检 + brief + 覆盖清单的验收测试。
 */
@ExtendWith(MockitoExtension.class)
class PrecheckFlowTest {

    private static final Long SESSION_ID = 2001L;
    private static final Long USER_ID = 9L;
    private static final String SESSION_KEY = "interview:session:2001";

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
        lenient().when(valueOperations.increment("interview:seq:session")).thenReturn(SESSION_ID);
        lenient().when(valueOperations.increment("interview:seq:message")).thenReturn(7001L);
        lenient().when(valueOperations.setIfAbsent(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);
        interviewService = new InterviewService(stringRedisTemplate, interviewSessionMapper, interviewMessageMapper, questionMapper,
                deepSeekService, new ObjectMapper(), redisUtil, checkinService, userMapper,
                resumeOptimizationMapper, applicationContext, TestFeatureProperties.allEnabled());
    }

    private PrecheckResult sampleResult() {
        PrecheckResult result = new PrecheckResult();
        InterviewBrief brief = new InterviewBrief();
        brief.setSummary("两年 Java 后端，主导过订单分库分表改造");
        brief.setRequirements(List.of("高并发下单链路"));
        brief.setHighlights(List.of("QPS 从 800 提升到 5000"));
        brief.setGaps(List.of("数据倾斜的处理方式"));
        result.setBrief(brief);
        CoveragePlanItem item = new CoveragePlanItem();
        item.setAbility("分库分表与数据倾斜治理");
        item.setExpectedEvidence("分库分表改造");
        result.setAbilities(List.of(item));
        result.setQuestions(List.of(PrecheckQuestion.of("遇到热点分片你怎么处理？", "影响追问深度")));
        return result;
    }

    private CreateInterviewSessionRequest request() {
        CreateInterviewSessionRequest request = new CreateInterviewSessionRequest();
        request.setJobTitle("Java 后端开发");
        request.setJdText("熟悉 Java 与 Redis");
        request.setExtractedResumeText("两年 Java 后端经验");
        request.setMode("COMPREHENSIVE");
        request.setStyle("GUIDED");
        return request;
    }

    @Test
    @DisplayName("T-11：创建会话立即返回（不阻塞模型），预检在后台产出 brief 与清单")
    void create_session_returns_immediately_and_precheck_runs_async() {
        when(deepSeekService.generateBriefAndCoverage(anyString(), anyString(), anyString(), anyString(), anyLong()))
                .thenReturn(sampleResult());

        CreateInterviewSessionResponse response = interviewService.createSession(USER_ID, request());

        assertEquals("PRECHECK", response.getInterviewPhase());
        assertNull(response.getFirstMessage());
        assertNotNull(response.getPrecheck());
        // 创建时预检还在跑，载荷是 PENDING，前端据此轮询
        assertEquals("PENDING", response.getPrecheck().getStatus());

        // 后台任务完成后 brief 与清单落库
        verify(interviewSessionMapper, timeout(3000)).upsertPrecheckArtifacts(eq(SESSION_ID), anyString(), anyString());
        verify(deepSeekService, timeout(3000)).generateBriefAndCoverage(
                anyString(), anyString(), anyString(), anyString(), anyLong());
    }

    @Test
    @DisplayName("T-11：预检超时/失败时降级，清单为空且按固定轮次进行")
    void precheck_failure_degrades_gracefully() {
        when(deepSeekService.generateBriefAndCoverage(anyString(), anyString(), anyString(), anyString(), anyLong()))
                .thenThrow(new RuntimeException("timeout"));

        CreateInterviewSessionResponse response = interviewService.createSession(USER_ID, request());

        // 创建时是 PENDING；后台任务失败后才降级为 EMPTY
        assertEquals("PENDING", response.getPrecheck().getStatus());
        assertEquals("PRECHECK", response.getInterviewPhase());
        verify(interviewSessionMapper, timeout(3000)).upsertPrecheckArtifacts(eq(SESSION_ID), anyString(), anyString());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(hashOperations, atLeastOnce()).putAll(eq(SESSION_KEY), captor.capture());
        Map<String, String> payload = captor.getAllValues().stream()
                .filter(map -> map.containsKey("precheckStatus"))
                .reduce((a, b) -> b)
                .orElseThrow(() -> new AssertionError("未找到预检状态写入"));
        assertEquals("EMPTY", payload.get("precheckStatus"));
        assertEquals("EMPTY", payload.get("coverageStatus"));
        assertEquals("true", payload.get("precheckDegraded"));
    }

    @Test
    @DisplayName("T-11：提交预检后生成开场首问，会话进入 OPENING")
    void submit_precheck_generates_opening() {
        Map<Object, Object> session = new HashMap<>();
        session.put("id", String.valueOf(SESSION_ID));
        session.put("userId", String.valueOf(USER_ID));
        session.put("title", "Java 后端开发 - 模拟面试");
        session.put("mode", "COMPREHENSIVE");
        session.put("style", "GUIDED");
        session.put("status", "IN_PROGRESS");
        session.put("interviewPhase", "PRECHECK");
        session.put("simulationMode", "FULL_SIM");
        session.put("currentTurn", "1");
        session.put("brief", "{\"summary\":\"两年 Java 后端\"}");
        session.put("coveragePlan", "[{\"ability\":\"分库分表与数据倾斜治理\"}]");
        session.put("coverageStatus", "READY");
        when(hashOperations.entries(SESSION_KEY)).thenReturn(session);
        when(deepSeekService.generateOpeningQuestion(anyString(), anyString(), anyString(), anyString(),
                anyString(), anyString(), anyString()))
                .thenReturn("我是本场面试官，先做个自我介绍。第一问：你做过最复杂的系统是什么？");

        InterviewPrecheckRequest request = new InterviewPrecheckRequest();
        InterviewPrecheckRequest.Answer answer = new InterviewPrecheckRequest.Answer();
        answer.setQuestion("遇到热点分片你怎么处理？");
        answer.setAnswer("做二级拆分");
        request.setAnswers(List.of(answer));

        PrecheckSubmitResponse response = interviewService.submitPrecheck(USER_ID, SESSION_ID, request);

        assertNotNull(response.getFirstMessage());
        assertTrue(response.getFirstMessage().getContent().contains("自我介绍"));
        assertEquals("OPENING", response.getInterviewPhase());
        assertFalse(response.getSkipped());
        assertEquals(1, response.getCoveragePlan() == null ? 0 : response.getCoveragePlan().size());
    }

    @Test
    @DisplayName("T-11：跳过预检走同一接口，同样返回开场首问")
    void skip_precheck_uses_same_endpoint() {
        Map<Object, Object> session = new HashMap<>();
        session.put("id", String.valueOf(SESSION_ID));
        session.put("userId", String.valueOf(USER_ID));
        session.put("title", "Java 后端开发 - 模拟面试");
        session.put("mode", "COMPREHENSIVE");
        session.put("style", "GUIDED");
        session.put("status", "IN_PROGRESS");
        session.put("interviewPhase", "PRECHECK");
        session.put("simulationMode", "FULL_SIM");
        session.put("currentTurn", "1");
        when(hashOperations.entries(SESSION_KEY)).thenReturn(session);
        when(deepSeekService.generateOpeningQuestion(anyString(), anyString(), anyString(), anyString(),
                anyString(), anyString(), anyString()))
                .thenReturn("我是本场面试官。第一问：介绍一下你的项目。");

        InterviewPrecheckRequest request = new InterviewPrecheckRequest();
        request.setSkipped(true);

        PrecheckSubmitResponse response = interviewService.submitPrecheck(USER_ID, SESSION_ID, request);

        assertTrue(response.getSkipped());
        assertNotNull(response.getFirstMessage());
        assertEquals("OPENING", response.getInterviewPhase());
    }

    @Test
    @DisplayName("T-11：预检阶段作答被拒，预检完成后不允许重复提交")
    void precheck_phase_guards() {
        Map<Object, Object> session = new HashMap<>();
        session.put("id", String.valueOf(SESSION_ID));
        session.put("userId", String.valueOf(USER_ID));
        session.put("title", "Java 后端开发 - 模拟面试");
        session.put("mode", "COMPREHENSIVE");
        session.put("style", "GUIDED");
        session.put("status", "IN_PROGRESS");
        session.put("interviewPhase", "PRECHECK");
        session.put("simulationMode", "FULL_SIM");
        session.put("currentTurn", "1");
        when(hashOperations.entries(SESSION_KEY)).thenReturn(session);

        SubmitInterviewAnswerRequest answer = new SubmitInterviewAnswerRequest();
        answer.setContent("我先回答");
        answer.setTurnNo(1);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.submitAnswer(USER_ID, SESSION_ID, answer));
        assertEquals(409, ex.getCode());
        assertTrue(ex.getMessage().contains("预检"));

        // 预检已完成（阶段已推进到 OPENING）时，重复提交要被拒绝
        Map<Object, Object> finished = new HashMap<>(session);
        finished.put("interviewPhase", "OPENING");
        when(hashOperations.entries(SESSION_KEY)).thenReturn(finished);
        BusinessException repeat = assertThrows(BusinessException.class,
                () -> interviewService.submitPrecheck(USER_ID, SESSION_ID, new InterviewPrecheckRequest()));
        assertEquals(409, repeat.getCode());
    }

    @Test
    @DisplayName("T-11：覆盖清单不再懒生成，读取只反映预检阶段的落库结果")
    void coverage_plan_is_read_only_now() {
        Map<Object, Object> session = new HashMap<>();
        session.put("id", String.valueOf(SESSION_ID));
        session.put("userId", String.valueOf(USER_ID));
        session.put("status", "IN_PROGRESS");
        when(hashOperations.entries(SESSION_KEY)).thenReturn(session);

        CoveragePlanResponse response = interviewService.getCoveragePlan(USER_ID, SESSION_ID);

        assertEquals("EMPTY", response.getStatus());
        assertTrue(response.getItems().isEmpty());
        verify(deepSeekService, never()).generateCoveragePlan(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("T-11：创建时预检状态为 PENDING，后台完成后写入 brief/清单/澄清问题")
    void precheck_artifacts_written_after_async_generation() {
        when(deepSeekService.generateBriefAndCoverage(anyString(), anyString(), anyString(), anyString(), anyLong()))
                .thenReturn(sampleResult());

        interviewService.createSession(USER_ID, request());

        // 等后台任务落库后再捕获 hash 写入（hash 写在前、DB 写在后）
        verify(interviewSessionMapper, timeout(3000)).upsertPrecheckArtifacts(eq(SESSION_ID), anyString(), anyString());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(hashOperations, atLeastOnce()).putAll(eq(SESSION_KEY), captor.capture());
        Map<String, String> payload = captor.getAllValues().stream()
                .filter(map -> map.containsKey("precheckStatus"))
                .reduce((a, b) -> b)
                .orElseThrow(() -> new AssertionError("未找到预检产物写入"));
        assertEquals("READY", payload.get("precheckStatus"));
        assertEquals("READY", payload.get("coverageStatus"));
        assertTrue(payload.get("brief").contains("分库分表"));
        assertTrue(payload.get("coveragePlan").contains("分库分表与数据倾斜治理"));
        assertTrue(payload.get("precheckQuestions").contains("热点分片"));
    }
}
