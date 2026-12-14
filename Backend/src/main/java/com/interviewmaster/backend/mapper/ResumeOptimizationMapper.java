package com.interviewmaster.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.interviewmaster.backend.model.entity.ResumeOptimization;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ResumeOptimizationMapper extends BaseMapper<ResumeOptimization> {

    @Select("SELECT * FROM im_resume_optimization WHERE user_id = #{userId} ORDER BY id DESC LIMIT 1")
    ResumeOptimization selectLatestByUserId(@Param("userId") Long userId);

    /**
     * 按 task_id + user_id 精确查询。
     * 旧实现用 selectLatestByUserId 兜底，用户先后提交任务 A、B 后轮询 A 会永久返回 NOT_FOUND。
     */
    @Select("SELECT * FROM im_resume_optimization WHERE task_id = #{taskId} AND user_id = #{userId} LIMIT 1")
    ResumeOptimization selectByTaskIdAndUserId(@Param("taskId") String taskId, @Param("userId") Long userId);

    /**
     * 终态条件写（11-D）：只允许 PROCESSING 进入一次终态。
     *
     * <p>返回 0 表示任务已有终态（重复回调、超时与完成竞争），调用方不得覆盖结果，
     * 也不应把未落库的终态刷进缓存。</p>
     */
    @Update("UPDATE im_resume_optimization SET status = #{status}, result_json = #{resultJson}, error_message = #{errorMessage}, updated_at = NOW() "
            + "WHERE task_id = #{taskId} AND status = 'PROCESSING'")
    int updateResultByTaskId(@Param("taskId") String taskId,
                             @Param("status") String status,
                             @Param("resultJson") String resultJson,
                             @Param("errorMessage") String errorMessage);

    /**
     * 历史版本列表（RS-05）：只取已完成、有结果的记录，供多份简历并列查看与维度对比。
     */
    @Select("SELECT * FROM im_resume_optimization WHERE user_id = #{userId} AND status = 'DONE' "
            + "AND result_json IS NOT NULL ORDER BY id DESC LIMIT #{limit}")
    List<ResumeOptimization> listDoneByUserId(@Param("userId") Long userId, @Param("limit") int limit);
}
