package com.interviewmaster.backend.mapper;

import java.util.List;
import java.time.LocalDateTime;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PracticeMapper {

    /** 可答口径与题库检索一致：启用且为可作答题型（11-B）。 */
    @Select("SELECT COUNT(*) FROM im_question WHERE module_id = #{moduleId} AND status = 0 AND type IN (1, 2, 3)")
    Long countAvailableQuestionByModuleId(@Param("moduleId") Long moduleId);

    @Select({
            "<script>",
            "SELECT module_id AS moduleId, COUNT(*) AS total",
            "FROM im_question",
            "WHERE status = 0",
            "AND type IN (1, 2, 3)",
            "AND module_id IN",
            "<foreach collection='moduleIds' item='moduleId' open='(' separator=',' close=')'>",
            "#{moduleId}",
            "</foreach>",
            "GROUP BY module_id",
            "</script>"
    })
    List<Map<String, Object>> countAvailableQuestionByModuleIds(@Param("moduleIds") List<Long> moduleIds);

    @Select("""
            SELECT COUNT(DISTINCT pr.question_id)
            FROM im_practice_record pr
            INNER JOIN im_question q ON q.id = pr.question_id AND q.module_id = pr.module_id
                AND q.status = 0 AND q.type IN (1, 2, 3)
            WHERE pr.user_id = #{userId} AND pr.module_id = #{moduleId}
            """)
    Long countDoneQuestionByUserAndModule(@Param("userId") Long userId, @Param("moduleId") Long moduleId);

    @Select({
            "<script>",
            "SELECT pr.module_id AS moduleId, COUNT(DISTINCT pr.question_id) AS total",
            "FROM im_practice_record pr",
            "INNER JOIN im_question q ON q.id = pr.question_id AND q.module_id = pr.module_id",
            "  AND q.status = 0 AND q.type IN (1, 2, 3)",
            "WHERE pr.user_id = #{userId}",
            "AND pr.module_id IN",
            "<foreach collection='moduleIds' item='moduleId' open='(' separator=',' close=')'>",
            "#{moduleId}",
            "</foreach>",
            "GROUP BY pr.module_id",
            "</script>"
    })
    List<Map<String, Object>> countDoneQuestionByUserAndModuleIds(@Param("userId") Long userId, @Param("moduleIds") List<Long> moduleIds);

    @Select("""
            SELECT DISTINCT type
            FROM im_question
            WHERE module_id = #{moduleId} AND status = 0
            ORDER BY type ASC
            """)
    List<Integer> listQuestionTypesByModuleId(@Param("moduleId") Long moduleId);

    @Select({
            "<script>",
            "SELECT module_id AS moduleId, type AS type",
            "FROM im_question",
            "WHERE status = 0",
            "AND type IN (1, 2, 3)",
            "AND module_id IN",
            "<foreach collection='moduleIds' item='moduleId' open='(' separator=',' close=')'>",
            "#{moduleId}",
            "</foreach>",
            "GROUP BY module_id, type",
            "ORDER BY module_id ASC, type ASC",
            "</script>"
    })
    List<Map<String, Object>> listQuestionTypeRowsByModuleIds(@Param("moduleIds") List<Long> moduleIds);

    @Select("""
            SELECT DISTINCT question_id
            FROM im_practice_record
            WHERE user_id = #{userId} AND module_id = #{moduleId}
            """)
    List<Long> listDoneQuestionIdsByUserAndModule(@Param("userId") Long userId, @Param("moduleId") Long moduleId);

    @Select({
            "<script>",
            "SELECT DISTINCT question_id",
            "FROM im_practice_record",
            "WHERE user_id = #{userId}",
            "AND question_id IN",
            "<foreach collection='questionIds' item='questionId' open='(' separator=',' close=')'>",
            "#{questionId}",
            "</foreach>",
            "</script>"
    })
    List<Long> listDoneQuestionIdsByUserAndQuestionIds(@Param("userId") Long userId, @Param("questionIds") List<Long> questionIds);

    /**
     * 写入一条作答记录（11-B / B03）。
     *
     * <p>刻意不使用 {@code ON DUPLICATE KEY UPDATE}：其影响行数受连接参数
     * {@code useAffectedRows/CLIENT_FOUND_ROWS} 影响，无法可靠区分「首次插入」与
     * 「唯一键冲突」。改用普通 INSERT，由调用方捕获唯一键冲突后回读原结果。</p>
     *
     * <p>{@code correctAnswers/autoAddedMistake/autoRemovedMistake} 为判题结果快照，
     * 供重试回放时还原原结果（题目事后被编辑也不改变历史判定）。</p>
     */
    @Insert("""
            INSERT INTO im_practice_record(user_id, module_id, question_id, attempt_id, answers, is_correct,
                                           time_cost_ms, answered_at, correct_answers, auto_added_mistake, auto_removed_mistake, analysis_snapshot, tags_snapshot, mode_snapshot)
            VALUES(#{userId}, #{moduleId}, #{questionId}, #{attemptId}, #{answers}, #{isCorrect},
                   #{timeCostMs}, #{answeredAt}, #{correctAnswers}, #{autoAddedMistake}, #{autoRemovedMistake}, #{analysisSnapshot}, #{tagsSnapshot}, #{modeSnapshot})
            """)
    int insertPracticeRecord(@Param("userId") Long userId,
                             @Param("moduleId") Long moduleId,
                             @Param("questionId") Long questionId,
                             @Param("attemptId") String attemptId,
                             @Param("answers") String answers,
                             @Param("isCorrect") Integer isCorrect,
                             @Param("timeCostMs") Long timeCostMs,
                             @Param("answeredAt") LocalDateTime answeredAt,
                             @Param("correctAnswers") String correctAnswers,
                             @Param("autoAddedMistake") Integer autoAddedMistake,
                             @Param("autoRemovedMistake") Integer autoRemovedMistake,
                             @Param("analysisSnapshot") String analysisSnapshot,
                             @Param("tagsSnapshot") String tagsSnapshot,
                             @Param("modeSnapshot") String modeSnapshot);

    /** 按提交标识回读原判题结果，用于幂等重试。 */
    @Select("""
            SELECT question_id AS questionId, answers AS answers, is_correct AS isCorrect,
                   time_cost_ms AS timeCostMs, answered_at AS answeredAt,
                   correct_answers AS correctAnswers, analysis_snapshot AS analysisSnapshot,
                   tags_snapshot AS tagsSnapshot, mode_snapshot AS modeSnapshot,
                   auto_added_mistake AS autoAddedMistake,
                   auto_removed_mistake AS autoRemovedMistake
            FROM im_practice_record
            WHERE user_id = #{userId} AND attempt_id = #{attemptId}
            LIMIT 1
            """)
    Map<String, Object> selectByUserAndAttemptId(@Param("userId") Long userId,
                                                 @Param("attemptId") String attemptId);

    /**
     * 唯一键冲突后的当前读（加锁），确保能看到竞争事务已提交的行。
     *
     * <p>普通快照读在 REPEATABLE READ 下可能读不到并发提交的新行。</p>
     */
    @Select("""
            SELECT question_id AS questionId, answers AS answers, is_correct AS isCorrect,
                   time_cost_ms AS timeCostMs, answered_at AS answeredAt,
                   correct_answers AS correctAnswers, analysis_snapshot AS analysisSnapshot,
                   tags_snapshot AS tagsSnapshot, mode_snapshot AS modeSnapshot,
                   auto_added_mistake AS autoAddedMistake,
                   auto_removed_mistake AS autoRemovedMistake
            FROM im_practice_record
            WHERE user_id = #{userId} AND attempt_id = #{attemptId}
            LIMIT 1
            FOR UPDATE
            """)
    Map<String, Object> selectByUserAndAttemptIdForUpdate(@Param("userId") Long userId,
                                                          @Param("attemptId") String attemptId);

    /** 本人某题的作答历史（12-E）：只读既有记录，不用当前答案重判旧记录。 */
    @Select("""
            SELECT id AS id, answers AS answers, is_correct AS isCorrect,
                   time_cost_ms AS timeCostMs, answered_at AS answeredAt
            FROM im_practice_record
            WHERE user_id = #{userId} AND question_id = #{questionId}
            ORDER BY answered_at DESC, id DESC
            LIMIT #{offset}, #{limit}
            """)
    List<Map<String, Object>> listPracticeHistoryPaged(@Param("userId") Long userId,
                                                       @Param("questionId") Long questionId,
                                                       @Param("offset") int offset,
                                                       @Param("limit") int limit);

    @Select("""
            SELECT COUNT(*)
            FROM im_practice_record
            WHERE user_id = #{userId} AND question_id = #{questionId}
            """)
    int countPracticeHistory(@Param("userId") Long userId, @Param("questionId") Long questionId);

    @Select("SELECT COALESCE(SUM(time_cost_ms), 0) FROM im_practice_record WHERE user_id = #{userId}")
    Long sumPracticeTimeMsByUserId(@Param("userId") Long userId);

    /**
     * 本周作答聚合（13-A）：时间区间由服务层按 Asia/Shanghai 周一零点计算，左闭右开。
     *
     * <p>完成题数按 {@code COUNT(DISTINCT question_id)}，重做同题不虚增；
     * 正确率分母为有效作答次数（幂等提交已保证同一次只落一条）。</p>
     */
    @Select("""
            SELECT COUNT(*) AS practiceCount,
                   COUNT(DISTINCT question_id) AS doneCount,
                   COALESCE(SUM(is_correct), 0) AS correctCount,
                   COALESCE(SUM(time_cost_ms), 0) AS totalTimeMs,
                   COUNT(DISTINCT DATE(answered_at)) AS activeDays
            FROM im_practice_record
            WHERE user_id = #{userId}
              AND answered_at >= #{start}
              AND answered_at < #{end}
            """)
    Map<String, Object> selectWeekPracticeStats(@Param("userId") Long userId,
                                                @Param("start") LocalDateTime start,
                                                @Param("end") LocalDateTime end);

    /**
     * 薄弱知识点（13-B）：近 30 天每道题「最后一次有效结果」，按知识点汇总。
     *
     * <p>只统计当前可答且有启用知识点的题目；一题在同一知识点只算一次。
     * 至少 {@code minSamples} 道不同题且至少有 1 道错题才进入排行：
     * 全部答对的知识点不算薄弱点，避免推荐依据与实际表现不符。
     * 排序：错误率降序 → 错题数降序 → 知识点 ID 升序（结果稳定）。</p>
     */
    @Select("""
            SELECT qp.point_id AS pointId,
                   kp.name AS pointName,
                   COUNT(*) AS sampleCount,
                   SUM(CASE WHEN last_result.is_correct = 0 THEN 1 ELSE 0 END) AS wrongCount
            FROM (
                SELECT pr.question_id AS question_id, pr.is_correct AS is_correct
                FROM im_practice_record pr
                INNER JOIN (
                    SELECT question_id, MAX(id) AS max_id
                    FROM im_practice_record
                    WHERE user_id = #{userId} AND answered_at >= #{since}
                    GROUP BY question_id
                ) latest ON latest.max_id = pr.id
            ) last_result
            INNER JOIN im_question q ON q.id = last_result.question_id AND q.status = 0 AND q.type IN (1, 2, 3)
            INNER JOIN im_question_module m ON m.id = q.module_id AND m.status = 0
            INNER JOIN im_question_point qp ON qp.question_id = last_result.question_id
            INNER JOIN im_knowledge_point kp ON kp.id = qp.point_id AND kp.status = 0
            GROUP BY qp.point_id, kp.name
            HAVING COUNT(*) >= #{minSamples}
               AND SUM(CASE WHEN last_result.is_correct = 0 THEN 1 ELSE 0 END) > 0
            ORDER BY (SUM(CASE WHEN last_result.is_correct = 0 THEN 1 ELSE 0 END) / COUNT(*)) DESC,
                     SUM(CASE WHEN last_result.is_correct = 0 THEN 1 ELSE 0 END) DESC,
                     qp.point_id ASC
            LIMIT #{limit}
            """)
    List<Map<String, Object>> listWeakPointStats(@Param("userId") Long userId,
                                                 @Param("since") LocalDateTime since,
                                                 @Param("minSamples") int minSamples,
                                                 @Param("limit") int limit);

    /** 某知识点当前可练题数（13-B）：无题时不提供开始按钮，直接回到题库列表。 */
    @Select("""
            SELECT COUNT(DISTINCT q.id)
            FROM im_question q
            INNER JOIN im_question_point qp ON qp.question_id = q.id
            INNER JOIN im_question_module m ON m.id = q.module_id AND m.status = 0
            WHERE qp.point_id = #{pointId} AND q.status = 0 AND q.type IN (1, 2, 3)
            """)
    Long countAvailableQuestionByPointId(@Param("pointId") Long pointId);

    /** 重点且未掌握的错题数（13-B 今日任务）：只算当前仍在错题本且可答的题。 */
    @Select("""
            SELECT COUNT(DISTINCT q.id)
            FROM im_user_mistake um
            INNER JOIN im_mistake_study st ON st.user_id = um.user_id AND st.question_id = um.question_id
            INNER JOIN im_question q ON q.id = um.question_id AND q.status = 0 AND q.type IN (1, 2, 3)
            INNER JOIN im_question_module m ON m.id = q.module_id AND m.status = 0
            WHERE um.user_id = #{userId} AND st.starred = 1 AND st.mastery < 2
            """)
    Long countStarredUnmasteredMistakes(@Param("userId") Long userId);

    /**
     * 最近一次有效作答（13-C）：题目与模块仍需可答，否则视为失效，前端回到题库列表。
     *
     * @return moduleId / questionId / answeredAt；无记录返回 null
     */
    @Select("""
            SELECT pr.module_id AS moduleId, pr.question_id AS questionId, pr.answered_at AS answeredAt
            FROM im_practice_record pr
            INNER JOIN im_question q ON q.id = pr.question_id AND q.status = 0 AND q.type IN (1, 2, 3)
            INNER JOIN im_question_module m ON m.id = pr.module_id AND m.status = 0
            WHERE pr.user_id = #{userId}
            ORDER BY pr.id DESC
            LIMIT 1
            """)
    Map<String, Object> selectLatestValidPractice(@Param("userId") Long userId);

    /**
     * 模块内下一道未做过的题（13-C）：按题库一致顺序（题目 ID 升序）。
     *
     * @return 下一题 ID；该模块已全部做完返回 null，此时不引导重复提交最后一题
     */
    @Select("""
            SELECT q.id
            FROM im_question q
            WHERE q.module_id = #{moduleId}
              AND q.status = 0
              AND q.type IN (1, 2, 3)
              AND NOT EXISTS (
                  SELECT 1 FROM im_practice_record pr
                  WHERE pr.user_id = #{userId} AND pr.question_id = q.id
              )
            ORDER BY q.id ASC
            LIMIT 1
            """)
    Long selectNextUnansweredQuestionId(@Param("userId") Long userId, @Param("moduleId") Long moduleId);

    @Select("""
            SELECT MAX(answered_at)
            FROM im_practice_record
            WHERE user_id = #{userId} AND question_id = #{questionId} AND is_correct = 0
            """)
    LocalDateTime getLastWrongAt(@Param("userId") Long userId, @Param("questionId") Long questionId);

    @Select({
            "<script>",
            "SELECT question_id AS questionId, MAX(answered_at) AS lastWrongAt",
            "FROM im_practice_record",
            "WHERE user_id = #{userId}",
            "AND is_correct = 0",
            "AND question_id IN",
            "<foreach collection='questionIds' item='questionId' open='(' separator=',' close=')'>",
            "#{questionId}",
            "</foreach>",
            "GROUP BY question_id",
            "</script>"
    })
    List<Map<String, Object>> listLastWrongAtByQuestionIds(@Param("userId") Long userId, @Param("questionIds") List<Long> questionIds);

    @Select("""
            SELECT answers
            FROM im_practice_record
            WHERE user_id = #{userId} AND question_id = #{questionId} AND is_correct = 0
            ORDER BY answered_at DESC, id DESC
            LIMIT 1
            """)
    String getLastWrongAnswers(@Param("userId") Long userId, @Param("questionId") Long questionId);

    @Select({
            "<script>",
            "SELECT q.id",
            "FROM im_question q",
            "INNER JOIN im_question_module qm ON qm.id = q.module_id AND qm.status = 0",
            "INNER JOIN im_user_mistake m ON m.question_id = q.id AND m.user_id = #{userId}",
            "LEFT JOIN im_mistake_study st ON st.question_id = q.id AND st.user_id = #{userId}",
            "LEFT JOIN (",
            "  SELECT question_id, MAX(answered_at) AS last_wrong_at",
            "  FROM im_practice_record",
            "  WHERE user_id = #{userId} AND is_correct = 0",
            "  GROUP BY question_id",
            ") p ON q.id = p.question_id",
            "WHERE q.status = 0",
            "AND q.type IN (1, 2, 3)",
            "AND q.id IN",
            "<foreach collection='questionIds' item='qid' open='(' separator=',' close=')'>",
            "  #{qid}",
            "</foreach>",
            "<if test='moduleId != null'>",
            "  AND q.module_id = #{moduleId}",
            "</if>",
            "<if test='reasonCode != null and reasonCode != \"\"'>",
            "  AND st.reason_code = #{reasonCode}",
            "</if>",
            "<if test='starred != null'>",
            "  AND st.starred = #{starred}",
            "</if>",
            "<if test='mastery != null'>",
            "  AND st.mastery = #{mastery}",
            "</if>",
            "ORDER BY",
            "<choose>",
            "  <when test='sortBy == \"module\"'>q.module_id ASC, COALESCE(p.last_wrong_at, m.created_at) DESC</when>",
            "  <when test='sortBy == \"difficulty_desc\"'>q.difficulty DESC, COALESCE(p.last_wrong_at, m.created_at) DESC</when>",
            "  <when test='sortBy == \"difficulty_asc\"'>q.difficulty ASC, COALESCE(p.last_wrong_at, m.created_at) DESC</when>",
            "  <otherwise>COALESCE(p.last_wrong_at, m.created_at) DESC, q.id DESC</otherwise>",
            "</choose>",
            "LIMIT #{offset}, #{limit}",
            "</script>"
    })
    List<Long> listMistakeQuestionIdsPaged(@Param("userId") Long userId,
                                            @Param("questionIds") List<Long> questionIds,
                                            @Param("moduleId") Long moduleId,
                                            @Param("reasonCode") String reasonCode,
                                            @Param("starred") Integer starred,
                                            @Param("mastery") Integer mastery,
                                            @Param("offset") int offset,
                                            @Param("limit") int limit,
                                            @Param("sortBy") String sortBy);

    @Select({
            "<script>",
            "SELECT COUNT(*)",
            "FROM im_question q",
            "INNER JOIN im_question_module qm ON qm.id = q.module_id AND qm.status = 0",
            "INNER JOIN im_user_mistake m ON m.question_id = q.id AND m.user_id = #{userId}",
            "LEFT JOIN im_mistake_study st ON st.question_id = q.id AND st.user_id = #{userId}",
            "WHERE q.status = 0",
            "AND q.type IN (1, 2, 3)",
            "AND q.id IN",
            "<foreach collection='questionIds' item='qid' open='(' separator=',' close=')'>",
            "  #{qid}",
            "</foreach>",
            "<if test='moduleId != null'>",
            "  AND q.module_id = #{moduleId}",
            "</if>",
            "<if test='reasonCode != null and reasonCode != \"\"'>",
            "  AND st.reason_code = #{reasonCode}",
            "</if>",
            "<if test='starred != null'>",
            "  AND st.starred = #{starred}",
            "</if>",
            "<if test='mastery != null'>",
            "  AND st.mastery = #{mastery}",
            "</if>",
            "</script>"
    })
    int countMistakeQuestions(@Param("userId") Long userId,
                               @Param("questionIds") List<Long> questionIds,
                               @Param("moduleId") Long moduleId,
                               @Param("reasonCode") String reasonCode,
                               @Param("starred") Integer starred,
                               @Param("mastery") Integer mastery);

    @Select({
            "<script>",
            "SELECT",
            "  q.module_id AS moduleId,",
            "  COUNT(DISTINCT q.id) AS mistakeCount,",
            "  COUNT(pr.id) AS totalAttempts,",
            "  SUM(CASE WHEN pr.is_correct = 1 THEN 1 ELSE 0 END) AS correctAttempts",
            "FROM im_question q",
            "LEFT JOIN im_practice_record pr ON pr.question_id = q.id AND pr.user_id = #{userId}",
            "WHERE q.id IN",
            "<foreach collection='questionIds' item='qid' open='(' separator=',' close=')'>",
            "#{qid}",
            "</foreach>",
            "GROUP BY q.module_id",
            "ORDER BY mistakeCount DESC",
            "<if test='limit != null'>",
            "LIMIT #{limit}",
            "</if>",
            "</script>"
    })
    List<Map<String, Object>> listMistakeModuleStats(@Param("userId") Long userId,
                                                      @Param("questionIds") List<Long> questionIds,
                                                      @Param("limit") Integer limit);
}
