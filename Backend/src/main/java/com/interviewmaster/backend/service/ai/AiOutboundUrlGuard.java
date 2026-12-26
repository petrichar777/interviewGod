package com.interviewmaster.backend.service.ai;

import com.interviewmaster.backend.exception.BusinessException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 出站地址校验（SSRF 防护）。
 *
 * <p>约束（对后台配置的渠道生效，legacy 环境配置不走这里）：</p>
 * <ul>
 *   <li>必须 HTTPS，禁止 userinfo / query / fragment，路径不允许 .. 穿越；</li>
 *   <li>禁止 IP 字面量主机与 localhost，必须是域名；</li>
 *   <li>官方渠道域名必须在预设可信域名白名单内；自定义渠道域名必须由运维通过
 *       {@code ai.config.custom-domain-allowlist} 显式授权，避免借官方可信域名
 *       绕过套餐/计费限制；</li>
 *   <li>解析出的全部 A/AAAA 记录都必须公网可路由，任一条命中回环/内网/链路本地/
 *       保留/组播地址立即拒绝（防只解析其中一个地址绕过）；</li>
 *   <li>{@link #resolveAllowed(String)} 同时返回本次校验通过的具体地址，
 *       传输层连接时固定使用该地址，避免校验后 DNS 变化导致的 rebinding。</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiOutboundUrlGuard {

    private final AiConfigProperties properties;

    /** 本次校验通过的目标：连接必须固定使用该地址，Host/SNI 仍为原域名 */
    public record PinnedTarget(String host, InetAddress address, int port) {
    }

    /** 校验渠道 Base URL，不合法直接抛 400，避免把 Key 发到错误目标 */
    public String assertAllowed(String baseUrl) {
        return resolveAllowed(baseUrl).host();
    }

    /** 校验自定义渠道域名：只接受运维显式授权的自定义域名，不接受官方内置域名 */
    public String assertCustomAllowed(String baseUrl) {
        URI uri = parseUri(baseUrl);
        String host = hostOf(uri);
        Set<String> custom = customAllowlist();
        if (!isAllowedHost(host, custom)) {
            throw new BusinessException(400,
                    "自定义渠道域名未在 ai.config.custom-domain-allowlist 中授权：" + host);
        }
        resolvePublicAddresses(host);
        return host;
    }

    /**
     * 校验并返回固定连接目标：先校验域名白名单，再解析全部地址并验证均公网，
     * 返回首个已验证地址供传输层锁定连接。
     */
    public PinnedTarget resolveAllowed(String baseUrl) {
        URI uri = parseUri(baseUrl);
        String host = hostOf(uri);
        Set<String> allowlist = allowlist();
        if (!isAllowedHost(host, allowlist)) {
            throw new BusinessException(400,
                    "渠道域名不在出站白名单：" + host + "。自定义渠道需由运维加入 ai.config.custom-domain-allowlist");
        }
        List<InetAddress> addresses = resolvePublicAddresses(host);
        int port = uri.getPort() > 0 ? uri.getPort() : 443;
        return new PinnedTarget(host, addresses.get(0), port);
    }

    /** 只做结构校验，不解析 DNS（用于展示/保存前的快速失败） */
    public String normalize(String baseUrl) {
        return hostOf(parseUri(baseUrl));
    }

    URI parseUri(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new BusinessException(400, "渠道 Base URL 不能为空");
        }
        URI uri;
        try {
            uri = URI.create(baseUrl.trim());
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(400, "渠道 Base URL 格式不正确");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new BusinessException(400, "渠道 Base URL 必须使用 HTTPS");
        }
        if (uri.getUserInfo() != null) {
            throw new BusinessException(400, "渠道 Base URL 不允许包含用户信息");
        }
        if (uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new BusinessException(400, "渠道 Base URL 不允许包含查询串或片段");
        }
        String path = uri.getPath();
        if (path != null && (path.contains("..") || path.contains("//") || path.contains("\\"))) {
            throw new BusinessException(400, "渠道 Base URL 路径不合法");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new BusinessException(400, "渠道 Base URL 缺少主机名");
        }
        host = host.toLowerCase(Locale.ROOT);
        if (isIpLiteral(host)) {
            throw new BusinessException(400, "渠道 Base URL 不允许直接使用 IP 地址，请填写域名");
        }
        if (host.equals("localhost") || host.endsWith(".localhost")) {
            throw new BusinessException(400, "渠道 Base URL 不允许指向本机");
        }
        return uri;
    }

    String hostOf(URI uri) {
        return uri.getHost().toLowerCase(Locale.ROOT);
    }

    /** 解析并校验全部地址记录；任一条非公网即拒绝 */
    List<InetAddress> resolvePublicAddresses(String host) {
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException ex) {
            throw new BusinessException(400, "渠道域名无法解析：" + host);
        }
        if (addresses.length == 0) {
            throw new BusinessException(400, "渠道域名无法解析：" + host);
        }
        List<InetAddress> publicAddresses = new ArrayList<>(addresses.length);
        for (InetAddress address : addresses) {
            if (!isPublicAddress(address)) {
                // 只记录主机与地址类别，避免把解析结果写进日志造成信息泄露
                log.warn("拒绝非公网出站地址。host={}, addressClass={}", host,
                        address instanceof Inet4Address ? "IPv4" : "IPv6");
                throw new BusinessException(400, "渠道域名解析到非公网地址，已拒绝：" + host);
            }
            publicAddresses.add(address);
        }
        return publicAddresses;
    }

    /** 兼容测试直接调用：解析校验全部地址 */
    void checkResolvedAddresses(String host) {
        resolvePublicAddresses(host);
    }

    Set<String> allowlist() {
        Set<String> allowed = new LinkedHashSet<>(AiProviderPresetCatalog.officialTrustedHosts());
        allowed.addAll(customAllowlist());
        return allowed;
    }

    Set<String> customAllowlist() {
        Set<String> custom = new LinkedHashSet<>();
        if (properties.getCustomDomainAllowlist() != null) {
            for (String entry : properties.getCustomDomainAllowlist()) {
                String normalized = normalizeAllowlistEntry(entry);
                if (normalized != null) {
                    custom.add(normalized);
                }
            }
        }
        return custom;
    }

    private String normalizeAllowlistEntry(String entry) {
        if (entry == null || entry.isBlank()) {
            return null;
        }
        String normalized = entry.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("https://")) {
            try {
                normalized = URI.create(normalized).getHost();
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        if (normalized == null || normalized.isBlank()) {
            return null;
        }
        return normalized.toLowerCase(Locale.ROOT);
    }

    boolean isAllowedHost(String host, Set<String> allowlist) {
        for (String allowed : allowlist) {
            if (host.equals(allowed) || host.endsWith("." + allowed)) {
                return true;
            }
        }
        return false;
    }

    static boolean isIpLiteral(String host) {
        if (host.indexOf(':') >= 0) {
            return true;
        }
        return host.matches("\\d{1,3}(\\.\\d{1,3}){3}");
    }

    /**
     * 公网可路由判定：回环、任意本地、链路本地（含云元数据 169.254.169.254）、
     * 私有网段、CGNAT、组播、保留段一律视为非公网。
     */
    static boolean isPublicAddress(InetAddress address) {
        if (address == null || address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return false;
        }
        byte[] raw = address.getAddress();
        if (address instanceof Inet4Address && raw.length == 4) {
            int first = raw[0] & 0xFF;
            int second = raw[1] & 0xFF;
            if (first == 0 || first == 10 || first == 127) {
                return false;
            }
            if (first == 172 && second >= 16 && second <= 31) {
                return false;
            }
            if (first == 192 && second == 168) {
                return false;
            }
            if (first == 169 && second == 254) {
                return false;
            }
            if (first == 100 && second >= 64 && second <= 127) {
                return false; // CGNAT 100.64.0.0/10
            }
            if (first >= 224) {
                return false; // 组播与保留
            }
            return true;
        }
        if (address instanceof Inet6Address && raw.length == 16) {
            int firstByte = raw[0] & 0xFF;
            if ((firstByte & 0xFE) == 0xFC) {
                return false; // ULA fc00::/7
            }
            boolean allZeroPrefix = true;
            for (int i = 0; i < 10; i++) {
                if (raw[i] != 0) {
                    allZeroPrefix = false;
                    break;
                }
            }
            // IPv4-mapped ::ffff:a.b.c.d 交给 IPv4 规则判断
            if (allZeroPrefix && (raw[10] & 0xFF) == 0xFF && (raw[11] & 0xFF) == 0xFF) {
                byte[] v4 = new byte[]{raw[12], raw[13], raw[14], raw[15]};
                try {
                    return isPublicAddress(InetAddress.getByAddress(v4));
                } catch (UnknownHostException ex) {
                    return false;
                }
            }
            // 其余全局单播地址视为公网（回环/链路本地/任意地址已在上方统一拒绝）
            return true;
        }
        return false;
    }
}
