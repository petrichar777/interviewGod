package com.interviewmaster.backend.model.dto.request;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * 资料预检提交（T-11 / FR-04）。
 *
 * <p>「跳过」与「回答」走同一个接口：用 {@code skipped=true} 表示直接开始面试，
 * 服务端仍然会落库预检结果并生成开场，不做两套分支。</p>
 */
@Data
public class InterviewPrecheckRequest {

    /** 用户对澄清问题的回答，可为空 */
    private List<Answer> answers = new ArrayList<>();

    /** true 表示用户跳过预检，直接开始面试 */
    private Boolean skipped;

    @Data
    public static class Answer {

        /** 对应的问题正文 */
        private String question;

        /** 用户的回答 */
        private String answer;
    }
}
