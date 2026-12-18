package com.interviewmaster.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.interviewmaster.backend.model.entity.DashboardReminderDismiss;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface DashboardReminderMapper extends BaseMapper<DashboardReminderDismiss> {

    /** 重复关闭不新增记录（唯一索引兜底）。 */
    @Insert("INSERT INTO im_dashboard_reminder_dismiss (user_id, session_id, dismissed_at) "
            + "VALUES (#{userId}, #{sessionId}, NOW()) "
            + "ON DUPLICATE KEY UPDATE dismissed_at = dismissed_at")
    int insertIgnore(@Param("userId") Long userId, @Param("sessionId") Long sessionId);

    @Select("SELECT COUNT(*) FROM im_dashboard_reminder_dismiss WHERE user_id = #{userId} AND session_id = #{sessionId}")
    Long countByUserAndSession(@Param("userId") Long userId, @Param("sessionId") Long sessionId);
}
