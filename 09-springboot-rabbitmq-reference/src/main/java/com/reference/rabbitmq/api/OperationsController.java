package com.reference.rabbitmq.api;

import com.reference.rabbitmq.application.MessagingService;
import com.reference.rabbitmq.application.ParkingLotService;
import com.reference.rabbitmq.domain.MessageLog;
import com.reference.rabbitmq.domain.MessageLogRepository;
import com.reference.rabbitmq.domain.ParkedMessage;
import com.reference.rabbitmq.messaging.Publisher;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.*;

import static com.reference.rabbitmq.messaging.Topology.*;

/** Operator API (ADMIN): queue depths, consumer log, parking lot, raw publish. */
@RestController
@RequestMapping("/api/rabbitmq")
@Validated
@Tag(name = "Operations", description = "Queues, message log and parking lot (ADMIN)")
public class OperationsController {

    public record RawPublish(@NotBlank String exchange, @NotNull String routingKey, @NotNull Map<String, Object> payload) {}

    static final List<String> QUEUES = List.of(ORDERS_QUEUE, ORDERS_RETRY_QUEUE, EMAIL_QUEUE, SMS_QUEUE, CRITICAL_QUEUE,
        CACHE_QUEUE, SEARCH_QUEUE, URGENT_PDF_QUEUE, FINANCE_QUEUE, PRICE_QUEUE, PARKING_QUEUE);

    private final AmqpAdmin admin;
    private final MessageLogRepository messageLog;
    private final ParkingLotService parking;
    private final MessagingService messaging;

    public OperationsController(AmqpAdmin admin, MessageLogRepository messageLog, ParkingLotService parking, MessagingService messaging) {
        this.admin = admin;
        this.messageLog = messageLog;
        this.parking = parking;
        this.messaging = messaging;
    }

    @GetMapping("/queues")
    @Operation(summary = "Ready messages and consumers per queue")
    public List<Map<String, Object>> queues() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String q : QUEUES) {
            QueueInformation info = admin.getQueueInfo(q);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("queue", q);
            m.put("exists", info != null);
            m.put("messages", info == null ? 0 : info.getMessageCount());
            m.put("consumers", info == null ? 0 : info.getConsumerCount());
            out.add(m);
        }
        return out;
    }

    @GetMapping("/log")
    @Operation(summary = "What each queue's consumer did: PROCESSED, DUPLICATE, RETRYING, PARKED")
    public Page<Map<String, Object>> log(@RequestParam(required = false) String queue,
                                         @RequestParam(defaultValue = "0") @Min(0) int page,
                                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        PageRequest p = PageRequest.of(page, size);
        return (queue == null ? messageLog.findAllByOrderByReceivedAtDesc(p) : messageLog.findByQueueNameOrderByReceivedAtDesc(queue, p))
            .map(OperationsController::view);
    }

    @GetMapping("/parking")
    public Page<Map<String, Object>> parked(@RequestParam(required = false) ParkedMessage.Status status,
                                            @RequestParam(defaultValue = "0") @Min(0) int page,
                                            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return parking.list(status, page, size);
    }

    @GetMapping("/parking/{id}")
    public Map<String, Object> parkedMessage(@PathVariable UUID id) { return parking.find(id); }

    @PostMapping("/parking/{id}/replay")
    @Operation(summary = "Publish the original message again (same messageId) — fix the cause first")
    public ResponseEntity<Map<String, Object>> replay(@PathVariable UUID id) {
        return ResponseEntity.accepted().body(parking.replay(id));
    }

    @PostMapping("/parking/replay-all")
    public ResponseEntity<Map<String, Object>> replayAll() {
        return ResponseEntity.accepted().body(Map.of("replayed", parking.replayAll()));
    }

    @PostMapping("/parking/{id}/discard")
    public Map<String, Object> discard(@PathVariable UUID id) { return parking.discard(id); }

    @PostMapping("/publish")
    @Operation(summary = "Publish arbitrary JSON to any exchange/key — 422 when no queue is bound for it")
    public ResponseEntity<Publisher.Result> publish(@Valid @RequestBody RawPublish r) {
        return MessagingController.accepted(messaging.raw(r.exchange(), r.routingKey(), r.payload()));
    }

    private static Map<String, Object> view(MessageLog l) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("messageId", l.getMessageId());
        m.put("queue", l.getQueueName());
        m.put("exchange", l.getExchange());
        m.put("routingKey", l.getRoutingKey());
        m.put("type", l.getMessageType());
        m.put("status", l.getStatus());
        m.put("attempt", l.getAttempt());
        m.put("error", l.getErrorMessage());
        m.put("receivedAt", l.getReceivedAt());
        return m;
    }
}
