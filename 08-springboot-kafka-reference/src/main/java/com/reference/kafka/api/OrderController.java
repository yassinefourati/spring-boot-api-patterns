package com.reference.kafka.api;

import com.reference.kafka.application.OrderService;
import com.reference.kafka.application.UserEventsService;
import com.reference.kafka.domain.Order;
import com.reference.kafka.messaging.Events;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Producer side: business requests that emit events through the outbox (any authenticated user). */
@RestController
@RequestMapping("/api")
@Tag(name = "Producers", description = "Business operations that publish events via the transactional outbox")
public class OrderController {

    public record LineRequest(@NotBlank @Size(max = 64) String sku, @Positive int quantity, @PositiveOrZero long unitPriceCents) {}

    public record PlaceOrderRequest(@NotBlank @Size(max = 100) String customerId,
                                    @NotBlank @Pattern(regexp = "[A-Za-z]{3}") String currency,
                                    @NotEmpty @Size(max = 100) List<@Valid LineRequest> lines) {}

    public record PaymentRequest(@PositiveOrZero long amountCents, @NotBlank @Pattern(regexp = "CARD|SEPA|PAYPAL") String method) {}

    public record UserRequest(@NotBlank @Email String email, @NotBlank @Size(max = 100) String firstName,
                              @Size(max = 100) String lastName) {}

    public record LegacyUserRequest(@NotBlank @Email String email, @NotBlank @Size(max = 200) String name) {}

    private final OrderService orders;
    private final UserEventsService users;

    public OrderController(OrderService orders, UserEventsService users) {
        this.orders = orders;
        this.users = users;
    }

    @PostMapping("/orders")
    @Operation(summary = "Place an order → order.created. customerId 'flaky-…' simulates a transient consumer failure, 'invalid-…' a permanent one")
    public ResponseEntity<Map<String, Object>> place(@Valid @RequestBody PlaceOrderRequest req) {
        OrderService.Placed placed = orders.place(req.customerId(), req.currency(),
            req.lines().stream().map(l -> new Events.OrderLine(l.sku(), l.quantity(), l.unitPriceCents())).toList());
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
                .buildAndExpand(placed.order().getId()).toUri())
            .body(Map.of("order", view(placed.order()), "eventId", placed.eventId()));
    }

    @GetMapping("/orders/{id}")
    @Operation(summary = "Order status changes as consumers process its events: CREATED → CONFIRMED/REJECTED → PAID")
    public Map<String, Object> get(@PathVariable UUID id) { return view(orders.get(id)); }

    @PostMapping("/orders/{id}/payments")
    @Operation(summary = "Record a payment → payment.completed (same key as the order → same partition, ordered)")
    public ResponseEntity<Map<String, Object>> pay(@PathVariable UUID id, @Valid @RequestBody PaymentRequest req) {
        return ResponseEntity.accepted().body(Map.of("eventId", orders.pay(id, req.amountCents(), req.method())));
    }

    @PostMapping("/events/users")
    @Operation(summary = "Publish user.created (current schema v2)")
    public ResponseEntity<Map<String, Object>> user(@Valid @RequestBody UserRequest req) {
        return ResponseEntity.accepted().body(Map.of("eventId",
            users.userRegistered(req.email(), req.firstName(), req.lastName() == null ? "" : req.lastName()), "version", 2));
    }

    @PostMapping("/events/users/legacy")
    @Operation(summary = "Publish user.created in the OLD v1 schema — consumers upcast it to v2")
    public ResponseEntity<Map<String, Object>> legacyUser(@Valid @RequestBody LegacyUserRequest req) {
        return ResponseEntity.accepted().body(Map.of("eventId", users.legacyUserRegistered(req.email(), req.name()), "version", 1));
    }

    static Map<String, Object> view(Order o) {
        return Map.of("id", o.getId(), "customerId", o.getCustomerId(), "totalCents", o.getTotalCents(),
            "currency", o.getCurrency(), "status", o.getStatus(), "createdAt", o.getCreatedAt(), "updatedAt", o.getUpdatedAt());
    }
}
