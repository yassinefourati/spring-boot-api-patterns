package com.reference.fileapi.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PendingUploadRepository extends JpaRepository<PendingUpload, UUID> {
    List<PendingUpload> findByExpiresAtBefore(Instant cutoff);
}
