package com.interviewmaster.backend.service.ai;

import com.interviewmaster.backend.exception.BusinessException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 渠道密钥的 AES-256-GCM 加解密（JCA，无新增依赖）。
 *
 * <p>约束：</p>
 * <ul>
 *   <li>主密钥只来自环境变量 {@code AI_CONFIG_MASTER_KEY}（Base64 的 32 字节），不入库、不入代码、不打印；</li>
 *   <li>每次加密使用 12 字节随机 nonce，密文与 nonce 分开存储；</li>
 *   <li>附加认证数据绑定渠道身份（协议 + 厂商 + Base URL + 密钥版本），
 *       记录被搬运或 URL 被改写都会解密失败；</li>
 *   <li>解密失败抛 500 并拒绝本次后台配置调用，不影响未迁移的 legacy 调用。</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiSecretCipher {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final String KEY_VERSION_PREFIX = "OPENAI_CHAT";

    private final AiConfigProperties properties;

    private final SecureRandom secureRandom = new SecureRandom();

    /** 加解密结果：只含密文与 nonce，不含明文 */
    @Data
    public static class EncryptedSecret {
        private String ciphertext;
        private String nonce;
        private String keyHint;
    }

    public boolean isMasterKeyConfigured() {
        return resolveMasterKeyOrNull() != null;
    }

    /**
     * 加密渠道密钥。
     *
     * @param aadProvider 渠道厂商编码
     * @param aadBaseUrl  渠道 Base URL（连接配置不可变，因此可安全参与 AAD）
     * @param keyVersion  密钥版本
     */
    public EncryptedSecret encrypt(String plaintext, String aadProvider, String aadBaseUrl, int keyVersion) {
        if (plaintext == null || plaintext.isBlank()) {
            throw new BusinessException(400, "渠道密钥不能为空");
        }
        SecretKeySpec key = resolveMasterKey();
        try {
            byte[] nonce = new byte[NONCE_BYTES];
            secureRandom.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(aad(aadProvider, aadBaseUrl, keyVersion));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            EncryptedSecret secret = new EncryptedSecret();
            secret.setCiphertext(Base64.getEncoder().encodeToString(encrypted));
            secret.setNonce(Base64.getEncoder().encodeToString(nonce));
            secret.setKeyHint(keyHint(plaintext));
            return secret;
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            // 不打印明文与密文，只记录异常类型
            log.error("AI 渠道密钥加密失败。errorClass={}", ex.getClass().getName());
            throw new BusinessException(500, "AI 渠道密钥加密失败，请检查 AI_CONFIG_MASTER_KEY 配置");
        }
    }

    /** 解密渠道密钥；失败即拒绝调用，不做任何明文兜底 */
    public String decrypt(String ciphertext, String nonce, String aadProvider, String aadBaseUrl, int keyVersion) {
        if (ciphertext == null || ciphertext.isBlank() || nonce == null || nonce.isBlank()) {
            throw new BusinessException(409, "渠道未配置可用密钥");
        }
        SecretKeySpec key = resolveMasterKey();
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key,
                    new GCMParameterSpec(TAG_BITS, Base64.getDecoder().decode(nonce)));
            cipher.updateAAD(aad(aadProvider, aadBaseUrl, keyVersion));
            byte[] plain = cipher.doFinal(Base64.getDecoder().decode(ciphertext));
            return new String(plain, StandardCharsets.UTF_8);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("AI 渠道密钥解密失败（主密钥变更、记录被搬运或 AAD 不匹配）。errorClass={}",
                    ex.getClass().getName());
            throw new BusinessException(500, "AI 渠道密钥无法解密，请检查 AI_CONFIG_MASTER_KEY 是否与保存时一致");
        }
    }

    /** 末四位提示，用于人工核对；不构成可还原信息 */
    public String keyHint(String plaintext) {
        if (plaintext == null || plaintext.isBlank()) {
            return null;
        }
        String trimmed = plaintext.trim();
        return trimmed.length() <= 4 ? "****" : "****" + trimmed.substring(trimmed.length() - 4);
    }

    private byte[] aad(String provider, String baseUrl, int keyVersion) {
        String material = KEY_VERSION_PREFIX + "|" + provider + "|" + baseUrl + "|" + keyVersion;
        return material.getBytes(StandardCharsets.UTF_8);
    }

    private SecretKeySpec resolveMasterKey() {
        SecretKeySpec key = resolveMasterKeyOrNull();
        if (key == null) {
            throw new BusinessException(500,
                    "AI_CONFIG_MASTER_KEY 未配置或格式不正确（需 Base64 的 32 字节），已拒绝后台渠道密钥操作");
        }
        return key;
    }

    private SecretKeySpec resolveMasterKeyOrNull() {
        String raw = properties.getMasterKey();
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(raw.trim());
            if (decoded.length == 32) {
                return new SecretKeySpec(decoded, "AES");
            }
            return derive(raw);
        } catch (IllegalArgumentException ex) {
            // 运维直接放了口令而不是 Base64(32 字节)：派生为 256 位密钥，避免把短口令当 AES 密钥用
            return derive(raw);
        } catch (Exception ex) {
            log.error("AI_CONFIG_MASTER_KEY 解析失败，后台渠道密钥操作将不可用。errorClass={}", ex.getClass().getName());
            return null;
        }
    }

    private SecretKeySpec derive(String raw) {
        try {
            byte[] derived = MessageDigest.getInstance("SHA-256")
                    .digest(raw.trim().getBytes(StandardCharsets.UTF_8));
            log.warn("AI_CONFIG_MASTER_KEY 不是 Base64 的 32 字节，已按 SHA-256 派生；建议改为 Base64(32 字节)");
            return new SecretKeySpec(derived, "AES");
        } catch (Exception ex) {
            log.error("AI_CONFIG_MASTER_KEY 派生失败。errorClass={}", ex.getClass().getName());
            return null;
        }
    }
}
