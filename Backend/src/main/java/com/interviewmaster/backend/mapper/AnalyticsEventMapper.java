package com.interviewmaster.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.interviewmaster.backend.model.entity.AnalyticsEvent;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AnalyticsEventMapper extends BaseMapper<AnalyticsEvent> {

    @Insert("""
            <script>
            INSERT INTO im_analytics_event (user_id, event_name, session_key, props_json, client_ts)
            VALUES
            <foreach collection="list" item="item" separator=",">
            (#{item.userId}, #{item.eventName}, #{item.sessionKey}, #{item.propsJson}, #{item.clientTs})
            </foreach>
            </script>
            """)
    int insertBatch(@Param("list") List<AnalyticsEvent> events);

    /** 按场次去重的事件量（如「创建了多少场面试」） */
    @Select("SELECT COUNT(DISTINCT session_key) FROM im_analytics_event "
            + "WHERE event_name = #{eventName} AND created_at >= #{since}")
    int countDistinctSessions(@Param("eventName") String eventName, @Param("since") LocalDateTime since);

    @Select("SELECT COUNT(DISTINCT s.id) FROM im_analytics_event e "
            + "JOIN im_interview_session s ON e.session_key = CAST(s.id AS CHAR) AND e.user_id=s.user_id "
            + "WHERE e.event_name=#{eventName} AND e.created_at >= #{since} "
            + "AND s.status=1 AND s.retrain_from_session_id IS NULL AND s.finished_at >= #{since}")
    int countDistinctCompletedSessions(@Param("eventName") String eventName, @Param("since") LocalDateTime since);

    /** 事件总次数（如「提交了多少次评估」） */
    @Select("SELECT COUNT(*) FROM im_analytics_event "
            + "WHERE event_name = #{eventName} AND created_at >= #{since}")
    int countEvents(@Param("eventName") String eventName, @Param("since") LocalDateTime since);

    /**
     * 多个事件合并后按场次去重（T-19）：续练转化率要同时看「再练 3 轮」和「去题库」两个入口，
     * 同一次报告里两个都点也只算一次。
     */
    @Select("""
            <script>
            SELECT COUNT(DISTINCT s.id) FROM im_analytics_event e
            JOIN im_interview_session s ON e.session_key=CAST(s.id AS CHAR) AND e.user_id=s.user_id
            WHERE e.created_at &gt;= #{since} AND s.finished_at &gt;= #{since}
              AND s.status=1 AND s.retrain_from_session_id IS NULL
              AND e.event_name IN
              <foreach collection="eventNames" item="name" open="(" separator="," close=")">#{name}</foreach>
            </script>
            """)
    int countDistinctSessionsIn(@Param("eventNames") List<String> eventNames, @Param("since") LocalDateTime since);

    /**
     * 带 props 过滤的场次去重（T-19）：预检流失率靠 interview_phase_changed 里的 to=OPENING 判断
     * 「真正进了问答」。过滤下推到 SQL，不把事件捞回应用层再筛。
     */
    @Select("SELECT COUNT(DISTINCT session_key) FROM im_analytics_event "
            + "WHERE event_name = #{eventName} AND created_at >= #{since} "
            + "AND JSON_UNQUOTE(JSON_EXTRACT(props_json, #{path})) = #{value}")
    int countDistinctSessionsByProp(@Param("eventName") String eventName,
                                    @Param("path") String path,
                                    @Param("value") String value,
                                    @Param("since") LocalDateTime since);

    /** 对事件 props 中某个数值字段求和（如「一共展示/采纳了多少段建议」） */
    @Select("SELECT COALESCE(SUM(CAST(JSON_UNQUOTE(JSON_EXTRACT(props_json, #{path})) AS DECIMAL(20, 2))), 0) "
            + "FROM im_analytics_event WHERE event_name = #{eventName} AND created_at >= #{since}")
    double sumPropNumber(@Param("eventName") String eventName, @Param("path") String path,
                         @Param("since") LocalDateTime since);
}
