package com.reference.rabbitmq.api;

import com.reference.rabbitmq.application.MessagingService;
import com.reference.rabbitmq.messaging.Messages;
import com.reference.rabbitmq.messaging.Publisher;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Publish to each exchange type (any authenticated user). 202 = broker confirmed and at least one queue got it. */
@RestController
@RequestMapping("/api/messages")
@Tag(name = "Publish", description = "One endpoint per exchange type, plus request/reply")
public class MessagingController {

    public record OrderRequest(@NotBlank @Size(max = 100) String customerId, @Positive long amountCents,
                               @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency) {}

    public record NotificationRequest(@NotBlank @Pattern(regexp = "email|sms|push") String channel,
                                      @NotBlank @Pattern(regexp = "info|warning|critical") String severity,
                                      @Size(max = 255) String recipient,
                                      @NotBlank @Size(max = 1000) String text) {}

    public record BroadcastRequest(@NotBlank @Size(max = 100) String type, @Size(max = 1000) String text) {}

    public record ReportRequest(@NotBlank @Size(max = 200) String title,
                                @Pattern(regexp = "pdf|csv|xlsx") String format,
                                @Size(max = 50) String department,
                                @Pattern(regexp = "low|normal|high") String priority) {}

    public record PriceRequest(@NotBlank String sku, @Positive @Max(100000) int quantity) {}

    private final MessagingService service;

    public MessagingController(MessagingService service) { this.service = service; }

    @PostMapping("/orders")
    @Operation(summary = "Direct exchange → orders.q (customerId 'flaky-…' = retried then parked; 'invalid-…' = parked at once)")
    public ResponseEntity<Publisher.Result> order(@Valid @RequestBody OrderRequest r) {
        return accepted(service.order(r.customerId(), r.amountCents(), r.currency()));
    }

    @PostMapping("/notifications")
    @Operation(summary = "Topic exchange, key notify.<channel>.<severity>: email → email queue, sms → sms queue, *.critical → critical queue too. 'push' has no queue → 422")
    public ResponseEntity<Publisher.Result> notification(@Valid @RequestBody NotificationRequest r) {
        return accepted(service.notification(r.channel(), r.severity(), r.recipient(), r.text()));
    }

    @PostMapping("/broadcast")
    @Operation(summary = "Fanout exchange: cache, search and every running instance each get a copy")
    public ResponseEntity<Publisher.Result> broadcast(@Valid @RequestBody BroadcastRequest r) {
        return accepted(service.broadcast(r.type(), r.text()));
    }

    @PostMapping("/reports")
    @Operation(summary = "Headers exchange: format=pdf AND priority=high → urgent-pdf queue; department=finance OR format=csv → finance queue")
    public ResponseEntity<Publisher.Result> report(@Valid @RequestBody ReportRequest r) {
        return accepted(service.report(r.title(), r.format(), r.department(), r.priority()));
    }

    @PostMapping("/rpc/price")
    @Operation(summary = "Request/reply: synchronous price quote over RabbitMQ (504 if no reply within the timeout)")
    public Messages.PriceReply price(@Valid @RequestBody PriceRequest r) {
        return service.quote(r.sku(), r.quantity());
    }

    /** Confirmed but unroutable (no matching binding) → 422 so the caller knows nobody will process it. */
    static ResponseEntity<Publisher.Result> accepted(Publisher.Result result) {
        return ResponseEntity.status(result.routed() ? HttpStatus.ACCEPTED : HttpStatus.UNPROCESSABLE_CONTENT).body(result);
    }
}
