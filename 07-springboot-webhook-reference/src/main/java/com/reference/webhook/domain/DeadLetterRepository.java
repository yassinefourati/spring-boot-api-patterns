package com.reference.webhook.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface DeadLetterRepository extends JpaRepository<DeadLetter, UUID> {
    Page<DeadLetter> findAllByOrderByFailedAtDesc(Pageable pageable);
    Page<DeadLetter> findByEndpointIdOrderByFailedAtDesc(UUID endpointId, Pageable pageable);
    List<DeadLetter> findByEndpointId(UUID endpointId);
}
