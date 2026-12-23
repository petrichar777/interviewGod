package com.interviewmaster.backend.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.interviewmaster.backend.mapper.AiChannelMapper;
import com.interviewmaster.backend.mapper.AiModelMapper;
import com.interviewmaster.backend.model.dto.response.AiCatalogResponse;
import com.interviewmaster.backend.model.entity.AiChannel;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** 目录同步：上游 v1→v2、失败保留快照、不支持的渠道标记 NOT_SUPPORTED */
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
    void refresh_upserts_real_catalog_and_marks_missing_entries() {
        when(channelMapper.selectChannelById(5L)).thenReturn(channel("deepseek"));
        when(transport.listModels(any(), anyLong()))
                .thenReturn(List.of(Map.of("id", "deepseek-v4-flash", "name", "V4 Flash"), Map.of("id", "v2")));

        AiCatalogResponse response = catalogService.refresh(5L, 1L);

        verify(modelMapper).upsertCatalogModel(eq(5L), eq("deepseek-v4-flash"), eq("V4 Flash"),
                eq(AiCatalogService.SOURCE_ACCOUNT_API));
        verify(modelMapper).upsertCatalogModel(eq(5L), eq("v2"), eq("v2"),
                eq(AiCatalogService.SOURCE_ACCOUNT_API));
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
        verify(modelMapper, never()).upsertCatalogModel(any(), anyString(), anyString(), anyString());
    }

    @Test
    void unsupported_catalog_endpoint_is_marked_not_supported() {
        when(channelMapper.selectChannelById(5L)).thenReturn(channel("deepseek"));
        when(transport.listModels(any(), anyLong()))
                .thenThrow(new AiUpstreamException(AiUpstreamException.NOT_FOUND, 404, "404"));

        catalogService.refresh(5L, 1L);

        verify(channelMapper).markCatalogFailure(eq(5L), any(LocalDateTime.class),
                eq(AiCatalogService.STATUS_NOT_SUPPORTED));
    }

    @Test
    void manual_discovery_provider_never_calls_upstream() {
        when(channelMapper.selectChannelById(5L)).thenReturn(channel("zhipu"));

        catalogService.refresh(5L, 1L);

        verify(transport, never()).listModels(any(), anyLong());
        verify(channelMapper).markCatalogFailure(eq(5L), any(LocalDateTime.class),
                eq(AiCatalogService.STATUS_NOT_SUPPORTED));
    }

    @Test
    void manual_model_is_never_overwritten_by_catalog_sync() {
        when(channelMapper.selectChannelById(5L)).thenReturn(channel("deepseek"));
        when(modelMapper.insertManualModel(5L, "manual-1", "manual-1")).thenReturn(1);
        when(modelMapper.selectByChannelAndModelId(5L, "manual-1")).thenReturn(new com.interviewmaster.backend.model.entity.AiModel());

        catalogService.addManual(5L, "manual-1", null, 1L);

        verify(modelMapper, never()).upsertCatalogModel(any(), anyString(), anyString(), anyString());
        verify(modelMapper).insertManualModel(eq(5L), eq("manual-1"), eq("manual-1"));
    }
}
