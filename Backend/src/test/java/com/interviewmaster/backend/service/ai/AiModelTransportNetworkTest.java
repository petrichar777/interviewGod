package com.interviewmaster.backend.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.mapper.AiChannelMapper;
import com.interviewmaster.backend.mapper.AiModelMapper;
import com.interviewmaster.backend.mapper.AiModelProbeMapper;
import com.interviewmaster.backend.model.dto.response.AiProbeResponse;
import com.interviewmaster.backend.model.entity.AiChannel;
import com.interviewmaster.backend.model.entity.AiModel;
import com.interviewmaster.backend.model.entity.AiModelProbe;
import com.interviewmaster.backend.service.ZhipuService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsExchange;
import com.sun.net.httpserver.HttpsServer;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.ExtendedSSLSession;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;

/**
 * RV-01 回归：真实本地 HTTP / HTTPS 桩验证 managed 渠道固定 IP 连接可用。
 *
 * <p>不使用 mock WebClient：基址使用无法 DNS 解析的保留域名 pinned.invalid，只有 guard 返回的
 * 固定地址真正用于连接时才可能成功；同时验证 Host/SNI 保持原域名、证书校验、无重定向跟随、
 * 网络错误归类，以及目录、同步、SSE、题审四类调用。</p>
 */
class AiModelTransportNetworkTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private HttpServer server;

    private ExecutorService executor;

    private StubState state;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    private static final class StubState {
        final AtomicInteger hits = new AtomicInteger();
        final AtomicReference<String> content = new AtomicReference<>("{\"ok\":true}");
        final List<String> paths = new CopyOnWriteArrayList<>();
        final List<String> hosts = new CopyOnWriteArrayList<>();
        final List<String> authorizations = new CopyOnWriteArrayList<>();
        final List<String> serverNames = new CopyOnWriteArrayList<>();
        final List<String> requestBodies = new CopyOnWriteArrayList<>();
    }

    private HttpServer startStub(boolean https, SSLContext serverSslContext) throws Exception {
        state = new StubState();
        InetSocketAddress address = new InetSocketAddress("127.0.0.1", 0);
        HttpServer created;
        if (https) {
            HttpsServer httpsServer = HttpsServer.create(address, 0);
            httpsServer.setHttpsConfigurator(new HttpsConfigurator(serverSslContext));
            created = httpsServer;
        } else {
            created = HttpServer.create(address, 0);
        }
        executor = Executors.newFixedThreadPool(6);
        created.setExecutor(executor);
        created.createContext("/", this::handle);
        created.start();
        server = created;
        return created;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            String path = exchange.getRequestURI().getPath();
            state.hits.incrementAndGet();
            state.paths.add(exchange.getRequestMethod() + " " + path);
            state.hosts.add(String.valueOf(exchange.getRequestHeaders().getFirst("Host")));
            state.authorizations.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            if (exchange instanceof HttpsExchange httpsExchange) {
                SSLSession session = httpsExchange.getSSLSession();
                if (session instanceof ExtendedSSLSession extended) {
                    state.serverNames.add(String.valueOf(extended.getRequestedServerNames()));
                }
            }
            byte[] bodyBytes;
            try (InputStream in = exchange.getRequestBody()) {
                bodyBytes = in.readAllBytes();
            }
            String body = new String(bodyBytes, StandardCharsets.UTF_8);
            if (!body.isBlank()) {
                state.requestBodies.add(body);
            }
            if (path.startsWith("/redirect")) {
                exchange.getResponseHeaders().set("Location", "/v1/chat/completions");
                exchange.sendResponseHeaders(302, -1);
                exchange.close();
                return;
            }
            if ("/v1/models".equals(path) && "GET".equals(exchange.getRequestMethod())) {
                byte[] json = ("{\"object\":\"list\",\"data\":[{\"id\":\"local-model\",\"name\":\"Local Model\","
                        + "\"context_length\":65536,\"max_output_tokens\":32768,"
                        + "\"supports_streaming\":true,\"supports_json_mode\":true}]}")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(200, json.length);
                exchange.getResponseBody().write(json);
                exchange.close();
                return;
            }
            if (path.endsWith("/chat/completions") && "POST".equals(exchange.getRequestMethod())) {
                boolean stream = body.contains("\"stream\":true");
                if (stream) {
                    String sse = "data: {\"choices\":[{\"delta\":{\"content\":\"测\"}}]}\n\n"
                            + "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n"
                            + "data: [DONE]\n\n";
                    byte[] bytes = sse.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
                    exchange.sendResponseHeaders(200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                    exchange.close();
                    return;
                }
                String rawContent;
                if (body.contains("只回复两个字")) {
                    rawContent = "通过";
                } else if (body.contains("reviewContent")) {
                    rawContent = "{\"reviewContent\":\"点评\",\"followupContent\":\"追问\","
                            + "\"reviewType\":\"POSITIVE\",\"coverage\":\"COMPLETE\"}";
                } else {
                    rawContent = state.content.get();
                }
                String content = rawContent.replace("\\", "\\\\").replace("\"", "\\\"")
                        .replace("\n", "\\n");
                byte[] json = ("{\"id\":\"cmpl-local\",\"choices\":[{\"index\":0,"
                        + "\"message\":{\"role\":\"assistant\",\"content\":\"" + content + "\"},"
                        + "\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":3,\"completion_tokens\":4}}")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(200, json.length);
                exchange.getResponseBody().write(json);
                exchange.close();
                return;
            }
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        } catch (Exception ex) {
            try {
                exchange.sendResponseHeaders(500, -1);
            } catch (Exception ignored) {
                // ignore
            }
            exchange.close();
        }
    }

    private AiModelTransport transport(AiOutboundUrlGuard guard, SslContext testSslContext) {
        return new AiModelTransport(WebClientBuilderHolder.builder(), objectMapper, guard, testSslContext);
    }

    private AiOutboundUrlGuard pinnedGuard(String host, int port) throws Exception {
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        return new AiOutboundUrlGuard(new AiConfigProperties()) {
            @Override
            public PinnedTarget resolveAllowed(String baseUrl) {
                return new PinnedTarget(host, loopback, port);
            }
        };
    }

    private AiModelSnapshot snapshot(AiPurpose purpose, String baseUrl, String modelId) {
        return AiModelSnapshot.builder()
                .purpose(purpose)
                .source(AiModelSnapshot.SOURCE_MANAGED)
                .channelId(3L)
                .modelRecordId(9L)
                .configRevision(2)
                .providerLabel("本地桩渠道")
                .baseUrl(baseUrl)
                .apiKey("synthetic-local-key")
                .modelId(modelId)
                .timeoutMs(5000)
                .retry(0)
                .build();
    }

    private Map<String, Object> chatPayload(String modelId, boolean stream) {
        return Map.of(
                "model", modelId,
                "temperature", 0.2,
                "stream", stream,
                "messages", List.of(Map.of("role", "user", "content", "synthetic ping")));
    }

    private static KeyStore loadKeyStore(Path path, char[] password) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(path)) {
            keyStore.load(in, password);
        }
        return keyStore;
    }

    private static Path tlsResource(String name) throws Exception {
        return Path.of(AiModelTransportNetworkTest.class.getResource("/tls/" + name).toURI());
    }

    private SSLContext serverSslContext() throws Exception {
        char[] password = "changeit".toCharArray();
        KeyStore keyStore = loadKeyStore(tlsResource("ai-test-server.p12"), password);
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, password);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(kmf.getKeyManagers(), null, null);
        return context;
    }

    private SslContext clientTrustSslContext() throws Exception {
        char[] password = "changeit".toCharArray();
        KeyStore trustStore = loadKeyStore(tlsResource("ai-test-trust.p12"), password);
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(trustStore);
        return SslContextBuilder.forClient().trustManager(tmf).build();
    }

    @Test
    void managed_http_requests_use_pinned_address_for_models_chat_sse_and_review() throws Exception {
        HttpServer stub = startStub(false, null);
        int port = stub.getAddress().getPort();
        String baseUrl = "http://pinned.invalid:" + port + "/v1";
        AiModelTransport transport = transport(pinnedGuard("pinned.invalid", port), null);
        AiModelSnapshot snapshot = snapshot(AiPurpose.INTERVIEW, baseUrl, "local-model");

        List<Map<String, Object>> models = transport.listModels(snapshot, 5000);
        assertEquals(1, models.size());
        assertEquals("local-model", models.get(0).get("id"));

        state.content.set("{\"message\":\"pong\"}");
        Map<String, Object> first = transport.chatCompletion(snapshot, chatPayload("local-model", false), 5000);
        Map<String, Object> second = transport.chatCompletion(snapshot, chatPayload("local-model", false), 5000);
        assertNotNull(first);
        assertNotNull(second);
        assertTrue(String.valueOf(first).contains("pong"));

        List<String> sse = transport.streamCompletion(snapshot, chatPayload("local-model", true),
                java.time.Duration.ofSeconds(5)).collectList().block(java.time.Duration.ofSeconds(10));
        assertNotNull(sse);
        String joined = String.join("\n", sse);
        assertTrue(joined.contains("测"), "SSE 应收到正文增量");
        assertTrue(joined.contains("[DONE]"), "SSE 应收到终止标记");

        state.content.set("{\"correct\":true,\"confidence\":9,\"issues\":[]}");
        AiModelConfigResolver resolver = mock(AiModelConfigResolver.class);
        when(resolver.resolve(eq(AiPurpose.QUESTION_REVIEW), any()))
                .thenReturn(snapshot(AiPurpose.QUESTION_REVIEW, baseUrl, "local-model"));
        ZhipuService zhipuService = new ZhipuService(objectMapper, resolver, transport);
        ReflectionTestUtils.setField(zhipuService, "zhipuBaseUrl", "https://open.bigmodel.cn/api/paas/v4");
        ReflectionTestUtils.setField(zhipuService, "zhipuApiKey", "env-key");
        ReflectionTestUtils.setField(zhipuService, "zhipuModel", "glm-4.7-flashx");
        ReflectionTestUtils.setField(zhipuService, "zhipuRequestTimeoutMs", 5000L);
        ReflectionTestUtils.setField(zhipuService, "zhipuRequestRetry", 0);
        ZhipuService.ReviewResult review = zhipuService.reviewQuestion("synthetic question");
        assertTrue(review.isCorrect());
        assertEquals(9, review.getConfidence());

        assertTrue(state.paths.contains("GET /v1/models"));
        assertTrue(state.paths.contains("POST /v1/chat/completions"));
        assertTrue(state.hosts.stream().allMatch(h -> h.startsWith("pinned.invalid:" + port)),
                "Host 头必须保持原域名而不是固定 IP: " + state.hosts);
        assertTrue(state.authorizations.stream().allMatch("Bearer synthetic-local-key"::equals));
        assertTrue(state.hits.get() >= 5);
    }

    @Test
    void managed_https_requests_keep_host_sni_and_certificate_validation() throws Exception {
        HttpServer stub = startStub(true, serverSslContext());
        int port = stub.getAddress().getPort();
        String baseUrl = "https://pinned.invalid:" + port + "/v1";
        AiModelTransport transport = transport(pinnedGuard("pinned.invalid", port), clientTrustSslContext());
        AiModelSnapshot snapshot = snapshot(AiPurpose.INTERVIEW, baseUrl, "local-model");

        List<Map<String, Object>> models = transport.listModels(snapshot, 5000);
        assertEquals(1, models.size());
        state.content.set("{\"message\":\"secure-pong\"}");
        Map<String, Object> chat = transport.chatCompletion(snapshot, chatPayload("local-model", false), 5000);
        assertTrue(String.valueOf(chat).contains("secure-pong"));
        List<String> sse = transport.streamCompletion(snapshot, chatPayload("local-model", true),
                java.time.Duration.ofSeconds(5)).collectList().block(java.time.Duration.ofSeconds(10));
        assertNotNull(sse);
        assertTrue(String.join("\n", sse).contains("[DONE]"));

        state.content.set("{\"correct\":true,\"confidence\":8,\"issues\":[]}");
        AiModelConfigResolver resolver = mock(AiModelConfigResolver.class);
        when(resolver.resolve(eq(AiPurpose.QUESTION_REVIEW), any()))
                .thenReturn(snapshot(AiPurpose.QUESTION_REVIEW, baseUrl, "local-model"));
        ZhipuService zhipuService = new ZhipuService(objectMapper, resolver, transport);
        ReflectionTestUtils.setField(zhipuService, "zhipuBaseUrl", "https://open.bigmodel.cn/api/paas/v4");
        ReflectionTestUtils.setField(zhipuService, "zhipuApiKey", "env-key");
        ReflectionTestUtils.setField(zhipuService, "zhipuModel", "glm-4.7-flashx");
        ReflectionTestUtils.setField(zhipuService, "zhipuRequestTimeoutMs", 5000L);
        ReflectionTestUtils.setField(zhipuService, "zhipuRequestRetry", 0);
        assertTrue(zhipuService.reviewQuestion("synthetic question").isCorrect());

        assertTrue(state.hosts.stream().allMatch(h -> h.startsWith("pinned.invalid:" + port)),
                "HTTPS Host 头必须保持原域名: " + state.hosts);
        assertFalse(state.serverNames.isEmpty(), "HTTPS 握手应被服务端观察到");
        assertTrue(state.serverNames.stream().anyMatch(name -> name.contains("pinned.invalid")),
                "SNI 必须保持原域名: " + state.serverNames);
    }

    @Test
    void redirect_is_not_followed_and_credentials_are_not_forwarded() throws Exception {
        HttpServer stub = startStub(false, null);
        int port = stub.getAddress().getPort();
        String baseUrl = "http://pinned.invalid:" + port + "/redirect";
        AiModelTransport transport = transport(pinnedGuard("pinned.invalid", port), null);
        AiModelSnapshot snapshot = snapshot(AiPurpose.INTERVIEW, baseUrl, "local-model");

        assertThrows(AiUpstreamException.class,
                () -> transport.chatCompletion(snapshot, chatPayload("local-model", false), 5000));

        assertEquals(1, state.paths.size(), "不得跟随 3xx 发出第二次请求: " + state.paths);
        assertTrue(state.paths.get(0).endsWith("/redirect/chat/completions"));
    }

    @Test
    void connection_failure_maps_to_sanitized_network_error() throws Exception {
        int deadPort;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            deadPort = socket.getLocalPort();
        }
        AiModelTransport transport = transport(pinnedGuard("pinned.invalid", deadPort), null);
        AiModelSnapshot snapshot = snapshot(AiPurpose.INTERVIEW,
                "http://pinned.invalid:" + deadPort + "/v1", "local-model");

        AiUpstreamException ex = assertThrows(AiUpstreamException.class,
                () -> transport.chatCompletion(snapshot, chatPayload("local-model", false), 3000));

        assertEquals(AiUpstreamException.NETWORK, ex.getErrorCode());
        assertFalse(ex.getMessage().contains("synthetic-local-key"));
    }

    @Test
    void probe_runs_against_real_http_stub_with_sse_and_business_structure() throws Exception {
        HttpServer stub = startStub(false, null);
        int port = stub.getAddress().getPort();
        String baseUrl = "http://pinned.invalid:" + port + "/v1";
        AiConfigProperties properties = new AiConfigProperties();
        properties.setMasterKey(Base64.getEncoder().encodeToString(new byte[32]));
        AiSecretCipher cipher = new AiSecretCipher(properties);
        AiModelTransport transport = transport(pinnedGuard("pinned.invalid", port), null);

        AiModelMapper modelMapper = mock(AiModelMapper.class);
        AiChannelMapper channelMapper = mock(AiChannelMapper.class);
        AiModelProbeMapper probeMapper = mock(AiModelProbeMapper.class);
        AiModel model = new AiModel();
        model.setId(9L);
        model.setChannelId(3L);
        model.setModelId("local-model");
        model.setEnabled(1);
        model.setContextTokens(65536);
        model.setMaxOutputTokens(32768);
        model.setMetadataEvidence("本地桩目录");
        AiChannel channel = new AiChannel();
        channel.setId(3L);
        channel.setName("本地桩渠道");
        channel.setProviderCode("custom");
        channel.setBaseUrl(baseUrl);
        channel.setEnabled(1);
        channel.setRevision(2);
        channel.setKeyVersion(1);
        channel.setUsagePolicy(AiUsagePolicies.ALLOWED);
        AiSecretCipher.EncryptedSecret secret = cipher.encrypt("synthetic-local-key", "custom",
                baseUrl, 1);
        channel.setCredentialCiphertext(secret.getCiphertext());
        channel.setNonce(secret.getNonce());
        when(modelMapper.selectModelById(9L)).thenReturn(model);
        when(channelMapper.selectChannelById(3L)).thenReturn(channel);
        when(probeMapper.insert(any(AiModelProbe.class))).thenAnswer(invocation -> {
            AiModelProbe probe = invocation.getArgument(0);
            probe.setId(77L);
            return 1;
        });

        AiProbeService probeService = new AiProbeService(modelMapper, channelMapper, probeMapper,
                transport, cipher, properties, objectMapper);
        AiProbeResponse response = probeService.probe(9L, AiPurpose.INTERVIEW, 1L);

        assertEquals("PASS", response.getStatus(), String.valueOf(response.getChecks()));
        verify(modelMapper).updateVerifiedCapabilities(9L, Boolean.TRUE, null);
        assertTrue(state.requestBodies.stream().anyMatch(body -> body.contains("\"stream\":true")));
    }

    @Test
    void https_untrusted_certificate_is_rejected() throws Exception {
        HttpServer stub = startStub(true, serverSslContext());
        int port = stub.getAddress().getPort();
        AiModelTransport transport = transport(pinnedGuard("pinned.invalid", port), null);
        AiModelSnapshot snapshot = snapshot(AiPurpose.INTERVIEW,
                "https://pinned.invalid:" + port + "/v1", "local-model");

        assertThrows(AiUpstreamException.class,
                () -> transport.chatCompletion(snapshot, chatPayload("local-model", false), 5000));
        assertEquals(0, state.requestBodies.size(), "不可信证书握手失败前不应发送业务请求体");
    }

    @Test
    void https_hostname_mismatch_is_rejected() throws Exception {
        HttpServer stub = startStub(true, serverSslContext());
        int port = stub.getAddress().getPort();
        AiModelTransport transport = transport(pinnedGuard("wrong.invalid", port), clientTrustSslContext());
        AiModelSnapshot snapshot = snapshot(AiPurpose.INTERVIEW,
                "https://wrong.invalid:" + port + "/v1", "local-model");

        assertThrows(AiUpstreamException.class,
                () -> transport.chatCompletion(snapshot, chatPayload("local-model", false), 5000));
    }

    private static final class WebClientBuilderHolder {
        private static org.springframework.web.reactive.function.client.WebClient.Builder builder() {
            return org.springframework.web.reactive.function.client.WebClient.builder();
        }
    }
}
