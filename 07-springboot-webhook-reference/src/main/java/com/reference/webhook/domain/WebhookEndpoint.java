package com.reference.webhook.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A subscriber URL that receives signed HTTP POSTs for the event types it subscribed to ("*" = all). */
@Entity
@Table(name = "webhook_endpoints")
public class WebhookEndpoint {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, columnDefinition = "text")
    private String url;

    @Column(nullable = false, length = 500)
    private String secret;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, columnDefinition = "text[]")
    private List<String> events;

    @Column(nullable = false)
    private boolean active = true;

    @Column(columnDefinition = "text")
    private String description;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected WebhookEndpoint() {}

    public WebhookEndpoint(String name, String url, String secret, List<String> events, String description) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.url = url;
        this.secret = secret;
        this.events = List.copyOf(events);
        this.description = description;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    public boolean subscribedTo(String eventType) { return events.contains("*") || events.contains(eventType); }

    public void rename(String name) { this.name = name; touch(); }
    public void changeUrl(String url) { this.url = url; touch(); }
    public void changeEvents(List<String> events) { this.events = List.copyOf(events); touch(); }
    public void describe(String description) { this.description = description; touch(); }
    public void activate() { this.active = true; touch(); }
    public void deactivate() { this.active = false; touch(); }
    public void rotateSecret(String secret) { this.secret = secret; touch(); }

    private void touch() { this.updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public String getUrl() { return url; }
    public String getSecret() { return secret; }
    public List<String> getEvents() { return events; }
    public boolean isActive() { return active; }
    public String getDescription() { return description; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
