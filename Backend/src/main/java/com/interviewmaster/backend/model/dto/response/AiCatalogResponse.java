package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 模型目录页：带上快照时间与刷新状态，明确区分「缓存/失败/不支持」 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiCatalogResponse {

    private List<AiModelResponse> items;

    private long total;

    private int page;

    private int size;

    private String fetchedAt;

    private String lastAttemptAt;

    private String source;

    private boolean stale;

    /** SUCCESS / FAILED / NOT_SUPPORTED / NOT_RUN */
    private String refreshStatus;

    private String errorCode;
}
