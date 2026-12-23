package com.interviewmaster.backend.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.CategoryMapper;
import com.interviewmaster.backend.mapper.DirectionMapper;
import com.interviewmaster.backend.mapper.KnowledgePointMapper;
import com.interviewmaster.backend.mapper.MistakeMapper;
import com.interviewmaster.backend.mapper.MistakeStudyMapper;
import com.interviewmaster.backend.mapper.PracticeMapper;
import com.interviewmaster.backend.mapper.QuestionFavoriteMapper;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.mapper.QuestionModuleMapper;
import com.interviewmaster.backend.model.dto.request.PracticeSubmitAnswerRequest;
import com.interviewmaster.backend.model.dto.response.PracticeAddMistakeResponse;
import com.interviewmaster.backend.model.dto.response.PracticeFavoriteListResponse;
import com.interviewmaster.backend.model.dto.response.PracticeFavoriteResponse;
import com.interviewmaster.backend.model.dto.response.PracticeHistoryResponse;
import com.interviewmaster.backend.model.dto.response.PracticeModuleListResponse;
import com.interviewmaster.backend.model.dto.response.PracticeNextQuestionResponse;
import com.interviewmaster.backend.model.dto.response.PracticeQuestionPageResponse;
import com.interviewmaster.backend.model.dto.response.PracticeSubmitAnswerResponse;
import com.interviewmaster.backend.model.entity.Category;
import com.interviewmaster.backend.model.entity.Direction;
import com.interviewmaster.backend.model.entity.KnowledgePoint;
import com.interviewmaster.backend.model.entity.Question;
import com.interviewmaster.backend.model.entity.QuestionModule;
import com.interviewmaster.backend.model.entity.QuestionOption;
import com.interviewmaster.backend.mapper.QuestionOptionMapper;
import com.interviewmaster.backend.util.DashboardCacheSupport;
import com.interviewmaster.backend.util.ServiceUtils;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Slf4j
@Service
@RequiredArgsConstructor
public class PracticeService {

    private static final String MISTAKE_SET_KEY_PREFIX = "user:mistakes:";
    /** 可作答题型：1 单选 / 2 多选 / 3 判断。与题库检索、模块计数口径一致。 */
    private static final int[] ANSWERABLE_TYPES = {1, 2, 3};

