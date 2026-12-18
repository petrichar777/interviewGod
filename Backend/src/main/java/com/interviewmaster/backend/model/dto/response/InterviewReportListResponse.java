package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

@Data
public class InterviewReportListResponse {

    private List<ReportItem> list;

    private Integer page;

    private Integer size;

    private Integer total;

    /** 已评估场次（平均分分母） */
    private Integer scoredCount;

    /** 当前筛选条件下的全量平均分（IM-04） */
    private Integer avgScore;

    /** 当前筛选条件下的全量最高分（IM-04） */
    private Integer maxScore;

    @Data
    public static class ReportItem {

        private Long sessionId;

        private String title;

        private String mode;

        private String style;

        private Integer totalScore;

        private String finishedAt;

        /** 实际作答轮数（T-17：报告头部展示「N 轮」） */
        private Integer turnCount;

        /** 岗位能力覆盖率（T-17：0-100） */
        private Integer coverageRate;

        /** 是否专项续练场次（T-17：专项排除出全局列表，字段用于详情页标注） */
        private Boolean isRetrain;

        /** 专项来源会话 ID */
        private Long retrainFromSessionId;
    }
}
