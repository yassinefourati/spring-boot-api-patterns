package com.reference.kafka.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface ProcessedEventRepository extends JpaRepository<ProcessedEvent, ProcessedEvent.Key> {

    /**
     * Claims an event inside the caller's transaction. Returns 1 for the first caller and 0 for a duplicate.
     * A concurrent claim waits until the first transaction ends: 0 if it committed, 1 if it rolled back.
     * Do not replace this with existsById() + save(): save() turns into an UPDATE when the other consumer
     * has just committed, and both would do the work.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
        INSERT INTO processed_events (consumer_group, event_id, processed_at) VALUES (:consumerGroup, :eventId, now())
        ON CONFLICT DO NOTHING""")
    int claim(@Param("consumerGroup") String consumerGroup, @Param("eventId") UUID eventId);
}
