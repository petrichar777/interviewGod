package com.interviewmaster.backend.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.AiChannelMapper;
import com.interviewmaster.backend.mapper.AiModelMapper;
import com.interviewmaster.backend.model.dto.response.AiCatalogResponse;
import com.interviewmaster.backend.model.entity.AiChannel;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** 目录同步：上游 v1→v2、元数据落库、失败保留快照、自定义中转站 404 才降级手工、并发合并 */
@ExtendWith(MockitoExtension.class)
class AiCatalogServiceTest {

    @Mock
    private AiChannelMapper channelMapper;

    @Mock
    private AiModelMapper modelMapper;

    @Mock
    private AiModelTransport transport;

    private AiConfigProperties properties;

    private AiSecretCipher cipher;

    private AiCatalogService catalogService;

    @BeforeEach
    void setUp() {
        properties = new AiConfigProperties();
        properties.setMasterKey(Base64.getEncoder().encodeToString(new byte[32]));
        cipher = new AiSecretCipher(properties);
        catalogService = new AiCatalogService(channelMapper, modelMapper, transport, cipher, properties);
    }

    private AiChannel channel(String providerCode) {
        AiChannel channel = new AiChannel();
        channel.setId(5L);
        channel.setName("目录测试渠道");
        channel.setProviderCode(providerCode);
        channel.setBaseUrl("https://api.deepseek.com");
        channel.setEnabled(1);
        channel.setRevision(1);
        channel.setKeyVersion(1);
        AiSecretCipher.EncryptedSecret secret = cipher.encrypt("catalog-key", providerCode,
                "https://api.deepseek.com", 1);
        channel.setCredentialCiphertext(secret.getCiphertext());
        channel.setNonce(secret.getNonce());
        return channel;
    }

    @Test
    void refresh_upserts_real_catalog_with_metadata_and_marks_missing_entries() {
        when(channelMapper.selectChannelById(5L)).thenReturn(channel("deepseek"));
        when(transport.listModels(any(), anyLong())).thenReturn(List.of(
                Map.of("id", "deepseek-v4-flash", "name", "V4 Flash",
                        "context_length", 65536, "max_output_tokens", 32768,
                        "supports_streaming", true, "supports_json_mode", true),
                Map.of("id", "v2")));

        AiCatalogResponse response = catalogService.refresh(5L, 1L);

        verify(modelMapper).upsertCatalogModel(eq(5L), eq("deepseek-v4-flash"), eq("V4 Flash"),
                eq(AiCatalogService.SOURCE_ACCOUNT_API), eq(65536), eq(32768), eq(Boolean.TRUE),
                eq(Boolean.TRUE), eq(AiModelMetadataParser.EVIDENCE_ACCOUNT_API), any(LocalDateTime.class));
        verify(modelMapper).upsertCatalogModel(eq(5L), eq("v2"), eq("v2"),
                eq(AiCatalogService.SOURCE_ACCOUNT_API), isNull(), isNull(), isNull(), isNull(), isNull(),
                any(LocalDateTime.class));
        verify(modelMapper).markMissing(eq(5L), any(LocalDateTime.class));
        verify(channelMapper).markCatalogSuccess(eq(5L), any(LocalDateTime.class), any(LocalDateTime.class),
                eq(AiCatalogService.SOURCE_ACCOUNT_API));
        assertNotNull(response);
        assertEquals(1, response.getPage());
    }

    @Test
    void refresh_failure_keeps_previous_snapshot_and_marks_failed() {
        when(channelMapper.selectChannelById(5L)).thenReturn(channel("deepseek"));
        when(transport.listModels(any(), anyLong()))
                .thenThrow(new AiUpstreamException(AiUpstreamException.SERVER_ERROR, 500, "上游 5xx"));

        catalogService.refresh(5L, 1L);

        verify(channelMapper).markCatalogFailure(eq(5L), any(LocalDateTime.class),
                eq(AiUpstreamException.SERVER_ERROR));
        // 失败不写目录、不清空已有快照
        verify(modelMapper, never()).markMissing(any(), any());
        verify(modelMapper, never()).upsertCatalogModel(any(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), anyString(), any());
    }

    @Test
    void unsupported_catalog_endpoint_is_marked_unsupported_and_source_manual() {
        AiChannel unsupported = channel("deepseek");
        unsupported.setCatalogSource(AiCatalogService.SOURCE_MANUAL);
        unsupported.setCatalogLastError(AiCatalogService.STATUS_NOT_SUPPORTED);
        when(channelMapper.selectChannelById(5L)).thenReturn(channel("deepseek"), unsupported);
        when(transport.listModels(any(), anyLong()))
                .thenThrow(new AiUpstreamException(AiUpstreamException.NOT_FOUND, 404, "404"));

        AiCatalogResponse response = catalogService.refresh(5L, 1L);

        verify(channelMapper).markCatalogUnsupported(eq(5L), any(LocalDateTime.class));
        // 404 降级手工后来源明确为 MANUAL，不冒充实时目录
        assertEquals(AiCatalogService.SOURCE_MANUAL, response.getSource());
        assertEquals(AiCatalogService.STATUS_NOT_SUPPORTED, response.getRefreshStatus());
    }

