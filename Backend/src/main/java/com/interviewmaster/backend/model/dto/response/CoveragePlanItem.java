package com.interviewmaster.backend.model.dto.response;

import lombok.Data;

/**
 * 岗位能力覆盖项（IM-08）。
 *
 * <p>由 JD 抽取的核心能力 + 简历证据构成清单；面试结束后由评估回填
 * {@code covered} 与 {@code performance}，据此计算覆盖率。</p>
 */
@Data
public class CoveragePlanItem {

    /** 核心能力，如「高并发系统的设计与压测」 */
    private String ability;

    /** 简历中可支撑该能力的证据；简历没有相关内容时为空 */
    private String expectedEvidence;

    /** 本场面试是否覆盖到该能力，未评估时为 null */
    private Boolean covered;

    /** 覆盖到该能力的轮次，未覆盖时为 null */
    private Integer turnNo;

    /** 该能力上的表现小结，未评估时为 null */
    private String performance;

    /** 是否来自简历证据（false 表示 JD 要求但简历无支撑，属于待补强项） */
    private Boolean fromResume;
}
