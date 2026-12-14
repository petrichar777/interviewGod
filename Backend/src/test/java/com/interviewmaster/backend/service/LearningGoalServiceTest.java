package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.interviewmaster.backend.mapper.LearningGoalMapper;
import com.interviewmaster.backend.model.dto.response.LearningGoalResponse;
import com.interviewmaster.backend.model.entity.UserLearningGoal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LearningGoalServiceTest {

    @Mock
    private LearningGoalMapper learningGoalMapper;

    @InjectMocks
    private LearningGoalService learningGoalService;

    /** 未保存过目标：返回默认周题量，且不假装有更新时间。 */
    @Test
    void get_without_saved_goal_uses_default() {
        when(learningGoalMapper.selectByUserId(1L)).thenReturn(null);

        LearningGoalResponse response = learningGoalService.get(1L, 5);

        assertEquals(LearningGoalService.DEFAULT_WEEKLY_GOAL, response.getWeeklyQuestionGoal());
        assertEquals(5, response.getDoneQuestionCount());
        assertEquals(25, response.getProgressPercent());
        assertFalse(response.getAchieved());
        assertNull(response.getUpdatedAt());
    }

    /** 完成题数超过目标时进度封顶 100，不出现 120% 这类数字。 */
    @Test
    void get_progress_is_capped_at_hundred() {
        UserLearningGoal goal = new UserLearningGoal();
        goal.setUserId(1L);
        goal.setWeeklyQuestionGoal(10);
        goal.setUpdatedAt(LocalDateTime.of(2026, 12, 14, 9, 30, 0));
        when(learningGoalMapper.selectByUserId(1L)).thenReturn(goal);

        LearningGoalResponse response = learningGoalService.get(1L, 12);

        assertEquals(100, response.getProgressPercent());
        assertTrue(response.getAchieved());
        assertEquals("2026-12-14 09:30:00", response.getUpdatedAt());
    }

    @Test
    void save_upserts_then_reads_back() {
        UserLearningGoal stored = new UserLearningGoal();
        stored.setUserId(1L);
        stored.setWeeklyQuestionGoal(40);
        stored.setUpdatedAt(LocalDateTime.of(2026, 12, 14, 10, 0, 0));
        when(learningGoalMapper.selectByUserId(1L)).thenReturn(stored);

        LearningGoalResponse response = learningGoalService.save(1L, 40, 0);

        verify(learningGoalMapper).upsert(1L, 40);
        assertEquals(40, response.getWeeklyQuestionGoal());
        assertEquals(0, response.getProgressPercent());
    }
}
