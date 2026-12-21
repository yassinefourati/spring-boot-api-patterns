package com.reference.sse.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface SystemMetricRepository extends JpaRepository<SystemMetric, UUID> {

    List<SystemMetric> findByNameAndRecordedAtAfterOrderByRecordedAtAsc(String name, Instant after);

    @Modifying
    @Query("delete from SystemMetric m where m.recordedAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