    private final QuestionModuleMapper questionModuleMapper;
    private final QuestionMapper questionMapper;
    private final QuestionOptionMapper questionOptionMapper;
    private final PracticeMapper practiceMapper;
    private final MistakeMapper mistakeMapper;
    private final MistakeStudyMapper mistakeStudyMapper;
    private final CategoryMapper categoryMapper;
    private final DirectionMapper directionMapper;
    private final KnowledgePointMapper knowledgePointMapper;
    private final QuestionFavoriteMapper questionFavoriteMapper;
    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 按关键词搜索题目（T-16）：题干、分析、标签任一命中。
     *
     * <p>能力项没有标签（OQ-01），只能用关键词把用户带到题库列表页。</p>
     */
    public List<Map<String, Object>> searchQuestions(Long userId, String keyword) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        String value = keyword == null ? null : keyword.trim();
        if (value == null || value.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> rows = questionMapper.searchByKeyword(value, 30);
        List<Map<String, Object>> result = new ArrayList<>();
        if (rows == null) {
            return result;
        }
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.get("id"));
            item.put("moduleId", row.get("moduleId"));
            item.put("stem", row.get("stem"));
            item.put("difficulty", row.get("difficulty"));
            item.put("matchedKeyword", value);
            result.add(item);
        }
        return result;
    }

    /**
     * 可答题目分页组合查询（12-B）：模块、难度、关键词、知识点同时生效。
     *
     * <p>保留既有关键词搜索接口不动，本接口为翻页与组合筛选入口。</p>
     */
    public PracticeQuestionPageResponse listQuestionsPaged(Long userId, String keyword, Long moduleId,
                                                          Integer difficulty, Long pointId,
                                                          Integer page, Integer size) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        // 新接口 page/size 允许缺省，缺省时按第 1 页、每页 10 条
        int normalizedPage = ServiceUtils.pageOrDefault(page);
        int normalizedSize = ServiceUtils.pageSizeOrDefault(size);
        String value = keyword == null ? null : keyword.trim();
        if (value != null && value.isEmpty()) {
            value = null;
        }
        if (moduleId != null && moduleId <= 0) {
            throw new BusinessException("参数错误：moduleId 非法");
        }
        if (difficulty != null && (difficulty < 1 || difficulty > 3)) {
            throw new BusinessException("参数错误：difficulty 仅支持 1/2/3");
        }
        if (pointId != null && pointId <= 0) {
            throw new BusinessException("参数错误：pointId 非法");
        }
        PracticeQuestionPageResponse response = new PracticeQuestionPageResponse();
        int total = questionMapper.countAnswerableQuestions(value, moduleId, difficulty, pointId);
        response.setPage(normalizedPage);
        response.setSize(normalizedSize);
        response.setTotal(total);
        if (total == 0) {
            response.setList(List.of());
            return response;
        }
        int offset = (normalizedPage - 1) * normalizedSize;
        List<Map<String, Object>> rows = questionMapper.listAnswerableQuestionsPaged(
                value, moduleId, difficulty, pointId, offset, normalizedSize);
        if (rows == null || rows.isEmpty()) {
            response.setList(List.of());
            return response;
        }
        List<Long> questionIds = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Long id = ServiceUtils.toLongOrNull(row.get("id"));
            if (id != null) {
                questionIds.add(id);
            }
        }
        Map<Long, List<PracticeQuestionPageResponse.PointItem>> pointMap = listPointMap(questionIds);
        Set<Long> favoritedIds = listFavoritedIdSet(userId, questionIds);
        List<PracticeQuestionPageResponse.Item> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Long id = ServiceUtils.toLongOrNull(row.get("id"));
            if (id == null) {
                continue;
            }
            PracticeQuestionPageResponse.Item item = new PracticeQuestionPageResponse.Item();
            item.setId(id);
            item.setModuleId(ServiceUtils.toLongOrNull(row.get("moduleId")));
            item.setModuleName(asString(row.get("moduleName")));
            Integer type = ServiceUtils.toIntegerOrNull(row.get("type"));
            item.setType(type);
            item.setTypeText(toTypeText(type));
            Integer diff = ServiceUtils.toIntegerOrNull(row.get("difficulty"));
            item.setDifficulty(diff);
            item.setDifficultyText(toDifficultyText(diff));
            item.setStem(asString(row.get("stem")));
            item.setTags(ServiceUtils.splitTags(asString(row.get("tags"))));
            item.setPoints(pointMap.getOrDefault(id, List.of()));
            item.setFavorited(favoritedIds.contains(id));
            list.add(item);
        }
        response.setList(list);
        return response;
    }

    public PracticeModuleListResponse listModules(Long userId, String category) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        List<Direction> allDirections = directionMapper.selectList(new LambdaQueryWrapper<Direction>()
                .eq(Direction::getStatus, 0)
                .orderByAsc(Direction::getSort)
                .orderByAsc(Direction::getId));
        List<Category> allCategories = categoryMapper.selectList(new LambdaQueryWrapper<Category>()
                .eq(Category::getStatus, 0)
                .orderByAsc(Category::getSort)
                .orderByAsc(Category::getId));
        Map<Long, String> categoryCodeMap = new HashMap<>();
        Map<Long, Long> categoryDirectionMap = new HashMap<>();
        for (Category c : allCategories) {
            categoryCodeMap.put(c.getId(), c.getCode());
            categoryDirectionMap.put(c.getId(), c.getDirectionId());
        }
        String activeDirectionCode = null;
        for (Category c : allCategories) {
            if (category != null && category.equals(c.getCode())) {
                activeDirectionCode = c.getDirectionId() != null
                        ? allDirections.stream().filter(d -> d.getId().equals(c.getDirectionId())).map(Direction::getCode).findFirst().orElse(null)
                        : null;
                break;
            }
        }
        String normalizedCategory = normalizeCategory(category, allCategories);
        List<QuestionModule> modules = questionModuleMapper.selectList(new LambdaQueryWrapper<QuestionModule>()
                .eq(QuestionModule::getStatus, 0)
                .orderByAsc(QuestionModule::getSort)
                .orderByAsc(QuestionModule::getId));
        PracticeModuleListResponse response = new PracticeModuleListResponse();
        response.setDirections(buildDirections(allDirections, activeDirectionCode));
        response.setCategories(buildCategories(allCategories, normalizedCategory));
        response.setList(buildModuleItems(modules, userId, normalizedCategory, categoryCodeMap));
        response.setMistakeEntry(buildMistakeEntry(userId));
        return response;
    }

    public PracticeNextQuestionResponse getNextQuestion(Long userId, Long moduleId, String mode) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (moduleId == null || moduleId <= 0) {
            throw new BusinessException("参数错误：moduleId 非法");
        }
        String normalizedMode = normalizeMode(mode);
        List<Question> candidates = listCandidatesByMode(userId, moduleId, normalizedMode);
        if (candidates.isEmpty()) {
            throw new BusinessException("当前暂无可练习题目");
        }
        Set<Long> doneIdSet = listDoneIdSetByMode(userId, moduleId, candidates, normalizedMode);
        int currentIndex = findNextQuestionIndex(candidates, doneIdSet);
        return buildPracticeQuestionResponse(userId, candidates, currentIndex, normalizedMode);
    }

    public PracticeNextQuestionResponse getQuestion(Long userId, Long moduleId, Long questionId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (questionId == null || questionId <= 0) {
            throw new BusinessException("参数错误：questionId 非法");
        }
        // 精确取题：先按题目本身校验可答与归属，停用题、草稿题、跨模块题统一按 404 处理
        Question target = questionMapper.selectById(questionId);
        if (target == null || target.getStatus() == null || target.getStatus() != 0
                || !isAnswerableType(target.getType())) {
            throw new BusinessException(404, "该题目不存在或已下架");
        }
        QuestionModule module = target.getModuleId() == null ? null : questionModuleMapper.selectById(target.getModuleId());
        if (module == null || module.getStatus() == null || module.getStatus() != 0) {
            throw new BusinessException(404, "该题目不存在或已下架");
        }
        if (moduleId != null && !moduleId.equals(target.getModuleId())) {
            throw new BusinessException(404, "该题目不存在或已下架");
        }
        List<Question> candidates = listCandidatesByMode(userId, target.getModuleId(), "normal");
        for (int index = 0; index < candidates.size(); index++) {
            if (questionId.equals(candidates.get(index).getId())) {
                return buildPracticeQuestionResponse(userId, candidates, index, "normal");
            }
        }
        throw new BusinessException(404, "该题目不存在或已下架");
    }

    public PracticeNextQuestionResponse getPrevQuestion(Long userId, Long moduleId, String mode) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (moduleId == null || moduleId <= 0) {
            throw new BusinessException("参数错误：moduleId 非法");
        }
        String normalizedMode = normalizeMode(mode);
        List<Question> candidates = listCandidatesByMode(userId, moduleId, normalizedMode);
        if (candidates.isEmpty()) {
            throw new BusinessException("当前暂无可练习题目");
        }
        Set<Long> doneIdSet = listDoneIdSetByMode(userId, moduleId, candidates, normalizedMode);
        int nextIndex = findNextQuestionIndex(candidates, doneIdSet);
        int prevIndex = findPrevQuestionIndex(candidates, doneIdSet, nextIndex);
        return buildPracticeQuestionResponse(userId, candidates, prevIndex, normalizedMode);
    }

    /**
     * 提交答案（11-B）。
     *
     * <p>同一事务内写判题记录与错题状态，MySQL 为事实来源；Redis 只做读缓存，
     * 事务提交后维护，维护失败则删除缓存键由下次读库重建。</p>
     *
     * <p>幂等：{@code attemptId} 非空时同一用户同一次提交只落一条记录，
     * 重试返回原判题结果；同标识携带不同题目或不同作答内容返回 409。</p>
     */
    @Transactional
    public PracticeSubmitAnswerResponse submitAnswer(Long userId, Long questionId, PracticeSubmitAnswerRequest request) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (questionId == null || questionId <= 0) {
            throw new BusinessException("参数错误：questionId 非法");
        }
        if (request == null || request.getAnswers() == null || request.getAnswers().isEmpty()) {
            throw new BusinessException("参数错误：answers 不能为空");
        }
        String attemptId = normalizeAttemptId(request.getAttemptId());
        String mode = normalizeMode(request.getMode());
        String legacyDedupKey = null;
        if (attemptId == null) {
            // 历史客户端未传提交标识：保留 10 秒防抖，失败时释放以便重试
            legacyDedupKey = "practice:submit:" + userId + ":" + questionId;
            Boolean dedupOk = stringRedisTemplate.opsForValue()
                    .setIfAbsent(legacyDedupKey, "1", Duration.ofSeconds(10));
            if (dedupOk == null || !dedupOk) {
                throw new BusinessException("请勿重复提交，稍后再试");
            }
        }
        try {
            return doSubmitAnswer(userId, questionId, request, attemptId, mode);
        } catch (RuntimeException ex) {
            if (legacyDedupKey != null) {
                try {
                    stringRedisTemplate.delete(legacyDedupKey);
                } catch (Exception ignored) {
                }
            }
            throw ex;
        }
    }

    private PracticeSubmitAnswerResponse doSubmitAnswer(Long userId, Long questionId,
                                                        PracticeSubmitAnswerRequest request,
                                                        String attemptId, String mode) {
        Question question = questionMapper.selectById(questionId);
        if (question == null || question.getStatus() == null || question.getStatus() != 0
                || !isAnswerableType(question.getType())) {
            throw new BusinessException(404, "题目不存在或已下架");
        }
        QuestionModule module = questionModuleMapper.selectById(question.getModuleId());
        if (module == null || module.getStatus() == null || module.getStatus() != 0) {
            throw new BusinessException(404, "题目所在模块已停用");
        }
        Set<String> userAnswers = normalizeAnswerKeys(request.getAnswers());
        if (userAnswers.isEmpty()) {
            throw new BusinessException("参数错误：answers 不能为空");
        }
        String answersText = joinAnswers(userAnswers);

        // 幂等回放：同一标识已有记录时按原内容校验并返回原结果，不再新增记录
        if (attemptId != null) {
            Map<String, Object> existing = practiceMapper.selectByUserAndAttemptId(userId, attemptId);
            if (existing != null) {
                return replayStoredAttempt(userId, questionId, answersText, existing, question,
                        List.of(), mode, attemptId);
            }
        }

        List<QuestionOption> optionEntities = listOptions(questionId);
        if (optionEntities.isEmpty()) {
            throw new BusinessException("题目选项缺失");
        }
        Set<String> validKeys = new HashSet<>();
        List<String> correctAnswers = new ArrayList<>();
        for (QuestionOption option : optionEntities) {
            if (option.getOptionKey() == null) {
                continue;
            }
            String key = option.getOptionKey().trim().toUpperCase(Locale.ROOT);
            validKeys.add(key);
            if (option.getIsCorrect() != null && option.getIsCorrect() == 1) {
                correctAnswers.add(key);
            }
        }
        if (correctAnswers.isEmpty()) {
            throw new BusinessException("题目答案配置缺失");
        }
        for (String answer : userAnswers) {
            if (!validKeys.contains(answer)) {
                throw new BusinessException("参数错误：answers 包含非法选项");
            }
        }
        boolean correct = isAnswerCorrect(userAnswers, correctAnswers);
        long timeCostMs = normalizeTimeCostMs(request.getTimeCostMs());

        // 先写判题记录：唯一键冲突时整段提前返回，绝不执行错题副作用
        Long existed = mistakeMapper.countByUserAndQuestion(userId, questionId);
        boolean inMistakesBefore = existed != null && existed > 0;
        boolean autoAddedToMistakes = !correct && !inMistakesBefore;
        boolean autoRemovedFromMistakes = correct && inMistakesBefore;

        List<String> snapshotCorrect = new ArrayList<>(correctAnswers);
        Collections.sort(snapshotCorrect);
        int inserted;
        try {
            // 不使用 ON DUPLICATE KEY：影响行数受驱动 CLIENT_FOUND_ROWS 影响，
            // 无法可靠区分「首次插入」与「唯一键冲突」，这里以明确的冲突分支为准
            inserted = practiceMapper.insertPracticeRecord(
                    userId,
                    question.getModuleId(),
                    questionId,
                    attemptId,
                    answersText,
                    correct ? 1 : 0,
                    timeCostMs,
                    LocalDateTime.now(),
                    String.join(",", snapshotCorrect),
                    autoAddedToMistakes ? 1 : 0,
                    autoRemovedFromMistakes ? 1 : 0,
                    question.getAnalysis() == null ? "" : question.getAnalysis(), question.getTags(), mode
            );
        } catch (DuplicateKeyException ex) {
            // 并发重复提交命中唯一键：当前读（加锁）取已提交结果，避免快照读看不到竞争方的行
            Map<String, Object> existing = attemptId == null
                    ? null
                    : practiceMapper.selectByUserAndAttemptIdForUpdate(userId, attemptId);
            if (existing == null) {
                throw new BusinessException(409, "提交冲突，请刷新后重试");
            }
            return replayStoredAttempt(userId, questionId, answersText, existing, question,
                    correctAnswers, mode, attemptId);
        }
        if (inserted != 1) {
            throw new BusinessException(500, "服务器内部错误");
        }

        // 判题与错题状态在同一事务内落库，任一失败整体回滚
        if (correct) {
            mistakeMapper.deleteByUserAndQuestion(userId, questionId);
        } else {
            mistakeMapper.upsert(userId, questionId);
            // 再次答错视为重新打开：已掌握/复习中回落到未掌握
            mistakeStudyMapper.resetMastery(userId, questionId);
        }
        if ("mistake".equals(mode)) {
            markMistakeReview(userId);
        }

        invalidateMistakeCacheAfterCommit(userId);
        // 13-A：作答改变本周题量与正确率，首页摘要缓存必须在提交后失效
        DashboardCacheSupport.invalidateAfterCommit(stringRedisTemplate, userId);

        return buildSubmitResponse(userId, question, correctAnswers, mode, correct,
                autoAddedToMistakes, autoRemovedFromMistakes, attemptId);
    }

    /**
     * 回放已提交的作答（11-B / B03）：以库中快照为准，不用当前题目配置重算。
     */
    private PracticeSubmitAnswerResponse replayStoredAttempt(Long userId, Long questionId,
                                                             String answersText,
                                                             Map<String, Object> existing,
                                                             Question question,
                                                             List<String> currentCorrectAnswers,
                                                             String mode, String attemptId) {
        Long storedQuestionId = ServiceUtils.toLongOrNull(existing.get("questionId"));
        if (existing.get("modeSnapshot") != null && !mode.equals(existing.get("modeSnapshot"))) {
            throw new BusinessException(409, "同一提交标识不能用于不同练习模式");
        }
        if (!questionId.equals(storedQuestionId) || !answersText.equals(asString(existing.get("answers")))) {
            throw new BusinessException(409, "同一提交标识已用于其他作答内容，请刷新后重新作答");
        }
        boolean storedCorrect = ServiceUtils.toIntOrDefault(existing.get("isCorrect"), 0) == 1;
        // 题目被判题后可能被编辑：优先使用提交时的正确答案快照
        List<String> snapshotAnswers = ServiceUtils.splitAnswers(asString(existing.get("correctAnswers")));
        String analysisSnapshot = asString(existing.get("analysisSnapshot"));
        String tagsSnapshot = asString(existing.get("tagsSnapshot"));
        // 旧记录没有快照列：降级到当前题目数据，并标记快照不可用，
        // 避免把「当前题目解析」当成「作答当时的结论」返回（P1）
        List<String> correctAnswers = new ArrayList<>(snapshotAnswers);
        if (correctAnswers.isEmpty()) {
            correctAnswers = (currentCorrectAnswers == null || currentCorrectAnswers.isEmpty())
                    ? listCorrectAnswers(questionId)
                    : new ArrayList<>(currentCorrectAnswers);
        }
        boolean snapshotAvailable = !snapshotAnswers.isEmpty();
        Integer snapshotAdded = ServiceUtils.toIntegerOrNull(existing.get("autoAddedMistake"));
        Integer snapshotRemoved = ServiceUtils.toIntegerOrNull(existing.get("autoRemovedMistake"));
        boolean autoAdded;
        boolean autoRemoved;
        if (snapshotAdded != null || snapshotRemoved != null) {
            autoAdded = snapshotAdded != null && snapshotAdded == 1;
            autoRemoved = snapshotRemoved != null && snapshotRemoved == 1;
        } else {
            // 旧记录没有快照：按当前是否仍在错题本给出真实状态
            Long mistakeCount = mistakeMapper.countByUserAndQuestion(userId, questionId);
            boolean inMistakes = mistakeCount != null && mistakeCount > 0;
            autoAdded = !storedCorrect && inMistakes;
            autoRemoved = storedCorrect && !inMistakes;
        }
        PracticeSubmitAnswerResponse replay = buildSubmitResponse(userId, question, correctAnswers, mode,
                storedCorrect, autoAdded, autoRemoved, attemptId);
        // 解析与标签按快照逐项覆盖；缺列时保留 buildSubmitResponse 里的当前题目内容
        if (analysisSnapshot != null && !analysisSnapshot.isBlank()) {
            replay.setExplanations(ServiceUtils.splitExplanations(analysisSnapshot));
        }
        if (tagsSnapshot != null && !tagsSnapshot.isBlank()) {
            replay.setTags(ServiceUtils.splitTags(tagsSnapshot));
        }
        replay.setSnapshotAvailable(snapshotAvailable);
        return replay;
    }

    /** 当前题目的正确选项：旧作答记录没有判题快照时的降级来源。 */
    private List<String> listCorrectAnswers(Long questionId) {
        List<String> answers = new ArrayList<>();
        for (QuestionOption option : listOptions(questionId)) {
            if (option.getOptionKey() != null && option.getIsCorrect() != null && option.getIsCorrect() == 1) {
                answers.add(option.getOptionKey().trim().toUpperCase(Locale.ROOT));
            }
        }
        Collections.sort(answers);
        return answers;
    }

    private PracticeSubmitAnswerResponse buildSubmitResponse(Long userId, Question question,
                                                             List<String> correctAnswers, String mode,
                                                             boolean correct, boolean autoAddedToMistakes,
                                                             boolean autoRemovedFromMistakes, String attemptId) {
        List<Question> candidates = listCandidatesByMode(userId, question.getModuleId(), mode);
        Set<Long> doneIdSet = listDoneIdSetByMode(userId, question.getModuleId(), candidates, mode);
        doneIdSet.add(question.getId());
        boolean hasNext = hasNextQuestion(candidates, doneIdSet);
        PracticeSubmitAnswerResponse response = new PracticeSubmitAnswerResponse();
        response.setCorrect(correct);
        List<String> sortedCorrect = new ArrayList<>(correctAnswers);
        Collections.sort(sortedCorrect);
        response.setCorrectAnswers(sortedCorrect);
        response.setExplanations(ServiceUtils.splitExplanations(question.getAnalysis()));
        response.setTags(ServiceUtils.splitTags(question.getTags()));
        response.setAutoAddedToMistakes(autoAddedToMistakes);
        response.setAutoRemovedFromMistakes(autoRemovedFromMistakes);
        response.setHasNext(hasNext);
        response.setFinished(!hasNext);
        response.setAttemptId(attemptId);
        // 新提交本身就带完整判题信息；回放路径会在缺快照时覆盖为 false
        response.setSnapshotAvailable(true);
        return response;
    }

    public PracticeAddMistakeResponse addMistake(Long userId, Long questionId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (questionId == null || questionId <= 0) {
            throw new BusinessException("参数错误：questionId 非法");
        }
        Question question = questionMapper.selectById(questionId);
        if (question == null || question.getStatus() == null || question.getStatus() != 0
                || !isAnswerableType(question.getType())) {
            throw new BusinessException("题目不存在");
        }
        QuestionModule module = question.getModuleId() == null ? null : questionModuleMapper.selectById(question.getModuleId());
        if (module == null || module.getStatus() == null || module.getStatus() != 0) {
            throw new BusinessException("题目不存在");
        }
        // 与作答同一写入口：先落库，再让缓存失效，由读路径按库重建
        mistakeMapper.upsert(userId, questionId);
        invalidateMistakeCache(userId);
        Long count = mistakeMapper.countByUser(userId);
        PracticeAddMistakeResponse response = new PracticeAddMistakeResponse();
        response.setAdded(true);
        response.setMistakeCount(ServiceUtils.safeInt(count));
        return response;
    }

    // ── 12-C 收藏 ──

    public PracticeFavoriteListResponse listFavorites(Long userId, Long moduleId, Integer page, Integer size) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        int normalizedPage = ServiceUtils.pageOrDefault(page);
        int normalizedSize = ServiceUtils.pageSizeOrDefault(size);
        if (moduleId != null && moduleId <= 0) {
            throw new BusinessException("参数错误：moduleId 非法");
        }
        PracticeFavoriteListResponse response = new PracticeFavoriteListResponse();
        response.setPage(normalizedPage);
        response.setSize(normalizedSize);
        int total = questionFavoriteMapper.countFavorites(userId, moduleId);
        response.setTotal(total);
        if (total == 0) {
            response.setList(List.of());
            return response;
        }
        int offset = (normalizedPage - 1) * normalizedSize;
        List<Map<String, Object>> rows = questionFavoriteMapper.listFavoritesPaged(userId, moduleId, offset, normalizedSize);
        List<PracticeFavoriteListResponse.Item> list = new ArrayList<>();
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                PracticeFavoriteListResponse.Item item = new PracticeFavoriteListResponse.Item();
                item.setQuestionId(ServiceUtils.toLongOrNull(row.get("questionId")));
                item.setModuleId(ServiceUtils.toLongOrNull(row.get("moduleId")));
                item.setModuleName(asString(row.get("moduleName")));
                Integer type = ServiceUtils.toIntegerOrNull(row.get("type"));
                item.setType(type);
                item.setTypeText(toTypeText(type));
                Integer difficulty = ServiceUtils.toIntegerOrNull(row.get("difficulty"));
                item.setDifficulty(difficulty);
                item.setDifficultyText(toDifficultyText(difficulty));
                item.setStem(asString(row.get("stem")));
                item.setAvailable(ServiceUtils.toIntOrDefault(row.get("available"), 0) == 1);
                LocalDateTime favoritedAt = ServiceUtils.toLocalDateTime(row.get("favoritedAt"));
                item.setFavoritedAt(favoritedAt == null ? null : favoritedAt.toString());
                list.add(item);
            }
        }
        response.setList(list);
        return response;
    }

    public PracticeFavoriteResponse addFavorite(Long userId, Long questionId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (questionId == null || questionId <= 0) {
            throw new BusinessException("参数错误：questionId 非法");
        }
        Question question = questionMapper.selectById(questionId);
        if (question == null || question.getStatus() == null || question.getStatus() != 0
                || !isAnswerableType(question.getType())) {
            throw new BusinessException(404, "该题目不存在或已下架");
        }
        QuestionModule module = question.getModuleId() == null ? null : questionModuleMapper.selectById(question.getModuleId());
        if (module == null || module.getStatus() == null || module.getStatus() != 0) {
            throw new BusinessException(404, "该题目不存在或已下架");
        }
        questionFavoriteMapper.insertIgnore(userId, questionId);
        return buildFavoriteResponse(userId, questionId);
    }

    public PracticeFavoriteResponse removeFavorite(Long userId, Long questionId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (questionId == null || questionId <= 0) {
            throw new BusinessException("参数错误：questionId 非法");
        }
        questionFavoriteMapper.deleteByUserAndQuestion(userId, questionId);
        PracticeFavoriteResponse response = buildFavoriteResponse(userId, questionId);
        response.setFavorited(false);
        return response;
    }

    private PracticeFavoriteResponse buildFavoriteResponse(Long userId, Long questionId) {
        PracticeFavoriteResponse response = new PracticeFavoriteResponse();
        response.setQuestionId(questionId);
        response.setFavorited(true);
        Long total = questionFavoriteMapper.countByUser(userId);
        response.setFavoriteCount(ServiceUtils.safeInt(total == null ? 0L : total));
        return response;
    }

    // ── 12-E 作答历史 ──

    public PracticeHistoryResponse listQuestionHistory(Long userId, Long questionId, Integer page, Integer size) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (questionId == null || questionId <= 0) {
            throw new BusinessException("参数错误：questionId 非法");
        }
        int normalizedPage = ServiceUtils.pageOrDefault(page);
        int normalizedSize = ServiceUtils.pageSizeOrDefault(size);
        PracticeHistoryResponse response = new PracticeHistoryResponse();
        response.setQuestionId(questionId);
        response.setPage(normalizedPage);
        response.setSize(normalizedSize);
        int total = practiceMapper.countPracticeHistory(userId, questionId);
        response.setTotal(total);
        if (total == 0) {
            response.setList(List.of());
            return response;
        }
        int offset = (normalizedPage - 1) * normalizedSize;
        List<Map<String, Object>> rows = practiceMapper.listPracticeHistoryPaged(userId, questionId, offset, normalizedSize);
        List<PracticeHistoryResponse.Item> list = new ArrayList<>();
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                PracticeHistoryResponse.Item item = new PracticeHistoryResponse.Item();
                item.setRecordId(ServiceUtils.toLongOrNull(row.get("id")));
                item.setAnswers(ServiceUtils.splitAnswers(asString(row.get("answers"))));
                item.setCorrect(ServiceUtils.toIntOrDefault(row.get("isCorrect"), 0) == 1);
                // 旧记录没有用时，返回 null 由前端显示“未知”，不按 0 计
                item.setTimeCostMs(ServiceUtils.toLongOrNull(row.get("timeCostMs")));
                LocalDateTime answeredAt = ServiceUtils.toLocalDateTime(row.get("answeredAt"));
                item.setAnsweredAt(answeredAt == null ? null : answeredAt.toString());
                list.add(item);
            }
        }
        response.setList(list);
        return response;
    }

    // ── 12-A 知识点 ──

    /** 知识点筛选字典：传 moduleId 时只返回该模块可用的项。 */
    public List<PracticeQuestionPageResponse.PointItem> listKnowledgePoints(Long userId, Long moduleId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        List<PracticeQuestionPageResponse.PointItem> result = new ArrayList<>();
        if (moduleId != null) {
            if (moduleId <= 0) {
                throw new BusinessException("参数错误：moduleId 非法");
            }
            List<Map<String, Object>> rows = knowledgePointMapper.listPointsByModuleId(moduleId);
            if (rows != null) {
                for (Map<String, Object> row : rows) {
                    PracticeQuestionPageResponse.PointItem item = new PracticeQuestionPageResponse.PointItem();
                    item.setId(ServiceUtils.toLongOrNull(row.get("pointId")));
                    item.setName(asString(row.get("pointName")));
                    result.add(item);
                }
            }
            return result;
        }
        List<KnowledgePoint> points = knowledgePointMapper.listEnabled();
        if (points != null) {
            for (KnowledgePoint point : points) {
                PracticeQuestionPageResponse.PointItem item = new PracticeQuestionPageResponse.PointItem();
                item.setId(point.getId());
                item.setName(point.getName());
                result.add(item);
            }
        }
        return result;
    }

    private Map<Long, List<PracticeQuestionPageResponse.PointItem>> listPointMap(List<Long> questionIds) {
        Map<Long, List<PracticeQuestionPageResponse.PointItem>> map = new HashMap<>();
        if (questionIds == null || questionIds.isEmpty()) {
            return map;
        }
        List<Map<String, Object>> rows = knowledgePointMapper.listPointsByQuestionIds(questionIds);
        if (rows == null || rows.isEmpty()) {
            return map;
        }
        for (Map<String, Object> row : rows) {
            Long questionId = ServiceUtils.toLongOrNull(row.get("questionId"));
            Long pointId = ServiceUtils.toLongOrNull(row.get("pointId"));
            String pointName = asString(row.get("pointName"));
            if (questionId == null || pointId == null) {
                continue;
            }
            PracticeQuestionPageResponse.PointItem item = new PracticeQuestionPageResponse.PointItem();
            item.setId(pointId);
            item.setName(pointName);
            map.computeIfAbsent(questionId, key -> new ArrayList<>()).add(item);
        }
        return map;
    }

    private Set<Long> listFavoritedIdSet(Long userId, List<Long> questionIds) {
        if (questionIds == null || questionIds.isEmpty()) {
            return Set.of();
        }
        List<Long> ids = questionFavoriteMapper.listFavoritedQuestionIds(userId, questionIds);
        return ids == null ? Set.of() : new HashSet<>(ids);
    }

    // ── 内部方法 ──

    private boolean isAnswerableType(Integer type) {
        if (type == null) {
            return false;
        }
        for (int value : ANSWERABLE_TYPES) {
            if (value == type) {
                return true;
            }
        }
        return false;
    }

    private String normalizeAttemptId(String attemptId) {
        if (attemptId == null) {
            return null;
        }
        String value = attemptId.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (value.length() > 64) {
            throw new BusinessException("参数错误：attemptId 长度不能超过 64");
        }
        return value;
    }

    private void markMistakeReview(Long userId) {
        try {
            String reviewKey = "user:mistakes:review:" + userId + ":" + LocalDate.now();
            stringRedisTemplate.opsForValue().set(reviewKey, "1", Duration.ofDays(30));
        } catch (Exception ex) {
            log.warn("Failed to mark mistake review. userId={}", userId, ex);
        }
    }

    /**
     * 事务提交后使错题读缓存失效（B01）。
     *
     * <p>不再增量 SADD/SREM：缓存过期后首次答错只会写入新题，集合非空就不会回源，
     * 旧错题会从列表消失。改为整体失效，由读路径按 MySQL 完整重建。</p>
     */
    private void invalidateMistakeCacheAfterCommit(Long userId) {
        Runnable task = () -> invalidateMistakeCache(userId);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    private void invalidateMistakeCache(Long userId) {
        try {
            stringRedisTemplate.delete(MISTAKE_SET_KEY_PREFIX + userId);
        } catch (Exception ignored) {
            // 缓存不可用时保持现状，读路径会回源数据库
        }
    }

    private List<QuestionOption> listOptions(Long questionId) {
        List<QuestionOption> options = questionOptionMapper.selectList(new LambdaQueryWrapper<QuestionOption>()
                .eq(QuestionOption::getQuestionId, questionId)
                .orderByAsc(QuestionOption::getSort)
                .orderByAsc(QuestionOption::getId));
        return options == null ? List.of() : options;
    }

    private String normalizeCategory(String category, List<Category> allCategories) {
        if (category == null || category.isBlank()) {
            return "all";
        }
        String value = category.trim().toLowerCase(Locale.ROOT);
        if ("all".equals(value)) {
            return "all";
        }
        for (Category c : allCategories) {
            if (value.equals(c.getCode())) {
                return value;
            }
        }
        throw new BusinessException("参数错误：category 不支持该分类");
    }

    private String normalizeMode(String mode) {
        if (mode == null || mode.isBlank()) {
            return "normal";
        }
        String value = mode.trim().toLowerCase(Locale.ROOT);
        if (!"normal".equals(value) && !"mistake".equals(value)) {
            throw new BusinessException("参数错误：mode 仅支持 normal/mistake");
        }
        return value;
    }

    private Set<Long> listDoneIdSet(Long userId, Long moduleId) {
        List<Long> doneIds = practiceMapper.listDoneQuestionIdsByUserAndModule(userId, moduleId);
        return doneIds == null ? new HashSet<>() : new HashSet<>(doneIds);
    }

    private List<PracticeModuleListResponse.DirectionItem> buildDirections(List<Direction> allDirections, String activeDirectionCode) {
        List<PracticeModuleListResponse.DirectionItem> directions = new ArrayList<>();
        for (Direction d : allDirections) {
            PracticeModuleListResponse.DirectionItem item = new PracticeModuleListResponse.DirectionItem();
            item.setId(d.getId());
            item.setCode(d.getCode());
            item.setName(d.getName());
            item.setActive(d.getCode().equals(activeDirectionCode));
            directions.add(item);
        }
        return directions;
    }

    private List<PracticeModuleListResponse.CategoryItem> buildCategories(List<Category> allCategories, String activeCategory) {
        List<PracticeModuleListResponse.CategoryItem> categories = new ArrayList<>();
        categories.add(buildCategory(null, "all", "全部分类", activeCategory));
        for (Category c : allCategories) {
            categories.add(buildCategory(c.getDirectionId(), c.getCode(), c.getName(), activeCategory));
        }
        return categories;
    }

    private PracticeModuleListResponse.CategoryItem buildCategory(Long directionId, String code, String name, String activeCategory) {
        PracticeModuleListResponse.CategoryItem item = new PracticeModuleListResponse.CategoryItem();
        item.setDirectionId(directionId);
        item.setCode(code);
        item.setName(name);
        item.setActive(code.equals(activeCategory));
        return item;
    }

    private List<PracticeModuleListResponse.ModuleItem> buildModuleItems(List<QuestionModule> modules, Long userId, String category, Map<Long, String> categoryCodeMap) {
        List<PracticeModuleListResponse.ModuleItem> list = new ArrayList<>();
        if (modules == null || modules.isEmpty()) {
            return list;
        }
        List<Long> moduleIds = new ArrayList<>();
        for (QuestionModule module : modules) {
            if (module != null && module.getId() != null) {
                moduleIds.add(module.getId());
            }
        }
        Map<Long, Integer> totalMap = toCountMap(practiceMapper.countAvailableQuestionByModuleIds(moduleIds));
        Map<Long, Integer> doneMap = toCountMap(practiceMapper.countDoneQuestionByUserAndModuleIds(userId, moduleIds));
        Map<Long, List<Integer>> typeMap = toTypeMap(practiceMapper.listQuestionTypeRowsByModuleIds(moduleIds));
        for (QuestionModule module : modules) {
            String categoryCode = resolveCategoryCode(module, categoryCodeMap);
            if (!"all".equals(category) && !category.equals(categoryCode)) {
                continue;
            }
            int total = totalMap.getOrDefault(module.getId(), 0);
            int done = doneMap.getOrDefault(module.getId(), 0);
            int percent = calcProgressPercent(done, total);
            PracticeModuleListResponse.ModuleItem item = new PracticeModuleListResponse.ModuleItem();
            item.setId(module.getId());
            item.setCategoryCode(categoryCode);
            item.setCategoryName(module.getCategoryName());
            item.setName(module.getName());
            item.setDescription(module.getDescription());
            item.setQuestionTypes(toQuestionTypes(typeMap.get(module.getId())));
            item.setTotalQuestionCount(total);
            item.setDoneQuestionCount(done);
            item.setProgressPercent(percent);
            item.setCtaType(buildCtaType(done, total));
            item.setCtaText(buildCtaText(done, total));
            list.add(item);
        }
        return list;
    }

    private Map<Long, Integer> toCountMap(List<Map<String, Object>> rows) {
        Map<Long, Integer> map = new HashMap<>();
        if (rows == null || rows.isEmpty()) {
            return map;
        }
        for (Map<String, Object> row : rows) {
            if (row == null) {
                continue;
            }
            Long moduleId = ServiceUtils.toLongOrNull(row.get("moduleId"));
            Integer total = ServiceUtils.toIntegerOrNull(row.get("total"));
            if (moduleId != null && total != null) {
                map.put(moduleId, total);
            }
        }
        return map;
    }

    private Map<Long, List<Integer>> toTypeMap(List<Map<String, Object>> rows) {
        Map<Long, List<Integer>> map = new HashMap<>();
        if (rows == null || rows.isEmpty()) {
            return map;
        }
        for (Map<String, Object> row : rows) {
            if (row == null) {
                continue;
            }
            Long moduleId = ServiceUtils.toLongOrNull(row.get("moduleId"));
            Integer type = ServiceUtils.toIntegerOrNull(row.get("type"));
            if (moduleId == null || type == null) {
                continue;
            }
            map.computeIfAbsent(moduleId, k -> new ArrayList<>()).add(type);
        }
        return map;
    }

    private List<Question> listCandidatesByMode(Long userId, Long moduleId, String mode) {
        if (!"mistake".equals(mode)) {
            QuestionModule module = questionModuleMapper.selectById(moduleId);
            if (module == null || module.getStatus() == null || module.getStatus() != 0) {
                throw new BusinessException("模块不存在");
            }
            List<Question> normalQuestions = questionMapper.selectList(new LambdaQueryWrapper<Question>()
                    .eq(Question::getModuleId, moduleId)
                    .eq(Question::getStatus, 0)
                    .in(Question::getType, 1, 2, 3)
                    .orderByAsc(Question::getId));
            if (normalQuestions == null || normalQuestions.isEmpty()) {
                throw new BusinessException("当前模块暂无题目");
            }
            return normalQuestions;
        }
        Set<Long> mistakeIds = listMistakeIdSet(userId);
        if (mistakeIds.isEmpty()) {
            return List.of();
        }
        return questionMapper.selectList(new LambdaQueryWrapper<Question>()
                .in(Question::getId, mistakeIds)
                .eq(Question::getStatus, 0)
                .in(Question::getType, 1, 2, 3)
                .apply("EXISTS (SELECT 1 FROM im_question_module m WHERE m.id = im_question.module_id AND m.status = 0)")
                .orderByAsc(Question::getId));
    }

    /**
     * 活动错题 ID：Redis 为读缓存，缺失时回源 MySQL 并重建，保证清空缓存后与库一致。
     */
    private Set<Long> listMistakeIdSet(Long userId) {
        String key = MISTAKE_SET_KEY_PREFIX + userId;
        Set<String> members = null;
        try {
            members = stringRedisTemplate.opsForSet().members(key);
        } catch (Exception ex) {
            // 读缓存异常直接回源 MySQL，不让缓存故障扩大为接口失败
            log.warn("Failed to read mistake cache, fallback to DB. userId={}", userId, ex);
        }
        Set<Long> mistakeIds = new HashSet<>();
        if (members != null && !members.isEmpty()) {
            for (String member : members) {
                Long id = parsePositiveId(member);
                if (id != null) {
                    mistakeIds.add(id);
                }
            }
        }
        List<Long> dbIds = mistakeMapper.selectQuestionIdsByUserId(userId);
        if (dbIds == null || dbIds.isEmpty()) {
            if (!mistakeIds.isEmpty()) {
                invalidateMistakeCache(userId);
            }
            return Set.of();
        }
        if (mistakeIds.equals(new HashSet<>(dbIds))) return mistakeIds;
        if (!mistakeIds.isEmpty()) invalidateMistakeCache(userId);
        mistakeIds.clear();
        for (Long id : dbIds) {
            if (id != null && id > 0) mistakeIds.add(id);
        }
        try {
            if (!mistakeIds.isEmpty()) {
                stringRedisTemplate.opsForSet().add(key, dbIds.stream().map(String::valueOf).toArray(String[]::new));
                stringRedisTemplate.expire(key, Duration.ofDays(30));
            }
        } catch (Exception ex) {
            log.warn("Failed to rebuild mistake cache. userId={}", userId, ex);
            invalidateMistakeCache(userId);
        }
        return mistakeIds;
    }

    private Long parsePositiveId(String value) {
        if (value == null) {
            return null;
        }
        try {
            long id = Long.parseLong(value.trim());
            return id > 0 ? id : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private Set<Long> listDoneIdSetByMode(Long userId, Long moduleId, List<Question> candidates, String mode) {
        if (!"mistake".equals(mode)) {
            return listDoneIdSet(userId, moduleId);
        }
        if (candidates == null || candidates.isEmpty()) {
            return new HashSet<>();
        }
        List<Long> questionIds = new ArrayList<>();
        for (Question candidate : candidates) {
            if (candidate.getId() != null) {
                questionIds.add(candidate.getId());
            }
        }
        if (questionIds.isEmpty()) {
            return new HashSet<>();
        }
        List<Long> doneIds = practiceMapper.listDoneQuestionIdsByUserAndQuestionIds(userId, questionIds);
        return doneIds == null ? new HashSet<>() : new HashSet<>(doneIds);
    }

    private int findNextQuestionIndex(List<Question> questions, Set<Long> doneIdSet) {
        if (doneIdSet == null || doneIdSet.isEmpty()) {
            return 0;
        }
        for (int i = 0; i < questions.size(); i++) {
            Long questionId = questions.get(i).getId();
            if (questionId == null || !doneIdSet.contains(questionId)) {
                return i;
            }
        }
        return 0;
    }

    private int findPrevQuestionIndex(List<Question> questions, Set<Long> doneIdSet, int nextIndex) {
        if (questions == null || questions.isEmpty()) {
            return 0;
        }
        if (nextIndex > 0) {
            return nextIndex - 1;
        }
        if (doneIdSet == null || doneIdSet.isEmpty()) {
            return 0;
        }
        boolean allDone = true;
        for (Question question : questions) {
            if (question.getId() == null || !doneIdSet.contains(question.getId())) {
                allDone = false;
                break;
            }
        }
        if (allDone) {
            return questions.size() - 1;
        }
        return 0;
    }

    private PracticeNextQuestionResponse buildPracticeQuestionResponse(Long userId, List<Question> candidates, int index, String mode) {
        Question current = candidates.get(index);
        QuestionModule module = current.getModuleId() == null ? null : questionModuleMapper.selectById(current.getModuleId());
        List<QuestionOption> optionEntities = listOptions(current.getId());
        PracticeNextQuestionResponse response = new PracticeNextQuestionResponse();
        response.setQuestionId(current.getId());
        response.setModuleId(current.getModuleId());
        response.setModuleName(module == null ? null : module.getName());
        response.setMode(mode);
        response.setType(current.getType());
        response.setTypeText(toTypeText(current.getType()));
        response.setDifficulty(current.getDifficulty());
        response.setDifficultyText(toDifficultyText(current.getDifficulty()));
        response.setStem(current.getStem());
        response.setOptions(toOptionItems(optionEntities));
        int progressCurrent = index + 1;
        int progressTotal = candidates.size();
        response.setProgressCurrent(progressCurrent);
        response.setProgressTotal(progressTotal);
        response.setProgressPercent(progressTotal <= 0 ? 0 : (int) Math.floor(progressCurrent * 100D / progressTotal));
        response.setHasPrev(progressCurrent > 1);
        response.setHasNext(progressCurrent < progressTotal);
        Long favoriteCount = questionFavoriteMapper.countByUserAndQuestion(userId, current.getId());
        response.setFavorited(favoriteCount != null && favoriteCount > 0);
        response.setPoints(listPointMap(List.of(current.getId())).getOrDefault(current.getId(), List.of()));
        return response;
    }

    private List<PracticeNextQuestionResponse.OptionItem> toOptionItems(List<QuestionOption> options) {
        List<PracticeNextQuestionResponse.OptionItem> list = new ArrayList<>();
        if (options == null || options.isEmpty()) {
            return list;
        }
        for (QuestionOption option : options) {
            PracticeNextQuestionResponse.OptionItem item = new PracticeNextQuestionResponse.OptionItem();
            item.setKey(option.getOptionKey());
            item.setText(option.getOptionText());
            list.add(item);
        }
        return list;
    }

    private Set<String> normalizeAnswerKeys(List<String> answers) {
        Set<String> set = new HashSet<>();
        if (answers == null || answers.isEmpty()) {
            return set;
        }
        for (String answer : answers) {
            if (answer == null) {
                continue;
            }
            String value = answer.trim().toUpperCase(Locale.ROOT);
            if (!value.isEmpty()) {
                set.add(value);
            }
        }
        return set;
    }

    private boolean isAnswerCorrect(Set<String> userAnswers, List<String> correctAnswers) {
        if (userAnswers == null || correctAnswers == null) {
            return false;
        }
        if (userAnswers.size() != correctAnswers.size()) {
            return false;
        }
        for (String answer : correctAnswers) {
            if (!userAnswers.contains(answer)) {
                return false;
            }
        }
        return true;
    }

    private String joinAnswers(Set<String> answers) {
        if (answers == null || answers.isEmpty()) {
            return null;
        }
        List<String> list = new ArrayList<>(answers);
        Collections.sort(list);
        return String.join(",", list);
    }

    private long normalizeTimeCostMs(Long timeCostMs) {
        if (timeCostMs == null || timeCostMs <= 0) {
            return 0L;
        }
        long max = 2L * 60 * 60 * 1000;
        if (timeCostMs > max) {
            return max;
        }
        return timeCostMs;
    }

    private boolean hasNextQuestion(List<Question> candidates, Set<Long> doneIdSet) {
        if (candidates == null || candidates.isEmpty()) {
            return false;
        }
        for (Question question : candidates) {
            if (question.getId() == null || !doneIdSet.contains(question.getId())) {
                return true;
            }
        }
        return false;
    }

    private String toTypeText(Integer type) {
        if (type == null) {
            return null;
        }
        if (type == 1) {
            return "单选题";
        }
        if (type == 2) {
            return "多选题";
        }
        if (type == 3) {
            return "判断题";
        }
        return null;
    }

    private String toDifficultyText(Integer difficulty) {
        if (difficulty == null) {
            return null;
        }
        if (difficulty == 1) {
            return "简单";
        }
        if (difficulty == 2) {
            return "中等";
        }
        if (difficulty == 3) {
            return "困难";
        }
        return null;
    }

    private PracticeModuleListResponse.MistakeEntry buildMistakeEntry(Long userId) {
        Long total = mistakeMapper.countByUser(userId);
        long count = total == null ? 0L : total;
        PracticeModuleListResponse.MistakeEntry entry = new PracticeModuleListResponse.MistakeEntry();
        entry.setMistakeCount(ServiceUtils.safeInt(count));
        entry.setEnabled(count > 0);
        entry.setButtonText(count > 0 ? "进入错题重练" : "暂无错题");
        return entry;
    }

    private String resolveCategoryCode(QuestionModule module, Map<Long, String> categoryCodeMap) {
        if (module.getCategoryId() != null && categoryCodeMap.containsKey(module.getCategoryId())) {
            return categoryCodeMap.get(module.getCategoryId());
        }
        // 降级兜底：旧数据没有 category_id，用关键词匹配
        return toCategoryCode(module.getCategoryName(), module.getName());
    }

    private String toCategoryCode(String categoryName, String moduleName) {
        String text = ((categoryName == null ? "" : categoryName) + " " + (moduleName == null ? "" : moduleName))
                .toLowerCase(Locale.ROOT);
        if (text.contains("前端") || text.contains("javascript") || text.contains("vue") || text.contains("react")) {
            return "frontend";
        }
        if (text.contains("算法") || text.contains("leetcode")) {
            return "algorithm";
        }
        return "backend";
    }

    private List<String> toQuestionTypes(List<Integer> types) {
        List<String> result = new ArrayList<>();
        if (types == null || types.isEmpty()) {
            return result;
        }
        for (Integer type : types) {
            if (type == null) {
                continue;
            }
            if (type == 1) {
                result.add("单选");
            } else if (type == 2) {
                result.add("多选");
            } else if (type == 3) {
                result.add("判断");
            }
        }
        return result;
    }

    private int calcProgressPercent(int done, int total) {
        if (total <= 0 || done <= 0) {
            return 0;
        }
        if (done >= total) {
            return 100;
        }
        return (int) Math.floor(done * 100D / total);
    }

    private String buildCtaType(int done, int total) {
        if (done <= 0) {
            return "START";
        }
        if (total > 0 && done >= total) {
            return "RESTART";
        }
        return "CONTINUE";
    }

    private String buildCtaText(int done, int total) {
        if (done <= 0) {
            return "开始练习";
        }
        if (total > 0 && done >= total) {
            return "重新练习";
        }
        return "继续练习";
    }

    private String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
