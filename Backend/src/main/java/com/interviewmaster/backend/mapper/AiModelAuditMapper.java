package com.interviewmaster.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.interviewmaster.backend.model.entity.AiModelAudit;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AiModelAuditMapper extends BaseMapper<AiModelAudit> {

    @Select("SELECT * FROM im_ai_model_audit WHERE id = #{id}")
    AiModelAudit selectAuditById(@Param("id") Long id);

    @Select("<script>"
            + "SELECT * FROM im_ai_model_audit"
            + "<where>"
            + "<if test='purpose != null and purpose != \"\"'> AND purpose = #{purpose}</if>"
            + "</where>"
            + " ORDER BY id DESC"
            + " LIMIT #{size} OFFSET #{offset}"
            + "</script>")
    List<AiModelAudit> selectPage(@Param("purpose") String purpose,
                                  @Param("offset") int offset,
                                  @Param("size") int size);

    @Select("<script>"
            + "SELECT COUNT(*) FROM im_ai_model_audit"
            + "<where>"
            + "<if test='purpose != null and purpose != \"\"'> AND purpose = #{purpose}</if>"
            + "</where>"
            + "</script>")
    long countPage(@Param("purpose") String purpose);
}
