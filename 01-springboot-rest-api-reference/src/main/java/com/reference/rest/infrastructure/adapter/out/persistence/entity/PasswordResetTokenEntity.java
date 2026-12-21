package com.reference.rest.infrastructure.adapter.out.persistence.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "password_reset_tokens")
public class PasswordResetTokenEntity {

    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private UserEntity user;

    @Column(nullable = false, unique = true)
    private String token;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(nullable = false)
    private boolean used = false;

    @Column(name = "ip_address", length = 50)
    private String ipAddress;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    public boolean isExpired() { return Instant.now().isAfter(expiresAt); }
    public boolean isValid()   { return !used && !isExpired(); }

    public UUID getId() { return id; }
    public UserEntity getUser() { return user; }      public void setUser(UserEntity u) { this.user = u; }
    public String getToken() { return token; }        public void setToken(String t) { this.token = t; }
    public Instant getExpiresAt() { return expiresAt; } public void setExpiresAt(Instant t) { this.expiresAt = t; }
    public boolean isUsed() { return used; }          public void setUsed(boolean u) { this.used = u; }
    public String getIpAddress() { return ipAddress; } public void setIpAddress(String ip) { this.ipAddress = ip; }
    public Instant getCreatedAt() { return createdAt; }
}
