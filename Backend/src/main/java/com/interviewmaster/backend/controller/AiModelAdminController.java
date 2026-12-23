package com.interviewmaster.backend.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.stp.StpUtil;
import com.interviewmaster.backend.model.dto.request.AiBindingRequest;
import com.interviewmaster.backend.model.dto.request.AiBindingRestoreRequest;
import com.interviewmaster.backend.model.dto.request.AiChannelCreateRequest;
import com.interviewmaster.backend.model.dto.request.AiChannelPatchRequest;
import com.interviewmaster.backend.model.dto.request.AiChannelRotateRequest;
import com.interviewmaster.backend.model.dto.request.AiManualModelRequest;
import com.interviewmaster.backend.model.dto.request.AiModelPatchRequest;
import com.interviewmaster.backend.model.dto.request.AiProbeRequest;
import com.interviewmaster.backend.service.ai.AiModelAdminService;
import com.interviewmaster.backend.service.ai.AiPurpose;
import com.interviewmaster.backend.util.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 后台 AI 模型管理（M07-AI-01）。
 *
 * <p>所有接口要求 ADMIN：类级别 {@code @SaCheckRole("ADMIN")} 与 SaTokenConfigure 的
 * /api/admin/** 拦截器双重校验；前端隐藏入口不构成权限。</p>
 */
@SaCheckRole("ADMIN")
@RestController
@RequestMapping("/api/admin/ai")
@RequiredArgsConstructor
public class AiModelAdminController {

    private final AiModelAdminService adminService;

    @SaCheckLogin
    @GetMapping("/providers")
    public ResponseEntity<?> providers() {
        return ResponseEntity.ok(ApiResponse.ok(adminService.providers()));
    }

    @SaCheckLogin
    @GetMapping("/channels")
    public ResponseEntity<?> listChannels(@RequestParam(required = false) String q,
                                          @RequestParam(defaultValue = "1") Integer page,
                                          @RequestParam(defaultValue = "20") Integer size) {
        return ResponseEntity.ok(ApiResponse.ok(adminService.listChannels(q, page, size)));
    }

    @SaCheckLogin
    @PostMapping("/channels")
    public ResponseEntity<?> createChannel(@Valid @RequestBody AiChannelCreateRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(adminService.createChannel(request, currentAdminId())));
    }

    @SaCheckLogin
    @PatchMapping("/channels/{id}")
    public ResponseEntity<?> patchChannel(@PathVariable Long id,
                                          @Valid @RequestBody AiChannelPatchRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(adminService.patchChannel(id, request, currentAdminId())));
    }

    @SaCheckLogin
    @PostMapping("/channels/{id}/rotate")
    public ResponseEntity<?> rotateChannel(@PathVariable Long id,
                                           @Valid @RequestBody AiChannelRotateRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(adminService.rotateChannel(id, request, currentAdminId())));
    }

    @SaCheckLogin
    @GetMapping("/channels/{id}/models")
    public ResponseEntity<?> listModels(@PathVariable Long id,
                                        @RequestParam(required = false) String q,
                                        @RequestParam(defaultValue = "1") Integer page,
                                        @RequestParam(defaultValue = "20") Integer size) {
        return ResponseEntity.ok(ApiResponse.ok(adminService.listModels(id, q, page, size)));
    }

    @SaCheckLogin
    @PostMapping("/channels/{id}/models/refresh")
    public ResponseEntity<?> refreshModels(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(adminService.refreshModels(id, currentAdminId())));
    }

    @SaCheckLogin
    @PostMapping("/channels/{id}/models")
    public ResponseEntity<?> addModel(@PathVariable Long id,
                                      @Valid @RequestBody AiManualModelRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(adminService.addModel(id, request, currentAdminId())));
    }

    @SaCheckLogin
    @PatchMapping("/models/{id}")
    public ResponseEntity<?> patchModel(@PathVariable Long id,
                                        @Valid @RequestBody AiModelPatchRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                adminService.patchModel(id, Boolean.TRUE.equals(request.getEnabled()), currentAdminId())));
    }

    @SaCheckLogin
    @PostMapping("/models/{id}/probe")
    public ResponseEntity<?> probeModel(@PathVariable Long id,
                                        @Valid @RequestBody AiProbeRequest request) {
        AiPurpose purpose = AiPurpose.fromCode(request.getPurpose());
        return ResponseEntity.ok(ApiResponse.ok(adminService.probeModel(id, purpose, currentAdminId())));
    }

    @SaCheckLogin
    @GetMapping("/bindings")
    public ResponseEntity<?> listBindings() {
        return ResponseEntity.ok(ApiResponse.ok(adminService.listBindings()));
    }

    @SaCheckLogin
    @PutMapping("/bindings/{purpose}")
    public ResponseEntity<?> putBinding(@PathVariable String purpose,
                                        @Valid @RequestBody AiBindingRequest request) {
        AiPurpose parsed = AiPurpose.fromCode(purpose);
        return ResponseEntity.ok(ApiResponse.ok(adminService.putBinding(parsed, request, currentAdminId())));
    }

    @SaCheckLogin
    @PostMapping("/bindings/{purpose}/restore")
    public ResponseEntity<?> restoreBinding(@PathVariable String purpose,
                                            @Valid @RequestBody AiBindingRestoreRequest request) {
        AiPurpose parsed = AiPurpose.fromCode(purpose);
        return ResponseEntity.ok(ApiResponse.ok(adminService.restoreBinding(parsed, request, currentAdminId())));
    }

    @SaCheckLogin
    @GetMapping("/audit")
    public ResponseEntity<?> listAudit(@RequestParam(required = false) String purpose,
                                       @RequestParam(defaultValue = "1") Integer page,
                                       @RequestParam(defaultValue = "20") Integer size) {
        return ResponseEntity.ok(ApiResponse.ok(adminService.listAudit(purpose, page, size)));
    }

    private Long currentAdminId() {
        return StpUtil.getLoginIdAsLong();
    }
}
