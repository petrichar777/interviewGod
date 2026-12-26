package com.interviewmaster.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.interviewmaster.backend.model.entity.AiModelBinding;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface AiModelBindingMapper extends BaseMapper<AiModelBinding> {

    @Select("SELECT * FROM im_ai_model_binding WHERE purpose = #{purpose} LIMIT 1")
    AiModelBinding selectByPurpose(@Param("purpose") String purpose);

    /** 事务内锁定某用途绑定行，串行化激活/恢复并保证 CAS 基于最新版本 */
    @Select("SELECT * FROM im_ai_model_binding WHERE purpose = #{purpose} LIMIT 1 FOR UPDATE")
    AiModelBinding selectByPurposeForUpdate(@Param("purpose") String purpose);

    /**
     * 绑定行不存在时创建（revision=0，显式 legacy），存在时不做任何修改。
     * 唯一键冲突时静默跳过，因此并发激活也只会成功一次。
     */
    @Insert("INSERT IGNORE INTO im_ai_model_binding (purpose, model_record_id, revision, updated_by) "
            + "VALUES (#{purpose}, #{modelRecordId}, 0, #{actorId})")
    int insertIfAbsent(@Param("purpose") String purpose,
                       @Param("modelRecordId") Long modelRecordId,
                       @Param("actorId") Long actorId);

    /**
     * CAS 切换用途绑定：只有当前 revision 与页面一致才更新，成功后 revision+1。
     *
     * @return 1 成功；0 版本冲突（并发提交只有一方成功）
     */
    @Update("UPDATE im_ai_model_binding SET model_record_id = #{modelRecordId}, revision = revision + 1, "
            + "updated_by = #{actorId}, updated_at = NOW() "
            + "WHERE purpose = #{purpose} AND revision = #{revision}")
    int casUpdate(@Param("purpose") String purpose,
                  @Param("modelRecordId") Long modelRecordId,
                  @Param("revision") Integer revision,
                  @Param("actorId") Long actorId);
}
