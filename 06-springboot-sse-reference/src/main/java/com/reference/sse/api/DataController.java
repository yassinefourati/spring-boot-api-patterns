package com.reference.sse.api;

import com.reference.sse.application.AuditService;
import com.reference.sse.application.MetricsPublisher;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Request/response companions to the streams: current values and history. */
@RestController
@RequestMapping("/api/v1")
@Validated
@Tag(name = "History")
public class DataController {

    private final MetricsPublisher metrics;
    private final AuditService audit;

    public DataController(MetricsPublisher metrics, AuditService audit) {
        this.metrics = metrics;
        this.audit = audit;
    }

    @GetMapping("/metrics/current")
    @Operation(summary = "Same payload as one 'metrics' stream event")
    public Map<String, Object> current() { return metrics.snapshot(); }

    @GetMapping("/metrics/history")
    @Operation(summary = "Persisted samples: name = heapUsedMb | processCpuPercent | threads | sseConnections")
    public List<Map<String, Object>> history(@RequestParam String name,
                                             @RequestParam(defaultValue = "60") int minutes) {
        return metrics.history(name, minutes);
    }

    @GetMapping("/audit")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Search the audit log (newest first) — ADMIN")
    public Page<Map<String, Object>> audit(@RequestParam(required = false) String actor,
                                           @RequestParam(required = false) String action,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                           @RequestParam(defaultValue = "0") @Min(0) int page,
                                           @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return audit.search(actor, action, from, to, page, size);
    }
}
