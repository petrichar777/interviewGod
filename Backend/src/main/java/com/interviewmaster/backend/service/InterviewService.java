/*
 * 恢复说明（2026-12-14）。
 *
 * 本文件原内容在 F 盘文件系统损坏中被破坏（混入测试文档片段与 NUL 块，已无法编译）。
 * 现按同日 10:43 的构建产物 InterviewService.class 反编译恢复，分支与常量以该 class 为准；
 * 原注释未保留，本文件不含新增逻辑。恢复后已重跑 InterviewServiceTest 校验行为。
 */

package com.interviewmaster.backend.service;

import com.interviewmaster.backend.service.ai.AiBusinessResultValidator;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.config.InterviewFeatureProperties;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.InterviewMessageMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.mapper.ResumeOptimizationMapper;
import com.interviewmaster.backend.mapper.UserMapper;
import com.interviewmaster.backend.model.InterviewPhase;
import com.interviewmaster.backend.model.InterviewScene;
import com.interviewmaster.backend.model.InterviewTurnPlan;
import com.interviewmaster.backend.model.InterviewTurnPolicy;
import com.interviewmaster.backend.model.PrecheckResult;
import com.interviewmaster.backend.model.dto.request.CreateInterviewSessionRequest;
import com.interviewmaster.backend.model.dto.request.FinishInterviewRequest;
import com.interviewmaster.backend.model.dto.request.GenerateSampleAnswerRequest;
import com.interviewmaster.backend.model.dto.request.InterviewActionRequest;
import com.interviewmaster.backend.model.dto.request.InterviewPrecheckRequest;
import com.interviewmaster.backend.model.dto.request.InterviewReverseQaRequest;
import com.interviewmaster.backend.model.dto.request.ResumeOptimizeRequest;
import com.interviewmaster.backend.model.dto.request.RetrainSessionRequest;
import com.interviewmaster.backend.model.dto.request.SubmitInterviewAnswerRequest;
import com.interviewmaster.backend.model.dto.request.UpdateSessionContextRequest;
import com.interviewmaster.backend.model.dto.response.CoveragePlanItem;
import com.interviewmaster.backend.model.dto.response.CoveragePlanResponse;
import com.interviewmaster.backend.model.dto.response.CreateInterviewSessionResponse;
import com.interviewmaster.backend.model.dto.response.DerivedSessionsResponse;
import com.interviewmaster.backend.model.dto.response.EvaluateInterviewResponse;
import com.interviewmaster.backend.model.dto.response.FinishInterviewResponse;
import com.interviewmaster.backend.model.dto.response.InterviewActionResponse;
import com.interviewmaster.backend.model.dto.response.InterviewBrief;
import com.interviewmaster.backend.model.dto.response.InterviewFeatureFlags;
import com.interviewmaster.backend.model.dto.response.InterviewPrecheck;
import com.interviewmaster.backend.model.dto.response.InterviewReportListResponse;
import com.interviewmaster.backend.model.dto.response.InterviewReverseQaResponse;
import com.interviewmaster.backend.model.dto.response.InterviewSessionDetailResponse;
import com.interviewmaster.backend.model.dto.response.InterviewSessionMessageResponse;
import com.interviewmaster.backend.model.dto.response.InterviewTrainingSummary;
import com.interviewmaster.backend.model.dto.response.InterviewTurnPlanResponse;
import com.interviewmaster.backend.model.dto.response.MessageReviewTypeResponse;
import com.interviewmaster.backend.model.dto.response.PrecheckQuestion;
import com.interviewmaster.backend.model.dto.response.PrecheckSubmitResponse;
import com.interviewmaster.backend.model.dto.response.QuotaInfoResponse;
import com.interviewmaster.backend.model.dto.response.RelatedQuestionsResponse;
import com.interviewmaster.backend.model.dto.response.ResumeHistoryItemResponse;
import com.interviewmaster.backend.model.dto.response.ResumeOptimizeAsyncResponse;
import com.interviewmaster.backend.model.dto.response.ResumeOptimizeResponse;
import com.interviewmaster.backend.model.dto.response.ResumeOptimizeResultResponse;
import com.interviewmaster.backend.model.dto.response.SampleAnswerResponse;
import com.interviewmaster.backend.model.dto.response.SessionStageFlow;
import com.interviewmaster.backend.model.dto.response.SubmitInterviewAnswerResponse;
import com.interviewmaster.backend.model.entity.ResumeOptimization;
import com.interviewmaster.backend.model.entity.User;
import com.interviewmaster.backend.service.CheckinService;
import com.interviewmaster.backend.service.DeepSeekService;
import com.interviewmaster.backend.service.InterviewService;
import com.interviewmaster.backend.util.DashboardCacheSupport;
import com.interviewmaster.backend.util.RedisUtil;
import com.interviewmaster.backend.util.ServiceUtils;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.invoke.CallSite;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.Generated;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;

@Service
public class InterviewService {
    @Generated
    private static final Logger log = LoggerFactory.getLogger(InterviewService.class);
    private static final int GENERAL_TOTAL_TURNS = 6;
    private static final String SIMULATION_MODE_FULL = "FULL_SIM";
    private static final String SIMULATION_MODE_TRAINING = "TRAINING";
    private static final String FIELD_INTERVIEW_PHASE = "interviewPhase";
    private static final String FIELD_SIMULATION_MODE = "simulationMode";
    private static final String FIELD_RETRAIN_FROM = "retrainFromSessionId";
    private static final String FIELD_TARGET_LEVEL = "targetLevel";
    private static final String FIELD_INTERVIEW_ROUND = "interviewRound";
    private static final String FIELD_TARGET_COMPANY = "targetCompany";
    private static final String FIELD_REVIEW_CONTENT = "reviewContent";
    private static final String FIELD_BRIEF = "brief";
    private static final String FIELD_PRECHECK_QUESTIONS = "precheckQuestions";
    private static final long PRECHECK_TIMEOUT_MS = 30000L;
    private static final long PRECHECK_AWAIT_MS = 5000L;
    private static final String FIELD_DURATION_PREFIX = "durationMs:";
    private static final String FIELD_ACTION_USED_PREFIX = "actionUsed:";
    private static final String FIELD_REVIEW_CAP_PREFIX = "reviewCap:";
    private static final int TRAINING_ACTION_LIMIT = 2;
    private static final String FIELD_REVERSE_QA_SUGGESTIONS = "reverseQaSuggestions";
    private static final String FIELD_REVERSE_QA_USER = "reverseQaUser";
    private static final String FIELD_REVERSE_QA_SKIPPED = "reverseQaSkipped";
    private static final String FIELD_REVERSE_QA_STATUS = "reverseQaStatus";
    private static final String FIELD_COVERAGE_DRIVEN = "coverageDriven";
    private static final String SAMPLE_ANSWER_KEY_PREFIX = "interview:sample:";
    private static final String FIELD_SAMPLE_ANSWERS = "sampleAnswers";
    private static final String FIELD_RETRAIN_ABILITY = "retrainAbility";
    private static final int RETRAIN_TOTAL_TURNS = 3;
    private static final int SAMPLE_ANSWER_PREGEN_COUNT = 2;
    private static final Duration SAMPLE_ANSWER_TTL = Duration.ofHours(24L);
    private static final String ACTION_HINT = "HINT";
    private static final String ACTION_REPHRASE = "REPHRASE";
    private static final String REVIEW_TYPE_IMPROVE = "IMPROVE";
    private static final String FIELD_FF_COVERAGE_DRIVEN = "ffCoverageDriven";
    private static final String FIELD_FF_TRAINING_MODE = "ffTrainingMode";
    private static final String FIELD_FF_PRESCRIPTION_REPORT = "ffPrescriptionReport";
    private static final List<String> DEFAULT_ALGO_FLOW_STEPS = List.of("\u8bf7\u5148\u7ed9\u51fa\u6734\u7d20\u89e3\u6cd5", "\u8bf7\u7ee7\u7eed\u8bf4\u660e\u4f18\u5316\u601d\u8def", "\u8bf7\u5206\u6790\u65f6\u95f4\u4e0e\u7a7a\u95f4\u590d\u6742\u5ea6", "\u8bf7\u8865\u5145\u8fb9\u754c Case", "\u8bf7\u7ed9\u51fa\u540c\u7c7b\u9898\u53d8\u5f0f\u4e0e\u8fc1\u79fb\u65b9\u6cd5");
    private static final String SESSION_ID_KEY = "interview:seq:session";
    private static final String MESSAGE_ID_KEY = "interview:seq:message";
    private static final String RESUME_FILE_KEY_PREFIX = "interview:resume:file:";
    private static final String SESSION_KEY_PREFIX = "interview:session:";
    private static final String SESSION_MESSAGES_KEY_SUFFIX = ":messages";
    private static final String ALGO_FLOW_STEPS_SEPARATOR = "||";
    private static final String STREAM_KEY_PREFIX = "interview:stream:";
    private static final int STREAM_EXPIRES_IN_SEC = 300;
    private static final Duration SESSION_TTL = Duration.ofDays(2L);
    private static final String RESUME_DAILY_KEY_PREFIX = "resume:daily:";
    private static final String RESUME_QUOTA_HOLD_PREFIX = "resume:quota:hold:";
    private static final String RESUME_QUOTA_REFUNDED_PREFIX = "resume:quota:refunded:";
    private static final int RESUME_BASE_MAX_DAILY = 5;
    private static final Duration RESUME_QUOTA_MEMO_TTL = Duration.ofHours(24L);
    private static final Duration RESUME_TASK_TIMEOUT = Duration.ofMinutes(30L);
    private static final String QUOTA_HOLD_EXTRA = "EXTRA";
    private static final String QUOTA_HOLD_DAILY = "DAILY";
    private static final ThreadPoolExecutor ASYNC_EXECUTOR = new ThreadPoolExecutor(2, 4, 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>(20), new ThreadPoolExecutor.AbortPolicy());
    private static final ThreadPoolExecutor REVIEW_CLASSIFIER_EXECUTOR = new ThreadPoolExecutor(1, 2, 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>(200), runnable -> {
        Thread thread = new Thread(runnable, "review-classifier");
        thread.setDaemon(true);
        return thread;
    }, new ThreadPoolExecutor.DiscardOldestPolicy());
    private static final ThreadPoolExecutor PRECHECK_EXECUTOR = new ThreadPoolExecutor(2, 4, 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>(20), new ThreadPoolExecutor.AbortPolicy());
    private final Map<Long, CompletableFuture<PrecheckResult>> pendingPrechecks = new ConcurrentHashMap<Long, CompletableFuture<PrecheckResult>>();
    private final StringRedisTemplate stringRedisTemplate;
    private final InterviewSessionMapper interviewSessionMapper;
    private final InterviewMessageMapper interviewMessageMapper;
    private final QuestionMapper questionMapper;
    private final DeepSeekService deepSeekService;
    private final ObjectMapper objectMapper;
    private final RedisUtil redisUtil;
    private final CheckinService checkinService;
    private final UserMapper userMapper;
    private final ResumeOptimizationMapper resumeOptimizationMapper;
    private final ApplicationContext applicationContext;
    private final InterviewFeatureProperties interviewFeatureProperties;
    private static final float M = 52.0f;
    private static final float PW = PDRectangle.A4.getWidth();
    private static final float PH = PDRectangle.A4.getHeight();
    private static final float CW = PW - 104.0f;
    private static final int C_DARK = 1976635;
    private static final int C_GRAY = 6583435;
    private static final int C_LIGHT = 9741240;
    private static final int C_BLUE = 2450411;
    private static final int C_GREEN = 366185;
    private static final int C_AMBER = 14251782;
    private static final int C_RED = 14427686;
    private static final int C_PURPLE = 8141549;

