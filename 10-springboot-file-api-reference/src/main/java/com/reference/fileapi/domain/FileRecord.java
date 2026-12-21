package com.reference.fileapi.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.*;

/**
 * One stored version of a file. The first version is the "file" (parentId == null, its id is the file id);
 * later versions point to it with parentId and have version 2, 3, …
 */
@Entity
@Table(name = "file_metadata")
public class FileRecord {

    @Id
    private UUID id;

    @Column(name = "original_filename", nullable = false, length = 500)
    private String originalFilename;

    @Column(name = "stored_filename", nullable = false, length = 500)
    private String storedFilename;

    @Column(name = "content_type", nullable = false)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "storage_provider", nullable = false, length = 50)
    private String storageProvider;

    @Column(name = "storage_path", nullable = false, columnDefinition = "text")
    private String storagePath;

    @Column(name = "thumbnail_path", columnDefinition = "text")
    private String thumbnailPath;

    @Column(name = "checksum_sha256", nullable = false, length = 64)
    private String checksumSha256;

    @Column(nullable = false)
    private int version;

    @Column(name = "parent_id")
    private UUID parentId;

    @Column(name = "uploaded_by", nullable = false)
    private String uploadedBy;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, columnDefinition = "text[]")
    private List<String> tags = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, String> metadata = new HashMap<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected FileRecord() {}

    public FileRecord(UUID id, UUID parentId, int version, String originalFilename, String contentType, long sizeBytes,
                      String checksumSha256, String storageProvider, String storagePath, String uploadedBy, List<String> tags) {
        this.id = id;
        this.parentId = parentId;
        this.version = version;
        this.originalFilename = originalFilename;
        this.storedFilename = storagePath.substring(storagePath.lastIndexOf('/') + 1);
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.checksumSha256 = checksumSha256;
        this.storageProvider = storageProvider;
        this.storagePath = storagePath;
        this.uploadedBy = uploadedBy;
        this.tags = new ArrayList<>(tags == null ? List.of() : tags);
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    /** The id clients use for the file across versions. */
    public UUID fileId() { return parentId == null ? id : parentId; }

    public boolean isImage() { return contentType.startsWith("image/"); }

    public void setThumbnailPath(String path) { this.thumbnailPath = path; this.updatedAt = Instant.now(); }
    public void rename(String filename) { this.originalFilename = filename; this.updatedAt = Instant.now(); }
    public void retag(List<String> tags) { this.tags = new ArrayList<>(tags); this.updatedAt = Instant.now(); }
    public void replaceMetadata(Map<String, String> m) { this.metadata = new HashMap<>(m); this.updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public String getOriginalFilename() { return originalFilename; }
    public String getContentType() { return contentType; }
    public long getSizeBytes() { return sizeBytes; }
    public String getStorageProvider() { return storageProvider; }
    public String getStoragePath() { return storagePath; }
    public String getThumbnailPath() { return thumbnailPath; }
    public String getChecksumSha256() { return checksumSha256; }
    public int getVersion() { return version; }
    public UUID getParentId() { return parentId; }
    public String getUploadedBy() { return uploadedBy; }
    public List<String> getTags() { return tags; }
    public Map<String, String> getMetadata() { return metadata; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
