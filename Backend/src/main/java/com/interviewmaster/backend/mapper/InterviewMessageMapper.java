package com.interviewmaster.backend.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface InterviewMessageMapper {

    @Insert("""
            INSERT INTO im_interview_message
            (id, session_id, role, kind, turn_no, content, review_content, created_at)
            VALUES
            (#{messageId}, #{sessionId}, #{role}, #{kind}, #{turnNo}, #{content}, #{reviewContent}, #{createdAt})
            """)
    int insertMessage(@Param("messageId") Long messageId,
                      @Param("sessionId") Long sessionId,
                      @Param("role") String role,
                      @Param("kind") String kind,
                      @Param("turnNo") Integer turnNo,
                      @Param("content") String content,
                      @Param("reviewContent") String reviewContent,
                      @Param("createdAt") String createdAt);

    /**
     * 回放历史消息。review_content 为 T-08 新增、kind 为 T-10 补齐，历史行为 NULL，
     * 前端按标题切分兜底、按普通消息渲染。
     */
    @Select("""
            SELECT id, session_id, role, kind, turn_no, content, review_content, created_at
            FROM im_interview_message
            WHERE session_id = #{sessionId}
            ORDER BY id ASC
            """)
    List<Map<String, Object>> selectMessagesBySessionId(@Param("sessionId") Long sessionId);

    /**
     * 训练辅助消息（T-10）：报告统计提示/跳过次数与被跳过的轮次。
     * Redis 里的 actionUsed 计数只有 2 天 TTL，这里以落库消息为准，历史会话也能算。
     */
    @Select("""
            SELECT kind, turn_no
            FROM im_interview_message
            WHERE session_id = #{sessionId} AND kind IN ('HINT', 'REPHRASE')
            ORDER BY turn_no ASC
            """)
    List<Map<String, Object>> selectTrainingMessages(@Param("sessionId") Long sessionId);
}
