package com.interviewmaster.backend.model.dto.response;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * 衍生专项会话（T-17）。
 *
 * <p>专项结论只在来源报告的「由本场衍生」区展示，不与全场次混排。</p>
 */
@Data
public class DerivedSessionsResponse {

    private List<Item> items = new ArrayList<>();

    @Data
    public static class Item {

        /** 专项会话 ID */
        private Long sessionId;

        private String title;

        private String finishedAt;

        /** 实际作答轮数 */
        private Integer turnCount;

        /** 专项总分 */
        private Integer totalScore;
    }
}
