package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 错题学习档案更新（12-D）：可只提交其中一项，未提交的字段保持原值。
 *
 * <p>原因归并为知识盲区 / 理解偏差 / 记忆错误 / 审题粗心 / 其他；
 * 掌握状态未掌握 → 复习中 → 已掌握，允许手动调整。</p>
 */
@Data
public class MistakeStudyRequest {

    @Size(max = 32, message = "reasonCode 长度不能超过 32")
    private String reasonCode;

    @Size(max = 2000, message = "笔记长度不能超过 2000 字")
    private String note;

    /** 0 否 / 1 是。 */
    private Integer starred;

    /** 0 未掌握 / 1 复习中 / 2 已掌握。 */
    private Integer mastery;
}
