package com.interviewmaster.backend.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.stp.StpUtil;
import com.interviewmaster.backend.model.dto.request.PracticeSubmitAnswerRequest;
import com.interviewmaster.backend.model.dto.response.PracticeAddMistakeResponse;
import com.interviewmaster.backend.model.dto.response.PracticeModuleListResponse;
import com.interviewmaster.backend.model.dto.response.PracticeNextQuestionResponse;
import com.interviewmaster.backend.model.dto.response.PracticeSubmitAnswerResponse;
import com.interviewmaster.backend.service.PracticeService;
import com.interviewmaster.backend.util.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/practice")
@RequiredArgsConstructor
public class PracticeController {

    private final PracticeService practiceService;

    /**
     * 按关键词搜索题目（T-16 题库跳转）：能力标签缺失时用关键词落到列表页检索。
     */
    @SaCheckLogin
    @GetMapping("/questions/search")
    public ResponseEntity<?> searchQuestions(@RequestParam String keyword) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(practiceService.searchQuestions(userId, keyword)));
    }

    @SaCheckLogin
    @GetMapping("/modules")
    public ResponseEntity<?> listModules(@RequestParam(required = false) String category) {
        Long userId = StpUtil.getLoginIdAsLong();
        PracticeModuleListResponse data = practiceService.listModules(userId, category);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    /**
     * 可答题目分页组合查询（12-B）：模块、难度、关键词、知识点同时生效。
     *
     * <p>既有 {@code /questions/search} 数组接口保持不变，供报告跳转与相关题沿用。</p>
     */
    @SaCheckLogin
    @GetMapping("/questions")
    public ResponseEntity<?> listQuestions(@RequestParam(required = false) String keyword,
                                           @RequestParam(required = false) Long moduleId,
                                           @RequestParam(required = false) Integer difficulty,
                                           @RequestParam(required = false) Long pointId,
                                           @RequestParam(required = false) Integer page,
                                           @RequestParam(required = false) Integer size) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(
                practiceService.listQuestionsPaged(userId, keyword, moduleId, difficulty, pointId, page, size)));
    }

    /** 知识点筛选字典（12-A）：传 moduleId 时只返回该模块可用项。 */
    @SaCheckLogin
    @GetMapping("/knowledge-points")
    public ResponseEntity<?> listKnowledgePoints(@RequestParam(required = false) Long moduleId) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(practiceService.listKnowledgePoints(userId, moduleId)));
    }

    /** 本人某题的作答历史（12-E）。 */
    @SaCheckLogin
    @GetMapping("/questions/{questionId}/history")
    public ResponseEntity<?> listQuestionHistory(@PathVariable Long questionId,
                                                 @RequestParam(required = false) Integer page,
                                                 @RequestParam(required = false) Integer size) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(practiceService.listQuestionHistory(userId, questionId, page, size)));
    }

    @SaCheckLogin
    @GetMapping("/favorites")
    public ResponseEntity<?> listFavorites(@RequestParam(required = false) Long moduleId,
                                           @RequestParam(required = false) Integer page,
                                           @RequestParam(required = false) Integer size) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(practiceService.listFavorites(userId, moduleId, page, size)));
    }

    @SaCheckLogin
    @PutMapping("/favorites/{questionId}")
    public ResponseEntity<?> addFavorite(@PathVariable Long questionId) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(practiceService.addFavorite(userId, questionId)));
    }

    @SaCheckLogin
    @DeleteMapping("/favorites/{questionId}")
    public ResponseEntity<?> removeFavorite(@PathVariable Long questionId) {
        Long userId = StpUtil.getLoginIdAsLong();
        return ResponseEntity.ok(ApiResponse.ok(practiceService.removeFavorite(userId, questionId)));
    }

    @SaCheckLogin
    @GetMapping("/modules/{moduleId}/next")
    public ResponseEntity<?> getNextQuestion(@PathVariable Long moduleId,
                                             @RequestParam(required = false) String mode) {
        Long userId = StpUtil.getLoginIdAsLong();
        PracticeNextQuestionResponse data = practiceService.getNextQuestion(userId, moduleId, mode);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @GetMapping("/modules/{moduleId}/questions/{questionId}")
    public ResponseEntity<?> getQuestion(@PathVariable Long moduleId, @PathVariable Long questionId) {
        return ResponseEntity.ok(ApiResponse.ok(practiceService.getQuestion(StpUtil.getLoginIdAsLong(), moduleId, questionId)));
    }

    @SaCheckLogin
    @PostMapping("/questions/{questionId}/submit")
    public ResponseEntity<?> submitAnswer(@PathVariable Long questionId,
                                          @Valid @RequestBody PracticeSubmitAnswerRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        PracticeSubmitAnswerResponse data = practiceService.submitAnswer(userId, questionId, request);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @GetMapping("/modules/{moduleId}/prev")
    public ResponseEntity<?> getPrevQuestion(@PathVariable Long moduleId,
                                             @RequestParam(required = false) String mode) {
        Long userId = StpUtil.getLoginIdAsLong();
        PracticeNextQuestionResponse data = practiceService.getPrevQuestion(userId, moduleId, mode);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @PostMapping("/questions/{questionId}/mistake")
    public ResponseEntity<?> addMistake(@PathVariable Long questionId) {
        Long userId = StpUtil.getLoginIdAsLong();
        PracticeAddMistakeResponse data = practiceService.addMistake(userId, questionId);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }
}
