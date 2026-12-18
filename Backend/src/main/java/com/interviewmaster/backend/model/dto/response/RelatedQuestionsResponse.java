package com.interviewmaster.backend.model.dto.response;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * 能力 → 题库映射结果（T-16 / EX-12）。
 *
 * <p>题目按能力关键词做模糊匹配；没有命中时 count 为 0，前端据此把「去题库练相关题」置灰。</p>
 */
@Data
public class RelatedQuestionsResponse {

    /** 映射的能力项 */
    private String ability;

    /** 匹配到的题目数 */
    private int count;

    /** 匹配到的题目（精简字段） */
    private List<Question> questions = new ArrayList<>();

    /** 跳转目标：题库列表页（能力标签缺失，先落到列表页做关键词检索） */
    private String practicePath;

    @Data
    public static class Question {

        private Long id;

        private Long moduleId;

        /** 题干摘要（≤80 字） */
        private String stem;

        private Integer difficulty;

        /** 命中的关键词 */
        private String matchedKeyword;
    }
}
