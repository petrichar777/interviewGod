package com.interviewmaster.backend.service.ai;

import com.interviewmaster.backend.model.entity.AiChannel;
import com.interviewmaster.backend.model.entity.AiModel;

/**
 * 后台操作（目录同步 / 探测）用的快照构造。
 *
 * <p>与运行时 {@link AiModelConfigResolver} 的区别：这里不读绑定，直接针对
 * 「某渠道某模型」建快照，用于候选配置的验证；业务调用永远走 resolver。</p>
 */
public final class AiChannelSnapshotFactory {

    private AiChannelSnapshotFactory() {
    }

    public static AiModelSnapshot forChannel(AiChannel channel, AiModel model, String apiKey,
                                             AiPurpose purpose, long timeoutMs, int retry) {
        return AiModelSnapshot.builder()
                .purpose(purpose)
                .source(AiModelSnapshot.SOURCE_MANAGED)
                .channelId(channel.getId())
                .modelRecordId(model == null ? null : model.getId())
                .configRevision(channel.getRevision() == null ? 1 : channel.getRevision())
                .providerLabel(channel.getName())
                .baseUrl(channel.getBaseUrl())
                .apiKey(apiKey)
                .modelId(model == null ? "catalog" : model.getModelId())
                .timeoutMs(timeoutMs)
                .retry(retry)
                .streaming(model == null ? null : model.getStreaming())
                .jsonMode(model == null ? null : model.getJsonMode())
                .maxOutputTokens(model == null ? null : model.getMaxOutputTokens())
                .build();
    }
}
