package com.interviewmaster.backend.service;

import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.model.entity.Question;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 草稿发布事务边界（R09 / Q08）。
 *
 * <p>在同一事务内行锁读取最新题目（含最新标签与状态），校验仍为草稿后
 * 使用带状态条件的 UPDATE 发布，再同步知识点关系；任一步失败整体回滚。
 * 并发审核/编辑会被行锁串行化，重复发布只有一次成功，陈旧实体不会覆盖状态。</p>
 */
@Service
@RequiredArgsConstructor
public class QuestionPublishService {

    private final QuestionMapper questionMapper;
    private final KnowledgePointSyncService knowledgePointSyncService;

    /**
     * 将状态为 2（草稿）的题目发布为 0（启用），并在同一事务同步知识点关系。
     *
     * @return true 表示本次完成发布；false 表示题目不存在、已被其他请求发布或已变更
     */
    @Transactional
    public boolean publishDraft(Long questionId) {
        if (questionId == null) {
            return false;
        }
        Question question = questionMapper.selectByIdForUpdate(questionId);
        if (question == null || question.getStatus() == null || question.getStatus() != 2) {
            return false;
        }
        if (questionMapper.publishDraftConditional(questionId) != 1) {
            return false;
        }
        knowledgePointSyncService.syncQuestionPoints(question.getId(), question.getTags());
        return true;
    }
}
