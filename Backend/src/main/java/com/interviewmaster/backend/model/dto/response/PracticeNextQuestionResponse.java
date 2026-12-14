package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

@Data
public class PracticeNextQuestionResponse {

    private Long questionId;

    private Long moduleId;

    private String moduleName;

    private String mode;

    private Integer type;

    private String typeText;

    private Integer difficulty;

    private String difficultyText;

    private String stem;

    private List<OptionItem> options;

    private Integer progressCurrent;

    private Integer progressTotal;

    private Integer progressPercent;

    private Boolean hasPrev;

    private Boolean hasNext;

    /** 本人是否已收藏该题（12-C），供详情页直接渲染收藏态。 */
    private Boolean favorited;

    /** 该题的结构化知识点（12-A）；无关系时为空，前端回退展示 tags。 */
    private List<PracticeQuestionPageResponse.PointItem> points;

    @Data
    public static class OptionItem {

        private String key;

        private String text;
    }
}
