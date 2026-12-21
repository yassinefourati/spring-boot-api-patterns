package com.reference.rabbitmq.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface MessageLogRepository extends JpaRepository<MessageLog, UUID> {
    Page<MessageLog> findAllByOrderByReceivedAtDesc(Pageable pageable);
    Page<MessageLog> findByQueueNameOrderByReceivedAtDesc(String queueName, Pageable pageable);
    long countByQueueNameAndMessageIdAndStatus(String queueName, String messageId, MessageLog.Status status);
}
