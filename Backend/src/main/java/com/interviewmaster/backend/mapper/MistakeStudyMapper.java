package com.interviewmaster.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.interviewmaster.backend.model.entity.MistakeStudy;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface MistakeStudyMapper extends BaseMapper<MistakeStudy> {

    @Select("SELECT * FROM im_mistake_study WHERE user_id = #{userId} AND question_id = #{questionId} LIMIT 1")
    MistakeStudy selectByUserAndQuestion(@Param("userId") Long userId, @Param("questionId") Long questionId);

    /**
     * 批量取学习档案，供错题列表批量返回原因、笔记、重点与掌握状态。
     */
    @Select({
            "<script>",
            "SELECT question_id AS questionId, reason_code AS reasonCode, note AS note,",
            "       starred AS starred, mastery AS mastery, updated_at AS updatedAt",
            "FROM im_mistake_study",
            "WHERE user_id = #{userId}",
            "AND question_id IN",
            "<foreach collection='questionIds' item='questionId' open='(' separator=',' close=')'>",
            "#{questionId}",
            "</foreach>",
            "</script>"
    })
    List<Map<String, Object>> listByUserAndQuestionIds(@Param("userId") Long userId,
                                                       @Param("questionIds") List<Long> questionIds);

    /**
     * 再次答错重开（12-D / B05）：已掌握或复习中回落到未掌握。
     *
     * <p>只在已有档案时生效，不凭空创建记录。</p>
     */
    @org.apache.ibatis.annotations.Update("UPDATE im_mistake_study SET mastery = 0, updated_at = NOW() "
            + "WHERE user_id = #{userId} AND question_id = #{questionId} AND mastery <> 0")
    int resetMastery(@Param("userId") Long userId, @Param("questionId") Long questionId);

    /**
     * 学习档案写入：唯一键约束在同一事务内原子完成。
     *
     * <p>只更新显式传入的字段，未传字段沿用旧值；全部为空时仅刷新 updated_at。</p>
     */
    @org.apache.ibatis.annotations.Insert({
            "<script>",
            "INSERT INTO im_mistake_study (user_id, question_id, reason_code, note, starred, mastery, created_at, updated_at)",
            // starred/mastery 为 NOT NULL：未传时插入默认 0，不能显式写 NULL
            "VALUES (#{userId}, #{questionId}, NULLIF(#{reasonCode,jdbcType=VARCHAR}, ''),",
            "        NULLIF(#{note,jdbcType=VARCHAR}, ''),",
            "        COALESCE(#{starred,jdbcType=INTEGER}, 0), COALESCE(#{mastery,jdbcType=INTEGER}, 0), NOW(), NOW())",
            "ON DUPLICATE KEY UPDATE",
            // 只更新显式传入的字段；空串表示清空为 NULL
            "<if test='reasonCode != null'>reason_code = NULLIF(#{reasonCode}, ''),</if>",
            "<if test='note != null'>note = NULLIF(#{note}, ''),</if>",
            "<if test='starred != null'>starred = #{starred},</if>",
            "<if test='mastery != null'>mastery = #{mastery},</if>",
            "updated_at = NOW()",
            "</script>"
    })
    int upsert(@Param("userId") Long userId,
               @Param("questionId") Long questionId,
               @Param("reasonCode") String reasonCode,
               @Param("note") String note,
               @Param("starred") Integer starred,
               @Param("mastery") Integer mastery);
}
