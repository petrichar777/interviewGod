package com.interviewmaster.backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 用途探测证据：绑定必须持有匹配当前候选与用途的短期有效成功探测。
 *
 * <p>checks_json 只存检查项名称、是否通过与分类摘要，不含 prompt 与正文。</p>
 */
@Data
@TableName("im_ai_model_probe")
public class AiModelProbe {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("channel_id")
    private Long channelId;

    @TableField("channel_revision")
    private Integer channelRevision;

    @TableField("model_record_id")
    private Long modelRecordId;

    @TableField("model_id")
    private String modelId;

    @TableField("purpose")
    private String purpose;

    /** PASS / FAIL */
    @TableField("status")
    private String status;

    @TableField("checks_json")
    private String checksJson;

    @TableField("latency_ms")
    private Integer latencyMs;

    @TableField("error_code")
    private String errorCode;

    @TableField("created_by")
    private Long createdBy;

    @TableField("created_at")
    private LocalDateTime createdAt;

    @TableField("expires_at")
    private LocalDateTime expiresAt;
}
