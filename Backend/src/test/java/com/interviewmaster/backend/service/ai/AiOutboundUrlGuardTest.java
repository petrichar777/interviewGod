package com.interviewmaster.backend.service.ai;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.interviewmaster.backend.exception.BusinessException;
import java.net.InetAddress;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 出站地址校验：HTTPS/无 userinfo/无 query/非 IP 字面量/白名单/公网地址 */
class AiOutboundUrlGuardTest {

    private static AiConfigProperties props() {
        AiConfigProperties properties = new AiConfigProperties();
        properties.setCustomDomainAllowlist(List.of("gateway.example.com"));
        return properties;
    }

    @Test
    void rejects_non_https_and_dangerous_url_parts() {
        AiOutboundUrlGuard guard = new AiOutboundUrlGuard(props());
        assertThrows(BusinessException.class, () -> guard.normalize("http://api.deepseek.com"));
        assertThrows(BusinessException.class, () -> guard.normalize("https://user:pass@api.deepseek.com"));
        assertThrows(BusinessException.class, () -> guard.normalize("https://api.deepseek.com?x=1"));
        assertThrows(BusinessException.class, () -> guard.normalize("https://api.deepseek.com#frag"));
        assertThrows(BusinessException.class, () -> guard.normalize("https://127.0.0.1"));
        assertThrows(BusinessException.class, () -> guard.normalize("https://localhost:8443"));
        assertThrows(BusinessException.class, () -> guard.normalize("https://api.deepseek.com/../etc"));
        assertThrows(BusinessException.class, () -> guard.normalize(""));
    }

    @Test
    void accepts_official_and_configured_custom_domains_only() {
        AiOutboundUrlGuard guard = new AiOutboundUrlGuard(props());
        Set<String> allowlist = guard.allowlist();
        assertTrue(guard.isAllowedHost("api.deepseek.com", allowlist));
        assertTrue(guard.isAllowedHost("gateway.example.com", allowlist));
        assertFalse(guard.isAllowedHost("evil.example.com", allowlist));
        // 白名单之外的域名在解析 DNS 之前就被拒绝
        BusinessException ex = assertThrows(BusinessException.class,
                () -> guard.assertAllowed("https://evil.example.com"));
        assertTrue(ex.getMessage().contains("白名单"));
    }

    @Test
    void custom_channel_only_accepts_operator_allowlisted_domains() {
        AiOutboundUrlGuard guard = new AiOutboundUrlGuard(props());
        BusinessException ex = assertThrows(BusinessException.class,
                () -> guard.assertCustomAllowed("https://api.deepseek.com"));
        assertTrue(ex.getMessage().contains("custom-domain-allowlist"));
    }

    @Test
    void rejects_private_and_reserved_addresses() throws Exception {
        assertFalse(AiOutboundUrlGuard.isPublicAddress(InetAddress.getByName("127.0.0.1")));
        assertFalse(AiOutboundUrlGuard.isPublicAddress(InetAddress.getByName("10.1.2.3")));
        assertFalse(AiOutboundUrlGuard.isPublicAddress(InetAddress.getByName("172.16.5.4")));
        assertFalse(AiOutboundUrlGuard.isPublicAddress(InetAddress.getByName("192.168.1.1")));
        assertFalse(AiOutboundUrlGuard.isPublicAddress(InetAddress.getByName("169.254.169.254")));
        assertFalse(AiOutboundUrlGuard.isPublicAddress(InetAddress.getByName("100.64.0.1")));
        assertFalse(AiOutboundUrlGuard.isPublicAddress(InetAddress.getByName("0.0.0.0")));
        assertFalse(AiOutboundUrlGuard.isPublicAddress(InetAddress.getByName("::1")));
        assertFalse(AiOutboundUrlGuard.isPublicAddress(InetAddress.getByName("fc00::1")));
        assertFalse(AiOutboundUrlGuard.isPublicAddress(InetAddress.getByName("fe80::1")));
    }

    @Test
    void accepts_public_addresses() throws Exception {
        assertTrue(AiOutboundUrlGuard.isPublicAddress(InetAddress.getByName("8.8.8.8")));
        assertTrue(AiOutboundUrlGuard.isPublicAddress(InetAddress.getByName("2001:4860:4860::8888")));
    }
}
