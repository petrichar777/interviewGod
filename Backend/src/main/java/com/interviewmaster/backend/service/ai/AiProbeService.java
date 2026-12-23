package com.interviewmaster.backend.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.AiChannelMapper;
import com.interviewmaster.backend.mapper.AiModelMapper;
import com.interviewmaster.backend.mapper.AiModelProbeMapper;
import com.interviewmaster.backend.model.dto.response.AiProbeCheckResponse;
import com.interviewmaster.backend.model.dto.response.AiProbeResponse;
import com.interviewmaster.backend.model.entity.AiChannel;
import com.interviewmaster.backend.model.entity.AiModel;
import com.interviewmaster.backend.model.entity.AiModelProbe;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 用途探测：用固定短样例验证「这个渠道 + 这个模型 + 这个用途」真的能跑通。
 *
 * <p>证据边界：</p>
 * <ul>
 *   <li>只证明本次请求可用，不宣称全面适配；</li>
 *   <li>无法真实产出 32768 token，简历用途的输出预算只校验官方上限证据与请求兼容性；</li>
 *   <li>不携带任何用户简历/面试内容，不扣站内用户次数，不走业务统计。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiProbeService {

    public static final String CHECK_TEXT = "TEXT";
    public static final String CHECK_STREAM = "STREAM";
    public static final String CHECK_JSON_MODE = "JSON_MODE";
    public static final String CHECK_STRUCTURED_JSON = "STRUCTURED_JSON";
    public static final String CHECK_OUTPUT_BUDGET = "OUTPUT_BUDGET";

    private static final String STATUS_PASS = "PASS";
    private static final String STATUS_FAIL = "FAIL";

    /** 固定脱敏短样例：只验证协议与鉴权，不包含真实业务内容 */
    private static final String PROBE_SYSTEM_PROMPT = "你是连通性自检助手，只按要求输出极短内容。";
    private static final String PROBE_TEXT_PROMPT = "请只回复两个字：通过";
    private static final String PROBE_JSON_PROMPT = "请只输出 JSON：{\"ok\":true}";

    private final AiModelMapper modelMapper;

    private final AiChannelMapper channelMapper;

    private final AiModelProbeMapper probeMapper;

    private final AiModelTransport transport;

    private final AiSecretCipher secretCipher;

    private final AiConfigProperties properties;

    private final ObjectMapper objectMapper;

    public AiProbeResponse probe(Long modelRecordId, AiPurpose purpose, Long actorId) {
        AiModel model = modelMapper.selectModelById(modelRecordId);
        if (model == null) {
            throw new BusinessException(404, "模型不存在");
        }
        AiChannel channel = channelMapper.selectChannelById(model.getChannelId());
        if (channel == null) {
            throw new BusinessException(404, "渠道不存在");
        }
        if (!AiUsagePolicies.allowsBusinessUse(channel.getUsagePolicy())) {
            throw new BusinessException(403,
                    "该渠道用途授权为 " + channel.getUsagePolicy() + "，禁止文本测试与业务激活");
        }
        if (channel.getEnabled() == null || channel.getEnabled() != 1) {
            throw new BusinessException(409, "渠道已停用，不能探测");
        }
        if (model.getEnabled() == null || model.getEnabled() != 1) {
            throw new BusinessException(409, "模型已停用，不能探测");
        }
        String apiKey = secretCipher.decrypt(channel.getCredentialCiphertext(), channel.getNonce(),
                channel.getProviderCode(), channel.getBaseUrl(),
                channel.getKeyVersion() == null ? 1 : channel.getKeyVersion());
        AiModelSnapshot snapshot = AiChannelSnapshotFactory.forChannel(channel, model, apiKey, purpose,
                properties.getRequestTimeoutMs(), 0);

        List<AiProbeCheckResponse> checks = new ArrayList<>();
        String errorCode = null;
        long startedNanos = System.nanoTime();
        try {
            checks.add(runText(snapshot));
            if (purpose.requiresStreaming()) {
                checks.add(runStream(snapshot));
            }
            if (purpose.requiresStructuredJson()) {
                checks.add(runStructuredJson(snapshot));
            }
            if (purpose.requiresNativeJsonMode()) {
                checks.add(runJsonMode(snapshot));
            }
            if (purpose.requiresOutputBudget()) {
                checks.add(checkOutputBudget(model));
            }
        } catch (AiUpstreamException ex) {
            errorCode = ex.getErrorCode();
            checks.add(AiProbeCheckResponse.builder()
                    .name(checks.isEmpty() ? CHECK_TEXT : CHECK_TEXT)
                    .passed(false)
                    .detail(ex.getMessage())
                    .build());
        } catch (Exception ex) {
            errorCode = AiUpstreamException.BAD_RESPONSE;
            log.warn("AI 探测异常。modelRecordId={}, errorClass={}", modelRecordId, ex.getClass().getName());
            checks.add(AiProbeCheckResponse.builder()
                    .name(CHECK_TEXT)
                    .passed(false)
                    .detail("探测执行异常，请检查渠道配置")
                    .build());
        }
        int latencyMs = (int) ((System.nanoTime() - startedNanos) / 1_000_000L);
        boolean passed = !checks.isEmpty() && checks.stream().allMatch(AiProbeCheckResponse::isPassed);

        AiModelProbe probe = new AiModelProbe();
        probe.setChannelId(channel.getId());
        probe.setChannelRevision(channel.getRevision() == null ? 1 : channel.getRevision());
        probe.setModelRecordId(model.getId());
        probe.setModelId(model.getModelId());
        probe.setPurpose(purpose.getCode());
        probe.setStatus(passed ? STATUS_PASS : STATUS_FAIL);
        probe.setChecksJson(writeChecks(checks));
        probe.setLatencyMs(latencyMs);
        probe.setErrorCode(errorCode);
        probe.setCreatedBy(actorId);
        probe.setCreatedAt(LocalDateTime.now());
        probe.setExpiresAt(LocalDateTime.now().plusMinutes(Math.max(1, properties.getProbeTtlMinutes())));
        probeMapper.insert(probe);

        return AiProbeResponse.builder()
                .id(probe.getId())
                .modelRecordId(model.getId())
                .purpose(purpose.getCode())
                .status(probe.getStatus())
                .checks(checks)
                .latencyMs(latencyMs)
                .errorCode(errorCode)
                .createdAt(AiTimeFormat.iso(probe.getCreatedAt()))
                .expiresAt(AiTimeFormat.iso(probe.getExpiresAt()))
                .build();
    }

    /** 供绑定激活复用的探测有效性校验：必须 PASS、用途一致、渠道版本一致、未过期 */
    public AiModelProbe requireValidProbe(Long probeId, Long modelRecordId, AiModel model, AiChannel channel,
                                          AiPurpose purpose) {
        AiModelProbe probe = probeId == null ? null : probeMapper.selectProbeById(probeId);
        if (probe == null) {
            throw new BusinessException(409, "探测记录不存在，请先完成用途测试");
        }
        if (!STATUS_PASS.equals(probe.getStatus())) {
            throw new BusinessException(409, "该探测未通过，不能用于激活");
        }
        if (!purpose.getCode().equals(probe.getPurpose())) {
            throw new BusinessException(409, "探测用途与目标用途不一致");
        }
        if (!modelRecordId.equals(probe.getModelRecordId())) {
            throw new BusinessException(409, "探测对象与目标模型不一致");
        }
        if (!channel.getRevision().equals(probe.getChannelRevision())) {
            throw new BusinessException(409, "渠道配置已变更，请重新测试");
        }
        if (probe.getExpiresAt() == null || probe.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new BusinessException(409, "探测结果已过期，请重新测试");
        }
        return probe;
    }

    private AiProbeCheckResponse runText(AiModelSnapshot snapshot) {
        Map<String, Object> payload = basePayload(snapshot, PROBE_TEXT_PROMPT, false);
        Map<String, Object> response = transport.chatCompletion(snapshot, payload, properties.getRequestTimeoutMs());
        String content = extractContent(response);
        if (content == null || content.isBlank()) {
            return AiProbeCheckResponse.builder().name(CHECK_TEXT).passed(false)
                    .detail("模型未返回正文（可能只返回了推理内容）").build();
        }
        return AiProbeCheckResponse.builder().name(CHECK_TEXT).passed(true).detail("同步文本调用返回正常").build();
    }

    private AiProbeCheckResponse runStream(AiModelSnapshot snapshot) {
        Map<String, Object> payload = basePayload(snapshot, PROBE_TEXT_PROMPT, true);
        List<String> lines = transport
                .streamCompletion(snapshot, payload, Duration.ofMillis(properties.getRequestTimeoutMs()))
                .take(40)
                .collectList()
                .block(Duration.ofMillis(Math.max(1000, properties.getRequestTimeoutMs())));
        int deltas = 0;
        if (lines != null) {
            for (String line : lines) {
                if (deltaChars(line) > 0) {
                    deltas++;
                }
            }
        }
        if (deltas == 0) {
            return AiProbeCheckResponse.builder().name(CHECK_STREAM).passed(false)
                    .detail("未收到流式正文增量，流式不可用").build();
        }
        return AiProbeCheckResponse.builder().name(CHECK_STREAM).passed(true)
                .detail("流式增量正常，共 " + deltas + " 个分片").build();
    }

    private AiProbeCheckResponse runStructuredJson(AiModelSnapshot snapshot) {
        Map<String, Object> payload = basePayload(snapshot, PROBE_JSON_PROMPT, false);
        Map<String, Object> response = transport.chatCompletion(snapshot, payload, properties.getRequestTimeoutMs());
        String content = extractContent(response);
        if (content == null || content.isBlank()) {
            return AiProbeCheckResponse.builder().name(CHECK_STRUCTURED_JSON).passed(false)
                    .detail("未返回可解析内容").build();
        }
        boolean parsed = tryParseObject(content) != null;
        return AiProbeCheckResponse.builder().name(CHECK_STRUCTURED_JSON).passed(parsed)
                .detail(parsed ? "可解析结构化 JSON" : "返回内容无法解析为 JSON 对象").build();
    }

    private AiProbeCheckResponse runJsonMode(AiModelSnapshot snapshot) {
        Map<String, Object> payload = basePayload(snapshot, PROBE_JSON_PROMPT, false);
        payload.put("response_format", Map.of("type", "json_object"));
        Map<String, Object> response = transport.chatCompletion(snapshot, payload, properties.getRequestTimeoutMs());
        String content = extractContent(response);
        boolean parsed = content != null && tryParseObject(content) != null;
        return AiProbeCheckResponse.builder().name(CHECK_JSON_MODE).passed(parsed)
                .detail(parsed ? "原生 JSON mode 可用" : "原生 JSON mode 未返回合法 JSON").build();
    }

    /**
     * 输出预算证据：简历优化需要 32768 输出预算，无法通过短探测证明，
     * 因此只接受「官方输出上限 >= 32768」的已知证据，未证实即拒绝激活。
     */
    private AiProbeCheckResponse checkOutputBudget(AiModel model) {
        Integer maxOutput = model.getMaxOutputTokens();
        if (maxOutput == null) {
            return AiProbeCheckResponse.builder().name(CHECK_OUTPUT_BUDGET).passed(false)
                    .detail("未取得官方输出上限证据，简历用途要求 ≥32768").build();
        }
        if (maxOutput < 32768) {
            return AiProbeCheckResponse.builder().name(CHECK_OUTPUT_BUDGET).passed(false)
                    .detail("官方输出上限 " + maxOutput + " < 32768，不满足简历用途").build();
        }
        return AiProbeCheckResponse.builder().name(CHECK_OUTPUT_BUDGET).passed(true)
                .detail("官方输出上限 " + maxOutput + " 满足 ≥32768").build();
    }

    private Map<String, Object> basePayload(AiModelSnapshot snapshot, String userPrompt, boolean stream) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("model", snapshot.getModelId());
        payload.put("temperature", 0.0);
        payload.put("max_tokens", Math.max(16, properties.getProbeMaxTokens()));
        payload.put("stream", stream);
        payload.put("messages", List.of(
                Map.of("role", "system", "content", PROBE_SYSTEM_PROMPT),
                Map.of("role", "user", "content", userPrompt)
        ));
        return payload;
    }

    private String extractContent(Map<String, Object> response) {
        if (response == null) {
            return null;
        }
        Object choicesObj = response.get("choices");
        if (!(choicesObj instanceof List<?> choices) || choices.isEmpty()) {
            return null;
        }
        Object firstObj = choices.get(0);
        if (!(firstObj instanceof Map<?, ?> firstChoice)) {
            return null;
        }
        Object messageObj = firstChoice.get("message");
        if (!(messageObj instanceof Map<?, ?> message)) {
            return null;
        }
        Object contentObj = message.get("content");
        return contentObj == null ? null : contentObj.toString();
    }

    private int deltaChars(String rawLine) {
        if (rawLine == null || rawLine.isBlank() || "[DONE]".equals(rawLine.trim())) {
            return 0;
        }
        try {
            String trimmed = rawLine.trim();
            if (trimmed.startsWith("data:")) {
                trimmed = trimmed.substring("data:".length()).trim();
            }
            JsonNode root = objectMapper.readTree(trimmed);
            JsonNode choices = root.get("choices");
            if (choices == null || !choices.isArray() || choices.isEmpty()) {
                return 0;
            }
            JsonNode delta = choices.get(0).get("delta");
            if (delta == null) {
                return 0;
            }
            JsonNode content = delta.get("content");
            return content == null || content.isNull() ? 0 : content.asText().length();
        } catch (Exception ex) {
            return 0;
        }
    }

    private Map<String, Object> tryParseObject(String content) {
        try {
            int start = content.indexOf('{');
            int end = content.lastIndexOf('}');
            if (start < 0 || end <= start) {
                return null;
            }
            return transport.parseJson(content.substring(start, end + 1));
        } catch (Exception ex) {
            return null;
        }
    }

    private String writeChecks(List<AiProbeCheckResponse> checks) {
        try {
            String json = objectMapper.writeValueAsString(checks);
            return json.length() <= 2048 ? json : json.substring(0, 2048);
        } catch (Exception ex) {
            return "[]";
        }
    }
}
