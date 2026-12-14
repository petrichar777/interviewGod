package com.interviewmaster.backend.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.config.InterviewFeatureProperties;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.InterviewMessageMapper;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.model.InterviewPhase;
import com.interviewmaster.backend.model.PrecheckResult;
import com.interviewmaster.backend.model.InterviewScene;
import com.interviewmaster.backend.model.InterviewTurnPlan;
import com.interviewmaster.backend.model.InterviewTurnPolicy;
import com.interviewmaster.backend.model.dto.response.EvaluateInterviewResponse;
import com.interviewmaster.backend.model.dto.response.InterviewFeatureFlags;
import com.interviewmaster.backend.model.dto.response.InterviewReportListResponse;
import com.interviewmaster.backend.model.dto.response.QuotaInfoResponse;
import com.interviewmaster.backend.model.dto.response.ResumeOptimizeAsyncResponse;
import com.interviewmaster.backend.model.dto.response.ResumeOptimizeResponse;
import com.interviewmaster.backend.model.dto.response.ResumeHistoryItemResponse;
import com.interviewmaster.backend.model.dto.response.ResumeOptimizeResultResponse;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.mapper.ResumeOptimizationMapper;
import com.interviewmaster.backend.mapper.UserMapper;
import com.interviewmaster.backend.model.entity.ResumeOptimization;
import com.interviewmaster.backend.model.entity.User;
import com.interviewmaster.backend.util.DashboardCacheSupport;
import com.interviewmaster.backend.util.RedisUtil;
import com.interviewmaster.backend.util.ServiceUtils;
import com.interviewmaster.backend.model.dto.request.CreateInterviewSessionRequest;
import com.interviewmaster.backend.model.dto.request.InterviewActionRequest;
import com.interviewmaster.backend.model.dto.request.InterviewPrecheckRequest;
import com.interviewmaster.backend.model.dto.request.InterviewReverseQaRequest;
import com.interviewmaster.backend.model.dto.request.RetrainSessionRequest;
import com.interviewmaster.backend.model.dto.request.GenerateSampleAnswerRequest;
import com.interviewmaster.backend.model.dto.request.ResumeOptimizeRequest;
import com.interviewmaster.backend.model.dto.request.FinishInterviewRequest;
import com.interviewmaster.backend.model.dto.request.SubmitInterviewAnswerRequest;
import com.interviewmaster.backend.model.dto.request.UpdateSessionContextRequest;
import com.interviewmaster.backend.model.dto.response.CreateInterviewSessionResponse;
import com.interviewmaster.backend.model.dto.response.FinishInterviewResponse;
import com.interviewmaster.backend.model.dto.response.InterviewSessionDetailResponse;
import com.interviewmaster.backend.model.dto.response.InterviewTrainingSummary;
import com.interviewmaster.backend.model.dto.response.InterviewSessionMessageResponse;
import com.interviewmaster.backend.model.dto.response.InterviewActionResponse;
import com.interviewmaster.backend.model.dto.response.InterviewBrief;
import com.interviewmaster.backend.model.dto.response.InterviewPrecheck;
import com.interviewmaster.backend.model.dto.response.InterviewTurnPlanResponse;
import com.interviewmaster.backend.model.dto.response.DerivedSessionsResponse;
import com.interviewmaster.backend.model.dto.response.RelatedQuestionsResponse;
import com.interviewmaster.backend.model.dto.response.SampleAnswerResponse;
import com.interviewmaster.backend.model.dto.response.InterviewReverseQaResponse;
import com.interviewmaster.backend.model.dto.response.PrecheckSubmitResponse;
import com.interviewmaster.backend.model.dto.response.PrecheckQuestion;
import com.interviewmaster.backend.model.dto.response.MessageReviewTypeResponse;
import com.interviewmaster.backend.model.dto.response.SubmitInterviewAnswerResponse;
import com.interviewmaster.backend.model.dto.response.SessionStageFlow;
import com.interviewmaster.backend.model.dto.response.CoveragePlanItem;
import com.interviewmaster.backend.model.dto.response.CoveragePlanResponse;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import reactor.core.Disposable;
import lombok.extern.slf4j.Slf4j;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.context.ApplicationContext;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Service
@RequiredArgsConstructor
@Slf4j
public class InterviewService {

    /** 综合面试固定轮次上限（IM-07 的时长与阶段预期以此为准） */
    private static final int GENERAL_TOTAL_TURNS = 6;

    /** 训练双模：全真（默认）/ 训练 */
    private static final String SIMULATION_MODE_FULL = "FULL_SIM";
    private static final String SIMULATION_MODE_TRAINING = "TRAINING";

    /** 会话 hash 中的阶段字段（与 im_interview_session.interview_phase 对应） */
    private static final String FIELD_INTERVIEW_PHASE = "interviewPhase";
    private static final String FIELD_SIMULATION_MODE = "simulationMode";
    private static final String FIELD_RETRAIN_FROM = "retrainFromSessionId";
    private static final String FIELD_TARGET_LEVEL = "targetLevel";
    private static final String FIELD_INTERVIEW_ROUND = "interviewRound";
    private static final String FIELD_TARGET_COMPANY = "targetCompany";
    private static final String FIELD_REVIEW_CONTENT = "reviewContent";
    /** 预检产物（T-11）：brief 与澄清问题 */
    private static final String FIELD_BRIEF = "brief";
    private static final String FIELD_PRECHECK_QUESTIONS = "precheckQuestions";
    /** 预检模型调用超时上限（NFR-01：超时可跳过） */
    private static final long PRECHECK_TIMEOUT_MS = 30000L;
    /** 提交预检时等待后台任务的最长毫秒数：赶得上就用 brief，赶不上就走降级 */
    private static final long PRECHECK_AWAIT_MS = 5000L;
    /** 各轮作答用时（T-09）：hash 字段前缀 + 轮次 */
    private static final String FIELD_DURATION_PREFIX = "durationMs:";
    /** 训练动作已用次数（T-10）：hash 字段前缀 + hint/rephrase */
    private static final String FIELD_ACTION_USED_PREFIX = "actionUsed:";
    /** 本轮评级封顶标记（T-10）：hash 字段前缀 + 轮次 */
    private static final String FIELD_REVIEW_CAP_PREFIX = "reviewCap:";
    /** 训练动作每场各限 2 次（FR-07） */
    private static final int TRAINING_ACTION_LIMIT = 2;
    /** 反问环节（T-13） */
    private static final String FIELD_REVERSE_QA_SUGGESTIONS = "reverseQaSuggestions";
    private static final String FIELD_REVERSE_QA_USER = "reverseQaUser";
    private static final String FIELD_REVERSE_QA_SKIPPED = "reverseQaSkipped";
    private static final String FIELD_REVERSE_QA_STATUS = "reverseQaStatus";
    /** 本场是否考纲驱动（T-14）：false 表示预检未完成或功能位关闭，走固定轮次 */
    private static final String FIELD_COVERAGE_DRIVEN = "coverageDriven";
    /** 参考答法（T-15）：幂等键前缀，同会话同维度只生成一次 */
    private static final String SAMPLE_ANSWER_KEY_PREFIX = "interview:sample:";
    /** 参考答法在会话 hash 中的汇总字段 */
    private static final String FIELD_SAMPLE_ANSWERS = "sampleAnswers";
    /** 专项续练（T-16）：来源会话与绑定能力的会话字段 */
    private static final String FIELD_RETRAIN_ABILITY = "retrainAbility";
    /** 专项续练总轮次（T-16 / D-4：固定 3 轮） */
    private static final int RETRAIN_TOTAL_TURNS = 3;
    /** 异步预生成的答法条数（T-15：最低 2 项） */
    private static final int SAMPLE_ANSWER_PREGEN_COUNT = 2;
    /** 参考答法缓存时长（24h） */
    private static final Duration SAMPLE_ANSWER_TTL = Duration.ofHours(24);
    private static final String ACTION_HINT = "HINT";
    private static final String ACTION_REPHRASE = "REPHRASE";
    private static final String REVIEW_TYPE_IMPROVE = "IMPROVE";
    private static final String FIELD_FF_COVERAGE_DRIVEN = "ffCoverageDriven";
    private static final String FIELD_FF_TRAINING_MODE = "ffTrainingMode";
    private static final String FIELD_FF_PRESCRIPTION_REPORT = "ffPrescriptionReport";

    /** 算法模式未指定方向时的默认追问链路 */
    private static final List<String> DEFAULT_ALGO_FLOW_STEPS = List.of(
            "请先给出朴素解法", "请继续说明优化思路", "请分析时间与空间复杂度", "请补充边界 Case",
            "请给出同类题变式与迁移方法");

    // 全局自增序列键，用于生成唯一 session/message ID。
    // 注意：这些 INCR key 故意不设 TTL——过期重置会导致 ID 碰撞。
    // 每个 key 仅占用几十字节，不存在内存泄漏风险。
    private static final String SESSION_ID_KEY = "interview:seq:session";
    private static final String MESSAGE_ID_KEY = "interview:seq:message";
    private static final String RESUME_FILE_KEY_PREFIX = "interview:resume:file:";
    private static final String SESSION_KEY_PREFIX = "interview:session:";
    private static final String SESSION_MESSAGES_KEY_SUFFIX = ":messages";
    private static final String ALGO_FLOW_STEPS_SEPARATOR = "||";
    private static final String STREAM_KEY_PREFIX = "interview:stream:";
    private static final int STREAM_EXPIRES_IN_SEC = 300;
    private static final Duration SESSION_TTL = Duration.ofDays(2);

    private static final String RESUME_DAILY_KEY_PREFIX = "resume:daily:";
    private static final String RESUME_QUOTA_HOLD_PREFIX = "resume:quota:hold:";
    private static final String RESUME_QUOTA_REFUNDED_PREFIX = "resume:quota:refunded:";
    private static final int RESUME_BASE_MAX_DAILY = 5;
    private static final Duration RESUME_QUOTA_MEMO_TTL = Duration.ofHours(24);
    private static final Duration RESUME_TASK_TIMEOUT = Duration.ofMinutes(30);
    private static final String QUOTA_HOLD_EXTRA = "EXTRA";
    private static final String QUOTA_HOLD_DAILY = "DAILY";

    private static final ThreadPoolExecutor ASYNC_EXECUTOR = new ThreadPoolExecutor(
            2, 4, 60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(20),
            new ThreadPoolExecutor.AbortPolicy());

    /**
     * 逐轮评价标签（reviewType）的异步分类器线程池。
     * 流式输出结束后再做一次轻量分类调用，避免给主链路增加首字延迟；
     * 分类失败不影响作答推进，标签保持「未评定」。
     */
    private static final ThreadPoolExecutor REVIEW_CLASSIFIER_EXECUTOR = new ThreadPoolExecutor(
            1, 2, 60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(200),
            runnable -> {
                Thread thread = new Thread(runnable, "review-classifier");
                thread.setDaemon(true);
                return thread;
            },
            new ThreadPoolExecutor.DiscardOldestPolicy());

    /**
     * 预检任务线程池：与评估线程池分开，避免评估高峰把预检饿死。
     */
    private static final ThreadPoolExecutor PRECHECK_EXECUTOR = new ThreadPoolExecutor(
            2, 4, 60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(20),
            new ThreadPoolExecutor.AbortPolicy());

    /**
     * 进行中的预检任务：提交预检时可等待它完成，拿到 brief 与清单。
     */
    private final Map<Long, CompletableFuture<PrecheckResult>> pendingPrechecks = new java.util.concurrent.ConcurrentHashMap<>();

    private final StringRedisTemplate stringRedisTemplate;
    private final InterviewSessionMapper interviewSessionMapper;
    private final InterviewMessageMapper interviewMessageMapper;
    /** 题库关键词检索（T-16） */
    private final QuestionMapper questionMapper;
    private final DeepSeekService deepSeekService;
    private final ObjectMapper objectMapper;
    private final RedisUtil redisUtil;
    private final CheckinService checkinService;
    private final UserMapper userMapper;
    private final ResumeOptimizationMapper resumeOptimizationMapper;
    private final ApplicationContext applicationContext;
    private final InterviewFeatureProperties interviewFeatureProperties;

    // 创建模拟面试会话
    public CreateInterviewSessionResponse createSession(Long userId, CreateInterviewSessionRequest request) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        // 先校验参数，避免校验失败时已扣除每日次数
        String mode = normalizeMode(request.getMode());
        String style = normalizeStyle(request.getStyle());
        String algorithmDirection = trimToNull(request.getAlgorithmDirection());
        if ("ALGORITHM".equals(mode) && algorithmDirection == null)
            throw new BusinessException("参数错误：algorithmDirection 不能为空");
        String jobTitle = resolveJobTitle(mode, request.getJobTitle(), algorithmDirection);
        String jdText = resolveJdText(mode, request.getJdText(), algorithmDirection);
        String resumeContext = resolveResumeContext(userId, request);
        // 本次会话的功能位：开关 + 灰度分桶，创建时定一次，后续只读不重算（T-03）
        InterviewFeatureFlags featureFlags = resolveFeatureFlagsForNewSession(userId);
        String simulationMode = resolveSimulationMode(request.getSimulationMode(), featureFlags);
        // 面试场景（T-05）：职级/轮次/公司仅影响提问视角，缺失时回落 中级/一面/空
        InterviewScene scene = InterviewScene.of(
                request.getTargetLevel(), request.getInterviewRound(), request.getTargetCompany());

        boolean quotaExhausted = consumeInterviewQuota(userId);
        if (quotaExhausted) throw new BusinessException(429, "今日面试次数已用完，明日恢复");
        List<String> algoFlowSteps = resolveAlgoFlowSteps(mode, style, algorithmDirection);
        Long sessionId = stringRedisTemplate.opsForValue().increment(SESSION_ID_KEY);
        Long messageId = stringRedisTemplate.opsForValue().increment(MESSAGE_ID_KEY);
        if (sessionId == null || messageId == null) {
            throw new BusinessException(500, "服务器内部错误");
        }
        LocalDateTime now = LocalDateTime.now();
        String createdAt = now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        String title = jobTitle + " - 模拟面试";
        String sessionCode = buildSessionCode(now, sessionId);
        // 开场说明与第一问共用同一份阶段计划，避免两处描述不一致（T-07）
        SessionStageFlow stageFlow = buildStageFlow(mode, algoFlowSteps);
        String openingBrief = buildOpeningPlan(mode, stageFlow);
        String welcomeText = buildWelcomeText(mode, style, scene, stageFlow);

        // T-11：资料预检异步执行，创建会话不等待模型；前端轮询 + 随时可跳过
        PrecheckResult precheckResult = new PrecheckResult();

        persistSession(userId, sessionId, sessionCode, title, mode, style, welcomeText, jdText, resumeContext,
                algorithmDirection, algoFlowSteps, now, simulationMode, featureFlags, scene,
                precheckResult);
        // 预检完成后才生成开场（首问）并进入 OPENING
        advancePhase(sessionId, InterviewPhase.PRECHECK);
        schedulePrecheck(sessionId, jobTitle, jdText, resumeContext, scene);

