package com.interviewmaster.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.CategoryMapper;
import com.interviewmaster.backend.mapper.DashboardReminderMapper;
import com.interviewmaster.backend.mapper.DirectionMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.mapper.PracticeMapper;
import com.interviewmaster.backend.mapper.QuestionModuleMapper;
import com.interviewmaster.backend.mapper.UserMapper;
import com.interviewmaster.backend.model.dto.response.DashboardRecommendedPracticesResponse;
import com.interviewmaster.backend.model.dto.response.DashboardSummaryResponse;
import com.interviewmaster.backend.model.dto.response.DashboardTodayResponse;
import com.interviewmaster.backend.model.dto.response.DashboardWeekStatsResponse;
import com.interviewmaster.backend.model.dto.response.LearningGoalResponse;
import com.interviewmaster.backend.model.entity.Category;
import com.interviewmaster.backend.model.entity.Direction;
import com.interviewmaster.backend.model.entity.QuestionModule;
import com.interviewmaster.backend.model.entity.User;
import com.interviewmaster.backend.util.ServiceUtils;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class DashboardService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final int WEAK_POINT_WINDOW_DAYS = 30;
    private static final int WEAK_POINT_MIN_SAMPLES = 3;
    private static final int WEAK_POINT_LIMIT = 5;
    private static final int TODAY_TASK_LIMIT = 3;
    private static final int REMINDER_WINDOW_DAYS = 14;

    private final UserMapper userMapper;
    private final QuestionModuleMapper questionModuleMapper;
    private final CategoryMapper categoryMapper;
    private final DirectionMapper directionMapper;
    private final PracticeMapper practiceMapper;
    private final InterviewSessionMapper interviewSessionMapper;
    private final DashboardReminderMapper dashboardReminderMapper;
    private final StringRedisTemplate stringRedisTemplate;
    private final CheckinService checkinService;
    private final DashboardCacheService dashboardCacheService;
    private final LearningGoalService learningGoalService;
    private final ObjectMapper objectMapper;

    public DashboardSummaryResponse getSummary(Long userId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        String cached = dashboardCacheService.readSummary(userId);
        if (cached != null && !cached.isEmpty()) {
            try {
                return objectMapper.readValue(cached, DashboardSummaryResponse.class);
            } catch (Exception ex) {
                log.warn("Failed to parse cached dashboard summary. userId={}, reason={}", userId, ex.getMessage());
            }
        }

        Map<String, Object> practiceStats = userMapper.selectPracticeStats(userId);
        long doneQuestionCount = ServiceUtils.toLongOrZero(practiceStats.get("doneCount"));
        long totalPracticeCount = ServiceUtils.toLongOrZero(practiceStats.get("totalCount"));
        long correctCount = ServiceUtils.toLongOrZero(practiceStats.get("correctCount"));
        long totalPracticeTimeMs = ServiceUtils.toLongOrZero(practiceStats.get("totalTimeMs"));
        long interviewCount = ServiceUtils.safeLong(userMapper.countValidInterviewSessionByUserId(userId));

        DashboardSummaryResponse response = new DashboardSummaryResponse();
        response.setDoneQuestionCount(ServiceUtils.safeInt(doneQuestionCount));
        response.setTotalPracticeCount(ServiceUtils.safeInt(totalPracticeCount));
        response.setCorrectRate(totalPracticeCount == 0 ? 0D : (double) correctCount / totalPracticeCount);
        response.setInterviewCount(ServiceUtils.safeInt(interviewCount));
        response.setTotalPracticeTimeMinutes(ServiceUtils.safeInt(totalPracticeTimeMs / 60000));
        response.setWeek(buildWeekStats(userId));
        int continuousDays = checkinService.getContinuousDays(userId);
        int baseMaxDaily = continuousDays >= 7 ? 7 : 6;
        User user = userMapper.selectById(userId);
        int extraQuota = (user != null && user.getExtraInterviewQuota() != null) ? user.getExtraInterviewQuota() : 0;
        response.setContinuousCheckinDays(continuousDays);
        Integer remainingBase = calcRemainingDailyInterviews(userId, baseMaxDaily);
        boolean quotaAvailable = remainingBase != null;
        response.setInterviewQuotaAvailable(quotaAvailable);
        response.setRemainingDailyInterviews(quotaAvailable ? remainingBase + extraQuota : null);
        response.setMaxDailyInterviews(baseMaxDaily);

        // R10：额度读取异常时不写摘要缓存，避免把未知状态固化成有效摘要
        if (quotaAvailable) {
            try {
                dashboardCacheService.writeSummary(userId, objectMapper.writeValueAsString(response));
            } catch (Exception ex) {
                log.warn("Failed to serialize dashboard summary. userId={}, reason={}", userId, ex.getMessage());
            }
        }
        return response;
    }

    public DashboardTodayResponse getToday(Long userId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        DashboardTodayResponse response = new DashboardTodayResponse();
        DashboardWeekStatsResponse week = buildWeekStats(userId);
        response.setWeek(week);
        response.setGoal(learningGoalService.get(userId, week.getDoneQuestionCount()));

        List<ProgressSnapshot> snapshot = buildProgressSnapshot(userId);
        Map<Long, Category> categoryById = new HashMap<>();
        List<Category> categories = categoryMapper.selectList(null);
        if (categories != null) {
            for (Category category : categories) {
                if (category != null && category.getId() != null) {
                    categoryById.put(category.getId(), category);
                }
            }
        }
        Map<Long, Direction> directionById = new HashMap<>();
        List<Direction> directions = directionMapper.selectList(null);
        if (directions != null) {
            for (Direction direction : directions) {
                if (direction != null && direction.getId() != null) {
                    directionById.put(direction.getId(), direction);
                }
            }
        }
        response.setModuleProgress(snapshot.stream()
                .map(item -> toModuleProgress(item, categoryById, directionById))
                .collect(Collectors.toList()));

        List<DashboardTodayResponse.WeakPoint> weakPoints = buildWeakPoints(userId);
        response.setWeakPoints(weakPoints);
        response.setRecentLearning(buildRecentLearning(userId, snapshot));
        fillReports(userId, response);
        response.setTasks(buildTodayTasks(userId, weakPoints, snapshot));
        return response;
    }

    public void invalidateSummary(Long userId) {
        dashboardCacheService.invalidate(userId);
    }

    /** 保存周目标（13-C）：按用户唯一，写后立即失效摘要缓存。 */
    public LearningGoalResponse saveLearningGoal(Long userId, Integer weeklyQuestionGoal) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (weeklyQuestionGoal == null || weeklyQuestionGoal < 1 || weeklyQuestionGoal > 1000) {
            throw new BusinessException("参数错误：周目标题量应为 1-1000");
        }
        DashboardWeekStatsResponse week = buildWeekStats(userId);
        LearningGoalResponse goal = learningGoalService.save(userId, weeklyQuestionGoal, week.getDoneQuestionCount());
        dashboardCacheService.invalidate(userId);
        return goal;
    }

    public boolean dismissReminder(Long userId, Long sessionId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (sessionId == null || sessionId <= 0) {
            throw new BusinessException("参数错误：sessionId 非法");
        }
        Long owned = interviewSessionMapper.countCompletedSessionOfUser(userId, sessionId);
        if (owned == null || owned == 0) {
            throw new BusinessException(404, "报告不存在或无权访问");
        }
        dashboardReminderMapper.insertIgnore(userId, sessionId);
        return true;
    }

    public DashboardRecommendedPracticesResponse getRecommendedPractices(Long userId, Integer limit) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        int normalizedLimit = normalizeLimit(limit);
        List<QuestionModule> modules = listEnabledModules();
        Map<Long, String> categoryCodeMap = buildCategoryCodeMap();
        List<DashboardRecommendedPracticesResponse.Item> items = new ArrayList<>();
        if (!modules.isEmpty()) {
            Map<Long, Long> availableMap = countAvailableByModule(modules);
            Map<Long, Long> doneMap = countDoneByModule(userId, modules);
            for (QuestionModule module : modules) {
                if (items.size() >= normalizedLimit) {
                    break;
                }
                long questionCount = availableMap.getOrDefault(module.getId(), 0L);
                if (questionCount <= 0) {
                    continue;
                }
                long doneCount = doneMap.getOrDefault(module.getId(), 0L);
                DashboardRecommendedPracticesResponse.Item item = new DashboardRecommendedPracticesResponse.Item();
                item.setModuleId(module.getId());
                item.setModuleName(module.getName());
                item.setDescription(module.getDescription());
                item.setCategoryCode(resolveCategoryCode(module, categoryCodeMap));
                if (doneCount > 0) {
                    item.setCtaType("CONTINUE");
                    item.setCtaText("继续练习");
                } else {
                    item.setCtaType("START");
                    item.setCtaText("开始练习");
                }
                items.add(item);
            }
        }
        DashboardRecommendedPracticesResponse response = new DashboardRecommendedPracticesResponse();
        response.setList(items);
        return response;
    }

    private DashboardWeekStatsResponse buildWeekStats(Long userId) {
        LocalDate today = LocalDate.now(ZONE);
        LocalDate weekStart = today.with(DayOfWeek.MONDAY);
        LocalDateTime start = weekStart.atStartOfDay();
        LocalDateTime end = weekStart.plusWeeks(1).atStartOfDay();
        Map<String, Object> row = practiceMapper.selectWeekPracticeStats(userId, start, end);
        long practiceCount = ServiceUtils.toLongOrZero(row == null ? null : row.get("practiceCount"));
        long doneCount = ServiceUtils.toLongOrZero(row == null ? null : row.get("doneCount"));
        long correctCount = ServiceUtils.toLongOrZero(row == null ? null : row.get("correctCount"));
        long totalTimeMs = ServiceUtils.toLongOrZero(row == null ? null : row.get("totalTimeMs"));
        long activeDays = ServiceUtils.toLongOrZero(row == null ? null : row.get("activeDays"));

        DashboardWeekStatsResponse week = new DashboardWeekStatsResponse();
        week.setStartDate(weekStart.format(DATE_FORMATTER));
        week.setEndDate(weekStart.plusWeeks(1).format(DATE_FORMATTER));
        week.setPracticeCount(ServiceUtils.safeInt(practiceCount));
        week.setDoneQuestionCount(ServiceUtils.safeInt(doneCount));
        week.setCorrectRate(practiceCount == 0 ? 0D : (double) correctCount / practiceCount);
        week.setPracticeTimeMinutes(ServiceUtils.safeInt(totalTimeMs / 60000));
        week.setActiveDays(ServiceUtils.safeInt(activeDays));
        return week;
    }

    private List<QuestionModule> listEnabledModules() {
        List<QuestionModule> modules = questionModuleMapper.selectList(new LambdaQueryWrapper<QuestionModule>()
                .eq(QuestionModule::getStatus, 0)
                .orderByAsc(QuestionModule::getSort)
                .orderByAsc(QuestionModule::getId));
        return modules == null ? List.of() : modules;
    }

    private Map<Long, Long> countAvailableByModule(List<QuestionModule> modules) {
        Map<Long, Long> availableMap = new HashMap<>();
        if (modules.isEmpty()) {
            return availableMap;
        }
        List<Long> moduleIds = modules.stream().map(QuestionModule::getId).collect(Collectors.toList());
        List<Map<String, Object>> rows = practiceMapper.countAvailableQuestionByModuleIds(moduleIds);
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                Long moduleId = ServiceUtils.toLongOrNull(row.get("moduleId"));
                if (moduleId != null) {
                    availableMap.put(moduleId, ServiceUtils.toLongOrZero(row.get("total")));
                }
            }
        }
        return availableMap;
    }

    private Map<Long, Long> countDoneByModule(Long userId, List<QuestionModule> modules) {
        Map<Long, Long> doneMap = new HashMap<>();
        if (modules.isEmpty()) {
            return doneMap;
        }
        List<Long> moduleIds = modules.stream().map(QuestionModule::getId).collect(Collectors.toList());
        List<Map<String, Object>> rows = practiceMapper.countDoneQuestionByUserAndModuleIds(userId, moduleIds);
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                Long moduleId = ServiceUtils.toLongOrNull(row.get("moduleId"));
                if (moduleId != null) {
                    doneMap.put(moduleId, ServiceUtils.toLongOrZero(row.get("total")));
                }
            }
        }
        return doneMap;
    }

    private List<ProgressSnapshot> buildProgressSnapshot(Long userId) {
        List<QuestionModule> modules = listEnabledModules();
        if (modules.isEmpty()) {
            return List.of();
        }
        Map<Long, Long> availableMap = countAvailableByModule(modules);
        Map<Long, Long> doneMap = countDoneByModule(userId, modules);
        List<ProgressSnapshot> list = new ArrayList<>();
        for (QuestionModule module : modules) {
            long available = availableMap.getOrDefault(module.getId(), 0L);
            if (available <= 0) {
                continue;
            }
            long done = Math.min(available, doneMap.getOrDefault(module.getId(), 0L));
            list.add(new ProgressSnapshot(module.getId(), module.getName(), module.getCategoryId(),
                    module.getCategoryName(), (int) available, (int) done));
        }
        return list;
    }

    private DashboardTodayResponse.ModuleProgress toModuleProgress(ProgressSnapshot snapshot,
            Map<Long, Category> categoryById, Map<Long, Direction> directionById) {
        DashboardTodayResponse.ModuleProgress item = new DashboardTodayResponse.ModuleProgress();
        item.setModuleId(snapshot.moduleId());
        item.setModuleName(snapshot.moduleName());
        Category category = snapshot.categoryId() == null ? null : categoryById.get(snapshot.categoryId());
        String categoryName = category != null && category.getName() != null && !category.getName().isBlank()
                ? category.getName()
                : snapshot.moduleCategoryName();
        item.setCategoryName(categoryName);
        if (category != null && category.getDirectionId() != null) {
            Direction direction = directionById.get(category.getDirectionId());
            if (direction != null) {
                item.setDirectionCode(direction.getCode());
                item.setDirectionName(direction.getName());
            }
        }
        item.setAvailableCount(snapshot.availableCount());
        item.setDoneCount(snapshot.doneCount());
        item.setProgressPercent(percentOf(snapshot.doneCount(), snapshot.availableCount()));
        item.setCtaType(snapshot.doneCount() > 0 ? "CONTINUE" : "START");
        return item;
    }

    private List<DashboardTodayResponse.WeakPoint> buildWeakPoints(Long userId) {
        LocalDateTime since = LocalDateTime.now(ZONE).minusDays(WEAK_POINT_WINDOW_DAYS);
        List<Map<String, Object>> rows = practiceMapper.listWeakPointStats(userId, since,
                WEAK_POINT_MIN_SAMPLES, WEAK_POINT_LIMIT);
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<DashboardTodayResponse.WeakPoint> result = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Long pointId = ServiceUtils.toLongOrNull(row.get("pointId"));
            if (pointId == null) {
                continue;
            }
            int sampleCount = ServiceUtils.toIntOrDefault(row.get("sampleCount"), 0);
            int wrongCount = ServiceUtils.toIntOrDefault(row.get("wrongCount"), 0);
            // 全对的知识点不是薄弱点：SQL 已过滤，这里再兜一层，避免旧查询结果混入
            if (sampleCount <= 0 || wrongCount <= 0) {
                continue;
            }
            Long available = practiceMapper.countAvailableQuestionByPointId(pointId);
            DashboardTodayResponse.WeakPoint item = new DashboardTodayResponse.WeakPoint();
            item.setPointId(pointId);
            item.setPointName(asString(row.get("pointName")));
            item.setSampleCount(sampleCount);
            item.setWrongCount(wrongCount);
            item.setCorrectRate((double) (sampleCount - wrongCount) / sampleCount);
            item.setAvailableCount(available == null ? 0 : ServiceUtils.safeInt(available));
            item.setReason("近 " + WEAK_POINT_WINDOW_DAYS + " 天 " + sampleCount + " 道题错 " + wrongCount + " 道");
            result.add(item);
        }
        return result;
    }

    private DashboardTodayResponse.RecentLearning buildRecentLearning(Long userId, List<ProgressSnapshot> snapshot) {
        Map<String, Object> row = practiceMapper.selectLatestValidPractice(userId);
        if (row == null) {
            return null;
        }
        Long moduleId = ServiceUtils.toLongOrNull(row.get("moduleId"));
        if (moduleId == null) {
            return null;
        }
        ProgressSnapshot progress = snapshot.stream()
                .filter(item -> moduleId.equals(item.moduleId()))
                .findFirst()
                .orElse(null);
        if (progress == null) {
            return null;
        }
        Long nextQuestionId = practiceMapper.selectNextUnansweredQuestionId(userId, moduleId);
        DashboardTodayResponse.RecentLearning item = new DashboardTodayResponse.RecentLearning();
        item.setModuleId(moduleId);
        item.setModuleName(progress.moduleName());
        item.setQuestionId(nextQuestionId);
        item.setAnsweredAt(formatDateTime(row.get("answeredAt")));
        item.setDoneCount(progress.doneCount());
        item.setAvailableCount(progress.availableCount());
        return item;
    }

    private void fillReports(Long userId, DashboardTodayResponse response) {
        Map<String, Object> row = interviewSessionMapper.selectLatestCompletedSession(userId);
        if (row == null) {
            return;
        }
        Long sessionId = ServiceUtils.toLongOrNull(row.get("sessionId"));
        if (sessionId == null) {
            return;
        }
        String title = asString(row.get("title"));
        String finishedAt = formatDateTime(row.get("finishedAt"));
        Double totalScore = parseTotalScore(row.get("evaluation"));

        DashboardTodayResponse.RecentReport report = new DashboardTodayResponse.RecentReport();
        report.setSessionId(sessionId);
        report.setTitle(title);
        report.setFinishedAt(finishedAt);
        report.setTotalScore(totalScore);
        response.setRecentReport(report);

        Long dismissed = dashboardReminderMapper.countByUserAndSession(userId, sessionId);
        if (dismissed != null && dismissed > 0) {
            return;
        }
        if (!withinDays(row.get("finishedAt"), REMINDER_WINDOW_DAYS)) {
            return;
        }
        DashboardTodayResponse.Reminder reminder = new DashboardTodayResponse.Reminder();
        reminder.setSessionId(sessionId);
        reminder.setTitle(title);
        reminder.setFinishedAt(finishedAt);
        reminder.setTotalScore(totalScore);
        response.setReminder(reminder);
    }

    private List<DashboardTodayResponse.Task> buildTodayTasks(Long userId,
                                                               List<DashboardTodayResponse.WeakPoint> weakPoints,
                                                               List<ProgressSnapshot> snapshot) {
        List<DashboardTodayResponse.Task> tasks = new ArrayList<>();

        Long starred = practiceMapper.countStarredUnmasteredMistakes(userId);
        int starredCount = starred == null ? 0 : ServiceUtils.safeInt(starred);
        if (starredCount > 0) {
            DashboardTodayResponse.Task task = new DashboardTodayResponse.Task();
            task.setType("MISTAKE");
            task.setTitle("复习 " + starredCount + " 道重点错题");
            task.setReason("重点标记且仍为未掌握或复习中");
            task.setAvailableCount(starredCount);
            task.setCtaText("去错题本");
            task.setActionType("MISTAKES");
            tasks.add(task);
        }

        DashboardTodayResponse.WeakPoint weak = weakPoints.stream()
                .filter(item -> item.getAvailableCount() != null && item.getAvailableCount() > 0)
                .findFirst()
                .orElse(null);
        if (weak != null && tasks.size() < TODAY_TASK_LIMIT) {
            DashboardTodayResponse.Task task = new DashboardTodayResponse.Task();
            task.setType("WEAK_POINT");
            task.setTitle("加强「" + weak.getPointName() + "」");
            task.setReason(weak.getReason());
            task.setAvailableCount(weak.getAvailableCount());
            task.setCtaText("按知识点练习");
            task.setActionType("PRACTICE_POINT");
            task.setPointId(weak.getPointId());
            tasks.add(task);
        }

        ProgressSnapshot unfinished = snapshot.stream()
                .filter(item -> item.doneCount() < item.availableCount())
                .max(Comparator.comparingInt(ProgressSnapshot::progressPercent)
                        .thenComparing(ProgressSnapshot::moduleId))
                .orElse(null);
        if (unfinished != null && tasks.size() < TODAY_TASK_LIMIT) {
            DashboardTodayResponse.Task task = new DashboardTodayResponse.Task();
            task.setType("MODULE");
            task.setTitle("继续「" + unfinished.moduleName() + "」");
            task.setReason("模块已完成 " + unfinished.doneCount() + "/" + unfinished.availableCount() + " 道");
            task.setAvailableCount(unfinished.availableCount() - unfinished.doneCount());
            task.setCtaText("进入模块");
            task.setActionType("PRACTICE_MODULE");
            task.setModuleId(unfinished.moduleId());
            tasks.add(task);
        }
        // 13-B：三类任务都是「入口」，可练数按各自范围统计，不能相加；
        // 同一目标（错题本 / 知识点 / 模块）只保留一条，避免重复入口。
        List<DashboardTodayResponse.Task> unique = new ArrayList<>();
        java.util.Set<String> targets = new java.util.HashSet<>();
        for (DashboardTodayResponse.Task task : tasks) {
            String key = task.getActionType() + ":"
                    + (task.getModuleId() != null ? task.getModuleId()
                    : task.getPointId() != null ? task.getPointId() : "");
            if (targets.add(key)) {
                unique.add(task);
            }
        }
        return unique;
    }

    private int percentOf(int done, int total) {
        if (total <= 0) {
            return 0;
        }
        int value = (int) Math.round(done * 100D / total);
        return Math.max(0, Math.min(100, value));
    }

    private int normalizeLimit(Integer limit) {
        if (limit == null) {
            return 2;
        }
        if (limit <= 0 || limit > 6) {
            throw new BusinessException("参数错误：limit 取值范围为 1-6");
        }
        return limit;
    }

    /**
     * 计算每日基础剩余次数；Redis 不可用或值非法时返回 null 表示「未知」。
     * 真实零消耗返回 maxDaily，与读取异常严格区分。
     */
    private Integer calcRemainingDailyInterviews(Long userId, int maxDaily) {
        // 每日额度键沿用面试服务现有约定（按服务器本地日期），避免与写入侧错位
        String dailyKey = "interview:daily:" + userId + ":" + LocalDate.now();
        int used = 0;
        try {
            String usedStr = stringRedisTemplate.opsForValue().get(dailyKey);
            if (usedStr != null) {
                used = Integer.parseInt(usedStr);
            }
        } catch (Exception ex) {
            log.warn("Failed to read interview daily quota. userId={}, reason={}", userId, ex.getMessage());
            return null;
        }
        return Math.max(0, maxDaily - Math.max(0, used));
    }

    private Map<Long, String> buildCategoryCodeMap() {
        List<Category> categories = categoryMapper.selectList(null);
        Map<Long, String> map = new HashMap<>();
        if (categories != null) {
            for (Category c : categories) {
                map.put(c.getId(), c.getCode());
            }
        }
        return map;
    }

    private String resolveCategoryCode(QuestionModule module, Map<Long, String> categoryCodeMap) {
        if (module.getCategoryId() != null && categoryCodeMap.containsKey(module.getCategoryId())) {
            return categoryCodeMap.get(module.getCategoryId());
        }
        String text = ((module.getCategoryName() == null ? "" : module.getCategoryName()) + " "
                + (module.getName() == null ? "" : module.getName())).toLowerCase(Locale.ROOT);
        if (text.contains("前端") || text.contains("javascript") || text.contains("vue") || text.contains("react")) {
            return "frontend";
        }
        if (text.contains("算法") || text.contains("leetcode")) {
            return "algorithm";
        }
        return "backend";
    }

    private String formatDateTime(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toLocalDateTime().format(DATE_TIME_FORMATTER);
        }
        if (value instanceof LocalDateTime dateTime) {
            return dateTime.format(DATE_TIME_FORMATTER);
        }
        if (value instanceof LocalDate date) {
            return date.atStartOfDay().format(DATE_TIME_FORMATTER);
        }
        return String.valueOf(value);
    }

    private boolean withinDays(Object value, int days) {
        LocalDateTime finishedAt = toLocalDateTime(value);
        if (finishedAt == null) {
            // 历史记录缺少完成时间时不打扰用户
            return false;
        }
        return !finishedAt.isBefore(LocalDateTime.now(ZONE).minusDays(days));
    }

    private LocalDateTime toLocalDateTime(Object value) {
        if (value instanceof Timestamp timestamp) {
            return timestamp.toLocalDateTime();
        }
        if (value instanceof LocalDateTime dateTime) {
            return dateTime;
        }
        if (value instanceof LocalDate date) {
            return date.atStartOfDay();
        }
        return null;
    }

    /** 报告总分：历史脏数据不让首页整体失败，解析不出时返回 null。 */
    private Double parseTotalScore(Object evaluation) {
        if (evaluation == null) {
            return null;
        }
        String text = String.valueOf(evaluation).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            com.fasterxml.jackson.databind.JsonNode node = objectMapper.readTree(text);
            if (node == null || !node.hasNonNull("totalScore")) {
                return null;
            }
            return node.get("totalScore").asDouble();
        } catch (Exception ex) {
            return null;
        }
    }

    private String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private record ProgressSnapshot(Long moduleId, String moduleName, Long categoryId,
            String moduleCategoryName, int availableCount, int doneCount) {

        int progressPercent() {
            return availableCount <= 0 ? 0 : (int) Math.round(doneCount * 100D / availableCount);
        }
    }
}
