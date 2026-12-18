package com.interviewmaster.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.interviewmaster.backend.model.entity.QuestionFavorite;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface QuestionFavoriteMapper extends BaseMapper<QuestionFavorite> {

    /** 重复收藏不新增记录（唯一索引兜底）。 */
    @Insert("INSERT INTO im_question_favorite (user_id, question_id, created_at) VALUES (#{userId}, #{questionId}, NOW()) "
            + "ON DUPLICATE KEY UPDATE created_at = created_at")
    int insertIgnore(@Param("userId") Long userId, @Param("questionId") Long questionId);

    @Delete("DELETE FROM im_question_favorite WHERE user_id = #{userId} AND question_id = #{questionId}")
    int deleteByUserAndQuestion(@Param("userId") Long userId, @Param("questionId") Long questionId);

    @Select("SELECT COUNT(*) FROM im_question_favorite WHERE user_id = #{userId}")
    Long countByUser(@Param("userId") Long userId);

    @Select("SELECT COUNT(*) FROM im_question_favorite WHERE user_id = #{userId} AND question_id = #{questionId}")
    Long countByUserAndQuestion(@Param("userId") Long userId, @Param("questionId") Long questionId);

    /** 批量返回收藏状态，避免列表逐条查询。 */
    @Select({
            "<script>",
            "SELECT question_id AS questionId",
            "FROM im_question_favorite",
            "WHERE user_id = #{userId}",
            "AND question_id IN",
            "<foreach collection='questionIds' item='questionId' open='(' separator=',' close=')'>",
            "#{questionId}",
            "</foreach>",
            "</script>"
    })
    List<Long> listFavoritedQuestionIds(@Param("userId") Long userId, @Param("questionIds") List<Long> questionIds);

    /**
     * 本人收藏分页：按收藏时间倒序。
     *
     * <p>题目下架后仍返回该行，但 available=0，前端不提供再次开练入口。</p>
     */
    @Select({
            "<script>",
            "SELECT f.question_id AS questionId, f.created_at AS favoritedAt,",
            "       q.module_id AS moduleId, m.name AS moduleName,",
            "       q.type AS type, q.difficulty AS difficulty, q.stem AS stem,",
            "       CASE WHEN q.status = 0 AND q.type IN (1,2,3) AND (m.status IS NULL OR m.status = 0) THEN 1 ELSE 0 END AS available",
            "FROM im_question_favorite f",
            "INNER JOIN im_question q ON q.id = f.question_id",
            "LEFT JOIN im_question_module m ON m.id = q.module_id",
            "WHERE f.user_id = #{userId}",
            "<if test='moduleId != null'>",
            "  AND q.module_id = #{moduleId}",
            "</if>",
            "ORDER BY f.created_at DESC, f.id DESC",
            "LIMIT #{offset}, #{limit}",
            "</script>"
    })
    List<Map<String, Object>> listFavoritesPaged(@Param("userId") Long userId,
                                                 @Param("moduleId") Long moduleId,
                                                 @Param("offset") int offset,
                                                 @Param("limit") int limit);

    @Select({
            "<script>",
            "SELECT COUNT(*)",
            "FROM im_question_favorite f",
            "INNER JOIN im_question q ON q.id = f.question_id",
            "WHERE f.user_id = #{userId}",
            "<if test='moduleId != null'>",
            "  AND q.module_id = #{moduleId}",
            "</if>",
            "</script>"
    })
    int countFavorites(@Param("userId") Long userId, @Param("moduleId") Long moduleId);
}
