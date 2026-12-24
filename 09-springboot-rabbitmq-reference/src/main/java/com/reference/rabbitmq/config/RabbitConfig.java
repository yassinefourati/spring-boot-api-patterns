package com.reference.rabbitmq.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.reference.rabbitmq.messaging.Topology;
import org.springframework.amqp.core.*;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConversionException;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.time.Duration;
import java.util.Map;

import static com.reference.rabbitmq.messaging.Topology.*;

/**
 * Declares the whole topology (see Topology for the diagram). RabbitAdmin creates it on startup;
 * declarations are idempotent but queue ARGUMENTS cannot change in place — delete the queue first if you edit them.
 * All queues are durable, messages are published persistent, and every queue dead-letters to the parking lot.
 */
@Configuration
public class RabbitConfig {

    @Bean
    @Primary
    MessageConverter jsonConverter(ObjectMapper mapper) {
        return new Jackson2JsonMessageConverter(mapper);
    }

    /**
     * For listeners that parse the body themselves. Spring converts the body BEFORE calling a listener, so with the
     * JSON converter a malformed message would be rejected without reaching ConsumerSupport: an order would then
     * circle through the retry queue forever instead of being parked.
     */
    @Bean
    MessageConverter rawConverter() {
        return new MessageConverter() {
            @Override
            public Message toMessage(Object object, MessageProperties properties) {
                throw new MessageConversionException("rawConverter is for receiving only");
            }

            @Override
            public Object fromMessage(Message message) { return message.getBody(); }
        };
    }

    private static Queue durable(String name) {
        return QueueBuilder.durable(name).deadLetterExchange(PARKING_EXCHANGE).build();
    }

    @Bean
    Declarables parking() {
        FanoutExchange ex = ExchangeBuilder.fanoutExchange(PARKING_EXCHANGE).durable(true).build();
        Queue q = QueueBuilder.durable(PARKING_QUEUE).build();
        return new Declarables(ex, q, BindingBuilder.bind(q).to(ex));
    }

    /** Direct exchange + delayed retry loop via a TTL queue (no plugin needed). */
    @Bean
    Declarables orders(@Value("${app.rabbit.retry.delay:PT5S}") Duration retryDelay) {
        DirectExchange ex = ExchangeBuilder.directExchange(ORDERS_EXCHANGE).durable(true).build();
        DirectExchange retryDlx = ExchangeBuilder.directExchange(ORDERS_RETRY_DLX).durable(true).build();
        Queue main = QueueBuilder.durable(ORDERS_QUEUE)
            .deadLetterExchange(ORDERS_RETRY_DLX).deadLetterRoutingKey(ORDERS_RETRY_QUEUE).build();
        Queue retry = QueueBuilder.durable(ORDERS_RETRY_QUEUE)
            .ttl((int) retryDelay.toMillis())
            .deadLetterExchange(ORDERS_EXCHANGE).deadLetterRoutingKey(ORDER_CREATED).build();
        return new Declarables(ex, retryDlx, main, retry,
            BindingBuilder.bind(main).to(ex).with(ORDER_CREATED),
            BindingBuilder.bind(retry).to(retryDlx).with(ORDERS_RETRY_QUEUE));
    }

    /** Topic exchange: '*' matches one word, '#' zero or more. Keys look like notify.<channel>.<severity>. */
    @Bean
    Declarables notifications() {
        TopicExchange ex = ExchangeBuilder.topicExchange(NOTIFICATIONS_EXCHANGE).durable(true).build();
        Queue email = durable(EMAIL_QUEUE), sms = durable(SMS_QUEUE), critical = durable(CRITICAL_QUEUE);
        return new Declarables(ex, email, sms, critical,
            BindingBuilder.bind(email).to(ex).with("notify.email.#"),
            BindingBuilder.bind(sms).to(ex).with("notify.sms.#"),
            BindingBuilder.bind(critical).to(ex).with("notify.*.critical"));
    }

    /** Fanout: every bound queue gets a copy; routing key ignored. */
    @Bean
    Declarables broadcast() {
        FanoutExchange ex = ExchangeBuilder.fanoutExchange(BROADCAST_EXCHANGE).durable(true).build();
        Queue cache = durable(CACHE_QUEUE), search = durable(SEARCH_QUEUE);
        return new Declarables(ex, cache, search, BindingBuilder.bind(cache).to(ex), BindingBuilder.bind(search).to(ex));
    }

    /** One exclusive, auto-delete queue per running instance: each instance gets every broadcast (e.g. local cache eviction). */
    @Bean
    AnonymousQueue instanceBroadcastQueue() { return new AnonymousQueue(new Base64UrlNamingStrategy("broadcast.instance.")); }

    @Bean
    Binding instanceBroadcastBinding(AnonymousQueue instanceBroadcastQueue) {
        return BindingBuilder.bind(instanceBroadcastQueue).to(new FanoutExchange(BROADCAST_EXCHANGE));
    }

    /** Headers exchange: routes on message headers instead of the routing key. */
    @Bean
    Declarables reports() {
        HeadersExchange ex = ExchangeBuilder.headersExchange(REPORTS_EXCHANGE).durable(true).build();
        Queue urgentPdf = durable(URGENT_PDF_QUEUE), finance = durable(FINANCE_QUEUE);
        return new Declarables(ex, urgentPdf, finance,
            BindingBuilder.bind(urgentPdf).to(ex).whereAll(Map.<String, Object>of("format", "pdf", "priority", "high")).match(),
            BindingBuilder.bind(finance).to(ex).whereAny(Map.<String, Object>of("department", "finance", "format", "csv")).match());
    }

    /** Request/reply. Replies use RabbitMQ's direct reply-to pseudo-queue (no reply queue to declare). */
    @Bean
    Declarables rpc() {
        DirectExchange ex = ExchangeBuilder.directExchange(RPC_EXCHANGE).durable(true).build();
        Queue q = QueueBuilder.durable(PRICE_QUEUE).deadLetterExchange(PARKING_EXCHANGE).build();
        return new Declarables(ex, q, BindingBuilder.bind(q).to(ex).with(PRICE_QUOTE));
    }
}
