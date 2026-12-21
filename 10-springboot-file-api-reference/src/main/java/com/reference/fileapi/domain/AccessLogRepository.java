package com.reference.fileapi.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AccessLogRepository extends JpaRepository<AccessLogEntry, UUID> {
    Page<AccessLogEntry> findByFileIdOrderByAccessedAtDesc(UUID fileId, Pageable pageable);
}
