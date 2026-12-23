package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 探测结果：绑定必须持有 PASS 且未过期的探测 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiProbeResponse {

    private Long id;

    private Long modelRecordId;

    private String purpose;

    /** PASS / FAIL */
    private String status;

    private List<AiProbeCheckResponse> checks;

    private Integer latencyMs;

    private String errorCode;

    private String createdAt;

    private String expiresAt;
}
