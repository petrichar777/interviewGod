package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

/**
 * 资料预检载荷（T-11 / FR-04）。
 *
 * <p>一次 AI 调用同时产出 brief 与覆盖清单；questions 为需要用户澄清的问题，
 * 信息完整时为空数组。</p>
 */
@Data
public class InterviewPrecheck {

    /** 结构化资料 */
    private InterviewBrief brief;

    /** 岗位能力覆盖清单 */
    private List<CoveragePlanItem> abilities;

    /** 需要用户澄清的问题（最多 2 条） */
    private List<PrecheckQuestion> questions;

    /** true 表示预检超时或失败，已降级（清单为空、按固定轮次进行） */
    private Boolean degraded;

    /** 降级原因，可为空 */
    private String degradedReason;

    /**
     * 预检状态（T-11）：PENDING 生成中 / READY 已就绪 / EMPTY 已降级为空。
     * 前端据此轮询；PENDING 时「跳过」入口始终可用（NFR-01：不能把用户卡在加载态）。
     */
    private String status;
}
