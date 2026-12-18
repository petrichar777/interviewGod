package com.interviewmaster.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.interviewmaster.backend.model.entity.Question;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

@Mapper
public interface QuestionMapper extends BaseMapper<Question> {

    /** 发布/编辑前在当前事务内锁定最新题目行，避免并发发布与陈旧实体覆盖。 */
    @Select("SELECT * FROM im_question WHERE id = #{questionId} FOR UPDATE")
    Question selectByIdForUpdate(@Param("questionId") Long questionId);

    /** 仅允许草稿（status=2）进入启用（status=0），并发重复发布只成功一次。 */
    @Update("UPDATE im_question SET status = 0, updated_at = NOW() WHERE id = #{questionId} AND status = 2")
    int publishDraftConditional(@Param("questionId") Long questionId);

    @Select("<script>" +
            "SELECT module_id AS moduleId, COUNT(*) AS cnt " +
            "FROM im_question " +
            "WHERE module_id IN <foreach collection='moduleIds' item='id' open='(' separator=',' close=')'>#{id}</foreach> " +
            "GROUP BY module_id" +
            "</script>")
    List<Map<String, Object>> countByModuleIds(List<Long> moduleIds);

    /**
     * 按关键词搜索题目（T-16 题库映射）：题干、分析、标签任一命中即算命中。
     *
     * <p>可答口径（11-B）：{@code im_question.status = 0}（0 启用 / 1 停用 / 2 草稿），
     * 模块未停用，且为可作答题型。题库搜索、面试相关题共用本查询，
     * 因此搜到的题必须与能进入作答的题完全一致。</p>
     */
    @Select("<script>" +
            "SELECT q.id AS id, q.module_id AS moduleId, q.stem AS stem, q.difficulty AS difficulty " +
            "FROM im_question q " +
            "INNER JOIN im_question_module m ON m.id = q.module_id AND m.status = 0 " +
            "WHERE q.status = 0 " +
            "AND q.type IN (1, 2, 3) " +
            "AND (q.stem LIKE CONCAT('%', #{keyword}, '%') " +
            "     OR q.analysis LIKE CONCAT('%', #{keyword}, '%') " +
            "     OR q.tags LIKE CONCAT('%', #{keyword}, '%')) " +
            "ORDER BY q.difficulty ASC, q.id ASC " +
            "LIMIT #{limit}" +
            "</script>")
    List<Map<String, Object>> searchByKeyword(@Param("keyword") String keyword, @Param("limit") int limit);

    /**
     * 可答题目分页组合查询（12-B）：模块、难度、关键词、知识点同时生效。
     *
     * <p>过滤与分页全部下推到 SQL，条件与 {@link #searchByKeyword} 保持一致。</p>
     */
    @Select({
            "<script>",
            "SELECT q.id AS id, q.module_id AS moduleId, m.name AS moduleName,",
            "       q.type AS type, q.difficulty AS difficulty, q.stem AS stem, q.tags AS tags",
            "FROM im_question q",
            "INNER JOIN im_question_module m ON m.id = q.module_id AND m.status = 0",
            "WHERE q.status = 0",
            "AND q.type IN (1, 2, 3)",
            "<if test='keyword != null and keyword != \"\"'>",
            "  AND (q.stem LIKE CONCAT('%', #{keyword}, '%')",
            "       OR q.analysis LIKE CONCAT('%', #{keyword}, '%')",
            "       OR q.tags LIKE CONCAT('%', #{keyword}, '%'))",
            "</if>",
            "<if test='moduleId != null'>",
            "  AND q.module_id = #{moduleId}",
            "</if>",
            "<if test='difficulty != null'>",
            "  AND q.difficulty = #{difficulty}",
            "</if>",
            "<if test='pointId != null'>",
            "  AND EXISTS (SELECT 1 FROM im_question_point qp WHERE qp.question_id = q.id AND qp.point_id = #{pointId})",
            "</if>",
            "ORDER BY q.module_id ASC, q.difficulty ASC, q.id ASC",
            "LIMIT #{offset}, #{limit}",
            "</script>"
    })
    List<Map<String, Object>> listAnswerableQuestionsPaged(@Param("keyword") String keyword,
                                                          @Param("moduleId") Long moduleId,
                                                          @Param("difficulty") Integer difficulty,
                                                          @Param("pointId") Long pointId,
                                                          @Param("offset") int offset,
                                                          @Param("limit") int limit);

    /** 与 {@link #listAnswerableQuestionsPaged} 同条件的总数，保证翻页总量一致。 */
    @Select({
            "<script>",
            "SELECT COUNT(*)",
            "FROM im_question q",
            "INNER JOIN im_question_module m ON m.id = q.module_id AND m.status = 0",
            "WHERE q.status = 0",
            "AND q.type IN (1, 2, 3)",
            "<if test='keyword != null and keyword != \"\"'>",
            "  AND (q.stem LIKE CONCAT('%', #{keyword}, '%')",
            "       OR q.analysis LIKE CONCAT('%', #{keyword}, '%')",
            "       OR q.tags LIKE CONCAT('%', #{keyword}, '%'))",
            "</if>",
            "<if test='moduleId != null'>",
            "  AND q.module_id = #{moduleId}",
            "</if>",
            "<if test='difficulty != null'>",
            "  AND q.difficulty = #{difficulty}",
            "</if>",
            "<if test='pointId != null'>",
            "  AND EXISTS (SELECT 1 FROM im_question_point qp WHERE qp.question_id = q.id AND qp.point_id = #{pointId})",
            "</if>",
            "</script>"
    })
    int countAnswerableQuestions(@Param("keyword") String keyword,
                                 @Param("moduleId") Long moduleId,
                                 @Param("difficulty") Integer difficulty,
                                 @Param("pointId") Long pointId);
}
