package com.reference.sse.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "system_metrics")
public class SystemMetric {

    @Id
    private UUID id;

    @Column(name = "metric_name", nullable = false, length = 100)
    private String name;

    @Column(name = "metric_value", nullable = false, precision = 19, scale = 4)
    private BigDecimal value;

    @Column(length = 50)
    private String unit;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    protected SystemMetric() {}

    public SystemMetric(String name, double value, String unit, Instant recordedAt) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.value = BigDecimal.valueOf(value);
        this.unit = unit;
        this.recordedAt = recordedAt;
    }

    public String getName() { return name; }
    public BigDecimal getValue() { return value; }
    public String getUnit() { return unit; }
    public Instant getRecordedAt() { return recordedAt; }
}
