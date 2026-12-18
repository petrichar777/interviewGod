package com.interviewmaster.backend.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.stp.StpUtil;
import com.interviewmaster.backend.model.dto.request.CreateInterviewSessionRequest;
import com.interviewmaster.backend.model.dto.request.FinishInterviewRequest;
import com.interviewmaster.backend.model.dto.request.InterviewActionRequest;
import com.interviewmaster.backend.model.dto.request.InterviewPrecheckRequest;
import com.interviewmaster.backend.model.dto.request.GenerateSampleAnswerRequest;
import com.interviewmaster.backend.model.dto.request.InterviewReverseQaRequest;
import com.interviewmaster.backend.model.dto.request.RetrainSessionRequest;
import com.interviewmaster.backend.model.dto.request.ResumeOptimizeRequest;
import com.interviewmaster.backend.model.dto.response.EvaluateInterviewResponse;
import com.interviewmaster.backend.model.dto.response.InterviewReportListResponse;
import com.interviewmaster.backend.model.dto.response.QuotaInfoResponse;
import com.interviewmaster.backend.model.dto.response.ResumeOptimizeAsyncResponse;
import com.interviewmaster.backend.model.dto.response.ResumeOptimizeResponse;
import com.interviewmaster.backend.model.dto.response.ResumeOptimizeResultResponse;
import com.interviewmaster.backend.model.dto.request.SubmitInterviewAnswerRequest;
import com.interviewmaster.backend.model.dto.request.UpdateSessionContextRequest;
import com.interviewmaster.backend.model.dto.response.CreateInterviewSessionResponse;
import com.interviewmaster.backend.model.dto.response.FinishInterviewResponse;
import com.interviewmaster.backend.model.dto.response.InterviewSessionDetailResponse;
import com.interviewmaster.backend.model.dto.response.InterviewSessionMessageResponse;
import com.interviewmaster.backend.model.dto.response.ResumeParseResponse;
import com.interviewmaster.backend.model.dto.response.SubmitInterviewAnswerResponse;
import java.util.List;
import com.interviewmaster.backend.service.InterviewService;
import com.interviewmaster.backend.service.ResumeService;
import com.interviewmaster.backend.util.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/interviews")
@RequiredArgsConstructor
public class InterviewController {

    private final ResumeService resumeService;
    private final InterviewService interviewService;

