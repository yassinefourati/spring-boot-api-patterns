package com.reference.webhook.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface IncomingEventRepository extends JpaRepository<IncomingEvent, UUID> {
    Optional<IncomingEvent> findBySourceAndExternalId(String source, String externalId);
    Page<IncomingEvent> findAllByOrderByReceivedAtDesc(Pageable pageable);
    Page<IncomingEvent> findBySourceOrderByReceivedAtDesc(String source, Pageable pageable);
}
