/*
 * Decompiled with CFR 0.152.
 */
package com.interviewmaster.backend.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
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
import com.interviewmaster.backend.model.dto.request.PracticeSubmitAnswerRequest;
import com.interviewmaster.backend.model.dto.response.PracticeAddMistakeResponse;
import com.interviewmaster.backend.model.dto.response.PracticeModuleListResponse;
import com.interviewmaster.backend.model.dto.response.PracticeNextQuestionResponse;
import com.interviewmaster.backend.model.dto.response.PracticeSubmitAnswerResponse;
import com.interviewmaster.backend.model.entity.Category;
import com.interviewmaster.backend.model.entity.Question;
import com.interviewmaster.backend.model.entity.QuestionModule;
import com.interviewmaster.backend.model.entity.QuestionOption;
import com.interviewmaster.backend.service.PracticeService;
import java.io.Serializable;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.verification.VerificationMode;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(value={MockitoExtension.class})
class PracticeServiceTest {
    @Mock
    private QuestionModuleMapper questionModuleMapper;
    @Mock
    private PracticeMapper practiceMapper;
    @Mock
    private QuestionMapper questionMapper;
    @Mock
    private QuestionOptionMapper questionOptionMapper;
    @Mock
    private StringRedisTemplate stringRedisTemplate;
    @Mock
    private SetOperations<String, String> setOperations;
    @Mock
    private ValueOperations<String, String> valueOperations;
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
    private PracticeService practiceService;

    PracticeServiceTest() {
    }

    @BeforeEach
    void setUp() {
        Mockito.lenient().when((Object)this.stringRedisTemplate.opsForValue()).thenReturn(this.valueOperations);
        this.practiceService = new PracticeService(this.questionModuleMapper, this.questionMapper, this.questionOptionMapper, this.practiceMapper, this.mistakeMapper, this.mistakeStudyMapper, this.categoryMapper, this.directionMapper, this.knowledgePointMapper, this.questionFavoriteMapper, this.stringRedisTemplate);
    }

    @Test
    void list_modules_success_with_category_filter() {
        Category backendCat = new Category();
        backendCat.setId(Long.valueOf(1L));
        backendCat.setCode("backend");
        backendCat.setName("后端");
        Category frontendCat = new Category();
        frontendCat.setId(Long.valueOf(2L));
        frontendCat.setCode("frontend");
        frontendCat.setName("前端");
        Category algorithmCat = new Category();
        algorithmCat.setId(Long.valueOf(3L));
        algorithmCat.setCode("algorithm");
        algorithmCat.setName("算法");
        Mockito.when((Object)this.categoryMapper.selectList((Wrapper)ArgumentMatchers.any())).thenReturn(List.of(backendCat, frontendCat, algorithmCat));
        Mockito.when((Object)this.directionMapper.selectList((Wrapper)ArgumentMatchers.any())).thenReturn(List.of());
        QuestionModule backend = new QuestionModule();
        backend.setId(Long.valueOf(1L));
        backend.setCategoryId(Long.valueOf(1L));
        backend.setCategoryName("后端");
        backend.setName("异常处理");
        backend.setDescription("异常模块");
        backend.setStatus(Integer.valueOf(0));
        backend.setSort(Integer.valueOf(1));
        QuestionModule frontend = new QuestionModule();
        frontend.setId(Long.valueOf(7L));
        frontend.setCategoryId(Long.valueOf(2L));
        frontend.setCategoryName("前端");
        frontend.setName("JavaScript基础");
        frontend.setDescription("前端模块");
        frontend.setStatus(Integer.valueOf(0));
        frontend.setSort(Integer.valueOf(2));
        Mockito.when((Object)this.questionModuleMapper.selectList((Wrapper)ArgumentMatchers.any())).thenReturn(List.of(backend, frontend));
        Mockito.when((Object)this.practiceMapper.countAvailableQuestionByModuleIds(List.of(Long.valueOf(1L), Long.valueOf(7L)))).thenReturn(List.of(Map.of("moduleId", 1L, "total", 20L), Map.of("moduleId", 7L, "total", 10L)));
        Mockito.when((Object)this.practiceMapper.countDoneQuestionByUserAndModuleIds(Long.valueOf(9L), List.of(Long.valueOf(1L), Long.valueOf(7L)))).thenReturn(List.of(Map.of("moduleId", 1L, "total", 5L)));
        Mockito.when((Object)this.practiceMapper.listQuestionTypeRowsByModuleIds(List.of(Long.valueOf(1L), Long.valueOf(7L)))).thenReturn(List.of(Map.of("moduleId", 1L, "type", 1), Map.of("moduleId", 1L, "type", 2), Map.of("moduleId", 1L, "type", 3)));
        Mockito.when((Object)this.mistakeMapper.countByUser(Long.valueOf(9L))).thenReturn((Object)3L);
        PracticeModuleListResponse response = this.practiceService.listModules(Long.valueOf(9L), "backend");
        Assertions.assertNotNull((Object)response);
        Assertions.assertEquals((int)4, (int)response.getCategories().size());
        Assertions.assertEquals((int)1, (int)response.getList().size());
        Assertions.assertEquals((Object)"backend", (Object)((PracticeModuleListResponse.ModuleItem)response.getList().get(0)).getCategoryCode());
        Assertions.assertEquals((int)25, (Integer)((PracticeModuleListResponse.ModuleItem)response.getList().get(0)).getProgressPercent());
        Assertions.assertEquals((Object)true, (Object)response.getMistakeEntry().getEnabled());
        Assertions.assertEquals((int)3, (Integer)response.getMistakeEntry().getMistakeCount());
    }

