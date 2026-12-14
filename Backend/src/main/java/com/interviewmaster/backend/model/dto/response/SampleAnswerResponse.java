package com.interviewmaster.backend.model.dto.response;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.Data;

/**
 * 参考答法（T-15 / FR-11 / D-3）。
 *
 * <p>与总分接口完全解耦：总分先返回，答法在后台异步生成，
 * 前端通过独立接口轮询拿结果。答法不参与任何评分计算。</p>
 */
@Data
public class SampleAnswerResponse {

    /** 维度名 → 答法状态 */
    private Map<String, Item> items = new LinkedHashMap<>();

    /** 已就绪的维度数 */
    private int readyCount;

    /** 维度总数 */
    private int totalCount;

    /**
     * 单个维度的参考答法。
     */
    @Data
    public static class Item {

        /** PENDING 生成中 / READY 已就绪 */
        private String status;

        /** ERROR / INSUFFICIENT / AVAILABLE 状态的说明。 */
        private String message;

        /** 参考答法正文（就绪后才有） */
        private String content;

        /** 三要素：应该怎么答的要点 */
        private List<String> keyPoints = new ArrayList<>();

        /** 证据锚点原文（≤2 条），供「你的原话 vs 建议表达」对照 */
        private List<String> evidenceQuotes = new ArrayList<>();
    }
}
