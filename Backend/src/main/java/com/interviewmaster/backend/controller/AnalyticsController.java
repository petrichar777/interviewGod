package com.interviewmaster.backend.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.stp.StpUtil;
import com.interviewmaster.backend.model.dto.request.AnalyticsEventRequest;
import com.interviewmaster.backend.service.AnalyticsService;
import com.interviewmaster.backend.util.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 埋点上报（COM-01）。只写不读：汇总数据由管理端接口提供。
 */
@RestController
@RequestMapping("/api/analytics")
@RequiredArgsConstructor
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    @SaCheckLogin
    @PostMapping("/events")
    public ResponseEntity<?> recordEvents(@Valid @RequestBody AnalyticsEventRequest request) {
        Long userId = StpUtil.getLoginIdAsLong();
        analyticsService.record(userId, request);
        return ResponseEntity.ok(ApiResponse.ok(null));
    }
}
