package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

/**
 * 岗位能力覆盖清单查询结果（IM-08）。
 *
 * <p>清单由 AI 异步生成，进入会话后可能尚未就绪，因此要带状态：
 * {@code PENDING} 生成中、{@code READY} 可用、{@code EMPTY} 无可用输入或生成失败。</p>
 */
@Data
public class CoveragePlanResponse {

    private String status;

    private List<CoveragePlanItem> items;
}