    @SaCheckLogin
    @PostMapping("/resume/parse")
    public ResponseEntity<?> parseResume(@RequestParam("file") MultipartFile file) {
        Long userId = StpUtil.getLoginIdAsLong();
        ResumeParseResponse data = resumeService.parseResume(userId, file);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @PostMapping("/resume/optimize")
    public ResponseEntity<?> optimizeResume(@Valid @RequestBody ResumeOptimizeRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        ResumeOptimizeResponse data = interviewService.optimizeResume(userId, request);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @PostMapping("/resume/optimize-async")
    public ResponseEntity<?> optimizeResumeAsync(@Valid @RequestBody ResumeOptimizeRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        ResumeOptimizeAsyncResponse data = interviewService.optimizeResumeAsync(userId, request);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @GetMapping("/resume/optimize-result/{taskId}")
    public ResponseEntity<?> getOptimizeResult(@PathVariable String taskId) {
        Long userId = StpUtil.getLoginIdAsLong();
        ResumeOptimizeResultResponse data = interviewService.getOptimizeResult(userId, taskId);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @GetMapping("/resume/optimize-latest")
    public ResponseEntity<?> getLatestOptimization() {
        Long userId = StpUtil.getLoginIdAsLong();
        ResumeOptimizeResultResponse data = interviewService.getLatestOptimization(userId);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @GetMapping("/resume/quota")
    public ResponseEntity<?> getResumeQuota() {
        Long userId = StpUtil.getLoginIdAsLong();
        QuotaInfoResponse data = interviewService.getResumeQuota(userId);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    /**
     * 简历历史版本（RS-05）：多份简历并列查看与维度对比。
     */
    @SaCheckLogin
    @GetMapping("/resume/optimize-history")
    public ResponseEntity<?> listResumeHistory(@RequestParam(required = false) Integer limit) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(interviewService.listResumeHistory(userId, limit)));
    }

    /**
     * 当前用户的功能位（T-03）：配置页据此决定是否展示训练模式区块。
     */
    @SaCheckLogin
    @GetMapping("/feature-flags")
    public ResponseEntity<?> getFeatureFlags() {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(interviewService.getFeatureFlags(userId)));
    }

    @SaCheckLogin
    @PostMapping("/sessions")
    public ResponseEntity<?> createSession(@Valid @RequestBody CreateInterviewSessionRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        CreateInterviewSessionResponse data = interviewService.createSession(userId, request);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @GetMapping("/sessions/{sessionId}")
    public ResponseEntity<?> getSessionInfo(@PathVariable Long sessionId) {
        Long userId = StpUtil.getLoginIdAsLong();
        InterviewSessionDetailResponse data = interviewService.getSessionInfo(userId, sessionId);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @PostMapping("/sessions/{sessionId}/context")
    public ResponseEntity<?> updateSessionContext(@PathVariable Long sessionId,
                                                  @RequestBody UpdateSessionContextRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(interviewService.updateSessionContext(userId, sessionId, request)));
    }

    /**
     * 岗位能力覆盖清单（IM-08）：清单异步生成，可能返回 PENDING。
     */
    @SaCheckLogin
    @GetMapping("/sessions/{sessionId}/coverage")
    public ResponseEntity<?> getCoveragePlan(@PathVariable Long sessionId) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(interviewService.getCoveragePlan(userId, sessionId)));
    }

    @SaCheckLogin
    @GetMapping("/sessions/{sessionId}/messages")
    public ResponseEntity<?> getSessionMessages(@PathVariable Long sessionId,
                                                @RequestParam(required = false) Long sinceId,
                                                @RequestParam(required = false) Integer limit) {
        Long userId = StpUtil.getLoginIdAsLong();
        List<InterviewSessionMessageResponse> data = interviewService.getSessionMessages(userId, sessionId, sinceId, limit);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @GetMapping("/sessions/{sessionId}/messages/{messageId}/review-type")
    public ResponseEntity<?> getMessageReviewType(@PathVariable Long sessionId, @PathVariable Long messageId) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(interviewService.getMessageReviewType(userId, sessionId, messageId)));
    }

    /**
     * 查询资料预检状态（T-11）：前端轮询该接口拿 brief、清单与澄清问题。
     */
    @SaCheckLogin
    @GetMapping("/sessions/{sessionId}/precheck")
    public ResponseEntity<?> getPrecheck(@PathVariable Long sessionId) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(interviewService.getPrecheck(userId, sessionId)));
    }

    /**
     * 提交资料预检（T-11）：回答或跳过都走这个接口，完成后返回开场首问。
     */
    @SaCheckLogin
    @PostMapping("/sessions/{sessionId}/precheck")
    public ResponseEntity<?> submitPrecheck(@PathVariable Long sessionId,
                                            @RequestBody(required = false) InterviewPrecheckRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(interviewService.submitPrecheck(userId, sessionId, request)));
    }

    /**
     * 创建专项续练会话（T-16）：继承来源会话资料，绑定弱项能力，固定 3 轮。
     */
    @SaCheckLogin
    @PostMapping("/sessions/retrain")
    public ResponseEntity<?> createRetrainSession(@Valid @RequestBody RetrainSessionRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(interviewService.createRetrainSession(userId, request)));
    }

    /**
     * 来源会话衍生的专项列表（T-17）：专项结论只在来源报告的「由本场衍生」区展示。
     */
    @SaCheckLogin
    @GetMapping("/sessions/{sessionId}/derived-sessions")
    public ResponseEntity<?> getDerivedSessions(@PathVariable Long sessionId) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(interviewService.getDerivedSessions(userId, sessionId)));
    }

    /**
     * 能力 → 题库映射（T-16）：无匹配题目时 count=0，前端把入口置灰。
     */
    @SaCheckLogin
    @GetMapping("/sessions/{sessionId}/related-questions")
    public ResponseEntity<?> getRelatedQuestions(@PathVariable Long sessionId,
                                                 @RequestParam(required = false) String ability) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(interviewService.getRelatedQuestions(userId, sessionId, ability)));
    }

    /**
     * 查询参考答法（T-15）：前端 2/4/6 秒轮询 3 次，超时给「生成较慢」提示。
     */
    @SaCheckLogin
    @GetMapping("/sessions/{sessionId}/sample-answers")
    public ResponseEntity<?> getSampleAnswers(@PathVariable Long sessionId) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(interviewService.getSampleAnswers(userId, sessionId)));
    }

    /**
     * 按需生成某个维度的参考答法（T-15）：维度名必须属于本场评估维度。
     */
    @SaCheckLogin
    @PostMapping("/sessions/{sessionId}/sample-answers")
    public ResponseEntity<?> generateSampleAnswer(@PathVariable Long sessionId,
                                                  @Valid @RequestBody GenerateSampleAnswerRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(
                interviewService.generateSampleAnswerOnDemand(userId, sessionId, request)));
    }

    /**
     * 查询反问状态（T-13）：建议卡片与已提交内容。
     */
    @SaCheckLogin
    @GetMapping("/sessions/{sessionId}/reverse-qa")
    public ResponseEntity<?> getReverseQa(@PathVariable Long sessionId) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(interviewService.getReverseQa(userId, sessionId)));
    }

    /**
     * 提交反问或跳过（T-13）：两种路径都会结束会话并触发评估。
     */
    @SaCheckLogin
    @PostMapping("/sessions/{sessionId}/reverse-qa")
    public ResponseEntity<?> submitReverseQa(@PathVariable Long sessionId,
                                             @RequestBody(required = false) InterviewReverseQaRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(interviewService.submitReverseQa(userId, sessionId, request)));
    }

    @SaCheckLogin
    @PostMapping("/sessions/{sessionId}/reverse-qa/retry")
    public ResponseEntity<?> retryReverseFeedback(@PathVariable Long sessionId) {
        return ResponseEntity.ok(ApiResponse.ok(interviewService.retryReverseFeedback(StpUtil.getLoginIdAsLong(), sessionId)));
    }

    /**
     * 训练模式动作（T-10）：HINT 给点提示 / REPHRASE 换个角度问，每场各 2 次。
     * 全真模式直调返回业务错误（NFR-08）。
     */
    @SaCheckLogin
    @PostMapping("/sessions/{sessionId}/actions")
    public ResponseEntity<?> runTrainingAction(@PathVariable Long sessionId,
                                               @Valid @RequestBody InterviewActionRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(interviewService.runAction(userId, sessionId, request)));
    }

    @SaCheckLogin
    @PostMapping("/sessions/{sessionId}/answer")
    public ResponseEntity<?> submitAnswer(@PathVariable Long sessionId,
                                          @Valid @RequestBody SubmitInterviewAnswerRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        SubmitInterviewAnswerResponse data = interviewService.submitAnswer(userId, sessionId, request);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @PostMapping("/sessions/{sessionId}/finish")
    public ResponseEntity<?> finishSession(@PathVariable Long sessionId,
                                           @Valid @RequestBody(required = false) FinishInterviewRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        FinishInterviewResponse data = interviewService.finishSession(userId, sessionId, request);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @PostMapping("/sessions/{sessionId}/evaluate")
    public ResponseEntity<?> evaluateInterview(@PathVariable Long sessionId) {
        Long userId = StpUtil.getLoginIdAsLong();
        EvaluateInterviewResponse data = interviewService.evaluate(userId, sessionId);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @GetMapping("/reports")
    public ResponseEntity<?> listReports(@RequestParam(required = false) Integer page,
                                         @RequestParam(required = false) Integer size,
                                         @RequestParam(required = false) String mode) {
        Long userId = StpUtil.getLoginIdAsLong();
        InterviewReportListResponse data = interviewService.listReports(userId, page, size, mode);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @GetMapping("/reports/trend")
    public ResponseEntity<?> trendScores(@RequestParam(defaultValue = "15") int limit) {
        Long userId = StpUtil.getLoginIdAsLong();
        java.util.List<InterviewReportListResponse.ReportItem> data = interviewService.getTrendScores(userId, limit);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @GetMapping("/reports/{sessionId}/pdf")
    public ResponseEntity<byte[]> exportReportPdf(@PathVariable Long sessionId) {
        Long userId = StpUtil.getLoginIdAsLong();
        byte[] pdf = interviewService.generateReportPdf(userId, sessionId);
        return ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .header("Content-Disposition", "attachment; filename=\"interview-report.pdf\"")
                .body(pdf);
    }

    @SaCheckLogin
    @GetMapping("/reports/{sessionId}")
    public ResponseEntity<?> getReportDetail(@PathVariable Long sessionId) {
        Long userId = StpUtil.getLoginIdAsLong();
        EvaluateInterviewResponse data = interviewService.getReportDetail(userId, sessionId);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @PostMapping(value = "/sessions/{sessionId}/stream-answer", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamAnswer(@PathVariable Long sessionId,
                                    @Valid @RequestBody SubmitInterviewAnswerRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        return interviewService.streamAnswer(userId, sessionId, request);
    }

    @SaCheckLogin
    @GetMapping(value = "/sessions/{sessionId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamSession(@PathVariable Long sessionId,
                                    @RequestParam(required = false) String streamId,
                                    @RequestParam(required = false) Long messageId) {
        Long userId = StpUtil.getLoginIdAsLong();
        return interviewService.streamSession(userId, sessionId, streamId, messageId);
    }
}
