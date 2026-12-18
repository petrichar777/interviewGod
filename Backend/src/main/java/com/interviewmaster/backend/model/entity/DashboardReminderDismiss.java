package com.interviewmaster.backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 首页复盘提醒忽略记录（13-D）：按「用户 + 报告场次」唯一。
 *
 * <p>关闭一次后同一场报告不再弹出；新报告产生新的 sessionId 会重新提醒。</p>
 */
@Data
@TableName("im_dashboard_reminder_dismiss")
public class DashboardReminderDismiss {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long sessionId;

    @TableField("dismissed_at")
    private LocalDateTime dismissedAt;
}
