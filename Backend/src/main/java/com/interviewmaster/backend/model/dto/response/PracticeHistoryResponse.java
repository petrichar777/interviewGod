package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

/**
 * 本人某题的作答历史（12-E）。
 *
 * <p>只读既有记录，不用当前答案重判旧记录；旧记录没有用时则 timeCostMs 为 null。</p>
 */
@Data
public class PracticeHistoryResponse {

    private Long questionId;

    private List<Item> list;

    private Integer page;

    private Integer size;

    private Integer total;

    @Data
    public static class Item {

        private Long recordId;

        private List<String> answers;

        private Boolean correct;

        private Long timeCostMs;

        private String answeredAt;
    }
}
