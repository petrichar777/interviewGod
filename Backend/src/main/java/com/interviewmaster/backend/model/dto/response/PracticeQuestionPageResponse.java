package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

/**
 * 可答题目分页结果（12-B）：模块、难度、关键词、知识点组合筛选。
 *
 * <p>总数与列表同条件，翻页总量一致；返回项只含列表所需字段，
 * 知识点通过批量查询填充，避免逐条查标签。</p>
 */
@Data
public class PracticeQuestionPageResponse {

    private List<Item> list;

    private Integer page;

    private Integer size;

    private Integer total;

    @Data
    public static class Item {

        private Long id;

        private Long moduleId;

        private String moduleName;

        private Integer type;

        private String typeText;

        private Integer difficulty;

        private String difficultyText;

        private String stem;

        private List<String> tags;

        private List<PointItem> points;

        private Boolean favorited;
    }

    @Data
    public static class PointItem {

        private Long id;

        private String name;
    }
}
