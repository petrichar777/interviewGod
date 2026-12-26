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

    /** 事务内锁定模型行：与渠道行按固定顺序加锁，避免并发停用/激活产生已绑定但停用状态 */
    @Select("SELECT * FROM im_ai_model WHERE id = #{id} FOR UPDATE")
    AiModel selectModelByIdForUpdate(@Param("id") Long id);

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

    /**
     * 目录同步写入：同渠道同 modelId 已存在时刷新目录字段与真实元数据，
     * 新快照缺失的字段用 COALESCE 保留已有证据，不覆盖已探测确认的能力。
     */
    @Insert("INSERT INTO im_ai_model (channel_id, model_id, display_name, source, catalog_status, "
            + "context_tokens, max_output_tokens, streaming, json_mode, metadata_evidence, "
            + "last_seen_at, created_at, updated_at) "
            + "VALUES (#{channelId}, #{modelId}, #{displayName}, #{source}, 'PRESENT', "
            + "#{contextTokens,jdbcType=INTEGER}, #{maxOutputTokens,jdbcType=INTEGER}, "
            + "#{streaming,jdbcType=TINYINT}, #{jsonMode,jdbcType=TINYINT}, "
            + "#{metadataEvidence,jdbcType=VARCHAR}, #{seenAt}, NOW(), NOW()) "
            + "ON DUPLICATE KEY UPDATE display_name = VALUES(display_name), source = VALUES(source), "
            + "catalog_status = 'PRESENT', "
            + "context_tokens = COALESCE(VALUES(context_tokens), context_tokens), "
            + "max_output_tokens = COALESCE(VALUES(max_output_tokens), max_output_tokens), "
            + "streaming = COALESCE(VALUES(streaming), streaming), "
            + "json_mode = COALESCE(VALUES(json_mode), json_mode), "
            + "metadata_evidence = COALESCE(VALUES(metadata_evidence), metadata_evidence), "
            + "last_seen_at = VALUES(last_seen_at), updated_at = NOW()")
    int upsertCatalogModel(@Param("channelId") Long channelId,
                           @Param("modelId") String modelId,
                           @Param("displayName") String displayName,
                           @Param("source") String source,
                           @Param("contextTokens") Integer contextTokens,
                           @Param("maxOutputTokens") Integer maxOutputTokens,
                           @Param("streaming") Boolean streaming,
                           @Param("jsonMode") Boolean jsonMode,
                           @Param("metadataEvidence") String metadataEvidence,
                           @Param("seenAt") LocalDateTime seenAt);

    /** 手工添加模型：来源标记 MANUAL，未验证；同渠道同 ID 已存在时不覆盖自动目录。 */
    @Insert("INSERT IGNORE INTO im_ai_model (channel_id, model_id, display_name, source, catalog_status, "
            + "context_tokens, max_output_tokens, metadata_evidence, enabled, created_at, updated_at) "
            + "VALUES (#{channelId}, #{modelId}, #{displayName}, 'MANUAL', 'UNKNOWN', "
            + "#{contextTokens,jdbcType=INTEGER}, #{maxOutputTokens,jdbcType=INTEGER}, "
            + "#{metadataEvidence,jdbcType=VARCHAR}, 1, NOW(), NOW())")
    int insertManualModel(@Param("channelId") Long channelId,
                          @Param("modelId") String modelId,
                          @Param("displayName") String displayName,
                          @Param("contextTokens") Integer contextTokens,
                          @Param("maxOutputTokens") Integer maxOutputTokens,
                          @Param("metadataEvidence") String metadataEvidence);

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

    /** 维护带官方依据的输出/上下文预算元数据；调用方必须先校验 metadataEvidence 非空 */
    @Update("UPDATE im_ai_model SET context_tokens = COALESCE(#{contextTokens,jdbcType=INTEGER}, context_tokens), "
            + "max_output_tokens = COALESCE(#{maxOutputTokens,jdbcType=INTEGER}, max_output_tokens), "
            + "metadata_evidence = #{metadataEvidence,jdbcType=VARCHAR}, updated_at = NOW() WHERE id = #{id}")
    int updateMetadata(@Param("id") Long id,
                       @Param("contextTokens") Integer contextTokens,
                       @Param("maxOutputTokens") Integer maxOutputTokens,
                       @Param("metadataEvidence") String metadataEvidence);

    /** 探测成功/明确失败后记录本次验证到的流式/JSON 能力，不覆盖未知（null） */
    @Update("UPDATE im_ai_model SET streaming = COALESCE(#{streaming,jdbcType=TINYINT}, streaming), "
            + "json_mode = COALESCE(#{jsonMode,jdbcType=TINYINT}, json_mode), updated_at = NOW() WHERE id = #{id}")
    int updateVerifiedCapabilities(@Param("id") Long id,
                                   @Param("streaming") Boolean streaming,
                                   @Param("jsonMode") Boolean jsonMode);

    /** 某模型是否被任一用途绑定（使用中禁止停用） */
    @Select("SELECT COUNT(*) FROM im_ai_model_binding WHERE model_record_id = #{modelId}")
    long countBindings(@Param("modelId") Long modelId);

    /** 该渠道下是否已有模型被绑定（使用中禁止停用渠道） */
    @Select("SELECT COUNT(*) FROM im_ai_model_binding b "
            + "INNER JOIN im_ai_model m ON m.id = b.model_record_id "
            + "WHERE m.channel_id = #{channelId}")
    long countBindingsByChannel(@Param("channelId") Long channelId);
}