    @Test
    void list_modules_invalid_category() {
        Category backendCat = new Category();
        backendCat.setCode("backend");
        Category frontendCat = new Category();
        frontendCat.setCode("frontend");
        Category algorithmCat = new Category();
        algorithmCat.setCode("algorithm");
        Mockito.when((Object)this.categoryMapper.selectList((Wrapper)ArgumentMatchers.any())).thenReturn(List.of(backendCat, frontendCat, algorithmCat));
        Mockito.when((Object)this.directionMapper.selectList((Wrapper)ArgumentMatchers.any())).thenReturn(List.of());
        BusinessException ex = (BusinessException)Assertions.assertThrows(BusinessException.class, () -> this.practiceService.listModules(Long.valueOf(9L), "java"));
        Assertions.assertEquals((Object)"参数错误：category 不支持该分类", (Object)ex.getMessage());
    }

    @Test
    void list_modules_unauthorized() {
        BusinessException ex = (BusinessException)Assertions.assertThrows(BusinessException.class, () -> this.practiceService.listModules(null, "all"));
        Assertions.assertEquals((int)401, (int)ex.getCode());
    }

    @Test
    void get_next_question_normal_success() {
        QuestionModule module = new QuestionModule();
        module.setId(Long.valueOf(2L));
        module.setName("多线程");
        module.setStatus(Integer.valueOf(0));
        Question q1 = new Question();
        q1.setId(Long.valueOf(11L));
        q1.setModuleId(Long.valueOf(2L));
        q1.setType(Integer.valueOf(1));
        q1.setDifficulty(Integer.valueOf(2));
        q1.setStem("题目1");
        q1.setStatus(Integer.valueOf(0));
        Question q2 = new Question();
        q2.setId(Long.valueOf(12L));
        q2.setModuleId(Long.valueOf(2L));
        q2.setType(Integer.valueOf(2));
        q2.setDifficulty(Integer.valueOf(3));
        q2.setStem("题目2");
        q2.setStatus(Integer.valueOf(0));
        QuestionOption optionA = new QuestionOption();
        optionA.setQuestionId(Long.valueOf(12L));
        optionA.setOptionKey("A");
        optionA.setOptionText("选项A");
        optionA.setSort(Integer.valueOf(1));
        QuestionOption optionB = new QuestionOption();
        optionB.setQuestionId(Long.valueOf(12L));
        optionB.setOptionKey("B");
        optionB.setOptionText("选项B");
        optionB.setSort(Integer.valueOf(2));
        Mockito.when((Object)((QuestionModule)this.questionModuleMapper.selectById((Serializable)Long.valueOf(2L)))).thenReturn((Object)module);
        Mockito.when((Object)this.questionMapper.selectList((Wrapper)ArgumentMatchers.any())).thenReturn(List.of(q1, q2));
        Mockito.when((Object)this.practiceMapper.listDoneQuestionIdsByUserAndModule(Long.valueOf(9L), Long.valueOf(2L))).thenReturn(List.of(Long.valueOf(11L)));
        Mockito.when((Object)this.questionOptionMapper.selectList((Wrapper)ArgumentMatchers.any())).thenReturn(List.of(optionA, optionB));
        PracticeNextQuestionResponse response = this.practiceService.getNextQuestion(Long.valueOf(9L), Long.valueOf(2L), "normal");
        Assertions.assertEquals((long)12L, (Long)response.getQuestionId());
        Assertions.assertEquals((Object)"多选题", (Object)response.getTypeText());
        Assertions.assertEquals((Object)"困难", (Object)response.getDifficultyText());
        Assertions.assertEquals((int)2, (Integer)response.getProgressCurrent());
        Assertions.assertEquals((int)2, (Integer)response.getProgressTotal());
        Assertions.assertEquals((int)100, (Integer)response.getProgressPercent());
        Assertions.assertTrue((boolean)response.getHasPrev());
        Assertions.assertFalse((boolean)response.getHasNext());
        Assertions.assertEquals((int)2, (int)response.getOptions().size());
    }

