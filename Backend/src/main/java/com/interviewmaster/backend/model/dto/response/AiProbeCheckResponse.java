package com.interviewmaster.backend.model.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 单个探测检查项：只描述检查名称、结果与分类摘要，不含 prompt 或正文 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiProbeCheckResponse {

    private String name;

    private boolean passed;

    private String detail;
}
