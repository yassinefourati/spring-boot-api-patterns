package com.reference.rest.infrastructure.adapter.out.persistence.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "file_uploads")
@Getter @Setter
public class FileUploadEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(name = "original_name", nullable = false)
    private String originalName;
    @Column(name = "stored_name", nullable = false, unique = true)
    private String storedName;
    @Column(name = "content_type", length = 100)
    private String contentType;
    @Column(name = "file_size")
    private Long fileSize;
    @Column(name = "storage_path", length = 512)
    private String storagePath;
    @Column(name = "entity_type", length = 100)
    private String entityType;
    @Column(name = "entity_id")
    private UUID entityId;
    @Column(name = "uploaded_by")
    private UUID uploadedBy;
    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
