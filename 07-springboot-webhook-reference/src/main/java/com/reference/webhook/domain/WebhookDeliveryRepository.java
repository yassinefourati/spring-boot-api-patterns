package com.reference.webhook.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, UUID>, JpaSpecificationExecutor<WebhookDelivery> {

    Page<WebhookDelivery> findByEventId(UUID eventId, Pageable pageable);

    @Query("select d.status, count(d) from WebhookDelivery d group by d.status")
    List<Object[]> countByStatus();
}
