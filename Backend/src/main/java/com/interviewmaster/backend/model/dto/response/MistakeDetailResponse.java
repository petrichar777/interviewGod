package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

@Data
public class MistakeDetailResponse {

    private Long questionId;
    private boolean favorited;

    private Long moduleId;

    private String moduleName;

    private Integer type;

    private Integer difficulty;

    private String stem;

    private List<OptionItem> options;

    private List<String> correctAnswers;

    private List<String> explanations;

    private List<String> tags;

    private String lastWrongAt;

    private List<String> lastWrongAnswers;

    /** 12-A：结构化知识点；无关系时为空，前端回退展示 tags。 */
    private List<String> points;

    /** 12-D 学习档案字段，未填写时为默认值；移出错题本后仍保留。 */
    private String reasonCode;

    private String note;

    private Boolean starred;

    private Integer mastery;

    private String studyUpdatedAt;

    @Data
    public static class OptionItem {

        private String key;

        private String text;
    }
}
