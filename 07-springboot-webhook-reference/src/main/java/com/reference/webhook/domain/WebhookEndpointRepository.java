package com.reference.webhook.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface WebhookEndpointRepository extends JpaRepository<WebhookEndpoint, UUID> {

    /** Native: JPQL cannot test membership in a PostgreSQL array. Uses the GIN index on events. */
    @Query(value = "SELECT * FROM webhook_endpoints WHERE active AND events && ARRAY[:eventType, '*']::text[]",
           nativeQuery = true)
    List<WebhookEndpoint> findActiveSubscribers(@Param("eventType") String eventType);

    List<WebhookEndpoint> findAllByOrderByCreatedAtDesc();
}
