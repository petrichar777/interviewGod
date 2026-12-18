package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

@Data
public class PracticeSubmitAnswerResponse {

    private Boolean correct;

    private List<String> correctAnswers;

    private List<String> explanations;

    private List<String> tags;

    private Boolean autoAddedToMistakes;

    private Boolean autoRemovedFromMistakes;

    private Boolean hasNext;

    private Boolean finished;

    /** 本次提交标识（11-B）；历史客户端未传时为 null。 */
    private String attemptId;

    /**
     * 判题快照是否可用（B03）：旧版作答记录没有快照列时为 false，
     * 前端据此提示「正确答案与解析取自当前题目」。
     */
    private Boolean snapshotAvailable;
}
