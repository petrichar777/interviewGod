package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import com.interviewmaster.backend.mapper.QuestionOptionMapper;
import com.interviewmaster.backend.model.dto.request.MistakeStudyRequest;
import com.interviewmaster.backend.model.dto.request.PracticeSubmitAnswerRequest;
import com.interviewmaster.backend.model.dto.response.PracticeFavoriteListResponse;
import com.interviewmaster.backend.model.dto.response.PracticeFavoriteResponse;
import com.interviewmaster.backend.model.dto.response.PracticeHistoryResponse;
import com.interviewmaster.backend.model.dto.response.PracticeSubmitAnswerResponse;
import com.interviewmaster.backend.model.entity.MistakeStudy;
import com.interviewmaster.backend.model.entity.Question;
import com.interviewmaster.backend.model.entity.QuestionModule;
import com.interviewmaster.backend.model.entity.QuestionOption;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/**
 * 11-B 提交幂等、12-C 收藏、12-D 学习档案、12-E 作答历史的最小回归。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("V1.1 11-B 与 V1.2 题库改动")
class PracticeV12ApiTest {

    @Mock
    private QuestionModuleMapper questionModuleMapper;
    @Mock
    private QuestionMapper questionMapper;
    @Mock
    private QuestionOptionMapper questionOptionMapper;
    @Mock
    private PracticeMapper practiceMapper;
    @Mock
    private MistakeMapper mistakeMapper;
    @Mock
    private CategoryMapper categoryMapper;
    @Mock
    private DirectionMapper directionMapper;
    @Mock
    private KnowledgePointMapper knowledgePointMapper;
    @Mock
    private QuestionFavoriteMapper questionFavoriteMapper;
    @Mock
    private MistakeStudyMapper mistakeStudyMapper;
    @Mock
    private StringRedisTemplate stringRedisTemplate;
    @Mock
    private SetOperations<String, String> setOperations;
    @Mock
    private ValueOperations<String, String> valueOperations;

    private PracticeService practiceService;
    private MistakeService mistakeService;

    @BeforeEach
    void setUp() {
        lenient().when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        lenient().when(stringRedisTemplate.opsForSet()).thenReturn(setOperations);
        practiceService = new PracticeService(questionModuleMapper, questionMapper, questionOptionMapper,
                practiceMapper, mistakeMapper, mistakeStudyMapper, categoryMapper, directionMapper,
                knowledgePointMapper, questionFavoriteMapper, stringRedisTemplate);
        mistakeService = new MistakeService(stringRedisTemplate, questionMapper, questionModuleMapper,
                questionOptionMapper, practiceMapper, mistakeMapper, mistakeStudyMapper,
                knowledgePointMapper);
    }

    @Test
    void tagSyncReplacesOldLinksAndIgnoresAmbiguousSeparators() {
        var sync = new KnowledgePointSyncService(knowledgePointMapper);
        var point = new com.interviewmaster.backend.model.entity.KnowledgePoint();
        point.setId(2L);
        when(knowledgePointMapper.selectByScopeAndNormalized(0L, "b")).thenReturn(point);
        when(knowledgePointMapper.listPointIdsByQuestionId(12L)).thenReturn(List.of(1L), List.of(2L), List.of(2L));
        assertEquals(1, sync.syncQuestionPoints(12L, "B，b," + "x".repeat(65)));
        verify(knowledgePointMapper).deleteQuestionPoints(12L, List.of(1L));
        assertEquals(1, sync.syncQuestionPoints(12L, "B"));
        verify(knowledgePointMapper).insertQuestionPoint(12L, 2L);
        assertEquals(0, sync.syncQuestionPoints(12L, ""));
        verify(knowledgePointMapper).deleteQuestionPoints(12L, List.of(2L));
        assertEquals(0, sync.syncQuestionPoints(13L, "A;B|C"));
    }

    @Test
    void historyKeepsNotesAfterRemoval() {
        when(questionMapper.selectById(12L)).thenReturn(buildQuestion());
        when(practiceMapper.countPracticeHistory(9L, 12L)).thenReturn(1);
        var study = new MistakeStudy();
        study.setNote("历史笔记");
        when(mistakeStudyMapper.selectByUserAndQuestion(9L, 12L)).thenReturn(study);
        assertEquals("历史笔记", mistakeService.getStudy(9L, 12L).getNote());
    }

    private Question buildQuestion() {
        Question question = new Question();
        question.setId(12L);
        question.setModuleId(2L);
        question.setType(1);
        question.setDifficulty(2);
        question.setStem("并发下的可见性");
        question.setAnalysis("第一点。第二点。");
        question.setTags("并发,锁");
        question.setStatus(0);
        return question;
    }

    private QuestionModule buildModule() {
        QuestionModule module = new QuestionModule();
        module.setId(2L);
        module.setName("多线程");
        module.setStatus(0);
        return module;
    }

    private List<QuestionOption> buildOptions() {
        QuestionOption a = new QuestionOption();
        a.setQuestionId(12L);
        a.setOptionKey("A");
        a.setOptionText("选项A");
        a.setIsCorrect(1);
        a.setSort(1);
        QuestionOption b = new QuestionOption();
        b.setQuestionId(12L);
        b.setOptionKey("B");
        b.setOptionText("选项B");
        b.setIsCorrect(0);
        b.setSort(2);
        return List.of(a, b);
    }

    @Test
    @DisplayName("同一 attemptId 重试返回原判题结果，不再新增作答记录")
    void submit_retry_returns_original_result() {
        when(questionMapper.selectById(12L)).thenReturn(buildQuestion());
        when(questionModuleMapper.selectById(2L)).thenReturn(buildModule());
        // 首次提交已落库：原判题为错误
        when(practiceMapper.selectByUserAndAttemptId(9L, "att-1")).thenReturn(Map.of(
                "questionId", 12L, "answers", "B", "isCorrect", 0, "correctAnswers", "A", "analysisSnapshot", "原解析", "tagsSnapshot", "原标签"));
        when(questionMapper.selectList(any())).thenReturn(List.of(buildQuestion()));
        when(practiceMapper.listDoneQuestionIdsByUserAndModule(9L, 2L)).thenReturn(List.of(12L));

        PracticeSubmitAnswerRequest request = new PracticeSubmitAnswerRequest();
        request.setAnswers(List.of("B"));
        request.setMode("normal");
        request.setAttemptId("att-1");

        PracticeSubmitAnswerResponse response = practiceService.submitAnswer(9L, 12L, request);

        assertFalse(response.getCorrect());
        assertEquals(List.of("A"), response.getCorrectAnswers());
        assertEquals(List.of("原标签"), response.getTags());
        assertEquals(List.of("原解析"), response.getExplanations());
        verify(questionOptionMapper, never()).selectList(any());
        assertEquals("att-1", response.getAttemptId());
        assertFalse(response.getAutoAddedToMistakes());
        // 幂等：既不重复写作答记录，也不重复改错题状态
        verify(practiceMapper, never()).insertPracticeRecord(anyLong(), anyLong(), anyLong(), any(),
                any(), anyInt(), anyLong(), any(), any(), anyInt(), anyInt(), any(), any(), any());
        verify(mistakeMapper, never()).upsert(anyLong(), anyLong());
    }

    @Test
    @DisplayName("同一 attemptId 携带不同作答内容返回 409 冲突")
    void submit_same_attempt_different_payload_conflicts() {
        when(questionMapper.selectById(12L)).thenReturn(buildQuestion());
        when(questionModuleMapper.selectById(2L)).thenReturn(buildModule());
        when(practiceMapper.selectByUserAndAttemptId(9L, "att-2")).thenReturn(Map.of(
                "questionId", 12L, "answers", "A", "isCorrect", 1));

        PracticeSubmitAnswerRequest request = new PracticeSubmitAnswerRequest();
        request.setAnswers(List.of("B"));
        request.setMode("normal");
        request.setAttemptId("att-2");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> practiceService.submitAnswer(9L, 12L, request));
        assertEquals(409, ex.getCode());
    }

    @Test
    @DisplayName("作答与错题同事务写入：答错时先落库再维护缓存")
    void submit_wrong_answer_writes_record_and_mistake() {
        when(questionMapper.selectById(12L)).thenReturn(buildQuestion());
        when(questionModuleMapper.selectById(2L)).thenReturn(buildModule());
        when(questionOptionMapper.selectList(any())).thenReturn(buildOptions());
        when(practiceMapper.selectByUserAndAttemptId(9L, "att-3")).thenReturn(null);
        when(practiceMapper.insertPracticeRecord(eq(9L), eq(2L), eq(12L), eq("att-3"), eq("B"),
                eq(0), anyLong(), any(LocalDateTime.class), eq("A"), eq(1), eq(0), eq("第一点。第二点。"), eq("并发,锁"), eq("normal"))).thenReturn(1);
        when(mistakeMapper.countByUserAndQuestion(9L, 12L)).thenReturn(0L);
        when(mistakeMapper.upsert(9L, 12L)).thenReturn(1);
        when(questionMapper.selectList(any())).thenReturn(List.of(buildQuestion()));
        when(practiceMapper.listDoneQuestionIdsByUserAndModule(9L, 2L)).thenReturn(List.of(12L));

        PracticeSubmitAnswerRequest request = new PracticeSubmitAnswerRequest();
        request.setAnswers(List.of("B"));
        request.setMode("normal");
        request.setAttemptId("att-3");

        PracticeSubmitAnswerResponse response = practiceService.submitAnswer(9L, 12L, request);

        assertTrue(response.getAutoAddedToMistakes());
        verify(mistakeMapper).upsert(9L, 12L);
        // B01：提交后整体失效缓存，由读路径按库完整重建，不再增量 SADD
        verify(stringRedisTemplate).delete("user:mistakes:9");
    }

    @Test
    @DisplayName("收藏重复提交只保留一条，返回最新收藏总数")
    void favorite_add_is_idempotent() {
        when(questionMapper.selectById(12L)).thenReturn(buildQuestion());
        when(questionModuleMapper.selectById(2L)).thenReturn(buildModule());
        when(questionFavoriteMapper.insertIgnore(9L, 12L)).thenReturn(0);
        when(questionFavoriteMapper.countByUser(9L)).thenReturn(3L);

        PracticeFavoriteResponse first = practiceService.addFavorite(9L, 12L);
        PracticeFavoriteResponse second = practiceService.addFavorite(9L, 12L);

        assertTrue(first.getFavorited());
        assertEquals(3, first.getFavoriteCount());
        assertEquals(3, second.getFavoriteCount());
    }

    @Test
    @DisplayName("收藏列表标记题目是否仍可开练")
    void favorite_list_marks_unavailable() {
        when(questionFavoriteMapper.countFavorites(9L, null)).thenReturn(1);
        when(questionFavoriteMapper.listFavoritesPaged(9L, null, 0, 10)).thenReturn(List.of(Map.of(
                "questionId", 12L,
                "moduleId", 2L,
                "moduleName", "多线程",
                "type", 1,
                "difficulty", 2,
                "stem", "并发下的可见性",
                "available", 0,
                "favoritedAt", LocalDateTime.parse("2026-12-13T10:00:00"))));

        PracticeFavoriteListResponse response = practiceService.listFavorites(9L, null, 1, 10);

        assertEquals(1, response.getTotal());
        assertFalse(response.getList().get(0).getAvailable());
        assertEquals("单选题", response.getList().get(0).getTypeText());
    }

    @Test
    @DisplayName("作答历史：旧记录没有用时返回 null，不用新答案重判")
    void history_keeps_old_record_fields() {
        when(practiceMapper.countPracticeHistory(9L, 12L)).thenReturn(1);
        Map<String, Object> row = new java.util.HashMap<>();
        row.put("id", 88L);
        row.put("answers", "B");
        row.put("isCorrect", 0);
        row.put("timeCostMs", null);
        row.put("answeredAt", LocalDateTime.parse("2026-01-01T09:00:00"));
        when(practiceMapper.listPracticeHistoryPaged(9L, 12L, 0, 10)).thenReturn(List.of(row));

        PracticeHistoryResponse response = practiceService.listQuestionHistory(9L, 12L, 1, 10);

        assertEquals(1, response.getTotal());
        assertEquals(List.of("B"), response.getList().get(0).getAnswers());
        assertFalse(response.getList().get(0).getCorrect());
        assertNull(response.getList().get(0).getTimeCostMs());
    }

    @Test
    @DisplayName("B01：错题缓存为空时按库完整重建，旧错题不会消失")
    void mistake_read_rebuilds_from_db_when_cache_empty() {
        when(stringRedisTemplate.opsForSet()).thenReturn(setOperations);
        when(setOperations.members("user:mistakes:9")).thenReturn(java.util.Set.of());
        // 库中已有两道旧错题
        when(mistakeMapper.selectQuestionIdsByUserId(9L)).thenReturn(List.of(11L, 12L));
        when(questionModuleMapper.selectById(2L)).thenReturn(buildModule());
        when(questionMapper.selectList(any())).thenReturn(List.of(buildQuestion()));
        when(practiceMapper.listDoneQuestionIdsByUserAndQuestionIds(eq(9L), any())).thenReturn(List.of());

        practiceService.getNextQuestion(9L, 2L, "mistake");

        // 重建时把库里的全部错题写回缓存，而不是只写本次访问到的那一道
        verify(setOperations).add("user:mistakes:9", "11", "12");
    }

    @Test
    @DisplayName("B03：题目事后被编辑，重试回放仍返回提交时的判题快照")
    void submit_retry_uses_snapshot_after_question_edited() {
        Question edited = buildQuestion();
        edited.setAnalysis("修改后的解析");
        edited.setTags("新标签");
        when(questionMapper.selectById(12L)).thenReturn(edited);
        when(questionModuleMapper.selectById(2L)).thenReturn(buildModule());
        when(practiceMapper.selectByUserAndAttemptId(9L, "att-4")).thenReturn(Map.of(
                "questionId", 12L, "answers", "B", "isCorrect", 0, "correctAnswers", "A",
                "analysisSnapshot", "提交时解析", "tagsSnapshot", "提交时标签",
                "modeSnapshot", "normal", "autoAddedMistake", 1, "autoRemovedMistake", 0));
        when(questionMapper.selectList(any())).thenReturn(List.of(edited));
        when(practiceMapper.listDoneQuestionIdsByUserAndModule(9L, 2L)).thenReturn(List.of(12L));

        PracticeSubmitAnswerRequest request = new PracticeSubmitAnswerRequest();
        request.setAnswers(List.of("B"));
        request.setMode("normal");
        request.setAttemptId("att-4");

        PracticeSubmitAnswerResponse response = practiceService.submitAnswer(9L, 12L, request);

        assertFalse(response.getCorrect());
        assertEquals(List.of("A"), response.getCorrectAnswers());
        assertEquals(List.of("提交时解析"), response.getExplanations());
        assertEquals(List.of("提交时标签"), response.getTags());
        assertTrue(response.getSnapshotAvailable());
        assertTrue(response.getAutoAddedToMistakes());
        verify(questionOptionMapper, never()).selectList(any());
        verify(practiceMapper, never()).insertPracticeRecord(anyLong(), anyLong(), anyLong(), any(),
                any(), anyInt(), anyLong(), any(), any(), anyInt(), anyInt(), any(), any(), any());
    }

    @Test
    @DisplayName("B03：旧记录无判题快照时标记 snapshotAvailable=false，仍不按当前题目重判")
    void submit_retry_old_record_without_snapshot_is_marked() {
        Question current = buildQuestion();
        current.setAnalysis("现在的解析");
        when(questionMapper.selectById(12L)).thenReturn(current);
        when(questionModuleMapper.selectById(2L)).thenReturn(buildModule());
        when(practiceMapper.selectByUserAndAttemptId(9L, "att-old")).thenReturn(Map.of(
                "questionId", 12L, "answers", "B", "isCorrect", 0));
        when(questionOptionMapper.selectList(any())).thenReturn(buildOptions());
        when(questionMapper.selectList(any())).thenReturn(List.of(current));
        when(practiceMapper.listDoneQuestionIdsByUserAndModule(9L, 2L)).thenReturn(List.of(12L));

        PracticeSubmitAnswerRequest request = new PracticeSubmitAnswerRequest();
        request.setAnswers(List.of("B"));
        request.setMode("normal");
        request.setAttemptId("att-old");

        PracticeSubmitAnswerResponse response = practiceService.submitAnswer(9L, 12L, request);

        assertFalse(response.getCorrect());
        assertFalse(response.getSnapshotAvailable());
        verify(practiceMapper, never()).insertPracticeRecord(anyLong(), anyLong(), anyLong(), any(),
                any(), anyInt(), anyLong(), any(), any(), anyInt(), anyInt(), any(), any(), any());
    }

    @Test
    @DisplayName("提交到已停用模块的题目返回 404，不落库")
    void submit_rejects_stopped_module() {
        QuestionModule stopped = buildModule();
        stopped.setStatus(1);
        when(questionMapper.selectById(12L)).thenReturn(buildQuestion());
        when(questionModuleMapper.selectById(2L)).thenReturn(stopped);

        PracticeSubmitAnswerRequest request = new PracticeSubmitAnswerRequest();
        request.setAnswers(List.of("A"));
        request.setMode("normal");
        request.setAttemptId("att-stopped");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> practiceService.submitAnswer(9L, 12L, request));
        assertEquals(404, ex.getCode());
        verify(practiceMapper, never()).insertPracticeRecord(anyLong(), anyLong(), anyLong(), any(),
                any(), anyInt(), anyLong(), any(), any(), anyInt(), anyInt(), any(), any(), any());
    }

    @Test
    @DisplayName("B06：没练过的题不允许凭空创建学习档案")
    void study_rejects_unpracticed_question() {
        when(questionMapper.selectById(12L)).thenReturn(buildQuestion());
        when(mistakeMapper.countByUserAndQuestion(9L, 12L)).thenReturn(0L);
        when(practiceMapper.countPracticeHistory(9L, 12L)).thenReturn(0);

        MistakeStudyRequest request = new MistakeStudyRequest();
        request.setNote("随便写点");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> mistakeService.updateStudy(9L, 12L, request));
        assertEquals(404, ex.getCode());
        verify(mistakeStudyMapper, never()).upsert(anyLong(), anyLong(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("B06：只传笔记时其余字段保持原值")
    void study_partial_update_only_touches_note() {
        when(questionMapper.selectById(12L)).thenReturn(buildQuestion());
        when(mistakeMapper.countByUserAndQuestion(9L, 12L)).thenReturn(1L);
        when(mistakeStudyMapper.upsert(eq(9L), eq(12L), eq(null), eq("只改笔记"), eq(null), eq(null)))
                .thenReturn(1);
        MistakeStudy study = new MistakeStudy();
        study.setUserId(9L);
        study.setQuestionId(12L);
        study.setReasonCode("MEMORY");
        study.setNote("只改笔记");
        study.setStarred(1);
        study.setMastery(2);
        when(mistakeStudyMapper.selectByUserAndQuestion(9L, 12L)).thenReturn(study);

        MistakeStudyRequest request = new MistakeStudyRequest();
        request.setNote("只改笔记");

        var response = mistakeService.updateStudy(9L, 12L, request);

        // 未传的 starred/mastery/reason 传 null，由 SQL 保留原值
        assertEquals("已掌握", response.getMasteryText());
        assertTrue(response.getStarred());
        assertEquals("记忆错误", response.getReasonText());
    }

    @Test
    @DisplayName("学习档案：非法原因被拒绝，合法原因写入成功")
    void study_rejects_invalid_reason() {
        Question question = buildQuestion();
        when(questionMapper.selectById(12L)).thenReturn(question);
        when(mistakeMapper.countByUserAndQuestion(9L, 12L)).thenReturn(1L);
        MistakeStudyRequest bad = new MistakeStudyRequest();
        bad.setReasonCode("NOT_A_REASON");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> mistakeService.updateStudy(9L, 12L, bad));
        assertEquals("参数错误：reasonCode 不支持该原因", ex.getMessage());

        MistakeStudyRequest ok = new MistakeStudyRequest();
        ok.setReasonCode("KNOWLEDGE_GAP");
        ok.setNote("锁的可见性没记牢");
        ok.setStarred(1);
        ok.setMastery(1);
        MistakeStudy study = new MistakeStudy();
        study.setUserId(9L);
        study.setQuestionId(12L);
        study.setReasonCode("KNOWLEDGE_GAP");
        study.setNote("锁的可见性没记牢");
        study.setStarred(1);
        study.setMastery(1);
        study.setUpdatedAt(LocalDateTime.parse("2026-12-13T10:00:00"));
        when(mistakeStudyMapper.upsert(9L, 12L, "KNOWLEDGE_GAP", "锁的可见性没记牢", 1, 1)).thenReturn(1);
        when(mistakeStudyMapper.selectByUserAndQuestion(9L, 12L)).thenReturn(study);

        assertEquals("复习中", mistakeService.updateStudy(9L, 12L, ok).getMasteryText());
    }
}
