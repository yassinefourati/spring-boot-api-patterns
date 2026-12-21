package com.reference.webhook.infrastructure.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.*;
import java.util.Locale;
import java.util.Set;

/**
 * SSRF protection for outgoing webhook URLs. Called when an endpoint is registered/updated
 * AND right before every delivery attempt (DNS can change between the two — "DNS rebinding").
 *
 * Always blocked: non-http(s) schemes, credentials in the URL, cloud metadata addresses,
 *                 unspecified (0.0.0.0 / ::) and multicast addresses.
 * Blocked unless app.webhooks.allow-private-targets=true (local dev/tests only):
 *                 loopback, RFC 1918 private, link-local, CGNAT 100.64/10, IPv6 ULA fc00::/7.
 * Redirects are never followed by the delivery client, so a public URL cannot bounce to a private one.
 */
@Component
public class SsrfProtectionValidator {

    private static final Logger log = LoggerFactory.getLogger(SsrfProtectionValidator.class);

    private static final Set<String> METADATA_HOSTS = Set.of(
        "169.254.169.254", "169.254.170.2", "fd00:ec2::254", "metadata.google.internal", "metadata");

    private final boolean allowPrivate;

    public SsrfProtectionValidator(@Value("${app.webhooks.allow-private-targets:false}") boolean allowPrivate) {
        this.allowPrivate = allowPrivate;
        if (allowPrivate) log.warn("app.webhooks.allow-private-targets=true — webhooks may target private networks. Never enable this in production.");
    }

    /** @throws IllegalArgumentException with a client-safe message when the URL is not allowed */
    public void validate(String urlString) {
        URI uri;
        try {
            uri = new URI(urlString);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid webhook URL");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https"))
            throw new IllegalArgumentException("Webhook URL must use http or https");
        if (uri.getRawUserInfo() != null)
            throw new IllegalArgumentException("Webhook URL must not contain credentials");
        String host = uri.getHost();
        if (host == null || host.isBlank())
            throw new IllegalArgumentException("Webhook URL must have a host");
        host = host.toLowerCase(Locale.ROOT).replaceAll("^\\[|]$", "");
        if (METADATA_HOSTS.contains(host)) {
            log.warn("SSRF blocked: metadata host {}", host);
            throw new IllegalArgumentException("Webhook URL host is not allowed");
        }

        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("Webhook URL host cannot be resolved");
        }
        for (InetAddress address : addresses) check(host, address);
    }

    private void check(String host, InetAddress address) {
        if (METADATA_HOSTS.contains(address.getHostAddress()) || address.isAnyLocalAddress() || address.isMulticastAddress()) {
            log.warn("SSRF blocked: {} resolved to {}", host, address.getHostAddress());
            throw new IllegalArgumentException("Webhook URL resolves to a reserved address");
        }
        if (allowPrivate) return;
        if (address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()
            || isCgnat(address) || isUniqueLocalV6(address)) {
            log.warn("SSRF blocked: {} resolved to private address {}", host, address.getHostAddress());
            throw new IllegalArgumentException("Webhook URL resolves to a private or reserved address");
        }
    }

    private static boolean isCgnat(InetAddress a) {
        byte[] b = a.getAddress();
        return b.length == 4 && (b[0] & 0xff) == 100 && (b[1] & 0xc0) == 64;
    }

    private static boolean isUniqueLocalV6(InetAddress a) {
        byte[] b = a.getAddress();
        return a instanceof Inet6Address && (b[0] & 0xfe) == 0xfc;
    }
}
