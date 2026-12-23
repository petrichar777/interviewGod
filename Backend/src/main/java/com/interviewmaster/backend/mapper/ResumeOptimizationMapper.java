package com.interviewmaster.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.interviewmaster.backend.model.entity.ResumeOptimization;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Insert;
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
     * 赠送额度一次性原子退款（BE-03）：在单条 UPDATE 中同时完成
     * 「标记任务已退款」与「归还用户赠送额度」，避免先标记后释放的崩溃窗口。
     *
     * @return 1 表示本次实际退还；0 表示已退过、任务非 FAILED 或用户不存在
     */
    @Update("UPDATE im_resume_optimization ro "
            + "INNER JOIN im_user u ON u.id = ro.user_id "
            + "SET ro.quota_refunded = 1, u.extra_resume_quota = u.extra_resume_quota + 1 "
            + "WHERE ro.task_id = #{taskId} AND ro.user_id = #{userId} "
            + "AND ro.status = 'FAILED' AND ro.quota_refunded = 0 AND ro.quota_hold = 'EXTRA'")
    int refundExtraQuotaOnce(@Param("taskId") String taskId, @Param("userId") Long userId);

    // ── BE-03 / R03：每日额度持久化占用事实（im_resume_daily_quota）──

    /** 确保当日额度行存在（主键 user_id + quota_date）。 */
    @Insert("INSERT IGNORE INTO im_resume_daily_quota (user_id, quota_date, used_count) "
            + "VALUES (#{userId}, #{quotaDate}, 0)")
    int ensureDailyQuotaRow(@Param("userId") Long userId, @Param("quotaDate") LocalDate quotaDate);

    /**
     * Q01：账本无当日记录时原子初始化（已存在则不覆盖）。
     * 初始值来自旧 Redis 当日用量快照，并发新请求不会把占用增量当作旧用量。
     */
    @Insert("INSERT IGNORE INTO im_resume_daily_quota (user_id, quota_date, used_count) "
            + "VALUES (#{userId}, #{quotaDate}, #{usedCount})")
    int insertDailyQuotaIfAbsent(@Param("userId") Long userId,
                                 @Param("quotaDate") LocalDate quotaDate,
                                 @Param("usedCount") int usedCount);

    /**
     * 原子占用一次每日额度：仅当当日已用次数小于上限时自增。
     *
     * @return 1 表示占用成功；0 表示当日额度已用完
     */
    @Update("UPDATE im_resume_daily_quota SET used_count = used_count + 1 "
            + "WHERE user_id = #{userId} AND quota_date = #{quotaDate} AND used_count < #{max}")
    int tryIncrementDailyQuota(@Param("userId") Long userId,
                               @Param("quotaDate") LocalDate quotaDate,
                               @Param("max") int max);

    /** 归还一次当日额度（仅用于同进程内的失败补偿，不用于任务退款幂等）。 */
    @Update("UPDATE im_resume_daily_quota SET used_count = CASE WHEN used_count > 0 THEN used_count - 1 ELSE 0 END "
            + "WHERE user_id = #{userId} AND quota_date = #{quotaDate}")
    int decrementDailyQuota(@Param("userId") Long userId, @Param("quotaDate") LocalDate quotaDate);

    @Select("SELECT used_count FROM im_resume_daily_quota WHERE user_id = #{userId} AND quota_date = #{quotaDate}")
    Integer selectDailyUsed(@Param("userId") Long userId, @Param("quotaDate") LocalDate quotaDate);

    /**
     * 提升当日已用次数到至少 usedCount（只增不减），用于把 Redis 中旧版本用量
     * 或丢键前的真实计数迁入账本，避免首个新请求把旧用量归零（Q01）。
     */
    @Update("UPDATE im_resume_daily_quota SET used_count = GREATEST(used_count, #{usedCount}) "
            + "WHERE user_id = #{userId} AND quota_date = #{quotaDate}")
    int raiseDailyQuotaUsed(@Param("userId") Long userId,
                            @Param("quotaDate") LocalDate quotaDate,
                            @Param("usedCount") int usedCount);

    /**
     * 每日额度按任务行幂等退款：单条 UPDATE 同时完成
     * 「标记任务已退款」与「按任务占用事实扣减当日计数」。
     *
     * <p>Redis 丢失计数不会导致误减其他任务的占用；重复回调/标记丢失时
     * 由 {@code quota_refunded = 0} 条件保证只退一次。</p>
     *
     * @return 1 表示本次实际退还；0 表示已退过、任务非 FAILED 或占用来源不一致
     */
    @Update("UPDATE im_resume_optimization ro "
            + "INNER JOIN im_resume_daily_quota q "
            + "ON q.user_id = ro.user_id AND q.quota_date = #{holdDate} "
            + "SET ro.quota_refunded = 1, "
            + "q.used_count = CASE WHEN q.used_count > 0 THEN q.used_count - 1 ELSE 0 END "
            + "WHERE ro.task_id = #{taskId} AND ro.user_id = #{userId} "
            + "AND ro.status = 'FAILED' AND ro.quota_refunded = 0 AND ro.quota_hold = #{quotaHold}")
    int refundDailyQuotaOnce(@Param("taskId") String taskId,
                             @Param("userId") Long userId,
                             @Param("holdDate") LocalDate holdDate,
                             @Param("quotaHold") String quotaHold);

    // ── Q04：同步接口额度占用/补偿持久事实（im_resume_quota_operation）──
    // refund_state: 0 占用中 / 1 已退款 / 2 已成功消费 / 3 待重试退款

    @Insert("INSERT INTO im_resume_quota_operation (op_id, user_id, quota_hold, refund_state) "
            + "VALUES (#{opId}, #{userId}, #{quotaHold}, 0)")
    int insertQuotaOperation(@Param("opId") String opId,
                             @Param("userId") Long userId,
                             @Param("quotaHold") String quotaHold);

    @Update("UPDATE im_resume_quota_operation SET refund_state = 3 "
            + "WHERE op_id = #{opId} AND user_id = #{userId} AND refund_state = 0")
    int markQuotaOperationRefundPending(@Param("opId") String opId, @Param("userId") Long userId);

    @Select("SELECT refund_state FROM im_resume_quota_operation "
            + "WHERE op_id = #{opId} AND user_id = #{userId} LIMIT 1")
    Integer selectQuotaOperationState(@Param("opId") String opId, @Param("userId") Long userId);

    @Update("UPDATE im_resume_quota_operation SET refund_state = 2 "
            + "WHERE op_id = #{opId} AND user_id = #{userId} AND refund_state = 0")
    int markQuotaOperationConsumed(@Param("opId") String opId, @Param("userId") Long userId);

    @Update("UPDATE im_resume_quota_operation o "
            + "INNER JOIN im_user u ON u.id = o.user_id "
            + "SET o.refund_state = 1, u.extra_resume_quota = u.extra_resume_quota + 1 "
            + "WHERE o.op_id = #{opId} AND o.user_id = #{userId} "
            + "AND o.refund_state IN (0, 3) AND o.quota_hold = 'EXTRA'")
    int refundExtraQuotaOperationOnce(@Param("opId") String opId, @Param("userId") Long userId);

    @Update("UPDATE im_resume_quota_operation o "
            + "INNER JOIN im_resume_daily_quota q "
            + "ON q.user_id = o.user_id AND q.quota_date = #{holdDate} "
            + "SET o.refund_state = 1, "
            + "q.used_count = CASE WHEN q.used_count > 0 THEN q.used_count - 1 ELSE 0 END "
            + "WHERE o.op_id = #{opId} AND o.user_id = #{userId} "
            + "AND o.refund_state IN (0, 3) AND o.quota_hold = #{quotaHold}")
    int refundDailyQuotaOperationOnce(@Param("opId") String opId,
                                      @Param("userId") Long userId,
                                      @Param("holdDate") LocalDate holdDate,
                                      @Param("quotaHold") String quotaHold);

    @Select("SELECT op_id AS opId, user_id AS userId, quota_hold AS quotaHold, refund_state AS refundState "
            + "FROM im_resume_quota_operation "
            + "WHERE user_id = #{userId} AND (refund_state = 3 OR (refund_state = 0 AND created_at < #{staleBefore})) "
            + "ORDER BY id ASC LIMIT 20")
    List<Map<String, Object>> listRecoverableQuotaOperations(@Param("userId") Long userId,
                                                              @Param("staleBefore") LocalDateTime staleBefore);

    /**
     * 历史版本列表（RS-05）：只取已完成、有结果的记录，供多份简历并列查看与维度对比。
     */
    @Select("SELECT * FROM im_resume_optimization WHERE user_id = #{userId} AND status = 'DONE' "
            + "AND result_json IS NOT NULL ORDER BY id DESC LIMIT #{limit}")
    List<ResumeOptimization> listDoneByUserId(@Param("userId") Long userId, @Param("limit") int limit);
}
