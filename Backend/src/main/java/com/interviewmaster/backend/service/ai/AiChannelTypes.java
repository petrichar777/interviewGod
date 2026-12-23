package com.interviewmaster.backend.service.ai;

/** 渠道分类与用途许可的固定取值（与 SQL 注释、前端枚举一致） */
public final class AiChannelTypes {

    public static final String OFFICIAL = "OFFICIAL";
    public static final String AGGREGATOR = "AGGREGATOR";
    public static final String CUSTOM = "CUSTOM";
    public static final String PLAN = "PLAN";

    private AiChannelTypes() {
    }
}

