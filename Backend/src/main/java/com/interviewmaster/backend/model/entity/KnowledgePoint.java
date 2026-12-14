package com.interviewmaster.backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 知识点字典：题目与错题共用的结构化知识点。
 *
 * <p>按 {@code scope_id + normalized_name} 唯一；停用后不再供新选，历史关系仍可读。</p>
 */
@Data
@TableName("im_knowledge_point")
public class KnowledgePoint {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 适用范围：0 表示全局。 */
    private Long scopeId;

    private String name;

    @TableField("normalized_name")
    private String normalizedName;

    /** 0 启用 / 1 停用。 */
    private Integer status;

    private Integer sort;

    @TableField("created_at")
    private LocalDateTime createdAt;

    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
