package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.CategoryMapper;
import com.interviewmaster.backend.mapper.DashboardReminderMapper;
import com.interviewmaster.backend.mapper.DirectionMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.mapper.PracticeMapper;
import com.interviewmaster.backend.mapper.QuestionModuleMapper;
import com.interviewmaster.backend.mapper.UserMapper;
import com.interviewmaster.backend.model.dto.response.DashboardTodayResponse;
import com.interviewmaster.backend.model.dto.response.LearningGoalResponse;
import com.interviewmaster.backend.model.entity.Category;
import com.interviewmaster.backend.model.entity.Direction;
import com.interviewmaster.backend.model.entity.QuestionModule;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/**
 * V1.3 首页与个人看板（13-A / 13-B / 13-C / 13-D）用例。
 */
@ExtendWith(MockitoExtension.class)
class DashboardV13Test {

    @Mock
    private UserMapper userMapper;

    @Mock
    private QuestionModuleMapper questionModuleMapper;

    @Mock
    private CategoryMapper categoryMapper;

    @Mock
    private DirectionMapper directionMapper;

    @Mock
    private PracticeMapper practiceMapper;

    @Mock
    private InterviewSessionMapper interviewSessionMapper;

    @Mock
    private DashboardReminderMapper dashboardReminderMapper;

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private CheckinService checkinService;

    @Mock
    private DashboardCacheService dashboardCacheService;

    @Mock
    private LearningGoalService learningGoalService;

