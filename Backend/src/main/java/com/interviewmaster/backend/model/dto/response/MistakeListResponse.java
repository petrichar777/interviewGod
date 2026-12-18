package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

@Data
public class MistakeListResponse {

    private List<Item> list;

    private Integer page;

    private Integer size;

    private Integer total;

    @Data
    public static class Item {

        private Long questionId;

        private Long moduleId;

        private String moduleName;

        private Integer type;

        private Integer difficulty;

        private String stem;

        private String lastWrongAt;

        /** 12-A：结构化知识点；无关系时为空，前端回退展示 tags。 */
        private List<String> points;

        /** 12-D 学习档案字段，未填写时为默认值。 */
        private String reasonCode;

        private String note;

        private Boolean starred;

        private Integer mastery;
    }
}
