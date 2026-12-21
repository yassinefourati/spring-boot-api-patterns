package com.reference.rabbitmq.messaging;

import java.time.Instant;
import java.util.UUID;

/** Message payloads (JSON). */
public final class Messages {
    public record OrderPlaced(UUID orderId, String customerId, long amountCents, String currency) {}
    public record Notification(String channel, String severity, String recipient, String text) {}
    public record Broadcast(String type, String text) {}
    public record ReportRequest(String title, String format, String department, String priority) {}
    public record PriceRequest(String sku, int quantity) {}
    public record PriceReply(String sku, int quantity, Long unitPriceCents, Long totalCents, Instant quotedAt, String error) {}
    private Messages() {}
}
