package com.reference.fileapi.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A presigned direct upload that has been handed out but not yet completed. */
@Entity
@Table(name = "pending_uploads")
public class PendingUpload {

    @Id
    private UUID id;

    @Column(name = "storage_path", nullable = false, columnDefinition = "text")
    private String storagePath;

    @Column(name = "original_filename", nullable = false)
    private String originalFilename;

    @Column(name = "declared_type")
    private String declaredType;

    @Column(name = "declared_size", nullable = false)
    private long declaredSize;

    @Column(name = "parent_id")
    private UUID parentId;

    @Column(name = "requested_by", nullable = false)
    private String requestedBy;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, columnDefinition = "text[]")
    private List<String> tags = new ArrayList<>();

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected PendingUpload() {}

    public PendingUpload(UUID id, String storagePath, String filename, String declaredType, long declaredSize,
                         UUID parentId, String requestedBy, List<String> tags, Instant expiresAt) {
        this.id = id;
        this.storagePath = storagePath;
        this.originalFilename = filename;
        this.declaredType = declaredType;
        this.declaredSize = declaredSize;
        this.parentId = parentId;
        this.requestedBy = requestedBy;
        this.tags = new ArrayList<>(tags == null ? List.of() : tags);
        this.expiresAt = expiresAt;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getStoragePath() { return storagePath; }
    public String getOriginalFilename() { return originalFilename; }
    public String getDeclaredType() { return declaredType; }
    public long getDeclaredSize() { return declaredSize; }
    public UUID getParentId() { return parentId; }
    public String getRequestedBy() { return requestedBy; }
    public List<String> getTags() { return tags; }
    public Instant getExpiresAt() { return expiresAt; }
}
