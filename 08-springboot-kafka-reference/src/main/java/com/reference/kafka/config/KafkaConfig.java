package com.reference.kafka.config;

import com.reference.kafka.messaging.InvalidEventException;
import com.reference.kafka.messaging.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.kafka.autoconfigure.ConcurrentKafkaListenerContainerFactoryConfigurer;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.util.backoff.FixedBackOff;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.converter.ConversionException;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Topics and error handling.
 *
 *  Retryable failure (e.g. TransientProcessingException, DB down): retried in place with exponential backoff
 *  (attempts/initial/multiplier/max from app.kafka.retry). Partition processing pauses meanwhile, which keeps order.
 *  Non-retryable (InvalidEventException, bad JSON, unknown version): straight to the DLT.
 *  Either way the record lands on <topic>.DLT in the SAME partition, with headers describing the failure,
 *  and the consumer moves on (no poison-pill blocking).
 */
@Configuration
public class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    @Bean
    KafkaAdmin.NewTopics topics(@Value("${app.kafka.partitions:3}") int partitions,
                                @Value("${app.kafka.replicas:1}") int replicas) {
        List<NewTopic> all = new ArrayList<>();
        for (String t : Topics.ALL) {
            all.add(TopicBuilder.name(t).partitions(partitions).replicas(replicas).build());
            all.add(TopicBuilder.name(Topics.dlt(t)).partitions(partitions).replicas(replicas).build());
        }
        return new KafkaAdmin.NewTopics(all.toArray(NewTopic[]::new));
    }

    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> template,
                                          @Value("${app.kafka.retry.attempts:3}") int attempts,
                                          @Value("${app.kafka.retry.initial-interval:PT0.5S}") Duration initial,
                                          @Value("${app.kafka.retry.multiplier:2.0}") double multiplier,
                                          @Value("${app.kafka.retry.max-interval:PT5S}") Duration max) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(template,
            (record, ex) -> new TopicPartition(Topics.dlt(record.topic()), record.partition()));
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(attempts);
        backOff.setInitialInterval(initial.toMillis());
        backOff.setMultiplier(multiplier);
        backOff.setMaxInterval(max.toMillis());

        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(InvalidEventException.class, DeserializationException.class,
            ConversionException.class);
        handler.setRetryListeners((record, ex, attempt) ->
            log.warn("Retry {} for {}-{}@{}: {}", attempt, record.topic(), record.partition(), record.offset(), rootMessage(ex)));
        return handler;
    }

    /**
     * The DLT recorder must not dead-letter its own failures (e.g. database down): it retries every 5s
     * until the row is stored, blocking only its own partitions.
     */
    @Bean
    ConcurrentKafkaListenerContainerFactory<Object, Object> dltContainerFactory(
            ConcurrentKafkaListenerContainerFactoryConfigurer configurer, ConsumerFactory<Object, Object> consumerFactory) {
        ConcurrentKafkaListenerContainerFactory<Object, Object> factory = new ConcurrentKafkaListenerContainerFactory<>();
        configurer.configure(factory, consumerFactory);
        factory.setCommonErrorHandler(new DefaultErrorHandler(new FixedBackOff(5_000, FixedBackOff.UNLIMITED_ATTEMPTS)));
        return factory;
    }

    private static String rootMessage(Throwable t) {
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        return t.getClass().getSimpleName() + ": " + t.getMessage();
    }
}
