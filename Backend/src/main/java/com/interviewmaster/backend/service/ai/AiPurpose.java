package com.interviewmaster.backend.service.ai;

import com.interviewmaster.backend.exception.BusinessException;
import java.util.Arrays;
import java.util.List;

/**
 * 五个业务用途（M07-AI-01）。
 *
 * <p>purpose 与 {@link com.interviewmaster.backend.service.AiUsageService} 的 scope 不同：
 * 报告仍计入面试用量统计，因此不能简单按 scope 反推用途，必须在调用底层请求时显式传入。</p>
 */
public enum AiPurpose {

    /** 预检 / 开场 / 追问 / SSE / 提示 / 换问 / 反问 / 专项续练 */
    INTERVIEW("INTERVIEW", "模拟面试对话", true, true, false, false,
            com.interviewmaster.backend.service.AiUsageService.SCOPE_INTERVIEW),

    /** 结束评估、参考答法、点评分类 */
    INTERVIEW_REPORT("INTERVIEW_REPORT", "面试报告与点评", false, true, false, false,
            com.interviewmaster.backend.service.AiUsageService.SCOPE_INTERVIEW),

    /** 同步与异步简历优化：原生 JSON mode + 32768 输出预算 */
    RESUME("RESUME", "简历优化", false, true, true, true,
            com.interviewmaster.backend.service.AiUsageService.SCOPE_RESUME),

    /** 题库生成 */
    QUESTION_GENERATE("QUESTION_GENERATE", "题库生成", false, true, false, false,
            com.interviewmaster.backend.service.AiUsageService.SCOPE_ADMIN),

    /** AI 审核：历史上不计入 token 统计，保持不重复计数 */
    QUESTION_REVIEW("QUESTION_REVIEW", "题目 AI 审核", false, true, false, false, null);

    private final String code;
    private final String label;
    private final boolean requiresStreaming;
    private final boolean requiresStructuredJson;
    private final boolean requiresNativeJsonMode;
    private final boolean requiresOutputBudget;
    private final String usageScope;

    AiPurpose(String code, String label, boolean requiresStreaming, boolean requiresStructuredJson,
              boolean requiresNativeJsonMode, boolean requiresOutputBudget, String usageScope) {
        this.code = code;
        this.label = label;
        this.requiresStreaming = requiresStreaming;
        this.requiresStructuredJson = requiresStructuredJson;
        this.requiresNativeJsonMode = requiresNativeJsonMode;
        this.requiresOutputBudget = requiresOutputBudget;
        this.usageScope = usageScope;
    }

    public String getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    public boolean requiresStreaming() {
        return requiresStreaming;
    }

    public boolean requiresStructuredJson() {
        return requiresStructuredJson;
    }

    public boolean requiresNativeJsonMode() {
        return requiresNativeJsonMode;
    }

    public boolean requiresOutputBudget() {
        return requiresOutputBudget;
    }

    /** 用量归属 scope；为 null 表示该用途不计入 token 统计（保持现状） */
    public String getUsageScope() {
        return usageScope;
    }

    public static List<String> codes() {
        return Arrays.stream(values()).map(AiPurpose::getCode).toList();
    }

    /**
     * 解析用途编码。未知用途一律 400，不允许「猜一个默认用途」——
     * 猜错用途会把请求发到别的计费渠道。
     */
    public static AiPurpose fromCode(String code) {
        if (code != null) {
            String normalized = code.trim().toUpperCase(java.util.Locale.ROOT);
            for (AiPurpose purpose : values()) {
                if (purpose.code.equals(normalized)) {
                    return purpose;
                }
            }
        }
        throw new BusinessException(400, "未知业务用途：" + code + "，可选值：" + String.join("/", codes()));
    }
}
