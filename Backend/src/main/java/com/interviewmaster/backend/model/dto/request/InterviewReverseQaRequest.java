package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 提交反问（T-13）：提交自己的反问，或直接跳过。
 */
@Data
public class InterviewReverseQaRequest {

    /** 候选人提交的反问原文 */
    @Size(max = 1000, message = "长度不能超过1000")
    private String question;

    /** true 表示跳过反问 */
    private Boolean skipped;
}