    private DashboardService dashboardService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        lenient().when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        dashboardService = new DashboardService(userMapper, questionModuleMapper, categoryMapper, directionMapper,
                practiceMapper, interviewSessionMapper, dashboardReminderMapper, stringRedisTemplate, checkinService,
                dashboardCacheService, learningGoalService, objectMapper);
        lenient().when(practiceMapper.selectWeekPracticeStats(eq(1L), any(), any()))
                .thenReturn(Map.of("practiceCount", 0L, "doneCount", 0L, "correctCount", 0L,
                        "totalTimeMs", 0L, "activeDays", 0L));
        lenient().when(practiceMapper.countStarredUnmasteredMistakes(1L)).thenReturn(0L);
        lenient().when(practiceMapper.listWeakPointStats(eq(1L), any(), anyInt(), anyInt())).thenReturn(List.of());
        lenient().when(practiceMapper.selectLatestValidPractice(1L)).thenReturn(null);
        lenient().when(interviewSessionMapper.selectLatestCompletedSession(1L)).thenReturn(null);
        LearningGoalResponse defaultGoal = new LearningGoalResponse();
        defaultGoal.setWeeklyQuestionGoal(20);
        defaultGoal.setDoneQuestionCount(0);
        defaultGoal.setProgressPercent(0);
        defaultGoal.setAchieved(false);
        lenient().when(learningGoalService.get(eq(1L), anyInt())).thenReturn(defaultGoal);
    }

    /** 13-B：新用户没有作答与知识点样本时不编造弱项，只给未完成模块入口。 */
    @Test
    void get_today_new_user_has_no_fake_weak_points() {
        QuestionModule module = module(3L, "Java 基础");
        when(questionModuleMapper.selectList(any())).thenReturn(List.of(module));
        when(practiceMapper.countAvailableQuestionByModuleIds(any())).thenReturn(List.of(Map.of("moduleId", 3L, "total", 10L)));
        lenient().when(practiceMapper.countDoneQuestionByUserAndModuleIds(eq(1L), any())).thenReturn(List.of());

        DashboardTodayResponse response = dashboardService.getToday(1L);

        assertTrue(response.getWeakPoints().isEmpty());
        assertNull(response.getRecentLearning());
        assertNull(response.getRecentReport());
        assertEquals(1, response.getTasks().size());
        assertEquals("MODULE", response.getTasks().get(0).getType());
        assertEquals(10, response.getTasks().get(0).getAvailableCount());
        assertEquals(1, response.getModuleProgress().size());
        assertEquals(0, response.getModuleProgress().get(0).getProgressPercent());
    }

    /** 13-B：薄弱点带真实样本原因，可练数为 0 时不生成该任务。 */
    @Test
    void get_today_module_progress_includes_category_and_direction() {
        QuestionModule module = module(3L, "Java 基础");
        module.setCategoryId(11L);
        module.setCategoryName("Java 生态");
        when(questionModuleMapper.selectList(any())).thenReturn(List.of(module));
        when(practiceMapper.countAvailableQuestionByModuleIds(any())).thenReturn(List.of(Map.of("moduleId", 3L, "total", 10L)));
        when(practiceMapper.countDoneQuestionByUserAndModuleIds(eq(1L), any())).thenReturn(List.of(Map.of("moduleId", 3L, "total", 4L)));
        Category category = new Category();
        category.setId(11L);
        category.setDirectionId(2L);
        category.setCode("java");
        category.setName("Java 生态");
        lenient().when(categoryMapper.selectList(any())).thenReturn(List.of(category));
        Direction direction = new Direction();
        direction.setId(2L);
        direction.setCode("backend");
        direction.setName("后端");
        lenient().when(directionMapper.selectList(any())).thenReturn(List.of(direction));

        DashboardTodayResponse response = dashboardService.getToday(1L);

        assertEquals(1, response.getModuleProgress().size());
        DashboardTodayResponse.ModuleProgress item = response.getModuleProgress().get(0);
        assertEquals(3L, item.getModuleId());
        assertEquals("Java 生态", item.getCategoryName());
        assertEquals("backend", item.getDirectionCode());
        assertEquals("后端", item.getDirectionName());
    }

    @Test
    void get_today_weak_point_reason_and_zero_available_is_skipped() {
        QuestionModule module = module(3L, "Java 基础");
        when(questionModuleMapper.selectList(any())).thenReturn(List.of(module));
        when(practiceMapper.countAvailableQuestionByModuleIds(any())).thenReturn(List.of(Map.of("moduleId", 3L, "total", 10L)));
        when(practiceMapper.countDoneQuestionByUserAndModuleIds(eq(1L), any())).thenReturn(List.of(Map.of("moduleId", 3L, "total", 10L)));
        when(practiceMapper.listWeakPointStats(eq(1L), any(), eq(3), eq(5))).thenReturn(
                List.of(Map.of("pointId", 9L, "pointName", "索引", "sampleCount", 4, "wrongCount", 3)));
        when(practiceMapper.countAvailableQuestionByPointId(9L)).thenReturn(0L);

        DashboardTodayResponse response = dashboardService.getToday(1L);

        assertEquals(1, response.getWeakPoints().size());
        DashboardTodayResponse.WeakPoint weak = response.getWeakPoints().get(0);
        assertEquals("近 30 天 4 道题错 3 道", weak.getReason());
        assertEquals(0.25D, weak.getCorrectRate());
        assertEquals(0, weak.getAvailableCount());
        assertTrue(response.getTasks().isEmpty());
    }

    /** 13-B：任务最多 3 项，按重点错题 → 薄弱点 → 未完成模块排序。 */
    @Test
    void get_today_tasks_capped_at_three() {
        QuestionModule module = module(3L, "Java 基础");
        when(questionModuleMapper.selectList(any())).thenReturn(List.of(module));
        when(practiceMapper.countAvailableQuestionByModuleIds(any())).thenReturn(List.of(Map.of("moduleId", 3L, "total", 10L)));
        when(practiceMapper.countDoneQuestionByUserAndModuleIds(eq(1L), any())).thenReturn(List.of(Map.of("moduleId", 3L, "total", 2L)));
        when(practiceMapper.countStarredUnmasteredMistakes(1L)).thenReturn(2L);
        when(practiceMapper.listWeakPointStats(eq(1L), any(), eq(3), eq(5))).thenReturn(
                List.of(Map.of("pointId", 9L, "pointName", "索引", "sampleCount", 5, "wrongCount", 4)));
        when(practiceMapper.countAvailableQuestionByPointId(9L)).thenReturn(12L);

        DashboardTodayResponse response = dashboardService.getToday(1L);

        assertEquals(3, response.getTasks().size());
        assertEquals("MISTAKE", response.getTasks().get(0).getType());
        assertEquals("WEAK_POINT", response.getTasks().get(1).getType());
        assertEquals("PRACTICE_POINT", response.getTasks().get(1).getActionType());
        assertEquals("MODULE", response.getTasks().get(2).getType());
        assertEquals(8, response.getTasks().get(2).getAvailableCount());
    }

    /** 13-C：模块已全部做完时不返回下一题，避免引导重复提交最后一题。 */
    @Test
    void get_today_recent_learning_has_no_next_question_when_finished() {
        QuestionModule module = module(3L, "Java 基础");
        when(questionModuleMapper.selectList(any())).thenReturn(List.of(module));
        when(practiceMapper.countAvailableQuestionByModuleIds(any())).thenReturn(List.of(Map.of("moduleId", 3L, "total", 10L)));
        when(practiceMapper.countDoneQuestionByUserAndModuleIds(eq(1L), any())).thenReturn(List.of(Map.of("moduleId", 3L, "total", 10L)));
        when(practiceMapper.selectLatestValidPractice(1L)).thenReturn(Map.of(
                "moduleId", 3L, "questionId", 88L,
                "answeredAt", Timestamp.valueOf(LocalDateTime.now())));
        when(practiceMapper.selectNextUnansweredQuestionId(1L, 3L)).thenReturn(null);

        DashboardTodayResponse response = dashboardService.getToday(1L);

        assertNotNull(response.getRecentLearning());
        assertEquals(3L, response.getRecentLearning().getModuleId());
        assertNull(response.getRecentLearning().getQuestionId());
        assertEquals(100, response.getModuleProgress().get(0).getProgressPercent());
    }

    /** 13-D：报告已关闭提醒时仍返回最近报告，但不再生成提醒。 */
    @Test
    void get_today_dismissed_reminder_is_not_returned() {
        when(interviewSessionMapper.selectLatestCompletedSession(1L)).thenReturn(Map.of(
                "sessionId", 77L, "title", "Java 后端模拟面试",
                "finishedAt", Timestamp.valueOf(LocalDateTime.now().minusDays(1)),
                "evaluation", "{\"totalScore\": 82.5}"));
        when(dashboardReminderMapper.countByUserAndSession(1L, 77L)).thenReturn(1L);

        DashboardTodayResponse response = dashboardService.getToday(1L);

        assertNotNull(response.getRecentReport());
        assertEquals(82.5D, response.getRecentReport().getTotalScore());
        assertNull(response.getReminder());
        verify(dashboardReminderMapper, never()).insertIgnore(anyLong(), anyLong());
    }

    /** 13-D：超出提醒窗口的旧报告不打扰用户。 */
    @Test
    void get_today_old_report_has_no_reminder() {
        when(interviewSessionMapper.selectLatestCompletedSession(1L)).thenReturn(Map.of(
                "sessionId", 78L, "title", "旧报告",
                "finishedAt", Timestamp.valueOf(LocalDateTime.now().minusDays(30)),
                "evaluation", "{\"totalScore\": 60}"));
        when(dashboardReminderMapper.countByUserAndSession(1L, 78L)).thenReturn(0L);

        DashboardTodayResponse response = dashboardService.getToday(1L);

        assertNotNull(response.getRecentReport());
        assertNull(response.getReminder());
    }

    /** P1：全部答对的知识点不算薄弱点，也不生成「加强」任务。 */
    @Test
    void get_today_all_correct_point_is_not_weak() {
        QuestionModule module = module(3L, "Java 基础");
        when(questionModuleMapper.selectList(any())).thenReturn(List.of(module));
        when(practiceMapper.countAvailableQuestionByModuleIds(any())).thenReturn(List.of(Map.of("moduleId", 3L, "total", 10L)));
        when(practiceMapper.countDoneQuestionByUserAndModuleIds(eq(1L), any())).thenReturn(List.of(Map.of("moduleId", 3L, "total", 3L)));
        // SQL 已按 wrongCount > 0 过滤；服务层仍需兜底，防止旧查询结果混入
        when(practiceMapper.listWeakPointStats(eq(1L), any(), eq(3), eq(5))).thenReturn(
                List.of(Map.of("pointId", 9L, "pointName", "索引", "sampleCount", 4, "wrongCount", 0)));

        DashboardTodayResponse response = dashboardService.getToday(1L);

        assertTrue(response.getWeakPoints().isEmpty());
        assertTrue(response.getTasks().stream().noneMatch(t -> "WEAK_POINT".equals(t.getType())));
    }

    @Test
    void dismiss_reminder_rejects_other_users_session() {
        when(interviewSessionMapper.countCompletedSessionOfUser(1L, 99L)).thenReturn(0L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> dashboardService.dismissReminder(1L, 99L));

        assertEquals(404, ex.getCode());
        verify(dashboardReminderMapper, never()).insertIgnore(anyLong(), anyLong());
    }

    @Test
    void dismiss_reminder_writes_dismiss_record() {
        when(interviewSessionMapper.countCompletedSessionOfUser(1L, 77L)).thenReturn(1L);

        assertTrue(dashboardService.dismissReminder(1L, 77L));
        verify(dashboardReminderMapper).insertIgnore(1L, 77L);
    }

    @Test
    void save_learning_goal_validates_range() {
        BusinessException zero = assertThrows(BusinessException.class,
                () -> dashboardService.saveLearningGoal(1L, 0));
        assertEquals("参数错误：周目标题量应为 1-1000", zero.getMessage());

        BusinessException tooLarge = assertThrows(BusinessException.class,
                () -> dashboardService.saveLearningGoal(1L, 1001));
        assertEquals("参数错误：周目标题量应为 1-1000", tooLarge.getMessage());
    }

    @Test
    void save_learning_goal_invalidates_summary_cache() {
        when(learningGoalService.save(1L, 30, 0)).thenReturn(new LearningGoalResponse());
        when(practiceMapper.selectWeekPracticeStats(eq(1L), any(), any()))
                .thenReturn(Map.of("practiceCount", 0L, "doneCount", 0L, "correctCount", 0L,
                        "totalTimeMs", 0L, "activeDays", 0L));

        dashboardService.saveLearningGoal(1L, 30);

        verify(learningGoalService).save(1L, 30, 0);
        verify(dashboardCacheService).invalidate(1L);
    }

    @Test
    void get_summary_reads_cached_payload() throws Exception {
        String cached = "{\"doneQuestionCount\":7,\"correctRate\":0.5,\"interviewCount\":2,"
                + "\"totalPracticeTimeMinutes\":3,\"continuousCheckinDays\":1,"
                + "\"remainingDailyInterviews\":5,\"maxDailyInterviews\":6,"
                + "\"week\":{\"practiceCount\":4,\"doneQuestionCount\":3,\"correctRate\":0.5,"
                + "\"practiceTimeMinutes\":2,\"activeDays\":2}}";
        when(dashboardCacheService.readSummary(1L)).thenReturn(cached);

        var response = dashboardService.getSummary(1L);

        assertEquals(7, response.getDoneQuestionCount());
        assertNotNull(response.getWeek());
        assertEquals(4, response.getWeek().getPracticeCount());
        verify(userMapper, never()).selectPracticeStats(anyLong());
    }

    /** 13-A：缓存不可用时降级读库，不抛异常。 */
    @Test
    void get_summary_falls_back_to_database_when_cache_missing() {
        when(dashboardCacheService.readSummary(1L)).thenReturn(null);
        when(userMapper.selectPracticeStats(1L)).thenReturn(Map.of(
                "doneCount", 1L, "totalCount", 1L, "correctCount", 1L, "totalTimeMs", 0L));
        when(userMapper.countValidInterviewSessionByUserId(1L)).thenReturn(0L);
        when(userMapper.selectById(1L)).thenReturn(null);

        var response = dashboardService.getSummary(1L);

        assertEquals(1, response.getDoneQuestionCount());
        assertEquals(1D, response.getCorrectRate());
        assertFalse(response.getWeek() == null);
    }

    @Test
    void get_summary_degrades_when_daily_quota_redis_unavailable() {
        when(dashboardCacheService.readSummary(1L)).thenReturn(null);
        when(userMapper.selectPracticeStats(1L)).thenReturn(Map.of(
                "doneCount", 0L, "totalCount", 0L, "correctCount", 0L, "totalTimeMs", 0L));
        when(userMapper.countValidInterviewSessionByUserId(1L)).thenReturn(0L);
        when(userMapper.selectById(1L)).thenReturn(null);
        when(checkinService.getContinuousDays(1L)).thenReturn(0);
        when(stringRedisTemplate.opsForValue()).thenThrow(new RuntimeException("redis down"));

        var response = dashboardService.getSummary(1L);

        assertEquals(6, response.getMaxDailyInterviews());
        assertFalse(response.getInterviewQuotaAvailable());
        assertNull(response.getRemainingDailyInterviews());
        verify(dashboardCacheService, never()).writeSummary(anyLong(), anyString());
    }

    @Test
    void get_summary_real_zero_remaining_is_available_and_cached() {
        when(dashboardCacheService.readSummary(1L)).thenReturn(null);
        when(userMapper.selectPracticeStats(1L)).thenReturn(Map.of(
                "doneCount", 1L, "totalCount", 1L, "correctCount", 1L, "totalTimeMs", 0L));
        when(userMapper.countValidInterviewSessionByUserId(1L)).thenReturn(0L);
        when(userMapper.selectById(1L)).thenReturn(null);
        when(checkinService.getContinuousDays(1L)).thenReturn(0);
        when(valueOperations.get(anyString())).thenReturn("6");

        var response = dashboardService.getSummary(1L);

        assertTrue(response.getInterviewQuotaAvailable());
        assertEquals(0, response.getRemainingDailyInterviews());
        verify(dashboardCacheService).writeSummary(eq(1L), anyString());
    }

    private QuestionModule module(Long id, String name) {
        QuestionModule module = new QuestionModule();
        module.setId(id);
        module.setName(name);
        module.setStatus(0);
        module.setSort(1);
        return module;
    }
}
