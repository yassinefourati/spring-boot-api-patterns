package com.reference.rabbitmq.messaging;

/**
 * Names of every exchange, queue and routing key. Diagram:
 *
 *   orders.direct ──order.created──▶ orders.q ──(reject)──▶ orders.retry.dlx ──▶ orders.retry.q (TTL)
 *        ▲                                                                            │
 *        └────────────────────────── expires, dead-lettered back ─────────────────────┘
 *
 *   notifications.topic ──notify.email.#──▶ notifications.email.q
 *                       ──notify.sms.#────▶ notifications.sms.q
 *                       ──notify.#.critical▶ notifications.critical.q
 *
 *   broadcast.fanout ──▶ broadcast.cache.q, broadcast.search.q (+ one auto-delete queue per app instance)
 *
 *   reports.headers ──{format=pdf, priority=high} (all)──▶ reports.urgent-pdf.q
 *                   ──{department=finance | format=csv} (any)──▶ reports.finance.q
 *
 *   rpc.direct ──price.quote──▶ rpc.price.q   (reply via direct reply-to)
 *
 *   Any queue's rejected message ──▶ parking.fanout ──▶ parking-lot.q ──▶ recorded in parked_messages
 */
public final class Topology {

    public static final String ORDERS_EXCHANGE = "orders.direct";
    public static final String ORDER_CREATED = "order.created";
    public static final String ORDERS_QUEUE = "orders.q";
    public static final String ORDERS_RETRY_DLX = "orders.retry.dlx";
    public static final String ORDERS_RETRY_QUEUE = "orders.retry.q";

    public static final String NOTIFICATIONS_EXCHANGE = "notifications.topic";
    public static final String EMAIL_QUEUE = "notifications.email.q";
    public static final String SMS_QUEUE = "notifications.sms.q";
    public static final String CRITICAL_QUEUE = "notifications.critical.q";

    public static final String BROADCAST_EXCHANGE = "broadcast.fanout";
    public static final String CACHE_QUEUE = "broadcast.cache.q";
    public static final String SEARCH_QUEUE = "broadcast.search.q";

    public static final String REPORTS_EXCHANGE = "reports.headers";
    public static final String URGENT_PDF_QUEUE = "reports.urgent-pdf.q";
    public static final String FINANCE_QUEUE = "reports.finance.q";

    public static final String RPC_EXCHANGE = "rpc.direct";
    public static final String PRICE_QUOTE = "price.quote";
    public static final String PRICE_QUEUE = "rpc.price.q";

    public static final String PARKING_EXCHANGE = "parking.fanout";
    public static final String PARKING_QUEUE = "parking-lot.q";

    /** Queues whose messages can end up parked (as named by the listeners). */
    public static final String[] CONSUMED_QUEUES = {ORDERS_QUEUE, EMAIL_QUEUE, SMS_QUEUE, CRITICAL_QUEUE,
        CACHE_QUEUE, SEARCH_QUEUE, "broadcast.instance", URGENT_PDF_QUEUE, FINANCE_QUEUE};

    /** Headers added when the application itself parks a message (retries exhausted). */
    public static final String H_ORIGINAL_EXCHANGE = "x-original-exchange";
    public static final String H_ORIGINAL_ROUTING_KEY = "x-original-routing-key";
    public static final String H_ORIGINAL_QUEUE = "x-original-queue";
    public static final String H_PARK_REASON = "x-park-reason";
    public static final String H_ATTEMPTS = "x-attempts";

    private Topology() {}
}
