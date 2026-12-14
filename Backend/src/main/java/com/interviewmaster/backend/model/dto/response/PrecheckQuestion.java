package com.interviewmaster.backend.model.dto.response;

import lombok.Data;

/**
 * 预检澄清问题（T-11 / FR-04）：信息不足时向用户追问，最多 2 条。
 */
@Data
public class PrecheckQuestion {

    /** 问题正文 */
    private String question;

    /** 为什么需要这条信息（可空） */
    private String reason;

    public static PrecheckQuestion of(String question, String reason) {
        PrecheckQuestion item = new PrecheckQuestion();
        item.setQuestion(question);
        item.setReason(reason);
        return item;
    }
}
