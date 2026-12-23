package com.interviewmaster.backend.service.ai;

import com.interviewmaster.backend.exception.BusinessException;

/**
 * 上游调用失败（探测/目录/业务调用共用）。
 *
 * <p>只携带错误分类与 HTTP 状态，不透传上游响应正文——正文可能带请求片段、
 * 账号信息或模型内部推理内容。</p>
 */
public class AiUpstreamException extends RuntimeException {

    public static final String TIMEOUT = "TIMEOUT";
    public static final String NETWORK = "NETWORK";
    public static final String UNAUTHORIZED = "HTTP_401";
    public static final String FORBIDDEN = "HTTP_403";
    public static final String NOT_FOUND = "HTTP_404";
    public static final String RATE_LIMITED = "HTTP_429";
    public static final String SERVER_ERROR = "HTTP_5XX";
    public static final String BAD_RESPONSE = "BAD_RESPONSE";
    public static final String BLOCKED = "OUTBOUND_BLOCKED";

    private final String errorCode;

    private final int httpStatus;

    public AiUpstreamException(String errorCode, int httpStatus, String message) {
        super(message);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    /** 转换给管理端接口的错误码：超时 504，其余上游问题 502 */
    public int toAdminBusinessCode() {
        if (TIMEOUT.equals(errorCode)) {
            return 504;
        }
        if (RATE_LIMITED.equals(errorCode)) {
            return 429;
        }
        return 502;
    }

    public BusinessException toBusinessException() {
        return new BusinessException(toAdminBusinessCode(), getMessage());
    }
}