    public CreateInterviewSessionResponse createSession(Long userId, CreateInterviewSessionRequest request) {
        if (userId == null) {
            throw new BusinessException(401, "\u672a\u767b\u5f55");
        }
        String mode = this.normalizeMode(request.getMode());
        String style = this.normalizeStyle(request.getStyle());
        String algorithmDirection = this.trimToNull(request.getAlgorithmDirection());
        if ("ALGORITHM".equals(mode) && algorithmDirection == null) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1aalgorithmDirection \u4e0d\u80fd\u4e3a\u7a7a");
        }
        String jobTitle = this.resolveJobTitle(mode, request.getJobTitle(), algorithmDirection);
        String jdText = this.resolveJdText(mode, request.getJdText(), algorithmDirection);
        String resumeContext = this.resolveResumeContext(userId, request);
        InterviewFeatureFlags featureFlags = this.resolveFeatureFlagsForNewSession(userId);
        String simulationMode = this.resolveSimulationMode(request.getSimulationMode(), featureFlags);
        InterviewScene scene = InterviewScene.of(request.getTargetLevel(), request.getInterviewRound(), request.getTargetCompany());
        boolean quotaExhausted = this.consumeInterviewQuota(userId);
        if (quotaExhausted) {
            throw new BusinessException(429, "\u4eca\u65e5\u9762\u8bd5\u6b21\u6570\u5df2\u7528\u5b8c\uff0c\u660e\u65e5\u6062\u590d");
        }
        // 13-A：创建面试改变今日额度/场次，首页摘要缓存写后失效
        DashboardCacheSupport.invalidate(this.stringRedisTemplate, userId);
        List<String> algoFlowSteps = this.resolveAlgoFlowSteps(mode, style, algorithmDirection);
        Long sessionId = this.stringRedisTemplate.opsForValue().increment(SESSION_ID_KEY);
        Long messageId = this.stringRedisTemplate.opsForValue().increment(MESSAGE_ID_KEY);
        if (sessionId == null || messageId == null) {
            throw new BusinessException(500, "\u670d\u52a1\u5668\u5185\u90e8\u9519\u8bef");
        }
        LocalDateTime now = LocalDateTime.now();
        String createdAt = now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        String title = jobTitle + " - \u6a21\u62df\u9762\u8bd5";
        String sessionCode = this.buildSessionCode(now, sessionId);
        SessionStageFlow stageFlow = this.buildStageFlow(mode, algoFlowSteps);
        String openingBrief = this.buildOpeningPlan(mode, stageFlow);
        String welcomeText = this.buildWelcomeText(mode, style, scene, stageFlow);
        PrecheckResult precheckResult = new PrecheckResult();
        this.persistSession(userId, sessionId, sessionCode, title, mode, style, welcomeText, jdText, resumeContext, algorithmDirection, algoFlowSteps, now, simulationMode, featureFlags, scene, precheckResult);
        this.advancePhase(sessionId, InterviewPhase.PRECHECK);
        this.schedulePrecheck(sessionId, jobTitle, jdText, resumeContext, scene);
        CreateInterviewSessionResponse response = new CreateInterviewSessionResponse();
        response.setSessionId(sessionId);
        response.setSessionCode(sessionCode);
        response.setTitle(title);
        response.setMode(mode);
        response.setStatus("IN_PROGRESS");
        response.setQuotaExhausted(Boolean.valueOf(quotaExhausted));
        response.setWelcomeText(welcomeText);
        response.setAlgoFlow(this.buildAlgoFlow(mode, algoFlowSteps));
        response.setStageFlow(stageFlow);
        response.setFirstMessage(null);
        response.setInterviewPhase(InterviewPhase.PRECHECK.name());
        response.setSimulationMode(simulationMode);
        response.setFeatureFlags(featureFlags);
        this.applyScene(response, scene);
        boolean training = SIMULATION_MODE_TRAINING.equals(simulationMode);
        response.setHintRemaining(Integer.valueOf(training ? 2 : 0));
        response.setRephraseRemaining(Integer.valueOf(training ? 2 : 0));
        response.setPrecheck(this.buildPendingPrecheckPayload());
        return response;
    }

    private CompletableFuture<PrecheckResult> schedulePrecheck(Long sessionId, String jobTitle, String jdText, String resumeContext, InterviewScene scene) {
        CompletableFuture<PrecheckResult> future;
        try {
            future = CompletableFuture.supplyAsync(() -> {
                PrecheckResult result = this.runPrecheck(jobTitle, jdText, resumeContext, scene);
                this.persistPrecheckArtifacts(sessionId, result);
                return result;
            }, PRECHECK_EXECUTOR);
        }
        catch (RejectedExecutionException ex) {
            PrecheckResult fallback = new PrecheckResult();
            this.persistPrecheckArtifacts(sessionId, fallback);
            return CompletableFuture.completedFuture(fallback);
        }
        this.pendingPrechecks.put(sessionId, future);
        future.whenComplete((ignored, error) -> this.pendingPrechecks.remove(sessionId));
        return future;
    }

    void persistPrecheckArtifacts(Long sessionId, PrecheckResult result) {
        String sessionKey = SESSION_KEY_PREFIX + sessionId;
        if ("true".equals(this.asString(this.stringRedisTemplate.opsForHash().get(sessionKey, "precheckCommitted")))) {
            return;
        }
        InterviewPhase activePhase = InterviewPhase.from(this.stringRedisTemplate.opsForHash().get(sessionKey, FIELD_INTERVIEW_PHASE));
        if (activePhase != null && activePhase != InterviewPhase.PRECHECK && activePhase != InterviewPhase.INIT) {
            return;
        }
        String briefJson = this.serializeJson(result.getBrief() == null ? InterviewBrief.empty() : result.getBrief());
        String coverageJson = this.serializeJson(result.getAbilities() == null ? List.of() : result.getAbilities());
        boolean coverageReady = result.getAbilities() != null && !result.getAbilities().isEmpty();
        HashMap<String, String> payload = new HashMap<String, String>();
        payload.put(FIELD_BRIEF, briefJson);
        payload.put("coveragePlan", coverageJson);
        payload.put("coverageStatus", coverageReady ? "READY" : "EMPTY");
        payload.put(FIELD_PRECHECK_QUESTIONS, this.serializeJson(result.getQuestions() == null ? List.of() : result.getQuestions()));
        payload.put("precheckDegraded", String.valueOf(result.isEmpty()));
        payload.put("precheckStatus", result.isEmpty() ? "EMPTY" : "READY");
        payload.put(FIELD_COVERAGE_DRIVEN, String.valueOf(coverageReady));
        try {
            this.writeSessionPatch(sessionId, payload);
        }
        catch (Exception ex) {
            log.warn("Failed to write precheck artifacts to session hash. sessionId={}, reason={}", sessionId, ex.getMessage());
        }
        try {
            this.interviewSessionMapper.upsertPrecheckArtifacts(sessionId, briefJson, coverageJson);
        }
        catch (Exception ex) {
            log.warn("Failed to persist precheck artifacts. sessionId={}, reason={}", sessionId, ex.getMessage());
        }
    }

    public InterviewPrecheck getPrecheck(Long userId, Long sessionId) {
        Map<Object, Object> sessionData = this.getSessionDataWithPermissionCheck(userId, sessionId);
        return this.buildSessionPrecheck(sessionData);
    }

    private PrecheckResult runPrecheck(String jobTitle, String jdText, String resumeContext, InterviewScene scene) {
        try {
            PrecheckResult result = this.deepSeekService.generateBriefAndCoverage(jobTitle, jdText, resumeContext, scene.describe(), 30000L);
            return result == null ? new PrecheckResult() : result;
        }
        catch (Exception ex) {
            log.warn("Precheck generation failed, degrade to fixed turns. reason={}", ex.getMessage());
            PrecheckResult fallback = new PrecheckResult();
            fallback.setBrief(InterviewBrief.empty());
            return fallback;
        }
    }

    private InterviewPrecheck buildSessionPrecheck(Map<Object, Object> sessionData) {
        InterviewPrecheck payload = new InterviewPrecheck();
        payload.setBrief(this.parseBrief(sessionData.get(FIELD_BRIEF)));
        payload.setAbilities(Boolean.TRUE.equals(this.resolveFeatureFlags(sessionData).getCoverageDriven()) ? this.parseCoveragePlan(sessionData.get("coveragePlan")) : List.of());
        List questions = new ArrayList();
        String rawQuestions = this.trimToNull(this.asString(sessionData.get(FIELD_PRECHECK_QUESTIONS)));
        if (rawQuestions != null) {
            try {
                questions = (List)this.objectMapper.readValue(rawQuestions, new TypeReference<List<PrecheckQuestion>>() {});
            }
            catch (Exception ex) {
                log.warn("Failed to parse precheck questions, treat as empty. reason={}", ex.getMessage());
            }
        }
        payload.setQuestions(questions == null ? new ArrayList() : questions);
        boolean degraded = Boolean.parseBoolean(this.asString(sessionData.get("precheckDegraded")));
        payload.setDegraded(degraded);
        String status = this.trimToNull(this.asString(sessionData.get("precheckStatus")));
        if (status == null) {
            status = degraded ? "EMPTY" : "READY";
        }
        payload.setStatus(status);
        return payload;
    }

    private InterviewPrecheck buildPrecheckPayload(PrecheckResult result) {
        InterviewPrecheck payload = new InterviewPrecheck();
        payload.setBrief(result.getBrief() == null ? InterviewBrief.empty() : result.getBrief());
        payload.setAbilities(result.getAbilities() == null ? new ArrayList() : result.getAbilities());
        payload.setQuestions(result.getQuestions() == null ? new ArrayList() : result.getQuestions());
        boolean degraded = result.isEmpty();
        payload.setDegraded(degraded);
        payload.setDegradedReason(degraded ? "\u8d44\u6599\u9884\u68c0\u672a\u5728\u65f6\u9650\u5185\u5b8c\u6210\uff0c\u5df2\u6309\u56fa\u5b9a\u8f6e\u6b21\u8fdb\u884c" : null);
        payload.setStatus(degraded ? "EMPTY" : "READY");
        return payload;
    }

    private InterviewPrecheck buildPendingPrecheckPayload() {
        InterviewPrecheck payload = new InterviewPrecheck();
        payload.setBrief(InterviewBrief.empty());
        payload.setAbilities(new ArrayList<CoveragePlanItem>());
        payload.setQuestions(new ArrayList<PrecheckQuestion>());
        payload.setDegraded(false);
        payload.setStatus("PENDING");
        return payload;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public PrecheckSubmitResponse submitPrecheck(Long userId, Long sessionId, InterviewPrecheckRequest request) {
        Map sessionData = this.getSessionDataWithPermissionCheck(userId, sessionId);
        if ("FINISHED".equals(this.asString(sessionData.get("status")))) {
            throw new BusinessException("\u4f1a\u8bdd\u5df2\u7ed3\u675f\uff0c\u4e0d\u80fd\u63d0\u4ea4\u8d44\u6599\u9884\u68c0");
        }
        InterviewPhase phase = this.resolvePhase(sessionData);
        if (phase != null && phase != InterviewPhase.PRECHECK) {
            throw new BusinessException(409, "\u8d44\u6599\u9884\u68c0\u5df2\u5b8c\u6210\uff0c\u65e0\u9700\u91cd\u590d\u63d0\u4ea4");
        }
        String submitLock = SESSION_KEY_PREFIX + sessionId + ":precheck-submit";
        if (!Boolean.TRUE.equals(this.stringRedisTemplate.opsForValue().setIfAbsent(submitLock, "1", Duration.ofMinutes(5L)))) {
            throw new BusinessException(409, "\u8bf7\u6c42\u6b63\u5728\u5904\u7406\u4e2d\uff0c\u8bf7\u7a0d\u540e\u91cd\u8bd5");
        }
        try {
            boolean skipped = request == null || Boolean.TRUE.equals(request.getSkipped());
            List<InterviewPrecheckRequest.Answer> answers = request == null || request.getAnswers() == null ? List.of() : request.getAnswers();
            String sessionKey = SESSION_KEY_PREFIX + sessionId;
            this.stringRedisTemplate.opsForHash().put(sessionKey, "precheckAnswers", this.serializeJson(answers));
            this.stringRedisTemplate.opsForHash().put(sessionKey, "precheckSkipped", String.valueOf(skipped));
            if (skipped) {
                this.writeSessionPatch(sessionId, Map.of("precheckCommitted", "true", "precheckSkipped", "true"));
            }
            String mode = this.asString(sessionData.get("mode"));
            String style = this.asString(sessionData.get("style"));
            String jobTitle = this.asString(sessionData.get("title"));
            String jdText = this.asString(sessionData.get("jdText"));
            String resumeContext = this.asString(sessionData.get("resumeContext"));
            InterviewScene scene = this.resolveScene(sessionData);
            List<String> algoSteps = this.parseAlgoFlowSteps(sessionData.get("algoFlowSteps"));
            PrecheckResult awaited = skipped ? null : this.awaitPrecheck(sessionId);
            Map latest = this.stringRedisTemplate.opsForHash().entries((SESSION_KEY_PREFIX + sessionId));
            Map effectiveSession = latest == null || latest.isEmpty() ? sessionData : latest;
            boolean coverageActive = this.isCoverageDrivenEnabled(effectiveSession);
            HashMap<String, String> frozen = new HashMap<String, String>();
            frozen.put("precheckCommitted", "true");
            frozen.put("precheckSkipped", String.valueOf(skipped));
            frozen.put(FIELD_COVERAGE_DRIVEN, String.valueOf(coverageActive));
            if ("PENDING".equals(this.asString(effectiveSession.get("precheckStatus")))) {
                frozen.put("precheckStatus", "EMPTY");
            }
            if (!coverageActive) {
                frozen.put("coverageStatus", "EMPTY");
            }
            this.writeSessionPatch(sessionId, frozen);
            effectiveSession.putAll(frozen);
            int plannedTurns = this.resolveTurnPolicy(effectiveSession).getTurnLimit();
            SessionStageFlow stageFlow = this.buildStageFlow(mode, algoSteps, plannedTurns);
            String openingBrief = this.buildOpeningPlan(mode, stageFlow, plannedTurns);
            InterviewBrief confirmedBrief = this.parseBrief(effectiveSession.get(FIELD_BRIEF));
            if (confirmedBrief == null) {
                confirmedBrief = InterviewBrief.empty();
            }
            confirmedBrief.setAnswers(answers);
            String confirmedJson = this.serializeJson(confirmedBrief);
            this.stringRedisTemplate.opsForHash().put(sessionKey, FIELD_BRIEF, confirmedJson);
            this.interviewSessionMapper.upsertPrecheckArtifacts(sessionId, confirmedJson, this.serializeJson(this.parseCoveragePlan(effectiveSession.get("coveragePlan"))));
            effectiveSession.put(FIELD_BRIEF, confirmedJson);
            Object firstContent = this.buildFirstQuestion(mode, jobTitle, style, algoSteps, scene, openingBrief);
            InterviewTurnPlan.TurnGoal firstGoal = this.resolveTurnPolicy(effectiveSession).getTurnPlan().goalOf(1);
            if (firstGoal != null && firstGoal.getAbility() != null) {
                firstContent = "\u6211\u662f\u672c\u573a\u9762\u8bd5\u5b98\uff0c\u4eca\u5929\u6309" + scene.summary() + "\u7684\u573a\u666f\u8fdb\u884c\u9762\u8bd5\u3002\u672c\u573a" + openingBrief + "\u3002\u7b2c\u4e00\u95ee\uff1a\u8bf7\u7ed3\u5408\u4f60\u81ea\u5df1\u7684\u7ecf\u5386\uff0c\u8bf4\u660e\u300c" + firstGoal.getAbility() + "\u300d\u7684\u57fa\u672c\u539f\u7406\u548c\u4f7f\u7528\u573a\u666f\u3002";
            }
            try {
                String aiContent = this.deepSeekService.generateOpeningQuestion(jobTitle, mode, style, jdText, resumeContext, this.buildOpeningContext(scene, effectiveSession, answers, awaited) + "\uff1b\u7b2c\u4e00\u95ee\u5fc5\u987b\u56f4\u7ed5\uff1a" + this.buildTurnGoalBrief(this.resolveTurnPolicy(effectiveSession), 1), openingBrief);
                if (aiContent != null && !aiContent.isBlank()) {
                    firstContent = this.sanitizeOpening(aiContent);
                }
            }
            catch (Exception ex) {
                log.warn("AI opening generation failed after precheck, fallback to template. sessionId={}, reason={}", sessionId, ex.getMessage());
            }
            LocalDateTime now = LocalDateTime.now();
            String createdAt = now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            Long messageId = this.nextMessageId();
            this.persistFirstMessage(sessionId, messageId, (String)firstContent, createdAt);
            this.persistRuntimePatch(sessionId, Map.of(FIELD_COVERAGE_DRIVEN, String.valueOf(this.isCoverageDrivenEnabled(effectiveSession))));
            this.advancePhase(sessionId, InterviewPhase.OPENING);
            PrecheckSubmitResponse response = new PrecheckSubmitResponse();
            response.setSessionId(sessionId);
            response.setFirstMessage(this.buildFirstMessage(messageId, (String)firstContent, createdAt));
            response.setBrief(this.parseBrief(effectiveSession.get(FIELD_BRIEF)));
            response.setCoveragePlan(this.parseCoveragePlan(effectiveSession.get("coveragePlan")));
            response.setSkipped(skipped);
            response.setInterviewPhase(InterviewPhase.OPENING.name());
            PrecheckSubmitResponse precheckSubmitResponse = response;
            return precheckSubmitResponse;
        }
        finally {
            this.stringRedisTemplate.delete(submitLock);
        }
    }

    private Map<Object, Object> effectiveSessionPrecheck(Map<Object, Object> sessionData) {
        Map latest = this.stringRedisTemplate.opsForHash().entries((SESSION_KEY_PREFIX + this.resolveSessionIdFromData(sessionData)));
        return latest == null || latest.isEmpty() ? sessionData : latest;
    }

    private Long resolveSessionIdFromData(Map<Object, Object> sessionData) {
        return ServiceUtils.toLongOrNull(sessionData.get("id"));
    }

    private PrecheckResult awaitPrecheck(Long sessionId) {
        CompletableFuture<PrecheckResult> future = this.pendingPrechecks.get(sessionId);
        if (future == null) {
            return null;
        }
        try {
            return future.get(5000L, TimeUnit.MILLISECONDS);
        }
        catch (Exception ex) {
            log.info("Precheck not ready within budget, continue with degraded context. sessionId={}", sessionId);
            return null;
        }
    }

    private String buildOpeningContext(InterviewScene scene, Map<Object, Object> sessionData, List<InterviewPrecheckRequest.Answer> answers, PrecheckResult awaited) {
        InterviewBrief brief;
        StringBuilder sb = new StringBuilder(scene.describe());
        InterviewBrief interviewBrief = brief = awaited != null && awaited.getBrief() != null ? awaited.getBrief() : this.parseBrief(sessionData.get(FIELD_BRIEF));
        if (brief != null && brief.getSummary() != null && !brief.getSummary().isBlank()) {
            sb.append("\uff1b\u5df2\u786e\u8ba4\u7684\u5019\u9009\u4eba\u753b\u50cf\uff1a").append(brief.getSummary());
        }
        StringBuilder answered = new StringBuilder();
        for (InterviewPrecheckRequest.Answer answer : answers) {
            String text;
            if (answer == null || (text = this.trimToNull(answer.getAnswer())) == null) continue;
            if (answered.length() > 0) {
                answered.append("\uff1b");
            }
            answered.append(text);
        }
        if (answered.length() > 0) {
            sb.append("\uff1b\u5019\u9009\u4eba\u8865\u5145\u8bf4\u660e\uff1a").append((CharSequence)answered);
        }
        return sb.toString();
    }

    private InterviewBrief parseBrief(Object raw) {
        String json = this.trimToNull(this.asString(raw));
        if (json == null) {
            return InterviewBrief.empty();
        }
        try {
            InterviewBrief brief = (InterviewBrief)this.objectMapper.readValue(json, InterviewBrief.class);
            return brief == null ? InterviewBrief.empty() : brief;
        }
        catch (Exception ex) {
            log.warn("Failed to parse brief, treat as empty. reason={}", ex.getMessage());
            return InterviewBrief.empty();
        }
    }

    private String truncateForPrompt(String text, int max) {
        String value = this.trimToNull(text);
        if (value == null) {
            return "\u65e0";
        }
        return value.length() <= max ? value : value.substring(0, max) + "\u2026";
    }

    public CreateInterviewSessionResponse createRetrainSession(Long userId, RetrainSessionRequest request) {
        if (request == null || request.getSourceSessionId() == null) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1asourceSessionId \u4e0d\u80fd\u4e3a\u7a7a");
        }
        Long sourceSessionId = request.getSourceSessionId();
        Map<Object, Object> source = this.getSessionDataWithPermissionCheck(userId, sourceSessionId);
        if (source == null || source.isEmpty()) {
            throw new BusinessException(404, "\u6765\u6e90\u4f1a\u8bdd\u4e0d\u5b58\u5728\u6216\u65e0\u6743\u8bbf\u95ee");
        }
        String ability = this.resolveRetrainAbility(request.getAbility(), source);
        if (ability == null) {
            throw new BusinessException("\u6765\u6e90\u4f1a\u8bdd\u91cc\u6ca1\u6709\u53ef\u7eed\u7ec3\u7684\u80fd\u529b\u9879\uff0c\u65e0\u6cd5\u521b\u5efa\u4e13\u9879\u7ec3\u4e60");
        }
        boolean quotaExhausted = this.consumeInterviewQuota(userId);
        if (quotaExhausted) {
            throw new BusinessException("\u4eca\u65e5\u9762\u8bd5\u6b21\u6570\u5df2\u7528\u5b8c\uff0c\u660e\u5929\u518d\u6765\u6216\u8054\u7cfb\u7ba1\u7406\u5458\u53d1\u653e\u989d\u5916\u6b21\u6570");
        }
        // 13-A：创建专项续练同样消耗额度，失效首页摘要
        DashboardCacheSupport.invalidate(this.stringRedisTemplate, userId);
        String mode = this.defaultString(this.asString(source.get("mode")), "COMPREHENSIVE");
        String style = this.defaultString(this.asString(source.get("style")), "GUIDED");
        String simulationMode = this.resolveStoredSimulationMode(source);
        InterviewFeatureFlags featureFlags = this.resolveFeatureFlags(source);
        InterviewScene scene = this.resolveScene(source);
        String jdText = this.asString(source.get("jdText"));
        String resumeContext = this.asString(source.get("resumeContext"));
        String title = ability + "\u4e13\u9879 - \u6a21\u62df\u9762\u8bd5";
        Long sessionId = this.stringRedisTemplate.opsForValue().increment(SESSION_ID_KEY);
        if (sessionId == null) {
            throw new BusinessException(500, "\u670d\u52a1\u5668\u5185\u90e8\u9519\u8bef");
        }
        LocalDateTime now = LocalDateTime.now();
        String sessionCode = this.buildSessionCode(now, sessionId);
        List<String> algoFlowSteps = this.parseAlgoFlowSteps(source.get("algoFlowSteps"));
        this.persistSession(userId, sessionId, sessionCode, title, mode, style, this.buildRetrainWelcomeText(ability), jdText, resumeContext, "", algoFlowSteps, now, simulationMode, featureFlags, scene, new PrecheckResult(), sourceSessionId, ability);
        HashMap<String, String> sessionPayload = new HashMap<String, String>();
        sessionPayload.put("precheckStatus", "EMPTY");
        sessionPayload.put("coverageStatus", "EMPTY");
        sessionPayload.put(FIELD_COVERAGE_DRIVEN, "false");
        this.stringRedisTemplate.opsForHash().putAll((SESSION_KEY_PREFIX + sessionId), sessionPayload);
        SessionStageFlow stageFlow = this.buildStageFlow(mode, algoFlowSteps, 3);
        String openingBrief = this.buildOpeningPlan(mode, stageFlow, 3);
        Object firstContent = "\u6211\u662f\u672c\u573a\u4e13\u9879\u9762\u8bd5\u5b98\u3002\u672c\u573a" + openingBrief + "\u3002\u7b2c\u4e00\u95ee\uff1a\u8bf7\u8bf4\u660e\u300c" + ability + "\u300d\u7684\u57fa\u672c\u539f\u7406\u53ca\u9002\u7528\u6761\u4ef6\u3002";
        try {
            String aiContent = this.deepSeekService.generateOpeningQuestion(ability, mode, style, jdText, resumeContext, this.buildRetrainOpeningContext(ability, scene), openingBrief);
            if (aiContent != null && !aiContent.isBlank()) {
                firstContent = this.sanitizeOpening(aiContent);
            }
        }
        catch (Exception ex) {
            log.warn("Retrain opening generation failed, fallback to template. sessionId={}, reason={}", sessionId, ex.getMessage());
        }
        LocalDateTime messageTime = LocalDateTime.now();
        String createdAt = messageTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        Long messageId = this.nextMessageId();
        this.persistFirstMessage(sessionId, messageId, (String)firstContent, createdAt);
        this.advancePhase(sessionId, InterviewPhase.OPENING);
        CreateInterviewSessionResponse response = new CreateInterviewSessionResponse();
        response.setSessionId(sessionId);
        response.setSessionCode(sessionCode);
        response.setTitle(title);
        response.setMode(mode);
        response.setStatus("IN_PROGRESS");
        response.setQuotaExhausted(Boolean.valueOf(false));
        response.setWelcomeText(this.buildRetrainWelcomeText(ability));
        response.setAlgoFlow(this.buildAlgoFlow(mode, algoFlowSteps));
        response.setStageFlow(stageFlow);
        response.setFirstMessage(this.buildFirstMessage(messageId, (String)firstContent, createdAt));
        response.setInterviewPhase(InterviewPhase.OPENING.name());
        response.setSimulationMode(simulationMode);
        response.setFeatureFlags(featureFlags);
        this.applyScene(response, scene);
        boolean training = SIMULATION_MODE_TRAINING.equals(simulationMode);
        response.setHintRemaining(Integer.valueOf(training ? 2 : 0));
        response.setRephraseRemaining(Integer.valueOf(training ? 2 : 0));
        response.setRetrainAbility(ability);
        response.setRetrainSourceSessionId(sourceSessionId);
        return response;
    }

    String resolveRetrainAbility(String requested, Map<Object, Object> source) {
        String explicit = this.trimToNull(requested);
        if (explicit != null) {
            return explicit;
        }
        for (CoveragePlanItem item : this.parseCoveragePlan(source.get("coveragePlan"))) {
            if (item == null || item.getAbility() == null || Boolean.TRUE.equals(item.getCovered())) continue;
            return item.getAbility();
        }
        for (CoveragePlanItem item : this.parseCoveragePlan(source.get("coveragePlan"))) {
            if (item == null || item.getAbility() == null) continue;
            return item.getAbility();
        }
        String evaluationJson = this.trimToNull(this.asString(source.get("evaluation")));
        if (evaluationJson != null) {
            try {
                EvaluateInterviewResponse evaluation = (EvaluateInterviewResponse)this.objectMapper.readValue(evaluationJson, EvaluateInterviewResponse.class);
                List<EvaluateInterviewResponse.DimensionScore> dimensions = this.selectSampleAnswerTargets(evaluation);
                if (!dimensions.isEmpty()) {
                    return dimensions.get(0).getName();
                }
            }
            catch (Exception ex) {
                log.warn("Failed to resolve retrain ability from evaluation. reason={}", ex.getMessage());
            }
        }
        return null;
    }

    private String buildRetrainOpeningContext(String ability, InterviewScene scene) {
        return scene.describe() + "\uff1b\u672c\u573a\u662f\u4e13\u9879\u7eed\u7ec3\uff0c\u53ea\u56f4\u7ed5\u300c" + ability + "\u300d\u8fd9\u4e00\u9879\u80fd\u529b\u5c55\u5f00\uff0c\u4e0d\u8981\u6269\u6563\u5230\u5176\u4ed6\u80fd\u529b\u3002";
    }

    private String buildRetrainWelcomeText(String ability) {
        return "\u8fd9\u662f\u4e00\u573a\u9488\u5bf9\u300c" + ability + "\u300d\u7684\u4e13\u9879\u7eed\u7ec3\uff0c\u5171 3 \u8f6e\uff0c\u5206\u522b\u4ece\u539f\u7406\u3001\u843d\u5730\u3001\u53d6\u820d\u4e09\u4e2a\u89d2\u5ea6\u8ffd\u95ee\u540c\u4e00\u9879\u80fd\u529b\u3002\u51c6\u5907\u597d\u540e\u6211\u4eec\u5f00\u59cb\u3002";
    }

    boolean consumeInterviewQuota(Long userId) {
        boolean consumedExtra;
        boolean bl = consumedExtra = this.userMapper.decrementExtraInterviewQuota(userId) > 0;
        if (consumedExtra) {
            return false;
        }
        String dailyKey = "interview:daily:" + userId + ":" + String.valueOf(LocalDate.now());
        Long dailyCount = this.redisUtil.incrementWithExpiry(dailyKey, Duration.ofDays(1L));
        int baseMaxDaily = this.checkinService.getContinuousDays(userId) >= 7 ? 7 : 6;
        return dailyCount != null && dailyCount > (long)baseMaxDaily;
    }

    public RelatedQuestionsResponse getRelatedQuestions(Long userId, Long sessionId, String ability) {
        this.getSessionDataWithPermissionCheck(userId, sessionId);
        RelatedQuestionsResponse response = new RelatedQuestionsResponse();
        String target = this.trimToNull(ability);
        if (target == null) {
            Map<Object, Object> source = this.getSessionDataWithPermissionCheck(userId, sessionId);
            target = this.resolveRetrainAbility(null, source);
        }
        response.setAbility(target);
        response.setPracticePath("/app/practice");
        if (target == null) {
            response.setCount(0);
            return response;
        }
        List<String> keywords = this.extractAbilityKeywords(target);
        ArrayList<RelatedQuestionsResponse.Question> matched = new ArrayList<RelatedQuestionsResponse.Question>();
        for (String keyword : keywords) {
            List<Map<String, Object>> rows = this.questionMapper.searchByKeyword(keyword, 5);
            if (rows == null) continue;
            for (Map<String, Object> row : rows) {
                RelatedQuestionsResponse.Question question = new RelatedQuestionsResponse.Question();
                question.setId(ServiceUtils.toLongOrNull(row.get("id")));
                question.setModuleId(ServiceUtils.toLongOrNull(row.get("moduleId")));
                String stem = this.asString(row.get("stem"));
                question.setStem(stem == null ? null : (stem.length() > 80 ? stem.substring(0, 80) : stem));
                question.setDifficulty(ServiceUtils.toIntegerOrNull(row.get("difficulty")));
                question.setMatchedKeyword(keyword);
                boolean duplicated = matched.stream().anyMatch(existing -> existing.getId() != null && existing.getId().equals(question.getId()));
                if (duplicated) continue;
                matched.add(question);
            }
            if (matched.size() < 8) continue;
            break;
        }
        response.setQuestions(matched);
        response.setCount(matched.size());
        return response;
    }

    List<String> extractAbilityKeywords(String ability) {
        ArrayList<String> keywords = new ArrayList<String>();
        String trimmed = this.trimToNull(ability);
        if (trimmed == null) {
            return keywords;
        }
        String cleaned = trimmed.replaceAll("[\u4e0e\u548c\u3001\uff0c,\u53ca\u4ee5\u7684\u7b49]", " ").trim();
        for (String part : cleaned.split("\\s+")) {
            String word = part.trim();
            if (word.length() < 2 || keywords.contains(word)) continue;
            keywords.add(word);
        }
        for (String word : new ArrayList<String>(keywords)) {
            if (word.length() < 5) continue;
            String prefix = word.substring(0, 3);
            String suffix = word.substring(word.length() - 3);
            if (!keywords.contains(prefix)) {
                keywords.add(prefix);
            }
            if (keywords.contains(suffix)) continue;
            keywords.add(suffix);
        }
        if (keywords.isEmpty() && trimmed.length() >= 2) {
            keywords.add(trimmed.substring(0, Math.min(4, trimmed.length())));
        }
        if (keywords.isEmpty()) {
            keywords.add(trimmed);
        }
        return keywords.size() > 5 ? keywords.subList(0, 5) : keywords;
    }

    private void scheduleSampleAnswers(Long sessionId, Map<Object, Object> sessionData, EvaluateInterviewResponse evaluation) {
        if (!Boolean.TRUE.equals(this.resolveFeatureFlags(sessionData).getPrescriptionReport())) {
            return;
        }
        List<EvaluateInterviewResponse.DimensionScore> targets = this.selectSampleAnswerTargets(evaluation);
        if (targets.isEmpty()) {
            return;
        }
        String jobTitle = this.asString(sessionData.get("title"));
        String jdSummary = this.truncateForPrompt(this.asString(sessionData.get("jdText")), 100);
        String queueKey = "interview:sample-queue:" + sessionId;
        try {
            this.stringRedisTemplate.opsForValue().set(queueKey, "1", Duration.ofMinutes(5L));
            CompletableFuture.runAsync(() -> {
                for (EvaluateInterviewResponse.DimensionScore dimension : targets) {
                    try {
                        this.generateSampleAnswerIfAbsent(sessionId, sessionData, dimension, jobTitle, jdSummary);
                    }
                    catch (Exception ex) {
                        log.warn("Sample answer generation failed. sessionId={}, dimension={}, reason={}", new Object[]{sessionId, dimension.getName(), ex.getMessage()});
                    }
                }
            }, ASYNC_EXECUTOR).whenComplete((ignored, failure) -> this.stringRedisTemplate.delete(queueKey));
        }
        catch (RuntimeException ex) {
            log.warn("Could not schedule sample answers. sessionId={}", sessionId, ex);
        }
    }

    List<EvaluateInterviewResponse.DimensionScore> selectSampleAnswerTargets(EvaluateInterviewResponse evaluation) {
        return evaluation == null || evaluation.getDimensions() == null ? List.of() : this.sampleTargets(evaluation.getDimensions());
    }

    private List<EvaluateInterviewResponse.DimensionScore> sampleTargets(List<EvaluateInterviewResponse.DimensionScore> dimensions) {
        return dimensions.stream().filter(this::hasSampleEvidence).sorted(Comparator.comparingInt(EvaluateInterviewResponse.DimensionScore::getScore)).limit(2L).toList();
    }

    private SampleAnswerResponse.Item generateSampleAnswerIfAbsent(Long sessionId, Map<Object, Object> sessionData, EvaluateInterviewResponse.DimensionScore dimension, String jobTitle, String jdSummary) {
        if (!this.hasSampleEvidence(dimension)) {
            return this.sampleState("INSUFFICIENT", "\u672c\u7ef4\u5ea6\u7f3a\u5c11\u4f5c\u7b54\u8bc1\u636e\uff0c\u65e0\u6cd5\u7ed9\u51fa\u53c2\u8003\u8868\u8fbe");
        }
        String dimensionName = dimension.getName();
        String cacheKey = SAMPLE_ANSWER_KEY_PREFIX + sessionId + ":" + dimensionName;
        SampleAnswerResponse.Item cached = this.readStoredSampleAnswer(sessionId, sessionData, dimensionName);
        if (cached != null && "READY".equals(cached.getStatus())) {
            return cached;
        }
        Boolean first = this.stringRedisTemplate.opsForValue().setIfAbsent(cacheKey, "PENDING", Duration.ofMinutes(5L));
        if (first == null || !first.booleanValue()) {
            return cached;
        }
        try {
            ArrayList<String> quotes = new ArrayList<String>();
            if (dimension.getEvidence() != null) {
                for (EvaluateInterviewResponse.EvidenceItem evidence : dimension.getEvidence().stream().limit(2L).toList()) {
                    if (evidence == null || this.trimToNull(evidence.getQuote()) == null) continue;
                    quotes.add(evidence.getQuote());
                }
            }
            DeepSeekService.SampleAnswer answer = this.deepSeekService.generateSampleAnswer(dimensionName, dimension.getComment(), quotes, jobTitle, jdSummary);
            SampleAnswerResponse.Item item = new SampleAnswerResponse.Item();
            if (answer == null || this.trimToNull(answer.getContent()) == null || answer.getKeyPoints() == null || answer.getKeyPoints().size() != 3 || answer.getContent().codePointCount(0, answer.getContent().length()) < 60 || answer.getContent().codePointCount(0, answer.getContent().length()) > 120) {
                throw new IllegalStateException("\u53c2\u8003\u8868\u8fbe\u9700\u5305\u542b\u4e09\u8981\u7d20\uff0c\u6b63\u658760\u81f3120\u5b57");
            }
            item.setStatus("READY");
            item.setContent(answer.getContent());
            item.setKeyPoints(answer.getKeyPoints());
            item.setEvidenceQuotes(quotes);
            String json = this.serializeJson(item);
            this.stringRedisTemplate.opsForValue().set(cacheKey, json, SAMPLE_ANSWER_TTL);
            this.appendSampleAnswerToSession(sessionId, dimensionName, item);
            return item;
        }
        catch (Exception ex) {
            this.stringRedisTemplate.delete(cacheKey);
            log.warn("Sample answer generation error. sessionId={}, dimension={}, reason={}", new Object[]{sessionId, dimensionName, ex.getMessage()});
            SampleAnswerResponse.Item error = this.sampleState("ERROR", "\u751f\u6210\u5931\u8d25\uff0c\u70b9\u51fb\u91cd\u8bd5");
            this.appendSampleAnswerToSession(sessionId, dimensionName, error);
            return error;
        }
    }

    private SampleAnswerResponse.Item readSampleAnswerItem(String cacheKey) {
        Object raw = this.stringRedisTemplate.opsForValue().get(cacheKey);
        if (raw == null) {
            return null;
        }
        String text = this.asString(raw);
        if (text == null || text.isBlank() || "PENDING".equals(text)) {
            SampleAnswerResponse.Item pending = new SampleAnswerResponse.Item();
            pending.setStatus("PENDING");
            return pending;
        }
        try {
            return (SampleAnswerResponse.Item)this.objectMapper.readValue(text, SampleAnswerResponse.Item.class);
        }
        catch (Exception ex) {
            log.warn("Failed to parse sample answer cache. reason={}", ex.getMessage());
            return null;
        }
    }

    private void appendSampleAnswerToSession(Long sessionId, String dimensionName, SampleAnswerResponse.Item item) {
        String json = this.serializeJson(item);
        this.stringRedisTemplate.opsForHash().put((SESSION_KEY_PREFIX + sessionId), ("sampleAnswer:" + dimensionName), json);
        String jsonPath = "$." + this.serializeJson(dimensionName);
        this.interviewSessionMapper.putReportAdviceItem(sessionId, jsonPath, json);
    }

    private boolean hasSampleEvidence(EvaluateInterviewResponse.DimensionScore dimension) {
        return dimension != null && dimension.getScore() != null && !Boolean.TRUE.equals(dimension.getEvidenceInsufficient()) && dimension.getEvidence() != null && dimension.getEvidence().stream().anyMatch(e -> e != null && this.trimToNull(e.getQuote()) != null);
    }

    private SampleAnswerResponse.Item sampleState(String status, String message) {
        SampleAnswerResponse.Item item = new SampleAnswerResponse.Item();
        item.setStatus(status);
        item.setMessage(message);
        return item;
    }

    private SampleAnswerResponse.Item readStoredSampleAnswer(Long sessionId, Map<Object, Object> sessionData, String name) {
        String summary;
        SampleAnswerResponse.Item cached = this.readSampleAnswerItem(SAMPLE_ANSWER_KEY_PREFIX + sessionId + ":" + name);
        if (cached != null && ("READY".equals(cached.getStatus()) || "PENDING".equals(cached.getStatus()))) {
            return cached;
        }
        Object single = this.stringRedisTemplate.opsForHash().get((SESSION_KEY_PREFIX + sessionId), ("sampleAnswer:" + name));
        if (single != null) {
            try {
                return (SampleAnswerResponse.Item)this.objectMapper.readValue(this.asString(single), SampleAnswerResponse.Item.class);
            }
            catch (Exception exception) {
                // empty catch block
            }
        }
        if ((summary = this.trimToNull(this.asString(sessionData.get(FIELD_SAMPLE_ANSWERS)))) == null) {
            Map<String, Object> row = this.interviewSessionMapper.selectSessionById(sessionId);
            String string = summary = row == null ? null : this.trimToNull(this.asString(row.get("report_advice_json")));
        }
        if (summary != null) {
            try {
                Map all = (Map)this.objectMapper.readValue(summary, new TypeReference<Map<String, Object>>() {});
                Object value = all.get(name);
                if (value != null) {
                    SampleAnswerResponse.Item item;
                    if (value instanceof String) {
                        String text = (String)value;
                        item = (SampleAnswerResponse.Item)this.objectMapper.readValue(text, SampleAnswerResponse.Item.class);
                    } else {
                        item = (SampleAnswerResponse.Item)this.objectMapper.convertValue(value, SampleAnswerResponse.Item.class);
                    }
                    return item;
                }
            }
            catch (Exception ex) {
                log.warn("Invalid persisted sample answer. sessionId={}", sessionId);
            }
        }
        return cached;
    }

    private Map<String, Object> sampleAdvicePayload(Long sessionId) {
        LinkedHashMap<String, Object> payload = new LinkedHashMap<String, Object>();
        try {
            Map parsed;
            Object raw = this.stringRedisTemplate.opsForHash().get((SESSION_KEY_PREFIX + sessionId), FIELD_SAMPLE_ANSWERS);
            String existing = this.trimToNull(this.asString(raw));
            if (existing != null && (parsed = (Map)this.objectMapper.readValue(existing, new TypeReference<Map<String, Object>>() {})) != null) {
                payload.putAll(parsed);
            }
        }
        catch (Exception ex) {
            log.warn("Failed to read sample answer summary. sessionId={}, reason={}", sessionId, ex.getMessage());
        }
        return payload;
    }

    public SampleAnswerResponse getSampleAnswers(Long userId, Long sessionId) {
        Map<Object, Object> sessionData = this.getSessionDataWithPermissionCheck(userId, sessionId);
        SampleAnswerResponse response = new SampleAnswerResponse();
        if (!Boolean.TRUE.equals(this.resolveFeatureFlags(sessionData).getPrescriptionReport())) {
            return response;
        }
        sessionData = new HashMap<Object, Object>(sessionData);
        List<EvaluateInterviewResponse.DimensionScore> dimensions = this.sampleDimensions(userId, sessionId, sessionData);
        List queued = Boolean.TRUE.equals(this.stringRedisTemplate.hasKey(("interview:sample-queue:" + sessionId))) ? this.sampleTargets(dimensions) : List.of();
        for (EvaluateInterviewResponse.DimensionScore dimension : dimensions) {
            SampleAnswerResponse.Item item = this.readStoredSampleAnswer(sessionId, sessionData, dimension.getName());
            if (item == null) {
                item = !this.hasSampleEvidence(dimension) ? this.sampleState("INSUFFICIENT", "\u672c\u7ef4\u5ea6\u7f3a\u5c11\u4f5c\u7b54\u8bc1\u636e\uff0c\u65e0\u6cd5\u7ed9\u51fa\u53c2\u8003\u8868\u8fbe") : (queued.contains(dimension) ? this.pendingSampleAnswer() : this.sampleState("AVAILABLE", "\u5c55\u5f00\u53ef\u751f\u6210\u53c2\u8003\u8868\u8fbe"));
            }
            response.getItems().put(dimension.getName(), item);
            response.setTotalCount(response.getTotalCount() + 1);
            if (item == null || !"READY".equals(item.getStatus())) continue;
            response.setReadyCount(response.getReadyCount() + 1);
        }
        return response;
    }

    private SampleAnswerResponse.Item pendingSampleAnswer() {
        SampleAnswerResponse.Item item = new SampleAnswerResponse.Item();
        item.setStatus("PENDING");
        return item;
    }

    public SampleAnswerResponse.Item generateSampleAnswerOnDemand(Long userId, Long sessionId, GenerateSampleAnswerRequest request) {
        String dimensionName;
        Map<Object, Object> sessionData = this.getSessionDataWithPermissionCheck(userId, sessionId);
        if (!Boolean.TRUE.equals(this.resolveFeatureFlags(sessionData).getPrescriptionReport())) {
            throw new BusinessException(403, "\u53c2\u8003\u8868\u8fbe\u529f\u80fd\u5f53\u524d\u672a\u5f00\u653e");
        }
        String string = dimensionName = request == null ? null : this.trimToNull(request.getDimension());
        if (dimensionName == null) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1adimension \u4e0d\u80fd\u4e3a\u7a7a");
        }
        sessionData = new HashMap<Object, Object>(sessionData);
        List<EvaluateInterviewResponse.DimensionScore> dimensions = this.sampleDimensions(userId, sessionId, sessionData);
        EvaluateInterviewResponse.DimensionScore target = null;
        for (EvaluateInterviewResponse.DimensionScore dimension : dimensions) {
            if (dimension == null || !dimensionName.equals(this.trimToNull(dimension.getName()))) continue;
            target = dimension;
            break;
        }
        if (target == null) {
            throw new BusinessException(404, "\u8be5\u7ef4\u5ea6\u4e0d\u5728\u672c\u573a\u8bc4\u4f30\u7ed3\u679c\u4e2d");
        }
        SampleAnswerResponse.Item item = this.generateSampleAnswerIfAbsent(sessionId, sessionData, target, this.asString(sessionData.get("title")), this.truncateForPrompt(this.asString(sessionData.get("jdText")), 100));
        return item != null ? item : this.pendingSampleAnswer();
    }

    private List<EvaluateInterviewResponse.DimensionScore> sampleDimensions(Long userId, Long sessionId, Map<Object, Object> sessionData) {
        Map<String, Object> row = this.interviewSessionMapper.selectSampleReport(sessionId);
        String json = null;
        if (row != null && !row.isEmpty()) {
            if (!userId.equals(ServiceUtils.toLongOrNull(row.get("user_id")))) {
                throw new BusinessException(403, "\u65e0\u6743\u67e5\u770b\u8be5\u9762\u8bd5\u8bb0\u5f55");
            }
            json = this.trimToNull(this.asString(row.get("evaluation")));
            String summary = this.trimToNull(this.asString(row.get("report_advice_json")));
            if (summary != null) {
                sessionData.put(FIELD_SAMPLE_ANSWERS, summary);
            }
        }
        sessionData.putIfAbsent(FIELD_SAMPLE_ANSWERS, "{}");
        if (json == null) {
            json = this.trimToNull(this.asString(sessionData.get("evaluation")));
        }
        if (json == null) {
            throw new BusinessException(409, "\u8be5\u9762\u8bd5\u5c1a\u672a\u751f\u6210\u8bc4\u4f30\u62a5\u544a");
        }
        try {
            EvaluateInterviewResponse report = (EvaluateInterviewResponse)this.objectMapper.readValue(json, EvaluateInterviewResponse.class);
            if (report != null && report.getDimensions() != null) {
                return report.getDimensions().stream().filter(d -> d != null && this.trimToNull(d.getName()) != null).toList();
            }
            return List.of();
        }
        catch (Exception ex) {
            log.warn("Failed to parse sample report. sessionId={}", sessionId);
            throw new BusinessException(500, "\u8bc4\u4f30\u62a5\u544a\u89e3\u6790\u5931\u8d25");
        }
    }

    private void enterReverseQaPhase(Long sessionId, Map<Object, Object> sessionData, String nowText, String mode) {
        String sessionKey = SESSION_KEY_PREFIX + sessionId;
        HashMap<String, String> payload = new HashMap<String, String>();
        payload.put("currentTurn", String.valueOf(this.defaultTurn(sessionData) + 1));
        payload.put(FIELD_REVERSE_QA_STATUS, "PENDING");
        payload.put(FIELD_INTERVIEW_PHASE, InterviewPhase.REVERSE_QA.name());
        payload.put("updatedAt", nowText);
        try {
            this.writeSessionPatch(sessionId, payload);
        }
        catch (Exception ex) {
            log.warn("Failed to enter reverse QA phase. sessionId={}, reason={}", sessionId, ex.getMessage());
        }
        this.advancePhase(sessionId, InterviewPhase.REVERSE_QA);
        Integer turnNo = this.parseInteger(sessionData.get("currentTurn"));
        if (turnNo == null || turnNo < 1) {
            turnNo = 1;
        }
        Long messageId = this.nextMessageId();
        this.persistMessage(sessionId, messageId, "system", "SYSTEM", turnNo, "\u4e3b\u4f53\u95ee\u7b54\u5df2\u7ed3\u675f\uff0c\u73b0\u5728\u8f6e\u5230\u4f60\u4e86\uff1a\u53ef\u4ee5\u95ee\u9762\u8bd5\u5b98 1 \u4e2a\u95ee\u9898\uff0c\u4e5f\u53ef\u4ee5\u76f4\u63a5\u8df3\u8fc7\u8fdb\u5165\u8bc4\u4f30\u3002", null, null, false, nowText);
        this.scheduleReverseQuestions(sessionId, sessionData);
    }

    private void scheduleReverseQuestions(Long sessionId, Map<Object, Object> sessionData) {
        try {
            String jobTitle = this.asString(sessionData.get("title"));
            String jdText = this.asString(sessionData.get("jdText"));
            InterviewBrief brief = this.parseBrief(sessionData.get(FIELD_BRIEF));
            String briefSummary = brief == null ? null : brief.getSummary();
            ArrayList<String> abilities = new ArrayList<String>();
            for (CoveragePlanItem item : this.parseCoveragePlan(sessionData.get("coveragePlan"))) {
                if (item == null || item.getAbility() == null) continue;
                abilities.add(item.getAbility());
            }
            CompletableFuture.runAsync(() -> {
                List<String> suggestions = this.deepSeekService.generateReverseQuestions(jobTitle, jdText, briefSummary, abilities);
                if (suggestions == null || suggestions.isEmpty()) {
                    suggestions = this.fallbackReverseQuestions();
                }
                String json = this.serializeJson(suggestions);
                HashMap<String, String> payload = new HashMap<String, String>();
                payload.put(FIELD_REVERSE_QA_SUGGESTIONS, json);
                payload.put(FIELD_REVERSE_QA_STATUS, "READY");
                try {
                    this.writeSessionPatch(sessionId, payload);
                }
                catch (Exception ex) {
                    log.warn("Failed to save reverse QA suggestions. sessionId={}, reason={}", sessionId, ex.getMessage());
                }
                try {
                    HashMap<String, List<String>> record = new HashMap<String, List<String>>();
                    record.put("suggestions", suggestions);
                    this.interviewSessionMapper.patchReverseQa(sessionId, this.serializeJson(record));
                }
                catch (Exception ex) {
                    log.warn("Failed to persist reverse QA suggestions. sessionId={}, reason={}", sessionId, ex.getMessage());
                }
            }, PRECHECK_EXECUTOR);
        }
        catch (Exception ex) {
            log.warn("Failed to schedule reverse QA suggestions. sessionId={}", sessionId, ex);
        }
    }

    public InterviewReverseQaResponse getReverseQa(Long userId, Long sessionId) {
        Map<Object, Object> sessionData = this.getSessionDataWithPermissionCheck(userId, sessionId);
        InterviewReverseQaResponse response = new InterviewReverseQaResponse();
        response.setSuggestions(this.parseStringList(sessionData.get(FIELD_REVERSE_QA_SUGGESTIONS)));
        response.setSubmittedQuestion(this.trimToNull(this.asString(sessionData.get(FIELD_REVERSE_QA_USER))));
        response.setSkipped(Boolean.parseBoolean(this.asString(sessionData.get(FIELD_REVERSE_QA_SKIPPED))));
        response.setAnswer(this.asString(sessionData.get("reverseQaAnswer")));
        response.setFeedbackStatus(this.defaultString(this.asString(sessionData.get("reverseFeedbackStatus")), Boolean.TRUE.equals(response.getSkipped()) ? "SKIPPED" : "NONE"));
        response.setQuality(this.asString(sessionData.get("reverseFeedbackQuality")));
        response.setComment(this.asString(sessionData.get("reverseFeedbackComment")));
        String status = this.trimToNull(this.asString(sessionData.get(FIELD_REVERSE_QA_STATUS)));
        response.setStatus(status == null ? "PENDING" : status);
        InterviewPhase phase = this.resolvePhase(sessionData);
        response.setInterviewPhase(phase == null ? null : phase.name());
        return response;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public FinishInterviewResponse submitReverseQa(Long userId, Long sessionId, InterviewReverseQaRequest request) {
        Map<Object, Object> sessionData = this.getSessionDataWithPermissionCheck(userId, sessionId);
        InterviewPhase phase = this.resolvePhase(sessionData);
        if (phase != null && phase != InterviewPhase.REVERSE_QA) {
            throw new BusinessException(409, "\u5f53\u524d\u4e0d\u5728\u53cd\u95ee\u73af\u8282\uff0c\u65e0\u9700\u63d0\u4ea4");
        }
        String submitLock = SESSION_KEY_PREFIX + sessionId + ":reverse-submit";
        if (!Boolean.TRUE.equals(this.stringRedisTemplate.opsForValue().setIfAbsent(submitLock, "1", Duration.ofMinutes(5L)))) {
            throw new BusinessException(409, "\u8bf7\u6c42\u6b63\u5728\u5904\u7406\u4e2d\uff0c\u8bf7\u7a0d\u540e\u91cd\u8bd5");
        }
        try {
            boolean skipped;
            Map<Object, Object> latestSubmission = this.getSessionDataWithPermissionCheck(userId, sessionId);
            if ("FINISHED".equals(this.asString(latestSubmission.get("status")))) {
                throw new BusinessException(409, "\u4f1a\u8bdd\u5df2\u7ed3\u675f");
            }
            String question = request == null ? null : this.trimToNull(request.getQuestion());
            boolean bl = skipped = request != null && Boolean.TRUE.equals(request.getSkipped());
            if (question == null && !skipped) {
                throw new BusinessException("\u8bf7\u5199\u4e0b\u4f60\u7684\u53cd\u95ee\uff0c\u6216\u9009\u62e9\u8df3\u8fc7\u53cd\u95ee");
            }
            HashMap<String, String> payload = new HashMap<String, String>();
            if (question != null) {
                payload.put(FIELD_REVERSE_QA_USER, question);
            }
            payload.put(FIELD_REVERSE_QA_SKIPPED, String.valueOf(skipped));
            payload.put(FIELD_REVERSE_QA_STATUS, "SUBMITTED");
            try {
                this.writeSessionPatch(sessionId, payload);
            }
            catch (Exception ex) {
                log.warn("Failed to save reverse QA submission. sessionId={}, reason={}", sessionId, ex.getMessage());
            }
            this.persistReverseQa(sessionId, question, skipped);
            String reverseAnswer = skipped ? null : this.deepSeekService.answerReverseQuestion(question);
            HashMap<String, String> feedback = new HashMap<String, String>();
            feedback.put("reverseFeedbackStatus", skipped ? "SKIPPED" : "PENDING");
            if (reverseAnswer != null) {
                feedback.put("reverseQaAnswer", reverseAnswer);
                this.persistMessage(sessionId, this.nextMessageId(), "assistant", "REVERSE_ANSWER", this.defaultTurn(sessionData), reverseAnswer, null, null, false, LocalDateTime.now().toString());
            }
            this.writeSessionPatch(sessionId, feedback);
            this.interviewSessionMapper.patchReverseQa(sessionId, this.serializeJson(feedback));
            if (!skipped) {
                this.scheduleReverseFeedback(sessionId, question);
            }
            FinishInterviewRequest finishRequest = new FinishInterviewRequest();
            finishRequest.setReason(skipped ? "\u8df3\u8fc7\u53cd\u95ee" : "\u5df2\u5b8c\u6210\u53cd\u95ee");
            FinishInterviewResponse finished = this.finishSession(userId, sessionId, finishRequest);
            finished.setReverseAnswer(reverseAnswer);
            FinishInterviewResponse finishInterviewResponse = finished;
            return finishInterviewResponse;
        }
        finally {
            this.stringRedisTemplate.delete(submitLock);
        }
    }

    public InterviewReverseQaResponse retryReverseFeedback(Long userId, Long sessionId) {
        Map<Object, Object> session = this.getSessionDataWithPermissionCheck(userId, sessionId);
        String question = this.trimToNull(this.asString(session.get(FIELD_REVERSE_QA_USER)));
        if (question == null || Boolean.parseBoolean(this.asString(session.get(FIELD_REVERSE_QA_SKIPPED)))) {
            throw new BusinessException(409, "\u672c\u573a\u672a\u63d0\u4ea4\u53cd\u95ee\uff0c\u65e0\u9700\u751f\u6210\u70b9\u8bc4");
        }
        if (!"READY".equals(this.asString(session.get("reverseFeedbackStatus")))) {
            this.scheduleReverseFeedback(sessionId, question);
        }
        return this.getReverseQa(userId, sessionId);
    }

    private void scheduleReverseFeedback(Long sessionId, String question) {
        String lock = SESSION_KEY_PREFIX + sessionId + ":reverse-feedback-lock";
        if (!Boolean.TRUE.equals(this.stringRedisTemplate.opsForValue().setIfAbsent(lock, "1", Duration.ofMinutes(3L)))) {
            return;
        }
        this.writeSessionPatch(sessionId, Map.of("reverseFeedbackStatus", "PENDING"));
        try {
            PRECHECK_EXECUTOR.execute(() -> {
                HashMap<String, String> result = new HashMap<String, String>();
                try {
                    Map<String, Object> generated = this.deepSeekService.generateReverseFeedback(question);
                    if (generated == null || generated.get("comment") == null) {
                        throw new IllegalStateException("\u53cd\u95ee\u70b9\u8bc4\u4e3a\u7a7a");
                    }
                    result.put("reverseFeedbackStatus", "READY");
                    result.put("reverseFeedbackQuality", this.defaultString(this.asString(generated.get("quality")), "fair"));
                    result.put("reverseFeedbackComment", this.asString(generated.get("comment")));
                }
                catch (Exception ex) {
                    result.put("reverseFeedbackStatus", "ERROR");
                    result.put("reverseFeedbackComment", "\u53cd\u95ee\u70b9\u8bc4\u751f\u6210\u5931\u8d25\uff0c\u53ef\u91cd\u8bd5");
                }
                try {
                    this.writeSessionPatch(sessionId, result);
                    this.interviewSessionMapper.patchReverseQa(sessionId, this.serializeJson(result));
                }
                finally {
                    this.stringRedisTemplate.delete(lock);
                }
            });
        }
        catch (RejectedExecutionException ex) {
            this.stringRedisTemplate.delete(lock);
            Map<String, String> failed = Map.of("reverseFeedbackStatus", "ERROR");
            this.writeSessionPatch(sessionId, failed);
            this.interviewSessionMapper.patchReverseQa(sessionId, this.serializeJson(failed));
        }
    }

    List<String> fallbackReverseQuestions() {
        return List.of("\u8fd9\u4e2a\u5c97\u4f4d\u534a\u5e74\u540e\u4f1a\u88ab\u7528\u4ec0\u4e48\u6807\u51c6\u8861\u91cf\u505a\u5f97\u597d\u4e0d\u597d\uff1f", "\u56e2\u961f\u5728\u6280\u672f\u9009\u578b\u4e0a\u6700\u5bb9\u6613\u51fa\u73b0\u5206\u6b67\u7684\u5730\u65b9\u662f\u4ec0\u4e48\uff0c\u901a\u5e38\u600e\u4e48\u5b9a\u4e0b\u6765\uff1f", "\u5982\u679c\u6211\u5165\u804c\uff0c\u524d\u4e09\u4e2a\u6708\u4f60\u6700\u5e0c\u671b\u6211\u5148\u5543\u4e0b\u54ea\u4e00\u5757\uff1f");
    }

    private void persistReverseQa(Long sessionId, String question, boolean skipped) {
        try {
            HashMap<String, Object> payload = new HashMap<String, Object>();
            payload.put("suggestions", this.parseStringList(this.stringRedisTemplate.opsForHash().get((SESSION_KEY_PREFIX + sessionId), FIELD_REVERSE_QA_SUGGESTIONS)));
            payload.put("submittedQuestion", question);
            payload.put("skipped", skipped);
            payload.put("submittedAt", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
            this.interviewSessionMapper.patchReverseQa(sessionId, this.serializeJson(payload));
        }
        catch (Exception ex) {
            log.warn("Failed to persist reverse QA record. sessionId={}, reason={}", sessionId, ex.getMessage());
        }
    }

    private List<String> parseStringList(Object raw) {
        ArrayList<String> list = new ArrayList<String>();
        String json = this.trimToNull(this.asString(raw));
        if (json == null) {
            return list;
        }
        try {
            List<String> parsed = this.objectMapper.readValue(json, new TypeReference<List<String>>() {});
            if (parsed != null) {
                for (String item : parsed) {
                    if (this.trimToNull(item) == null) continue;
                    list.add(item);
                }
            }
        }
        catch (Exception ex) {
            log.warn("Failed to parse reverse QA suggestions, treat as empty. reason={}", ex.getMessage());
        }
        return list;
    }

    public InterviewSessionDetailResponse getSessionInfo(Long userId, Long sessionId) {
        Map<Object, Object> sessionData = this.getSessionDataWithPermissionCheck(userId, sessionId);
        InterviewSessionDetailResponse response = new InterviewSessionDetailResponse();
        response.setSessionId(this.parseLong(sessionData.get("id")));
        response.setSessionCode(this.asString(sessionData.get("sessionCode")));
        response.setTitle(this.asString(sessionData.get("title")));
        String mode = this.asString(sessionData.get("mode"));
        response.setMode(mode);
        response.setStyle(this.asString(sessionData.get("style")));
        response.setStatus(this.asString(sessionData.get("status")));
        response.setWelcomeText(this.asString(sessionData.get("welcomeText")));
        response.setAlgoFlow(this.buildSessionDetailAlgoFlow(mode, sessionData.get("algoCurrentStep"), sessionData.get("algoFlowSteps")));
        response.setStageFlow(this.buildStageFlow(mode, this.parseAlgoFlowSteps(sessionData.get("algoFlowSteps")), this.resolveTurnPolicy(sessionData).getTurnLimit()));
        response.setStartedAt(this.asString(sessionData.get("startedAt")));
        response.setFinishedAt(this.asString(sessionData.get("finishedAt")));
        response.setContextIncomplete(this.isContextIncomplete(sessionData));
        InterviewPhase phase = this.resolvePhase(sessionData);
        response.setInterviewPhase(phase == null ? null : phase.name());
        response.setSimulationMode(this.resolveStoredSimulationMode(sessionData));
        response.setFeatureFlags(this.resolveFeatureFlags(sessionData));
        response.setPrecheck(this.buildSessionPrecheck(sessionData));
        this.applyScene(response, this.resolveScene(sessionData));
        response.setHintRemaining(this.resolveActionRemaining(sessionData, ACTION_HINT));
        response.setRephraseRemaining(this.resolveActionRemaining(sessionData, ACTION_REPHRASE));
        response.setQuestionDurations(this.resolveQuestionDurations(sessionData));
        response.setTurnPlan(this.buildTurnPlanResponse(sessionData));
        response.setTrainingSummary(this.resolveTrainingSummary(sessionId, sessionData));
        response.setRetrain(this.isRetrainSession(sessionData));
        response.setRetrainFromSessionId(this.resolveRetrainSourceSessionId(sessionData));
        response.setDegraded(this.isSessionDegraded(sessionData));
        response.setDegradedReason(this.isSessionDegraded(sessionData) ? "\u8d44\u6599\u9884\u68c0\u672a\u5b8c\u6210\u6216\u529f\u80fd\u4f4d\u672a\u653e\u5f00\uff0c\u672c\u573a\u6309\u56fa\u5b9a\u8f6e\u6b21\u8fdb\u884c\uff0c\u8bc4\u5206\u4e0d\u53c2\u8003\u5c97\u4f4d\u80fd\u529b\u8986\u76d6\u6e05\u5355" : null);
        return response;
    }

    InterviewScene resolveScene(Map<Object, Object> sessionData) {
        if (sessionData == null) {
            return InterviewScene.defaults();
        }
        return InterviewScene.of(this.asString(sessionData.get(FIELD_TARGET_LEVEL)), this.asString(sessionData.get(FIELD_INTERVIEW_ROUND)), this.asString(sessionData.get(FIELD_TARGET_COMPANY)));
    }

    private void applyScene(CreateInterviewSessionResponse response, InterviewScene scene) {
        response.setTargetLevel(scene.getLevel());
        response.setInterviewRound(scene.getRound());
        response.setTargetCompany(scene.getCompany());
    }

    private void applyScene(InterviewSessionDetailResponse response, InterviewScene scene) {
        response.setTargetLevel(scene.getLevel());
        response.setInterviewRound(scene.getRound());
        response.setTargetCompany(scene.getCompany());
    }

    private boolean isContextIncomplete(Map<Object, Object> sessionData) {
        return Boolean.parseBoolean(this.asString(sessionData.get("contextIncomplete")));
    }

    private void ensureContextComplete(Map<Object, Object> sessionData) {
        if (!this.isContextIncomplete(sessionData)) {
            return;
        }
        throw new BusinessException(409, "\u4f1a\u8bdd\u4e0a\u4e0b\u6587\u4e0d\u5b8c\u6574\uff08\u7b80\u5386\u4e0e\u5c97\u4f4d\u4fe1\u606f\u5df2\u8fc7\u671f\uff09\uff0c\u8bf7\u8865\u5145\u7b80\u5386\u4e0e JD \u540e\u7ee7\u7eed\uff0c\u6216\u65b0\u5efa\u9762\u8bd5");
    }

    InterviewPhase resolvePhase(Map<Object, Object> sessionData) {
        return InterviewPhase.from(sessionData == null ? null : sessionData.get(FIELD_INTERVIEW_PHASE));
    }

    private void ensureAnswerablePhase(Long sessionId, Map<Object, Object> sessionData) {
        InterviewPhase phase = this.resolvePhase(sessionData);
        if (phase == null) {
            return;
        }
        if (phase == InterviewPhase.REVERSE_QA) {
            throw new BusinessException(409, "\u5df2\u8fdb\u5165\u53cd\u95ee\u73af\u8282\uff0c\u8bf7\u5148\u63d0\u4ea4\u6216\u8df3\u8fc7\u53cd\u95ee");
        }
        if (phase == InterviewPhase.EVALUATING) {
            throw new BusinessException(409, "\u672c\u573a\u5df2\u8fdb\u5165\u8bc4\u4f30\u9636\u6bb5\uff0c\u4e0d\u80fd\u7ee7\u7eed\u4f5c\u7b54");
        }
        if (phase == InterviewPhase.PRECHECK) {
            throw new BusinessException(409, "\u8bf7\u5148\u5b8c\u6210\u8d44\u6599\u9884\u68c0\uff0c\u6216\u76f4\u63a5\u8df3\u8fc7\u9884\u68c0\u5f00\u59cb\u9762\u8bd5");
        }
        if (phase == InterviewPhase.INIT) {
            this.advancePhase(sessionId, InterviewPhase.OPENING);
        }
    }

    private void beginQaPhase(Long sessionId) {
        String key = SESSION_KEY_PREFIX + sessionId;
        InterviewPhase current = InterviewPhase.from(this.stringRedisTemplate.opsForHash().get(key, FIELD_INTERVIEW_PHASE));
        if (current == InterviewPhase.OPENING) {
            this.advancePhase(sessionId, InterviewPhase.QA);
        }
    }

    boolean advancePhase(Long sessionId, InterviewPhase target) {
        if (sessionId == null || target == null) {
            return false;
        }
        String key = SESSION_KEY_PREFIX + sessionId;
        InterviewPhase current = InterviewPhase.from(this.stringRedisTemplate.opsForHash().get(key, FIELD_INTERVIEW_PHASE));
        if (current == target) {
            return true;
        }
        if (current != null && !current.canAdvanceTo(target)) {
            log.warn("Illegal interview phase transition rejected. sessionId={}, from={}, to={}", new Object[]{sessionId, current, target});
            return false;
        }
        if (current == null) {
            log.info("Initializing interview phase for legacy session. sessionId={}, to={}", sessionId, target);
        }
        String updatedAt = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        HashMap<String, String> payload = new HashMap<String, String>();
        payload.put(FIELD_INTERVIEW_PHASE, target.name());
        payload.put("phaseUpdatedAt", updatedAt);
        this.stringRedisTemplate.opsForHash().putAll(key, payload);
        try {
            this.interviewSessionMapper.updateInterviewPhase(sessionId, target.name());
        }
        catch (Exception ex) {
            log.warn("Failed to persist interview phase. sessionId={}, phase={}, reason={}", new Object[]{sessionId, target, ex.getMessage()});
        }
        return true;
    }

    InterviewTurnPolicy resolveTurnPolicy(Map<Object, Object> sessionData) {
        boolean retrain = this.isRetrainSession(sessionData);
        return InterviewTurnPolicy.of(retrain, 6, this.resolveTurnPlan(sessionData, retrain));
    }

    InterviewTurnPlan resolveTurnPlan(Map<Object, Object> sessionData, boolean retrain) {
        if (retrain) {
            return InterviewTurnPlan.forRetrain(this.defaultString(this.asString(sessionData.get(FIELD_RETRAIN_ABILITY)), this.asString(sessionData.get("title"))));
        }
        if (!this.isCoverageDrivenEnabled(sessionData)) {
            return InterviewTurnPlan.fixed(6);
        }
        List<CoveragePlanItem> items = this.parseCoveragePlan(sessionData.get("coveragePlan"));
        ArrayList<String> abilities = new ArrayList<String>();
        for (CoveragePlanItem item : items) {
            if (item == null || item.getAbility() == null || item.getAbility().isBlank()) continue;
            abilities.add(item.getAbility());
        }
        if (abilities.isEmpty()) {
            return InterviewTurnPlan.fixed(6);
        }
        InterviewTurnPlan plan = InterviewTurnPlan.fromAbilities(abilities);
        for (int turn = 1; turn <= plan.getTotalTurns(); ++turn) {
            String actual = this.trimToNull(this.asString(sessionData.get("turnAbility:" + turn)));
            if (actual == null) continue;
            plan = plan.withAbility(turn, actual);
        }
        return plan;
    }

    boolean isCoverageDrivenEnabled(Map<Object, Object> sessionData) {
        Object marker;
        InterviewFeatureFlags flags = this.resolveFeatureFlags(sessionData);
        if (!this.interviewFeatureProperties.getCoverageDriven().isEnabled() || flags != null && Boolean.FALSE.equals(flags.getCoverageDriven())) {
            return false;
        }
        Object object = marker = sessionData == null ? null : sessionData.get(FIELD_COVERAGE_DRIVEN);
        if (marker != null) {
            return Boolean.parseBoolean(this.asString(marker)) && !this.parseCoveragePlan(sessionData.get("coveragePlan")).isEmpty();
        }
        return !this.parseCoveragePlan(sessionData == null ? null : sessionData.get("coveragePlan")).isEmpty();
    }

    boolean isSessionDegraded(Map<Object, Object> sessionData) {
        return !this.isRetrainSession(sessionData) && !this.isCoverageDrivenEnabled(sessionData);
    }

    String buildTurnGoalBrief(InterviewTurnPolicy policy, Integer turnNo) {
        InterviewTurnPlan.TurnGoal goal;
        InterviewTurnPlan plan = policy == null ? null : policy.getTurnPlan();
        InterviewTurnPlan.TurnGoal turnGoal = goal = plan == null ? null : plan.goalOf(turnNo);
        if (goal == null) {
            return null;
        }
        String ability = goal.getAbility() == null ? "\u672c\u573a\u7efc\u5408\u8ffd\u95ee\uff08\u4e0d\u7ed1\u5b9a\u5355\u4e00\u80fd\u529b\u9879\uff09" : goal.getAbility();
        return "\u672c\u8f6e\u8003\u5bdf\u80fd\u529b\u9879\uff1a" + ability + "\uff1b\u8003\u5bdf\u89d2\u5ea6\uff1a" + goal.getAngleLabel();
    }

    void markCoverageProgress(Long sessionId, Map<Object, Object> sessionData, Integer turnNo, InterviewTurnPolicy policy, String reviewType) {
        this.markCoverageProgress(sessionId, sessionData, turnNo, policy, reviewType, "POSITIVE".equals(reviewType) ? "COMPLETE" : (reviewType == null ? "NONE" : "PARTIAL"));
    }

    private void markCoverageProgress(Long sessionId, Map<Object, Object> sessionData, Integer turnNo, InterviewTurnPolicy policy, String reviewType, String coverage) {
        InterviewTurnPlan.TurnGoal goal;
        if (sessionId == null || turnNo == null) {
            return;
        }
        InterviewTurnPlan plan = policy == null ? null : policy.getTurnPlan();
        InterviewTurnPlan.TurnGoal turnGoal = goal = plan == null ? null : plan.goalOf(turnNo);
        if (goal == null || goal.getAbility() == null) {
            return;
        }
        List<CoveragePlanItem> items = this.parseCoveragePlan(sessionData.get("coveragePlan"));
        if (items.isEmpty()) {
            return;
        }
        int covered = 0;
        boolean changed = false;
        for (CoveragePlanItem item : items) {
            if (item.getAbility() == null) continue;
            if (item.getAbility().equals(goal.getAbility()) && (!Boolean.TRUE.equals(item.getCovered()) || reviewType != null)) {
                item.setCovered(Boolean.TRUE.equals(item.getCovered()) || "COMPLETE".equals(coverage));
                item.setTurnNo(turnNo);
                item.setPerformance("PARTIAL".equals(coverage) ? "partial" : this.mapPerformance(reviewType));
                changed = true;
            }
            if (!Boolean.TRUE.equals(item.getCovered())) continue;
            ++covered;
        }
        if (!changed) {
            return;
        }
        String json = this.serializeJson(items);
        HashMap<String, String> payload = new HashMap<String, String>();
        payload.put("coveragePlan", json);
        payload.put("coverageCovered", String.valueOf(covered));
        sessionData.putAll(payload);
        try {
            this.writeSessionPatch(sessionId, payload);
        }
        catch (Exception ex) {
            log.warn("Failed to update coverage progress in Redis. sessionId={}, reason={}", sessionId, ex.getMessage());
        }
        try {
            this.interviewSessionMapper.upsertCoveragePlan(sessionId, json);
        }
        catch (Exception ex) {
            log.warn("Failed to persist coverage progress. sessionId={}, reason={}", sessionId, ex.getMessage());
        }
    }

    private String mapPerformance(String reviewType) {
        if (reviewType == null) {
            return null;
        }
        return switch (reviewType) {
            case "POSITIVE" -> "good";
            case REVIEW_TYPE_IMPROVE -> "weak";
            default -> "fair";
        };
    }

    InterviewTurnPlanResponse buildTurnPlanResponse(Map<Object, Object> sessionData) {
        boolean retrain = this.isRetrainSession(sessionData);
        InterviewTurnPolicy policy = this.resolveTurnPolicy(sessionData);
        InterviewTurnPlan plan = policy.getTurnPlan();
        List<CoveragePlanItem> items = this.parseCoveragePlan(sessionData.get("coveragePlan"));
        InterviewTurnPlanResponse response = new InterviewTurnPlanResponse();
        response.setStrategy(policy.getTurnStrategy());
        response.setTotalTurns(plan == null ? policy.getTurnLimit() : plan.getTotalTurns());
        response.setPlannedAbilities(this.isRetrainSession(sessionData) ? 1 : this.plannedAbilityCount(sessionData));
        response.setCoveredAbilities(this.resolveCoveredCount(sessionData));
        response.setCurrentTurn(this.parseInteger(sessionData.get("currentTurn")));
        ArrayList<InterviewTurnPlanResponse.Goal> goals = new ArrayList<InterviewTurnPlanResponse.Goal>();
        if (plan != null) {
            for (InterviewTurnPlan.TurnGoal goal : plan.getGoals()) {
                InterviewTurnPlanResponse.Goal item = new InterviewTurnPlanResponse.Goal();
                item.setTurnNo(goal.getTurnNo());
                item.setAbility(goal.getAbility());
                item.setAngle(goal.getAngle());
                item.setAngleLabel(goal.getAngleLabel());
                item.setCovered(this.findCoveredFlag(items, goal.getAbility()));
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
            if (item == null || !ability.equals(item.getAbility())) continue;
            return Boolean.TRUE.equals(item.getCovered());
        }
        return false;
    }

    int resolveCoveredCount(Map<Object, Object> sessionData) {
        Integer counter = this.parseInteger(sessionData.get("coverageCovered"));
        if (counter != null) {
            return counter;
        }
        int covered = 0;
        for (CoveragePlanItem item : this.parseCoveragePlan(sessionData.get("coveragePlan"))) {
            if (item == null || !Boolean.TRUE.equals(item.getCovered())) continue;
            ++covered;
        }
        return covered;
    }

    private void recordQuestionDuration(Long sessionId, Integer turnNo, Long durationMs) {
        if (sessionId == null || turnNo == null || durationMs == null || durationMs <= 0L) {
            return;
        }
        long normalized = Math.min(durationMs, Duration.ofHours(4L).toMillis());
        try {
            this.stringRedisTemplate.opsForHash().put((SESSION_KEY_PREFIX + sessionId), (FIELD_DURATION_PREFIX + turnNo), String.valueOf(normalized));
            this.persistRuntimePatch(sessionId, Map.of(FIELD_DURATION_PREFIX + turnNo, String.valueOf(normalized)));
        }
        catch (Exception ex) {
            log.debug("Failed to record question duration. sessionId={}, turnNo={}", sessionId, turnNo);
        }
    }

    Map<Integer, Long> resolveQuestionDurations(Map<Object, Object> sessionData) {
        LinkedHashMap<Integer, Long> durations = new LinkedHashMap<Integer, Long>();
        if (sessionData == null) {
            return durations;
        }
        for (Map.Entry<Object, Object> entry : sessionData.entrySet()) {
            String field = this.asString(entry.getKey());
            if (field == null || !field.startsWith(FIELD_DURATION_PREFIX)) continue;
            Integer turnNo = this.parseInteger(field.substring(FIELD_DURATION_PREFIX.length()));
            Long value = this.parseLong(entry.getValue());
            if (turnNo == null || value == null) continue;
            durations.put(turnNo, value);
        }
        return durations;
    }

    InterviewTrainingSummary resolveTrainingSummary(Long sessionId, Map<Object, Object> sessionData) {
        InterviewTrainingSummary summary = new InterviewTrainingSummary();
        ArrayList<Integer> skippedTurns = new ArrayList<Integer>();
        if (sessionId != null) {
            try {
                List<Map<String, Object>> rows = this.interviewMessageMapper.selectTrainingMessages(sessionId);
                if (rows != null) {
                    for (Map<String, Object> row : rows) {
                        if (row == null) continue;
                        String kind = this.asString(row.get("kind"));
                        if (ACTION_HINT.equalsIgnoreCase(kind)) {
                            summary.setHintCount(summary.getHintCount() + 1);
                            continue;
                        }
                        if (!ACTION_REPHRASE.equalsIgnoreCase(kind)) continue;
                        summary.setSkipCount(summary.getSkipCount() + 1);
                        Integer turnNo = this.parseInteger(row.get("turn_no"));
                        if (turnNo == null) continue;
                        skippedTurns.add(turnNo);
                    }
                }
            }
            catch (Exception ex) {
                log.debug("Failed to load training messages. sessionId={}, reason={}", sessionId, ex.getMessage());
            }
        }
        if (sessionData != null) {
            Integer used;
            if (summary.getHintCount() == 0) {
                used = this.parseInteger(sessionData.get("actionUsed:hint"));
                summary.setHintCount(used == null ? 0 : used);
            }
            if (summary.getSkipCount() == 0) {
                used = this.parseInteger(sessionData.get("actionUsed:rephrase"));
                summary.setSkipCount(used == null ? 0 : used);
            }
        }
        if (!skippedTurns.isEmpty()) {
            List<CoveragePlanItem> plan = this.parseCoveragePlan(sessionData == null ? null : sessionData.get("coveragePlan"));
            for (Integer turnNo : skippedTurns) {
                summary.getSkippedAbilities().add(this.resolveAbilityOfTurn(plan, turnNo));
            }
        }
        return summary;
    }

    private String resolveAbilityOfTurn(List<CoveragePlanItem> plan, Integer turnNo) {
        if (plan != null) {
            for (CoveragePlanItem item : plan) {
                if (item == null || turnNo == null || !turnNo.equals(item.getTurnNo()) || item.getAbility() == null) continue;
                return item.getAbility();
            }
        }
        return turnNo == null ? "\u672a\u8bb0\u5f55\u8f6e\u6b21" : "\u7b2c " + turnNo + " \u8f6e";
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public InterviewActionResponse runAction(Long userId, Long sessionId, InterviewActionRequest request) {
        Map<Object, Object> sessionData = this.getSessionDataWithPermissionCheck(userId, sessionId);
        if ("FINISHED".equals(this.asString(sessionData.get("status")))) {
            throw new BusinessException("\u4f1a\u8bdd\u5df2\u7ed3\u675f\uff0c\u4e0d\u80fd\u4f7f\u7528\u8bad\u7ec3\u52a8\u4f5c");
        }
        String type = this.normalizeActionType(request == null ? null : request.getType());
        if (!Boolean.TRUE.equals(this.resolveFeatureFlags(sessionData).getTrainingMode()) || !SIMULATION_MODE_TRAINING.equals(this.resolveStoredSimulationMode(sessionData))) {
            throw new BusinessException(403, "\u8bad\u7ec3\u52a8\u4f5c\u4ec5\u5728\u8bad\u7ec3\u6a21\u5f0f\u4e0b\u53ef\u7528\uff0c\u5168\u771f\u6a21\u5f0f\u4e0d\u5141\u8bb8\u63d0\u793a\u6216\u6362\u89d2\u5ea6");
        }
        InterviewPhase phase = this.resolvePhase(sessionData);
        if (phase == InterviewPhase.REVERSE_QA || phase == InterviewPhase.EVALUATING) {
            throw new BusinessException(409, "\u5df2\u8fdb\u5165\u53cd\u95ee\u6216\u8bc4\u4f30\u9636\u6bb5\uff0c\u4e0d\u80fd\u518d\u4f7f\u7528\u8bad\u7ec3\u52a8\u4f5c");
        }
        this.ensureContextComplete(sessionData);
        this.ensureAnswerablePhase(sessionId, sessionData);
        Integer turnNo = this.parseInteger(sessionData.get("currentTurn"));
        if (turnNo == null || turnNo < 1) {
            turnNo = 1;
        }
        String actionLock = SESSION_KEY_PREFIX + sessionId + ":turn-lock:" + turnNo;
        Boolean acquired = this.stringRedisTemplate.opsForValue().setIfAbsent(actionLock, "1", Duration.ofMinutes(5L));
        if (!Boolean.TRUE.equals(acquired)) {
            throw new BusinessException(409, "\u672c\u8f6e\u6b63\u5728\u5904\u7406\u4e2d\uff0c\u8bf7\u7a0d\u540e\u91cd\u8bd5");
        }
        try {
            String content;
            int usedCount;
            Map<Object, Object> latest = this.getSessionDataWithPermissionCheck(userId, sessionId);
            if (this.defaultTurn(latest) != turnNo.intValue()) {
                throw new BusinessException(409, "\u9898\u76ee\u5df2\u66f4\u65b0\uff0c\u8bf7\u5237\u65b0\u4f1a\u8bdd");
            }
            if ("FINISHED".equals(this.asString(latest.get("status")))) {
                throw new BusinessException(409, "\u4f1a\u8bdd\u5df2\u7ed3\u675f");
            }
            this.ensureAnswerablePhase(sessionId, latest);
            this.beginQaPhase(sessionId);
            String sessionKey = SESSION_KEY_PREFIX + sessionId;
            String usedField = FIELD_ACTION_USED_PREFIX + type.toLowerCase(Locale.ROOT);
            Integer used = this.parseInteger(this.stringRedisTemplate.opsForHash().get(sessionKey, usedField));
            int n = usedCount = used == null ? 0 : used;
            if (usedCount >= 2) {
                throw new BusinessException(409, "\u672c\u573a" + this.actionLabel(type) + "\u6b21\u6570\u5df2\u7528\u5b8c");
            }
            String question = this.extractQuestionContent(this.findLatestQuestion(userId, sessionId));
            String jobTitle = this.asString(sessionData.get("title"));
            String jdText = this.asString(sessionData.get("jdText"));
            String resumeContext = this.asString(sessionData.get("resumeContext"));
            boolean degraded = false;
            try {
                content = ACTION_HINT.equals(type) ? this.deepSeekService.generateHint(jobTitle, jdText, resumeContext, question, turnNo) : this.deepSeekService.generateRephrase(jobTitle, question + "\n" + this.buildTurnGoalBrief(this.resolveTurnPolicy(sessionData), turnNo) + "\uff1b\u53ea\u56f4\u7ed5\u8fd9\u4e2a\u80fd\u529b\u6362\u89d2\u5ea6\uff0c\u4e0d\u5207\u6362\u80fd\u529b\u3002", turnNo);
                content = this.sanitizeOpening(content);
            }
            catch (Exception ex) {
                log.warn("Training action generation failed, fallback to template. sessionId={}, type={}, reason={}", new Object[]{sessionId, type, ex.getMessage()});
                content = null;
            }
            if (content == null) {
                degraded = true;
                content = ACTION_HINT.equals(type) ? this.buildFallbackHint() : this.buildFallbackRephrase(question);
            }
            LocalDateTime now = LocalDateTime.now();
            String nowText = now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            int messageTurn = turnNo;
            if (ACTION_REPHRASE.equals(type)) {
                this.persistMessage(sessionId, this.nextMessageId(), "user", "SKIP", turnNo, "\uff08\u5df2\u8df3\u8fc7\u672c\u9898\uff09", null, null, false, nowText);
                messageTurn = turnNo + 1;
                InterviewTurnPlan plan = this.resolveTurnPolicy(sessionData).getTurnPlan();
                InterviewTurnPlan.TurnGoal goal = plan.goalOf(turnNo);
                if (goal != null && goal.getAbility() != null) {
                    this.writeSessionPatch(sessionId, Map.of("turnAbility:" + messageTurn, goal.getAbility()));
                }
                if (this.resolveTurnPolicy(sessionData).isTurnLimitReached(turnNo)) {
                    this.enterReverseQaPhase(sessionId, sessionData, nowText, this.asString(sessionData.get("mode")));
                    content = "\u672c\u9898\u5df2\u8df3\u8fc7\uff0c\u4e3b\u4f53\u95ee\u7b54\u7ed3\u675f\u3002\u73b0\u5728\u53ef\u4ee5\u5411\u9762\u8bd5\u5b98\u53cd\u95ee\u3002";
                } else {
                    this.updateSessionProgress(sessionId, messageTurn, messageTurn, false, nowText, this.asString(sessionData.get("mode")));
                }
            }
            Long messageId = this.nextMessageId();
            this.persistMessage(sessionId, messageId, "assistant", type, messageTurn, content, null, null, false, nowText);
            HashMap<String, String> payload = new HashMap<String, String>();
            payload.put(usedField, String.valueOf(usedCount + 1));
            payload.put(FIELD_REVIEW_CAP_PREFIX + turnNo, REVIEW_TYPE_IMPROVE);
            this.writeSessionPatch(sessionId, payload);
            InterviewActionResponse response = new InterviewActionResponse();
            response.setType(type);
            response.setContent(content);
            response.setMessageId(messageId);
            response.setTurnNo(messageTurn);
            response.setRemaining(2 - usedCount - 1);
            response.setCapped(true);
            response.setDegraded(degraded);
            InterviewActionResponse interviewActionResponse = response;
            return interviewActionResponse;
        }
        finally {
            this.stringRedisTemplate.delete(actionLock);
        }
    }

    private String normalizeActionType(String raw) {
        String value = this.trimToNull(raw);
        if (value == null) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1atype \u4e0d\u80fd\u4e3a\u7a7a");
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if (!ACTION_HINT.equals(upper) && !ACTION_REPHRASE.equals(upper)) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1atype \u4ec5\u652f\u6301 HINT/REPHRASE");
        }
        return upper;
    }

    private String actionLabel(String type) {
        return ACTION_HINT.equals(type) ? "\u63d0\u793a" : "\u6362\u89d2\u5ea6";
    }

    private String buildFallbackHint() {
        return "\u5148\u628a\u7ed3\u8bba\u8bf4\u5728\u524d\u9762\uff0c\u518d\u8865\u4e00\u4e2a\u80fd\u91cf\u5316\u7684\u7ec6\u8282\uff08\u6570\u5b57\u3001\u5bf9\u6bd4\u6216\u7ed3\u679c\uff09\uff0c\u6700\u540e\u8bf4\u660e\u4f60\u5f53\u65f6\u505a\u4e86\u4ec0\u4e48\u53d6\u820d\u3002";
    }

    private String buildFallbackRephrase(String question) {
        if (this.trimToNull(question) == null) {
            return "\u6362\u4e2a\u89d2\u5ea6\uff1a\u5982\u679c\u5f53\u65f6\u6761\u4ef6\u53cd\u8fc7\u6765\uff0c\u4f60\u4f1a\u600e\u4e48\u8bbe\u8ba1\uff0c\u4e3a\u4ec0\u4e48\uff1f";
        }
        return "\u6362\u4e2a\u89d2\u5ea6\u95ee\u540c\u4e00\u4ef6\u4e8b\uff1a\u5982\u679c\u91cd\u6765\u4e00\u6b21\uff0c\u4f60\u4f1a\u600e\u4e48\u505a\uff0c\u4e3a\u4ec0\u4e48\uff1f";
    }

    private String findLatestQuestion(Long userId, Long sessionId) {
        List<InterviewSessionMessageResponse> messages = this.getSessionMessages(userId, sessionId, null, 20);
        for (int i = messages.size() - 1; i >= 0; --i) {
            String content;
            InterviewSessionMessageResponse message = messages.get(i);
            if (message == null || !"assistant".equals(message.getRole()) || (content = this.trimToNull(message.getContent())) == null) continue;
            return content;
        }
        return null;
    }

    String extractQuestionContent(String content) {
        String text = content == null ? "" : content.replace("\r\n", "\n");
        for (String marker : new String[]{"### \u4e0b\u4e00\u95ee", "### \u9762\u8bd5\u603b\u7ed3"}) {
            int idx = text.lastIndexOf(marker);
            if (idx < 0) continue;
            return text.substring(idx + marker.length()).trim();
        }
        String review = this.extractReviewContent("assistant", text);
        if (review != null) {
            return text.replace(review, "").replace("### \u56de\u7b54\u70b9\u8bc4", "").trim();
        }
        return text.trim();
    }

    String applyReviewTypeCap(Long sessionId, Integer turnNo, String reviewType) {
        if (reviewType == null || turnNo == null || !"POSITIVE".equals(reviewType)) {
            return reviewType;
        }
        Object cap = this.stringRedisTemplate.opsForHash().get((SESSION_KEY_PREFIX + sessionId), (FIELD_REVIEW_CAP_PREFIX + turnNo));
        return cap == null ? reviewType : REVIEW_TYPE_IMPROVE;
    }

    private int resolveActionRemaining(Map<Object, Object> sessionData, String type) {
        if (!SIMULATION_MODE_TRAINING.equals(this.resolveStoredSimulationMode(sessionData))) {
            return 0;
        }
        Integer used = this.parseInteger(sessionData.get(FIELD_ACTION_USED_PREFIX + type.toLowerCase(Locale.ROOT)));
        int usedCount = used == null ? 0 : used;
        return Math.max(0, 2 - usedCount);
    }

    boolean isRetrainSession(Map<Object, Object> sessionData) {
        return this.parseLong(sessionData == null ? null : sessionData.get(FIELD_RETRAIN_FROM)) != null;
    }

    public InterviewFeatureFlags getFeatureFlags(Long userId) {
        if (userId == null) {
            throw new BusinessException(401, "\u672a\u767b\u5f55");
        }
        return this.resolveFeatureFlagsForNewSession(userId);
    }

    private String resolveSimulationMode(String requested, InterviewFeatureFlags featureFlags) {
        String normalized = this.trimToNull(requested);
        if (normalized == null) {
            return SIMULATION_MODE_FULL;
        }
        String upper = normalized.toUpperCase(Locale.ROOT);
        if (!SIMULATION_MODE_FULL.equals(upper) && !SIMULATION_MODE_TRAINING.equals(upper)) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1asimulationMode \u4ec5\u652f\u6301 FULL_SIM/TRAINING");
        }
        if (SIMULATION_MODE_TRAINING.equals(upper) && !Boolean.TRUE.equals(featureFlags.getTrainingMode())) {
            return SIMULATION_MODE_FULL;
        }
        return upper;
    }

    private String resolveStoredSimulationMode(Map<Object, Object> sessionData) {
        String stored = this.trimToNull(this.asString(sessionData == null ? null : sessionData.get(FIELD_SIMULATION_MODE)));
        if (stored == null) {
            return SIMULATION_MODE_FULL;
        }
        String upper = stored.toUpperCase(Locale.ROOT);
        return SIMULATION_MODE_TRAINING.equals(upper) ? SIMULATION_MODE_TRAINING : SIMULATION_MODE_FULL;
    }

    private InterviewFeatureFlags resolveFeatureFlagsForNewSession(Long userId) {
        InterviewFeatureFlags flags = new InterviewFeatureFlags();
        flags.setCoverageDriven(this.interviewFeatureProperties.inRollout(this.interviewFeatureProperties.getCoverageDriven(), userId));
        flags.setTrainingMode(this.interviewFeatureProperties.inRollout(this.interviewFeatureProperties.getTrainingMode(), userId));
        flags.setPrescriptionReport(this.interviewFeatureProperties.inRollout(this.interviewFeatureProperties.getPrescriptionReport(), userId));
        return flags;
    }

    private InterviewFeatureFlags resolveFeatureFlags(Map<Object, Object> sessionData) {
        if (sessionData == null || sessionData.get(FIELD_FF_COVERAGE_DRIVEN) == null) {
            return this.resolveFeatureFlagsForNewSession(this.parseLong(sessionData == null ? null : sessionData.get("userId")));
        }
        InterviewFeatureFlags flags = new InterviewFeatureFlags();
        flags.setCoverageDriven(Boolean.TRUE.equals(this.parseBoolean(sessionData.get(FIELD_FF_COVERAGE_DRIVEN))));
        flags.setTrainingMode(Boolean.TRUE.equals(this.parseBoolean(sessionData.get(FIELD_FF_TRAINING_MODE))));
        flags.setPrescriptionReport(this.interviewFeatureProperties.getPrescriptionReport().isEnabled() && Boolean.TRUE.equals(this.parseBoolean(sessionData.get(FIELD_FF_PRESCRIPTION_REPORT))));
        flags.setTrainingMode(this.interviewFeatureProperties.getTrainingMode().isEnabled() && Boolean.TRUE.equals(flags.getTrainingMode()));
        flags.setCoverageDriven(this.interviewFeatureProperties.getCoverageDriven().isEnabled() && Boolean.TRUE.equals(flags.getCoverageDriven()));
        return flags;
    }

    private void putFeatureFlags(Map<String, String> payload, InterviewFeatureFlags flags) {
        payload.put(FIELD_FF_COVERAGE_DRIVEN, String.valueOf(Boolean.TRUE.equals(flags.getCoverageDriven())));
        payload.put(FIELD_FF_TRAINING_MODE, String.valueOf(Boolean.TRUE.equals(flags.getTrainingMode())));
        payload.put(FIELD_FF_PRESCRIPTION_REPORT, String.valueOf(Boolean.TRUE.equals(flags.getPrescriptionReport())));
    }

    public InterviewSessionDetailResponse updateSessionContext(Long userId, Long sessionId, UpdateSessionContextRequest request) {
        Map<Object, Object> sessionData = this.getSessionDataWithPermissionCheck(userId, sessionId);
        if ("FINISHED".equals(this.asString(sessionData.get("status")))) {
            throw new BusinessException("\u4f1a\u8bdd\u5df2\u7ed3\u675f\uff0c\u4ec5\u652f\u6301\u53ea\u8bfb\u56de\u653e");
        }
        String resumeText = this.trimToNull(request == null ? null : request.getResumeText());
        String jdText = this.trimToNull(request == null ? null : request.getJdText());
        if (resumeText == null && jdText == null) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1a\u7b80\u5386\u4e0e JD \u4e0d\u80fd\u540c\u65f6\u4e3a\u7a7a");
        }
        HashMap<String, String> payload = new HashMap<String, String>();
        if (resumeText != null) {
            payload.put("resumeContext", resumeText);
        }
        if (jdText != null) {
            payload.put("jdText", jdText);
        }
        this.writeSessionPatch(sessionId, payload);
        this.stringRedisTemplate.opsForHash().delete((SESSION_KEY_PREFIX + sessionId), new Object[]{"contextIncomplete"});
        this.stringRedisTemplate.expire((SESSION_KEY_PREFIX + sessionId), SESSION_TTL);
        try {
            this.interviewSessionMapper.updateContext(sessionId, resumeText, jdText);
        }
        catch (Exception ex) {
            log.error("Failed to persist session context, sessionId={}, reason={}", sessionId, ex.getMessage());
        }
        return this.getSessionInfo(userId, sessionId);
    }

    public List<InterviewSessionMessageResponse> getSessionMessages(Long userId, Long sessionId, Long sinceId, Integer limit) {
        if (sinceId != null && sinceId < 0L) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1asinceId \u975e\u6cd5");
        }
        int normalizedLimit = this.normalizeLimit(limit);
        try {
            return this.doGetSessionMessages(userId, sessionId, sinceId, normalizedLimit);
        }
        catch (BusinessException ex) {
            throw ex;
        }
        catch (Exception ex) {
            log.error("getSessionMessages \u5f02\u5e38 sessionId={}: {}", new Object[]{sessionId, ex.getMessage(), ex});
            throw new BusinessException(500, "\u6570\u636e\u670d\u52a1\u6682\u65f6\u4e0d\u53ef\u7528\uff0c\u8bf7\u7a0d\u540e\u91cd\u8bd5");
        }
    }

    private List<InterviewSessionMessageResponse> doGetSessionMessages(Long userId, Long sessionId, Long sinceId, int normalizedLimit) {
        this.getSessionDataWithPermissionCheck(userId, sessionId);
        String messagesKey = this.buildSessionMessagesKey(sessionId);
        List messageIds = this.stringRedisTemplate.opsForList().range(messagesKey, 0L, -1L);
        if (messageIds == null || messageIds.isEmpty()) {
            List<Map<String, Object>> dbMessages = this.interviewMessageMapper.selectMessagesBySessionId(sessionId);
            if (dbMessages == null || dbMessages.isEmpty()) {
                return List.of();
            }
            List<InterviewSessionMessageResponse> result = new ArrayList<InterviewSessionMessageResponse>();
            for (Map<String, Object> dbMsg : dbMessages) {
                Long msgId;
                if (dbMsg == null || (msgId = ServiceUtils.toLongOrNull(dbMsg.get("id"))) == null || sinceId != null && msgId <= sinceId) continue;
                String msgRole = this.defaultString((String)dbMsg.get("role"), "assistant");
                String msgContent = this.defaultString((String)dbMsg.get("content"), "");
                Integer turnNo = ServiceUtils.toIntegerOrNull(dbMsg.get("turn_no"));
                Object createdAtRaw = dbMsg.get("created_at");
                String createdAt = createdAtRaw != null ? String.valueOf(createdAtRaw) : "";
                String dbKind = this.trimToNull(this.asString(dbMsg.get("kind")));
                String msgKind = dbKind != null ? dbKind : ("user".equals(msgRole) ? "ANSWER" : "QUESTION");
                HashMap<String, String> payload = new HashMap<String, String>();
                payload.put("id", String.valueOf(msgId));
                payload.put("sessionId", String.valueOf(sessionId));
                payload.put("role", msgRole);
                payload.put("kind", msgKind);
                payload.put("turnNo", String.valueOf(turnNo == null ? 1 : turnNo));
                payload.put("content", msgContent);
                payload.put("contentFormat", "MARKDOWN");
                payload.put("typing", "false");
                payload.put("createdAt", createdAt);
                String dbReviewContent = this.trimToNull(this.asString(dbMsg.get("review_content")));
                if (dbReviewContent != null) {
                    payload.put(FIELD_REVIEW_CONTENT, dbReviewContent);
                }
                String msgKey = this.buildSessionMessageKey(sessionId, msgId);
                this.stringRedisTemplate.opsForHash().putAll(msgKey, payload);
                this.stringRedisTemplate.expire(msgKey, SESSION_TTL);
                this.stringRedisTemplate.opsForList().rightPush(messagesKey, String.valueOf(msgId));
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
            this.stringRedisTemplate.expire(messagesKey, SESSION_TTL);
            if (result.size() > normalizedLimit) {
                result = result.subList(result.size() - normalizedLimit, result.size());
            }
            return result;
        }
        this.stringRedisTemplate.expire(messagesKey, SESSION_TTL);
        ArrayList<InterviewSessionMessageResponse> result = new ArrayList<InterviewSessionMessageResponse>();
        for (int i = messageIds.size() - 1; i >= 0 && result.size() < normalizedLimit; --i) {
            Map messageData;
            Long messageId = this.parseLong(messageIds.get(i));
            if (messageId == null || sinceId != null && messageId <= sinceId || (messageData = this.stringRedisTemplate.opsForHash().entries(this.buildSessionMessageKey(sessionId, messageId))) == null || messageData.isEmpty()) continue;
            result.add(this.buildSessionMessageResponse(messageData, messageId));
        }
        Collections.reverse(result);
        return result;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public SubmitInterviewAnswerResponse submitAnswer(Long userId, Long sessionId, SubmitInterviewAnswerRequest request) {
        Map<Object, Object> sessionData = this.getSessionDataWithPermissionCheck(userId, sessionId);
        String status = this.asString(sessionData.get("status"));
        if ("FINISHED".equals(status)) {
            throw new BusinessException("\u4f1a\u8bdd\u5df2\u7ed3\u675f\uff0c\u4e0d\u80fd\u7ee7\u7eed\u4f5c\u7b54");
        }
        String answerContent = this.trimToNull(request.getContent());
        if (answerContent == null) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1acontent \u4e0d\u80fd\u4e3a\u7a7a");
        }
        this.ensureContextComplete(sessionData);
        this.ensureAnswerablePhase(sessionId, sessionData);
        Integer requestTurnNo = request.getTurnNo();
        if (requestTurnNo == null || requestTurnNo < 1) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1aturnNo \u975e\u6cd5");
        }
        Integer currentTurnNo = this.parseInteger(sessionData.get("currentTurn"));
        if (currentTurnNo == null || currentTurnNo < 1) {
            currentTurnNo = 1;
        }
        if (!requestTurnNo.equals(currentTurnNo)) {
            throw new BusinessException("\u8f6e\u6b21\u4e0d\u5339\u914d\uff0c\u8bf7\u5237\u65b0\u4f1a\u8bdd\u540e\u91cd\u8bd5");
        }
        this.beginQaPhase(sessionId);
        this.recordQuestionDuration(sessionId, currentTurnNo, request.getDurationMs());
        String turnLockKey = SESSION_KEY_PREFIX + sessionId + ":turn-lock:" + currentTurnNo;
        Boolean lockAcquired = this.stringRedisTemplate.opsForValue().setIfAbsent(turnLockKey, "1", Duration.ofMinutes(5L));
        if (lockAcquired == null || !lockAcquired.booleanValue()) {
            throw new BusinessException("\u8be5\u8f6e\u6b21\u6b63\u5728\u5904\u7406\u4e2d\uff0c\u8bf7\u7a0d\u5019\u91cd\u8bd5");
        }
        String mode = this.asString(sessionData.get("mode"));
        String style = this.asString(sessionData.get("style"));
        List<String> algoFlowSteps = this.parseAlgoFlowSteps(sessionData.get("algoFlowSteps"));
        LocalDateTime now = LocalDateTime.now();
        String nowText = now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        Long userAnswerId = this.nextMessageId();
        this.persistMessage(sessionId, userAnswerId, "user", "ANSWER", currentTurnNo, answerContent, null, null, false, nowText);
        Integer updatedAlgoStep = this.parseInteger(sessionData.get("algoCurrentStep"));
        if (updatedAlgoStep == null || updatedAlgoStep < 1) {
            updatedAlgoStep = 1;
        }
        String reviewType = null;
        String coverageOutcome = "NONE";
        String requestedNextAbility = null;
        Integer nextTurnNo = currentTurnNo + 1;
        boolean isFinished = this.resolveTurnPolicy(sessionData).isTurnLimitReached(currentTurnNo);
        updatedAlgoStep = Math.min(updatedAlgoStep + 1, Math.max(1, algoFlowSteps.size()));
        String reviewContent = this.buildDegradedReviewContent(currentTurnNo);
        String followupContent = this.buildFollowupContent(mode, style, nextTurnNo, updatedAlgoStep, isFinished, algoFlowSteps);
        boolean degraded = false;
        try {
            try {
                String aiFollowupContent;
                String aiReviewContent;
                String jobTitle = this.asString(sessionData.get("title"));
                String jdText = this.asString(sessionData.get("jdText"));
                String resumeContext = this.asString(sessionData.get("resumeContext"));
                String conversationHistory = this.buildConversationHistory(userId, sessionId);
                DeepSeekService.ReviewFollowupResult aiResult = this.deepSeekService.generateReviewAndFollowup(jobTitle, mode, style, currentTurnNo, jdText, resumeContext, answerContent, updatedAlgoStep, algoFlowSteps, conversationHistory, this.buildNextTurnInstructions(sessionData, currentTurnNo));
                if (aiResult == null) {
                    throw new BusinessException(500, "AI \u8fd4\u56de\u7a7a\u7ed3\u679c");
                }
                coverageOutcome = this.normalizeCoverage(aiResult.getCoverage(), aiResult.getReviewType());
                requestedNextAbility = aiResult.getNextAbility();
                String aiReviewType = this.normalizeReviewType(aiResult.getReviewType());
                if (aiReviewType != null) {
                    reviewType = this.applyReviewTypeCap(sessionId, currentTurnNo, aiReviewType);
                }
                if ((aiReviewContent = this.trimToNull(aiResult.getReviewContent())) != null) {
                    reviewContent = aiReviewContent;
                }
                if ((aiFollowupContent = this.trimToNull(aiResult.getFollowupContent())) != null) {
                    followupContent = aiFollowupContent;
                }
            }
            catch (Exception ex) {
                degraded = true;
                log.warn("AI review/followup generation failed, fallback to template. sessionId={}, turnNo={}, reason={}", new Object[]{sessionId, currentTurnNo, ex.getMessage()});
            }
            this.markCoverageProgress(sessionId, sessionData, currentTurnNo, this.resolveTurnPolicy(sessionData), reviewType, coverageOutcome);
            followupContent = this.bindNextAbility(sessionId, sessionData, currentTurnNo, requestedNextAbility, coverageOutcome, followupContent);
            InterviewTurnPolicy completedPolicy = this.resolveTurnPolicy(sessionData);
            isFinished = completedPolicy.shouldFinish(currentTurnNo, this.resolveCoveredCount(sessionData), this.plannedAbilityCount(sessionData));
            if ("ALGORITHM".equals(mode)) {
                int totalAlgoSteps;
                int n = totalAlgoSteps = algoFlowSteps.isEmpty() ? 5 : algoFlowSteps.size();
                if (updatedAlgoStep < 1) {
                    updatedAlgoStep = 1;
                } else if (updatedAlgoStep > totalAlgoSteps) {
                    updatedAlgoStep = totalAlgoSteps;
                }
                if (isFinished) {
                    updatedAlgoStep = totalAlgoSteps;
                }
            } else if (isFinished) {
                followupContent = "\u672c\u573a\u6a21\u62df\u9762\u8bd5\u5df2\u5b8c\u6210\u3002\u5efa\u8bae\u4f60\u57fa\u4e8e\u672c\u6b21\u95ee\u7b54\u56de\u987e\u5173\u952e\u5931\u5206\u70b9\uff0c\u5e76\u6574\u7406\u6210\u53ef\u590d\u7528\u7684\u7b54\u9898\u6a21\u677f\u3002";
            }
            String assistantContent = this.buildAssistantMarkdownContent(reviewContent, followupContent, isFinished);
            Long assistantMessageId = this.nextMessageId();
            this.persistMessage(sessionId, assistantMessageId, "assistant", "ASSISTANT", nextTurnNo, assistantContent, null, reviewType, false, nowText, degraded);
            if (isFinished) {
                this.enterReverseQaPhase(sessionId, sessionData, nowText, mode);
            } else {
                this.updateSessionProgress(sessionId, nextTurnNo, updatedAlgoStep, false, nowText, mode);
            }
            SubmitInterviewAnswerResponse response = new SubmitInterviewAnswerResponse();
            response.setAssistantMessage(this.buildAssistantMessage(assistantMessageId, nextTurnNo, assistantContent, false, nowText));
            response.setAlgoFlow(this.buildSubmitAnswerAlgoFlow(mode, updatedAlgoStep, algoFlowSteps));
            response.setIsFinished(isFinished);
            response.setInterviewPhase(isFinished ? InterviewPhase.REVERSE_QA.name() : InterviewPhase.QA.name());
            SubmitInterviewAnswerResponse submitInterviewAnswerResponse = response;
            return submitInterviewAnswerResponse;
        }
        finally {
            this.stringRedisTemplate.delete(turnLockKey);
        }
    }

    public SseEmitter streamAnswer(Long userId, Long sessionId, SubmitInterviewAnswerRequest request) {
        Map<Object, Object> sessionData = this.getSessionDataWithPermissionCheck(userId, sessionId);
        String status = this.asString(sessionData.get("status"));
        if ("FINISHED".equals(status)) {
            throw new BusinessException("\u4f1a\u8bdd\u5df2\u7ed3\u675f\uff0c\u4e0d\u80fd\u7ee7\u7eed\u4f5c\u7b54");
        }
        String answerContent = this.trimToNull(request.getContent());
        if (answerContent == null) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1acontent \u4e0d\u80fd\u4e3a\u7a7a");
        }
        this.ensureContextComplete(sessionData);
        this.ensureAnswerablePhase(sessionId, sessionData);
        Integer requestTurnNo = request.getTurnNo();
        if (requestTurnNo == null || requestTurnNo < 1) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1aturnNo \u975e\u6cd5");
        }
        String requestId = this.trimToNull(request.getRequestId());
        if (requestId != null && this.hasProcessedRequest(sessionId, requestTurnNo, requestId)) {
            throw new BusinessException("\u672c\u8f6e\u70b9\u8bc4\u5df2\u751f\u6210\uff0c\u8bf7\u5237\u65b0\u4f1a\u8bdd\u67e5\u770b");
        }
        Integer rawTurn = this.parseInteger(sessionData.get("currentTurn"));
        Integer currentTurnNo = rawTurn != null && rawTurn >= 1 ? rawTurn : 1;
        if (!requestTurnNo.equals(currentTurnNo)) {
            throw new BusinessException("\u8f6e\u6b21\u4e0d\u5339\u914d\uff0c\u8bf7\u5237\u65b0\u4f1a\u8bdd\u540e\u91cd\u8bd5");
        }
        this.beginQaPhase(sessionId);
        String turnLockKey = SESSION_KEY_PREFIX + sessionId + ":turn-lock:" + currentTurnNo;
        Boolean lockAcquired = this.stringRedisTemplate.opsForValue().setIfAbsent(turnLockKey, "1", Duration.ofMinutes(5L));
        if (lockAcquired == null || !lockAcquired.booleanValue()) {
            throw new BusinessException("\u8be5\u8f6e\u6b21\u6b63\u5728\u5904\u7406\u4e2d\uff0c\u8bf7\u7a0d\u5019\u91cd\u8bd5");
        }
        try {
            String mode = this.asString(sessionData.get("mode"));
            String style = this.asString(sessionData.get("style"));
            List<String> algoFlowSteps = this.parseAlgoFlowSteps(sessionData.get("algoFlowSteps"));
            String jobTitle = this.asString(sessionData.get("title"));
            String jdText = this.asString(sessionData.get("jdText"));
            String resumeContext = this.asString(sessionData.get("resumeContext"));
            boolean pressure = "PRESSURE".equalsIgnoreCase(style);
            Integer rawAlgoStep = this.parseInteger(sessionData.get("algoCurrentStep"));
            Integer updatedAlgoStep = rawAlgoStep != null && rawAlgoStep >= 1 ? rawAlgoStep : 1;
            int totalAlgoSteps = algoFlowSteps.isEmpty() ? 5 : algoFlowSteps.size();
            String stepsText = algoFlowSteps.isEmpty() ? "\u65e0" : String.join((CharSequence)" -> ", algoFlowSteps);
            LocalDateTime now = LocalDateTime.now();
            String nowText = now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            if (!this.isAnswerAlreadyPersisted(userId, sessionId, currentTurnNo, answerContent)) {
                Long userAnswerId = this.nextMessageId();
                this.persistMessage(sessionId, userAnswerId, "user", "ANSWER", currentTurnNo, answerContent, null, null, false, nowText);
            }
            String conversationHistory = this.buildConversationHistory(userId, sessionId);
            String systemPrompt = this.buildStreamingSystemPrompt(mode, pressure) + "\n\u6b63\u6587\u5fc5\u987b\u6309 ### \u56de\u7b54\u70b9\u8bc4 \u4e0e ### \u4e0b\u4e00\u95ee \u8f93\u51fa\u3002\u6700\u540e\u53e6\u8d77\u4e00\u884c\u8f93\u51fa\u9690\u85cf\u5143\u6570\u636e\uff1a<!-- IM_META:{\"reviewType\":\"POSITIVE|IMPROVE|NEUTRAL\",\"coverage\":\"COMPLETE|PARTIAL|NONE\",\"nextAbility\":\"\u4e0b\u4e00\u95ee\u7ed1\u5b9a\u7684\u80fd\u529b\u540d\u79f0\"} -->\u8986\u76d6\u53ea\u4f9d\u636e\u672c\u8f6e\u5b9e\u9645\u56de\u7b54\u5224\u65ad\uff0c\u4e0d\u80fd\u628a\u95ee\u8fc7\u76f4\u63a5\u7b97\u5b8c\u5168\u8986\u76d6\uff1b\u4e0d\u5f97\u8f93\u51fa\u7ed3\u675f\u6807\u8bb0\u3002";
            String userPrompt = this.buildStreamingUserPrompt(jobTitle, mode, style, currentTurnNo, updatedAlgoStep, totalAlgoSteps, stepsText, jdText, resumeContext, answerContent, conversationHistory) + "\n" + this.buildNextTurnInstructions(sessionData, currentTurnNo);
            this.recordQuestionDuration(sessionId, currentTurnNo, request.getDurationMs());
            SseEmitter emitter = new SseEmitter(Long.valueOf(120000L));
            StringBuilder fullContent = new StringBuilder();
            AtomicInteger emittedCharacters = new AtomicInteger();
            AtomicBoolean completed = new AtomicBoolean(false);
            log.info("Starting AI streaming call. sessionId={}, turnNo={}, model={}", new Object[]{sessionId, currentTurnNo, this.deepSeekService.getModelName()});
            Disposable disposable = this.deepSeekService.streamRawCompletion(systemPrompt, userPrompt, 0.7).delayElements(Duration.ofMillis(30L)).subscribe(rawLine -> {
                if (completed.get()) {
                    return;
                }
                if ("[DONE]".equals(rawLine)) {
                    if (completed.compareAndSet(false, true)) {
                        log.info("AI streaming completed [DONE]. sessionId={}, turnNo={}, contentLength={}", new Object[]{sessionId, currentTurnNo, fullContent.length()});
                        Integer nextTurnNo = currentTurnNo + 1;
                        boolean isAlgoMode = "ALGORITHM".equals(mode);
                        Integer nextAlgoStep = isAlgoMode ? Math.min(updatedAlgoStep + 1, totalAlgoSteps) : updatedAlgoStep;
                        this.finishStreamedMessage(emitter, sessionId, sessionData, fullContent.toString(), nextTurnNo, nextAlgoStep, isAlgoMode, algoFlowSteps, nowText, mode, currentTurnNo, answerContent, requestId);
                    }
                } else {
                    String delta = this.extractDeltaContent((String)rawLine);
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
                        }
                        catch (Exception ex) {
                            log.warn("Failed to send delta SSE event. sessionId={}", sessionId, ex);
                        }
                    }
                }
            }, error -> {
                log.warn("AI streaming error. sessionId={}, turnNo={}, errorClass={}, message={}", new Object[]{sessionId, currentTurnNo, error.getClass().getName(), error.getMessage(), error});
                if (completed.compareAndSet(false, true)) {
                    this.handleStreamError(emitter, sessionId, sessionData, fullContent.toString(), currentTurnNo, updatedAlgoStep, mode, algoFlowSteps, nowText, answerContent, (Throwable)error, requestId);
                }
            }, () -> {
                if (completed.compareAndSet(false, true)) {
                    log.info("AI streaming onComplete (no [DONE]). sessionId={}, turnNo={}, contentLength={}", new Object[]{sessionId, currentTurnNo, fullContent.length()});
                    Integer nextTurnNo = currentTurnNo + 1;
                    boolean isAlgoMode = "ALGORITHM".equals(mode);
                    Integer nextAlgoStep = isAlgoMode ? Math.min(updatedAlgoStep + 1, totalAlgoSteps) : updatedAlgoStep;
                    this.finishStreamedMessage(emitter, sessionId, sessionData, fullContent.toString(), nextTurnNo, nextAlgoStep, isAlgoMode, algoFlowSteps, nowText, mode, currentTurnNo, answerContent, requestId);
                }
            });
            Runnable onClientGone = () -> {
                if (!completed.compareAndSet(false, true)) {
                    return;
                }
                log.info("SSE client disconnected. sessionId={}, turnNo={}, contentLength={}", new Object[]{sessionId, currentTurnNo, fullContent.length()});
                disposable.dispose();
                try {
                    this.handleClientDisconnect(sessionId, sessionData, fullContent.toString(), currentTurnNo, updatedAlgoStep, mode, algoFlowSteps, nowText, answerContent, requestId);
                }
                catch (Exception ex) {
                    log.warn("Failed to persist interrupted turn. sessionId={}, turnNo={}", new Object[]{sessionId, currentTurnNo, ex});
                }
            };
            emitter.onCompletion(onClientGone);
            emitter.onError(ex -> onClientGone.run());
            emitter.onTimeout(() -> {
                if (completed.compareAndSet(false, true)) {
                    this.handleStreamTimeout(emitter, sessionId, sessionData, fullContent.toString(), currentTurnNo, updatedAlgoStep, mode, algoFlowSteps, nowText, answerContent, requestId);
                }
                disposable.dispose();
            });
            return emitter;
        }
        catch (Exception ex2) {
            this.stringRedisTemplate.delete(turnLockKey);
            throw ex2;
        }
    }

    public FinishInterviewResponse finishSession(Long userId, Long sessionId, FinishInterviewRequest request) {
        String finishedAt;
        Map<Object, Object> sessionData = this.getSessionDataWithPermissionCheck(userId, sessionId);
        String existedFinishedAt = this.asString(sessionData.get("finishedAt"));
        String status = this.asString(sessionData.get("status"));
        if ("FINISHED".equals(status) && existedFinishedAt != null && !existedFinishedAt.isBlank()) {
            finishedAt = existedFinishedAt;
        } else {
            String finishLockKey = SESSION_KEY_PREFIX + sessionId + ":finish_lock";
            Boolean finishLocked = this.stringRedisTemplate.opsForValue().setIfAbsent(finishLockKey, "1", Duration.ofSeconds(10L));
            if (finishLocked == null || !finishLocked.booleanValue()) {
                Object currentFinishedAt = this.stringRedisTemplate.opsForHash().get((SESSION_KEY_PREFIX + sessionId), "finishedAt");
                FinishInterviewResponse response = new FinishInterviewResponse();
                response.setSessionId(sessionId);
                response.setStatus("FINISHED");
                response.setFinishedAt(currentFinishedAt != null ? currentFinishedAt.toString() : null);
                return response;
            }
            Object currentStatus = this.stringRedisTemplate.opsForHash().get((SESSION_KEY_PREFIX + sessionId), "status");
            if ("FINISHED".equals(currentStatus)) {
                finishedAt = this.asString(this.stringRedisTemplate.opsForHash().get((SESSION_KEY_PREFIX + sessionId), "finishedAt"));
                if (finishedAt == null || finishedAt.isBlank()) {
                    finishedAt = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
                }
            } else {
                String reason;
                LocalDateTime now = LocalDateTime.now();
                finishedAt = now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
                HashMap<String, String> payload = new HashMap<String, String>();
                payload.put("status", "FINISHED");
                payload.put("finishedAt", finishedAt);
                payload.put("updatedAt", finishedAt);
                String string = reason = request == null ? null : this.trimToNull(request.getReason());
                if (reason != null) {
                    payload.put("finishReason", reason);
                }
                this.writeSessionPatch(sessionId, payload);
                Integer turnNo = this.parseInteger(sessionData.get("currentTurn"));
                if (turnNo == null || turnNo < 1) {
                    turnNo = 1;
                }
                Long messageId = this.nextMessageId();
                Object content = reason == null ? "\u672c\u573a\u6a21\u62df\u9762\u8bd5\u5df2\u7ed3\u675f\u3002" : "\u672c\u573a\u6a21\u62df\u9762\u8bd5\u5df2\u7ed3\u675f\u3002\u7ed3\u675f\u539f\u56e0\uff1a" + reason;
                this.persistMessage(sessionId, messageId, "system", "SYSTEM", turnNo, (String)content, null, null, false, finishedAt);
            }
        }
        this.syncFinishedSessionToDatabase(sessionId, sessionData, finishedAt);
        DashboardCacheSupport.invalidate(this.stringRedisTemplate, userId);
        this.advancePhase(sessionId, InterviewPhase.EVALUATING);
        try {
            CompletableFuture.runAsync(() -> {
                try {
                    this.evaluate(userId, sessionId);
                }
                catch (Exception ex) {
                    log.warn("Async evaluation failed for sessionId={}", sessionId, ex);
                }
            }, ASYNC_EXECUTOR);
        }
        catch (RejectedExecutionException ex) {
            log.warn("Async evaluation rejected (pool full), sessionId={}", sessionId);
        }
        FinishInterviewResponse response = new FinishInterviewResponse();
        response.setSessionId(sessionId);
        response.setStatus("FINISHED");
        response.setFinishedAt(finishedAt);
        return response;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public EvaluateInterviewResponse evaluate(Long userId, Long sessionId) {
        Map<Object, Object> sessionData = this.getSessionDataWithPermissionCheck(userId, sessionId);
        Object cachedJson = sessionData.get("evaluation");
        if (cachedJson != null && !cachedJson.toString().isBlank()) {
            try {
                EvaluateInterviewResponse cached = (EvaluateInterviewResponse)this.objectMapper.readValue(cachedJson.toString(), EvaluateInterviewResponse.class);
                if (cached != null && cached.getTotalScore() != null) {
                    return cached;
                }
            }
            catch (Exception ex) {
                log.warn("Failed to deserialize cached evaluation, will regenerate. sessionId={}", sessionId);
            }
        }
        String lockKey = SESSION_KEY_PREFIX + sessionId + ":eval_lock";
        Boolean acquired = this.stringRedisTemplate.opsForValue().setIfAbsent(lockKey, "1", Duration.ofSeconds(120L));
        if (acquired == null || !acquired.booleanValue()) {
            throw new BusinessException(202, "\u8bc4\u4f30\u6b63\u5728\u751f\u6210\u4e2d\uff0c\u8bf7\u7a0d\u540e\u518d\u67e5\u770b");
        }
        try {
            String json;
            boolean retrain;
            String mode = this.asString(sessionData.get("mode"));
            String jobTitle = this.asString(sessionData.get("title"));
            String resumeContext = this.asString(sessionData.get("resumeContext"));
            List<InterviewSessionMessageResponse> allMessages = this.getSessionMessages(userId, sessionId, null, 100);
            StringBuilder conversationBuilder = new StringBuilder();
            int degradedTurns = 0;
            for (InterviewSessionMessageResponse msg : allMessages) {
                String role = msg.getRole();
                if ("system".equals(role) || List.of(ACTION_HINT, ACTION_REPHRASE, "SKIP", "REVERSE_ANSWER").contains(this.defaultString(msg.getKind(), ""))) continue;
                if (!"user".equals(role) && Boolean.TRUE.equals(msg.getDegraded())) {
                    ++degradedTurns;
                    continue;
                }
                String label = "user".equals(role) ? "\u5019\u9009\u4eba" : "\u9762\u8bd5\u5b98";
                conversationBuilder.append("[").append(label).append(" \u7b2c").append(msg.getTurnNo()).append("\u8f6e] ").append(this.defaultString(msg.getContent(), "")).append("\n\n");
            }
            Object conversationText = "[\u9762\u8bd5\u573a\u666f] " + this.resolveScene(sessionData).describe() + "\n" + conversationBuilder.toString().trim();
            if (((String)conversationText).isEmpty()) {
                conversationText = "\uff08\u65e0\u5bf9\u8bdd\u8bb0\u5f55\uff09";
            } else if (degradedTurns > 0) {
                conversationText = (String)conversationText + "\n\n\uff08\u8bf4\u660e\uff1a\u672c\u573a\u6709 " + degradedTurns + " \u8f6e AI \u70b9\u8bc4\u4e0d\u53ef\u7528\uff0c\u76f8\u5173\u8f6e\u6b21\u7684\u9762\u8bd5\u5b98\u70b9\u8bc4\u672a\u8ba1\u5165\u8bc4\u4f30\uff0c\u5019\u9009\u4eba\u56de\u7b54\u7167\u5e38\u8ba1\u5165\u3002\uff09";
            }
            List<CoveragePlanItem> coveragePlan = this.isCoverageDrivenEnabled(sessionData) ? this.parseCoveragePlan(sessionData.get("coveragePlan")) : List.of();
            EvaluateInterviewResponse evaluation = this.deepSeekService.evaluateInterview(mode, (String)conversationText, jobTitle, resumeContext, coveragePlan, null);
            if (evaluation == null) {
                throw new BusinessException(500, "AI \u8bc4\u5206\u5931\u8d25\uff0c\u8bf7\u7a0d\u540e\u91cd\u8bd5");
            }
            String reportContractError = AiBusinessResultValidator.reportError(evaluation);
            if (reportContractError != null) {
                throw new BusinessException(500, "AI \u62a5\u544a\u7ed3\u679c\u4e0d\u5b8c\u6574\uff0c\u8bf7\u91cd\u8bd5\uff08"
                        + reportContractError + "\uff09");
            }
            if (retrain = this.isRetrainSession(sessionData)) {
                Integer nextTurn = this.parseInteger(sessionData.get("currentTurn"));
                int completed = nextTurn == null ? 0 : Math.max(0, nextTurn - 1);
                evaluation.setRetrainSession(Boolean.valueOf(true));
                evaluation.setRetrainCompletedTurns(Integer.valueOf(completed));
                evaluation.setRetrainTotalTurns(Integer.valueOf(3));
                if (completed < 3) {
                    evaluation.setRetrainNotice("\u672a\u5b8c\u6210\u4e13\u9879\uff08" + completed + "/3 \u8f6e\uff09");
                }
            }
            boolean degraded = this.isSessionDegraded(sessionData);
            evaluation.setSessionDegraded(Boolean.valueOf(degraded));
            evaluation.setSessionDegradedNotice(degraded ? "\u672c\u573a\u8d44\u6599\u9884\u68c0\u672a\u5b8c\u6210\u6216\u529f\u80fd\u4f4d\u672a\u653e\u5f00\uff0c\u5df2\u6309\u56fa\u5b9a\u8f6e\u6b21\u8fdb\u884c\uff1b\u8bc4\u5206\u4e0d\u53c2\u8003\u5c97\u4f4d\u80fd\u529b\u8986\u76d6\u6e05\u5355\uff0c\u8986\u76d6\u7387\u4e0d\u53c2\u4e0e\u672c\u6b21\u7ed3\u8bba\u3002" : null);
            try {
                json = this.objectMapper.writeValueAsString(evaluation);
                this.stringRedisTemplate.opsForHash().put((SESSION_KEY_PREFIX + sessionId), "evaluation", json);
            }
            catch (Exception ex) {
                log.warn("Failed to save evaluation to Redis. sessionId={}", sessionId, ex);
            }
            try {
                json = this.objectMapper.writeValueAsString(evaluation);
                this.interviewSessionMapper.upsertEvaluation(sessionId, json);
            }
            catch (Exception ex) {
                log.warn("Failed to save evaluation to MySQL. sessionId={}", sessionId, ex);
            }
            this.scheduleSampleAnswers(sessionId, sessionData, evaluation);
            if (evaluation.getCoveragePlan() != null && !evaluation.getCoveragePlan().isEmpty()) {
                try {
                    String planJson = this.objectMapper.writeValueAsString(evaluation.getCoveragePlan());
                    this.stringRedisTemplate.opsForHash().put((SESSION_KEY_PREFIX + sessionId), "coveragePlan", planJson);
                    this.interviewSessionMapper.upsertCoveragePlan(sessionId, planJson);
                }
                catch (Exception ex) {
                    log.warn("Failed to persist coverage result. sessionId={}", sessionId, ex);
                }
            }
            EvaluateInterviewResponse evaluateInterviewResponse = evaluation;
            return evaluateInterviewResponse;
        }
        finally {
            this.stringRedisTemplate.delete(lockKey);
        }
    }

    public List<InterviewReportListResponse.ReportItem> getTrendScores(Long userId, int limit) {
        if (userId == null) {
            throw new BusinessException(401, "\u672a\u767b\u5f55");
        }
        int safeLimit = Math.min(Math.max(limit, 1), 30);
        List<Map<String, Object>> rows = this.interviewSessionMapper.listLatestScoredSessions(userId, safeLimit);
        ArrayList<InterviewReportListResponse.ReportItem> items = new ArrayList<InterviewReportListResponse.ReportItem>();
        if (rows != null) {
            Collections.reverse(rows);
            for (Map<String, Object> row : rows) {
                InterviewReportListResponse.ReportItem item = new InterviewReportListResponse.ReportItem();
                item.setSessionId(ServiceUtils.toLongOrNull(row.get("id")));
                item.setTitle(this.asString(row.get("title")));
                item.setMode(this.difficultyToModeString(ServiceUtils.toIntegerOrNull(row.get("difficulty"))));
                item.setStyle(this.focusToStyleString(ServiceUtils.toIntegerOrNull(row.get("focus"))));
                item.setTotalScore(this.extractTotalScore(this.asString(row.get("evaluation"))));
                item.setFinishedAt(this.asString(row.get("finished_at")));
                item.setTurnCount(ServiceUtils.toIntegerOrNull(row.get("answeredTurns")));
                item.setCoverageRate(this.extractCoverageRate(this.asString(row.get("evaluation"))));
                item.setIsRetrain(row.get(FIELD_RETRAIN_FROM) != null);
                item.setRetrainFromSessionId(ServiceUtils.toLongOrNull(row.get(FIELD_RETRAIN_FROM)));
                items.add(item);
            }
        }
        return items;
    }

    public DerivedSessionsResponse getDerivedSessions(Long userId, Long sessionId) {
        this.getSessionDataWithPermissionCheck(userId, sessionId);
        DerivedSessionsResponse response = new DerivedSessionsResponse();
        List<Map<String, Object>> rows = this.interviewSessionMapper.listDerivedRetrainSessions(userId, sessionId);
        if (rows == null) {
            return response;
        }
        for (Map<String, Object> row : rows) {
            DerivedSessionsResponse.Item item = new DerivedSessionsResponse.Item();
            item.setSessionId(ServiceUtils.toLongOrNull(row.get("id")));
            item.setTitle(this.asString(row.get("title")));
            item.setFinishedAt(this.asString(row.get("finished_at")));
            item.setTurnCount(ServiceUtils.toIntegerOrNull(row.get("answeredTurns")));
            item.setTotalScore(this.extractTotalScore(this.asString(row.get("evaluation"))));
            response.getItems().add(item);
        }
        return response;
    }

    Long resolveRetrainSourceSessionId(Map<Object, Object> sessionData) {
        if (sessionData == null) {
            return null;
        }
        Object raw = sessionData.get(FIELD_RETRAIN_FROM);
        if (raw == null) {
            return null;
        }
        return ServiceUtils.toLongOrNull(raw);
    }

    Integer extractCoverageRate(String evaluationJson) {
        if (evaluationJson == null || evaluationJson.isBlank()) {
            return null;
        }
        try {
            EvaluateInterviewResponse evaluation = (EvaluateInterviewResponse)this.objectMapper.readValue(evaluationJson, EvaluateInterviewResponse.class);
            return evaluation == null ? null : evaluation.getCoverageRate();
        }
        catch (Exception ex) {
            return null;
        }
    }

    public ResumeOptimizeResponse optimizeResume(Long userId, ResumeOptimizeRequest request) {
        ResumeOptimizeResponse result;
        if (userId == null) {
            throw new BusinessException(401, "\u672a\u767b\u5f55");
        }
        String resumeText = this.requireResumeText(request);
        // Q04：同步接口同样先持久化额度占用事实，失败可重试补偿，不再只尝试一次内存补偿
        this.recoverPendingResumeQuotaOperations(userId);
        List<String> interviewInsights = this.collectInterviewInsights(userId);
        String opId = "rs_" + userId + "_" + UUID.randomUUID().toString().replace("-", "");
        InterviewService proxy = (InterviewService)this.applicationContext.getBean(InterviewService.class);
        String quotaHold = proxy.prepareSyncQuotaOperation(userId, opId);
        try {
            result = this.deepSeekService.optimizeResume(resumeText, request.getJobDescription(), interviewInsights);
            if (result == null) {
                throw new BusinessException(500, "AI \u7b80\u5386\u5206\u6790\u5931\u8d25\uff0c\u8bf7\u7a0d\u540e\u91cd\u8bd5");
            }
            String contractError = AiBusinessResultValidator.resumeError(result);
            if (contractError != null) {
                throw new BusinessException(500, "AI \u7b80\u5386\u7ed3\u679c\u4e0d\u5b8c\u6574\uff0c\u8bf7\u91cd\u8bd5\uff08" + contractError + "\uff09");
            }
        }
        catch (RuntimeException ex) {
            this.markAndRefundSyncQuota(userId, opId, quotaHold);
            throw ex;
        }
        // Q04：只有成功终态可靠落库（或确认已是成功终态）才返回结果；更新异常/0行不得无条件成功
        if (!this.persistSyncQuotaConsumed(userId, opId)) {
            this.markAndRefundSyncQuota(userId, opId, quotaHold);
            throw new BusinessException(503, "\u989d\u5ea6\u5360\u7528\u72b6\u6001\u786e\u8ba4\u5931\u8d25\uff0c\u8bf7\u7a0d\u540e\u91cd\u8bd5");
        }
        return result;
    }

    /**
     * Q04：确认同步额度操作的「成功消费」终态已持久化。
     * 更新异常时先回读实际终态并安全重试；若已被退款或状态无法确认则返回 false。
     */
    private boolean persistSyncQuotaConsumed(Long userId, String opId) {
        for (int attempt = 1; attempt <= 2; attempt += 1) {
            try {
                int affected = this.resumeOptimizationMapper.markQuotaOperationConsumed(opId, userId);
                if (affected > 0) {
                    return true;
                }
                Integer state = this.readSyncQuotaOperationState(userId, opId);
                if (state != null && state.intValue() == 2) {
                    return true;
                }
                log.warn("Sync resume quota operation cannot be marked consumed. userId={}, opId={}, state={}",
                        new Object[]{userId, opId, state});
                return false;
            }
            catch (Exception ex) {
                log.warn("Failed to mark sync resume quota operation consumed, attempt={}, userId={}, opId={}",
                        new Object[]{attempt, userId, opId, ex});
                Integer state = this.readSyncQuotaOperationState(userId, opId);
                if (state != null && state.intValue() == 2) {
                    return true;
                }
            }
        }
        return false;
    }

    private Integer readSyncQuotaOperationState(Long userId, String opId) {
        try {
            return this.resumeOptimizationMapper.selectQuotaOperationState(opId, userId);
        }
        catch (Exception ex) {
            log.warn("Failed to read sync resume quota operation state. userId={}, opId={}", userId, opId, ex);
            return null;
        }
    }

    /**
     * 同步简历分析占用额度并写入持久操作事实（Q04）。
     *
     * <p>赠送扣减或每日账本占用与操作行写入在同一事务内完成；
     * 进程中断或模型失败后可凭操作行重试退款，且任务粒度幂等。</p>
     */
    @Transactional
    public String prepareSyncQuotaOperation(Long userId, String opId) {
        LocalDate day = LocalDate.now();
        boolean extra = this.userMapper.decrementExtraResumeQuota(userId) > 0;
        String hold;
        if (extra) {
            hold = QUOTA_HOLD_EXTRA;
        }
        else {
            this.consumeDailyResumeQuota(userId, day);
            hold = QUOTA_HOLD_DAILY + "|" + String.valueOf(day);
        }
        if (this.resumeOptimizationMapper.insertQuotaOperation(opId, userId, hold) != 1) {
            // 事务回滚负责归还占用；不再手工改写 Redis 计数，避免缓存反向干扰账本
            throw new BusinessException(500, "\u7b80\u5386\u989d\u5ea6\u5360\u7528\u8bb0\u5f55\u521b\u5efa\u5931\u8d25");
        }
        return hold;
    }

    private void markAndRefundSyncQuota(Long userId, String opId, String quotaHold) {
        try {
            this.resumeOptimizationMapper.markQuotaOperationRefundPending(opId, userId);
        }
        catch (Exception ex) {
            log.warn("Failed to mark sync quota operation refund pending. opId={}", opId, ex);
        }
        if (!this.refundSyncQuotaOperation(userId, opId, quotaHold)) {
            log.warn("Sync resume quota refund pending retry. userId={}, opId={}, hold={}", userId, opId, quotaHold);
        }
    }

    private boolean refundSyncQuotaOperation(Long userId, String opId, String quotaHold) {
        if (quotaHold == null || quotaHold.isBlank()) {
            return false;
        }
        try {
            if (quotaHold.startsWith(QUOTA_HOLD_EXTRA)) {
                return this.resumeOptimizationMapper.refundExtraQuotaOperationOnce(opId, userId) > 0;
            }
            if (quotaHold.startsWith(QUOTA_HOLD_DAILY)) {
                LocalDate holdDate = this.parseQuotaHoldDate(quotaHold);
                if (holdDate == null) {
                    return false;
                }
                int refunded = this.resumeOptimizationMapper.refundDailyQuotaOperationOnce(opId, userId, holdDate, quotaHold);
                if (refunded <= 0) {
                    return false;
                }
                this.syncDailyQuotaCache(userId, holdDate);
                return true;
            }
        }
        catch (Exception ex) {
            log.warn("Failed to refund sync resume quota operation. userId={}, opId={}", userId, opId, ex);
        }
        return false;
    }

    /** 重试历史遗留的同步额度退款（待重试或超过任务超时的占用中操作）。 */
    private void recoverPendingResumeQuotaOperations(Long userId) {
        if (userId == null) {
            return;
        }
        List<Map<String, Object>> rows;
        try {
            rows = this.resumeOptimizationMapper.listRecoverableQuotaOperations(
                    userId, LocalDateTime.now().minus(RESUME_TASK_TIMEOUT));
        }
        catch (Exception ex) {
            log.warn("Failed to list pending sync resume quota operations. userId={}", userId, ex);
            return;
        }
        if (rows == null || rows.isEmpty()) {
            return;
        }
        for (Map<String, Object> row : rows) {
            String opId = this.asString(row.get("opId"));
            String hold = this.asString(row.get("quotaHold"));
            if (opId == null || hold == null) {
                continue;
            }
            if (this.refundSyncQuotaOperation(userId, opId, hold)) {
                log.info("Recovered pending sync resume quota operation. userId={}, opId={}, hold={}",
                        new Object[]{userId, opId, hold});
            }
        }
    }

    public ResumeOptimizeAsyncResponse optimizeResumeAsync(Long userId, ResumeOptimizeRequest request) {
        if (userId == null) {
            throw new BusinessException(401, "\u672a\u767b\u5f55");
        }
        String resumeText = this.requireResumeText(request);
        this.recoverPendingResumeQuotaOperations(userId);
        List<String> interviewInsights = this.collectInterviewInsights(userId);
        String taskId = "ro_" + userId + "_" + UUID.randomUUID().toString().replace("-", "");
        InterviewService proxy = (InterviewService)this.applicationContext.getBean(InterviewService.class);
        proxy.prepareResumeTask(userId, taskId, request, resumeText);
        try {
            try {
                ResumeOptimizeResultResponse initial = new ResumeOptimizeResultResponse();
                initial.setStatus("PROCESSING");
                this.stringRedisTemplate.opsForValue().set(("resume:optimize:result:" + userId + ":" + taskId), this.serializeJson(initial), Duration.ofMinutes(30L));
            }
            catch (Exception ex) {
                log.warn("Failed to cache initial resume status. taskId={}", taskId, ex);
            }
            proxy.processResumeOptimizeAsync(taskId, userId, resumeText, request.getJobDescription(), interviewInsights);
        }
        catch (RuntimeException ex) {
            ResumeOptimizeResultResponse failed = new ResumeOptimizeResultResponse();
            failed.setStatus("FAILED");
            failed.setErrorMessage("\u4efb\u52a1\u6d3e\u53d1\u5931\u8d25\uff0c\u8bf7\u7a0d\u540e\u91cd\u8bd5");
            if (this.resumeOptimizationMapper.updateResultByTaskId(taskId, "FAILED", this.serializeJson(failed), failed.getErrorMessage()) == 1) {
                this.refundResumeQuota(userId, taskId);
            }
            throw ex;
        }
        ResumeOptimizeAsyncResponse response = new ResumeOptimizeAsyncResponse();
        response.setTaskId(taskId);
        return response;
    }

    @Transactional
    public void prepareResumeTask(Long userId, String taskId, ResumeOptimizeRequest request, String resumeText) {
        boolean extra = this.userMapper.decrementExtraResumeQuota(userId) > 0;
        LocalDate day = LocalDate.now();
        String hold = extra ? QUOTA_HOLD_EXTRA : "DAILY|" + String.valueOf(day);
        try {
            this.rememberQuotaHold(taskId, hold);
            ResumeOptimization record = new ResumeOptimization();
            record.setUserId(userId);
            record.setTaskId(taskId);
            record.setResumeName(this.resolveResumeName(request, LocalDateTime.now()));
            record.setTargetJob(this.trimToNull(request.getTargetJob()));
            record.setResumeText(resumeText);
            record.setJobDescription(request.getJobDescription());
            record.setStatus("PROCESSING");
            // BE-03：占用来源随任务行持久化，Redis 丢键后仍可凭数据库事实完成补偿
            record.setQuotaHold(hold);
            record.setQuotaRefunded(0);
            if (this.resumeOptimizationMapper.insert(record) != 1) {
                throw new BusinessException(500, "\u7b80\u5386\u4efb\u52a1\u521b\u5efa\u5931\u8d25");
            }
            // R03：每日额度占用写入同一数据库事务（im_resume_daily_quota），回滚由事务保证
            if (!extra) {
                this.consumeDailyResumeQuota(userId, day);
            }
        }
        catch (RuntimeException ex) {
            if (extra) {
                this.releaseResumeQuota(userId, hold);
            }
            throw ex;
        }
    }

    private List<String> collectInterviewInsights(Long userId) {
        ArrayList<String> interviewInsights = new ArrayList<String>();
        try {
            List<Map<String, Object>> recentSessions = this.interviewSessionMapper.listLatestScoredSessions(userId, 5);
            if (recentSessions != null) {
                for (Map<String, Object> row : recentSessions) {
                    Object prefix;
                    String title;
                    String evaluationJson = this.asString(row.get("evaluation"));
                    if (evaluationJson == null || evaluationJson.isBlank()) continue;
                    Map eval = (Map)this.objectMapper.readValue(evaluationJson, new TypeReference<Map<String, Object>>() {});
                    String improvements = this.asString(eval.get("improvements"));
                    String summary = this.asString(eval.get("summary"));
                    if (improvements != null && !improvements.isBlank()) {
                        title = this.asString(row.get("title"));
                        prefix = title != null ? "[" + title + "\u9762\u8bd5] " : "";
                        interviewInsights.add((String)prefix + "\u6539\u8fdb\u65b9\u5411\uff1a" + improvements);
                        continue;
                    }
                    if (summary == null || summary.isBlank()) continue;
                    title = this.asString(row.get("title"));
                    prefix = title != null ? "[" + title + "\u9762\u8bd5] " : "";
                    interviewInsights.add((String)prefix + summary);
                }
            }
        }
        catch (Exception e) {
            log.warn("Failed to gather interview insights for resume optimization. userId={}", userId, e);
        }
        return interviewInsights;
    }

    private String requireResumeText(ResumeOptimizeRequest request) {
        String resumeText;
        String string = resumeText = request == null ? null : request.getResumeText();
        if (resumeText == null || resumeText.isBlank()) {
            throw new BusinessException(400, "\u7b80\u5386\u5185\u5bb9\u4e0d\u80fd\u4e3a\u7a7a");
        }
        return resumeText.trim();
    }

    private String buildResumeDailyKey(Long userId) {
        return this.buildResumeDailyKey(userId, LocalDate.now());
    }

    private String buildResumeDailyKey(Long userId, LocalDate date) {
        return RESUME_DAILY_KEY_PREFIX + userId + ":" + String.valueOf(date);
    }

    private String consumeResumeQuota(Long userId) {
        if (this.userMapper.decrementExtraResumeQuota(userId) > 0) {
            return QUOTA_HOLD_EXTRA;
        }
        LocalDate today = LocalDate.now();
        this.consumeDailyResumeQuota(userId, today);
        return "DAILY|" + String.valueOf(today);
    }

    private void consumeDailyResumeQuota(Long userId, LocalDate today) {
        // Q01：先读取持久化账本；账本存在后数据库是唯一扣减/退款事实，Redis 仅作旧版本兼容迁移来源与缓存
        Integer existingUsed;
        try {
            existingUsed = this.resumeOptimizationMapper.selectDailyUsed(userId, today);
        }
        catch (Exception ex) {
            log.warn("Failed to read daily resume quota fact before reserve. userId={}, day={}", userId, today, ex);
            throw new BusinessException(503, "\u6682\u65f6\u65e0\u6cd5\u786e\u8ba4\u989d\u5ea6\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5");
        }
        if (existingUsed == null) {
            String dailyKey = this.buildResumeDailyKey(userId, today);
            int legacyUsed = 0;
            try {
                String legacyRaw = (String)this.stringRedisTemplate.opsForValue().get(dailyKey);
                if (legacyRaw != null && !legacyRaw.isBlank()) {
                    legacyUsed = Integer.parseInt(legacyRaw.trim());
                    if (legacyUsed < 0) {
                        throw new NumberFormatException("negative legacy used count");
                    }
                }
            }
            catch (Exception ex) {
                // 账本缺失且无法确认旧 Redis 用量：禁止按 0 发放额度
                log.warn("Legacy daily resume quota unavailable or invalid before ledger init. userId={}, day={}",
                        userId, today, ex);
                throw new BusinessException(503, "\u6682\u65f6\u65e0\u6cd5\u786e\u8ba4\u989d\u5ea6\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5");
            }
            int initialUsed = Math.min(RESUME_BASE_MAX_DAILY, legacyUsed);
            try {
                // 独立事务原子初始化：只有首个并发请求生效；即使本次因额度用尽/后续步骤失败回滚，
                // 旧用量基线也要可靠落库，避免 Redis 键过期后账本归零。
                this.initializeDailyQuotaLedgerViaProxy(userId, today, initialUsed);
            }
            catch (Exception ex) {
                log.error("Failed to migrate legacy daily resume quota into ledger. userId={}, day={}",
                        new Object[]{userId, today, ex});
                throw new BusinessException(503, "\u6682\u65f6\u65e0\u6cd5\u786e\u8ba4\u989d\u5ea6\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5");
            }
        }
        int reserved;
        try {
            reserved = this.resumeOptimizationMapper.tryIncrementDailyQuota(userId, today, RESUME_BASE_MAX_DAILY);
        }
        catch (Exception ex) {
            log.error("Failed to reserve daily resume quota. userId={}, day={}", new Object[]{userId, today, ex});
            throw new BusinessException(503, "\u6682\u65f6\u65e0\u6cd5\u786e\u8ba4\u989d\u5ea6\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5");
        }
        if (reserved <= 0) {
            throw new BusinessException("\u4eca\u65e5\u7b80\u5386\u4f18\u5316\u6b21\u6570\u5df2\u7528\u5b8c\uff08\u6bcf\u5929\u6700\u591a5\u6b21\uff09\uff0c\u8bf7\u660e\u5929\u518d\u6765");
        }
        this.syncDailyQuotaCache(userId, today);
    }

    private void rememberQuotaHold(String taskId, String quotaHold) {
        this.stringRedisTemplate.opsForValue().set((RESUME_QUOTA_HOLD_PREFIX + taskId), quotaHold, RESUME_QUOTA_MEMO_TTL);
    }

    /** 释放本次实际占用的额度（同步调用失败/事务回滚补偿）：数据库事实 + Redis 缓存修复。 */
    private boolean releaseResumeQuota(Long userId, String quotaHold) {
        if (quotaHold == null || quotaHold.isBlank()) {
            return false;
        }
        try {
            if (quotaHold.startsWith(QUOTA_HOLD_EXTRA)) {
                return this.userMapper.incrementExtraResumeQuota(userId) > 0;
            }
            if (quotaHold.startsWith(QUOTA_HOLD_DAILY)) {
                LocalDate holdDate = this.parseQuotaHoldDate(quotaHold);
                if (holdDate == null) {
                    return false;
                }
                this.resumeOptimizationMapper.decrementDailyQuota(userId, holdDate);
                this.syncDailyQuotaCache(userId, holdDate);
                return true;
            }
        }
        catch (Exception ex) {
            log.error("Failed to release resume quota. userId={}, hold={}", new Object[]{userId, quotaHold, ex});
        }
        return false;
    }

    /** 旧兼容路径的额度释放（仅用于数据库确认缺少占用来源的历史任务）。 */
    private boolean releaseLegacyResumeQuota(Long userId, String quotaHold) {
        if (quotaHold == null || quotaHold.isBlank()) {
            return false;
        }
        try {
            if (quotaHold.startsWith(QUOTA_HOLD_EXTRA)) {
                return this.userMapper.incrementExtraResumeQuota(userId) > 0;
            }
            LocalDate holdDate = LocalDate.now();
            int separator = quotaHold.indexOf(124);
            if (separator > 0) {
                String rawDate = quotaHold.substring(separator + 1).trim();
                try {
                    holdDate = LocalDate.parse(rawDate);
                }
                catch (Exception exception) {
                    // empty catch block
                }
            }
            return this.stringRedisTemplate.opsForValue().decrement(this.buildResumeDailyKey(userId, holdDate)) != null;
        }
        catch (Exception ex) {
            log.error("Failed to release legacy resume quota. userId={}, hold={}", new Object[]{userId, quotaHold, ex});
            return false;
        }
    }

    /**
     * 按数据库当日占用事实同步 Redis 计数缓存；仅在事务提交后写入，缓存失败不影响数据库事实。
     */
    private void initializeDailyQuotaLedgerViaProxy(Long userId, LocalDate day, int legacyUsed) {
        InterviewService proxy = null;
        try {
            proxy = (InterviewService)this.applicationContext.getBean(InterviewService.class);
        }
        catch (Exception ex) {
            log.warn("Failed to resolve proxy for daily quota ledger init, fallback local. userId={}", userId, ex);
        }
        if (proxy != null && proxy != this) {
            proxy.initializeDailyQuotaLedgerInNewTransaction(userId, day, legacyUsed);
            return;
        }
        this.initializeDailyQuotaLedgerInNewTransaction(userId, day, legacyUsed);
    }

    /**
     * Q01：旧版本当日用量基线原子迁移到账本（独立事务提交）。
     * 账本缺失且旧用量已满时，即使本次请求被拒绝，迁移结果也不能随调用方事务回滚。
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void initializeDailyQuotaLedgerInNewTransaction(Long userId, LocalDate day, int legacyUsed) {
        this.resumeOptimizationMapper.insertDailyQuotaIfAbsent(userId, day, legacyUsed);
    }

    private void syncDailyQuotaCache(Long userId, LocalDate date) {
        Integer used;
        try {
            used = this.resumeOptimizationMapper.selectDailyUsed(userId, date);
        }
        catch (Exception ex) {
            log.warn("Failed to read daily resume quota fact. userId={}, day={}", userId, date, ex);
            return;
        }
        if (used == null) {
            return;
        }
        int snapshot = Math.max(0, used);
        Runnable sync = () -> {
            try {
                this.stringRedisTemplate.opsForValue().set(
                        this.buildResumeDailyKey(userId, date),
                        String.valueOf(snapshot),
                        Duration.ofDays(1L));
            }
            catch (Exception ex) {
                log.warn("Failed to sync daily resume quota cache. userId={}, day={}", userId, date, ex);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sync.run();
                }
            });
        }
        else {
            sync.run();
        }
    }

    private boolean refundResumeQuota(Long userId, String taskId) {
        if (userId == null || taskId == null) {
            return false;
        }
        String holdKey = RESUME_QUOTA_HOLD_PREFIX + taskId;
        ResumeOptimization task;
        // R02：数据库查询失败时任务可能已按数据库事实完成退款，绝不回退旧 Redis 路径二次退款
        try {
            task = this.resumeOptimizationMapper.selectByTaskIdAndUserId(taskId, userId);
        }
        catch (Exception ex) {
            log.warn("Failed to read resume quota hold record, keep refund pending. taskId={}", new Object[]{taskId, ex});
            return false;
        }
        if (task == null) {
            log.warn("Resume task not found, skip quota refund. taskId={}, userId={}", taskId, userId);
            return false;
        }
        String persistedHold = task.getQuotaHold();
        if (persistedHold != null && !persistedHold.isBlank()) {
            if (task.getQuotaRefunded() != null && task.getQuotaRefunded() >= 1) {
                return false;
            }
            boolean refunded = this.refundPersistedResumeQuota(userId, taskId, persistedHold);
            if (refunded) {
                this.deleteResumeCacheKeyQuietly(holdKey);
                log.info("Resume quota refunded. userId={}, taskId={}, hold={}",
                        new Object[]{userId, taskId, persistedHold});
            } else {
                log.warn("Resume quota refund pending retry. taskId={}, hold={}", taskId, persistedHold);
            }
            return refunded;
        }
        // 仅已确认历史任务缺少持久化占用事实时，走旧 Redis 兼容路径
        return this.refundLegacyResumeQuota(userId, taskId, holdKey);
    }

    private boolean refundLegacyResumeQuota(Long userId, String taskId, String holdKey) {
        String quotaHold;
        try {
            quotaHold = (String)this.stringRedisTemplate.opsForValue().get(holdKey);
        }
        catch (Exception ex) {
            log.warn("Failed to read legacy resume quota hold. taskId={}", taskId, ex);
            return false;
        }
        if (quotaHold == null || quotaHold.isBlank()) {
            return false;
        }
        String refundKey = RESUME_QUOTA_REFUNDED_PREFIX + taskId;
        try {
            Boolean firstRefund = this.stringRedisTemplate.opsForValue().setIfAbsent(refundKey, "1", RESUME_QUOTA_MEMO_TTL);
            if (!Boolean.TRUE.equals(firstRefund)) {
                return false;
            }
        }
        catch (Exception ex) {
            log.warn("Failed to acquire legacy resume refund lock. taskId={}", taskId, ex);
            return false;
        }
        if (!this.releaseLegacyResumeQuota(userId, quotaHold)) {
            try {
                this.stringRedisTemplate.delete(refundKey);
            }
            catch (Exception exception) {
                // empty catch block
            }
            log.warn("Legacy resume quota refund failed, keep retryable. taskId={}, hold={}", taskId, quotaHold);
            return false;
        }
        try {
            this.stringRedisTemplate.delete(holdKey);
        }
        catch (Exception exception) {
            // empty catch block
        }
        log.info("Legacy resume quota refunded. userId={}, taskId={}, hold={}", new Object[]{userId, taskId, quotaHold});
        return true;
    }

    /**
     * 按任务行上的持久化来源退款（BE-03）。
     *
     * <p>赠送额度用单条 UPDATE 同时完成「标记已退」与「归还额度」；
     * 每日额度用 Lua 原子完成「按 taskId 幂等扣减当日计数 + 写已退标记」，
     * 再按退款实际成功结果更新数据库事实，进程在任意步骤崩溃后重试都不会多退或少退。</p>
     */
    private boolean refundPersistedResumeQuota(Long userId, String taskId, String quotaHold) {
        try {
            if (quotaHold.startsWith(QUOTA_HOLD_EXTRA)) {
                return this.resumeOptimizationMapper.refundExtraQuotaOnce(taskId, userId) > 0;
            }
            if (quotaHold.startsWith(QUOTA_HOLD_DAILY)) {
                LocalDate holdDate = this.parseQuotaHoldDate(quotaHold);
                if (holdDate == null) {
                    return false;
                }
                int refunded = this.resumeOptimizationMapper.refundDailyQuotaOnce(taskId, userId, holdDate, quotaHold);
                if (refunded <= 0) {
                    return false;
                }
                this.syncDailyQuotaCache(userId, holdDate);
                return true;
            }
        }
        catch (Exception ex) {
            log.warn("Failed to refund persisted resume quota. taskId={}, hold={}", taskId, quotaHold, ex);
            return false;
        }
        return false;
    }

    private LocalDate parseQuotaHoldDate(String quotaHold) {
        int separator = quotaHold.indexOf('|');
        if (separator < 0 || separator + 1 >= quotaHold.length()) {
            return null;
        }
        try {
            return LocalDate.parse(quotaHold.substring(separator + 1).trim());
        }
        catch (Exception ex) {
            return null;
        }
    }

    private void deleteResumeCacheKeyQuietly(String key) {
        try {
            this.stringRedisTemplate.delete(key);
        }
        catch (Exception exception) {
            // empty catch block
        }
    }

    private void writeResumeResultCache(String resultKey, String payload, String taskId) {
        try {
            this.stringRedisTemplate.opsForValue().set(resultKey, payload, Duration.ofMinutes(30L));
        }
        catch (Exception ex) {
            log.warn("Failed to cache resume result. taskId={}", taskId, ex);
        }
    }

    @Async(value="resumeOptimizeExecutor")
    public void processResumeOptimizeAsync(String taskId, Long userId, String resumeText, String jobDescription, List<String> interviewInsights) {
        String resultKey = "resume:optimize:result:" + userId + ":" + taskId;
        try {
            ResumeOptimizeResponse result = this.deepSeekService.optimizeResume(resumeText, jobDescription, interviewInsights);
            if (result == null) {
                throw new RuntimeException("AI \u7b80\u5386\u5206\u6790\u8fd4\u56de\u7a7a\u7ed3\u679c");
            }
            String contractError = AiBusinessResultValidator.resumeError(result);
            if (contractError != null) {
                throw new BusinessException(500, "AI \u7b80\u5386\u7ed3\u679c\u4e0d\u5b8c\u6574\uff0c\u8bf7\u91cd\u8bd5\uff08" + contractError + "\uff09");
            }
            ResumeOptimizeResultResponse done = new ResumeOptimizeResultResponse();
            done.setStatus("DONE");
            done.setResult(result);
            String resultJson = this.serializeJson(done);
            int affected = this.resumeOptimizationMapper.updateResultByTaskId(taskId, "DONE", resultJson, null);
            if (affected == 0) {
                log.warn("Resume task already finalized, skip DONE overwrite. taskId={}, userId={}", taskId, userId);
                return;
            }
            this.writeResumeResultCache(resultKey, resultJson, taskId);
        }
        catch (Exception e) {
            log.error("Async resume optimization failed. taskId={}, userId={}", new Object[]{taskId, userId, e});
            ResumeOptimizeResultResponse failed = new ResumeOptimizeResultResponse();
            failed.setStatus("FAILED");
            failed.setErrorMessage(e.getMessage());
            String resultJson = this.serializeJson(failed);
            int affected = this.resumeOptimizationMapper.updateResultByTaskId(taskId, "FAILED", resultJson, e.getMessage());
            if (affected == 0) {
                log.warn("Resume task already finalized, skip FAILED overwrite. taskId={}, userId={}", taskId, userId);
                return;
            }
            this.refundResumeQuota(userId, taskId);
            this.writeResumeResultCache(resultKey, resultJson, taskId);
        }
    }

    public ResumeOptimizeResultResponse getOptimizeResult(Long userId, String taskId) {
        ResumeOptimization record;
        if (userId == null) {
            throw new BusinessException(401, "\u672a\u767b\u5f55");
        }
        String resultKey = "resume:optimize:result:" + userId + ":" + taskId;
        String json = null;
        try {
            json = (String)this.stringRedisTemplate.opsForValue().get(resultKey);
        }
        catch (RuntimeException ex) {
            log.warn("Resume result cache unavailable. taskId={}", taskId, ex);
        }
        if (json != null && !json.isBlank()) {
            try {
                ResumeOptimizeResultResponse cached = (ResumeOptimizeResultResponse)this.objectMapper.readValue(json, ResumeOptimizeResultResponse.class);
                if (cached != null && "DONE".equals(cached.getStatus())) {
                    return cached;
                }
            }
            catch (Exception e) {
                log.warn("Failed to deserialize optimize result from Redis. taskId={}", taskId, e);
            }
        }
        if ((record = this.resumeOptimizationMapper.selectByTaskIdAndUserId(taskId, userId)) == null) {
            ResumeOptimizeResultResponse notFound = new ResumeOptimizeResultResponse();
            notFound.setStatus("NOT_FOUND");
            return notFound;
        }
        if ("FAILED".equals(record.getStatus())) {
            this.refundResumeQuota(userId, taskId);
        }
        if ("PROCESSING".equals(record.getStatus()) && this.isResumeTaskTimedOut(record)) {
            return this.markResumeTaskTimedOut(userId, taskId, record, resultKey);
        }
        if (record.getResultJson() != null && !record.getResultJson().isBlank()) {
            try {
                return (ResumeOptimizeResultResponse)this.objectMapper.readValue(record.getResultJson(), ResumeOptimizeResultResponse.class);
            }
            catch (Exception e) {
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
        LocalDateTime base;
        LocalDateTime localDateTime = base = record.getUpdatedAt() != null ? record.getUpdatedAt() : record.getCreatedAt();
        if (base == null) {
            return false;
        }
        return base.plus(RESUME_TASK_TIMEOUT).isBefore(LocalDateTime.now());
    }

    private ResumeOptimizeResultResponse markResumeTaskTimedOut(Long userId, String taskId, ResumeOptimization record, String resultKey) {
        int affected;
        String message = "\u5206\u6790\u8d85\u65f6\uff0c\u8bf7\u5237\u65b0\u67e5\u770b\u5269\u4f59\u989d\u5ea6";
        ResumeOptimizeResultResponse failed = new ResumeOptimizeResultResponse();
        failed.setStatus("FAILED");
        failed.setErrorMessage(message);
        failed.setResumeText(record.getResumeText());
        failed.setJobDescription(record.getJobDescription());
        String failedJson = this.serializeJson(failed);
        try {
            affected = this.resumeOptimizationMapper.updateResultByTaskId(taskId, "FAILED", failedJson, message);
        }
        catch (Exception ex) {
            log.warn("Failed to persist resume timeout state. taskId={}, userId={}", new Object[]{taskId, userId, ex});
            failed.setErrorMessage("\u5206\u6790\u8d85\u65f6\uff0c\u6b63\u5728\u6838\u5bf9\u989d\u5ea6\uff0c\u8bf7\u7a0d\u540e\u5237\u65b0\u67e5\u770b");
            return failed;
        }
        if (affected == 0) {
            log.warn("Resume task already finalized, skip timeout overwrite. taskId={}, userId={}", taskId, userId);
            return this.readFinalResumeState(userId, taskId);
        }
        if (this.refundResumeQuota(userId, taskId)) {
            failed.setErrorMessage("\u5206\u6790\u8d85\u65f6\uff0c\u672c\u6b21\u672a\u6d88\u8017\u6b21\u6570\uff0c\u8bf7\u91cd\u65b0\u5206\u6790");
            failedJson = this.serializeJson(failed);
        }
        this.writeResumeResultCache(resultKey, failedJson, taskId);
        log.warn("Resume task timed out, marked FAILED. taskId={}, userId={}", taskId, userId);
        return failed;
    }

    private ResumeOptimizeResultResponse readFinalResumeState(Long userId, String taskId) {
        ResumeOptimization row = this.resumeOptimizationMapper.selectByTaskIdAndUserId(taskId, userId);
        if (row != null && row.getResultJson() != null) {
            try {
                return (ResumeOptimizeResultResponse)this.objectMapper.readValue(row.getResultJson(), ResumeOptimizeResultResponse.class);
            }
            catch (Exception ex) {
                log.warn("Cannot read final resume state. taskId={}", taskId, ex);
            }
        }
        ResumeOptimizeResultResponse result = new ResumeOptimizeResultResponse();
        result.setStatus(row == null ? "NOT_FOUND" : row.getStatus());
        return result;
    }

    public ResumeOptimizeResultResponse getLatestOptimization(Long userId) {
        if (userId == null) {
            throw new BusinessException(401, "\u672a\u767b\u5f55");
        }
        ResumeOptimization record = this.resumeOptimizationMapper.selectLatestByUserId(userId);
        if (record == null) {
            return null;
        }
        ResumeOptimizeResultResponse response = new ResumeOptimizeResultResponse();
        if ("FAILED".equals(record.getStatus())) {
            this.refundResumeQuota(userId, record.getTaskId());
        }
        response.setStatus(record.getStatus());
        response.setResumeText(record.getResumeText());
        response.setJobDescription(record.getJobDescription());
        response.setTaskId(record.getTaskId());
        if (record.getResultJson() != null && !record.getResultJson().isBlank()) {
            try {
                ResumeOptimizeResultResponse parsed = (ResumeOptimizeResultResponse)this.objectMapper.readValue(record.getResultJson(), ResumeOptimizeResultResponse.class);
                response.setResult(parsed.getResult());
                response.setErrorMessage(parsed.getErrorMessage());
            }
            catch (Exception e) {
                log.warn("Failed to parse stored result. recordId={}", record.getId(), e);
                response.setStatus("FAILED");
                response.setErrorMessage("\u7ed3\u679c\u89e3\u6790\u5931\u8d25");
            }
        }
        return response;
    }

    public List<ResumeHistoryItemResponse> listResumeHistory(Long userId, Integer limit) {
        if (userId == null) {
            throw new BusinessException(401, "\u672a\u767b\u5f55");
        }
        int size = limit == null || limit < 1 ? 20 : Math.min(limit, 50);
        List<ResumeOptimization> records = this.resumeOptimizationMapper.listDoneByUserId(userId, size);
        ArrayList<ResumeHistoryItemResponse> items = new ArrayList<ResumeHistoryItemResponse>();
        if (records == null) {
            return items;
        }
        for (ResumeOptimization record : records) {
            ResumeHistoryItemResponse item = new ResumeHistoryItemResponse();
            item.setTaskId(record.getTaskId());
            item.setTargetJob(record.getTargetJob());
            item.setStatus(record.getStatus());
            item.setCreatedAt(record.getCreatedAt() == null ? null : record.getCreatedAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
            String resultJson = record.getResultJson();
            if (resultJson != null && !resultJson.isBlank()) {
                try {
                    ResumeOptimizeResultResponse parsed = (ResumeOptimizeResultResponse)this.objectMapper.readValue(resultJson, ResumeOptimizeResultResponse.class);
                    ResumeOptimizeResponse result = parsed.getResult();
                    if (result != null) {
                        item.setOverallScore(result.getOverallScore());
                        item.setSummary(result.getSummary());
                        item.setDimensions(result.getDimensions());
                    }
                }
                catch (Exception ex) {
                    log.warn("Failed to parse resume history result. taskId={}", record.getTaskId(), ex);
                }
            }
            item.setResumeName(this.resolveResumeNameForDisplay(record));
            items.add(item);
        }
        return items;
    }

    private String resolveResumeNameForDisplay(ResumeOptimization record) {
        String dateText;
        String name = this.trimToNull(record.getResumeName());
        if (name != null) {
            return name;
        }
        String targetJob = this.trimToNull(record.getTargetJob());
        String string = dateText = record.getCreatedAt() == null ? "" : record.getCreatedAt().format(DateTimeFormatter.ofPattern("MM-dd"));
        if (targetJob != null) {
            return dateText.isEmpty() ? targetJob : targetJob + " \u00b7 " + dateText;
        }
        return dateText.isEmpty() ? "\u672a\u547d\u540d\u7b80\u5386" : "\u7b80\u5386 \u00b7 " + dateText;
    }

    private String resolveResumeName(ResumeOptimizeRequest request, LocalDateTime now) {
        String name;
        String string = name = request == null ? null : this.trimToNull(request.getResumeName());
        if (name != null) {
            return name.length() > 64 ? name.substring(0, 64) : name;
        }
        String targetJob = request == null ? null : this.trimToNull(request.getTargetJob());
        String dateText = now.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"));
        if (targetJob != null) {
            String generated = targetJob.length() > 40 ? targetJob.substring(0, 40) : targetJob;
            generated = generated + " \u00b7 " + dateText;
            return generated.length() > 64 ? generated.substring(0, 64) : generated;
        }
        return "\u7b80\u5386 \u00b7 " + dateText;
    }

    private BigDecimal toBigDecimal(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return new BigDecimal(value.toString());
        }
        catch (NumberFormatException ex) {
            return null;
        }
    }

    private String serializeJson(Object obj) {
        try {
            return this.objectMapper.writeValueAsString(obj);
        }
        catch (Exception e) {
            throw new RuntimeException("JSON serialization failed", e);
        }
    }

    public QuotaInfoResponse getResumeQuota(Long userId) {
        User user;
        LocalDate today = LocalDate.now();
        this.recoverPendingResumeQuotaOperations(userId);
        Integer dbUsed;
        try {
            dbUsed = this.resumeOptimizationMapper.selectDailyUsed(userId, today);
        }
        catch (Exception ex) {
            log.warn("Failed to read daily resume quota from database. userId={}", userId, ex);
            // Q05：数据库事实不可读时明确失败，不能悄悄按已用 0 展示满额
            throw new BusinessException(503, "\u6682\u65f6\u65e0\u6cd5\u786e\u8ba4\u989d\u5ea6\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5");
        }
        int used = 0;
        if (dbUsed != null) {
            used = Math.max(0, dbUsed);
        }
        else {
            // 仅当数据库确认没有当日账本记录时，才兼容读取旧 Redis 计数
            String dailyKey = this.buildResumeDailyKey(userId, today);
            String usedStr;
            try {
                usedStr = (String)this.stringRedisTemplate.opsForValue().get(dailyKey);
            }
            catch (Exception ex) {
                log.warn("Failed to read legacy daily resume quota from Redis. userId={}", userId, ex);
                throw new BusinessException(503, "\u6682\u65f6\u65e0\u6cd5\u786e\u8ba4\u989d\u5ea6\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5");
            }
            if (usedStr != null) {
                try {
                    used = Math.max(0, Integer.parseInt(usedStr.trim()));
                }
                catch (NumberFormatException ex) {
                    log.warn("Invalid legacy daily resume quota in Redis. userId={}, value={}", userId, usedStr);
                    throw new BusinessException(503, "\u6682\u65f6\u65e0\u6cd5\u786e\u8ba4\u989d\u5ea6\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5");
                }
            }
        }
        int extraQuota = (user = (User)this.userMapper.selectById(userId)) != null && user.getExtraResumeQuota() != null ? user.getExtraResumeQuota() : 0;
        int baseRemaining = Math.max(0, 5 - Math.max(0, used));
        int totalRemaining = baseRemaining + Math.max(0, extraQuota);
        QuotaInfoResponse response = new QuotaInfoResponse();
        response.setBaseRemaining(baseRemaining);
        response.setExtraRemaining(Math.max(0, extraQuota));
        response.setTotalRemaining(totalRemaining);
        response.setRemainingResumeOptimizations(totalRemaining);
        response.setMaxResumeOptimizations(5);
        return response;
    }

    public InterviewReportListResponse listReports(Long userId, Integer page, Integer size, String mode) {
        if (userId == null) {
            throw new BusinessException(401, "\u672a\u767b\u5f55");
        }
        int pageNum = ServiceUtils.pageOrDefault(page);
        int pageSize = ServiceUtils.pageSizeOrDefault(size);
        String normalizedMode = this.normalizeReportMode(mode);
        Integer difficulty = this.modeToDifficulty(normalizedMode);
        long total = this.interviewSessionMapper.countCompletedSessions(userId, normalizedMode, difficulty);
        int offset = (pageNum - 1) * pageSize;
        List<Map<String, Object>> rows = this.interviewSessionMapper.listCompletedSessions(userId, normalizedMode, difficulty, offset, pageSize);
        ArrayList<InterviewReportListResponse.ReportItem> items = new ArrayList<InterviewReportListResponse.ReportItem>();
        int scoredCount = 0;
        int avgScore = 0;
        int maxScore = 0;
        try {
            Map<String, Object> agg = this.interviewSessionMapper.aggregateScores(userId, normalizedMode, difficulty);
            if (agg != null) {
                Integer count = ServiceUtils.toIntegerOrNull(agg.get("scoredCount"));
                scoredCount = count == null ? 0 : count;
                BigDecimal avg = this.toBigDecimal(agg.get("avgScore"));
                BigDecimal max = this.toBigDecimal(agg.get("maxScore"));
                avgScore = avg == null ? 0 : avg.setScale(0, RoundingMode.HALF_UP).intValue();
                maxScore = max == null ? 0 : max.setScale(0, RoundingMode.HALF_UP).intValue();
            }
        }
        catch (Exception ex) {
            log.warn("Failed to aggregate report scores. userId={}", userId, ex);
        }
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                InterviewReportListResponse.ReportItem item = new InterviewReportListResponse.ReportItem();
                item.setSessionId(ServiceUtils.toLongOrNull(row.get("id")));
                item.setTitle(this.asString(row.get("title")));
                item.setMode(this.difficultyToModeString(ServiceUtils.toIntegerOrNull(row.get("difficulty"))));
                item.setStyle(this.focusToStyleString(ServiceUtils.toIntegerOrNull(row.get("focus"))));
                item.setTotalScore(this.extractTotalScore(this.asString(row.get("evaluation"))));
                item.setFinishedAt(this.asString(row.get("finished_at")));
                item.setTurnCount(ServiceUtils.toIntegerOrNull(row.get("answeredTurns")));
                item.setCoverageRate(this.extractCoverageRate(this.asString(row.get("evaluation"))));
                item.setIsRetrain(row.get(FIELD_RETRAIN_FROM) != null);
                item.setRetrainFromSessionId(ServiceUtils.toLongOrNull(row.get(FIELD_RETRAIN_FROM)));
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
            throw new BusinessException(401, "\u672a\u767b\u5f55");
        }
        if (sessionId == null || sessionId <= 0L) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1asessionId \u975e\u6cd5");
        }
        Map<String, Object> row = this.interviewSessionMapper.selectSessionById(sessionId);
        if (row == null || row.isEmpty()) {
            throw new BusinessException(404, "\u9762\u8bd5\u8bb0\u5f55\u4e0d\u5b58\u5728");
        }
        Long ownerId = ServiceUtils.toLongOrNull(row.get("user_id"));
        if (!userId.equals(ownerId)) {
            throw new BusinessException(403, "\u65e0\u6743\u67e5\u770b\u8be5\u9762\u8bd5\u8bb0\u5f55");
        }
        String evaluationJson = this.asString(row.get("evaluation"));
        if (evaluationJson == null || evaluationJson.isBlank()) {
            throw new BusinessException(40401, "\u8be5\u9762\u8bd5\u5c1a\u672a\u751f\u6210\u8bc4\u4f30\u62a5\u544a");
        }
        try {
            EvaluateInterviewResponse report = (EvaluateInterviewResponse)this.objectMapper.readValue(evaluationJson, EvaluateInterviewResponse.class);
            return report;
        }
        catch (Exception ex) {
            throw new BusinessException(500, "\u8bc4\u4f30\u62a5\u544a\u89e3\u6790\u5931\u8d25");
        }
    }

    public byte[] generateReportPdf(Long userId, Long sessionId) {
        if (userId == null) {
            throw new BusinessException(401, "\u672a\u767b\u5f55");
        }
        if (sessionId == null || sessionId <= 0L) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1asessionId \u975e\u6cd5");
        }
        Map<String, Object> row = this.interviewSessionMapper.selectSessionById(sessionId);
        if (row == null || row.isEmpty()) {
            throw new BusinessException(404, "\u9762\u8bd5\u8bb0\u5f55\u4e0d\u5b58\u5728");
        }
        Long ownerId = ServiceUtils.toLongOrNull(row.get("user_id"));
        if (!userId.equals(ownerId)) {
            throw new BusinessException(403, "\u65e0\u6743\u67e5\u770b\u8be5\u9762\u8bd5\u8bb0\u5f55");
        }
        String title = this.asString(row.get("title"));
        if (title == null || title.isBlank()) {
            title = "\u9762\u8bd5\u62a5\u544a";
        }
        String mode = this.difficultyToModeString(ServiceUtils.toIntegerOrNull(row.get("difficulty")));
        String style = this.focusToStyleString(ServiceUtils.toIntegerOrNull(row.get("focus")));
        String date = this.asString(row.get("started_at"));
        if (date != null && date.contains("T")) {
            date = date.substring(0, date.indexOf(84));
        }
        String evaluationJson = this.asString(row.get("evaluation"));
        EvaluateInterviewResponse ev = null;
        if (evaluationJson != null && !evaluationJson.isBlank()) {
            try {
                ev = (EvaluateInterviewResponse)this.objectMapper.readValue(evaluationJson, EvaluateInterviewResponse.class);
            }
            catch (Exception ex) {
                log.warn("Failed to parse evaluation JSON for PDF. sessionId={}", sessionId);
            }
        }
        List<InterviewSessionMessageResponse> allMessages = this.getSessionMessages(userId, sessionId, null, 100);
        return this.renderPdf(title, ev, allMessages, mode, style, date);
    }

    /*
     * Enabled aggressive exception aggregation
     */
    private byte[] renderPdf(String title, EvaluateInterviewResponse ev, List<InterviewSessionMessageResponse> messages, String mode, String style, String date) {
        try (PDDocument doc = new PDDocument();){
            byte[] byArray;
            try (ByteArrayOutputStream baos = new ByteArrayOutputStream();){
                PDType0Font f = this.loadChineseFont(doc);
                PDType0Font fb = this.loadChineseBoldFont(doc);
                if (fb == null) {
                    fb = f;
                }
                if (f == null) {
                    throw new BusinessException(500, "PDF \u5b57\u4f53\u52a0\u8f7d\u5931\u8d25");
                }
                float y = PH - 52.0f;
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                PDPageContentStream cs = new PDPageContentStream(doc, page);
                int[] pageNum = new int[]{1};
                y = this.drawCentered(cs, fb, 20.0f, "\u9762\u8bd5\u8bc4\u4f30\u62a5\u544a", y, 1976635);
                y -= 16.0f;
                String modeLabel = "ALGORITHM".equalsIgnoreCase(mode) ? "\u7b97\u6cd5\u9762\u8bd5" : "\u7efc\u5408\u9762\u8bd5";
                String styleLabel = "PRESSURE".equalsIgnoreCase(style) ? "\u538b\u529b\u5f0f" : "\u5f15\u5bfc\u5f0f";
                String meta = title + " | " + modeLabel + " \u00b7 " + styleLabel;
                if (date != null && !date.isBlank()) {
                    meta = meta + " | " + date;
                }
                y = this.drawCentered(cs, f, 9.0f, meta, y, 6583435);
                y -= 20.0f;
                if (ev != null && ev.getTotalScore() != null) {
                    int sc = ev.getTotalScore();
                    String label = this.scoreLabel(sc);
                    y = this.drawCentered(cs, fb, 18.0f, sc + " / 100  (" + label + ")", y, this.scoreColor(sc));
                    y -= 20.0f;
                    String summary = this.nn(ev.getSummary());
                    if (!summary.isBlank()) {
                        for (String line : this.wrapLines(summary, (int)CW, f, 10.0f)) {
                            if (y < 60.0f) {
                                cs = this.newPage(cs, doc, page, pageNum);
                                y = PH - 52.0f;
                            }
                            this.drawTextAbs(cs, f, 10.0f, line, 52.0f, y, 6583435);
                            y -= 14.0f;
                        }
                    }
                    y -= 14.0f;
                    if (ev.getDimensions() != null && !ev.getDimensions().isEmpty()) {
                        this.drawTextAbs(cs, f, 10.0f, "\u5404\u7ef4\u5ea6\u5f97\u5206", 52.0f, y, 1976635);
                        y -= 14.0f;
                        for (EvaluateInterviewResponse.DimensionScore d : ev.getDimensions()) {
                            String cmt;
                            if (d == null) {
                                continue;
                            }
                            if (y < 60.0f) {
                                cs = this.newPage(cs, doc, page, pageNum);
                                y = PH - 52.0f;
                            }
                            Integer dmax = d.getMaxScore();
                            Integer dscore = d.getScore();
                            String dName = d.getName() != null ? d.getName() : "";
                            String maxText = dmax != null && dmax > 0 ? String.valueOf(dmax) : "\u2014";
                            String scoreText;
                            int scoreTone;
                            if (dscore == null || Boolean.TRUE.equals(d.getEvidenceInsufficient())) {
                                // 证据不足或分数缺失：不计算比例、不输出 null/0，按未知与中性色呈现
                                scoreText = dName + "  \u2014/" + maxText + "  \u8bc1\u636e\u4e0d\u8db3";
                                scoreTone = 6583435;
                            } else if (dmax == null || dmax <= 0) {
                                // 满分缺失或无效：保留分数，不计算比例，使用中性色
                                scoreText = dName + "  " + dscore + "/\u2014";
                                scoreTone = 6583435;
                            } else {
                                int pct = dscore * 100 / dmax;
                                scoreText = dName + "  " + dscore + "/" + dmax;
                                scoreTone = this.barColor(pct);
                            }
                            this.drawTextAbs(cs, f, 10.0f, scoreText, 52.0f, y, scoreTone);
                            y -= 12.0f;
                            String string = cmt = d.getComment() != null ? d.getComment() : "";
                            if (!cmt.isBlank()) {
                                for (String cl : this.wrapLines(cmt, (int)CW, f, 8.0f)) {
                                    if (y < 60.0f) {
                                        cs = this.newPage(cs, doc, page, pageNum);
                                        y = PH - 52.0f;
                                    }
                                    this.drawTextAbs(cs, f, 8.0f, cl, 52.0f, y, 6583435);
                                    y -= 10.0f;
                                }
                            }
                            y -= 6.0f;
                        }
                        y -= 6.0f;
                    }
                    y = this.printSection(cs, f, y, doc, page, pageNum, "\u603b\u4f53\u8bc4\u4ef7", this.nn(ev.getSummary()));
                    y = this.printSection(cs, f, y, doc, page, pageNum, "\u4eae\u70b9", ev.getHighlights());
                    y = this.printSection(cs, f, y, doc, page, pageNum, "\u6539\u8fdb\u65b9\u5411", ev.getImprovements());
                    y = this.printSection(cs, f, y, doc, page, pageNum, "\u5b66\u4e60\u5efa\u8bae", ev.getSuggestion());
                    y = this.printSection(cs, f, y, doc, page, pageNum, "\u7b80\u5386\u4f18\u5316\u5efa\u8bae", ev.getResumeAdvice());
                }
                if (messages != null && !messages.isEmpty()) {
                    if (y < 60.0f) {
                        cs = this.newPage(cs, doc, page, pageNum);
                        y = PH - 52.0f;
                    }
                    this.drawTextAbs(cs, f, 11.0f, "\u9762\u8bd5\u5bf9\u8bdd\u8bb0\u5f55", 52.0f, y -= 6.0f, 1976635);
                    y -= 14.0f;
                    for (InterviewSessionMessageResponse msg : messages) {
                        String role;
                        String content;
                        if ("system".equalsIgnoreCase(msg.getRole()) || (content = msg.getContent()) == null || content.isBlank()) continue;
                        boolean isUser = "user".equalsIgnoreCase(msg.getRole());
                        String string = role = isUser ? "\u5019\u9009\u4eba" : "AI \u9762\u8bd5\u5b98";
                        if (y < 60.0f) {
                            cs = this.newPage(cs, doc, page, pageNum);
                            y = PH - 52.0f;
                        }
                        this.drawTextAbs(cs, f, 9.0f, role + " \u00b7 \u7b2c" + msg.getTurnNo() + "\u8f6e", 52.0f, y, isUser ? 2450411 : 8141549);
                        y -= 12.0f;
                        for (String line : this.wrapLines(content, (int)CW, f, 9.0f)) {
                            if (y < 60.0f) {
                                cs = this.newPage(cs, doc, page, pageNum);
                                y = PH - 52.0f;
                            }
                            this.drawTextAbs(cs, f, 9.0f, line, 52.0f, y, 1976635);
                            y -= 12.0f;
                        }
                        y -= 8.0f;
                    }
                }
                this.drawTextAbs(cs, f, 8.0f, "- " + pageNum[0] + " -", PW / 2.0f - 12.0f, 30.0f, 9741240);
                cs.close();
                doc.save((OutputStream)baos);
                byArray = baos.toByteArray();
            }
            return byArray;
        }
        catch (IOException e) {
            log.error("PDF generation failed. title={}", title, e);
            throw new BusinessException(500, "PDF \u751f\u6210\u5931\u8d25");
        }
    }

    private PDPageContentStream newPage(PDPageContentStream cs, PDDocument doc, PDPage page, int[] pageNum) throws IOException {
        cs.close();
        page = new PDPage(PDRectangle.A4);
        doc.addPage(page);
        pageNum[0] = pageNum[0] + 1;
        return new PDPageContentStream(doc, page);
    }

    private float printSection(PDPageContentStream cs, PDType0Font f, float y, PDDocument doc, PDPage page, int[] pageNum, String title, String content) throws IOException {
        if (content == null || content.isBlank()) {
            return y;
        }
        if (y < 60.0f) {
            cs = this.newPage(cs, doc, page, pageNum);
            y = PH - 52.0f;
        }
        this.drawTextAbs(cs, f, 10.0f, title, 52.0f, y, 1976635);
        y -= 12.0f;
        for (String line : this.wrapLines(content, (int)CW, f, 9.0f)) {
            if (y < 60.0f) {
                cs = this.newPage(cs, doc, page, pageNum);
                y = PH - 52.0f;
            }
            this.drawTextAbs(cs, f, 9.0f, line, 52.0f, y, 6583435);
            y -= 12.0f;
        }
        return y -= 8.0f;
    }

    private float drawTextAbs(PDPageContentStream cs, PDType0Font f, float size, String text, float x, float y, int color) throws IOException {
        cs.beginText();
        cs.setFont((PDFont)f, size);
        cs.setNonStrokingColor(InterviewService.cf(color >> 16), InterviewService.cf(color >> 8), InterviewService.cf(color));
        cs.newLineAtOffset(x, y);
        cs.showText(text != null ? text : "");
        cs.endText();
        return y;
    }

    private float drawCentered(PDPageContentStream cs, PDType0Font f, float size, String text, float y, int color) throws IOException {
        float tw = this.stringWidth(f, size, text);
        return this.drawTextAbs(cs, f, size, text, (PW - tw) / 2.0f, y, color);
    }

    private float stringWidth(PDType0Font f, float size, String text) throws IOException {
        return f.getStringWidth(text != null ? text : "") / 1000.0f * size;
    }

    private PDPage newPage(PDDocument doc) {
        PDPage p = new PDPage(PDRectangle.A4);
        doc.addPage(p);
        return p;
    }

    private PDPageContentStream newStream(PDDocument doc, PDPage page) throws IOException {
        return new PDPageContentStream(doc, page);
    }

    private List<String> wrapLines(String text, int maxWidthPt, PDType0Font f, float fontSize) {
        ArrayList<String> result = new ArrayList<String>();
        if (text == null || text.isEmpty()) {
            return result;
        }
        StringBuilder line = new StringBuilder();
        float currentWidth = 0.0f;
        for (char c : text.toCharArray()) {
            if (c == '\n') {
                result.add(line.toString());
                line.setLength(0);
                currentWidth = 0.0f;
                continue;
            }
            line.append(c);
            try {
                currentWidth += f.getStringWidth(String.valueOf(c)) / 1000.0f * fontSize;
            }
            catch (IOException e) {
                currentWidth += fontSize;
            }
            if (!(currentWidth >= (float)maxWidthPt)) continue;
            result.add(line.toString());
            line.setLength(0);
            currentWidth = 0.0f;
        }
        if (line.length() > 0) {
            result.add(line.toString());
        }
        return result;
    }

    private String truncate(String s, int max) {
        if (s == null || s.length() <= max) {
            return s;
        }
        return s.substring(0, max) + "\u2026";
    }

    private String nn(String s) {
        return s == null ? "" : s;
    }

    private PDType0Font loadChineseFont(PDDocument doc) {
        String[] paths;
        for (String p : paths = new String[]{"C:/Windows/Fonts/simhei.ttf", "C:/Windows/Fonts/msyh.ttc", "C:/Windows/Fonts/simsun.ttc", "/System/Library/Fonts/PingFang.ttc", "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc", "/usr/share/fonts/truetype/droid/DroidSansFallbackFull.ttf", "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc"}) {
            File file = new File(p);
            log.info("Checking font file: {} exists={}", p, file.exists());
            if (!file.exists()) continue;
            try {
                TrueTypeFont ttf = new TTFParser().parse(file);
                PDType0Font font = PDType0Font.load((PDDocument)doc, (TrueTypeFont)ttf, (boolean)false);
                log.info("Successfully loaded font: {}", p);
                return font;
            }
            catch (IOException e) {
                log.warn("Failed to load font {}: {}", p, e.getMessage());
            }
        }
        return null;
    }

    private PDType0Font loadChineseBoldFont(PDDocument doc) {
        String[] paths;
        for (String p : paths = new String[]{"C:/Windows/Fonts/msyhbd.ttc", "C:/Windows/Fonts/simhei.ttf", "/System/Library/Fonts/STHeiti Light.ttc", "/usr/share/fonts/truetype/wqy/wqy-microhei.ttc", "/usr/share/fonts/truetype/noto/NotoSansCJK-Bold.ttc"}) {
            File file = new File(p);
            if (!file.exists()) continue;
            try {
                TrueTypeFont ttf = new TTFParser().parse(file);
                return PDType0Font.load((PDDocument)doc, (TrueTypeFont)ttf, (boolean)false);
            }
            catch (IOException e) {
                log.warn("Failed to load bold font {}: {}", p, e.getMessage());
            }
        }
        return null;
    }

    private static float cf(int c) {
        return (float)(c & 0xFF) / 255.0f;
    }

    private void setFill(PDPageContentStream cs, int hex) throws IOException {
        cs.setNonStrokingColor(InterviewService.cf(hex >> 16), InterviewService.cf(hex >> 8), InterviewService.cf(hex));
    }

    private void setStroke(PDPageContentStream cs, int hex) throws IOException {
        cs.setStrokingColor(InterviewService.cf(hex >> 16), InterviewService.cf(hex >> 8), InterviewService.cf(hex));
    }

    private int scoreColor(int s) {
        if (s >= 90) {
            return 366185;
        }
        if (s >= 75) {
            return 2450411;
        }
        if (s >= 60) {
            return 14251782;
        }
        return 14427686;
    }

    private String scoreLabel(int s) {
        if (s >= 90) {
            return "\u4f18\u79c0";
        }
        if (s >= 75) {
            return "\u826f\u597d";
        }
        if (s >= 60) {
            return "\u4e00\u822c";
        }
        return "\u9700\u52aa\u529b";
    }

    private int barColor(int pct) {
        if (pct >= 75) {
            return 366185;
        }
        if (pct >= 50) {
            return 14251782;
        }
        return 14427686;
    }

    private String normalizeReportMode(String mode) {
        if (mode == null || mode.isBlank()) {
            return null;
        }
        String value = mode.trim().toUpperCase(Locale.ROOT);
        if (!"COMPREHENSIVE".equals(value) && !"ALGORITHM".equals(value)) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1amode \u4ec5\u652f\u6301 COMPREHENSIVE/ALGORITHM");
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
            EvaluateInterviewResponse eval = (EvaluateInterviewResponse)this.objectMapper.readValue(evaluationJson, EvaluateInterviewResponse.class);
            return eval == null ? null : eval.getTotalScore();
        }
        catch (Exception ex) {
            return null;
        }
    }

    public SseEmitter streamSession(Long userId, Long sessionId, String streamId, Long messageId) {
        this.getSessionDataWithPermissionCheck(userId, sessionId);
        String normalizedStreamId = this.trimToNull(streamId);
        if (normalizedStreamId != null) {
            return this.streamSingleMessageByStreamId(sessionId, normalizedStreamId);
        }
        Map<String, Object> streamTarget = messageId == null ? this.getLatestStreamMessage(sessionId) : this.getStreamMessageById(sessionId, messageId);
        String content = streamTarget.get("content").toString();
        SseEmitter emitter = new SseEmitter(Long.valueOf(30000L));
        String systemPrompt = "\u4f60\u662f\u8f93\u51fa\u901a\u9053\u3002\u8bf7\u9010\u5b57\u8f93\u51fa\u7528\u6237\u63d0\u4f9b\u7684\u6587\u672c\uff0c\u4e0d\u8981\u6539\u5199\uff0c\u4e0d\u8981\u6dfb\u52a0\u4efb\u4f55\u989d\u5916\u8bf4\u660e\u3002";
        String userPrompt = "\u8bf7\u9010\u5b57\u8f93\u51fa\u4ee5\u4e0b\u6587\u672c\uff1a\n" + content;
        AtomicBoolean completed = new AtomicBoolean(false);
        Disposable disposable = this.deepSeekService.streamRawCompletion(systemPrompt, userPrompt, 0.0).subscribe(data -> {
            block4: {
                try {
                    if (completed.get()) {
                        return;
                    }
                    emitter.send(SseEmitter.event().data(data));
                    if ("[DONE]".equals(data)) {
                        completed.set(true);
                        emitter.complete();
                    }
                }
                catch (Exception ex) {
                    if (!completed.compareAndSet(false, true)) break block4;
                    emitter.completeWithError((Throwable)ex);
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
                }
                catch (Exception exception) {
                    // empty catch block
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
        Map<String, Object> streamData = this.getStreamDataById(sessionId, streamId);
        Long targetMessageId = this.parseLong(streamData.get("targetMessageId"));
        if (targetMessageId == null || targetMessageId <= 0L) {
            throw new BusinessException(404, "\u6d41\u76ee\u6807\u6d88\u606f\u4e0d\u5b58\u5728");
        }
        Map messageData = this.stringRedisTemplate.opsForHash().entries(this.buildSessionMessageKey(sessionId, targetMessageId));
        if (messageData == null || messageData.isEmpty()) {
            throw new BusinessException(404, "\u6d88\u606f\u4e0d\u5b58\u5728");
        }
        String content = this.defaultString(this.asString(messageData.get("content")), "");
        Integer turnNo = this.parseInteger(messageData.get("turnNo"));
        Boolean finished = this.parseBoolean(streamData.get("finished"));
        SseEmitter emitter = new SseEmitter(Long.valueOf(30000L));
        emitter.onTimeout(() -> {
            try {
                emitter.send(SseEmitter.event().name("error").data(this.buildErrorEventData(targetMessageId, "MODEL_TIMEOUT", "\u6a21\u578b\u54cd\u5e94\u8d85\u65f6\uff0c\u5df2\u56de\u9000\u5230\u515c\u5e95\u6587\u6848")));
            }
            catch (Exception exception) {
                // empty catch block
            }
            emitter.complete();
        });
        try {
            ASYNC_EXECUTOR.execute(() -> {
                try {
                    emitter.send(SseEmitter.event().name("message_start").data(this.buildMessageStartEventData(targetMessageId, turnNo)));
                    for (String chunk : this.splitMarkdownContent(content)) {
                        emitter.send(SseEmitter.event().name("delta").data(this.buildDeltaEventData(targetMessageId, chunk)));
                        Thread.sleep(35L);
                    }
                    emitter.send(SseEmitter.event().name("message_done").data(this.buildMessageDoneEventData(targetMessageId)));
                    emitter.send(SseEmitter.event().name("done").data(this.buildDoneEventData(streamId, Boolean.TRUE.equals(finished))));
                    emitter.complete();
                }
                catch (Exception ex) {
                    if (ex instanceof InterruptedException) {
                        Thread.currentThread().interrupt();
                    }
                    try {
                        emitter.send(SseEmitter.event().name("error").data(this.buildErrorEventData(targetMessageId, this.resolveStreamErrorCode(ex), this.resolveStreamErrorMessage(ex))));
                    }
                    catch (Exception exception) {
                        // empty catch block
                    }
                    emitter.completeWithError((Throwable)ex);
                }
            });
        }
        catch (RejectedExecutionException ex) {
            log.warn("SSE fallback rejected (pool full), sessionId={}", sessionId);
            try {
                emitter.send(SseEmitter.event().name("error").data(this.buildErrorEventData(targetMessageId, "SERVER_BUSY", "\u670d\u52a1\u5668\u7e41\u5fd9\uff0c\u8bf7\u7a0d\u540e\u91cd\u8bd5")));
            }
            catch (Exception exception) {
                // empty catch block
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
            List choices;
            Map map = (Map)this.objectMapper.readValue(rawLine, new TypeReference<Map<String, Object>>() {});
            Object choicesObj = map.get("choices");
            if (!(choicesObj instanceof List) || (choices = (List)choicesObj).isEmpty()) {
                return null;
            }
            Object firstChoice = choices.get(0);
            if (!(firstChoice instanceof Map)) {
                return null;
            }
            Map choice = (Map)firstChoice;
            Object deltaObj = choice.get("delta");
            if (!(deltaObj instanceof Map)) {
                return null;
            }
            Map delta = (Map)deltaObj;
            Object contentObj = delta.get("content");
            if (contentObj != null && !contentObj.toString().isEmpty()) {
                return contentObj.toString();
            }
            return null;
        }
        catch (Exception ignored) {
            return null;
        }
    }

    record TurnOutcome(String content, String reviewType, String coverage, String nextAbility) {}

    TurnOutcome parseTurnOutcome(String raw) {
        if (raw == null) {
            return new TurnOutcome(null, null, "NONE", null);
        }
        int marker = raw.indexOf("<!-- IM_META:");
        if (marker < 0) {
            return new TurnOutcome(raw, null, "NONE", null);
        }
        String content = raw.substring(0, marker).trim();
        int end = raw.indexOf("-->", marker);
        if (end < 0) {
            return new TurnOutcome(content, null, "NONE", null);
        }
        try {
            Map meta = (Map)this.objectMapper.readValue(raw.substring(marker + "<!-- IM_META:".length(), end).trim(), new TypeReference<Map<String, Object>>() {});
            String review = this.normalizeReviewType(this.asString(meta.get("reviewType")));
            return new TurnOutcome(content, review, this.normalizeCoverage(this.asString(meta.get("coverage")), review), this.trimToNull(this.asString(meta.get("nextAbility"))));
        }
        catch (Exception ex) {
            return new TurnOutcome(content, null, "NONE", null);
        }
    }

    private String normalizeCoverage(String coverage, String review) {
        String value;
        String string = value = coverage == null ? "" : coverage.trim().toUpperCase(Locale.ROOT);
        if (List.of("COMPLETE", "PARTIAL", "NONE").contains(value)) {
            return value;
        }
        return "POSITIVE".equals(review) ? "COMPLETE" : (review == null ? "NONE" : "PARTIAL");
    }

    private String selectNextAbility(Map<Object, Object> data, int answeredTurn) {
        InterviewTurnPolicy policy = this.resolveTurnPolicy(data);
        if (policy.isRetrain()) {
            return policy.getTurnPlan().goalOf(1).getAbility();
        }
        InterviewTurnPlan.TurnGoal current = policy.getTurnPlan().goalOf(answeredTurn);
        String currentAbility = current == null ? null : current.getAbility();
        List<CoveragePlanItem> items = this.parseCoveragePlan(data.get("coveragePlan"));
        for (CoveragePlanItem item : items) {
            if (Boolean.TRUE.equals(item.getCovered()) || Objects.equals(currentAbility, item.getAbility())) continue;
            return item.getAbility();
        }
        for (CoveragePlanItem item : items) {
            if (Boolean.TRUE.equals(item.getCovered())) continue;
            return item.getAbility();
        }
        return null;
    }

    private String bindNextAbility(Long sessionId, Map<Object, Object> data, int answeredTurn, String requested, String coverage, String generated) {
        InterviewTurnPolicy policy = this.resolveTurnPolicy(data);
        if (policy.isRetrain() || !this.isCoverageDrivenEnabled(data) || policy.isTurnLimitReached(answeredTurn)) {
            return generated;
        }
        String selected = this.selectNextAbility(data, answeredTurn);
        InterviewTurnPlan.TurnGoal current = policy.getTurnPlan().goalOf(answeredTurn);
        InterviewTurnPlan.TurnGoal previous = policy.getTurnPlan().goalOf(answeredTurn - 1);
        boolean valid = false;
        for (CoveragePlanItem item : this.parseCoveragePlan(data.get("coveragePlan"))) {
            if (requested == null || !requested.equals(item.getAbility()) || Boolean.TRUE.equals(item.getCovered())) continue;
            boolean same = current != null && requested.equals(current.getAbility());
            boolean repeated = same && previous != null && requested.equals(previous.getAbility());
            valid = !same || "PARTIAL".equals(coverage) && !repeated;
            if (!valid) continue;
            selected = requested;
        }
        if (selected == null) {
            return generated;
        }
        Map<String, String> patch = Map.of("turnAbility:" + (answeredTurn + 1), selected);
        this.writeSessionPatch(sessionId, patch);
        data.putAll(patch);
        if (!valid) {
            String next = "\u8bf7\u7ed3\u5408\u4f60\u81ea\u5df1\u7684\u9879\u76ee\uff0c\u8bf4\u660e\u300c" + selected + "\u300d\u7684\u5b9e\u73b0\u65b9\u5f0f\u3001\u4f9d\u636e\u53ca\u9002\u7528\u8fb9\u754c\u3002";
            int heading = generated == null ? -1 : generated.indexOf("### \u4e0b\u4e00\u95ee");
            return heading >= 0 ? generated.substring(0, heading) + "### \u4e0b\u4e00\u95ee\n" + next : next;
        }
        return generated;
    }

    private int plannedAbilityCount(Map<Object, Object> data) {
        return (int)this.parseCoveragePlan(data.get("coveragePlan")).stream().filter(item -> item.getAbility() != null).map(CoveragePlanItem::getAbility).distinct().count();
    }

    private int defaultTurn(Map<Object, Object> data) {
        Integer value = this.parseInteger(data.get("currentTurn"));
        return value == null ? 1 : value;
    }

    String buildNextTurnInstructions(Map<Object, Object> data, int answeredTurn) {
        InterviewTurnPolicy policy = this.resolveTurnPolicy(data);
        StringBuilder instruction = new StringBuilder(this.resolveScene(data).describe());
        instruction.append("\n\u8f6e\u6b21\u7531\u670d\u52a1\u7aef\u63a7\u5236\uff0c\u4e0a\u9650 ").append(policy.getTurnLimit()).append(" \u8f6e\uff1b\u7981\u6b62\u81ea\u884c\u63d0\u524d\u7ed3\u675f\u3002");
        instruction.append("\n\u5f53\u524d\u4f5c\u7b54\u76ee\u6807\uff1a").append(this.buildTurnGoalBrief(policy, answeredTurn));
        if (policy.isTurnLimitReached(answeredTurn)) {
            instruction.append("\n\u5df2\u8fbe\u672c\u573a\u4e0a\u9650\u3002\u53ea\u7ed9\u672c\u8f6e\u70b9\u8bc4\u548c\u9762\u8bd5\u603b\u7ed3\uff0c\u4e0d\u518d\u63d0\u65b0\u95ee\u9898\u3002");
        } else {
            instruction.append("\n\u4f18\u5148\u4e0b\u4e00\u95ee\u80fd\u529b\uff1a").append(this.selectNextAbility(data, answeredTurn));
            StringBuilder stringBuilder = instruction.append("\uff1b\u4e0b\u4e00\u8f6e\u89d2\u5ea6\uff1a");
            stringBuilder.append(InterviewTurnPlan.angleLabel(switch (answeredTurn % 3) {
                case 1 -> "EXECUTION";
                case 2 -> "TRADEOFF";
                default -> "PRINCIPLE";
            }));
            instruction.append("\n\u53ef\u9009\u80fd\u529b\u6e05\u5355\uff1a").append(this.serializeJson(this.parseCoveragePlan(data.get("coveragePlan"))));
            instruction.append("\n\u672c\u8f6e\u4e3aPARTIAL\u65f6\u5141\u8bb8\u5bf9\u5f53\u524d\u80fd\u529b\u6362\u89d2\u5ea6\u8ffd\u95ee\u4e00\u6b21\uff0c\u5df2\u8fde\u7eed\u4e24\u8f6e\u76f8\u540c\u5219\u5fc5\u987b\u6362\u9879\uff1bnextAbility\u5fc5\u987b\u4e0e\u5b9e\u9645\u4e0b\u4e00\u95ee\u4e00\u81f4\u3002");
        }
        InterviewBrief brief = this.parseBrief(data.get(FIELD_BRIEF));
        if (brief != null && brief.getAnswers() != null) {
            instruction.append("\n\u5019\u9009\u4eba\u5df2\u786e\u8ba4\u7684\u4e8b\u5b9e\uff1a").append(this.serializeJson(brief.getAnswers()));
        }
        if (policy.isRetrain()) {
            instruction.append("\n\u4e13\u9879\u4e0b\u4e00\u95ee\u76ee\u6807\uff1a").append(this.buildTurnGoalBrief(policy, answeredTurn + 1));
        }
        return instruction.toString();
    }

    private String buildStreamingSystemPrompt(String mode, boolean pressure) {
        return "\u4f60\u662f\u4e3b\u6301\u6a21\u62df\u9762\u8bd5\u7684\u6280\u672f\u9762\u8bd5\u5b98\u3002\u4ee5\u7b2c\u4e00\u4eba\u79f0\u76f4\u63a5\u5bf9\u5019\u9009\u4eba\u8bf4\u8bdd\uff0c\u4e0d\u8f93\u51fa\u601d\u8003\u8fc7\u7a0b\u3002" + ("ALGORITHM".equals(mode) ? "\u672c\u573a\u5173\u6ce8\u7b97\u6cd5\u601d\u8def\u3001\u590d\u6742\u5ea6\u4e0e\u8fb9\u754c\u3002" : "\u672c\u573a\u56f4\u7ed5\u5c97\u4f4d\u3001\u9879\u76ee\u548c\u5de5\u7a0b\u80fd\u529b\u3002") + (pressure ? "\u98ce\u683c\u4e25\u8c28\u76f4\u63a5\uff0c\u8981\u6c42\u53ef\u9a8c\u8bc1\u7684\u8bc1\u636e\u548c\u53d6\u820d\u3002" : "\u98ce\u683c\u4e13\u4e1a\u5e73\u548c\uff0c\u5e2e\u52a9\u5019\u9009\u4eba\u8868\u8fbe\u6e05\u695a\u3002") + "\u9898\u76ee\u80fd\u529b\u4e0e\u89d2\u5ea6\u53ea\u9075\u5faa\u670d\u52a1\u7aef\u8f6e\u6b21\u6307\u4ee4\uff0c\u4e0d\u56fa\u5b9a\u4e3a6\u8f6e\u62165\u6b65\uff0c\u4e0d\u81ea\u884c\u5ba3\u5e03\u63d0\u524d\u7ed3\u675f\u3002\u6b63\u6587\u53ea\u4f7f\u7528\u4ee5\u4e0b\u4e24\u4e2aMarkdown\u6807\u9898\uff1a\n### \u56de\u7b54\u70b9\u8bc4\n\u4f9d\u636e\u672c\u8f6e\u539f\u8bdd\u8bc4\u4ef7\uff0c\u5305\u542b\u70b9\u8bc4\u7ed3\u8bba\u3001\u53c2\u8003\u601d\u8def\u3001\u5177\u4f53\u6539\u8fdb\u5efa\u8bae\u3002\n### \u4e0b\u4e00\u95ee\n\u4e25\u683c\u9488\u5bf9\u6307\u5b9a\u80fd\u529b\u4e0e\u89d2\u5ea6\uff0c\u53ea\u95ee\u4e00\u4e2a\u95ee\u9898\u3002\u670d\u52a1\u7aef\u8981\u6c42\u6536\u5c3e\u65f6\u7528 ### \u9762\u8bd5\u603b\u7ed3 \u4ee3\u66ff\u4e0b\u4e00\u95ee\u3002";
    }

    private String buildStreamingUserPrompt(String jobTitle, String mode, String style, Integer turnNo, Integer algoStep, int totalAlgoSteps, String stepsText, String jdText, String resumeContext, String answerContent, String conversationHistory) {
        boolean isAlgo = "ALGORITHM".equals(mode);
        StringBuilder sb = new StringBuilder();
        sb.append("\u5c97\u4f4d\uff1a").append(this.safe(jobTitle)).append("\n\u6a21\u5f0f\uff1a").append(this.safe(mode)).append("\n\u98ce\u683c\uff1a").append(this.safe(style)).append("\n\u5f53\u524d\u8f6e\u6b21\uff1a").append(turnNo);
        if (isAlgo) {
            sb.append("\n\u7b97\u6cd5\u6b65\u9aa4\uff1a").append(algoStep).append("/").append(totalAlgoSteps).append("\n\u7b97\u6cd5\u6b65\u9aa4\u5b9a\u4e49\uff1a").append(stepsText);
        }
        sb.append("\nJD\uff1a").append(this.safe(jdText)).append("\n\u7b80\u5386\u6458\u8981\uff1a").append(this.safe(resumeContext)).append("\n\u5bf9\u8bdd\u5386\u53f2\uff08\u7528\u4e8e\u7406\u89e3\u4e0a\u4e0b\u6587\uff09\uff1a\n").append(this.safe(conversationHistory)).append("\n\u5019\u9009\u4eba\u672c\u8f6e\u56de\u7b54\uff1a").append(this.safe(answerContent));
        if (isAlgo) {
            sb.append("\n\u8bf7\u6309\u683c\u5f0f\u8f93\u51fa\u5b8c\u6574\u7684\u70b9\u8bc4\u3001\u53c2\u8003\u7b54\u6848\u3001\u6539\u8fdb\u5efa\u8bae\u548c\u4e0b\u4e00\u95ee\u3002\n\u6ce8\u610f\uff1a\u4e0b\u4e00\u95ee\u5fc5\u987b\u4e25\u683c\u5bf9\u5e94\u7b97\u6cd5\u6b65\u9aa4 ").append(algoStep).append(" \u7684\u5b9a\u4e49\u3002");
            if ("PRESSURE".equalsIgnoreCase(style)) {
                sb.append("\n\u5f53\u524d\u4e3a\u538b\u529b\u9762\uff1a\u70b9\u8bc4\u8bed\u6c14\u8981\u5c16\u9510\u76f4\u63a5\uff0c\u4e0d\u5141\u8bb8\u6a21\u7cca\u8868\u626c\uff0c\u8ffd\u95ee\u5fc5\u987b\u5177\u6709\u6311\u6218\u6027\u3002");
            } else {
                sb.append("\n\u5f53\u524d\u4e3a\u5f15\u5bfc\u9762\uff1a\u70b9\u8bc4\u8bed\u6c14\u4e13\u4e1a\u6e29\u548c\uff0c\u8ffd\u95ee\u91cd\u5728\u5faa\u5e8f\u6e10\u8fdb\u5e2e\u52a9\u5019\u9009\u4eba\u8865\u9f50\u4e0d\u8db3\u3002");
            }
            sb.append("\n\u6ce8\u610f\uff1a\u4e0d\u8981\u7528 JSON \u683c\u5f0f\uff0c\u76f4\u63a5\u8f93\u51fa Markdown \u5185\u5bb9\u3002");
        } else {
            sb.append("\n\u8bf7\u6309\u683c\u5f0f\u8f93\u51fa\u5b8c\u6574\u7684\u70b9\u8bc4\u3001\u53c2\u8003\u7b54\u6848\u3001\u6539\u8fdb\u5efa\u8bae\u548c\u4e0b\u4e00\u95ee\u3002\n\u6ce8\u610f\uff1a\u4e0b\u4e00\u95ee\u5fc5\u987b\u662f\u7efc\u5408\u80fd\u529b\u65b9\u5411\u7684\u8ffd\u95ee\uff0c\u4e0d\u8981\u5207\u6362\u5230\u7eaf\u7b97\u6cd5\u9898\u3002");
            if ("PRESSURE".equalsIgnoreCase(style)) {
                sb.append("\n\u5f53\u524d\u4e3a\u538b\u529b\u9762\uff1a\u70b9\u8bc4\u8bed\u6c14\u8981\u5c16\u9510\u76f4\u63a5\uff0c\u4e0d\u5141\u8bb8\u6a21\u7cca\u8868\u626c\uff0c\u8ffd\u95ee\u5fc5\u987b\u5177\u6709\u6311\u6218\u6027\u3002");
            } else {
                sb.append("\n\u5f53\u524d\u4e3a\u5f15\u5bfc\u9762\uff1a\u70b9\u8bc4\u8bed\u6c14\u4e13\u4e1a\u6e29\u548c\uff0c\u8ffd\u95ee\u91cd\u5728\u5faa\u5e8f\u6e10\u8fdb\u5e2e\u52a9\u5019\u9009\u4eba\u8865\u9f50\u4e0d\u8db3\u3002");
            }
            sb.append("\n\u6ce8\u610f\uff1a\u4e0d\u8981\u7528 JSON \u683c\u5f0f\uff0c\u76f4\u63a5\u8f93\u51fa Markdown \u5185\u5bb9\u3002");
        }
        return sb.toString();
    }

    private boolean isSessionFinished(Long sessionId) {
        Object statusObj = this.stringRedisTemplate.opsForHash().get((SESSION_KEY_PREFIX + sessionId), "status");
        return "FINISHED".equals(this.asString(statusObj));
    }

    private void finishStreamedMessage(SseEmitter emitter, Long sessionId, Map<Object, Object> sessionData, String fullContent, Integer nextTurnNo, Integer nextAlgoStep, boolean isAlgoMode, List<String> algoFlowSteps, String nowText, String mode, Integer currentTurnNo, String answerContent, String requestId) {
        TurnOutcome outcome = this.parseTurnOutcome(fullContent);
        Object content = this.trimToNull(outcome.content());
        boolean degraded = content == null || ((String)content).length() < 20;
        String reviewType = this.applyReviewTypeCap(sessionId, currentTurnNo, outcome.reviewType());
        String coverageResult = degraded ? "NONE" : outcome.coverage();
        this.markCoverageProgress(sessionId, sessionData, currentTurnNo, this.resolveTurnPolicy(sessionData), reviewType, coverageResult);
        InterviewTurnPolicy turnPolicy = this.resolveTurnPolicy(sessionData);
        boolean isFinished = turnPolicy.shouldFinish(currentTurnNo, this.resolveCoveredCount(sessionData), this.plannedAbilityCount(sessionData));
        if (degraded) {
            content = this.buildAssistantMarkdownContent(this.buildDegradedReviewContent(currentTurnNo), this.buildFollowupContent(mode, this.asString(sessionData.get("style")), nextTurnNo, nextAlgoStep, isFinished, algoFlowSteps), isFinished);
        }
        if (!isFinished) {
            content = this.bindNextAbility(sessionId, sessionData, currentTurnNo, outcome.nextAbility(), coverageResult, (String)content);
        }
        if (isFinished && content != null && !((String)(content = ((String)content).replaceAll("\\n*(?:\u3010\u4e0b\u4e00\u95ee\u3011|### \u4e0b\u4e00\u95ee)[\\s\\S]*$", ""))).contains("\u9762\u8bd5\u5df2\u5b8c\u6210") && !((String)content).contains("\u9762\u8bd5\u603b\u7ed3")) {
            content = (String)content + "\n\n\u672c\u573a\u6a21\u62df\u9762\u8bd5\u5df2\u5b8c\u6210\u3002";
        }
        Long assistantMessageId = this.nextMessageId();
        this.persistMessage(sessionId, assistantMessageId, "assistant", "ASSISTANT", nextTurnNo, (String)content, null, reviewType, false, nowText, degraded);
        if (!degraded && reviewType == null) {
            this.scheduleReviewTypeClassification(sessionId, assistantMessageId, answerContent, (String)content, currentTurnNo);
        }
        if (isFinished) {
            this.enterReverseQaPhase(sessionId, sessionData, nowText, mode);
        } else if (!this.isSessionFinished(sessionId)) {
            this.updateSessionProgress(sessionId, nextTurnNo, nextAlgoStep, false, nowText, mode);
        }
        this.deleteTurnLock(sessionId, currentTurnNo);
        this.rememberRequestId(sessionId, currentTurnNo, requestId);
        try {
            HashMap<String, Object> doneData = new HashMap<String, Object>();
            doneData.put("messageId", assistantMessageId);
            doneData.put("turnNo", nextTurnNo);
            doneData.put("content", content);
            doneData.put(FIELD_REVIEW_CONTENT, this.extractReviewContent("assistant", (String)content));
            doneData.put("isFinished", isFinished);
            doneData.put("reviewType", reviewType);
            doneData.put("degraded", degraded);
            doneData.put(FIELD_INTERVIEW_PHASE, isFinished ? InterviewPhase.REVERSE_QA.name() : InterviewPhase.QA.name());
            if (isAlgoMode) {
                HashMap<String, Object> flow = new HashMap<String, Object>();
                flow.put("enabled", true);
                flow.put("steps", algoFlowSteps);
                flow.put("currentStep", nextAlgoStep);
                doneData.put("algoFlow", flow);
            }
            emitter.send(SseEmitter.event().name("done").data(doneData));
        }
        catch (Exception ex) {
            log.warn("Failed to send done SSE event. sessionId={}", sessionId, ex);
        }
        emitter.complete();
    }

    private void handleStreamError(SseEmitter emitter, Long sessionId, Map<Object, Object> sessionData, String partialContent, Integer currentTurnNo, Integer algoStep, String mode, List<String> algoFlowSteps, String nowText, String answerContent, Throwable error, String requestId) {
        Object content;
        boolean degraded;
        log.warn("AI streaming failed, falling back to template. sessionId={}, turnNo={}, errorClass={}, message={}", new Object[]{sessionId, currentTurnNo, error.getClass().getName(), error.getMessage(), error});
        String reviewType = null;
        Integer nextTurnNo = currentTurnNo + 1;
        boolean bl = degraded = this.trimToNull(this.parseTurnOutcome(partialContent).content()) == null;
        if (!degraded) {
            content = partialContent;
        } else {
            String errorHint = this.extractDeepSeekErrorHint(error);
            content = this.buildAssistantMarkdownContent(this.buildDegradedReviewContent(currentTurnNo), this.buildFollowupContent(mode, this.asString(sessionData.get("style")), nextTurnNo, algoStep, false, algoFlowSteps), false);
            if (errorHint != null) {
                content = "> \u63d0\u793a\uff1a" + errorHint + "\n\n" + (String)content;
            }
        }
        boolean isAlgoMode = "ALGORITHM".equals(mode);
        Long assistantMessageId = this.nextMessageId();
        this.persistMessage(sessionId, assistantMessageId, "assistant", "ASSISTANT", nextTurnNo, (String)content, null, reviewType, false, nowText, degraded);
        if (!this.isSessionFinished(sessionId)) {
            this.updateSessionProgress(sessionId, nextTurnNo, algoStep, false, nowText, mode);
        }
        this.deleteTurnLock(sessionId, currentTurnNo);
        this.rememberRequestId(sessionId, currentTurnNo, requestId);
        try {
            HashMap<String, Object> doneData = new HashMap<String, Object>();
            doneData.put("messageId", assistantMessageId);
            doneData.put("turnNo", nextTurnNo);
            doneData.put("content", content);
            doneData.put(FIELD_REVIEW_CONTENT, this.extractReviewContent("assistant", (String)content));
            doneData.put("isFinished", false);
            doneData.put("reviewType", reviewType);
            doneData.put("degraded", degraded);
            if (isAlgoMode) {
                HashMap<String, Object> flow = new HashMap<String, Object>();
                flow.put("enabled", true);
                flow.put("steps", algoFlowSteps);
                flow.put("currentStep", algoStep);
                doneData.put("algoFlow", flow);
            }
            emitter.send(SseEmitter.event().name("done").data(doneData));
        }
        catch (Exception ex) {
            log.warn("Failed to send error done SSE event. sessionId={}", sessionId, ex);
        }
        emitter.complete();
    }

    private void handleStreamTimeout(SseEmitter emitter, Long sessionId, Map<Object, Object> sessionData, String partialContent, Integer currentTurnNo, Integer algoStep, String mode, List<String> algoFlowSteps, String nowText, String answerContent, String requestId) {
        log.warn("AI streaming timeout. sessionId={}, turnNo={}", sessionId, currentTurnNo);
        String reviewType = null;
        Integer nextTurnNo = currentTurnNo + 1;
        boolean degraded = this.trimToNull(this.parseTurnOutcome(partialContent).content()) == null;
        Object content = !degraded ? partialContent + "\n\n\uff08AI \u8f93\u51fa\u4e2d\u65ad\uff0c\u4ee5\u4e0a\u4e3a\u90e8\u5206\u5185\u5bb9\uff09" : this.buildAssistantMarkdownContent(this.buildDegradedReviewContent(currentTurnNo), this.buildFollowupContent(mode, this.asString(sessionData.get("style")), nextTurnNo, algoStep, false, algoFlowSteps), false);
        boolean isAlgoMode = "ALGORITHM".equals(mode);
        Long assistantMessageId = this.nextMessageId();
        this.persistMessage(sessionId, assistantMessageId, "assistant", "ASSISTANT", nextTurnNo, (String)content, null, reviewType, false, nowText, degraded);
        if (!this.isSessionFinished(sessionId)) {
            this.updateSessionProgress(sessionId, nextTurnNo, algoStep, false, nowText, mode);
        }
        this.deleteTurnLock(sessionId, currentTurnNo);
        this.rememberRequestId(sessionId, currentTurnNo, requestId);
        try {
            HashMap<String, Object> doneData = new HashMap<String, Object>();
            doneData.put("messageId", assistantMessageId);
            doneData.put("turnNo", nextTurnNo);
            doneData.put("content", content);
            doneData.put(FIELD_REVIEW_CONTENT, this.extractReviewContent("assistant", (String)content));
            doneData.put("isFinished", false);
            doneData.put("reviewType", reviewType);
            doneData.put("degraded", degraded);
            if (isAlgoMode) {
                HashMap<String, Object> flow = new HashMap<String, Object>();
                flow.put("enabled", true);
                flow.put("steps", algoFlowSteps);
                flow.put("currentStep", algoStep);
                doneData.put("algoFlow", flow);
            }
            emitter.send(SseEmitter.event().name("done").data(doneData));
        }
        catch (Exception exception) {
            // empty catch block
        }
        emitter.complete();
    }

    /**
     * 把模型调用异常翻译成用户可读提示（M07-AI-01：渠道可由后台切换，
     * 因此不再写死 DeepSeek 或 deepseek.api-key 配置项名称）。
     */
    private String extractDeepSeekErrorHint(Throwable error) {
        if (error == null) {
            return null;
        }
        String message = error.getMessage();
        if (message == null) {
            return null;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        if (lower.contains("401") || lower.contains("unauthorized") || message.contains("鉴权失败")) {
            return "AI 渠道密钥无效或已过期，已使用模板点评代替。请在后台「AI 模型管理」或环境变量中检查密钥。";
        }
        if (lower.contains("403") || lower.contains("forbidden") || message.contains("无访问权限")) {
            return "AI 渠道无访问权限，已使用模板点评代替。请检查账号权限或套餐用途授权。";
        }
        if (lower.contains("429") || lower.contains("rate limit") || message.contains("限频")) {
            return "AI 渠道请求频率超限，已使用模板点评代替。请稍后重试。";
        }
        if (lower.contains("timeout") || lower.contains("timed out") || message.contains("超时")) {
            return "AI 渠道响应超时，已使用模板点评代替。请检查网络连接。";
        }
        if (lower.contains("connect") || lower.contains("refused") || lower.contains("unreachable")) {
            return "无法连接 AI 服务，已使用模板点评代替。请检查网络连接。";
        }
        log.warn("AI 调用失败详情：{}", message);
        return "AI 服务暂不可用，已使用模板点评代替。";
    }

    private String buildConversationHistory(Long userId, Long sessionId) {
        List<InterviewSessionMessageResponse> allMessages = this.getSessionMessages(userId, sessionId, null, 100);
        StringBuilder sb = new StringBuilder();
        for (InterviewSessionMessageResponse msg : allMessages) {
            String role = msg.getRole();
            if ("system".equals(role)) continue;
            String label = "user".equals(role) ? "\u5019\u9009\u4eba" : "\u9762\u8bd5\u5b98";
            sb.append("[").append(label).append(" \u7b2c").append(msg.getTurnNo()).append("\u8f6e] ").append(this.defaultString(msg.getContent(), "")).append("\n");
        }
        String history = sb.toString().trim();
        return history.isEmpty() ? "\uff08\u5c1a\u65e0\u5386\u53f2\u5bf9\u8bdd\uff09" : history;
    }

    private String safe(String value) {
        return value == null || value.isBlank() ? "\u65e0" : value;
    }

    private void persistSession(Long userId, Long sessionId, String sessionCode, String title, String mode, String style, String welcomeText, String jdText, String resumeContext, String algorithmDirection, List<String> algoFlowSteps, LocalDateTime now, String simulationMode, InterviewFeatureFlags featureFlags, InterviewScene scene, PrecheckResult precheckResult) {
        this.persistSession(userId, sessionId, sessionCode, title, mode, style, welcomeText, jdText, resumeContext, algorithmDirection, algoFlowSteps, now, simulationMode, featureFlags, scene, precheckResult, null, null);
    }

    private void persistSession(Long userId, Long sessionId, String sessionCode, String title, String mode, String style, String welcomeText, String jdText, String resumeContext, String algorithmDirection, List<String> algoFlowSteps, LocalDateTime now, String simulationMode, InterviewFeatureFlags featureFlags, InterviewScene scene, PrecheckResult precheckResult, Long retrainFromSessionId, String retrainAbility) {
        String key = SESSION_KEY_PREFIX + sessionId;
        HashMap<String, String> payload = new HashMap<String, String>();
        payload.put("id", String.valueOf(sessionId));
        payload.put("userId", String.valueOf(userId));
        payload.put("sessionCode", sessionCode);
        payload.put("title", title);
        payload.put("mode", mode);
        payload.put("style", style);
        payload.put("status", "IN_PROGRESS");
        payload.put("welcomeText", welcomeText);
        payload.put("resumeContext", resumeContext == null ? "" : resumeContext);
        payload.put("jdText", this.trimToNull(jdText));
        payload.put(FIELD_INTERVIEW_PHASE, InterviewPhase.INIT.name());
        payload.put(FIELD_SIMULATION_MODE, simulationMode);
        payload.put(FIELD_TARGET_LEVEL, scene.getLevel());
        payload.put(FIELD_INTERVIEW_ROUND, scene.getRound());
        if (scene.getCompany() != null) {
            payload.put(FIELD_TARGET_COMPANY, scene.getCompany());
        }
        this.putFeatureFlags(payload, featureFlags);
        if (retrainFromSessionId != null) {
            payload.put(FIELD_RETRAIN_FROM, String.valueOf(retrainFromSessionId));
            payload.put(FIELD_RETRAIN_ABILITY, retrainAbility == null ? "" : retrainAbility);
        }
        payload.put("precheckStatus", "PENDING");
        payload.put("coverageStatus", "PENDING");
        payload.put(FIELD_COVERAGE_DRIVEN, "pending");
        if ("ALGORITHM".equals(mode)) {
            payload.put("algorithmDirection", this.defaultString(algorithmDirection, ""));
            payload.put("algoFlowSteps", this.serializeAlgoFlowSteps(algoFlowSteps));
            payload.put("algoCurrentStep", "1");
        }
        payload.put("startedAt", now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        payload.put("updatedAt", now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        this.stringRedisTemplate.opsForHash().putAll(key, payload);
        this.stringRedisTemplate.expire(key, SESSION_TTL);
        String dbStartedAt = this.toDatabaseDateTime(now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME), null);
        try {
            this.interviewSessionMapper.insertSession(sessionId, userId, title, resumeContext, this.trimToNull(jdText), scene.getLevel(), scene.getRound(), scene.getCompany(), "ALGORITHM".equals(mode) ? 2 : 1, "ALGORITHM".equals(mode) ? 2 : 1, "PRESSURE".equals(style) ? 2 : 1, InterviewPhase.INIT.name(), simulationMode, retrainFromSessionId, dbStartedAt);
            this.persistRuntimePatch(sessionId, payload);
        }
        catch (Exception ex) {
            log.error("Failed to persist session to MySQL, sessionId={}, reason={}", sessionId, ex.getMessage());
        }
    }

    @Deprecated
    private void scheduleCoveragePlan(Long sessionId, String jobTitle, String jdText, String resumeContext) {
        try {
            CompletableFuture.runAsync(() -> {
                String key = SESSION_KEY_PREFIX + sessionId;
                try {
                    List<CoveragePlanItem> plan = this.deepSeekService.generateCoveragePlan(jobTitle, jdText, resumeContext);
                    if (plan == null || plan.isEmpty()) {
                        this.stringRedisTemplate.opsForHash().put(key, "coverageStatus", "EMPTY");
                        return;
                    }
                    String json = this.serializeJson(plan);
                    HashMap<String, String> payload = new HashMap<String, String>();
                    payload.put("coveragePlan", json);
                    payload.put("coverageStatus", "READY");
                    this.stringRedisTemplate.opsForHash().putAll(key, payload);
                    this.interviewSessionMapper.upsertCoveragePlan(sessionId, json);
                }
                catch (Exception ex) {
                    log.warn("Failed to generate coverage plan. sessionId={}, reason={}", sessionId, ex.getMessage());
                    try {
                        this.stringRedisTemplate.opsForHash().put(key, "coverageStatus", "EMPTY");
                    }
                    catch (Exception exception) {
                        // empty catch block
                    }
                }
            });
        }
        catch (Exception ex) {
            log.warn("Failed to schedule coverage plan. sessionId={}", sessionId, ex);
        }
    }

    public CoveragePlanResponse getCoveragePlan(Long userId, Long sessionId) {
        Map<Object, Object> sessionData = this.getSessionDataWithPermissionCheck(userId, sessionId);
        List<CoveragePlanItem> items = this.parseCoveragePlan(sessionData.get("coveragePlan"));
        String status = this.trimToNull(this.asString(sessionData.get("coverageStatus")));
        if (status == null) {
            status = items.isEmpty() ? "EMPTY" : "READY";
        }
        CoveragePlanResponse response = new CoveragePlanResponse();
        if (!Boolean.TRUE.equals(this.resolveFeatureFlags(sessionData).getCoverageDriven())) {
            items = List.of();
            status = "EMPTY";
        }
        response.setItems(items);
        response.setStatus(status);
        return response;
    }

    @Deprecated
    private String triggerCoveragePlanGeneration(Long sessionId, Map<Object, Object> sessionData) {
        String jdText = this.trimToNull(this.asString(sessionData.get("jdText")));
        String resumeContext = this.trimToNull(this.asString(sessionData.get("resumeContext")));
        String jobTitle = this.asString(sessionData.get("title"));
        String key = SESSION_KEY_PREFIX + sessionId;
        if (jdText == null && resumeContext == null) {
            this.stringRedisTemplate.opsForHash().put(key, "coverageStatus", "EMPTY");
            return "EMPTY";
        }
        Boolean firstTrigger = this.stringRedisTemplate.opsForValue().setIfAbsent((SESSION_KEY_PREFIX + sessionId + ":coverage_lock"), "1", Duration.ofMinutes(2L));
        if (firstTrigger == null || !firstTrigger.booleanValue()) {
            return "PENDING";
        }
        this.scheduleCoveragePlan(sessionId, jobTitle, jdText, resumeContext);
        this.stringRedisTemplate.opsForHash().put(key, "coverageStatus", "PENDING");
        return "PENDING";
    }

    private List<CoveragePlanItem> parseCoveragePlan(Object raw) {
        String json = this.trimToNull(this.asString(raw));
        if (json == null) {
            return new ArrayList<CoveragePlanItem>();
        }
        try {
            List items = (List)this.objectMapper.readValue(json, (TypeReference)new TypeReference<List<CoveragePlanItem>>(){});
            return items == null ? new ArrayList() : items;
        }
        catch (Exception ex) {
            log.warn("Failed to parse coverage plan, treat as empty. reason={}", ex.getMessage());
            return new ArrayList<CoveragePlanItem>();
        }
    }

    private void persistFirstMessage(Long sessionId, Long messageId, String content, String createdAt) {
        String key = this.buildSessionMessageKey(sessionId, messageId);
        HashMap<String, String> payload = new HashMap<String, String>();
        payload.put("id", String.valueOf(messageId));
        payload.put("sessionId", String.valueOf(sessionId));
        payload.put("role", "assistant");
        payload.put("kind", "QUESTION");
        payload.put("turnNo", "1");
        payload.put("content", content);
        payload.put("contentFormat", "MARKDOWN");
        payload.put("typing", "true");
        payload.put("createdAt", createdAt);
        this.stringRedisTemplate.opsForHash().putAll(key, payload);
        this.stringRedisTemplate.expire(key, SESSION_TTL);
        String messagesKey = this.buildSessionMessagesKey(sessionId);
        this.stringRedisTemplate.opsForList().rightPush(messagesKey, String.valueOf(messageId));
        this.stringRedisTemplate.expire(messagesKey, SESSION_TTL);
        try {
            this.interviewMessageMapper.insertMessage(messageId, sessionId, "assistant", "QUESTION", 1, content, null, this.toDatabaseDateTime(createdAt, null));
        }
        catch (Exception ex) {
            log.error("Failed to persist message to MySQL, messageId={}, sessionId={}, reason={}", new Object[]{messageId, sessionId, ex.getMessage()});
        }
    }

    private void deleteTurnLock(Long sessionId, Integer turnNo) {
        String key = SESSION_KEY_PREFIX + sessionId + ":turn-lock:" + turnNo;
        this.stringRedisTemplate.delete(key);
    }

    private void persistMessage(Long sessionId, Long messageId, String role, String kind, Integer turnNo, String content, String reviewTitle, String reviewType, Boolean typing, String createdAt) {
        this.persistMessage(sessionId, messageId, role, kind, turnNo, content, reviewTitle, reviewType, typing, createdAt, null);
    }

    private void persistMessage(Long sessionId, Long messageId, String role, String kind, Integer turnNo, String content, String reviewTitle, String reviewType, Boolean typing, String createdAt, Boolean degraded) {
        String key = this.buildSessionMessageKey(sessionId, messageId);
        HashMap<String, String> payload = new HashMap<String, String>();
        payload.put("id", String.valueOf(messageId));
        payload.put("sessionId", String.valueOf(sessionId));
        payload.put("role", role);
        payload.put("kind", kind);
        payload.put("turnNo", String.valueOf(turnNo));
        payload.put("content", content);
        payload.put("contentFormat", "MARKDOWN");
        String reviewContent = this.extractReviewContent(role, content);
        if (reviewContent != null) {
            payload.put(FIELD_REVIEW_CONTENT, reviewContent);
        }
        if (reviewTitle != null) {
            payload.put("reviewTitle", reviewTitle);
        }
        if (reviewType != null) {
            payload.put("reviewType", reviewType);
        }
        if (Boolean.TRUE.equals(degraded)) {
            payload.put("degraded", "true");
        }
        payload.put("typing", String.valueOf(Boolean.TRUE.equals(typing)));
        payload.put("createdAt", createdAt);
        String messagesKey = this.buildSessionMessagesKey(sessionId);
        byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
        byte[] messagesKeyBytes = messagesKey.getBytes(StandardCharsets.UTF_8);
        byte[] msgIdBytes = String.valueOf(messageId).getBytes(StandardCharsets.UTF_8);
        LinkedHashMap<byte[], byte[]> hashPayload = new LinkedHashMap<byte[], byte[]>();
        for (Map.Entry entry : payload.entrySet()) {
            hashPayload.put(((String)entry.getKey()).getBytes(StandardCharsets.UTF_8), ((String)entry.getValue()).getBytes(StandardCharsets.UTF_8));
        }
        long ttlSeconds = SESSION_TTL.getSeconds();
        this.stringRedisTemplate.executePipelined((RedisCallback<Object>) connection -> {
            connection.hMSet(keyBytes, hashPayload);
            connection.expire(keyBytes, ttlSeconds);
            connection.rPush(messagesKeyBytes, (byte[][])new byte[][]{msgIdBytes});
            connection.expire(messagesKeyBytes, ttlSeconds);
            return null;
        });
        try {
            this.interviewMessageMapper.insertMessage(messageId, sessionId, role, kind, turnNo, content, this.extractReviewContent(role, content), this.toDatabaseDateTime(createdAt, null));
        }
        catch (Exception ex) {
            log.error("Failed to persist message to MySQL, messageId={}, sessionId={}, reason={}", new Object[]{messageId, sessionId, ex.getMessage()});
        }
    }

    String extractReviewContent(String role, String content) {
        if (!"assistant".equals(role) || content == null) {
            return null;
        }
        String text = content.replace("\r\n", "\n");
        int start = text.indexOf("### \u56de\u7b54\u70b9\u8bc4");
        if (start < 0) {
            return null;
        }
        int bodyStart = start + "### \u56de\u7b54\u70b9\u8bc4".length();
        int end = text.length();
        for (String marker : new String[]{"### \u4e0b\u4e00\u95ee", "### \u9762\u8bd5\u603b\u7ed3"}) {
            int idx = text.indexOf(marker, bodyStart);
            if (idx < 0 || idx >= end) continue;
            end = idx;
        }
        String review = text.substring(bodyStart, end).trim();
        return review.isEmpty() ? null : review;
    }

    private CreateInterviewSessionResponse.FirstMessage buildFirstMessage(Long messageId, String content, String createdAt) {
        CreateInterviewSessionResponse.FirstMessage firstMessage = new CreateInterviewSessionResponse.FirstMessage();
        firstMessage.setMessageId(messageId);
        firstMessage.setRole("assistant");
        firstMessage.setKind("QUESTION");
        firstMessage.setTurnNo(Integer.valueOf(1));
        firstMessage.setContent(content);
        firstMessage.setCreatedAt(createdAt);
        return firstMessage;
    }

    SessionStageFlow buildStageFlow(String mode, List<String> algoFlowSteps) {
        return this.buildStageFlow(mode, algoFlowSteps, 6);
    }

    SessionStageFlow buildStageFlow(String mode, List<String> algoFlowSteps, Integer expectedTurns) {
        SessionStageFlow flow = new SessionStageFlow();
        if ("ALGORITHM".equals(mode)) {
            List<String> steps = algoFlowSteps == null || algoFlowSteps.isEmpty() ? DEFAULT_ALGO_FLOW_STEPS : algoFlowSteps;
            ArrayList<Integer> map = new ArrayList<Integer>();
            for (int i = 1; i <= steps.size(); ++i) {
                map.add(i);
            }
            flow.setSteps(steps);
            flow.setTurnStageMap(map);
            flow.setExpectedTurns(steps.size());
            flow.setMinMinutes(20);
            flow.setMaxMinutes(35);
            return flow;
        }
        ArrayList<String> steps = new ArrayList<String>(List.of("\u57fa\u7840\u80fd\u529b", "\u9879\u76ee\u7ecf\u5386", "\u6280\u672f\u6df1\u6316", "\u53cd\u95ee\u4e0e\u603b\u7ed3"));
        int turns = expectedTurns == null || expectedTurns <= 0 ? 6 : expectedTurns;
        flow.setSteps(steps);
        flow.setTurnStageMap(this.buildTurnStageMap(turns));
        flow.setExpectedTurns(turns);
        flow.setMinMinutes(15);
        flow.setMaxMinutes(25);
        return flow;
    }

    List<Integer> buildTurnStageMap(int totalTurns) {
        if (totalTurns == 6) {
            return new ArrayList<Integer>(List.of(Integer.valueOf(1), Integer.valueOf(1), Integer.valueOf(2), Integer.valueOf(2), Integer.valueOf(3), Integer.valueOf(4)));
        }
        ArrayList<Integer> map = new ArrayList<Integer>();
        int turns = Math.max(1, totalTurns);
        for (int turn = 1; turn <= turns; ++turn) {
            int stage = Math.min(4, (turn - 1) * 4 / turns + 1);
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
        flow.setSteps(this.parseAlgoFlowSteps(stepsValue));
        Integer currentStep = this.parseInteger(currentStepValue);
        flow.setCurrentStep(currentStep == null || currentStep < 1 ? 1 : currentStep);
        return flow;
    }

    private String resolveResumeContext(Long userId, CreateInterviewSessionRequest request) {
        String baseContext;
        String extractedResumeText = this.trimToNull(request.getExtractedResumeText());
        String resumeText = this.trimToNull(request.getResumeText());
        if (extractedResumeText != null) {
            baseContext = extractedResumeText;
        } else {
            String parsed;
            Map fileData;
            String resumeFileId = this.trimToNull(request.getResumeFileId());
            if (resumeFileId == null) {
                if ("ALGORITHM".equalsIgnoreCase(this.trimToNull(request.getMode()))) {
                    return resumeText;
                }
                throw new BusinessException("\u8bf7\u4e0a\u4f20\u7b80\u5386\u6587\u4ef6");
            }
            try {
                fileData = this.stringRedisTemplate.opsForHash().entries((RESUME_FILE_KEY_PREFIX + resumeFileId));
            }
            catch (Exception ex) {
                log.warn("Failed to read resume file context. userId={}, resumeFileId={}", new Object[]{userId, resumeFileId, ex});
                throw new BusinessException("\u7b80\u5386\u6587\u4ef6\u8bfb\u53d6\u5931\u8d25\uff0c\u8bf7\u91cd\u65b0\u4e0a\u4f20");
            }
            if (fileData == null || fileData.isEmpty()) {
                throw new BusinessException("\u7b80\u5386\u6587\u4ef6\u4e0d\u5b58\u5728\u6216\u5df2\u8fc7\u671f");
            }
            Object owner = fileData.get("userId");
            if (owner == null || userId == null || !userId.toString().equals(owner.toString())) {
                throw new BusinessException(403, "\u65e0\u6743\u4f7f\u7528\u8be5\u7b80\u5386\u6587\u4ef6");
            }
            Object text = fileData.get("extractedText");
            String string = parsed = text == null ? "" : text.toString().trim();
            if (parsed.isEmpty()) {
                throw new BusinessException("\u7b80\u5386\u6587\u4ef6\u672a\u89e3\u6790\u51fa\u53ef\u7528\u6587\u672c\uff0c\u8bf7\u91cd\u65b0\u4e0a\u4f20\u6216\u624b\u52a8\u586b\u5199\u7b80\u5386\u5185\u5bb9");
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
        String value = this.trimToNull(mode);
        if (value == null) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1amode \u4e0d\u80fd\u4e3a\u7a7a");
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if (!"COMPREHENSIVE".equals(upper) && !"ALGORITHM".equals(upper)) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1amode \u4ec5\u652f\u6301 COMPREHENSIVE/ALGORITHM");
        }
        return upper;
    }

    private String normalizeStyle(String style) {
        String value = this.trimToNull(style);
        if (value == null) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1astyle \u4e0d\u80fd\u4e3a\u7a7a");
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if (!"GUIDED".equals(upper) && !"PRESSURE".equals(upper)) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1astyle \u4ec5\u652f\u6301 GUIDED/PRESSURE");
        }
        return upper;
    }

    private String resolveJobTitle(String mode, String jobTitle, String algorithmDirection) {
        String normalized = this.trimToNull(jobTitle);
        if (normalized != null) {
            return normalized;
        }
        if ("ALGORITHM".equals(mode)) {
            String direction = this.defaultString(this.trimToNull(algorithmDirection), "\u901a\u7528\u7b97\u6cd5");
            return direction + "\u4e13\u9879\u9762\u8bd5";
        }
        throw new BusinessException("\u8bf7\u586b\u5199\u610f\u5411\u5c97\u4f4d");
    }

    private String resolveJdText(String mode, String jdText, String algorithmDirection) {
        String normalized = this.trimToNull(jdText);
        if (normalized != null) {
            return normalized;
        }
        if ("ALGORITHM".equals(mode)) {
            String direction = this.defaultString(this.trimToNull(algorithmDirection), "\u901a\u7528\u7b97\u6cd5");
            return "\u91cd\u70b9\u8003\u5bdf" + direction + "\u65b9\u5411\u7684\u9898\u76ee\u5efa\u6a21\u3001\u590d\u6742\u5ea6\u5206\u6790\u3001\u8fb9\u754c\u5904\u7406\u4e0e\u53d8\u5f0f\u8fc1\u79fb\u80fd\u529b\u3002";
        }
        throw new BusinessException("\u8bf7\u586b\u5199\u5c97\u4f4d\u8981\u6c42");
    }

    private List<String> resolveAlgoFlowSteps(String mode, String style, String algorithmDirection) {
        if (!"ALGORITHM".equals(mode)) {
            return List.of();
        }
        String direction = this.trimToNull(algorithmDirection);
        if (direction == null) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1aalgorithmDirection \u4e0d\u80fd\u4e3a\u7a7a");
        }
        try {
            List<String> steps = this.deepSeekService.generateAlgorithmFlowSteps(direction, style);
            if (steps != null && !steps.isEmpty()) {
                return steps;
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
        return this.buildLocalAlgoFlowSteps(direction);
    }

    private List<String> buildLocalAlgoFlowSteps(String algorithmDirection) {
        List<String> directions = this.parseAlgorithmDirections(algorithmDirection);
        String topic = directions.isEmpty() ? "\u7b97\u6cd5\u57fa\u7840" : directions.get(0);
        String allTopics = directions.isEmpty() ? "\u7b97\u6cd5\u57fa\u7840" : String.join((CharSequence)"\u3001", directions);
        return List.of("\u8bf7\u5148\u786e\u8ba4\u4f60\u5728" + allTopics + "\u4e0a\u7684\u505a\u9898\u7b56\u7565\u4e0e\u5e38\u7528\u89e3\u9898\u6846\u67b6", "\u8bf7\u56f4\u7ed5" + topic + "\u7ed9\u51fa\u4e00\u9898\u6734\u7d20\u89e3\u6cd5\u5e76\u8bf4\u660e\u5173\u952e\u601d\u8def", "\u8bf7\u7ee7\u7eed\u4f18\u5316\u8be5\u89e3\u6cd5\u5e76\u89e3\u91ca\u65f6\u95f4\u590d\u6742\u5ea6\u4e0e\u7a7a\u95f4\u590d\u6742\u5ea6", "\u8bf7\u8865\u5145\u8fb9\u754c\u8f93\u5165\u3001\u5f02\u5e38\u573a\u666f\u4e0e\u53ef\u9a8c\u8bc1\u6d4b\u8bd5\u7528\u4f8b", "\u8bf7\u7ed9\u51fa" + topic + "\u540c\u7c7b\u53d8\u5f0f\u9898\u7684\u8fc1\u79fb\u65b9\u6cd5\u4e0e\u53d6\u820d\u4f9d\u636e");
    }

    private List<String> parseAlgorithmDirections(String raw) {
        String normalized = this.trimToNull(raw);
        if (normalized == null) {
            return List.of();
        }
        String[] parts = normalized.split("[\uff0c,\u3001/\\s]+");
        ArrayList<String> result = new ArrayList<String>();
        for (String part : parts) {
            String value = this.trimToNull(part);
            if (value == null || result.contains(value)) continue;
            result.add(value);
            if (result.size() >= 6) break;
        }
        return result;
    }

    String buildOpeningPlan(String mode, SessionStageFlow stageFlow) {
        return this.buildOpeningPlan(mode, stageFlow, null);
    }

    String buildOpeningPlan(String mode, SessionStageFlow stageFlow, Integer plannedTurns) {
        int maxMinutes;
        int turns = plannedTurns != null && plannedTurns > 0 ? plannedTurns : (stageFlow == null || stageFlow.getExpectedTurns() == null ? 6 : stageFlow.getExpectedTurns());
        int minMinutes = stageFlow == null || stageFlow.getMinMinutes() == null ? 15 : stageFlow.getMinMinutes();
        int n = maxMinutes = stageFlow == null || stageFlow.getMaxMinutes() == null ? 25 : stageFlow.getMaxMinutes();
        if ("ALGORITHM".equals(mode)) {
            return "\u5f00\u573a\u4e0e\u65b9\u5411\u786e\u8ba4\u3001\u9010\u5c42\u8ffd\u95ee\u89e3\u6cd5\u4e0e\u590d\u6742\u5ea6\u3001\u6700\u540e\u7ed9\u51fa\u53d8\u5f0f\u8fc1\u79fb\u5efa\u8bae\u4e09\u4e2a\u9636\u6bb5\uff0c\u5171 " + turns + " \u6b65\uff0c\u9884\u8ba1 " + minMinutes + "-" + maxMinutes + " \u5206\u949f";
        }
        return "\u5f00\u573a\u4e0e\u81ea\u6211\u4ecb\u7ecd\u3001\u9879\u76ee\u4e0e\u6280\u672f\u8ffd\u95ee\u3001\u53cd\u95ee\u6536\u5c3e\u4e09\u4e2a\u9636\u6bb5\uff0c\u7ea6 " + turns + " \u8f6e\uff0c\u9884\u8ba1 " + minMinutes + "-" + maxMinutes + " \u5206\u949f";
    }

    private String buildWelcomeText(String mode, String style, InterviewScene scene, SessionStageFlow stageFlow) {
        String modeText = "ALGORITHM".equals(mode) ? "\u7b97\u6cd5\u4e13\u9879\u6a21\u62df\u9762\u8bd5" : "\u7efc\u5408\u80fd\u529b\u6a21\u62df\u9762\u8bd5";
        String styleText = "PRESSURE".equals(style) ? "\u538b\u529b\u98ce\u683c" : "\u5f15\u5bfc\u98ce\u683c";
        int turns = stageFlow == null || stageFlow.getExpectedTurns() == null ? 6 : stageFlow.getExpectedTurns();
        String unit = "ALGORITHM".equals(mode) ? " \u6b65" : " \u8f6e";
        return scene.summary() + " \u00b7 " + modeText + "\uff08" + styleText + "\uff09\u00b7 \u7ea6 " + turns + unit;
    }

    private String buildFirstQuestion(String mode, String jobTitle, String style, List<String> algoFlowSteps, InterviewScene scene, String openingBrief) {
        if ("ALGORITHM".equals(mode)) {
            String firstStep = algoFlowSteps.isEmpty() ? "\u8bf7\u5148\u4ecb\u7ecd\u4f60\u6700\u719f\u6089\u7684\u4e00\u7c7b\u7b97\u6cd5\u9898\uff0c\u5e76\u8bf4\u660e\u6734\u7d20\u89e3\u6cd5\u3002" : algoFlowSteps.get(0);
            String intro = "\u6211\u662f\u672c\u573a\u7b97\u6cd5\u9762\u8bd5\u5b98\uff0c\u4eca\u5929\u6309" + scene.summary() + "\u7684\u573a\u666f\u5e26\u4f60\u8fc7\u4e00\u904d\u7b97\u6cd5\u9762\u8bd5\u3002\u672c\u573a\u5206" + openingBrief + "\u3002";
            if ("PRESSURE".equals(style)) {
                return intro + "\u6211\u4eec\u76f4\u63a5\u5f00\u59cb\uff0c\u7b2c 1 \u6b65\uff1a" + firstStep + "\u3002\u8bf7\u7ed9\u51fa\u53ef\u9a8c\u8bc1\u7684\u7ed3\u8bba\u3002";
            }
            return intro + "\u6211\u4eec\u5148\u4ece\u7b97\u6cd5\u70ed\u8eab\u5f00\u59cb\uff0c\u7b2c 1 \u6b65\uff1a" + firstStep;
        }
        String intro = "\u6211\u662f\u672c\u573a\u9762\u8bd5\u5b98\uff0c\u4eca\u5929\u6309" + scene.summary() + "\u7684\u573a\u666f\u6a21\u62df" + jobTitle + "\u7684\u9762\u8bd5\u3002\u672c\u573a\u5206" + openingBrief + "\u3002";
        if ("PRESSURE".equals(style)) {
            return intro + "\u4e0d\u5bd2\u6684\uff0c\u76f4\u63a5\u5f00\u59cb\uff1a\u8bf7\u7528 60 \u79d2\u81ea\u6211\u4ecb\u7ecd\uff0c\u5e76\u8bf4\u660e\u4f60\u6700\u80fd\u8bc1\u660e\u80dc\u4efb\u8be5\u5c97\u4f4d\u7684\u9879\u76ee\u6210\u679c\u3002";
        }
        return intro + "\u73b0\u5728\u5f00\u59cb\uff0c\u7b2c\u4e00\u95ee\uff1a\u5148\u505a\u4e00\u4e2a\u7b80\u77ed\u81ea\u6211\u4ecb\u7ecd\uff0c\u5e76\u8c08\u8c08\u4e0e\u4f60\u5c97\u4f4d\u6700\u5339\u914d\u7684\u7ecf\u5386\u3002";
    }

    String sanitizeOpening(String raw) {
        String text = this.trimToNull(raw);
        if (text == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (String line : text.split("\\r?\\n")) {
            String cleaned = line.replaceFirst("^\\s*(?:[-*\u2022\u00b7]+|\\d+[.)\u3001]|#{1,6})\\s*", "").trim();
            if (cleaned.isEmpty()) continue;
            sb.append(cleaned);
        }
        String result = sb.toString().replace("**", "").replaceAll("\\s{2,}", " ").trim();
        return result.isEmpty() ? null : result;
    }

    private String buildSessionCode(LocalDateTime now, Long sessionId) {
        String date = now.format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        long suffix = sessionId % 1000L;
        return "IM-" + date + "-" + String.format("%03d", suffix);
    }

    private void writeSessionPatch(Long sessionId, Map<String, String> patch) {
        this.stringRedisTemplate.opsForHash().putAll((SESSION_KEY_PREFIX + sessionId), patch);
        this.persistRuntimePatch(sessionId, patch);
    }

    private void persistRuntimePatch(Long sessionId, Map<String, String> patch) {
        LinkedHashMap<String, String> runtime = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> item : patch.entrySet()) {
            String field = item.getKey();
            if (item.getValue() == null || !field.startsWith("ff") && !field.startsWith("turnAbility:") && !field.startsWith(FIELD_DURATION_PREFIX) && !field.startsWith(FIELD_ACTION_USED_PREFIX) && !field.startsWith(FIELD_REVIEW_CAP_PREFIX) && !List.of("currentTurn", "algoFlowSteps", "algoCurrentStep", "algorithmDirection", FIELD_COVERAGE_DRIVEN, "precheckStatus", FIELD_PRECHECK_QUESTIONS, "precheckSkipped", "precheckCommitted", FIELD_RETRAIN_ABILITY).contains(field)) continue;
            runtime.put(field, item.getValue());
        }
        if (runtime.isEmpty()) {
            return;
        }
        try {
            this.interviewSessionMapper.patchRuntimeState(sessionId, this.serializeJson(runtime));
        }
        catch (Exception ex) {
            log.error("Failed to persist interview runtime state. sessionId={}", sessionId, ex);
        }
    }

    private void restoreRuntimeState(Long sessionId, Map<String, Object> row, Map<String, String> rebuilt) {
        String raw = this.trimToNull(this.asString(row.get("runtime_state_json")));
        if (raw != null) {
            try {
                Map runtime = (Map)this.objectMapper.readValue(raw, (TypeReference)new TypeReference<Map<String, String>>(){});
                rebuilt.putAll(runtime);
            }
            catch (Exception ex) {
                log.warn("Invalid runtime snapshot, reconstruct from messages. sessionId={}", sessionId);
            }
        }
        if (!rebuilt.containsKey("currentTurn") || raw == null) {
            int maxAnswered = 0;
            int hint = 0;
            int rephrase = 0;
            List<Map<String, Object>> messages = this.interviewMessageMapper.selectMessagesBySessionId(sessionId);
            if (messages != null) {
                for (Map<String, Object> msg : messages) {
                    String kind;
                    Integer turn = ServiceUtils.toIntegerOrNull(msg.get("turn_no"));
                    if ("user".equals(this.asString(msg.get("role"))) && turn != null) {
                        maxAnswered = Math.max(maxAnswered, turn);
                    }
                    if (ACTION_HINT.equals(kind = this.asString(msg.get("kind")))) {
                        ++hint;
                    }
                    if (ACTION_REPHRASE.equals(kind)) {
                        ++rephrase;
                    }
                    if (!ACTION_HINT.equals(kind) && !ACTION_REPHRASE.equals(kind) || turn == null) continue;
                    rebuilt.put(FIELD_REVIEW_CAP_PREFIX + turn, REVIEW_TYPE_IMPROVE);
                }
            }
            rebuilt.put("currentTurn", String.valueOf(maxAnswered + 1));
            rebuilt.put("actionUsed:hint", String.valueOf(hint));
            rebuilt.put("actionUsed:rephrase", String.valueOf(rephrase));
            if ("ALGORITHM".equals(rebuilt.get("mode"))) {
                if (this.parseAlgoFlowSteps(rebuilt.get("algoFlowSteps")).isEmpty()) {
                    rebuilt.put("algoFlowSteps", this.serializeJson(DEFAULT_ALGO_FLOW_STEPS));
                }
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
        Long messageId = this.parseLong(messageData.get("id"));
        response.setId(messageId == null ? fallbackMessageId : messageId);
        response.setRole(this.asString(messageData.get("role")));
        response.setKind(this.asString(messageData.get("kind")));
        response.setTurnNo(this.parseInteger(messageData.get("turnNo")));
        response.setContent(this.asString(messageData.get("content")));
        response.setContentFormat(this.defaultString(this.asString(messageData.get("contentFormat")), "MARKDOWN"));
        response.setReviewTitle(this.asString(messageData.get("reviewTitle")));
        response.setReviewType(this.asString(messageData.get("reviewType")));
        response.setReviewContent(this.asString(messageData.get(FIELD_REVIEW_CONTENT)));
        Boolean typing = this.parseBoolean(messageData.get("typing"));
        response.setTyping(typing == null ? Boolean.FALSE : typing);
        response.setDegraded(this.parseBoolean(messageData.get("degraded")));
        response.setCreatedAt(this.asString(messageData.get("createdAt")));
        return response;
    }

    private int normalizeLimit(Integer limit) {
        if (limit == null) {
            return 30;
        }
        if (limit <= 0 || limit > 100) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1alimit \u53d6\u503c\u8303\u56f4\u4e3a 1-100");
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
        Long messageId = this.stringRedisTemplate.opsForValue().increment(MESSAGE_ID_KEY);
        if (messageId == null) {
            throw new BusinessException(500, "\u670d\u52a1\u5668\u5185\u90e8\u9519\u8bef");
        }
        return messageId;
    }

    private boolean hasProcessedRequest(Long sessionId, Integer turnNo, String requestId) {
        if (requestId == null || turnNo == null) {
            return false;
        }
        try {
            String idempotencyKey = SESSION_KEY_PREFIX + sessionId + ":idempotency:" + turnNo + ":" + requestId;
            return Boolean.TRUE.equals(this.stringRedisTemplate.hasKey(idempotencyKey));
        }
        catch (Exception ex) {
            return false;
        }
    }

    private void rememberRequestId(Long sessionId, Integer turnNo, String requestId) {
        if (requestId == null) {
            return;
        }
        try {
            String idempotencyKey = SESSION_KEY_PREFIX + sessionId + ":idempotency:" + turnNo + ":" + requestId;
            this.stringRedisTemplate.opsForValue().set(idempotencyKey, "1", Duration.ofMinutes(5L));
        }
        catch (Exception ex) {
            log.warn("Failed to remember requestId. sessionId={}, turnNo={}", new Object[]{sessionId, turnNo, ex});
        }
    }

    private boolean isAnswerAlreadyPersisted(Long userId, Long sessionId, Integer turnNo, String answerContent) {
        try {
            List<InterviewSessionMessageResponse> recent = this.getSessionMessages(userId, sessionId, null, 10);
            for (int i = recent.size() - 1; i >= 0; --i) {
                InterviewSessionMessageResponse msg = recent.get(i);
                if (!"user".equals(msg.getRole()) || !turnNo.equals(msg.getTurnNo())) continue;
                return this.defaultString(msg.getContent(), "").trim().equals(answerContent.trim());
            }
        }
        catch (Exception ex) {
            log.warn("Failed to check duplicated answer. sessionId={}, turnNo={}", new Object[]{sessionId, turnNo, ex});
        }
        return false;
    }

    private void handleClientDisconnect(Long sessionId, Map<Object, Object> sessionData, String partialContent, Integer currentTurnNo, Integer algoStep, String mode, List<String> algoFlowSteps, String nowText, String answerContent, String requestId) {
        String partial = this.trimToNull(this.parseTurnOutcome(partialContent).content());
        if (partial == null) {
            this.deleteTurnLock(sessionId, currentTurnNo);
            log.info("Client disconnected without content, turn released for retry. sessionId={}, turnNo={}", sessionId, currentTurnNo);
            return;
        }
        Integer nextTurnNo = currentTurnNo + 1;
        String content = partial + "\n\n\uff08\u672c\u8f6e AI \u8f93\u51fa\u5df2\u4e2d\u65ad\uff0c\u4ee5\u4e0a\u4e3a\u5df2\u751f\u6210\u5185\u5bb9\uff1b\u53ef\u7ee7\u7eed\u4e0b\u4e00\u8f6e\u6216\u7a0d\u540e\u91cd\u8bd5\uff09";
        Long assistantMessageId = this.nextMessageId();
        this.persistMessage(sessionId, assistantMessageId, "assistant", "ASSISTANT", nextTurnNo, content, null, null, false, nowText, true);
        if (!this.isSessionFinished(sessionId)) {
            this.updateSessionProgress(sessionId, nextTurnNo, algoStep, false, nowText, mode);
        }
        this.deleteTurnLock(sessionId, currentTurnNo);
        this.rememberRequestId(sessionId, currentTurnNo, requestId);
        log.info("Interrupted turn persisted. sessionId={}, turnNo={}, length={}", new Object[]{sessionId, currentTurnNo, partial.length()});
    }

    private String buildDegradedReviewContent(Integer turnNo) {
        return "\u7b2c " + turnNo + " \u8f6e\u70b9\u8bc4\uff1a\u672c\u8f6e AI \u70b9\u8bc4\u6682\u4e0d\u53ef\u7528\uff0c\u4f60\u7684\u56de\u7b54\u5df2\u5b8c\u6574\u4fdd\u7559\uff0c\u53ef\u7a0d\u540e\u91cd\u8bd5\u6216\u76f4\u63a5\u7ee7\u7eed\u4f5c\u7b54\u3002";
    }

    private void scheduleReviewTypeClassification(Long sessionId, Long messageId, String answerContent, String reviewContent, Integer turnNo) {
        try {
            REVIEW_CLASSIFIER_EXECUTOR.execute(() -> {
                try {
                    String reviewType = this.deepSeekService.classifyReviewType(answerContent, reviewContent);
                    if (reviewType != null) {
                        reviewType = this.applyReviewTypeCap(sessionId, turnNo, reviewType);
                        this.stringRedisTemplate.opsForHash().put(this.buildSessionMessageKey(sessionId, messageId), "reviewType", reviewType);
                        Map latest = this.stringRedisTemplate.opsForHash().entries((SESSION_KEY_PREFIX + sessionId));
                        this.markCoverageProgress(sessionId, latest, turnNo, this.resolveTurnPolicy(latest), reviewType);
                    }
                }
                catch (Exception ex) {
                    log.warn("Review type classification failed. sessionId={}, messageId={}", new Object[]{sessionId, messageId, ex});
                }
            });
        }
        catch (Exception ex) {
            log.warn("Failed to schedule review type classification. sessionId={}, messageId={}", new Object[]{sessionId, messageId, ex});
        }
    }

    public MessageReviewTypeResponse getMessageReviewType(Long userId, Long sessionId, Long messageId) {
        if (messageId == null) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1amessageId \u4e0d\u80fd\u4e3a\u7a7a");
        }
        this.getSessionDataWithPermissionCheck(userId, sessionId);
        Map messageData = this.stringRedisTemplate.opsForHash().entries(this.buildSessionMessageKey(sessionId, messageId));
        MessageReviewTypeResponse response = new MessageReviewTypeResponse();
        response.setMessageId(messageId);
        if (messageData == null || messageData.isEmpty()) {
            throw new BusinessException(404, "\u6d88\u606f\u4e0d\u5b58\u5728\u6216\u5df2\u8fc7\u671f");
        }
        String reviewType = this.normalizeReviewType(this.asString(messageData.get("reviewType")));
        boolean degraded = Boolean.parseBoolean(this.asString(messageData.get("degraded")));
        response.setReviewType(reviewType);
        response.setPending(reviewType == null && !degraded);
        return response;
    }

    private String buildFollowupContent(String mode, String style, Integer nextTurnNo, Integer algoStep, boolean isFinished, List<String> algoFlowSteps) {
        if (isFinished) {
            return "\u672c\u573a\u6a21\u62df\u9762\u8bd5\u5df2\u5b8c\u6210\u3002\u5efa\u8bae\u4f60\u57fa\u4e8e\u672c\u6b21\u95ee\u7b54\u56de\u987e\u5173\u952e\u5931\u5206\u70b9\uff0c\u5e76\u6574\u7406\u6210\u53ef\u590d\u7528\u7684\u7b54\u9898\u6a21\u677f\u3002";
        }
        if ("ALGORITHM".equals(mode)) {
            String stepText = this.buildAlgorithmStepText(algoStep, algoFlowSteps);
            if ("PRESSURE".equals(style)) {
                return "\u7b2c " + nextTurnNo + " \u8f6e\u8ffd\u95ee\uff1a" + stepText + "\uff0c\u8bf7\u76f4\u63a5\u7ed9\u51fa\u7ed3\u8bba\u5e76\u8bf4\u660e\u53d6\u820d\u7406\u7531\u3002";
            }
            return "\u7b2c " + nextTurnNo + " \u8f6e\u8ffd\u95ee\uff1a" + stepText + "\uff0c\u8bf7\u6309\u6b65\u9aa4\u8be6\u7ec6\u8bf4\u660e\u4f60\u7684\u601d\u8def\u3002";
        }
        if ("PRESSURE".equals(style)) {
            return "\u7b2c " + nextTurnNo + " \u8f6e\u95ee\u9898\uff1a\u8bf7\u7528\u53ef\u91cf\u5316\u7ed3\u679c\u8bf4\u660e\u4f60\u5728\u9879\u76ee\u4e2d\u7684\u5b9e\u9645\u8d21\u732e\uff0c\u5e76\u56de\u7b54\u6f5c\u5728\u98ce\u9669\u4e0e\u515c\u5e95\u65b9\u6848\u3002";
        }
        return "\u7b2c " + nextTurnNo + " \u8f6e\u95ee\u9898\uff1a\u8bf7\u8865\u5145\u4e00\u4e2a\u4f60\u4e3b\u5bfc\u7684\u9879\u76ee\u6848\u4f8b\uff0c\u91cd\u70b9\u8bf4\u660e\u51b3\u7b56\u8fc7\u7a0b\u3001\u6280\u672f\u53d6\u820d\u548c\u6700\u7ec8\u7ed3\u679c\u3002";
    }

    private String buildAlgorithmStepText(Integer algoStep, List<String> algoFlowSteps) {
        if (algoStep == null || algoStep < 1 || algoFlowSteps == null || algoFlowSteps.isEmpty()) {
            return "\u8bf7\u7ee7\u7eed\u56f4\u7ed5\u5f53\u524d\u7b97\u6cd5\u65b9\u5411\u5c55\u5f00\u63a8\u5bfc";
        }
        int index = Math.min(algoStep - 1, algoFlowSteps.size() - 1);
        return algoFlowSteps.get(index);
    }

    private String normalizeReviewType(String reviewType) {
        String value = this.trimToNull(reviewType);
        if (value == null) {
            return null;
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if ("POSITIVE".equals(upper) || "NEUTRAL".equals(upper) || REVIEW_TYPE_IMPROVE.equals(upper)) {
            return upper;
        }
        return null;
    }

    private void updateSessionProgress(Long sessionId, Integer nextTurnNo, Integer algoStep, boolean isFinished, String updatedAt, String mode) {
        HashMap<String, String> payload = new HashMap<String, String>();
        payload.put("currentTurn", String.valueOf(nextTurnNo));
        payload.put("updatedAt", updatedAt);
        if ("ALGORITHM".equals(mode)) {
            payload.put("algoCurrentStep", String.valueOf(algoStep));
        }
        if (isFinished) {
            payload.put("status", "FINISHED");
            payload.put("finishedAt", updatedAt);
            payload.put(FIELD_INTERVIEW_PHASE, InterviewPhase.EVALUATING.name());
        }
        this.writeSessionPatch(sessionId, payload);
    }

    private SubmitInterviewAnswerResponse.AssistantMessage buildAssistantMessage(Long id, Integer turnNo, String content, Boolean typing, String createdAt) {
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
        Map streamData = this.stringRedisTemplate.opsForHash().entries((STREAM_KEY_PREFIX + streamId));
        if (streamData == null || streamData.isEmpty()) {
            throw new BusinessException(404, "\u6d41\u4e0d\u5b58\u5728\u6216\u5df2\u8fc7\u671f");
        }
        Long streamSessionId = this.parseLong(streamData.get("sessionId"));
        if (streamSessionId == null || !streamSessionId.equals(sessionId)) {
            throw new BusinessException(403, "\u65e0\u6743\u9650\u8bbf\u95ee\u8be5\u6d41");
        }
        HashMap<String, Object> result = new HashMap<String, Object>();
        result.put("streamId", streamId);
        result.put("targetMessageId", this.parseLong(streamData.get("targetMessageId")));
        result.put("finished", this.parseBoolean(streamData.get("finished")));
        return result;
    }

    private Map<String, Object> getLatestStreamMessage(Long sessionId) {
        List messageIds = this.stringRedisTemplate.opsForList().range(this.buildSessionMessagesKey(sessionId), 0L, -1L);
        if (messageIds == null || messageIds.isEmpty()) {
            HashMap<String, Object> fallback = new HashMap<String, Object>();
            fallback.put("messageId", 0L);
            fallback.put("kind", "SYSTEM");
            fallback.put("content", "\u5f53\u524d\u6682\u65e0\u53ef\u63a8\u9001\u5185\u5bb9\u3002");
            return fallback;
        }
        for (int i = messageIds.size() - 1; i >= 0; --i) {
            Map messageData;
            Long messageId = this.parseLong(messageIds.get(i));
            if (messageId == null || (messageData = this.stringRedisTemplate.opsForHash().entries(this.buildSessionMessageKey(sessionId, messageId))) == null || messageData.isEmpty()) continue;
            HashMap<String, Object> result = new HashMap<String, Object>();
            result.put("messageId", messageId);
            result.put("kind", this.defaultString(this.asString(messageData.get("kind")), "SYSTEM"));
            result.put("content", this.defaultString(this.asString(messageData.get("content")), ""));
            return result;
        }
        HashMap<String, Object> fallback = new HashMap<String, Object>();
        fallback.put("messageId", 0L);
        fallback.put("kind", "SYSTEM");
        fallback.put("content", "\u5f53\u524d\u6682\u65e0\u53ef\u63a8\u9001\u5185\u5bb9\u3002");
        return fallback;
    }

    private Map<String, Object> getStreamMessageById(Long sessionId, Long messageId) {
        if (messageId == null || messageId <= 0L) {
            throw new BusinessException("\u53c2\u6570\u9519\u8bef\uff1amessageId \u975e\u6cd5");
        }
        Map messageData = this.stringRedisTemplate.opsForHash().entries(this.buildSessionMessageKey(sessionId, messageId));
        if (messageData == null || messageData.isEmpty()) {
            throw new BusinessException(404, "\u6d88\u606f\u4e0d\u5b58\u5728");
        }
        HashMap<String, Object> result = new HashMap<String, Object>();
        result.put("messageId", messageId);
        result.put("kind", this.defaultString(this.asString(messageData.get("kind")), "SYSTEM"));
        result.put("content", this.defaultString(this.asString(messageData.get("content")), ""));
        return result;
    }

    private String buildAssistantMarkdownContent(String reviewContent, String followupContent, boolean finished) {
        if (finished) {
            return "### \u56de\u7b54\u70b9\u8bc4\n" + this.defaultString(this.trimToNull(reviewContent), "\u672c\u8f6e\u56de\u7b54\u5df2\u6536\u5230\u3002") + "\n\n### \u9762\u8bd5\u603b\u7ed3\n" + this.defaultString(this.trimToNull(followupContent), "\u672c\u573a\u6a21\u62df\u9762\u8bd5\u5df2\u7ed3\u675f\u3002");
        }
        return "### \u56de\u7b54\u70b9\u8bc4\n" + this.defaultString(this.trimToNull(reviewContent), "\u672c\u8f6e\u56de\u7b54\u5df2\u6536\u5230\u3002") + "\n\n### \u4e0b\u4e00\u95ee\n" + this.defaultString(this.trimToNull(followupContent), "\u8bf7\u7ee7\u7eed\u8865\u5145\u4f60\u7684\u56de\u7b54\u3002");
    }

    private List<String> splitMarkdownContent(String content) {
        String normalized;
        String string = normalized = content == null ? "" : content;
        if (normalized.isEmpty()) {
            return List.of("");
        }
        int chunkSize = 24;
        ArrayList<String> chunks = new ArrayList<String>();
        for (int index = 0; index < normalized.length(); index += chunkSize) {
            int end = Math.min(index + chunkSize, normalized.length());
            chunks.add(normalized.substring(index, end));
        }
        return chunks;
    }

    private Map<String, Object> buildMessageStartEventData(Long messageId, Integer turnNo) {
        HashMap<String, Object> eventData = new HashMap<String, Object>();
        eventData.put("kind", "ASSISTANT");
        eventData.put("messageId", messageId);
        eventData.put("turnNo", turnNo);
        eventData.put("contentFormat", "MARKDOWN");
        return eventData;
    }

    private Map<String, Object> buildDeltaEventData(Long messageId, String delta) {
        HashMap<String, Object> eventData = new HashMap<String, Object>();
        eventData.put("kind", "ASSISTANT");
        eventData.put("messageId", messageId);
        eventData.put("delta", delta);
        return eventData;
    }

    private Map<String, Object> buildMessageDoneEventData(Long messageId) {
        HashMap<String, Object> eventData = new HashMap<String, Object>();
        eventData.put("kind", "ASSISTANT");
        eventData.put("messageId", messageId);
        return eventData;
    }

    private Map<String, Object> buildDoneEventData(String streamId, boolean finished) {
        HashMap<String, Object> eventData = new HashMap<String, Object>();
        eventData.put("streamId", streamId);
        eventData.put("finished", finished);
        return eventData;
    }

    private Map<String, Object> buildErrorEventData(Long messageId, String code, String message) {
        HashMap<String, Object> eventData = new HashMap<String, Object>();
        eventData.put("kind", "ASSISTANT");
        eventData.put("messageId", messageId);
        eventData.put("code", code);
        eventData.put("message", message);
        return eventData;
    }

    private String resolveStreamErrorCode(Exception ex) {
        String lower;
        if (ex instanceof InterruptedException) {
            return "MODEL_TIMEOUT";
        }
        String message = ex.getMessage();
        if (message != null && ((lower = message.toLowerCase(Locale.ROOT)).contains("timeout") || lower.contains("timed out"))) {
            return "MODEL_TIMEOUT";
        }
        return "MODEL_ERROR";
    }

    private String resolveStreamErrorMessage(Exception ex) {
        String code = this.resolveStreamErrorCode(ex);
        if ("MODEL_TIMEOUT".equals(code)) {
            return "\u6a21\u578b\u54cd\u5e94\u8d85\u65f6\uff0c\u5df2\u56de\u9000\u5230\u515c\u5e95\u6587\u6848";
        }
        return "\u6a21\u578b\u6d41\u5f0f\u8f93\u51fa\u5f02\u5e38\uff0c\u5df2\u56de\u9000\u5230\u515c\u5e95\u6587\u6848";
    }

    private String defaultString(String value, String fallback) {
        if (value == null) {
            return fallback;
        }
        return value;
    }

    private void syncFinishedSessionToDatabase(Long sessionId, Map<Object, Object> sessionData, String finishedAt) {
        Long userId = this.parseLong(sessionData.get("userId"));
        if (userId == null) {
            return;
        }
        String mode = this.asString(sessionData.get("mode"));
        String style = this.asString(sessionData.get("style"));
        String title = this.asString(sessionData.get("title"));
        String startedAt = this.asString(sessionData.get("startedAt"));
        String dbStartedAt = this.toDatabaseDateTime(startedAt, finishedAt);
        String dbFinishedAt = this.toDatabaseDateTime(finishedAt, finishedAt);
        this.interviewSessionMapper.upsertFinishedSession(sessionId, userId, title, this.asString(sessionData.get("resumeContext")), this.asString(sessionData.get("jdText")), "ALGORITHM".equals(mode) ? 2 : 1, "ALGORITHM".equals(mode) ? 2 : 1, "PRESSURE".equals(style) ? 2 : 1, dbStartedAt, dbFinishedAt);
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
        int dotIndex = normalized.indexOf(46);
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
        ArrayList<String> normalized = new ArrayList<String>();
        for (String step : steps) {
            String value = this.trimToNull(step);
            if (value == null) continue;
            normalized.add(value.replace(ALGO_FLOW_STEPS_SEPARATOR, " "));
        }
        return String.join((CharSequence)ALGO_FLOW_STEPS_SEPARATOR, normalized);
    }

    private List<String> parseAlgoFlowSteps(Object value) {
        String text = this.trimToNull(this.asString(value));
        if (text == null) {
            return DEFAULT_ALGO_FLOW_STEPS;
        }
        String[] parts = text.split("\\Q||\\E");
        ArrayList<String> result = new ArrayList<String>();
        for (String part : parts) {
            String step = this.trimToNull(part);
            if (step == null) continue;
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
        }
        catch (NumberFormatException ex) {
            return null;
        }
    }

    private Integer parseInteger(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Integer.parseInt(value.toString());
        }
        catch (NumberFormatException ex) {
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

    @Generated
    public InterviewService(StringRedisTemplate stringRedisTemplate, InterviewSessionMapper interviewSessionMapper, InterviewMessageMapper interviewMessageMapper, QuestionMapper questionMapper, DeepSeekService deepSeekService, ObjectMapper objectMapper, RedisUtil redisUtil, CheckinService checkinService, UserMapper userMapper, ResumeOptimizationMapper resumeOptimizationMapper, ApplicationContext applicationContext, InterviewFeatureProperties interviewFeatureProperties) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.interviewSessionMapper = interviewSessionMapper;
        this.interviewMessageMapper = interviewMessageMapper;
        this.questionMapper = questionMapper;
        this.deepSeekService = deepSeekService;
        this.objectMapper = objectMapper;
        this.redisUtil = redisUtil;
        this.checkinService = checkinService;
        this.userMapper = userMapper;
        this.resumeOptimizationMapper = resumeOptimizationMapper;
        this.applicationContext = applicationContext;
        this.interviewFeatureProperties = interviewFeatureProperties;
    }
}
