package com.reference.sse.application;

import com.reference.sse.domain.SystemMetric;
import com.reference.sse.domain.SystemMetricRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.OperatingSystemMXBean;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Samples JVM metrics. Pushes a "metrics" event to the METRICS channel on every tick
 * (only while someone is listening), persists a sample to system_metrics at a slower
 * rate for history charts, and purges samples past the retention window.
 */
@Service
public class MetricsPublisher {

    public static final Set<String> PERSISTED = Set.of("heapUsedMb", "processCpuPercent", "threads", "sseConnections");

    private final SseHub hub;
    private final SystemMetricRepository repository;
    private final long retentionHours;
    private final MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
    private final OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();

    public MetricsPublisher(SseHub hub, SystemMetricRepository repository,
                            @Value("${app.sse.metrics-retention-hours:24}") long retentionHours) {
        this.hub = hub;
        this.repository = repository;
        this.retentionHours = retentionHours;
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("timestamp", Instant.now());
        m.put("heapUsedMb", memory.getHeapMemoryUsage().getUsed() / 1_048_576);
        long max = memory.getHeapMemoryUsage().getMax();
        m.put("heapMaxMb", max < 0 ? memory.getHeapMemoryUsage().getCommitted() / 1_048_576 : max / 1_048_576);
        m.put("nonHeapUsedMb", memory.getNonHeapMemoryUsage().getUsed() / 1_048_576);
        m.put("processCpuPercent", round(processCpu() * 100));
        m.put("systemLoadAverage", round(os.getSystemLoadAverage()));
        m.put("availableProcessors", os.getAvailableProcessors());
        m.put("threads", ManagementFactory.getThreadMXBean().getThreadCount());
        m.put("uptimeSeconds", ManagementFactory.getRuntimeMXBean().getUptime() / 1000);
        m.put("sseConnections", hub.stats().get("total"));
        return m;
    }

    @Scheduled(fixedRateString = "${app.sse.metrics-interval-ms:5000}")
    public void push() {
        if (hub.hasSubscribers(Channel.METRICS)) hub.publish(Channel.METRICS, "metrics", snapshot(), null);
    }

    @Scheduled(fixedRateString = "${app.sse.metrics-persist-interval-ms:30000}", initialDelay = 10_000)
    @Transactional
    public void persist() {
        Map<String, Object> s = snapshot();
        Instant now = Instant.now();
        PERSISTED.forEach(name -> repository.save(new SystemMetric(name, ((Number) s.get(name)).doubleValue(), unit(name), now)));
    }

    @Scheduled(cron = "0 15 * * * *")
    @Transactional
    public void purge() {
        repository.deleteOlderThan(Instant.now().minus(Duration.ofHours(retentionHours)));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> history(String name, int minutes) {
        if (!PERSISTED.contains(name)) throw new IllegalArgumentException("name must be one of " + PERSISTED);
        if (minutes < 1 || minutes > retentionHours * 60) throw new IllegalArgumentException("minutes must be 1.." + retentionHours * 60);
        return repository.findByNameAndRecordedAtAfterOrderByRecordedAtAsc(name, Instant.now().minus(Duration.ofMinutes(minutes)))
            .stream().map(m -> Map.<String, Object>of("timestamp", m.getRecordedAt(), "value", m.getValue())).toList();
    }

    private double processCpu() {
        if (os instanceof com.sun.management.OperatingSystemMXBean sun) {
            double v = sun.getProcessCpuLoad();
            return v < 0 ? 0 : v;
        }
        return 0;
    }

    private static String unit(String name) {
        return switch (name) {
            case "heapUsedMb" -> "MB";
            case "processCpuPercent" -> "%";
            default -> "count";
        };
    }

    private static double round(double v) { return Math.round(v * 100.0) / 100.0; }
}
