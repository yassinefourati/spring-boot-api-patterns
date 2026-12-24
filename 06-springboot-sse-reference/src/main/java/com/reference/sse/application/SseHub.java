package com.reference.sse.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Owns every open SSE connection.
 *
 *  - Event ids are a global, increasing sequence. Browsers send the last id they saw in the
 *    Last-Event-ID header when EventSource reconnects; we replay everything after it from a
 *    bounded in-memory buffer, so short disconnects lose nothing.
 *  - Events can target one user (notifications) or everybody on the channel.
 *  - A comment line is sent every heartbeat interval: keeps proxies from closing idle
 *    connections and detects dead clients (the write fails → the emitter is dropped).
 *  - Per-user connection cap prevents one client from exhausting server threads/sockets.
 *
 * Single-instance only. With several instances, publish through Redis pub/sub or Kafka and
 * let each instance fan out to its own subscribers.
 */
@Component
public class SseHub {

    private static final Logger log = LoggerFactory.getLogger(SseHub.class);

    public record StoredEvent(long id, Channel channel, String name, Object data, String targetUser, Instant timestamp) {}

    public record Subscriber(String id, Channel channel, String username, Instant connectedAt, SseEmitter emitter) {}

    private final Map<String, Subscriber> subscribers = new ConcurrentHashMap<>();
    private final Map<Channel, Deque<StoredEvent>> buffers = new EnumMap<>(Channel.class);
    private final AtomicLong sequence = new AtomicLong();
    private final int maxPerUser;
    private final int bufferSize;
    private final Environment env;

    public SseHub(@Value("${app.sse.max-streams-per-user:6}") int maxPerUser,
                  @Value("${app.sse.replay-buffer-size:200}") int bufferSize,
                  Environment env) {
        this.maxPerUser = maxPerUser;
        this.bufferSize = bufferSize;
        this.env = env;
        for (Channel c : Channel.values()) buffers.put(c, new ArrayDeque<>());
    }

    public boolean canSubscribe(String username) {
        return subscribers.values().stream().filter(s -> s.username().equals(username)).count() < maxPerUser;
    }

    public SseEmitter subscribe(Channel channel, String username, String lastEventId) {
        Duration timeout = env.getProperty("app.sse.timeouts." + channel.path(), Duration.class, Duration.ofMinutes(30));
        SseEmitter emitter = new SseEmitter(timeout.toMillis());
        String id = UUID.randomUUID().toString();
        Subscriber sub = new Subscriber(id, channel, username, Instant.now(), emitter);
        subscribers.put(id, sub);

        emitter.onCompletion(() -> subscribers.remove(id));
        emitter.onTimeout(() -> { subscribers.remove(id); emitter.complete(); });
        emitter.onError(e -> subscribers.remove(id));

        try {
            emitter.send(SseEmitter.event()
                .name("connected")
                .reconnectTime(3_000)
                .data(Map.of("subscriberId", id, "channel", channel.path(), "user", username,
                             "lastEventId", sequence.get(), "timestamp", Instant.now()), MediaType.APPLICATION_JSON));
            replay(sub, lastEventId);
        } catch (IOException | IllegalStateException e) {
            subscribers.remove(id);
            emitter.completeWithError(e);
        }
        log.debug("SSE {} subscribed to {} as {}", id, channel, username);
        return emitter;
    }

    /** Publish to every subscriber of the channel (targetUser == null) or to one user's subscribers. */
    public StoredEvent publish(Channel channel, String name, Object data, String targetUser) {
        StoredEvent event = new StoredEvent(sequence.incrementAndGet(), channel, name, data, targetUser, Instant.now());
        Deque<StoredEvent> buffer = buffers.get(channel);
        synchronized (buffer) {
            buffer.addLast(event);
            while (buffer.size() > bufferSize) buffer.removeFirst();
        }
        subscribers.values().stream()
            .filter(s -> s.channel() == channel && visibleTo(event, s.username()))
            .forEach(s -> send(s, event));
        return event;
    }

