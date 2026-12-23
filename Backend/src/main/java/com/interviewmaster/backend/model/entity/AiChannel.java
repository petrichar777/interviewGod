package com.interviewmaster.backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * AI 渠道：一次「URL + Key」的访问凭据与计费入口。
 *
 * <p>连接配置创建后不可变——更换 URL/Key 走 {@link #rotatedFromId} 新增记录，
 * 已绑定用途因此不可能被原地覆盖，错误 Key 也不会冲掉有效配置。</p>
 */
@Data
@TableName("im_ai_channel")
public class AiChannel {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 预设厂商编码，自定义渠道为 custom */
    @TableField("provider_code")
    private String providerCode;

    @TableField("name")
    private String name;

    /** OFFICIAL / AGGREGATOR / CUSTOM / PLAN */
    @TableField("channel_type")
    private String channelType;

    @TableField("base_url")
    private String baseUrl;

    /** 本期仅 OPENAI_CHAT */
    @TableField("protocol")
    private String protocol;

    /** PAYG / SUBSCRIPTION / UNKNOWN */
    @TableField("billing_type")
    private String billingType;

    /** ALLOWED / RESTRICTED / UNKNOWN；UNKNOWN 与 RESTRICTED 均禁止探测与激活 */
    @TableField("usage_policy")
    private String usagePolicy;

    @TableField("policy_evidence")
    private String policyEvidence;

    /** Base64(AES-256-GCM 密文)，永不返回给前端 */
    @TableField("credential_ciphertext")
    private String credentialCiphertext;

    @TableField("nonce")
    private String nonce;

    @TableField("key_version")
    private Integer keyVersion;

    /** 末四位提示，仅用于人工核对 */
    @TableField("key_hint")
    private String keyHint;

    @TableField("enabled")
    private Integer enabled;

    /** 连接配置版本，参与密钥附加认证数据与探测有效性判定 */
    @TableField("revision")
    private Integer revision;

    @TableField("catalog_last_success_at")
    private LocalDateTime catalogLastSuccessAt;

    @TableField("catalog_last_attempt_at")
    private LocalDateTime catalogLastAttemptAt;

    @TableField("catalog_source")
    private String catalogSource;

    @TableField("catalog_last_error")
    private String catalogLastError;

    @TableField("rotated_from_id")
    private Long rotatedFromId;

    @TableField("created_by")
    private Long createdBy;

    @TableField("created_at")
    private LocalDateTime createdAt;

    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
