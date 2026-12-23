package com.interviewmaster.backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * AI 模型管理审计：只读历史，不保存密钥、请求正文或用户内容。
 */
@Data
@TableName("im_ai_model_audit")
public class AiModelAudit {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("actor_id")
    private Long actorId;

    @TableField("action")
    private String action;

    @TableField("purpose")
    private String purpose;

    @TableField("target")
    private String target;

    @TableField("before_json")
    private String beforeJson;

    @TableField("after_json")
    private String afterJson;

    @TableField("result")
    private String result;

    @TableField("request_id")
    private String requestId;

    @TableField("created_at")
    private LocalDateTime createdAt;
}
