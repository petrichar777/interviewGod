package com.interviewmaster.backend.model.dto.request;

import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

@Data
public class PracticeSubmitAnswerRequest {

    @Size(min = 1, message = "answers 至少包含一个选项")
    private List<String> answers;

    private String mode;

    private Long timeCostMs;

    /**
     * 提交标识（11-B 可选）：同一用户同一次提交唯一。
     *
     * <p>重试沿用原值以取回原判题结果；同一标识携带不同作答内容返回冲突；
     * 复练必须生成新值。为空时按历史行为处理，不受唯一约束影响。</p>
     */
    @Size(max = 64, message = "attemptId 长度不能超过 64")
    private String attemptId;
}
