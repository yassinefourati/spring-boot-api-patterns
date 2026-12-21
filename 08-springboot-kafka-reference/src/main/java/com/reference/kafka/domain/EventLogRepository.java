package com.reference.kafka.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface EventLogRepository extends JpaRepository<EventLogEntry, UUID> {
    Page<EventLogEntry> findAllByOrderByReceivedAtDesc(Pageable pageable);
    Page<EventLogEntry> findByTopicOrderByReceivedAtDesc(String topic, Pageable pageable);
    List<EventLogEntry> findByEventId(UUID eventId);
}
