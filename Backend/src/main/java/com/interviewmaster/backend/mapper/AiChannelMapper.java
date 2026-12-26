package com.interviewmaster.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.interviewmaster.backend.model.entity.AiChannel;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface AiChannelMapper extends BaseMapper<AiChannel> {

    @Select("SELECT * FROM im_ai_channel WHERE id = #{id}")
    AiChannel selectChannelById(@Param("id") Long id);

    /** 事务内锁定渠道行：启停、绑定激活按固定锁顺序串行校验状态 */
    @Select("SELECT * FROM im_ai_channel WHERE id = #{id} FOR UPDATE")
    AiChannel selectChannelByIdForUpdate(@Param("id") Long id);

    @Select("SELECT * FROM im_ai_channel WHERE name = #{name} LIMIT 1")
    AiChannel selectByName(@Param("name") String name);

    /**
     * 渠道分页：排序按更新时间倒序，搜索只匹配名称/厂商/URL。
     */
    @Select("<script>"
            + "SELECT * FROM im_ai_channel"
            + "<where>"
            + "<if test='q != null and q != \"\"'>"
            + " AND (name LIKE CONCAT('%', #{q}, '%') OR provider_code LIKE CONCAT('%', #{q}, '%')"
            + " OR base_url LIKE CONCAT('%', #{q}, '%'))"
            + "</if>"
            + "</where>"
            + " ORDER BY updated_at DESC, id DESC"
            + " LIMIT #{size} OFFSET #{offset}"
            + "</script>")
    List<AiChannel> selectPage(@Param("q") String q, @Param("offset") int offset, @Param("size") int size);

    @Select("<script>"
            + "SELECT COUNT(*) FROM im_ai_channel"
            + "<where>"
            + "<if test='q != null and q != \"\"'>"
            + " AND (name LIKE CONCAT('%', #{q}, '%') OR provider_code LIKE CONCAT('%', #{q}, '%')"
            + " OR base_url LIKE CONCAT('%', #{q}, '%'))"
            + "</if>"
            + "</where>"
            + "</script>")
    long countPage(@Param("q") String q);

    /**
     * 改名/启停：要求 revision 匹配（CAS），成功后 revision 自增。
     *
     * @return 1 更新成功；0 版本冲突或渠道不存在
     */
    @Update("UPDATE im_ai_channel SET name = #{name}, enabled = #{enabled}, revision = revision + 1 "
            + "WHERE id = #{id} AND revision = #{revision}")
    int updateNameAndEnabled(@Param("id") Long id,
                             @Param("name") String name,
                             @Param("enabled") Integer enabled,
                             @Param("revision") Integer revision);

    @Update("UPDATE im_ai_channel SET catalog_last_success_at = #{successAt}, catalog_last_attempt_at = #{attemptAt}, "
            + "catalog_source = #{source}, catalog_last_error = NULL "
            + "WHERE id = #{id}")
    int markCatalogSuccess(@Param("id") Long id,
                           @Param("successAt") LocalDateTime successAt,
                           @Param("attemptAt") LocalDateTime attemptAt,
                           @Param("source") String source);

    @Update("UPDATE im_ai_channel SET catalog_last_attempt_at = #{attemptAt}, catalog_last_error = #{errorCode} "
            + "WHERE id = #{id}")
    int markCatalogFailure(@Param("id") Long id,
                           @Param("attemptAt") LocalDateTime attemptAt,
                           @Param("errorCode") String errorCode);

    /** 账号目录接口明确不存在（404/405）或预设不支持：记录尝试并明确来源为 MANUAL */
    @Update("UPDATE im_ai_channel SET catalog_last_attempt_at = #{attemptAt}, "
            + "catalog_source = 'MANUAL', catalog_last_error = 'NOT_SUPPORTED' WHERE id = #{id}")
    int markCatalogUnsupported(@Param("id") Long id, @Param("attemptAt") LocalDateTime attemptAt);
}
