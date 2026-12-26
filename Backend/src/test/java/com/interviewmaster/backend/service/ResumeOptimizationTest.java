package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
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
import com.interviewmaster.backend.model.dto.request.ResumeOptimizeRequest;
import com.interviewmaster.backend.model.dto.response.ResumeOptimizeAsyncResponse;
import com.interviewmaster.backend.model.dto.response.ResumeOptimizeResponse;
import com.interviewmaster.backend.model.dto.response.ResumeOptimizeResultResponse;
import com.interviewmaster.backend.model.dto.response.QuotaInfoResponse;
import com.interviewmaster.backend.model.entity.ResumeOptimization;
import com.interviewmaster.backend.model.entity.User;
import com.interviewmaster.backend.util.RedisUtil;
import com.interviewmaster.backend.support.TestFeatureProperties;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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

@ExtendWith(MockitoExtension.class)
@DisplayName("简历优化模块测试")
class ResumeOptimizationTest {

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
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<String, ResumeOptimization> taskStore = new ConcurrentHashMap<>();

    private ResumeOptimization copyTask(ResumeOptimization source) {
        ResumeOptimization copy = new ResumeOptimization();
        copy.setId(source.getId());
        copy.setUserId(source.getUserId());
        copy.setTaskId(source.getTaskId());
        copy.setResumeName(source.getResumeName());
        copy.setTargetJob(source.getTargetJob());
        copy.setResumeText(source.getResumeText());
        copy.setJobDescription(source.getJobDescription());
        copy.setResultJson(source.getResultJson());
        copy.setStatus(source.getStatus());
        copy.setErrorMessage(source.getErrorMessage());
        copy.setQuotaHold(source.getQuotaHold());
        copy.setQuotaRefunded(source.getQuotaRefunded());
        copy.setCreatedAt(source.getCreatedAt());
        copy.setUpdatedAt(source.getUpdatedAt());
        return copy;
    }

    private User makeUser(Long id, int extraResumeQuota) {
        User user = new User();
        user.setId(id);
        user.setUsername("testuser" + id);
        user.setExtraResumeQuota(extraResumeQuota);
        return user;
    }

    private ResumeOptimizeRequest makeRequest(String resumeText, String jd) {
        ResumeOptimizeRequest req = new ResumeOptimizeRequest();
        req.setResumeText(resumeText);
        req.setJobDescription(jd);
        return req;
    }

    private ResumeOptimizeResponse makeAiResponse() {
        ResumeOptimizeResponse r = new ResumeOptimizeResponse();
        r.setOverallScore(85);
        r.setSummary("整体评价良好");
        ResumeOptimizeResponse.ResumeDimension dim = new ResumeOptimizeResponse.ResumeDimension();
        dim.setName("完整性");
        dim.setScore(18);
        dim.setMaxScore(25);
        dim.setComment("结构完整");
        r.setDimensions(List.of(dim));
        ResumeOptimizeResponse.SectionAdvice advice = new ResumeOptimizeResponse.SectionAdvice();
        advice.setSectionName("项目经历");
        advice.setOriginalSummary("项目描述");
        advice.setOriginalText("负责订单系统");
        advice.setRewrittenText("负责订单系统接口优化");
        advice.setSuggestion("强化技术动作");
        r.setSectionAdvice(List.of(advice));
        r.setJdMatch("匹配度较高");
        r.setInterviewInsights(List.of("改进沟通表达"));
        return r;
    }

    @BeforeEach
    void setUp() {
        lenient().when(checkinService.getContinuousDays(anyLong())).thenReturn(0);
        lenient().when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        lenient().when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        lenient().when(stringRedisTemplate.opsForList()).thenReturn(listOperations);
        // Mock ApplicationContext.getBean to return the same interviewService
        // so async method is called synchronously in tests.
        lenient().when(applicationContext.getBean(InterviewService.class))
                .thenAnswer(inv -> interviewService);
        taskStore.clear();
        // 任务落库默认成功并保存在内存中，模拟同一任务行后续查询/状态更新
        lenient().when(resumeOptimizationMapper.insert(any(ResumeOptimization.class))).thenAnswer(inv -> {
            ResumeOptimization record = inv.getArgument(0);
            taskStore.put(record.getTaskId(), copyTask(record));
            return 1;
        });
        // 11-D 终态条件写：任务行仍为 PROCESSING 时本次更新生效；外部构造的任务默认视为更新成功
        lenient().when(resumeOptimizationMapper.updateResultByTaskId(
                        anyString(), anyString(), anyString(), nullable(String.class)))
                .thenAnswer(inv -> {
                    ResumeOptimization record = taskStore.get(inv.getArgument(0));
                    if (record == null) {
                        return 1;
                    }
                    if (!"PROCESSING".equals(record.getStatus())) {
                        return 0;
                    }
                    record.setStatus(inv.getArgument(1));
                    record.setResultJson(inv.getArgument(2));
                    record.setErrorMessage(inv.getArgument(3));
                    return 1;
                });
        lenient().when(resumeOptimizationMapper.selectByTaskIdAndUserId(anyString(), anyLong()))
                .thenAnswer(inv -> taskStore.get(inv.getArgument(0)));
        // R03 每日额度账本默认：占用成功、退款成功；具体用例可覆盖为失败/异常
        lenient().when(resumeOptimizationMapper.ensureDailyQuotaRow(anyLong(), any())).thenReturn(1);
        lenient().when(resumeOptimizationMapper.tryIncrementDailyQuota(anyLong(), any(), anyInt())).thenReturn(1);
        lenient().when(resumeOptimizationMapper.decrementDailyQuota(anyLong(), any())).thenReturn(1);
        lenient().when(resumeOptimizationMapper.selectDailyUsed(anyLong(), any())).thenReturn(null);
        lenient().when(resumeOptimizationMapper.raiseDailyQuotaUsed(anyLong(), any(), anyInt())).thenReturn(1);
        lenient().when(resumeOptimizationMapper.insertQuotaOperation(anyString(), anyLong(), anyString())).thenReturn(1);
        lenient().when(resumeOptimizationMapper.markQuotaOperationRefundPending(anyString(), anyLong())).thenReturn(1);
        lenient().when(resumeOptimizationMapper.markQuotaOperationConsumed(anyString(), anyLong())).thenReturn(1);
        lenient().when(resumeOptimizationMapper.refundExtraQuotaOperationOnce(anyString(), anyLong())).thenReturn(1);
        lenient().when(resumeOptimizationMapper.refundDailyQuotaOperationOnce(anyString(), anyLong(), any(), anyString()))
                .thenReturn(1);
        lenient().when(resumeOptimizationMapper.listRecoverableQuotaOperations(anyLong(), any()))
                .thenReturn(Collections.emptyList());
        lenient().when(resumeOptimizationMapper.refundDailyQuotaOnce(anyString(), anyLong(), any(), anyString()))
                .thenAnswer(inv -> {
                    ResumeOptimization record = taskStore.get(inv.getArgument(0));
                    if (record == null) {
                        return 1;
                    }
                    if (!"FAILED".equals(record.getStatus())
                            || (record.getQuotaRefunded() != null && record.getQuotaRefunded() >= 1)) {
                        return 0;
                    }
                    record.setQuotaRefunded(1);
                    return 1;
                });
        lenient().when(resumeOptimizationMapper.refundExtraQuotaOnce(anyString(), anyLong()))
                .thenAnswer(inv -> {
                    ResumeOptimization record = taskStore.get(inv.getArgument(0));
                    if (record == null) {
                        return 1;
                    }
                    if (!"FAILED".equals(record.getStatus())
                            || (record.getQuotaRefunded() != null && record.getQuotaRefunded() >= 1)) {
                        return 0;
                    }
                    record.setQuotaRefunded(1);
                    return 1;
                });
        interviewService = new InterviewService(stringRedisTemplate, interviewSessionMapper,
                interviewMessageMapper, questionMapper, deepSeekService, objectMapper, redisUtil, checkinService,
                userMapper, resumeOptimizationMapper, applicationContext,
                TestFeatureProperties.allEnabled());
    }

    // ========================================================================
    // 1. 基础功能测试
    // ========================================================================
    @Nested
    @DisplayName("同步优化 (optimizeResume)")
    class SyncOptimize {

        @Test
        @DisplayName("正常流程：返回 AI 分析结果")
        void success() {
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            ResumeOptimizeResponse aiResult = makeAiResponse();
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(aiResult);

            ResumeOptimizeResponse result = interviewService.optimizeResume(1L,
                    makeRequest("我的简历内容", "Java 后端"));

            assertNotNull(result);
            assertEquals(85, result.getOverallScore());
            assertEquals("整体评价良好", result.getSummary());
            verify(deepSeekService, times(1)).optimizeResume(anyString(), anyString(), any());
            verify(resumeOptimizationMapper, times(1)).insertQuotaOperation(
                    anyString(), eq(1L), eq("DAILY|" + java.time.LocalDate.now()));
            verify(resumeOptimizationMapper, times(1)).markQuotaOperationConsumed(anyString(), eq(1L));
        }

        @Test
        @DisplayName("AI 返回 null 时抛出异常")
        void aiReturnsNull() {
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(null);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(1L, makeRequest("resume", "JD")));

            assertTrue(ex.getMessage().contains("AI 简历分析失败"));
        }

        @Test
        @DisplayName("简历内容为空时抛出异常")
        void emptyResumeText() {
            ResumeOptimizeRequest req = makeRequest("  ", "JD");
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(1L, req));

