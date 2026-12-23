package com.interviewmaster.backend.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.interviewmaster.backend.exception.BusinessException;
import java.util.Base64;
import org.junit.jupiter.api.Test;

/** 渠道密钥加解密：AES-256-GCM、随机 nonce、AAD 绑定渠道身份 */
class AiSecretCipherTest {

    private static AiConfigProperties props(String masterKey) {
        AiConfigProperties properties = new AiConfigProperties();
        properties.setMasterKey(masterKey);
        return properties;
    }

    private static String validMasterKey() {
        byte[] key = new byte[32];
        for (int i = 0; i < key.length; i++) {
            key[i] = (byte) (i + 1);
        }
        return Base64.getEncoder().encodeToString(key);
    }

    @Test
    void encrypt_then_decrypt_roundtrip_without_plaintext_in_record() {
        AiSecretCipher cipher = new AiSecretCipher(props(validMasterKey()));
        AiSecretCipher.EncryptedSecret secret = cipher.encrypt("sk-synthetic-1234", "deepseek",
                "https://api.deepseek.com", 1);

        assertNotEquals("sk-synthetic-1234", secret.getCiphertext());
        assertFalse(secret.getCiphertext().contains("synthetic"));
        assertEquals("****1234", secret.getKeyHint());
        assertEquals("sk-synthetic-1234", cipher.decrypt(secret.getCiphertext(), secret.getNonce(),
                "deepseek", "https://api.deepseek.com", 1));
    }

    @Test
    void nonce_is_random_per_encryption() {
        AiSecretCipher cipher = new AiSecretCipher(props(validMasterKey()));
        AiSecretCipher.EncryptedSecret first = cipher.encrypt("sk-same-key", "deepseek",
                "https://api.deepseek.com", 1);
        AiSecretCipher.EncryptedSecret second = cipher.encrypt("sk-same-key", "deepseek",
                "https://api.deepseek.com", 1);
        assertNotEquals(first.getNonce(), second.getNonce());
        assertNotEquals(first.getCiphertext(), second.getCiphertext());
    }

    @Test
    void decrypt_fails_when_aad_changes() {
        AiSecretCipher cipher = new AiSecretCipher(props(validMasterKey()));
        AiSecretCipher.EncryptedSecret secret = cipher.encrypt("sk-synthetic-1234", "deepseek",
                "https://api.deepseek.com", 1);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> cipher.decrypt(secret.getCiphertext(), secret.getNonce(), "deepseek",
                        "https://evil.example.com", 1));
        assertEquals(500, ex.getCode());
    }

    @Test
    void missing_master_key_blocks_channel_key_operations() {
        AiSecretCipher cipher = new AiSecretCipher(props(""));
        assertFalse(cipher.isMasterKeyConfigured());
        BusinessException ex = assertThrows(BusinessException.class,
                () -> cipher.encrypt("sk-synthetic-1234", "deepseek", "https://api.deepseek.com", 1));
        assertTrue(ex.getMessage().contains("AI_CONFIG_MASTER_KEY"));
    }

    @Test
    void short_master_key_is_derived_but_still_usable() {
        AiSecretCipher cipher = new AiSecretCipher(props("dev-only-short-passphrase"));
        AiSecretCipher.EncryptedSecret secret = cipher.encrypt("sk-synthetic-1234", "deepseek",
                "https://api.deepseek.com", 1);
        assertEquals("sk-synthetic-1234", cipher.decrypt(secret.getCiphertext(), secret.getNonce(),
                "deepseek", "https://api.deepseek.com", 1));
    }
}
