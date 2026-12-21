package com.reference.kafka.messaging;

/** Topic names. Each has a dead-letter topic named <topic>.DLT with the same partition count. */
public final class Topics {
    public static final String USER_CREATED = "user.created";
    public static final String ORDER_CREATED = "order.created";
    public static final String PAYMENT_COMPLETED = "payment.completed";
    public static final String DLT_SUFFIX = ".DLT";

    public static final String[] ALL = {USER_CREATED, ORDER_CREATED, PAYMENT_COMPLETED};

    public static String dlt(String topic) { return topic + DLT_SUFFIX; }

    private Topics() {}
}
