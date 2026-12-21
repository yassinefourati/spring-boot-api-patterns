package com.reference.kafka.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface DeadLetterEventRepository extends JpaRepository<DeadLetterEvent, UUID> {
    boolean existsByDltTopicAndDltPartitionAndDltOffset(String topic, int partition, long offset);
    Page<DeadLetterEvent> findByStatusOrderByReceivedAtDesc(DeadLetterEvent.Status status, Pageable pageable);
    Page<DeadLetterEvent> findAllByOrderByReceivedAtDesc(Pageable pageable);
    List<DeadLetterEvent> findByStatusAndOriginalTopic(DeadLetterEvent.Status status, String originalTopic);
    List<DeadLetterEvent> findByStatus(DeadLetterEvent.Status status);
    long countByStatus(DeadLetterEvent.Status status);

    @Query("select d.originalTopic, d.status, count(d) from DeadLetterEvent d group by d.originalTopic, d.status")
    List<Object[]> stats();
}
