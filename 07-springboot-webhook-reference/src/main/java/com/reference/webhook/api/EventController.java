package com.reference.webhook.api;

import com.reference.webhook.application.DeliveryService;
import com.reference.webhook.application.EventPublisher;
import com.reference.webhook.application.IncomingWebhookService;
import com.reference.webhook.domain.WebhookDelivery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

/** Publish events, inspect deliveries, operate the dead-letter queue, inspect incoming events. ADMIN only. */
@RestController
@RequestMapping("/api/webhooks")
@Validated
@Tag(name = "Events & deliveries")
public class EventController {

    public record PublishRequest(@NotBlank String type, Map<String, Object> data) {}

    private final EventPublisher publisher;
    private final DeliveryService deliveries;
    private final IncomingWebhookService incoming;

    public EventController(EventPublisher publisher, DeliveryService deliveries, IncomingWebhookService incoming) {
        this.publisher = publisher;
        this.deliveries = deliveries;
        this.incoming = incoming;
    }

    @PostMapping("/events")
    @Operation(summary = "Publish an event to every active endpoint subscribed to its type (or *)")
    public ResponseEntity<EventPublisher.Published> publish(@Valid @RequestBody PublishRequest req) {
        return ResponseEntity.accepted().body(publisher.publish(req.type(), req.data()));
    }

    @GetMapping("/deliveries")
    public Page<Map<String, Object>> deliveries(@RequestParam(required = false) UUID endpointId,
                                                @RequestParam(required = false) UUID eventId,
                                                @RequestParam(required = false) WebhookDelivery.Status status,
                                                @RequestParam(defaultValue = "0") @Min(0) int page,
                                                @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return deliveries.search(endpointId, eventId, status, page, size);
    }

    @GetMapping("/deliveries/stats")
    public Map<String, Long> stats() { return deliveries.stats(); }

    @GetMapping("/deliveries/{id}")
    public Map<String, Object> delivery(@PathVariable UUID id) { return deliveries.find(id); }

    @PostMapping("/deliveries/{id}/redeliver")
    public ResponseEntity<Map<String, Object>> redeliver(@PathVariable UUID id) {
        return ResponseEntity.accepted().body(deliveries.redeliver(id));
    }

    @GetMapping("/dlq")
    public Page<Map<String, Object>> dlq(@RequestParam(required = false) UUID endpointId,
                                         @RequestParam(defaultValue = "0") @Min(0) int page,
                                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return deliveries.deadLetters(endpointId, page, size);
    }

    @PostMapping("/dlq/{id}/retry")
    public ResponseEntity<Map<String, Object>> retry(@PathVariable UUID id) {
        return ResponseEntity.accepted().body(deliveries.retryDeadLetter(id));
    }

    @PostMapping("/dlq/retry-all")
    public ResponseEntity<Map<String, Object>> retryAll(@RequestParam(required = false) UUID endpointId) {
        return ResponseEntity.accepted().body(Map.of("requeued", deliveries.retryAllDeadLetters(endpointId)));
    }

    @DeleteMapping("/dlq/{id}")
    public ResponseEntity<Void> discard(@PathVariable UUID id) {
        deliveries.discardDeadLetter(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/incoming-events")
    public Page<Map<String, Object>> incoming(@RequestParam(required = false) String source,
                                              @RequestParam(defaultValue = "0") @Min(0) int page,
                                              @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return incoming.list(source, page, size);
    }

    @GetMapping("/incoming-events/{id}")
    public Map<String, Object> incomingEvent(@PathVariable UUID id) { return incoming.find(id); }

    @PostMapping("/incoming-events/{id}/reprocess")
    public IncomingWebhookService.Receipt reprocess(@PathVariable UUID id) { return incoming.reprocess(id); }
}