            assertEquals("简历内容不能为空", ex.getMessage());
        }

        @Test
        @DisplayName("未登录用户抛出 401")
        void unauthenticated() {
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(null, makeRequest("r", "j")));

            assertEquals(401, ex.getCode());
        }
    }

    @Nested
    @DisplayName("异步优化 (optimizeResumeAsync)")
    class AsyncOptimize {

        @Test
        @DisplayName("正常流程：返回 taskId，异步处理完成后 Redis + DB 写入结果")
        void success() {
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            ResumeOptimizeResponse aiResult = makeAiResponse();
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(aiResult);

            ResumeOptimizeAsyncResponse response = interviewService.optimizeResumeAsync(1L,
                    makeRequest("简历内容", "JD"));

            assertNotNull(response.getTaskId());
            assertTrue(response.getTaskId().startsWith("ro_1_"));

            // Verify DB insert with PROCESSING status
            ArgumentCaptor<ResumeOptimization> recordCaptor = ArgumentCaptor.forClass(ResumeOptimization.class);
            verify(resumeOptimizationMapper, times(1)).insert(recordCaptor.capture());
            assertEquals("PROCESSING", recordCaptor.getValue().getStatus());
            assertEquals("简历内容", recordCaptor.getValue().getResumeText());
            assertEquals("JD", recordCaptor.getValue().getJobDescription());

            // Verify Redis：配额占用记录 + 初始状态 + DONE 结果 共 3 次 set
            ArgumentCaptor<String> redisKeyCaptor = ArgumentCaptor.forClass(String.class);
            ArgumentCaptor<String> redisValueCaptor = ArgumentCaptor.forClass(String.class);
            verify(valueOperations, times(3)).set(redisKeyCaptor.capture(), redisValueCaptor.capture(), any());
            // 所有 key 都应引用同一个 taskId
            for (String key : redisKeyCaptor.getAllValues()) {
                assertTrue(key.contains(response.getTaskId()));
            }
            // 最后一次写入应为 DONE 状态
            assertTrue(redisValueCaptor.getAllValues().get(2).contains("DONE"));

            // Verify DB updated to DONE after async completes
            verify(resumeOptimizationMapper, times(1))
                    .updateResultByTaskId(eq(response.getTaskId()), eq("DONE"), anyString(), eq(null));
        }

        @Test
        @DisplayName("AI 抛出异常时状态标记为 FAILED")
        void aiThrowsException() {
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenThrow(new RuntimeException("DeepSeek API 超时"));

            ResumeOptimizeAsyncResponse response = interviewService.optimizeResumeAsync(1L,
                    makeRequest("简历", "JD"));

            // Verify DB updated to FAILED with error message
            verify(resumeOptimizationMapper, times(1))
                    .updateResultByTaskId(eq(response.getTaskId()), eq("FAILED"), anyString(),
                            eq("DeepSeek API 超时"));
        }

        @Test
        @DisplayName("AI 返回 null 时状态标记为 FAILED")
        void aiReturnsNull() {
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(null);

            ResumeOptimizeAsyncResponse response = interviewService.optimizeResumeAsync(1L,
                    makeRequest("简历", "JD"));

            verify(resumeOptimizationMapper, times(1))
                    .updateResultByTaskId(eq(response.getTaskId()), eq("FAILED"), anyString(),
                            eq("AI 简历分析返回空结果"));
        }

        @Test
        @DisplayName("AI 返回缺改写建议的最小结果时标记 FAILED 并退款")
        void incompleteAiResultMarksFailedAndRefunds() {
            ResumeOptimizeResponse incomplete = makeAiResponse();
            incomplete.setSectionAdvice(List.of());
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(incomplete);
            String hold = "DAILY|" + java.time.LocalDate.now();

            ResumeOptimizeAsyncResponse response = interviewService.optimizeResumeAsync(1L,
                    makeRequest("简历", "JD"));

            verify(resumeOptimizationMapper).updateResultByTaskId(eq(response.getTaskId()), eq("FAILED"),
                    anyString(), anyString());
            verify(resumeOptimizationMapper).refundDailyQuotaOnce(
                    eq(response.getTaskId()), eq(1L), eq(java.time.LocalDate.now()), eq(hold));
            verify(resumeOptimizationMapper, never()).updateResultByTaskId(eq(response.getTaskId()), eq("DONE"),
                    anyString(), any());
        }

        @Test
        @DisplayName("失败退还每日基础额度（RS-02）：按数据库任务行幂等退还")
        void failureRefundsDailyQuota() {
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenThrow(new RuntimeException("DeepSeek API 超时"));
            String hold = "DAILY|" + java.time.LocalDate.now();

            ResumeOptimizeAsyncResponse response = interviewService.optimizeResumeAsync(1L,
                    makeRequest("简历", "JD"));

            // 占用记录为 DAILY，失败后按任务行条件更新退还每日账本
            verify(valueOperations).set(eq("resume:quota:hold:" + response.getTaskId()), eq(hold), any());
            verify(resumeOptimizationMapper).tryIncrementDailyQuota(eq(1L), eq(java.time.LocalDate.now()), eq(5));
            verify(resumeOptimizationMapper, times(1)).refundDailyQuotaOnce(
                    eq(response.getTaskId()), eq(1L), eq(java.time.LocalDate.now()), eq(hold));
            verify(valueOperations, never()).decrement(anyString());
            verify(valueOperations, never()).setIfAbsent(startsWith("resume:quota:refunded:"), anyString(), any());
            verify(userMapper, never()).incrementExtraResumeQuota(anyLong());
        }

        @Test
        @DisplayName("失败退还赠送额度（RS-02）：按任务行原子退还一次")
        void failureRefundsExtraQuota() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(1);
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenThrow(new RuntimeException("DeepSeek API 超时"));

            ResumeOptimizeAsyncResponse response = interviewService.optimizeResumeAsync(1L,
                    makeRequest("简历", "JD"));

            verify(valueOperations).set(eq("resume:quota:hold:" + response.getTaskId()), eq("EXTRA"), any());
            verify(resumeOptimizationMapper, times(1)).refundExtraQuotaOnce(response.getTaskId(), 1L);
            verify(userMapper, never()).incrementExtraResumeQuota(1L);
            verify(valueOperations, never()).decrement(anyString());
        }

        @Test
        @DisplayName("同一 taskId 重复失败只退还一次（幂等）")
        void repeatedFailureRefundsOnce() {
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenThrow(new RuntimeException("DeepSeek API 超时"));

            ResumeOptimizeAsyncResponse response = interviewService.optimizeResumeAsync(1L,
                    makeRequest("简历", "JD"));

            // 重复失败回调：终态条件写返回 0，不会再次退款
            interviewService.processResumeOptimizeAsync(response.getTaskId(), 1L, "简历", "JD", List.of());

            verify(resumeOptimizationMapper, times(1)).refundDailyQuotaOnce(
                    eq(response.getTaskId()), eq(1L), any(), startsWith("DAILY|"));
            verify(valueOperations, never()).decrement(anyString());
        }

        @Test
        @DisplayName("BE-03：任务行持久化占用来源与退款状态，Redis 丢键后仍按数据库事实退还每日额度")
        void persistedDailyHoldRefundsWhenRedisHoldKeyLost() {
            // Redis hold 键丢失：数据库任务行仍保存 DAILY|日期
            ResumeOptimization persisted = new ResumeOptimization();
            persisted.setTaskId("ro_1_PERSIST");
            persisted.setUserId(1L);
            persisted.setStatus("FAILED");
            persisted.setQuotaHold("DAILY|2026-12-12");
            persisted.setQuotaRefunded(0);
            when(resumeOptimizationMapper.selectByTaskIdAndUserId(eq("ro_1_PERSIST"), eq(1L)))
                    .thenReturn(persisted);
            when(resumeOptimizationMapper.refundDailyQuotaOnce(
                    eq("ro_1_PERSIST"), eq(1L), eq(java.time.LocalDate.of(2026, 12, 12)), eq("DAILY|2026-12-12")))
                    .thenReturn(1);

            interviewService.processResumeOptimizeAsync("ro_1_PERSIST", 1L, "简历", "JD", List.of());

            verify(resumeOptimizationMapper).refundDailyQuotaOnce(
                    eq("ro_1_PERSIST"), eq(1L), eq(java.time.LocalDate.of(2026, 12, 12)), eq("DAILY|2026-12-12"));
            verify(valueOperations, never()).get("resume:quota:hold:ro_1_PERSIST");
            verify(valueOperations, never()).decrement(anyString());
        }

        @Test
        @DisplayName("BE-03：赠送额度按任务行原子退还一次，重复失败回调不再二次退款")
        void persistedExtraHoldRefundsAtomicallyOnce() {
            ResumeOptimization persisted = new ResumeOptimization();
            persisted.setTaskId("ro_1_EXTRA");
            persisted.setUserId(1L);
            persisted.setStatus("FAILED");
            persisted.setQuotaHold("EXTRA");
            persisted.setQuotaRefunded(0);
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_EXTRA", 1L)).thenReturn(persisted);
            when(resumeOptimizationMapper.refundExtraQuotaOnce("ro_1_EXTRA", 1L)).thenReturn(1);

            ResumeOptimizeResultResponse result = interviewService.getOptimizeResult(1L, "ro_1_EXTRA");

            assertEquals("FAILED", result.getStatus());
            verify(resumeOptimizationMapper, times(1)).refundExtraQuotaOnce("ro_1_EXTRA", 1L);
            verify(valueOperations, never()).decrement(anyString());

            // 已退事实：再次读取失败任务不再调用退款
            persisted.setQuotaRefunded(1);
            interviewService.getOptimizeResult(1L, "ro_1_EXTRA");
            verify(resumeOptimizationMapper, times(1)).refundExtraQuotaOnce("ro_1_EXTRA", 1L);
        }

        @Test
        @DisplayName("BE-03：创建任务时把占用来源写入任务行")
        void taskRowStoresQuotaHold() {
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());

            interviewService.optimizeResumeAsync(1L, makeRequest("简历内容", "JD"));

            ArgumentCaptor<ResumeOptimization> captor = ArgumentCaptor.forClass(ResumeOptimization.class);
            verify(resumeOptimizationMapper, times(1)).insert(captor.capture());
            assertEquals("DAILY|" + java.time.LocalDate.now(), captor.getValue().getQuotaHold());
            assertEquals(0, captor.getValue().getQuotaRefunded());
        }

        @Test
        @DisplayName("BE-03：同步路径先收集洞察再扣额度，洞察阶段不产生已扣未退")
        void syncCollectInsightsBeforeConsumeQuota() {
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());

            interviewService.optimizeResume(1L, makeRequest("简历", "JD"));

            org.mockito.InOrder inOrder = org.mockito.Mockito.inOrder(
                    interviewSessionMapper, userMapper, resumeOptimizationMapper);
            inOrder.verify(interviewSessionMapper).listLatestScoredSessions(eq(1L), eq(5));
            inOrder.verify(userMapper).decrementExtraResumeQuota(1L);
            inOrder.verify(resumeOptimizationMapper).tryIncrementDailyQuota(eq(1L), any(), eq(5));
        }

        @Test
        @DisplayName("空简历在校验阶段被拒，不消耗任何额度（RS-02）")
        void emptyResumeDoesNotConsumeQuota() {
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResumeAsync(1L, makeRequest("   ", "JD")));

            assertEquals("简历内容不能为空", ex.getMessage());
            verify(userMapper, never()).decrementExtraResumeQuota(anyLong());
            verify(redisUtil, never()).incrementWithExpiry(anyString(), any());
        }

        @Test
        @DisplayName("占用记录写入失败时不建单并退回赠送额度")
        void holdWriteFailureRefundsBeforeDispatch() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(1);
            when(userMapper.incrementExtraResumeQuota(1L)).thenReturn(1);
            doThrow(new IllegalStateException("redis unavailable"))
                    .when(valueOperations).set(startsWith("resume:quota:hold:"), eq("EXTRA"), any());

            assertThrows(IllegalStateException.class,
                    () -> interviewService.optimizeResumeAsync(1L, makeRequest("简历内容", "JD")));

            verify(userMapper).incrementExtraResumeQuota(1L);
            verify(resumeOptimizationMapper, never()).insert(any(ResumeOptimization.class));
        }

        @Test
        @DisplayName("每日占用记录写入失败时不计次、不建单")
        void dailyHoldFailureNeverCharges() {
            doThrow(new IllegalStateException("offline"))
                    .when(valueOperations).set(startsWith("resume:quota:hold:"), startsWith("DAILY|"), any());

            assertThrows(IllegalStateException.class,
                    () -> interviewService.optimizeResumeAsync(1L, makeRequest("样例", null)));

            verify(redisUtil, never()).incrementWithExpiry(anyString(), any());
            verify(resumeOptimizationMapper, never()).insert(any(ResumeOptimization.class));
        }

        @Test
        @DisplayName("建单失败时按原来源退回额度，且不派发 AI")
        void insertFailureUsesOriginalSource() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(1);
            when(userMapper.incrementExtraResumeQuota(1L)).thenReturn(1);
            when(resumeOptimizationMapper.insert(any(ResumeOptimization.class)))
                    .thenThrow(new IllegalStateException());

            assertThrows(IllegalStateException.class,
                    () -> interviewService.optimizeResumeAsync(1L, makeRequest("样例", null)));

            verify(userMapper).incrementExtraResumeQuota(1L);
            verify(deepSeekService, never()).optimizeResume(anyString(), anyString(), any());
        }

        @Test
        @DisplayName("失败退还写入失败时下次读取继续重试，成功后清理占用记录")
        void failedRefundRetriesOnRead() {
            ResumeOptimization record = new ResumeOptimization();
            record.setStatus("FAILED");
            record.setTaskId("failed");
            when(resumeOptimizationMapper.selectLatestByUserId(1L)).thenReturn(record);
            // 历史任务缺少持久化占用来源，确认任务行存在后走旧 Redis 兼容路径
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("failed", 1L)).thenReturn(record);
            when(valueOperations.get("resume:quota:hold:failed")).thenReturn("EXTRA", "EXTRA", null);
            when(valueOperations.setIfAbsent(eq("resume:quota:refunded:failed"), eq("1"), any()))
                    .thenReturn(true);
            when(userMapper.incrementExtraResumeQuota(1L)).thenReturn(0, 1);

            interviewService.getLatestOptimization(1L);
            // 退还未成功：清掉幂等键，允许下次读取再试
            verify(stringRedisTemplate).delete("resume:quota:refunded:failed");

            interviewService.getLatestOptimization(1L);
            interviewService.getLatestOptimization(1L);

            verify(userMapper, times(2)).incrementExtraResumeQuota(1L);
            verify(stringRedisTemplate).delete("resume:quota:hold:failed");
        }

        @Test
        @DisplayName("B02：跨零点失败退回到扣减当天，不污染次日计数")
        void refundUsesOriginalHoldDate() {
            ResumeOptimization persisted = new ResumeOptimization();
            persisted.setTaskId("ro_1_CROSS");
            persisted.setUserId(1L);
            persisted.setStatus("FAILED");
            persisted.setQuotaHold("DAILY|2026-12-12");
            persisted.setQuotaRefunded(0);
            when(valueOperations.get("resume:optimize:result:1:ro_1_CROSS")).thenReturn(null);
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_CROSS", 1L)).thenReturn(persisted);
            when(resumeOptimizationMapper.refundDailyQuotaOnce(
                    eq("ro_1_CROSS"), eq(1L), eq(java.time.LocalDate.of(2026, 12, 12)), eq("DAILY|2026-12-12")))
                    .thenReturn(1);

            interviewService.getOptimizeResult(1L, "ro_1_CROSS");

            verify(resumeOptimizationMapper).refundDailyQuotaOnce(
                    eq("ro_1_CROSS"), eq(1L), eq(java.time.LocalDate.of(2026, 12, 12)), eq("DAILY|2026-12-12"));
            verify(valueOperations, never()).decrement(anyString());
        }

        @Test
        @DisplayName("Redis 不可用时超时任务仍落库失败，不再无限 PROCESSING")
        void timeoutFinishesWhenRedisUnavailable() {
            when(stringRedisTemplate.opsForValue()).thenThrow(new RuntimeException("redis down"));
            ResumeOptimization record = new ResumeOptimization();
            record.setTaskId("ro_1_DOWN");
            record.setUserId(1L);
            record.setStatus("PROCESSING");
            record.setUpdatedAt(java.time.LocalDateTime.now().minusMinutes(45));
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_DOWN", 1L)).thenReturn(record);

            ResumeOptimizeResultResponse result = interviewService.getOptimizeResult(1L, "ro_1_DOWN");

            assertEquals("FAILED", result.getStatus());
            verify(resumeOptimizationMapper).updateResultByTaskId(eq("ro_1_DOWN"), eq("FAILED"),
                    anyString(), anyString());
            verify(valueOperations, never()).decrement(anyString());
        }

        @Test
        @DisplayName("并发轮询只有一个请求写入超时终态，不重复退款")
        void timeoutOnlyRefundsOnceWhenAlreadyFinalized() {
            when(valueOperations.get("resume:optimize:result:1:ro_1_DONE")).thenReturn(null);
            ResumeOptimization processing = new ResumeOptimization();
            processing.setTaskId("ro_1_DONE");
            processing.setUserId(1L);
            processing.setStatus("PROCESSING");
            processing.setUpdatedAt(java.time.LocalDateTime.now().minusMinutes(40));
            ResumeOptimization failed = new ResumeOptimization();
            failed.setTaskId("ro_1_DONE");
            failed.setUserId(1L);
            failed.setStatus("FAILED");
            failed.setResultJson("{\"status\":\"FAILED\",\"errorMessage\":\"分析超时，本次未消耗次数，请重新分析\"}");
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_DONE", 1L))
                    .thenReturn(processing, failed);
            when(resumeOptimizationMapper.updateResultByTaskId(anyString(), anyString(), anyString(), nullable(String.class)))
                    .thenReturn(0);

            ResumeOptimizeResultResponse result = interviewService.getOptimizeResult(1L, "ro_1_DONE");

            assertEquals("FAILED", result.getStatus());
            verify(valueOperations, never()).decrement(anyString());
        }
    }

    @Nested
    @DisplayName("结果查询 (getOptimizeResult / getLatestOptimization)")
    class ResultQuery {

        @Test
        @DisplayName("从 Redis 读取 PROCESSING 状态")
        void processingFromRedis() throws Exception {
            ResumeOptimizeResultResponse cached = new ResumeOptimizeResultResponse();
            cached.setStatus("PROCESSING");
            when(valueOperations.get("resume:optimize:result:1:ro_1_123"))
                    .thenReturn(objectMapper.writeValueAsString(cached));

            ResumeOptimization record = new ResumeOptimization();
            record.setTaskId("ro_1_123");
            record.setUserId(1L);
            record.setStatus("PROCESSING");
            record.setCreatedAt(java.time.LocalDateTime.now());
            record.setUpdatedAt(java.time.LocalDateTime.now());
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_123", 1L)).thenReturn(record);

            ResumeOptimizeResultResponse result = interviewService.getOptimizeResult(1L, "ro_1_123");

            assertEquals("PROCESSING", result.getStatus());
        }

        @Test
        @DisplayName("任务 A、B 交替提交后轮询 A，可按 taskId 精确取得终态而非 NOT_FOUND")
        void pollOlderTaskStillResolves() throws Exception {
            when(valueOperations.get("resume:optimize:result:1:ro_1_A")).thenReturn(null);

            ResumeOptimizeResultResponse stored = new ResumeOptimizeResultResponse();
            stored.setStatus("DONE");
            stored.setResult(makeAiResponse());
            ResumeOptimization record = new ResumeOptimization();
            record.setTaskId("ro_1_A");
            record.setUserId(1L);
            record.setStatus("DONE");
            record.setResultJson(objectMapper.writeValueAsString(stored));
            // 精确查询命中较早的任务（最新任务是 B）
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_A", 1L)).thenReturn(record);

            ResumeOptimizeResultResponse result = interviewService.getOptimizeResult(1L, "ro_1_A");

            assertEquals("DONE", result.getStatus());
            assertNotNull(result.getResult());
        }

        @Test
        @DisplayName("PROCESSING 超过 30 分钟判定超时失败并退还额度")
        void processingTimeoutRefundsQuota() {
            when(valueOperations.get("resume:optimize:result:1:ro_1_SLOW")).thenReturn(null);
            when(valueOperations.get("resume:quota:hold:ro_1_SLOW")).thenReturn("DAILY");
            when(valueOperations.setIfAbsent(eq("resume:quota:refunded:ro_1_SLOW"), eq("1"), any()))
                    .thenReturn(true);

            ResumeOptimization record = new ResumeOptimization();
            record.setTaskId("ro_1_SLOW");
            record.setUserId(1L);
            record.setStatus("PROCESSING");
            record.setUpdatedAt(java.time.LocalDateTime.now().minusMinutes(31));
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_SLOW", 1L)).thenReturn(record);

            ResumeOptimizeResultResponse result = interviewService.getOptimizeResult(1L, "ro_1_SLOW");

            assertEquals("FAILED", result.getStatus());
            assertTrue(result.getErrorMessage().contains("未消耗次数"));
            verify(resumeOptimizationMapper).updateResultByTaskId(eq("ro_1_SLOW"), eq("FAILED"), anyString(), anyString());
            // 每日额度回补一次
            verify(valueOperations, times(1)).decrement(anyString());
        }

        @Test
        @DisplayName("超时任务已被终态写入时不重复退款，返回已有终态")
        void processingTimeoutSkipsRefundWhenAlreadyFinalized() throws Exception {
            when(valueOperations.get("resume:optimize:result:1:ro_1_FINALIZED")).thenReturn(null);
            // 让「万一走到退款路径」一定留下痕迹：退还标记可抢占、占用记录可读
            lenient().when(valueOperations.setIfAbsent(startsWith("resume:quota:refunded:"), anyString(), any()))
                    .thenReturn(true);
            lenient().when(valueOperations.get(startsWith("resume:quota:hold:")))
                    .thenReturn("DAILY|" + java.time.LocalDate.now());
            // 条件更新影响 0 行：任务已被其它流程写成终态，本次超时判定不得覆盖，也不得二次退款
            when(resumeOptimizationMapper.updateResultByTaskId(
                    eq("ro_1_FINALIZED"), eq("FAILED"), anyString(), anyString()))
                    .thenReturn(0);

            ResumeOptimization processing = new ResumeOptimization();
            processing.setTaskId("ro_1_FINALIZED");
            processing.setUserId(1L);
            processing.setStatus("PROCESSING");
            processing.setUpdatedAt(java.time.LocalDateTime.now().minusMinutes(31));

            ResumeOptimizeResultResponse finalizedResult = new ResumeOptimizeResultResponse();
            finalizedResult.setStatus("DONE");
            finalizedResult.setResult(makeAiResponse());
            ResumeOptimization finalized = new ResumeOptimization();
            finalized.setTaskId("ro_1_FINALIZED");
            finalized.setUserId(1L);
            finalized.setStatus("DONE");
            finalized.setResultJson(objectMapper.writeValueAsString(finalizedResult));

            // 第一次读取用于超时判定，第二次用于回读已被写入的终态
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_FINALIZED", 1L))
                    .thenReturn(processing, finalized);

            ResumeOptimizeResultResponse result = interviewService.getOptimizeResult(1L, "ro_1_FINALIZED");

            assertEquals("DONE", result.getStatus());
            assertNotNull(result.getResult());
            verify(valueOperations, never()).decrement(anyString());
            verify(valueOperations, never()).setIfAbsent(startsWith("resume:quota:refunded:"), anyString(), any());
        }

        @Test
        @DisplayName("从 Redis 读取 DONE 状态")
        void doneFromRedis() throws Exception {
            ResumeOptimizeResponse aiResult = makeAiResponse();
            ResumeOptimizeResultResponse cached = new ResumeOptimizeResultResponse();
            cached.setStatus("DONE");
            cached.setResult(aiResult);
            when(valueOperations.get("resume:optimize:result:1:ro_1_123"))
                    .thenReturn(objectMapper.writeValueAsString(cached));

            ResumeOptimizeResultResponse result = interviewService.getOptimizeResult(1L, "ro_1_123");

            assertEquals("DONE", result.getStatus());
            assertNotNull(result.getResult());
            assertEquals(85, result.getResult().getOverallScore());
        }

        @Test
        @DisplayName("Redis 未命中时从 DB 回退")
        void dbFallback() throws Exception {
            when(valueOperations.get("resume:optimize:result:1:ro_1_123")).thenReturn(null);

            ResumeOptimizeResponse aiResult = makeAiResponse();
            ResumeOptimizeResultResponse stored = new ResumeOptimizeResultResponse();
            stored.setStatus("DONE");
            stored.setResult(aiResult);
            String storedJson = objectMapper.writeValueAsString(stored);

            ResumeOptimization record = new ResumeOptimization();
            record.setTaskId("ro_1_123");
            record.setUserId(1L);
            record.setStatus("DONE");
            record.setResultJson(storedJson);
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_123", 1L)).thenReturn(record);

            ResumeOptimizeResultResponse result = interviewService.getOptimizeResult(1L, "ro_1_123");

            assertEquals("DONE", result.getStatus());
            assertEquals(85, result.getResult().getOverallScore());
        }

        @Test
        @DisplayName("Redis 和 DB 都未命中时返回 NOT_FOUND")
        void notFound() {
            when(valueOperations.get("resume:optimize:result:1:ro_1_999")).thenReturn(null);
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_999", 1L)).thenReturn(null);

            ResumeOptimizeResultResponse result = interviewService.getOptimizeResult(1L, "ro_1_999");

            assertEquals("NOT_FOUND", result.getStatus());
        }

        @Test
        @DisplayName("getLatestOptimization 返回最新记录含简历原文和 JD")
        void latestOptimization_success() throws Exception {
            ResumeOptimizeResponse aiResult = makeAiResponse();
            ResumeOptimizeResultResponse stored = new ResumeOptimizeResultResponse();
            stored.setStatus("DONE");
            stored.setResult(aiResult);
            String storedJson = objectMapper.writeValueAsString(stored);

            ResumeOptimization record = new ResumeOptimization();
            record.setTaskId("ro_1_456");
            record.setUserId(1L);
            record.setStatus("DONE");
            record.setResumeText("我的简历原文");
            record.setJobDescription("Java 后端 JD");
            record.setResultJson(storedJson);
            when(resumeOptimizationMapper.selectLatestByUserId(1L)).thenReturn(record);

            ResumeOptimizeResultResponse result = interviewService.getLatestOptimization(1L);

            assertNotNull(result);
            assertEquals("DONE", result.getStatus());
            assertEquals("我的简历原文", result.getResumeText());
            assertEquals("Java 后端 JD", result.getJobDescription());
            assertEquals(85, result.getResult().getOverallScore());
        }

        @Test
        @DisplayName("getLatestOptimization 无历史记录返回 null")
        void latestOptimization_none() {
            when(resumeOptimizationMapper.selectLatestByUserId(1L)).thenReturn(null);

            ResumeOptimizeResultResponse result = interviewService.getLatestOptimization(1L);

            assertNull(result);
        }

        @Test
        @DisplayName("getLatestOptimization 状态为 PROCESSING 时不尝试解析空 result")
        void latestOptimization_processingNoResult() {
            ResumeOptimization record = new ResumeOptimization();
            record.setTaskId("ro_1_789");
            record.setUserId(1L);
            record.setStatus("PROCESSING");
            record.setResumeText("简历...");
            record.setJobDescription("JD...");
            record.setResultJson(null);
            when(resumeOptimizationMapper.selectLatestByUserId(1L)).thenReturn(record);

            ResumeOptimizeResultResponse result = interviewService.getLatestOptimization(1L);

            assertEquals("PROCESSING", result.getStatus());
            assertEquals("简历...", result.getResumeText());
            assertNull(result.getResult());
        }
    }

    // ========================================================================
    // 2. 配额管理测试
    // ========================================================================
    @Nested
    @DisplayName("配额管理")
    class QuotaManagement {

        @Test
        @DisplayName("基础配额内允许请求（第5次）")
        void withinBaseQuota_allowed() {
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any())).thenReturn(4);
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());

            ResumeOptimizeResponse result = interviewService.optimizeResume(1L,
                    makeRequest("简历", "JD"));

            assertNotNull(result);
            // 第5次仍在账本上限内，占用后成功
            verify(userMapper, times(1)).decrementExtraResumeQuota(1L);
            verify(resumeOptimizationMapper).tryIncrementDailyQuota(eq(1L), any(), eq(5));
        }

        @Test
        @DisplayName("超过基础配额（第6次）但无额外配额时拒绝")
        void exceedsBaseQuota_noExtra_rejected() {
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any())).thenReturn(5);
            when(resumeOptimizationMapper.tryIncrementDailyQuota(eq(1L), any(), eq(5))).thenReturn(0);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(1L, makeRequest("简历", "JD")));

            assertTrue(ex.getMessage().contains("今日简历优化次数已用完"));
            assertTrue(ex.getMessage().contains("5"));
        }

        @Test
        @DisplayName("有额外配额时直接消耗额外配额，不占用每日次数")
        void extraQuota_allowedAndDecremented() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(1);
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());

            ResumeOptimizeResponse result = interviewService.optimizeResume(1L,
                    makeRequest("简历", "JD"));

            assertNotNull(result);
            // 优先消耗额外配额，不触发每日计数器
            verify(userMapper, times(1)).decrementExtraResumeQuota(1L);
            verify(redisUtil, never()).incrementWithExpiry(anyString(), any());
        }

        @Test
        @DisplayName("额外配额用完时回退到每日配额检查并拒绝")
        void extraQuota_exhausted_rejected() {
            // 额外配额已耗尽，decrement 返回 0；账本已用满 5 次
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(0);
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any())).thenReturn(5);
            when(resumeOptimizationMapper.tryIncrementDailyQuota(eq(1L), any(), eq(5))).thenReturn(0);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(1L, makeRequest("简历", "JD")));

            assertTrue(ex.getMessage().contains("5"));
        }

        @Test
        @DisplayName("getResumeQuota 正确返回剩余次数")
        void getResumeQuota_correctCounts() {
            User user = makeUser(1L, 3);
            when(userMapper.selectById(1L)).thenReturn(user);
            when(valueOperations.get("resume:daily:1:" + java.time.LocalDate.now())).thenReturn("4");

            QuotaInfoResponse response = interviewService.getResumeQuota(1L);

            // max = base(5), remaining = max(0, 5-4) + extra(3) = 4
            assertEquals(5, response.getMaxResumeOptimizations());
            assertEquals(4, response.getRemainingResumeOptimizations());
        }
    }

    // ========================================================================
    // 3. 并发测试
    // ========================================================================
    @Nested
    @DisplayName("并发场景")
    class Concurrency {

        /**
         * 模拟 Redis 原子 INCR：使用 AtomicLong 确保线程安全递增。
         */
        private void mockAtomicIncrement(AtomicLong counter) {
            when(redisUtil.incrementWithExpiry(anyString(), any())).thenAnswer(inv -> {
                // Redis Lua INCR 是原子的，用 AtomicLong 模拟
                return counter.incrementAndGet();
            });
        }

        @Test
        @DisplayName("并发请求竞争最后一个账本槽位，只有一次成功且账本不虚增")
        void concurrentExceedQuota_counterNotInflated() throws Exception {
            // 数据库账本已使用 4 次，基础配额 5，无额外配额
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());

            AtomicInteger dbUsed = new AtomicInteger(4);
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any()))
                    .thenAnswer(inv -> dbUsed.get());
            when(resumeOptimizationMapper.tryIncrementDailyQuota(eq(1L), any(), eq(5)))
                    .thenAnswer(inv -> {
                        synchronized (dbUsed) {
                            if (dbUsed.get() >= 5) {
                                return 0;
                            }
                            dbUsed.incrementAndGet();
                            return 1;
                        }
                    });

            int threadCount = 6;
            ExecutorService executor = Executors.newFixedThreadPool(threadCount);
            CountDownLatch latch = new CountDownLatch(threadCount);
            AtomicInteger successCount = new AtomicInteger(0);
            AtomicInteger rejectCount = new AtomicInteger(0);

            for (int i = 0; i < threadCount; i++) {
                executor.submit(() -> {
                    try {
                        interviewService.optimizeResume(1L, makeRequest("简历", "JD"));
                        successCount.incrementAndGet();
                    } catch (BusinessException e) {
                        rejectCount.incrementAndGet();
                    } finally {
                        latch.countDown();
                    }
                });
            }

            latch.await(10, TimeUnit.SECONDS);
            executor.shutdown();

            assertEquals(1, successCount.get(),
                    "只剩 1 个配额槽位时，应恰好 1 个请求成功");
            assertEquals(5, rejectCount.get(),
                    "其余 5 个请求应被拒绝");
            assertEquals(5, dbUsed.get(), "账本最终只应增加到 5");
            verify(valueOperations, never()).decrement(anyString());
        }

        @Test
        @DisplayName("并发：额外配额不会被扣到负数")
        void concurrentExtraQuota_notNegative() throws Exception {
            // 用户 extra=1, 基础=5; 先消耗额外配额再用每日
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());

            // 数据库账本已使用 4 次（只剩 1 个基础槽位），另有 1 次额外配额
            AtomicInteger dbUsed = new AtomicInteger(4);
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any()))
                    .thenAnswer(inv -> dbUsed.get());
            when(resumeOptimizationMapper.tryIncrementDailyQuota(eq(1L), any(), eq(5)))
                    .thenAnswer(inv -> {
                        synchronized (dbUsed) {
                            if (dbUsed.get() >= 5) {
                                return 0;
                            }
                            dbUsed.incrementAndGet();
                            return 1;
                        }
                    });

            // decrementExtraResumeQuota 的 SQL 有 WHERE extra_resume_quota > 0 保护
            // 多个线程同时读到 extra=1 竞争扣减时只有一次返回成功
            AtomicInteger decrementCallCount = new AtomicInteger(0);
            doAnswer(inv -> {
                decrementCallCount.incrementAndGet();
                return decrementCallCount.get() <= 1 ? 1 : 0;
            }).when(userMapper).decrementExtraResumeQuota(1L);

            int threadCount = 8;
            ExecutorService executor = Executors.newFixedThreadPool(threadCount);
            CountDownLatch latch = new CountDownLatch(threadCount);
            AtomicInteger successCount = new AtomicInteger(0);
            AtomicInteger rejectCount = new AtomicInteger(0);

            for (int i = 0; i < threadCount; i++) {
                executor.submit(() -> {
                    try {
                        interviewService.optimizeResume(1L, makeRequest("简历", "JD"));
                        successCount.incrementAndGet();
                    } catch (BusinessException e) {
                        rejectCount.incrementAndGet();
                    } finally {
                        latch.countDown();
                    }
                });
            }

            latch.await(10, TimeUnit.SECONDS);
            executor.shutdown();

            // 最多 2 个成功：1 个基础槽位 + 1 个额外配额，账本不超过 5
            assertEquals(2, successCount.get(),
                    "最多 2 个成功（基础槽位 1 + 额外 1），实际成功: " + successCount.get());
            assertEquals(5, dbUsed.get(), "每日账本不应超过 5");
        }

        @Test
        @DisplayName("并发：多用户配额互相独立")
        void concurrentMultiUser_independentQuotas() throws Exception {
            when(interviewSessionMapper.listLatestScoredSessions(anyLong(), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());

            // 为每个用户独立的账本计数
            AtomicInteger dbUsed1 = new AtomicInteger(4); // user1 剩 1 个基础配额
            AtomicInteger dbUsed2 = new AtomicInteger(0); // user2 配额充足
            when(resumeOptimizationMapper.selectDailyUsed(anyLong(), any()))
                    .thenAnswer(inv -> inv.<Long>getArgument(0) == 1L ? dbUsed1.get() : dbUsed2.get());
            when(resumeOptimizationMapper.tryIncrementDailyQuota(anyLong(), any(), eq(5)))
                    .thenAnswer(inv -> {
                        AtomicInteger used = inv.<Long>getArgument(0) == 1L ? dbUsed1 : dbUsed2;
                        synchronized (used) {
                            if (used.get() >= 5) {
                                return 0;
                            }
                            used.incrementAndGet();
                            return 1;
                        }
                    });

            int threadCount = 6; // 每人 3 个并发
            ExecutorService executor = Executors.newFixedThreadPool(threadCount);
            CountDownLatch latch = new CountDownLatch(threadCount);
            AtomicInteger user1Success = new AtomicInteger(0);
            AtomicInteger user1Reject = new AtomicInteger(0);
            AtomicInteger user2Success = new AtomicInteger(0);

            for (int i = 0; i < 3; i++) {
                executor.submit(() -> {
                    try {
                        interviewService.optimizeResume(1L, makeRequest("r1", "jd"));
                        user1Success.incrementAndGet();
                    } catch (BusinessException e) {
                        user1Reject.incrementAndGet();
                    } finally {
                        latch.countDown();
                    }
                });
            }
            for (int i = 0; i < 3; i++) {
                executor.submit(() -> {
                    try {
                        interviewService.optimizeResume(2L, makeRequest("r2", "jd"));
                        user2Success.incrementAndGet();
                    } catch (BusinessException e) {
                        latch.countDown();
                    } finally {
                        latch.countDown();
                    }
                });
            }

            latch.await(10, TimeUnit.SECONDS);
            executor.shutdown();

            assertEquals(1, user1Success.get(),
                    "用户1 只剩 1 个配额，应恰好 1 个成功");
            assertEquals(3, user2Success.get(),
                    "用户2 配额充足，3 个并发应全部成功");

            System.out.println("=== 多用户并发: user1 成功=" + user1Success.get()
                    + " 拒绝=" + user1Reject.get()
                    + ", user2 成功=" + user2Success.get() + " ===");
        }

        @Test
        @DisplayName("并发：异步任务 ID 不重复")
        void concurrentAsync_uniqueTaskIds() throws Exception {
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());

            int threadCount = 10;
            ExecutorService executor = Executors.newFixedThreadPool(threadCount);
            CountDownLatch latch = new CountDownLatch(threadCount);
            List<String> taskIds = Collections.synchronizedList(new ArrayList<>());

            for (int i = 0; i < threadCount; i++) {
                executor.submit(() -> {
                    try {
                        ResumeOptimizeAsyncResponse resp = interviewService.optimizeResumeAsync(
                                1L, makeRequest("简历", "JD"));
                        taskIds.add(resp.getTaskId());
                    } catch (Exception e) {
                        // ignore
                    } finally {
                        latch.countDown();
                    }
                });
            }

            latch.await(10, TimeUnit.SECONDS);
            executor.shutdown();

            long uniqueCount = taskIds.stream().distinct().count();
            assertEquals(taskIds.size(), uniqueCount,
                    "UUID 保证每个并发请求产生唯一的 taskId");
        }
    }

    // ========================================================================
    // 4. 授权/安全测试
    // ========================================================================
    @Nested
    @DisplayName("授权与安全")
    class Authorization {

        @Test
        @DisplayName("跨用户 Redis 读取已被阻止：用户 B 无法读取用户 A 的结果")
        void crossUserRedisAccess_blocked() throws Exception {
            // 用户 A (userId=1) 的任务存储 key 为 resume:optimize:result:1:ro_1_999
            // 用户 B (userId=2) 查询时 key 为 resume:optimize:result:2:ro_1_999 → 不命中
            // Redis 的 key 已包含 userId，所以必然会 miss

            // Redis miss for user B's key
            when(valueOperations.get("resume:optimize:result:2:ro_1_999")).thenReturn(null);

            // DB fallback: 按 taskId + userId 精确查询，用户 B 查不到用户 A 的任务
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_999", 2L)).thenReturn(null);

            ResumeOptimizeResultResponse result = interviewService.getOptimizeResult(2L, "ro_1_999");

            // Cross-user access is blocked: returns NOT_FOUND
            assertEquals("NOT_FOUND", result.getStatus());
        }

        @Test
        @DisplayName("DB 回退路径：用户 B 无法通过 DB 读取用户 A 的结果（安全）")
        void crossUserDbAccess_blocked() {
            // Redis 已过期
            when(valueOperations.get("resume:optimize:result:2:ro_1_999")).thenReturn(null);

            // 用户 B 尝试用 taskId=ro_1_999 查询 → 精确查询因 user_id 不匹配而无结果
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_999", 2L)).thenReturn(null);
            ResumeOptimizeResultResponse result = interviewService.getOptimizeResult(2L, "ro_1_999");

            assertEquals("NOT_FOUND", result.getStatus());
        }

        @Test
        @DisplayName("未登录用户 getOptimizeResult 返回 401")
        void unauthenticated_getResult() {
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.getOptimizeResult(null, "ro_1_123"));

            assertEquals(401, ex.getCode());
        }
    }

    // ========================================================================
    // 5. 边界情况
    // ========================================================================
    @Nested
    @DisplayName("边界情况")
    class EdgeCases {

        @Test
        @DisplayName("extraResumeQuota 为 null 时 decrement SQL 条件不成立返回 0")
        void nullExtraQuota_treatedAsZero() {
            // extra_resume_quota IS NULL → extra_resume_quota > 0 为 NULL → UPDATE 不命中 → 返回 0
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any())).thenReturn(5);
            when(resumeOptimizationMapper.tryIncrementDailyQuota(eq(1L), any(), eq(5))).thenReturn(0);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(1L, makeRequest("简历", "JD")));

            assertTrue(ex.getMessage().contains("5"));
        }

        @Test
        @DisplayName("overallScore 为 null 判定为无效结果并走同步失败退款路径")
        void nullOverallScore_rejectedAndRefunded() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(0);
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            ResumeOptimizeResponse aiResult = makeAiResponse();
            aiResult.setOverallScore(null); // AI 没返回分数
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(aiResult);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(1L, makeRequest("简历", "JD")));

            assertTrue(ex.getMessage().contains("简历结果不完整"));
            verify(resumeOptimizationMapper).refundDailyQuotaOperationOnce(
                    anyString(), eq(1L), any(), anyString());
            verify(resumeOptimizationMapper, never()).markQuotaOperationConsumed(anyString(), anyLong());
        }

        @Test
        @DisplayName("面试洞察收集失败不影响主流程")
        void interviewInsightsFailure_doesNotBlock() {
            // 查询面试记录时抛出异常
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenThrow(new RuntimeException("DB连接超时"));
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());

            // 不应抛出异常，应降级继续
            ResumeOptimizeResponse result = interviewService.optimizeResume(1L,
                    makeRequest("简历", "JD"));

            assertNotNull(result);
            assertEquals(85, result.getOverallScore());
        }

        @Test
        @DisplayName("resumeText 为 null 时抛异常")
        void nullResumeText_throws() {
            ResumeOptimizeRequest req = new ResumeOptimizeRequest();
            req.setResumeText(null);
            req.setJobDescription("JD");

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(1L, req));

            assertEquals("简历内容不能为空", ex.getMessage());
        }

        @Test
        @DisplayName("R02：数据库读取异常时不回退旧 Redis 退款路径，避免数据库已退后二次退还")
        void dbReadFailureDoesNotFallBackToLegacyRefund() {
            ResumeOptimization failed = new ResumeOptimization();
            failed.setTaskId("ro_1_DBFAIL");
            failed.setUserId(1L);
            failed.setStatus("FAILED");
            failed.setQuotaHold("EXTRA");
            failed.setQuotaRefunded(0);
            when(valueOperations.get("resume:optimize:result:1:ro_1_DBFAIL")).thenReturn(null);
            // 第一次查询任务成功；退款内再次读取任务行时数据库异常
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_DBFAIL", 1L))
                    .thenReturn(failed)
                    .thenThrow(new RuntimeException("db temporarily down"));
            // 旧 Redis 兼容键仍然存在，模拟数据库已原子退款但清理失败
            lenient().when(valueOperations.get("resume:quota:hold:ro_1_DBFAIL")).thenReturn("EXTRA");
            lenient().when(valueOperations.setIfAbsent(eq("resume:quota:refunded:ro_1_DBFAIL"), eq("1"), any()))
                    .thenReturn(true);

            ResumeOptimizeResultResponse result = interviewService.getOptimizeResult(1L, "ro_1_DBFAIL");

            assertEquals("FAILED", result.getStatus());
            verify(resumeOptimizationMapper, never()).refundExtraQuotaOnce(anyString(), anyLong());
            verify(userMapper, never()).incrementExtraResumeQuota(anyLong());
            verify(valueOperations, never()).setIfAbsent(startsWith("resume:quota:refunded:"), anyString(), any());
            verify(valueOperations, never()).decrement(anyString());
        }

        @Test
        @DisplayName("R03：Redis 丢键后 A 退款只按数据库占用事实回写，不误减 B 的计数")
        void dailyRefundReconcilesFromDatabaseFact() {
            ResumeOptimization failed = new ResumeOptimization();
            failed.setTaskId("ro_1_RECON");
            failed.setUserId(1L);
            failed.setStatus("FAILED");
            failed.setQuotaHold("DAILY|2026-12-12");
            failed.setQuotaRefunded(0);
            when(valueOperations.get("resume:optimize:result:1:ro_1_RECON")).thenReturn(null);
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_RECON", 1L)).thenReturn(failed);
            when(resumeOptimizationMapper.refundDailyQuotaOnce(
                    "ro_1_RECON", 1L, java.time.LocalDate.of(2026, 12, 12), "DAILY|2026-12-12")).thenReturn(1);
            // A 已退，B 仍占用，数据库事实 used_count = 1
            when(resumeOptimizationMapper.selectDailyUsed(1L, java.time.LocalDate.of(2026, 12, 12))).thenReturn(1);

            interviewService.getOptimizeResult(1L, "ro_1_RECON");

            verify(resumeOptimizationMapper).refundDailyQuotaOnce(
                    "ro_1_RECON", 1L, java.time.LocalDate.of(2026, 12, 12), "DAILY|2026-12-12");
            verify(valueOperations).set(eq("resume:daily:1:2026-12-12"), eq("1"), any(Duration.class));
            verify(valueOperations, never()).decrement(anyString());
        }

        @Test
        @DisplayName("R03：退款标记丢失且重复回调时任务粒度幂等，只退还一次")
        void dailyRefundIdempotentEvenWhenRedisMarkerLost() {
            ResumeOptimization failed = new ResumeOptimization();
            failed.setTaskId("ro_1_DUP");
            failed.setUserId(1L);
            failed.setStatus("FAILED");
            failed.setQuotaHold("DAILY|2026-12-12");
            failed.setQuotaRefunded(0);
            when(valueOperations.get("resume:optimize:result:1:ro_1_DUP")).thenReturn(null);
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_DUP", 1L)).thenReturn(failed);
            // 第一次数据库条件更新成功，第二次任务已标记退款返回 0
            when(resumeOptimizationMapper.refundDailyQuotaOnce(
                    "ro_1_DUP", 1L, java.time.LocalDate.of(2026, 12, 12), "DAILY|2026-12-12"))
                    .thenReturn(1, 0);
            when(resumeOptimizationMapper.selectDailyUsed(1L, java.time.LocalDate.of(2026, 12, 12))).thenReturn(1);

            interviewService.getOptimizeResult(1L, "ro_1_DUP");
            interviewService.getOptimizeResult(1L, "ro_1_DUP");

            verify(resumeOptimizationMapper, times(2)).refundDailyQuotaOnce(
                    "ro_1_DUP", 1L, java.time.LocalDate.of(2026, 12, 12), "DAILY|2026-12-12");
            verify(resumeOptimizationMapper, times(1)).selectDailyUsed(1L, java.time.LocalDate.of(2026, 12, 12));
            verify(valueOperations, times(1)).set(eq("resume:daily:1:2026-12-12"), eq("1"), any(Duration.class));
            verify(valueOperations, never()).decrement(anyString());
        }

        @Test
        @DisplayName("R03：数据库更新失败时不触碰 Redis，后续重试成功")
        void dailyRefundDbFailureLeavesRedisUntouchedThenRetries() {
            ResumeOptimization failed = new ResumeOptimization();
            failed.setTaskId("ro_1_RETRY");
            failed.setUserId(1L);
            failed.setStatus("FAILED");
            failed.setQuotaHold("DAILY|2026-12-12");
            failed.setQuotaRefunded(0);
            when(valueOperations.get("resume:optimize:result:1:ro_1_RETRY")).thenReturn(null);
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_RETRY", 1L)).thenReturn(failed);
            when(resumeOptimizationMapper.refundDailyQuotaOnce(
                    "ro_1_RETRY", 1L, java.time.LocalDate.of(2026, 12, 12), "DAILY|2026-12-12"))
                    .thenThrow(new RuntimeException("db timeout"))
                    .thenReturn(1);
            when(resumeOptimizationMapper.selectDailyUsed(1L, java.time.LocalDate.of(2026, 12, 12))).thenReturn(0);

            interviewService.getOptimizeResult(1L, "ro_1_RETRY");
            verify(valueOperations, never()).decrement(anyString());
            verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));

            interviewService.getOptimizeResult(1L, "ro_1_RETRY");
            verify(resumeOptimizationMapper, times(2)).refundDailyQuotaOnce(
                    "ro_1_RETRY", 1L, java.time.LocalDate.of(2026, 12, 12), "DAILY|2026-12-12");
            verify(valueOperations).set(eq("resume:daily:1:2026-12-12"), eq("0"), any(Duration.class));
            verify(valueOperations, never()).decrement(anyString());
        }

        @Test
        @DisplayName("Q01：旧 Redis 当日已用5时首个新请求必须拒绝且不调用模型")
        void q01_legacyRedisUsed5RejectsFirstNewRequest() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(0);
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any())).thenReturn(null);
            when(valueOperations.get(startsWith("resume:daily:1:"))).thenReturn("5");
            when(resumeOptimizationMapper.insertDailyQuotaIfAbsent(eq(1L), any(), eq(5))).thenReturn(1);
            when(resumeOptimizationMapper.tryIncrementDailyQuota(eq(1L), any(), eq(5))).thenReturn(0);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(1L, makeRequest("简历", "JD")));

            assertTrue(ex.getMessage().contains("5"));
            verify(deepSeekService, never()).optimizeResume(anyString(), anyString(), any());
            verify(resumeOptimizationMapper).insertDailyQuotaIfAbsent(eq(1L), any(), eq(5));
            verify(resumeOptimizationMapper, never()).insertQuotaOperation(anyString(), anyLong(), anyString());
            verify(redisUtil, never()).incrementWithExpiry(anyString(), any());
            verify(valueOperations, never()).decrement(anyString());
        }

        @Test
        @DisplayName("Q01：旧 Redis 当日已用3时新版本最多再成功2次")
        void q01_legacyRedisUsed3AllowsAtMostTwoMore() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(0);
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());
            AtomicInteger dbUsed = new AtomicInteger(0);
            java.util.concurrent.atomic.AtomicBoolean rowExists = new java.util.concurrent.atomic.AtomicBoolean(false);
            when(valueOperations.get(startsWith("resume:daily:1:"))).thenReturn("3");
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any()))
                    .thenAnswer(inv -> rowExists.get() ? dbUsed.get() : null);
            when(resumeOptimizationMapper.insertDailyQuotaIfAbsent(eq(1L), any(), anyInt())).thenAnswer(inv -> {
                synchronized (dbUsed) {
                    if (rowExists.get()) {
                        return 0;
                    }
                    dbUsed.set(inv.getArgument(2));
                    rowExists.set(true);
                    return 1;
                }
            });
            when(resumeOptimizationMapper.tryIncrementDailyQuota(eq(1L), any(), eq(5))).thenAnswer(inv -> {
                synchronized (dbUsed) {
                    if (dbUsed.get() >= 5) {
                        return 0;
                    }
                    dbUsed.incrementAndGet();
                    return 1;
                }
            });

            assertNotNull(interviewService.optimizeResume(1L, makeRequest("简历1", "JD")));
            assertNotNull(interviewService.optimizeResume(1L, makeRequest("简历2", "JD")));
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(1L, makeRequest("简历3", "JD")));

            assertTrue(ex.getMessage().contains("5"));
            verify(deepSeekService, times(2)).optimizeResume(anyString(), anyString(), any());
            assertEquals(5, dbUsed.get());
            verify(redisUtil, never()).incrementWithExpiry(anyString(), any());
        }

        @Test
        @DisplayName("Q01：新用户最多成功5次，第6次拒绝")
        void q01_newUserAllowsFiveTimesOnly() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(0);
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());
            AtomicInteger dbUsed = new AtomicInteger(0);
            java.util.concurrent.atomic.AtomicBoolean rowExists = new java.util.concurrent.atomic.AtomicBoolean(false);
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any()))
                    .thenAnswer(inv -> rowExists.get() ? dbUsed.get() : null);
            when(resumeOptimizationMapper.insertDailyQuotaIfAbsent(eq(1L), any(), anyInt())).thenAnswer(inv -> {
                synchronized (dbUsed) {
                    if (rowExists.get()) {
                        return 0;
                    }
                    dbUsed.set(inv.getArgument(2));
                    rowExists.set(true);
                    return 1;
                }
            });
            when(resumeOptimizationMapper.tryIncrementDailyQuota(eq(1L), any(), eq(5))).thenAnswer(inv -> {
                synchronized (dbUsed) {
                    if (dbUsed.get() >= 5) {
                        return 0;
                    }
                    dbUsed.incrementAndGet();
                    return 1;
                }
            });

            for (int i = 0; i < 5; i += 1) {
                assertNotNull(interviewService.optimizeResume(1L, makeRequest("简历" + i, "JD")));
            }
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(1L, makeRequest("简历6", "JD")));

            assertTrue(ex.getMessage().contains("5"));
            verify(deepSeekService, times(5)).optimizeResume(anyString(), anyString(), any());
            assertEquals(5, dbUsed.get());
        }

        @Test
        @DisplayName("Q01：账本无当日记录且 Redis 不可用时拒绝发放额度")
        void q01_redisUnavailableWithoutLedgerRejects() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(0);
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any())).thenReturn(null);
            when(valueOperations.get(startsWith("resume:daily:1:")))
                    .thenThrow(new RuntimeException("redis down"));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(1L, makeRequest("简历", "JD")));

            assertEquals(503, ex.getCode());
            verify(deepSeekService, never()).optimizeResume(anyString(), anyString(), any());
            verify(resumeOptimizationMapper, never()).insertDailyQuotaIfAbsent(anyLong(), any(), anyInt());
            verify(resumeOptimizationMapper, never()).tryIncrementDailyQuota(anyLong(), any(), anyInt());
            verify(resumeOptimizationMapper, never()).insertQuotaOperation(anyString(), anyLong(), anyString());
        }

        @Test
        @DisplayName("Q01：旧用量3并发下最多成功2次，不把并发增量当成旧用量")
        void q01_legacyUsed3ConcurrentAllowsOnlyRemainingSlots() throws Exception {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(0);
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());
            AtomicInteger dbUsed = new AtomicInteger(0);
            java.util.concurrent.atomic.AtomicBoolean rowExists = new java.util.concurrent.atomic.AtomicBoolean(false);
            when(valueOperations.get(startsWith("resume:daily:1:"))).thenReturn("3");
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any()))
                    .thenAnswer(inv -> rowExists.get() ? dbUsed.get() : null);
            when(resumeOptimizationMapper.insertDailyQuotaIfAbsent(eq(1L), any(), anyInt())).thenAnswer(inv -> {
                synchronized (dbUsed) {
                    if (rowExists.get()) {
                        return 0;
                    }
                    dbUsed.set(inv.getArgument(2));
                    rowExists.set(true);
                    return 1;
                }
            });
            when(resumeOptimizationMapper.tryIncrementDailyQuota(eq(1L), any(), eq(5))).thenAnswer(inv -> {
                synchronized (dbUsed) {
                    if (dbUsed.get() >= 5) {
                        return 0;
                    }
                    dbUsed.incrementAndGet();
                    return 1;
                }
            });

            int threadCount = 6;
            ExecutorService executor = Executors.newFixedThreadPool(threadCount);
            CountDownLatch latch = new CountDownLatch(threadCount);
            AtomicInteger success = new AtomicInteger(0);
            AtomicInteger rejected = new AtomicInteger(0);
            for (int i = 0; i < threadCount; i += 1) {
                final int index = i;
                executor.submit(() -> {
                    try {
                        interviewService.optimizeResume(1L, makeRequest("简历" + index, "JD"));
                        success.incrementAndGet();
                    } catch (BusinessException ex) {
                        rejected.incrementAndGet();
                    } finally {
                        latch.countDown();
                    }
                });
            }
            latch.await(10, TimeUnit.SECONDS);
            executor.shutdown();

            assertEquals(2, success.get(), "旧用量3时只剩2个基础额度");
            assertEquals(4, rejected.get());
            assertEquals(5, dbUsed.get(), "账本最终应恰好为5");
            verify(redisUtil, never()).incrementWithExpiry(anyString(), any());
        }

        @Test
        @DisplayName("Q01：已存在账本时数据库事实优先，忽略 Redis 残留高水位并允许最后一次")
        void q01_existingLedgerIgnoresStaleRedisHighWater() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(0);
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());
            AtomicInteger dbUsed = new AtomicInteger(4);
            // 残留的 Redis 高水位不得影响已存在账本
            lenient().when(valueOperations.get(startsWith("resume:daily:1:"))).thenReturn("5");
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any()))
                    .thenAnswer(inv -> dbUsed.get());
            when(resumeOptimizationMapper.tryIncrementDailyQuota(eq(1L), any(), eq(5))).thenAnswer(inv -> {
                if (dbUsed.get() >= 5) {
                    return 0;
                }
                return dbUsed.incrementAndGet() <= 5 ? 1 : 0;
            });

            ResumeOptimizeResponse result = interviewService.optimizeResume(1L, makeRequest("简历", "JD"));

            assertNotNull(result);
            assertEquals(5, dbUsed.get());
            verify(deepSeekService, times(1)).optimizeResume(anyString(), anyString(), any());
            verify(valueOperations, never()).get(startsWith("resume:daily:1:"));
            verify(resumeOptimizationMapper, never()).decrementDailyQuota(anyLong(), any());
        }

        @Test
        @DisplayName("Q01：Redis 缓存同步失败不影响数据库占用结果")
        void q01_cacheSyncFailureDoesNotAffectDatabaseReserve() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(0);
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());
            AtomicInteger dbUsed = new AtomicInteger(4);
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any()))
                    .thenAnswer(inv -> dbUsed.get());
            when(resumeOptimizationMapper.tryIncrementDailyQuota(eq(1L), any(), eq(5))).thenAnswer(inv -> {
                if (dbUsed.get() >= 5) {
                    return 0;
                }
                dbUsed.incrementAndGet();
                return 1;
            });
            doThrow(new RuntimeException("redis sync down"))
                    .when(valueOperations).set(startsWith("resume:daily:1:"), anyString(), any(Duration.class));

            ResumeOptimizeResponse result = interviewService.optimizeResume(1L, makeRequest("简历", "JD"));

            assertNotNull(result);
            assertEquals(5, dbUsed.get());
            verify(resumeOptimizationMapper, never()).decrementDailyQuota(anyLong(), any());
        }

        @Test
        @DisplayName("Q01：旧用量迁移写入失败返回503，不按 0 已用发放额度")
        void q01_migrationInsertFailureRejects503() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(0);
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any())).thenReturn(null);
            when(valueOperations.get(startsWith("resume:daily:1:"))).thenReturn("3");
            when(resumeOptimizationMapper.insertDailyQuotaIfAbsent(eq(1L), any(), eq(3)))
                    .thenThrow(new RuntimeException("db write failed"));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(1L, makeRequest("简历", "JD")));

            assertEquals(503, ex.getCode());
            verify(deepSeekService, never()).optimizeResume(anyString(), anyString(), any());
            verify(resumeOptimizationMapper, never()).tryIncrementDailyQuota(anyLong(), any(), anyInt());
            verify(redisUtil, never()).incrementWithExpiry(anyString(), any());
        }

        @Test
        @DisplayName("Q04：同步接口失败后持久化占用事实，DB 写失败时可在后续读取重试退款")
        void q04_syncFailureRetriesPersistedRefund() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(1);
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenThrow(new RuntimeException("DeepSeek 超时"));
            String[] capturedOpId = new String[1];
            when(resumeOptimizationMapper.insertQuotaOperation(anyString(), eq(1L), anyString()))
                    .thenAnswer(inv -> {
                        capturedOpId[0] = inv.getArgument(0);
                        return 1;
                    });
            when(resumeOptimizationMapper.refundExtraQuotaOperationOnce(anyString(), eq(1L)))
                    .thenThrow(new RuntimeException("db write failed"))
                    .thenReturn(1);
            User user = makeUser(1L, 0);
            when(userMapper.selectById(1L)).thenReturn(user);

            RuntimeException ex = assertThrows(RuntimeException.class,
                    () -> interviewService.optimizeResume(1L, makeRequest("简历", "JD")));
            assertEquals("DeepSeek 超时", ex.getMessage());
            verify(resumeOptimizationMapper).insertQuotaOperation(eq(capturedOpId[0]), eq(1L), eq("EXTRA"));
            verify(resumeOptimizationMapper).markQuotaOperationRefundPending(capturedOpId[0], 1L);
            verify(resumeOptimizationMapper, times(1)).refundExtraQuotaOperationOnce(capturedOpId[0], 1L);

            when(resumeOptimizationMapper.listRecoverableQuotaOperations(eq(1L), any()))
                    .thenReturn(List.of(Map.of("opId", capturedOpId[0], "quotaHold", "EXTRA")));

            interviewService.getResumeQuota(1L);

            verify(resumeOptimizationMapper, times(2)).refundExtraQuotaOperationOnce(capturedOpId[0], 1L);
        }

        @Test
        @DisplayName("Q04：同步接口每日额度失败按操作事实原子退款")
        void q04_syncDailyFailureRefundsOperationOnce() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(0);
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenThrow(new RuntimeException("DeepSeek 超时"));
            String[] capturedOpId = new String[1];
            when(resumeOptimizationMapper.insertQuotaOperation(anyString(), eq(1L), anyString()))
                    .thenAnswer(inv -> {
                        capturedOpId[0] = inv.getArgument(0);
                        return 1;
                    });

            assertThrows(RuntimeException.class,
                    () -> interviewService.optimizeResume(1L, makeRequest("简历", "JD")));

            String hold = "DAILY|" + java.time.LocalDate.now();
            verify(resumeOptimizationMapper).insertQuotaOperation(eq(capturedOpId[0]), eq(1L), eq(hold));
            verify(resumeOptimizationMapper).refundDailyQuotaOperationOnce(
                    eq(capturedOpId[0]), eq(1L), eq(java.time.LocalDate.now()), eq(hold));
        }

        @Test
        @DisplayName("Q01：异步入口旧 Redis 已用5时同样拒绝且不调用模型")
        void q01_asyncLegacyUsed5RejectsBeforeAi() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(0);
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any())).thenReturn(null);
            when(valueOperations.get(startsWith("resume:daily:1:"))).thenReturn("5");
            when(resumeOptimizationMapper.insertDailyQuotaIfAbsent(eq(1L), any(), eq(5))).thenReturn(1);
            when(resumeOptimizationMapper.tryIncrementDailyQuota(eq(1L), any(), eq(5))).thenReturn(0);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResumeAsync(1L, makeRequest("简历", "JD")));

            assertTrue(ex.getMessage().contains("5"));
            verify(deepSeekService, never()).optimizeResume(anyString(), anyString(), any());
            verify(resumeOptimizationMapper).insertDailyQuotaIfAbsent(eq(1L), any(), eq(5));
            verify(redisUtil, never()).incrementWithExpiry(anyString(), any());
        }

        @Test
        @DisplayName("Q04：AI 成功但成功终态写入异常时不得返回结果，并进入失败补偿")
        void q04_successCannotBeReturnedWhenConsumedUpdateThrows() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(1);
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());
            when(resumeOptimizationMapper.markQuotaOperationConsumed(anyString(), eq(1L)))
                    .thenThrow(new RuntimeException("db write failed"));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(1L, makeRequest("简历", "JD")));

            assertEquals(503, ex.getCode());
            verify(resumeOptimizationMapper, times(2)).markQuotaOperationConsumed(anyString(), eq(1L));
            verify(resumeOptimizationMapper).markQuotaOperationRefundPending(anyString(), eq(1L));
            verify(resumeOptimizationMapper).refundExtraQuotaOperationOnce(anyString(), eq(1L));
        }

        @Test
        @DisplayName("Q04：成功终态更新返回0行且已退款时不得返回成功")
        void q04_successCannotBeReturnedAfterRefundWon() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(1);
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());
            when(resumeOptimizationMapper.markQuotaOperationConsumed(anyString(), eq(1L))).thenReturn(0);
            when(resumeOptimizationMapper.selectQuotaOperationState(anyString(), eq(1L))).thenReturn(1);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(1L, makeRequest("简历", "JD")));

            assertEquals(503, ex.getCode());
            verify(resumeOptimizationMapper, times(1)).markQuotaOperationConsumed(anyString(), eq(1L));
        }

        @Test
        @DisplayName("Q04：成功终态更新抛异常但回读确认已落库为成功终态时允许返回结果")
        void q04_successConfirmedByReadAfterExceptionAllowsResult() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(1);
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());
            when(resumeOptimizationMapper.markQuotaOperationConsumed(anyString(), eq(1L)))
                    .thenThrow(new RuntimeException("commit ack lost"));
            when(resumeOptimizationMapper.selectQuotaOperationState(anyString(), eq(1L))).thenReturn(2);

            ResumeOptimizeResponse result = interviewService.optimizeResume(1L, makeRequest("简历", "JD"));

            assertNotNull(result);
            assertEquals(85, result.getOverallScore());
            verify(resumeOptimizationMapper, never()).markQuotaOperationRefundPending(anyString(), anyLong());
            verify(resumeOptimizationMapper, never()).refundExtraQuotaOperationOnce(anyString(), anyLong());
        }

        @Test
        @DisplayName("Q04：占用事实写入失败时抛出错误且不调用模型、不手工改写 Redis 计数")
        void q04_quotaOperationInsertFailureAbortsBeforeAi() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(0);
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any())).thenReturn(4);
            when(resumeOptimizationMapper.insertQuotaOperation(anyString(), eq(1L), anyString())).thenReturn(0);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(1L, makeRequest("简历", "JD")));

            assertTrue(ex.getMessage().contains("占用记录创建失败"));
            verify(deepSeekService, never()).optimizeResume(anyString(), anyString(), any());
            verify(valueOperations, never()).decrement(anyString());
            verify(redisUtil, never()).incrementWithExpiry(anyString(), any());
        }

        @Test
        @DisplayName("Q05：简历额度数据库读取异常返回503，不按满额展示")
        void q05_dbReadFailureReturns503() {
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any()))
                    .thenThrow(new RuntimeException("db down"));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.getResumeQuota(1L));

            assertEquals(503, ex.getCode());
            verify(userMapper, never()).selectById(anyLong());
        }

        @Test
        @DisplayName("Q05：无账本记录且 Redis 读取失败返回503；Redis 明确不存在才按0已用")
        void q05_redisReadFailureReturns503AndMissingKeyMeansZero() {
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any())).thenReturn(null);
            when(valueOperations.get(startsWith("resume:daily:1:")))
                    .thenThrow(new RuntimeException("redis down"));
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.getResumeQuota(1L));
            assertEquals(503, ex.getCode());

            when(valueOperations.get(startsWith("resume:daily:1:"))).thenReturn(null);
            User user = makeUser(1L, 0);
            when(userMapper.selectById(1L)).thenReturn(user);
            QuotaInfoResponse response = interviewService.getResumeQuota(1L);
            assertEquals(5, response.getRemainingResumeOptimizations());
        }

        @Test
        @DisplayName("R03：每日额度上限由数据库账本兜底，Redis 丢键不会超发")
        void dailyLimitEnforcedByDatabaseLedger() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(0);
            when(resumeOptimizationMapper.selectDailyUsed(eq(1L), any())).thenReturn(5);
            when(resumeOptimizationMapper.tryIncrementDailyQuota(eq(1L), any(), eq(5))).thenReturn(0);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> interviewService.optimizeResume(1L, makeRequest("简历", "JD")));

            assertTrue(ex.getMessage().contains("5"));
            verify(resumeOptimizationMapper).tryIncrementDailyQuota(eq(1L), any(), eq(5));
            verify(valueOperations, never()).decrement(anyString());
            verify(deepSeekService, never()).optimizeResume(anyString(), anyString(), any());
        }

        @Test
        @DisplayName("R03：消费时 Redis 丢键按数据库占用事实修复计数缓存")
        void consumeRepairsLostRedisCounterFromDatabaseFact() {
            when(userMapper.decrementExtraResumeQuota(1L)).thenReturn(0);
            when(interviewSessionMapper.listLatestScoredSessions(eq(1L), eq(5)))
                    .thenReturn(Collections.emptyList());
            when(resumeOptimizationMapper.selectDailyUsed(1L, java.time.LocalDate.now())).thenReturn(2);
            when(deepSeekService.optimizeResume(anyString(), anyString(), any()))
                    .thenReturn(makeAiResponse());

            ResumeOptimizeResponse result = interviewService.optimizeResume(1L, makeRequest("简历", "JD"));

            assertNotNull(result);
            verify(valueOperations).set(
                    eq("resume:daily:1:" + java.time.LocalDate.now()), eq("2"), any(Duration.class));
        }

        @Test
        @DisplayName("getOptimizeResult Redis JSON 损坏时回退到 DB")
        void corruptedRedisJson_fallsBackToDb() throws Exception {
            // Redis 中有损坏的 JSON
            when(valueOperations.get("resume:optimize:result:1:ro_1_123"))
                    .thenReturn("{corrupted json!!!!");

            // DB 中有有效记录
            ResumeOptimizeResponse aiResult = makeAiResponse();
            ResumeOptimizeResultResponse stored = new ResumeOptimizeResultResponse();
            stored.setStatus("DONE");
            stored.setResult(aiResult);
            String storedJson = objectMapper.writeValueAsString(stored);

            ResumeOptimization record = new ResumeOptimization();
            record.setTaskId("ro_1_123");
            record.setUserId(1L);
            record.setResultJson(storedJson);
            when(resumeOptimizationMapper.selectByTaskIdAndUserId("ro_1_123", 1L)).thenReturn(record);

            ResumeOptimizeResultResponse result = interviewService.getOptimizeResult(1L, "ro_1_123");

            assertEquals("DONE", result.getStatus());
            assertEquals(85, result.getResult().getOverallScore());
        }
    }
}