    @Test
    void get_next_question_mistake_without_data() {
        QuestionModule module = new QuestionModule();
        module.setId(Long.valueOf(2L));
        module.setName("多线程");
        module.setStatus(Integer.valueOf(0));
        Question q1 = new Question();
        q1.setId(Long.valueOf(11L));
        q1.setModuleId(Long.valueOf(2L));
        q1.setType(Integer.valueOf(1));
        q1.setDifficulty(Integer.valueOf(2));
        q1.setStem("题目1");
        q1.setStatus(Integer.valueOf(0));
        Mockito.when((Object)this.stringRedisTemplate.opsForSet()).thenReturn(this.setOperations);
        Mockito.when(this.setOperations.members("user:mistakes:9")).thenReturn(Set.of());
        BusinessException ex = (BusinessException)Assertions.assertThrows(BusinessException.class, () -> this.practiceService.getNextQuestion(Long.valueOf(9L), Long.valueOf(2L), "mistake"));
        Assertions.assertEquals((Object)"当前暂无可练习题目", (Object)ex.getMessage());
    }

    @Test
    void get_prev_question_success() {
        QuestionModule module = new QuestionModule();
        module.setId(Long.valueOf(2L));
        module.setName("多线程");
        module.setStatus(Integer.valueOf(0));
        Question q1 = new Question();
        q1.setId(Long.valueOf(11L));
        q1.setModuleId(Long.valueOf(2L));
        q1.setType(Integer.valueOf(1));
        q1.setDifficulty(Integer.valueOf(2));
        q1.setStem("题目1");
        q1.setStatus(Integer.valueOf(0));
        Question q2 = new Question();
        q2.setId(Long.valueOf(12L));
        q2.setModuleId(Long.valueOf(2L));
        q2.setType(Integer.valueOf(2));
        q2.setDifficulty(Integer.valueOf(3));
        q2.setStem("题目2");
        q2.setStatus(Integer.valueOf(0));
        QuestionOption optionA = new QuestionOption();
        optionA.setQuestionId(Long.valueOf(11L));
        optionA.setOptionKey("A");
        optionA.setOptionText("选项A");
        optionA.setSort(Integer.valueOf(1));
        Mockito.when((Object)((QuestionModule)this.questionModuleMapper.selectById((Serializable)Long.valueOf(2L)))).thenReturn((Object)module);
        Mockito.when((Object)this.questionMapper.selectList((Wrapper)ArgumentMatchers.any())).thenReturn(List.of(q1, q2));
        Mockito.when((Object)this.practiceMapper.listDoneQuestionIdsByUserAndModule(Long.valueOf(9L), Long.valueOf(2L))).thenReturn(List.of(Long.valueOf(11L)));
        Mockito.when((Object)this.questionOptionMapper.selectList((Wrapper)ArgumentMatchers.any())).thenReturn(List.of(optionA));
        PracticeNextQuestionResponse response = this.practiceService.getPrevQuestion(Long.valueOf(9L), Long.valueOf(2L), "normal");
        Assertions.assertEquals((long)11L, (Long)response.getQuestionId());
        Assertions.assertFalse((boolean)response.getHasPrev());
        Assertions.assertTrue((boolean)response.getHasNext());
    }