    @Test
    void manual_discovery_provider_never_calls_upstream() {
        when(channelMapper.selectChannelById(5L)).thenReturn(channel("zhipu"));

        catalogService.refresh(5L, 1L);

        verify(transport, never()).listModels(any(), anyLong());
        verify(channelMapper).markCatalogUnsupported(eq(5L), any(LocalDateTime.class));
    }

    @Test
    void custom_relay_attempts_standard_models_endpoint() {
        when(channelMapper.selectChannelById(5L)).thenReturn(channel("custom"));
        when(transport.listModels(any(), anyLong()))
                .thenReturn(List.of(Map.of("id", "relay-model-x")));

        catalogService.refresh(5L, 1L);

        verify(transport).listModels(any(), anyLong());
        verify(modelMapper).upsertCatalogModel(eq(5L), eq("relay-model-x"), eq("relay-model-x"),
                eq(AiCatalogService.SOURCE_ACCOUNT_API), isNull(), isNull(), isNull(), isNull(), isNull(),
                any(LocalDateTime.class));
        verify(channelMapper).markCatalogSuccess(eq(5L), any(LocalDateTime.class), any(LocalDateTime.class),
                eq(AiCatalogService.SOURCE_ACCOUNT_API));
    }

    @Test
    void concurrent_refresh_is_merged_into_single_upstream_call() throws Exception {
        when(channelMapper.selectChannelById(5L)).thenReturn(channel("deepseek"));
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(transport.listModels(any(), anyLong())).thenAnswer(invocation -> {
            entered.countDown();
            release.await(3, TimeUnit.SECONDS);
            return List.of(Map.of("id", "deepseek-v4-flash"));
        });
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<AiCatalogResponse> first = pool.submit(() -> catalogService.refresh(5L, 1L));
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            Future<AiCatalogResponse> second = pool.submit(() -> catalogService.refresh(5L, 1L));
            // 让第二个请求进入合并等待，再释放第一个请求的上游调用
            Thread.sleep(200);
            release.countDown();
            AiCatalogResponse one = first.get(5, TimeUnit.SECONDS);
            AiCatalogResponse two = second.get(5, TimeUnit.SECONDS);
            assertNotNull(one);
            assertNotNull(two);
            verify(transport, times(1)).listModels(any(), anyLong());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void manual_model_is_never_overwritten_by_catalog_sync() {
        when(channelMapper.selectChannelById(5L)).thenReturn(channel("deepseek"));
        when(modelMapper.insertManualModel(eq(5L), eq("manual-1"), eq("manual-1"),
                isNull(), isNull(), isNull())).thenReturn(1);
        when(modelMapper.selectByChannelAndModelId(5L, "manual-1"))
                .thenReturn(new com.interviewmaster.backend.model.entity.AiModel());

        catalogService.addManual(5L, "manual-1", null, 1L);

        verify(modelMapper, never()).upsertCatalogModel(any(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), anyString(), any());
        verify(modelMapper).insertManualModel(eq(5L), eq("manual-1"), eq("manual-1"),
                isNull(), isNull(), isNull());
    }

    @Test
    void manual_model_budget_requires_official_evidence() {
        when(channelMapper.selectChannelById(5L)).thenReturn(channel("deepseek"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> catalogService.addManual(5L, "manual-budget", null, null, 32768, " ", 1L));
        assertEquals(400, ex.getCode());

        when(modelMapper.insertManualModel(5L, "manual-budget", "manual-budget", null, 32768,
                "官方文档：输出上限 32768")).thenReturn(1);
        when(modelMapper.selectByChannelAndModelId(5L, "manual-budget"))
                .thenReturn(new com.interviewmaster.backend.model.entity.AiModel());
        catalogService.addManual(5L, "manual-budget", null, null, 32768, "官方文档：输出上限 32768", 1L);
        verify(modelMapper).insertManualModel(5L, "manual-budget", "manual-budget", null, 32768,
                "官方文档：输出上限 32768");
    }

    @Test
    void metadata_parser_reads_only_explicit_fields() {
        AiModelMetadataParser.ModelMetadata meta = AiModelMetadataParser.parse(Map.of(
                "id", "vendor/model-x",
                "context_length", 128000,
                "max_output_tokens", 16384,
                "capabilities", List.of("stream", "json_mode")));
        assertEquals(128000, meta.contextTokens());
        assertEquals(16384, meta.maxOutputTokens());
        assertEquals(Boolean.TRUE, meta.streaming());
        assertEquals(Boolean.TRUE, meta.jsonMode());
        assertEquals(AiModelMetadataParser.EVIDENCE_ACCOUNT_API, meta.evidence());

        AiModelMetadataParser.ModelMetadata unknown = AiModelMetadataParser.parse(Map.of("id", "plain"));
        assertFalse(unknown.hasAnyEvidence());
    }
}
