package com.interviewmaster.backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 业务用途与模型的绑定。
 *
 * <p>modelRecordId 为 null 表示显式 legacy（继续用 application.yml 的环境配置）；
 * 完全没有该用途的行同样等同 legacy，迁移前的存量环境不会因为建表而改变行为。</p>
 */
@Data
@TableName("im_ai_model_binding")
public class AiModelBinding {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("purpose")
    private String purpose;

    @TableField("model_record_id")
    private Long modelRecordId;

    /** CAS 版本：切换成功自增，前端提交旧版本返回 409 */
    @TableField("revision")
    private Integer revision;

    @TableField("updated_by")
    private Long updatedBy;

    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
