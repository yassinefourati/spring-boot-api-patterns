package com.reference.rest.infrastructure.config;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Token-bucket rate limits (Bucket4j), one bucket per client key and policy.
 * In-process buckets are correct for a single instance. For several replicas,
 * back the buckets with Redis (bucket4j-redis is on the classpath) so limits are shared.
 */
@Component
public class RateLimitConfig {

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final long loginPerMinute;
    private final long bulkPerMinute;
    private final long apiPerMinute;

    public RateLimitConfig(@Value("${app.rate-limit.login-per-minute:5}") long loginPerMinute,
                           @Value("${app.rate-limit.bulk-per-minute:10}") long bulkPerMinute,
                           @Value("${app.rate-limit.api-per-minute:100}") long apiPerMinute) {
        this.loginPerMinute = loginPerMinute;
        this.bulkPerMinute = bulkPerMinute;
        this.apiPerMinute = apiPerMinute;
    }

    public Bucket loginBucket(String key) { return bucket("login:" + key, loginPerMinute); }
    public Bucket bulkBucket(String key)  { return bucket("bulk:" + key, bulkPerMinute); }
    public Bucket apiBucket(String key)   { return bucket("api:" + key, apiPerMinute); }

    private Bucket bucket(String key, long perMinute) {
        return buckets.computeIfAbsent(key, k -> Bucket.builder()
            .addLimit(Bandwidth.builder().capacity(perMinute).refillGreedy(perMinute, Duration.ofMinutes(1)).build())
            .build());
    }
}
