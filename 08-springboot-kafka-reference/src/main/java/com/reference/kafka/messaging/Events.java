package com.reference.kafka.messaging;

import java.util.List;
import java.util.UUID;

/** Current payload schemas (the "data" part of the envelope). */
public final class Events {

    /** user.created v2. v1 had a single "name" field — see EventCodec#upcast. */
    public record UserCreatedV2(UUID userId, String email, String firstName, String lastName) {}

    /** user.created v1, still accepted from old producers. */
    public record UserCreatedV1(UUID userId, String email, String name) {}

    public record OrderLine(String sku, int quantity, long unitPriceCents) {}

    public record OrderCreated(UUID orderId, String customerId, long totalCents, String currency, List<OrderLine> lines) {}

    public record PaymentCompleted(UUID paymentId, UUID orderId, long amountCents, String currency, String method) {}

    private Events() {}
}
