package com.reference.rabbitmq.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ParkedMessageRepository extends JpaRepository<ParkedMessage, UUID> {
    Page<ParkedMessage> findAllByOrderByReceivedAtDesc(Pageable pageable);
    Page<ParkedMessage> findByStatusOrderByReceivedAtDesc(ParkedMessage.Status status, Pageable pageable);
    List<ParkedMessage> findByStatus(ParkedMessage.Status status);
    long countByStatus(ParkedMessage.Status status);
}
