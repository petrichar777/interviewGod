package com.interviewmaster.backend.service;

import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.KnowledgePointMapper;
import com.interviewmaster.backend.mapper.MistakeMapper;
import com.interviewmaster.backend.mapper.MistakeStudyMapper;
import com.interviewmaster.backend.mapper.PracticeMapper;
import com.interviewmaster.backend.util.DashboardCacheSupport;
import com.interviewmaster.backend.util.ServiceUtils;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.mapper.QuestionModuleMapper;
import com.interviewmaster.backend.mapper.QuestionOptionMapper;
import com.interviewmaster.backend.model.dto.request.MistakeStudyRequest;
import com.interviewmaster.backend.model.dto.response.MistakeDetailResponse;
import com.interviewmaster.backend.model.dto.response.MistakeListResponse;
import com.interviewmaster.backend.model.dto.response.MistakeModuleStatsResponse;
import com.interviewmaster.backend.model.dto.response.MistakeRandomResponse;
import com.interviewmaster.backend.model.dto.response.MistakeRemoveResponse;
import com.interviewmaster.backend.model.dto.response.MistakeStatsResponse;
import com.interviewmaster.backend.model.dto.response.MistakeStudyResponse;
import com.interviewmaster.backend.model.entity.MistakeStudy;
import com.interviewmaster.backend.model.entity.Question;
import com.interviewmaster.backend.model.entity.QuestionModule;
import com.interviewmaster.backend.model.entity.QuestionOption;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class MistakeService {

    private static final String MISTAKE_SET_KEY_PREFIX = "user:mistakes:";
    /** 12-D 建议原因归并；未知值一律拒绝，避免脏数据写入。 */
    private static final Map<String, String> REASON_TEXT_MAP = new java.util.LinkedHashMap<>();
    private static final Map<Integer, String> MASTERY_TEXT_MAP = Map.of(
            0, "未掌握",
            1, "复习中",
            2, "已掌握");

    static {
        REASON_TEXT_MAP.put("KNOWLEDGE_GAP", "知识盲区");
        REASON_TEXT_MAP.put("UNDERSTANDING", "理解偏差");
        REASON_TEXT_MAP.put("MEMORY", "记忆错误");
        REASON_TEXT_MAP.put("CARELESS", "审题粗心");
        REASON_TEXT_MAP.put("OTHER", "其他");
    }

    private final StringRedisTemplate stringRedisTemplate;
    private final QuestionMapper questionMapper;
    private final QuestionModuleMapper questionModuleMapper;
    private final QuestionOptionMapper questionOptionMapper;
    private final PracticeMapper practiceMapper;
    private final MistakeMapper mistakeMapper;
    private final MistakeStudyMapper mistakeStudyMapper;
    private final KnowledgePointMapper knowledgePointMapper;

    /**
     * 错题列表（12-D）：活动错题集合 + 学习档案字段。
     *
     * <p>原因、重点、掌握状态为可选筛选，未传时不过滤；学习档案独立于活动集合，
     * 答对移出错题本后笔记与掌握状态仍保留。</p>
     */
    public MistakeListResponse listMistakes(Long userId, Long moduleId, Integer page, Integer size, String sortBy,
                                            String reasonCode, Integer starred, Integer mastery) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        int normalizedPage = ServiceUtils.requirePage(page);
        int normalizedSize = ServiceUtils.requirePageSize(size);
        if (moduleId != null && moduleId <= 0) {
            throw new BusinessException("参数错误：moduleId 非法");
        }
        String normalizedReason = normalizeReasonCode(reasonCode);
        Integer normalizedStarred = normalizeStarred(starred);
        Integer normalizedMastery = normalizeMastery(mastery);
        List<Long> ids = listMistakeQuestionIds(userId);
        if (ids.isEmpty()) {
            return buildEmpty(normalizedPage, normalizedSize);
        }
        int offset = (normalizedPage - 1) * normalizedSize;
        int total = practiceMapper.countMistakeQuestions(userId, ids, moduleId,
                normalizedReason, normalizedStarred, normalizedMastery);
        if (total == 0) {
            return buildEmpty(normalizedPage, normalizedSize);
        }
        List<Long> pagedIds = practiceMapper.listMistakeQuestionIdsPaged(userId, ids, moduleId,
                normalizedReason, normalizedStarred, normalizedMastery, offset, normalizedSize, sortBy);
        if (pagedIds == null || pagedIds.isEmpty()) {
            MistakeListResponse empty = buildEmpty(normalizedPage, normalizedSize);
            empty.setTotal(total);
            return empty;
        }
        Map<Long, LocalDateTime> lastWrongAtMap = listLastWrongAtMap(userId, pagedIds);
        List<Question> questions = questionMapper.selectBatchIds(pagedIds);
        Map<Long, QuestionModule> moduleMap = buildModuleMap(questions);
        Map<Long, List<String>> pointMap = listPointNameMap(pagedIds);
        Map<Long, Map<String, Object>> studyMap = listStudyMap(userId, pagedIds);
        // Preserve SQL sort order (lastWrongAt DESC, question.id DESC)
        Map<Long, Question> questionMap = new HashMap<>();
        if (questions != null) {
            for (Question q : questions) {
                if (q != null && q.getId() != null) {
                    questionMap.put(q.getId(), q);
                }
            }
        }
        List<MistakeListResponse.Item> list = new ArrayList<>();
        for (Long qid : pagedIds) {
            Question question = questionMap.get(qid);
            if (question == null) {
                continue;
            }
            MistakeListResponse.Item item = new MistakeListResponse.Item();
            item.setQuestionId(question.getId());
            item.setModuleId(question.getModuleId());
            QuestionModule module = moduleMap.get(question.getModuleId());
            item.setModuleName(module == null ? null : module.getName());
            item.setType(question.getType());
            item.setDifficulty(question.getDifficulty());
            item.setStem(question.getStem());
            item.setPoints(pointMap.getOrDefault(question.getId(), List.of()));
            LocalDateTime lastWrongAt = lastWrongAtMap.get(question.getId());
            item.setLastWrongAt(lastWrongAt == null ? null : lastWrongAt.toString());
            applyStudy(item, studyMap.get(question.getId()));
            list.add(item);
        }
        MistakeListResponse response = new MistakeListResponse();
        response.setList(list);
        response.setPage(normalizedPage);
        response.setSize(normalizedSize);
        response.setTotal(total);
        return response;
    }

    private void applyStudy(MistakeListResponse.Item item, Map<String, Object> study) {
        item.setReasonCode(study == null ? null : asString(study.get("reasonCode")));
        item.setNote(study == null ? null : asString(study.get("note")));
        item.setStarred(study != null && ServiceUtils.toIntOrDefault(study.get("starred"), 0) == 1);
        item.setMastery(study == null ? 0 : ServiceUtils.toIntOrDefault(study.get("mastery"), 0));
    }

    /** 题目 → 知识点名称，供错题列表批量展示（12-A 与题库共用批量查询）。 */
    private Map<Long, List<String>> listPointNameMap(List<Long> questionIds) {
        Map<Long, List<String>> map = new HashMap<>();
        if (questionIds == null || questionIds.isEmpty()) {
            return map;
        }
        List<Map<String, Object>> rows = knowledgePointMapper.listPointsByQuestionIds(questionIds);
        if (rows == null || rows.isEmpty()) {
            return map;
        }
        for (Map<String, Object> row : rows) {
            Long questionId = ServiceUtils.toLongOrNull(row.get("questionId"));
            String pointName = asString(row.get("pointName"));
            if (questionId == null || pointName == null) {
                continue;
            }
            map.computeIfAbsent(questionId, key -> new ArrayList<>()).add(pointName);
        }
        return map;
    }

    private Map<Long, Map<String, Object>> listStudyMap(Long userId, List<Long> questionIds) {
        Map<Long, Map<String, Object>> map = new HashMap<>();
        if (questionIds == null || questionIds.isEmpty()) {
            return map;
        }
        List<Map<String, Object>> rows = mistakeStudyMapper.listByUserAndQuestionIds(userId, questionIds);
        if (rows == null || rows.isEmpty()) {
            return map;
        }
        for (Map<String, Object> row : rows) {
            Long questionId = ServiceUtils.toLongOrNull(row.get("questionId"));
            if (questionId != null) {
                map.put(questionId, row);
            }
        }
        return map;
    }

    public MistakeRandomResponse randomMistakes(Long userId, Integer count, Long moduleId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        int normalizedCount = normalizeCount(count);
        if (moduleId != null && moduleId <= 0) {
            throw new BusinessException("参数错误：moduleId 非法");
        }
        List<Long> ids = listMistakeQuestionIds(userId);
        if (ids.isEmpty()) {
            MistakeRandomResponse empty = new MistakeRandomResponse();
            empty.setQuestionIds(List.of());
            return empty;
        }
        // 与题库/作答统一可答口径：启用题目、可作答题型、所属模块启用
        LambdaQueryWrapper<Question> wrapper = new LambdaQueryWrapper<Question>()
                .in(Question::getId, ids)
                .eq(Question::getStatus, 0)
                .in(Question::getType, 1, 2, 3)
                .apply("EXISTS (SELECT 1 FROM im_question_module m WHERE m.id = im_question.module_id AND m.status = 0)")
                .orderByAsc(Question::getId);
        if (moduleId != null) {
            wrapper.eq(Question::getModuleId, moduleId);
        }
        List<Question> questions = questionMapper.selectList(wrapper);
        List<Long> candidates = new ArrayList<>();
        if (questions != null) {
            for (Question q : questions) {
                if (q != null && q.getId() != null) {
                    candidates.add(q.getId());
                }
            }
        }
        Collections.shuffle(candidates);
        int end = Math.min(normalizedCount, candidates.size());
        MistakeRandomResponse response = new MistakeRandomResponse();
        response.setQuestionIds(new ArrayList<>(candidates.subList(0, end)));
        return response;
    }

    /**
     * 手动移出错题本（B01）。
     *
     * <p>以 MySQL 为事实来源：先删除行，按影响行数判断是否真的移除，再让读缓存失效；
     * 不再依据 Redis 返回值汇报结果，冷缓存下也能给出正确反馈。</p>
     */
    public MistakeRemoveResponse removeMistake(Long userId, Long questionId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (questionId == null || questionId <= 0) {
            throw new BusinessException("参数错误：questionId 非法");
        }
        boolean removed = mistakeMapper.deleteByUserAndQuestion(userId, questionId) > 0;
        invalidateMistakeCache(userId);
        Long count = mistakeMapper.countByUser(userId);
        MistakeRemoveResponse response = new MistakeRemoveResponse();
        response.setRemoved(removed);
        response.setMistakeCount(ServiceUtils.safeInt(count == null ? 0L : count));
        return response;
    }

    public MistakeStatsResponse getStats(Long userId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        LocalDate today = LocalDate.now();
        int todayResolved = countResolvedOnDate(userId, today);
        int consecutiveReviewDays = calcConsecutiveReviewDays(userId, today);
        int weeklyResolved = countWeeklyResolved(userId, today);
        // B01：统计口径与列表一致，直接取库，避免缓存不完整时数量偏小
        Long totalFromDb = mistakeMapper.countByUser(userId);
        int totalMistakes = ServiceUtils.safeInt(totalFromDb == null ? 0L : totalFromDb);

        MistakeStatsResponse response = new MistakeStatsResponse();
        response.setTodayResolved(todayResolved);
        response.setConsecutiveReviewDays(consecutiveReviewDays);
        response.setWeeklyResolved(weeklyResolved);
        response.setTotalMistakes(totalMistakes);
        return response;
    }

    public List<MistakeModuleStatsResponse> getModuleStats(Long userId, Integer limit) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        int normalizedLimit = (limit == null || limit <= 0) ? 5 : Math.min(limit, 20);

        List<Long> mistakeQuestionIds = listMistakeQuestionIds(userId);
        if (mistakeQuestionIds.isEmpty()) {
            return List.of();
        }

        // 3. Query DB for module stats
        List<Map<String, Object>> rawStats = practiceMapper.listMistakeModuleStats(userId, mistakeQuestionIds, normalizedLimit);
        if (rawStats == null || rawStats.isEmpty()) {
            return List.of();
        }

        // 4. Collect module IDs for batch query
        Set<Long> moduleIds = new HashSet<>();
        for (Map<String, Object> row : rawStats) {
            Long moduleId = ServiceUtils.toLongOrNull(row.get("moduleId"));
            if (moduleId != null) {
                moduleIds.add(moduleId);
            }
        }

        // 5. Batch query module names
        Map<Long, String> moduleNameMap = new HashMap<>();
        if (!moduleIds.isEmpty()) {
            List<QuestionModule> modules = questionModuleMapper.selectBatchIds(new ArrayList<>(moduleIds));
            if (modules != null) {
                for (QuestionModule module : modules) {
                    if (module != null && module.getId() != null) {
                        moduleNameMap.put(module.getId(), module.getName());
                    }
                }
            }
        }

        // 6. Build response
        List<MistakeModuleStatsResponse> result = new ArrayList<>();
        for (Map<String, Object> row : rawStats) {
            Long moduleId = ServiceUtils.toLongOrNull(row.get("moduleId"));
            if (moduleId == null) {
                continue;
            }
            MistakeModuleStatsResponse item = new MistakeModuleStatsResponse();
            item.setModuleId(moduleId);
            item.setModuleName(moduleNameMap.getOrDefault(moduleId, "未知模块"));

            int mistakeCount = ServiceUtils.toIntOrDefault(row.get("mistakeCount"), 0);
            int totalAttempts = ServiceUtils.toIntOrDefault(row.get("totalAttempts"), 0);
            int correctAttempts = ServiceUtils.toIntOrDefault(row.get("correctAttempts"), 0);

            item.setMistakeCount(mistakeCount);
            item.setTotalAttempts(totalAttempts);
            item.setCorrectAttempts(correctAttempts);

            double rate = totalAttempts > 0 ? (double) correctAttempts / totalAttempts : 0.0;
            item.setCorrectRate(Math.round(rate * 10000.0) / 100.0); // 百分比，保留2位小数

            result.add(item);
        }

        return result;
    }

    private int countResolvedOnDate(Long userId, LocalDate date) {
        String key = "user:mistakes:resolved:" + userId + ":" + date;
        Long size = stringRedisTemplate.opsForSet().size(key);
        return ServiceUtils.safeInt(size);
    }

    private int calcConsecutiveReviewDays(Long userId, LocalDate today) {
        int days = 0;
        LocalDate cursor = today;
        int batchSize = 30;
        int totalChecked = 0;
        while (totalChecked < 365) {
            List<String> keys = new ArrayList<>(batchSize);
            for (int i = 0; i < batchSize && totalChecked + i < 365; i++) {
                keys.add("user:mistakes:review:" + userId + ":" + cursor.minusDays(i));
            }
            List<String> exists = stringRedisTemplate.opsForValue().multiGet(keys);
            if (exists != null) {
                boolean stopped = false;
                for (String val : exists) {
                    if ("1".equals(val)) {
                        days++;
                    } else {
                        stopped = true;
                        break;
                    }
                }
                if (stopped) {
                    break;
                }
            } else {
                break;
            }
            totalChecked += batchSize;
            cursor = cursor.minusDays(batchSize);
        }
        return days;
    }

    private int countWeeklyResolved(Long userId, LocalDate today) {
        LocalDate weekStart = today.with(java.time.DayOfWeek.MONDAY);
        // 构建本周所有日期的 key 列表
        List<String> keys = new ArrayList<>();
        LocalDate cursor = weekStart;
        while (!cursor.isAfter(today)) {
            keys.add("user:mistakes:resolved:" + userId + ":" + cursor);
            cursor = cursor.plusDays(1);
        }
        // 使用 PIPELINE 一次性获取所有 Set 的 SCARD，避免循环调用
        int total = 0;
        List<Object> results = stringRedisTemplate.executePipelined((org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
            for (String key : keys) {
                connection.setCommands().sCard(key.getBytes());
            }
            return null;
        });
        if (results != null) {
            for (Object result : results) {
                if (result instanceof Long) {
                    total += ((Long) result).intValue();
                }
            }
        }
        return total;
    }

    public MistakeDetailResponse getMistakeDetail(Long userId, Long questionId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (questionId == null || questionId <= 0) {
            throw new BusinessException("参数错误：questionId 非法");
        }
        Long count = mistakeMapper.countByUserAndQuestion(userId, questionId);
        if (count == null || count == 0) {
            throw new BusinessException(40401, "题目不在当前用户错题本中或题目不存在");
        }
        Question question = questionMapper.selectById(questionId);
        if (question == null || question.getStatus() == null || question.getStatus() != 0
                || question.getType() == null || question.getType() < 1 || question.getType() > 3) {
            throw new BusinessException(40401, "题目不在当前用户错题本中或题目不存在");
        }
        QuestionModule module = question.getModuleId() == null ? null : questionModuleMapper.selectById(question.getModuleId());
        if (module == null || module.getStatus() == null || module.getStatus() != 0) {
            throw new BusinessException(40401, "题目不在当前用户错题本中或题目不存在");
        }
        List<QuestionOption> options = questionOptionMapper.selectList(new LambdaQueryWrapper<QuestionOption>()
                .eq(QuestionOption::getQuestionId, questionId)
                .orderByAsc(QuestionOption::getSort)
                .orderByAsc(QuestionOption::getId));
        List<String> correctAnswers = new ArrayList<>();
        List<MistakeDetailResponse.OptionItem> optionItems = new ArrayList<>();
        if (options != null) {
            for (QuestionOption option : options) {
                if (option == null) {
                    continue;
                }
                MistakeDetailResponse.OptionItem item = new MistakeDetailResponse.OptionItem();
                item.setKey(option.getOptionKey());
                item.setText(option.getOptionText());
                optionItems.add(item);
                if (option.getIsCorrect() != null && option.getIsCorrect() == 1 && option.getOptionKey() != null) {
                    correctAnswers.add(option.getOptionKey().trim().toUpperCase());
                }
            }
        }
        Collections.sort(correctAnswers);
        LocalDateTime lastWrongAt = practiceMapper.getLastWrongAt(userId, questionId);
        String lastWrongAnswersText = practiceMapper.getLastWrongAnswers(userId, questionId);
        MistakeDetailResponse response = new MistakeDetailResponse();
        response.setQuestionId(question.getId());
        response.setFavorited(mistakeMapper.isFavorited(userId, questionId));
        response.setModuleId(question.getModuleId());
        response.setModuleName(module == null ? null : module.getName());
        response.setType(question.getType());
        response.setDifficulty(question.getDifficulty());
        response.setStem(question.getStem());
        response.setOptions(optionItems);
        response.setCorrectAnswers(correctAnswers);
        response.setExplanations(ServiceUtils.splitExplanations(question.getAnalysis()));
        response.setTags(ServiceUtils.splitTags(question.getTags()));
        response.setLastWrongAt(lastWrongAt == null ? null : lastWrongAt.toString());
        response.setLastWrongAnswers(ServiceUtils.splitAnswers(lastWrongAnswersText));
        response.setPoints(listPointNameMap(List.of(questionId)).getOrDefault(questionId, List.of()));
        MistakeStudy study = mistakeStudyMapper.selectByUserAndQuestion(userId, questionId);
        if (study != null) {
            response.setReasonCode(study.getReasonCode());
            response.setNote(study.getNote());
            response.setStarred(study.getStarred() != null && study.getStarred() == 1);
            response.setMastery(study.getMastery() == null ? 0 : study.getMastery());
            response.setStudyUpdatedAt(study.getUpdatedAt() == null ? null : study.getUpdatedAt().toString());
        } else {
            response.setStarred(false);
            response.setMastery(0);
        }
        return response;
    }

    /**
     * 更新错题学习档案（12-D）。
     *
     * <p>只更新显式传入的字段；空请求体等价于读取当前档案。
     * 档案独立于活动错题集合：答对移出错题本不会删除笔记与掌握状态。</p>
     */
    public MistakeStudyResponse updateStudy(Long userId, Long questionId, MistakeStudyRequest request) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (questionId == null || questionId <= 0) {
            throw new BusinessException("参数错误：questionId 非法");
        }
        assertStudyReachable(userId, questionId);
        String reasonCode = request == null ? null : normalizeReasonCodeForWrite(request.getReasonCode());
        String note = request == null ? null : normalizeNote(request.getNote());
        Integer starred = request == null ? null : normalizeStarred(request.getStarred());
        Integer mastery = request == null ? null : normalizeMastery(request.getMastery());
        if (reasonCode != null || note != null || starred != null || mastery != null) {
            mistakeStudyMapper.upsert(userId, questionId, reasonCode, note, starred, mastery);
            // 13-B：重点标记与掌握状态决定今日任务，写后刷新首页摘要
            DashboardCacheSupport.invalidate(stringRedisTemplate, userId);
        }
        return buildStudyResponse(userId, questionId);
    }

    /**
     * 读取本人学习档案（12-D / B05）。
     *
     * <p>不要求题目仍在活动错题集合中：答对移出错题本后笔记与掌握状态仍可回看。</p>
     */
    public MistakeStudyResponse getStudy(Long userId, Long questionId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (questionId == null || questionId <= 0) {
            throw new BusinessException("参数错误：questionId 非法");
        }
        assertStudyReachable(userId, questionId);
        return buildStudyResponse(userId, questionId);
    }

    /**
     * 学习档案只对「本人练过或仍在错题本里」的题目开放，避免凭空创建孤儿记录。
     */
    private void assertStudyReachable(Long userId, Long questionId) {
        Question question = questionMapper.selectById(questionId);
        if (question == null) {
            throw new BusinessException(404, "题目不存在");
        }
        Long mistakeCount = mistakeMapper.countByUserAndQuestion(userId, questionId);
        boolean inMistakes = mistakeCount != null && mistakeCount > 0;
        if (!inMistakes && practiceMapper.countPracticeHistory(userId, questionId) <= 0) {
            throw new BusinessException(404, "还没有这道题的作答记录，先练一次再记录笔记");
        }
    }

    private MistakeStudyResponse buildStudyResponse(Long userId, Long questionId) {
        MistakeStudy study = mistakeStudyMapper.selectByUserAndQuestion(userId, questionId);
        MistakeStudyResponse response = new MistakeStudyResponse();
        response.setQuestionId(questionId);
        if (study != null) {
            response.setReasonCode(study.getReasonCode());
            response.setReasonText(REASON_TEXT_MAP.get(study.getReasonCode()));
            response.setNote(study.getNote());
            response.setStarred(study.getStarred() != null && study.getStarred() == 1);
            response.setMastery(study.getMastery() == null ? 0 : study.getMastery());
            response.setMasteryText(MASTERY_TEXT_MAP.get(response.getMastery()));
            response.setUpdatedAt(study.getUpdatedAt() == null ? null : study.getUpdatedAt().toString());
        } else {
            response.setStarred(false);
            response.setMastery(0);
            response.setMasteryText(MASTERY_TEXT_MAP.get(0));
        }
        response.setReasonOptions(buildReasonOptions());
        return response;
    }

    private List<MistakeStudyResponse.ReasonOption> buildReasonOptions() {
        List<MistakeStudyResponse.ReasonOption> options = new ArrayList<>();
        for (Map.Entry<String, String> entry : REASON_TEXT_MAP.entrySet()) {
            MistakeStudyResponse.ReasonOption option = new MistakeStudyResponse.ReasonOption();
            option.setCode(entry.getKey());
            option.setName(entry.getValue());
            options.add(option);
        }
        return options;
    }

    private String normalizeReasonCode(String reasonCode) {
        String value = reasonCode == null ? null : reasonCode.trim().toUpperCase(java.util.Locale.ROOT);
        if (value == null || value.isEmpty()) {
            return null;
        }
        if (!REASON_TEXT_MAP.containsKey(value)) {
            throw new BusinessException("参数错误：reasonCode 不支持该原因");
        }
        return value;
    }

    private String normalizeReasonCodeForWrite(String reasonCode) {
        if (reasonCode == null) {
            return null;
        }
        if (reasonCode.trim().isEmpty()) {
            // 显式清空原因
            return "";
        }
        return normalizeReasonCode(reasonCode);
    }

    private String normalizeNote(String note) {
        if (note == null) {
            return null;
        }
        String value = note.trim();
        if (value.length() > 2000) {
            throw new BusinessException("参数错误：笔记长度不能超过 2000 字");
        }
        return value;
    }

    private Integer normalizeStarred(Integer starred) {
        if (starred == null) {
            return null;
        }
        if (starred != 0 && starred != 1) {
            throw new BusinessException("参数错误：starred 仅支持 0/1");
        }
        return starred;
    }

    private Integer normalizeMastery(Integer mastery) {
        if (mastery == null) {
            return null;
        }
        if (mastery < 0 || mastery > 2) {
            throw new BusinessException("参数错误：mastery 仅支持 0/1/2");
        }
        return mastery;
    }

    private String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private MistakeListResponse buildEmpty(int page, int size) {
        MistakeListResponse response = new MistakeListResponse();
        response.setList(List.of());
        response.setPage(page);
        response.setSize(size);
        response.setTotal(0);
        return response;
    }

    private Map<Long, QuestionModule> buildModuleMap(List<Question> questions) {
        Map<Long, QuestionModule> map = new HashMap<>();
        if (questions == null || questions.isEmpty()) {
            return map;
        }
        Set<Long> moduleIds = new HashSet<>();
        for (Question question : questions) {
            if (question != null && question.getModuleId() != null) {
                moduleIds.add(question.getModuleId());
            }
        }
        if (moduleIds.isEmpty()) {
            return map;
        }
        List<QuestionModule> modules = questionModuleMapper.selectBatchIds(moduleIds);
        if (modules != null) {
            for (QuestionModule module : modules) {
                if (module == null || module.getId() == null) {
                    continue;
                }
                map.put(module.getId(), module);
            }
        }
        return map;
    }

    private int normalizeCount(Integer count) {
        if (count == null) {
            return 10;
        }
        if (count < 1) {
            throw new BusinessException("参数错误：count 必须大于等于 1");
        }
        if (count > 100) {
            throw new BusinessException("参数错误：count 不能超过 100");
        }
        return count;
    }

    /** 读缓存整体失效：由下一次读取按 MySQL 完整重建（B01）。 */
    private void invalidateMistakeCache(Long userId) {
        try {
            stringRedisTemplate.delete(MISTAKE_SET_KEY_PREFIX + userId);
        } catch (Exception ex) {
            log.warn("Failed to invalidate mistake cache. userId={}", userId, ex);
        }
    }

    private List<Long> listMistakeQuestionIds(Long userId) {
        String key = MISTAKE_SET_KEY_PREFIX + userId;
        Set<String> members = null;
        try {
            members = stringRedisTemplate.opsForSet().members(key);
        } catch (Exception ex) {
            log.warn("Failed to read mistake cache, fallback to DB. userId={}", userId, ex);
        }
        List<Long> ids = new ArrayList<>();
        if (members != null) {
            for (String member : members) {
                if (member == null) {
                    continue;
                }
                try {
                    long id = Long.parseLong(member);
                    if (id > 0) {
                        ids.add(id);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        // 失效失败或并发重建时，以数据库快照核对成员。
        List<Long> dbIds = mistakeMapper.selectQuestionIdsByUserId(userId);
        if (dbIds == null || dbIds.isEmpty()) {
            return List.of();
        }
        if (new java.util.HashSet<>(ids).equals(new java.util.HashSet<>(dbIds))) return ids;
        if (!ids.isEmpty()) invalidateMistakeCache(userId);
        ids.clear();
        for (Long dbId : dbIds) {
            if (dbId != null && dbId > 0) {
                ids.add(dbId);
            }
        }
        try {
            stringRedisTemplate.opsForSet().add(key, ids.stream().map(String::valueOf).toArray(String[]::new));
            if (!ids.isEmpty()) {
                stringRedisTemplate.expire(key, Duration.ofDays(30));
            }
        } catch (Exception ex) {
            log.warn("Failed to rebuild mistake cache. userId={}", userId, ex);
            invalidateMistakeCache(userId);
        }
        return ids;
    }

    private Map<Long, LocalDateTime> listLastWrongAtMap(Long userId, List<Long> questionIds) {
        Map<Long, LocalDateTime> map = new HashMap<>();
        if (questionIds == null || questionIds.isEmpty()) {
            return map;
        }
        List<Map<String, Object>> rows = practiceMapper.listLastWrongAtByQuestionIds(userId, questionIds);
        if (rows == null || rows.isEmpty()) {
            return map;
        }
        for (Map<String, Object> row : rows) {
            if (row == null) {
                continue;
            }
            Long questionId = ServiceUtils.toLongOrNull(row.get("questionId"));
            LocalDateTime value = ServiceUtils.toLocalDateTime(row.get("lastWrongAt"));
            if (questionId != null && value != null) {
                map.put(questionId, value);
            }
        }
        return map;
    }

}
