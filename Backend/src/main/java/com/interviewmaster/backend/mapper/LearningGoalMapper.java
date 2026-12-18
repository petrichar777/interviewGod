package com.interviewmaster.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.interviewmaster.backend.model.entity.UserLearningGoal;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface LearningGoalMapper extends BaseMapper<UserLearningGoal> {

    @Select("SELECT user_id AS userId, weekly_question_goal AS weeklyQuestionGoal, created_at AS createdAt, "
            + "updated_at AS updatedAt FROM im_user_learning_goal WHERE user_id = #{userId}")
    UserLearningGoal selectByUserId(@Param("userId") Long userId);

    /** 重复保存即覆盖（唯一键为 user_id）。 */
    @Insert("INSERT INTO im_user_learning_goal (user_id, weekly_question_goal, created_at, updated_at) "
            + "VALUES (#{userId}, #{weeklyQuestionGoal}, NOW(), NOW()) "
            + "ON DUPLICATE KEY UPDATE weekly_question_goal = VALUES(weekly_question_goal), updated_at = NOW()")
    int upsert(@Param("userId") Long userId, @Param("weeklyQuestionGoal") Integer weeklyQuestionGoal);
}
