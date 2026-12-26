package com.interviewmaster.backend.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.AiChannelMapper;
import com.interviewmaster.backend.mapper.AiModelMapper;
import com.interviewmaster.backend.mapper.AiModelProbeMapper;
import com.interviewmaster.backend.model.dto.response.AiProbeCheckResponse;
import com.interviewmaster.backend.model.dto.response.AiProbeResponse;
import com.interviewmaster.backend.model.dto.response.EvaluateInterviewResponse;
import com.interviewmaster.backend.model.dto.response.ResumeOptimizeResponse;
import com.interviewmaster.backend.model.entity.AiChannel;
import com.interviewmaster.backend.model.entity.AiModel;
import com.interviewmaster.backend.model.entity.AiModelProbe;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 用途探测：用固定脱敏短样例验证「这个渠道 + 这个模型 + 这个用途」真的能跑通。
 *
 * <p>证据边界：</p>
 * <ul>
 *   <li>只证明本次请求可用，不宣称全面适配；</li>
 *   <li>采用业务真实请求参数（max_tokens 8192/32768、temperature、response_format）与
 *       短脱敏业务结构，避免「64 token 探测通过但业务被拒」；</li>
 *   <li>流式检查要求收到正文增量、正常终止（finish_reason=stop 或 [DONE]）且无错误事件；
 *       length/content_filter/error 等异常结束一律失败；</li>
 *   <li>结构化 JSON 检查校验业务字段的类型、非空与枚举语义，不只看键是否存在；</li>
 *   <li>只有「通过」才把能力记为支持；单次失败保持未知，不把瞬时错误写成明确不支持；</li>
 *   <li>无法真实产出 32768 token，简历用途的输出预算校验官方上限证据与请求兼容性；</li>
 *   <li>整个探测共享一个总时限，避免多次串行超时叠加；</li>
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

    static final int BUSINESS_MAX_TOKENS = 8192;
    static final int RESUME_MAX_TOKENS = 32768;
    static final int RESUME_MIN_OUTPUT_TOKENS = 32768;

    /** 固定脱敏短样例：只验证协议与鉴权，不包含真实业务内容 */
    private static final String PROBE_SYSTEM_PROMPT = "你是连通性自检助手，只按要求输出极短内容。";
    private static final String PROBE_TEXT_PROMPT = "请只回复两个字：通过";
    private static final String LEGACY_CHECK_PROMPT = "请只回复两个字：通过";

    private final AiModelMapper modelMapper;

    private final AiChannelMapper channelMapper;

    private final AiModelProbeMapper probeMapper;

    private final AiModelTransport transport;

    private final AiSecretCipher secretCipher;

    private final AiConfigProperties properties;

    private final ObjectMapper objectMapper;

    /** 同一模型同一用途的并发探测合并为一次上游调用，避免慢上游叠加成本 */
    private final ConcurrentHashMap<String, CompletableFuture<AiProbeResponse>> inflight = new ConcurrentHashMap<>();

    public AiProbeResponse probe(Long modelRecordId, AiPurpose purpose, Long actorId) {
        String key = modelRecordId + ":" + purpose.getCode();
        CompletableFuture<AiProbeResponse> mine = new CompletableFuture<>();
        CompletableFuture<AiProbeResponse> existing = inflight.putIfAbsent(key, mine);
        if (existing != null) {
            try {
                return existing.join();
            } catch (CompletionException ex) {
                Throwable cause = ex.getCause();
                if (cause instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw ex;
            }
        }
        try {
            AiProbeResponse response = doProbe(modelRecordId, purpose, actorId);
            mine.complete(response);
            return response;
        } catch (RuntimeException ex) {
            mine.completeExceptionally(ex);
            throw ex;
        } finally {
            inflight.remove(key, mine);
        }
    }

    private AiProbeResponse doProbe(Long modelRecordId, AiPurpose purpose, Long actorId) {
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
        long totalBudgetMs = Math.max(1000L, properties.getProbeTotalTimeoutMs());
        ProbeBudget budget = new ProbeBudget(startedNanos + totalBudgetMs * 1_000_000L);
        String currentCheck = CHECK_TEXT;
        try {
            currentCheck = CHECK_TEXT;
            checks.add(runText(snapshot, purpose, budget));
            if (allPassed(checks) && purpose.requiresStreaming()) {
                currentCheck = CHECK_STREAM;
                checks.add(runStream(snapshot, purpose, budget));
            }
            if (allPassed(checks) && purpose.requiresStructuredJson()) {
                currentCheck = CHECK_STRUCTURED_JSON;
                checks.add(runStructuredJson(snapshot, purpose, budget));
            }
            if (allPassed(checks) && purpose.requiresNativeJsonMode()) {
                currentCheck = CHECK_JSON_MODE;
                checks.add(runJsonMode(snapshot, purpose, budget));
            }
            if (allPassed(checks) && purpose.requiresOutputBudget()) {
                currentCheck = CHECK_OUTPUT_BUDGET;
                checks.add(checkOutputBudget(model));
            }
        } catch (AiUpstreamException ex) {
            errorCode = ex.getErrorCode();
            checks.add(failed(currentCheck, ex.getMessage()));
        } catch (Exception ex) {
            errorCode = AiUpstreamException.BAD_RESPONSE;
            log.warn("AI 探测异常。modelRecordId={}, errorClass={}", modelRecordId, ex.getClass().getName());
            checks.add(failed(currentCheck, "探测执行异常，请检查渠道配置"));
        }
        int latencyMs = (int) ((System.nanoTime() - startedNanos) / 1_000_000L);
        boolean passed = !checks.isEmpty() && checks.stream().allMatch(AiProbeCheckResponse::isPassed);

        // RV-03：只有「通过」才把能力记为支持；失败/超时/解析错误不写 false，
        // 避免把瞬时失败固化成「明确不支持」导致后续无法从界面重新验证。
        Boolean streamingVerified = verifiedCapability(checks, CHECK_STREAM);
        Boolean jsonModeVerified = verifiedCapability(checks, CHECK_JSON_MODE);
        if (streamingVerified != null || jsonModeVerified != null) {
            modelMapper.updateVerifiedCapabilities(model.getId(), streamingVerified, jsonModeVerified);
        }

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

    /**
     * RV-04：恢复环境配置（legacy）前验证该用途的环境配置真实可用。
     * 固定脱敏短文本请求，仅验证 Key/模型/网络可达，不产生业务数据；失败抛明确业务错误，
     * 调用方不得改变当前绑定。
     */
    public void validateLegacyUsable(AiPurpose purpose, LegacyAiEndpoint legacy) {
        if (legacy == null || !legacy.hasCredential()) {
            throw new BusinessException(409, "环境配置缺少该用途的密钥，无法恢复 legacy");
        }
        AiModelSnapshot snapshot = AiModelSnapshot.legacy(purpose, legacy);
        long configuredTimeout = Math.max(1000L, legacy.getTimeoutMs());
        long checkTimeout = Math.max(1000L, properties.getLegacyRestoreCheckTimeoutMs());
        long timeoutMs = Math.min(configuredTimeout, checkTimeout);
        Map<String, Object> payload = new HashMap<>();
        payload.put("model", snapshot.getModelId());
        payload.put("temperature", 0.0);
        payload.put("max_tokens", 64);
        payload.put("stream", false);
        payload.put("messages", List.of(
                Map.of("role", "system", "content", PROBE_SYSTEM_PROMPT),
                Map.of("role", "user", "content", LEGACY_CHECK_PROMPT)
        ));
        try {
            Map<String, Object> response = transport.chatCompletion(snapshot, payload, timeoutMs);
            String reason = finishReason(response);
            if (isAbnormalFinish(reason)) {
                throw new BusinessException(502, "环境配置验证失败：响应异常终止（finish_reason=" + reason + "）");
            }
            String content = extractContent(response);
            if (content == null || content.isBlank()) {
                throw new BusinessException(502, "环境配置验证失败：未返回有效正文（可能只返回推理内容）");
            }
        } catch (AiUpstreamException ex) {
            throw new BusinessException(ex.toAdminBusinessCode(), "环境配置验证失败：" + ex.getMessage());
        }
    }

    /** 供绑定激活复用的探测有效性校验：必须 PASS、用途/渠道/版本/模型一致、未过期 */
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
        if (probe.getChannelId() != null && channel.getId() != null
                && !channel.getId().equals(probe.getChannelId())) {
            throw new BusinessException(409, "探测渠道与目标渠道不一致");
        }
        if (!channel.getRevision().equals(probe.getChannelRevision())) {
            throw new BusinessException(409, "渠道配置已变更，请重新测试");
        }
        if (probe.getExpiresAt() == null || probe.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new BusinessException(409, "探测结果已过期，请重新测试");
        }
        return probe;
    }

    private AiProbeCheckResponse runText(AiModelSnapshot snapshot, AiPurpose purpose, ProbeBudget budget) {
        long timeoutMs = budget.nextRequestTimeoutMs(properties.getRequestTimeoutMs());
        Map<String, Object> payload = basePayload(snapshot, purpose, PROBE_TEXT_PROMPT, false, false);
        Map<String, Object> response = transport.chatCompletion(snapshot, payload, timeoutMs);
        String reason = finishReason(response);
        if (isAbnormalFinish(reason)) {
            return failedResponse(CHECK_TEXT, reason);
        }
        String content = extractContent(response);
        if (content == null || content.isBlank()) {
            return AiProbeCheckResponse.builder().name(CHECK_TEXT).passed(false)
                    .detail("模型未返回正文（可能只返回了推理内容）").build();
        }
        return AiProbeCheckResponse.builder().name(CHECK_TEXT).passed(true)
                .detail("同步文本调用正常（max_tokens=" + maxTokens(purpose)
                        + "，temperature=" + probeTemperature(purpose) + "）").build();
    }

    private AiProbeCheckResponse runStream(AiModelSnapshot snapshot, AiPurpose purpose, ProbeBudget budget) {
        long timeoutMs = budget.nextRequestTimeoutMs(properties.getRequestTimeoutMs());
        Map<String, Object> payload = basePayload(snapshot, purpose, PROBE_TEXT_PROMPT, true, false);
        List<String> rawChunks;
        try {
            rawChunks = transport
                    .streamCompletion(snapshot, payload, Duration.ofMillis(timeoutMs))
                    .take(2000)
                    .collectList()
                    .block(Duration.ofMillis(timeoutMs));
        } catch (AiUpstreamException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new AiUpstreamException(AiUpstreamException.TIMEOUT, 0,
                    "流式探测超时或中断，未完成完整 SSE 响应");
        }
        int deltas = 0;
        int chars = 0;
        boolean sawDone = false;
        boolean sawStop = false;
        boolean errorEvent = false;
        String abnormalReason = null;
        List<String> lines = new ArrayList<>();
        if (rawChunks != null) {
            for (String chunk : rawChunks) {
                if (chunk == null) {
                    continue;
                }
                String normalized = chunk.replace("\r", "");
                for (String part : normalized.split("\n")) {
                    if (!part.isBlank()) {
                        lines.add(part);
                    }
                }
            }
        }
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith(":")) {
                continue;
            }
            if (trimmed.startsWith("data:")) {
                trimmed = trimmed.substring("data:".length()).trim();
            }
            if ("[DONE]".equals(trimmed)) {
                sawDone = true;
                continue;
            }
            try {
                JsonNode root = objectMapper.readTree(trimmed);
                if (root.has("error") && !root.get("error").isNull()) {
                    errorEvent = true;
                    break;
                }
                JsonNode choices = root.get("choices");
                if (choices == null || !choices.isArray() || choices.isEmpty()) {
                    continue;
                }
                JsonNode first = choices.get(0);
                JsonNode delta = first.get("delta");
                if (delta != null && delta.has("content") && !delta.get("content").isNull()) {
                    int length = delta.get("content").asText().length();
                    if (length > 0) {
                        deltas++;
                        chars += length;
                    }
                }
                JsonNode finishReason = first.get("finish_reason");
                if (finishReason != null && !finishReason.isNull()) {
                    String reason = finishReason.isTextual() ? finishReason.asText() : finishReason.toString();
                    if (isNormalFinish(reason)) {
                        sawStop = true;
                    } else if (abnormalReason == null) {
                        abnormalReason = reason;
                    }
                }
            } catch (Exception ignored) {
                // 非 JSON 行不计入正文增量，也不据此判定成功
            }
        }
        if (errorEvent) {
            return AiProbeCheckResponse.builder().name(CHECK_STREAM).passed(false)
                    .detail("流式响应返回错误事件").build();
        }
        if (abnormalReason != null) {
            return AiProbeCheckResponse.builder().name(CHECK_STREAM).passed(false)
                    .detail("流式响应异常终止（finish_reason=" + abnormalReason + "）").build();
        }
        if (deltas == 0) {
            return AiProbeCheckResponse.builder().name(CHECK_STREAM).passed(false)
                    .detail("未收到流式正文增量，流式不可用").build();
        }
        if (!sawDone && !sawStop) {
            return AiProbeCheckResponse.builder().name(CHECK_STREAM).passed(false)
                    .detail("流式响应未正常终止（缺少 [DONE] 或 finish_reason=stop）").build();
        }
        return AiProbeCheckResponse.builder().name(CHECK_STREAM).passed(true)
                .detail("流式增量正常且正常终止（" + deltas + " 个分片，" + chars + " 字，max_tokens="
                        + maxTokens(purpose) + "）").build();
    }

    private AiProbeCheckResponse runStructuredJson(AiModelSnapshot snapshot, AiPurpose purpose, ProbeBudget budget) {
        long timeoutMs = budget.nextRequestTimeoutMs(properties.getRequestTimeoutMs());
        Map<String, Object> payload = basePayload(snapshot, purpose, jsonPrompt(purpose), false, false);
        Map<String, Object> response = transport.chatCompletion(snapshot, payload, timeoutMs);
        String reason = finishReason(response);
        if (isAbnormalFinish(reason)) {
            return failedResponse(CHECK_STRUCTURED_JSON, reason);
        }
        String content = extractContent(response);
        if (content == null || content.isBlank()) {
            return AiProbeCheckResponse.builder().name(CHECK_STRUCTURED_JSON).passed(false)
                    .detail("未返回可解析内容").build();
        }
        JsonNode node = parseStructuredNode(purpose, content);
        if (node == null) {
            return AiProbeCheckResponse.builder().name(CHECK_STRUCTURED_JSON).passed(false)
                    .detail(questionGenerate(purpose) ? "返回内容无法解析为 JSON 数组" : "返回内容无法解析为 JSON 对象")
                    .build();
        }
        String invalid = validateBusinessStructure(purpose, node);
        if (invalid != null) {
            return AiProbeCheckResponse.builder().name(CHECK_STRUCTURED_JSON).passed(false)
                    .detail("JSON 业务字段不合格：" + invalid).build();
        }
        return AiProbeCheckResponse.builder().name(CHECK_STRUCTURED_JSON).passed(true)
                .detail("可解析结构化 JSON 且业务字段合格（max_tokens=" + maxTokens(purpose) + "）").build();
    }

    private AiProbeCheckResponse runJsonMode(AiModelSnapshot snapshot, AiPurpose purpose, ProbeBudget budget) {
        long timeoutMs = budget.nextRequestTimeoutMs(properties.getRequestTimeoutMs());
        Map<String, Object> payload = basePayload(snapshot, purpose, jsonPrompt(purpose), false, true);
        Map<String, Object> response = transport.chatCompletion(snapshot, payload, timeoutMs);
        String reason = finishReason(response);
        if (isAbnormalFinish(reason)) {
            return failedResponse(CHECK_JSON_MODE, reason);
        }
        String content = extractContent(response);
        JsonNode node = content == null ? null : parseStructuredNode(purpose, content);
        if (node == null) {
            return AiProbeCheckResponse.builder().name(CHECK_JSON_MODE).passed(false)
                    .detail("原生 JSON mode 未返回合法 JSON").build();
        }
        String invalid = validateBusinessStructure(purpose, node);
        if (invalid != null) {
            return AiProbeCheckResponse.builder().name(CHECK_JSON_MODE).passed(false)
                    .detail("原生 JSON mode 业务字段不合格：" + invalid).build();
        }
        return AiProbeCheckResponse.builder().name(CHECK_JSON_MODE).passed(true)
                .detail("原生 JSON mode 可用（response_format=json_object，max_tokens="
                        + maxTokens(purpose) + "）").build();
    }

    /**
     * 输出预算证据：简历优化需要 32768 输出预算，无法通过短探测证明，
     * 只接受「官方输出上限 >= 32768 且有官方依据」的已知证据，未证实即拒绝激活。
     */
    private AiProbeCheckResponse checkOutputBudget(AiModel model) {
        Integer maxOutput = model.getMaxOutputTokens();
        String evidence = model.getMetadataEvidence();
        if (maxOutput == null) {
            return AiProbeCheckResponse.builder().name(CHECK_OUTPUT_BUDGET).passed(false)
                    .detail("未取得官方输出上限依据，简历用途要求 ≥32768").build();
        }
        if (evidence == null || evidence.isBlank()) {
            return AiProbeCheckResponse.builder().name(CHECK_OUTPUT_BUDGET).passed(false)
                    .detail("缺少官方输出上限依据（metadataEvidence），不可激活简历用途").build();
        }
        if (maxOutput < RESUME_MIN_OUTPUT_TOKENS) {
            return AiProbeCheckResponse.builder().name(CHECK_OUTPUT_BUDGET).passed(false)
                    .detail("官方输出上限 " + maxOutput + " < 32768，不满足简历用途").build();
        }
        if (model.getContextTokens() != null && maxOutput > model.getContextTokens()) {
            return AiProbeCheckResponse.builder().name(CHECK_OUTPUT_BUDGET).passed(false)
                    .detail("输出上限大于上下文上限，元数据不一致，请核对官方依据").build();
        }
        return AiProbeCheckResponse.builder().name(CHECK_OUTPUT_BUDGET).passed(true)
                .detail("输出上限 " + maxOutput + " 满足 ≥32768，依据：" + truncate(evidence.trim(), 80)).build();
    }

    private Map<String, Object> basePayload(AiModelSnapshot snapshot, AiPurpose purpose, String userPrompt,
                                            boolean stream, boolean jsonMode) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("model", snapshot.getModelId());
        payload.put("temperature", probeTemperature(purpose));
        payload.put("max_tokens", maxTokens(purpose));
        payload.put("stream", stream);
        if (jsonMode) {
            payload.put("response_format", Map.of("type", "json_object"));
        }
        payload.put("messages", List.of(
                Map.of("role", "system", "content", PROBE_SYSTEM_PROMPT),
                Map.of("role", "user", "content", userPrompt)
        ));
        return payload;
    }

    static int maxTokens(AiPurpose purpose) {
        return purpose == AiPurpose.RESUME ? RESUME_MAX_TOKENS : BUSINESS_MAX_TOKENS;
    }

    /** 与业务代表调用一致的 temperature，用于探测参数兼容性 */
    static double probeTemperature(AiPurpose purpose) {
        return switch (purpose) {
            case INTERVIEW -> 0.7;
            case INTERVIEW_REPORT -> 0.5;
            case RESUME -> 0.4;
            case QUESTION_GENERATE -> 0.8;
            case QUESTION_REVIEW -> 0.2;
        };
    }

    private String jsonPrompt(AiPurpose purpose) {
        return switch (purpose) {
            case INTERVIEW -> "只输出 JSON：{\"reviewContent\":\"点评\",\"followupContent\":\"追问\","
                    + "\"reviewType\":\"POSITIVE\",\"coverage\":\"COMPLETE\"}";
            case INTERVIEW_REPORT -> "只输出 JSON：{\"totalScore\":80,\"summary\":\"总结\",\"dimensions\":["
                    + "{\"name\":\"岗位匹配度\",\"score\":16,\"maxScore\":20,\"comment\":\"点评\","
                    + "\"evidence\":[{\"turnNo\":1,\"quote\":\"候选人原话片段\"}],\"evidenceInsufficient\":false}],"
                    + "\"highlights\":\"亮点\",\"improvements\":\"改进\",\"suggestion\":\"建议\",\"resumeAdvice\":\"\"}";
            case RESUME -> "只输出 JSON：{\"overallScore\":72,\"summary\":\"总结\",\"dimensions\":["
                    + "{\"name\":\"完整性\",\"score\":18,\"maxScore\":25,\"comment\":\"点评\"},"
                    + "{\"name\":\"关键词匹配\",\"score\":17,\"maxScore\":25,\"comment\":\"点评\"},"
                    + "{\"name\":\"结构清晰度\",\"score\":19,\"maxScore\":25,\"comment\":\"点评\"},"
                    + "{\"name\":\"表达量化度\",\"score\":18,\"maxScore\":25,\"comment\":\"点评\"}],"
                    + "\"sectionAdvice\":[{\"sectionName\":\"项目经历\",\"originalSummary\":\"原文概括\","
                    + "\"originalText\":\"原文段落\",\"rewrittenText\":\"改写后段落\",\"suggestion\":\"调整说明\"}],"
                    + "\"jdMatch\":\"\",\"jdRequirements\":[],\"interviewInsights\":[]}";
            case QUESTION_GENERATE -> "只输出 JSON 数组：[{\"stem\":\"题目\",\"type\":1,\"difficulty\":1,"
                    + "\"options\":[{\"key\":\"A\",\"text\":\"选项A\",\"correct\":true},"
                    + "{\"key\":\"B\",\"text\":\"选项B\",\"correct\":false}],\"analysis\":\"解析\"}]";
            case QUESTION_REVIEW -> "只输出 JSON：{\"correct\":true,\"confidence\":8,\"issues\":[]}";
        };
    }

    private boolean questionGenerate(AiPurpose purpose) {
        return purpose == AiPurpose.QUESTION_GENERATE;
    }

    /**
     * 解析并校验探测返回的业务结构（类型、非空与枚举语义）。
     * 返回 null 表示合格，否则返回不合格原因（不含上游正文）。
     */
    private String validateBusinessStructure(AiPurpose purpose, JsonNode node) {
        return switch (purpose) {
            case INTERVIEW -> validateInterviewStructure(node);
            case INTERVIEW_REPORT -> convertAndValidate(node, EvaluateInterviewResponse.class,
                    AiBusinessResultValidator::reportError);
            case RESUME -> convertAndValidate(node, ResumeOptimizeResponse.class,
                    AiBusinessResultValidator::resumeError);
            case QUESTION_GENERATE -> validateQuestionGenerateStructure(node);
            case QUESTION_REVIEW -> validateQuestionReviewStructure(node);
        };
    }

    private String validateInterviewStructure(JsonNode node) {
        if (!isNonBlankText(node.get("reviewContent"))) {
            return "reviewContent 必须为非空文本";
        }
        if (!isNonBlankText(node.get("followupContent"))) {
            return "followupContent 必须为非空文本";
        }
        if (!isTextInSet(node.get("reviewType"), Set.of("POSITIVE", "NEUTRAL", "IMPROVE"))) {
            return "reviewType 必须为 POSITIVE/NEUTRAL/IMPROVE";
        }
        if (!isTextInSet(node.get("coverage"), Set.of("COMPLETE", "PARTIAL", "NONE"))) {
            return "coverage 必须为 COMPLETE/PARTIAL/NONE";
        }
        return null;
    }

    private <T> String convertAndValidate(JsonNode node, Class<T> dtoClass, Function<T, String> validator) {
        try {
            T dto = objectMapper.convertValue(node, dtoClass);
            return validator.apply(dto);
        } catch (IllegalArgumentException ex) {
            return "字段类型不符合业务 DTO";
        }
    }

    private String validateQuestionGenerateStructure(JsonNode node) {
        if (!node.isArray() || node.isEmpty()) {
            return "必须为非空 JSON 数组";
        }
        for (JsonNode item : node) {
            if (!item.isObject()) {
                return "题目元素必须为对象";
            }
            if (!isNonBlankText(item.get("stem"))) {
                return "stem 必须为非空文本";
            }
            if (!isIntInRange(item.get("type"), 1, 3)) {
                return "type 必须为 1-3 的整数";
            }
            if (!isIntInRange(item.get("difficulty"), 1, 3)) {
                return "difficulty 必须为 1-3 的整数";
            }
            if (!isNonBlankText(item.get("analysis"))) {
                return "analysis 必须为非空文本";
            }
            JsonNode options = item.get("options");
            if (options == null || !options.isArray() || options.size() < 2) {
                return "options 必须为至少 2 项的数组";
            }
            for (JsonNode option : options) {
                if (option == null || !option.isObject()) {
                    return "options 元素必须为对象";
                }
                if (!isNonBlankText(option.get("key"))) {
                    return "options.key 必须为非空文本";
                }
                if (!isNonBlankText(option.get("text"))) {
                    return "options.text 必须为非空文本";
                }
                if (option.get("correct") == null || !option.get("correct").isBoolean()) {
                    return "options.correct 必须为布尔值";
                }
            }
        }
        return null;
    }

    private String validateQuestionReviewStructure(JsonNode node) {
        JsonNode correct = node.get("correct");
        if (correct == null || !correct.isBoolean()) {
            return "correct 必须为布尔值";
        }
        if (!isIntInRange(node.get("confidence"), 1, 10)) {
            return "confidence 必须为 1-10 的整数";
        }
        JsonNode issues = node.get("issues");
        if (issues == null || !issues.isArray()) {
            return "issues 必须为数组";
        }
        for (JsonNode issue : issues) {
            if (issue == null || !issue.isTextual() || issue.asText().isBlank()) {
                return "issues 元素必须为非空文本";
            }
        }
        return null;
    }

    private JsonNode parseStructuredNode(AiPurpose purpose, String content) {
        try {
            int start;
            int end;
            if (questionGenerate(purpose)) {
                start = content.indexOf('[');
                end = content.lastIndexOf(']');
            } else {
                start = content.indexOf('{');
                end = content.lastIndexOf('}');
            }
            if (start < 0 || end <= start) {
                return null;
            }
            JsonNode node = objectMapper.readTree(content.substring(start, end + 1));
            if (node == null) {
                return null;
            }
            if (questionGenerate(purpose) ? !node.isArray() : !node.isObject()) {
                return null;
            }
            return node;
        } catch (Exception ex) {
            return null;
        }
    }

    private boolean isNonBlankText(JsonNode node) {
        return node != null && node.isTextual() && !node.asText().isBlank();
    }

    private boolean isTextInSet(JsonNode node, Set<String> allowed) {
        if (node == null || !node.isTextual()) {
            return false;
        }
        return allowed.contains(node.asText().trim().toUpperCase(Locale.ROOT));
    }

    private boolean isNumberInRange(JsonNode node, double min, double max) {
        if (node == null || !node.isNumber()) {
            return false;
        }
        double value = node.asDouble();
        return value >= min && value <= max;
    }

    private boolean isIntInRange(JsonNode node, int min, int max) {
        if (node == null || !node.isIntegralNumber()) {
            return false;
        }
        int value = node.asInt();
        return value >= min && value <= max;
    }

    private boolean allPassed(List<AiProbeCheckResponse> checks) {
        return checks.stream().allMatch(AiProbeCheckResponse::isPassed);
    }

    private Boolean verifiedCapability(List<AiProbeCheckResponse> checks, String checkName) {
        AiProbeCheckResponse check = checks.stream()
                .filter(c -> checkName.equals(c.getName()))
                .findFirst().orElse(null);
        return check != null && check.isPassed() ? Boolean.TRUE : null;
    }

    private AiProbeCheckResponse failed(String name, String detail) {
        return AiProbeCheckResponse.builder()
                .name(name)
                .passed(false)
                .detail(detail)
                .build();
    }

    private AiProbeCheckResponse failedResponse(String checkName, String reason) {
        return AiProbeCheckResponse.builder()
                .name(checkName)
                .passed(false)
                .detail("响应异常终止（finish_reason=" + reason + "）")
                .build();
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

    private String finishReason(Map<String, Object> response) {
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
        Object reason = firstChoice.get("finish_reason");
        return reason == null ? null : reason.toString();
    }

    private boolean isNormalFinish(String reason) {
        return reason != null && "stop".equalsIgnoreCase(reason.trim());
    }

    /** 响应存在 finish_reason 且不是正常 stop（length/content_filter/error 等）即异常 */
    private boolean isAbnormalFinish(String reason) {
        return reason != null && !reason.isBlank() && !isNormalFinish(reason);
    }

    private String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private String writeChecks(List<AiProbeCheckResponse> checks) {
        try {
            String json = objectMapper.writeValueAsString(checks);
            return json.length() <= 2048 ? json : json.substring(0, 2048);
        } catch (Exception ex) {
            return "[]";
        }
    }

    /** 整次探测共享的总时限：每个串行请求只能使用剩余时间 */
    private static final class ProbeBudget {
        private final long deadlineNanos;

        private ProbeBudget(long deadlineNanos) {
            this.deadlineNanos = deadlineNanos;
        }

        long nextRequestTimeoutMs(long configuredTimeoutMs) {
            long remainingMs = (deadlineNanos - System.nanoTime()) / 1_000_000L;
            if (remainingMs <= 500) {
                throw new AiUpstreamException(AiUpstreamException.TIMEOUT, 0,
                        "探测总时限已用尽，已中止后续检查");
            }
            long configured = Math.max(1000L, configuredTimeoutMs);
            return Math.min(configured, remainingMs);
        }
    }
}
