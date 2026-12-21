package com.reference.webhook.application;

import com.reference.webhook.domain.WebhookEndpoint;
import com.reference.webhook.domain.WebhookEndpointRepository;
import com.reference.webhook.infrastructure.security.SsrfProtectionValidator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Endpoint registrations. Secrets are generated server-side (never chosen by the caller) and
 * returned only on create and rotate; every other response shows a masked hint.
 */
@Service
public class EndpointService {

    public static final Pattern EVENT_TYPE = Pattern.compile("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final WebhookEndpointRepository endpoints;
    private final SsrfProtectionValidator ssrf;

    public EndpointService(WebhookEndpointRepository endpoints, SsrfProtectionValidator ssrf) {
        this.endpoints = endpoints;
        this.ssrf = ssrf;
    }

    @Transactional
    public Map<String, Object> create(String name, String url, List<String> events, String description) {
        ssrf.validate(url);
        WebhookEndpoint e = endpoints.save(new WebhookEndpoint(name.trim(), url, newSecret(), validEvents(events), description));
        Map<String, Object> view = view(e);
        view.put("secret", e.getSecret());   // shown once
        return view;
    }

    @Transactional
    public Map<String, Object> update(UUID id, String name, String url, List<String> events, String description, Boolean active) {
        WebhookEndpoint e = get(id);
        if (name != null) {
            if (name.isBlank()) throw new IllegalArgumentException("name must not be blank");
            e.rename(name.trim());
        }
        if (url != null) { ssrf.validate(url); e.changeUrl(url); }
        if (events != null) e.changeEvents(validEvents(events));
        if (description != null) e.describe(description);
        if (active != null) { if (active) e.activate(); else e.deactivate(); }
        return view(e);
    }

    @Transactional
    public Map<String, Object> rotateSecret(UUID id) {
        WebhookEndpoint e = get(id);
        e.rotateSecret(newSecret());
        Map<String, Object> view = view(e);
        view.put("secret", e.getSecret());
        return view;
    }

    @Transactional
    public void delete(UUID id) {
        endpoints.delete(get(id));   // deliveries + DLQ rows cascade
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list() {
        return endpoints.findAllByOrderByCreatedAtDesc().stream().map(EndpointService::view).toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> find(UUID id) { return view(get(id)); }

    @Transactional(readOnly = true)
    public WebhookEndpoint entity(UUID id) { return get(id); }

    WebhookEndpoint get(UUID id) {
        return endpoints.findById(id).orElseThrow(() -> new NoSuchElementException("Webhook endpoint not found: " + id));
    }

    private static List<String> validEvents(List<String> events) {
        if (events == null || events.isEmpty()) throw new IllegalArgumentException("events must contain at least one event type or \"*\"");
        for (String ev : events) {
            if (!"*".equals(ev) && (ev == null || !EVENT_TYPE.matcher(ev).matches()))
                throw new IllegalArgumentException("Invalid event type '" + ev + "' (expected e.g. order.completed or *)");
        }
        return events.stream().distinct().toList();
    }

    private static String newSecret() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return "whsec_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static Map<String, Object> view(WebhookEndpoint e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.getId());
        m.put("name", e.getName());
        m.put("url", e.getUrl());
        m.put("events", e.getEvents());
        m.put("active", e.isActive());
        m.put("description", e.getDescription());
        m.put("secretHint", e.getSecret().substring(0, Math.min(10, e.getSecret().length())) + "…");
        m.put("createdAt", e.getCreatedAt());
        m.put("updatedAt", e.getUpdatedAt());
        return m;
    }
}
