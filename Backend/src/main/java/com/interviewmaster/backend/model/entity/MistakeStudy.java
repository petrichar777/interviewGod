package com.interviewmaster.backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 错题学习档案：独立于活动错题集合 {@code im_user_mistake}。
 *
 * <p>答对移出错题本后，笔记、原因、重点与掌握状态仍保留。</p>
 */
@Data
@TableName("im_mistake_study")
public class MistakeStudy {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long questionId;

    /** 错误原因：KNOWLEDGE_GAP / UNDERSTANDING / MEMORY / CARELESS / OTHER。 */
    @TableField("reason_code")
    private String reasonCode;

    private String note;

    /** 是否重点：0 否 / 1 是。 */
    private Integer starred;

    /** 掌握状态：0 未掌握 / 1 复习中 / 2 已掌握。 */
    private Integer mastery;

    @TableField("created_at")
    private LocalDateTime createdAt;

    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
