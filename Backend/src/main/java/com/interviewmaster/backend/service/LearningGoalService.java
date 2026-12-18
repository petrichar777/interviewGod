package com.interviewmaster.backend.service;

import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.LearningGoalMapper;
import com.interviewmaster.backend.model.dto.response.LearningGoalResponse;
import com.interviewmaster.backend.model.entity.UserLearningGoal;
import java.time.format.DateTimeFormatter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 个人周目标（13-C）：按用户唯一，未保存时返回默认目标而不是空对象。
 *
 * <p>目标只影响展示与进度计算，不参与评分、额度或面试结束判定。</p>
 */
@Service
@RequiredArgsConstructor
public class LearningGoalService {

    /** 未设置目标时使用的默认周题量，避免新用户一进首页就看到 0%。 */
    static final int DEFAULT_WEEKLY_GOAL = 20;

    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final LearningGoalMapper learningGoalMapper;

    public LearningGoalResponse get(Long userId, int weekDoneQuestionCount) {
        UserLearningGoal stored = learningGoalMapper.selectByUserId(userId);
        return build(stored, weekDoneQuestionCount);
    }

    public LearningGoalResponse save(Long userId, int weeklyQuestionGoal, int weekDoneQuestionCount) {
        learningGoalMapper.upsert(userId, weeklyQuestionGoal);
        return get(userId, weekDoneQuestionCount);
    }

    private LearningGoalResponse build(UserLearningGoal stored, int weekDoneQuestionCount) {
        int goal = (stored == null || stored.getWeeklyQuestionGoal() == null || stored.getWeeklyQuestionGoal() <= 0)
                ? DEFAULT_WEEKLY_GOAL
                : stored.getWeeklyQuestionGoal();
        int done = Math.max(0, weekDoneQuestionCount);
        LearningGoalResponse response = new LearningGoalResponse();
        response.setWeeklyQuestionGoal(goal);
        response.setDoneQuestionCount(done);
        response.setProgressPercent(done >= goal ? 100 : (int) Math.round(done * 100D / goal));
        response.setAchieved(done >= goal);
        if (stored != null && stored.getUpdatedAt() != null) {
            response.setUpdatedAt(stored.getUpdatedAt().format(DATE_TIME_FORMATTER));
        }
        return response;
    }
}
