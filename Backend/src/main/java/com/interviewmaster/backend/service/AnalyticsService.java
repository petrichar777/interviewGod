package com.interviewmaster.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.mapper.AnalyticsEventMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.model.dto.request.AnalyticsEventRequest;
import com.interviewmaster.backend.model.dto.response.AnalyticsSummaryResponse;
import com.interviewmaster.backend.model.entity.AnalyticsEvent;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 核心链路埋点（COM-01）。
 *
 * <p>埋点属于旁路能力：任何写入失败都只记日志，绝不向上抛异常影响主流程。</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AnalyticsService {

    /** 事件白名单：未登记的事件直接丢弃，避免前端随便塞名字污染指标 */
    private static final Set<String> ALLOWED_EVENTS = Set.of(
            // COM-01 既有事件
            "interview_session_created",
            "interview_turn_submitted",
            "interview_finished",
            "interview_eval_attempt",
            "interview_eval_success",
            "interview_eval_failed",
            "interview_stream_recovered",
            "resume_parse_success",
            "resume_parse_partial",
            "resume_parse_failed",
            "resume_submitted",
            "resume_completed",
            "resume_failed",
            "resume_advice_shown",
            "resume_section_adopted",
            "resume_exported",
            // T-18（PRD v1.1 FR-15）：体验升级新增事件，props 只允许标识/阶段/轮次/能力项/剩余次数/耗时
            "interview_precheck_shown",
            "interview_precheck_submitted",
            "interview_precheck_skipped",
            "interview_phase_changed",
            "interview_hint_used",
            "interview_question_skipped",
            "interview_reverse_qa_submitted",
            "interview_report_opened",
            "interview_report_advice_expanded",
            "interview_report_retrain_clicked",
            "interview_report_question_bank_clicked"
    );

    private static final int MAX_BATCH = 20;
    private static final int MAX_SESSION_KEY_LENGTH = 64;
    private static final int MAX_PROPS_LENGTH = 1024;

    private final AnalyticsEventMapper analyticsEventMapper;
    private final InterviewSessionMapper interviewSessionMapper;
    private final AiUsageService aiUsageService;
    private final ObjectMapper objectMapper;

    public void record(Long userId, AnalyticsEventRequest request) {
        if (userId == null || request == null || request.getEvents() == null || request.getEvents().isEmpty()) {
            return;
        }
        List<AnalyticsEvent> rows = new ArrayList<>();
        int accepted = 0;
        for (AnalyticsEventRequest.EventItem item : request.getEvents()) {
            if (item == null || item.getEventName() == null) {
                continue;
            }
            String eventName = item.getEventName().trim();
            if (!ALLOWED_EVENTS.contains(eventName)) {
                continue;
            }
            AnalyticsEvent row = new AnalyticsEvent();
            row.setUserId(userId);
            row.setEventName(eventName);
            row.setSessionKey(truncate(item.getSessionKey(), MAX_SESSION_KEY_LENGTH));
            row.setClientTs(item.getClientTs());
            row.setPropsJson(serializeProps(item.getProps()));
            rows.add(row);
            accepted++;
            if (accepted >= MAX_BATCH) {
                break;
            }
        }
        if (rows.isEmpty()) {
            return;
        }
        try {
            analyticsEventMapper.insertBatch(rows);
        } catch (Exception ex) {
            log.warn("Failed to persist analytics events. userId={}, count={}, reason={}",
                    userId, rows.size(), ex.getMessage());
        }
    }

    public AnalyticsSummaryResponse summary(Integer days) {
        int rangeDays = (days == null || days < 1) ? 7 : Math.min(days, 90);
        LocalDateTime since = LocalDateTime.now().minusDays(rangeDays);
        AnalyticsSummaryResponse response = new AnalyticsSummaryResponse();
        response.setRangeDays(rangeDays);
        int created = 0;
        int finished = 0;
        try {
            created = analyticsEventMapper.countDistinctSessions("interview_session_created", since);
            finished = (int) interviewSessionMapper.countFinishedSessions(since);
            int evalAttempts = analyticsEventMapper.countEvents("interview_eval_attempt", since);
            int evalSuccess = analyticsEventMapper.countEvents("interview_eval_success", since);
            int resumeSubmitted = analyticsEventMapper.countEvents("resume_submitted", since);
            int resumeCompleted = analyticsEventMapper.countEvents("resume_completed", since);
            double shown = analyticsEventMapper.sumPropNumber("resume_advice_shown", "$.sections", since);
            double adopted = analyticsEventMapper.sumPropNumber("resume_section_adopted", "$.sections", since);

            response.setInterviewCreated(created);
            response.setInterviewFinished(finished);
            long answered = interviewSessionMapper.countAnsweredSessions(since);
            long finishedAnswered = interviewSessionMapper.countFinishedAnsweredSessions(since);
            response.setInterviewAnswered(answered);
            response.setInterviewFinishedAnswered(finishedAnswered);
            response.setSimulationModeStats(interviewSessionMapper.scoreStatsBySimulationMode(since));
            response.setInterviewCompletionRate(rate((int) finishedAnswered, (int) answered));
            response.setEvalAttempts(evalAttempts);
            response.setEvalSuccess(evalSuccess);
            response.setReportSuccessRate(rate(evalSuccess, evalAttempts));
            response.setResumeSubmitted(resumeSubmitted);
            response.setResumeCompleted(resumeCompleted);
            response.setResumeSuccessRate(rate(resumeCompleted, resumeSubmitted));
            response.setAdviceShownSections((int) Math.round(shown));
            response.setAdviceAdoptedSections((int) Math.round(adopted));
            response.setAdviceAdoptionRate(rate((int) Math.round(adopted), (int) Math.round(shown)));

            // T-19：体验升级漏斗。三项都按会话去重，避免同一次报告反复点击把转化率刷高
            int reportOpened = analyticsEventMapper.countDistinctCompletedSessions("interview_report_opened", since);
            int retrainClicked = analyticsEventMapper.countDistinctSessionsIn(
                    List.of("interview_report_retrain_clicked", "interview_report_question_bank_clicked"), since);
            int precheckShown = analyticsEventMapper.countDistinctSessions("interview_precheck_shown", since);
            int precheckEntered = analyticsEventMapper.countDistinctSessionsByProp(
                    "interview_phase_changed", "$.to", "OPENING", since);

            response.setReportOpenedSessions(reportOpened);
            response.setReportOpenRate(rate(reportOpened, finished));
            response.setRetrainClickedSessions(retrainClicked);
            response.setRetrainConversionRate(rate(retrainClicked, reportOpened));
            response.setPrecheckShownSessions(precheckShown);
            response.setPrecheckEnteredSessions(precheckEntered);
            response.setPrecheckDropRate(dropRate(precheckShown, precheckEntered));
        } catch (Exception ex) {
            log.warn("Failed to compute analytics summary, returning zeros. reason={}", ex.getMessage());
        }

        // 轮次与降级来自会话表而非埋点：Redis 里的降级标记只有 2 天 TTL，只有落库的清单状态能事后统计
        try {
            response.setDegradationCount((int) interviewSessionMapper.countDegradedSessions(since));
            List<AnalyticsSummaryResponse.TurnBucket> buckets = new ArrayList<>();
            int turnTotal = 0;
            List<java.util.Map<String, Object>> rows = interviewSessionMapper.turnDistribution(since);
            if (rows != null) {
                for (java.util.Map<String, Object> row : rows) {
                    if (row == null) {
                        continue;
                    }
                    int bucket = toInt(row.get("bucket"));
                    int count = toInt(row.get("cnt"));
                    if (bucket <= 0 || count <= 0) {
                        continue;
                    }
                    AnalyticsSummaryResponse.TurnBucket item = new AnalyticsSummaryResponse.TurnBucket();
                    item.setBucket(bucket);
                    item.setCount(count);
                    buckets.add(item);
                    turnTotal += count;
                }
            }
            response.setTurnDistribution(buckets);
            response.setTurnSampleSize(turnTotal);
        } catch (Exception ex) {
            log.warn("Failed to compute turnover stats. reason={}", ex.getMessage());
        }

        // T-19 / NFR-02b：token 成本。分母用「创建场次」而不是「完成场次」，
        // 中途放弃的场次也消耗了模型调用，只算完成场次会让单场估算偏高
        try {
            long[] usage = aiUsageService.sum(AiUsageService.SCOPE_INTERVIEW, rangeDays);
            long promptTokens = usage[0];
            long completionTokens = usage[1];
            response.setAiPromptTokens(promptTokens);
            response.setAiCompletionTokens(completionTokens);
            response.setAiCalls(usage[2]);
            long totalTokens = promptTokens + completionTokens;
            if (created > 0 && totalTokens > 0) {
                response.setTokenPerSessionEstimate((int) Math.round(totalTokens * 1.0 / created));
            }
        } catch (Exception ex) {
            log.warn("Failed to compute token usage. reason={}", ex.getMessage());
        }
        return response;
    }

    /** 漏斗流失率：进下一环节的人数不足时按 0 处理，避免出现负百分比 */
    private Integer dropRate(int entered, int advanced) {
        if (entered <= 0) {
            return null;
        }
        int dropped = Math.max(0, entered - advanced);
        return Math.round(dropped * 100f / entered);
    }

    private int toInt(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(value.toString().trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /** 分母为 0 时返回 null，避免前端显示 0% 误导「全部都失败了」 */
    private Integer rate(int numerator, int denominator) {
        if (denominator <= 0) {
            return null;
        }
        return Math.round(numerator * 100f / denominator);
    }

    private String serializeProps(java.util.Map<String, Object> props) {
        if (props == null || props.isEmpty()) return null;
        Set<String> numbers = Set.of("turnNo", "remaining", "afterTurnNo", "answered", "code", "matched",
                "score", "sections", "textLength", "adopted", "durationMs", "elapsedMs", "abilityId");
        Set<String> booleans = Set.of("degraded", "skipped", "hasQuestion", "manual", "hasJd");
        Set<String> strings = Set.of("from", "to", "source", "mode", "type", "dimension");
        java.util.Map<String, Object> sanitized = new java.util.LinkedHashMap<>();
        props.forEach((key, value) -> {
            if (numbers.contains(key) && value instanceof Number number && Double.isFinite(number.doubleValue()))
                sanitized.put(key, number);
            else if (booleans.contains(key) && value instanceof Boolean) sanitized.put(key, value);
            else if (strings.contains(key) && value instanceof String text && text.length() <= 32)
                sanitized.put(key, text);
        });
        try { return sanitized.isEmpty() ? null : objectMapper.writeValueAsString(sanitized); }
        catch (Exception ex) { return null; }
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > max ? trimmed.substring(0, max) : trimmed;
    }
}
