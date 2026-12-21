package com.reference.kafka.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<OutboxEvent, UUID> {

    /** Locks the oldest pending rows; other instances skip them instead of waiting (safe to scale out). */
    @Query(value = """
        SELECT * FROM outbox_events
        WHERE status = 'PENDING'
        ORDER BY created_at
        LIMIT :limit
        FOR UPDATE SKIP LOCKED""", nativeQuery = true)
    List<OutboxEvent> lockPending(@Param("limit") int limit);

    long countByStatus(OutboxEvent.Status status);

    Page<OutboxEvent> findByStatusOrderByCreatedAtDesc(OutboxEvent.Status status, Pageable pageable);

    Page<OutboxEvent> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @Modifying
    @Query("delete from OutboxEvent o where o.status = com.reference.kafka.domain.OutboxEvent.Status.PUBLISHED and o.publishedAt < :cutoff")
    int purgePublishedBefore(@Param("cutoff") Instant cutoff);
}
