package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

@Data
public class InterviewSessionDetailResponse {

    private Long sessionId;

    private String sessionCode;

    private String title;

    private String mode;

    private String style;

    private String status;

    private String welcomeText;

    private AlgoFlow algoFlow;

    /** 阶段进度与时长预期（IM-07），综合与算法模式均返回 */
    private SessionStageFlow stageFlow;

    private String startedAt;

    private String finishedAt;

    /** true 表示简历/JD 上下文已丢失且无法从库中恢复（IM-03），前端需提示补录或新建 */
    private Boolean contextIncomplete;

    /** 当前阶段（T-02）；历史会话为 null，前端按旧版渲染 */
    private String interviewPhase;
    /** 训练双模（T-06）：FULL_SIM / TRAINING */
    private String simulationMode;

    /** 本场生效的功能位（T-03） */
    private InterviewFeatureFlags featureFlags;

    /** 面试场景（T-05）：历史会话为默认值 中级/一面/空 */
    private String targetLevel;

    private String interviewRound;

    private String targetCompany;

    /** 训练模式下「提示」剩余次数（T-10），全真模式恒为 0 */
    private Integer hintRemaining;

    /** 训练模式下「换个角度问」剩余次数（T-10） */
    private Integer rephraseRemaining;

    /** 各轮实际作答用时（毫秒，T-09），key 为轮次；仅展示，不计入总分 */
    private java.util.Map<Integer, Long> questionDurations;

    /** 预检载荷（T-11）：brief、覆盖清单与澄清问题 */
    private InterviewPrecheck precheck;

    /** 轮次计划（T-12）：计划几轮、每轮考什么、已覆盖多少 */
    private InterviewTurnPlanResponse turnPlan;

    /** 本场是否降级（T-14）：预检未完成或功能位未放开，按固定轮次进行 */
    private Boolean degraded;

    /** 本场是否专项续练（T-17）：报告头部标「专项练习」 */
    private Boolean retrain;

    /** 专项来源会话 ID（T-17）：来源报告的「由本场衍生」区用 */
    private Long retrainFromSessionId;

    /** 降级说明，可为空 */
    private String degradedReason;

    /** 训练辅助小结（T-10）：提示/跳过次数与被跳过的能力项，全真模式为 0 */
    private InterviewTrainingSummary trainingSummary;

    @Data
    public static class AlgoFlow {

        private Boolean enabled;

        private List<String> steps;

        private Integer currentStep;
    }
}
