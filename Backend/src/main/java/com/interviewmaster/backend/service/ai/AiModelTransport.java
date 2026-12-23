package com.interviewmaster.backend.service.ai;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Flux;
import reactor.netty.http.client.HttpClient;

/**
 * OpenAI 兼容文本协议的唯一出站实现（chat / SSE / 目录）。
 *
 * <p>安全约束：</p>
 * <ul>
 *   <li>禁止跟随重定向（防止 3xx 把 Authorization 头带到别的域）；</li>
 *   <li>后台配置的渠道每次请求前都过 {@link AiOutboundUrlGuard}，解析结果变化也会被拦住；</li>
 *   <li>异常只带错误分类与 HTTP 状态，不透传上游正文。</li>
 * </ul>
 */
@Slf4j
@Component
public class AiModelTransport {

    private final WebClient webClient;

    private final ObjectMapper objectMapper;

    private final AiOutboundUrlGuard urlGuard;

    @Autowired
    public AiModelTransport(WebClient.Builder webClientBuilder, ObjectMapper objectMapper,
                            AiOutboundUrlGuard urlGuard) {
        this.objectMapper = objectMapper;
        this.urlGuard = urlGuard;
        HttpClient httpClient = HttpClient.create()
                .followRedirect(false)
                .responseTimeout(Duration.ofSeconds(120));
        this.webClient = webClientBuilder
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .build();
    }

    /** 仅供测试注入自定义 WebClient（mock 上游），生产使用上面带 Builder 的构造 */
    public AiModelTransport(WebClient webClient, ObjectMapper objectMapper, AiOutboundUrlGuard urlGuard) {
        this.webClient = webClient;
        this.objectMapper = objectMapper;
        this.urlGuard = urlGuard;
    }

    /** 同步 chat completions；按快照里的 retry 做有限重试（仅超时/网络/5xx） */
    public Map<String, Object> chatCompletion(AiModelSnapshot snapshot, Map<String, Object> payload, long timeoutMs) {
        String uri = endpoint(snapshot, "/chat/completions");
        int retry = Math.max(0, snapshot.getRetry());
        AiUpstreamException last = null;
        for (int attempt = 0; attempt <= retry; attempt++) {
            try {
                Map<String, Object> response = webClient.post()
                        .uri(uri)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + snapshot.getApiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(payload)
                        .retrieve()
                        .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                        .timeout(Duration.ofMillis(Math.max(1000, timeoutMs)))
                        .block();
                if (response == null) {
                    throw new AiUpstreamException(AiUpstreamException.BAD_RESPONSE, 200, "AI 上游返回空响应");
                }
                return response;
            } catch (AiUpstreamException ex) {
                throw ex;
            } catch (Exception ex) {
                AiUpstreamException mapped = mapException(ex, snapshot);
                last = mapped;
                if (!retryable(mapped) || attempt == retry) {
                    throw mapped;
                }
                log.debug("AI 上游请求重试。model={}, errorCode={}, attempt={}",
                        snapshot.getModelId(), mapped.getErrorCode(), attempt + 1);
            }
        }
        throw last == null ? new AiUpstreamException(AiUpstreamException.NETWORK, 0, "AI 上游请求失败") : last;
    }

