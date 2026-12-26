package com.interviewmaster.backend.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.service.ai.AiModelConfigResolver;
import com.interviewmaster.backend.service.ai.AiModelSnapshot;
import com.interviewmaster.backend.service.ai.AiModelTransport;
import com.interviewmaster.backend.service.ai.AiPurpose;
import com.interviewmaster.backend.service.ai.AiUpstreamException;
import com.interviewmaster.backend.service.ai.LegacyAiEndpoint;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 题目 AI 审核：与业务调用共用 {@link AiModelTransport}，出站校验、错误分类与
 * 不泄露上游正文的约定与探测路径一致；不再直接构造独立的 HTTP 客户端。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ZhipuService {

    private final ObjectMapper objectMapper;

    /** M07-AI-01：题目审核渠道可在后台动态配置，未绑定时继续用环境变量 */
    private final AiModelConfigResolver aiModelConfigResolver;

    private final AiModelTransport aiModelTransport;

    @Value("${zhipu.base-url}")
    private String zhipuBaseUrl;

    @Value("${zhipu.api-key}")
    private String zhipuApiKey;

    @Value("${zhipu.model:glm-4.7-flashx}")
    private String zhipuModel;

    @Value("${zhipu.request-timeout-ms:120000}")
    private long zhipuRequestTimeoutMs;

    @Value("${zhipu.request-retry:1}")
    private int zhipuRequestRetry;

    public ReviewResult reviewQuestion(String questionForReview) {
        // 每次调用重新解析配置：后台切换用途后无需重启即可生效；一次逻辑调用固定同一快照
        AiModelSnapshot snapshot = resolveSnapshot();
        String systemPrompt = "你是一位资深技术面试官和出题审核专家。"
                + "请审查以下面试题目的质量，判断其是否正确、准确、可用。"
                + "\n审查维度："
                + "\n1) 答案正确性：正确答案是否确实正确，是否有事实性错误或概念混淆"
                + "\n2) 干扰项合理性：错误选项是否有迷惑性且不会过于离谱，对于单选题是否恰好只有1个正确答案"
                + "\n3) 解析准确性：解析文本是否准确、清晰，是否解释了每个选项为什么对/错"
                + "\n4) 题干清晰度：题目描述是否清晰无歧义，技术术语使用是否准确"
                + "\n5) 难度匹配：题目实际难度是否与标注难度一致"
                + "\n你必须严格输出 JSON，不要 Markdown、不要代码块、不要任何额外文本："
                + "\n{\"correct\":true,\"confidence\":8,\"issues\":[\"具体问题描述1\",\"具体问题描述2\"]}"
                + "\n字段说明：correct 为 true 表示题目质量合格可以上架，false 表示题目有问题需要修改或删除；"
                + "confidence 为 1-10 的整数，表示你对判断的置信度，10 表示非常确定；"
                + "issues 是字符串数组，列举发现的具体问题。如果 correct 为 true 且无问题，issues 可以为空数组。";
        String content = chat(snapshot, systemPrompt, questionForReview, 0.2);
        Map<String, Object> payload = parseJsonContent(content);

        ReviewResult result = new ReviewResult();
        Boolean correct = asBoolean(payload.get("correct"));
        result.setCorrect(correct != null && correct);
        result.setConfidence(asIntegerWithDefault(payload.get("confidence"), 5));
        result.setIssues(parseIssues(payload.get("issues")));
        return result;
    }

    private List<String> parseIssues(Object issuesObj) {
        List<String> issues = new ArrayList<>();
        if (issuesObj instanceof List<?> rawList) {
            for (Object item : rawList) {
                if (item != null && !item.toString().isBlank()) {
                    issues.add(item.toString());
                }
            }
        }
        return issues;
    }

    /**
     * 每次调用按 QUESTION_REVIEW 用途解析配置：后台未绑定即为环境配置，
     * 已绑定则用后台的 URL/Key/模型，切换后下一次调用立即生效（无需重启）。
     */
    private AiModelSnapshot resolveSnapshot() {
        long timeoutMs = zhipuRequestTimeoutMs < 1000 ? 1000L : zhipuRequestTimeoutMs;
        LegacyAiEndpoint legacy = new LegacyAiEndpoint("智谱", zhipuBaseUrl, zhipuApiKey, zhipuModel,
                timeoutMs, Math.max(0, zhipuRequestRetry), Boolean.FALSE, Boolean.FALSE, null);
        if (aiModelConfigResolver == null) {
            return AiModelSnapshot.legacy(AiPurpose.QUESTION_REVIEW, legacy);
        }
        AiModelSnapshot snapshot = aiModelConfigResolver.resolve(AiPurpose.QUESTION_REVIEW, legacy);
        return snapshot == null ? AiModelSnapshot.legacy(AiPurpose.QUESTION_REVIEW, legacy) : snapshot;
    }

    /** 统一走 AiModelTransport：出站校验、重定向禁止、错误分类与脱敏提示与其他业务一致 */
    private String chat(AiModelSnapshot snapshot, String systemPrompt, String userPrompt, double temperature) {
        if (snapshot.getApiKey() == null || snapshot.getApiKey().isBlank()) {
            throw new BusinessException(500, snapshot.getProviderLabel() + " API Key 未配置");
        }
        Map<String, Object> payload = new HashMap<>();
        payload.put("model", snapshot.getModelId());
        payload.put("temperature", temperature);
        payload.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)
        ));
        Map<String, Object> response;
        try {
            response = aiModelTransport.chatCompletion(snapshot, payload, snapshot.getTimeoutMs());
        } catch (AiUpstreamException ex) {
            String message = AiUpstreamException.TIMEOUT.equals(ex.getErrorCode())
                    ? snapshot.getProviderLabel() + " 请求超时"
                    : snapshot.getProviderLabel() + " 请求失败：" + ex.getMessage();
            throw new BusinessException(500, message);
        }
        if (response == null) {
            throw new BusinessException(500, snapshot.getProviderLabel() + " 响应为空");
        }
        Object choicesObj = response.get("choices");
        if (!(choicesObj instanceof List<?> choices) || choices.isEmpty()) {
            throw new BusinessException(500, snapshot.getProviderLabel() + " 响应格式错误");
        }
        Object firstObj = choices.get(0);
        if (!(firstObj instanceof Map<?, ?> firstChoice)) {
            throw new BusinessException(500, snapshot.getProviderLabel() + " 响应格式错误");
        }
        Object messageObj = firstChoice.get("message");
        if (!(messageObj instanceof Map<?, ?> message)) {
            throw new BusinessException(500, snapshot.getProviderLabel() + " 响应格式错误");
        }
        Object contentObj = message.get("content");
        String content = (contentObj != null && !contentObj.toString().isBlank())
                ? contentObj.toString().trim() : null;
        if (content == null) {
            throw new BusinessException(500, snapshot.getProviderLabel() + " 返回内容为空");
        }
        return content;
    }

    private Map<String, Object> parseJsonContent(String content) {
        try {
            return objectMapper.readValue(content, new TypeReference<Map<String, Object>>() {});
        } catch (Exception ignored) {
        }
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start >= 0 && end > start) {
            String json = content.substring(start, end + 1);
            try {
                return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
            } catch (Exception ignored) {
            }
        }
        throw new BusinessException(500, "AI 返回 JSON 解析失败");
    }

    private Boolean asBoolean(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean b) {
            return b;
        }
        String text = value.toString();
        if ("true".equalsIgnoreCase(text) || "1".equals(text)) {
            return true;
        }
        if ("false".equalsIgnoreCase(text) || "0".equals(text)) {
            return false;
        }
        return null;
    }

    private int asIntegerWithDefault(Object value, int defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Number number) {
            int v = number.intValue();
            return v < 1 ? 1 : Math.min(v, 10);
        }
        try {
            int v = Integer.parseInt(value.toString());
            return v < 1 ? 1 : Math.min(v, 10);
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    @Data
    public static class ReviewResult {
        private boolean correct;
        private int confidence;
        private List<String> issues;
    }
}
