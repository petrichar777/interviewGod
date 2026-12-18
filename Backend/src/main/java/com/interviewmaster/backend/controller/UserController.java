package com.interviewmaster.backend.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.stp.StpUtil;
import com.interviewmaster.backend.model.dto.request.LearningGoalRequest;
import com.interviewmaster.backend.model.dto.response.CurrentUserResponse;
import com.interviewmaster.backend.model.dto.response.LearningGoalResponse;
import com.interviewmaster.backend.service.DashboardService;
import com.interviewmaster.backend.service.UserService;
import com.interviewmaster.backend.util.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final DashboardService dashboardService;

    @SaCheckLogin
    @GetMapping("/me")
    public ResponseEntity<?> getCurrentUserInfo() {
        Long userId = StpUtil.getLoginIdAsLong();
        CurrentUserResponse data = userService.getCurrentUserInfo(userId);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    /**
     * 保存个人周目标（13-C）：按用户唯一，重复保存即覆盖，并刷新首页摘要。
     *
     * <p>目标只用于首页进度展示，不影响额度与评分。</p>
     */
    @SaCheckLogin
    @PutMapping("/me/learning-goal")
    public ResponseEntity<?> saveLearningGoal(@Valid @RequestBody LearningGoalRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        LearningGoalResponse data = dashboardService.saveLearningGoal(userId, request.getWeeklyQuestionGoal());
        return ResponseEntity.ok(ApiResponse.ok(data));
    }
}
