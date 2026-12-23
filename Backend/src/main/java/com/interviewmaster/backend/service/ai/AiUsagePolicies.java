package com.interviewmaster.backend.service.ai;

/** 用途许可取值：UNKNOWN 与 RESTRICTED 一律禁止探测与激活 */
public final class AiUsagePolicies {

    public static final String ALLOWED = "ALLOWED";
    public static final String RESTRICTED = "RESTRICTED";
    public static final String UNKNOWN = "UNKNOWN";

    private AiUsagePolicies() {
    }

    public static boolean allowsBusinessUse(String policy) {
        return ALLOWED.equalsIgnoreCase(policy);
    }
}
