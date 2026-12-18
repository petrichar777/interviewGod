package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

/**
 * 面试阶段进度（IM-07）。
 *
 * <p>综合面试与算法面试共用同一套结构：{@code steps} 为阶段名，
 * {@code turnStageMap} 描述「第 N 轮属于第几个阶段」（下标 0 对应第 1 轮），
 * 前端据此按当前轮次高亮阶段，无需随每轮作答重复下发。</p>
 */
@Data
public class SessionStageFlow {

    /** 阶段步骤名，按顺序展示 */
    private List<String> steps;

    /** 第 N 轮对应的阶段序号（1 起），长度等于预计轮次 */
    private List<Integer> turnStageMap;

    /** 预计总轮次 */
    private Integer expectedTurns;

    /** 预计最短时长（分钟） */
    private Integer minMinutes;

    /** 预计最长时长（分钟） */
    private Integer maxMinutes;
}
