package com.interviewmaster.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.interviewmaster.backend.model.entity.AiModelProbe;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AiModelProbeMapper extends BaseMapper<AiModelProbe> {

    @Select("SELECT * FROM im_ai_model_probe WHERE id = #{id}")
    AiModelProbe selectProbeById(@Param("id") Long id);

    /**
     * 最近一条仍然有效、且成功、且用途/渠道版本/模型都匹配当前候选的探测证据。
     * 渠道 rotate 或改名导致 revision 变化后，旧探测自动失效。
     */
    @Select("SELECT * FROM im_ai_model_probe "
            + "WHERE model_record_id = #{modelRecordId} AND purpose = #{purpose} "
            + "AND channel_revision = #{channelRevision} AND status = 'PASS' "
            + "AND expires_at > #{now} "
            + "ORDER BY id DESC LIMIT 1")
    AiModelProbe selectValidProbe(@Param("modelRecordId") Long modelRecordId,
                                  @Param("purpose") String purpose,
                                  @Param("channelRevision") Integer channelRevision,
                                  @Param("now") LocalDateTime now);
}