        CreateInterviewSessionResponse response = new CreateInterviewSessionResponse();
        response.setSessionId(sessionId);
        response.setSessionCode(sessionCode);
        response.setTitle(title);
        response.setMode(mode);
        response.setStatus("IN_PROGRESS");
        response.setQuotaExhausted(quotaExhausted);
        response.setWelcomeText(welcomeText);
        response.setAlgoFlow(buildAlgoFlow(mode, algoFlowSteps));
        response.setStageFlow(stageFlow);
        response.setFirstMessage(null);
        response.setInterviewPhase(InterviewPhase.PRECHECK.name());
        response.setSimulationMode(simulationMode);
        response.setFeatureFlags(featureFlags);
        applyScene(response, scene);
        boolean training = SIMULATION_MODE_TRAINING.equals(simulationMode);
        response.setHintRemaining(training ? TRAINING_ACTION_LIMIT : 0);
        response.setRephraseRemaining(training ? TRAINING_ACTION_LIMIT : 0);
        response.setPrecheck(buildPendingPrecheckPayload());
        return response;
    }

    /**
     * 资料预检（T-11 / FR-04 / NFR-01）。
     *
     * <p>一次模型调用同时产出 brief、覆盖清单与澄清问题。实测该调用常超过 8 秒，
     * 因此异步执行：创建会话立刻返回，前端轮询预检状态、随时可跳过，
     * 绝不把用户卡在加载态。超时或失败时降级为固定轮次。</p>
     */
    private CompletableFuture<PrecheckResult> schedulePrecheck(Long sessionId, String jobTitle, String jdText,
                                                               String resumeContext, InterviewScene scene) {
        CompletableFuture<PrecheckResult> future;
        try {
        future = CompletableFuture.supplyAsync(() -> {
            PrecheckResult result = runPrecheck(jobTitle, jdText, resumeContext, scene);
            persistPrecheckArtifacts(sessionId, result);
            return result;
        }, PRECHECK_EXECUTOR);
        } catch (RejectedExecutionException ex) {
            PrecheckResult fallback = new PrecheckResult();
            persistPrecheckArtifacts(sessionId, fallback);
            return CompletableFuture.completedFuture(fallback);
        }
        pendingPrechecks.put(sessionId, future);
        future.whenComplete((ignored, error) -> pendingPrechecks.remove(sessionId));
        return future;
    }

    /**
     * 预检产物落库（会话 hash + MySQL）。清单写好后 coverageStatus 直接 READY，
     * 首轮出题即可绑定能力项。
     */
    void persistPrecheckArtifacts(Long sessionId, PrecheckResult result) {
        String sessionKey = SESSION_KEY_PREFIX + sessionId;
        if ("true".equals(asString(stringRedisTemplate.opsForHash().get(sessionKey, "precheckCommitted")))) return;
        InterviewPhase activePhase = InterviewPhase.from(stringRedisTemplate.opsForHash().get(sessionKey, FIELD_INTERVIEW_PHASE));
        if (activePhase != null && activePhase != InterviewPhase.PRECHECK && activePhase != InterviewPhase.INIT) return;
        String briefJson = serializeJson(result.getBrief() == null ? InterviewBrief.empty() : result.getBrief());
        String coverageJson = serializeJson(result.getAbilities() == null ? List.of() : result.getAbilities());
        boolean coverageReady = result.getAbilities() != null && !result.getAbilities().isEmpty();
        Map<String, String> payload = new HashMap<>();
        payload.put(FIELD_BRIEF, briefJson);
        payload.put("coveragePlan", coverageJson);
        payload.put("coverageStatus", coverageReady ? "READY" : "EMPTY");
        payload.put(FIELD_PRECHECK_QUESTIONS,
                serializeJson(result.getQuestions() == null ? List.of() : result.getQuestions()));
        payload.put("precheckDegraded", String.valueOf(result.isEmpty()));
        payload.put("precheckStatus", result.isEmpty() ? "EMPTY" : "READY");
        // T-14：清单产出即考纲驱动；预检降级则本场走固定轮次
        payload.put(FIELD_COVERAGE_DRIVEN, String.valueOf(coverageReady));
        try {
            writeSessionPatch(sessionId, payload);
        } catch (Exception ex) {
            log.warn("Failed to write precheck artifacts to session hash. sessionId={}, reason={}",
                    sessionId, ex.getMessage());
        }
        try {
            interviewSessionMapper.upsertPrecheckArtifacts(sessionId, briefJson, coverageJson);
        } catch (Exception ex) {
            log.warn("Failed to persist precheck artifacts. sessionId={}, reason={}", sessionId, ex.getMessage());
        }
    }

    /**
     * 查询预检状态（T-11）：前端轮询该接口拿 brief、清单与澄清问题。
     */
    public InterviewPrecheck getPrecheck(Long userId, Long sessionId) {
        Map<Object, Object> sessionData = getSessionDataWithPermissionCheck(userId, sessionId);
        return buildSessionPrecheck(sessionData);
    }

    private PrecheckResult runPrecheck(String jobTitle, String jdText, String resumeContext, InterviewScene scene) {
        try {
            PrecheckResult result = deepSeekService.generateBriefAndCoverage(
                    jobTitle, jdText, resumeContext, scene.describe(), PRECHECK_TIMEOUT_MS);
            return result == null ? new PrecheckResult() : result;
        } catch (Exception ex) {
            log.warn("Precheck generation failed, degrade to fixed turns. reason={}", ex.getMessage());
            PrecheckResult fallback = new PrecheckResult();
            fallback.setBrief(InterviewBrief.empty());
            return fallback;
        }
    }

    /**
     * 重建会话时的预检载荷（T-11）：从会话 hash 取 brief 与清单，澄清问题从 Redis 取。
     */
    private InterviewPrecheck buildSessionPrecheck(Map<Object, Object> sessionData) {
        InterviewPrecheck payload = new InterviewPrecheck();
        payload.setBrief(parseBrief(sessionData.get(FIELD_BRIEF)));
        payload.setAbilities(Boolean.TRUE.equals(resolveFeatureFlags(sessionData).getCoverageDriven())
                ? parseCoveragePlan(sessionData.get("coveragePlan")) : List.of());
        List<PrecheckQuestion> questions = new ArrayList<>();
        String rawQuestions = trimToNull(asString(sessionData.get(FIELD_PRECHECK_QUESTIONS)));
        if (rawQuestions != null) {
            try {
                questions = objectMapper.readValue(rawQuestions, new TypeReference<List<PrecheckQuestion>>() {});
            } catch (Exception ex) {
                log.warn("Failed to parse precheck questions, treat as empty. reason={}", ex.getMessage());
            }
        }
        payload.setQuestions(questions == null ? new ArrayList<>() : questions);
        boolean degraded = Boolean.parseBoolean(asString(sessionData.get("precheckDegraded")));
        payload.setDegraded(degraded);
        String status = trimToNull(asString(sessionData.get("precheckStatus")));
        if (status == null) {
            status = degraded ? "EMPTY" : "READY";
        }
        payload.setStatus(status);
        return payload;
    }

    private InterviewPrecheck buildPrecheckPayload(PrecheckResult result) {
        InterviewPrecheck payload = new InterviewPrecheck();
        payload.setBrief(result.getBrief() == null ? InterviewBrief.empty() : result.getBrief());
        payload.setAbilities(result.getAbilities() == null ? new ArrayList<>() : result.getAbilities());
        payload.setQuestions(result.getQuestions() == null ? new ArrayList<>() : result.getQuestions());
        boolean degraded = result.isEmpty();
        payload.setDegraded(degraded);
        payload.setDegradedReason(degraded ? "资料预检未在时限内完成，已按固定轮次进行" : null);
        payload.setStatus(degraded ? "EMPTY" : "READY");
        return payload;
    }

    /**
     * 创建会话时的预检载荷：生成在后台跑，这里先回 PENDING，前端轮询刷新。
     */
    private InterviewPrecheck buildPendingPrecheckPayload() {
        InterviewPrecheck payload = new InterviewPrecheck();
        payload.setBrief(InterviewBrief.empty());
        payload.setAbilities(new ArrayList<>());
        payload.setQuestions(new ArrayList<>());
        payload.setDegraded(false);
        payload.setStatus("PENDING");
        return payload;
    }

    /**
     * 提交资料预检（T-11 / FR-04）。
     *
     * <p>「回答」与「跳过」走同一个接口：无论哪种，都会落库预检结果并生成开场首问，
     * 会话从 PRECHECK 迁移到 OPENING。用户不填任何东西也不会被卡住。</p>
     */
    public PrecheckSubmitResponse submitPrecheck(Long userId, Long sessionId, InterviewPrecheckRequest request) {
        Map<Object, Object> sessionData = getSessionDataWithPermissionCheck(userId, sessionId);
        if ("FINISHED".equals(asString(sessionData.get("status")))) {
            throw new BusinessException("会话已结束，不能提交资料预检");
        }
        InterviewPhase phase = resolvePhase(sessionData);
        if (phase != null && phase != InterviewPhase.PRECHECK) {
            throw new BusinessException(409, "资料预检已完成，无需重复提交");
        }
        String submitLock = SESSION_KEY_PREFIX + sessionId + ":precheck-submit";
        if (!Boolean.TRUE.equals(stringRedisTemplate.opsForValue().setIfAbsent(submitLock, "1", Duration.ofMinutes(5))))
            throw new BusinessException(409, "请求正在处理中，请稍后重试");
        try {
        boolean skipped = request == null || Boolean.TRUE.equals(request.getSkipped());
        List<InterviewPrecheckRequest.Answer> answers =
                request == null || request.getAnswers() == null ? List.of() : request.getAnswers();

        String sessionKey = SESSION_KEY_PREFIX + sessionId;
        stringRedisTemplate.opsForHash().put(sessionKey, "precheckAnswers", serializeJson(answers));
        stringRedisTemplate.opsForHash().put(sessionKey, "precheckSkipped", String.valueOf(skipped));
        if (skipped) writeSessionPatch(sessionId, Map.of("precheckCommitted", "true", "precheckSkipped", "true"));

        String mode = asString(sessionData.get("mode"));
        String style = asString(sessionData.get("style"));
        String jobTitle = asString(sessionData.get("title"));
        String jdText = asString(sessionData.get("jdText"));
        String resumeContext = asString(sessionData.get("resumeContext"));
        InterviewScene scene = resolveScene(sessionData);
        List<String> algoSteps = parseAlgoFlowSteps(sessionData.get("algoFlowSteps"));
        // 赶得上就等后台预检完成，把 brief 与清单带进开场；赶不上走降级，不阻塞用户
        PrecheckResult awaited = skipped ? null : awaitPrecheck(sessionId);
        Map<Object, Object> latest = stringRedisTemplate.opsForHash().entries(SESSION_KEY_PREFIX + sessionId);
        Map<Object, Object> effectiveSession = (latest == null || latest.isEmpty()) ? sessionData : latest;

        boolean coverageActive = isCoverageDrivenEnabled(effectiveSession);
        Map<String, String> frozen = new HashMap<>();
        frozen.put("precheckCommitted", "true");
        frozen.put("precheckSkipped", String.valueOf(skipped));
        frozen.put(FIELD_COVERAGE_DRIVEN, String.valueOf(coverageActive));
        if ("PENDING".equals(asString(effectiveSession.get("precheckStatus")))) frozen.put("precheckStatus", "EMPTY");
        if (!coverageActive) frozen.put("coverageStatus", "EMPTY");
        writeSessionPatch(sessionId, frozen);
        effectiveSession.putAll(frozen);
        int plannedTurns = resolveTurnPolicy(effectiveSession).getTurnLimit();
        SessionStageFlow stageFlow = buildStageFlow(mode, algoSteps, plannedTurns);
        String openingBrief = buildOpeningPlan(mode, stageFlow, plannedTurns);
        InterviewBrief confirmedBrief = parseBrief(effectiveSession.get(FIELD_BRIEF));
        if (confirmedBrief == null) confirmedBrief = InterviewBrief.empty();
        confirmedBrief.setAnswers(answers);
        String confirmedJson = serializeJson(confirmedBrief);
        stringRedisTemplate.opsForHash().put(sessionKey, FIELD_BRIEF, confirmedJson);
        interviewSessionMapper.upsertPrecheckArtifacts(sessionId, confirmedJson, serializeJson(parseCoveragePlan(effectiveSession.get("coveragePlan"))));
        effectiveSession.put(FIELD_BRIEF, confirmedJson);
        String firstContent = buildFirstQuestion(mode, jobTitle, style, algoSteps, scene, openingBrief);
        InterviewTurnPlan.TurnGoal firstGoal = resolveTurnPolicy(effectiveSession).getTurnPlan().goalOf(1);
        if (firstGoal != null && firstGoal.getAbility() != null)
            firstContent = "我是本场面试官，今天按" + scene.summary() + "的场景进行面试。本场" + openingBrief
                    + "。第一问：请结合你自己的经历，说明「" + firstGoal.getAbility() + "」的基本原理和使用场景。";
        try {
            String aiContent = deepSeekService.generateOpeningQuestion(
                    jobTitle, mode, style, jdText, resumeContext,
                    buildOpeningContext(scene, effectiveSession, answers, awaited) + "；第一问必须围绕："
                            + buildTurnGoalBrief(resolveTurnPolicy(effectiveSession), 1), openingBrief);
            if (aiContent != null && !aiContent.isBlank()) {
                firstContent = sanitizeOpening(aiContent);
            }
        } catch (Exception ex) {
            log.warn("DeepSeek opening generation failed after precheck, fallback to template. sessionId={}, reason={}",
                    sessionId, ex.getMessage());
        }

        LocalDateTime now = LocalDateTime.now();
        String createdAt = now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        Long messageId = nextMessageId();
        persistFirstMessage(sessionId, messageId, firstContent, createdAt);
        persistRuntimePatch(sessionId, Map.of(FIELD_COVERAGE_DRIVEN,
                String.valueOf(isCoverageDrivenEnabled(effectiveSession))));
        // 预检完成 → 进入 OPENING，等待候选人首次作答
        advancePhase(sessionId, InterviewPhase.OPENING);

        PrecheckSubmitResponse response = new PrecheckSubmitResponse();
        response.setSessionId(sessionId);
        response.setFirstMessage(buildFirstMessage(messageId, firstContent, createdAt));
        response.setBrief(parseBrief(effectiveSession.get(FIELD_BRIEF)));
        response.setCoveragePlan(parseCoveragePlan(effectiveSession.get("coveragePlan")));
        response.setSkipped(skipped);
        response.setInterviewPhase(InterviewPhase.OPENING.name());
        return response;
        } finally { stringRedisTemplate.delete(submitLock); }
    }

    /**
     * 预检完成前的会话快照：清单还没写好时按最少轮数推导。
     */
    private Map<Object, Object> effectiveSessionPrecheck(Map<Object, Object> sessionData) {
        Map<Object, Object> latest = stringRedisTemplate.opsForHash().entries(SESSION_KEY_PREFIX + resolveSessionIdFromData(sessionData));
        return (latest == null || latest.isEmpty()) ? sessionData : latest;
    }

    private Long resolveSessionIdFromData(Map<Object, Object> sessionData) {
        return ServiceUtils.toLongOrNull(sessionData.get("id"));
    }

    /**
     * 等待后台预检任务（最多 5 秒）。赶得上就用它的 brief，赶不上就按降级继续。
     */
    private PrecheckResult awaitPrecheck(Long sessionId) {
        CompletableFuture<PrecheckResult> future = pendingPrechecks.get(sessionId);
        if (future == null) {
            return null;
        }
        try {
            return future.get(PRECHECK_AWAIT_MS, TimeUnit.MILLISECONDS);
        } catch (Exception ex) {
            log.info("Precheck not ready within budget, continue with degraded context. sessionId={}", sessionId);
            return null;
        }
    }

    /**
     * 开场上下文 = 场景 + brief 摘要 + 用户补充回答，让首问能接着预检结果往下问。
     */
    private String buildOpeningContext(InterviewScene scene, Map<Object, Object> sessionData,
                                       List<InterviewPrecheckRequest.Answer> answers, PrecheckResult awaited) {
        StringBuilder sb = new StringBuilder(scene.describe());
        InterviewBrief brief = awaited != null && awaited.getBrief() != null
                ? awaited.getBrief()
                : parseBrief(sessionData.get(FIELD_BRIEF));
        if (brief != null && brief.getSummary() != null && !brief.getSummary().isBlank()) {
            sb.append("；已确认的候选人画像：").append(brief.getSummary());
        }
        StringBuilder answered = new StringBuilder();
        for (InterviewPrecheckRequest.Answer answer : answers) {
            if (answer == null) {
                continue;
            }
            String text = trimToNull(answer.getAnswer());
            if (text == null) {
                continue;
            }
            if (answered.length() > 0) {
                answered.append("；");
            }
            answered.append(text);
        }
        if (answered.length() > 0) {
            sb.append("；候选人补充说明：").append(answered);
        }
        return sb.toString();
    }

    private InterviewBrief parseBrief(Object raw) {
        String json = trimToNull(asString(raw));
        if (json == null) {
            return InterviewBrief.empty();
        }
        try {
            InterviewBrief brief = objectMapper.readValue(json, InterviewBrief.class);
            return brief == null ? InterviewBrief.empty() : brief;
        } catch (Exception ex) {
            log.warn("Failed to parse brief, treat as empty. reason={}", ex.getMessage());
            return InterviewBrief.empty();
        }
    }

    /** 文本截断（T-15 输入约束用）：超长按字数截断并补省略号 */
    private String truncateForPrompt(String text, int max) {
        String value = trimToNull(text);
        if (value == null) {
            return "无";
        }
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }

    // ────────────────────────── 弱项续练与题库跳转（T-16） ──────────────────────────

    /**
     * 创建专项续练会话（T-16 / FR-12 / D-4）。
     *
     * <p>继承来源会话的模式、场景与资料，绑定一项弱项能力，固定 3 轮三角度且不早停。
     * 额度不足直接阻断并给出引导（EX-11）；来源会话必须属于当前用户（安全要求）。</p>
     */
    public CreateInterviewSessionResponse createRetrainSession(Long userId, RetrainSessionRequest request) {
        if (request == null || request.getSourceSessionId() == null) {
            throw new BusinessException("参数错误：sourceSessionId 不能为空");
        }
        Long sourceSessionId = request.getSourceSessionId();
        // 归属校验：读不到即视为不存在或不属于本人
        Map<Object, Object> source = getSessionDataWithPermissionCheck(userId, sourceSessionId);
        if (source == null || source.isEmpty()) {
            throw new BusinessException(404, "来源会话不存在或无权访问");
        }

        String ability = resolveRetrainAbility(request.getAbility(), source);
        if (ability == null) {
            throw new BusinessException("来源会话里没有可续练的能力项，无法创建专项练习");
        }

        // 额度校验（EX-11）：专项续练占用一次面试额度，不足则阻断并引导
        boolean quotaExhausted = consumeInterviewQuota(userId);
        if (quotaExhausted) {
            throw new BusinessException("今日面试次数已用完，明天再来或联系管理员发放额外次数");
        }

        String mode = defaultString(asString(source.get("mode")), "COMPREHENSIVE");
        String style = defaultString(asString(source.get("style")), "GUIDED");
        String simulationMode = resolveStoredSimulationMode(source);
        InterviewFeatureFlags featureFlags = resolveFeatureFlags(source);
        InterviewScene scene = resolveScene(source);
        String jdText = asString(source.get("jdText"));
        String resumeContext = asString(source.get("resumeContext"));
        String title = ability + "专项 - 模拟面试";

        Long sessionId = stringRedisTemplate.opsForValue().increment(SESSION_ID_KEY);
        if (sessionId == null) {
            throw new BusinessException(500, "服务器内部错误");
        }
        LocalDateTime now = LocalDateTime.now();
        String sessionCode = buildSessionCode(now, sessionId);
        List<String> algoFlowSteps = parseAlgoFlowSteps(source.get("algoFlowSteps"));

        // 专项会话不重跑预检：资料与能力项已继承，直接开场
        persistSession(userId, sessionId, sessionCode, title, mode, style,
                buildRetrainWelcomeText(ability), jdText, resumeContext, "", algoFlowSteps, now,
                simulationMode, featureFlags, scene, new PrecheckResult(), sourceSessionId, ability);
        // 专项会话：预检状态直接落到 EMPTY（无预检产物），轮次由来源会话派生固定 3 轮
        Map<String, String> sessionPayload = new HashMap<>();
        sessionPayload.put("precheckStatus", "EMPTY");
        sessionPayload.put("coverageStatus", "EMPTY");
        sessionPayload.put(FIELD_COVERAGE_DRIVEN, "false");
        stringRedisTemplate.opsForHash().putAll(SESSION_KEY_PREFIX + sessionId, sessionPayload);

        SessionStageFlow stageFlow = buildStageFlow(mode, algoFlowSteps, RETRAIN_TOTAL_TURNS);
        String openingBrief = buildOpeningPlan(mode, stageFlow, RETRAIN_TOTAL_TURNS);
        String firstContent = "我是本场专项面试官。本场" + openingBrief + "。第一问：请说明「" + ability + "」的基本原理及适用条件。";
        try {
            String aiContent = deepSeekService.generateOpeningQuestion(
                    ability, mode, style, jdText, resumeContext,
                    buildRetrainOpeningContext(ability, scene), openingBrief);
            if (aiContent != null && !aiContent.isBlank()) {
                firstContent = sanitizeOpening(aiContent);
            }
        } catch (Exception ex) {
            log.warn("Retrain opening generation failed, fallback to template. sessionId={}, reason={}",
                    sessionId, ex.getMessage());
        }
        LocalDateTime messageTime = LocalDateTime.now();
        String createdAt = messageTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        Long messageId = nextMessageId();
        persistFirstMessage(sessionId, messageId, firstContent, createdAt);
        advancePhase(sessionId, InterviewPhase.OPENING);

        CreateInterviewSessionResponse response = new CreateInterviewSessionResponse();
        response.setSessionId(sessionId);
        response.setSessionCode(sessionCode);
        response.setTitle(title);
        response.setMode(mode);
        response.setStatus("IN_PROGRESS");
        response.setQuotaExhausted(false);
        response.setWelcomeText(buildRetrainWelcomeText(ability));
        response.setAlgoFlow(buildAlgoFlow(mode, algoFlowSteps));
        response.setStageFlow(stageFlow);
        response.setFirstMessage(buildFirstMessage(messageId, firstContent, createdAt));
        response.setInterviewPhase(InterviewPhase.OPENING.name());
        response.setSimulationMode(simulationMode);
        response.setFeatureFlags(featureFlags);
        applyScene(response, scene);
        boolean training = SIMULATION_MODE_TRAINING.equals(simulationMode);
        response.setHintRemaining(training ? TRAINING_ACTION_LIMIT : 0);
        response.setRephraseRemaining(training ? TRAINING_ACTION_LIMIT : 0);
        response.setRetrainAbility(ability);
        response.setRetrainSourceSessionId(sourceSessionId);
        return response;
    }

    /**
     * 专项能力项的确定（T-16）：指定优先，否则取来源会话里最弱的一项。
     *
     * <p>判定顺序：覆盖清单里未覆盖的能力 → 覆盖清单里第一个 → 评估里分数最低的维度。</p>
     */
    String resolveRetrainAbility(String requested, Map<Object, Object> source) {
        String explicit = trimToNull(requested);
        if (explicit != null) {
            return explicit;
        }
        for (CoveragePlanItem item : parseCoveragePlan(source.get("coveragePlan"))) {
            if (item != null && item.getAbility() != null && !Boolean.TRUE.equals(item.getCovered())) {
                return item.getAbility();
            }
        }
        for (CoveragePlanItem item : parseCoveragePlan(source.get("coveragePlan"))) {
            if (item != null && item.getAbility() != null) {
                return item.getAbility();
            }
        }
        String evaluationJson = trimToNull(asString(source.get("evaluation")));
        if (evaluationJson != null) {
            try {
                EvaluateInterviewResponse evaluation = objectMapper.readValue(evaluationJson,
                        EvaluateInterviewResponse.class);
                List<EvaluateInterviewResponse.DimensionScore> dimensions = selectSampleAnswerTargets(evaluation);
                if (!dimensions.isEmpty()) {
                    return dimensions.get(0).getName();
                }
            } catch (Exception ex) {
                log.warn("Failed to resolve retrain ability from evaluation. reason={}", ex.getMessage());
            }
        }
        return null;
    }

    /** 专项开场的上下文：明确本场只围绕该能力 */
    private String buildRetrainOpeningContext(String ability, InterviewScene scene) {
        return scene.describe() + "；本场是专项续练，只围绕「" + ability + "」这一项能力展开，不要扩散到其他能力。";
    }

    private String buildRetrainWelcomeText(String ability) {
        return "这是一场针对「" + ability + "」的专项续练，共 " + RETRAIN_TOTAL_TURNS
                + " 轮，分别从原理、落地、取舍三个角度追问同一项能力。准备好后我们开始。";
    }

    /**
     * 消耗一次面试额度（T-16 抽取）：优先用赠送额度，其次每日基础额度。
     *
     * @return true 表示额度已用尽
     */
    boolean consumeInterviewQuota(Long userId) {
        boolean consumedExtra = userMapper.decrementExtraInterviewQuota(userId) > 0;
        if (consumedExtra) {
            return false;
        }
        String dailyKey = "interview:daily:" + userId + ":" + LocalDate.now();
        Long dailyCount = redisUtil.incrementWithExpiry(dailyKey, Duration.ofDays(1));
        int baseMaxDaily = checkinService.getContinuousDays(userId) >= 7 ? 7 : 6;
        return dailyCount != null && dailyCount > baseMaxDaily;
    }

    /**
     * 能力 → 题库映射（T-16 / EX-12）。
     *
     * <p>按能力关键词做模糊匹配；没有命中时 count=0，前端把入口置灰。</p>
     */
    public RelatedQuestionsResponse getRelatedQuestions(Long userId, Long sessionId, String ability) {
        getSessionDataWithPermissionCheck(userId, sessionId);
        RelatedQuestionsResponse response = new RelatedQuestionsResponse();
        String target = trimToNull(ability);
        if (target == null) {
            // 没指定能力时，取来源会话里绑定或最弱的一项
            Map<Object, Object> source = getSessionDataWithPermissionCheck(userId, sessionId);
            target = resolveRetrainAbility(null, source);
        }
        response.setAbility(target);
        response.setPracticePath("/app/practice");
        if (target == null) {
            response.setCount(0);
            return response;
        }
        List<String> keywords = extractAbilityKeywords(target);
        List<RelatedQuestionsResponse.Question> matched = new ArrayList<>();
        for (String keyword : keywords) {
            List<Map<String, Object>> rows = questionMapper.searchByKeyword(keyword, 5);
            if (rows == null) {
                continue;
            }
            for (Map<String, Object> row : rows) {
                RelatedQuestionsResponse.Question question = new RelatedQuestionsResponse.Question();
                question.setId(ServiceUtils.toLongOrNull(row.get("id")));
                question.setModuleId(ServiceUtils.toLongOrNull(row.get("moduleId")));
                String stem = asString(row.get("stem"));
                question.setStem(stem == null ? null : (stem.length() > 80 ? stem.substring(0, 80) : stem));
                question.setDifficulty(ServiceUtils.toIntegerOrNull(row.get("difficulty")));
                question.setMatchedKeyword(keyword);
                boolean duplicated = matched.stream().anyMatch(existing -> existing.getId() != null
                        && existing.getId().equals(question.getId()));
                if (!duplicated) {
                    matched.add(question);
                }
            }
            if (matched.size() >= 8) {
                break;
            }
        }
        response.setQuestions(matched);
        response.setCount(matched.size());
        return response;
    }

    /**
     * 能力项拆关键词（T-16）：把「分库分表与数据倾斜治理」拆成可检索的短词。
     */
    List<String> extractAbilityKeywords(String ability) {
        List<String> keywords = new ArrayList<>();
        String trimmed = trimToNull(ability);
        if (trimmed == null) {
            return keywords;
        }
        // 去掉连接词与描述性虚词，只留实词
        String cleaned = trimmed.replaceAll("[与和、，,及以的等]", " ").trim();
        for (String part : cleaned.split("\\s+")) {
            String word = part.trim();
            if (word.length() >= 2 && !keywords.contains(word)) {
                keywords.add(word);
            }
        }
        // 中文没有空格分词：长词再切出前缀与后缀（如「数据一致性治理」→「数据一」「治理」）
        for (String word : new ArrayList<>(keywords)) {
            if (word.length() >= 5) {
                String prefix = word.substring(0, 3);
                String suffix = word.substring(word.length() - 3);
                if (!keywords.contains(prefix)) {
                    keywords.add(prefix);
                }
                if (!keywords.contains(suffix)) {
                    keywords.add(suffix);
                }
            }
        }
        if (keywords.isEmpty() && trimmed.length() >= 2) {
            keywords.add(trimmed.substring(0, Math.min(4, trimmed.length())));
        }
        if (keywords.isEmpty()) {
            keywords.add(trimmed);
        }
        return keywords.size() > 5 ? keywords.subList(0, 5) : keywords;
    }

    // ────────────────────────── 参考答法（T-15） ──────────────────────────

    /**
     * 总分落库后异步生成参考答法（T-15）。
     *
     * <p>只给分数最低的两项预生成，且输入里不含任何对话正文——
     * 成本与 token 增幅都按这个边界控制（RK-05 / NFR-02b）。
     * 任务不依赖请求线程：关掉页面也会继续跑完（EX-18）。</p>
     */
    private void scheduleSampleAnswers(Long sessionId, Map<Object, Object> sessionData,
                                       EvaluateInterviewResponse evaluation) {
        if (!Boolean.TRUE.equals(resolveFeatureFlags(sessionData).getPrescriptionReport())) return;
        List<EvaluateInterviewResponse.DimensionScore> targets = selectSampleAnswerTargets(evaluation);
        if (targets.isEmpty()) {
            return;
        }
        String jobTitle = asString(sessionData.get("title"));
        String jdSummary = truncateForPrompt(asString(sessionData.get("jdText")), 100);
        // 仅实际入队的场次需要轮询。旧报告即使分数较低也可能从未启动预生成。
        String queueKey = "interview:sample-queue:" + sessionId;
        try {
            stringRedisTemplate.opsForValue().set(queueKey, "1", Duration.ofMinutes(5));
            CompletableFuture.runAsync(() -> {
                for (EvaluateInterviewResponse.DimensionScore dimension : targets) {
                    try {
                        generateSampleAnswerIfAbsent(sessionId, sessionData, dimension, jobTitle, jdSummary);
                    } catch (Exception ex) {
                        log.warn("Sample answer generation failed. sessionId={}, dimension={}, reason={}",
                                sessionId, dimension.getName(), ex.getMessage());
                    }
                }
            }, ASYNC_EXECUTOR).whenComplete((ignored, failure) -> stringRedisTemplate.delete(queueKey));
        } catch (RuntimeException ex) {
            log.warn("Could not schedule sample answers. sessionId={}", sessionId, ex);
        }
    }

    /**
     * 选出需要生成答法的维度：按分数升序取最低两项。
     *
     * <p>证据不足（score 为 null）的维度不生成——没有锚点就没法做「你的原话 vs 建议表达」对照，
     * 生成了也是空泛套话。</p>
     */
    List<EvaluateInterviewResponse.DimensionScore> selectSampleAnswerTargets(EvaluateInterviewResponse evaluation) {
        return evaluation == null || evaluation.getDimensions() == null
                ? List.of() : sampleTargets(evaluation.getDimensions());
    }

    private List<EvaluateInterviewResponse.DimensionScore> sampleTargets(
            List<EvaluateInterviewResponse.DimensionScore> dimensions) {
        return dimensions.stream().filter(this::hasSampleEvidence)
                .sorted(Comparator.comparingInt(EvaluateInterviewResponse.DimensionScore::getScore))
                .limit(SAMPLE_ANSWER_PREGEN_COUNT).toList();
    }

    /**
     * 幂等生成某个维度的参考答法：SETNX 保证同会话同维度只生成一次。
     *
     * <p>并发场景下后到者直接读缓存（EX-19），不会重复调模型。</p>
     */
    private SampleAnswerResponse.Item generateSampleAnswerIfAbsent(Long sessionId, Map<Object, Object> sessionData,
                                                                    EvaluateInterviewResponse.DimensionScore dimension,
                                                                    String jobTitle, String jdSummary) {
        if (!hasSampleEvidence(dimension)) return sampleState("INSUFFICIENT", "本维度缺少作答证据，无法给出参考表达");
        String dimensionName = dimension.getName();
        String cacheKey = SAMPLE_ANSWER_KEY_PREFIX + sessionId + ":" + dimensionName;
        SampleAnswerResponse.Item cached = readStoredSampleAnswer(sessionId, sessionData, dimensionName);
        if (cached != null && "READY".equals(cached.getStatus())) {
            return cached;
        }
        // 占位：后到的并发请求看到 PENDING 会去读已有结果，不再重复生成
        Boolean first = stringRedisTemplate.opsForValue().setIfAbsent(cacheKey, "PENDING", Duration.ofMinutes(5));
        if (first == null || !first) {
            return cached;
        }
        try {
            List<String> quotes = new ArrayList<>();
            if (dimension.getEvidence() != null) {
                for (EvaluateInterviewResponse.EvidenceItem evidence : dimension.getEvidence().stream().limit(2).toList()) {
                    if (evidence != null && trimToNull(evidence.getQuote()) != null) {
                        quotes.add(evidence.getQuote());
                    }
                }
            }
            DeepSeekService.SampleAnswer answer = deepSeekService.generateSampleAnswer(
                    dimensionName, dimension.getComment(), quotes, jobTitle, jdSummary);
            SampleAnswerResponse.Item item = new SampleAnswerResponse.Item();
            if (answer == null || trimToNull(answer.getContent()) == null || answer.getKeyPoints() == null || answer.getKeyPoints().size() != 3
                    || answer.getContent().codePointCount(0, answer.getContent().length()) < 60
                    || answer.getContent().codePointCount(0, answer.getContent().length()) > 120)
                throw new IllegalStateException("参考表达需包含三要素，正文60至120字");
            item.setStatus("READY");
            item.setContent(answer.getContent());
            item.setKeyPoints(answer.getKeyPoints());
            item.setEvidenceQuotes(quotes);
            String json = serializeJson(item);
            stringRedisTemplate.opsForValue().set(cacheKey, json, SAMPLE_ANSWER_TTL);
            appendSampleAnswerToSession(sessionId, dimensionName, item);
            return item;
        } catch (Exception ex) {
            // 失败时释放占位，允许用户按需重试
            stringRedisTemplate.delete(cacheKey);
            log.warn("Sample answer generation error. sessionId={}, dimension={}, reason={}",
                    sessionId, dimensionName, ex.getMessage());
            SampleAnswerResponse.Item error = sampleState("ERROR", "生成失败，点击重试");
            appendSampleAnswerToSession(sessionId, dimensionName, error);
            return error;
        }
    }

    /** 读取单个维度的答法缓存 */
    private SampleAnswerResponse.Item readSampleAnswerItem(String cacheKey) {
        Object raw = stringRedisTemplate.opsForValue().get(cacheKey);
        if (raw == null) {
            return null;
        }
        String text = asString(raw);
        if (text == null || text.isBlank() || "PENDING".equals(text)) {
            SampleAnswerResponse.Item pending = new SampleAnswerResponse.Item();
            pending.setStatus("PENDING");
            return pending;
        }
        try {
            return objectMapper.readValue(text, SampleAnswerResponse.Item.class);
        } catch (Exception ex) {
            log.warn("Failed to parse sample answer cache. reason={}", ex.getMessage());
            return null;
        }
    }

    /** 答法汇总写回会话 hash 与 report_advice_json（关页面重开仍能读到） */
    private void appendSampleAnswerToSession(Long sessionId, String dimensionName, SampleAnswerResponse.Item item) {
        String json = serializeJson(item);
        stringRedisTemplate.opsForHash().put(SESSION_KEY_PREFIX + sessionId, "sampleAnswer:" + dimensionName, json);
        // Each dimension is an atomic SQL JSON update: concurrent requests cannot lose another result.
        String jsonPath = "$." + serializeJson(dimensionName);
        interviewSessionMapper.putReportAdviceItem(sessionId, jsonPath, json);
    }

    private boolean hasSampleEvidence(EvaluateInterviewResponse.DimensionScore dimension) {
        return dimension != null && dimension.getScore() != null && !Boolean.TRUE.equals(dimension.getEvidenceInsufficient())
                && dimension.getEvidence() != null && dimension.getEvidence().stream()
                .anyMatch(e -> e != null && trimToNull(e.getQuote()) != null);
    }

    private SampleAnswerResponse.Item sampleState(String status, String message) {
        SampleAnswerResponse.Item item = new SampleAnswerResponse.Item();
        item.setStatus(status);
        item.setMessage(message);
        return item;
    }

    private SampleAnswerResponse.Item readStoredSampleAnswer(Long sessionId, Map<Object, Object> sessionData, String name) {
        SampleAnswerResponse.Item cached = readSampleAnswerItem(SAMPLE_ANSWER_KEY_PREFIX + sessionId + ":" + name);
        if (cached != null && ("READY".equals(cached.getStatus()) || "PENDING".equals(cached.getStatus()))) return cached;
        Object single = stringRedisTemplate.opsForHash().get(SESSION_KEY_PREFIX + sessionId, "sampleAnswer:" + name);
        if (single != null) {
            try { return objectMapper.readValue(asString(single), SampleAnswerResponse.Item.class); }
            catch (Exception ignored) { /* legacy summary fallback below */ }
        }
        String summary = trimToNull(asString(sessionData.get(FIELD_SAMPLE_ANSWERS)));
        if (summary == null) {
            Map<String, Object> row = interviewSessionMapper.selectSessionById(sessionId);
            summary = row == null ? null : trimToNull(asString(row.get("report_advice_json")));
        }
        if (summary != null) try {
            Map<String, Object> all = objectMapper.readValue(summary, new TypeReference<Map<String, Object>>() {});
            Object value = all.get(name);
            if (value != null) return value instanceof String text
                    ? objectMapper.readValue(text, SampleAnswerResponse.Item.class)
                    : objectMapper.convertValue(value, SampleAnswerResponse.Item.class);
        } catch (Exception ex) { log.warn("Invalid persisted sample answer. sessionId={}", sessionId); }
        return cached;
    }

    /** 从会话 hash 汇总读出全部维度的答法状态 */
    private Map<String, Object> sampleAdvicePayload(Long sessionId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        try {
            Object raw = stringRedisTemplate.opsForHash().get(SESSION_KEY_PREFIX + sessionId, FIELD_SAMPLE_ANSWERS);
            String existing = trimToNull(asString(raw));
            if (existing != null) {
                Map<String, Object> parsed = objectMapper.readValue(existing,
                        new TypeReference<Map<String, Object>>() {});
                if (parsed != null) {
                    payload.putAll(parsed);
                }
            }
        } catch (Exception ex) {
            log.warn("Failed to read sample answer summary. sessionId={}, reason={}", sessionId, ex.getMessage());
        }
        return payload;
    }

    /**
     * 查询参考答法（T-15）：前端轮询用，只返回状态与内容，不返回任何生成输入。
     */
    public SampleAnswerResponse getSampleAnswers(Long userId, Long sessionId) {
        Map<Object, Object> sessionData = getSessionDataWithPermissionCheck(userId, sessionId);
        SampleAnswerResponse response = new SampleAnswerResponse();
        if (!Boolean.TRUE.equals(resolveFeatureFlags(sessionData).getPrescriptionReport())) return response;
        sessionData = new HashMap<>(sessionData);
        List<EvaluateInterviewResponse.DimensionScore> dimensions = sampleDimensions(userId, sessionId, sessionData);
        List<EvaluateInterviewResponse.DimensionScore> queued = Boolean.TRUE.equals(
                stringRedisTemplate.hasKey("interview:sample-queue:" + sessionId))
                ? sampleTargets(dimensions) : List.of();
        for (EvaluateInterviewResponse.DimensionScore dimension : dimensions) {
            SampleAnswerResponse.Item item = readStoredSampleAnswer(sessionId, sessionData, dimension.getName());
            if (item == null) item = !hasSampleEvidence(dimension)
                    ? sampleState("INSUFFICIENT", "本维度缺少作答证据，无法给出参考表达")
                    : queued.contains(dimension) ? pendingSampleAnswer() : sampleState("AVAILABLE", "展开可生成参考表达");
            response.getItems().put(dimension.getName(), item);
            response.setTotalCount(response.getTotalCount() + 1);
            if (item != null && "READY".equals(item.getStatus())) {
                response.setReadyCount(response.getReadyCount() + 1);
            }
        }
        return response;
    }

    private SampleAnswerResponse.Item pendingSampleAnswer() {
        SampleAnswerResponse.Item item = new SampleAnswerResponse.Item();
        item.setStatus("PENDING");
        return item;
    }

    /**
     * 按需生成某个维度的参考答法（T-15）。
     *
     * <p>维度名必须属于本场评估的维度列表，否则拒绝——避免把接口当成通用生成器。</p>
     */
    public SampleAnswerResponse.Item generateSampleAnswerOnDemand(Long userId, Long sessionId,
                                                                  GenerateSampleAnswerRequest request) {
        Map<Object, Object> sessionData = getSessionDataWithPermissionCheck(userId, sessionId);
        if (!Boolean.TRUE.equals(resolveFeatureFlags(sessionData).getPrescriptionReport()))
            throw new BusinessException(403, "参考表达功能当前未开放");
        String dimensionName = request == null ? null : trimToNull(request.getDimension());
        if (dimensionName == null) {
            throw new BusinessException("参数错误：dimension 不能为空");
        }
        sessionData = new HashMap<>(sessionData);
        List<EvaluateInterviewResponse.DimensionScore> dimensions = sampleDimensions(userId, sessionId, sessionData);
        EvaluateInterviewResponse.DimensionScore target = null;
        for (EvaluateInterviewResponse.DimensionScore dimension : dimensions) {
            if (dimension != null && dimensionName.equals(trimToNull(dimension.getName()))) {
                target = dimension;
                break;
            }
        }
        if (target == null) {
            throw new BusinessException(404, "该维度不在本场评估结果中");
        }
        SampleAnswerResponse.Item item = generateSampleAnswerIfAbsent(sessionId, sessionData, target,
                asString(sessionData.get("title")), truncateForPrompt(asString(sessionData.get("jdText")), 100));
        return item != null ? item : pendingSampleAnswer();
    }

    /** 与报告详情使用同一份持久化评估。旧版 Redis 会话可能存在但缺少 evaluation。 */
    private List<EvaluateInterviewResponse.DimensionScore> sampleDimensions(
            Long userId, Long sessionId, Map<Object, Object> sessionData) {
        Map<String, Object> row = interviewSessionMapper.selectSampleReport(sessionId);
        String json = null;
        if (row != null && !row.isEmpty()) {
            if (!userId.equals(ServiceUtils.toLongOrNull(row.get("user_id")))) {
                throw new BusinessException(403, "无权查看该面试记录");
            }
            json = trimToNull(asString(row.get("evaluation")));
            // 只更新本次请求的副本，避免轮询时为每个维度重复查询整条会话。
            String summary = trimToNull(asString(row.get("report_advice_json")));
            if (summary != null) sessionData.put(FIELD_SAMPLE_ANSWERS, summary);
        }
        sessionData.putIfAbsent(FIELD_SAMPLE_ANSWERS, "{}");
        if (json == null) json = trimToNull(asString(sessionData.get("evaluation")));
        if (json == null) throw new BusinessException(409, "该面试尚未生成评估报告");
        try {
            EvaluateInterviewResponse report = objectMapper.readValue(json, EvaluateInterviewResponse.class);
            if (report != null && report.getDimensions() != null) {
                return report.getDimensions().stream()
                        .filter(d -> d != null && trimToNull(d.getName()) != null)
                        .toList();
            }
            return List.of();
        } catch (Exception ex) {
            log.warn("Failed to parse sample report. sessionId={}", sessionId);
            throw new BusinessException(500, "评估报告解析失败");
        }
    }

    // ────────────────────────── 反问环节（T-13） ──────────────────────────

    /**
     * 进入反问阶段（T-13）：主体问答结束后不再直接结束，而是给候选人反问的机会。
     *
     * <p>反问建议异步生成，用户随时可跳过——反问环节不允许变成新的卡点。</p>
     */
    private void enterReverseQaPhase(Long sessionId, Map<Object, Object> sessionData, String nowText, String mode) {
        String sessionKey = SESSION_KEY_PREFIX + sessionId;
        Map<String, String> payload = new HashMap<>();
        payload.put("currentTurn", String.valueOf(defaultTurn(sessionData) + 1));
        payload.put(FIELD_REVERSE_QA_STATUS, "PENDING");
        payload.put(FIELD_INTERVIEW_PHASE, InterviewPhase.REVERSE_QA.name());
        payload.put("updatedAt", nowText);
        try {
            writeSessionPatch(sessionId, payload);
        } catch (Exception ex) {
            log.warn("Failed to enter reverse QA phase. sessionId={}, reason={}", sessionId, ex.getMessage());
        }
        advancePhase(sessionId, InterviewPhase.REVERSE_QA);

        Integer turnNo = parseInteger(sessionData.get("currentTurn"));
        if (turnNo == null || turnNo < 1) {
            turnNo = 1;
        }
        Long messageId = nextMessageId();
        persistMessage(sessionId, messageId, "system", "SYSTEM", turnNo,
                "主体问答已结束，现在轮到你了：可以问面试官 1 个问题，也可以直接跳过进入评估。",
                null, null, false, nowText);

        scheduleReverseQuestions(sessionId, sessionData);
    }

    /**
     * 异步生成反问建议（T-13）：失败时用模板兜底，绝不出现空白反问区。
     */
    private void scheduleReverseQuestions(Long sessionId, Map<Object, Object> sessionData) {
        try {
            String jobTitle = asString(sessionData.get("title"));
            String jdText = asString(sessionData.get("jdText"));
            InterviewBrief brief = parseBrief(sessionData.get(FIELD_BRIEF));
            String briefSummary = brief == null ? null : brief.getSummary();
            List<String> abilities = new ArrayList<>();
            for (CoveragePlanItem item : parseCoveragePlan(sessionData.get("coveragePlan"))) {
                if (item != null && item.getAbility() != null) {
                    abilities.add(item.getAbility());
                }
            }
            CompletableFuture.runAsync(() -> {
                List<String> suggestions = deepSeekService.generateReverseQuestions(
                        jobTitle, jdText, briefSummary, abilities);
                if (suggestions == null || suggestions.isEmpty()) {
                    suggestions = fallbackReverseQuestions();
                }
                String json = serializeJson(suggestions);
                Map<String, String> payload = new HashMap<>();
                payload.put(FIELD_REVERSE_QA_SUGGESTIONS, json);
                payload.put(FIELD_REVERSE_QA_STATUS, "READY");
                try {
                    writeSessionPatch(sessionId, payload);
                } catch (Exception ex) {
                    log.warn("Failed to save reverse QA suggestions. sessionId={}, reason={}",
                            sessionId, ex.getMessage());
                }
                try {
                    Map<String, Object> record = new HashMap<>();
                    record.put("suggestions", suggestions);
                    interviewSessionMapper.patchReverseQa(sessionId, serializeJson(record));
                } catch (Exception ex) {
                    log.warn("Failed to persist reverse QA suggestions. sessionId={}, reason={}",
                            sessionId, ex.getMessage());
                }
            }, PRECHECK_EXECUTOR);
        } catch (Exception ex) {
            log.warn("Failed to schedule reverse QA suggestions. sessionId={}", sessionId, ex);
        }
    }

    /**
     * 查询反问状态（T-13）。
     */
    public InterviewReverseQaResponse getReverseQa(Long userId, Long sessionId) {
        Map<Object, Object> sessionData = getSessionDataWithPermissionCheck(userId, sessionId);
        InterviewReverseQaResponse response = new InterviewReverseQaResponse();
        response.setSuggestions(parseStringList(sessionData.get(FIELD_REVERSE_QA_SUGGESTIONS)));
        response.setSubmittedQuestion(trimToNull(asString(sessionData.get(FIELD_REVERSE_QA_USER))));
        response.setSkipped(Boolean.parseBoolean(asString(sessionData.get(FIELD_REVERSE_QA_SKIPPED))));
        response.setAnswer(asString(sessionData.get("reverseQaAnswer")));
        response.setFeedbackStatus(defaultString(asString(sessionData.get("reverseFeedbackStatus")),
                Boolean.TRUE.equals(response.getSkipped()) ? "SKIPPED" : "NONE"));
        response.setQuality(asString(sessionData.get("reverseFeedbackQuality")));
        response.setComment(asString(sessionData.get("reverseFeedbackComment")));
        String status = trimToNull(asString(sessionData.get(FIELD_REVERSE_QA_STATUS)));
        response.setStatus(status == null ? "PENDING" : status);
        InterviewPhase phase = resolvePhase(sessionData);
        response.setInterviewPhase(phase == null ? null : phase.name());
        return response;
    }

    /**
     * 提交反问或跳过（T-13）：两种路径都结束会话并触发评估。
     */
    public FinishInterviewResponse submitReverseQa(Long userId, Long sessionId, InterviewReverseQaRequest request) {
        Map<Object, Object> sessionData = getSessionDataWithPermissionCheck(userId, sessionId);
        InterviewPhase phase = resolvePhase(sessionData);
        if (phase != null && phase != InterviewPhase.REVERSE_QA) {
            throw new BusinessException(409, "当前不在反问环节，无需提交");
        }
        String submitLock = SESSION_KEY_PREFIX + sessionId + ":reverse-submit";
        if (!Boolean.TRUE.equals(stringRedisTemplate.opsForValue().setIfAbsent(submitLock, "1", Duration.ofMinutes(5))))
            throw new BusinessException(409, "请求正在处理中，请稍后重试");
        try {
        Map<Object, Object> latestSubmission = getSessionDataWithPermissionCheck(userId, sessionId);
        if ("FINISHED".equals(asString(latestSubmission.get("status")))) throw new BusinessException(409, "会话已结束");
        String question = request == null ? null : trimToNull(request.getQuestion());
        boolean skipped = request != null && Boolean.TRUE.equals(request.getSkipped());
        if (question == null && !skipped) {
            throw new BusinessException("请写下你的反问，或选择跳过反问");
        }

        Map<String, String> payload = new HashMap<>();
        if (question != null) {
            payload.put(FIELD_REVERSE_QA_USER, question);
        }
        payload.put(FIELD_REVERSE_QA_SKIPPED, String.valueOf(skipped));
        payload.put(FIELD_REVERSE_QA_STATUS, "SUBMITTED");
        try {
            writeSessionPatch(sessionId, payload);
        } catch (Exception ex) {
            log.warn("Failed to save reverse QA submission. sessionId={}, reason={}", sessionId, ex.getMessage());
        }
        persistReverseQa(sessionId, question, skipped);

        String reverseAnswer = skipped ? null : deepSeekService.answerReverseQuestion(question);
        Map<String, String> feedback = new HashMap<>();
        feedback.put("reverseFeedbackStatus", skipped ? "SKIPPED" : "PENDING");
        if (reverseAnswer != null) {
            feedback.put("reverseQaAnswer", reverseAnswer);
            persistMessage(sessionId, nextMessageId(), "assistant", "REVERSE_ANSWER", defaultTurn(sessionData),
                    reverseAnswer, null, null, false, LocalDateTime.now().toString());
        }
        writeSessionPatch(sessionId, feedback);
        interviewSessionMapper.patchReverseQa(sessionId, serializeJson(feedback));
        if (!skipped) scheduleReverseFeedback(sessionId, question);
        // 反问环节结束 → 正常收尾（结束会话 + 进入评估 + 异步评分）
        FinishInterviewRequest finishRequest = new FinishInterviewRequest();
        finishRequest.setReason(skipped ? "跳过反问" : "已完成反问");
        FinishInterviewResponse finished = finishSession(userId, sessionId, finishRequest);
        finished.setReverseAnswer(reverseAnswer);
        return finished;
        } finally { stringRedisTemplate.delete(submitLock); }
    }

    public InterviewReverseQaResponse retryReverseFeedback(Long userId, Long sessionId) {
        Map<Object, Object> session = getSessionDataWithPermissionCheck(userId, sessionId);
        String question = trimToNull(asString(session.get(FIELD_REVERSE_QA_USER)));
        if (question == null || Boolean.parseBoolean(asString(session.get(FIELD_REVERSE_QA_SKIPPED))))
            throw new BusinessException(409, "本场未提交反问，无需生成点评");
        if (!"READY".equals(asString(session.get("reverseFeedbackStatus")))) scheduleReverseFeedback(sessionId, question);
        return getReverseQa(userId, sessionId);
    }

    private void scheduleReverseFeedback(Long sessionId, String question) {
        String lock = SESSION_KEY_PREFIX + sessionId + ":reverse-feedback-lock";
        if (!Boolean.TRUE.equals(stringRedisTemplate.opsForValue().setIfAbsent(lock, "1", Duration.ofMinutes(3)))) return;
        writeSessionPatch(sessionId, Map.of("reverseFeedbackStatus", "PENDING"));
        try {
            PRECHECK_EXECUTOR.execute(() -> {
                Map<String, String> result = new HashMap<>();
                try {
                    Map<String, Object> generated = deepSeekService.generateReverseFeedback(question);
                    if (generated == null || generated.get("comment") == null) throw new IllegalStateException("反问点评为空");
                    result.put("reverseFeedbackStatus", "READY");
                    result.put("reverseFeedbackQuality", defaultString(asString(generated.get("quality")), "fair"));
                    result.put("reverseFeedbackComment", asString(generated.get("comment")));
                } catch (Exception ex) {
                    result.put("reverseFeedbackStatus", "ERROR");
                    result.put("reverseFeedbackComment", "反问点评生成失败，可重试");
                }
                try {
                    writeSessionPatch(sessionId, result);
                    interviewSessionMapper.patchReverseQa(sessionId, serializeJson(result));
                } finally { stringRedisTemplate.delete(lock); }
            });
        } catch (RejectedExecutionException ex) {
            stringRedisTemplate.delete(lock);
            Map<String, String> failed = Map.of("reverseFeedbackStatus", "ERROR");
            writeSessionPatch(sessionId, failed);
            interviewSessionMapper.patchReverseQa(sessionId, serializeJson(failed));
        }
    }

    /**
     * 反问建议的本地兜底（T-13）：模型不可用时也要给出可用的卡片。
     */
    List<String> fallbackReverseQuestions() {
        return List.of(
                "这个岗位半年后会被用什么标准衡量做得好不好？",
                "团队在技术选型上最容易出现分歧的地方是什么，通常怎么定下来？",
                "如果我入职，前三个月你最希望我先啃下哪一块？");
    }

    /** 反问记录落库（reverse_qa_json）：建议与提交内容放同一结构，避免互相覆盖 */
    private void persistReverseQa(Long sessionId, String question, boolean skipped) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("suggestions", parseStringList(
                    stringRedisTemplate.opsForHash().get(SESSION_KEY_PREFIX + sessionId, FIELD_REVERSE_QA_SUGGESTIONS)));
            payload.put("submittedQuestion", question);
            payload.put("skipped", skipped);
            payload.put("submittedAt", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
            interviewSessionMapper.patchReverseQa(sessionId, serializeJson(payload));
        } catch (Exception ex) {
            log.warn("Failed to persist reverse QA record. sessionId={}, reason={}", sessionId, ex.getMessage());
        }
    }

    private List<String> parseStringList(Object raw) {
        List<String> list = new ArrayList<>();
        String json = trimToNull(asString(raw));
        if (json == null) {
            return list;
        }
        try {
            List<String> parsed = objectMapper.readValue(json, new TypeReference<List<String>>() {});
            if (parsed != null) {
                for (String item : parsed) {
                    if (trimToNull(item) != null) {
                        list.add(item);
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("Failed to parse reverse QA suggestions, treat as empty. reason={}", ex.getMessage());
        }
        return list;
    }

    /**
     * 获取模拟面试会话详情
     *
     * @param userId 用户ID
     * @param sessionId 模拟面试会话ID
     * @return 模拟面试会话详情响应
     */
    public InterviewSessionDetailResponse getSessionInfo(Long userId, Long sessionId) {
        Map<Object, Object> sessionData = getSessionDataWithPermissionCheck(userId, sessionId);
        InterviewSessionDetailResponse response = new InterviewSessionDetailResponse();
        response.setSessionId(parseLong(sessionData.get("id")));
        response.setSessionCode(asString(sessionData.get("sessionCode")));
        response.setTitle(asString(sessionData.get("title")));
        String mode = asString(sessionData.get("mode"));
        response.setMode(mode);
        response.setStyle(asString(sessionData.get("style")));
        response.setStatus(asString(sessionData.get("status")));
        response.setWelcomeText(asString(sessionData.get("welcomeText")));
        response.setAlgoFlow(buildSessionDetailAlgoFlow(mode, sessionData.get("algoCurrentStep"), sessionData.get("algoFlowSteps")));
        response.setStageFlow(buildStageFlow(mode, parseAlgoFlowSteps(sessionData.get("algoFlowSteps")), resolveTurnPolicy(sessionData).getTurnLimit()));
        response.setStartedAt(asString(sessionData.get("startedAt")));
        response.setFinishedAt(asString(sessionData.get("finishedAt")));
        response.setContextIncomplete(isContextIncomplete(sessionData));
        InterviewPhase phase = resolvePhase(sessionData);
        response.setInterviewPhase(phase == null ? null : phase.name());
        response.setSimulationMode(resolveStoredSimulationMode(sessionData));
        response.setFeatureFlags(resolveFeatureFlags(sessionData));
        response.setPrecheck(buildSessionPrecheck(sessionData));
        applyScene(response, resolveScene(sessionData));
        response.setHintRemaining(resolveActionRemaining(sessionData, ACTION_HINT));
        response.setRephraseRemaining(resolveActionRemaining(sessionData, ACTION_REPHRASE));
        response.setQuestionDurations(resolveQuestionDurations(sessionData));
        response.setTurnPlan(buildTurnPlanResponse(sessionData));
        response.setTrainingSummary(resolveTrainingSummary(sessionId, sessionData));
        response.setRetrain(isRetrainSession(sessionData));
        response.setRetrainFromSessionId(resolveRetrainSourceSessionId(sessionData));
        response.setDegraded(isSessionDegraded(sessionData));
        response.setDegradedReason(isSessionDegraded(sessionData)
                ? "资料预检未完成或功能位未放开，本场按固定轮次进行，评分不参考岗位能力覆盖清单"
                : null);
        return response;
    }

    /** 会话场景（T-05）：历史会话三列为 NULL，按默认「中级/一面/空公司」回显 */
    I# 测试文档索引

> 整理日期：2026-06-09  
> 说明：本目录集中存放测试、联调、性能压测、代码审计与 Bug 测试类文档。状态基于当前仓库代码、最近一次本地检查结果，以及文档自身的修复标记整理。

## 状态说明

| 状态 | 含义 |
|---|---|
| 已完成/历史归档 | 文档记录的问题大多已修复，或测试结果属于历史版本，仅保留追溯价值 |
| 部分过时/需复核 | 文档中部分结论已被后续代码修复，但仍可能有未闭环项，需要按当前代码重新确认 |
| 待完成/待跟进 | 文档记录的问题仍有明显待处理风险，或测试结论显示未达上线标准 |

## 文档清单

| 文档 | 状态 | 备注 |
|---|---|---|
| [M01-V13-01 首页看板协作复验](./M01-V13-01-首页看板协作复验.md) | 专项复验 | 本周正确率的空样本、真实零值、读取失败与恢复 |
| [后端接口测试手册（错题本专项）.md](./后端接口测试手册（错题本专项）.md) | 已完成/历史归档 | 早期错题本接口缺失报告；当前项目已存在 `MistakeController` 与相关服务测试，建议仅作历史参考 |
| [前后端联调测试报告（全接口）.md](./前后端联调测试报告（全接口）.md) | 已完成/历史归档 | 早期全接口联调报告，测试数量和问题列表已落后于当前代码 |
| [AI面试联调专项测试报告（消息不显示）.md](./AI面试联调专项测试报告（消息不显示）.md) | 已完成/历史归档 | 针对“消息不显示”的专项复盘，当前前端 store 已包含 SSE 恢复与重试逻辑 |
| [上线前深度测试报告（全系统）.md](./上线前深度测试报告（全系统）.md) | 部分过时/需复核 | 文档中大量条目标记已修复，但仍包含密钥安全等未闭环高风险项 |
| [查询性能专项测试报告（题库模块与错题本）.md](./查询性能专项测试报告（题库模块与错题本）.md) | 部分过时/需复核 | 性能结论依赖当时数据量和索引状态，建议用当前数据库重新压测确认 |
| [API并发性能测试报告.md](./API并发性能测试报告.md) | 待完成/待跟进 | 报告中仍记录签到高并发崩溃、慢查询、连接池调优等待处理项 |
| [代码审计与Bug测试报告.md](./代码审计与Bug测试报告.md) | 待完成/待跟进 | 最近的代码审计报告，仍有明文凭据、日志隐私、HSTS/CSP、输入校验等风险需要处理 |

## 当前优先级建议

1. 先处理 `代码审计与Bug测试报告.md` 中的安全红线：明文凭据、敏感日志、CSP/HSTS。
2. 再复测 `API并发性能测试报告.md` 中的签到并发与慢查询问题。
3. 最后把历史报告中已修复的条目合并进一份新的“当前测试基线报告”，避免旧报告继续误导判断。
                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         */
    boolean advancePhase(Long sessionId, InterviewPhase target) {
        if (sessionId == null || target == null) {
            return false;
        }
        String key = SESSION_KEY_PREFIX + sessionId;
        InterviewPhase current = InterviewPhase.from(stringRedisTemplate.opsForHash().get(key, FIELD_INTERVIEW_PHASE));
        if (current == target) {
            return true;
        }
        if (current != null && !current.canAdvanceTo(target)) {
            log.warn("Illegal interview phase transition rejected. sessionId={}, from={}, to={}",
                    sessionId, current, target);
            return false;
        }
        if (current == null) {
            // 历史会话首次被推进：此时写入当前阶段即为初始化
            log.info("Initializing interview phase for legacy session. sessionId={}, to={}", sessionId, target);
        }
        String updatedAt = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        Map<String, String> payload = new HashMap<>();
        payload.put(FIELD_INTERVIEW_PHASE, target.name());
        payload.put("phaseUpdatedAt", updatedAt);
        stringRedisTemplate.opsForHash().putAll(key, payload);
        try {
            interviewSessionMapper.updateInterviewPhase(sessionId, target.name());
        } catch (Exception ex) {
            log.warn("Failed to persist interview phase. sessionId={}, phase={}, reason={}",
                    sessionId, target, ex.getMessage());
        }
        return true;
    }

    /**
     * 轮次策略由 retrain_from_session_id 单点派生，不读任何独立布尔位。
     */
    InterviewTurnPolicy resolveTurnPolicy(Map<Object, Object> sessionData) {
        boolean retrain = isRetrainSession(sessionData);
        return InterviewTurnPolicy.of(retrain, GENERAL_TOTAL_TURNS, resolveTurnPlan(sessionData, retrain));
    }

    /**
     * 轮次计划（T-12）：综合场次由覆盖清单派生（3-8 轮弹性），
     * 专项场次固定 3 轮三角度。清单缺失时按最少轮数推进。
     */
    InterviewTurnPlan resolveTurnPlan(Map<Object, Object> sessionData, boolean retrain) {
        if (retrain) {
            return InterviewTurnPlan.forRetrain(defaultString(asString(sessionData.get(FIELD_RETRAIN_ABILITY)), asString(sessionData.get("title"))));
        }
        // T-14：预检未完成 / 功能位关闭 / 清单为空 → 固定轮次降级
        if (!isCoverageDrivenEnabled(sessionData)) {
            return InterviewTurnPlan.fixed(GENERAL_TOTAL_TURNS);
        }
        List<CoveragePlanItem> items = parseCoveragePlan(sessionData.get("coveragePlan"));
        List<String> abilities = new ArrayList<>();
        for (CoveragePlanItem item : items) {
            if (item == null || item.getAbility() == null || item.getAbility().isBlank()) {
                continue;
            }
            abilities.add(item.getAbility());
        }
        if (abilities.isEmpty()) {
            return InterviewTurnPlan.fixed(GENERAL_TOTAL_TURNS);
        }
        InterviewTurnPlan plan = InterviewTurnPlan.fromAbilities(abilities);
        for (int turn = 1; turn <= plan.getTotalTurns(); turn++) {
            String actual = trimToNull(asString(sessionData.get("turnAbility:" + turn)));
            if (actual != null) plan = plan.withAbility(turn, actual);
        }
        return plan;
    }

    /**
     * 本场是否考纲驱动（T-14）。
     *
     * <p>三个条件全满足才考纲驱动：功能位开着、本场标记为真、覆盖清单非空。
     * 任一不满足都降级为固定轮次——宁可按固定节奏走完，也不要让轮次模型失去依据。</p>
     */
    boolean isCoverageDrivenEnabled(Map<Object, Object> sessionData) {
        InterviewFeatureFlags flags = resolveFeatureFlags(sessionData);
        if (!interviewFeatureProperties.getCoverageDriven().isEnabled()
                || (flags != null && Boolean.FALSE.equals(flags.getCoverageDriven()))) {
            return false;
        }
        Object marker = sessionData == null ? null : sessionData.get(FIELD_COVERAGE_DRIVEN);
        if (marker != null) {
            return Boolean.parseBoolean(asString(marker)) && !parseCoveragePlan(sessionData.get("coveragePlan")).isEmpty();
        }
        // 未标记：预检尚未完成或历史会话，用清单是否有内容判断
        return !parseCoveragePlan(sessionData == null ? null : sessionData.get("coveragePlan")).isEmpty();
    }

    /**
     * 本场是否处于降级状态（T-14）：预检未完成或功能位关闭。
     */
    boolean isSessionDegraded(Map<Object, Object> sessionData) {
        return !isRetrainSession(sessionData) && !isCoverageDrivenEnabled(sessionData);
    }

    /**
     * 本轮目标描述（T-12）：能力项 + 角度，注入到追问 prompt。
     */
    String buildTurnGoalBrief(InterviewTurnPolicy policy, Integer turnNo) {
        InterviewTurnPlan plan = policy == null ? null : policy.getTurnPlan();
        InterviewTurnPlan.TurnGoal goal = plan == null ? null : plan.goalOf(turnNo);
        if (goal == null) {
            return null;
        }
        String ability = goal.getAbility() == null ? "本场综合追问（不绑定单一能力项）" : goal.getAbility();
        return "本轮考察能力项：" + ability + "；考察角度：" + goal.getAngleLabel();
    }

    /**
     * 覆盖回填（T-12）：本轮把目标能力项标记为已覆盖，并维护已覆盖计数。
     *
     * <p>性能要求：进度判定只读 Redis 计数，不做全表扫描。</p>
     */
    void markCoverageProgress(Long sessionId, Map<Object, Object> sessionData, Integer turnNo,
                              InterviewTurnPolicy policy, String reviewType) {
        markCoverageProgress(sessionId, sessionData, turnNo, policy, reviewType,
                "POSITIVE".equals(reviewType) ? "COMPLETE" : reviewType == null ? "NONE" : "PARTIAL");
    }

    private void markCoverageProgress(Long sessionId, Map<Object, Object> sessionData, Integer turnNo,
                                      InterviewTurnPolicy policy, String reviewType, String coverage) {
        if (sessionId == null || turnNo == null) {
            return;
        }
        InterviewTurnPlan plan = policy == null ? null : policy.getTurnPlan();
        InterviewTurnPlan.TurnGoal goal = plan == null ? null : plan.goalOf(turnNo);
        if (goal == null || goal.getAbility() == null) {
            return;
        }
        List<CoveragePlanItem> items = parseCoveragePlan(sessionData.get("coveragePlan"));
        if (items.isEmpty()) {
            return;
        }
        int covered = 0;
        boolean changed = false;
        for (CoveragePlanItem item : items) {
            if (item.getAbility() == null) {
                continue;
            }
            if (item.getAbility().equals(goal.getAbility())
                    && (!Boolean.TRUE.equals(item.getCovered()) || reviewType != null)) {
                item.setCovered(Boolean.TRUE.equals(item.getCovered()) || "COMPLETE".equals(coverage));
                item.setTurnNo(turnNo);
                item.setPerformance("PARTIAL".equals(coverage) ? "partial" : mapPerformance(reviewType));
                changed = true;
            }
            if (Boolean.TRUE.equals(item.getCovered())) {
                covered++;
            }
        }
        if (!changed) {
            return;
        }
        String json = serializeJson(items);
        Map<String, String> payload = new HashMap<>();
        payload.put("coveragePlan", json);
        payload.put("coverageCovered", String.valueOf(covered));
        sessionData.putAll(payload);
        try {
            writeSessionPatch(sessionId, payload);
        } catch (Exception ex) {
            log.warn("Failed to update coverage progress in Redis. sessionId={}, reason={}",
                    sessionId, ex.getMessage());
        }
        try {
            interviewSessionMapper.upsertCoveragePlan(sessionId, json);
        } catch (Exception ex) {
            log.warn("Failed to persist coverage progress. sessionId={}, reason={}", sessionId, ex.getMessage());
        }
    }

    /** 本轮评级映射为覆盖表现，最终报告仍以评估阶段的细化为准 */
    private String mapPerformance(String reviewType) {
        if (reviewType == null) {
            return null;
        }
        return switch (reviewType) {
            case "POSITIVE" -> "good";
            case "IMPROVE" -> "weak";
            default -> "fair";
        };
    }

    /**
     * 轮次计划视图（T-12）：给前端展示「计划几轮 / 每轮考什么 / 已覆盖多少」。
     */
    InterviewTurnPlanResponse buildTurnPlanResponse(Map<Object, Object> sessionData) {
        boolean retrain = isRetrainSession(sessionData);
        InterviewTurnPolicy policy = resolveTurnPolicy(sessionData);
        InterviewTurnPlan plan = policy.getTurnPlan();
        List<CoveragePlanItem> items = parseCoveragePlan(sessionData.get("coveragePlan"));

        InterviewTurnPlanResponse response = new InterviewTurnPlanResponse();
        response.setStrategy(policy.getTurnStrategy());
        response.setTotalTurns(plan == null ? policy.getTurnLimit() : plan.getTotalTurns());
        response.setPlannedAbilities(isRetrainSession(sessionData) ? 1 : plannedAbilityCount(sessionData));
        response.setCoveredAbilities(resolveCoveredCount(sessionData));
        response.setCurrentTurn(parseInteger(sessionData.get("currentTurn")));
        List<InterviewTurnPlanResponse.Goal> goals = new ArrayList<>();
        if (plan != null) {
            for (InterviewTurnPlan.TurnGoal goal : plan.getGoals()) {
                InterviewTurnPlanResponse.Goal item = new InterviewTurnPlanResponse.Goal();
                item.setTurnNo(goal.getTurnNo());
                item.setAbility(goal.getAbility());
                item.setAngle(goal.getAngle());
                item.setAngleLabel(goal.getAngleLabel());
                item.setCovered(findCoveredFlag(items, goal.getAbility()));
                goals.add(item);
            }
        }
        response.setGoals(goals);
        return response;
    }

    private Boolean findCoveredFlag(List<CoveragePlanItem> items, String ability) {
        if (ability == null) {
            return null;
        }
        for (CoveragePlanItem item : items) {
            if (item != null && ability.equals(item.getAbility())) {
                return Boolean.TRUE.equals(item.getCovered());
            }
        }
        return false;
    }

    /**
     * 已覆盖的能力项数量（T-12）：优先读 Redis 计数，退化时按清单逐项统计。
     */
    int resolveCoveredCount(Map<Object, Object> sessionData) {
        Integer counter = parseInteger(sessionData.get("coverageCovered"));
        if (counter != null) {
            return counter;
        }
        int covered = 0;
        for (CoveragePlanItem item : parseCoveragePlan(sessionData.get("coveragePlan"))) {
            if (item != null && Boolean.TRUE.equals(item.getCovered())) {
                covered++;
            }
        }
        return covered;
    }

    // ────────────────────────── 作答用时（T-09） ──────────────────────────

    /**
     * 记录本轮作答用时。只写会话 hash，不入库也不入总分：
     * 报告里的「节奏」是辅助信息，参与评分会让「想得久 = 答得差」变成隐式规则。
     */
    private void recordQuestionDuration(Long sessionId, Integer turnNo, Long durationMs) {
        if (sessionId == null || turnNo == null || durationMs == null || durationMs <= 0) {
            return;
        }
        // 上限 4 小时：防止前端异常值把统计拉爆
        long normalized = Math.min(durationMs, Duration.ofHours(4).toMillis());
        try {
            stringRedisTemplate.opsForHash()
                    .put(SESSION_KEY_PREFIX + sessionId, FIELD_DURATION_PREFIX + turnNo, String.valueOf(normalized));
            persistRuntimePatch(sessionId, Map.of(FIELD_DURATION_PREFIX + turnNo, String.valueOf(normalized)));
        } catch (Exception ex) {
            log.debug("Failed to record question duration. sessionId={}, turnNo={}", sessionId, turnNo);
        }
    }

    /** 各轮用时（T-09），历史会话为空 Map */
    Map<Integer, Long> resolveQuestionDurations(Map<Object, Object> sessionData) {
        Map<Integer, Long> durations = new LinkedHashMap<>();
        if (sessionData == null) {
            return durations;
        }
        for (Map.Entry<Object, Object> entry : sessionData.entrySet()) {
            String field = asString(entry.getKey());
            if (field == null || !field.startsWith(FIELD_DURATION_PREFIX)) {
                continue;
            }
            Integer turnNo = parseInteger(field.substring(FIELD_DURATION_PREFIX.length()));
            Long value = parseLong(entry.getValue());
            if (turnNo != null && value != null) {
                durations.put(turnNo, value);
            }
        }
        return durations;
    }

    // ────────────────────────── 训练模式动作（T-10） ──────────────────────────

    /**
     * 训练辅助小结（T-10）：提示/跳过次数与被跳过的能力项。
     *
     * <p>以落库消息的 kind 为准（Redis 里的 actionUsed 只有 2 天 TTL，报告可能很久后才打开）；
     * 历史会话没有 kind 时回落到 Redis 计数，再没有就是 0。</p>
     */
    InterviewTrainingSummary resolveTrainingSummary(Long sessionId, Map<Object, Object> sessionData) {
        InterviewTrainingSummary summary = new InterviewTrainingSummary();
        List<Integer> skippedTurns = new ArrayList<>();
        if (sessionId != null) {
            try {
                List<Map<String, Object>> rows = interviewMessageMapper.selectTrainingMessages(sessionId);
                if (rows != null) {
                    for (Map<String, Object> row : rows) {
                        if (row == null) {
                            continue;
                        }
                        String kind = asString(row.get("kind"));
                        if (ACTION_HINT.equalsIgnoreCase(kind)) {
                            summary.setHintCount(summary.getHintCount() + 1);
                        } else if (ACTION_REPHRASE.equalsIgnoreCase(kind)) {
                            summary.setSkipCount(summary.getSkipCount() + 1);
                            Integer turnNo = parseInteger(row.get("turn_no"));
                            if (turnNo != null) {
                                skippedTurns.add(turnNo);
                            }
                        }
                    }
                }
            } catch (Exception ex) {
                log.debug("Failed to load training messages. sessionId={}, reason={}", sessionId, ex.getMessage());
            }
        }
        if (sessionData != null) {
            if (summary.getHintCount() == 0) {
                Integer used = parseInteger(sessionData.get(FIELD_ACTION_USED_PREFIX + "hint"));
                summary.setHintCount(used == null ? 0 : used);
            }
            if (summary.getSkipCount() == 0) {
                Integer used = parseInteger(sessionData.get(FIELD_ACTION_USED_PREFIX + "rephrase"));
                summary.setSkipCount(used == null ? 0 : used);
            }
        }
        if (!skippedTurns.isEmpty()) {
            List<CoveragePlanItem> plan = parseCoveragePlan(sessionData == null ? null : sessionData.get("coveragePlan"));
            for (Integer turnNo : skippedTurns) {
                summary.getSkippedAbilities().add(resolveAbilityOfTurn(plan, turnNo));
            }
        }
        return summary;
    }

    /** 轮次 → 能力项；清单缺失或该轮没绑定能力时回落成「第 N 轮」，报告里也能读懂 */
    private String resolveAbilityOfTurn(List<CoveragePlanItem> plan, Integer turnNo) {
        if (plan != null) {
            for (CoveragePlanItem item : plan) {
                if (item != null && turnNo != null && turnNo.equals(item.getTurnNo()) && item.getAbility() != null) {
                    return item.getAbility();
                }
            }
        }
        return turnNo == null ? "未记录轮次" : "第 " + turnNo + " 轮";
    }


    /**
     * 训练动作：给点提示 / 换个角度问。
     *
     * <p>模式、阶段、次数三道校验全部在服务端，全真模式即使直调也拿不到（NFR-08）；
     * 用过提示的本轮评级上限压到 IMPROVE，避免「靠提示拿到优秀」污染报告。</p>
     */
    public InterviewActionResponse runAction(Long userId, Long sessionId, InterviewActionRequest request) {
        Map<Object, Object> sessionData = getSessionDataWithPermissionCheck(userId, sessionId);
        if ("FINISHED".equals(asString(sessionData.get("status")))) {
            throw new BusinessException("会话已结束，不能使用训练动作");
        }
        String type = normalizeActionType(request == null ? null : request.getType());
        if (!Boolean.TRUE.equals(resolveFeatureFlags(sessionData).getTrainingMode())
                || !SIMULATION_MODE_TRAINING.equals(resolveStoredSimulationMode(sessionData))) {
            throw new BusinessException(403, "训练动作仅在训练模式下可用，全真模式不允许提示或换角度");
        }
        InterviewPhase phase = resolvePhase(sessionData);
        if (phase == InterviewPhase.REVERSE_QA || phase == InterviewPhase.EVALUATING) {
            throw new BusinessException(409, "已进入反问或评估阶段，不能再使用训练动作");
        }
        ensureContextComplete(sessionData);
        ensureAnswerablePhase(sessionId, sessionData);

        Integer turnNo = parseInteger(sessionData.get("currentTurn"));
        if (turnNo == null || turnNo < 1) {
            turnNo = 1;
        }
        String actionLock = SESSION_KEY_PREFIX + sessionId + ":turn-lock:" + turnNo;
        Boolean acquired = stringRedisTemplate.opsForValue().setIfAbsent(actionLock, "1", Duration.ofMinutes(5));
        if (!Boolean.TRUE.equals(acquired)) throw new BusinessException(409, "本轮正在处理中，请稍后重试");
        try {
            Map<Object, Object> latest = getSessionDataWithPermissionCheck(userId, sessionId);
            if (defaultTurn(latest) != turnNo) throw new BusinessException(409, "题目已更新，请刷新会话");
            if ("FINISHED".equals(asString(latest.get("status")))) throw new BusinessException(409, "会话已结束");
            ensureAnswerablePhase(sessionId, latest);
            beginQaPhase(sessionId);
        String sessionKey = SESSION_KEY_PREFIX + sessionId;
        String usedField = FIELD_ACTION_USED_PREFIX + type.toLowerCase(Locale.ROOT);
        Integer used = parseInteger(stringRedisTemplate.opsForHash().get(sessionKey, usedField));
        int usedCount = used == null ? 0 : used;
        if (usedCount >= TRAINING_ACTION_LIMIT) {
            throw new BusinessException(409, "本场" + actionLabel(type) + "次数已用完");
        }

        String question = extractQuestionContent(findLatestQuestion(userId, sessionId));
        String jobTitle = asString(sessionData.get("title"));
        String jdText = asString(sessionData.get("jdText"));
        String resumeContext = asString(sessionData.get("resumeContext"));

        boolean degraded = false;
        String content;
        try {
            content = ACTION_HINT.equals(type)
                    ? deepSeekService.generateHint(jobTitle, jdText, resumeContext, question, turnNo)
                    : deepSeekService.generateRephrase(jobTitle, question + "\n"
                            + buildTurnGoalBrief(resolveTurnPolicy(sessionData), turnNo)
                            + "；只围绕这个能力换角度，不切换能力。", turnNo);
            content = sanitizeOpening(content);
        } catch (Exception ex) {
            log.warn("Training action generation failed, fallback to template. sessionId={}, type={}, reason={}",
                    sessionId, type, ex.getMessage());
            content = null;
        }
        if (content == null) {
            degraded = true;
            content = ACTION_HINT.equals(type) ? buildFallbackHint() : buildFallbackRephrase(question);
        }

        LocalDateTime now = LocalDateTime.now();
        String nowText = now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        int messageTurn = turnNo;
        if (ACTION_REPHRASE.equals(type)) {
            persistMessage(sessionId, nextMessageId(), "user", "SKIP", turnNo, "（已跳过本题）", null, null, false, nowText);
            messageTurn = turnNo + 1;
            InterviewTurnPlan plan = resolveTurnPolicy(sessionData).getTurnPlan();
            InterviewTurnPlan.TurnGoal goal = plan.goalOf(turnNo);
            if (goal != null && goal.getAbility() != null)
                writeSessionPatch(sessionId, Map.of("turnAbility:" + messageTurn, goal.getAbility()));
            if (resolveTurnPolicy(sessionData).isTurnLimitReached(turnNo)) {
                enterReverseQaPhase(sessionId, sessionData, nowText, asString(sessionData.get("mode")));
                content = "本题已跳过，主体问答结束。现在可以向面试官反问。";
            } else {
                updateSessionProgress(sessionId, messageTurn, messageTurn, false, nowText, asString(sessionData.get("mode")));
            }
        }
        Long messageId = nextMessageId();
        persistMessage(sessionId, messageId, "assistant", type, messageTurn, content, null, null, false, nowText);

        // 计数 + 评级封顶一次写入，避免两次往返之间被并发读到旧值
        Map<String, String> payload = new HashMap<>();
        payload.put(usedField, String.valueOf(usedCount + 1));
        payload.put(FIELD_REVIEW_CAP_PREFIX + turnNo, REVIEW_TYPE_IMPROVE);
        writeSessionPatch(sessionId, payload);

        InterviewActionResponse response = new InterviewActionResponse();
        response.setType(type);
        response.setContent(content);
        response.setMessageId(messageId);
        response.setTurnNo(messageTurn);
        response.setRemaining(TRAINING_ACTION_LIMIT - usedCount - 1);
        response.setCapped(true);
        response.setDegraded(degraded);
        return response;
        } finally {
            stringRedisTemplate.delete(actionLock);
        }
    }

    private String normalizeActionType(String raw) {
        String value = trimToNull(raw);
        if (value == null) {
            throw new BusinessException("参数错误：type 不能为空");
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if (!ACTION_HINT.equals(upper) && !ACTION_REPHRASE.equals(upper)) {
            throw new BusinessException("参数错误：type 仅支持 HINT/REPHRASE");
        }
        return upper;
    }

    private String actionLabel(String type) {
        return ACTION_HINT.equals(type) ? "提示" : "换角度";
    }

    private String buildFallbackHint() {
        return "先把结论说在前面，再补一个能量化的细节（数字、对比或结果），最后说明你当时做了什么取舍。";
    }

    private String buildFallbackRephrase(String question) {
        if (trimToNull(question) == null) {
            return "换个角度：如果当时条件反过来，你会怎么设计，为什么？";
        }
        return "换个角度问同一件事：如果重来一次，你会怎么做，为什么？";
    }

    /** 取最近一条面试官提问，作为提示/换角度问的上下文 */
    private String findLatestQuestion(Long userId, Long sessionId) {
        List<InterviewSessionMessageResponse> messages = getSessionMessages(userId, sessionId, null, 20);
        for (int i = messages.size() - 1; i >= 0; i--) {
            InterviewSessionMessageResponse message = messages.get(i);
            if (message == null || !"assistant".equals(message.getRole())) {
                continue;
            }
            String content = trimToNull(message.getContent());
            if (content != null) {
                return content;
            }
        }
        return null;
    }

    /**
     * 从助手消息里取出「问题」部分（去掉点评段），供提示与换角度问引用。
     */
    String extractQuestionContent(String content) {
        String text = content == null ? "" : content.replace("\r\n", "\n");
        for (String marker : new String[]{"### 下一问", "### 面试总结"}) {
            int idx = text.lastIndexOf(marker);
            if (idx >= 0) {
                return text.substring(idx + marker.length()).trim();
            }
        }
        String review = extractReviewContent("assistant", text);
        if (review != null) {
            return text.replace(review, "").replace("### 回答点评", "").trim();
        }
        return text.trim();
    }

    /**
     * 训练动作的评级封顶：本轮用过提示，评级不得为 POSITIVE（FR-07 验收口径）。
     *
     * <p>只把 POSITIVE 压到 IMPROVE，不把本来就更低的 NEUTRAL/IMPROVE 再往下压——
     * 否则「用了提示但答得一般」会被误标成待改进，比实际表现更差。</p>
     */
    String applyReviewTypeCap(Long sessionId, Integer turnNo, String reviewType) {
        if (reviewType == null || turnNo == null || !"POSITIVE".equals(reviewType)) {
            return reviewType;
        }
        Object cap = stringRedisTemplate.opsForHash()
                .get(SESSION_KEY_PREFIX + sessionId, FIELD_REVIEW_CAP_PREFIX + turnNo);
        return cap == null ? reviewType : REVIEW_TYPE_IMPROVE;
    }

    /** 训练动作剩余次数（详情页展示用），非训练模式恒为 0 */
    private int resolveActionRemaining(Map<Object, Object> sessionData, String type) {
        if (!SIMULATION_MODE_TRAINING.equals(resolveStoredSimulationMode(sessionData))) {
            return 0;
        }
        Integer used = parseInteger(sessionData.get(FIELD_ACTION_USED_PREFIX + type.toLowerCase(Locale.ROOT)));
        int usedCount = used == null ? 0 : used;
        return Math.max(0, TRAINING_ACTION_LIMIT - usedCount);
    }

    boolean isRetrainSession(Map<Object, Object> sessionData) {
        return parseLong(sessionData == null ? null : sessionData.get(FIELD_RETRAIN_FROM)) != null;
    }

    // ────────────────────────── 开关与灰度（T-03） ──────────────────────────

    /**
     * 当前用户可用的功能位（T-03/T-06）：配置页据此决定是否展示训练模式区块。
     * 与创建会话时同一分桶规则，保证「看到的」和「创建出来的」一致。
     */
    public InterviewFeatureFlags getFeatureFlags(Long userId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        return resolveFeatureFlagsForNewSession(userId);
    }

    private String resolveSimulationMode(String requested, InterviewFeatureFlags featureFlags) {
        String normalized = trimToNull(requested);
        if (normalized == null) {
            return SIMULATION_MODE_FULL;
        }
        String upper = normalized.toUpperCase(Locale.ROOT);
        if (!SIMULATION_MODE_FULL.equals(upper) && !SIMULATION_MODE_TRAINING.equals(upper)) {
            throw new BusinessException("参数错误：simulationMode 仅支持 FULL_SIM/TRAINING");
        }
        if (SIMULATION_MODE_TRAINING.equals(upper) && !Boolean.TRUE.equals(featureFlags.getTrainingMode())) {
            // 开关未对该用户放开时，一律按全真处理，不因旧客户端传参而越权
            return SIMULATION_MODE_FULL;
        }
        return upper;
    }

    private String resolveStoredSimulationMode(Map<Object, Object> sessionData) {
        String stored = trimToNull(asString(sessionData == null ? null : sessionData.get(FIELD_SIMULATION_MODE)));
        if (stored == null) {
            return SIMULATION_MODE_FULL;
        }
        String upper = stored.toUpperCase(Locale.ROOT);
        return SIMULATION_MODE_TRAINING.equals(upper) ? SIMULATION_MODE_TRAINING : SIMULATION_MODE_FULL;
    }

    private InterviewFeatureFlags resolveFeatureFlagsForNewSession(Long userId) {
        InterviewFeatureFlags flags = new InterviewFeatureFlags();
        flags.setCoverageDriven(interviewFeatureProperties.inRollout(
                interviewFeatureProperties.getCoverageDriven(), userId));
        flags.setTrainingMode(interviewFeatureProperties.inRollout(
                interviewFeatureProperties.getTrainingMode(), userId));
        flags.setPrescriptionReport(interviewFeatureProperties.inRollout(
                interviewFeatureProperties.getPrescriptionReport(), userId));
        return flags;
    }

    /**
     * 读取会话生效位。老会话没落库功能位时按同一分桶规则补算，
     * 保证「创建时」与「回读时」对同一用户结论一致。
     */
    private InterviewFeatureFlags resolveFeatureFlags(Map<Object, Object> sessionData) {
        if (sessionData == null || sessionData.get(FIELD_FF_COVERAGE_DRIVEN) == null) {
            return resolveFeatureFlagsForNewSession(parseLong(sessionData == null ? null : sessionData.get("userId")));
        }
        InterviewFeatureFlags flags = new InterviewFeatureFlags();
        flags.setCoverageDriven(Boolean.TRUE.equals(parseBoolean(sessionData.get(FIELD_FF_COVERAGE_DRIVEN))));
        flags.setTrainingMode(Boolean.TRUE.equals(parseBoolean(sessionData.get(FIELD_FF_TRAINING_MODE))));
        flags.setPrescriptionReport(interviewFeatureProperties.getPrescriptionReport().isEnabled()
                && Boolean.TRUE.equals(parseBoolean(sessionData.get(FIELD_FF_PRESCRIPTION_REPORT))));
        flags.setTrainingMode(interviewFeatureProperties.getTrainingMode().isEnabled() && Boolean.TRUE.equals(flags.getTrainingMode()));
        flags.setCoverageDriven(interviewFeatureProperties.getCoverageDriven().isEnabled() && Boolean.TRUE.equals(flags.getCoverageDriven()));
        return flags;
    }

    private void putFeatureFlags(Map<String, String> payload, InterviewFeatureFlags flags) {
        payload.put(FIELD_FF_COVERAGE_DRIVEN, String.valueOf(Boolean.TRUE.equals(flags.getCoverageDriven())));
        payload.put(FIELD_FF_TRAINING_MODE, String.valueOf(Boolean.TRUE.equals(flags.getTrainingMode())));
        payload.put(FIELD_FF_PRESCRIPTION_REPORT, String.valueOf(Boolean.TRUE.equals(flags.getPrescriptionReport())));
    }

    /**
     * 补录会话上下文，补录后清除不完整标记并刷新持久化数据。
     */
    public InterviewSessionDetailResponse updateSessionContext(Long userId, Long sessionId,
                                                              UpdateSessionContextRequest request) {
        Map<Object, Object> sessionData = getSessionDataWithPermissionCheck(userId, sessionId);
        if ("FINISHED".equals(asString(sessionData.get("status")))) {
            throw new BusinessException("会话已结束，仅支持只读回放");
        }
        String resumeText = trimToNull(request == null ? null : request.getResumeText());
        String jdText = trimToNull(request == null ? null : request.getJdText());
        if (resumeText == null && jdText == null) {
            throw new BusinessException("参数错误：简历与 JD 不能同时为空");
        }
        Map<String, String> payload = new HashMap<>();
        if (resumeText != null) {
            payload.put("resumeContext", resumeText);
        }
        if (jdText != null) {
            payload.put("jdText", jdText);
        }
        writeSessionPatch(sessionId, payload);
        stringRedisTemplate.opsForHash().delete(SESSION_KEY_PREFIX + sessionId, "contextIncomplete");
        stringRedisTemplate.expire(SESSION_KEY_PREFIX + sessionId, SESSION_TTL);
        try {
            interviewSessionMapper.updateContext(sessionId, resumeText, jdText);
        } catch (Exception ex) {
            log.error("Failed to persist session context, sessionId={}, reason={}", sessionId, ex.getMessage());
        }
        return getSessionInfo(userId, sessionId);
    }

    public List<InterviewSessionMessageResponse> getSessionMessages(Long userId, Long sessionId, Long sinceId, Integer limit) {
        if (sinceId != null && sinceId < 0) {
            throw new BusinessException("参数错误：sinceId 非法");
        }
        int normalizedLimit = normalizeLimit(limit);
        try {
            return doGetSessionMessages(userId, sessionId, sinceId, normalizedLimit);
        } catch (Exception ex) {
            log.error("getSessionMessages 异常 sessionId={}: {}", sessionId, ex.getMessage(), ex);
            throw new BusinessException(500, "数据服务暂时不可用，请稍后重试");
        }
    }

    private List<InterviewSessionMessageResponse> doGetSessionMessages(Long userId, Long sessionId, Long sinceId, int normalizedLimit) {
        getSessionDataWithPermissionCheck(userId, sessionId);
        String messagesKey = buildSessionMessagesKey(sessionId);
        List<String> messageIds = stringRedisTemplate.opsForList().range(messagesKey, 0, -1);
        if (messageIds == null || messageIds.isEmpty()) {
            // Redis miss — fall back to MySQL
            List<Map<String, Object>> dbMessages = interviewMessageMapper.selectMessagesBySessionId(sessionId);
            if (dbMessages == null || dbMessages.isEmpty()) {
                return List.of();
            }
            // Rebuild Redis from MySQL and build response
            List<InterviewSessionMessageResponse> result = new ArrayList<>();
            for (Map<String, Object> dbMsg : dbMessages) {
                if (dbMsg == null) {
                    continue;
                }
                Long msgId = ServiceUtils.toLongOrNull(dbMsg.get("id"));
                if (msgId == null) {
                    continue;
                }
                if (sinceId != null && msgId <= sinceId) {
                    continue;
                }
                String msgRole = defaultString((String) dbMsg.get("role"), "assistant");
                String msgContent = defaultString((String) dbMsg.get("content"), "");
                Integer turnNo = ServiceUtils.toIntegerOrNull(dbMsg.get("turn_no"));
                Object createdAtRaw = dbMsg.get("created_at");
                String createdAt = createdAtRaw != null ? String.valueOf(createdAtRaw) : "";
                // 消息类型（T-10）：优先读库里的 kind，历史行没有该列值时按角色推断，
                // 否则训练辅助消息会退化成普通问题、回放的「不计分」标注消失
                String dbKind = trimToNull(asString(dbMsg.get("kind")));
                String msgKind = dbKind != null ? dbKind : ("user".equals(msgRole) ? "ANSWER" : "QUESTION");
                // Rebuild Redis message hash
                Map<String, String> payload = new HashMap<>();
                payload.put("id", String.valueOf(msgId));
                payload.put("sessionId", String.valueOf(sessionId));
                payload.put("role", msgRole);
                payload.put("kind", msgKind);
                payload.put("turnNo", String.valueOf(turnNo == null ? 1 : turnNo));
                payload.put("content", msgContent);
                payload.put("contentFormat", "MARKDOWN");
                payload.put("typing", "false");
                payload.put("createdAt", createdAt);
                // 点评原文（T-08）：历史消息该列为 NULL，回放时按标题切分兜底
                String dbReviewContent = trimToNull(asString(dbMsg.get("review_content")));
                if (dbReviewContent != null) {
                    payload.put(FIELD_REVIEW_CONTENT, dbReviewContent);
                }
                String msgKey = buildSessionMessageKey(sessionId, msgId);
                stringRedisTemplate.opsForHash().putAll(msgKey, payload);
                stringRedisTemplate.expire(msgKey, SESSION_TTL);
                stringRedisTemplate.opsForList().rightPush(messagesKey, String.valueOf(msgId));
                // Build response item
                InterviewSessionMessageResponse item = new InterviewSessionMessageResponse();
                item.setId(msgId);
                item.setRole(msgRole);
                item.setKind(msgKind);
                item.setTurnNo(turnNo == null ? 1 : turnNo);
                item.setContent(msgContent);
                item.setContentFormat("MARKDOWN");
                item.setReviewContent(dbReviewContent);
                item.setTyping(false);
                item.setCreatedAt(createdAt);
                result.add(item);
            }
            stringRedisTemplate.expire(messagesKey, SESSION_TTL);
            if (result.size() > normalizedLimit) {
                result = result.subList(result.size() - normalizedLimit, result.size());
            }
            return result;
        }
        // Redis hit — refresh TTL
        stringRedisTemplate.expire(messagesKey, SESSION_TTL);
        List<InterviewSessionMessageResponse> result = new ArrayList<>();
        for (int i = messageIds.size() - 1; i >= 0 && result.size() < normalizedLimit; i--) {
            Long messageId = parseLong(messageIds.get(i));
            if (messageId == null) {
                continue;
            }
            if (sinceId != null && messageId <= sinceId) {
                continue;
            }
            Map<Object, Object> messageData = stringRedisTemplate.opsForHash().entries(buildSessionMessageKey(sessionId, messageId));
            if (messageData == null || messageData.isEmpty()) {
                continue;
            }
            result.add(buildSessionMessageResponse(messageData, messageId));
        }
        Collections.reverse(result);
        return result;
    }

    public SubmitInterviewAnswerResponse submitAnswer(Long userId, Long sessionId, SubmitInterviewAnswerRequest request) {
        Map<Object, Object> sessionData = getSessionDataWithPermissionCheck(userId, sessionId);
        String status = asString(sessionData.get("status"));
        if ("FINISHED".equals(status)) {
            throw new BusinessException("会话已结束，不能继续作答");
        }
        String answerContent = trimToNull(request.getContent());
        if (answerContent == null) {
            throw new BusinessException("参数错误：content 不能为空");
        }
        ensureContextComplete(sessionData);
        ensureAnswerablePhase(sessionId, sessionData);
        Integer requestTurnNo = request.getTurnNo();
        if (requestTurnNo == null || requestTurnNo < 1) {
            throw new BusinessException("参数错误：turnNo 非法");
        }
        Integer currentTurnNo = parseInteger(sessionData.get("currentTurn"));
        if (currentTurnNo == null || currentTurnNo < 1) {
            currentTurnNo = 1;
        }
        if (!requestTurnNo.equals(currentTurnNo)) {
            throw new BusinessException("轮次不匹配，请刷新会话后重试");
        }
        // 轮次校验通过后才推进 OPENING → QA，避免一次非法请求把阶段改掉
        beginQaPhase(sessionId);
        // 本题用时（T-09）：只记录不参与总分
        recordQuestionDuration(sessionId, currentTurnNo, request.getDurationMs());
        // Acquire turn-level lock to prevent concurrent submissions for the same turn
        String turnLockKey = SESSION_KEY_PREFIX + sessionId + ":turn-lock:" + currentTurnNo;
        Boolean lockAcquired = stringRedisTemplate.opsForValue().setIfAbsent(turnLockKey, "1", Duration.ofMinutes(5));
        if (lockAcquired == null || !lockAcquired) {
            throw new BusinessException("该轮次正在处理中，请稍候重试");
        }
        String mode = asString(sessionData.get("mode"));
        String style = asString(sessionData.get("style"));
        List<String> algoFlowSteps = parseAlgoFlowSteps(sessionData.get("algoFlowSteps"));
        LocalDateTime now = LocalDateTime.now();
        String nowText = now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);

        Long userAnswerId = nextMessageId();
        persistMessage(sessionId, userAnswerId, "user", "ANSWER", currentTurnNo, answerContent, null, null, false, nowText);
        Integer updatedAlgoStep = parseInteger(sessionData.get("algoCurrentStep"));
        if (updatedAlgoStep == null || updatedAlgoStep < 1) {
            updatedAlgoStep = 1;
        }
        // 标签由 AI 点评结论决定，无法判定时保持 null（本轮未评定），不再用规则打分兜底。
        String reviewType = null;
        String coverageOutcome = "NONE";
        String requestedNextAbility = null;
        Integer nextTurnNo = currentTurnNo + 1;
        boolean isFinished = resolveTurnPolicy(sessionData).isTurnLimitReached(currentTurnNo);
        updatedAlgoStep = Math.min(updatedAlgoStep + 1, Math.max(1, algoFlowSteps.size()));
        String reviewContent = buildDegradedReviewContent(currentTurnNo);
        String followupContent = buildFollowupContent(mode, style, nextTurnNo, updatedAlgoStep, isFinished, algoFlowSteps);
        boolean degraded = false;
        try {
            try {
            String jobTitle = asString(sessionData.get("title"));
            String jdText = asString(sessionData.get("jdText"));
            String resumeContext = asString(sessionData.get("resumeContext"));
            String conversationHistory = buildConversationHistory(userId, sessionId);
            DeepSeekService.ReviewFollowupResult aiResult = deepSeekService.generateReviewAndFollowup(
                    jobTitle,
                    mode,
                    style,
                    currentTurnNo,
                    jdText,
                    resumeContext,
                    answerContent,
                    updatedAlgoStep,
                    algoFlowSteps,
                    conversationHistory,
                    buildNextTurnInstructions(sessionData, currentTurnNo)
            );
            if (aiResult == null) {
                throw new BusinessException(500, "DeepSeek 返回空结果");
            }
            coverageOutcome = normalizeCoverage(aiResult.getCoverage(), aiResult.getReviewType());
            requestedNextAbility = aiResult.getNextAbility();
            String aiReviewType = normalizeReviewType(aiResult.getReviewType());
            if (aiReviewType != null) {
                // 训练动作使用过提示的轮次，评级上限压到 IMPROVE（T-10）
                reviewType = applyReviewTypeCap(sessionId, currentTurnNo, aiReviewType);
            }
            String aiReviewContent = trimToNull(aiResult.getReviewContent());
            if (aiReviewContent != null) {
                reviewContent = aiReviewContent;
            }
            String aiFollowupContent = trimToNull(aiResult.getFollowupContent());
            if (aiFollowupContent != null) {
                followupContent = aiFollowupContent;
            }
        } catch (Exception ex) {
            degraded = true;
            log.warn("DeepSeek review/followup generation failed, fallback to template. sessionId={}, turnNo={}, reason={}",
                    sessionId, currentTurnNo, ex.getMessage());
        }
        markCoverageProgress(sessionId, sessionData, currentTurnNo, resolveTurnPolicy(sessionData), reviewType, coverageOutcome);
        followupContent = bindNextAbility(sessionId, sessionData, currentTurnNo, requestedNextAbility, coverageOutcome, followupContent);
        InterviewTurnPolicy completedPolicy = resolveTurnPolicy(sessionData);
        isFinished = completedPolicy.shouldFinish(currentTurnNo, resolveCoveredCount(sessionData),
                plannedAbilityCount(sessionData));
        if ("ALGORITHM".equals(mode)) {
            int totalAlgoSteps = algoFlowSteps.isEmpty() ? 5 : algoFlowSteps.size();
            if (updatedAlgoStep < 1) {
                updatedAlgoStep = 1;
            } else if (updatedAlgoStep > totalAlgoSteps) {
                updatedAlgoStep = totalAlgoSteps;
            }
            if (isFinished) {
                updatedAlgoStep = totalAlgoSteps;
            }
        } else if (isFinished) {
            followupContent = "本场模拟面试已完成。建议你基于本次问答回顾关键失分点，并整理成可复用的答题模板。";
        }
        String assistantContent = buildAssistantMarkdownContent(reviewContent, followupContent, isFinished);
        Long assistantMessageId = nextMessageId();
        persistMessage(sessionId, assistantMessageId, "assistant", "ASSISTANT", nextTurnNo, assistantContent,
                null, reviewType, false, nowText, degraded);

        if (isFinished) {
            // T-13：主体问答结束后先进入反问环节，反问结束（或跳过）才收尾
            enterReverseQaPhase(sessionId, sessionData, nowText, mode);
        } else {
            updateSessionProgress(sessionId, nextTurnNo, updatedAlgoStep, false, nowText, mode);
        }

        SubmitInterviewAnswerResponse response = new SubmitInterviewAnswerResponse();
        response.setAssistantMessage(buildAssistantMessage(assistantMessageId, nextTurnNo, assistantContent, false, nowText));
        response.setAlgoFlow(buildSubmitAnswerAlgoFlow(mode, updatedAlgoStep, algoFlowSteps));
        response.setIsFinished(isFinished);
        // T-13：主体问答结束后进入反问阶段
        response.setInterviewPhase(isFinished ? InterviewPhase.REVERSE_QA.name() : InterviewPhase.QA.name());
        return response;
        } finally {
            stringRedisTemplate.delete(turnLockKey);
        }
    }

    public SseEmitter streamAnswer(Long userId, Long sessionId, SubmitInterviewAnswerRequest request) {
        Map<Object, Object> sessionData = getSessionDataWithPermissionCheck(userId, sessionId);
        String status = asString(sessionData.get("status"));
        if ("FINISHED".equals(status)) {
            throw new BusinessException("会话已结束，不能继续作答");
        }
        String answerContent = trimToNull(request.getContent());
        if (answerContent == null) {
            throw new BusinessException("参数错误：content 不能为空");
        }
        ensureContextComplete(sessionData);
        ensureAnswerablePhase(sessionId, sessionData);
        Integer requestTurnNo = request.getTurnNo();
        if (requestTurnNo == null || requestTurnNo < 1) {
            throw new BusinessException("参数错误：turnNo 非法");
        }
        final String requestId = trimToNull(request.getRequestId());
        // 幂等键只在「生成落库后」写入（IM-06）。此处命中说明该轮确实产出过，
        // 直接提示刷新让前端走恢复流程，而不是误报「请勿重复提交」。
        if (requestId != null && hasProcessedRequest(sessionId, requestTurnNo, requestId)) {
            throw new BusinessException("本轮点评已生成，请刷新会话查看");
        }
        Integer rawTurn = parseInteger(sessionData.get("currentTurn"));
        final Integer currentTurnNo = (rawTurn != null && rawTurn >= 1) ? rawTurn : 1;
        if (!requestTurnNo.equals(currentTurnNo)) {
            throw new BusinessException("轮次不匹配，请刷新会话后重试");
        }
        // 轮次校验通过后才推进 OPENING → QA，避免一次非法请求把阶段改掉
        beginQaPhase(sessionId);

        // Acquire turn-level lock to prevent concurrent submissions for the same turn
        String turnLockKey = SESSION_KEY_PREFIX + sessionId + ":turn-lock:" + currentTurnNo;
        Boolean lockAcquired = stringRedisTemplate.opsForValue().setIfAbsent(turnLockKey, "1", Duration.ofMinutes(5));
        if (lockAcquired == null || !lockAcquired) {
            throw new BusinessException("该轮次正在处理中，请稍候重试");
        }

        try {
            final String mode = asString(sessionData.get("mode"));
            final String style = asString(sessionData.get("style"));
            final List<String> algoFlowSteps = parseAlgoFlowSteps(sessionData.get("algoFlowSteps"));
            final String jobTitle = asString(sessionData.get("title"));
            final String jdText = asString(sessionData.get("jdText"));
            final String resumeContext = asString(sessionData.get("resumeContext"));
            boolean pressure = "PRESSURE".equalsIgnoreCase(style);
            Integer rawAlgoStep = parseInteger(sessionData.get("algoCurrentStep"));
            final Integer updatedAlgoStep = (rawAlgoStep != null && rawAlgoStep >= 1) ? rawAlgoStep : 1;
            final int totalAlgoSteps = algoFlowSteps.isEmpty() ? 5 : algoFlowSteps.size();
            final String stepsText = algoFlowSteps.isEmpty() ? "无" : String.join(" -> ", algoFlowSteps);

            LocalDateTime now = LocalDateTime.now();
            final String nowText = now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);

            if (!isAnswerAlreadyPersisted(userId, sessionId, currentTurnNo, answerContent)) {
                Long userAnswerId = nextMessageId();
                persistMessage(sessionId, userAnswerId, "user", "ANSWER", currentTurnNo, answerContent, null, null, false, nowText);
            }

            String conversationHistory = buildConversationHistory(userId, sessionId);
            String systemPrompt = buildStreamingSystemPrompt(mode, pressure)
                    + "\n正文必须按 ### 回答点评 与 ### 下一问 输出。最后另起一行输出隐藏元数据："
                    + "<!-- IM_META:{\"reviewType\":\"POSITIVE|IMPROVE|NEUTRAL\",\"coverage\":\"COMPLETE|PARTIAL|NONE\",\"nextAbility\":\"下一问绑定的能力名称\"} -->"
                    + "覆盖只依据本轮实际回答判断，不能把问过直接算完全覆盖；不得输出结束标记。";
            String userPrompt = buildStreamingUserPrompt(jobTitle, mode, style, currentTurnNo,
                    updatedAlgoStep, totalAlgoSteps, stepsText, jdText, resumeContext, answerContent,
                    conversationHistory) + "\n" + buildNextTurnInstructions(sessionData, currentTurnNo);
            recordQuestionDuration(sessionId, currentTurnNo, request.getDurationMs());

            SseEmitter emitter = new SseEmitter(120000L);
            StringBuilder fullContent = new StringBuilder();
            java.util.concurrent.atomic.AtomicInteger emittedCharacters = new java.util.concurrent.atomic.AtomicInteger();
            AtomicBoolean completed = new AtomicBoolean(false);

            log.info("Starting DeepSeek streaming call. sessionId={}, turnNo={}, model={}",
                    sessionId, currentTurnNo, deepSeekService.getModelName());

            Disposable disposable = deepSeekService.streamRawCompletion(systemPrompt, userPrompt, 0.7)
                    .delayElements(Duration.ofMillis(30))
                    .subscribe(
                            rawLine -> {
                                if (completed.get()) {
                                    return;
                                }
                                if ("[DONE]".equals(rawLine)) {
                                    if (completed.compareAndSet(false, true)) {
                                        log.info("DeepSeek streaming completed [DONE]. sessionId={}, turnNo={}, contentLength={}",
                                                sessionId, currentTurnNo, fullContent.length());
                                        Integer nextTurnNo = currentTurnNo + 1;
                                        boolean isAlgoMode = "ALGORITHM".equals(mode);
                                        Integer nextAlgoStep = isAlgoMode ? Math.min(updatedAlgoStep + 1, totalAlgoSteps) : updatedAlgoStep;
                                        finishStreamedMessage(emitter, sessionId, sessionData, fullContent.toString(),
                                                nextTurnNo, nextAlgoStep, isAlgoMode, algoFlowSteps, nowText, mode,
                                                currentTurnNo, answerContent, requestId);
                                    }
                                } else {
                                    String delta = extractDeltaContent(rawLine);
                                    if (delta != null && !delta.isEmpty()) {
                                        fullContent.append(delta);
                                        try {
                                            String raw = fullContent.toString();
                                            int marker = raw.indexOf("<!-- IM_META:");
                                            int visibleEnd = marker >= 0 ? marker : Math.max(0, raw.length() - 32);
                                            int emitted = emittedCharacters.get();
                                            if (visibleEnd > emitted) {
                                                emitter.send(SseEmitter.event().name("delta").data(Map.of("content", raw.substring(emitted, visibleEnd))));
                                                emittedCharacters.set(visibleEnd);
                                            }
                                        } catch (Exception ex) {
                                            log.warn("Failed to send delta SSE event. sessionId={}", sessionId, ex);
                                        }
                                    }
                                }
                            },
                            error -> {
                                log.warn("DeepSeek streaming error. sessionId={}, turnNo={}, errorClass={}, message={}",
                                        sessionId, currentTurnNo, error.getClass().getName(), error.getMessage(), error);
                                if (completed.compareAndSet(false, true)) {
                                    handleStreamError(emitter, sessionId, sessionData, fullContent.toString(),
                                            currentTurnNo, updatedAlgoStep, mode, algoFlowSteps, nowText, answerContent,
                                            error, requestId);
                                }
                            },
                            () -> {
                                if (completed.compareAndSet(false, true)) {
                                    log.info("DeepSeek streaming onComplete (no [DONE]). sessionId={}, turnNo={}, contentLength={}",
                                            sessionId, currentTurnNo, fullContent.length());
                                    Integer nextTurnNo = currentTurnNo + 1;
                                    boolean isAlgoMode = "ALGORITHM".equals(mode);
                                    Integer nextAlgoStep = isAlgoMode ? Math.min(updatedAlgoStep + 1, totalAlgoSteps) : updatedAlgoStep;
                                    finishStreamedMessage(emitter, sessionId, sessionData, fullContent.toString(),
                                            nextTurnNo, nextAlgoStep, isAlgoMode, algoFlowSteps, nowText, mode,
                                            currentTurnNo, answerContent, requestId);
                                }
                            }
                    );

            Runnable onClientGone = () -> {
                if (!completed.compareAndSet(false, true)) {
                    return;
                }
                log.info("SSE client disconnected. sessionId={}, turnNo={}, contentLength={}",
                        sessionId, currentTurnNo, fullContent.length());
                disposable.dispose();
                try {
                    handleClientDisconnect(sessionId, sessionData, fullContent.toString(), currentTurnNo,
                            updatedAlgoStep, mode, algoFlowSteps, nowText, answerContent, requestId);
                } catch (Exception ex) {
                    log.warn("Failed to persist interrupted turn. sessionId={}, turnNo={}", sessionId, currentTurnNo, ex);
                }
            };
            emitter.onCompletion(onClientGone);
            emitter.onError(ex -> onClientGone.run());
            emitter.onTimeout(() -> {
                if (completed.compareAndSet(false, true)) {
                    handleStreamTimeout(emitter, sessionId, sessionData, fullContent.toString(),
                            currentTurnNo, updatedAlgoStep, mode, algoFlowSteps, nowText, answerContent, requestId);
                }
                disposable.dispose();
            });

            return emitter;
        } catch (Exception ex) {
            stringRedisTemplate.delete(turnLockKey);
            throw ex;
        }
    }

    public FinishInterviewResponse finishSession(Long userId, Long sessionId, FinishInterviewRequest request) {
        Map<Object, Object> sessionData = getSessionDataWithPermissionCheck(userId, sessionId);
        String existedFinishedAt = asString(sessionData.get("finishedAt"));
        String status = asString(sessionData.get("status"));
        String finishedAt;
        if ("FINISHED".equals(status) && existedFinishedAt != null && !existedFinishedAt.isBlank()) {
            finishedAt = existedFinishedAt;
        } else {
            // Prevent duplicate async evaluations from concurrent finishSession calls
            String finishLockKey = SESSION_KEY_PREFIX + sessionId + ":finish_lock";
            Boolean finishLocked = stringRedisTemplate.opsForValue().setIfAbsent(finishLockKey, "1", Duration.ofSeconds(10));
            if (finishLocked == null || !finishLocked) {
                Object currentFinishedAt = stringRedisTemplate.opsForHash().get(SESSION_KEY_PREFIX + sessionId, "finishedAt");
                FinishInterviewResponse response = new FinishInterviewResponse();
                response.setSessionId(sessionId);
                response.setStatus("FINISHED");
                response.setFinishedAt(currentFinishedAt != null ? currentFinishedAt.toString() : null);
                return response;
            }
            // Double-check: status may have been set to FINISHED by a concurrent request
            Object currentStatus = stringRedisTemplate.opsForHash().get(SESSION_KEY_PREFIX + sessionId, "status");
            if ("FINISHED".equals(currentStatus)) {
                finishedAt = asString(stringRedisTemplate.opsForHash().get(SESSION_KEY_PREFIX + sessionId, "finishedAt"));
                if (finishedAt == null || finishedAt.isBlank()) {
                    finishedAt = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
                }
            } else {
                LocalDateTime now = LocalDateTime.now();
                finishedAt = now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
                Map<String, String> payload = new HashMap<>();
                payload.put("status", "FINISHED");
                payload.put("finishedAt", finishedAt);
                payload.put("updatedAt", finishedAt);
                String reason = request == null ? null : trimToNull(request.getReason());
                if (reason != null) {
                    payload.put("finishReason", reason);
                }
                writeSessionPatch(sessionId, payload);
                Integer turnNo = parseInteger(sessionData.get("currentTurn"));
                if (turnNo == null || turnNo < 1) {
                    turnNo = 1;
                }
                Long messageId = nextMessageId();
                String content = reason == null ? "本场模拟面试已结束。" : "本场模拟面试已结束。结束原因：" + reason;
                persistMessage(sessionId, messageId, "system", "SYSTEM", turnNo, content, null, null, false, finishedAt);
            }
        }
        syncFinishedSessionToDatabase(sessionId, sessionData, finishedAt);
        // 13-A：有效面试场次变化，首页摘要缓存随之失效
        DashboardCacheSupport.invalidate(stringRedisTemplate, userId);
        // 结束即进入评估阶段，后续作答请求会被阶段校验拦下（T-02）
        advancePhase(sessionId, InterviewPhase.EVALUATING);

        // Trigger async evaluation — fire and forget, result persisted to Redis + MySQL
        try {
            CompletableFuture.runAsync(() -> {
                try {
                    evaluate(userId, sessionId);
                } catch (Exception ex) {
                    log.warn("Async evaluation failed for sessionId={}", sessionId, ex);
                }
            }, ASYNC_EXECUTOR);
        } catch (RejectedExecutionException ex) {
            log.warn("Async evaluation rejected (pool full), sessionId={}", sessionId);
        }

        FinishInterviewResponse response = new FinishInterviewResponse();
        response.setSessionId(sessionId);
        response.setStatus("FINISHED");
        response.setFinishedAt(finishedAt);
        return response;
    }

    public EvaluateInterviewResponse evaluate(Long userId, Long sessionId) {
        Map<Object, Object> sessionData = getSessionDataWithPermissionCheck(userId, sessionId);

        // Return cached evaluation if already exists
        Object cachedJson = sessionData.get("evaluation");
        if (cachedJson != null && !cachedJson.toString().isBlank()) {
            try {
                EvaluateInterviewResponse cached = objectMapper.readValue(cachedJson.toString(),
                        EvaluateInterviewResponse.class);
                if (cached != null && cached.getTotalScore() != null) {
                    return cached;
                }
            } catch (Exception ex) {
                log.warn("Failed to deserialize cached evaluation, will regenerate. sessionId={}", sessionId);
            }
        }

        // Prevent concurrent evaluation — only one worker generates, others wait and re-read
        String lockKey = SESSION_KEY_PREFIX + sessionId + ":eval_lock";
        Boolean acquired = stringRedisTemplate.opsForValue().setIfAbsent(lockKey, "1", Duration.ofSeconds(120));
        if (acquired == null || !acquired) {
            throw new BusinessException(202, "评估正在生成中，请稍后再查看");
        }
        try {
            String mode = asString(sessionData.get("mode"));
            String jobTitle = asString(sessionData.get("title"));
            String resumeContext = asString(sessionData.get("resumeContext"));

            List<InterviewSessionMessageResponse> allMessages = getSessionMessages(userId, sessionId, null, 100);
            StringBuilder conversationBuilder = new StringBuilder();
            int degradedTurns = 0;
            for (InterviewSessionMessageResponse msg : allMessages) {
                String role = msg.getRole();
                if ("system".equals(role) || List.of("HINT", "REPHRASE", "SKIP", "REVERSE_ANSWER").contains(defaultString(msg.getKind(), ""))) {
                    continue;
                }
                // 降级回合的「点评」是模板文案而非真实面试官输出，计入评估会污染总分。
                if (!"user".equals(role) && Boolean.TRUE.equals(msg.getDegraded())) {
                    degradedTurns++;
                    continue;
                }
                String label = "user".equals(role) ? "候选人" : "面试官";
                conversationBuilder.append("[").append(label).append(" 第").append(msg.getTurnNo()).append("轮] ")
                        .append(defaultString(msg.getContent(), "")).append("\n\n");
            }
            String conversationText = "[面试场景] " + resolveScene(sessionData).describe() + "\n" + conversationBuilder.toString().trim();
            if (conversationText.isEmpty()) {
                conversationText = "（无对话记录）";
            } else if (degradedTurns > 0) {
                conversationText = conversationText + "\n\n（说明：本场有 " + degradedTurns
                        + " 轮 AI 点评不可用，相关轮次的面试官点评未计入评估，候选人回答照常计入。）";
            }

            // IM-08：把已生成的覆盖清单一起送进评估，让模型逐项判定本场是否覆盖到
            // T-14：降级场次不送清单——清单没生效时再判覆盖率只会给出误导性结论
            List<CoveragePlanItem> coveragePlan = isCoverageDrivenEnabled(sessionData)
                    ? parseCoveragePlan(sessionData.get("coveragePlan"))
                    : List.of();
            EvaluateInterviewResponse evaluation = deepSeekService.evaluateInterview(
                    mode, conversationText, jobTitle, resumeContext, coveragePlan, null);
            if (evaluation == null) {
                throw new BusinessException(500, "AI 评分失败，请稍后重试");
            }
            if (evaluation.getTotalScore() == null) {
                evaluation.setTotalScore(0);
            }
            // T-16：专项续练的完成进度（中途手动结束也要标注 N/3）
            boolean retrain = isRetrainSession(sessionData);
            if (retrain) {
                Integer nextTurn = parseInteger(sessionData.get("currentTurn"));
                int completed = nextTurn == null ? 0 : Math.max(0, nextTurn - 1);
                evaluation.setRetrainSession(true);
                evaluation.setRetrainCompletedTurns(completed);
                evaluation.setRetrainTotalTurns(RETRAIN_TOTAL_TURNS);
                if (completed < RETRAIN_TOTAL_TURNS) {
                    evaluation.setRetrainNotice("未完成专项（" + completed + "/" + RETRAIN_TOTAL_TURNS + " 轮）");
                }
            }
            // T-14：降级状态写进评估，报告页要能说明「本场按固定轮次进行」
            boolean degraded = isSessionDegraded(sessionData);
            evaluation.setSessionDegraded(degraded);
            evaluation.setSessionDegradedNotice(degraded
                    ? "本场资料预检未完成或功能位未放开，已按固定轮次进行；评分不参考岗位能力覆盖清单，覆盖率不参与本次结论。"
                    : null);

            // Persist to Redis
            try {
                String json = objectMapper.writeValueAsString(evaluation);
                stringRedisTemplate.opsForHash().put(SESSION_KEY_PREFIX + sessionId, "evaluation", json);
            } catch (Exception ex) {
                log.warn("Failed to save evaluation to Redis. sessionId={}", sessionId, ex);
            }

            // Persist to MySQL
            try {
                String json = objectMapper.writeValueAsString(evaluation);
                interviewSessionMapper.upsertEvaluation(sessionId, json);
            } catch (Exception ex) {
                log.warn("Failed to save evaluation to MySQL. sessionId={}", sessionId, ex);
            }

            // T-15：总分落库后异步生成最低两项的参考答法（不阻塞总分返回）
            scheduleSampleAnswers(sessionId, sessionData, evaluation);

            // 覆盖结果回写清单：报告页与再次进入会话都能看到哪些能力被覆盖
            if (evaluation.getCoveragePlan() != null && !evaluation.getCoveragePlan().isEmpty()) {
                try {
                    String planJson = objectMapper.writeValueAsString(evaluation.getCoveragePlan());
                    stringRedisTemplate.opsForHash().put(SESSION_KEY_PREFIX + sessionId, "coveragePlan", planJson);
                    interviewSessionMapper.upsertCoveragePlan(sessionId, planJson);
                } catch (Exception ex) {
                    log.warn("Failed to persist coverage result. sessionId={}", sessionId, ex);
                }
            }

            return evaluation;
        } finally {
            stringRedisTemplate.delete(lockKey);
        }
    }

    public List<InterviewReportListResponse.ReportItem> getTrendScores(Long userId, int limit) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        int safeLimit = Math.min(Math.max(limit, 1), 30);
        List<Map<String, Object>> rows = interviewSessionMapper.listLatestScoredSessions(userId, safeLimit);
        List<InterviewReportListResponse.ReportItem> items = new ArrayList<>();
        if (rows != null) {
            java.util.Collections.reverse(rows);
            for (Map<String, Object> row : rows) {
                InterviewReportListResponse.ReportItem item = new InterviewReportListResponse.ReportItem();
                item.setSessionId(ServiceUtils.toLongOrNull(row.get("id")));
                item.setTitle(asString(row.get("title")));
                item.setMode(difficultyToModeString(ServiceUtils.toIntegerOrNull(row.get("difficulty"))));
                item.setStyle(focusToStyleString(ServiceUtils.toIntegerOrNull(row.get("focus"))));
                item.setTotalScore(extractTotalScore(asString(row.get("evaluation"))));
                item.setFinishedAt(asString(row.get("finished_at")));
                item.setTurnCount(ServiceUtils.toIntegerOrNull(row.get("answeredTurns")));
                item.setCoverageRate(extractCoverageRate(asString(row.get("evaluation"))));
                item.setIsRetrain(row.get("retrainFromSessionId") != null);
                item.setRetrainFromSessionId(ServiceUtils.toLongOrNull(row.get("retrainFromSessionId")));
                items.add(item);
            }
        }
        return items;
    }

    /**
     * 来源会话衍生的专项列表（T-17）：只有来源报告才展示专项结论。
     */
    public DerivedSessionsResponse getDerivedSessions(Long userId, Long sessionId) {
        getSessionDataWithPermissionCheck(userId, sessionId);
        DerivedSessionsResponse response = new DerivedSessionsResponse();
        List<Map<String, Object>> rows = interviewSessionMapper.listDerivedRetrainSessions(userId, sessionId);
        if (rows == null) {
            return response;
        }
        for (Map<String, Object> row : rows) {
            DerivedSessionsResponse.Item item = new DerivedSessionsResponse.Item();
            item.setSessionId(ServiceUtils.toLongOrNull(row.get("id")));
            item.setTitle(asString(row.get("title")));
            item.setFinishedAt(asString(row.get("finished_at")));
            item.setTurnCount(ServiceUtils.toIntegerOrNull(row.get("answeredTurns")));
            item.setTotalScore(extractTotalScore(asString(row.get("evaluation"))));
            response.getItems().add(item);
        }
        return response;
    }

    /** 专项来源会话 ID（普通会话为 null） */
    Long resolveRetrainSourceSessionId(Map<Object, Object> sessionData) {
        if (sessionData == null) {
            return null;
        }
        Object raw = sessionData.get("retrainFromSessionId");
        if (raw == null) {
            return null;
        }
        return ServiceUtils.toLongOrNull(raw);
    }

    /**
     * 覆盖率读取（T-17）：从评估 JSON 里取，脏数据按 0 处理。
     */
    Integer extractCoverageRate(String evaluationJson) {
        if (evaluationJson == null || evaluationJson.isBlank()) {
            return null;
        }
        try {
            EvaluateInterviewResponse evaluation = objectMapper.readValue(evaluationJson,
                    EvaluateInterviewResponse.class);
            return evaluation == null ? null : evaluation.getCoverageRate();
        } catch (Exception ex) {
            return null;
        }
    }

    public ResumeOptimizeResponse optimizeResume(Long userId, ResumeOptimizeRequest request) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        // 参数校验前置到扣减之前，避免空内容也消耗额度
        String resumeText = requireResumeText(request);
        String quotaHold = consumeResumeQuota(userId);
        List<String> interviewInsights = collectInterviewInsights(userId);

        ResumeOptimizeResponse result;
        try {
            result = deepSeekService.optimizeResume(
                    resumeText, request.getJobDescription(), interviewInsights);
            if (result == null) {
                throw new BusinessException(500, "AI 简历分析失败，请稍后重试");
            }
        } catch (RuntimeException ex) {
            // 同步路径失败同样退还额度
            releaseResumeQuota(userId, quotaHold);
            throw ex;
        }
        if (result.getOverallScore() == null) {
            result.setOverallScore(0);
        }
        return result;
    }

    public ResumeOptimizeAsyncResponse optimizeResumeAsync(Long userId, ResumeOptimizeRequest request) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        // 参数校验前置到扣减之前，避免空内容也消耗额度
        String resumeText = requireResumeText(request);
        List<String> interviewInsights = collectInterviewInsights(userId);
        String taskId = "ro_" + userId + "_" + UUID.randomUUID().toString().replace("-", "");
        InterviewService proxy = applicationContext.getBean(InterviewService.class);
        proxy.prepareResumeTask(userId, taskId, request, resumeText);
        try {
            // Cache initial status in Redis for fast polling（缓存失败不影响主流程）
            try {
                ResumeOptimizeResultResponse initial = new ResumeOptimizeResultResponse();
                initial.setStatus("PROCESSING");
                stringRedisTemplate.opsForValue().set(
                        "resume:optimize:result:" + userId + ":" + taskId,
                        serializeJson(initial),
                        Duration.ofMinutes(30));
            } catch (Exception ex) {
                log.warn("Failed to cache initial resume status. taskId={}", taskId, ex);
            }

            // Must go through Spring proxy for @Async to work — direct same-class call bypasses AOP.
            proxy.processResumeOptimizeAsync(taskId, userId, resumeText, request.getJobDescription(), interviewInsights);
        } catch (RuntimeException ex) {
            ResumeOptimizeResultResponse failed = new ResumeOptimizeResultResponse();
            failed.setStatus("FAILED");
            failed.setErrorMessage("任务派发失败，请稍后重试");
            if (resumeOptimizationMapper.updateResultByTaskId(taskId, "FAILED",
                    serializeJson(failed), failed.getErrorMessage()) == 1) {
                refundResumeQuota(userId, taskId);
            }
            throw ex;
        }

        ResumeOptimizeAsyncResponse response = new ResumeOptimizeAsyncResponse();
        response.setTaskId(taskId);
        return response;
    }

    /** 赠送额度与建单同事务。每日计数最后扣，避免占用写入或建单失败时还要依赖 Redis 退款。 */
    @org.springframework.transaction.annotation.Transactional
    public void prepareResumeTask(Long userId, String taskId, ResumeOptimizeRequest request, String resumeText) {
        boolean extra = userMapper.decrementExtraResumeQuota(userId) > 0;
        LocalDate day = LocalDate.now();
        String hold = extra ? QUOTA_HOLD_EXTRA : QUOTA_HOLD_DAILY + "|" + day;
        try {
            rememberQuotaHold(taskId, hold);
            ResumeOptimization record = new ResumeOptimization();
            record.setUserId(userId);
            record.setTaskId(taskId);
            record.setResumeName(resolveResumeName(request, LocalDateTime.now()));
            record.setTargetJob(trimToNull(request.getTargetJob()));
            record.setResumeText(resumeText);
            record.setJobDescription(request.getJobDescription());
            record.setStatus("PROCESSING");
            if (resumeOptimizationMapper.insert(record) != 1) throw new BusinessException(500, "简历任务创建失败");
        } catch (RuntimeException ex) {
            // 同一事务回滚是最终保障，兼容非代理调用时的显式补偿。
            if (extra) releaseResumeQuota(userId, hold);
            throw ex;
        }
        if (!extra) {
            consumeDailyResumeQuota(userId, day);
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        if (status == STATUS_ROLLED_BACK && !releaseResumeQuota(userId, hold)) {
                            log.error("Daily quota rollback failed. taskId={}, day={}", taskId, day);
                        }
                    }
                });
            }
        }
    }

    /**
     * 收集近期已评分的面试洞察，作为简历优化的输入。
     */
    private List<String> collectInterviewInsights(Long userId) {
        List<String> interviewInsights = new ArrayList<>();
        try {
            List<Map<String, Object>> recentSessions =
                    interviewSessionMapper.listLatestScoredSessions(userId, 5);
            if (recentSessions != null) {
                for (Map<String, Object> row : recentSessions) {
                    String evaluationJson = asString(row.get("evaluation"));
                    if (evaluationJson != null && !evaluationJson.isBlank()) {
                        Map<String, Object> eval = objectMapper.readValue(evaluationJson,
                                new TypeReference<Map<String, Object>>() {});
                        String improvements = asString(eval.get("improvements"));
                        String summary = asString(eval.get("summary"));
                        if (improvements != null && !improvements.isBlank()) {
                            String title = asString(row.get("title"));
                            String prefix = title != null ? "[" + title + "面试] " : "";
                            interviewInsights.add(prefix + "改进方向：" + improvements);
                        } else if (summary != null && !summary.isBlank()) {
                            String title = asString(row.get("title"));
                            String prefix = title != null ? "[" + title + "面试] " : "";
                            interviewInsights.add(prefix + summary);
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Failed to gather interview insights for resume optimization. userId={}", userId, e);
        }
        return interviewInsights;
    }

    private String requireResumeText(ResumeOptimizeRequest request) {
        String resumeText = request == null ? null : request.getResumeText();
        if (resumeText == null || resumeText.isBlank()) {
            throw new BusinessException(400, "简历内容不能为空");
        }
        return resumeText.trim();
    }

    private String buildResumeDailyKey(Long userId) {
        return buildResumeDailyKey(userId, LocalDate.now());
    }

    /**
     * 按指定日期构造每日额度键（B02）：退还时必须回到扣减当天，
     * 否则跨零点失败会退到第二天，两边计数都不对。
     */
    private String buildResumeDailyKey(Long userId, LocalDate date) {
        return RESUME_DAILY_KEY_PREFIX + userId + ":" + date;
    }

    /**
     * 消耗一次简历优化额度：优先扣赠送额度，其次扣每日基础次数。
     *
     * @return 额度占用类型（{@link #QUOTA_HOLD_EXTRA} / {@link #QUOTA_HOLD_DAILY}），用于失败退还
     */
    private String consumeResumeQuota(Long userId) {
        // 优先消耗管理员发放的额外配额（赠送额度），不占用每日基础次数
        if (userMapper.decrementExtraResumeQuota(userId) > 0) {
            return QUOTA_HOLD_EXTRA;
        }
        LocalDate today = LocalDate.now();
        consumeDailyResumeQuota(userId, today);
        return QUOTA_HOLD_DAILY + "|" + today;
    }

    private void consumeDailyResumeQuota(Long userId, LocalDate today) {
        String dailyKey = buildResumeDailyKey(userId, today);
        Long dailyCount = redisUtil.incrementWithExpiry(dailyKey, Duration.ofDays(1));
        if (dailyCount == null) throw new BusinessException(503, "暂时无法确认额度，请稍后再试");
        if (dailyCount > RESUME_BASE_MAX_DAILY) {
            try {
                stringRedisTemplate.opsForValue().decrement(dailyKey);
            } catch (Exception ignored) {
            }
            throw new BusinessException("今日简历优化次数已用完（每天最多" + RESUME_BASE_MAX_DAILY + "次），请明天再来");
        }

    }

    private void rememberQuotaHold(String taskId, String quotaHold) {
        stringRedisTemplate.opsForValue().set(
                RESUME_QUOTA_HOLD_PREFIX + taskId, quotaHold, RESUME_QUOTA_MEMO_TTL);
    }

    /**
     * 退还一次额度（B02）。
     *
     * <p>按占用记录里的来源与日期退还：赠送额度回补数据库计数，每日次数回到扣减当天。
     * 返回是否成功，失败时由调用方保留可重试状态，不能当作已退。</p>
     */
    private boolean releaseResumeQuota(Long userId, String quotaHold) {
        if (quotaHold == null || quotaHold.isBlank()) {
            return false;
        }
        try {
            if (quotaHold.startsWith(QUOTA_HOLD_EXTRA)) {
                return userMapper.incrementExtraResumeQuota(userId) > 0;
            }
            LocalDate holdDate = LocalDate.now();
            int separator = quotaHold.indexOf('|');
            if (separator > 0) {
                String rawDate = quotaHold.substring(separator + 1).trim();
                try {
                    holdDate = LocalDate.parse(rawDate);
                } catch (Exception ignored) {
                    // 兼容旧格式（只有 DAILY），退回当天
                }
            }
            return stringRedisTemplate.opsForValue().decrement(buildResumeDailyKey(userId, holdDate)) != null;
        } catch (Exception ex) {
            log.error("Failed to release resume quota. userId={}, hold={}", userId, quotaHold, ex);
            return false;
        }
    }

    /**
     * 按 taskId 幂等退还额度：同一任务重复失败回调只退还一次。
     *
     * @return true 表示本次确实执行了退还
     */
    private boolean refundResumeQuota(Long userId, String taskId) {
        if (userId == null || taskId == null) {
            return false;
        }
        String holdKey = RESUME_QUOTA_HOLD_PREFIX + taskId;
        String quotaHold;
        try {
            quotaHold = stringRedisTemplate.opsForValue().get(holdKey);
        } catch (Exception ex) {
            log.warn("Failed to read resume quota hold. taskId={}", taskId, ex);
            return false;
        }
        if (quotaHold == null || quotaHold.isBlank()) {
            return false;
        }
        String refundKey = RESUME_QUOTA_REFUNDED_PREFIX + taskId;
        try {
            Boolean firstRefund = stringRedisTemplate.opsForValue().setIfAbsent(
                    refundKey, "1", RESUME_QUOTA_MEMO_TTL);
            if (!Boolean.TRUE.equals(firstRefund)) {
                return false;
            }
        } catch (Exception ex) {
            log.warn("Failed to acquire resume refund lock. taskId={}", taskId, ex);
            return false;
        }
        // 先真正退还成功，再保留「已退」事实；退失败则撤掉标记，允许后续重试
        if (!releaseResumeQuota(userId, quotaHold)) {
            try {
                stringRedisTemplate.delete(refundKey);
            } catch (Exception ignored) {
            }
            log.warn("Resume quota refund failed, keep retryable. taskId={}, hold={}", taskId, quotaHold);
            return false;
        }
        try {
            stringRedisTemplate.delete(holdKey);
        } catch (Exception ignored) {
        }
        log.info("Resume quota refunded. userId={}, taskId={}, hold={}", userId, taskId, quotaHold);
        return true;
    }

    /** 结果缓存写入：失败只记录日志，不影响已经落库的终态和额度退还（B02）。 */
    private void writeResumeResultCache(String resultKey, String payload, String taskId) {
        try {
            stringRedisTemplate.opsForValue().set(resultKey, payload, Duration.ofMinutes(30));
        } catch (Exception ex) {
            log.warn("Failed to cache resume result. taskId={}", taskId, ex);
        }
    }

    @Async("resumeOptimizeExecutor")
    public void processResumeOptimizeAsync(String taskId, Long userId, String resumeText,
                                           String jobDescription, List<String> interviewInsights) {
        String resultKey = "resume:optimize:result:" + userId + ":" + taskId;
        try {
            ResumeOptimizeResponse result = deepSeekService.optimizeResume(
                    resumeText, jobDescription, interviewInsights);
            if (result == null) {
                throw new RuntimeException("AI 简历分析返回空结果");
            }
            if (result.getOverallScore() == null) {
                result.setOverallScore(0);
            }
            ResumeOptimizeResultResponse done = new ResumeOptimizeResultResponse();
            done.setStatus("DONE");
            done.setResult(result);
            String resultJson = serializeJson(done);
            // 先提交库：只有仍处于 PROCESSING 的任务才能写入终态
            int affected = resumeOptimizationMapper.updateResultByTaskId(taskId, "DONE", resultJson, null);
            if (affected == 0) {
                log.warn("Resume task already finalized, skip DONE overwrite. taskId={}, userId={}", taskId, userId);
                return;
            }
            writeResumeResultCache(resultKey, resultJson, taskId);
        } catch (Exception e) {
            log.error("Async resume optimization failed. taskId={}, userId={}", taskId, userId, e);
            ResumeOptimizeResultResponse failed = new ResumeOptimizeResultResponse();
            failed.setStatus("FAILED");
            failed.setErrorMessage(e.getMessage());
            String resultJson = serializeJson(failed);
            int affected = resumeOptimizationMapper.updateResultByTaskId(taskId, "FAILED", resultJson, e.getMessage());
            if (affected == 0) {
                log.warn("Resume task already finalized, skip FAILED overwrite. taskId={}, userId={}", taskId, userId);
                return;
            }
            // 未获得服务却扣了额度会直接伤害信任，失败必须退还；缓存写入不能挡住退款
            refundResumeQuota(userId, taskId);
            writeResumeResultCache(resultKey, resultJson, taskId);
        }
    }

    public ResumeOptimizeResultResponse getOptimizeResult(Long userId, String taskId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        // Try Redis first for fast polling
        String resultKey = "resume:optimize:result:" + userId + ":" + taskId;
        String json = null;
        try {
            json = stringRedisTemplate.opsForValue().get(resultKey);
        } catch (RuntimeException ex) {
            log.warn("Resume result cache unavailable. taskId={}", taskId, ex);
        }
        if (json != null && !json.isBlank()) {
            try {
                ResumeOptimizeResultResponse cached = objectMapper.readValue(json, ResumeOptimizeResultResponse.class);
                if (cached != null && "DONE".equals(cached.getStatus())) {
                    return cached;
                }
            } catch (Exception e) {
                log.warn("Failed to deserialize optimize result from Redis. taskId={}", taskId, e);
            }
        }
        // Fallback to DB in case Redis expired — 必须按 taskId + userId 精确查询，
        // 否则用户先后提交任务 A、B 后轮询 A 会永久返回 NOT_FOUND。
        ResumeOptimization record = resumeOptimizationMapper.selectByTaskIdAndUserId(taskId, userId);
        if (record == null) {
            ResumeOptimizeResultResponse notFound = new ResumeOptimizeResultResponse();
            notFound.setStatus("NOT_FOUND");
            return notFound;
        }
        if ("FAILED".equals(record.getStatus())) refundResumeQuota(userId, taskId);
        if ("PROCESSING".equals(record.getStatus()) && isResumeTaskTimedOut(record)) {
            return markResumeTaskTimedOut(userId, taskId, record, resultKey);
        }
        if (record.getResultJson() != null && !record.getResultJson().isBlank()) {
            try {
                return objectMapper.readValue(record.getResultJson(), ResumeOptimizeResultResponse.class);
            } catch (Exception e) {
                log.warn("Failed to deserialize optimize result from DB. taskId={}", taskId, e);
            }
        }
        ResumeOptimizeResultResponse processing = new ResumeOptimizeResultResponse();
        processing.setStatus(record.getStatus());
        processing.setResumeText(record.getResumeText());
        processing.setJobDescription(record.getJobDescription());
        return processing;
    }

    private boolean isResumeTaskTimedOut(ResumeOptimization record) {
        LocalDateTime base = record.getUpdatedAt() != null ? record.getUpdatedAt() : record.getCreatedAt();
        if (base == null) {
            return false;
        }
        return base.plus(RESUME_TASK_TIMEOUT).isBefore(LocalDateTime.now());
    }

    /**
     * PROCESSING 超过 30 分钟无终态：判定超时失败、退还额度，避免用户白扣次数。
     *
     * <p>终态判定以数据库条件更新（{@code WHERE status = 'PROCESSING'}）为准，
     * 并发轮询里只有一个请求能写入；Redis 只做结果缓存，不可用时不能挡住超时收尾，
     * 否则故障期间用户会一直看到 PROCESSING，额度也退不回来。</p>
     */
    private ResumeOptimizeResultResponse markResumeTaskTimedOut(Long userId, String taskId,
                                                               ResumeOptimization record, String resultKey) {
        String message = "分析超时，请刷新查看剩余额度";
        ResumeOptimizeResultResponse failed = new ResumeOptimizeResultResponse();
        failed.setStatus("FAILED");
        failed.setErrorMessage(message);
        failed.setResumeText(record.getResumeText());
        failed.setJobDescription(record.getJobDescription());
        String failedJson = serializeJson(failed);

        int affected;
        try {
            // 先提交库，再刷新缓存：条件写失败说明已有终态，不覆盖结果
            affected = resumeOptimizationMapper.updateResultByTaskId(taskId, "FAILED", failedJson, message);
        } catch (Exception ex) {
            // 数据库暂时不可用：本次仍按超时返回，不能让用户继续对着 PROCESSING 空等；
            // 库恢复后任意一次轮询会重新尝试落终态并退款。
            log.warn("Failed to persist resume timeout state. taskId={}, userId={}", taskId, userId, ex);
            failed.setErrorMessage("分析超时，正在核对额度，请稍后刷新查看");
            return failed;
        }
        if (affected == 0) {
            log.warn("Resume task already finalized, skip timeout overwrite. taskId={}, userId={}", taskId, userId);
            return readFinalResumeState(userId, taskId);
        }
        // 库已进入终态：退款失败只记日志；之后任意一次读取 FAILED 都会重试退款
        if (refundResumeQuota(userId, taskId)) {
            failed.setErrorMessage("分析超时，本次未消耗次数，请重新分析");
            failedJson = serializeJson(failed);
        }
        writeResumeResultCache(resultKey, failedJson, taskId);
        log.warn("Resume task timed out, marked FAILED. taskId={}, userId={}", taskId, userId);
        return failed;
    }

    private ResumeOptimizeResultResponse readFinalResumeState(Long userId, String taskId) {
        ResumeOptimization row = resumeOptimizationMapper.selectByTaskIdAndUserId(taskId, userId);
        if (row != null && row.getResultJson() != null) {
            try {
                return objectMapper.readValue(row.getResultJson(), ResumeOptimizeResultResponse.class);
            } catch (Exception ex) {
                log.warn("Cannot read final resume state. taskId={}", taskId, ex);
            }
        }
        ResumeOptimizeResultResponse result = new ResumeOptimizeResultResponse();
        result.setStatus(row == null ? "NOT_FOUND" : row.getStatus());
        return result;
    }

    public ResumeOptimizeResultResponse getLatestOptimization(Long userId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        ResumeOptimization record = resumeOptimizationMapper.selectLatestByUserId(userId);
        if (record == null) {
            return null;
        }
        ResumeOptimizeResultResponse response = new ResumeOptimizeResultResponse();
        if ("FAILED".equals(record.getStatus())) refundResumeQuota(userId, record.getTaskId());
        response.setStatus(record.getStatus());
        response.setResumeText(record.getResumeText());
        response.setJobDescription(record.getJobDescription());
        response.setTaskId(record.getTaskId());
        if (record.getResultJson() != null && !record.getResultJson().isBlank()) {
            try {
                ResumeOptimizeResultResponse parsed = objectMapper.readValue(
                        record.getResultJson(), ResumeOptimizeResultResponse.class);
                response.setResult(parsed.getResult());
                response.setErrorMessage(parsed.getErrorMessage());
            } catch (Exception e) {
                log.warn("Failed to parse stored result. recordId={}", record.getId(), e);
                response.setStatus("FAILED");
                response.setErrorMessage("结果解析失败");
            }
        }
        return response;
    }

    /**
     * 简历历史版本列表（RS-05）。
     *
     * <p>返回已完成的优化记录，按时间倒序。前端并列展示多份简历，
     * 选中任意两条即可对比维度分变化，因此这里带上 dimensions。</p>
     */
    public List<ResumeHistoryItemResponse> listResumeHistory(Long userId, Integer limit) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        int size = (limit == null || limit < 1) ? 20 : Math.min(limit, 50);
        List<ResumeOptimization> records = resumeOptimizationMapper.listDoneByUserId(userId, size);
        List<ResumeHistoryItemResponse> items = new ArrayList<>();
        if (records == null) {
            return items;
        }
        for (ResumeOptimization record : records) {
            ResumeHistoryItemResponse item = new ResumeHistoryItemResponse();
            item.setTaskId(record.getTaskId());
            item.setTargetJob(record.getTargetJob());
            item.setStatus(record.getStatus());
            item.setCreatedAt(record.getCreatedAt() == null ? null
                    : record.getCreatedAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
            String resultJson = record.getResultJson();
            if (resultJson != null && !resultJson.isBlank()) {
                try {
                    ResumeOptimizeResultResponse parsed =
                            objectMapper.readValue(resultJson, ResumeOptimizeResultResponse.class);
                    ResumeOptimizeResponse result = parsed.getResult();
                    if (result != null) {
                        item.setOverallScore(result.getOverallScore());
                        item.setSummary(result.getSummary());
                        item.setDimensions(result.getDimensions());
                    }
                } catch (Exception ex) {
                    log.warn("Failed to parse resume history result. taskId={}", record.getTaskId(), ex);
                }
            }
            item.setResumeName(resolveResumeNameForDisplay(record));
            items.add(item);
        }
        return items;
    }

    /**
     * 版本展示名：优先用用户命名；存量数据为空时按「目标岗位 + 创建日期」补一个可读名称，
     * 避免历史列表出现一排空白标题。
     */
    private String resolveResumeNameForDisplay(ResumeOptimization record) {
        String name = trimToNull(record.getResumeName());
        if (name != null) {
            return name;
        }
        String targetJob = trimToNull(record.getTargetJob());
        String dateText = record.getCreatedAt() == null ? ""
                : record.getCreatedAt().format(DateTimeFormatter.ofPattern("MM-dd"));
        if (targetJob != null) {
            return dateText.isEmpty() ? targetJob : targetJob + " · " + dateText;
        }
        return dateText.isEmpty() ? "未命名简历" : "简历 · " + dateText;
    }

    private String resolveResumeName(ResumeOptimizeRequest request, LocalDateTime now) {
        String name = request == null ? null : trimToNull(request.getResumeName());
        if (name != null) {
            return name.length() > 64 ? name.substring(0, 64) : name;
        }
        String targetJob = request == null ? null : trimToNull(request.getTargetJob());
        String dateText = now.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"));
        if (targetJob != null) {
            String generated = targetJob.length() > 40 ? targetJob.substring(0, 40) : targetJob;
            generated = generated + " · " + dateText;
            return generated.length() > 64 ? generated.substring(0, 64) : generated;
        }
        return "简历 · " + dateText;
    }

    private BigDecimal toBigDecimal(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return new BigDecimal(value.toString());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String serializeJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            throw new RuntimeException("JSON serialization failed", e);
        }
    }

    public QuotaInfoResponse getResumeQuota(Long userId) {
        String dailyKey = buildResumeDailyKey(userId);
        String usedStr = stringRedisTemplate.opsForValue().get(dailyKey);
        int used = 0;
        if (usedStr != null) {
            try {
                used = Integer.parseInt(usedStr);
            } catch (NumberFormatException ignored) {
            }
        }
        User user = userMapper.selectById(userId);
        int extraQuota = (user != null && user.getExtraResumeQuota() != null) ? user.getExtraResumeQuota() : 0;
        int baseRemaining = Math.max(0, RESUME_BASE_MAX_DAILY - Math.max(0, used));
        int totalRemaining = baseRemaining + Math.max(0, extraQuota);
        QuotaInfoResponse response = new QuotaInfoResponse();
        // 拆分口径（RS-03）：避免出现「剩余 10/5」这种越界比例
        response.setBaseRemaining(baseRemaining);
        response.setExtraRemaining(Math.max(0, extraQuota));
        response.setTotalRemaining(totalRemaining);
        response.setRemainingResumeOptimizations(totalRemaining);
        response.setMaxResumeOptimizations(RESUME_BASE_MAX_DAILY);
        return response;
    }

    public InterviewReportListResponse listReports(Long userId, Integer page, Integer size, String mode) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        int pageNum = ServiceUtils.pageOrDefault(page);
        int pageSize = ServiceUtils.pageSizeOrDefault(size);
        String normalizedMode = normalizeReportMode(mode);
        Integer difficulty = modeToDifficulty(normalizedMode);
        long total = interviewSessionMapper.countCompletedSessions(userId, normalizedMode, difficulty);
        int offset = (pageNum - 1) * pageSize;
        List<Map<String, Object>> rows = interviewSessionMapper.listCompletedSessions(userId, normalizedMode, difficulty, offset, pageSize);
        List<InterviewReportListResponse.ReportItem> items = new ArrayList<>();
        // 统计值按筛选条件全量聚合，与分页无关（IM-04）
        int scoredCount = 0;
        int avgScore = 0;
        int maxScore = 0;
        try {
            Map<String, Object> agg = interviewSessionMapper.aggregateScores(userId, normalizedMode, difficulty);
            if (agg != null) {
                Integer count = ServiceUtils.toIntegerOrNull(agg.get("scoredCount"));
                scoredCount = count == null ? 0 : count;
                BigDecimal avg = toBigDecimal(agg.get("avgScore"));
                BigDecimal max = toBigDecimal(agg.get("maxScore"));
                avgScore = avg == null ? 0 : avg.setScale(0, RoundingMode.HALF_UP).intValue();
                maxScore = max == null ? 0 : max.setScale(0, RoundingMode.HALF_UP).intValue();
            }
        } catch (Exception ex) {
            log.warn("Failed to aggregate report scores. userId={}", userId, ex);
        }
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                InterviewReportListResponse.ReportItem item = new InterviewReportListResponse.ReportItem();
                item.setSessionId(ServiceUtils.toLongOrNull(row.get("id")));
                item.setTitle(asString(row.get("title")));
                item.setMode(difficultyToModeString(ServiceUtils.toIntegerOrNull(row.get("difficulty"))));
                item.setStyle(focusToStyleString(ServiceUtils.toIntegerOrNull(row.get("focus"))));
                item.setTotalScore(extractTotalScore(asString(row.get("evaluation"))));
                item.setFinishedAt(asString(row.get("finished_at")));
                // T-17：轮次 / 覆盖率 / 专项标记（专项已在 SQL 层排除，这里只做标注）
                item.setTurnCount(ServiceUtils.toIntegerOrNull(row.get("answeredTurns")));
                item.setCoverageRate(extractCoverageRate(asString(row.get("evaluation"))));
                item.setIsRetrain(row.get("retrainFromSessionId") != null);
                item.setRetrainFromSessionId(ServiceUtils.toLongOrNull(row.get("retrainFromSessionId")));
                items.add(item);
            }
        }
        InterviewReportListResponse response = new InterviewReportListResponse();
        response.setList(items);
        response.setPage(pageNum);
        response.setSize(pageSize);
        response.setTotal(ServiceUtils.safeInt(total));
        response.setScoredCount(scoredCount);
        response.setAvgScore(avgScore);
        response.setMaxScore(maxScore);
        return response;
    }

    public EvaluateInterviewResponse getReportDetail(Long userId, Long sessionId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (sessionId == null || sessionId <= 0) {
            throw new BusinessException("参数错误：sessionId 非法");
        }
        Map<String, Object> row = interviewSessionMapper.selectSessionById(sessionId);
        if (row == null || row.isEmpty()) {
            throw new BusinessException(404, "面试记录不存在");
        }
        Long ownerId = ServiceUtils.toLongOrNull(row.get("user_id"));
        if (!userId.equals(ownerId)) {
            throw new BusinessException(403, "无权查看该面试记录");
        }
        String evaluationJson = asString(row.get("evaluation"));
        if (evaluationJson == null || evaluationJson.isBlank()) {
            throw new BusinessException(40401, "该面试尚未生成评估报告");
        }
        try {
            EvaluateInterviewResponse report = objectMapper.readValue(evaluationJson, EvaluateInterviewResponse.class);
            return report;
        } catch (Exception ex) {
            throw new BusinessException(500, "评估报告解析失败");
        }
    }

    public byte[] generateReportPdf(Long userId, Long sessionId) {
        if (userId == null) throw new BusinessException(401, "未登录");
        if (sessionId == null || sessionId <= 0) throw new BusinessException("参数错误：sessionId 非法");

        Map<String, Object> row = interviewSessionMapper.selectSessionById(sessionId);
        if (row == null || row.isEmpty()) throw new BusinessException(404, "面试记录不存在");
        Long ownerId = ServiceUtils.toLongOrNull(row.get("user_id"));
        if (!userId.equals(ownerId)) throw new BusinessException(403, "无权查看该面试记录");
        String title = asString(row.get("title"));
        if (title == null || title.isBlank()) title = "面试报告";
        String mode = difficultyToModeString(ServiceUtils.toIntegerOrNull(row.get("difficulty")));
        String style = focusToStyleString(ServiceUtils.toIntegerOrNull(row.get("focus")));
        String date = asString(row.get("started_at"));
        if (date != null && date.contains("T")) {
            date = date.substring(0, date.indexOf('T'));
        }

        String evaluationJson = asString(row.get("evaluation"));
        EvaluateInterviewResponse ev = null;
        if (evaluationJson != null && !evaluationJson.isBlank()) {
            try {
                ev = objectMapper.readValue(evaluationJson, EvaluateInterviewResponse.class);
            } catch (Exception ex) {
                log.warn("Failed to parse evaluation JSON for PDF. sessionId={}", sessionId);
            }
        }

        List<InterviewSessionMessageResponse> allMessages = getSessionMessages(userId, sessionId, null, 100);
        return renderPdf(title, ev, allMessages, mode, style, date);
    }

    // ══════════════════════════════════════════════════════════════
    //  PDF Report Generation — Plain Text Layout
    // ══════════════════════════════════════════════════════════════

    private static final float M = 52;            // page margin
    private static final float PW = PDRectangle.A4.getWidth();   // 595
    private static final float PH = PDRectangle.A4.getHeight();  // 842
    private static final float CW = PW - 2 * M;                  // content width ~491

    // color palette (minimal)
    private static final int C_DARK   = 0x1e293b;
    private static final int C_GRAY   = 0x64748b;
    private static final int C_LIGHT  = 0x94a3b8;
    private static final int C_BLUE   = 0x2563eb;
    private static final int C_GREEN  = 0x059669;
    private static final int C_AMBER  = 0xd97706;
    private static final int C_RED    = 0xdc2626;
    private static final int C_PURPLE = 0x7c3aed;

    private byte[] renderPdf(String title, EvaluateInterviewResponse ev,
                              List<InterviewSessionMessageResponse> messages,
                              String mode, String style, String date) {
        try (PDDocument doc = new PDDocument();
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {

            PDType0Font f = loadChineseFont(doc);
            PDType0Font fb = loadChineseBoldFont(doc);
            if (fb == null) fb = f; // 回退到普通字体
            if (f == null) throw new BusinessException(500, "PDF 字体加载失败");

            float y = PH - M;
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDPageContentStream cs = new PDPageContentStream(doc, page);
            final int[] pageNum = {1};

            // 标题（加粗）
            y = drawCentered(cs, fb, 20, "面试评估报告", y, C_DARK);
            y -= 16;

            // 元信息
            String modeLabel = "ALGORITHM".equalsIgnoreCase(mode) ? "算法面试" : "综合面试";
            String styleLabel = "PRESSURE".equalsIgnoreCase(style) ? "压力式" : "引导式";
            String meta = title + " | " + modeLabel + " · " + styleLabel;
            if (date != null && !date.isBlank()) meta += " | " + date;
            y = drawCentered(cs, f, 9, meta, y, C_GRAY);
            y -= 20;

            // 分数
            if (ev != null && ev.getTotalScore() != null) {
                int sc = ev.getTotalScore();
                String label = scoreLabel(sc);
                y = drawCentered(cs, fb, 18, sc + " / 100  (" + label + ")", y, scoreColor(sc));
                y -= 20;

                // 总结
                String summary = nn(ev.getSummary());
                if (!summary.isBlank()) {
                    for (String line : wrapLines(summary, (int)CW, f, 10f)) {
                        if (y < 60) { cs = newPage(cs, doc, page, pageNum); y = PH - M; }
                        drawTextAbs(cs, f, 10, line, M, y, C_GRAY);
                        y -= 14;
                    }
                }
                y -= 14;

                // 维度
                if (ev.getDimensions() != null && !ev.getDimensions().isEmpty()) {
                    drawTextAbs(cs, f, 10, "各维度得分", M, y, C_DARK);
                    y -= 14;

                    for (EvaluateInterviewResponse.DimensionScore d : ev.getDimensions()) {
                        if (y < 60) { cs = newPage(cs, doc, page, pageNum); y = PH - M; }
                        Integer dmax = d.getMaxScore();
                        String dName = d.getName() != null ? d.getName() : "";
                        int pct = dmax != null && dmax > 0 ? d.getScore() * 100 / dmax : 0;
                        drawTextAbs(cs, f, 10, dName + "  " + d.getScore() + "/" + (dmax != null ? dmax : "—"), M, y, barColor(pct));
                        y -= 12;
                        String cmt = d.getComment() != null ? d.getComment() : "";
                        if (!cmt.isBlank()) {
                            for (String cl : wrapLines(cmt, (int)CW, f, 8f)) {
                                if (y < 60) { cs = newPage(cs, doc, page, pageNum); y = PH - M; }
                                drawTextAbs(cs, f, 8, cl, M, y, C_GRAY);
                                y -= 10;
                            }
                        }
                        y -= 6;
                    }
                    y -= 6;
                }

                // 评估区块
                y = printSection(cs, f, y, doc, page, pageNum, "总体评价", nn(ev.getSummary()));
                y = printSection(cs, f, y, doc, page, pageNum, "亮点", ev.getHighlights());
                y = printSection(cs, f, y, doc, page, pageNum, "改进方向", ev.getImprovements());
                y = printSection(cs, f, y, doc, page, pageNum, "学习建议", ev.getSuggestion());
                y = printSection(cs, f, y, doc, page, pageNum, "简历优化建议", ev.getResumeAdvice());
            }

            // 对话记录
            if (messages != null && !messages.isEmpty()) {
                if (y < 60) { cs = newPage(cs, doc, page, pageNum); y = PH - M; }
                y -= 6;
                drawTextAbs(cs, f, 11, "面试对话记录", M, y, C_DARK);
                y -= 14;

                for (InterviewSessionMessageResponse msg : messages) {
                    if ("system".equalsIgnoreCase(msg.getRole())) continue;
                    String content = msg.getContent();
                    if (content == null || content.isBlank()) continue;

                    boolean isUser = "user".equalsIgnoreCase(msg.getRole());
                    String role = isUser ? "候选人" : "AI 面试官";

                    if (y < 60) { cs = newPage(cs, doc, page, pageNum); y = PH - M; }
                    drawTextAbs(cs, f, 9, role + " · 第" + msg.getTurnNo() + "轮", M, y, isUser ? C_BLUE : C_PURPLE);
                    y -= 12;

                    for (String line : wrapLines(content, (int)CW, f, 9f)) {
                        if (y < 60) { cs = newPage(cs, doc, page, pageNum); y = PH - M; }
                        drawTextAbs(cs, f, 9, line, M, y, C_DARK);
                        y -= 12;
                    }
                    y -= 8;
                }
            }

            // 页码
            drawTextAbs(cs, f, 8, "- " + pageNum[0] + " -", PW / 2 - 12, 30, C_LIGHT);

            cs.close();
            doc.save(baos);
            return baos.toByteArray();
        } catch (IOException e) {
            log.error("PDF generation failed. title={}", title, e);
            throw new BusinessException(500, "PDF 生成失败");
        }
    }

    private PDPageContentStream newPage(PDPageContentStream cs, PDDocument doc, PDPage page, int[] pageNum) throws IOException {
        cs.close();
        page = new PDPage(PDRectangle.A4);
        doc.addPage(page);
        pageNum[0]++;
        return new PDPageContentStream(doc, page);
    }

    private float printSection(PDPageContentStream cs, PDType0Font f, float y,
                               PDDocument doc, PDPage page, int[] pageNum,
                               String title, String content) throws IOException {
        if (content == null || content.isBlank()) return y;
        if (y < 60) { cs = newPage(cs, doc, page, pageNum); y = PH - M; }
        drawTextAbs(cs, f, 10, title, M, y, C_DARK);
        y -= 12;
        for (String line : wrapLines(content, (int)CW, f, 9f)) {
            if (y < 60) { cs = newPage(cs, doc, page, pageNum); y = PH - M; }
            drawTextAbs(cs, f, 9, line, M, y, C_GRAY);
            y -= 12;
        }
        y -= 8;
        return y;
    }

    // ═══════ drawing primitives ═══════

    private float drawTextAbs(PDPageContentStream cs, PDType0Font f, float size,
                              String text, float x, float y, int color) throws IOException {
        cs.beginText();
        cs.setFont(f, size);
        cs.setNonStrokingColor(cf(color >> 16), cf(color >> 8), cf(color));
        cs.newLineAtOffset(x, y);
        cs.showText(text != null ? text : "");
        cs.endText();
        return y; // absolute — caller manages spacing
    }

    private float drawCentered(PDPageContentStream cs, PDType0Font f, float size,
                               String text, float y, int color) throws IOException {
        float tw = stringWidth(f, size, text);
        return drawTextAbs(cs, f, size, text, (PW - tw) / 2, y, color);
    }

    private float stringWidth(PDType0Font f, float size, String text) throws IOException {
        return f.getStringWidth(text != null ? text : "") / 1000f * size;
    }

    // ═══════ page / text helpers ═══════

    private PDPage newPage(PDDocument doc) {
        PDPage p = new PDPage(PDRectangle.A4);
        doc.addPage(p);
        return p;
    }
    private PDPageContentStream newStream(PDDocument doc, PDPage page) throws IOException {
        return new PDPageContentStream(doc, page);
    }

    private List<String> wrapLines(String text, int maxWidthPt, PDType0Font f, float fontSize) {
        List<String> result = new ArrayList<>();
        if (text == null || text.isEmpty()) return result;
        StringBuilder line = new StringBuilder();
        float currentWidth = 0;
        for (char c : text.toCharArray()) {
            if (c == '\n') {
                result.add(line.toString());
                line.setLength(0);
                currentWidth = 0;
                continue;
            }
            line.append(c);
            try {
                currentWidth += f.getStringWidth(String.valueOf(c)) / 1000f * fontSize;
            } catch (IOException e) {
                currentWidth += fontSize; // fallback
            }
            if (currentWidth >= maxWidthPt) {
                result.add(line.toString());
                line.setLength(0);
                currentWidth = 0;
            }
        }
        if (line.length() > 0) result.add(line.toString());
        return result;
    }

    private String truncate(String s, int max) {
        if (s == null || s.length() <= max) return s;
        return s.substring(0, max) + "…";
    }

    private String nn(String s) { return s == null ? "" : s; }

    // ═══════ font loading ═══════

    private PDType0Font loadChineseFont(PDDocument doc) {
        String[] paths = {
            "C:/Windows/Fonts/simhei.ttf",
            "C:/Windows/Fonts/msyh.ttc",
            "C:/Windows/Fonts/simsun.ttc",
            "/System/Library/Fonts/PingFang.ttc",
            "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc",
            "/usr/share/fonts/truetype/droid/DroidSansFallbackFull.ttf",
            "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
        };
        for (String p : paths) {
            java.io.File file = new java.io.File(p);
            log.info("Checking font file: {} exists={}", p, file.exists());
            if (file.exists()) {
                try {
                    org.apache.fontbox.ttf.TrueTypeFont ttf = new org.apache.fontbox.ttf.TTFParser().parse(file);
                    PDType0Font font = PDType0Font.load(doc, ttf, false);
                    log.info("Successfully loaded font: {}", p);
                    return font;
                } catch (IOException e) {
                    log.warn("Failed to load font {}: {}", p, e.getMessage());
                }
            }
        }
        return null;
    }

    private PDType0Font loadChineseBoldFont(PDDocument doc) {
        String[] paths = {
            "C:/Windows/Fonts/msyhbd.ttc",
            "C:/Windows/Fonts/simhei.ttf",
            "/System/Library/Fonts/STHeiti Light.ttc",
            "/usr/share/fonts/truetype/wqy/wqy-microhei.ttc",
            "/usr/share/fonts/truetype/noto/NotoSansCJK-Bold.ttc",
        };
        for (String p : paths) {
            java.io.File file = new java.io.File(p);
            if (file.exists()) {
                try {
                    org.apache.fontbox.ttf.TrueTypeFont ttf = new org.apache.fontbox.ttf.TTFParser().parse(file);
                    return PDType0Font.load(doc, ttf, false);
                } catch (IOException e) {
                    log.warn("Failed to load bold font {}: {}", p, e.getMessage());
                }
            }
        }
        return null;
    }

    // ═══════ color helpers ═══════

    private static float cf(int c) { return (c & 0xff) / 255.0f; }

    private void setFill(PDPageContentStream cs, int hex) throws IOException {
        cs.setNonStrokingColor(cf(hex >> 16), cf(hex >> 8), cf(hex));
    }
    private void setStroke(PDPageContentStream cs, int hex) throws IOException {
        cs.setStrokingColor(cf(hex >> 16), cf(hex >> 8), cf(hex));
    }

    private int scoreColor(int s) {
        if (s >= 90) return 0x059669;
        if (s >= 75) return 0x2563eb;
        if (s >= 60) return 0xd97706;
        return 0xdc2626;
    }
    private String scoreLabel(int s) {
        if (s >= 90) return "优秀";
        if (s >= 75) return "良好";
        if (s >= 60) return "一般";
        return "需努力";
    }
    private int barColor(int pct) {
        if (pct >= 75) return 0x059669;
        if (pct >= 50) return 0xd97706;
        return 0xdc2626;
    }

    private String normalizeReportMode(String mode) {
        if (mode == null || mode.isBlank()) {
            return null;
        }
        String value = mode.trim().toUpperCase(Locale.ROOT);
        if (!"COMPREHENSIVE".equals(value) && !"ALGORITHM".equals(value)) {
            throw new BusinessException("参数错误：mode 仅支持 COMPREHENSIVE/ALGORITHM");
        }
        return value;
    }

    private Integer modeToDifficulty(String mode) {
        if ("ALGORITHM".equals(mode)) {
            return 2;
        }
        if ("COMPREHENSIVE".equals(mode)) {
            return 1;
        }
        return null;
    }

    private String difficultyToModeString(Integer difficulty) {
        if (difficulty == null) {
            return "COMPREHENSIVE";
        }
        return difficulty == 2 ? "ALGORITHM" : "COMPREHENSIVE";
    }

    private String focusToStyleString(Integer focus) {
        if (focus == null) {
            return "GUIDED";
        }
        return focus == 2 ? "PRESSURE" : "GUIDED";
    }

    private Integer extractTotalScore(String evaluationJson) {
        if (evaluationJson == null || evaluationJson.isBlank()) {
            return null;
        }
        try {
            EvaluateInterviewResponse eval = objectMapper.readValue(evaluationJson, EvaluateInterviewResponse.class);
            return eval == null ? null : eval.getTotalScore();
        } catch (Exception ex) {
            return null;
        }
    }

    public SseEmitter streamSession(Long userId, Long sessionId, String streamId, Long messageId) {
        getSessionDataWithPermissionCheck(userId, sessionId);
        String normalizedStreamId = trimToNull(streamId);
        if (normalizedStreamId != null) {
            return streamSingleMessageByStreamId(sessionId, normalizedStreamId);
        }
        Map<String, Object> streamTarget = messageId == null
                ? getLatestStreamMessage(sessionId)
                : getStreamMessageById(sessionId, messageId);
        String content = streamTarget.get("content").toString();
        SseEmitter emitter = new SseEmitter(30000L);
        String systemPrompt = "你是输出通道。请逐字输出用户提供的文本，不要改写，不要添加任何额外说明。";
        String userPrompt = "请逐字输出以下文本：\n" + content;
        AtomicBoolean completed = new AtomicBoolean(false);
        Disposable disposable = deepSeekService.streamRawCompletion(systemPrompt, userPrompt, 0D).subscribe(data -> {
            try {
                if (completed.get()) {
                    return;
                }
                emitter.send(SseEmitter.event().data(data));
                if ("[DONE]".equals(data)) {
                    completed.set(true);
                    emitter.complete();
                }
            } catch (Exception ex) {
                if (completed.compareAndSet(false, true)) {
                    emitter.completeWithError(ex);
                }
            }
        }, ex -> {
            if (completed.compareAndSet(false, true)) {
                emitter.completeWithError(ex);
            }
        }, () -> {
            if (completed.compareAndSet(false, true)) {
                try {
                    emitter.send(SseEmitter.event().data("[DONE]"));
                } catch (Exception ignored) {
                }
                emitter.complete();
            }
        });
        emitter.onCompletion(() -> {
            if (!completed.get()) {
                disposable.dispose();
            }
        });
        emitter.onError(ex -> {
            if (!completed.get()) {
                disposable.dispose();
            }
        });
        emitter.onTimeout(() -> {
            if (!completed.get()) {
                disposable.dispose();
            }
        });
        return emitter;
    }

    private SseEmitter streamSingleMessageByStreamId(Long sessionId, String streamId) {
        Map<String, Object> streamData = getStreamDataById(sessionId, streamId);
        Long targetMessageId = parseLong(streamData.get("targetMessageId"));
        if (targetMessageId == null || targetMessageId <= 0) {
            throw new BusinessException(404, "流目标消息不存在");
        }
        Map<Object, Object> messageData = stringRedisTemplate.opsForHash().entries(buildSessionMessageKey(sessionId, targetMessageId));
        if (messageData == null || messageData.isEmpty()) {
            throw new BusinessException(404, "消息不存在");
        }
        String content = defaultString(asString(messageData.get("content")), "");
        Integer turnNo = parseInteger(messageData.get("turnNo"));
        Boolean finished = parseBoolean(streamData.get("finished"));
        SseEmitter emitter = new SseEmitter(30000L);
        emitter.onTimeout(() -> {
            try {
                emitter.send(SseEmitter.event()
                        .name("error")
                        .data(buildErrorEventData(targetMessageId, "MODEL_TIMEOUT", "模型响应超时，已回退到兜底文案")));
            } catch (Exception ignored) {
            }
            emitter.complete();
        });
        try {
            ASYNC_EXECUTOR.execute(() -> {
                try {
                    emitter.send(SseEmitter.event()
                            .name("message_start")
                            .data(buildMessageStartEventData(targetMessageId, turnNo)));
                    for (String chunk : splitMarkdownContent(content)) {
                        emitter.send(SseEmitter.event()
                                .name("delta")
                                .data(buildDeltaEventData(targetMessageId, chunk)));
                        Thread.sleep(35L);
                    }
                    emitter.send(SseEmitter.event()
                            .name("message_done")
                            .data(buildMessageDoneEventData(targetMessageId)));
                    emitter.send(SseEmitter.event()
                            .name("done")
                            .data(buildDoneEventData(streamId, Boolean.TRUE.equals(finished))));
                    emitter.complete();
                } catch (Exception ex) {
                    if (ex instanceof InterruptedException) {
                        Thread.currentThread().interrupt();
                    }
                    try {
                        emitter.send(SseEmitter.event()
                                .name("error")
                                .data(buildErrorEventData(targetMessageId, resolveStreamErrorCode(ex), resolveStreamErrorMessage(ex))));
                    } catch (Exception ignored) {
                    }
                    emitter.completeWithError(ex);
                }
            });
        } catch (RejectedExecutionException ex) {
            log.warn("SSE fallback rejected (pool full), sessionId={}", sessionId);
            try {
                emitter.send(SseEmitter.event()
                        .name("error")
                        .data(buildErrorEventData(targetMessageId, "SERVER_BUSY", "服务器繁忙，请稍后重试")));
            } catch (Exception ignored) {
            }
            emitter.complete();
        }
        return emitter;
    }

    private String extractDeltaContent(String rawLine) {
        if (rawLine == null || rawLine.isBlank() || "[DONE]".equals(rawLine)) {
            return null;
        }
        try {
            Map<String, Object> map = objectMapper.readValue(rawLine, new TypeReference<Map<String, Object>>() {});
            Object choicesObj = map.get("choices");
            if (!(choicesObj instanceof List<?> choices) || choices.isEmpty()) {
                return null;
            }
            Object firstChoice = choices.get(0);
            if (!(firstChoice instanceof Map<?, ?> choice)) {
                return null;
            }
            Object deltaObj = choice.get("delta");
            if (!(deltaObj instanceof Map<?, ?> delta)) {
                return null;
            }
            Object contentObj = delta.get("content");
            if (contentObj != null && !contentObj.toString().isEmpty()) {
                return contentObj.toString();
            }
            // Never fall back to reasoning_content — it contains the model's
            // internal chain-of-thought and would leak into the interview chat.
            return null;
        } catch (Exception ignored) {
            return null;
        }
    }

    record TurnOutcome(String content, String reviewType, String coverage, String nextAbility) {}

    TurnOutcome parseTurnOutcome(String raw) {
        if (raw == null) return new TurnOutcome(null, null, "NONE", null);
        int marker = raw.indexOf("<!-- IM_META:");
        if (marker < 0) return new TurnOutcome(raw, null, "NONE", null);
        String content = raw.substring(0, marker).trim();
        int end = raw.indexOf("-->", marker);
        if (end < 0) return new TurnOutcome(content, null, "NONE", null);
        try {
            Map<String, Object> meta = objectMapper.readValue(raw.substring(marker + "<!-- IM_META:".length(), end).trim(),
                    new TypeReference<Map<String, Object>>() {});
            String review = normalizeReviewType(asString(meta.get("reviewType")));
            return new TurnOutcome(content, review, normalizeCoverage(asString(meta.get("coverage")), review),
                    trimToNull(asString(meta.get("nextAbility"))));
        } catch (Exception ex) { return new TurnOutcome(content, null, "NONE", null); }
    }

    private String normalizeCoverage(String coverage, String review) {
        String value = coverage == null ? "" : coverage.trim().toUpperCase(Locale.ROOT);
        if (List.of("COMPLETE", "PARTIAL", "NONE").contains(value)) return value;
        return "POSITIVE".equals(review) ? "COMPLETE" : review == null ? "NONE" : "PARTIAL";
    }

    private String selectNextAbility(Map<Object, Object> data, int answeredTurn) {
        InterviewTurnPolicy policy = resolveTurnPolicy(data);
        if (policy.isRetrain()) return policy.getTurnPlan().goalOf(1).getAbility();
        InterviewTurnPlan.TurnGoal current = policy.getTurnPlan().goalOf(answeredTurn);
        String currentAbility = current == null ? null : current.getAbility();
        List<CoveragePlanItem> items = parseCoveragePlan(data.get("coveragePlan"));
        for (CoveragePlanItem item : items) {
            if (!Boolean.TRUE.equals(item.getCovered()) && !java.util.Objects.equals(currentAbility, item.getAbility()))
                return item.getAbility();
        }
        for (CoveragePlanItem item : items) if (!Boolean.TRUE.equals(item.getCovered())) return item.getAbility();
        return null;
    }

    private String bindNextAbility(Long sessionId, Map<Object, Object> data, int answeredTurn,
                                   String requested, String coverage, String generated) {
        InterviewTurnPolicy policy = resolveTurnPolicy(data);
        if (policy.isRetrain() || !isCoverageDrivenEnabled(data) || policy.isTurnLimitReached(answeredTurn)) return generated;
        String selected = selectNextAbility(data, answeredTurn);
        InterviewTurnPlan.TurnGoal current = policy.getTurnPlan().goalOf(answeredTurn);
        InterviewTurnPlan.TurnGoal previous = policy.getTurnPlan().goalOf(answeredTurn - 1);
        boolean valid = false;
        for (CoveragePlanItem item : parseCoveragePlan(data.get("coveragePlan"))) {
            if (requested == null || !requested.equals(item.getAbility()) || Boolean.TRUE.equals(item.getCovered())) continue;
            boolean same = current != null && requested.equals(current.getAbility());
            boolean repeated = same && previous != null && requested.equals(previous.getAbility());
            valid = !same || ("PARTIAL".equals(coverage) && !repeated);
            if (valid) selected = requested;
        }
        if (selected == null) return generated;
        Map<String, String> patch = Map.of("turnAbility:" + (answeredTurn + 1), selected);
        writeSessionPatch(sessionId, patch);
        data.putAll(patch);
        // Invalid/legacy metadata may not silently bind an unrelated generated question.
        if (!valid) {
            String next = "请结合你自己的项目，说明「" + selected + "」的实现方式、依据及适用边界。";
            int heading = generated == null ? -1 : generated.indexOf("### 下一问");
            return heading >= 0 ? generated.substring(0, heading) + "### 下一问\n" + next : next;
        }
        return generated;
    }

    private int plannedAbilityCount(Map<Object, Object> data) {
        return (int) parseCoveragePlan(data.get("coveragePlan")).stream().filter(item -> item.getAbility() != null)
                .map(CoveragePlanItem::getAbility).distinct().count();
    }

    private int defaultTurn(Map<Object, Object> data) {
        Integer value = parseInteger(data.get("currentTurn"));
        return value == null ? 1 : value;
    }

    String buildNextTurnInstructions(Map<Object, Object> data, int answeredTurn) {
        InterviewTurnPolicy policy = resolveTurnPolicy(data);
        StringBuilder instruction = new StringBuilder(resolveScene(data).describe());
        instruction.append("\n轮次由服务端控制，上限 ").append(policy.getTurnLimit()).append(" 轮；禁止自行提前结束。");
        instruction.append("\n当前作答目标：").append(buildTurnGoalBrief(policy, answeredTurn));
        if (policy.isTurnLimitReached(answeredTurn)) {
            instruction.append("\n已达本场上限。只给本轮点评和面试总结，不再提新问题。");
        } else {
            instruction.append("\n优先下一问能力：").append(selectNextAbility(data, answeredTurn));
            instruction.append("；下一轮角度：").append(InterviewTurnPlan.angleLabel(switch (answeredTurn % 3) {
                case 1 -> InterviewTurnPlan.ANGLE_EXECUTION; case 2 -> InterviewTurnPlan.ANGLE_TRADEOFF;
                default -> InterviewTurnPlan.ANGLE_PRINCIPLE;
            }));
            instruction.append("\n可选能力清单：").append(serializeJson(parseCoveragePlan(data.get("coveragePlan"))));
            instruction.append("\n本轮为PARTIAL时允许对当前能力换角度追问一次，已连续两轮相同则必须换项；nextAbility必须与实际下一问一致。");
        }
        InterviewBrief brief = parseBrief(data.get(FIELD_BRIEF));
        if (brief != null && brief.getAnswers() != null) {
            instruction.append("\n候选人已确认的事实：").append(serializeJson(brief.getAnswers()));
        }
        if (policy.isRetrain()) instruction.append("\n专项下一问目标：").append(buildTurnGoalBrief(policy, answeredTurn + 1));
        return instruction.toString();
    }

    private String buildStreamingSystemPrompt(String mode, boolean pressure) {
        return "你是主持模拟面试的技术面试官。以第一人称直接对候选人说话，不输出思考过程。"
                + ("ALGORITHM".equals(mode) ? "本场关注算法思路、复杂度与边界。" : "本场围绕岗位、项目和工程能力。")
                + (pressure ? "风格严谨直接，要求可验证的证据和取舍。" : "风格专业平和，帮助候选人表达清楚。")
                + "题目能力与角度只遵循服务端轮次指令，不固定为6轮或5步，不自行宣布提前结束。"
                + "正文只使用以下两个Markdown标题：\n### 回答点评\n"
                + "依据本轮原话评价，包含点评结论、参考思路、具体改进建议。\n### 下一问\n"
                + "严格针对指定能力与角度，只问一个问题。服务端要求收尾时用 ### 面试总结 代替下一问。";
    }

    private String buildStreamingUserPrompt(String jobTitle, String mode, String style,
                                            Integer turnNo, Integer algoStep, int totalAlgoSteps,
                                            String stepsText, String jdText, String resumeContext,
                                            String answerContent, String conversationHistory) {
        boolean isAlgo = "ALGORITHM".equals(mode);
        StringBuilder sb = new StringBuilder();
        sb.append("岗位：").append(safe(jobTitle))
                .append("\n模式：").append(safe(mode))
                .append("\n风格：").append(safe(style))
                .append("\n当前轮次：").append(turnNo);
        if (isAlgo) {
            sb.append("\n算法步骤：").append(algoStep).append("/").append(totalAlgoSteps)
                    .append("\n算法步骤定义：").append(stepsText);
        }
        sb.append("\nJD：").append(safe(jdText))
                .append("\n简历摘要：").append(safe(resumeContext))
                .append("\n对话历史（用于理解上下文）：\n").append(safe(conversationHistory))
                .append("\n候选人本轮回答：").append(safe(answerContent));
        if (isAlgo) {
            sb.append("\n请按格式输出完整的点评、参考答案、改进建议和下一问。"
                    + "\n注意：下一问必须严格对应算法步骤 ").append(algoStep).append(" 的定义。");
            if ("PRESSURE".equalsIgnoreCase(style)) {
                sb.append("\n当前为压力面：点评语气要尖锐直接，不允许模糊表扬，追问必须具有挑战性。");
            } else {
                sb.append("\n当前为引导面：点评语气专业温和，追问重在循序渐进帮助候选人补齐不足。");
            }
            sb.append("\n注意：不要用 JSON 格式，直接输出 Markdown 内容。");
        } else {
            sb.append("\n请按格式输出完整的点评、参考答案、改进建议和下一问。"
                    + "\n注意：下一问必须是综合能力方向的追问，不要切换到纯算法题。");
            if ("PRESSURE".equalsIgnoreCase(style)) {
                sb.append("\n当前为压力面：点评语气要尖锐直接，不允许模糊表扬，追问必须具有挑战性。");
            } else {
                sb.append("\n当前为引导面：点评语气专业温和，追问重在循序渐进帮助候选人补齐不足。");
            }
            sb.append("\n注意：不要用 JSON 格式，直接输出 Markdown 内容。");
        }
        return sb.toString();
    }

    private boolean isSessionFinished(Long sessionId) {
        Object statusObj = stringRedisTemplate.opsForHash().get(SESSION_KEY_PREFIX + sessionId, "status");
        return "FINISHED".equals(asString(statusObj));
    }

    private void finishStreamedMessage(SseEmitter emitter, Long sessionId, Map<Object, Object> sessionData,
                                       String fullContent, Integer nextTurnNo, Integer nextAlgoStep,
                                       boolean isAlgoMode, List<String> algoFlowSteps, String nowText,
                                       String mode, Integer currentTurnNo, String answerContent, String requestId) {
        TurnOutcome outcome = parseTurnOutcome(fullContent);
        String content = trimToNull(outcome.content());
        boolean degraded = content == null || content.length() < 20;
        String reviewType = applyReviewTypeCap(sessionId, currentTurnNo, outcome.reviewType());
        String coverageResult = degraded ? "NONE" : outcome.coverage();
        markCoverageProgress(sessionId, sessionData, currentTurnNo, resolveTurnPolicy(sessionData), reviewType, coverageResult);
        InterviewTurnPolicy turnPolicy = resolveTurnPolicy(sessionData);
        boolean isFinished = turnPolicy.shouldFinish(currentTurnNo, resolveCoveredCount(sessionData),
                plannedAbilityCount(sessionData));
        if (degraded) content = buildAssistantMarkdownContent(buildDegradedReviewContent(currentTurnNo),
                buildFollowupContent(mode, asString(sessionData.get("style")), nextTurnNo, nextAlgoStep, isFinished, algoFlowSteps), isFinished);
        if (!isFinished) content = bindNextAbility(sessionId, sessionData, currentTurnNo,
                outcome.nextAbility(), coverageResult, content);
        if (isFinished && content != null) {
            // 防御性清理：如果 AI 仍然输出了下一问，截断并替换为结束语
            content = content.replaceAll("\\n*(?:【下一问】|### 下一问)[\\s\\S]*$", "");
            if (!content.contains("面试已完成") && !content.contains("面试总结")) {
                content = content + "\n\n本场模拟面试已完成。";
            }
        }
        Long assistantMessageId = nextMessageId();
        persistMessage(sessionId, assistantMessageId, "assistant", "ASSISTANT", nextTurnNo, content,
                null, reviewType, false, nowText, degraded);
        if (!degraded && reviewType == null) {
            scheduleReviewTypeClassification(sessionId, assistantMessageId, answerContent, content, currentTurnNo);
        }
        if (isFinished) {
            // T-13：主体问答结束后先进入反问环节，反问结束（或跳过）才收尾
            enterReverseQaPhase(sessionId, sessionData, nowText, mode);
        } else if (!isSessionFinished(sessionId)) {
            updateSessionProgress(sessionId, nextTurnNo, nextAlgoStep, false, nowText, mode);
        }
        deleteTurnLock(sessionId, currentTurnNo);
        rememberRequestId(sessionId, currentTurnNo, requestId);
        try {
            Map<String, Object> doneData = new HashMap<>();
            doneData.put("messageId", assistantMessageId);
            doneData.put("turnNo", nextTurnNo);
            doneData.put("content", content);
            doneData.put(FIELD_REVIEW_CONTENT, extractReviewContent("assistant", content));
            doneData.put("isFinished", isFinished);
            doneData.put("reviewType", reviewType);
            doneData.put("degraded", degraded);
            // T-13：主体问答结束即进入反问阶段，前端据此切换界面
            doneData.put("interviewPhase", isFinished
                    ? InterviewPhase.REVERSE_QA.name() : InterviewPhase.QA.name());
            if (isAlgoMode) {
                Map<String, Object> flow = new HashMap<>();
                flow.put("enabled", true);
                flow.put("steps", algoFlowSteps);
                flow.put("currentStep", nextAlgoStep);
                doneData.put("algoFlow", flow);
            }
            emitter.send(SseEmitter.event().name("done").data(doneData));
        } catch (Exception ex) {
            log.warn("Failed to send done SSE event. sessionId={}", sessionId, ex);
        }
        emitter.complete();
    }

    private void handleStreamError(SseEmitter emitter, Long sessionId, Map<Object, Object> sessionData,
                                   String partialContent, Integer currentTurnNo, Integer algoStep,
                                   String mode, List<String> algoFlowSteps, String nowText,
                                   String answerContent, Throwable error, String requestId) {
        log.warn("DeepSeek streaming failed, falling back to template. sessionId={}, turnNo={}, errorClass={}, message={}",
                sessionId, currentTurnNo, error.getClass().getName(), error.getMessage(), error);
        // 降级路径不输出任何质量结论：标签保持「未评定」，文案为中性提示。
        String reviewType = null;
        Integer nextTurnNo = currentTurnNo + 1;
        boolean degraded = trimToNull(parseTurnOutcome(partialContent).content()) == null;
        String content;
        if (!degraded) {
            content = partialContent;
        } else {
            String errorHint = extractDeepSeekErrorHint(error);
            content = buildAssistantMarkdownContent(
                    buildDegradedReviewContent(currentTurnNo),
                    buildFollowupContent(mode, asString(sessionData.get("style")), nextTurnNo, algoStep, false, algoFlowSteps),
                    false);
            if (errorHint != null) {
                content = "> 提示：" + errorHint + "\n\n" + content;
            }
        }
        boolean isAlgoMode = "ALGORITHM".equals(mode);
        Long assistantMessageId = nextMessageId();
        persistMessage(sessionId, assistantMessageId, "assistant", "ASSISTANT", nextTurnNo, content,
                null, reviewType, false, nowText, degraded);
        if (!isSessionFinished(sessionId)) {
            updateSessionProgress(sessionId, nextTurnNo, algoStep, false, nowText, mode);
        }
        deleteTurnLock(sessionId, currentTurnNo);
        rememberRequestId(sessionId, currentTurnNo, requestId);
        try {
            Map<String, Object> doneData = new HashMap<>();
            doneData.put("messageId", assistantMessageId);
            doneData.put("turnNo", nextTurnNo);
            doneData.put("content", content);
            doneData.put(FIELD_REVIEW_CONTENT, extractReviewContent("assistant", content));
            doneData.put("isFinished", false);
            doneData.put("reviewType", reviewType);
            doneData.put("degraded", degraded);
            if (isAlgoMode) {
                Map<String, Object> flow = new HashMap<>();
                flow.put("enabled", true);
                flow.put("steps", algoFlowSteps);
                flow.put("currentStep", algoStep);
                doneData.put("algoFlow", flow);
            }
            emitter.send(SseEmitter.event().name("done").data(doneData));
        } catch (Exception ex) {
            log.warn("Failed to send error done SSE event. sessionId={}", sessionId, ex);
        }
        emitter.complete();
    }

    private void handleStreamTimeout(SseEmitter emitter, Long sessionId, Map<Object, Object> sessionData,
                                     String partialContent, Integer currentTurnNo, Integer algoStep,
                                     String mode, List<String> algoFlowSteps, String nowText,
                                     String answerContent, String requestId) {
        log.warn("DeepSeek streaming timeout. sessionId={}, turnNo={}", sessionId, currentTurnNo);
        String reviewType = null;
        Integer nextTurnNo = currentTurnNo + 1;
        boolean degraded = trimToNull(parseTurnOutcome(partialContent).content()) == null;
        String content;
        if (!degraded) {
            content = partialContent + "\n\n（AI 输出中断，以上为部分内容）";
        } else {
            content = buildAssistantMarkdownContent(
                    buildDegradedReviewContent(currentTurnNo),
                    buildFollowupContent(mode, asString(sessionData.get("style")), nextTurnNo, algoStep, false, algoFlowSteps),
                    false);
        }
        boolean isAlgoMode = "ALGORITHM".equals(mode);
        Long assistantMessageId = nextMessageId();
        persistMessage(sessionId, assistantMessageId, "assistant", "ASSISTANT", nextTurnNo, content,
                null, reviewType, false, nowText, degraded);
        if (!isSessionFinished(sessionId)) {
            updateSessionProgress(sessionId, nextTurnNo, algoStep, false, nowText, mode);
        }
        deleteTurnLock(sessionId, currentTurnNo);
        rememberRequestId(sessionId, currentTurnNo, requestId);
        try {
            Map<String, Object> doneData = new HashMap<>();
            doneData.put("messageId", assistantMessageId);
            doneData.put("turnNo", nextTurnNo);
            doneData.put("content", content);
            doneData.put(FIELD_REVIEW_CONTENT, extractReviewContent("assistant", content));
            doneData.put("isFinished", false);
            doneData.put("reviewType", reviewType);
            doneData.put("degraded", degraded);
            if (isAlgoMode) {
                Map<String, Object> flow = new HashMap<>();
                flow.put("enabled", true);
                flow.put("steps", algoFlowSteps);
                flow.put("currentStep", algoStep);
                doneData.put("algoFlow", flow);
            }
            emitter.send(SseEmitter.event().name("done").data(doneData));
        } catch (Exception ignored) {
        }
        emitter.complete();
    }

    private String extractDeepSeekErrorHint(Throwable error) {
        if (error == null) {
            return null;
        }
        String message = error.getMessage();
        if (message == null) {
            return null;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        if (lower.contains("401") || lower.contains("unauthorized")) {
            return "DeepSeek API Key 无效或已过期，已使用模板点评代替。请检查配置项 deepseek.api-key。";
        }
        if (lower.contains("403") || lower.contains("forbidden")) {
            return "DeepSeek API 无访问权限，已使用模板点评代替。请检查 API Key 权限。";
        }
        if (lower.contains("429") || lower.contains("rate limit")) {
            return "DeepSeek API 请求频率超限，已使用模板点评代替。请稍后重试。";
        }
        if (lower.contains("timeout") || lower.contains("timed out")) {
            return "DeepSeek API 响应超时，已使用模板点评代替。请检查网络连接。";
        }
        if (lower.contains("connect") || lower.contains("refused") || lower.contains("unreachable")) {
            return "无法连接 DeepSeek 服务器，已使用模板点评代替。请检查网络连接。";
        }
        log.warn("DeepSeek API error detail: {}", message);
        return "AI 服务暂不可用，已使用模板点评代替。";
    }

    private String buildConversationHistory(Long userId, Long sessionId) {
        List<InterviewSessionMessageResponse> allMessages = getSessionMessages(userId, sessionId, null, 100);
        StringBuilder sb = new StringBuilder();
        for (InterviewSessionMessageResponse msg : allMessages) {
            String role = msg.getRole();
            if ("system".equals(role)) {
                continue;
            }
            String label = "user".equals(role) ? "候选人" : "面试官";
            sb.append("[").append(label).append(" 第").append(msg.getTurnNo()).append("轮] ")
                    .append(defaultString(msg.getContent(), "")).append("\n");
        }
        String history = sb.toString().trim();
        return history.isEmpty() ? "（尚无历史对话）" : history;
    }

    private String safe(String value) {
        return value == null || value.isBlank() ? "无" : value;
    }

    private void persistSession(Long userId, Long sessionId, String sessionCode, String title, String mode, String style,
                                String welcomeText, String jdText, String resumeContext, String algorithmDirection,
                                List<String> algoFlowSteps, LocalDateTime now, String simulationMode,
                                InterviewFeatureFlags featureFlags, InterviewScene scene,
                                PrecheckResult precheckResult) {
        persistSession(userId, sessionId, sessionCode, title, mode, style, welcomeText, jdText, resumeContext,
                algorithmDirection, algoFlowSteps, now, simulationMode, featureFlags, scene, precheckResult, null, null);
    }

    /**
     * 落库并缓存会话（T-16 新增专项来源与绑定能力）。
     *
     * @param retrainFromSessionId 专项来源会话 ID；普通会话为 null
     * @param retrainAbility       专项绑定能力项；普通会话为 null
     */
    private void persistSession(Long userId, Long sessionId, String sessionCode, String title, String mode, String style,
                                String welcomeText, String jdText, String resumeContext, String algorithmDirection,
                                List<String> algoFlowSteps, LocalDateTime now, String simulationMode,
                                InterviewFeatureFlags featureFlags, InterviewScene scene,
                                PrecheckResult precheckResult, Long retrainFromSessionId, String retrainAbility) {
        String key = SESSION_KEY_PREFIX + sessionId;
        Map<String, String> payload = new HashMap<>();
        payload.put("id", String.valueOf(sessionId));
        payload.put("userId", String.valueOf(userId));
        payload.put("sessionCode", sessionCode);
        payload.put("title", title);
        payload.put("mode", mode);
        payload.put("style", style);
        payload.put("status", "IN_PROGRESS");
        payload.put("welcomeText", welcomeText);
        // 算法模式允许无简历，nil 值写 Redis hash 会报错，统一落空串
        payload.put("resumeContext", resumeContext == null ? "" : resumeContext);
        payload.put("jdText", trimToNull(jdText));
        payload.put(FIELD_INTERVIEW_PHASE, InterviewPhase.INIT.name());
        payload.put(FIELD_SIMULATION_MODE, simulationMode);
        payload.put(FIELD_TARGET_LEVEL, scene.getLevel());
        payload.put(FIELD_INTERVIEW_ROUND, scene.getRound());
        if (scene.getCompany() != null) {
            payload.put(FIELD_TARGET_COMPANY, scene.getCompany());
        }
        putFeatureFlags(payload, featureFlags);
        // 专项续练（T-16）：来源会话与绑定能力，轮次策略由来源会话单点派生
        if (retrainFromSessionId != null) {
            payload.put("retrainFromSessionId", String.valueOf(retrainFromSessionId));
            payload.put(FIELD_RETRAIN_ABILITY, retrainAbility == null ? "" : retrainAbility);
        }
        // 预检产物由后台任务写入（createSession 不等待模型调用）
        payload.put("precheckStatus", "PENDING");
        payload.put("coverageStatus", "PENDING");
        // 预检完成后由 persistPrecheckArtifacts 改写为 true/false
        payload.put(FIELD_COVERAGE_DRIVEN, "pending");
        if ("ALGORITHM".equals(mode)) {
            payload.put("algorithmDirection", defaultString(algorithmDirection, ""));
            payload.put("algoFlowSteps", serializeAlgoFlowSteps(algoFlowSteps));
            payload.put("algoCurrentStep", "1");
        }
        payload.put("startedAt", now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        payload.put("updatedAt", now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        stringRedisTemplate.opsForHash().putAll(key, payload);
        stringRedisTemplate.expire(key, SESSION_TTL);

        String dbStartedAt = toDatabaseDateTime(now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME), null);
        try {
            interviewSessionMapper.insertSession(
                    sessionId,
                    userId,
                    title,
                    resumeContext,
                    trimToNull(jdText),
                    scene.getLevel(),
                    scene.getRound(),
                    scene.getCompany(),
                    "ALGORITHM".equals(mode) ? 2 : 1,
                    "ALGORITHM".equals(mode) ? 2 : 1,
                    "PRESSURE".equals(style) ? 2 : 1,
                    InterviewPhase.INIT.name(),
                    simulationMode,
                    retrainFromSessionId,
                    dbStartedAt
            );
            persistRuntimePatch(sessionId, payload);
        } catch (Exception ex) {
            log.error("Failed to persist session to MySQL, sessionId={}, reason={}", sessionId, ex.getMessage());
        }
    }

    /**
     * 异步生成岗位能力覆盖清单（IM-08）。
     *
     * @deprecated T-11 起清单在预检阶段一次生成并落库，此路径不再使用。
     */
    @Deprecated
    private void scheduleCoveragePlan(Long sessionId, String jobTitle, String jdText, String resumeContext) {
        try {
            CompletableFuture.runAsync(() -> {
                String key = SESSION_KEY_PREFIX + sessionId;
                try {
                    List<CoveragePlanItem> plan = deepSeekService.generateCoveragePlan(jobTitle, jdText, resumeContext);
                    if (plan == null || plan.isEmpty()) {
                        stringRedisTemplate.opsForHash().put(key, "coverageStatus", "EMPTY");
                        return;
                    }
                    String json = serializeJson(plan);
                    Map<String, String> payload = new HashMap<>();
                    payload.put("coveragePlan", <script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { DashboardLearningGoal, DashboardWeekStats } from '@/api/modules/dashboard'
import { formatWeekRange, weekCorrectRateText } from '@/utils/dashboard'

/**
 * 本周进度与周目标（13-A / 13-C）。
 *
 * 周题量、正确率、时长、活跃天数全部来自本周聚合；
 * 目标编辑只提交题量，保存后以服务端返回的进度为准，不在前端自行推算。
 */
const props = defineProps<{
  week: DashboardWeekStats | null
  goal: DashboardLearningGoal | null
  loading: boolean
  loadError: boolean
  goalLoadError: boolean
  saving: boolean
  error: string
}>()

const emit = defineEmits<{ (e: 'save-goal', value: number): void; (e: 'retry'): void }>()

const editing = ref(false)
const draft = ref(20)

const weekRange = computed(() => formatWeekRange(props.week))
const correctRateText = computed(() => weekCorrectRateText(props.week))
const goalPercent = computed(() => {
  if (!props.goal) return 0
  return Math.max(0, Math.min(100, props.goal.progressPercent))
})
const goalText = computed(() => {
  if (!props.goal) return '—'
  return `${props.goal.doneQuestionCount}/${props.goal.weeklyQuestionGoal} 道`
})

watch(
  () => props.goal?.weeklyQuestionGoal,
  (value) => {
    if (typeof value === 'number' && value > 0) {
      draft.value = value
    }
  },
  { immediate: true },
)

function startEdit() {
  draft.value = props.goal?.weeklyQuestionGoal ?? 20
  editing.value = true
}

function cancelEdit() {
  editing.value = false
}

function submit() {
  const value = Number(draft.value)
  if (!Number.isFinite(value) || value < 1 || value > 1000) {
    return
  }
  emit('save-goal', Math.floor(value))
}

watch(
  () => props.saving,
  (value, previous) => {
    if (previous && !value && !props.error) {
      editing.value = false
    }
  },
)
</script>

<template>
  <section class="fade-in-up rounded-3xl border border-gray-50 bg-white p-6 shadow-card">
    <div class="mb-5 flex flex-wrap items-center justify-between gap-3">
      <div>
        <h2 class="text-xl font-extrabold text-gray-900">本周学习</h2>
        <p class="mt-1 text-xs font-bold text-gray-400">
          {{ weekRange || '本周' }} · 周一起算，重做同题不重复计数
        </p>
      </div>
      <button
        v-if="!editing && !goalLoadError && goal"
        type="button"
        class="rounded-full border border-gray-100 bg-white px-4 py-2 text-sm font-bold text-gray-600 shadow-sm transition-all hover:text-rose-500 hover:shadow-md"
        @click="startEdit"
      >
        设置周目标
      </button>
    </div>

    <div v-if="loading && !week" class="mb-5 text-sm text-gray-500" role="status">正在加载本周数据…</div>
    <div v-else-if="loadError" class="mb-5 rounded-2xl bg-rose-50 p-4 text-sm text-rose-600" role="alert">
      本周数据加载失败，请重试。
      <button type="button" class="ml-2 font-bold underline" @click="emit('retry')">重试</button>
    </div>
    <dl v-else-if="week" class="mb-5 grid grid-cols-2 gap-3 sm:grid-cols-4">
      <div class="rounded-2xl bg-orange-50/70 px-4 py-3">
        <dt class="mb-1 text-xs font-bold text-gray-500">本周练习</dt>
        <dd class="text-xl font-extrabold text-gray-900">
          {{ week?.doneQuestionCount ?? 0 }} <span class="text-xs font-bold text-gray-400">道</span>
        </dd>
        <p class="mt-1 text-[11px] font-bold text-gray-400">共 {{ week?.practiceCount ?? 0 }} 次作答</p>
      </div>
      <div class="rounded-2xl bg-emerald-50/70 px-4 py-3">
        <dt class="mb-1 text-xs font-bold text-gray-500">本周正确率</dt>
        <dd class="text-xl font-extrabold text-gray-900">{{ correctRateText }}</dd>
        <p class="mt-1 text-[11px] font-bold text-gray-400">按有效作答次数</p>
      </div>
      <div class="rounded-2xl bg-rose-50/70 px-4 py-3">
        <dt class="mb-1 text-xs font-bold text-gray-500">本周时长</dt>
        <dd class="text-xl font-extrabold text-gray-900">
          {{ week?.practiceTimeMinutes ?? 0 }} <span class="text-xs font-bold text-gray-400">分钟</span>
        </dd>
      </div>
      <div class="rounded-2xl bg-gray-50 px-4 py-3">
        <dt class="mb-1 text-xs font-bold text-gray-500">本周活跃</dt>
        <dd class="text-xl font-extrabold text-gray-900">
          {{ week?.activeDays ?? 0 }} <span class="text-xs font-bold text-gray-400">天</span>
        </dd>
      </div>
    </dl>

    <div v-if="goalLoadError" class="rounded-2xl bg-rose-50 p-4 text-sm text-rose-600" role="alert">
      周目标加载失败，请重试。
      <button type="button" class="ml-2 font-bold underline" :disabled="loading" @click="emit('retry')">重试</button>
    </div>
    <div v-else-if="goal" class="rounded-2xl border border-amber-100 bg-amber-50/60 p-4">
      <div class="mb-2 flex items-center justify-between gap-2">
        <p class="text-sm font-extrabold text-amber-700">
          周目标 · {{ goalText }}
          <span v-if="goal?.achieved" class="ml-2 rounded-full bg-emerald-100 px-2 py-0.5 text-[11px] font-extrabold text-emerald-600">已达成</span>
        </p>
        <span class="text-xs font-bold text-amber-600">完成度 {{ goalPercent }}%</span>
      </div>
      <div class="h-2 w-full overflow-hidden rounded-full bg-white">
        <div class="h-full rounded-full bg-gradient-to-r from-amber-400 to-orange-400 transition-all duration-500" :style="{ width: `${goalPercent}%` }" />
      </div>
      <p v-if="!goal?.updatedAt" class="mt-2 text-[11px] font-bold text-amber-600">
        当前为默认目标，可按自己的节奏调整
      </p>

      <form v-if="editing" class="mt-3 flex flex-wrap items-center gap-2" @submit.prevent="submit">
        <label class="text-xs font-bold text-gray-600" for="weekly-goal">每周计划做</label>
        <input
          id="weekly-goal"
          v-model.number="draft"
          type="number"
          min="1"
          max="1000"
          class="w-24 rounded-xl border border-amber-200 bg-white px-3 py-2 text-sm font-bold text-gray-800 outline-none focus:border-amber-400"
        />
        <span class="text-xs font-bold text-gray-600">道</span>
        <button
          type="submit"
          class="rounded-xl bg-amber-500 px-4 py-2 text-sm font-extrabold text-white shadow-sm transition-colors hover:bg-amber-600 disabled:cursor-not-allowed disabled:bg-gray-300"
          :disabled="saving || draft < 1 || draft > 1000"
        >
          {{ saving ? '保存中…' : '保存' }}
        </button>
        <button
          type="button"
          class="rounded-xl border border-gray-200 bg-white px-3 py-2 text-sm font-bold text-gray-500"
          :disabled="saving"
          @click="cancelEdit"
        >
          取消
        </button>
      </form>
      <p v-if="error" class="mt-2 text-xs font-bold text-rose-500">{{ error }}</p>
    </div>
  </section>
</template>
                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       nection) -> {
            connection.hMSet(keyBytes, hashPayload);
            connection.expire(keyBytes, ttlSeconds);
            connection.rPush(messagesKeyBytes, msgIdBytes);
            connection.expire(messagesKeyBytes, ttlSeconds);
            return null;
        });

        try {
            interviewMessageMapper.insertMessage(messageId, sessionId, role, kind, turnNo, content,
                    extractReviewContent(role, content), toDatabaseDateTime(createdAt, null));
        } catch (Exception ex) {
            log.error("Failed to persist message to MySQL, messageId={}, sessionId={}, reason={}",
                    messageId, sessionId, ex.getMessage());
        }
    }

    /**
     * 从助手消息里抽出「回答点评」段（T-08）。
     *
     * <p>助手消息的 content 形如 `### 回答点评\n…\n\n### 下一问\n…`；
     * 这里只抽点评段做结构化存储，用户/系统消息与降级文案返回 null。</p>
     */
    String extractReviewContent(String role, String content) {
        if (!"assistant".equals(role) || content == null) {
            return null;
        }
        String text = content.replace("\r\n", "\n");
        int start = text.indexOf("### 回答点评");
        if (start < 0) {
            return null;
        }
        int bodyStart = start + "### 回答点评".length();
        int end = text.length();
        for (String marker : new String[]{"### 下一问", "### 面试总结"}) {
            int idx = text.indexOf(marker, bodyStart);
            if (idx >= 0 && idx < end) {
                end = idx;
            }
        }
        String review = text.substring(bodyStart, end).trim();
        return review.isEmpty() ? null : review;
    }

    private CreateInterviewSessionResponse.FirstMessage buildFirstMessage(Long messageId, String content, String createdAt) {
        CreateInterviewSessionResponse.FirstMessage firstMessage = new CreateInterviewSessionResponse.FirstMessage();
        firstMessage.setMessageId(messageId);
        firstMessage.setRole("assistant");
        firstMessage.setKind("QUESTION");
        firstMessage.setTurnNo(1);
        firstMessage.setContent(content);
        firstMessage.setCreatedAt(createdAt);
        return firstMessage;
    }

    /**
     * 阶段进度与时长预期（IM-07）。
     *
     * <p>综合面试固定 6 轮，阶段映射为「基础能力 1-2 / 项目经历 3-4 / 技术深挖 5 / 反问与总结 6」，
     * 与算法模式的固定追问链路共用同一展示结构，前端不必为两种模式写两套进度条。</p>
     */
    SessionStageFlow buildStageFlow(String mode, List<String> algoFlowSteps) {
        return buildStageFlow(mode, algoFlowSteps, GENERAL_TOTAL_TURNS);
    }

    /**
     * 阶段流程（T-14）：综合场次的预期轮次跟考纲走，降级时固定 6 轮。
     */
    SessionStageFlow buildStageFlow(String mode, List<String> algoFlowSteps, Integer expectedTurns) {
        SessionStageFlow flow = new SessionStageFlow();
        if ("ALGORITHM".equals(mode)) {
            List<String> steps = (algoFlowSteps == null || algoFlowSteps.isEmpty())
                    ? DEFAULT_ALGO_FLOW_STEPS
                    : algoFlowSteps;
            List<Integer> map = new ArrayList<>();
            for (int i = 1; i <= steps.size(); i++) {
                map.add(i);
            }
            flow.setSteps(steps);
            flow.setTurnStageMap(map);
            flow.setExpectedTurns(steps.size());
            flow.setMinMinutes(20);
            flow.setMaxMinutes(35);
            return flow;
        }
        List<String> steps = new ArrayList<>(List.of("基础能力", "项目经历", "技术深挖", "反问与总结"));
        int turns = expectedTurns == null || expectedTurns <= 0 ? GENERAL_TOTAL_TURNS : expectedTurns;
        flow.setSteps(steps);
        flow.setTurnStageMap(buildTurnStageMap(turns));
        flow.setExpectedTurns(turns);
        flow.setMinMinutes(15);
        flow.setMaxMinutes(25);
        return flow;
    }

    /**
     * 轮次→阶段映射：6 轮沿用「基础能力×2 → 项目经历×2 → 技术深挖 → 反问与总结」，
     * 其他轮数按比例分配，保证每轮都有阶段且阶段单调不减。
     */
    List<Integer> buildTurnStageMap(int totalTurns) {
        if (totalTurns == GENERAL_TOTAL_TURNS) {
            return new ArrayList<>(List.of(1, 1, 2, 2, 3, 4));
        }
        List<Integer> map = new ArrayList<>();
        int turns = Math.max(1, totalTurns);
        for (int turn = 1; turn <= turns; turn++) {
            int stage = Math.min(4, ((turn - 1) * 4) / turns + 1);
            map.add(stage);
        }
        return map;
    }

    private CreateInterviewSessionResponse.AlgoFlow buildAlgoFlow(String mode, List<String> steps) {
        if (!"ALGORITHM".equals(mode)) {
            return null;
        }
        CreateInterviewSessionResponse.AlgoFlow flow = new CreateInterviewSessionResponse.AlgoFlow();
        flow.setEnabled(true);
        flow.setSteps(steps);
        flow.setCurrentStep(1);
        return flow;
    }

    private InterviewSessionDetailResponse.AlgoFlow buildSessionDetailAlgoFlow(String mode, Object currentStepValue, Object stepsValue) {
        if (!"ALGORITHM".equals(mode)) {
            return null;
        }
        InterviewSessionDetailResponse.AlgoFlow flow = new InterviewSessionDetailResponse.AlgoFlow();
        flow.setEnabled(true);
        flow.setSteps(parseAlgoFlowSteps(stepsValue));
        Integer currentStep = parseInteger(currentStepValue);
        flow.setCurrentStep(currentStep == null || currentStep < 1 ? 1 : currentStep);
        return flow;
    }

    private String resolveResumeContext(Long userId, CreateInterviewSessionRequest request) {
        String extractedResumeText = trimToNull(request.getExtractedResumeText());
        String resumeText = trimToNull(request.getResumeText());
        String baseContext;
        if (extractedResumeText != null) {
            baseContext = extractedResumeText;
        } else {
            String resumeFileId = trimToNull(request.getResumeFileId());
            if (resumeFileId == null) {
                // FR-02：简历仅综合模式必填，算法方向以算法方向为必填项
                if ("ALGORITHM".equalsIgnoreCase(trimToNull(request.getMode()))) {
                    return resumeText;
                }
                throw new BusinessException("请上传简历文件");
            }
            // 11-D：文件归属、空内容与解析状态都在服务端校验，不能只靠前端拦截
            Map<Object, Object> fileData;
            try {
                fileData = stringRedisTemplate.opsForHash().entries(RESUME_FILE_KEY_PREFIX + resumeFileId);
            } catch (Exception ex) {
                log.warn("Failed to read resume file context. userId={}, resumeFileId={}", userId, resumeFileId, ex);
                throw new BusinessException("简历文件读取失败，请重新上传");
            }
            if (fileData == null || fileData.isEmpty()) {
                throw new BusinessException("简历文件不存在或已过期");
            }
            Object owner = fileData.get("userId");
            if (owner == null || userId == null || !userId.toString().equals(owner.toString())) {
                throw new BusinessException(403, "无权使用该简历文件");
            }
            Object text = fileData.get("extractedText");
            String parsed = text == null ? "" : text.toString().trim();
            if (parsed.isEmpty()) {
                throw new BusinessException("简历文件未解析出可用文本，请重新上传或手动填写简历内容");
            }
            baseContext = parsed;
        }
        if (resumeText == null) {
            return baseContext;
        }
        if (baseContext == null || baseContext.isBlank()) {
            return resumeText;
        }
        return baseContext + "\n" + resumeText;
    }

    private String normalizeMode(String mode) {
        String value = trimToNull(mode);
        if (value == null) {
            throw new BusinessException("参数错误：mode 不能为空");
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if (!"COMPREHENSIVE".equals(upper) && !"ALGORITHM".equals(upper)) {
            throw new BusinessException("参数错误：mode 仅支持 COMPREHENSIVE/ALGORITHM");
        }
        return upper;
    }

    private String normalizeStyle(String style) {
        String value = trimToNull(style);
        if (value == null) {
            throw new BusinessException("参数错误：style 不能为空");
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if (!"GUIDED".equals(upper) && !"PRESSURE".equals(upper)) {
            throw new BusinessException("参数错误：style 仅支持 GUIDED/PRESSURE");
        }
        return upper;
    }

    private String resolveJobTitle(String mode, String jobTitle, String algorithmDirection) {
        String normalized = trimToNull(jobTitle);
        if (normalized != null) {
            return normalized;
        }
        if ("ALGORITHM".equals(mode)) {
            String direction = defaultString(trimToNull(algorithmDirection), "通用算法");
            return direction + "专项面试";
        }
        throw new BusinessException("请填写意向岗位");
    }

    private String resolveJdText(String mode, String jdText, String algorithmDirection) {
        String normalized = trimToNull(jdText);
        if (normalized != null) {
            return normalized;
        }
        if ("ALGORITHM".equals(mode)) {
            String direction = defaultString(trimToNull(algorithmDirection), "通用算法");
            return "重点考察" + direction + "方向的题目建模、复杂度分析、边界处理与变式迁移能力。";
        }
        throw new BusinessException("请填写岗位要求");
    }

    private List<String> resolveAlgoFlowSteps(String mode, String style, String algorithmDirection) {
        if (!"ALGORITHM".equals(mode)) {
            return List.of();
        }
        String direction = trimToNull(algorithmDirection);
        if (direction == null) {
            throw new BusinessException("参数错误：algorithmDirection 不能为空");
        }
        try {
            List<String> steps = deepSeekService.generateAlgorithmFlowSteps(direction, style);
            if (steps != null && !steps.isEmpty()) {
                return steps;
            }
        } catch (Exception ignored) {
        }
        return buildLocalAlgoFlowSteps(direction);
    }

    private List<String> buildLocalAlgoFlowSteps(String algorithmDirection) {
        List<String> directions = parseAlgorithmDirections(algorithmDirection);
        String topic = directions.isEmpty() ? "算法基础" : directions.get(0);
        String allTopics = directions.isEmpty() ? "算法基础" : String.join("、", directions);
        return List.of(
                "请先确认你在" + allTopics + "上的做题策略与常用解题框架",
                "请围绕" + topic + "给出一题朴素解法并说明关键思路",
                "请继续优化该解法并解释时间复杂度与空间复杂度",
                "请补充边界输入、异常场景与可验证测试用例",
                "请给出" + topic + "同类变式题的迁移方法与取舍依据"
        );
    }

    private List<String> parseAlgorithmDirections(String raw) {
        String normalized = trimToNull(raw);
        if (normalized == null) {
            return List.of();
        }
        String[] parts = normalized.split("[，,、/\\s]+");
        List<String> result = new ArrayList<>();
        for (String part : parts) {
            String value = trimToNull(part);
            if (value == null || result.contains(value)) {
                continue;
            }
            result.add(value);
            if (result.size() >= 6) {
                break;
            }
        }
        return result;
    }

    /**
     * 开场说明的三段式与时长描述（T-07）。开场文案、模板降级、欢迎语胶囊共用这一份，
     * 避免「说的是 6 轮，实际跑 8 轮」这类口径漂移。
     */
    String buildOpeningPlan(String mode, SessionStageFlow stageFlow) {
        return buildOpeningPlan(mode, stageFlow, null);
    }

    /**
     * 开场说明里的轮数（T-12）：有计划轮次时用计划值，避免开场说 6 轮实际跑 4 轮。
     */
    String buildOpeningPlan(String mode, SessionStageFlow stageFlow, Integer plannedTurns) {
        int turns = plannedTurns != null && plannedTurns > 0
                ? plannedTurns
                : (stageFlow == null || stageFlow.getExpectedTurns() == null
                        ? GENERAL_TOTAL_TURNS : stageFlow.getExpectedTurns());
        int minMinutes = stageFlow == null || stageFlow.getMinMinutes() == null ? 15 : stageFlow.getMinMinutes();
        int maxMinutes = stageFlow == null || stageFlow.getMaxMinutes() == null ? 25 : stageFlow.getMaxMinutes();
        if ("ALGORITHM".equals(mode)) {
            return "开场与方向确认、逐层追问解法与复杂度、最后给出变式迁移建议三个阶段，共 " + turns
                    + " 步，预计 " + minMinutes + "-" + maxMinutes + " 分钟";
        }
        return "开场与自我介绍、项目与技术追问、反问收尾三个阶段，约 " + turns
                + " 轮，预计 " + minMinutes + "-" + maxMinutes + " 分钟";
    }

    private String buildWelcomeText(String mode, String style, InterviewScene scene, SessionStageFlow stageFlow) {
        String modeText = "ALGORITHM".equals(mode) ? "算法专项模拟面试" : "综合能力模拟面试";
        String styleText = "PRESSURE".equals(style) ? "压力风格" : "引导风格";
        int turns = stageFlow == null || stageFlow.getExpectedTurns() == null
                ? GENERAL_TOTAL_TURNS : stageFlow.getExpectedTurns();
        String unit = "ALGORITHM".equals(mode) ? " 步" : " 轮";
        return scene.summary() + " · " + modeText + "（" + styleText + "）· 约 " + turns + unit;
    }

    /**
     * 模板降级路径：与 AI 开场保持同一结构（自我介绍 + 三段流程 + 轮次时长 + 第一问）。
     */
    private String buildFirstQuestion(String mode, String jobTitle, String style, List<String> algoFlowSteps,
                                      InterviewScene scene, String openingBrief) {
        if ("ALGORITHM".equals(mode)) {
            String firstStep = algoFlowSteps.isEmpty() ? "请先介绍你最熟悉的一类算法题，并说明朴素解法。" : algoFlowSteps.get(0);
            String intro = "我是本场算法面试官，今天按" + scene.summary() + "的场景带你过一遍算法面试。"
                    + "本场分" + openingBrief + "。";
            if ("PRESSURE".equals(style)) {
                return intro + "我们直接开始，第 1 步：" + firstStep + "。请给出可验证的结论。";
            }
            return intro + "我们先从算法热身开始，第 1 步：" + firstStep;
        }
        String intro = "我是本场面试官，今天按" + scene.summary() + "的场景模拟" + jobTitle + "的面试。"
                + "本场分" + openingBrief + "。";
        if ("PRESSURE".equals(style)) {
            return intro + "不寒暄，直接开始：请用 60 秒自我介绍，并说明你最能证明胜任该岗位的项目成果。";
        }
        return intro + "现在开始，第一问：先做一个简短自我介绍，并谈谈与你岗位最匹配的经历。";
    }

    /**
     * 模型偶尔会输出列表或标题，开场要求是一段自然语言（T-07），这里统一剥离符号。
     */
    String sanitizeOpening(String raw) {
        String text = trimToNull(raw);
        if (text == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (String line : text.split("\\r?\\n")) {
            String cleaned = line.replaceFirst("^\\s*(?:[-*•·]+|\\d+[.)、]|#{1,6})\\s*", "").trim();
            if (cleaned.isEmpty()) {
                continue;
            }
            sb.append(cleaned);
        }
        String result = sb.toString()
                .replace("**", "")
                .replaceAll("\\s{2,}", " ")
                .trim();
        return result.isEmpty() ? null : result;
    }

    private String buildSessionCode(LocalDateTime now, Long sessionId) {
        String date = now.format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        long suffix = sessionId % 1000;
        return "IM-" + date + "-" + String.format("%03d", suffix);
    }

    private void writeSessionPatch(Long sessionId, Map<String, String> patch) {
        stringRedisTemplate.opsForHash().putAll(SESSION_KEY_PREFIX + sessionId, patch);
        persistRuntimePatch(sessionId, patch);
    }

    private void persistRuntimePatch(Long sessionId, Map<String, String> patch) {
        Map<String, String> runtime = new LinkedHashMap<>();
        for (Map.Entry<String, String> item : patch.entrySet()) {
            String field = item.getKey();
            if (item.getValue() != null && (field.startsWith("ff") || field.startsWith("turnAbility:") || field.startsWith(FIELD_DURATION_PREFIX)
                    || field.startsWith(FIELD_ACTION_USED_PREFIX) || field.startsWith(FIELD_REVIEW_CAP_PREFIX)
                    || List.of("currentTurn", "algoFlowSteps", "algoCurrentStep", "algorithmDirection",
                    "coverageDriven", "precheckStatus", "precheckQuestions", "precheckSkipped",
                    "precheckCommitted", "retrainAbility").contains(field))) runtime.put(field, item.getValue());
        }
        if (runtime.isEmpty()) return;
        try {
            interviewSessionMapper.patchRuntimeState(sessionId, serializeJson(runtime));
        } catch (Exception ex) {
            log.error("Failed to persist interview runtime state. sessionId={}", sessionId, ex);
        }
    }

    private void restoreRuntimeState(Long sessionId, Map<String, Object> row, Map<String, String> rebuilt) {
        String raw = trimToNull(asString(row.get("runtime_state_json")));
        if (raw != null) {
            try {
                Map<String, String> runtime = objectMapper.readValue(raw, new TypeReference<Map<String, String>>() {});
                rebuilt.putAll(runtime);
            } catch (Exception ex) {
                log.warn("Invalid runtime snapshot, reconstruct from messages. sessionId={}", sessionId);
            }
        }
        if (!rebuilt.containsKey("currentTurn") || raw == null) {
            int maxAnswered = 0, hint = 0, rephrase = 0;
            List<Map<String, Object>> messages = interviewMessageMapper.selectMessagesBySessionId(sessionId);
            if (messages != null) for (Map<String, Object> msg : messages) {
                Integer turn = ServiceUtils.toIntegerOrNull(msg.get("turn_no"));
                if ("user".equals(asString(msg.get("role"))) && turn != null) maxAnswered = Math.max(maxAnswered, turn);
                String kind = asString(msg.get("kind"));
                if (ACTION_HINT.equals(kind)) hint++;
                if (ACTION_REPHRASE.equals(kind)) rephrase++;
                if ((ACTION_HINT.equals(kind) || ACTION_REPHRASE.equals(kind)) && turn != null)
                    rebuilt.put(FIELD_REVIEW_CAP_PREFIX + turn, REVIEW_TYPE_IMPROVE);
            }
            rebuilt.put("currentTurn", String.valueOf(maxAnswered + 1));
            rebuilt.put(FIELD_ACTION_USED_PREFIX + "hint", String.valueOf(hint));
            rebuilt.put(FIELD_ACTION_USED_PREFIX + "rephrase", String.valueOf(rephrase));
            if ("ALGORITHM".equals(rebuilt.get("mode"))) {
                if (parseAlgoFlowSteps(rebuilt.get("algoFlowSteps")).isEmpty())
                    rebuilt.put("algoFlowSteps", serializeJson(DEFAULT_ALGO_FLOW_STEPS));
                rebuilt.put("algoCurrentStep", String.valueOf(Math.min(maxAnswered + 1, DEFAULT_ALGO_FLOW_STEPS.size())));
            }
        }
    }

    private Map<Object, Object> getSessionDataWithPermissionCheck(Long userId, Long sessionId) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (sessionId == null || sessionId <= 0) {
            throw new BusinessException("参数错误：sessionId 非法");
        }
        String sessionKey = SESSION_KEY_PREFIX + sessionId;
        Map<Object, Object> sessionData = stringRedisTemplate.opsForHash().entries(sessionKey);
        if (sessionData == null || sessionData.isEmpty()) {
            // Redis miss — fall back to MySQL
            Map<String, Object> dbRow = interviewSessionMapper.selectSessionById(sessionId);
            if (dbRow == null || dbRow.isEmpty()) {
                throw new BusinessException(404, "会话不存在");
            }
            Long dbOwnerId = ServiceUtils.toLongOrNull(dbRow.get("user_id"));
            if (dbOwnerId == null || !dbOwnerId.equals(userId)) {
                throw new BusinessException(403, "无权限访问该会话");
            }
            // Rebuild session data in Redis from MySQL row
            Integer dbDifficulty = ServiceUtils.toIntegerOrNull(dbRow.get("difficulty"));
            Integer dbStyleInt = ServiceUtils.toIntegerOrNull(dbRow.get("style"));
            String mode = (dbDifficulty != null && dbDifficulty == 2) ? "ALGORITHM" : "COMPREHENSIVE";
            String style = (dbStyleInt != null && dbStyleInt == 2) ? "PRESSURE" : "GUIDED";
            Map<String, String> rebuilt = new HashMap<>();
            rebuilt.put("id", String.valueOf(sessionId));
            rebuilt.put("userId", String.valueOf(userId));
            rebuilt.put("title", defaultString(asString(dbRow.get("title")), ""));
            rebuilt.put("mode", mode);
            rebuilt.put("style", style);
            rebuilt.put("status", "1".equals(String.valueOf(dbRow.get("status"))) ? "FINISHED" : "IN_PROGRESS");
            String startedAt = dbRow.get("started_at") != null ? String.valueOf(dbRow.get("started_at")) : "";
            rebuilt.put("startedAt", startedAt);
            String finishedAt = dbRow.get("finished_at") != null ? String.valueOf(dbRow.get("finished_at")) : "";
            rebuilt.put("updatedAt", finishedAt.isBlank() ? startedAt : finishedAt);
            rebuilt.put("sessionCode", "");
            rebuilt.put("welcomeText", "");
            // 上下文（简历/JD）随会话落库，Redis 过期后仍可恢复；缺失时显式标记，不静默置空
            String dbResumeContext = trimToNull(asString(dbRow.get("resume_context")));
            String dbJdText = trimToNull(asString(dbRow.get("jd_text")));
            rebuilt.put("resumeContext", dbResumeContext == null ? "" : dbResumeContext);
            rebuilt.put("jdText", dbJdText == null ? "" : dbJdText);
            if (dbResumeContext == null && dbJdText == null) {
                rebuilt.put("contextIncomplete", "true");
            }
            // 覆盖清单随会话落库（IM-08），Redis 过期后仍能还原报告里的覆盖率
            String dbCoveragePlan = trimToNull(asString(dbRow.get("coverage_plan")));
            if (dbCoveragePlan != null) {
                rebuilt.put("coveragePlan", dbCoveragePlan);
                rebuilt.put("coverageStatus", "READY");
                // T-14：清单还在才可能考纲驱动
                rebuilt.put(FIELD_COVERAGE_DRIVEN, "true");
            } else {
                rebuilt.put("coverageStatus", "EMPTY");
                rebuilt.put(FIELD_COVERAGE_DRIVEN, "false");
            }
            // 参考答法（T-15）：从 report_advice_json 还原已生成的答法
            String dbReportAdvice = trimToNull(asString(dbRow.get("report_advice_json")));
            if (dbReportAdvice != null) {
                rebuilt.put(FIELD_SAMPLE_ANSWERS, dbReportAdvice);
            }
            // 反问记录（T-13）：Redis 过期后仍能还原反问建议与提交内容
            String dbReverseQa = trimToNull(asString(dbRow.get("reverse_qa_json")));
            if (dbReverseQa != null) {
                try {
                    Map<String, Object> record = objectMapper.readValue(dbReverseQa, new TypeReference<Map<String, Object>>() {});
                    Object suggestions = record.get("suggestions");
                    if (suggestions != null) {
                        rebuilt.put(FIELD_REVERSE_QA_SUGGESTIONS, serializeJson(suggestions));
                    }
                    String submitted = trimToNull(asString(record.get("submittedQuestion")));
                    if (submitted != null) {
                        rebuilt.put(FIELD_REVERSE_QA_USER, submitted);
                    }
                    rebuilt.put(FIELD_REVERSE_QA_SKIPPED, String.valueOf(Boolean.TRUE.equals(record.get("skipped"))));
                    rebuilt.put(FIELD_REVERSE_QA_STATUS, "READY");
                    for (String field : List.of("reverseQaAnswer", "reverseFeedbackStatus", "reverseFeedbackQuality", "reverseFeedbackComment")) {
                        if (record.get(field) != null) rebuilt.put(field, asString(record.get(field)));
                    }
                } catch (Exception ex) {
                    log.warn("Failed to restore reverse QA record. sessionId={}, reason={}", sessionId, ex.getMessage());
                }
            }
            // 预检产物（T-11）：brief 与澄清问题随会话落库
            String dbBrief = trimToNull(asString(dbRow.get("brief_json")));
            if (dbBrief != null) {
                rebuilt.put(FIELD_BRIEF, dbBrief);
            }
            if ("ALGORITHM".equals(mode)) {
                rebuilt.put("algorithmDirection", "");
                rebuilt.put("algoFlowSteps", "");
                rebuilt.put("algoCurrentStep", "1");
            }
            // 阶段/双模/专项来源（T-02）：interview_phase 为 NULL 的历史行不写入，读取时按旧版语义处理
            String dbPhase = trimToNull(asString(dbRow.get("interview_phase")));
            if (dbPhase != null) {
                rebuilt.put(FIELD_INTERVIEW_PHASE, dbPhase.toUpperCase(Locale.ROOT));
            }
            String dbSimulationMode = trimToNull(asString(dbRow.get("simulation_mode")));
            rebuilt.put(FIELD_SIMULATION_MODE, dbSimulationMode == null
                    ? SIMULATION_MODE_FULL
                    : dbSimulationMode.toUpperCase(Locale.ROOT));
            Long dbRetrainFrom = ServiceUtils.toLongOrNull(dbRow.get("retrain_from_session_id"));
            if (dbRetrainFrom != null) {
                rebuilt.put(FIELD_RETRAIN_FROM, String.valueOf(dbRetrainFrom));
            }
            // 场景字段（T-05）：三列为 NULL 时为历史行，不写入即按默认值渲染
            String dbLevel = trimToNull(asString(dbRow.get("target_level")));
            if (dbLevel != null) {
                rebuilt.put(FIELD_TARGET_LEVEL, dbLevel.toUpperCase(Locale.ROOT));
            }
            String dbRound = trimToNull(asString(dbRow.get("interview_round")));
            if (dbRound != null) {
                rebuilt.put(FIELD_INTERVIEW_ROUND, dbRound.toUpperCase(Locale.ROOT));
            }
            String dbCompany = trimToNull(asString(dbRow.get("target_company")));
            if (dbCompany != null) {
                rebuilt.put(FIELD_TARGET_COMPANY, dbCompany);
            }
            putFeatureFlags(rebuilt, resolveFeatureFlagsForNewSession(userId));
            String storedEvaluation = trimToNull(asString(dbRow.get("evaluation")));
            if (storedEvaluation != null) rebuilt.put("evaluation", storedEvaluation);
            restoreRuntimeState(sessionId, dbRow, rebuilt);

            stringRedisTemplate.opsForHash().putAll(sessionKey, rebuilt);
            stringRedisTemplate.expire(sessionKey, SESSION_TTL);
            sessionData = new HashMap<>(rebuilt);
        } else {
            // Refresh TTL on access
            stringRedisTemplate.expire(sessionKey, SESSION_TTL);
            Long sessionOwnerId = parseLong(sessionData.get("userId"));
            if (sessionOwnerId == null || !sessionOwnerId.equals(userId)) {
                throw new BusinessException(403, "无权限访问该会话");
            }
        }
        return sessionData;
    }

    private InterviewSessionMessageResponse buildSessionMessageResponse(Map<Object, Object> messageData, Long fallbackMessageId) {
        InterviewSessionMessageResponse response = new InterviewSessionMessageResponse();
        Long messageId = parseLong(messageData.get("id"));
        response.setId(messageId == null ? fallbackMessageId : messageId);
        response.setRole(asString(messageData.get("role")));
        response.setKind(asString(messageData.get("kind")));
        response.setTurnNo(parseInteger(messageData.get("turnNo")));
        response.setContent(asString(messageData.get("content")));
        response.setContentFormat(defaultString(asString(messageData.get("contentFormat")), "MARKDOWN"));
        response.setReviewTitle(asString(messageData.get("reviewTitle")));
        response.setReviewType(asString(messageData.get("reviewType")));
        response.setReviewContent(asString(messageData.get("reviewContent")));
        Boolean typing = parseBoolean(messageData.get("typing"));
        response.setTyping(typing == null ? Boolean.FALSE : typing);
        response.setDegraded(parseBoolean(messageData.get("degraded")));
        response.setCreatedAt(asString(messageData.get("createdAt")));
        return response;
    }

    private int normalizeLimit(Integer limit) {
        if (limit == null) {
            return 30;
        }
        if (limit <= 0 || limit > 100) {
            throw new BusinessException("参数错误：limit 取值范围为 1-100");
        }
        return limit;
    }

    private String buildSessionMessagesKey(Long sessionId) {
        return SESSION_KEY_PREFIX + sessionId + SESSION_MESSAGES_KEY_SUFFIX;
    }

    private String buildSessionMessageKey(Long sessionId, Long messageId) {
        return SESSION_KEY_PREFIX + sessionId + ":message:" + messageId;
    }


    private Long nextMessageId() {
        Long messageId = stringRedisTemplate.opsForValue().increment(MESSAGE_ID_KEY);
        if (messageId == null) {
            throw new BusinessException(500, "服务器内部错误");
        }
        return messageId;
    }

    /**
     * 只有在「本轮已产出并落库」后才写幂等键（IM-06）。
     * 这样客户端断连、本轮无产出时重提不会被误判为「请求已处理」。
     */
    private boolean hasProcessedRequest(Long sessionId, Integer turnNo, String requestId) {
        if (requestId == null || turnNo == null) {
            return false;
        }
        try {
            String idempotencyKey = SESSION_KEY_PREFIX + sessionId + ":idempotency:" + turnNo + ":" + requestId;
            return Boolean.TRUE.equals(stringRedisTemplate.hasKey(idempotencyKey));
        } catch (Exception ex) {
            return false;
        }
    }

    private void rememberRequestId(Long sessionId, Integer turnNo, String requestId) {
        if (requestId == null) {
            return;
        }
        try {
            String idempotencyKey = SESSION_KEY_PREFIX + sessionId + ":idempotency:" + turnNo + ":" + requestId;
            stringRedisTemplate.opsForValue().set(idempotencyKey, "1", Duration.ofMinutes(5));
        } catch (Exception ex) {
            log.warn("Failed to remember requestId. sessionId={}, turnNo={}", sessionId, turnNo, ex);
        }
    }

    /**
     * 断连重试时同一轮次可能重复提交相同回答，避免重复落库。
     */
    private boolean isAnswerAlreadyPersisted(Long userId, Long sessionId, Integer turnNo, String answerContent) {
        try {
            List<InterviewSessionMessageResponse> recent = getSessionMessages(userId, sessionId, null, 10);
            for (int i = recent.size() - 1; i >= 0; i--) {
                InterviewSessionMessageResponse msg = recent.get(i);
                if (!"user".equals(msg.getRole())) {
                    continue;
                }
                if (!turnNo.equals(msg.getTurnNo())) {
                    continue;
                }
                return defaultString(msg.getContent(), "").trim().equals(answerContent.trim());
            }
        } catch (Exception ex) {
            log.warn("Failed to check duplicated answer. sessionId={}, turnNo={}", sessionId, turnNo, ex);
        }
        return false;
    }

    /**
     * 客户端断开（切后台/切网络/锁屏）时的兜底（IM-06）：
     * - 已收到部分内容 → 落库并标注「已中断」，推进轮次，避免用户卡在死循环；
     * - 完全没有内容 → 不落库、不推进轮次，仅释放轮次锁，允许以原 turnNo 重新生成。
     */
    private void handleClientDisconnect(Long sessionId, Map<Object, Object> sessionData, String partialContent,
                                        Integer currentTurnNo, Integer algoStep, String mode,
                                        List<String> algoFlowSteps, String nowText, String answerContent,
                                        String requestId) {
        String partial = trimToNull(parseTurnOutcome(partialContent).content());
        if (partial == null) {
            // 无产出：释放锁即可，不写幂等键，允许前端立即重试
            deleteTurnLock(sessionId, currentTurnNo);
            log.info("Client disconnected without content, turn released for retry. sessionId={}, turnNo={}",
                    sessionId, currentTurnNo);
            return;
        }
        Integer nextTurnNo = currentTurnNo + 1;
        String content = partial + "\n\n（本轮 AI 输出已中断，以上为已生成内容；可继续下一轮或稍后重试）";
        Long assistantMessageId = nextMessageId();
        persistMessage(sessionId, assistantMessageId, "assistant", "ASSISTANT", nextTurnNo, content,
                null, null, false, nowText, true);
        if (!isSessionFinished(sessionId)) {
            updateSessionProgress(sessionId, nextTurnNo, algoStep, false, nowText, mode);
        }
        deleteTurnLock(sessionId, currentTurnNo);
        rememberRequestId(sessionId, currentTurnNo, requestId);
        log.info("Interrupted turn persisted. sessionId={}, turnNo={}, length={}",
                sessionId, currentTurnNo, partial.length());
    }

    /**
     * 降级点评文案：AI 点评不可用时使用，只说明状态，不输出任何质量结论。
     * 严禁在此出现长度、格式、分点等与语义无关的「伪评价」。
     */
    private String buildDegradedReviewContent(Integer turnNo) {
        return "第 " + turnNo + " 轮点评：本轮 AI 点评暂不可用，你的回答已完整保留，可稍后重试或直接继续作答。";
    }

    /**
     * 流式输出结束后再异步判定本轮标签。
     * 原先该路径固定赋 NEUTRAL，导致无论回答好坏标签都是「回答一般」。
     */
    private void scheduleReviewTypeClassification(Long sessionId, Long messageId, String answerContent,
                                                  String reviewContent, Integer turnNo) {
        try {
            REVIEW_CLASSIFIER_EXECUTOR.execute(() -> {
                try {
                    String reviewType = deepSeekService.classifyReviewType(answerContent, reviewContent);
                    if (reviewType != null) {
                        reviewType = applyReviewTypeCap(sessionId, turnNo, reviewType);
                        stringRedisTemplate.opsForHash().put(
                                buildSessionMessageKey(sessionId, messageId), "reviewType", reviewType);
                        Map<Object, Object> latest = stringRedisTemplate.opsForHash().entries(SESSION_KEY_PREFIX + sessionId);
                        markCoverageProgress(sessionId, latest, turnNo, resolveTurnPolicy(latest), reviewType);
                    }
                } catch (Exception ex) {
                    log.warn("Review type classification failed. sessionId={}, messageId={}", sessionId, messageId, ex);
                }
            });
        } catch (Exception ex) {
            log.warn("Failed to schedule review type classification. sessionId={}, messageId={}", sessionId, messageId, ex);
        }
    }

    /**
     * 查询单条消息的逐轮标签，供前端在流式 done 之后增量刷新。
     * reviewType 为 null 表示本轮未评定（分类失败或降级回合），前端不得回退为「回答一般」。
     */
    public MessageReviewTypeResponse getMessageReviewType(Long userId, Long sessionId, Long messageId) {
        if (messageId == null) {
            throw new BusinessException("参数错误：messageId 不能为空");
        }
        getSessionDataWithPermissionCheck(userId, sessionId);
        Map<Object, Object> messageData =
                stringRedisTemplate.opsForHash().entries(buildSessionMessageKey(sessionId, messageId));
        MessageReviewTypeResponse response = new MessageReviewTypeResponse();
        response.setMessageId(messageId);
        if (messageData == null || messageData.isEmpty()) {
            throw new BusinessException(404, "消息不存在或已过期");
        }
        String reviewType = normalizeReviewType(asString(messageData.get("reviewType")));
        boolean degraded = Boolean.parseBoolean(asString(messageData.get("degraded")));
        response.setReviewType(reviewType);
        response.setPending(reviewType == null && !degraded);
        return response;
    }

    private String buildFollowupContent(String mode, String style, Integer nextTurnNo, Integer algoStep, boolean isFinished,
                                        List<String> algoFlowSteps) {
        if (isFinished) {
            return "本场模拟面试已完成。建议你基于本次问答回顾关键失分点，并整理成可复用的答题模板。";
        }
        if ("ALGORITHM".equals(mode)) {
            String stepText = buildAlgorithmStepText(algoStep, algoFlowSteps);
            if ("PRESSURE".equals(style)) {
                return "第 " + nextTurnNo + " 轮追问：" + stepText + "，请直接给出结论并说明取舍理由。";
            }
            return "第 " + nextTurnNo + " 轮追问：" + stepText + "，请按步骤详细说明你的思路。";
        }
        if ("PRESSURE".equals(style)) {
            return "第 " + nextTurnNo + " 轮问题：请用可量化结果说明你在项目中的实际贡献，并回答潜在风险与兜底方案。";
        }
        return "第 " + nextTurnNo + " 轮问题：请补充一个你主导的项目案例，重点说明决策过程、技术取舍和最终结果。";
    }

    private String buildAlgorithmStepText(Integer algoStep, List<String> algoFlowSteps) {
        if (algoStep == null || algoStep < 1 || algoFlowSteps == null || algoFlowSteps.isEmpty()) {
            return "请继续围绕当前算法方向展开推导";
        }
        int index = Math.min(algoStep - 1, algoFlowSteps.size() - 1);
        return algoFlowSteps.get(index);
    }

    private String normalizeReviewType(String reviewType) {
        String value = trimToNull(reviewType);
        if (value == null) {
            return null;
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if ("POSITIVE".equals(upper) || "NEUTRAL".equals(upper) || "IMPROVE".equals(upper)) {
            return upper;
        }
        return null;
    }

    private void updateSessionProgress(Long sessionId, Integer nextTurnNo, Integer algoStep, boolean isFinished, String updatedAt, String mode) {
        Map<String, String> payload = new HashMap<>();
        payload.put("currentTurn", String.valueOf(nextTurnNo));
        payload.put("updatedAt", updatedAt);
        if ("ALGORITHM".equals(mode)) {
            payload.put("algoCurrentStep", String.valueOf(algoStep));
        }
        if (isFinished) {
            payload.put("status", "FINISHED");
            payload.put("finishedAt", updatedAt);
            // 跑满轮次自然结束同样进入评估阶段，避免阶段停在 QA
            payload.put(FIELD_INTERVIEW_PHASE, InterviewPhase.EVALUATING.name());
        }
        writeSessionPatch(sessionId, payload);
    }

    private SubmitInterviewAnswerResponse.AssistantMessage buildAssistantMessage(Long id, Integer turnNo, String content,
                                                                                  Boolean typing, String createdAt) {
        SubmitInterviewAnswerResponse.AssistantMessage message = new SubmitInterviewAnswerResponse.AssistantMessage();
        message.setId(id);
        message.setRole("assistant");
        message.setKind("ASSISTANT");
        message.setTurnNo(turnNo);
        message.setContent(content);
        message.setContentFormat("MARKDOWN");
        message.setTyping(typing);
        message.setCreatedAt(createdAt);
        return message;
    }

    private SubmitInterviewAnswerResponse.AlgoFlow buildSubmitAnswerAlgoFlow(String mode, Integer currentStep, List<String> algoFlowSteps) {
        if (!"ALGORITHM".equals(mode)) {
            return null;
        }
        SubmitInterviewAnswerResponse.AlgoFlow flow = new SubmitInterviewAnswerResponse.AlgoFlow();
        flow.setEnabled(true);
        flow.setSteps(algoFlowSteps);
        flow.setCurrentStep(currentStep == null || currentStep < 1 ? 1 : currentStep);
        return flow;
    }

    private Map<String, Object> getStreamDataById(Long sessionId, String streamId) {
        Map<Object, Object> streamData = stringRedisTemplate.opsForHash().entries(STREAM_KEY_PREFIX + streamId);
        if (streamData == null || streamData.isEmpty()) {
            throw new BusinessException(404, "流不存在或已过期");
        }
        Long streamSessionId = parseLong(streamData.get("sessionId"));
        if (streamSessionId == null || !streamSessionId.equals(sessionId)) {
            throw new BusinessException(403, "无权限访问该流");
        }
        Map<String, Object> result = new HashMap<>();
        result.put("streamId", streamId);
        result.put("targetMessageId", parseLong(streamData.get("targetMessageId")));
        result.put("finished", parseBoolean(streamData.get("finished")));
        return result;
    }

    private Map<String, Object> getLatestStreamMessage(Long sessionId) {
        List<String> messageIds = stringRedisTemplate.opsForList().range(buildSessionMessagesKey(sessionId), 0, -1);
        if (messageIds == null || messageIds.isEmpty()) {
            Map<String, Object> fallback = new HashMap<>();
            fallback.put("messageId", 0L);
            fallback.put("kind", "SYSTEM");
            fallback.put("content", "当前暂无可推送内容。");
            return fallback;
        }
        for (int i = messageIds.size() - 1; i >= 0; i--) {
            Long messageId = parseLong(messageIds.get(i));
            if (messageId == null) {
                continue;
            }
            Map<Object, Object> messageData = stringRedisTemplate.opsForHash().entries(buildSessionMessageKey(sessionId, messageId));
            if (messageData == null || messageData.isEmpty()) {
                continue;
            }
            Map<String, Object> result = new HashMap<>();
            result.put("messageId", messageId);
            result.put("kind", defaultString(asString(messageData.get("kind")), "SYSTEM"));
            result.put("content", defaultString(asString(messageData.get("content")), ""));
            return result;
        }
        Map<String, Object> fallback = new HashMap<>();
        fallback.put("messageId", 0L);
        fallback.put("kind", "SYSTEM");
        fallback.put("content", "当前暂无可推送内容。");
        return fallback;
    }

    private Map<String, Object> getStreamMessageById(Long sessionId, Long messageId) {
        if (messageId == null || messageId <= 0) {
            throw new BusinessException("参数错误：messageId 非法");
        }
        Map<Object, Object> messageData = stringRedisTemplate.opsForHash().entries(buildSessionMessageKey(sessionId, messageId));
        if (messageData == null || messageData.isEmpty()) {
            throw new BusinessException(404, "消息不存在");
        }
        Map<String, Object> result = new HashMap<>();
        result.put("messageId", messageId);
        result.put("kind", defaultString(asString(messageData.get("kind")), "SYSTEM"));
        result.put("content", defaultString(asString(messageData.get("content")), ""));
        return result;
    }

    private String buildAssistantMarkdownContent(String reviewContent, String followupContent, boolean finished) {
        if (finished) {
            return "### 回答点评\n"
                    + defaultString(trimToNull(reviewContent), "本轮回答已收到。")
                    + "\n\n### 面试总结\n"
                    + defaultString(trimToNull(followupContent), "本场模拟面试已结束。");
        }
        return "### 回答点评\n"
                + defaultString(trimToNull(reviewContent), "本轮回答已收到。")
                + "\n\n### 下一问\n"
                + defaultString(trimToNull(followupContent), "请继续补充你的回答。");
    }

    private List<String> splitMarkdownContent(String content) {
        String normalized = content == null ? "" : content;
        if (normalized.isEmpty()) {
            return List.of("");
        }
        int chunkSize = 24;
        List<String> chunks = new ArrayList<>();
        for (int index = 0; index < normalized.length(); index += chunkSize) {
            int end = Math.min(index + chunkSize, normalized.length());
            chunks.add(normalized.substring(index, end));
        }
        return chunks;
    }

    private Map<String, Object> buildMessageStartEventData(Long messageId, Integer turnNo) {
        Map<String, Object> eventData = new HashMap<>();
        eventData.put("kind", "ASSISTANT");
        eventData.put("messageId", messageId);
        eventData.put("turnNo", turnNo);
        eventData.put("contentFormat", "MARKDOWN");
        return eventData;
    }

    private Map<String, Object> buildDeltaEventData(Long messageId, String delta) {
        Map<String, Object> eventData = new HashMap<>();
        eventData.put("kind", "ASSISTANT");
        eventData.put("messageId", messageId);
        eventData.put("delta", delta);
        return eventData;
    }

    private Map<String, Object> buildMessageDoneEventData(Long messageId) {
        Map<String, Object> eventData = new HashMap<>();
        eventData.put("kind", "ASSISTANT");
        eventData.put("messageId", messageId);
        return eventData;
    }

    private Map<String, Object> buildDoneEventData(String streamId, boolean finished) {
        Map<String, Object> eventData = new HashMap<>();
        eventData.put("streamId", streamId);
        eventData.put("finished", finished);
        return eventData;
    }

    private Map<String, Object> buildErrorEventData(Long messageId, String code, String message) {
        Map<String, Object> eventData = new HashMap<>();
        eventData.put("kind", "ASSISTANT");
        eventData.put("messageId", messageId);
        eventData.put("code", code);
        eventData.put("message", message);
        return eventData;
    }

    private String resolveStreamErrorCode(Exception ex) {
        if (ex instanceof InterruptedException) {
            return "MODEL_TIMEOUT";
        }
        String message = ex.getMessage();
        if (message != null) {
            String lower = message.toLowerCase(Locale.ROOT);
            if (lower.contains("timeout") || lower.contains("timed out")) {
                return "MODEL_TIMEOUT";
            }
        }
        return "MODEL_ERROR";
    }

    private String resolveStreamErrorMessage(Exception ex) {
        String code = resolveStreamErrorCode(ex);
        if ("MODEL_TIMEOUT".equals(code)) {
            return "模型响应超时，已回退到兜底文案";
        }
        return "模型流式输出异常，已回退到兜底文案";
    }

    private String defaultString(String value, String fallback) {
        if (value == null) {
            return fallback;
        }
        return value;
    }

    private void syncFinishedSessionToDatabase(Long sessionId, Map<Object, Object> sessionData, String finishedAt) {
        Long userId = parseLong(sessionData.get("userId"));
        if (userId == null) {
            return;
        }
        String mode = asString(sessionData.get("mode"));
        String style = asString(sessionData.get("style"));
        String title = asString(sessionData.get("title"));
        String startedAt = asString(sessionData.get("startedAt"));
        String dbStartedAt = toDatabaseDateTime(startedAt, finishedAt);
        String dbFinishedAt = toDatabaseDateTime(finishedAt, finishedAt);
        interviewSessionMapper.upsertFinishedSession(
                sessionId,
                userId,
                title,
                asString(sessionData.get("resumeContext")),
                asString(sessionData.get("jdText")),
                "ALGORITHM".equals(mode) ? 2 : 1,
                "ALGORITHM".equals(mode) ? 2 : 1,
                "PRESSURE".equals(style) ? 2 : 1,
                dbStartedAt,
                dbFinishedAt
        );
    }

    private String toDatabaseDateTime(String value, String fallback) {
        String text = value;
        if (text == null || text.isBlank()) {
            text = fallback;
        }
        if (text == null || text.isBlank()) {
            text = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            return text;
        }
        String normalized = text.replace("T", " ");
        int dotIndex = normalized.indexOf('.');
        if (dotIndex > 0) {
            normalized = normalized.substring(0, dotIndex);
        }
        if (normalized.length() >= 19) {
            return normalized.substring(0, 19);
        }
        return normalized;
    }

    private String serializeAlgoFlowSteps(List<String> steps) {
        if (steps == null || steps.isEmpty()) {
            return "";
        }
        List<String> normalized = new ArrayList<>();
        for (String step : steps) {
            String value = trimToNull(step);
            if (value == null) {
                continue;
            }
            normalized.add(value.replace(ALGO_FLOW_STEPS_SEPARATOR, " "));
        }
        return String.join(ALGO_FLOW_STEPS_SEPARATOR, normalized);
    }

    private List<String> parseAlgoFlowSteps(Object value) {
        String text = trimToNull(asString(value));
        if (text == null) {
            return DEFAULT_ALGO_FLOW_STEPS;
        }
        String[] parts = text.split("\\Q" + ALGO_FLOW_STEPS_SEPARATOR + "\\E");
        List<String> result = new ArrayList<>();
        for (String part : parts) {
            String step = trimToNull(part);
            if (step == null) {
                continue;
            }
            result.add(step);
        }
        if (result.isEmpty()) {
            return DEFAULT_ALGO_FLOW_STEPS;
        }
        return result;
    }

    private String trimToNull(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed;
    }

    private String asString(Object value) {
        return value == null ? null : value.toString();
    }

    private Long parseLong(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Integer parseInteger(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Integer.parseInt(value.toString());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Boolean parseBoolean(Object value) {
        if (value == null) {
            return null;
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
}
