package com.reference.fileapi.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "file_access_log")
public class AccessLogEntry {

    @Id
    private UUID id;

    @Column(name = "file_id", nullable = false)
    private UUID fileId;

    @Column(nullable = false, length = 50)
    private String action;

    private String actor;

    @Column(name = "ip_address", length = 50)
    private String ipAddress;

    @Column(name = "user_agent", columnDefinition = "text")
    private String userAgent;

    @Column(name = "accessed_at", nullable = false)
    private Instant accessedAt;

    protected AccessLogEntry() {}

    public AccessLogEntry(UUID fileId, String action, String actor, String ip, String userAgent) {
        this.id = UUID.randomUUID();
        this.fileId = fileId;
        this.action = action;
        this.actor = actor;
        this.ipAddress = ip;
        this.userAgent = userAgent == null ? null : userAgent.substring(0, Math.min(userAgent.length(), 500));
        this.accessedAt = Instant.now();
    }

    public UUID getFileId() { return fileId; }
    public String getAction() { return action; }
    public String getActor() { return actor; }
    public String getIpAddress() { return ipAddress; }
    public Instant getAccessedAt() { return accessedAt; }
}
