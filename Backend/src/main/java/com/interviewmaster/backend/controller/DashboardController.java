package com.interviewmaster.backend.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.stp.StpUtil;
import com.interviewmaster.backend.model.dto.response.DashboardRecommendedPracticesResponse;
import com.interviewmaster.backend.model.dto.response.DashboardSummaryResponse;
import com.interviewmaster.backend.model.dto.response.DashboardTodayResponse;
import com.interviewmaster.backend.service.DashboardService;
import com.interviewmaster.backend.util.ApiResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboardService;

    @SaCheckLogin
    @GetMapping("/summary")
    public ResponseEntity<?> getSummary() {
        Long userId = StpUtil.getLoginIdAsLong();
        DashboardSummaryResponse data = dashboardService.getSummary(userId);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    /**
     * 首页「今天先练什么」（13-B / 13-C / 13-D）。
     *
     * <p>只用本地数据，不触发 AI 生成；新用户返回空任务与入门入口所需信息。</p>
     */
    @SaCheckLogin
    @GetMapping("/today")
    public ResponseEntity<?> getToday() {
        Long userId = StpUtil.getLoginIdAsLong();
        DashboardTodayResponse data = dashboardService.getToday(userId);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SaCheckLogin
    @GetMapping("/recommended-practices")
    public ResponseEntity<?> getRecommendedPractices(@RequestParam(required = false) Integer limit) {
        Long userId = StpUtil.getLoginIdAsLong();
        DashboardRecommendedPracticesResponse data = dashboardService.getRecommendedPractices(userId, limit);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    /**
     * 关闭复盘提醒（13-D）：按用户与报告去重，关闭后同一场报告不再弹出。
     */
    @SaCheckLogin
    @PutMapping("/reminders/{sessionId}/dismiss")
    public ResponseEntity<?> dismissReminder(@PathVariable Long sessionId) {
        Long userId = StpUtil.getLoginIdAsLong();
        dashboardService.dismissReminder(userId, sessionId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("sessionId", sessionId);
        data.put("dismissed", true);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }
}
