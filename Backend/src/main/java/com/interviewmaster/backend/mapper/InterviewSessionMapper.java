package com.interviewmaster.backend.mapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface InterviewSessionMapper {

    @Insert("""
            INSERT INTO im_interview_session
            (id, user_id, title, resume_context, jd_text, target_level, interview_round, target_company,
             difficulty, focus, style, status, interview_phase, simulation_mode, retrain_from_session_id,
             started_at, created_at, updated_at)
            VALUES
            (#{sessionId}, #{userId}, #{title}, #{resumeContext}, #{jdText}, #{targetLevel}, #{interviewRound},
             #{targetCompany}, #{difficulty}, #{focus}, #{style}, 0, #{interviewPhase}, #{simulationMode},
             #{retrainFromSessionId},
             #{startedAt}, #{startedAt}, #{startedAt})
            """)
    int insertSession(@Param("sessionId") Long sessionId,
                      @Param("userId") Long userId,
                      @Param("title") String title,
                      @Param("resumeContext") String resumeContext,
                      @Param("jdText") String jdText,
                      @Param("targetLevel") String targetLevel,
                      @Param("interviewRound") String interviewRound,
                      @Param("targetCompany") String targetCompany,
                      @Param("difficulty") Integer difficulty,
                      @Param("focus") Integer focus,
                      @Param("style") Integer style,
                      @Param("interviewPhase") String interviewPhase,
                      @Param("simulationMode") String simulationMode,
                      @Param("retrainFromSessionId") Long retrainFromSessionId,
                      @Param("startedAt") String startedAt);

    /**
     * 反问记录落库（T-13）：reverse_qa_json。
     */
    @Update("UPDATE im_interview_session SET reverse_qa_json = #{reverseQa}, updated_at = NOW() WHERE id = #{sessionId}")
    int upsertReverseQa(@Param("sessionId") Long sessionId, @Param("reverseQa") String reverseQa);

    @Update("UPDATE im_interview_session SET reverse_qa_json = "
            + "JSON_MERGE_PATCH(COALESCE(reverse_qa_json, '{}'), #{patch}) WHERE id = #{sessionId}")
    int patchReverseQa(@Param("sessionId") Long sessionId, @Param("patch") String patch);

    /**
     * 预检产物落库（T-11）：brief_json 与 coverage_plan。
     */
    @Update("UPDATE im_interview_session SET brief_json = #{briefJson}, coverage_plan = #{coveragePlan}, updated_at = NOW() WHERE id = #{sessionId}")
    int upsertPrecheckArtifacts(@Param("sessionId") Long sessionId,
                                @Param("briefJson") String briefJson,
                                @Param("coveragePlan") String coveragePlan);

    /**
     * 阶段迁移落库（T-02）。Redis 过期后重建会话时靠该列还原流程位置。
     */
    @Update("UPDATE im_interview_session SET interview_phase = #{interviewPhase}, updated_at = NOW() WHERE id = #{sessionId}")
    int updateInterviewPhase(@Param("sessionId") Long sessionId,
                             @Param("interviewPhase") String interviewPhase);

    @Insert("""
            INSERT INTO im_interview_session
            (id, user_id, title, resume_context, jd_text, difficulty, focus, style, status, started_at, finished_at, created_at, updated_at)
            VALUES
            (#{sessionId}, #{userId}, #{title}, #{resumeContext}, #{jdText}, #{difficulty}, #{focus}, #{style}, 1, #{startedAt}, #{finishedAt}, #{startedAt}, #{finishedAt})
            ON DUPLICATE KEY UPDATE
                status = 1,
                finished_at = VALUES(finished_at),
                updated_at = VALUES(updated_at),
                resume_context = COALESCE(im_interview_session.resume_context, VALUES(resume_context)),
                jd_text = COALESCE(im_interview_session.jd_text, VALUES(jd_text))
            """)
    int upsertFinishedSession(@Param("sessionId") Long sessionId,
                              @Param("userId") Long userId,
                              @Param("title") String title,
                              @Param("resumeContext") String resumeContext,
                              @Param("jdText") String jdText,
                              @Param("difficulty") Integer difficulty,
                              @Param("focus") Integer focus,
                              @Param("style") Integer style,
                              @Param("startedAt") String startedAt,
                              @Param("finishedAt") String finishedAt);

    @Update("UPDATE im_interview_session SET evaluation = #{evaluation}, updated_at = NOW() WHERE id = #{sessionId}")
    int upsertEvaluation(@Param("sessionId") Long sessionId, @Param("evaluation") String evaluation);

    /**
     * 参考答法落库（T-15）：report_advice_json，关页面重开仍能读到已生成结果。
     */
    @Update("UPDATE im_interview_session SET report_advice_json = #{reportAdvice}, updated_at = NOW() WHERE id = #{sessionId}")
    int upsertReportAdvice(@Param("sessionId") Long sessionId, @Param("reportAdvice") String reportAdvice);

    @Update("UPDATE im_interview_session SET report_advice_json = "
            + "JSON_SET(COALESCE(report_advice_json, '{}'), #{path}, JSON_EXTRACT(#{item}, '$')) WHERE id = #{sessionId}")
    int putReportAdviceItem(@Param("sessionId") Long sessionId, @Param("path") String path, @Param("item") String item);

    /**
     * 覆盖清单落库（IM-08）：Redis 过期后重建会话时仍能恢复清单与覆盖率。
     */
    @Update("UPDATE im_interview_session SET coverage_plan = #{coveragePlan}, updated_at = NOW() WHERE id = #{sessionId}")
    int upsertCoveragePlan(@Param("sessionId") Long sessionId, @Param("coveragePlan") String coveragePlan);

    /**
     * 最近一场已完成且有评估结果的报告（13-D）：专项续练不进提醒。
     *
     * <p>只过滤完成状态不够：评估中或评估失败的场次没有报告可看，
     * 不能当作「已有报告」生成入口与提醒。</p>
     *
     * @return sessionId / title / finishedAt / evaluation；无记录返回 null
     */
    @Select("""
            SELECT id AS sessionId, title, finished_at AS finishedAt, evaluation
            FROM im_interview_session
            WHERE user_id = #{userId} AND status = 1 AND retrain_from_session_id IS NULL
              AND evaluation IS NOT NULL AND evaluation != '' AND JSON_VALID(evaluation)
              AND JSON_EXTRACT(evaluation, '$.totalScore') IS NOT NULL
            ORDER BY finished_at DESC, id DESC
            LIMIT 1
            """)
    Map<String, Object> selectLatestCompletedSession(@Param("userId") Long userId);

    /** 校验提醒对象归属：本人已完成且非专项整治的场次才允许忽略。 */
    @Select("""
            SELECT COUNT(*) FROM im_interview_session
            WHERE id = #{sessionId} AND user_id = #{userId} AND status = 1
              AND retrain_from_session_id IS NULL
            """)
    Long countCompletedSessionOfUser(@Param("userId") Long userId, @Param("sessionId") Long sessionId);

    @Select({
            "<script>",
            "SELECT COUNT(*) FROM im_interview_session",
            "WHERE user_id = #{userId} AND status = 1",
            // T-17：专项场次排除出全局统计（过滤必须下推到 SQL，不能事后过滤）
            "  AND retrain_from_session_id IS NULL",
            "<if test='mode != null'>",
            "  AND difficulty = #{difficulty}",
            "</if>",
            "</script>"
    })
    long countCompletedSessions(@Param("userId") Long userId,
                                @Param("mode") String mode,
                                @Param("difficulty") Integer difficulty);

    /**
     * 报告页统计口径（IM-04）：在 SQL 内按筛选条件全量聚合，
     * 避免前端只对当前页 8 条求平均导致翻页后数值跳变。
     * JSON_VALID 兜底：历史脏数据不参与聚合，也不让整条查询失败。
     */
    @Select({
            "<script>",
            "SELECT COUNT(*) AS scoredCount,",
            "  AVG(CAST(JSON_UNQUOTE(JSON_EXTRACT(evaluation, '$.totalScore')) AS DECIMAL(6,2))) AS avgScore,",
            "  MAX(CAST(JSON_UNQUOTE(JSON_EXTRACT(evaluation, '$.totalScore')) AS DECIMAL(6,2))) AS maxScore",
            "FROM im_interview_session",
            "WHERE user_id = #{userId} AND status = 1",
            // T-17：专项场次排除出全局统计
            "  AND retrain_from_session_id IS NULL",
            "  AND evaluation IS NOT NULL AND evaluation != '' AND JSON_VALID(evaluation)",
            "  AND JSON_EXTRACT(evaluation, '$.totalScore') IS NOT NULL",
            "<if test='mode != null'>",
            "  AND difficulty = #{difficulty}",
            "</if>",
            "</script>"
    })
    Map<String, Object> aggregateScores(@Param("userId") Long userId,
                                        @Param("mode") String mode,
                                        @Param("difficulty") Integer difficulty);

    @Select({
            "<script>",
            // T-17：专项排除出全局列表，并带出轮次/覆盖率/专项标记
            "SELECT s.id, s.title, s.difficulty, s.focus, s.style, s.evaluation, s.finished_at,",
            "  s.retrain_from_session_id AS retrainFromSessionId,",
            "  (SELECT COUNT(DISTINCT m.turn_no) FROM im_interview_message m",
            "     WHERE m.session_id = s.id AND m.role = 'user') AS answeredTurns",
            "FROM im_interview_session s",
            "WHERE s.user_id = #{userId} AND s.status = 1",
            "  AND s.retrain_from_session_id IS NULL",
            "<if test='mode != null'>",
            "  AND s.difficulty = #{difficulty}",
            "</if>",
            "ORDER BY s.finished_at DESC",
            "LIMIT #{offset}, #{limit}",
            "</script>"
    })
    List<Map<String, Object>> listCompletedSessions(@Param("userId") Long userId,
                                                     @Param("mode") String mode,
                                                     @Param("difficulty") Integer difficulty,
                                                     @Param("offset") int offset,
                                                     @Param("limit") int limit);

    @Update("""
            UPDATE im_interview_session
            SET resume_context = COALESCE(#{resumeContext}, resume_context),
                jd_text = COALESCE(#{jdText}, jd_text),
                updated_at = NOW()
            WHERE id = #{sessionId}
            """)
    int updateContext(@Param("sessionId") Long sessionId,
                      @Param("resumeContext") String resumeContext,
                      @Param("jdText") String jdText);

    @Select("""
            SELECT id, user_id, title, resume_context, jd_text, target_level, interview_round, target_company,
                   brief_json, coverage_plan, difficulty, focus, style, status, evaluation, started_at, finished_at,
                   interview_phase, simulation_mode, reverse_qa_json, report_advice_json,
                   retrain_from_session_id, runtime_state_json
            FROM im_interview_session
            WHERE id = #{sessionId}
            """)
    Map<String, Object> selectSessionById(@Param("sessionId") Long sessionId);

    @Select("SELECT user_id, evaluation, report_advice_json FROM im_interview_session WHERE id = #{sessionId}")
    Map<String, Object> selectSampleReport(@Param("sessionId") Long sessionId);

    /** 原子合并运行状态，避免用时、训练动作、预检任务相互覆盖。 */
    @Update("UPDATE im_interview_session SET runtime_state_json = "
            + "JSON_MERGE_PATCH(COALESCE(runtime_state_json, '{}'), #{patch}) WHERE id = #{sessionId}")
    int patchRuntimeState(@Param("sessionId") Long sessionId, @Param("patch") String patch);

    /**
     * 衍生专项会话（T-17）：来源报告的「由本场衍生」区。
     */
    @Select({
            "SELECT s.id, s.title, s.finished_at, s.evaluation,",
            "  (SELECT COUNT(DISTINCT m.turn_no) FROM im_interview_message m",
            "     WHERE m.session_id = s.id AND m.role = 'user') AS answeredTurns",
            "FROM im_interview_session s",
            "WHERE s.user_id = #{userId} AND s.retrain_from_session_id = #{sourceSessionId}",
            "ORDER BY s.finished_at DESC"
    })
    List<Map<String, Object>> listDerivedRetrainSessions(@Param("userId") Long userId,
                                                          @Param("sourceSessionId") Long sourceSessionId);

    @Select({
            // T-17：专项排除出趋势；同时带出轮次，供前端做轮次差提示
            "SELECT s.id, s.title, s.difficulty, s.focus, s.evaluation, s.finished_at,",
            "  s.retrain_from_session_id AS retrainFromSessionId,",
            "  (SELECT COUNT(DISTINCT m.turn_no) FROM im_interview_message m",
            "     WHERE m.session_id = s.id AND m.role = 'user') AS answeredTurns",
            "FROM im_interview_session s",
            "WHERE s.user_id = #{userId} AND status = 1",
            "  AND s.retrain_from_session_id IS NULL",
            "  AND s.evaluation IS NOT NULL AND s.evaluation != ''",
            "ORDER BY s.finished_at DESC",
            "LIMIT #{limit}"
    })
    List<Map<String, Object>> listLatestScoredSessions(@Param("userId") Long userId, @Param("limit") int limit);

    /**
     * 降级触发次数（T-19 / FR-14）：走完问答流程却没有覆盖清单，即「没进入考纲驱动」——
     * 包含预检失败、预检被跳过、开关关闭三种情况。Redis 里的 coverageDriven 只有 2 天 TTL，
     * 事后查不到，所以这里直接看落库的 coverage_plan。
     */
    @Select("SELECT COUNT(*) FROM im_interview_session "
            + "WHERE created_at >= #{since} AND retrain_from_session_id IS NULL "
            + "AND (coverage_plan IS NULL OR coverage_plan = '[]' OR "
            + "JSON_UNQUOTE(JSON_EXTRACT(COALESCE(runtime_state_json, '{}'), '$.coverageDriven')) = 'false' OR "
            + "JSON_UNQUOTE(JSON_EXTRACT(COALESCE(runtime_state_json, '{}'), '$.ffCoverageDriven')) = 'false') "
            + "AND interview_phase IN ('QA', 'REVERSE_QA', 'EVALUATING')")
    long countDegradedSessions(@Param("since") LocalDateTime since);

    @Select("SELECT COUNT(*) FROM im_interview_session s WHERE s.created_at >= #{since} "
            + "AND s.retrain_from_session_id IS NULL AND EXISTS (SELECT 1 FROM im_interview_message m "
            + "WHERE m.session_id=s.id AND m.role='user' AND COALESCE(m.kind,'ANSWER') <> 'SKIP')")
    long countAnsweredSessions(@Param("since") LocalDateTime since);

    @Select("SELECT COUNT(*) FROM im_interview_session WHERE status=1 AND retrain_from_session_id IS NULL AND finished_at >= #{since}")
    long countFinishedSessions(@Param("since") LocalDateTime since);

    @Select("SELECT COUNT(*) FROM im_interview_session s WHERE s.created_at >= #{since} "
            + "AND s.status=1 AND s.retrain_from_session_id IS NULL AND EXISTS (SELECT 1 FROM im_interview_message m "
            + "WHERE m.session_id=s.id AND m.role='user' AND COALESCE(m.kind,'ANSWER') <> 'SKIP')")
    long countFinishedAnsweredSessions(@Param("since") LocalDateTime since);

    @Select("SELECT COALESCE(simulation_mode,'FULL_SIM') AS mode, COUNT(*) AS count, "
            + "AVG(CASE WHEN JSON_VALID(evaluation) THEN CAST(JSON_UNQUOTE(JSON_EXTRACT(evaluation,'$.totalScore')) AS DECIMAL(10,2)) END) AS avgScore "
            + "FROM im_interview_session WHERE status=1 AND retrain_from_session_id IS NULL AND finished_at >= #{since} "
            + "GROUP BY COALESCE(simulation_mode,'FULL_SIM')")
    List<Map<String, Object>> scoreStatsBySimulationMode(@Param("since") LocalDateTime since);

    /**
     * 轮次分布（T-19）：按实际作答轮数分档，8 轮及以上归入 8 档。
     * 专项场次排除，否则「固定 3 轮」会把分布压向 3。
     */
    @Select("""
            SELECT t.bucket AS bucket, COUNT(*) AS cnt
            FROM (
                SELECT LEAST((
                    SELECT COUNT(DISTINCT m.turn_no) FROM im_interview_message m
                    WHERE m.session_id = s.id AND m.role = 'user'
                ), 8) AS bucket
                FROM im_interview_session s
                WHERE s.status = 1
                  AND s.retrain_from_session_id IS NULL
                  AND s.finished_at >= #{since}
            ) t
            WHERE t.bucket > 0
            GROUP BY t.bucket
            ORDER BY t.bucket
            """)
    List<Map<String, Object>> turnDistribution(@Param("since") LocalDateTime since);
}
