package com.interviewmaster.backend.model.dto.response;

import lombok.Data;

@Data
public class QuotaInfoResponse {

    private int remainingResumeOptimizations;
    private int maxResumeOptimizations;

    /** 每日基础额度剩余（进度点只表达这部分） */
    private int baseRemaining;
    /** 管理员赠送额度剩余 */
    private int extraRemaining;
    /** 总剩余 = baseRemaining + extraRemaining（主文案展示） */
    private int totalRemaining;
}
