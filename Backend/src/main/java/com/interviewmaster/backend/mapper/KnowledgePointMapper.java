package com.interviewmaster.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.interviewmaster.backend.model.entity.KnowledgePoint;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface KnowledgePointMapper extends BaseMapper<KnowledgePoint> {

    /** 启用中的知识点，供筛选下拉使用。 */
    @Select("SELECT id, scope_id AS scopeId, name, normalized_name AS normalizedName, status, sort "
            + "FROM im_knowledge_point WHERE status = 0 ORDER BY sort ASC, id ASC")
    List<KnowledgePoint> listEnabled();

    /**
     * 批量取多题的启用知识点：题目列表、题目详情、错题列表共用，避免逐条查询。
     *
     * @return 每行 questionId / pointId / pointName
     */
    @Select({
            "<script>",
            "SELECT qp.question_id AS questionId, kp.id AS pointId, kp.name AS pointName",
            "FROM im_question_point qp",
            "INNER JOIN im_knowledge_point kp ON kp.id = qp.point_id AND kp.status = 0",
            "WHERE qp.question_id IN",
            "<foreach collection='questionIds' item='questionId' open='(' separator=',' close=')'>",
            "#{questionId}",
            "</foreach>",
            "ORDER BY qp.question_id ASC, kp.sort ASC, kp.id ASC",
            "</script>"
    })
    List<Map<String, Object>> listPointsByQuestionIds(@Param("questionIds") List<Long> questionIds);

    @Select("SELECT * FROM im_knowledge_point WHERE scope_id = #{scopeId} AND normalized_name = #{normalizedName} LIMIT 1")
    KnowledgePoint selectByScopeAndNormalized(@Param("scopeId") Long scopeId,
                                              @Param("normalizedName") String normalizedName);

    @Select("SELECT point_id FROM im_question_point WHERE question_id = #{questionId}")
    List<Long> listPointIdsByQuestionId(@Param("questionId") Long questionId);

    @org.apache.ibatis.annotations.Insert(
            "INSERT IGNORE INTO im_question_point (question_id, point_id, created_at) VALUES (#{questionId}, #{pointId}, NOW())")
    int insertQuestionPoint(@Param("questionId") Long questionId, @Param("pointId") Long pointId);

    @org.apache.ibatis.annotations.Delete({
            "<script>",
            "DELETE FROM im_question_point",
            "WHERE question_id = #{questionId}",
            "AND point_id IN",
            "<foreach collection='pointIds' item='pointId' open='(' separator=',' close=')'>",
            "#{pointId}",
            "</foreach>",
            "</script>"
    })
    int deleteQuestionPoints(@Param("questionId") Long questionId, @Param("pointIds") List<Long> pointIds);

    @org.apache.ibatis.annotations.Delete("DELETE FROM im_question_point WHERE question_id = #{questionId}")
    int deleteAllQuestionPoints(@Param("questionId") Long questionId);

    /** 按模块取启用知识点，便于筛选时只展示该模块可用的项。 */
    @Select({
            "<script>",
            "SELECT DISTINCT kp.id AS pointId, kp.name AS pointName",
            "FROM im_question_point qp",
            "INNER JOIN im_knowledge_point kp ON kp.id = qp.point_id AND kp.status = 0",
            "INNER JOIN im_question q ON q.id = qp.question_id AND q.status = 0",
            "WHERE q.module_id = #{moduleId}",
            "ORDER BY kp.name ASC",
            "</script>"
    })
    List<Map<String, Object>> listPointsByModuleId(@Param("moduleId") Long moduleId);
}
