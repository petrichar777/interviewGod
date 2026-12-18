package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

/** 本人收藏分页（12-C）：题目下架后仍保留记录，但 available=false 且不再提供开练入口。 */
@Data
public class PracticeFavoriteListResponse {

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

        private String typeText;

        private Integer difficulty;

        private String difficultyText;

        private String stem;

        private Boolean available;

        private String favoritedAt;
    }
}
