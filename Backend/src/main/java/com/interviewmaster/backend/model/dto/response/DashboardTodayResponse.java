package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

/**
 * 首页「今天先练什么」聚合（13-B / 13-C / 13-D）。
 *
 * <p>一次请求返回本周进度、周目标、薄弱知识点、今日任务、模块进度、
 * 最近学习、最近报告与复盘提醒。首屏只用本题数据，不发起任何 AI 请求。</p>
 */
@Data
public class DashboardTodayResponse {

    private DashboardWeekStatsResponse week;

    private LearningGoalResponse goal;

    /** 薄弱知识点排行：近 30 天每题最后一次结果，至少 3 道不同题。 */
    private List<WeakPoint> weakPoints;

    /** 今日任务：最多 3 项，同题去重，按真实可练数截断。 */
    private List<Task> tasks;

    /** 模块进度：仅返回当前可练的启用模块。 */
    private List<ModuleProgress> moduleProgress;

    /** 最近一次有效练习所在模块；题目或模块失效时为 null。 */
    private RecentLearning recentLearning;

    /** 最近一场已完成普通报告；无报告时为 null。 */
    private RecentReport recentReport;

    /** 复盘提醒：仅最近报告未关闭且仍在提醒窗口内时返回。 */
    private Reminder reminder;

    @Data
    public static class WeakPoint {

        private Long pointId;

        private String pointName;

        /** 参与统计的不同题目数。 */
        private Integer sampleCount;

        private Integer wrongCount;

        private Double correctRate;

        /** 该知识点当前可练题数，为 0 时不提供开始按钮。 */
        private Integer availableCount;

        /** 推荐原因文案，用真实样本数说明依据。 */
        private String reason;
    }

    @Data
    public static class Task {

        /** MISTAKE 重点错题 / WEAK_POINT 薄弱知识点 / MODULE 未完成模块。 */
        private String type;

        private String title;

        private String reason;

        private Integer availableCount;

        private String ctaText;

        /** 目标类型：MISTAKES / PRACTICE_POINT / PRACTICE_MODULE。 */
        private String actionType;

        private Long moduleId;

        private Long pointId;
    }

    @Data
    public static class ModuleProgress {

        private Long moduleId;

        private String moduleName;

        /** 所属分类（用于同名模块区分与方向筛选）；历史模块无关联时可能为空。 */
        private String categoryName;

        /** 所属学习方向编码与名称（题库方向，如 backend / 后端）。 */
        private String directionCode;

        private String directionName;

        private Integer availableCount;

        private Integer doneCount;

        private Integer progressPercent;

        private String ctaType;
    }

    @Data
    public static class RecentLearning {

        private Long moduleId;

        private String moduleName;

        /** 下一道未做题；该模块已全部做完时为 null，不再引导重复提交。 */
        private Long questionId;

        private String answeredAt;

        private Integer doneCount;

        private Integer availableCount;
    }

    @Data
    public static class RecentReport {

        private Long sessionId;

        private String title;

        private String finishedAt;

        private Double totalScore;
    }

    @Data
    public static class Reminder {

        private Long sessionId;

        private String title;

        private String finishedAt;

        private Double totalScore;
    }
}
