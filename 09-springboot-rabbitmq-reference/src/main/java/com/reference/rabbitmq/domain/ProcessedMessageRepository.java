package com.reference.rabbitmq.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProcessedMessageRepository extends JpaRepository<ProcessedMessage, ProcessedMessage.Key> {

    /**
     * Claims a message inside the caller's transaction. Returns 1 for the first caller and 0 for a duplicate.
     * A concurrent claim waits until the first transaction ends: 0 if it committed, 1 if it rolled back.
     * Do not replace this with existsById() + save(): save() turns into an UPDATE when the other consumer
     * has just committed, and both would do the work.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
        INSERT INTO processed_messages (queue_name, message_id, processed_at) VALUES (:queue, :messageId, now())
        ON CONFLICT DO NOTHING""")
    int claim(@Param("queue") String queue, @Param("messageId") String messageId);
}