    @Test
    void submit_answer_success_and_add_mistake() {
        QuestionModule module = new QuestionModule();
        module.setId(Long.valueOf(2L));
        module.setName("多线程");
        module.setStatus(Integer.valueOf(0));
        Question question = new Question();
        question.setId(Long.valueOf(12L));
        question.setModuleId(Long.valueOf(2L));
        question.setType(Integer.valueOf(1));
        question.setDifficulty(Integer.valueOf(2));
        question.setStem("题目2");
        question.setAnalysis("第一点说明。第二点说明。");
        question.setTags("并发,锁");
        question.setStatus(Integer.valueOf(0));
        QuestionOption optionA = new QuestionOption();
        optionA.setQuestionId(Long.valueOf(12L));
        optionA.setOptionKey("A");
        optionA.setOptionText("选项A");
        optionA.setIsCorrect(Integer.valueOf(1));
        optionA.setSort(Integer.valueOf(1));
        QuestionOption optionB = new QuestionOption();
        optionB.setQuestionId(Long.valueOf(12L));
        optionB.setOptionKey("B");
        optionB.setOptionText("选项B");
        optionB.setIsCorrect(Integer.valueOf(0));
        optionB.setSort(Integer.valueOf(2));
        PracticeSubmitAnswerRequest request = new PracticeSubmitAnswerRequest();
        request.setAnswers(List.of("B"));
        request.setMode("normal");
        request.setTimeCostMs(Long.valueOf(90000L));
        Mockito.when((Object)((Question)this.questionMapper.selectById((Serializable)Long.valueOf(12L)))).thenReturn((Object)question);
        Mockito.when((Object)((QuestionModule)this.questionModuleMapper.selectById((Serializable)Long.valueOf(2L)))).thenReturn((Object)module);
        Mockito.when((Object)this.questionOptionMapper.selectList((Wrapper)ArgumentMatchers.any())).thenReturn(List.of(optionA, optionB));
        Mockito.when((Object)this.practiceMapper.insertPracticeRecord(Long.valueOf(ArgumentMatchers.eq((long)9L)), Long.valueOf(ArgumentMatchers.eq((long)2L)), Long.valueOf(ArgumentMatchers.eq((long)12L)), (String)ArgumentMatchers.isNull(), (String)ArgumentMatchers.eq((Object)"B"), Integer.valueOf(ArgumentMatchers.eq((int)0)), Long.valueOf(ArgumentMatchers.eq((long)90000L)), (LocalDateTime)ArgumentMatchers.any(), (String)ArgumentMatchers.eq((Object)"A"), Integer.valueOf(ArgumentMatchers.eq((int)1)), Integer.valueOf(ArgumentMatchers.eq((int)0)), (String)ArgumentMatchers.any(), (String)ArgumentMatchers.any(), (String)ArgumentMatchers.any())).thenReturn((Object)1);
        Mockito.when(this.valueOperations.setIfAbsent(ArgumentMatchers.anyString(), ArgumentMatchers.anyString(), ArgumentMatchers.any())).thenReturn(true);
        Mockito.lenient().when((Object)this.mistakeMapper.countByUserAndQuestion(Long.valueOf(9L), Long.valueOf(12L))).thenReturn((Object)0L);
        Mockito.when((Object)this.questionMapper.selectList((Wrapper)ArgumentMatchers.any())).thenReturn(List.of(question));
        Mockito.when((Object)this.practiceMapper.listDoneQuestionIdsByUserAndModule(Long.valueOf(9L), Long.valueOf(2L))).thenReturn(List.of(Long.valueOf(12L)));
        PracticeSubmitAnswerResponse response = this.practiceService.submitAnswer(Long.valueOf(9L), Long.valueOf(12L), request);
        Assertions.assertFalse((boolean)response.getCorrect());
        Assertions.assertEquals(List.of("A"), (Object)response.getCorrectAnswers());
        Assertions.assertEquals((int)2, (int)response.getExplanations().size());
        Assertions.assertEquals(List.of("并发", "锁"), (Object)response.getTags());
        Assertions.assertTrue((boolean)response.getAutoAddedToMistakes());
        Assertions.assertFalse((boolean)response.getHasNext());
        Assertions.assertTrue((boolean)response.getFinished());
    }

