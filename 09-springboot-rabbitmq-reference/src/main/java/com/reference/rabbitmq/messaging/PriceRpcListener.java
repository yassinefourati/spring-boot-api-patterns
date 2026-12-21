package com.reference.rabbitmq.messaging;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;

/**
 * RPC server. The return value is sent to the caller's reply-to address with its correlation id.
 * Uses the AUTO-ack container factory: the request is acked once the reply has been sent.
 * Business errors are part of the reply (error field), not exceptions — the caller always gets an answer.
 */
@Component
public class PriceRpcListener {

    static final Map<String, Long> CATALOG = Map.of("SKU-1", 1999L, "SKU-2", 4950L, "SKU-3", 12900L);

    @RabbitListener(id = "price", queues = Topology.PRICE_QUEUE, containerFactory = "rpcContainerFactory")
    public Messages.PriceReply quote(Messages.PriceRequest req) {
        if (req == null || req.sku() == null || req.quantity() <= 0)
            return new Messages.PriceReply(null, 0, null, null, Instant.now(), "sku and a positive quantity are required");
        Long unit = CATALOG.get(req.sku());
        if (unit == null) return new Messages.PriceReply(req.sku(), req.quantity(), null, null, Instant.now(), "Unknown SKU: " + req.sku());
        long discountPct = req.quantity() >= 100 ? 10 : req.quantity() >= 10 ? 5 : 0;
        long total = unit * req.quantity() * (100 - discountPct) / 100;
        return new Messages.PriceReply(req.sku(), req.quantity(), unit, total, Instant.now(), null);
    }
}
