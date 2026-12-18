package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

/** 错题学习档案（12-D）：独立于活动错题集合，移出错题本后仍保留。 */
@Data
public class MistakeStudyResponse {

    private Long questionId;

    private String reasonCode;

    private String reasonText;

    private String note;

    private Boolean starred;

    private Integer mastery;

    private String masteryText;

    private String updatedAt;

    /** 可选原因字典，供前端一次渲染。 */
    private List<ReasonOption> reasonOptions;

    @Data
    public static class ReasonOption {

        private String code;

        private String name;
    }
}
