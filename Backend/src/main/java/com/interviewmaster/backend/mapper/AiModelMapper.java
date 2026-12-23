package com.interviewmaster.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.interviewmaster.backend.model.entity.AiModel;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface AiModelMapper extends BaseMapper<AiModel> {

    @Select("SELECT * FROM im_ai_model WHERE id = #{id}")
    AiModel selectModelById(@Param("id") Long id);

    @Select("SELECT * FROM im_ai_model WHERE channel_id = #{channelId} AND model_id = #{modelId} LIMIT 1")
    AiModel selectByChannelAndModelId(@Param("channelId") Long channelId, @Param("modelId") String modelId);

    /**
     * 目录快照分页：搜索同时匹配 modelId 与显示名；下架模型保留在列表中（catalog_status=MISSING）。
     */
    @Select("<script>"
            + "SELECT * FROM im_ai_model WHERE channel_id = #{channelId}"
            + "<if test='q != null and q != \"\"'>"
            + " AND (model_id LIKE CONCAT('%', #{q}, '%') OR display_name LIKE CONCAT('%', #{q}, '%'))"
            + "</if>"
            + " ORDER BY enabled DESC, model_id ASC"
            + " LIMIT #{size} OFFSET #{offset}"
            + "</script>")
    List<AiModel> selectPageByChannel(@Param("channelId") Long channelId,
                                      @Param("q") String q,
                                      @Param("offset") int offset,
                                      @Param("size") int size);

    @Select("<script>"
            + "SELECT COUNT(*) FROM im_ai_model WHERE channel_id = #{channelId}"
            + "<if test='q != null and q != \"\"'>"
            + " AND (model_id LIKE CONCAT('%', #{q}, '%') OR display_name LIKE CONCAT('%', #{q}, '%'))"
            + "</if>"
            + "</script>")
    long countPageByChannel(@Param("channelId") Long channelId, @Param("q") String q);

    /** 目录同步写入：同渠道同 modelId 已存在时只刷新目录字段，不覆盖手工能力标记与启停状态。 */
    @Insert("INSERT INTO im_ai_model (channel_id, model_id, display_name, source, catalog_status, "
            + "last_seen_at, created_at, updated_at) "
            + "VALUES (#{channelId}, #{modelId}, #{displayName}, #{source}, 'PRESENT', NOW(), NOW(), NOW()) "
            + "ON DUPLICATE KEY UPDATE display_name = VALUES(display_name), source = VALUES(source), "
            + "catalog_status = 'PRESENT', last_seen_at = NOW(), updated_at = NOW()")
    int upsertCatalogModel(@Param("channelId") Long channelId,
                           @Param("modelId") String modelId,
                           @Param("displayName") String displayName,
                           @Param("source") String source);

    /** 手工添加模型：来源标记 MANUAL，未验证；同渠道同 ID 已存在时不覆盖自动目录。 */
    @Insert("INSERT IGNORE INTO im_ai_model (channel_id, model_id, display_name, source, catalog_status, "
            + "enabled, created_at, updated_at) "
            + "VALUES (#{channelId}, #{modelId}, #{displayName}, 'MANUAL', 'UNKNOWN', 1, NOW(), NOW())")
    int insertManualModel(@Param("channelId") Long channelId,
                          @Param("modelId") String modelId,
                          @Param("displayName") String displayName);

    /**
     * 把本次目录同步中未出现的账号目录模型标记为 MISSING（只针对 ACCOUNT_API 来源，
     * 手工添加的模型不参与自动下架）。
     */
    @Update("UPDATE im_ai_model SET catalog_status = 'MISSING' "
            + "WHERE channel_id = #{channelId} AND source = 'ACCOUNT_API' AND catalog_status = 'PRESENT' "
            + "AND (last_seen_at IS NULL OR last_seen_at < #{seenAt})")
    int markMissing(@Param("channelId") Long channelId, @Param("seenAt") LocalDateTime seenAt);

    @Update("UPDATE im_ai_model SET enabled = #{enabled}, updated_at = NOW() WHERE id = #{id}")
    int updateEnabled(@Param("id") Long id, @Param("enabled") Integer enabled);

    /** 某模型是否被任一用途绑定（使用中禁止停用） */
    @Select("SELECT COUNT(*) FROM im_ai_model_binding WHERE model_record_id = #{modelId}")
    long countBindings(@Param("modelId") Long modelId);

    /** 该渠道下是否已有模型被绑定（使用中禁止停用渠道） */
    @Select("SELECT COUNT(*) FROM im_ai_model_binding b "
            + "INNER JOIN im_ai_model m ON m.id = b.model_record_id "
            + "WHERE m.channel_id = #{channelId}")
    long countBindingsByChannel(@Param("channelId") Long channelId);
}