    @Test
    void replay_legacy_record_without_snapshot_uses_current_question_data() {
        QuestionModule module = new QuestionModule();
        module.setId(Long.valueOf(2L));
        module.setName("多线程");
        module.setStatus(Integer.valueOf(0));
        Question question = new Question();
        question.setId(Long.valueOf(12L));
        question.setModuleId(Long.valueOf(2L));
        question.setType(Integer.valueOf(1));
        question.setStatus(Integer.valueOf(0));
        question.setAnalysis("第一点说明。第二点说明。");
        question.setTags("并发,锁");
        QuestionOption optionA = new QuestionOption();
        optionA.setQuestionId(Long.valueOf(12L));
        optionA.setOptionKey("A");
        optionA.setOptionText("选项A");
        optionA.setIsCorrect(Integer.valueOf(1));
        optionA.setSort(Integer.valueOf(1));
        QuestionOption optionB = new QuestionOption();
        optionB.setQuestionId(Long.valueOf(12L));
        optionB.setOptionKey("B");
        optionB.setOptionText("选项B");
        optionB.setIsCorrect(Integer.valueOf(0));
        optionB.setSort(Integer.valueOf(2));
        PracticeSubmitAnswerRequest request = new PracticeSubmitAnswerRequest();
        request.setAnswers(List.of("B"));
        request.setMode("normal");
        request.setAttemptId("att-legacy");
        HashMap<String, Object> legacy = new HashMap<String, Object>();
        legacy.put("questionId", 12L);
        legacy.put("answers", "B");
        legacy.put("isCorrect", 0);
        legacy.put("modeSnapshot", "normal");
        Mockito.when((Object)((Question)this.questionMapper.selectById((Serializable)Long.valueOf(12L)))).thenReturn((Object)question);
        Mockito.when((Object)((QuestionModule)this.questionModuleMapper.selectById((Serializable)Long.valueOf(2L)))).thenReturn((Object)module);
        Mockito.when((Object)this.practiceMapper.selectByUserAndAttemptId(Long.valueOf(9L), "att-legacy")).thenReturn(legacy);
        Mockito.when((Object)this.questionOptionMapper.selectList((Wrapper)ArgumentMatchers.any())).thenReturn(List.of(optionA, optionB));
        Mockito.lenient().when((Object)this.mistakeMapper.countByUserAndQuestion(Long.valueOf(9L), Long.valueOf(12L))).thenReturn((Object)1L);
        Mockito.when((Object)this.questionMapper.selectList((Wrapper)ArgumentMatchers.any())).thenReturn(List.of(question));
        Mockito.when((Object)this.practiceMapper.listDoneQuestionIdsByUserAndModule(Long.valueOf(9L), Long.valueOf(2L))).thenReturn(List.of(Long.valueOf(12L)));
        PracticeSubmitAnswerResponse response = this.practiceService.submitAnswer(Long.valueOf(9L), Long.valueOf(12L), request);
        Assertions.assertFalse((boolean)response.getCorrect());
        Assertions.assertEquals(List.of("A"), (Object)response.getCorrectAnswers());
        Assertions.assertEquals((int)2, (int)response.getExplanations().size());
        Assertions.assertEquals(List.of("并发", "锁"), (Object)response.getTags());
        Assertions.assertFalse((boolean)response.getSnapshotAvailable());
        ((PracticeMapper)Mockito.verify((Object)this.practiceMapper, (VerificationMode)Mockito.never())).insertPracticeRecord((Long)ArgumentMatchers.any(), (Long)ArgumentMatchers.any(), (Long)ArgumentMatchers.any(), (String)ArgumentMatchers.any(), (String)ArgumentMatchers.any(), (Integer)ArgumentMatchers.any(), (Long)ArgumentMatchers.any(), (LocalDateTime)ArgumentMatchers.any(), (String)ArgumentMatchers.any(), (Integer)ArgumentMatchers.any(), (Integer)ArgumentMatchers.any(), (String)ArgumentMatchers.any(), (String)ArgumentMatchers.any(), (String)ArgumentMatchers.any());
    }

    @Test
    void add_mistake_success() {
        QuestionModule module = new QuestionModule();
        module.setId(Long.valueOf(2L));
        module.setName("多线程");
        module.setStatus(Integer.valueOf(0));
        Question question = new Question();
        question.setId(Long.valueOf(12L));
        question.setModuleId(Long.valueOf(2L));
        question.setType(Integer.valueOf(1));
        question.setStatus(Integer.valueOf(0));
        Mockito.when((Object)((Question)this.questionMapper.selectById((Serializable)Long.valueOf(12L)))).thenReturn((Object)question);
        Mockito.when((Object)((QuestionModule)this.questionModuleMapper.selectById((Serializable)Long.valueOf(2L)))).thenReturn((Object)module);
        Mockito.lenient().when((Object)this.mistakeMapper.countByUser(Long.valueOf(9L))).thenReturn((Object)5L);
        PracticeAddMistakeResponse response = this.practiceService.addMistake(Long.valueOf(9L), Long.valueOf(12L));
        Assertions.assertTrue((boolean)response.getAdded());
        Assertions.assertEquals((int)5, (Integer)response.getMistakeCount());
    }
}
