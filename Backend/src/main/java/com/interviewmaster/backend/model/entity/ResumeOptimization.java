package com.interviewmaster.backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

@Data
@TableName("im_resume_optimization")
public class ResumeOptimization {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("user_id")
    private Long userId;

    @TableField("task_id")
    private String taskId;

    /** 简历版本名称（RS-05），用户未填时后端按目标岗位 + 时间生成 */
    @TableField("resume_name")
    private String resumeName;

    /** 目标岗位（RS-05），用于多岗位版本区分与对比 */
    @TableField("target_job")
    private String targetJob;

    @TableField("resume_text")
    private String resumeText;

    @TableField("job_description")
    private String jobDescription;

    @TableField("result_json")
    private String resultJson;

    @TableField("status")
    private String status;

    @TableField("error_message")
    private String errorMessage;

    /** 额度占用来源：EXTRA / DAILY|yyyy-MM-dd（BE-03 补偿持久化事实）。 */
    @TableField("quota_hold")
    private String quotaHold;

    /** 额度是否已退款：0 否 / 1 是（仅实际退成功后置 1）。 */
    @TableField("quota_refunded")
    private Integer quotaRefunded;

    @TableField("created_at")
    private LocalDateTime createdAt;

    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
