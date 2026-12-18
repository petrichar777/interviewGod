package com.interviewmaster.backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 个人学习周目标（13-C）：按用户唯一，记录周题量与最后保存时间。
 *
 * <p>周题量按「有效作答次数」计，与首页本周统计同一口径。</p>
 */
@Data
@TableName("im_user_learning_goal")
public class UserLearningGoal {

    @TableId(type = IdType.INPUT)
    private Long userId;

    /** 周目标题量（有效作答次数）。 */
    @TableField("weekly_question_goal")
    private Integer weeklyQuestionGoal;

    @TableField("created_at")
    private LocalDateTime createdAt;

    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
