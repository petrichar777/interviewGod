package com.interviewmaster.backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 渠道下的模型目录快照。
 *
 * <p>目录发现只说明「账号能看到这个 ID」，不等于「账号能调用」，
 * 实际可用性以 {@link AiModelProbe} 为准；下架只标记 catalogStatus=MISSING，不删除历史引用。</p>
 */
@Data
@TableName("im_ai_model")
public class AiModel {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("channel_id")
    private Long channelId;

    /** 上游模型 ID，大小写敏感 */
    @TableField("model_id")
    private String modelId;

    @TableField("display_name")
    private String displayName;

    /** ACCOUNT_API / OFFICIAL_CATALOG / MANUAL */
    @TableField("source")
    private String source;

    /** PRESENT / MISSING / UNKNOWN */
    @TableField("catalog_status")
    private String catalogStatus;

    @TableField("context_tokens")
    private Integer contextTokens;

    @TableField("max_output_tokens")
    private Integer maxOutputTokens;

    @TableField("streaming")
    private Boolean streaming;

    @TableField("json_mode")
    private Boolean jsonMode;

    /** 输出/上下文元数据的依据（如 ACCOUNT_API:/models 或管理员填写的官方文档） */
    @TableField("metadata_evidence")
    private String metadataEvidence;

    @TableField("enabled")
    private Integer enabled;

    @TableField("last_seen_at")
    private LocalDateTime lastSeenAt;

    @TableField("created_at")
    private LocalDateTime createdAt;

    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