    /** SSE 流式：返回原始行（含 data: 前缀），由调用方解析与统计 */
    public Flux<String> streamCompletion(AiModelSnapshot snapshot, Map<String, Object> payload, Duration idleTimeout) {
        String uri = endpoint(snapshot, "/chat/completions");
        return webClient.post()
                .uri(uri)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + snapshot.getApiKey())
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .bodyValue(payload)
                .retrieve()
                .bodyToFlux(String.class)
                .timeout(idleTimeout)
                .onErrorMap(ex -> ex instanceof AiUpstreamException
                        ? ex : mapException(ex, snapshot));
    }

    /**
     * 账号级模型目录：GET {baseUrl}/models。
     *
     * @return 上游 data 数组的原始条目
     * @throws AiUpstreamException 404/405 视为该渠道不支持账号目录（errorCode=HTTP_404）
     */
    public List<Map<String, Object>> listModels(AiModelSnapshot snapshot, long timeoutMs) {
        String uri = endpoint(snapshot, "/models");
        try {
            Map<String, Object> response = webClient.get()
                    .uri(uri)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + snapshot.getApiKey())
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                    .timeout(Duration.ofMillis(Math.max(1000, timeoutMs)))
                    .block();
            if (response == null) {
                throw new AiUpstreamException(AiUpstreamException.BAD_RESPONSE, 200, "模型目录返回空响应");
            }
            Object data = response.get("data");
            if (!(data instanceof List<?> rawList)) {
                throw new AiUpstreamException(AiUpstreamException.BAD_RESPONSE, 200, "模型目录响应缺少 data 数组");
            }
            List<Map<String, Object>> models = new java.util.ArrayList<>();
            for (Object item : rawList) {
                if (item instanceof Map<?, ?> map) {
                    Map<String, Object> copy = new LinkedHashMap<>();
                    map.forEach((key, value) -> copy.put(String.valueOf(key), value));
                    models.add(copy);
                }
            }
            return models;
        } catch (AiUpstreamException ex) {
            throw ex;
        } catch (Exception ex) {
            throw mapException(ex, snapshot);
        }
    }

    private String endpoint(AiModelSnapshot snapshot, String path) {
        String baseUrl = snapshot.getBaseUrl() == null ? "" : snapshot.getBaseUrl().trim();
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        if (snapshot.isManaged()) {
            // 后台配置的渠道：每次请求前重新校验，覆盖创建后 DNS 变化与记录被搬运的情况
            urlGuard.assertAllowed(baseUrl);
        }
        return baseUrl + path;
    }

    private boolean retryable(AiUpstreamException ex) {
        return AiUpstreamException.TIMEOUT.equals(ex.getErrorCode())
                || AiUpstreamException.NETWORK.equals(ex.getErrorCode())
                || AiUpstreamException.SERVER_ERROR.equals(ex.getErrorCode());
    }

    private AiUpstreamException mapException(Throwable ex, AiModelSnapshot snapshot) {
        if (ex instanceof WebClientResponseException responseException) {
            int status = responseException.getStatusCode().value();
            String code;
            if (status == 401) {
                code = AiUpstreamException.UNAUTHORIZED;
            } else if (status == 403) {
                code = AiUpstreamException.FORBIDDEN;
            } else if (status == 404 || status == 405) {
                code = AiUpstreamException.NOT_FOUND;
            } else if (status == 429) {
                code = AiUpstreamException.RATE_LIMITED;
            } else if (status >= 500) {
                code = AiUpstreamException.SERVER_ERROR;
            } else {
                code = AiUpstreamException.BAD_RESPONSE;
            }
            log.info("AI 上游返回错误。model={}, status={}, errorCode={}", snapshot.getModelId(), status, code);
            return new AiUpstreamException(code, status, upstreamMessage(code, snapshot));
        }
        if (ex instanceof WebClientRequestException) {
            return new AiUpstreamException(AiUpstreamException.NETWORK, 0,
                    "无法连接 AI 上游（" + snapshot.getProviderLabel() + "），请检查网络与 Base URL");
        }
        Throwable cause = ex.getCause();
        boolean timeout = ex instanceof java.util.concurrent.TimeoutException
                || (cause != null && cause.getClass().getName().contains("Timeout"))
                || (ex.getMessage() != null && ex.getMessage().toLowerCase(java.util.Locale.ROOT).contains("timeout"));
        if (timeout) {
            return new AiUpstreamException(AiUpstreamException.TIMEOUT, 0, "AI 上游响应超时（" + snapshot.getProviderLabel() + "）");
        }
        log.info("AI 上游响应无法解析。model={}, errorClass={}", snapshot.getModelId(), ex.getClass().getName());
        return new AiUpstreamException(AiUpstreamException.BAD_RESPONSE, 0, "AI 上游响应格式异常");
    }

    private String upstreamMessage(String code, AiModelSnapshot snapshot) {
        String label = snapshot.getProviderLabel();
        return switch (code) {
            case AiUpstreamException.UNAUTHORIZED -> label + " 鉴权失败（401），请检查渠道密钥";
            case AiUpstreamException.FORBIDDEN -> label + " 无访问权限（403），请检查账号权限或套餐限制";
            case AiUpstreamException.NOT_FOUND -> label + " 不支持该接口（404）";
            case AiUpstreamException.RATE_LIMITED -> label + " 触发限频（429），请稍后重试";
            case AiUpstreamException.SERVER_ERROR -> label + " 服务端异常（5xx），请稍后重试";
            default -> label + " 返回异常响应";
        };
    }

    /** 供目录解析复用：读取字符串字段 */
    public static String asText(Object value) {
        return value == null ? null : value.toString();
    }

    /** 供目录解析复用 */
    public Map<String, Object> parseJson(String content) throws Exception {
        return objectMapper.readValue(content, new TypeReference<Map<String, Object>>() {});
    }
}
