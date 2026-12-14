package com.interviewmaster.backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 核心链路埋点事件（COM-01）。
 *
 * <p>只记录行为与关联标识，禁止写入简历原文、回答正文等个人内容。</p>
 */
@Data
@TableName("im_analytics_event")
public class AnalyticsEvent {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("user_id")
    private Long userId;

    @TableField("event_name")
    private String eventName;

    @TableField("session_key")
    private String sessionKey;

    @TableField("props_json")
    private String propsJson;

    @TableField("client_ts")
    private Long clientTs;

    @TableField("created_at")
    private LocalDateTime createdAt;
}