    public boolean hasSubscribers(Channel channel) {
        return subscribers.values().stream().anyMatch(s -> s.channel() == channel);
    }

    public Map<String, Object> stats() {
        Map<String, Long> perChannel = new TreeMap<>();
        Map<String, Long> perUser = new TreeMap<>();
        subscribers.values().forEach(s -> {
            perChannel.merge(s.channel().path(), 1L, Long::sum);
            perUser.merge(s.username(), 1L, Long::sum);
        });
        for (Channel c : Channel.values()) perChannel.putIfAbsent(c.path(), 0L);
        return Map.of("total", subscribers.size(), "perChannel", perChannel, "perUser", perUser,
                      "lastEventId", sequence.get());
    }

    public List<Map<String, Object>> list() {
        return subscribers.values().stream()
            .sorted(Comparator.comparing(Subscriber::connectedAt))
            .map(s -> Map.<String, Object>of("id", s.id(), "channel", s.channel().path(),
                                             "user", s.username(), "connectedAt", s.connectedAt()))
            .toList();
    }

    public boolean disconnect(String subscriberId) {
        Subscriber s = subscribers.remove(subscriberId);
        if (s == null) return false;
        s.emitter().complete();
        return true;
    }

    public int count(Channel channel) { return count(channel, null); }

    /** Subscribers of the channel that would receive an event for targetUser (null = everyone). */
    public int count(Channel channel, String targetUser) {
        return (int) subscribers.values().stream()
            .filter(s -> s.channel() == channel && (targetUser == null || targetUser.equals(s.username())))
            .count();
    }

    @Scheduled(fixedRateString = "${app.sse.heartbeat-interval-ms:15000}")
    public void heartbeat() {
        subscribers.values().forEach(s -> {
            try {
                s.emitter().send(SseEmitter.event().comment("keep-alive"));
            } catch (IOException | IllegalStateException e) {
                drop(s, e);
            }
        });
    }

    /**
     * Runs before the web server stops. Graceful shutdown waits for open requests, and a stream never ends
     * by itself, so without this every restart would take the full 30s timeout. Browsers reconnect on their own.
     */
    @EventListener(ContextClosedEvent.class)
    public void shutdown() {
        subscribers.values().forEach(s -> s.emitter().complete());
        subscribers.clear();
    }

    private void replay(Subscriber sub, String lastEventId) throws IOException {
        if (lastEventId == null || lastEventId.isBlank()) return;
        long after;
        try { after = Long.parseLong(lastEventId.trim()); } catch (NumberFormatException e) { return; }
        List<StoredEvent> missed;
        Deque<StoredEvent> buffer = buffers.get(sub.channel());
        synchronized (buffer) {
            missed = buffer.stream().filter(e -> e.id() > after && visibleTo(e, sub.username())).toList();
        }
        for (StoredEvent e : missed) sub.emitter().send(toSse(e));
        if (!missed.isEmpty()) log.debug("Replayed {} events to {}", missed.size(), sub.id());
    }

    private void send(Subscriber s, StoredEvent event) {
        try {
            s.emitter().send(toSse(event));
        } catch (IOException | IllegalStateException e) {
            drop(s, e);
        }
    }

    private void drop(Subscriber s, Exception cause) {
        if (subscribers.remove(s.id()) != null) {
            log.debug("Dropping SSE subscriber {} ({}): {}", s.id(), s.username(), cause.getMessage());
            try { s.emitter().complete(); } catch (Exception ignored) { /* already closed */ }
        }
    }

    private static boolean visibleTo(StoredEvent e, String username) {
        return e.targetUser() == null || e.targetUser().equals(username);
    }

    private static SseEmitter.SseEventBuilder toSse(StoredEvent e) {
        return SseEmitter.event().id(Long.toString(e.id())).name(e.name()).data(e.data(), MediaType.APPLICATION_JSON);
    }
}
